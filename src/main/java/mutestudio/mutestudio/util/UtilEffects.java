package mutestudio.mutestudio.util;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

public final class UtilEffects {
    private static Logger logger = Logger.getLogger("MuteGrinch");

    private UtilEffects() {
    }

    public static void setLogger(Logger log) {
        logger = log;
    }

    public record SoundSpec(Sound sound) {
        public void play(Player player) {
            player.playSound(sound, Sound.Emitter.self());
        }

        public void play(Location loc) {
            if (loc.getWorld() != null) {
                loc.getWorld().playSound(sound, loc.getX(), loc.getY(), loc.getZ());
            }
        }
    }

    public record ParticleSpec(Particle particle, int count, double offset, double speed, Object data) {
        public void spawn(Location loc) {
            if (loc.getWorld() == null) {
                return;
            }
            loc.getWorld().spawnParticle(particle, loc, count, offset, offset, offset, speed, data, true);
        }
    }

    public static List<SoundSpec> sounds(ConfigurationSection parent, String path) {
        List<SoundSpec> out = new ArrayList<>();
        if (parent == null || !parent.isSet(path)) {
            return out;
        }
        List<?> raw = parent.isList(path) ? parent.getList(path) : List.of(parent.get(path));
        for (Object o : raw) {
            SoundSpec spec = sound(o);
            if (spec != null) {
                out.add(spec);
            }
        }
        return out;
    }

    private static SoundSpec sound(Object o) {
        try {
            String name;
            float volume = 1f;
            float pitch = 1f;
            if (o instanceof Map<?, ?> map) {
                name = String.valueOf(map.get("name"));
                if (map.get("volume") != null) {
                    volume = Float.parseFloat(String.valueOf(map.get("volume")));
                }
                if (map.get("pitch") != null) {
                    pitch = Float.parseFloat(String.valueOf(map.get("pitch")));
                }
            } else if (o instanceof ConfigurationSection s) {
                name = s.getString("name");
                volume = (float) s.getDouble("volume", 1);
                pitch = (float) s.getDouble("pitch", 1);
            } else {
                String[] parts = String.valueOf(o).split(":");
                int idx = 0;

                if (parts.length > 1 && !parts[0].contains(".") && parts[0].matches("[a-z0-9_\\-]+")
                        && parts[1].contains(".")) {
                    name = parts[0] + ":" + parts[1];
                    idx = 2;
                } else {
                    name = parts[0];
                    idx = 1;
                }
                if (parts.length > idx) {
                    volume = Float.parseFloat(parts[idx]);
                }
                if (parts.length > idx + 1) {
                    pitch = Float.parseFloat(parts[idx + 1]);
                }
            }
            if (name == null || name.isBlank() || name.equals("null")) {
                return null;
            }
            @SuppressWarnings("PatternValidation")
            Key key = Key.key(name.toLowerCase(java.util.Locale.ROOT));
            return new SoundSpec(Sound.sound(key, Sound.Source.MASTER, volume, pitch));
        } catch (Exception e) {
            logger.warning("Некорректный звук в конфигурации: " + o);
            return null;
        }
    }

    public static List<ParticleSpec> particles(ConfigurationSection parent, String path) {
        List<ParticleSpec> out = new ArrayList<>();
        if (parent == null || !parent.isSet(path)) {
            return out;
        }
        List<?> raw = parent.isList(path) ? parent.getList(path) : List.of(parent.get(path));
        for (Object o : raw) {
            ParticleSpec spec = particle(o);
            if (spec != null) {
                out.add(spec);
            }
        }
        return out;
    }

    private static ParticleSpec particle(Object o) {
        try {
            String type;
            int count = 10;
            double offset = 0.5;
            double speed = 0.02;
            String color = null;
            float size = 1.2f;
            if (o instanceof Map<?, ?> map) {
                type = String.valueOf(map.get("type"));
                if (map.get("count") != null) {
                    count = Integer.parseInt(String.valueOf(map.get("count")));
                }
                if (map.get("offset") != null) {
                    offset = Double.parseDouble(String.valueOf(map.get("offset")));
                }
                if (map.get("speed") != null) {
                    speed = Double.parseDouble(String.valueOf(map.get("speed")));
                }
                if (map.get("color") != null) {
                    color = String.valueOf(map.get("color"));
                }
                if (map.get("size") != null) {
                    size = Float.parseFloat(String.valueOf(map.get("size")));
                }
            } else {
                String[] p = String.valueOf(o).split(":");
                type = p[0];
                if (p.length > 1) {
                    count = Integer.parseInt(p[1]);
                }
                if (p.length > 2) {
                    offset = Double.parseDouble(p[2]);
                }
                if (p.length > 3) {
                    speed = Double.parseDouble(p[3]);
                }
                if (p.length > 4) {
                    color = p[4];
                }
            }
            Particle particle = Util.particle(type);
            if (particle == null) {
                logger.warning("Неизвестная частица '" + type + "'");
                return null;
            }
            Object data = null;
            Class<?> dataType = particle.getDataType();
            if (dataType == Particle.DustOptions.class) {
                Color c = UtilItem.parseColor(color == null ? "#ffffff" : color);
                data = new Particle.DustOptions(c == null ? Color.WHITE : c, size);
            } else if (dataType == Color.class) {
                Color c = UtilItem.parseColor(color == null ? "#ffffff" : color);
                data = c == null ? Color.WHITE : c;
            } else if (dataType != Void.class) {
                logger.warning("Частица '" + type + "' требует дополнительных данных и не поддерживается.");
                return null;
            }
            return new ParticleSpec(particle, count, offset, speed, data);
        } catch (Exception e) {
            logger.warning("Некорректная частица в конфигурации: " + o);
            return null;
        }
    }

    public static void play(List<SoundSpec> sounds, Player player) {
        for (SoundSpec s : sounds) {
            s.play(player);
        }
    }

    public static void play(List<SoundSpec> sounds, Location loc) {
        for (SoundSpec s : sounds) {
            s.play(loc);
        }
    }

    public static void spawn(List<ParticleSpec> particles, Location loc) {
        for (ParticleSpec p : particles) {
            p.spawn(loc);
        }
    }

    public static void firework(Location loc, List<Color> colors, int power) {
        if (loc.getWorld() == null) {
            return;
        }
        loc.getWorld().spawn(loc, Firework.class, fw -> {
            FireworkMeta meta = fw.getFireworkMeta();
            meta.addEffect(FireworkEffect.builder()
                    .with(FireworkEffect.Type.BALL_LARGE)
                    .withColor(colors.isEmpty() ? List.of(Color.RED, Color.WHITE, Color.GREEN) : colors)
                    .withFade(Color.WHITE)
                    .trail(true)
                    .flicker(true)
                    .build());
            meta.setPower(Math.max(0, Math.min(3, power)));
            fw.setFireworkMeta(meta);
            fw.setPersistent(false);
            fw.getPersistentDataContainer().set(Util.TEMP, PersistentDataType.STRING, "firework");
        });
    }
}
