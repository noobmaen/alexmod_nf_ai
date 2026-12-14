package dev.alex.mobai.melee;

/** Melee approach variants. */
public enum MeleeProfile {
    /** Straight sprint-jumping pressure. */
    RUSH("rush", false),
    /** Uses a short cover approach before closing. */
    COVER("cover", true),
    /** Slides around successive edges while advancing. */
    EDGE("edge", true);

    public static final MeleeProfile DEFAULT = RUSH;

    private final String id;
    private final boolean usesCover;

    MeleeProfile(String id, boolean usesCover) {
        this.id = id;
        this.usesCover = usesCover;
    }

    public String id() {
        return id;
    }

    public boolean usesCover() {
        return usesCover;
    }

    public static MeleeProfile byId(String id) {
        for (MeleeProfile profile : values()) {
            if (profile.id.equalsIgnoreCase(id)) return profile;
        }
        return DEFAULT;
    }
}
