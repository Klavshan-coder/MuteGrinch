package mutestudio.mutestudio.command;

import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.config.Config.ConfigFile;
import mutestudio.mutestudio.manager.ManagerFight;
import mutestudio.mutestudio.util.Util;
import mutestudio.mutestudio.util.UtilText;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;

public final class Command implements TabExecutor {
    private static final List<String> SUBS = List.of("help", "info", "join", "leave", "start", "now", "skip", "stop", "cast",
            "setspawn", "locations", "item", "reload");
    private static final List<String> POINTS = List.of("arena", "boss");

    private final MuteGrinch plugin;

    public Command(MuteGrinch plugin) {
        this.plugin = plugin;
    }

    private ManagerFight fight() {
        return plugin.fight();
    }

    private static String permFor(String sub) {
        return switch (sub) {
            case "start", "now", "skip", "stop" -> "start";
            case "locations" -> "setspawn";
            default -> sub;
        };
    }

    private boolean perm(CommandSender sender, String sub) {
        String node = permFor(sub);
        if (sender.hasPermission("mutegrinch.command." + node) || sender.hasPermission("mutegrinch.admin")) {
            return true;
        }
        plugin.messages().send(sender, "command.no-permission");
        return false;
    }

    private Player player(CommandSender sender) {
        if (sender instanceof Player p) {
            return p;
        }
        plugin.messages().send(sender, "command.players-only");
        return null;
    }

    @Override
    public boolean onCommand(CommandSender sender, org.bukkit.command.Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            plugin.messages().send(sender, "command.help");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("boss") && args.length > 1) {
            String[] shifted = new String[args.length - 1];
            System.arraycopy(args, 1, shifted, 0, shifted.length);
            return onCommand(sender, command, label, shifted);
        }
        if (SUBS.contains(sub) && !sub.equals("info") && !perm(sender, sub.equals("leave") ? "join" : sub)) {
            return true;
        }
        switch (sub) {
            case "info" -> sender.sendMessage(UtilText.color(fight().info()));
            case "join" -> handleJoin(sender);
            case "leave" -> handleLeave(sender);
            case "start" -> fight().adminStart(sender);
            case "now" -> handleNow(sender);
            case "skip" -> handleSkip(sender);
            case "stop" -> handleStop(sender);
            case "cast" -> handleCast(sender, args);
            case "setspawn" -> handleSetSpawn(sender, args);
            case "locations" -> handleLocations(sender);
            case "item" -> handleItem(sender, args);
            case "reload" -> handleReload(sender);
            default -> plugin.messages().send(sender, "command.unknown");
        }
        return true;
    }

    private void handleJoin(CommandSender sender) {
        Player p = player(sender);
        if (p != null) {
            fight().joinCommand(p);
        }
    }

    private void handleLeave(CommandSender sender) {
        Player p = player(sender);
        if (p != null) {
            fight().leaveCommand(p);
        }
    }

    private void handleNow(CommandSender sender) {
        ManagerFight fight = fight();
        if (!fight.isRunning() && !fight.adminStart(sender)) {
            return;
        }
        if (sender instanceof Player self && !fight.participants().contains(self.getUniqueId())) {
            fight.join(self);
        }
        handleSkip(sender);
    }

    private void handleSkip(CommandSender sender) {
        fight().texts().send(sender, fight().forceBegin() ? "command.skipped" : "command.not-registration");
    }

    private void handleStop(CommandSender sender) {
        if (fight().adminStop(sender)) {
            plugin.messages().send(sender, "event.stopped-by-admin", "%event%", fight().displayName());
        }
    }

    private void handleCast(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.messages().send(sender, "command.usage", "%usage%", "/mg cast <способность>");
            return;
        }
        fight().texts().send(sender, fight().forceCast(args[1].toLowerCase(Locale.ROOT)) ? "command.cast-ok" : "command.cast-fail",
                "%ability%", args[1]);
    }

    private void handleReload(CommandSender sender) {
        plugin.reload();
        plugin.messages().send(sender, "command.reloaded");
    }

    private void handleItem(CommandSender sender, String[] args) {
        String action = args.length < 2 ? "list" : args[1].toLowerCase(Locale.ROOT);
        YamlConfiguration items = plugin.configs().get(ConfigFile.BOSS_ITEMS);
        ConfigurationSection all = items.getConfigurationSection("items");
        switch (action) {
            case "list" -> {
                List<String> names = all == null ? List.of() : List.copyOf(all.getKeys(false));
                plugin.messages().send(sender, "item.list", "%count%", names.size(),
                        "%items%", names.isEmpty() ? "—" : String.join(", ", names));
            }
            case "save" -> {
                Player p = player(sender);
                if (p == null) {
                    return;
                }
                if (args.length < 3 || !args[2].matches("[A-Za-z0-9_-]{1,40}")) {
                    plugin.messages().send(sender, "command.usage", "%usage%", "/mg item save <id> (латиница, цифры, _ -)");
                    return;
                }
                org.bukkit.inventory.ItemStack hand = p.getInventory().getItemInMainHand();
                if (hand.getType().isAir()) {
                    plugin.messages().send(sender, "item.empty-hand");
                    return;
                }
                org.bukkit.inventory.ItemStack copy = hand.clone();
                copy.setAmount(1);
                items.set("items." + args[2], copy);
                if (!plugin.configs().save(ConfigFile.BOSS_ITEMS)) {
                    plugin.messages().send(sender, "command.save-failed");
                    return;
                }
                plugin.messages().send(sender, "item.saved", "%id%", args[2]);
            }
            case "give" -> {
                if (args.length < 3) {
                    plugin.messages().send(sender, "command.usage", "%usage%", "/mg item give <id> [игрок] [кол-во]");
                    return;
                }
                org.bukkit.inventory.ItemStack it = items.getItemStack("items." + args[2]);
                if (it == null) {
                    plugin.messages().send(sender, "item.not-found", "%id%", args[2]);
                    return;
                }
                Player target = args.length >= 4 ? org.bukkit.Bukkit.getPlayerExact(args[3]) : (sender instanceof Player self ? self : null);
                if (target == null) {
                    plugin.messages().send(sender, "command.player-not-found", "%player%", args.length >= 4 ? args[3] : "?");
                    return;
                }
                int amount = 1;
                if (args.length >= 5) {
                    try {
                        amount = Math.max(1, Integer.parseInt(args[4]));
                    } catch (NumberFormatException e) {
                        plugin.messages().send(sender, "command.usage", "%usage%", "/mg item give <id> [игрок] [кол-во]");
                        return;
                    }
                }
                mutestudio.mutestudio.manager.ManagerReward.giveItem(target, it.clone(), amount);
                plugin.messages().send(sender, "item.given", "%id%", args[2], "%player%", target.getName(), "%amount%", amount);
            }
            case "remove" -> {
                if (args.length < 3 || !items.isSet("items." + args[2])) {
                    plugin.messages().send(sender, "item.not-found", "%id%", args.length < 3 ? "?" : args[2]);
                    return;
                }
                items.set("items." + args[2], null);
                if (!plugin.configs().save(ConfigFile.BOSS_ITEMS)) {
                    plugin.messages().send(sender, "command.save-failed");
                    return;
                }
                plugin.messages().send(sender, "item.removed", "%id%", args[2]);
            }
            default -> plugin.messages().send(sender, "command.usage", "%usage%", "/mg item <save|give|list|remove>");
        }
    }

    private void handleSetSpawn(CommandSender sender, String[] args) {
        Player p = player(sender);
        if (p == null) {
            return;
        }
        if (args.length < 2 || !POINTS.contains(args[1].toLowerCase(Locale.ROOT))) {
            plugin.messages().send(sender, "command.usage", "%usage%", "/mg setspawn <arena|boss>");
            return;
        }
        Location loc = p.getLocation();
        String point = args[1].toLowerCase(Locale.ROOT);
        YamlConfiguration locs = plugin.configs().get(ConfigFile.LOCATIONS);
        setPoint(locs, point.equals("arena") ? "arenas.grinch-fight.spawn" : "arenas.grinch-fight.boss", loc);
        if (!plugin.configs().save(ConfigFile.LOCATIONS)) {
            plugin.messages().send(sender, "command.save-failed");
            return;
        }
        plugin.messages().send(sender, "command.point-set", "%point%", point, "%x%", loc.getBlockX(), "%y%", loc.getBlockY(),
                "%z%", loc.getBlockZ(), "%world%", loc.getWorld().getName());
    }

    private void handleLocations(CommandSender sender) {
        YamlConfiguration locs = plugin.configs().get(ConfigFile.LOCATIONS);
        String[][] points = {{"arena", "arenas.grinch-fight.spawn"}, {"boss", "arenas.grinch-fight.boss"}};
        plugin.messages().send(sender, "command.locations-header");
        for (String[] p : points) {
            Location loc = Util.read(locs.getConfigurationSection(p[1]), null, p[1]);
            String status = loc == null ? plugin.messages().format("command.location-missing")
                    : plugin.messages().format("command.location-ok", "%world%", loc.getWorld().getName(),
                    "%x%", loc.getBlockX(), "%y%", loc.getBlockY(), "%z%", loc.getBlockZ());
            plugin.messages().send(sender, "command.locations-line", "%point%", p[0], "%status%", status);
        }
        plugin.messages().send(sender, "command.locations-radius", "%radius%", locs.getDouble("arenas.grinch-fight.radius", 40));
    }

    private void setPoint(YamlConfiguration yaml, String path, Location loc) {
        ConfigurationSection s = yaml.getConfigurationSection(path);
        if (s == null) {
            s = yaml.createSection(path);
        }
        Util.write(s, loc);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, org.bukkit.command.Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(SUBS.stream().filter(s -> s.equals("help") || s.equals("info") || s.equals("join") || s.equals("leave")
                    || sender.hasPermission("mutegrinch.command." + permFor(s)) || sender.hasPermission("mutegrinch.admin")).toList(), args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if (sub.equals("setspawn")) {
                return filter(POINTS, args[1]);
            }
            if (sub.equals("item")) {
                return filter(List.of("save", "give", "list", "remove"), args[1]);
            }
            if (sub.equals("cast")) {
                ConfigurationSection ab = plugin.configs().get(ConfigFile.BOSS_ABILITIES).getConfigurationSection("abilities");
                return ab == null ? List.of() : filter(List.copyOf(ab.getKeys(false)), args[1]);
            }
        }
        if (args.length == 3 && sub.equals("item") && (args[1].equalsIgnoreCase("give") || args[1].equalsIgnoreCase("remove"))) {
            ConfigurationSection all = plugin.configs().get(ConfigFile.BOSS_ITEMS).getConfigurationSection("items");
            return all == null ? List.of() : filter(List.copyOf(all.getKeys(false)), args[2]);
        }
        if (args.length == 4 && sub.equals("item") && args[1].equalsIgnoreCase("give")) {
            return null;
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }
}
