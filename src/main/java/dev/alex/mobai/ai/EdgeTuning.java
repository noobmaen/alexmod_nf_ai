package dev.alex.mobai.ai;

/**
 * Tunable parts of the edge-peek cycle. Shared with any mob that slides round
 * cover; the ranger's experimental profiles keep the defaults unchanged.
 *
 * <p>movePost: after enough peeks, try crossing to another nearby post.
 * swapSide: if that crossing is unavailable, try the other side of this post.
 * peekExtra: clearance past the sight line for an isolated post (a tree trunk).
 * wallExtra: the same for a column that is part of a wider wall.
 * counterFire: wait inside cover while the opponent holds a fully drawn bow
 * instead of stepping into a ready arrow.
 */
public record EdgeTuning(int shotsBeforeTurn, int crossBonus, double peekExtra, double wallExtra,
                         boolean swapSide, boolean movePost, boolean counterFire) {
    /** The original six knobs; counter-fire stays off unless a profile asks for it. */
    public EdgeTuning(int shotsBeforeTurn, int crossBonus, double peekExtra, double wallExtra,
                      boolean swapSide, boolean movePost) {
        this(shotsBeforeTurn, crossBonus, peekExtra, wallExtra, swapSide, movePost, false);
    }

    public static final EdgeTuning DEFAULT = new EdgeTuning(2, 0, 0.08, 0.08, true, true);
}
