package dev.alex.mobai.ranger;

/** Two turns, two possible replies. No entity reads, path requests or changes
 * to the live fight. Scores are estimated health swing, not win probabilities. */
final class ExchangeSearch {
    enum Action { DRAW, INTERCEPT, RELOCATE }

    record Position(double gap, double view, double exposure, int exits, double quality, int travel) {}
    record Snapshot(Position here, Position destination, double health, double enemyHealth,
                    int ready, int swing, int enemyReady, boolean archer, boolean shield,
                    boolean canClose, double closing, double riskOfRush, double hit, double taken) {}
    record Decision(Action action, double draw, Double intercept, Double relocate) {}

    static Decision decide(Snapshot s) {
        double draw = expected(s, Action.DRAW);
        Double intercept = s.canClose ? expected(s, Action.INTERCEPT) : null;
        Double relocate = s.destination != null ? expected(s, Action.RELOCATE) : null;
        Action best = Action.DRAW;
        double high = draw;
        // Changing plans spends momentum. Keep the draw on marginal ties.
        if (intercept != null && intercept > high + 0.4) {
            high = intercept;
            best = Action.INTERCEPT;
        }
        if (relocate != null && relocate > high + 1.2) best = Action.RELOCATE;
        return new Decision(best, draw, intercept, relocate);
    }

    private static double expected(Snapshot s, Action first) {
        return s.riskOfRush * line(s, first, Math.max(0.20, s.closing))
                + (1 - s.riskOfRush) * line(s, first, Math.min(0, s.closing));
    }

    private static double line(Snapshot s, Action first, double speed) {
        Position p = first == Action.RELOCATE ? s.destination : s.here;
        int duration = switch (first) {
            case DRAW -> Math.max(1, s.ready);
            case RELOCATE -> p.travel;
            case INTERCEPT -> Math.max(s.swing, reach(s.here.gap, speed + 0.28));
        };
        if (duration > 40) return -10;
        double gap = Math.max(1, p.gap - duration * speed - (first == Action.INTERCEPT ? duration * 0.28 : 0));
        int contact = reach(s.here.gap, speed + (first == Action.INTERCEPT ? 0.28
                : first == Action.RELOCATE ? (s.here.gap - p.gap) / duration : 0));
        int incoming = s.archer && speed <= 0 ? s.enemyReady : contact;
        double exposure = s.archer && speed <= 0 ? (p.exposure + s.here.exposure) * 0.5 : 1;
        double lost = incoming <= duration ? s.taken * exposure : 0;
        double dealt = switch (first) {
            case DRAW -> shot(s, p, gap, contact >= duration);
            case INTERCEPT -> gap <= 3.2 ? s.hit : 0;
            case RELOCATE -> 0;
        };
        double value = Math.min(dealt, s.enemyHealth) - lost - duration * 0.035;
        if (lost >= s.health) return value - 15;
        if (dealt >= s.enemyHealth) return value + 10;

        // The second choice may respond to the observed reply. A sprint
        // discards the original draw; a release imposes six ticks of recovery.
        int ready = first == Action.RELOCATE ? 20 : 26;
        int swing = first == Action.INTERCEPT ? Ranger.MELEE_COOLDOWN : Math.max(1, s.swing - duration);
        int remaining = 60 - duration;
        int nextReach = reach(gap, speed);
        int threat = s.archer && speed <= 0
                ? (incoming > duration ? incoming - duration : 26) : (lost > 0 ? 13 : nextReach);
        double cost = s.taken * (s.archer && speed <= 0 ? p.exposure : 1);
        double follow = ready <= remaining ? shot(s, p, gap, nextReach >= ready)
                - (threat <= ready ? cost : 0) : -cost;
        int close = Math.max(swing, reach(gap, 0.28 + speed));
        if (s.canClose && close <= remaining) {
            follow = Math.max(follow, s.hit - (threat <= close ? cost : 0) - 0.09 * close);
        }
        if (p.exits >= 2 && remaining >= 10) {
            follow = Math.max(follow, 0.4 - (threat < 5 ? cost : 0));
        }
        return value + 0.72 * follow + p.quality * 0.42 - (gap < 6 && p.exits < 2 ? 2 : 0);
    }

    private static int reach(double gap, double speed) {
        if (gap <= 3) return 1;
        return speed <= 0 ? 1000 : (int) Math.ceil((gap - 3) / speed);
    }

    private static double shot(Snapshot s, Position p, double gap, boolean inTime) {
        double chance = p.view * Math.clamp(1.05 - gap * 0.017, 0.25, 0.95);
        if (s.shield && gap > 5) chance *= 0.15;
        return chance * (inTime ? 1 : 0.25) * (s.hit + 1);
    }
}
