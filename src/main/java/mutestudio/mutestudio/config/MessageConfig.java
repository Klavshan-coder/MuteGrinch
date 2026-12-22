package mutestudio.mutestudio.config;

import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.util.UtilText;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class MessageConfig {
    private final MuteGrinch plugin;
    private YamlConfiguration yaml;
    private YamlConfiguration bundled;
    private String prefix = "";
    private final Set<String> warned = new HashSet<>();

    private final mutestudio.mutestudio.config.Config.ConfigFile file;

    public MessageConfig(MuteGrinch plugin) {
        this(plugin, mutestudio.mutestudio.config.Config.ConfigFile.MESSAGES);
    }

    public MessageConfig(MuteGrinch plugin, mutestudio.mutestudio.config.Config.ConfigFile file) {
        this.plugin = plugin;
        this.file = file;
    }

    public void reload() {
        load(plugin.configs().get(file));
    }

    public String pick(String key) {
        List<String> lines = list(key);
        if (lines.isEmpty()) {
            return "";
        }
        return lines.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(lines.size()));
    }

    public boolean has(String key) {
        return yaml.contains(key) || (bundled != null && bundled.contains(key));
    }

    public void load(YamlConfiguration yaml) {
        this.yaml = yaml;
        this.bundled = plugin.configs().defaults(file);
        String p = yaml.getString("prefix");
        if (p == null && file != mutestudio.mutestudio.config.Config.ConfigFile.MESSAGES) {
            p = plugin.configs().get(mutestudio.mutestudio.config.Config.ConfigFile.MESSAGES).getString("prefix");
        }
        this.prefix = p == null ? "" : p;
        warned.clear();
    }

    public String raw(String key) {
        YamlConfiguration src = yaml;
        if (!src.contains(key) && bundled != null && bundled.contains(key)) {
            src = bundled;
        }
        if (!src.contains(key)) {
            if (warned.add(key)) {
                plugin.getLogger().warning("В messages.yml нет ключа '" + key + "'");
            }
            return key;
        }
        if (src.isList(key)) {
            return String.join("\n", src.getStringList(key));
        }
        String v = src.getString(key);
        return v == null ? "" : v;
    }

    public List<String> list(String key) {
        if (yaml.isList(key)) {
            return yaml.getStringList(key);
        }
        if (!yaml.contains(key) && bundled != null && bundled.isList(key)) {
            return bundled.getStringList(key);
        }
        String s = raw(key);
        return s.isEmpty() ? List.of() : List.of(s.split("\n"));
    }

    public String format(String key, Object... placeholders) {
        return UtilText.apply(raw(key), placeholders).replace("%prefix%", prefix);
    }

    public Component component(String key, Object... placeholders) {
        return UtilText.color(format(key, placeholders));
    }

    public void send(CommandSender sender, String key, Object... placeholders) {
        String text = format(key, placeholders);
        if (text.isEmpty()) {
            return;
        }
        if (sender instanceof Player p) {
            text = plugin.placeholders(p, text);
        }
        sender.sendMessage(UtilText.color(text));
    }

    public void broadcast(String key, Object... placeholders) {
        String text = format(key, placeholders);
        if (text.isEmpty()) {
            return;
        }
        Component c = UtilText.color(text);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(c);
        }
    }

    public void send(Collection<? extends Player> players, String key, Object... placeholders) {
        String text = format(key, placeholders);
        if (text.isEmpty()) {
            return;
        }
        Component c = UtilText.color(text);
        for (Player p : players) {
            p.sendMessage(c);
        }
    }

    public void actionBar(Player player, String key, Object... placeholders) {
        String text = format(key, placeholders);
        if (!text.isEmpty()) {
            player.sendActionBar(UtilText.color(text));
        }
    }

    public String prefixed(String text, Object... placeholders) {
        return UtilText.apply(text, placeholders).replace("%prefix%", prefix);
    }
}
