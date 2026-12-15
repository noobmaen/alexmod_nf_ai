package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.EdgeTuning;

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
    EDGE_PEEK("edge_peek"),
    EDGE_ROTATE("edge_rotate"),
    EDGE_ROTATE_QUICK("edge_rotate_quick"),
    EDGE_ROTATE_PATIENT("edge_rotate_patient"),
    EDGE_ROTATE_BOLD("edge_rotate_bold"),
    EDGE_ROTATE_CAREFUL("edge_rotate_careful"),
    EDGE_ROTATE_DEEP("edge_rotate_deep"),
    EDGE_ROTATE_SHALLOW("edge_rotate_shallow"),
    EDGE_ROTATE_STEADY("edge_rotate_steady"),
    EDGE_ROTATE_FLIP("edge_rotate_flip"),
    EDGE_ROTATE_DEEP_STEADY("edge_rotate_deep_steady"),
    EDGE_ROTATE_DEEP_FLIP("edge_rotate_deep_flip"),
    EDGE_ROTATE_DEEP_HOLD("edge_rotate_deep_hold"),
    EDGE_ROTATE_DEEP_LIGHT("edge_rotate_deep_light"),
    EDGE_ROTATE_DEEP_HEAVY("edge_rotate_deep_heavy"),
    EDGE_ROTATE_DEEP_MAX("edge_rotate_deep_max"),
    EDGE_ROTATE_SHELTERED("edge_rotate_sheltered"),
    EDGE_ROTATE_SWEEP("edge_rotate_sweep"),
    EDGE_ROTATE_TUCK("edge_rotate_tuck"),
    EDGE_ROTATE_REST("edge_rotate_rest"),
    EDGE_ROTATE_REFUGE("edge_rotate_refuge"),
    EDGE_ROTATE_GLIDE("edge_rotate_glide"),
    EDGE_ROTATE_BOUND("edge_rotate_bound"),
    /** A/B control: bound with the original shortest-path descents. */
    EDGE_ROTATE_BOUND_DIRECT("edge_rotate_bound_direct"),
    EDGE_ROTATE_SKIP("edge_rotate_skip"),
    EDGE_ROTATE_SURVIVAL("edge_rotate_survival"),
    EDGE_ROTATE_DEEP_48("edge_rotate_deep_48"),
    EDGE_ROTATE_DEEP_56("edge_rotate_deep_56"),
    EDGE_ROTATE_WALL_LIGHT("edge_rotate_wall_light"),
    EDGE_ROTATE_WALL_HEAVY("edge_rotate_wall_heavy"),
    EDGE_COUNTER("edge_rotate_counter"),
    EDGE_COUNTER_LIGHT("edge_rotate_counter_light"),
    EDGE_HUNTER("edge_rotate_hunter"),
    EDGE_ROTATE_ADAPTIVE("edge_rotate_adaptive"),
    /** Conditional cover adaptation: leave a spot the opponent has answered. */
    EDGE_ROTATE_SPOT("edge_rotate_spot"),
    /** HP-aware pressure, finishing and recovery on top of the bound cycle. */
    EDGE_ROTATE_PRESSURE("edge_rotate_pressure"),
    /** Position memory, HP strategy and a persistent opponent model. */
    EDGE_ROTATE_VETERAN("edge_rotate_veteran"),
    /** Veteran with pressure withheld against camping or retreating opponents. */
    EDGE_ROTATE_GUARDED("edge_rotate_guarded"),
    /** Independent experiments on the bound movement and cover settings. */
    EDGE_ROTATE_ESCAPE("edge_rotate_escape"),
    EDGE_ROTATE_LANE("edge_rotate_lane"),
    EDGE_ROTATE_INITIATIVE("edge_rotate_initiative"),
    EDGE_ROTATE_APERTURE("edge_rotate_aperture"),
    EDGE_ROTATE_MASTER("edge_rotate_master"),
    /** Combined tactics with the bound cycle retained during mobile bow exchanges. */
    EDGE_ROTATE_SELECTIVE("edge_rotate_selective"),
    EDGE_ROTATE_BREAKOUT("edge_rotate_breakout"),
    /** Selective tactics, with direct fire while an opponent visibly charges without a bow. */
    EDGE_ROTATE_STRIKE("edge_rotate_strike"),
    /** Strike with vertical target lead for sprint-jumping opponents. */
    EDGE_ROTATE_VOLLEY("edge_rotate_volley", false, true, false, true, false,
            true, true, true, true, 23),
    /** Strike, preferring escapes that break the opponent's line of sight. */
    EDGE_ROTATE_BREAKAWAY("edge_rotate_breakaway"),
    /** Strike with bounded behind-cover recovery when wounded. */
    EDGE_ROTATE_WARDEN("edge_rotate_warden"),
    /** Strike that keeps the bow drawn longer through an occlusion. */
    EDGE_ROTATE_WATCH("edge_rotate_watch"),
    /** Strike with unsmoothed per-tick target motion for aim prediction. */
    EDGE_ROTATE_PRECISE("edge_rotate_precise"),
    /** Strike combined with spot memory, health pressure, opponent model and bait guard. */
    EDGE_ROTATE_PREDATOR("edge_rotate_predator"),
    /** Strike that keeps escaping a close melee threat instead of pausing to draw. */
    EDGE_ROTATE_TENACIOUS("edge_rotate_tenacious"),
    /** Strike that holds its current cover post instead of rotating away. */
    EDGE_ROTATE_ANCHOR("edge_rotate_anchor"),
    /** Strike that sidesteps an incoming arrow during the cover cycle. */
    EDGE_ROTATE_SWERVE("edge_rotate_swerve"),
    /** Anchor that relocates only when its post is repeatedly punished. */
    EDGE_ROTATE_SENTINEL("edge_rotate_sentinel"),
    /** Strike that can finish a meal behind a safe cover post when hurt. */
    EDGE_ROTATE_PROVISIONER("edge_rotate_provisioner"),
    /** Strike that holds its post and peeks only slightly past the edge. */
    EDGE_ROTATE_WHISPER("edge_rotate_whisper"),
    /** Strike that rotates normally but peeks only until the eye clears cover. */
    EDGE_ROTATE_SHALLOW_STRIKE("edge_rotate_shallow_strike"),
    /** Tenacious escape with anchor's fixed cover post. */
    EDGE_ROTATE_STEADFAST("edge_rotate_steadfast"),
    /** Tenacious that holds its post only against active bow opponents. */
    EDGE_ROTATE_VIGIL("edge_rotate_vigil"),
    /** Tenacious that avoids offensive flanking maneuvers while behind on health. */
    EDGE_ROTATE_BULWARK("edge_rotate_bulwark"),
    /** Tenacious with timed movement out of cover, predictive footwork, or both. */
    EDGE_ROTATE_SYNC("edge_rotate_sync"),
    EDGE_ROTATE_SLIP("edge_rotate_slip"),
    EDGE_ROTATE_FLOW("edge_rotate_flow"),
    /** Flow with draw-preserving hops over low incoming arrows. */
    EDGE_ROTATE_VAULT("edge_rotate_vault"),
    /** Give an open long-range exchange a chance before closing the gap. */
    EDGE_ROTATE_PATROL("edge_rotate_patrol"),
    EDGE_ROTATE_OVERWATCH("edge_rotate_overwatch"),
    /** Flow that keeps watching incoming arrows when the opponent ducks away. */
    EDGE_ROTATE_AFTERIMAGE("edge_rotate_afterimage"),
    /** Vault with short blind-side evasion and long-distance initiative. */
    EDGE_ROTATE_CASCADE("edge_rotate_cascade"),
    /** Cascade with an extra vertical opening over low obstacles. */
    EDGE_ROTATE_KESTREL("edge_rotate_kestrel"),
    EDGE_ROTATE_PATHFINDER("edge_rotate_pathfinder"),
    /** Kestrel with adaptive pursuit, weapon timing and melee spacing. */
    EDGE_ROTATE_FALCON("edge_rotate_falcon"),
    EDGE_ROTATE_FALCON_PRESSURE("edge_rotate_falcon_pressure"),
    EDGE_ROTATE_FALCON_SELECTIVE("edge_rotate_falcon_selective"),
    EDGE_ROTATE_FALCON_DUELIST("edge_rotate_falcon_duelist"),
    /** Falcon with measured lead, faster opening shots and a pursuit progress check. */
    EDGE_ROTATE_FALCON_PRIME("edge_rotate_falcon_prime"),
    /** Prime with a late sword reveal and spaced follow-ups. */
    EDGE_ROTATE_FALCON_FEINT("edge_rotate_falcon_feint"),
    /** Kestrel releasing a partial shot before committing to a retreat sprint. */
    EDGE_ROTATE_KESTREL_WEAK_ESCAPE("edge_rotate_kestrel_weak_escape"),
    /** Kestrel releasing a partial shot when a cover peek is about to end. */
    EDGE_ROTATE_KESTREL_WEAK_WINDOW("edge_rotate_kestrel_weak_window"),
    /** Kestrel releasing a partial shot before a forced sidestep of an incoming arrow. */
    EDGE_ROTATE_KESTREL_WEAK_EVADE("edge_rotate_kestrel_weak_evade"),
    /** Kestrel releasing a partial shot when its guaranteed damage is lethal. */
    EDGE_ROTATE_KESTREL_WEAK_LETHAL("edge_rotate_kestrel_weak_lethal"),
    /** Kestrel using a partial shot for knockback against a rush. */
    EDGE_ROTATE_KESTREL_WEAK_KNOCKBACK("edge_rotate_kestrel_weak_knockback"),
    /** All partial-shot triggers on Kestrel. */
    EDGE_ROTATE_KESTREL_WEAK_ALL("edge_rotate_kestrel_weak_all"),
    /** Close-range combo break and sprint interrupt for anti-melee play. */
    EDGE_ROTATE_KESTREL_WEAK_BEST("edge_rotate_kestrel_weak_best"),
    EDGE_ROTATE_LOOKAHEAD("edge_rotate_lookahead"),
    BENCH_LOCKED("bench_locked"),
    /** Benchmark: holds one post forever and aims at the habitual opening. */
    BENCH_CAMPER("bench_camper", true, true, false, false, false, false, false, true, false, 26),
    /** Benchmark: short, irregular player-like action sequences. */
    BENCH_ERRATIC("bench_erratic", false, true, false, false, false, true, true, true, true, 23),
    BENCH_SKIRMISHER("bench_skirmisher", false, true, false, false, false, true, false, true, true, 18),
    /** Benchmark: breaks contact on approach, waits, then returns. */
    BENCH_BAIT("bench_bait", true, true, false, false, false, false, true, true, true, 23),
    /** Benchmark: hides and regenerates when wounded. */
    BENCH_SUSTAIN("bench_sustain", true, true, false, false, false, false, false, true, false, 26),
    /** Benchmark: pretends to be beaten, then turns when followed. */
    BENCH_FEIGN("bench_feign", true, true, false, false, false, true, true, true, true, 23),
    HYBRID("hybrid");

    public static final RangerProfile DEFAULT = EDGE_ROTATE_FALCON_FEINT;

    // Experimental edge settings, kept immutably shared so ticks allocate none.
    private static final EdgeTuning QUICK = new EdgeTuning(1, 0, 0.08, 0.08, true, true);
    private static final EdgeTuning PATIENT = new EdgeTuning(3, 0, 0.08, 0.08, true, true);
    private static final EdgeTuning BOLD = new EdgeTuning(2, 10, 0.08, 0.08, true, true);
    private static final EdgeTuning CAREFUL = new EdgeTuning(2, -8, 0.08, 0.08, true, true);
    private static final EdgeTuning DEEP = new EdgeTuning(2, 0, 0.24, 0.24, true, true);
    private static final EdgeTuning DEEP_LIGHT = new EdgeTuning(2, 0, 0.16, 0.16, true, true);
    private static final EdgeTuning DEEP_HEAVY = new EdgeTuning(2, 0, 0.32, 0.32, true, true);
    private static final EdgeTuning DEEP_MAX = new EdgeTuning(2, 0, 0.40, 0.40, true, true);
    private static final EdgeTuning DEEP_48 = new EdgeTuning(2, 0, 0.48, 0.48, true, true);
    private static final EdgeTuning DEEP_56 = new EdgeTuning(2, 0, 0.56, 0.56, true, true);
    private static final EdgeTuning COUNTER = new EdgeTuning(2, 0, 0.40, 0.40, true, true, true);
    private static final EdgeTuning COUNTER_LIGHT = new EdgeTuning(2, 0, 0.24, 0.24, true, true, true);
    private static final EdgeTuning WALL_LIGHT = new EdgeTuning(2, 0, 0.24, 0.16, true, true);
    private static final EdgeTuning WALL_HEAVY = new EdgeTuning(2, 0, 0.24, 0.32, true, true);
    private static final EdgeTuning SHALLOW = new EdgeTuning(2, 0, 0.0, 0.0, true, true);
    private static final EdgeTuning STEADY = new EdgeTuning(2, 0, 0.08, 0.08, false, true);
    private static final EdgeTuning FLIP = new EdgeTuning(2, 0, 0.08, 0.08, true, false);
    private static final EdgeTuning DEEP_STEADY = new EdgeTuning(2, 0, 0.24, 0.24, false, true);
    private static final EdgeTuning DEEP_FLIP = new EdgeTuning(2, 0, 0.24, 0.24, true, false);
    private static final EdgeTuning DEEP_HOLD = new EdgeTuning(2, 0, 0.24, 0.24, false, false);
    private static final EdgeTuning MAX_HOLD = new EdgeTuning(2, 0, 0.40, 0.40, false, false);
    private static final EdgeTuning WHISPER = new EdgeTuning(2, 0, 0.08, 0.08, false, false);
    private static final EdgeTuning PEEK = new EdgeTuning(2, 0, 0.08, 0.08, false, false);
    private static final EdgeTuning ADAPTIVE = new EdgeTuning(2, 0, 0.08, 0.24, true, true);
    /** A benchmark camper never rotates and never swaps sides. */
    private static final EdgeTuning CAMP = new EdgeTuning(999, 0, 0.08, 0.08, false, false);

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
        return this == PLANNER_TEMPO || this == PLANNER_GLOBAL || peeks();
    }

    public boolean peeks() {
        return this == EDGE_PEEK || this == BENCH_CAMPER || rotates();
    }

    boolean selective() {
        return this == EDGE_ROTATE_SELECTIVE || this == EDGE_ROTATE_BREAKOUT
                || shootsRushers();
    }

    /** Use raw per-tick observed motion instead of smoothing the target velocity. */
    boolean preciseMotion() {
        return this == EDGE_ROTATE_PRECISE;
    }

    /** Leave the peek cycle to fire when a visible opponent is charging without a bow. */
    boolean shootsRushers() {
        return this == EDGE_ROTATE_STRIKE || this == EDGE_ROTATE_VOLLEY
                || this == EDGE_ROTATE_BREAKAWAY || this == EDGE_ROTATE_WARDEN
                || this == EDGE_ROTATE_WATCH || this == EDGE_ROTATE_PRECISE
                || this == EDGE_ROTATE_PREDATOR || tenaciousEscape()
                || this == EDGE_ROTATE_ANCHOR || this == EDGE_ROTATE_SWERVE
                || this == EDGE_ROTATE_SENTINEL || this == EDGE_ROTATE_PROVISIONER
                || this == EDGE_ROTATE_WHISPER || this == EDGE_ROTATE_SHALLOW_STRIKE;
    }

    /** Leave cover briefly to sidestep an arrow predicted to hit. */
    boolean dodgesInCover() {
        return this == EDGE_ROTATE_SWERVE;
    }

    /** Continue an escape immediately while a melee threat is still close. */
    boolean tenaciousEscape() {
        return this == EDGE_ROTATE_TENACIOUS || this == EDGE_ROTATE_STEADFAST
                || this == EDGE_ROTATE_VIGIL || this == EDGE_ROTATE_BULWARK
                || timedPeek() || predictiveStep() || this == EDGE_ROTATE_PATROL;
    }

    boolean timedPeek() {
        return this == EDGE_ROTATE_SYNC || flow();
    }

    /** Change the opening when the opponent already has a near-ready bow. */
    boolean shiftsPeekForDraw() {
        return timedPeek();
    }

    boolean predictiveStep() {
        return this == EDGE_ROTATE_SLIP || flow();
    }

    private boolean flow() {
        return this == EDGE_ROTATE_FLOW || vault() || this == EDGE_ROTATE_OVERWATCH
                || this == EDGE_ROTATE_AFTERIMAGE;
    }

    boolean vault() {
        return this == EDGE_ROTATE_VAULT || cascade();
    }

    boolean watchCrossing() {
        return this == EDGE_ROTATE_AFTERIMAGE || cascade();
    }

    boolean holdRange() {
        return this == EDGE_ROTATE_PATROL || this == EDGE_ROTATE_OVERWATCH || cascade();
    }

    /** Kestrel and every experimental variant built directly on it. */
    boolean kestrel() {
        return this == EDGE_ROTATE_KESTREL || this == EDGE_ROTATE_PATHFINDER || weak() || falcon();
    }

    boolean falcon() {
        return this == EDGE_ROTATE_FALCON || this == EDGE_ROTATE_FALCON_PRESSURE
                || this == EDGE_ROTATE_FALCON_SELECTIVE || this == EDGE_ROTATE_FALCON_DUELIST
                || prime();
    }

    boolean prime() {
        return this == EDGE_ROTATE_FALCON_PRIME || this == EDGE_ROTATE_FALCON_FEINT;
    }

    boolean spacesSwings() {
        return this == EDGE_ROTATE_FALCON_DUELIST || this == EDGE_ROTATE_FALCON_FEINT;
    }

    private boolean cascade() {
        return this == EDGE_ROTATE_CASCADE || kestrel();
    }

    /** Whether this profile may release a partially charged bow. */
    boolean weak() {
        return weakEscape() || weakWindow() || weakEvade() || weakLethal() || weakKnockback()
                || this == EDGE_ROTATE_KESTREL_WEAK_BEST;
    }

    boolean weakEscape() {
        return this == EDGE_ROTATE_KESTREL_WEAK_ESCAPE || this == EDGE_ROTATE_KESTREL_WEAK_ALL
                || this == EDGE_ROTATE_KESTREL_WEAK_BEST;
    }

    boolean weakWindow() {
        return this == EDGE_ROTATE_KESTREL_WEAK_WINDOW || this == EDGE_ROTATE_KESTREL_WEAK_ALL;
    }

    boolean weakEvade() {
        return this == EDGE_ROTATE_KESTREL_WEAK_EVADE || this == EDGE_ROTATE_KESTREL_WEAK_ALL;
    }

    boolean weakLethal() {
        return this == EDGE_ROTATE_KESTREL_WEAK_LETHAL || this == EDGE_ROTATE_KESTREL_WEAK_ALL;
    }

    boolean weakKnockback() {
        return this == EDGE_ROTATE_KESTREL_WEAK_KNOCKBACK || this == EDGE_ROTATE_KESTREL_WEAK_ALL
                || this == EDGE_ROTATE_KESTREL_WEAK_BEST;
    }

    /** Suppress offensive flanking while behind on normalised health. */
    boolean guardsDeficit() {
        return this == EDGE_ROTATE_BULWARK;
    }

    /** Hold the current post against active bow opponents, rotate against hiders. */
    boolean adaptivePost() {
        return this == EDGE_ROTATE_VIGIL;
    }

    EdgeTuning holdTuning() {
        return MAX_HOLD;
    }

    /** How long a prepared shot is held through a short occlusion. */
    int rusherPoiseTicks() {
        return this == EDGE_ROTATE_WATCH ? 24 : 12;
    }

    /** Prefer escape destinations that break the opponent's own sightline. */
    boolean breaksEscapeSight() {
        return this == EDGE_ROTATE_BREAKAWAY;
    }

    private boolean combined() {
        return this == EDGE_ROTATE_MASTER || selective();
    }

    boolean escapes() {
        return this == EDGE_ROTATE_ESCAPE || combined();
    }

    boolean avoidsLanes() {
        return this == EDGE_ROTATE_LANE || combined();
    }

    boolean initiative() {
        return this == EDGE_ROTATE_INITIATIVE || combined();
    }

    boolean apertures() {
        return this == EDGE_ROTATE_APERTURE || combined();
    }

    boolean adaptiveMovement() {
        return escapes() || avoidsLanes() || initiative() || apertures();
    }

    /** The benchmark this profile implements, or {@code null} for a real candidate. */
    public BenchmarkStyle benchmark() {
        return switch (this) {
            case BENCH_CAMPER -> BenchmarkStyle.CAMPER;
            case BENCH_ERRATIC -> BenchmarkStyle.ERRATIC;
            case BENCH_SKIRMISHER -> BenchmarkStyle.SKIRMISHER;
            case BENCH_BAIT -> BenchmarkStyle.BAIT;
            case BENCH_SUSTAIN -> BenchmarkStyle.SUSTAIN;
            case BENCH_FEIGN -> BenchmarkStyle.FEIGN;
            case BENCH_LOCKED -> BenchmarkStyle.LOCKED;
            default -> null;
        };
    }

    /** Whether the profile may react to a repeatedly punished cover spot. */
    public boolean spotAware() {
        return this == EDGE_ROTATE_SPOT || this == EDGE_ROTATE_VETERAN || this == EDGE_ROTATE_GUARDED
                || this == EDGE_ROTATE_PREDATOR || this == EDGE_ROTATE_SENTINEL;
    }

    /** Whether the profile lets health advantage change its aggression. */
    public boolean pressures() {
        return this == EDGE_ROTATE_PRESSURE || this == EDGE_ROTATE_VETERAN || this == EDGE_ROTATE_GUARDED
                || this == EDGE_ROTATE_PREDATOR;
    }

    /** Pressure is withheld while the opponent looks stationary or baiting. */
    public boolean guarded() {
        return this == EDGE_ROTATE_GUARDED || this == EDGE_ROTATE_PREDATOR;
    }

    /** Whether observations of the opponent survive a plan reset. */
    public boolean modelsOpponent() {
        return this == EDGE_ROTATE_VETERAN || this == EDGE_ROTATE_GUARDED
                || this == EDGE_ROTATE_PREDATOR || this == BENCH_CAMPER;
    }

    /** A benchmark that never leaves its chosen post. */
    public boolean camping() {
        return this == BENCH_CAMPER;
    }

    /** A benchmark that commits to irregular action sequences. */
    public boolean erratic() {
        return this == BENCH_ERRATIC;
    }

    /** Whether a finished peek cycle may move to another post. */
    public boolean rotates() {
        return this != EDGE_PEEK && id.startsWith("edge_rotate");
    }

    /** Settings for the edge-peek cycle; only the edge variants differ. */
    public EdgeTuning edgeTuning() {
        if (this == EDGE_ROTATE_ANCHOR || this == EDGE_ROTATE_SENTINEL
                || this == EDGE_ROTATE_STEADFAST) return MAX_HOLD;
        if (this == EDGE_ROTATE_WHISPER) return WHISPER;
        if (this == EDGE_ROTATE_SHALLOW_STRIKE) return SHALLOW;
        if (adaptiveMovement() || this == EDGE_ROTATE_LOOKAHEAD) return DEEP_MAX;
        return switch (this) {
            case EDGE_ROTATE_QUICK -> QUICK;
            case EDGE_ROTATE_PATIENT -> PATIENT;
            case EDGE_ROTATE_BOLD -> BOLD;
            case EDGE_ROTATE_CAREFUL -> CAREFUL;
            case EDGE_ROTATE_DEEP -> DEEP;
            case EDGE_ROTATE_SHALLOW -> SHALLOW;
            case EDGE_ROTATE_STEADY -> STEADY;
            case EDGE_ROTATE_FLIP -> FLIP;
            case EDGE_ROTATE_DEEP_STEADY -> DEEP_STEADY;
            case EDGE_ROTATE_DEEP_FLIP -> DEEP_FLIP;
            case EDGE_ROTATE_DEEP_HOLD -> DEEP_HOLD;
            case EDGE_ROTATE_DEEP_LIGHT -> DEEP_LIGHT;
            case EDGE_ROTATE_DEEP_HEAVY -> DEEP_HEAVY;
            case EDGE_ROTATE_DEEP_MAX, EDGE_ROTATE_SHELTERED, EDGE_ROTATE_SWEEP, EDGE_ROTATE_SURVIVAL,
                 EDGE_ROTATE_TUCK, EDGE_ROTATE_REST, EDGE_ROTATE_REFUGE,
                 EDGE_ROTATE_GLIDE, EDGE_ROTATE_BOUND, EDGE_ROTATE_BOUND_DIRECT, EDGE_ROTATE_SKIP,
                 EDGE_ROTATE_SPOT, EDGE_ROTATE_PRESSURE, EDGE_ROTATE_VETERAN, EDGE_ROTATE_GUARDED -> DEEP_MAX;
            case BENCH_CAMPER -> CAMP;
            case EDGE_ROTATE_DEEP_48 -> DEEP_48;
            case EDGE_ROTATE_DEEP_56 -> DEEP_56;
            case EDGE_COUNTER, EDGE_HUNTER -> COUNTER;
            case EDGE_COUNTER_LIGHT -> COUNTER_LIGHT;
            case EDGE_ROTATE_WALL_LIGHT -> WALL_LIGHT;
            case EDGE_ROTATE_WALL_HEAVY -> WALL_HEAVY;
            case EDGE_ROTATE_ADAPTIVE -> ADAPTIVE;
            case EDGE_PEEK -> PEEK;
            default -> EdgeTuning.DEFAULT;
        };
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
        return this == KITER_FINISH || this == KITER_DUEL || this == EDGE_ROTATE_PRESSURE
                || this == EDGE_ROTATE_VETERAN || this == EDGE_ROTATE_GUARDED || tactical();
    }

    /** Abandon cover to press after a long stretch without landing a hit. */
    public boolean hunts() {
        return this == EDGE_HUNTER;
    }

    boolean shelteredMeals() {
        return this == EDGE_ROTATE_SHELTERED || this == EDGE_ROTATE_SURVIVAL;
    }

    /** Eat behind a protected post even while the opponent is still in view. */
    boolean eatsInCover() {
        return this == EDGE_ROTATE_PROVISIONER;
    }

    /** Eat a loaf before empty saturation when wounded, not only when hungry. */
    boolean proactiveMeals() {
        return this == EDGE_ROTATE_PROVISIONER;
    }

    boolean sweeps() {
        return this == EDGE_ROTATE_SWEEP || this == EDGE_ROTATE_SURVIVAL || tucks() || rests() || directStep();
    }

    boolean directStep() {
        return adaptiveMovement() || this == EDGE_ROTATE_LOOKAHEAD
                || this == EDGE_ROTATE_GLIDE || this == EDGE_ROTATE_BOUND || this == EDGE_ROTATE_BOUND_DIRECT
                || this == EDGE_ROTATE_SKIP || this == EDGE_ROTATE_SPOT || this == EDGE_ROTATE_PRESSURE
                || this == EDGE_ROTATE_VETERAN || this == EDGE_ROTATE_GUARDED;
    }

    boolean tucks() {
        return this == EDGE_ROTATE_TUCK || this == EDGE_ROTATE_REFUGE
                || this == EDGE_ROTATE_PROVISIONER;
    }

    boolean rests() {
        return this == EDGE_ROTATE_REST || this == EDGE_ROTATE_REFUGE
                || this == EDGE_ROTATE_WARDEN;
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
