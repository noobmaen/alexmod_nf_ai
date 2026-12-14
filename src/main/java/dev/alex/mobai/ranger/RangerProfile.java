package dev.alex.mobai.ranger;

/**
 * Behaviour combinations, not code revisions. The tournament compares these
 * so a change can be isolated instead of being applied to both sides.
 */
public enum RangerProfile {
    /** Hold protected ground; give up and shelter when sight is lost. */
    LEGACY("legacy", true, false, false, false, false),
    /** Hold protected ground, but keep hunting around the last known position. */
    GUARD("guard", true, true, false, false, false),
    /** Guard, but only hold cover that hides the head and body from the opponent. */
    GUARD_MUTUAL("guard_mutual", true, true, true, false, false),
    /** Keep moving; give up and shelter when sight is lost. */
    KITER("kiter", false, false, false, false, false),
    /** Keep moving, and keep hunting around the last known position. */
    KITER_SEARCH("kiter_search", false, true, false, false, false),
    /** Legacy with vertical lead against sprint-jumping targets. */
    LEGACY_AIM("legacy_aim", true, false, false, true, false),
    /** Legacy with Punch II for kiting. Reference only: treated as cheating. */
    LEGACY_PUNCH("legacy_punch", true, false, false, false, true),
    /** Legacy with both vertical lead and Punch II. Reference only: treated as cheating. */
    LEGACY_AIM_PUNCH("legacy_aim_punch", true, false, false, true, true),
    /** Advances at the target with sprint bursts, strafes and jumps; no cover or kiting. */
    EVASIVE("evasive", false, true, false, false, false),
    /** Kiter/search, but reacts to exposure and incoming fire instead of hiding in a duel. */
    KITER_SHELTER("kiter_shelter", false, true, false, false, false),
    /** Guard/search with exposure-aware cover and no duel hit-hiding. */
    GUARD_SHELTER("guard_shelter", true, true, false, false, false),
    /** Close orbit: strafe at 4-11 blocks and sprint only when the target overcommits. */
    ORBIT("orbit", false, true, false, false, false);

    public static final RangerProfile DEFAULT = KITER_SHELTER;

    private final String id;
    private final boolean holdsCover;
    private final boolean searches;
    private final boolean mutualCover;
    private final boolean verticalLead;
    private final boolean punch;

    RangerProfile(String id, boolean holdsCover, boolean searches, boolean mutualCover,
                   boolean verticalLead, boolean punch) {
        this.id = id;
        this.holdsCover = holdsCover;
        this.searches = searches;
        this.mutualCover = mutualCover;
        this.verticalLead = verticalLead;
        this.punch = punch;
    }

    public String id() {
        return id;
    }

    public boolean holdsCover() {
        return holdsCover;
    }

    public boolean searches() {
        return searches;
    }

    /** Whether cover must hide the ranger from the opponent, not just allow return fire. */
    public boolean mutualCover() {
        return mutualCover;
    }

    /** Whether arrow prediction tracks vertical target motion as well as horizontal. */
    public boolean verticalLead() {
        return verticalLead;
    }

    /** Whether the bow carries Punch II. */
    public boolean punch() {
        return punch;
    }

    /** Punch builds are measurement/reference only and must not be promoted as the AI. */
    public boolean referenceOnly() {
        return punch;
    }

    /** Direct, evasive advance with no cover/kiting planner. */
    public boolean advances() {
        return this == EVASIVE;
    }

    /** Exposure-aware cover and no duel hit-hiding. */
    public boolean shelterAware() {
        return this == KITER_SHELTER || this == GUARD_SHELTER;
    }

    /** Close-range circling instead of long retreats. */
    public boolean orbits() {
        return this == ORBIT;
    }

    public static RangerProfile byId(String id) {
        for (RangerProfile profile : values()) {
            if (profile.id.equalsIgnoreCase(id)) return profile;
        }
        return DEFAULT;
    }
}
