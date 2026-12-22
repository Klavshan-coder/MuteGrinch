package mutestudio.mutestudio.database;

import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.config.Config.ConfigFile;
import mutestudio.mutestudio.model.ModelPlayer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public final class Database {
    private enum Type {SQLITE, YAML}

    private final MuteGrinch plugin;
    private final Map<UUID, ModelPlayer> cache = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "MuteGrinch-Storage");
        t.setDaemon(true);
        return t;
    });
    private Type type;
    private Connection connection;
    private File sqliteFile;
    private File yamlFolder;
    private BukkitTask autosave;

    public Database(MuteGrinch plugin) {
        this.plugin = plugin;
    }

    public boolean init() {
        org.bukkit.configuration.file.YamlConfiguration cfg = plugin.configs().get(ConfigFile.CONFIG);
        String wanted = (cfg.isString("storage") ? cfg.getString("storage") : cfg.getString("storage.type", "SQLITE")).toUpperCase(Locale.ROOT);
        sqliteFile = new File(plugin.getDataFolder(), "data.db");
        yamlFolder = new File(plugin.getDataFolder(), "data/players");
        type = wanted.equals("YAML") ? Type.YAML : Type.SQLITE;
        try {
            executor.submit(() -> {
                open();
                return null;
            }).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Не удалось открыть хранилище " + type + ", переключаюсь на YAML", e);
            type = Type.YAML;
            try {
                open();
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "Хранилище недоступно", ex);
                return false;
            }
        }
        int interval = Math.max(30, plugin.configs().get(ConfigFile.CONFIG).getInt("storage.autosave-seconds", 120));
        autosave = Bukkit.getScheduler().runTaskTimer(plugin, this::saveDirty, interval * 20L, interval * 20L);
        return true;
    }

    private synchronized void open() throws Exception {
        if (type == Type.YAML) {
            if (!yamlFolder.exists() && !yamlFolder.mkdirs()) {
                throw new IllegalStateException("Не удалось создать папку " + yamlFolder);
            }
            return;
        }
        Class.forName("org.sqlite.JDBC");
        connection = DriverManager.getConnection("jdbc:sqlite:" + sqliteFile.getAbsolutePath());
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("CREATE TABLE IF NOT EXISTS players (uuid TEXT PRIMARY KEY, name TEXT, snowflakes INTEGER NOT NULL DEFAULT 0,"
                    + " pending_return TEXT, pending_inventory TEXT)");
        }
    }

    private Connection connection() throws SQLException {
        if (connection == null || connection.isClosed()) {
            connection = DriverManager.getConnection("jdbc:sqlite:" + sqliteFile.getAbsolutePath());
        }
        return connection;
    }

    private synchronized ModelPlayer read(UUID uuid, String name) throws Exception {
        ModelPlayer data = new ModelPlayer(uuid, name);
        if (type == Type.YAML) {
            File file = new File(yamlFolder, uuid + ".yml");
            if (file.exists()) {
                YamlConfiguration yaml = new YamlConfiguration();
                yaml.load(file);
                data.pendingReturn(yaml.getString("pending-return"));
                data.pendingInventory(yaml.getString("pending-inventory"));
            }
        } else {
            try (PreparedStatement ps = connection().prepareStatement(
                    "SELECT pending_return, pending_inventory FROM players WHERE uuid=?")) {
                ps.setString(1, uuid.toString());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        data.pendingReturn(rs.getString(1));
                        data.pendingInventory(rs.getString(2));
                    }
                }
            }
        }
        data.clean();
        return data;
    }

    private synchronized void write(ModelPlayer data) throws Exception {
        if (type == Type.YAML) {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.set("name", data.name());
            yaml.set("pending-return", data.pendingReturn());
            yaml.set("pending-inventory", data.pendingInventory());
            File tmp = new File(yamlFolder, data.uuid() + ".yml.tmp");
            yaml.save(tmp);
            File target = new File(yamlFolder, data.uuid() + ".yml");
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return;
        }
        try (PreparedStatement ps = connection().prepareStatement("INSERT INTO players (uuid, name, pending_return, pending_inventory)"
                + " VALUES (?,?,?,?) ON CONFLICT(uuid) DO UPDATE SET name=excluded.name,"
                + " pending_return=excluded.pending_return, pending_inventory=excluded.pending_inventory")) {
            ps.setString(1, data.uuid().toString());
            ps.setString(2, data.name());
            ps.setString(3, data.pendingReturn());
            ps.setString(4, data.pendingInventory());
            ps.executeUpdate();
        }
    }

    public void loadBlocking(UUID uuid, String name) {
        try {
            ModelPlayer data = executor.submit(() -> read(uuid, name)).get(10, TimeUnit.SECONDS);
            data.name(name);
            cache.put(uuid, data);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Не удалось загрузить данные игрока " + name, e);
        }
    }

    public ModelPlayer get(Player player) {
        ModelPlayer data = cache.get(player.getUniqueId());
        if (data == null) {
            try {
                data = executor.submit(() -> read(player.getUniqueId(), player.getName())).get(10, TimeUnit.SECONDS);
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Ошибка загрузки данных " + player.getName(), e);
                data = new ModelPlayer(player.getUniqueId(), player.getName());
            }
            cache.put(player.getUniqueId(), data);
        }
        return data;
    }

    public void save(ModelPlayer data) {
        ModelPlayer snapshot = data.copy();
        data.clean();
        executor.execute(() -> {
            try {
                write(snapshot);
            } catch (Exception e) {
                data.markDirty();
                plugin.getLogger().log(Level.SEVERE, "Не удалось сохранить данные " + snapshot.name(), e);
            }
        });
    }

    public void unload(Player player) {
        ModelPlayer data = cache.remove(player.getUniqueId());
        if (data != null) {
            save(data);
        }
    }

    private void saveDirty() {
        for (ModelPlayer data : cache.values()) {
            if (data.dirty()) {
                save(data);
            }
        }
    }

    public void shutdown() {
        if (autosave != null) {
            autosave.cancel();
        }
        for (ModelPlayer data : cache.values()) {
            save(data);
        }
        executor.shutdown();
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                plugin.getLogger().warning("Сохранение данных не завершилось за 15 секунд.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronized (this) {
            if (connection != null) {
                try {
                    connection.close();
                } catch (SQLException ignored) {
                }
            }
        }
        cache.clear();
    }
}
