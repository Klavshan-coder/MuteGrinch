package mutestudio.mutestudio.listener;

import java.util.List;
import java.util.Locale;
import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.config.Config.ConfigFile;
import mutestudio.mutestudio.manager.ManagerEntity;
import mutestudio.mutestudio.manager.ManagerFight;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.projectiles.ProjectileSource;

public final class Listener implements org.bukkit.event.Listener {
    private final MuteGrinch plugin;

    public Listener(MuteGrinch plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            plugin.data().loadBlocking(event.getUniqueId(), event.getName());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        plugin.data().get(p).name(p.getName());
        plugin.fight().onJoin(p);
        if (plugin.restore().hasPending(p)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && !plugin.fight().isAliveInArena(p)) {
                    plugin.restore().restore(p, true);
                    plugin.messages().send(p, "event.restored");
                }
            }, 10L);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        ManagerFight arena = plugin.fight().arenaOf(p);
        if (arena != null) {
            arena.handleQuit(p);
        }
        plugin.fight().onQuit(p);
        plugin.data().unload(p);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        ManagerFight arena = plugin.fight().arenaOf(p);
        if (arena == null || !arena.isAlive(p.getUniqueId())) {
            return;
        }
        event.deathMessage(null);
        arena.handleDeath(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        ManagerFight arena = plugin.fight().arenaOf(p);
        if (arena != null && arena.isAlive(p.getUniqueId())) {
            Location back = arena.respawnPoint(p);
            if (back != null) {
                event.setRespawnLocation(back);
            }
            return;
        }
        if (!plugin.restore().hasPending(p) || plugin.fight().isAliveInArena(p)) {
            return;
        }
        Location loc = plugin.restore().pendingLocation(p);
        if (loc != null) {
            event.setRespawnLocation(loc);
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                plugin.restore().restore(p, false);
            }
        }, 1L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        ManagerFight arena = plugin.fight().arenaOf(p);
        if (arena == null || !arena.isAlive(p.getUniqueId()) || p.hasPermission("mutegrinch.bypass.commands")) {
            return;
        }
        String msg = event.getMessage().substring(1);
        String label = msg.split(" ")[0].toLowerCase(Locale.ROOT);
        if (label.contains(":")) {
            label = label.substring(label.indexOf(':') + 1);
        }
        if (label.equals("mutegrinch") || label.equals("mg") || label.equals("mny")) {
            return;
        }
        List<String> blocked = arena.rules().getStringList("blocked-commands");
        boolean deny = blocked.contains("*")
                ? !arena.rules().getStringList("allowed-commands").contains(label)
                : blocked.contains(label);
        if (deny) {
            event.setCancelled(true);
            plugin.messages().send(p, "event.command-blocked");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        org.bukkit.inventory.ItemStack it = event.getItemDrop().getItemStack();
        if (it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(mutestudio.mutestudio.util.Util.EVENT_ITEM)) {
            event.setCancelled(true);
            return;
        }
        ManagerFight arena = plugin.fight().arenaOf(event.getPlayer());
        if (arena != null && arena.isAlive(event.getPlayer().getUniqueId()) && !arena.rules().getBoolean("allow-item-drop", false)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        ManagerFight arena = plugin.fight().arenaOf(event.getPlayer());
        if (arena != null && arena.isAlive(event.getPlayer().getUniqueId()) && !arena.rules().getBoolean("allow-block-break", false)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        ManagerFight arena = plugin.fight().arenaOf(event.getPlayer());
        if (arena != null && arena.isAlive(event.getPlayer().getUniqueId()) && !arena.rules().getBoolean("allow-block-place", false)) {
            event.setCancelled(true);
        }
    }

    private static Player playerDamager(Entity damager) {
        if (damager instanceof Player p) {
            return p;
        }
        if (damager instanceof Projectile proj) {
            ProjectileSource src = proj.getShooter();
            if (src instanceof Player p) {
                return p;
            }
        }
        return null;
    }

    private static Entity rootDamager(Entity damager) {
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Entity e) {
            return e;
        }
        return damager;
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onSpecialDamage(EntityDamageEvent event) {
        Entity victim = event.getEntity();

        if (event instanceof EntityDamageByEntityEvent byEntity && byEntity.getDamager() instanceof Firework fw
                && ManagerEntity.isTemp(fw)) {
            event.setCancelled(true);
            return;
        }
        if (!ManagerEntity.isTemp(victim)) {
            return;
        }
        String tag = ManagerEntity.tag(victim);
        if ("boss".equals(tag)) {
            event.setCancelled(true);
            ManagerFight fight = plugin.fight();
            if (fight != null && fight.boss() != null && fight.boss().isBoss(victim.getUniqueId())
                    && event instanceof EntityDamageByEntityEvent byEntity) {
                Player p = playerDamager(byEntity.getDamager());
                if (p != null) {
                    fight.handleBossDamage(p, event.getFinalDamage());
                }
            }
        } else if ("gift".equals(tag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPvp(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = playerDamager(event.getDamager());
        if (attacker == null || attacker.equals(victim)) {
            return;
        }
        if (event.getDamager() instanceof Snowball) {
            return;
        }
        ManagerFight va = plugin.fight().arenaOf(victim);
        ManagerFight aa = plugin.fight().arenaOf(attacker);
        if ((va != null && va.isAlive(victim.getUniqueId())) || (aa != null && aa.isAlive(attacker.getUniqueId()))) {
            boolean sameEvent = va != null && va == aa;
            if (!sameEvent || !va.rules().getBoolean("allow-pvp", false)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLethal(EntityDamageEvent event) {
        if (event.getEntity() instanceof LivingEntity entity && !(entity instanceof Player) && ManagerEntity.isTemp(entity)
                && event.getFinalDamage() >= entity.getHealth()) {
            entity.customName(null);
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        Player killer = entity.getKiller();
        if (!ManagerEntity.isTemp(entity)) {
            return;
        }
        if (plugin.configs().get(ConfigFile.CONFIG).getBoolean("events.clear-mob-drops", true)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
        String tag = ManagerEntity.tag(entity);
        if (tag == null) {
            return;
        }
        switch (tag) {
            case "boss_minion" -> {
                ManagerFight fight = plugin.fight();
                if (fight != null && fight.boss() != null) {
                    fight.boss().onSummonDeath(entity.getUniqueId());
                }
            }
            default -> plugin.tracker().untrack(entity.getUniqueId());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustEvent event) {
        if (event instanceof EntityCombustByEntityEvent || event instanceof EntityCombustByBlockEvent) {
            return;
        }
        if (ManagerEntity.isTemp(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        Entity e = event.getEntity();
        if (!ManagerEntity.isTemp(e) || !(event.getTarget() instanceof Player target)) {
            return;
        }
        String tag = ManagerEntity.tag(e);
        if ("boss_minion".equals(tag)) {
            ManagerFight fight = plugin.fight();
            if (fight == null || !fight.isAlive(target.getUniqueId())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onSnowball(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof Snowball ball)) {
            return;
        }
        String btag = ManagerEntity.tag(ball);
        if (btag != null && btag.startsWith("boss_snowball")) {
            if (event.getHitEntity() instanceof Player victim) {
                ManagerFight fight = plugin.fight();
                if (fight != null && fight.boss() != null) {
                    fight.boss().onSnowballHit(victim, btag.contains(":") ? btag.substring(btag.indexOf(':') + 1) : "snowball_barrage");
                }
            }
            return;
        }
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities()) {
            if (ManagerEntity.isTemp(e) && !plugin.tracker().isTracked(e.getUniqueId())) {
                e.remove();
            }
        }
    }
}
