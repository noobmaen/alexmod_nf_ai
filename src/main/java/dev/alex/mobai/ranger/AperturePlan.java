package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Search short, level, directly steerable strips. Rays can hit unrelated
 * blocks: this estimates return exposure, never certifies full concealment. */
final class AperturePlan {
    private Vec3 anchor;
    private Vec3 observer;
    private Vec3 lateral;
    private Vec3 best;
    private double bestCost;
    private int strip;
    private int retry;
    private int until;
    private int lastTick;

    void reset() {
        anchor = best = null;
        until = 0;
    }

    void released(int now) {
        // A good launch point can still be a bad place to reload.
        reset();
        retry = now + 30;
    }

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight) {
        int now = mob.tickCount;
        if (lastTick + 1 < now) reset();
        lastTick = now;
        if (anchor != null && (!mob.onGround() || observer.distanceToSqr(sight.lastSeen) > 0.65 * 0.65
                || now >= until || mob.hurtTime > 0 || sight.motion.horizontalDistance() > 0.1)) {
            reset();
            retry = now + 24;
        }
        if (anchor == null) {
            if (now < retry || !mob.onGround() || sight.unseen == 0 && sight.exposed < 5
                    || sight.motion.horizontalDistance() > 0.07 || mob.hurtTime > 0) return false;
            // Don't replace a working mobile exchange with a stationary one.
            // An opening close to the opponent may hide both shoulders but
            // leave our entire centre line exposed to their calibrated aim.
            if (!mob.exchanges.stalled() && sight.partialTicks == 0) {
                if (sight.unseen == 0) {
                    if (PositionQuery.clearSight(level, mob, sight.lastSeen, mob.position().add(0, 0.65, 0))) return false;
                } else if (mob.getTicksUsingItem() < 15) {
                    // Search takes at least five ticks. Stay out of a narrow
                    // return lane until the next draw can actually finish.
                    return false;
                }
            }
            anchor = mob.position();
            observer = sight.lastSeen;
            Vec3 forward = observer.subtract(anchor).horizontal().normalize();
            lateral = new Vec3(-forward.z, 0, forward.x);
            strip = 0;
            bestCost = Double.POSITIVE_INFINITY;
            until = now + 55;
        }
        if (strip < 11) {
            if (!SpatialIndex.of(level).requestWalk()) return false;
            if (strip < 3) {
                sample(level, mob, sight, anchor.add(-lateral.z * (strip - 1) * 0.65, 0,
                        lateral.x * (strip - 1) * 0.65), 0.4);
            } else if (strip < 9) {
                // Two unrelated edges can hide a slit between *two blocked*
                // samples. Sweep the middle strip even without a coarse hit.
                double offset = ((strip - 3) / 2 + 0.5) * (strip % 2 == 0 ? 0.5 : -0.5);
                sample(level, mob, sight, anchor.add(lateral.scale(offset)), 0.05);
            } else if (best != null) {
                sample(level, mob, sight, best, strip == 9 ? 0.1 : 0.05);
            }
            if (++strip >= 3 && strip < 9 && (bestCost <= 6.5 || sight.unseen == 0 && best != null)) strip = 9;
            if (strip < 11) return false;
        }
        if (best == null || bestCost > 6.5 || !CoverEdge.clearWalk(level, mob, mob.position(), best)
                || now % 4 == 0 && score(level, mob, sight, best) > 7) {
            reset();
            retry = now + 32;
            return false;
        }
        mob.exchanges.action = "aperture";
        mob.exchanges.metrics.apertureTicks++;
        mob.setSprinting(false);
        mob.edgeStep(best);
        return true;
    }

    private void sample(ServerLevel level, Ranger mob, SightHistory sight, Vec3 center, double step) {
        for (int i = -5; i <= 5; i++) {
            Vec3 feet = center.add(lateral.scale(step * i));
            double cost = score(level, mob, sight, feet);
            if (cost < bestCost) {
                bestCost = cost;
                best = feet;
            }
        }
    }

    private double score(ServerLevel level, Ranger mob, SightHistory sight, Vec3 feet) {
        Vec3 eye = feet.add(0, mob.getEyeHeight(), 0);
        if (!PositionQuery.clearSight(level, mob, eye, observer)
                || !CoverEdge.clearWalk(level, mob, anchor, feet)
                || !RangerBow.preview(level, mob, eye, sight)) return Double.POSITIVE_INFINITY;
        double cost = anchor.distanceTo(feet) * 0.45;
        for (int i = -1; i <= 1; i++) {
            Vec3 column = feet.add(lateral.scale(i * 0.32));
            for (int j = 0; j < 3; j++) {
                if (PositionQuery.clearSight(level, mob, observer, column.add(0, 0.25 + 0.67 * j, 0))) cost++;
            }
        }
        for (int sign = -1; sign <= 1; sign += 2) {
            Vec3 shift = lateral.scale(sign * 0.07);
            if (!PositionQuery.clearSight(level, mob, eye.add(shift), observer)) cost += 0.75;
            if (!PositionQuery.clearSight(level, mob, eye, observer.add(shift.scale(2)))) cost += 0.5;
        }
        return cost;
    }
}
