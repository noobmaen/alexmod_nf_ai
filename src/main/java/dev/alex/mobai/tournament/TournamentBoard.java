package dev.alex.mobai.tournament;

import java.util.Arrays;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.chat.numbers.FixedFormat;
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
    /** Width budget for the default Minecraft font, rounded up to keep layouts stable. */
    private static final int GLYPH_WIDTH = 6;
    private static final int SPACE_WIDTH = 4;

    private TournamentBoard() {}

    /**
     * One sidebar row. The left component is left aligned; the optional right
     * component is rendered against the right edge of the panel.
     */
    record Row(Component left, Component right) {
        static Row text(Component left) {
            return new Row(left, null);
        }

        static Row stat(String label, String value, ChatFormatting valueStyle) {
            return new Row(Component.literal(label).withStyle(ChatFormatting.GRAY),
                    Component.literal(value).withStyle(valueStyle));
        }

        static Row heading(String label) {
            return text(Component.literal(label).withStyle(ChatFormatting.YELLOW, ChatFormatting.BOLD));
        }

        static Row empty() {
            return new Row(Component.empty(), null);
        }
    }

    /**
     * @param minWidthChars smallest stable panel width, in font cells. The board
     *                      pads a blank row to this width so the sidebar does
     *                      not resize as fights and rankings change.
     */
    static void update(ServerLevel level, Component title, List<Row> rows, int minWidthChars) {
        Scoreboard scoreboard = level.getScoreboard();
        Objective objective = scoreboard.getObjective(OBJECTIVE);
        if (objective == null) {
            objective = scoreboard.addObjective(OBJECTIVE, ObjectiveCriteria.DUMMY, title,
                    ObjectiveCriteria.RenderType.INTEGER, false, BlankFormat.INSTANCE);
        } else {
            objective.setDisplayName(title);
            if (!(objective.numberFormat() instanceof BlankFormat)) {
                objective.setNumberFormat(BlankFormat.INSTANCE);
            }
        }
        scoreboard.setDisplayObjective(DisplaySlot.SIDEBAR, objective);

        Row[] display = new Row[MAX_LINES];
        Arrays.fill(display, Row.empty());
        for (int i = 0; i < Math.min(MAX_LINES, rows.size()); i++) {
            Row row = rows.get(i);
            if (row != null) display[i] = row;
        }

        int anchor = widthAnchor(display);
        if (anchor >= 0 && minWidthChars > 0) {
            int targetWidth = minWidthChars * GLYPH_WIDTH;
            int spaces = (targetWidth + SPACE_WIDTH - 1) / SPACE_WIDTH;
            Row row = display[anchor];
            display[anchor] = Row.text(row.left().copy().append(Component.literal(" ".repeat(spaces))));
        }

        for (int i = 0; i < MAX_LINES; i++) {
            var access = scoreboard.getOrCreatePlayerScore(ScoreHolder.forNameOnly("alexai.line." + i), objective);
            access.set(MAX_LINES - i);
            Row row = display[i];
            access.display(row.left());
            access.numberFormatOverride(row.right() == null ? null : new FixedFormat(row.right()));
        }
    }

    /** Prefer an empty row so padding is invisible and cannot disturb a value column. */
    private static int widthAnchor(Row[] rows) {
        for (int i = 0; i < rows.length; i++) {
            if (rows[i].right() == null && rows[i].left().getString().isEmpty()) return i;
        }
        for (int i = 0; i < rows.length; i++) {
            if (rows[i].right() == null) return i;
        }
        return -1;
    }

    /** Compact label for an arena name such as {@code maze-2-square_vs_parapet}. */
    static String arenaTag(String arena) {
        int first = arena.indexOf('-');
        if (first > 0) {
            int second = arena.indexOf('-', first + 1);
            if (second > first + 1) return arena.substring(0, second);
        }
        return arena.length() <= 12 ? arena : midpoint(arena, 12);
    }

    /** Shorten from the middle, keeping the distinguishing prefix and suffix. */
    static String midpoint(String value, int maxChars) {
        if (value.length() <= maxChars) return value;
        if (maxChars <= 1) return value.substring(0, Math.max(0, maxChars));
        int head = (maxChars - 1) / 2;
        int tail = maxChars - 1 - head;
        // ASCII marker: unifont fallback glyphs can be wider than the 6px budget.
        return value.substring(0, head) + "~" + value.substring(value.length() - tail);
    }

    static void clear(ServerLevel level) {
        Scoreboard scoreboard = level.getScoreboard();
        Objective objective = scoreboard.getObjective(OBJECTIVE);
        if (objective != null) scoreboard.removeObjective(objective);
    }
}
