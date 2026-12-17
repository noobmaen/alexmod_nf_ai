package dev.alex.mobai.ai;

/**
 * Tunable parts of the edge-peek cycle. Shared with any mob that slides round
 * cover; the ranger's experimental profiles keep the defaults unchanged.
 *
 * <p>movePost: after enough peeks, try crossing to another nearby post.
 * swapSide: if that crossing is unavailable, try the other side of this post.
 * peekExtra: clearance past the sight line for an isolated post (a tree trunk).
 * wallExtra: the same for a column that is part of a wider wall.
 */
public record EdgeTuning(int shotsBeforeTurn, int crossBonus, double peekExtra, double wallExtra,
                          boolean swapSide, boolean movePost) {
    public static final EdgeTuning DEFAULT = new EdgeTuning(2, 0, 0.08, 0.08, true, true);
}
