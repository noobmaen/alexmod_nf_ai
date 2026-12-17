package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.tactical.BodySight;
import dev.alex.mobai.ai.tactical.OpponentBelief.Forecast;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Cheap samples first. Only the chosen destination will request navigation. */
record Vantage(BlockPos feet, ExchangeSearch.Position position) {
    private static final int[] HEIGHTS = {0, 1, -1, 2, -2, -3};

    static Vantage best(ServerLevel level, Ranger mob, SightHistory sight, List<Forecast> forecast,
                        boolean retreat, BlockPos failed) {
        Vantage best = null;
        double high = Double.NEGATIVE_INFINITY;
        Vec3 forward = sight.lastSeen.subtract(mob.position()).horizontal().normalize();
        double initial = mob.getEyePosition().distanceTo(sight.lastSeen);
        for (int i = 0; i < 16; i++) {
            Vec3 dir = forward.yRot((float) (i * Math.PI / 4));
            BlockPos base = BlockPos.containing(mob.position().add(dir.scale(i < 8 ? 4 : 8)));
            for (int dy : HEIGHTS) {
                BlockPos pos = base.above(dy);
                if (!mob.isWithinHome(pos) || pos.equals(failed) || !PositionQuery.canStand(level, mob, pos)) continue;
                Vec3 end = Vec3.atBottomCenterOf(pos);
                double gap = end.add(0, mob.getEyeHeight(), 0).distanceTo(sight.lastSeen);
                if (gap < (retreat ? initial + 2 : 6)) break;
                var p = evaluate(level, mob, sight, forecast, end);
                if (!retreat && p.view() < 0.25) break;
                double score = p.quality() - 0.065 * p.travel() + (retreat
                        ? 0.6 * (gap - initial) : 5 * p.view() - 0.22 * Math.abs(gap - 13));
                if (score > high) {
                    best = new Vantage(pos, p);
                    high = score;
                }
                break;
            }
        }
        return best;
    }

    static ExchangeSearch.Position evaluate(ServerLevel level, Ranger mob, SightHistory sight,
                                            List<Forecast> forecast, Vec3 feet) {
        Vec3 eye = feet.add(0, mob.getEyeHeight(), 0);
        int travel = (int) Math.ceil(feet.distanceTo(mob.position()) / 0.28);
        double view = 0, exposure = 0, contested = 0, gap = 0;
        for (var hypothesis : forecast) {
            double distance = eye.distanceTo(hypothesis.eye());
            gap += distance * hypothesis.probability();
            if (travel > 0 && distance <= 3 + travel * 0.28) contested += hypothesis.probability();
            boolean clear = PositionQuery.clearSight(level, mob, eye, hypothesis.eye());
            if (clear) view += hypothesis.probability();
            if (RangerPlan.lowerExposed(level, mob, feet, hypothesis.eye())) exposure += hypothesis.probability();
            else if (clear) exposure += hypothesis.probability() * 0.45;
        }
        int exits = exits(level, mob, BlockPos.containing(feet));
        double risk = mob.exchanges.risk(eye, sight.lastSeen);
        double height = Math.clamp(eye.y - sight.lastSeen.y, -3, 3);
        double quality = 1.2 * Math.min(3, exits) + height * 0.4 + 3 * view - 2 * exposure
                - 4 * contested - Math.min(6, risk) - (mob.positions.punishedSpot(feet, mob.tickCount) ? 4 : 0);
        if (mob.profile().has(RangerProfile.Trait.FOOTWORK) && sight.last.bow() && view >= 0.5) {
            quality += returnLane(level, mob, sight, feet);
        }
        return new ExchangeSearch.Position(gap, view, exposure, exits, quality, travel);
    }

    /** Score the position as a pair: a firing point plus a walkable retreat
     * during recovery. A screen must work from both the observed angle and
     * the opponent's projected angle. A dead end is worse than open ground. */
    static double returnLane(ServerLevel level, Ranger mob, SightHistory sight, Vec3 feet) {
        Vec3 observer = sight.lastSeen;
        Vec3 future = observer.add(sight.motion.horizontal().scale(8));
        Vec3 front = observer.subtract(feet).horizontal().normalize();
        Vec3 side = new Vec3(-front.z, 0, front.x);
        double here = BodySight.exposure(level, mob, observer, feet);
        double best = -2;
        for (int sign = -1; sign <= 1; sign += 2) {
            Vec3 tuck = feet.add(side.scale(0.95 * sign));
            if (!CoverEdge.clearWalk(level, mob, feet, tuck)) continue;
            double exposed = BodySight.exposure(level, mob, observer, tuck);
            if (exposed < 1 && future.distanceToSqr(observer) > 0.04) {
                exposed = Math.max(exposed, BodySight.exposure(level, mob, future, tuck));
            }
            best = Math.max(best, 3 * (1 - exposed));
        }
        return best + 2 * (1 - here);
    }

    static int exits(ServerLevel level, Ranger mob, BlockPos pos) {
        int count = 0;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos step = pos.relative(dir);
            if (mob.isWithinHome(step.relative(dir)) && PositionQuery.canStand(level, mob, step)
                    && PositionQuery.canStand(level, mob, step.relative(dir))) count++;
        }
        return count;
    }
}
