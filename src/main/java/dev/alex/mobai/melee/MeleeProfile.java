package dev.alex.mobai.melee;

/** Melee approach variants. */
public enum MeleeProfile {
    /** Straight sprint-jumping pressure. */
    RUSH("rush", false, false),
    /** Uses a short cover approach before closing. */
    COVER("cover", true, false),
    /** Slides around successive edges while advancing. */
    EDGE("edge", true, false),
    /** Long-range cover route with a flanking staging point and timed pounce. */
    RAIDER("raider", true, true),
    /** Close cover-to-cover pressure that mirrors the target's opening side. */
    SHADOW("shadow", true, true),
    RAIDER_GLOBAL("raider_global", true, true),
    RAIDER_GHOST("raider_ghost", true, true),
    RAIDER_INTERCEPT("raider_intercept", true, true),
    RAIDER_ADAPTIVE("raider_adaptive", true, true);

    public static final MeleeProfile DEFAULT = RAIDER_ADAPTIVE;

    private final String id;
    private final boolean usesCover;
    private final boolean plans;

    MeleeProfile(String id, boolean usesCover, boolean plans) {
        this.id = id;
        this.usesCover = usesCover;
        this.plans = plans;
    }

    public String id() {
        return id;
    }

    public boolean usesCover() {
        return usesCover;
    }

    /** Uses the long-range cover/flank planner instead of the local edge cycle. */
    public boolean plans() {
        return plans;
    }

    public boolean tactical() {
        return plans && this != RAIDER && this != SHADOW;
    }

    public static MeleeProfile byId(String id) {
        for (MeleeProfile profile : values()) {
            if (profile.id.equalsIgnoreCase(id)) return profile;
        }
        return DEFAULT;
    }
}
