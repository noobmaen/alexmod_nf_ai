package dev.alex.mobai.ranger;

/**
 * Behaviour combinations, not code revisions. The tournament compares these
 * so a change can be isolated instead of being applied to both sides.
 */
public enum RangerProfile {
    /** Hold protected ground; give up and shelter when sight is lost. */
    LEGACY("legacy", true, false, false, false, false, false, false, false, false, 26),
    /** Hold protected ground, but keep hunting around the last known position. */
    GUARD("guard", true, true, false, false, false, false, false, false, false, 26),
    /** Guard, but only hold cover that hides the head and body from the opponent. */
    GUARD_MUTUAL("guard_mutual", true, true, true, false, false, false, false, false, false, 26),
    /** Keep moving; give up and shelter when sight is lost. */
    KITER("kiter", false, false, false, false, false, false, false, false, false, 26),
    /** Keep moving, and keep hunting around the last known position. */
    KITER_SEARCH("kiter_search", false, true, false, false, false, false, false, false, false, 26),
    /** Legacy with vertical lead against sprint-jumping targets. */
    LEGACY_AIM("legacy_aim", true, false, false, true, false, false, false, false, false, 26),
    /** Legacy with Punch II for kiting. Reference only: treated as cheating. */
    LEGACY_PUNCH("legacy_punch", true, false, false, false, true, false, false, false, false, 26),
    /** Legacy with both vertical lead and Punch II. Reference only: treated as cheating. */
    LEGACY_AIM_PUNCH("legacy_aim_punch", true, false, false, true, true, false, false, false, false, 26),
    /** Advances at the target with sprint bursts, strafes and jumps; no cover or kiting. */
    EVASIVE("evasive", false, true, false, false, false, false, false, false, false, 26),
    /** Kiter/search, but reacts to exposure and incoming fire instead of hiding in a duel. */
    KITER_SHELTER("kiter_shelter", false, true, false, false, false, true, false, false, false, 26),
    /** Guard/search with exposure-aware cover and no duel hit-hiding. */
    GUARD_SHELTER("guard_shelter", true, true, false, false, false, true, false, false, false, 26),
    /** Close orbit: strafe at 4-11 blocks and sprint only when the target overcommits. */
    ORBIT("orbit", false, true, false, false, false, false, false, false, false, 26),
    /** Kiter/shelter plus active sidesteps away from incoming arrows. */
    KITER_EVADE("kiter_evade", false, true, false, false, false, true, true, false, false, 26),
    /** Kiter/shelter that keeps drawing when a shot is blocked and presses to 20 blocks. */
    KITER_PRESS("kiter_press", false, true, false, false, false, true, false, true, false, 20),
    /** Evasion, draw persistence and shorter strafe reversals at 23 blocks. */
    KITER_JINK("kiter_jink", false, true, false, false, false, true, true, true, true, 23, false),
    /** Shorter strafe reversals only; isolates the jink from evasion and draw changes. */
    KITER_WEAVE("kiter_weave", false, true, false, false, false, true, false, false, true, 23, false),
    /** Jink, but a fully drawn bow releases before sidestepping an incoming arrow. */
    KITER_DUEL("kiter_duel", false, true, false, false, false, true, true, true, true, 23, true),
    /** Jink plus a low-health close-out: cut the range to finish a wounded opponent. */
    KITER_FINISH("kiter_finish", false, true, false, false, false, true, true, true, true, 23),
    UTILITY("utility"),
    PLANNER("planner"),
    PLANNER_TEMPO("planner_tempo"),
    PLANNER_GLOBAL("planner_global"),
    HYBRID("hybrid");

    public static final RangerProfile DEFAULT = PLANNER_TEMPO;

    private final String id;
    private final boolean holdsCover;
    private final boolean searches;
    private final boolean mutualCover;
    private final boolean verticalLead;
    private final boolean punch;
    private final boolean shelterAware;
    private final boolean dodges;
    private final boolean persistentDraw;
    private final boolean jinks;
    private final boolean shootFirst;
    private final double optimalRange;

    /** Tactical experiments share the finisher's equipment and basic movement. */
    RangerProfile(String id) {
        this(id, false, true, false, false, false, true, true, true, true, 23);
    }

    public boolean tactical() {
        return this == UTILITY || this == PLANNER || tempo() || this == HYBRID;
    }

    public boolean tempo() {
        return this == PLANNER_TEMPO || this == PLANNER_GLOBAL;
    }

    RangerProfile(String id, boolean holdsCover, boolean searches, boolean mutualCover,
                  boolean verticalLead, boolean punch, boolean shelterAware, boolean dodges,
                  boolean persistentDraw, boolean jinks, double optimalRange) {
        this(id, holdsCover, searches, mutualCover, verticalLead, punch, shelterAware, dodges,
                persistentDraw, jinks, optimalRange, false);
    }

    RangerProfile(String id, boolean holdsCover, boolean searches, boolean mutualCover,
                  boolean verticalLead, boolean punch, boolean shelterAware, boolean dodges,
                  boolean persistentDraw, boolean jinks, double optimalRange, boolean shootFirst) {
        this.id = id;
        this.holdsCover = holdsCover;
        this.searches = searches;
        this.mutualCover = mutualCover;
        this.verticalLead = verticalLead;
        this.punch = punch;
        this.shelterAware = shelterAware;
        this.dodges = dodges;
        this.persistentDraw = persistentDraw;
        this.jinks = jinks;
        this.shootFirst = shootFirst;
        this.optimalRange = optimalRange;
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
        return shelterAware;
    }

    /** Close-range circling instead of long retreats. */
    public boolean orbits() {
        return this == ORBIT;
    }

    /** Sidestep projectiles that would otherwise pass through the body. */
    public boolean dodges() {
        return dodges;
    }

    /** Keep the bow drawn through an obstructed shot instead of sprint-cancelling it. */
    public boolean persistentDraw() {
        return persistentDraw;
    }

    /** Reverse strafe direction more often to invalidate the opponent's lead. */
    public boolean jinks() {
        return jinks;
    }

    /** Finish a drawn shot before reacting to an incoming arrow. */
    public boolean shootFirst() {
        return shootFirst;
    }

    /** Close the distance once the opponent is clearly wounded, instead of kiting forever. */
    public boolean finishes() {
        return this == KITER_FINISH || this == KITER_DUEL || tactical();
    }

    /** Preferred horizontal fighting distance. */
    public double optimalRange() {
        return optimalRange;
    }

    public static RangerProfile byId(String id) {
        for (RangerProfile profile : values()) {
            if (profile.id.equalsIgnoreCase(id)) return profile;
        }
        return DEFAULT;
    }
}
