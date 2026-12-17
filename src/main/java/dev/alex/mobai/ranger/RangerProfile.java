package dev.alex.mobai.ranger;

import static dev.alex.mobai.ranger.RangerProfile.Trait.*;

import dev.alex.mobai.ai.EdgeTuning;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Immutable presets. A child copies its parent's capabilities once at startup.
 * The external ID is never used to infer behaviour. */
public enum RangerProfile {
    LEGACY("legacy", 26, HOLD),
    GUARD("guard", LEGACY, SEARCH),
    GUARD_MUTUAL("guard_mutual", GUARD, MUTUAL),
    KITER_FINISH("kiter_finish", 23, SEARCH, SHELTER, DODGE, PERSIST, JINK, FINISH),
    UTILITY("utility", KITER_FINISH, TACTICAL),
    PLANNER("planner", UTILITY, ROLLOUT),
    PLANNER_TEMPO("planner_tempo", PLANNER, TEMPO),
    PLANNER_GLOBAL("planner_global", PLANNER_TEMPO, GLOBAL),
    EDGE_PEEK("edge_peek", PLANNER_TEMPO, PEEK),
    EDGE_ROTATE("edge_rotate", EDGE_PEEK, ROTATE),
    // Sweep and subsequent generations use the utility scorer.
    EDGE_ROTATE_SWEEP("edge_rotate_sweep", UTILITY, TEMPO, PEEK, ROTATE, SWEEP),
    EDGE_ROTATE_REFUGE("edge_rotate_refuge", EDGE_ROTATE_SWEEP, TUCK, REST),
    EDGE_ROTATE_BOUND("edge_rotate_bound", EDGE_ROTATE_SWEEP, STEP),
    EDGE_ROTATE_BOUND_DIRECT("edge_rotate_bound_direct", EDGE_ROTATE_BOUND, DIRECT_DESCENT),
    EDGE_ROTATE_VETERAN("edge_rotate_veteran", EDGE_ROTATE_BOUND, SPOTS, PRESSURE, MEMORY),
    EDGE_ROTATE_GUARDED("edge_rotate_guarded", EDGE_ROTATE_VETERAN, GUARDED),
    EDGE_ROTATE_ESCAPE("edge_rotate_escape", EDGE_ROTATE_BOUND, ESCAPE),
    EDGE_ROTATE_LANE("edge_rotate_lane", EDGE_ROTATE_BOUND, LANE),
    EDGE_ROTATE_INITIATIVE("edge_rotate_initiative", EDGE_ROTATE_BOUND, INITIATIVE),
    EDGE_ROTATE_APERTURE("edge_rotate_aperture", EDGE_ROTATE_BOUND, APERTURE),
    EDGE_ROTATE_MASTER("edge_rotate_master", EDGE_ROTATE_BOUND, ESCAPE, LANE, INITIATIVE, APERTURE),
    EDGE_ROTATE_SELECTIVE("edge_rotate_selective", EDGE_ROTATE_MASTER, SELECTIVE),
    EDGE_ROTATE_BREAKOUT("edge_rotate_breakout", EDGE_ROTATE_SELECTIVE, BREAKOUT),
    EDGE_ROTATE_STRIKE("edge_rotate_strike", EDGE_ROTATE_SELECTIVE, RUSH),
    EDGE_ROTATE_TENACIOUS("edge_rotate_tenacious", EDGE_ROTATE_STRIKE, TENACIOUS),
    EDGE_ROTATE_SYNC("edge_rotate_sync", EDGE_ROTATE_TENACIOUS, TIMED),
    EDGE_ROTATE_SLIP("edge_rotate_slip", EDGE_ROTATE_TENACIOUS, SLIP),
    EDGE_ROTATE_FLOW("edge_rotate_flow", EDGE_ROTATE_SYNC, SLIP),
    EDGE_ROTATE_VAULT("edge_rotate_vault", EDGE_ROTATE_FLOW, VAULT),
    EDGE_ROTATE_CASCADE("edge_rotate_cascade", EDGE_ROTATE_VAULT, CROSSING, RANGE),
    EDGE_ROTATE_KESTREL("edge_rotate_kestrel", EDGE_ROTATE_CASCADE, JUMP_PEEK),
    EDGE_ROTATE_PATHFINDER("edge_rotate_pathfinder", EDGE_ROTATE_KESTREL, COVERED_PATH),
    EDGE_ROTATE_KESTREL_WEAK_LETHAL("edge_rotate_kestrel_weak_lethal", EDGE_ROTATE_KESTREL, PARTIAL),
    EDGE_ROTATE_FALCON_PRIME("edge_rotate_falcon_prime", EDGE_ROTATE_KESTREL, PURSUIT, MEASURED),
    EDGE_ROTATE_FALCON_FEINT("edge_rotate_falcon_feint", EDGE_ROTATE_FALCON_PRIME, SPACE, LATE_SWITCH),
    MERLIN_SIGHT("merlin_sight", EDGE_ROTATE_FALCON_FEINT, MEMORY, OBSERVATIONS),
    MERLIN_SPACE("merlin_space", MERLIN_SIGHT, PREDICTION),
    MERLIN_PLAN("merlin_plan", MERLIN_SPACE, LOOKAHEAD),
    MERLIN_V1("merlin_v1", MERLIN_PLAN, HABITS),
    MERLIN_V2("merlin_v2", MERLIN_V1, FOOTWORK, TUCK),
    MERLIN_TEMPO("merlin_tempo", MERLIN_V2, KEEP_DRAW),
    MERLIN_HEIGHT("merlin_height", MERLIN_V2, OVERLOOK),
    MERLIN_FLANK("merlin_flank", MERLIN_V2, CUT_OFF),
    MERLIN_ADAPTIVE("merlin_adaptive", MERLIN_V2, LEARN_LEAD),
    MERLIN_ANGLE("merlin_angle", MERLIN_V2, WIDE_AIM),
    MERLIN_EVADE("merlin_evade", MERLIN_V2, EARLY_SLIP),
    MERLIN_DUEL("merlin_duel", MERLIN_ANGLE, EARLY_SLIP),
    MERLIN_DUEL_DRAW("merlin_duel_draw", MERLIN_DUEL, KEEP_DRAW),
    MERLIN_DUEL_HEIGHT("merlin_duel_height", MERLIN_DUEL, OVERLOOK),
    MERLIN_V3("merlin_v3", MERLIN_DUEL, KEEP_DRAW, OVERLOOK),
    MERLIN_PATIENT("merlin_patient", MERLIN_V3, PATIENT_SURVEY),
    MERLIN_LANE("merlin_lane", MERLIN_V3, LEAVE_LANE),
    MERLIN_RHYTHM("merlin_rhythm", MERLIN_V3, BREAK_SYNC),
    MERLIN_WATCH("merlin_watch", MERLIN_V3, SURVEY_POST),
    MERLIN_DEFENCE("merlin_defence", MERLIN_V3, DEFEND_POST),
    MERLIN_SLOTS("merlin_slots", MERLIN_V3, FIRING_SLOTS),
    MERLIN_POST("merlin_post", MERLIN_WATCH, DEFEND_POST),
    MERLIN_CASTLE("merlin_castle", MERLIN_POST, FIRING_SLOTS, BRIDGE_EXIT),
    MERLIN("merlin", MERLIN_CASTLE, LONG_WATCH),

    BENCH_LOCKED("bench_locked", KITER_FINISH),
    BENCH_CAMPER("bench_camper", 26, HOLD, SEARCH, PERSIST, PEEK, TEMPO, TACTICAL, MEMORY, FINISH),
    BENCH_ERRATIC("bench_erratic", 23, SEARCH, SHELTER, DODGE, PERSIST, JINK),
    BENCH_SKIRMISHER("bench_skirmisher", 18, SEARCH, SHELTER, PERSIST, JINK),
    BENCH_BAIT("bench_bait", 23, HOLD, SEARCH, DODGE, PERSIST, JINK),
    BENCH_SUSTAIN("bench_sustain", 26, HOLD, SEARCH, PERSIST),
    BENCH_FEIGN("bench_feign", 23, HOLD, SEARCH, SHELTER, DODGE, PERSIST, JINK);

    enum Trait {
        HOLD, SEARCH, MUTUAL, SHELTER, DODGE, PERSIST, JINK, FINISH, TACTICAL, ROLLOUT, TEMPO,
        GLOBAL, PEEK, ROTATE, SWEEP, TUCK, REST, STEP, DIRECT_DESCENT, SPOTS, PRESSURE, MEMORY,
        GUARDED, ESCAPE, LANE, INITIATIVE, APERTURE, SELECTIVE, BREAKOUT, RUSH, TENACIOUS, TIMED,
        SLIP, VAULT, CROSSING, RANGE, JUMP_PEEK, COVERED_PATH, PARTIAL, PURSUIT, MEASURED, SPACE,
        LATE_SWITCH, OBSERVATIONS, PREDICTION, LOOKAHEAD, HABITS, FOOTWORK,
        KEEP_DRAW, OVERLOOK, CUT_OFF, LEARN_LEAD, WIDE_AIM, EARLY_SLIP, BREAK_SYNC, PATIENT_SURVEY, LEAVE_LANE,
        SURVEY_POST, DEFEND_POST, FIRING_SLOTS, BRIDGE_EXIT, LONG_WATCH
    }

    public static final RangerProfile DEFAULT = EDGE_ROTATE_FALCON_FEINT;
    public static final String COMPARISON = "edge_rotate_kestrel,edge_rotate_falcon_feint,merlin";
    private static final Map<String, RangerProfile> IDS = Stream.of(values())
            .collect(Collectors.toUnmodifiableMap(RangerProfile::id, Function.identity()));
    private static final EdgeTuning DEEP = new EdgeTuning(2, 0, 0.40, 0.40, true, true);
    private static final EdgeTuning FIXED = new EdgeTuning(2, 0, 0.08, 0.08, false, false);
    private static final EdgeTuning CAMP = new EdgeTuning(999, 0, 0.08, 0.08, false, false);
    private final String id;
    private final double range;
    private final Set<Trait> traits;

    RangerProfile(String id, int range, Trait... traits) {
        this.id = id;
        this.range = range;
        this.traits = Set.of(traits);
    }

    RangerProfile(String id, RangerProfile parent, Trait... additions) {
        this.id = id;
        this.range = parent.range;
        var copy = EnumSet.copyOf(parent.traits);
        Collections.addAll(copy, additions);
        this.traits = Collections.unmodifiableSet(copy);
    }

    public String id() { return id; }
    boolean has(Trait trait) { return traits.contains(trait); }
    boolean tactical() { return has(TACTICAL); }
    boolean tempo() { return has(TEMPO); }
    boolean peeks() { return has(PEEK); }
    boolean selective() { return has(SELECTIVE); }
    boolean shootsRushers() { return has(RUSH); }
    boolean tenaciousEscape() { return has(TENACIOUS); }
    boolean timedPeek() { return has(TIMED); }
    boolean predictiveStep() { return has(SLIP); }
    boolean vault() { return has(VAULT); }
    boolean watchCrossing() { return has(CROSSING); }
    boolean holdRange() { return has(RANGE); }
    boolean kestrel() { return has(JUMP_PEEK); }
    boolean falcon() { return has(PURSUIT); }
    boolean prime() { return has(MEASURED); }
    boolean spacesSwings() { return has(SPACE); }
    boolean escapes() { return has(ESCAPE); }
    boolean avoidsLanes() { return has(LANE); }
    boolean initiative() { return has(INITIATIVE); }
    boolean apertures() { return has(APERTURE); }
    boolean adaptiveMovement() { return escapes() || avoidsLanes() || initiative() || apertures(); }
    boolean spotAware() { return has(SPOTS); }
    boolean pressures() { return has(PRESSURE); }
    boolean guarded() { return has(GUARDED); }
    boolean modelsOpponent() { return has(MEMORY); }
    boolean camping() { return this == BENCH_CAMPER; }
    boolean erratic() { return this == BENCH_ERRATIC; }
    boolean holdsCover() { return has(HOLD); }
    boolean searches() { return has(SEARCH); }
    boolean mutualCover() { return has(MUTUAL); }
    boolean shelterAware() { return has(SHELTER); }
    boolean dodges() { return has(DODGE); }
    boolean persistentDraw() { return has(PERSIST); }
    boolean jinks() { return has(JINK); }
    boolean finishes() { return has(FINISH); }
    boolean sweeps() { return has(SWEEP); }
    boolean directStep() { return has(STEP); }
    boolean tucks() { return has(TUCK); }
    boolean rests() { return has(REST); }
    double optimalRange() { return range; }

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

    EdgeTuning edgeTuning() {
        if (camping()) return CAMP;
        if (sweeps()) return DEEP;
        return has(ROTATE) ? EdgeTuning.DEFAULT : FIXED;
    }

    /** Commands and experiments must never silently substitute a different bot. */
    public static RangerProfile byId(String id) {
        var profile = IDS.get(id.toLowerCase(Locale.ROOT));
        if (profile == null) throw new IllegalArgumentException("Unknown ranger profile: " + id);
        return profile;
    }

    /** Only persisted worlds accept discontinued experiments. */
    static RangerProfile fromSave(String id) {
        String key = id.toLowerCase(Locale.ROOT);
        var profile = IDS.get(key);
        if (profile != null) return profile;
        if (key.startsWith("legacy_")) return LEGACY;
        if (key.startsWith("guard_")) return GUARD;
        if (key.startsWith("kiter") || key.equals("evasive") || key.equals("orbit")) return KITER_FINISH;
        if (key.equals("hybrid")) return PLANNER;
        if (key.startsWith("edge_rotate_falcon")) return EDGE_ROTATE_FALCON_PRIME;
        if (key.startsWith("edge_rotate_kestrel_")) return EDGE_ROTATE_KESTREL;
        return switch (key) {
            case "edge_rotate_afterimage", "edge_rotate_overwatch", "edge_rotate_patrol" -> EDGE_ROTATE_FLOW;
            case "edge_rotate_steadfast", "edge_rotate_vigil", "edge_rotate_bulwark" -> EDGE_ROTATE_TENACIOUS;
            case "edge_rotate_volley", "edge_rotate_breakaway", "edge_rotate_warden", "edge_rotate_watch",
                 "edge_rotate_precise", "edge_rotate_predator", "edge_rotate_anchor", "edge_rotate_swerve",
                 "edge_rotate_sentinel", "edge_rotate_provisioner", "edge_rotate_whisper",
                 "edge_rotate_shallow_strike" -> EDGE_ROTATE_STRIKE;
            default -> key.startsWith("edge_rotate_") ? EDGE_ROTATE_BOUND : DEFAULT;
        };
    }
}
