package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Pick a region of the home area, independently of the short movement choices.
 * Only the winning region gets a navigation request. No tournament coordinates
 * or live target position enter the search.
 */
final class RegionPlan {
    private enum Objective { SEARCH, SPACE, OVERLOOK }

    private static final int WIDTH = 7;
    private static final int[] HEIGHTS = {0, 1, -1, 2, -2, 3, -3, 4};
    private final int[] avoidUntil = new int[WIDTH * WIDTH];
    private Objective objective;
    private BlockPos destination;
    private int region;
    private int reconsider;
    private Vec3 anchor;

    /** With no sightings, look for a nearby view of several approaches to home. */
    static BlockPos opening(ServerLevel level, Ranger mob) {
        BlockPos home = mob.getHomePosition();
        Vec3 center = Vec3.atBottomCenterOf(home).add(0, mob.getEyeHeight(), 0);
        BlockPos best = null;
        double high = Double.NEGATIVE_INFINITY;
        for (int x = -18; x <= 18; x += 9) {
            for (int z = -18; z <= 18; z += 9) {
                BlockPos base = home.offset(x, 0, z);
                if (base.distToCenterSqr(mob.position()) > 22 * 22) continue;
                BlockPos pos = stand(level, mob, base);
                if (pos == null) continue;
                Vec3 eye = Vec3.atBottomCenterOf(pos).add(0, mob.getEyeHeight(), 0);
                double score = 2 * (eye.y - center.y) - 0.25 * eye.distanceTo(mob.getEyePosition());
                if (PositionQuery.clearSight(level, mob, eye, center)) score += 5;
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    if (PositionQuery.clearSight(level, mob, eye, center.relative(side, 14))) score += 3;
                }
                if (score > high) {
                    high = score;
                    best = pos;
                }
            }
        }
        return best;
    }

    BlockPos choose(ServerLevel level, Ranger mob, SightHistory sight, boolean retreat, double range) {
        int now = mob.tickCount;
        double gap = sight.lastSeen.distanceTo(mob.getEyePosition());
        Objective need = sight.unseen >= 12 || sight.partialTicks >= 10 ? Objective.SEARCH
                : retreat ? Objective.SPACE
                : sight.unseen == 0 && gap > 18 ? Objective.OVERLOOK : null;
        if (need == null) {
            objective = null;
            destination = null;
            return null;
        }
        if (destination != null && destination.distToCenterSqr(mob.position()) < 3 * 3) {
            avoidUntil[region] = now + 140;
            destination = null;
            reconsider = now + 12;
        }
        if (objective == need && now < reconsider && anchor.distanceToSqr(sight.lastSeen) < 9 * 9) return destination;

        objective = need;
        anchor = sight.lastSeen;
        reconsider = now + 48;
        Vec3 predicted = anchor.add(sight.motion.horizontal().scale(Math.min(14, sight.unseen + 6)));
        // As the observation ages, check other parts of the neighborhood too.
        Vec3 across = anchor.subtract(mob.position()).horizontal().normalize().yRot((float) (Math.PI / 2))
                .scale(Math.min(12, 3 + sight.unseen * 0.06));
        BlockPos home = mob.getHomePosition();
        Vec3 center = Vec3.atBottomCenterOf(home);
        double high = Double.NEGATIVE_INFINITY;
        BlockPos best = null;
        int bestIndex = -1;
        for (int i = 0; i < avoidUntil.length; i++) {
            if (avoidUntil[i] > now) continue;
            BlockPos base = home.offset((i % WIDTH - WIDTH / 2) * 9, 0, (i / WIDTH - WIDTH / 2) * 9);
            if (!mob.isWithinHome(base) || base.distToCenterSqr(mob.position()) > 36 * 36) continue;
            BlockPos pos = stand(level, mob, base);
            if (pos == null) continue;
            Vec3 feet = Vec3.atBottomCenterOf(pos);
            double travel = feet.distanceTo(mob.position());
            if (travel < 5) continue;
            Vec3 eye = feet.add(0, mob.getEyeHeight(), 0);
            double distance = eye.distanceTo(predicted);
            boolean view = PositionQuery.clearSight(level, mob, eye, predicted);
            double height = Math.clamp(feet.y - mob.getY(), -3, 3);
            double centrality = feet.distanceTo(center);
            double score = 1.4 * height - 0.18 * centrality - 0.42 * travel;
            switch (need) {
                case SEARCH -> {
                    score += (view ? 13 : 0) - 0.85 * Math.abs(distance - 6);
                    if (PositionQuery.clearSight(level, mob, eye, predicted.add(across))) score += 5;
                    if (PositionQuery.clearSight(level, mob, eye, predicted.subtract(across))) score += 5;
                }
                case SPACE -> {
                    if (distance < gap + 3) continue;
                    score += Math.min(range, distance) - 0.35 * centrality + (view ? 3 : 0);
                }
                case OVERLOOK -> {
                    if (!view || distance >= gap - 4) continue;
                    score -= Math.abs(distance - range);
                    // Prefer a ridge with a clear view over a completely exposed patch.
                    if (!PositionQuery.clearSight(level, mob, predicted, feet.add(0, 0.6, 0))) score += 6;
                }
            }
            if (pos.equals(destination) && need != Objective.SEARCH) score += 3;
            if (score > high) {
                best = pos;
                bestIndex = i;
                high = score;
            }
        }
        region = bestIndex;
        destination = best;
        return best;
    }

    void failed(int now) {
        avoidUntil[region] = now + 120;
        destination = null;
        reconsider = now + 6;
    }

    private static BlockPos stand(ServerLevel level, Ranger mob, BlockPos base) {
        for (int y : HEIGHTS) {
            BlockPos pos = base.above(y);
            if (mob.isWithinHome(pos) && PositionQuery.canStand(level, mob, pos)) return pos;
        }
        return null;
    }
}
