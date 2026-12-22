package mutestudio.mutestudio.model;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public record ModelPhase(String key, int number, double fromHealthPercent, String displayName, List<String> abilities,
                        double damageMultiplier, double speedMultiplier, double abilityIntervalMultiplier,
                        double armorBonus, boolean rage, String bossbarColor, double healPercent,
                        int invulnerableSeconds, ConfigurationSection section) {
    public static List<ModelPhase> parseAll(ConfigurationSection root) {
        List<ModelPhase> out = new ArrayList<>();
        if (root == null) {
            return out;
        }
        List<ConfigurationSection> sections = new ArrayList<>();
        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s != null && s.getBoolean("enabled", true)) {
                sections.add(s);
            }
        }
        sections.sort(Comparator.comparingDouble((ConfigurationSection s) -> s.getDouble("from-health", 100)).reversed());
        int n = 0;
        for (ConfigurationSection s : sections) {
            n++;
            List<String> abilities = new ArrayList<>();
            for (String a : s.getStringList("abilities")) {
                abilities.add(a.toLowerCase(Locale.ROOT).replace('-', '_'));
            }
            out.add(new ModelPhase(s.getName(), n, s.getDouble("from-health", 100),
                    s.getString("name", "Фаза " + n), abilities,
                    s.getDouble("damage-multiplier", 1.0), s.getDouble("speed-multiplier", 1.0),
                    s.getDouble("ability-interval-multiplier", 1.0), s.getDouble("armor-bonus", 0),
                    s.getBoolean("rage", false), s.getString("bossbar-color", ""),
                    s.getDouble("heal-percent", 0), s.getInt("invulnerable-seconds", 0), s));
        }
        return out;
    }
}
