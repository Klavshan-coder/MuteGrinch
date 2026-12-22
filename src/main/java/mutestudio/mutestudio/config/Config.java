package mutestudio.mutestudio.config;

import mutestudio.mutestudio.MuteGrinch;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.logging.Level;

public final class Config {
    private static final java.util.regex.Pattern BAR = java.util.regex.Pattern.compile("│|\\|\\s");

    public enum ConfigFile {
        CONFIG("config.yml"),
        BOSS_SETTINGS("boss/settings.yml"),
        BOSS("boss/boss.yml"),
        BOSS_ABILITIES("boss/abilities.yml"),
        BOSS_REWARDS("boss/rewards.yml"),
        BOSS_TEXTS("boss/texts.yml"),
        BOSS_SCOREBOARD("boss/scoreboard.yml"),
        BOSS_BOSSBAR("boss/bossbar.yml"),
        BOSS_ITEMS("data/items.yml"),
        MESSAGES("messages.yml"),
        LOCATIONS("locations/locations.yml");

        private final String fileName;

        ConfigFile(String fileName) {
            this.fileName = fileName;
        }

        public String fileName() {
            return fileName;
        }
    }

    private final MuteGrinch plugin;
    private final Map<ConfigFile, YamlConfiguration> configs = new EnumMap<>(ConfigFile.class);

    public Config(MuteGrinch plugin) {
        this.plugin = plugin;
    }

    public void loadAll() {
        migrate();
        for (ConfigFile file : ConfigFile.values()) {
            configs.put(file, load(file));
        }
    }

    private void migrate() {
        File oldItems = new File(plugin.getDataFolder(), "boss/items.yml");
        File items = new File(plugin.getDataFolder(), ConfigFile.BOSS_ITEMS.fileName());
        if (oldItems.isFile() && !items.exists() && (items.getParentFile().exists() || items.getParentFile().mkdirs())
                && oldItems.renameTo(items)) {
            plugin.getLogger().info("Сохранённые предметы перенесены в " + ConfigFile.BOSS_ITEMS.fileName());
        }
        File oldLocations = new File(plugin.getDataFolder(), "locations.yml");
        File target = new File(plugin.getDataFolder(), ConfigFile.LOCATIONS.fileName());
        if (oldLocations.isFile() && !target.exists()) {
            File parent = target.getParentFile();
            if (parent != null && (parent.exists() || parent.mkdirs()) && oldLocations.renameTo(target)) {
                plugin.getLogger().info("Файл locations.yml перенесён в " + ConfigFile.LOCATIONS.fileName());
            }
        }
        String[] obsolete = {"events", "npc", "menus", "rewards", "fights.yml", "grinch.yml", "santa.yml", "npcs.yml", "gifts.yml",
                "quests.yml", "rewards.yml", "boss.yml"};
        for (String name : obsolete) {
            if (new File(plugin.getDataFolder(), name).exists()) {
                plugin.getLogger().warning("«" + name + "» больше не используется — можно удалить");
            }
        }
    }

    public YamlConfiguration get(ConfigFile file) {
        return configs.get(file);
    }

    private YamlConfiguration load(ConfigFile cf) {
        File file = new File(plugin.getDataFolder(), cf.fileName());
        if (!file.exists()) {
            plugin.saveResource(cf.fileName(), false);
        }
        refresh(cf, file);
        YamlConfiguration defaults = loadDefaults(cf.fileName());
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().log(Level.SEVERE, "Ошибка в " + cf.fileName() + ": " + e.getMessage()
                    + " — файл сохранён как .broken, используются значения по умолчанию.");
            File broken = new File(plugin.getDataFolder(), cf.fileName() + ".broken-" + System.currentTimeMillis());
            if (!file.renameTo(broken)) {
                plugin.getLogger().warning("Не удалось переименовать повреждённый файл " + cf.fileName());
            }
            plugin.saveResource(cf.fileName(), true);
            yaml = defaults != null ? defaults : new YamlConfiguration();
        }
        if (defaults != null && yaml != defaults) {
            if (cf == ConfigFile.BOSS_REWARDS && yaml.isConfigurationSection("pools")) {
                yaml = replaceOld(cf, file);
            }
        }
        if (defaults != null && yaml != defaults) {
            if (cf == ConfigFile.MESSAGES || cf == ConfigFile.BOSS_TEXTS) {
                mergeMissing(cf, file, yaml, defaults);
            }
            yaml.setDefaults(defaults);
        }
        return yaml;
    }

    private void refresh(ConfigFile cf, File file) {
        Map<String, String> fixes = new java.util.LinkedHashMap<>();
        switch (cf) {
            case MESSAGES, BOSS_TEXTS -> {
                fixes.put("&#B8B8B8", "&f");
                fixes.put("&#5E5E5E", "&8");
            }
            case BOSS_BOSSBAR -> {
                fixes.put("&fГРИНЧ &8| &#FF5555%phase_name% &8| &#FF5555%health%/%max_health% ❤ &8| &#FF5555%time%",
                        "&#FF5555ГРИНЧ | %phase_name% | %health% ❤");
                fixes.put("&fГРИНЧ &8| &#FF5555ЯРОСТЬ &8| &#FF5555%health%/%max_health% ❤ &8| &#FF5555%time%",
                        "&#FF5555ГРИНЧ | ЯРОСТЬ | %health% ❤");
                fixes.put("&fГРИНЧ &8| &#FF5555Лечится, бейте его &8| &#FF5555%health%/%max_health% ❤",
                        "&#FF5555ГРИНЧ | Лечится | %health% ❤");
                fixes.put("&fГРИНЧ &8| &#FF5555Повержен",
                        "&#FF5555ГРИНЧ | Повержен");
                fixes.put("&#FF5555ГРИНЧ &8| &f%phase_name% &8| &#FF5555%health% ❤",
                        "&#FF5555ГРИНЧ | %phase_name% | %health% ❤");
                fixes.put("&#FF5555ГРИНЧ &8| &fЯРОСТЬ &8| &#FF5555%health% ❤",
                        "&#FF5555ГРИНЧ | ЯРОСТЬ | %health% ❤");
                fixes.put("&#FF5555ГРИНЧ &8| &fЛечится &8| &#FF5555%health% ❤",
                        "&#FF5555ГРИНЧ | Лечится | %health% ❤");
                fixes.put("&#FF5555ГРИНЧ &8| &fПовержен",
                        "&#FF5555ГРИНЧ | Повержен");
            }
            case BOSS -> {
                for (String name : new String[]{"Разминка", "Снежная буря", "Вихрь", "Подлый трюк", "Ярость"}) {
                    fixes.put("    name: \"&#FF5555" + name + "\"", "    name: \"" + name + "\"");
                }
            }
            default -> {
                return;
            }
        }
        try {
            String before = java.nio.file.Files.readString(file.toPath(), StandardCharsets.UTF_8);
            String after = before;
            for (Map.Entry<String, String> e : fixes.entrySet()) {
                after = after.replace(e.getKey(), e.getValue());
            }
            if (!after.equals(before)) {
                if (cf == ConfigFile.BOSS_BOSSBAR) {
                    after = after.replace(": WHITE", ": RED");
                }
                java.nio.file.Files.writeString(file.toPath(), after, StandardCharsets.UTF_8);
                plugin.getLogger().info("Оформление обновлено: " + cf.fileName());
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось обновить оформление " + cf.fileName() + ": " + e.getMessage());
        }
    }

    private YamlConfiguration replaceOld(ConfigFile cf, File file) {
        try {
            File old = new File(file.getParentFile(), file.getName().replace(".yml", "-old.yml"));
            java.nio.file.Files.copy(file.toPath(), old.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            plugin.saveResource(cf.fileName(), true);
            YamlConfiguration fresh = new YamlConfiguration();
            fresh.load(file);
            plugin.getLogger().warning(cf.fileName() + " в старом формате заменён новым, прежний сохранён как " + old.getName());
            return fresh;
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Не удалось обновить " + cf.fileName(), e);
            return new YamlConfiguration();
        }
    }

    private void mergeMissing(ConfigFile cf, File file, YamlConfiguration yaml, YamlConfiguration defaults) {
        int added = 0;
        for (String key : defaults.getKeys(true)) {
            if (defaults.isConfigurationSection(key)) {
                continue;
            }
            boolean broken = yaml.isSet(key) && yaml.isConfigurationSection(key)
                    || defaults.isString(key) && BAR.matcher(String.valueOf(yaml.get(key))).find();
            if (!yaml.isSet(key) || broken) {
                yaml.set(key, defaults.get(key));
                added++;
            }
        }
        if (added > 0) {
            try {
                yaml.options().width(4096);
                yaml.save(file);
                plugin.getLogger().info("В " + cf.fileName() + " обновлено строк: " + added);
            } catch (IOException e) {
                plugin.getLogger().warning("Не удалось дописать новые строки в " + cf.fileName() + ": " + e.getMessage());
            }
        }
    }

    public YamlConfiguration defaults(ConfigFile cf) {
        return loadDefaults(cf.fileName());
    }

    private YamlConfiguration loadDefaults(String name) {
        try (InputStream in = plugin.getResource(name)) {
            if (in == null) {
                return null;
            }
            return YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return null;
        }
    }

    public boolean save(ConfigFile cf) {
        YamlConfiguration yaml = configs.get(cf);
        if (yaml == null) {
            return false;
        }
        File file = new File(plugin.getDataFolder(), cf.fileName());
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IOException("Не удалось создать папку " + parent);
            }
            yaml.save(file);
            return true;
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Не удалось сохранить " + cf.fileName(), e);
            return false;
        }
    }
}
