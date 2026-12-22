package mutestudio.mutestudio.util;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class UtilSidebar {
    private static final int MAX_LINES = 15;
    private final Scoreboard board;
    private final Objective objective;
    private final Map<UUID, Scoreboard> previous = new HashMap<>();

    public UtilSidebar(String title) {
        board = Bukkit.getScoreboardManager().getNewScoreboard();
        objective = board.registerNewObjective("mny", Criteria.DUMMY, UtilText.color(title));
        objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        objective.numberFormat(NumberFormat.blank());
    }

    public void title(String title) {
        objective.displayName(UtilText.color(title));
    }

    public void lines(List<String> lines) {
        int count = Math.min(MAX_LINES, lines.size());
        for (int i = 0; i < MAX_LINES; i++) {
            String entry = "l" + i;
            if (i < count) {
                Score score = objective.getScore(entry);
                score.setScore(count - i);
                score.customName(UtilText.color(lines.get(i)));
            } else {
                board.resetScores(entry);
            }
        }
    }

    public void show(Player player) {
        if (!previous.containsKey(player.getUniqueId())) {
            previous.put(player.getUniqueId(), player.getScoreboard());
        }
        if (player.getScoreboard() != board) {
            player.setScoreboard(board);
        }
    }

    public boolean shows(Player player) {
        return previous.containsKey(player.getUniqueId());
    }

    public void hide(Player player) {
        Scoreboard prev = previous.remove(player.getUniqueId());
        if (player.getScoreboard() == board) {
            player.setScoreboard(prev != null ? prev : Bukkit.getScoreboardManager().getMainScoreboard());
        }
    }

    public void hideAll() {
        for (UUID id : List.copyOf(previous.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                hide(p);
            }
        }
        previous.clear();
    }
}
