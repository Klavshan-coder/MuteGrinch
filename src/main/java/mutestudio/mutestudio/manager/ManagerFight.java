package mutestudio.mutestudio.manager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.config.Config.ConfigFile;
import mutestudio.mutestudio.config.MessageConfig;
import mutestudio.mutestudio.model.ModelPhase;
import mutestudio.mutestudio.util.Util;
import mutestudio.mutestudio.util.UtilEffects;
import mutestudio.mutestudio.util.UtilItem;
import mutestudio.mutestudio.util.UtilSidebar;
import mutestudio.mutestudio.util.UtilText;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

public final class ManagerFight {
    public enum StopReason {FINISHED, CANCELLED, FAILED, SHUTDOWN}

    private final MuteGrinch plugin;
    private final String id;
    private final ConfigFile file;
    private final String path;
    private boolean running;
    private long startedAt;
    private final List<BukkitTask> tasks = new ArrayList<>();

    public String id() {
        return id;
    }

    public ConfigurationSection config() {
        ConfigurationSection s = plugin.configs().get(file).getConfigurationSection(path);
        return s != null ? s : new MemoryConfiguration();
    }

    public String displayName() {
        return config().getString("display-name", id);
    }

    public boolean isRunning() {
        return running;
    }

    public long startedAt() {
        return startedAt;
    }

    private String checkStart() {
        ConfigurationSection a = arena();
        if (a == null) {
            return "event.no-arena";
        }
        arenaSpawn = Util.read(a.getConfigurationSection("spawn"), plugin.getLogger(), "arenas.grinch-fight.spawn");
        bossSpawn = Util.read(a.getConfigurationSection("boss"), plugin.getLogger(), "arenas.grinch-fight.boss");
        radius = Math.max(10, a.getDouble("radius", 40));
        if (arenaSpawn == null || bossSpawn == null) {
            return "event.no-arena";
        }
        return null;
    }

    public boolean start(CommandSender sender) {
        if (running) {
            if (sender != null) {
                plugin.messages().send(sender, "event.already-running", "%event%", displayName());
            }
            return false;
        }
        String error = checkStart();
        if (error != null) {
            if (sender != null) {
                plugin.messages().send(sender, error, "%event%", displayName());
            } else {
                plugin.getLogger().warning("Событие " + id + " не запущено: " + plugin.messages().format(error, "%event%", id));
            }
            return false;
        }
        running = true;
        startedAt = System.currentTimeMillis();
        try {
            onStart();
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Ошибка запуска события " + id, e);
            stop(StopReason.FAILED);
            return false;
        }
        return running;
    }

    public void stop(StopReason reason) {
        if (!running) {
            return;
        }
        running = false;
        for (BukkitTask t : tasks) {
            t.cancel();
        }
        tasks.clear();
        try {
            onStop(reason);
        } catch (Exception e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Ошибка остановки события " + id, e);
        }
    }

    private BukkitTask repeat(long delay, long period, Runnable runnable) {
        BukkitTask t = Bukkit.getScheduler().runTaskTimer(plugin, runnable, delay, period);
        tasks.add(t);
        return t;
    }

    private BukkitTask later(long delay, Runnable runnable) {
        BukkitTask t = Bukkit.getScheduler().runTaskLater(plugin, runnable, delay);
        tasks.add(t);
        tasks.removeIf(BukkitTask::isCancelled);
        return t;
    }

    public ConfigurationSection scheduleConfig() {
        return config().getConfigurationSection("auto-start");
    }

    public void onAutoStartSkipped(int minOnline) {
        if (section("auto-start").getBoolean("announce-skip", true)) {
            texts().broadcast("announce.skipped", "%min%", minOnline);
        }
    }

    public void onPlayerJoin(Player player) {
    }

    public void onPlayerQuit(Player player) {
        if (sidebar != null) {
            sidebar.hide(player);
        }
    }

    public String status() {
        if (isRunning() && boss != null) {
            return plugin.messages().format("event.status-boss", "%health%", (long) boss.health(), "%max%", (long) boss.maxHealth());
        }
        return running ? plugin.messages().format("event.status-running") : plugin.messages().format("event.status-idle");
    }

    public enum Phase {REGISTRATION, ACTIVE, ENDING}

    private Phase phase;
    private final java.util.Map<UUID, Integer> lives = new java.util.HashMap<>();
    private final Set<UUID> participants = new LinkedHashSet<>();
    private final Set<UUID> alive = new LinkedHashSet<>();
    private int registrationLeft;
    private org.bukkit.scheduler.BukkitTask registrationTask;

    public MessageConfig texts() {
        return plugin.bossTexts();
    }

    public ConfigurationSection rules() {
        return section("fight");
    }

    private int maxLives() {
        return Math.max(1, config().getInt("fight.lives", 1));
    }

    public int livesLeft(UUID id) {
        return lives.getOrDefault(id, 0);
    }

    public Location respawnPoint(Player player) {
        return arenaSpawn == null ? null : spawnPoint(0);
    }

    private void onRegistrationOpen() {
        ConfigurationSection s = section("registration");
        for (Player p : Bukkit.getOnlinePlayers()) {
            UtilEffects.play(UtilEffects.sounds(s, "open-sounds"), p);
        }
    }

    private void onLifeLost(Player player, int left) {
        texts().send(player, "event.life-lost", "%lives%", left);
        tell("event.player-lost-life", "%player%", player.getName(), "%lives%", left);
        int protect = config().getInt("fight.respawn-protection-seconds", 3);
        later(5L, () -> {
            if (player.isOnline() && isAlive(player.getUniqueId()) && protect > 0) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, protect * 20, 4, false, false, true));
                player.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, player.getLocation().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.2);
            }
        });
    }

    public int registrationLeft() {
        return registrationLeft;
    }

    public boolean forceBegin() {
        if (!isRunning() || phase != Phase.REGISTRATION) {
            return false;
        }
        endRegistration();
        return true;
    }

    public Phase phase() {
        return phase;
    }

    public boolean isParticipant(UUID id) {
        return isRunning() && participants.contains(id);
    }

    public boolean isAlive(UUID id) {
        return isRunning() && phase != Phase.REGISTRATION && alive.contains(id);
    }

    public Set<UUID> participants() {
        return participants;
    }

    public List<Player> alivePlayers() {
        List<Player> out = new ArrayList<>();
        for (UUID id : alive) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    public List<Player> onlineParticipants() {
        List<Player> out = new ArrayList<>();
        for (UUID id : participants) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    private int minPlayers() {
        return Math.max(1, config().getInt("registration.min-players", 1));
    }

    private int maxPlayers() {
        return Math.max(minPlayers(), config().getInt("registration.max-players", 20));
    }

    private void onStart() {
        phase = Phase.REGISTRATION;
        participants.clear();
        alive.clear();
        lives.clear();
        registrationLeft = Math.max(5, config().getInt("registration.seconds", 60));
        List<Integer> countdown = config().isSet("registration.countdown")
                ? config().getIntegerList("registration.countdown")
                : List.of(30, 15, 10, 5, 4, 3, 2, 1);
        announceRegistration();
        onRegistrationOpen();
        registrationTask = repeat(20L, 20L, () -> {
            registrationLeft--;
            if (registrationLeft <= 0) {
                endRegistration();
                return;
            }
            if (countdown.contains(registrationLeft)) {
                texts().broadcast("event.countdown", "%event%", displayName(), "%seconds%", registrationLeft,
                        "%players%", participants.size(), "%max%", maxPlayers());
            }
        });
    }

    private void announceRegistration() {
        Component text = texts().component("event.registration-open", "%event%", displayName(),
                "%seconds%", registrationLeft, "%players%", participants.size(), "%max%", maxPlayers());
        Component button = texts().component("event.join-button")
                .clickEvent(ClickEvent.runCommand("/mutegrinch join " + id))
                .hoverEvent(HoverEvent.showText(texts().component("event.join-hover", "%event%", displayName())));
        Component full = text.append(Component.space()).append(button);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(full);
        }
    }

    private void endRegistration() {
        if (registrationTask != null) {
            registrationTask.cancel();
            registrationTask = null;
        }
        participants.removeIf(id -> Bukkit.getPlayer(id) == null);
        if (participants.size() < minPlayers()) {
            texts().broadcast("event.not-enough-players", "%event%", displayName(), "%min%", minPlayers());
            stop(StopReason.CANCELLED);
            return;
        }
        phase = Phase.ACTIVE;
        List<Player> players = onlineParticipants();
        int index = 0;
        for (Player p : players) {
            Location spawn = spawnPoint(index++);
            plugin.restore().capture(p, saveInventory());
            p.teleport(spawn);
            p.setFallDistance(0);
            alive.add(p.getUniqueId());
            lives.put(p.getUniqueId(), maxLives());
        }
        if (registrationTask != null) {
            registrationTask.cancel();
            registrationTask = null;
        }
        begin(players);
        int maxDuration = rules().getInt("max-duration-seconds", 600);
        if (maxDuration > 0) {
            later(maxDuration * 20L, () -> {
                if (isRunning() && phase == Phase.ACTIVE) {
                    onTimeout();
                }
            });
        }
    }

    public String join(Player player) {
        if (!isRunning() || phase != Phase.REGISTRATION) {
            return "event.registration-closed";
        }
        if (participants.contains(player.getUniqueId())) {
            return "event.already-joined";
        }
        if (participants.size() >= maxPlayers()) {
            return "event.full";
        }
        String perm = config().getString("registration.permission", "");
        if (!perm.isBlank() && !player.hasPermission(perm)) {
            return "event.no-permission";
        }
        participants.add(player.getUniqueId());
        texts().send(player, "event.joined", "%event%", displayName(), "%players%", participants.size(),
                "%max%", maxPlayers());
        return null;
    }

    public void leave(Player player) {
        if (phase == Phase.REGISTRATION) {
            if (participants.remove(player.getUniqueId())) {
                texts().send(player, "event.left", "%event%", displayName());
            }
            return;
        }
        if (alive.contains(player.getUniqueId())) {
            eliminate(player, false, true);
            texts().send(player, "event.left", "%event%", displayName());
        }
    }

    private void eliminate(Player player, boolean died, boolean restoreNow) {
        if (!alive.remove(player.getUniqueId())) {
            return;
        }
        if (restoreNow) {
            plugin.restore().restore(player, true);
        }
        onEliminated(player, died);
    }

    public void handleDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        if (!isAlive(p.getUniqueId())) {
            return;
        }
        if (saveInventory() || rules().getBoolean("keep-inventory-on-death", true)) {
            event.setKeepInventory(true);
            event.getDrops().clear();
            event.setKeepLevel(true);
            event.setDroppedExp(0);
        }
        int left = lives.getOrDefault(p.getUniqueId(), 1) - 1;
        if (left > 0) {
            lives.put(p.getUniqueId(), left);
            event.setKeepInventory(true);
            event.getDrops().clear();
            event.setKeepLevel(true);
            event.setDroppedExp(0);
            onLifeLost(p, left);
        } else {
            eliminate(p, true, false);
        }
        if (left > 0 || rules().getBoolean("auto-respawn", true)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && p.isDead()) {
                    p.spigot().respawn();
                }
            }, 2L);
        }
    }

    public void handleQuit(Player player) {
        if (phase == Phase.REGISTRATION) {
            participants.remove(player.getUniqueId());
            return;
        }
        if (alive.contains(player.getUniqueId())) {
            eliminate(player, false, true);
        }
    }

    private void onStop(StopReason reason) {
        if (reason == StopReason.CANCELLED && phase == Phase.REGISTRATION) {
        } else if (reason == StopReason.CANCELLED || reason == StopReason.SHUTDOWN) {
            texts().broadcast("event.stopped", "%event%", displayName());
        }
        for (Player p : alivePlayers()) {
            plugin.restore().restore(p, true);
        }
        alive.clear();
        lives.clear();
        cleanupArena();
        participants.clear();
        phase = null;
    }

    private void tell(String key, Object... placeholders) {
        texts().send(onlineParticipants(), key, placeholders);
    }

    private Component color(String s) {
        return UtilText.color(s);
    }

    public enum Stage {NONE, INTRO, APPEARING, FIGHT, ENDING}

    private ManagerBoss boss;
    private BossBar bossBar;
    private final Set<UUID> barViewers = new HashSet<>();
    private Location arenaSpawn;
    private Location bossSpawn;
    private double radius;
    private boolean ticket;
    private Stage stage = Stage.NONE;
    private long beginAt;
    private int introLeft;
    private int introTotal;
    private UtilSidebar sidebar;
    private long lastBarUpdate;

    public ManagerFight(MuteGrinch plugin) {
        this.plugin = plugin;
        this.id = "grinch_fight";
        this.file = ConfigFile.BOSS_SETTINGS;
        this.path = "";
    }

    private ConfigurationSection rewardsCfg() {
        return plugin.configs().get(ConfigFile.BOSS_REWARDS);
    }

    private ConfigurationSection section(String path) {
        ConfigurationSection s = config().getConfigurationSection(path);
        return s != null ? s : new MemoryConfiguration();
    }

    public Stage stage() {
        return stage;
    }

    private ConfigurationSection arena() {
        return plugin.configs().get(ConfigFile.LOCATIONS).getConfigurationSection("arenas.grinch-fight");
    }

    private boolean saveInventory() {
        return config().getBoolean("fight.save-inventory", false);
    }

    private Location spawnPoint(int index) {
        double spread = config().getDouble("arena.spawn-spread", 3);
        Location l = arenaSpawn.clone().add(Util.between(-spread, spread), 0, Util.between(-spread, spread));
        Location safe = Util.surfaceAt(l.getWorld(), l.getBlockX(), l.getBlockZ(), l.getBlockY() - 3, l.getBlockY() + 3);
        if (safe == null) {
            return arenaSpawn.clone();
        }
        safe.setYaw(arenaSpawn.getYaw());
        safe.setPitch(arenaSpawn.getPitch());
        return safe;
    }

    private void begin(List<Player> players) {
        beginAt = System.currentTimeMillis();
        boss = new ManagerBoss(plugin, this, bossSpawn, radius, players.size());
        bossSpawn.getChunk().addPluginChunkTicket(plugin);
        ticket = true;
        stage = Stage.INTRO;
        ConfigurationSection side = scoreboard();
        if (side.getBoolean("enabled", true)) {
            sidebar = new UtilSidebar(side.getString("title", "&#FF5555⚔ &fГРИНЧ &#FF5555⚔"));
            for (Player p : players) {
                sidebar.show(p);
            }
        }
        bossBar = BossBar.bossBar(Component.empty(), 0f, barColor(), barOverlay());
        ConfigurationSection intro = section("intro");
        introTotal = Math.max(0, intro.getInt("seconds", 8));
        introLeft = introTotal;
        int darkness = intro.getInt("darkness-seconds", 0);
        for (Player p : players) {
            if (darkness > 0) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, darkness * 20, 0, false, false, false));
            }
            if (intro.getBoolean("freeze-players", false)) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, introTotal * 20 + 10, 6, false, false, false));
            }
        }
        introStep();
        repeat(20L, 20L, () -> {
            if (stage == Stage.INTRO) {
                introStep();
            }
        });
        repeat(1L, 1L, () -> {
            if (boss != null && phase == Phase.ACTIVE && stage != Stage.INTRO) {
                boss.tick();
            }
        });
        repeat(5L, 10L, () -> {
            updateBar();
            actionBars();
            checkTime();
        });
        long sbEvery = Math.max(2, scoreboard().getInt("update-ticks", 10));
        repeat(5L, sbEvery, this::updateSidebar);
    }

    private void introStep() {
        ConfigurationSection intro = section("intro");
        int sec = introLeft;
        if (sec <= 0) {
            stage = Stage.APPEARING;
            ManagerBoss.Animation anim;
            try {
                anim = ManagerBoss.Animation.valueOf(intro.getString("animation", "RISE").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                anim = ManagerBoss.Animation.RISE;
            }
            texts().send(onlineParticipants(), "intro.appear");
            boss.spawn(anim, this::onAppeared);
            updateBar();
            return;
        }
        UtilEffects.play(UtilEffects.sounds(intro, "tick-sounds"), bossSpawn);
        int progress = introTotal - sec + 1;
        bossSpawn.getWorld().spawnParticle(Particle.LARGE_SMOKE, bossSpawn.clone().add(0, 1, 0), 15 + progress * 12,
                0.6 + progress * 0.1, 1.0, 0.6 + progress * 0.1, 0.02);
        UtilEffects.spawn(UtilEffects.particles(intro, "tick-particles"), bossSpawn.clone().add(0, 0.5, 0));
        if (intro.getInt("lightning-at", 3) == sec) {
            bossSpawn.getWorld().strikeLightningEffect(bossSpawn.clone().add(Util.between(-6.0, 6.0), 0, Util.between(-6.0, 6.0)));
        }
        introLeft--;
        updateBar();
    }

    private void onAppeared() {
        if (!isRunning() || phase != Phase.ACTIVE) {
            return;
        }
        stage = Stage.FIGHT;
        ConfigurationSection s = section("appear");
        String name = plugin.configs().get(ConfigFile.BOSS).getString("appearance.name", "Гринч");
        Object[] ph = {"%event%", displayName(), "%boss%", name, "%health%", (long) boss.maxHealth(), "%players%", alive.size()};
        if (s.getBoolean("broadcast", true)) {
            texts().broadcast("boss.spawn-broadcast", ph);
        } else {
            texts().send(onlineParticipants(), "boss.spawn-broadcast", ph);
        }
        for (Player p : onlineParticipants()) {
            UtilEffects.play(UtilEffects.sounds(s, "sounds"), p);
            int dark = s.getInt("darkness-seconds", 2);
            if (dark > 0) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, dark * 20, 0, false, false, false));
            }
            double shake = s.getDouble("knockback", 0.8);
            if (shake > 0 && p.getWorld().equals(bossSpawn.getWorld()) && p.getLocation().distanceSquared(bossSpawn) < 100) {
                org.bukkit.util.Vector v = p.getLocation().toVector().subtract(bossSpawn.toVector()).setY(0);
                if (v.lengthSquared() > 0.01) {
                    p.setVelocity(v.normalize().multiply(shake).setY(0.4));
                }
            }
        }
        updateBar();
    }

    public void onBossHealthChanged() {
        long now = System.currentTimeMillis();
        if (now - lastBarUpdate > 150) {
            lastBarUpdate = now;
            updateBar();
        }
    }

    public void onBossPhase(ModelPhase p) {
        updateBar();
        updateSidebar();
    }

    public int timeLeft() {
        int max = config().getInt("fight.max-duration-seconds", 600);
        if (max <= 0 || beginAt == 0) {
            return -1;
        }
        long passed = (System.currentTimeMillis() - beginAt) / 1000L;
        return (int) Math.max(0, max - passed);
    }

    private void checkTime() {
        if (boss == null || stage != Stage.FIGHT) {
            return;
        }
        int left = timeLeft();
        if (left < 0) {
            return;
        }
        if (!boss.enraged() && section("enrage").getBoolean("enabled", true)) {
            int at = config().getInt("enrage.seconds-left", 60);
            double hpAt = config().getDouble("enrage.health-percent", 0);
            boolean byTime = at > 0 && left <= at;
            boolean byHp = hpAt > 0 && boss.health() / boss.maxHealth() * 100 <= hpAt;
            if (byTime || byHp) {
                boss.enrage();
                tell("boss.enrage", "%time%", UtilText.formatDuration(left));
            }
        }
    }

    private List<Map.Entry<UUID, Double>> ranking() {
        List<Map.Entry<UUID, Double>> ranking = new ArrayList<>(boss == null ? List.of() : boss.damageMap().entrySet());
        ranking.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        return ranking;
    }

    private ConfigurationSection scoreboard() {
        return plugin.configs().get(ConfigFile.BOSS_SCOREBOARD);
    }

    private String stateText() {
        String key = switch (stage) {
            case INTRO, APPEARING -> "intro";
            case ENDING -> "end";
            default -> boss != null && boss.enraged() ? "enrage" : boss != null && boss.channeling() ? "heal" : "fight";
        };
        return scoreboard().getString("states." + key, key);
    }

    private Object[] common() {
        int left = timeLeft();
        boolean shown = boss != null && (stage == Stage.FIGHT || stage == Stage.ENDING);
        return new Object[]{"%health%", shown ? (long) Math.ceil(boss.health()) : "—",
                "%max_health%", boss == null ? 0 : (long) boss.maxHealth(),
                "%percent%", shown ? (int) Math.ceil(boss.health() / boss.maxHealth() * 100) : 100,
                "%phase%", boss == null ? 1 : boss.phaseNumber(), "%phases%", boss == null ? 1 : boss.phaseCount(),
                "%phase_name%", boss == null ? "" : boss.phaseName(), "%alive%", alive.size(), "%players%", participants.size(),
                "%time%", left < 0 ? "∞" : UtilText.formatDuration(left), "%state%", stateText(), "%event%", displayName()};
    }

    private void updateSidebar() {
        if (sidebar == null) {
            return;
        }
        Object[] ph = common();
        ConfigurationSection sb = scoreboard();
        int topSize = sb.getInt("top-size", 5);
        List<String> lines = new ArrayList<>();
        for (String line : sb.getStringList("lines")) {
            if (line.contains("%top%")) {
                List<Map.Entry<UUID, Double>> r = ranking();
                int size = Math.min(topSize, r.size());
                if (size == 0) {
                    lines.add(sb.getString("top-empty", "&8» &fпока никого"));
                }
                for (int i = 0; i < size; i++) {
                    String name = Bukkit.getOfflinePlayer(r.get(i).getKey()).getName();
                    lines.add(UtilText.apply(sb.getString("top-line", "&8» &#FF5555%place%. &f%player% &8— &#FF5555%damage%"), "%place%", i + 1,
                            "%player%", name == null ? "?" : name, "%damage%", (long) Math.floor(r.get(i).getValue())));
                }
                continue;
            }
            lines.add(UtilText.apply(line, ph));
        }
        sidebar.title(sb.getString("title", "&#FF5555⚔ &fГРИНЧ &#FF5555⚔"));
        sidebar.lines(lines);
        if (sb.getString("show-to", "PARTICIPANTS").equalsIgnoreCase("NEARBY") && bossSpawn != null) {
            double r = sb.getDouble("radius", 60);
            for (Player p : bossSpawn.getWorld().getPlayers()) {
                boolean near = p.getLocation().distanceSquared(bossSpawn) <= r * r;
                if (near) {
                    sidebar.show(p);
                } else if (sidebar.shows(p) && !participants.contains(p.getUniqueId())) {
                    sidebar.hide(p);
                }
            }
        }
    }

    private void actionBars() {
        if (boss == null || stage != Stage.FIGHT || !section("actionbar").getBoolean("enabled", true)) {
            return;
        }
        List<Map.Entry<UUID, Double>> r = ranking();
        double total = 0;
        for (Map.Entry<UUID, Double> e : r) {
            total += e.getValue();
        }
        for (Player p : alivePlayers()) {
            int place = 0;
            double dmg = 0;
            for (int i = 0; i < r.size(); i++) {
                if (r.get(i).getKey().equals(p.getUniqueId())) {
                    place = i + 1;
                    dmg = r.get(i).getValue();
                    break;
                }
            }
            texts().actionBar(p, "actionbar", "%damage%", (long) Math.floor(dmg),
                    "%share%", total <= 0 ? 0 : (int) Math.round(dmg / total * 100),
                    "%place%", place == 0 ? "—" : String.valueOf(place), "%total%", Math.max(1, r.size()),
                    "%lives%", livesLeft(p.getUniqueId()));
        }
    }

    private BossBar.Color parseColor(String raw, BossBar.Color def) {
        try {
            return raw == null || raw.isBlank() ? def : BossBar.Color.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return def;
        }
    }

    private ConfigurationSection bb() {
        return plugin.configs().get(ConfigFile.BOSS_BOSSBAR);
    }

    private BossBar.Color barColor() {
        ConfigurationSection c = bb();
        BossBar.Color def = parseColor(c.getString("colors.default", "RED"), BossBar.Color.RED);
        if (stage == Stage.ENDING && boss != null && boss.health() <= 0) {
            return parseColor(c.getString("colors.defeated", "RED"), def);
        }
        if (boss != null && boss.enraged()) {
            return parseColor(c.getString("colors.enrage", "RED"), def);
        }
        if (boss != null && boss.channeling()) {
            return parseColor(c.getString("colors.heal", "RED"), def);
        }
        ModelPhase p = boss == null ? null : boss.phase();
        if (p == null) {
            return def;
        }
        String byPhase = c.getString("colors.phases." + p.key(), "");
        return parseColor(byPhase.isBlank() ? p.bossbarColor() : byPhase, def);
    }

    private BossBar.Overlay barOverlay() {
        try {
            return BossBar.Overlay.valueOf(bb().getString("overlay", "NOTCHED_10").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return BossBar.Overlay.PROGRESS;
        }
    }

    private Set<BossBar.Flag> barFlags() {
        Set<BossBar.Flag> out = new HashSet<>();
        for (String f : bb().getStringList("flags")) {
            try {
                out.add(BossBar.Flag.valueOf(f.toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ignored) {
                plugin.getLogger().warning("boss/bossbar.yml: неизвестный флаг " + f);
            }
        }
        return out;
    }

    private Component barText(String key, Object... ph) {
        return UtilText.color(UtilText.apply(bb().getString("titles." + key, ""), ph));
    }

    private void updateBar() {
        if (bossBar == null || boss == null) {
            return;
        }
        ConfigurationSection c = bb();
        if (!c.getBoolean("enabled", true)) {
            for (UUID id : new HashSet<>(barViewers)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    p.hideBossBar(bossBar);
                }
            }
            barViewers.clear();
            return;
        }
        if (stage == Stage.INTRO || stage == Stage.APPEARING) {
            return;
        }
        if (stage == Stage.ENDING && boss.health() <= 0) {
            bossBar.name(barText("defeated"));
            bossBar.progress(0f);
        } else {
            bossBar.name(barText(boss.enraged() ? "enrage" : boss.channeling() ? "heal" : "fight", common()));
            String mode = c.getString("progress", "HEALTH").toUpperCase(Locale.ROOT);
            double value;
            if (mode.equals("TIME")) {
                int max = config().getInt("fight.max-duration-seconds", 600);
                int left = timeLeft();
                value = max <= 0 || left < 0 ? 1 : left / (double) max;
            } else {
                value = boss.health() / boss.maxHealth();
            }
            bossBar.progress((float) Math.max(0, Math.min(1, value)));
        }
        bossBar.color(barColor());
        bossBar.overlay(barOverlay());
        Set<BossBar.Flag> flags = barFlags();
        bossBar.flags(flags);
        String showTo = c.getString("show-to", "NEARBY").toUpperCase(Locale.ROOT);
        double r = c.getDouble("radius", 60);
        Set<UUID> want = new HashSet<>(participants);
        if (showTo.equals("ALL")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                want.add(p.getUniqueId());
            }
        } else if (showTo.equals("NEARBY")) {
            for (Player p : bossSpawn.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(bossSpawn) <= r * r) {
                    want.add(p.getUniqueId());
                }
            }
        }
        for (UUID id : new HashSet<>(barViewers)) {
            if (!want.contains(id)) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    p.hideBossBar(bossBar);
                }
                barViewers.remove(id);
            }
        }
        for (UUID id : want) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && barViewers.add(id)) {
                p.showBossBar(bossBar);
            }
        }
    }

    public ManagerBoss boss() {
        return boss;
    }

    public void runLater(long delay, Runnable r) {
        later(Math.max(1, delay), r);
    }

    public void handleBossDamage(Player player, double amount) {
        if (boss == null || stage != Stage.FIGHT || phase != Phase.ACTIVE || !isAlive(player.getUniqueId())) {
            return;
        }
        if (boss.damage(player, amount)) {
            victory();
        } else {
            onBossHealthChanged();
        }
    }

    private void victory() {
        phase = Phase.ENDING;
        stage = Stage.ENDING;
        ConfigurationSection v = section("victory");
        ConfigurationSection a = v.getConfigurationSection("animation");
        if (a == null) {
            a = new MemoryConfiguration();
        }
        Mannequin m = boss.entity();
        Location base = (m != null ? m.getLocation() : bossSpawn).clone();
        boss.die();
        updateBar();
        UUID lastHit = boss.lastHit();
        Map<UUID, Double> dmg = Map.copyOf(boss.damageMap());
        Runnable finish = () -> victoryBurst(v, base, lastHit, dmg);
        long total;
        if (a.getBoolean("enabled", true)) {
            total = deathAnimation(a, base, finish);
        } else {
            total = 1;
            later(1, finish);
        }
        long delay = total + Math.max(1, config().getInt("fight.return-delay-seconds", 12)) * 20L;
        later(delay, () -> stop(StopReason.FINISHED));
    }

    private long deathAnimation(ConfigurationSection a, Location base, Runnable finish) {
        World w = base.getWorld();
        int stagger = Math.max(0, a.getInt("stagger-ticks", 30));
        int rise = Math.max(1, a.getInt("rise-ticks", 50));
        int implode = Math.max(1, a.getInt("implode-ticks", 15));
        double height = a.getDouble("rise-height", 3.5);
        double ring = a.getDouble("ring-radius", 2.5);
        long total = stagger + rise + implode + 1;
        List<Color> colors = parseColors(a.getStringList("colors"));
        Particle.DustOptions first = new Particle.DustOptions(colors.get(0), 1.6f);
        Particle.DustOptions second = new Particle.DustOptions(colors.size() > 1 ? colors.get(1) : Color.WHITE, 1.3f);
        List<UtilEffects.SoundSpec> heartbeat = UtilEffects.sounds(a, "heartbeat-sounds");
        List<UtilEffects.SoundSpec> implodeSounds = UtilEffects.sounds(a, "implode-sounds");
        String riseSound = a.getString("rise-sound", "block.note_block.chime");
        List<Player> viewers = onlineParticipants();
        if (a.getBoolean("slow-motion", true)) {
            for (Player p : viewers) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, (int) total, 2, false, false, false));
            }
        }
        float yaw = base.getYaw();
        Mannequin start = boss.entity();
        org.bukkit.attribute.AttributeInstance scaleAttr = start == null ? null : start.getAttribute(org.bukkit.attribute.Attribute.SCALE);
        double baseScale = scaleAttr == null ? 1 : scaleAttr.getBaseValue();
        int[] tick = {0};
        BukkitTask[] task = new BukkitTask[1];
        task[0] = repeat(1, 1, () -> {
            int i = tick[0]++;
            Mannequin e = boss == null ? null : boss.entity();
            if (i < stagger) {
                double k = (double) i / stagger;
                if (e != null) {
                    double shake = 0.09 * (1 - k * 0.5);
                    Location l = base.clone().add(Util.between(-shake, shake), 0, Util.between(-shake, shake));
                    l.setYaw(yaw + (float) Math.sin(i * 0.9) * 14);
                    l.setPitch((float) (k * 40));
                    e.teleport(l);
                    if (i == stagger / 2) {
                        e.setPose(org.bukkit.entity.Pose.SNEAKING, true);
                    }
                }
                if (i % 10 == 0) {
                    UtilEffects.play(heartbeat, base);
                }
                if (i % 2 == 0) {
                    w.spawnParticle(Particle.DUST, base.clone().add(0, 1, 0), 6, 0.4, 0.6, 0.4, 0, first, true);
                    w.spawnParticle(Particle.LARGE_SMOKE, base.clone().add(0, 0.3, 0), 2, 0.3, 0.1, 0.3, 0.01, null, true);
                }
                return;
            }
            int r = i - stagger;
            if (r < rise) {
                double k = (double) r / rise;
                double ease = k * k * (3 - 2 * k);
                double y = height * ease;
                if (e != null) {
                    if (r == 0) {
                        e.setPose(org.bukkit.entity.Pose.STANDING, false);
                    }
                    Location l = base.clone().add(0, y, 0);
                    l.setYaw(yaw + (float) (900 * k * k));
                    l.setPitch(0);
                    e.teleport(l);
                }
                Location c = base.clone().add(0, y + 1, 0);
                double rad = ring * (1 - 0.35 * k);
                for (int s = 0; s < 3; s++) {
                    double ang = r * 0.4 + s * (Math.PI * 2 / 3);
                    Location pt = c.clone().add(Math.cos(ang) * rad, Math.sin(r * 0.15 + s) * 0.7, Math.sin(ang) * rad);
                    w.spawnParticle(Particle.DUST, pt, 2, 0.02, 0.02, 0.02, 0, s == 1 ? second : first, true);
                }
                if (r % 3 == 0) {
                    for (double h = 0; h < y + 1; h += 0.5) {
                        w.spawnParticle(Particle.END_ROD, base.clone().add(0, h, 0), 1, 0.05, 0, 0.05, 0, null, true);
                    }
                }
                if (r % 4 == 0) {
                    w.playSound(base, riseSound, org.bukkit.SoundCategory.MASTER, 1f, (float) (0.5 + 1.5 * k));
                }
                return;
            }
            int q = r - rise;
            Location c = base.clone().add(0, height + 1, 0);
            if (q < implode) {
                double k = (double) q / implode;
                if (q == 0) {
                    UtilEffects.play(implodeSounds, c);
                }
                double rad = ring * 2 * (1 - k) + 0.2;
                for (int n = 0; n < 18; n++) {
                    double ang = n * Math.PI * 2 / 18 + q * 0.3;
                    Location pt = c.clone().add(Math.cos(ang) * rad, (n % 2 == 0 ? 1 : -1) * rad * 0.4, Math.sin(ang) * rad);
                    w.spawnParticle(Particle.DUST, pt, 1, 0, 0, 0, 0, n % 2 == 0 ? first : second, true);
                }
                w.spawnParticle(Particle.REVERSE_PORTAL, c, 25, 1.2, 1.2, 1.2, 0.05, null, true);
                if (e != null) {
                    if (scaleAttr != null) {
                        scaleAttr.setBaseValue(Math.max(0.1, baseScale * (1 - 0.6 * k)));
                    }
                    Location l = c.clone().add(Util.between(-0.12, 0.12), -1 + Util.between(-0.12, 0.12), Util.between(-0.12, 0.12));
                    l.setYaw(yaw + q * 40);
                    e.teleport(l);
                }
                return;
            }
            task[0].cancel();
            explosion(a, base, c, first, second);
            finish.run();
        });
        return total;
    }

    private void explosion(ConfigurationSection a, Location ground, Location c, Particle.DustOptions first, Particle.DustOptions second) {
        World w = c.getWorld();
        w.spawnParticle(Particle.EXPLOSION_EMITTER, c, 2, 0.3, 0.3, 0.3, 0, null, true);
        w.spawnParticle(Particle.FLASH, c, 3, 0, 0, 0, 0, first.getColor(), true);
        w.spawnParticle(Particle.SONIC_BOOM, c, 1, 0, 0, 0, 0, null, true);
        for (int n = 0; n < 120; n++) {
            double th = Math.random() * Math.PI * 2;
            double ph = Math.acos(2 * Math.random() - 1);
            double dx = Math.sin(ph) * Math.cos(th);
            double dy = Math.cos(ph);
            double dz = Math.sin(ph) * Math.sin(th);
            w.spawnParticle(n % 3 == 0 ? Particle.END_ROD : Particle.FIREWORK, c, 0, dx, dy, dz, 0.45, null, true);
        }
        if (a.getBoolean("lightning", true)) {
            w.strikeLightningEffect(ground);
        }
        double max = a.getDouble("shockwave-radius", 12);
        int steps = Math.max(1, a.getInt("shockwave-ticks", 14));
        int[] t = {0};
        BukkitTask[] task = new BukkitTask[1];
        task[0] = repeat(1, 1, () -> {
            int i = ++t[0];
            if (i > steps) {
                task[0].cancel();
                return;
            }
            double rad = max * i / steps;
            int points = (int) Math.max(24, rad * 10);
            for (int n = 0; n < points; n++) {
                double ang = n * Math.PI * 2 / points;
                Location pt = ground.clone().add(Math.cos(ang) * rad, 0.2, Math.sin(ang) * rad);
                w.spawnParticle(Particle.DUST, pt, 1, 0, 0, 0, 0, n % 2 == 0 ? first : second, true);
                if (n % 4 == 0) {
                    w.spawnParticle(Particle.CLOUD, pt, 1, 0, 0.05, 0, 0.01, null, true);
                }
            }
        });
        int snow = Math.max(0, a.getInt("snow-ticks", 100));
        double area = a.getDouble("snow-radius", 10);
        if (snow > 0) {
            int[] s = {0};
            BukkitTask[] st = new BukkitTask[1];
            st[0] = repeat(steps, 4, () -> {
                s[0] += 4;
                if (s[0] > snow) {
                    st[0].cancel();
                    return;
                }
                for (int n = 0; n < 30; n++) {
                    Location pt = ground.clone().add(Util.between(-area, area), Util.between(4.0, 9.0), Util.between(-area, area));
                    w.spawnParticle(Particle.SNOWFLAKE, pt, 0, 0, -1, 0, 0.12, null, true);
                }
            });
        }
    }

    private void victoryBurst(ConfigurationSection v, Location base, UUID lastHit, Map<UUID, Double> dmg) {
        Mannequin m = boss == null ? null : boss.entity();
        Location deathLoc = m != null ? m.getLocation() : base;
        UtilEffects.spawn(UtilEffects.particles(v, "particles"), deathLoc.clone().add(0, 1, 0));
        UtilEffects.play(UtilEffects.sounds(v, "sounds"), deathLoc);
        if (boss != null) {
            boss.remove();
        }
        fireworks(base, v);
        drops(deathLoc, dmg);
        List<Map.Entry<UUID, Double>> ranking = new ArrayList<>(dmg.entrySet());
        ranking.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        String name = lastHit == null ? null : Bukkit.getOfflinePlayer(lastHit).getName();
        String killer = name == null ? "?" : name;
        long seconds = (System.currentTimeMillis() - beginAt) / 1000L;
        texts().broadcast("boss.victory", "%event%", displayName(), "%killer%", killer,
                "%time%", UtilText.formatDuration(seconds), "%players%", participants.size(), "%top%", topText(ranking));
        giveRewards(ranking, lastHit);
        giftRain(dmg);
        updateSidebar();
    }

    private String topText(List<Map.Entry<UUID, Double>> ranking) {
        int top = 5;
        double total = 0;
        for (Map.Entry<UUID, Double> e : ranking) {
            total += e.getValue();
        }
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < Math.min(top, ranking.size()); i++) {
            Map.Entry<UUID, Double> e = ranking.get(i);
            String name = Bukkit.getOfflinePlayer(e.getKey()).getName();
            lines.add(texts().format("boss.top-line", "%place%", i + 1, "%player%", name == null ? "?" : name,
                    "%damage%", UtilText.formatNumber(Math.round(e.getValue() * 10) / 10.0),
                    "%share%", total <= 0 ? 0 : (int) Math.round(e.getValue() / total * 100)));
        }
        return String.join("\n", lines);
    }

    private static List<Color> parseColors(List<String> raw) {
        List<Color> colors = new ArrayList<>();
        for (String c : raw) {
            try {
                colors.add(Color.fromRGB(Integer.parseInt(c.replace("#", "").trim(), 16)));
            } catch (NumberFormatException ignored) {
            }
        }
        return colors.isEmpty() ? List.of(Color.fromRGB(0xFF5555), Color.WHITE) : colors;
    }

    private void fireworks(Location at, ConfigurationSection v) {
        int count = v.getInt("fireworks.count", 6);
        List<Color> finalColors = parseColors(v.getStringList("fireworks.colors"));
        for (int i = 0; i < count; i++) {
            later(i * 5L + 1, () -> UtilEffects.firework(at.clone().add(Util.between(-4.0, 4.0), 1,
                    Util.between(-3.0, 3.0)), finalColors, 1));
        }
    }

    private void drops(Location at, Map<UUID, Double> dmg) {
        for (ItemStack it : plugin.rewards().items(rewardsCfg(), "drops")) {
            Item dropped = at.getWorld().dropItemNaturally(at, it);
            dropped.setGlowing(true);
        }
    }

    private boolean qualifies(double dealt, double bossMax) {
        ConfigurationSection r = rewardsCfg();
        return dealt >= r.getDouble("min-damage", 20) && dealt >= bossMax * r.getDouble("min-damage-percent", 0) / 100.0;
    }

    private void giftRain(Map<UUID, Double> dmg) {
        ConfigurationSection rain = rewardsCfg().getConfigurationSection("item-rain");
        if (rain == null || rain.getMapList("items").isEmpty()) {
            return;
        }
        int perPlayer = Math.max(1, rain.getInt("per-player", 2));
        double max = boss == null ? 1 : boss.maxHealth();
        long start = 40;
        int wave = 0;
        for (Player p : onlineParticipants()) {
            if (!qualifies(dmg.getOrDefault(p.getUniqueId(), 0.0), max)) {
                continue;
            }
            for (int i = 0; i < perPlayer; i++) {
                List<ItemStack> rolled = plugin.rewards().items(rain, "items");
                if (rolled.isEmpty()) {
                    continue;
                }
                final ItemStack stack = Util.pick(rolled);
                later(start + wave * 6L, () -> {
                    if (!p.isOnline()) {
                        return;
                    }
                    Location at = p.getLocation().clone().add(Util.between(-1.5, 1.5), 8, Util.between(-1.5, 1.5));
                    Item item = at.getWorld().dropItem(at, stack);
                    item.setOwner(p.getUniqueId());
                    item.setGlowing(true);
                    at.getWorld().spawnParticle(Particle.FIREWORK, at, 10, 0.2, 0.2, 0.2, 0.02);
                });
                wave++;
            }
        }
        if (wave > 0) {
            tell("boss.gift-rain");
        }
    }

    private void giveRewards(List<Map.Entry<UUID, Double>> ranking, UUID lastHit) {
        ConfigurationSection r = rewardsCfg();
        double max = boss == null ? 1 : boss.maxHealth();
        for (int i = 0; i < ranking.size(); i++) {
            Map.Entry<UUID, Double> e = ranking.get(i);
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null) {
                continue;
            }
            String dmgText = UtilText.formatNumber(Math.round(e.getValue() * 10) / 10.0);
            if (!qualifies(e.getValue(), max)) {
                texts().send(p, "rewards.not-enough", "%damage%", dmgText, "%min%", (long) r.getDouble("min-damage", 20));
                continue;
            }
            plugin.rewards().give(p, r, "participation");
            plugin.rewards().give(p, r, "places." + (i + 1));
            texts().send(p, "rewards.your-damage", "%damage%", dmgText, "%place%", i + 1);
        }
        if (lastHit != null) {
            Player p = Bukkit.getPlayer(lastHit);
            if (p != null) {
                plugin.rewards().give(p, r, "last-hit");
            }
        }
    }

    private void consolation() {
        ConfigurationSection c = rewardsCfg().getConfigurationSection("defeat");
        if (c == null || boss == null) {
            return;
        }
        double min = c.getDouble("min-damage", 50);
        for (Map.Entry<UUID, Double> e : boss.damageMap().entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null || e.getValue() < min) {
                continue;
            }
            plugin.rewards().give(p, c, "rewards");
        }
    }

    private void onEliminated(Player player, boolean died) {
        if (sidebar != null && !died) {
            sidebar.hide(player);
        }
        tell(died ? "event.player-died" : "event.player-left", "%player%", player.getName(), "%alive%", alive.size());
        if (alive.isEmpty() && phase == Phase.ACTIVE) {
            phase = Phase.ENDING;
            stage = Stage.ENDING;
            texts().broadcast("boss.defeat", "%event%", displayName(),
                    "%health%", boss == null ? 0 : (long) Math.ceil(boss.health()));
            consolation();
            later(60L, () -> stop(StopReason.FINISHED));
        }
    }

    private void onTimeout() {
        phase = Phase.ENDING;
        stage = Stage.ENDING;
        texts().broadcast("boss.timeout", "%event%", displayName(),
                "%health%", boss == null ? 0 : (long) Math.ceil(boss.health()));
        consolation();
        later(40L, () -> stop(StopReason.FINISHED));
    }

    public String info() {
        if (!isRunning()) {
            return texts().format("command.info-idle", "%next%", plugin.schedule().nextRunText());
        }
        if (phase == Phase.REGISTRATION) {
            return texts().format("command.info-registration", "%seconds%", registrationLeft, "%players%", participants.size());
        }
        return texts().format("command.info-fight", common());
    }

    public boolean forceCast(String ability) {
        return boss != null && stage == Stage.FIGHT && boss.cast(ability);
    }

    private void cleanupArena() {
        stage = Stage.NONE;
        beginAt = 0;
        if (sidebar != null) {
            sidebar.hideAll();
            sidebar = null;
        }
        if (boss != null) {
            boss.remove();
            boss = null;
        }
        if (ticket && bossSpawn != null) {
            bossSpawn.getChunk().removePluginChunkTicket(plugin);
            ticket = false;
        }
        if (bossBar != null) {
            for (UUID id : barViewers) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    p.hideBossBar(bossBar);
                }
            }
            barViewers.clear();
            bossBar = null;
        }
    }

    public boolean adminStart(CommandSender sender) {
        boolean ok = start(sender);
        if (ok && sender != null) {
            plugin.messages().send(sender, "event.started-by-admin", "%event%", displayName());
        }
        return ok;
    }

    public boolean adminStop(CommandSender sender) {
        if (!running) {
            if (sender != null) {
                plugin.messages().send(sender, "event.not-running", "%event%", displayName());
            }
            return false;
        }
        stop(StopReason.CANCELLED);
        return true;
    }

    public ManagerFight arenaOf(Player player) {
        return isParticipant(player.getUniqueId()) ? this : null;
    }

    public boolean isAliveInArena(Player player) {
        return isAlive(player.getUniqueId());
    }

    public void joinCommand(Player player) {
        String error = join(player);
        if (error != null) {
            texts().send(player, error, "%event%", displayName());
        }
    }

    public void leaveCommand(Player player) {
        if (!isParticipant(player.getUniqueId())) {
            plugin.messages().send(player, "event.not-in-event");
            return;
        }
        leave(player);
    }

    public void onJoin(Player player) {
        if (running) {
            onPlayerJoin(player);
        }
    }

    public void onQuit(Player player) {
        if (running) {
            onPlayerQuit(player);
        }
    }
}
