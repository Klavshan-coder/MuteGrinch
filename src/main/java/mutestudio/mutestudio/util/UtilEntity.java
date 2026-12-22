package mutestudio.mutestudio.util;

import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import mutestudio.mutestudio.manager.ManagerEntity;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public final class UtilEntity {
    private UtilEntity() {
    }

    public record MobType(EntityType type, int[] amount, String name, double health, double damage, double speed,
                      boolean baby, ConfigurationSection equipment, List<PotionEffect> effects) {
        public static MobType parse(ConfigurationSection s, Logger log) {
            if (s == null) {
                return null;
            }
            EntityType type = Util.entityType(s.getString("type", "ZOMBIE"));
            if (type == null || !type.isAlive() || !type.isSpawnable()) {
                log.warning("Некорректный тип моба '" + s.getString("type") + "' в " + s.getCurrentPath());
                return null;
            }
            List<PotionEffect> effects = new ArrayList<>();
            for (Map<?, ?> map : s.getMapList("effects")) {
                PotionEffectType et = Util.effect(String.valueOf(map.get("type")));
                if (et == null) {
                    continue;
                }
                int amp = map.get("amplifier") == null ? 0 : Integer.parseInt(String.valueOf(map.get("amplifier")));
                effects.add(new PotionEffect(et, PotionEffect.INFINITE_DURATION, amp, false, false));
            }
            return new MobType(type, Util.parseRange(s.get("amount"), 1), s.getString("name"),
                    s.getDouble("health", 0), s.getDouble("damage", 0), s.getDouble("speed", 0),
                    s.getBoolean("baby", false), s.getConfigurationSection("equipment"), effects);
        }

        @SuppressWarnings("unchecked")
        public static List<MobType> parseList(ConfigurationSection parent, String path, Logger log) {
            List<MobType> out = new ArrayList<>();
            if (parent == null) {
                return out;
            }
            int i = 0;
            for (Map<?, ?> map : parent.getMapList(path)) {
                MemoryConfiguration mem = new MemoryConfiguration();
                ConfigurationSection sec = mem.createSection(path + "." + (i++), (Map<String, Object>) map);
                MobType spec = parse(sec, log);
                if (spec != null) {
                    out.add(spec);
                }
            }
            return out;
        }

        public int rollAmount() {
            return Util.between(amount[0], amount[1]);
        }

        public LivingEntity spawn(Location loc, ManagerEntity tracker, String tag) {
            Class<? extends Entity> cls = type.getEntityClass();
            if (cls == null || loc.getWorld() == null) {
                return null;
            }
            Entity spawned = loc.getWorld().spawn(loc, cls, entity -> {
                tracker.track(entity, tag);
                if (!(entity instanceof LivingEntity living)) {
                    return;
                }
                living.setRemoveWhenFarAway(false);
                if (name != null && !name.isBlank()) {
                    living.customName(UtilText.color(name));
                    living.setCustomNameVisible(true);
                }
                if (health > 0) {
                    setAttr(living, Attribute.MAX_HEALTH, health);
                    living.setHealth(Math.min(health, maxHealth(living)));
                }
                if (damage > 0) {
                    setAttr(living, Attribute.ATTACK_DAMAGE, damage);
                }
                if (speed > 0) {
                    setAttr(living, Attribute.MOVEMENT_SPEED, speed);
                }
                setAttr(living, Attribute.FOLLOW_RANGE, 48);
                if (living instanceof Ageable ageable) {
                    if (baby) {
                        ageable.setBaby();
                    } else {
                        ageable.setAdult();
                    }
                }
                EntityEquipment eq = living.getEquipment();
                if (eq != null && equipment != null) {
                    ItemStack helmet = UtilItem.parse(equipment.getConfigurationSection("helmet"));
                    ItemStack chest = UtilItem.parse(equipment.getConfigurationSection("chestplate"));
                    ItemStack legs = UtilItem.parse(equipment.getConfigurationSection("leggings"));
                    ItemStack boots = UtilItem.parse(equipment.getConfigurationSection("boots"));
                    ItemStack main = UtilItem.parse(equipment.getConfigurationSection("main-hand"));
                    ItemStack off = UtilItem.parse(equipment.getConfigurationSection("off-hand"));
                    if (helmet != null) eq.setHelmet(helmet);
                    if (chest != null) eq.setChestplate(chest);
                    if (legs != null) eq.setLeggings(legs);
                    if (boots != null) eq.setBoots(boots);
                    if (main != null) eq.setItemInMainHand(main);
                    if (off != null) eq.setItemInOffHand(off);
                }
                if (eq != null) {
                    eq.setHelmetDropChance(0f);
                    eq.setChestplateDropChance(0f);
                    eq.setLeggingsDropChance(0f);
                    eq.setBootsDropChance(0f);
                    eq.setItemInMainHandDropChance(0f);
                    eq.setItemInOffHandDropChance(0f);
                }
                for (PotionEffect effect : effects) {
                    living.addPotionEffect(effect);
                }
                if (living instanceof Mob mob) {
                    mob.setCanPickupItems(false);
                }
            });
            if (!spawned.isValid()) {
                tracker.untrack(spawned.getUniqueId());
                return null;
            }
            return spawned instanceof LivingEntity le ? le : null;
        }

        public static void setAttr(LivingEntity entity, Attribute attribute, double value) {
            AttributeInstance inst = entity.getAttribute(attribute);
            if (inst != null) {
                inst.setBaseValue(value);
            }
        }

        public static double maxHealth(LivingEntity entity) {
            AttributeInstance inst = entity.getAttribute(Attribute.MAX_HEALTH);
            return inst == null ? 20 : inst.getValue();
        }
    }

    public static record Skin(Type type, String value, String signature, String player) {
        public enum Type {TEXTURE, PLAYER, URL, NONE}

        public static Skin parse(ConfigurationSection s) {
            if (s == null) {
                return new Skin(Type.NONE, null, null, null);
            }
            Type type;
            try {
                type = Type.valueOf(s.getString("type", "TEXTURE").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                type = Type.NONE;
            }
            String value = s.getString("value", "");
            if (type == Type.URL) {
                value = UtilItem.toTextureValue(s.getString("url", ""));
            }
            return new Skin(type, value, s.getString("signature", ""), s.getString("player", ""));
        }

        public ResolvableProfile toProfile(String fallbackName) {
            ResolvableProfile.Builder builder = ResolvableProfile.resolvableProfile();
            switch (type) {
                case PLAYER -> {
                    if (player != null && !player.isBlank()) {
                        builder.name(player);
                    }
                }
                case TEXTURE, URL -> {
                    if (value != null && !value.isBlank()) {
                        String sig = signature == null || signature.isBlank() ? null : signature;
                        builder.addProperty(new ProfileProperty("textures", value, sig));
                    }
                }
                case NONE -> {
                }
            }
            return builder.build();
        }

        public static void applyEquipment(org.bukkit.entity.Mannequin m, ConfigurationSection eq) {
            org.bukkit.inventory.EntityEquipment equipment = m.getEquipment();
            if (eq == null || equipment == null) {
                return;
            }
            org.bukkit.inventory.ItemStack helmet = UtilItem.parse(eq.getConfigurationSection("helmet"));
            org.bukkit.inventory.ItemStack chest = UtilItem.parse(eq.getConfigurationSection("chestplate"));
            org.bukkit.inventory.ItemStack legs = UtilItem.parse(eq.getConfigurationSection("leggings"));
            org.bukkit.inventory.ItemStack boots = UtilItem.parse(eq.getConfigurationSection("boots"));
            org.bukkit.inventory.ItemStack main = UtilItem.parse(eq.getConfigurationSection("main-hand"));
            org.bukkit.inventory.ItemStack off = UtilItem.parse(eq.getConfigurationSection("off-hand"));
            if (helmet != null) equipment.setHelmet(helmet);
            if (chest != null) equipment.setChestplate(chest);
            if (legs != null) equipment.setLeggings(legs);
            if (boots != null) equipment.setBoots(boots);
            if (main != null) equipment.setItemInMainHand(main);
            if (off != null) equipment.setItemInOffHand(off);
        }

        public static org.bukkit.entity.Mannequin spawn(org.bukkit.Location loc, Skin skin, String name, String description,
                                                        double scale, java.util.function.Consumer<org.bukkit.entity.Mannequin> extra) {
            return loc.getWorld().spawn(loc, org.bukkit.entity.Mannequin.class, m -> {
                m.setPersistent(false);
                m.setProfile(skin.toProfile(UtilText.plain(UtilText.color(name))));
                m.customName(UtilText.color(name));
                m.setCustomNameVisible(true);
                m.setDescription(description == null || description.isBlank() ? null : UtilText.color(description));
                m.setSilent(true);
                m.setCollidable(false);
                m.setRemoveWhenFarAway(false);
                if (scale > 0 && scale != 1.0) {
                    MobType.setAttr(m, org.bukkit.attribute.Attribute.SCALE, scale);
                }
                m.setRotation(loc.getYaw(), loc.getPitch());
                m.setBodyYaw(loc.getYaw());
                if (extra != null) {
                    extra.accept(m);
                }
            });
        }
    }
}
