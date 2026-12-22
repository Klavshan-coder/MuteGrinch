package mutestudio.mutestudio.hook;

import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.manager.ManagerFight;
import mutestudio.mutestudio.util.UtilText;
import me.clip.placeholderapi.PlaceholderAPI;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

public final class Hook extends PlaceholderExpansion {
    private final MuteGrinch plugin;

    public Hook(MuteGrinch plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "mutegrinch";
    }

    @Override
    public String getAuthor() {
        return "MuteStudio";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer offline, String params) {
        switch (params) {
            case "boss_health", "boss_max_health" -> {
                ManagerFight fight = plugin.fight();
                if (fight == null || fight.boss() == null) {
                    return "0";
                }
                return String.valueOf((long) (params.equals("boss_health") ? fight.boss().health() : fight.boss().maxHealth()));
            }
            case "boss_phase", "boss_phase_name", "boss_percent", "boss_alive", "boss_stage", "boss_next" -> {
                ManagerFight fight = plugin.fight();
                if (fight == null) {
                    return "";
                }
                if (params.equals("boss_next")) {
                    return plugin.schedule().nextRunText();
                }
                if (params.equals("boss_stage")) {
                    return fight.isRunning() ? (fight.phase() == ManagerFight.Phase.REGISTRATION
                            ? "REGISTRATION" : fight.stage().name()) : "IDLE";
                }
                if (params.equals("boss_alive")) {
                    return String.valueOf(fight.isRunning() ? fight.alivePlayers().size() : 0);
                }
                if (fight.boss() == null) {
                    return params.equals("boss_phase_name") ? "" : "0";
                }
                return switch (params) {
                    case "boss_phase" -> String.valueOf(fight.boss().phaseNumber());
                    case "boss_phase_name" -> fight.boss().phaseName();
                    default -> String.valueOf((int) Math.ceil(fight.boss().health() / fight.boss().maxHealth() * 100));
                };
            }
            default -> {
            }
        }
        if (params.equals("running_grinch_fight") || params.equals("boss_running")) {
            return plugin.fight().isRunning() ? "true" : "false";
        }
        if (params.equals("next_grinch_fight")) {
            return plugin.schedule().nextRunText();
        }
        return null;
    }

    public static String apply(Player player, String text) {
        return PlaceholderAPI.setPlaceholders(player, text);
    }
}
