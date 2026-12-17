package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.tactical.BodySight;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Receding, sub-block steering between cover cycles. Compare where the
 * ranger will be during the draw with where it can actually release from.
 * The ordinary planner still owns long moves and closing the distance. */
final class DrawFootwork {
    private Vec3 destination;
    private Vec3 observedFrom;
    private Vec3 anchor;
    private int since;
    private int next;
    private int lastTick;
    private int sign;

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, int charge, int cooldown, boolean holding) {
        int now = mob.tickCount;
        Vec3 here = mob.position();
        if (lastTick + 1 != now || anchor == null || here.distanceToSqr(anchor) > 0.16 * 0.16) {
            anchor = here;
            since = now;
        }
        if (lastTick + 1 != now) destination = null;
        lastTick = now;
        double gap = sight.lastSeen.distanceTo(mob.getEyePosition());
        if (!mob.onGround() || gap < 7 || gap > 60 || sight.unseen > 12
                || !sight.last.bow() || mob.exchanges.rushesMelee() || mob.hurtTime > 7) {
            destination = null;
            return false;
        }
        boolean blind = sight.unseen > 0 || sight.partialTicks > 0;
        if (destination != null && (now >= next || here.distanceToSqr(destination) < 0.01
                || observedFrom.distanceToSqr(sight.lastSeen) > 1 || charge >= 18 && blind
                || !CoverEdge.clearWalk(level, mob, here, destination))) destination = null;
        if (destination == null) {
            if (now < next || !holding && now - since < 5
                    || blind && charge >= 18
                    || !SpatialIndex.of(level).requestWalk()) return false;
            next = now + 6;
            observedFrom = sight.lastSeen;
            destination = choose(level, mob, sight, charge, cooldown, holding);
            if (destination == null) return false;
            mob.metrics().drawSteps++;
        }
        mob.edgeStep(destination);
        mob.exchanges.action = "draw_step";
        return true;
    }

    private Vec3 choose(ServerLevel level, Ranger mob, SightHistory sight, int charge, int cooldown, boolean holding) {
        Vec3 here = mob.position();
        Vec3 enemy = sight.lastSeen;
        Vec3 forward = enemy.subtract(here).horizontal().normalize();
        Vec3 side = new Vec3(-forward.z, 0, forward.x);
        // A short exposure estimate from the observed motion and a second
        // plausible angle. Never consult a concealed entity's actual location.
        Vec3 expected = enemy.add(sight.motion.horizontal().scale(Math.min(9, 5 + sight.unseen)));
        double current = BodySight.exposure(level, mob, enemy, here);
        boolean visible = sight.unseen == 0;
        boolean urgent = sight.prepared() || mob.exchanges.risk(mob.getEyePosition(), enemy) > 0;
        if (current == 0 || !holding && current < 0.12 && !urgent) return null;
        if (sign == 0) sign = mob.getRandom().nextBoolean() ? 1 : -1;
        double stride = 0.043 * 6 + 0.17 * Math.min(5, cooldown);
        int remaining = Math.max(0, 20 - charge);
        double best = 0.15;
        Vec3 end = null;
        int chosen = sign;
        // The extra distance beyond the six-tick window keeps the movement
        // controller from braking halfway through the step.
        for (int i = 0; i < 6; i++) {
            int turn = (i & 1) == 0 ? sign : -sign;
            double advance = switch (i / 2) {
                case 0 -> 0;
                case 1 -> 0.75;
                default -> -0.75;
            };
            Vec3 direction = side.scale(turn).add(forward.scale(advance)).normalize();
            Vec3 goal = here.add(direction.scale(stride + 0.18));
            if (!CoverEdge.clearWalk(level, mob, here, goal)) continue;
            Vec3 mid = here.add(direction.scale(stride));
            Vec3 view = mid.add(0, mob.getEyeHeight(), 0);
            boolean window = PositionQuery.clearSight(level, mob, view, enemy)
                    || PositionQuery.clearSight(level, mob, view, sight.lastCenter);
            // A narrow window is valuable. EdgePlan owns intentional
            // hide-and-return cycles; don't drift behind a wall mid-draw.
            if (!window) continue;
            double exposed = BodySight.exposure(level, mob, enemy, mid);
            double future = expected.distanceToSqr(enemy) < 0.04 ? exposed
                    : BodySight.exposure(level, mob, expected, mid);
            double gain = current - (0.65 * exposed + 0.35 * Math.max(exposed, future));
            double lateral = Math.abs(direction.dot(side));
            double score = gain * (urgent ? 9 : 6) + current * lateral
                    + (turn == sign ? 0.17 : 0) + 0.12 * advance
                    + mob.getDeltaMovement().dot(direction) * 2;
            if (score > best && (!visible || remaining > 6 || RangerBow.preview(level, mob, view, sight))) {
                best = score;
                end = goal;
                chosen = turn;
            }
        }
        sign = chosen;
        if (end == null && holding && visible && mob.tickCount - since >= 6) {
            return tightStep(level, mob, sight, forward, side, current);
        }
        return end;
    }

    /** A doorway or a one-block bridge can reject every full stride. Try
     * moving along the lane or just inside its lip, retaining a usable view. */
    private Vec3 tightStep(ServerLevel level, Ranger mob, SightHistory sight, Vec3 forward, Vec3 side, double current) {
        Vec3 here = mob.position();
        Vec3 best = null;
        double high = 0;
        for (int i = 0; i < 4; i++) {
            Vec3 offset = switch (i) {
                case 0 -> side.scale(0.18 * sign);
                case 1 -> side.scale(-0.18 * sign);
                case 2 -> forward.scale(0.36);
                default -> forward.scale(-0.30);
            };
            Vec3 goal = here.add(offset);
            if (!CoverEdge.clearWalk(level, mob, here, goal)) continue;
            Vec3 view = goal.add(0, mob.getEyeHeight(), 0);
            if (!PositionQuery.clearSight(level, mob, view, sight.lastSeen)
                    && !PositionQuery.clearSight(level, mob, view, sight.lastCenter)) continue;
            double exposure = BodySight.exposure(level, mob, sight.lastSeen, goal);
            double score = (current - exposure) * 8 + (i < 2 ? 0.45 : i == 2 ? 0.3 : 0);
            if (score > high && RangerBow.preview(level, mob, view, sight)) {
                high = score;
                best = goal;
            }
        }
        return best;
    }
}
