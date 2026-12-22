package mutestudio.mutestudio.manager;

import mutestudio.mutestudio.MuteGrinch;
import mutestudio.mutestudio.config.Config.ConfigFile;
import mutestudio.mutestudio.util.Util;
import mutestudio.mutestudio.util.UtilText;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.logging.Level;

public final class ManagerSchedule {
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final MuteGrinch plugin;
    private final File stateFile;
    private YamlConfiguration state;
    private BukkitTask schedulerTask;

    public ManagerSchedule(MuteGrinch plugin) {
        this.plugin = plugin;
        this.stateFile = new File(plugin.getDataFolder(), "data/state.yml");
        loadState();
    }

    public void start() {
        stop();
        schedulerTask = Bukkit.getScheduler().runTaskTimer(plugin, this::schedulerTick, 100L, 20L);
    }

    public void stop() {
        if (schedulerTask != null) {
            schedulerTask.cancel();
            schedulerTask = null;
        }
    }

    public ZoneId zone() {
        try {
            return ZoneId.of(plugin.configs().get(ConfigFile.CONFIG).getString("timezone", plugin.configs().get(ConfigFile.CONFIG).getString("settings.timezone", "Europe/Moscow")));
        } catch (Exception e) {
            return ZoneId.systemDefault();
        }
    }

    private ConfigurationSection schedule() {
        return plugin.fight().scheduleConfig();
    }

    private boolean scheduleOn() {
        ConfigurationSection s = schedule();
        return s != null && s.getBoolean("enabled", false)
                && plugin.configs().get(ConfigFile.CONFIG).getBoolean("scheduler.enabled", true);
    }

    private static java.util.Set<java.time.DayOfWeek> days(ConfigurationSection s) {
        java.util.Set<java.time.DayOfWeek> out = java.util.EnumSet.noneOf(java.time.DayOfWeek.class);
        for (String d : s.getStringList("days")) {
            String v = d.trim().toUpperCase(java.util.Locale.ROOT);
            try {
                out.add(java.time.DayOfWeek.of(Integer.parseInt(v)));
                continue;
            } catch (Exception ignored) {
            }
            switch (v) {
                case "ПН", "ПОНЕДЕЛЬНИК" -> out.add(java.time.DayOfWeek.MONDAY);
                case "ВТ", "ВТОРНИК" -> out.add(java.time.DayOfWeek.TUESDAY);
                case "СР", "СРЕДА" -> out.add(java.time.DayOfWeek.WEDNESDAY);
                case "ЧТ", "ЧЕТВЕРГ" -> out.add(java.time.DayOfWeek.THURSDAY);
                case "ПТ", "ПЯТНИЦА" -> out.add(java.time.DayOfWeek.FRIDAY);
                case "СБ", "СУББОТА" -> out.add(java.time.DayOfWeek.SATURDAY);
                case "ВС", "ВОСКРЕСЕНЬЕ" -> out.add(java.time.DayOfWeek.SUNDAY);
                default -> {
                    try {
                        out.add(java.time.DayOfWeek.valueOf(v));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        }
        return out;
    }

    private static boolean usesTimes(ConfigurationSection s) {
        String mode = s.getString("mode", "");
        if (mode.equalsIgnoreCase("INTERVAL")) {
            return false;
        }
        return mode.equalsIgnoreCase("TIMES") || !s.getStringList("times").isEmpty();
    }

    public long nextRunMillis() {
        ConfigurationSection s = schedule();
        if (s == null || !scheduleOn()) {
            return -1;
        }
        if (usesTimes(s)) {
            java.util.Set<java.time.DayOfWeek> allowed = days(s);
            LocalDateTime now = LocalDateTime.now(zone());
            LocalDateTime best = null;
            for (String t : s.getStringList("times")) {
                LocalTime lt;
                try {
                    lt = LocalTime.parse(t.length() == 4 ? "0" + t : t);
                } catch (Exception ex) {
                    continue;
                }
                for (int d = 0; d <= 7; d++) {
                    LocalDateTime c = LocalDateTime.of(LocalDate.now(zone()).plusDays(d), lt);
                    if (!c.isAfter(now) || (!allowed.isEmpty() && !allowed.contains(c.getDayOfWeek()))) {
                        continue;
                    }
                    if (best == null || c.isBefore(best)) {
                        best = c;
                    }
                    break;
                }
            }
            return best == null ? -1 : best.atZone(zone()).toInstant().toEpochMilli();
        }
        long next = nextRun();
        return next <= 0 ? -1 : next;
    }

    private void schedulerTick() {
        ConfigurationSection root = plugin.configs().get(ConfigFile.CONFIG);
        ConfigurationSection s = schedule();
        if (!root.getBoolean("scheduler.enabled", true) || s == null || !s.getBoolean("enabled", false)) {
            return;
        }
        ManagerFight e = plugin.fight();
        int minOnline = s.getInt("min-online", root.getInt("scheduler.min-online", 1));
        LocalDateTime now = LocalDateTime.now(zone());
        String hm = now.format(HM);
        long millis = System.currentTimeMillis();
        if (usesTimes(s)) {
            java.util.Set<java.time.DayOfWeek> allowed = days(s);
            String key = now.toLocalDate() + " " + hm;
            if (s.getStringList("times").contains(hm) && (allowed.isEmpty() || allowed.contains(now.getDayOfWeek()))
                    && !key.equals(lastFired())) {
                lastFired(key);
                saveState();
                tryAutoStart(e, minOnline);
            }
            return;
        }
        if (!s.isSet("interval-minutes")) {
            return;
        }
        long next = nextRun();
        if (next <= 0 || millis >= next) {
            nextRun(millis + rollInterval(s));
            saveState();
            if (next > 0) {
                tryAutoStart(e, minOnline);
            }
        }
    }

    private long rollInterval(ConfigurationSection s) {
        return Math.max(1, Util.rollRange(s.get("interval-minutes"), 60)) * 60_000L;
    }

    private void tryAutoStart(ManagerFight e, int minOnline) {
        if (e.isRunning()) {
            return;
        }
        if (Bukkit.getOnlinePlayers().size() < minOnline) {
            e.onAutoStartSkipped(minOnline);
            return;
        }
        e.start(null);
    }

    public String nextRunText() {
        ManagerFight e = plugin.fight();
        if (e.isRunning()) {
            return plugin.messages().format("event.next-now");
        }
        if (!scheduleOn()) {
            return plugin.messages().format("event.next-manual");
        }
        long next = nextRunMillis();
        if (next <= 0) {
            return "-";
        }
        return UtilText.formatDuration(Math.max(0, (next - System.currentTimeMillis()) / 1000L));
    }

    private void loadState() {
        File parent = stateFile.getParentFile();
        if (!parent.exists() && !parent.mkdirs()) {
            plugin.getLogger().warning("Не удалось создать папку data");
        }
        state = new YamlConfiguration();
        if (stateFile.exists()) {
            try {
                state.load(stateFile);
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "state.yml повреждён, расписание сброшено", ex);
            }
        }
    }

    private void saveState() {
        try {
            state.save(stateFile);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "Не удалось сохранить state.yml", ex);
        }
    }

    private long nextRun() {
        return state.getLong("scheduler.grinch_fight.next", 0);
    }

    private void nextRun(long time) {
        state.set("scheduler.grinch_fight.next", time);
    }

    private String lastFired() {
        return state.getString("scheduler.grinch_fight.last-fired", "");
    }

    private void lastFired(String key) {
        state.set("scheduler.grinch_fight.last-fired", key);
    }
}
