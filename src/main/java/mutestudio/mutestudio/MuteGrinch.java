package mutestudio.mutestudio;

import mutestudio.mutestudio.command.Command;
import mutestudio.mutestudio.config.Config;
import mutestudio.mutestudio.config.Config.ConfigFile;
import mutestudio.mutestudio.config.MessageConfig;
import mutestudio.mutestudio.manager.ManagerFight;
import mutestudio.mutestudio.manager.ManagerSchedule;
import mutestudio.mutestudio.hook.Hook;
import mutestudio.mutestudio.listener.Listener;
import mutestudio.mutestudio.manager.ManagerEntity;
import mutestudio.mutestudio.database.Database;
import mutestudio.mutestudio.manager.ManagerRestore;
import mutestudio.mutestudio.manager.ManagerReward;
import mutestudio.mutestudio.util.UtilEffects;
import mutestudio.mutestudio.util.UtilItem;
import mutestudio.mutestudio.util.Util;
import mutestudio.mutestudio.util.UtilText;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

public final class MuteGrinch extends JavaPlugin {
    private Config configs;
    private MessageConfig messages;
    private MessageConfig bossTexts;
    private Database data;
    private ManagerEntity tracker;
    private ManagerRestore restore;
    private ManagerReward rewards;
    private ManagerFight fight;
    private ManagerSchedule schedule;
    private boolean papi;
    private boolean started;

    @Override
    public void onEnable() {
        migrateOldFolder();
        try {
            Class.forName("org.bukkit.entity.Mannequin");
        } catch (ClassNotFoundException e) {
            getLogger().severe("MuteGrinch требует Paper 1.21.9+ (используется сущность Mannequin). Плагин отключён.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        printBanner();
        Util.init(this);
        UtilItem.setLogger(getLogger());
        UtilItem.setSavedLookup(name -> {
            org.bukkit.inventory.ItemStack it = configs.get(ConfigFile.BOSS_ITEMS).getItemStack("items." + name);
            return it == null ? null : it.clone();
        });
        UtilEffects.setLogger(getLogger());

        configs = new Config(this);
        configs.loadAll();
        messages = new MessageConfig(this);
        messages.load(configs.get(ConfigFile.MESSAGES));
        if (bossTexts == null) {
            bossTexts = new MessageConfig(this, ConfigFile.BOSS_TEXTS);
        }
        bossTexts.load(configs.get(ConfigFile.BOSS_TEXTS));

        data = new Database(this);
        if (!data.init()) {
            getLogger().severe("Хранилище данных недоступно — плагин отключён.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        tracker = new ManagerEntity();
        restore = new ManagerRestore(this);
        rewards = new ManagerReward(this);
        fight = new ManagerFight(this);
        schedule = new ManagerSchedule(this);

        PluginManager pm = Bukkit.getPluginManager();
        pm.registerEvents(new Listener(this), this);

        PluginCommand cmd = getCommand("mutegrinch");
        if (cmd != null) {
            Command executor = new Command(this);
            cmd.setExecutor(executor);
            cmd.setTabCompleter(executor);
        }

        if (pm.getPlugin("PlaceholderAPI") != null) {
            try {
                new Hook(this).register();
                papi = true;
                getLogger().info("PlaceholderAPI найден — плейсхолдеры зарегистрированы.");
            } catch (Throwable t) {
                getLogger().warning("Не удалось подключить PlaceholderAPI: " + t.getMessage());
            }
        }

        for (Player p : Bukkit.getOnlinePlayers()) {
            data.get(p);
        }
        schedule.start();
        started = true;
        getLogger().info("MuteGrinch включён. Следующая битва: " + UtilText.plain(UtilText.color(schedule.nextRunText())));
    }

    @Override
    public void onDisable() {
        if (!started) {
            if (data != null) {
                data.shutdown();
            }
            return;
        }
        fight.stop(ManagerFight.StopReason.SHUTDOWN);
        schedule.stop();
        tracker.removeAll();
        data.shutdown();
        Bukkit.getScheduler().cancelTasks(this);
    }

    public void reload() {
        configs.loadAll();
        messages.load(configs.get(ConfigFile.MESSAGES));
        if (bossTexts == null) {
            bossTexts = new MessageConfig(this, ConfigFile.BOSS_TEXTS);
        }
        bossTexts.load(configs.get(ConfigFile.BOSS_TEXTS));
        schedule.start();
    }

    public String placeholders(Player player, String text) {
        if (!papi || player == null || text == null || text.indexOf('%') < 0) {
            return text;
        }
        try {
            return Hook.apply(player, text);
        } catch (Throwable t) {
            return text;
        }
    }

    public Config configs() {
        return configs;
    }

    public MessageConfig bossTexts() {
        return bossTexts;
    }

    public MessageConfig messages() {
        return messages;
    }

    public Database data() {
        return data;
    }

    public ManagerEntity tracker() {
        return tracker;
    }

    public ManagerRestore restore() {
        return restore;
    }

    public ManagerReward rewards() {
        return rewards;
    }

    public ManagerFight fight() {
        return fight;
    }

    public ManagerSchedule schedule() {
        return schedule;
    }

    private void migrateOldFolder() {
        java.io.File old = new java.io.File(getDataFolder().getParentFile(), "MuteNewYear");
        if (getDataFolder().exists() || !old.isDirectory()) {
            return;
        }
        try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(old.toPath())) {
            for (java.nio.file.Path src : (Iterable<java.nio.file.Path>) walk::iterator) {
                java.nio.file.Path dst = getDataFolder().toPath().resolve(old.toPath().relativize(src));
                if (java.nio.file.Files.isDirectory(src)) {
                    java.nio.file.Files.createDirectories(dst);
                } else if (src.toString().endsWith(".yml")) {
                    String text = java.nio.file.Files.readString(src, java.nio.charset.StandardCharsets.UTF_8)
                            .replace("MuteNewYear", "MuteGrinch").replace("mutenewyear", "mutegrinch").replace("/mny ", "/mg ");
                    java.nio.file.Files.writeString(dst, text, java.nio.charset.StandardCharsets.UTF_8);
                } else {
                    java.nio.file.Files.copy(src, dst);
                }
            }
            getLogger().info("Настройки и данные перенесены из plugins/MuteNewYear. Старую папку можно удалить.");
        } catch (java.io.IOException e) {
            getLogger().warning("Не удалось перенести plugins/MuteNewYear: " + e.getMessage());
        }
    }

    private static final String[] BANNER = {
            " __  __       _        ____      _            _",
            "|  \\/  |_   _| |_ ___ / ___|_ __(_)_ __   ___| |__",
            "| |\\/| | | | | __/ _ \\ |  _| '__| | '_ \\ / __| '_ \\",
            "| |  | | |_| | ||  __/ |_| | |  | | | | | (__| | | |",
            "|_|  |_|\\__,_|\\__\\___|\\____|_|  |_|_| |_|\\___|_| |_|"
    };

    private void printBanner() {
        net.kyori.adventure.text.format.TextColor red = net.kyori.adventure.text.format.TextColor.color(0xFF5555);
        org.bukkit.command.CommandSender console = Bukkit.getConsoleSender();
        console.sendMessage(net.kyori.adventure.text.Component.empty());
        for (String line : BANNER) {
            console.sendMessage(net.kyori.adventure.text.Component.text(line, red));
        }
        console.sendMessage(net.kyori.adventure.text.Component.empty());
        console.sendMessage(bannerLine("Версия: ", getPluginMeta().getVersion(), "Автор: ", "klavshan", red));
        console.sendMessage(bannerLine("Сделано: ", "MuteStudio", null, null, red));
        console.sendMessage(bannerLine("Канал: ", "https://t.me/mutestudio", null, null, red));
        console.sendMessage(net.kyori.adventure.text.Component.empty());
    }

    private static net.kyori.adventure.text.Component bannerLine(String label, String value, String label2, String value2,
                                                                 net.kyori.adventure.text.format.TextColor red) {
        net.kyori.adventure.text.Component line = net.kyori.adventure.text.Component.text("  ")
                .append(net.kyori.adventure.text.Component.text(label, net.kyori.adventure.text.format.NamedTextColor.WHITE)
                        .decorate(net.kyori.adventure.text.format.TextDecoration.BOLD))
                .append(net.kyori.adventure.text.Component.text(value, red));
        if (label2 != null) {
            line = line.append(net.kyori.adventure.text.Component.text(" | ", net.kyori.adventure.text.format.NamedTextColor.WHITE))
                    .append(net.kyori.adventure.text.Component.text(label2, net.kyori.adventure.text.format.NamedTextColor.WHITE)
                            .decorate(net.kyori.adventure.text.format.TextDecoration.BOLD))
                    .append(net.kyori.adventure.text.Component.text(value2, red));
        }
        return line;
    }
}
