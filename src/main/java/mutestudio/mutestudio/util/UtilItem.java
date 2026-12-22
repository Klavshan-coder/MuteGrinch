package mutestudio.mutestudio.util;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

public final class UtilItem {
    private static Logger logger = Logger.getLogger("MuteGrinch");

    private UtilItem() {
    }

    public static void setLogger(Logger log) {
        logger = log;
    }

    private static java.util.function.Function<String, ItemStack> savedLookup = name -> null;

    public static void setSavedLookup(java.util.function.Function<String, ItemStack> lookup) {
        savedLookup = lookup;
    }

    public static ItemStack parse(ConfigurationSection section, Object... placeholders) {
        if (section == null) {
            return null;
        }
        if (section.isString("saved")) {
            ItemStack saved = savedLookup.apply(section.getString("saved"));
            if (saved == null) {
                logger.warning("Сохранённый предмет '" + section.getString("saved") + "' не найден, сохраните его через /mg item save (" + section.getCurrentPath() + ")");
                return new ItemStack(Material.BARRIER);
            }
            ItemStack copy = saved.clone();
            if (section.isSet("amount")) {
                copy.setAmount(Math.max(1, Math.min(copy.getMaxStackSize(), Util.rollRange(section.get("amount"), 1))));
            }
            return copy;
        }
        if (section.isString("item-string")) {
            try {
                ItemStack fromString = Bukkit.getItemFactory().createItemStack(section.getString("item-string"));
                if (section.isSet("amount")) {
                    fromString.setAmount(Math.max(1, Math.min(fromString.getMaxStackSize(), Util.rollRange(section.get("amount"), 1))));
                }
                return fromString;
            } catch (IllegalArgumentException e) {
                logger.warning("Неверный item-string в " + section.getCurrentPath() + ": " + e.getMessage());
                return new ItemStack(Material.BARRIER);
            }
        }
        String matName = section.getString("material", "STONE");
        Material material = Material.matchMaterial(matName);
        if (material == null || material.isAir() || !material.isItem()) {
            logger.warning("Неизвестный предмет '" + matName + "' в " + section.getCurrentPath() + " — заменён на BARRIER.");
            material = Material.BARRIER;
        }
        int amount = Math.max(1, Math.min(material.getMaxStackSize(), Util.rollRange(section.get("amount"), 1)));
        ItemStack item = new ItemStack(material, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        if (section.isString("name")) {
            meta.displayName(UtilText.item(UtilText.apply(section.getString("name"), placeholders)));
        }
        List<String> lore = section.getStringList("lore");
        if (!lore.isEmpty()) {
            meta.lore(UtilText.itemLines(UtilText.apply(lore, placeholders)));
        }
        ConfigurationSection ench = section.getConfigurationSection("enchantments");
        if (ench != null) {
            for (String key : ench.getKeys(false)) {
                Enchantment e = Util.enchantment(key);
                if (e == null) {
                    logger.warning("Неизвестное зачарование '" + key + "' в " + section.getCurrentPath());
                    continue;
                }
                meta.addEnchant(e, Math.max(1, ench.getInt(key, 1)), true);
            }
        }
        if (section.getBoolean("unbreakable")) {
            meta.setUnbreakable(true);
        }
        if (section.isSet("glow")) {
            meta.setEnchantmentGlintOverride(section.getBoolean("glow"));
        }
        if (section.isInt("custom-model-data")) {
            meta.setCustomModelData(section.getInt("custom-model-data"));
        }
        String model = section.getString("item-model");
        if (model != null && !model.isBlank()) {
            NamespacedKey key = NamespacedKey.fromString(model.toLowerCase(Locale.ROOT));
            if (key != null) {
                meta.setItemModel(key);
            }
        }
        for (String flag : section.getStringList("flags")) {
            try {
                meta.addItemFlags(ItemFlag.valueOf(flag.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                logger.warning("Неизвестный флаг предмета '" + flag + "'");
            }
        }
        if (meta instanceof LeatherArmorMeta leather && section.isString("color")) {
            Color color = parseColor(section.getString("color"));
            if (color != null) {
                leather.setColor(color);
            }
        }
        if (meta instanceof SkullMeta skull) {
            String texture = section.getString("texture");
            if (texture != null && !texture.isBlank()) {
                skull.setPlayerProfile(textureProfile(texture));
            } else if (section.isString("owner")) {
                skull.setPlayerProfile(Bukkit.createProfile(section.getString("owner")));
            }
        }
        if (meta instanceof org.bukkit.inventory.meta.BlockStateMeta bsm && bsm.getBlockState() instanceof org.bukkit.block.ShulkerBox box
                && section.isList("contents")) {
            org.bukkit.inventory.Inventory inv = box.getInventory();
            int slot = 0;
            for (Map<?, ?> map : section.getMapList("contents")) {
                ItemStack inner = parse(map);
                if (inner == null) {
                    continue;
                }
                Object rawSlot = map.get("slot");
                int target = rawSlot instanceof Number n ? n.intValue() : slot++;
                if (target >= 0 && target < inv.getSize()) {
                    inv.setItem(target, inner);
                }
            }
            bsm.setBlockState(box);
        }
        if (meta instanceof org.bukkit.inventory.meta.BundleMeta bundle && section.isList("contents")) {
            for (Map<?, ?> map : section.getMapList("contents")) {
                ItemStack inner = parse(map);
                if (inner != null) {
                    bundle.addItem(inner);
                }
            }
        }
        if (meta instanceof org.bukkit.inventory.meta.PotionMeta potion) {
            if (section.isString("color")) {
                Color c = parseColor(section.getString("color"));
                if (c != null) {
                    potion.setColor(c);
                }
            }
            for (String raw : section.getStringList("effects")) {
                String[] parts = raw.split(":");
                org.bukkit.potion.PotionEffectType type = org.bukkit.Registry.EFFECT.get(NamespacedKey.minecraft(parts[0].toLowerCase(Locale.ROOT)));
                if (type == null) {
                    logger.warning("Неизвестный эффект '" + parts[0] + "' в " + section.getCurrentPath());
                    continue;
                }
                int level = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 1;
                int seconds = parts.length > 2 ? Integer.parseInt(parts[2].trim()) : 30;
                potion.addCustomEffect(new org.bukkit.potion.PotionEffect(type, seconds * 20, Math.max(0, level - 1)), true);
            }
        }
        item.setItemMeta(meta);
        return item;
    }

    @SuppressWarnings("unchecked")
    public static ItemStack parse(Map<?, ?> map, Object... placeholders) {
        if (map == null) {
            return null;
        }
        MemoryConfiguration mem = new MemoryConfiguration();
        ConfigurationSection section = mem.createSection("item", (Map<String, Object>) map);
        return parse(section, placeholders);
    }

    public static List<ItemStack> parseList(ConfigurationSection parent, String path) {
        List<ItemStack> out = new ArrayList<>();
        if (parent == null) {
            return out;
        }
        for (Map<?, ?> map : parent.getMapList(path)) {
            ItemStack item = parse(map);
            if (item != null) {
                out.add(item);
            }
        }
        return out;
    }

    public static String toTextureValue(String raw) {
        String t = raw.trim();
        String url = null;
        if (t.startsWith("http://") || t.startsWith("https://")) {
            url = t;
        } else if (t.matches("[0-9a-fA-F]{32,64}")) {
            url = "https://textures.minecraft.net/texture/" + t;
        }
        if (url == null) {
            return t;
        }
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"" + url + "\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    public static PlayerProfile textureProfile(String texture) {
        PlayerProfile profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(texture.getBytes(StandardCharsets.UTF_8)), "mny");
        profile.setProperty(new ProfileProperty("textures", toTextureValue(texture)));
        return profile;
    }

    public static Color parseColor(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().replace("#", "");
        try {
            int rgb = Integer.parseInt(s, 16);
            return Color.fromRGB(rgb & 0xFFFFFF);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
