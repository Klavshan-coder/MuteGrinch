package mutestudio.mutestudio.util;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.ToDoubleFunction;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;

public final class Util {
    private Util() {
    }

    public static NamespacedKey NPC;
    public static NamespacedKey TEMP;
    public static NamespacedKey GIFT_ITEM;
    public static NamespacedKey EVENT_ITEM;

    public static void init(Plugin plugin) {
        NPC = new NamespacedKey(plugin, "npc");
        TEMP = new NamespacedKey(plugin, "temp");
        GIFT_ITEM = new NamespacedKey(plugin, "gift");
        EVENT_ITEM = new NamespacedKey(plugin, "event_item");
    }

    public static ThreadLocalRandom random() {
        return ThreadLocalRandom.current();
    }

    public static boolean chance(double percent) {
        if (percent >= 100) {
            return true;
        }
        if (percent <= 0) {
            return false;
        }
        return random().nextDouble() * 100.0 < percent;
    }

    public static int between(int min, int max) {
        if (max <= min) {
            return min;
        }
        return random().nextInt(min, max + 1);
    }

    public static double between(double min, double max) {
        if (max <= min) {
            return min;
        }
        return random().nextDouble(min, max);
    }

    public static int[] parseRange(Object raw, int def) {
        if (raw == null) {
            return new int[]{def, def};
        }
        String s = String.valueOf(raw).trim();
        try {
            if (s.contains("-") && !s.startsWith("-")) {
                String[] parts = s.split("-", 2);
                int a = Integer.parseInt(parts[0].trim());
                int b = Integer.parseInt(parts[1].trim());
                return new int[]{Math.min(a, b), Math.max(a, b)};
            }
            int v = (int) Double.parseDouble(s);
            return new int[]{v, v};
        } catch (NumberFormatException e) {
            return new int[]{def, def};
        }
    }

    public static int rollRange(Object raw, int def) {
        int[] r = parseRange(raw, def);
        return between(r[0], r[1]);
    }

    public static <T> T pick(List<T> list) {
        if (list == null || list.isEmpty()) {
            return null;
        }
        return list.get(random().nextInt(list.size()));
    }

    public static <T> T weighted(List<T> items, ToDoubleFunction<T> weight) {
        double total = 0;
        for (T item : items) {
            total += Math.max(0, weight.applyAsDouble(item));
        }
        if (total <= 0) {
            return pick(items);
        }
        double roll = random().nextDouble() * total;
        for (T item : items) {
            roll -= Math.max(0, weight.applyAsDouble(item));
            if (roll <= 0) {
                return item;
            }
        }
        return items.getLast();
    }

    public static String weightedKey(Map<String, Double> weights) {
        if (weights.isEmpty()) {
            return null;
        }
        List<Map.Entry<String, Double>> entries = List.copyOf(weights.entrySet());
        Map.Entry<String, Double> e = weighted(entries, Map.Entry::getValue);
        return e == null ? null : e.getKey();
    }

    private static NamespacedKey key(String name) {
        if (name == null) {
            return null;
        }
        String n = name.trim().toLowerCase(Locale.ROOT);
        if (n.isEmpty()) {
            return null;
        }
        return n.contains(":") ? NamespacedKey.fromString(n) : NamespacedKey.minecraft(n);
    }

    private static <T extends Keyed> T get(RegistryKey<T> registry, String name) {
        try {
            NamespacedKey key = key(name);
            if (key == null) {
                return null;
            }
            return RegistryAccess.registryAccess().getRegistry(registry).get(key);
        } catch (Exception e) {
            return null;
        }
    }

    public static Enchantment enchantment(String name) {
        return get(RegistryKey.ENCHANTMENT, name);
    }

    public static PotionEffectType effect(String name) {
        return get(RegistryKey.MOB_EFFECT, name);
    }

    public static Particle particle(String name) {
        return get(RegistryKey.PARTICLE_TYPE, name);
    }

    public static EntityType entityType(String name) {
        if (name == null) {
            return null;
        }
        try {
            return EntityType.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static Location read(ConfigurationSection section, Logger log, String context) {
        if (section == null) {
            return null;
        }
        String worldName = section.getString("world");
        if (worldName == null || worldName.isBlank()) {
            return null;
        }
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            if (log != null) {
                log.warning("[" + context + "] Мир '" + worldName + "' не найден — координаты пропущены.");
            }
            return null;
        }
        double x = section.getDouble("x");
        double y = section.getDouble("y");
        double z = section.getDouble("z");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || y < world.getMinHeight() - 64 || y > world.getMaxHeight() + 64) {
            if (log != null) {
                log.warning("[" + context + "] Некорректные координаты: " + x + ", " + y + ", " + z);
            }
            return null;
        }
        return new Location(world, x, y, z, (float) section.getDouble("yaw"), (float) section.getDouble("pitch"));
    }

    public static Location readMap(Map<?, ?> map, Logger log, String context) {
        if (map == null) {
            return null;
        }
        Object w = map.get("world");
        if (w == null) {
            return null;
        }
        World world = Bukkit.getWorld(String.valueOf(w));
        if (world == null) {
            if (log != null) {
                log.warning("[" + context + "] Мир '" + w + "' не найден.");
            }
            return null;
        }
        return new Location(world, num(map.get("x")), num(map.get("y")), num(map.get("z")),
                (float) num(map.get("yaw")), (float) num(map.get("pitch")));
    }

    public static List<Location> readList(ConfigurationSection parent, String path, Logger log, String context) {
        List<Location> out = new ArrayList<>();
        if (parent == null) {
            return out;
        }
        for (Map<?, ?> map : parent.getMapList(path)) {
            Location loc = readMap(map, log, context);
            if (loc != null) {
                out.add(loc);
            }
        }
        return out;
    }

    private static double num(Object o) {
        if (o instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return o == null ? 0 : Double.parseDouble(String.valueOf(o));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static void write(ConfigurationSection section, Location loc) {
        section.set("world", loc.getWorld().getName());
        section.set("x", round(loc.getX()));
        section.set("y", round(loc.getY()));
        section.set("z", round(loc.getZ()));
        section.set("yaw", round(loc.getYaw()));
        section.set("pitch", round(loc.getPitch()));
    }

    public static Map<String, Object> toMap(Location loc) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("world", loc.getWorld().getName());
        map.put("x", round(loc.getX()));
        map.put("y", round(loc.getY()));
        map.put("z", round(loc.getZ()));
        map.put("yaw", round(loc.getYaw()));
        map.put("pitch", round(loc.getPitch()));
        return map;
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    public static String serialize(Location loc) {
        return loc.getWorld().getName() + ";" + loc.getX() + ";" + loc.getY() + ";" + loc.getZ() + ";"
                + loc.getYaw() + ";" + loc.getPitch();
    }

    public static Location deserialize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String[] p = raw.split(";");
        if (p.length < 4) {
            return null;
        }
        World world = Bukkit.getWorld(p[0]);
        if (world == null) {
            return null;
        }
        try {
            return new Location(world, Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]),
                    p.length > 4 ? Float.parseFloat(p[4]) : 0f, p.length > 5 ? Float.parseFloat(p[5]) : 0f);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static float[] lookAt(Location from, Location to) {
        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        return new float[]{yaw, pitch};
    }

    public static Location safeSurfaceNear(Location center, double radius, int attempts) {
        World world = center.getWorld();
        for (int i = 0; i < attempts; i++) {
            double angle = Util.random().nextDouble() * Math.PI * 2;
            double dist = Util.random().nextDouble() * radius;
            int x = (int) Math.floor(center.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(center.getZ() + Math.sin(angle) * dist);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) {
                continue;
            }
            Location found = surfaceAt(world, x, z, center.getBlockY() - 6, center.getBlockY() + 6);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    public static Location surfaceAt(World world, int x, int z, int minY, int maxY) {
        int top = Math.min(maxY, world.getMaxHeight() - 2);
        int bottom = Math.max(minY, world.getMinHeight());
        for (int y = top; y >= bottom; y--) {
            Block ground = world.getBlockAt(x, y, z);
            if (!ground.getType().isSolid() || ground.isLiquid()) {
                continue;
            }
            Block feet = ground.getRelative(0, 1, 0);
            Block head = ground.getRelative(0, 2, 0);
            if (feet.isPassable() && !feet.isLiquid() && head.isPassable() && !head.isLiquid()) {
                return new Location(world, x + 0.5, y + 1, z + 0.5);
            }
        }
        return null;
    }
}
