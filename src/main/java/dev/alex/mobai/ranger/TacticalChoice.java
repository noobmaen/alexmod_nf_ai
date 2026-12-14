package dev.alex.mobai.ranger;

/**
 * Pure decision model. One snapshot per decision, no world reads or hypothetical
 * navigation requests. Time is in server ticks; rewards are in successful turns.
 */
final class TacticalChoice {
    enum Action { DRAW, PRESS, EVADE, RESET, MELEE }

    record State(double gap, int ready, int incoming, int cadence, int interruptions, int misses,
                 boolean threatened, boolean fragile, int coverTicks, int contactTicks, Action previous,
                 CombatStance.Mode mode) {}

    private static final Action[] ACTIONS = Action.values();

    static Action decide(RangerProfile profile, State s) {
        boolean search = switch (profile) {
            case PLANNER, PLANNER_TEMPO, PLANNER_GLOBAL, EDGE_PEEK, EDGE_ROTATE, EDGE_ROTATE_LOOKAHEAD,
                 EDGE_ROTATE_QUICK, EDGE_ROTATE_PATIENT, EDGE_ROTATE_BOLD, EDGE_ROTATE_CAREFUL,
                 EDGE_ROTATE_DEEP, EDGE_ROTATE_SHALLOW, EDGE_ROTATE_STEADY, EDGE_ROTATE_FLIP,
                 EDGE_ROTATE_DEEP_STEADY, EDGE_ROTATE_DEEP_FLIP, EDGE_ROTATE_DEEP_HOLD,
                 EDGE_ROTATE_ADAPTIVE -> true;
            case HYBRID -> s.interruptions > 0 || s.misses >= 2 || s.threatened && s.ready < 8;
            default -> false;
        };
        Action best = Action.DRAW;
        double high = Double.NEGATIVE_INFINITY;
        for (Action action : ACTIONS) {
            boolean available = switch (action) {
                case DRAW -> true;
                case PRESS -> s.gap >= 10 || s.mode == CombatStance.Mode.FINISH && s.gap >= 5;
                case EVADE -> s.threatened;
                case RESET -> s.coverTicks > 0;
                case MELEE -> s.contactTicks > 0;
            };
            if (!available) continue;
            double value = search ? plan(s, action) : utility(s, action);
            if (action == s.previous) value += 0.06;
            // A health advantage is expressed as a preference for action, not
            // as a new movement mode: the terrain and incoming fire still win.
            switch (s.mode) {
                case FINISH -> value += switch (action) {
                    case PRESS -> 0.50;
                    case DRAW -> 0.12;
                    case RESET -> -0.15;
                    default -> 0;
                };
                case PRESSURE -> value += action == Action.PRESS ? 0.30 : 0;
                case RECOVER -> value += switch (action) {
                    case RESET -> 0.30;
                    case DRAW -> -0.10;
                    default -> 0;
                };
                default -> { }
            }
            if (value > high) {
                best = action;
                high = value;
            }
        }
        return best;
    }

    private static double utility(State s, Action action) {
        double investment = Math.max(0, 20 - s.ready) / 20.0;
        double pressure = Math.min(3, s.interruptions);
        return switch (action) {
            case DRAW -> 0.65 + 0.65 * investment + 0.16 * pressure + (s.ready <= 1 ? 1 : 0);
            case PRESS -> (s.gap > 14 && (s.ready > 20 || s.misses >= 2) ? 1 : 0.4)
                    - investment - (s.threatened ? 1 : 0);
            case EVADE -> 1.53 + (s.fragile ? 0.5 : 0) - 0.12 * pressure;
            case RESET -> 0.85 + 0.4 * pressure + (s.fragile ? 0.4 : 0) - s.coverTicks * 0.018
                    - (s.threatened ? 1 : 0);
            case MELEE -> 1.24 - 0.035 * s.contactTicks + 0.08 * pressure;
        };
    }

    // Search three actions deep under two possible opponent timings. Only the
    // first action is shared; later decisions can react to what really happened.
    private static double plan(State s, Action action) {
        double early = rollout(s, action, s.gap, s.ready, s.incoming, s.cadence, 3);
        double late = rollout(s, action, s.gap, s.ready, s.incoming + (s.threatened ? 0 : 7), s.cadence + 7, 3);
        return early * 0.7 + late * 0.3;
    }

    private static double rollout(State s, Action action, double gap, int ready, int incoming, int cycle, int depth) {
        int duration;
        double reward = 0;
        boolean protectedTurn = false;
        switch (action) {
            case DRAW -> {
                duration = Math.max(1, ready);
                gap = Math.max(8, gap - 0.05 * duration);
                ready = 26;
                reward = opportunity(gap, s.misses) + (depth == 3 ? 0.12 * Math.min(3, s.interruptions) : 0);
            }
            case PRESS -> {
                duration = 10;
                gap -= 2.8;
                ready = 20;
            }
            case EVADE -> {
                duration = incoming + 2;
                protectedTurn = true;
                ready = 20;
            }
            case RESET -> {
                duration = s.coverTicks + 24;
                protectedTurn = incoming >= s.coverTicks;
                reward = opportunity(gap, s.misses);
                ready = 26;
            }
            case MELEE -> {
                // Terminal branch: closing, switching slots and one follow-up
                // have different timing from the ranged continuation tree.
                double cost = incoming <= s.contactTicks ? (s.fragile ? 1.8 : 0.92) : 0;
                return 1.75 - 0.045 * s.contactTicks - cost;
            }
            default -> throw new AssertionError(action);
        }
        if (incoming <= duration && !protectedTurn) reward -= s.fragile ? 1.8 : 0.92;
        while (incoming <= duration) incoming += cycle;
        incoming -= duration;
        reward -= duration * 0.009;
        if (depth == 1) return reward + 0.3 * opportunity(gap, s.misses) - ready * 0.008;
        double next = rollout(s, Action.DRAW, gap, ready, incoming, cycle, depth - 1);
        if (gap > 11) next = Math.max(next, rollout(s, Action.PRESS, gap, ready, incoming, cycle, depth - 1));
        if (incoming < ready) next = Math.max(next, rollout(s, Action.EVADE, gap, ready, incoming, cycle, depth - 1));
        return reward + 0.82 * next;
    }

    private static double opportunity(double gap, int misses) {
        double evasion = 0.35 + Math.min(3, misses) * 0.18;
        return 1 - evasion * Math.clamp((gap - 6) / 14, 0, 1);
    }
}
