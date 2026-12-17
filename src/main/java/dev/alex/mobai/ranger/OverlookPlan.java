package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.tactical.TacticalPathfinder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Before contact look across likely approaches to home. In combat only climb
 * out of a stale exchange, with a credible shot and room to move at the top. */
final class OverlookPlan {
    private Path route;
    private int deadline;
    private int retry;
    private int arrivedUntil;
    private int startY;
    private boolean gained;

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight) {
        var navigation = mob.getNavigation();
        int now = mob.tickCount;
        if (route != null) {
            recordGain(mob);
            if (route.getTarget().distToCenterSqr(mob.position()) < 2.5
                    && mob.getBlockY() >= route.getTarget().getY()) {
                mob.metrics().overlookArrivals++;
                arrivedUntil = now + 14;
                navigation.stop();
                mob.setSprinting(false);
                mob.exchanges.action = "survey";
                route = null;
            } else if (navigation.getPath() != route || route.isDone() || now >= deadline
                    || sight != null && (mob.hurtTime > 7 || mob.exchanges.threatens(mob, sight)
                    || sight.unseen == 0 && (mob.charge() >= 14 || mob.getEyePosition().distanceToSqr(sight.lastSeen) < 11 * 11)
                    || RangerPlan.incomingHitTicks(level, mob) <= 8)) {
                cancel(mob);
                return false;
            } else return climb(mob);
        }
        if (sight == null && now < arrivedUntil) {
            mob.setSprinting(false);
            return true;
        }
        if (now < retry || !mob.onGround() || !mob.getFoodData().hasEnoughFood()) return false;
        if (sight != null && (!sight.last.bow() || sight.unseen > 100 || sight.unseen < 32 && !mob.exchanges.obstructedRepeatedly()
                || sight.lastSeen.distanceToSqr(mob.getEyePosition()) < 12 * 12
                || mob.charge() >= 12 && sight.unseen < 55 || mob.hurtTime > 0)) return false;
        if (sight != null && RangerPlan.incomingHitTicks(level, mob) <= 8) return false;
        if (!SpatialIndex.of(level).requestTacticalSearch(false)) return false;
        retry = now + (sight == null ? 36 : 65);
        Path path = TacticalPathfinder.overlook(level, mob, pos -> score(level, mob, sight, pos));
        if (path == null || !navigation.moveTo(path, 1)) return false;
        route = navigation.getPath();
        startY = mob.getBlockY();
        gained = false;
        deadline = now + Math.min(110, 14 + path.getNodeCount() * 7);
        retry = deadline + 60;
        mob.metrics().overlookStarts++;
        return climb(mob);
    }

    private static double score(ServerLevel level, Ranger mob, SightHistory sight, BlockPos pos) {
        Vec3 eye = Vec3.atBottomCenterOf(pos).add(0, mob.getEyeHeight(), 0);
        int exits = Vantage.exits(level, mob, pos);
        if (exits == 0) return Double.NEGATIVE_INFINITY;
        if (sight == null) {
            Vec3 center = Vec3.atBottomCenterOf(mob.getHomePosition()).add(0, mob.getEyeHeight(), 0);
            int views = PositionQuery.clearSight(level, mob, eye, center) ? 2 : 0;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (PositionQuery.clearSight(level, mob, eye, center.relative(side, 10))) views++;
            }
            return views == 0 ? Double.NEGATIVE_INFINITY : views + 0.5 * exits - 0.15 * eye.distanceTo(center);
        }
        double gap = eye.distanceTo(sight.lastSeen);
        if (gap < 10 || !PositionQuery.clearSight(level, mob, eye, sight.lastSeen)
                || !RangerBow.preview(level, mob, eye, sight)) return Double.NEGATIVE_INFINITY;
        return 3 + exits - 0.18 * Math.abs(gap - 17) - mob.exchanges.risk(eye, sight.lastSeen);
    }

    private boolean climb(Ranger mob) {
        mob.exchanges.action = "climb";
        mob.setSprinting(route.getNodeCount() - route.getNextNodeIndex() > 3);
        return true;
    }

    // Sight often opens before the last path node, ending the survey early.
    private void recordGain(Ranger mob) {
        if (!gained && mob.onGround() && mob.getBlockY() >= startY + 3) {
            mob.metrics().overlookGains++;
            gained = true;
        }
    }

    void cancel(Ranger mob) {
        if (route != null) {
            recordGain(mob);
            if (route == mob.getNavigation().getPath()) {
                mob.getNavigation().stop();
                mob.setSprinting(false);
            }
            mob.exchanges.action = "normal";
            route = null;
        }
        arrivedUntil = 0;
    }
}
