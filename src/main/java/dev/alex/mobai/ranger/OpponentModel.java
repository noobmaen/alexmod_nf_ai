package dev.alex.mobai.ranger;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * What the ranger has learned about this opponent, independent of the current
 * plan. Movement resets, meals and cover cycles must not erase it: adaptation
 * that only survives until the next `RangerPlan.reset()` is not adaptation.
 *
 * <p>The model keeps two kinds of data: exact geometric habits (where the
 * opponent's eye usually appears) and timing tendencies (draw cadence,
 * evasions, mobility, retreats). It never stores a hidden position as a current
 * sighting; the habitual point is a historical average used for aim only.
 */
final class OpponentModel {
    private static final int SAMPLES = 120;
    private static final int HABIT_WINDOW = 240;

    private record Sample(Vec3 eye, int tick) {}

    private final ArrayDeque<Sample> samples = new ArrayDeque<>();
    private final Map<BlockPos, Integer> habit = new HashMap<>();

    private Vec3 lastEye;
    private Vec3 lastMove = Vec3.ZERO;
    private int lastSeenTick = -1000;
    private double moved;
    private double still;
    private int sightings;
    private int directionChanges;
    private int retreats;
    private int approaches;
    private double lastGap = -1;

    private float maxHealth = 20;
    private float lastHealth = -1;
    private float minFraction = 1;
    private int lowSince = -1;
    private int lastDamageTick = -1000;
    private boolean recoveredAfterLow;

    // Ranged timing. These used to live on TacticalPlan, which is recreated on
    // every strategy change; keeping them here preserves the observation.
    private boolean ranged;
    private int observedDraw;
    private int lastEnd;
    private int cadence = 26;
    private int interruptions;
    private int attempts;
    private int evasions;

    void reset() {
        samples.clear();
        habit.clear();
        lastEye = null;
        lastMove = Vec3.ZERO;
        lastSeenTick = -1000;
        moved = 0;
        still = 0;
        sightings = 0;
        directionChanges = 0;
        retreats = 0;
        approaches = 0;
        lastGap = -1;
        maxHealth = 20;
        lastHealth = -1;
        minFraction = 1;
        lowSince = -1;
        lastDamageTick = -1000;
        recoveredAfterLow = false;
        ranged = false;
        observedDraw = 0;
        lastEnd = 0;
        cadence = 26;
        interruptions = 0;
        attempts = 0;
        evasions = 0;
    }

    /** Health is known at all times; geometry is only known while visible. */
    void observe(Ranger mob, LivingEntity target, boolean visible) {
        int now = mob.tickCount;
        float health = target.getHealth();
        maxHealth = Math.max(1, target.getMaxHealth());
        float fraction = health / maxHealth;
        minFraction = Math.min(minFraction, fraction);
        if (fraction <= 0.30F) {
            if (lowSince < 0) lowSince = now;
        } else if (lowSince >= 0 && fraction > 0.38F) {
            recoveredAfterLow = true;
            lowSince = -1;
        }
        if (lastHealth >= 0 && health < lastHealth - 0.01F) lastDamageTick = now;
        lastHealth = health;
        if (!visible) return;

        Vec3 eye = target.getEyePosition();
        sightings++;
        if (lastSeenTick == now - 1 && lastEye != null) {
            Vec3 move = eye.subtract(lastEye).horizontal();
            double length = move.length();
            moved += length;
            if (length > 0.02) {
                if (lastMove.dot(move) < -0.002) directionChanges++;
                lastMove = move;
            }
        } else if (lastSeenTick == now - 1) {
            still++;
        }
        if (lastSeenTick == now - 1 && lastGap >= 0) {
            double gap = eye.distanceTo(mob.getEyePosition());
            if (gap > lastGap + 0.05) retreats++;
            else if (gap < lastGap - 0.05) approaches++;
            lastGap = gap;
        } else {
            lastGap = eye.distanceTo(mob.getEyePosition());
        }
        lastEye = eye;
        lastSeenTick = now;
        if (samples.size() >= SAMPLES) samples.removeFirst();
        samples.addLast(new Sample(eye, now));
    }

    /** The per-tick ranged observation that tactical plans consume. */
    boolean rangedOpponent(Ranger mob, SightHistory sight, LivingEntity target, boolean visible) {
        if (!visible) {
            observedDraw = 0;
            lastEnd = 0;
            return ranged;
        }
        ranged = target.isHolding(Items.BOW);
        if (target.isUsingItem() && target.getUseItem().is(Items.BOW)) {
            observedDraw++;
        } else {
            if (observedDraw > 0 && observedDraw < 20 && target.isSprinting()) {
                evasions = Math.min(3, evasions + 1);
            } else if (observedDraw >= 12) {
                evasions = Math.max(0, evasions - 1);
                int interval = mob.tickCount - lastEnd;
                if (lastEnd > 0 && interval >= 18 && interval <= 50) cadence = (cadence + interval) / 2;
                lastEnd = mob.tickCount;
            }
            observedDraw = 0;
        }
        return ranged;
    }

    void onRelease() {
        interruptions = 0;
        attempts++;
        observedDraw = 0;
    }

    void onInterrupted() {
        interruptions++;
    }

    void onHit() {
        attempts = 0;
    }

    /**
     * The old tactical plan recreated its timing counters on every plan reset.
     * Controls that do not opt into persistence keep exactly that behaviour.
     */
    void resetTactics() {
        ranged = false;
        observedDraw = 0;
        lastEnd = 0;
        cadence = 26;
        interruptions = 0;
        attempts = 0;
        evasions = 0;
    }

    boolean ranged() {
        return ranged;
    }

    int observedDraw() {
        return observedDraw;
    }

    int cadence() {
        return cadence;
    }

    /** Ticks until the opponent's next expected full draw, from observed timing. */
    int recovery(int now) {
        return lastEnd > 0 ? Math.max(0, lastEnd + cadence - 20 - now) : 0;
    }

    int interruptions() {
        return interruptions;
    }

    int attempts() {
        return attempts;
    }

    int evasions() {
        return evasions;
    }

    boolean defended() {
        return interruptions > 0 || attempts >= 2 || evasions >= 2;
    }

    boolean recoveredAfterLow() {
        return recoveredAfterLow;
    }

    boolean damagedRecently(int now) {
        return now - lastDamageTick <= 40;
    }

    double mobility() {
        double total = moved + still;
        return total < 0.01 ? 0 : moved / total;
    }

    /** True when the opponent tends to stand still while in view. */
    boolean stationary() {
        return sightings > 20 && still > moved * 1.5;
    }

    /** True when the opponent tends to open the distance while in view. */
    boolean retreats() {
        return sightings > 20 && retreats > approaches * 1.4;
    }

    /**
     * The most common recent eye position, quantised to one block. This is a
     * memory of where the opponent keeps appearing, not a live position.
     */
    Vec3 habitual(int now) {
        habit.clear();
        for (Sample sample : samples) {
            if (now - sample.tick() > HABIT_WINDOW) continue;
            habit.merge(BlockPos.containing(sample.eye()), 1, Integer::sum);
        }
        BlockPos best = null;
        int high = 0;
        for (var entry : habit.entrySet()) {
            if (entry.getValue() > high) {
                high = entry.getValue();
                best = entry.getKey();
            }
        }
        return high >= 3 && best != null ? Vec3.atCenterOf(best) : null;
    }
}
