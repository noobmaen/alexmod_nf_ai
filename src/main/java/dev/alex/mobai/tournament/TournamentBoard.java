package dev.alex.mobai.tournament;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ScoreHolder;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

/** Shared sidebar rendering for tournament and live-series state. */
final class TournamentBoard {
    private static final String OBJECTIVE = "alexai";
    private static final int MAX_LINES = 15;

    private TournamentBoard() {}

    static void update(ServerLevel level, Component title, List<String> lines) {
        Scoreboard scoreboard = level.getScoreboard();
        Objective objective = scoreboard.getObjective(OBJECTIVE);
        if (objective == null) {
            objective = scoreboard.addObjective(OBJECTIVE, ObjectiveCriteria.DUMMY, title,
                    ObjectiveCriteria.RenderType.INTEGER, false, null);
        } else {
            objective.setDisplayName(title);
        }
        scoreboard.setDisplayObjective(DisplaySlot.SIDEBAR, objective);
        for (int i = 0; i < MAX_LINES; i++) {
            var access = scoreboard.getOrCreatePlayerScore(ScoreHolder.forNameOnly("alexai.line." + i), objective);
            access.set(MAX_LINES - i);
            access.display(Component.literal(i < lines.size() ? lines.get(i) : " "));
        }
    }

    static void clear(ServerLevel level) {
        Scoreboard scoreboard = level.getScoreboard();
        Objective objective = scoreboard.getObjective(OBJECTIVE);
        if (objective != null) scoreboard.removeObjective(objective);
    }
}
