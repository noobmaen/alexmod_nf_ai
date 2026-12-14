package dev.alex.mobai.ranger;

/** Behavioural benchmark opponents used to probe a candidate AI. */
enum BenchmarkStyle {
    LOCKED,
    /** Holds one post, never rotates, and aims at the opponent's habitual spot. */
    CAMPER,
    /** Commits to short, irregular player-like action sequences. */
    ERRATIC,
    /** Strafe through a full draw, rush a wounded or nearby opponent. */
    SKIRMISHER,
    /** Breaks contact on approach, waits, then returns from cover. */
    BAIT,
    /** Hides and regenerates when wounded, then re-engages. */
    SUSTAIN,
    /** Pretends to be beaten, then turns and fights when followed. */
    FEIGN
}
