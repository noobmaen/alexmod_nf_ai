package dev.alex.mobai.ranger;

/**
 * HP-aware strategic state, independent of movement and aim.
 *
 * <p>The ranger and a player have different maximum health (28 vs 20), so the
 * comparison uses fractions of each side's own maximum. Absorption and armour
 * are deliberately ignored: this is the honest, visible signal a ranger can
 * read at any distance, even while the opponent is out of sight.
 *
 * <p>Hysteresis matters as much as the thresholds. Natural regeneration makes
 * fractions drift every few seconds; without a wider margin for leaving a state
 * than for entering it, the ranger would flip strategy mid-draw.
 */
final class CombatStance {
    enum Mode { BALANCED, PRESSURE, FINISH, RECOVER }

    /** Enter a lead state only with this much normalised advantage. */
    private static final float ENTER_LEAD = 0.22F;
    /** Keep a lead state until the advantage has clearly shrunk. */
    private static final float HOLD_LEAD = 0.14F;
    /** The opponent is close enough to defeat to start a close-out. */
    private static final float FINISH_AT = 0.32F;
    /** The ranger is hurt enough to prefer recovery over a trade. */
    private static final float CRITICAL = 0.34F;

    private Mode mode = Mode.BALANCED;

    void reset() {
        mode = Mode.BALANCED;
    }

    Mode mode() {
        return mode;
    }

    boolean pressuring() {
        return mode == Mode.PRESSURE || mode == Mode.FINISH;
    }

    boolean finishing() {
        return mode == Mode.FINISH;
    }

    boolean recovering() {
        return mode == Mode.RECOVER;
    }

    /** A preference to shorten or lengthen the fight, applied to a base range. */
    double range(double base) {
        return switch (mode) {
            case FINISH -> Math.min(base, 13);
            case PRESSURE -> Math.min(base, 16);
            case RECOVER -> Math.max(base, 26);
            default -> base;
        };
    }

    Mode update(float health, float maxHealth, float otherHealth, float otherMax) {
        float own = fraction(health, maxHealth);
        float other = fraction(otherHealth, otherMax);
        // Leave a committed state only after its reason has clearly gone.
        switch (mode) {
            case FINISH -> {
                if (other > 0.45F || own <= 0.18F) mode = Mode.BALANCED;
            }
            case RECOVER -> {
                if (own >= 0.48F || other <= 0.10F) mode = Mode.BALANCED;
            }
            case PRESSURE -> {
                if (own - other < HOLD_LEAD || own <= CRITICAL * 0.9F) mode = Mode.BALANCED;
            }
            default -> { }
        }
        // More specific states win: a wounded opponent is a finish, not a
        // generic advantage; a wounded ranger is a recovery, not a trade.
        // A very large lead is also a finish: at 50% HP with full health the
        // ranger should stop merely pressing and actually shorten the fight.
        boolean wounded = other <= FINISH_AT;
        boolean overwhelming = other <= 0.55F && own - other >= 0.35F;
        if ((wounded || overwhelming) && own - other >= 0.10F) {
            mode = Mode.FINISH;
        } else if (own <= CRITICAL && own + 0.10F <= other) {
            mode = Mode.RECOVER;
        } else if (mode == Mode.BALANCED && own - other >= ENTER_LEAD) {
            mode = Mode.PRESSURE;
        }
        return mode;
    }

    private static float fraction(float health, float max) {
        return max <= 0 ? 1 : Math.max(0, Math.min(1, health / max));
    }
}
