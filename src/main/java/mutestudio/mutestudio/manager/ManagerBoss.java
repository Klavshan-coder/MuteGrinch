package mutestudio.mutestudio.manager;

import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.config.Config.ConfigFile;
import mutestudio.mutestudio.config.MessageConfig;
import mutestudio.mutestudio.model.ModelPhase;
import mutestudio.mutestudio.util.UtilEntity;
import mutestudio.mutestudio.util.UtilEffects;
import mutestudio.mutestudio.util.UtilItem;
import mutestudio.mutestudio.util.Util;
import mutestudio.mutestudio.util.UtilText;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class ManagerBoss {
    public enum Animation {RISE, FALL, LIGHTNING, NONE}

    private final MuteGrinch plugin;
    private final ManagerFight fight;
    private final ConfigurationSection cfg;
    private final ConfigurationSection abilities;
    private final Location spawn;
    private final double arenaRadius;
    private final List<ModelPhase> phases;

    private UUID entityId;
    private final double maxHealth;
    private double health;
    private int phaseIndex;
    private long tick;
    private long nextAttack;
    private long nextAbility;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Set<UUID> summoned = new HashSet<>();
    private final Set<UUID> extras = new HashSet<>();
    private final Map<UUID, Double> damage = new HashMap<>();
    private UUID lastHit;
    private boolean enraged;
    private boolean dying;

    private Animation animation = Animation.NONE;
    private long animStart;
    private long animLength;
    private boolean appeared;
    private Runnable onAppear;

    private long busyUntil;
    private long invulnerableUntil;
    private long lastDamageTick;
    private UUID targetId;
    private long nextRetarget;

    private ConfigurationSection blizzard;
    private long blizzardUntil;

    private ConfigurationSection leap;
    private long leapStart;
    private long leapUntil;
    private boolean leapLanded = true;

    private ConfigurationSection charge;
    private Vector chargeDir;
    private long chargeUntil;
    private final Set<UUID> chargeHit = new HashSet<>();

    private ConfigurationSection heal;
    private long healUntil;
    private double healTaken;

    private final List<Wave> waves = new ArrayList<>();

    private long lastDamageWarn;

    private record Wave(ConfigurationSection s, Location center, long start, double speed, double max, Set<UUID> hit) {
    }

    public ManagerBoss(MuteGrinch plugin, ManagerFight fight, Location spawn, double arenaRadius, int players) {
        this.plugin = plugin;
        this.fight = fight;
        this.cfg = plugin.configs().get(ConfigFile.BOSS);
        ConfigurationSection ab = plugin.configs().get(ConfigFile.BOSS_ABILITIES).getConfigurationSection("abilities");
        this.abilities = ab != null ? ab : new MemoryConfiguration();
        this.spawn = spawn;
        this.arenaRadius = arenaRadius;
        this.phases = ModelPhase.parseAll(cfg.getConfigurationSection("phases"));
        double hp = Math.max(1, cfg.getDouble("health.base", 1500));
        hp += Math.max(0, players - 1) * Math.max(0, cfg.getDouble("health.per-player", 0));
        double cap = cfg.getDouble("health.max", 0);
        if (cap > 0) {
            hp = Math.min(hp, cap);
        }
        this.maxHealth = hp;
        this.health = hp;
    }

    private MessageConfig texts() {
        return fight.texts();
    }

    public void spawn(Animation anim, Runnable onAppear) {
        this.animation = anim;
        this.onAppear = onAppear;
        ConfigurationSection intro = fight.config().getConfigurationSection("intro");
        Location at = spawn.clone();
        if (anim == Animation.RISE) {
            at.subtract(0, intro == null ? 3 : intro.getDouble("rise-depth", 3), 0);
        } else if (anim == Animation.FALL) {
            at.add(0, intro == null ? 18 : intro.getDouble("fall-height", 18), 0);
        }
        Mannequin m = spawnEntity(at, anim != Animation.RISE);
        entityId = m.getUniqueId();
        animStart = tick;
        animLength = switch (anim) {
            case RISE -> Math.max(10, intro == null ? 50 : intro.getInt("rise-ticks", 50));
            case FALL -> 100;
            default -> 0;
        };
        if (anim == Animation.LIGHTNING) {
            int strikes = intro == null ? 3 : Math.max(1, intro.getInt("lightning-strikes", 3));
            for (int i = 0; i < strikes; i++) {
                fight.runLater(i * 4L + 1, () -> spawn.getWorld().strikeLightningEffect(spawn.clone().add(
                        Util.between(-1.5, 1.5), 0, Util.between(-1.5, 1.5))));
            }
        }
        if (anim == Animation.LIGHTNING || anim == Animation.NONE) {
            appear(m);
        }
    }

    private Mannequin spawnEntity(Location at, boolean gravity) {
        UtilEntity.Skin skin = UtilEntity.Skin.parse(cfg.getConfigurationSection("appearance.skin"));
        Mannequin m = UtilEntity.Skin.spawn(at, skin, cfg.getString("appearance.name", "&#FF5555Гринч"),
                cfg.getString("appearance.description", ""), cfg.getDouble("appearance.scale", 1.4), mannequin -> {
                    plugin.tracker().track(mannequin, "boss");
                    mannequin.setInvulnerable(false);
                    mannequin.setImmovable(false);
                    mannequin.setGravity(gravity);
                    mannequin.setSilent(true);
                    mannequin.setGlowing(cfg.getBoolean("appearance.glowing", true));
                    UtilEntity.Skin.applyEquipment(mannequin, cfg.getConfigurationSection("appearance.equipment"));
                });
        return m;
    }

    private void appear(Mannequin m) {
        appeared = true;
        m.setGravity(true);
        UtilEffects.spawn(UtilEffects.particles(cfg, "effects.spawn-particles"), m.getLocation().add(0, 1, 0));
        UtilEffects.play(UtilEffects.sounds(cfg, "effects.spawn-sounds"), m.getLocation());
        nextAbility = tick + Math.max(40, (long) (cfg.getDouble("combat.first-ability-seconds", 4) * 20));
        lastDamageTick = tick;
        if (onAppear != null) {
            onAppear.run();
        }
    }

    public boolean appeared() {
        return appeared;
    }

    public Mannequin entity() {
        if (entityId == null) {
            return null;
        }
        Entity e = Bukkit.getEntity(entityId);
        return e instanceof Mannequin m && m.isValid() ? m : null;
    }

    public boolean isBoss(UUID id) {
        return id.equals(entityId);
    }

    public boolean isSummoned(UUID id) {
        return summoned.contains(id);
    }

    public void onSummonDeath(UUID id) {
        summoned.remove(id);
        plugin.tracker().untrack(id);
    }

    public double health() {
        return health;
    }

    public double maxHealth() {
        return maxHealth;
    }

    public ModelPhase phase() {
        return phases.isEmpty() ? null : phases.get(phaseIndex);
    }

    public int phaseNumber() {
        return phaseIndex + 1;
    }

    public int phaseCount() {
        return Math.max(1, phases.size());
    }

    public String phaseName() {
        ModelPhase p = phase();
        return p == null ? "" : p.displayName();
    }

    public Map<UUID, Double> damageMap() {
        return damage;
    }

    public UUID lastHit() {
        return lastHit;
    }

    public boolean enraged() {
        return enraged;
    }

    public boolean invulnerable() {
        return !appeared || dying || tick < invulnerableUntil;
    }

    public boolean channeling() {
        return tick < healUntil;
    }

    private double damageMultiplier() {
        ModelPhase p = phase();
        double base = p == null ? 1 : p.damageMultiplier();
        int extraPlayers = Math.max(0, fight.alivePlayers().size() - 1);
        base *= 1 + extraPlayers * cfg.getDouble("combat.damage-per-player-percent", 0) / 100.0;
        return enraged ? base * fight.config().getDouble("enrage.damage-multiplier", 1.5) : base;
    }

    private double speedMultiplier() {
        ModelPhase p = phase();
        double base = p == null ? 1 : p.speedMultiplier();
        return enraged ? base * fight.config().getDouble("enrage.speed-multiplier", 1.2) : base;
    }

    public void enrage() {
        if (enraged || dying) {
            return;
        }
        enraged = true;
        nextAbility = Math.min(nextAbility, tick + 20);
        Mannequin m = entity();
        if (m != null) {
            UtilEffects.play(UtilEffects.sounds(fight.config(), "enrage.sounds"), m.getLocation());
            UtilEffects.spawn(UtilEffects.particles(fight.config(), "enrage.particles"), m.getLocation().add(0, 1, 0));
        }
    }

    private long abilityInterval() {
        ModelPhase p = phase();
        double mult = p == null ? 1 : p.abilityIntervalMultiplier();
        if (enraged) {
            mult *= fight.config().getDouble("enrage.ability-interval-multiplier", 0.7);
        }
        return Math.max(20, (long) (cfg.getDouble("combat.ability-interval-seconds", 7) * 20 * mult));
    }

    public void tick() {
        tick++;
        Mannequin m = entity();
        if (m == null) {
            if (dying) {
                return;
            }
            if (spawn.isChunkLoaded()) {
                respawnLost();
            }
            return;
        }
        if (!appeared) {
            animate(m);
            return;
        }
        if (dying) {
            if (tick % 4 == 0) {
                UtilEffects.spawn(UtilEffects.particles(cfg, "effects.death-particles"), m.getLocation().add(0, 1, 0));
            }
            return;
        }
        leash(m);
        regen();
        if (tick % 20 == 0) {
            ModelPhase p = phase();
            ConfigurationSection ps = p == null ? null : p.section();
            if (ps != null && ps.isSet("ambient-particles")) {
                UtilEffects.spawn(UtilEffects.particles(ps, "ambient-particles"), m.getLocation().add(0, 1.2, 0));
            } else {
                UtilEffects.spawn(UtilEffects.particles(cfg, "effects.ambient-particles"), m.getLocation().add(0, 1.2, 0));
            }
            if (enraged) {
                UtilEffects.spawn(UtilEffects.particles(fight.config(), "enrage.particles"), m.getLocation().add(0, 1.2, 0));
            }
            retargetSummons();
        }
        if (tick < chargeUntil) {
            chargeTick(m);
        } else if (tick < leapUntil) {
            leapTick(m);
        } else if (tick < healUntil) {
            healTick(m);
        } else if (tick < busyUntil) {
            m.setVelocity(new Vector(0, m.getVelocity().getY(), 0));
        } else {
            Player target = target(m);
            if (target != null) {
                move(m, target);
                melee(m, target);
            }
            if (tick >= nextAbility) {
                nextAbility = tick + abilityInterval();
                castRandom(m);
            }
        }
        if (tick < blizzardUntil && tick % 10 == 0) {
            blizzardTick(m);
        }
        if (!waves.isEmpty()) {
            wavesTick();
        }
    }

    private void respawnLost() {
        Mannequin m = spawnEntity(spawn.clone(), true);
        entityId = m.getUniqueId();
        if (!appeared) {
            appear(m);
        }
    }

    private void animate(Mannequin m) {
        long t = tick - animStart;
        if (animation == Animation.RISE) {
            double depth = fight.config().getDouble("intro.rise-depth", 3);
            double progress = Math.min(1.0, (double) t / animLength);
            Location l = spawn.clone().subtract(0, depth * (1 - progress), 0);
            m.teleport(l);
            if (t % 3 == 0) {
                m.getWorld().spawnParticle(Particle.BLOCK, spawn.clone().add(0, 0.1, 0), 25, 0.7, 0.1, 0.7, 0,
                        spawn.clone().subtract(0, 1, 0).getBlock().getBlockData());
                UtilEffects.play(UtilEffects.sounds(fight.config(), "intro.rise-sounds"), spawn);
            }
            if (progress >= 1.0) {
                appear(m);
            }
        } else if (animation == Animation.FALL) {
            m.getWorld().spawnParticle(Particle.CLOUD, m.getLocation(), 4, 0.3, 0.3, 0.3, 0.01);
            if ((t > 5 && m.isOnGround()) || t >= animLength) {
                if (!m.isOnGround()) {
                    m.teleport(spawn);
                }
                Location c = m.getLocation();
                c.getWorld().spawnParticle(Particle.EXPLOSION, c, 4, 1.2, 0.2, 1.2, 0, null, true);
                ring(c, 5, Color.WHITE);
                UtilEffects.play(UtilEffects.sounds(fight.config(), "intro.land-sounds"), c);
                for (Player p : fight.alivePlayers()) {
                    if (p.getWorld().equals(c.getWorld()) && p.getLocation().distanceSquared(c) < 36) {
                        push(p, c, 1.0, 0.5);
                    }
                }
                appear(m);
            }
        } else {
            appear(m);
        }
    }

    private void leash(Mannequin m) {
        boolean out = m.getLocation().getY() < spawn.getWorld().getMinHeight() + 2
                || !m.getWorld().equals(spawn.getWorld())
                || m.getLocation().distanceSquared(spawn) > arenaRadius * arenaRadius;
        if (!out) {
            return;
        }
        m.teleport(spawn);
        chargeUntil = 0;
        leapUntil = 0;
        UtilEffects.spawn(UtilEffects.particles(cfg, "effects.spawn-particles"), spawn.clone().add(0, 1, 0));
        double healPct = cfg.getDouble("leash.heal-percent", 0);
        if (healPct > 0) {
            heal(maxHealth * healPct / 100.0);
        }
    }

    private void regen() {
        double after = cfg.getDouble("regeneration.after-seconds", 0);
        double pct = cfg.getDouble("regeneration.percent-per-second", 0);
        if (after <= 0 || pct <= 0 || tick % 20 != 0 || tick - lastDamageTick < after * 20 || health >= maxHealth) {
            return;
        }
        heal(maxHealth * pct / 100.0);
        Mannequin m = entity();
        if (m != null) {
            m.getWorld().spawnParticle(Particle.HEART, m.getLocation().add(0, 2.2, 0), 2, 0.4, 0.3, 0.4, 0);
        }
    }

    private void heal(double amount) {
        health = Math.min(maxHealth, health + amount);
        fight.onBossHealthChanged();
    }

    private Player target(Mannequin m) {
        Player current = targetId == null ? null : Bukkit.getPlayer(targetId);
        boolean valid = current != null && fight.isAlive(current.getUniqueId()) && !current.isDead()
                && current.getWorld().equals(m.getWorld());
        if (valid && tick < nextRetarget) {
            return current;
        }
        nextRetarget = tick + Math.max(10, (long) (cfg.getDouble("targeting.retarget-seconds", 4) * 20));
        List<Player> list = new ArrayList<>();
        for (Player p : fight.alivePlayers()) {
            if (p.getWorld().equals(m.getWorld()) && !p.isDead()
                    && p.getGameMode() != org.bukkit.GameMode.SPECTATOR && p.getGameMode() != org.bukkit.GameMode.CREATIVE) {
                list.add(p);
            }
        }
        if (list.isEmpty()) {
            targetId = null;
            return null;
        }
        String mode = cfg.getString("targeting.mode", "NEAREST").toUpperCase(Locale.ROOT);
        Player pick = switch (mode) {
            case "RANDOM" -> Util.pick(list);
            case "TOP_DAMAGER" -> list.stream().max((a, b) -> Double.compare(damage.getOrDefault(a.getUniqueId(), 0.0),
                    damage.getOrDefault(b.getUniqueId(), 0.0))).orElse(null);
            case "WEAKEST" -> list.stream().min((a, b) -> Double.compare(a.getHealth(), b.getHealth())).orElse(null);
            case "FARTHEST" -> list.stream().max((a, b) -> Double.compare(a.getLocation().distanceSquared(m.getLocation()),
                    b.getLocation().distanceSquared(m.getLocation()))).orElse(null);
            default -> list.stream().min((a, b) -> Double.compare(a.getLocation().distanceSquared(m.getLocation()),
                    b.getLocation().distanceSquared(m.getLocation()))).orElse(null);
        };
        targetId = pick == null ? null : pick.getUniqueId();
        return pick;
    }

    private void face(Mannequin m, Location to) {
        float[] rot = Util.lookAt(m.getEyeLocation(), to);
        m.setRotation(rot[0], rot[1]);
        m.setBodyYaw(rot[0]);
    }

    private void move(Mannequin m, Player target) {
        Location from = m.getLocation();
        face(m, target.getEyeLocation());
        Vector dir = target.getLocation().toVector().subtract(from.toVector()).setY(0);
        double dist = dir.length();
        double y = m.getVelocity().getY();
        double range = cfg.getDouble("combat.attack-range", 2.6);
        if (dist < range * 0.7 || dist < 0.01) {
            m.setVelocity(new Vector(0, y, 0));
            return;
        }
        double speed = cfg.getDouble("movement.speed", 0.28) * speedMultiplier();
        dir.normalize().multiply(speed);
        if (m.isOnGround()) {
            Block ahead = from.clone().add(dir.clone().normalize().multiply(0.9)).getBlock();
            if (ahead.getType().isSolid() && !ahead.getRelative(BlockFace.UP).getType().isSolid()) {
                y = cfg.getDouble("movement.jump-strength", 0.5);
            }
        }
        m.setVelocity(new Vector(dir.getX(), y, dir.getZ()));
    }

    private void melee(Mannequin m, Player target) {
        double range = cfg.getDouble("combat.attack-range", 2.6);
        if (tick < nextAttack || target.getLocation().distanceSquared(m.getLocation()) > range * range) {
            return;
        }
        nextAttack = tick + Math.max(5, cfg.getInt("combat.attack-cooldown-ticks", 20));
        m.swingMainHand();
        hurt(target, cfg.getDouble("combat.damage", 6) * damageMultiplier(), m);
        push(target, m.getLocation(), cfg.getDouble("combat.knockback", 0.6), 0.3);
        UtilEffects.play(UtilEffects.sounds(cfg, "effects.attack-sounds"), m.getLocation());
        double crit = cfg.getDouble("combat.slowness-on-hit-ticks", 0);
        if (crit > 0) {
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, (int) crit, 0, false, true, true));
        }
    }

    private void hurt(Player p, double amount, Entity source) {
        if (amount <= 0 || !fight.isAlive(p.getUniqueId())) {
            return;
        }
        if (source != null) {
            p.damage(amount, source);
        } else {
            p.damage(amount);
        }
    }

    private static void push(Player p, Location from, double strength, double up) {
        if (strength <= 0) {
            return;
        }
        Vector v = p.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (v.lengthSquared() < 0.01) {
            v = new Vector(Util.between(-1.0, 1.0), 0, Util.between(-1.0, 1.0));
        }
        p.setVelocity(v.normalize().multiply(strength).setY(up));
    }

    private ConfigurationSection ability(String id) {
        return abilities.getConfigurationSection(id);
    }

    private String type(ConfigurationSection s) {
        return s.getString("type", s.getName()).toUpperCase(Locale.ROOT).replace('-', '_');
    }

    private void castRandom(Mannequin m) {
        ModelPhase p = phase();
        if (p == null || p.abilities().isEmpty()) {
            return;
        }
        int alive = fight.alivePlayers().size();
        List<ConfigurationSection> pool = new ArrayList<>();
        for (String id : p.abilities()) {
            ConfigurationSection s = ability(id);
            if (s == null || !s.getBoolean("enabled", true)) {
                continue;
            }
            if (tick < cooldowns.getOrDefault(id, 0L) || alive < s.getInt("min-players", 1)) {
                continue;
            }
            double minHp = s.getDouble("max-boss-health-percent", 100);
            if (health / maxHealth * 100 > minHp) {
                continue;
            }
            pool.add(s);
        }
        ConfigurationSection chosen = Util.weighted(pool, s -> Math.max(0.01, s.getDouble("weight", 10)));
        if (chosen != null) {
            cast(m, chosen.getName());
        }
    }

    public boolean cast(String id) {
        Mannequin m = entity();
        return m != null && appeared && !dying && cast(m, id);
    }

    private boolean cast(Mannequin m, String id) {
        ConfigurationSection s = ability(id);
        if (s == null) {
            plugin.getLogger().warning("boss/abilities.yml: способность '" + id + "' не найдена");
            return false;
        }
        cooldowns.put(id, tick + (long) (s.getDouble("cooldown-seconds", 10) * 20));
        UtilEffects.play(UtilEffects.sounds(s, "cast-sounds"), m.getLocation());
        UtilEffects.spawn(UtilEffects.particles(s, "cast-particles"), m.getLocation().add(0, 1, 0));
        switch (type(s)) {
            case "SUMMON" -> summon(m, s);
            case "BLIZZARD" -> {
                blizzard = s;
                blizzardUntil = tick + Math.max(20, s.getInt("duration-ticks", 120));
            }
            case "SLAM" -> slam(m, s);
            case "BARRAGE" -> barrage(s, id);
            case "LEAP" -> leap(m, s);
            case "GIFT_BOMB" -> giftBombs(s);
            case "PULL" -> pull(m, s);
            case "TELEPORT" -> teleport(m, s);
            case "ICICLE_RAIN" -> icicles(s);
            case "HEAL" -> {
                heal = s;
                healUntil = tick + Math.max(20, s.getInt("duration-ticks", 80));
                healTaken = 0;
            }
            case "CHARGE" -> chargeStart(m, s);
            case "SHOCKWAVE" -> shockwave(m, s);
            default -> plugin.getLogger().warning("boss/abilities.yml: неизвестный type у '" + id + "': " + type(s));
        }
        return true;
    }

    private void summon(Mannequin m, ConfigurationSection s) {
        List<UtilEntity.MobType> mobs = UtilEntity.MobType.parseList(s, "mobs", plugin.getLogger());
        if (mobs.isEmpty()) {
            return;
        }
        summoned.removeIf(id -> Bukkit.getEntity(id) == null || Bukkit.getEntity(id).isDead());
        int maxAlive = s.getInt("max-alive", 12);
        int count = Util.rollRange(s.get("count"), 3) + (int) Math.round(s.getDouble("count-per-player", 0)
                * Math.max(0, fight.alivePlayers().size() - 1));
        double radius = s.getDouble("radius", 6);
        for (int i = 0; i < count && summoned.size() < maxAlive; i++) {
            Location loc = Util.safeSurfaceNear(m.getLocation(), radius, 8);
            if (loc == null) {
                loc = m.getLocation();
            }
            LivingEntity mob = Util.pick(mobs).spawn(loc, plugin.tracker(), "boss_minion");
            if (mob == null) {
                continue;
            }
            summoned.add(mob.getUniqueId());
            UtilEffects.spawn(UtilEffects.particles(s, "spawn-particles"), loc.clone().add(0, 1, 0));
            if (mob instanceof Mob ai) {
                Player t = Util.pick(fight.alivePlayers());
                if (t != null) {
                    ai.setTarget(t);
                }
            }
        }
    }

    private void retargetSummons() {
        List<Player> targets = fight.alivePlayers();
        if (targets.isEmpty()) {
            return;
        }
        for (UUID id : summoned) {
            if (Bukkit.getEntity(id) instanceof Mob mob) {
                LivingEntity t = mob.getTarget();
                if (!(t instanceof Player p) || !fight.isAlive(p.getUniqueId())) {
                    mob.setTarget(Util.pick(targets));
                }
            }
        }
    }

    private void blizzardTick(Mannequin m) {
        ConfigurationSection s = blizzard;
        if (s == null) {
            return;
        }
        double radius = s.getDouble("radius", 12);
        int level = Math.max(1, s.getInt("slowness-level", 2));
        double dps = s.getDouble("damage-per-second", 1.0);
        int freeze = s.getInt("freeze-ticks", 0);
        Location center = m.getLocation();
        center.getWorld().spawnParticle(Particle.SNOWFLAKE, center.clone().add(0, 2, 0),
                s.getInt("particle-count", 150), radius / 2, 2, radius / 2, 0.05, null, true);
        for (Player p : fight.alivePlayers()) {
            if (!p.getWorld().equals(center.getWorld()) || p.getLocation().distanceSquared(center) > radius * radius) {
                continue;
            }
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, level - 1, false, true, true));
            if (freeze > 0) {
                p.setFreezeTicks(Math.min(p.getMaxFreezeTicks() + 40, p.getFreezeTicks() + freeze));
            }
            if (dps > 0) {
                hurt(p, dps / 2.0 * damageMultiplier(), m);
            }
            p.getWorld().spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 1, 0), 15, 0.6, 0.8, 0.6, 0.02);
        }
    }

    private void slam(Mannequin m, ConfigurationSection s) {
        double radius = s.getDouble("radius", 6);
        int warmup = Math.max(0, s.getInt("warmup-ticks", 25));
        Color color = color(s, "ring-color", Color.fromRGB(0xFF5555));
        busyUntil = tick + warmup + 10;
        if (s.getBoolean("jump", true)) {
            m.setVelocity(new Vector(0, 0.8, 0));
        }
        for (int t = 0; t < warmup; t += 5) {
            fight.runLater(t + 1, () -> {
                Mannequin e = entity();
                if (e != null) {
                    ring(e.getLocation(), radius, color);
                }
            });
        }
        fight.runLater(warmup + 1, () -> {
            Mannequin e = entity();
            if (e == null || dying) {
                return;
            }
            Location c = e.getLocation();
            e.swingMainHand();
            c.getWorld().spawnParticle(Particle.EXPLOSION, c, 6, radius / 3, 0.3, radius / 3, 0, null, true);
            UtilEffects.spawn(UtilEffects.particles(s, "impact-particles"), c.clone().add(0, 0.3, 0));
            UtilEffects.play(UtilEffects.sounds(s, "impact-sounds"), c);
            double dmg = s.getDouble("damage", 10) * damageMultiplier();
            for (Player p : fight.alivePlayers()) {
                if (p.getWorld().equals(c.getWorld()) && p.getLocation().distanceSquared(c) <= radius * radius) {
                    hurt(p, dmg, e);
                    push(p, c, s.getDouble("knockback", 1.4), 0.6);
                }
            }
        });
    }

    private void barrage(ConfigurationSection s, String id) {
        int count = Math.max(1, s.getInt("waves", 3));
        int perTarget = Math.max(1, s.getInt("per-target", 2));
        double speed = s.getDouble("speed", 1.6);
        double spread = s.getDouble("spread", 0.08);
        double range = s.getDouble("range", 40);
        long delay = Math.max(2, s.getInt("wave-delay-ticks", 8));
        busyUntil = tick + delay * count;
        for (int w = 0; w < count; w++) {
            fight.runLater(w * delay + 1, () -> {
                Mannequin e = entity();
                if (e == null || dying) {
                    return;
                }
                e.swingMainHand();
                UtilEffects.play(UtilEffects.sounds(s, "throw-sounds"), e.getLocation());
                for (Player p : fight.alivePlayers()) {
                    if (!p.getWorld().equals(e.getWorld()) || p.getLocation().distanceSquared(e.getLocation()) > range * range) {
                        continue;
                    }
                    face(e, p.getEyeLocation());
                    for (int k = 0; k < perTarget; k++) {
                        Vector dir = p.getEyeLocation().toVector().subtract(e.getEyeLocation().toVector()).normalize();
                        dir.add(new Vector(Util.between(-spread, spread), Util.between(-spread, spread) + 0.05,
                                Util.between(-spread, spread))).normalize().multiply(speed);
                        Snowball ball = e.launchProjectile(Snowball.class, dir);
                        ball.setPersistent(false);
                        ball.getPersistentDataContainer().set(Util.TEMP, PersistentDataType.STRING, "boss_snowball:" + id);
                    }
                }
            });
        }
    }

    public void onSnowballHit(Player player, String abilityId) {
        ConfigurationSection s = ability(abilityId);
        Mannequin m = entity();
        if (s == null || m == null || !fight.isAlive(player.getUniqueId())) {
            return;
        }
        hurt(player, s.getDouble("damage", 2.0) * damageMultiplier(), m);
        int slow = s.getInt("slowness-ticks", 30);
        if (slow > 0) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, slow, 0, false, true, true));
        }
        int freeze = s.getInt("freeze-ticks", 0);
        if (freeze > 0) {
            player.setFreezeTicks(Math.min(player.getMaxFreezeTicks() + 40, player.getFreezeTicks() + freeze));
        }
        UtilEffects.spawn(UtilEffects.particles(s, "hit-particles"), player.getLocation().add(0, 1.2, 0));
    }

    private void leap(Mannequin m, ConfigurationSection s) {
        Player far = null;
        double best = -1;
        for (Player p : fight.alivePlayers()) {
            if (!p.getWorld().equals(m.getWorld())) {
                continue;
            }
            double d = p.getLocation().distanceSquared(m.getLocation());
            if (d > best) {
                best = d;
                far = p;
            }
        }
        double min = s.getDouble("min-distance", 6);
        if (far == null || best < min * min) {
            return;
        }
        Location target = far.getLocation();
        Vector d = target.toVector().subtract(m.getLocation().toVector());
        double flight = 10.5;
        m.setVelocity(new Vector(d.getX() / flight, s.getDouble("height", 1.1), d.getZ() / flight));
        leap = s;
        leapStart = tick;
        leapUntil = tick + 60;
        leapLanded = false;
        ring(target, s.getDouble("radius", 4), color(s, "ring-color", Color.fromRGB(0xFF5555)));
    }

    private void leapTick(Mannequin m) {
        m.getWorld().spawnParticle(Particle.CLOUD, m.getLocation(), 3, 0.2, 0.1, 0.2, 0.01);
        if (leapLanded || tick - leapStart < 6 || !m.isOnGround()) {
            return;
        }
        leapLanded = true;
        leapUntil = tick;
        ConfigurationSection s = leap;
        double radius = s.getDouble("radius", 4);
        Location c = m.getLocation();
        c.getWorld().spawnParticle(Particle.EXPLOSION, c, 3, 1, 0.2, 1, 0, null, true);
        ring(c, radius, color(s, "ring-color", Color.fromRGB(0xFF5555)));
        UtilEffects.play(UtilEffects.sounds(s, "land-sounds"), c);
        UtilEffects.spawn(UtilEffects.particles(s, "land-particles"), c.clone().add(0, 0.3, 0));
        for (Player p : fight.alivePlayers()) {
            if (p.getWorld().equals(c.getWorld()) && p.getLocation().distanceSquared(c) <= radius * radius) {
                hurt(p, s.getDouble("damage", 6) * damageMultiplier(), m);
                push(p, c, s.getDouble("knockback", 0.9), 0.5);
            }
        }
    }

    private void giftBombs(ConfigurationSection s) {
        List<Player> targets = fight.alivePlayers();
        if (targets.isEmpty()) {
            return;
        }
        int count = Math.max(1, s.getInt("count", 4) + (int) Math.round(s.getDouble("count-per-player", 0)
                * Math.max(0, targets.size() - 1)));
        int fuse = Math.max(20, s.getInt("fuse-ticks", 50));
        double radius = s.getDouble("radius", 3.5);
        double scatter = s.getDouble("scatter", 2.0);
        Color color = color(s, "ring-color", Color.fromRGB(0xFF5555));
        ItemStack look = UtilItem.parse(s.getConfigurationSection("item"));
        if (look == null) {
            look = new ItemStack(Material.RED_SHULKER_BOX);
        }
        for (int i = 0; i < count; i++) {
            Player t = targets.get(i % targets.size());
            Location base = t.getLocation().clone().add(Util.between(-scatter, scatter), 0, Util.between(-scatter, scatter));
            Location ground = Util.surfaceAt(base.getWorld(), base.getBlockX(), base.getBlockZ(), base.getBlockY() - 4, base.getBlockY() + 3);
            Location at = ground != null ? ground : base;
            ItemStack item = look.clone();
            ItemDisplay bomb = at.getWorld().spawn(at.clone().add(0, 0.5, 0), ItemDisplay.class, d -> {
                plugin.tracker().track(d, "boss_fx");
                d.setItemStack(item);
                d.setGlowing(true);
                d.setPersistent(false);
            });
            UUID bombId = bomb.getUniqueId();
            extras.add(bombId);
            for (int t2 = 0; t2 < fuse; t2 += 10) {
                final int left = fuse - t2;
                fight.runLater(t2 + 1, () -> {
                    ring(at, radius, color);
                    at.getWorld().spawnParticle(left <= 20 ? Particle.FLAME : Particle.SMOKE, at.clone().add(0, 1, 0), 6, 0.2, 0.2, 0.2, 0.01);
                    UtilEffects.play(UtilEffects.sounds(s, "tick-sounds"), at);
                });
            }
            fight.runLater(fuse, () -> {
                plugin.tracker().remove(bombId);
                extras.remove(bombId);
                if (dying) {
                    return;
                }
                Mannequin e = entity();
                at.getWorld().spawnParticle(Particle.EXPLOSION, at.clone().add(0, 0.5, 0), 2, 0.3, 0.3, 0.3, 0, null, true);
                UtilEffects.spawn(UtilEffects.particles(s, "explode-particles"), at.clone().add(0, 0.5, 0));
                UtilEffects.play(UtilEffects.sounds(s, "explode-sounds"), at);
                for (Player p : fight.alivePlayers()) {
                    if (p.getWorld().equals(at.getWorld()) && p.getLocation().distanceSquared(at) <= radius * radius) {
                        hurt(p, s.getDouble("damage", 8) * damageMultiplier(), e);
                        push(p, at, s.getDouble("knockback", 1.0), 0.6);
                    }
                }
            });
        }
    }

    private void pull(Mannequin m, ConfigurationSection s) {
        double radius = s.getDouble("radius", 14);
        int warmup = Math.max(0, s.getInt("warmup-ticks", 30));
        double strength = s.getDouble("strength", 1.6);
        busyUntil = tick + warmup + 20;
        for (int t = 0; t < warmup; t += 2) {
            final int step = t;
            fight.runLater(t + 1, () -> {
                Mannequin e = entity();
                if (e == null) {
                    return;
                }
                Location c = e.getLocation().add(0, 1, 0);
                double r = radius * (1 - (double) step / Math.max(1, warmup));
                for (int i = 0; i < 12; i++) {
                    double a = (Math.PI * 2 * i / 12) + step * 0.3;
                    c.getWorld().spawnParticle(Particle.SNOWFLAKE, c.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), 1, 0, 0, 0, 0, null, true);
                }
            });
        }
        fight.runLater(warmup + 1, () -> {
            Mannequin e = entity();
            if (e == null || dying) {
                return;
            }
            Location c = e.getLocation();
            UtilEffects.play(UtilEffects.sounds(s, "pull-sounds"), c);
            for (Player p : fight.alivePlayers()) {
                if (!p.getWorld().equals(c.getWorld()) || p.getLocation().distanceSquared(c) > radius * radius) {
                    continue;
                }
                Vector v = c.toVector().subtract(p.getLocation().toVector());
                double dist = v.length();
                if (dist > 0.5) {
                    p.setVelocity(v.normalize().multiply(Math.min(strength, dist * 0.35)).setY(0.35));
                }
                hurt(p, s.getDouble("damage", 3) * damageMultiplier(), e);
                int slow = s.getInt("slowness-ticks", 40);
                if (slow > 0) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, slow, 1, false, true, true));
                }
            }
        });
    }

    private void teleport(Mannequin m, ConfigurationSection s) {
        List<Player> list = fight.alivePlayers();
        list.removeIf(p -> !p.getWorld().equals(m.getWorld()));
        if (list.isEmpty()) {
            return;
        }
        String mode = s.getString("target", "RANDOM").toUpperCase(Locale.ROOT);
        Player t = switch (mode) {
            case "TOP_DAMAGER" -> list.stream().max((a, b) -> Double.compare(damage.getOrDefault(a.getUniqueId(), 0.0),
                    damage.getOrDefault(b.getUniqueId(), 0.0))).orElse(null);
            case "FARTHEST" -> list.stream().max((a, b) -> Double.compare(a.getLocation().distanceSquared(m.getLocation()),
                    b.getLocation().distanceSquared(m.getLocation()))).orElse(null);
            default -> Util.pick(list);
        };
        if (t == null) {
            return;
        }
        int delay = Math.max(0, s.getInt("delay-ticks", 15));
        UtilEffects.spawn(UtilEffects.particles(s, "vanish-particles"), m.getLocation().add(0, 1, 0));
        fight.runLater(delay + 1, () -> {
            Mannequin e = entity();
            if (e == null || dying || !t.isOnline() || !fight.isAlive(t.getUniqueId())) {
                return;
            }
            Vector back = t.getLocation().getDirection().setY(0);
            if (back.lengthSquared() < 0.01) {
                back = new Vector(0, 0, 1);
            }
            Location to = t.getLocation().clone().subtract(back.normalize().multiply(s.getDouble("behind-distance", 2)));
            to.setY(t.getLocation().getY());
            if (to.getBlock().getType().isSolid()) {
                to = t.getLocation().clone();
            }
            UtilEffects.spawn(UtilEffects.particles(s, "vanish-particles"), e.getLocation().add(0, 1, 0));
            e.teleport(to);
            face(e, t.getEyeLocation());
            UtilEffects.spawn(UtilEffects.particles(s, "appear-particles"), to.clone().add(0, 1, 0));
            UtilEffects.play(UtilEffects.sounds(s, "appear-sounds"), to);
            e.swingMainHand();
            hurt(t, s.getDouble("damage", 6) * damageMultiplier(), e);
            int blind = s.getInt("blindness-ticks", 0);
            if (blind > 0) {
                t.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, blind, 0, false, false, true));
            }
            nextAttack = tick + 10;
        });
    }

    private void icicles(ConfigurationSection s) {
        List<Player> targets = fight.alivePlayers();
        if (targets.isEmpty()) {
            return;
        }
        int count = Math.max(1, s.getInt("count", 6) + (int) Math.round(s.getDouble("count-per-player", 1)
                * Math.max(0, targets.size() - 1)));
        double spread = s.getDouble("spread", 4);
        double height = s.getDouble("height", 14);
        int fall = Math.max(10, s.getInt("fall-ticks", 30));
        double radius = s.getDouble("radius", 2);
        Material mat = Material.matchMaterial(s.getString("block", "PACKED_ICE"));
        if (mat == null || !mat.isBlock()) {
            mat = Material.PACKED_ICE;
        }
        Color color = color(s, "ring-color", Color.WHITE);
        final Material block = mat;
        for (int i = 0; i < count; i++) {
            Player t = targets.get(i % targets.size());
            Location base = t.getLocation().clone().add(Util.between(-spread, spread), 0, Util.between(-spread, spread));
            Location ground = Util.surfaceAt(base.getWorld(), base.getBlockX(), base.getBlockZ(), base.getBlockY() - 4, base.getBlockY() + 3);
            Location at = ground != null ? ground : base;
            long offset = i * (long) Math.max(0, s.getInt("stagger-ticks", 3));
            fight.runLater(offset + 1, () -> {
                if (dying) {
                    return;
                }
                BlockDisplay ice = at.getWorld().spawn(at.clone().add(0, height, 0), BlockDisplay.class, d -> {
                    plugin.tracker().track(d, "boss_fx");
                    d.setBlock(block.createBlockData());
                    d.setPersistent(false);
                    d.setTransformation(new Transformation(new Vector3f(-0.4f, 0f, -0.4f), new AxisAngle4f(),
                            new Vector3f(0.8f, 1.6f, 0.8f), new AxisAngle4f()));
                    d.setTeleportDuration(Math.min(59, fall));
                });
                UUID id = ice.getUniqueId();
                extras.add(id);
                fight.runLater(2, () -> {
                    Entity e = Bukkit.getEntity(id);
                    if (e != null) {
                        e.teleport(at.clone());
                    }
                });
                for (int k = 0; k < fall; k += 5) {
                    fight.runLater(k + 1, () -> ring(at, radius, color));
                }
                fight.runLater(fall + 2, () -> {
                    plugin.tracker().remove(id);
                    extras.remove(id);
                    if (dying) {
                        return;
                    }
                    at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0, 0.5, 0), 40, 0.5, 0.3, 0.5, 0, block.createBlockData());
                    UtilEffects.play(UtilEffects.sounds(s, "impact-sounds"), at);
                    Mannequin e = entity();
                    for (Player p : fight.alivePlayers()) {
                        if (p.getWorld().equals(at.getWorld()) && p.getLocation().distanceSquared(at) <= radius * radius) {
                            hurt(p, s.getDouble("damage", 6) * damageMultiplier(), e);
                            int slow = s.getInt("slowness-ticks", 40);
                            if (slow > 0) {
                                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, slow, 1, false, true, true));
                            }
                            int freeze = s.getInt("freeze-ticks", 0);
                            if (freeze > 0) {
                                p.setFreezeTicks(Math.min(p.getMaxFreezeTicks() + 40, p.getFreezeTicks() + freeze));
                            }
                        }
                    }
                });
            });
        }
    }

    private void healTick(Mannequin m) {
        ConfigurationSection s = heal;
        m.setVelocity(new Vector(0, m.getVelocity().getY(), 0));
        if (tick % 10 == 0) {
            UtilEffects.spawn(UtilEffects.particles(s, "channel-particles"), m.getLocation().add(0, 1.2, 0));
            UtilEffects.play(UtilEffects.sounds(s, "channel-sounds"), m.getLocation());
        }
        if (tick % 20 == 0) {
            heal(maxHealth * s.getDouble("percent-per-second", 2) / 100.0);
        }
    }

    private void interruptHeal() {
        healUntil = tick;
        Mannequin m = entity();
        if (m != null) {
            UtilEffects.play(UtilEffects.sounds(heal, "interrupt-sounds"), m.getLocation());
            m.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, m.getLocation().add(0, 2, 0), 6, 0.5, 0.3, 0.5, 0);
        }
        int stun = heal.getInt("stun-ticks-on-interrupt", 40);
        busyUntil = tick + stun;
    }

    private void chargeStart(Mannequin m, ConfigurationSection s) {
        Player t = target(m);
        if (t == null) {
            return;
        }
        int warmup = Math.max(0, s.getInt("warmup-ticks", 20));
        busyUntil = tick + warmup + 2;
        Location from = m.getLocation();
        Vector dir = t.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (dir.lengthSquared() < 0.01) {
            return;
        }
        dir.normalize();
        face(m, t.getEyeLocation());
        double length = s.getDouble("speed", 1.2) * s.getInt("duration-ticks", 18);
        Color color = color(s, "line-color", Color.fromRGB(0xFF5555));
        for (int k = 0; k < warmup; k += 4) {
            fight.runLater(k + 1, () -> {
                for (double d = 0; d < length; d += 0.7) {
                    Location l = from.clone().add(dir.clone().multiply(d)).add(0, 0.2, 0);
                    l.getWorld().spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, new Particle.DustOptions(color, 1.3f), true);
                }
            });
        }
        fight.runLater(warmup + 1, () -> {
            Mannequin e = entity();
            if (e == null || dying) {
                return;
            }
            charge = s;
            chargeDir = dir;
            chargeHit.clear();
            chargeUntil = tick + Math.max(5, s.getInt("duration-ticks", 18));
            UtilEffects.play(UtilEffects.sounds(s, "dash-sounds"), e.getLocation());
        });
    }

    private void chargeTick(Mannequin m) {
        ConfigurationSection s = charge;
        double speed = s.getDouble("speed", 1.2);
        m.setVelocity(chargeDir.clone().multiply(speed).setY(m.getVelocity().getY()));
        m.getWorld().spawnParticle(Particle.CLOUD, m.getLocation().add(0, 0.5, 0), 4, 0.3, 0.2, 0.3, 0.02);
        double width = s.getDouble("width", 1.8);
        for (Player p : fight.alivePlayers()) {
            if (chargeHit.contains(p.getUniqueId()) || !p.getWorld().equals(m.getWorld())
                    || p.getLocation().distanceSquared(m.getLocation()) > width * width) {
                continue;
            }
            chargeHit.add(p.getUniqueId());
            hurt(p, s.getDouble("damage", 9) * damageMultiplier(), m);
            p.setVelocity(chargeDir.clone().multiply(s.getDouble("knockback", 1.5)).setY(0.6));
        }
    }

    private void shockwave(Mannequin m, ConfigurationSection s) {
        int count = Math.max(1, s.getInt("waves", 2));
        long delay = Math.max(5, s.getInt("wave-delay-ticks", 25));
        busyUntil = tick + 15;
        m.setVelocity(new Vector(0, 0.7, 0));
        for (int i = 0; i < count; i++) {
            fight.runLater(12 + i * delay, () -> {
                Mannequin e = entity();
                if (e == null || dying) {
                    return;
                }
                UtilEffects.play(UtilEffects.sounds(s, "wave-sounds"), e.getLocation());
                waves.add(new Wave(s, e.getLocation(), tick, s.getDouble("speed", 0.45), s.getDouble("max-radius", 18), new HashSet<>()));
            });
        }
    }

    private void wavesTick() {
        waves.removeIf(w -> (tick - w.start()) * w.speed() > w.max());
        for (Wave w : waves) {
            double r = (tick - w.start()) * w.speed();
            if (tick % 2 == 0) {
                ring(w.center(), r, color(w.s(), "ring-color", Color.WHITE));
            }
            double thick = w.s().getDouble("thickness", 0.8);
            for (Player p : fight.alivePlayers()) {
                if (w.hit().contains(p.getUniqueId()) || !p.getWorld().equals(w.center().getWorld())) {
                    continue;
                }
                Location pl = p.getLocation();
                double dx = pl.getX() - w.center().getX();
                double dz = pl.getZ() - w.center().getZ();
                double d = Math.sqrt(dx * dx + dz * dz);
                if (Math.abs(d - r) > thick || Math.abs(pl.getY() - w.center().getY()) > 1.5) {
                    continue;
                }
                if (!p.isOnGround()) {
                    continue;
                }
                w.hit().add(p.getUniqueId());
                hurt(p, w.s().getDouble("damage", 7) * damageMultiplier(), entity());
                push(p, w.center(), w.s().getDouble("knockback", 1.0), 0.5);
            }
        }
    }

    private static Color color(ConfigurationSection s, String path, Color def) {
        String raw = s.getString(path, "");
        if (raw.startsWith("#") && raw.length() == 7) {
            try {
                return Color.fromRGB(Integer.parseInt(raw.substring(1), 16));
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private void ring(Location center, double radius, Color color) {
        if (radius <= 0.1) {
            return;
        }
        int points = (int) Math.max(16, radius * 8);
        Particle.DustOptions dust = new Particle.DustOptions(color, 1.5f);
        for (int i = 0; i < points; i++) {
            double a = Math.PI * 2 * i / points;
            Location l = center.clone().add(Math.cos(a) * radius, 0.2, Math.sin(a) * radius);
            center.getWorld().spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, dust, true);
        }
    }

    public boolean damage(Player player, double amount) {
        Mannequin m = entity();
        if (m == null || health <= 0 || amount <= 0) {
            return false;
        }
        if (invulnerable()) {
            long now = System.currentTimeMillis();
            if (now - lastDamageWarn > 800) {
                lastDamageWarn = now;
                texts().actionBar(player, "boss.invulnerable");
            }
            return false;
        }
        ModelPhase p = phase();
        double armor = cfg.getDouble("combat.armor-percent", 0) + (p == null ? 0 : p.armorBonus());
        if (enraged) {
            armor += fight.config().getDouble("enrage.armor-bonus", 0);
        }
        armor = Math.max(0, Math.min(90, armor));
        double dealt = amount * (1 - armor / 100.0) * cfg.getDouble("combat.incoming-damage-multiplier", 1.0);
        double cap = cfg.getDouble("combat.max-damage-per-hit", 0);
        if (cap > 0) {
            dealt = Math.min(cap, dealt);
        }
        dealt = Math.min(health, dealt);
        if (dealt <= 0) {
            return false;
        }
        health -= dealt;
        lastDamageTick = tick;
        lastHit = player.getUniqueId();
        damage.merge(player.getUniqueId(), dealt, Double::sum);
        m.playHurtAnimation(player.getYaw());
        UtilEffects.play(UtilEffects.sounds(cfg, "effects.hurt-sounds"), m.getLocation());
        UtilEffects.spawn(UtilEffects.particles(cfg, "effects.hurt-particles"), m.getLocation().add(0, 1.2, 0));
        indicator(m, dealt);
        if (channeling()) {
            healTaken += dealt;
            double need = maxHealth * heal.getDouble("interrupt-damage-percent", 3) / 100.0;
            if (healTaken >= need) {
                interruptHeal();
            }
        }
        checkPhase();
        return health <= 0;
    }

    private void indicator(Mannequin m, double dealt) {
        ConfigurationSection s = cfg.getConfigurationSection("damage-indicators");
        if (s == null || !s.getBoolean("enabled", true)) {
            return;
        }
        boolean big = dealt >= s.getDouble("big-hit", 15);
        String text = UtilText.apply(s.getString(big ? "big-format" : "format", "&#FF5555-%damage%"),
                "%damage%", UtilText.formatNumber(Math.round(dealt * 10) / 10.0));
        double h = cfg.getDouble("appearance.scale", 1.4) * 1.8;
        Location at = m.getLocation().add(Util.between(-0.6, 0.6), h * Util.between(0.5, 0.9), Util.between(-0.6, 0.6));
        TextDisplay d = at.getWorld().spawn(at, TextDisplay.class, t -> {
            plugin.tracker().track(t, "boss_fx");
            t.text(UtilText.color(text));
            t.setBillboard(Display.Billboard.CENTER);
            t.setPersistent(false);
            t.setShadowed(true);
            t.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            t.setTeleportDuration(20);
        });
        UUID id = d.getUniqueId();
        extras.add(id);
        fight.runLater(2, () -> {
            Entity e = Bukkit.getEntity(id);
            if (e != null) {
                e.teleport(at.clone().add(0, 0.9, 0));
            }
        });
        fight.runLater(22, () -> {
            plugin.tracker().remove(id);
            extras.remove(id);
        });
    }

    private void checkPhase() {
        if (phases.isEmpty()) {
            return;
        }
        double percent = health / maxHealth * 100.0;
        int idx = phaseIndex;
        for (int i = phaseIndex + 1; i < phases.size(); i++) {
            if (percent <= phases.get(i).fromHealthPercent()) {
                idx = i;
            }
        }
        if (idx <= phaseIndex) {
            return;
        }
        phaseIndex = idx;
        ModelPhase p = phases.get(idx);
        ConfigurationSection s = p.section();
        nextAbility = tick + 30;
        if (p.healPercent() > 0) {
            heal(maxHealth * p.healPercent() / 100.0);
        }
        if (p.invulnerableSeconds() > 0) {
            invulnerableUntil = tick + p.invulnerableSeconds() * 20L;
            busyUntil = invulnerableUntil;
        }
        Mannequin m = entity();
        if (m != null) {
            UtilEffects.play(UtilEffects.sounds(s.isSet("sounds") ? s : cfg, s.isSet("sounds") ? "sounds" : "effects.phase-sounds"), m.getLocation());
            UtilEffects.spawn(UtilEffects.particles(s, "enter-particles"), m.getLocation().add(0, 1, 0));
            if (s.isSet("scale")) {
                UtilEntity.MobType.setAttr(m, org.bukkit.attribute.Attribute.SCALE, s.getDouble("scale"));
            }
        }
        for (String a : s.getStringList("cast-on-enter")) {
            fight.runLater(20, () -> cast(a.toLowerCase(Locale.ROOT).replace('-', '_')));
        }
        fight.onBossPhase(p);
    }

    public void die() {
        dying = true;
        chargeUntil = 0;
        leapUntil = 0;
        healUntil = 0;
        blizzardUntil = 0;
        waves.clear();
        Mannequin m = entity();
        if (m != null) {
            m.setGravity(false);
            m.setVelocity(new Vector());
            UtilEffects.play(UtilEffects.sounds(cfg, "effects.death-sounds"), m.getLocation());
        }
        for (UUID id : summoned) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) {
                e.getWorld().spawnParticle(Particle.POOF, e.getLocation().add(0, 0.8, 0), 10, 0.3, 0.4, 0.3, 0.02);
            }
            plugin.tracker().remove(id);
        }
        summoned.clear();
    }

    public void remove() {
        if (entityId != null) {
            plugin.tracker().remove(entityId);
            entityId = null;
        }
        for (UUID id : summoned) {
            plugin.tracker().remove(id);
        }
        summoned.clear();
        for (UUID id : extras) {
            plugin.tracker().remove(id);
        }
        extras.clear();
    }
}
