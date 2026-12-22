package mutestudio.mutestudio.manager;

import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.util.Util;
import mutestudio.mutestudio.util.UtilItem;
import mutestudio.mutestudio.util.UtilText;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ManagerReward {
    private final MuteGrinch plugin;

    public ManagerReward(MuteGrinch plugin) {
        this.plugin = plugin;
    }

    public void give(Player player, ConfigurationSection parent, String path) {
        for (ConfigurationSection e : entries(parent, path)) {
            if (!Util.chance(e.getDouble("chance", 100))) {
                continue;
            }
            if (e.isSet("command")) {
                runCommand(player, e.getString("command"));
            }
            ItemStack item = item(e, "%player%", player.getName());
            if (item != null) {
                giveItem(player, item, item.getAmount());
            }
        }
    }

    public List<ItemStack> items(ConfigurationSection parent, String path) {
        List<ItemStack> out = new ArrayList<>();
        for (ConfigurationSection e : entries(parent, path)) {
            if (Util.chance(e.getDouble("chance", 100))) {
                ItemStack item = item(e);
                if (item != null) {
                    out.add(item);
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<ConfigurationSection> entries(ConfigurationSection parent, String path) {
        List<ConfigurationSection> out = new ArrayList<>();
        if (parent == null) {
            return out;
        }
        MemoryConfiguration mem = new MemoryConfiguration();
        int i = 0;
        for (Map<?, ?> map : parent.getMapList(path)) {
            out.add(mem.createSection(path.replace('.', '_') + "_" + (i++), (Map<String, Object>) map));
        }
        return out;
    }

    private ItemStack item(ConfigurationSection e, Object... placeholders) {
        ItemStack item;
        if (e.isConfigurationSection("item")) {
            item = UtilItem.parse(e.getConfigurationSection("item"), placeholders);
        } else if (e.isString("item")) {
            item = fromString(e.getString("item").trim());
        } else {
            return null;
        }
        if (item == null) {
            return null;
        }
        item.setAmount(Math.max(1, Util.rollRange(e.get("amount"), item.getAmount())));
        return item;
    }

    private ItemStack fromString(String raw) {
        MemoryConfiguration mem = new MemoryConfiguration();
        if (raw.regionMatches(true, 0, "saved:", 0, 6)) {
            mem.set("item.saved", raw.substring(6).trim());
            return UtilItem.parse(mem.getConfigurationSection("item"));
        }
        if (raw.contains("[") || raw.contains(":")) {
            mem.set("item.item-string", raw);
            return UtilItem.parse(mem.getConfigurationSection("item"));
        }
        Material m = Material.matchMaterial(raw.toUpperCase(Locale.ROOT));
        if (m == null || !m.isItem()) {
            plugin.getLogger().warning("boss/rewards.yml: неизвестный предмет " + raw);
            return null;
        }
        return new ItemStack(m);
    }

    public static void giveItem(Player player, ItemStack item, int amount) {
        int left = Math.max(1, amount);
        int max = item.getMaxStackSize();
        while (left > 0) {
            ItemStack stack = item.clone();
            int n = Math.min(left, max);
            stack.setAmount(n);
            left -= n;
            Map<Integer, ItemStack> rest = player.getInventory().addItem(stack);
            for (ItemStack r : rest.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), r);
            }
        }
    }

    public void runCommand(Player player, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        String cmd = UtilText.apply(raw.trim(), "%player%", player.getName(), "%uuid%", player.getUniqueId());
        cmd = plugin.placeholders(player, cmd);
        if (cmd.regionMatches(true, 0, "player:", 0, 7)) {
            player.performCommand(stripSlash(cmd.substring(7).trim()));
            return;
        }
        if (cmd.regionMatches(true, 0, "console:", 0, 8)) {
            cmd = cmd.substring(8).trim();
        }
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), stripSlash(cmd));
    }

    private static String stripSlash(String s) {
        return s.startsWith("/") ? s.substring(1) : s;
    }
}
