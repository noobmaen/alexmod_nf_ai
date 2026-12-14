package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;

/** Look ahead on a blind descent. Never query the position of a hidden opponent. */
final class BlindDescent {
    private Path inspected;
    private int inspectAgain;
    private Path crossing;
    private int deadline;

    boolean continuing(Ranger mob) {
        if (crossing == null) return false;
        if (mob.tickCount < deadline && mob.getNavigation().getPath() == crossing && !crossing.isDone()) return true;
        cancel(mob);
        return false;
    }

    void cancel(Ranger mob) {
        if (crossing != null && mob.getNavigation().getPath() == crossing) mob.getNavigation().stop();
        crossing = null;
        inspected = null;
    }

    boolean redirect(ServerLevel level, Ranger mob, Vec3 seen) {
        var navigation = mob.getNavigation();
        Path path = navigation.getPath();
        if (path == null || !mob.onGround()) return false;
        if (path == inspected && path.getNextNodeIndex() < inspectAgain) return false;
        inspected = path;
        inspectAgain = path.getNextNodeIndex() + 8;
        Path alternate = bypass(level, mob, path, seen);
        if (alternate == null || !navigation.moveTo(alternate, 1)) return false;
        crossing = navigation.getPath();
        // If this is the only lane, cross it at speed without letting a
        // short replan put us back on the same step every few ticks.
        deadline = mob.tickCount + (alternate == path ? 44 : 110);
        return true;
    }

    /** Null for ordinary movement, the original path for a forced crossing. */
    static Path bypass(ServerLevel level, Ranger mob, Path path, Vec3 seen) {
        if (path == null || !path.canReach() || path.isDone()
                || mob.profile() == RangerProfile.EDGE_ROTATE_BOUND_DIRECT) return null;
        int start = Math.max(1, path.getNextNodeIndex());
        int end = Math.min(start + 12, path.getNodeCount());
        for (int i = start; i < end; i++) {
            BlockPos stair = path.getNodePos(i);
            BlockPos prev = path.getNodePos(i - 1);
            if (stair.getY() >= prev.getY()) continue;
            // Don't detour for every single-block ripple in open terrain.
            if (i + 1 >= path.getNodeCount() || path.getNode(i + 1).y >= stair.getY()) continue;
            Vec3 feet = Vec3.atBottomCenterOf(stair);
            Vec3 forward = feet.subtract(Vec3.atBottomCenterOf(prev)).horizontal().normalize();
            if (!blindSpot(level, mob, feet, forward, seen)) continue;
            // Rejoin a few nodes past the stairs, not at a distant search
            // destination. The ordinary planner takes over again from there.
            BlockPos goal = path.getNodePos(Math.min(i + 6, path.getNodeCount() - 1));
            if (goal.distSqr(stair) <= 4 || !SpatialIndex.of(level).requestWalk()) return path;
            // Ask vanilla for a different route, excluding the width of the
            // exposed stair. Ground-level paths underneath remain available.
            BlockPos center = mob.blockPosition();
            int limit = 48;
            PathNavigationRegion region = new PathNavigationRegion(level,
                    center.offset(-limit, -limit, -limit), center.offset(limit, limit, limit));
            Path other = new PathFinder(new AvoidStair(stair), 384)
                    .findPath(region, mob, Set.of(goal), limit, 2, 1);
            if (other == null || !other.canReach() || other.getNodeCount() < 2) return path;
            mob.stairBypasses++;
            return other;
        }
        return null;
    }

    private static boolean blindSpot(ServerLevel level, Ranger mob, Vec3 feet, Vec3 forward, Vec3 seen) {
        if (seen != null && exposed(level, mob, feet, seen)) return true;
        // A previous sighting may still be up on a ridge. Only speculate
        // about viewpoints under low overhangs, not ordinary open slopes.
        Vec3 across = new Vec3(-forward.z, 0, forward.x);
        for (int distance = 4; distance <= 14; distance += 2) {
            for (int side = -1; side <= 1; side++) {
                BlockPos base = BlockPos.containing(feet.add(forward.scale(distance)).add(across.scale(side)));
                for (int drop = 1; drop <= 5; drop++) {
                    BlockPos pos = base.below(drop);
                    if (!level.isLoaded(pos) || level.getBlockState(pos.above(2)).isAir()) continue;
                    if (!PositionQuery.canStand(level, mob, pos)) continue;
                    Vec3 eye = Vec3.atBottomCenterOf(pos).add(0, mob.getEyeHeight(), 0);
                    if (exposed(level, mob, feet, eye)) return true;
                    break;
                }
            }
        }
        return false;
    }

    private static boolean exposed(ServerLevel level, Ranger mob, Vec3 feet, Vec3 eye) {
        return !PositionQuery.clearSight(level, mob, feet.add(0, mob.getEyeHeight(), 0), eye)
                && RangerPlan.lowerExposed(level, mob, feet, eye);
    }

    private static final class AvoidStair extends WalkNodeEvaluator {
        private final BlockPos stair;

        AvoidStair(BlockPos stair) {
            this.stair = stair;
        }

        @Override public int getNeighbors(Node[] neighbors, Node current) {
            int count = super.getNeighbors(neighbors, current);
            int kept = 0;
            for (int i = 0; i < count; i++) {
                Node node = neighbors[i];
                if (current.y - node.y > 1 || !mob.isWithinHome(node.asBlockPos())) continue;
                if (node.y >= stair.getY() - 1 && Math.abs(node.x - stair.getX()) <= 1
                        && Math.abs(node.z - stair.getZ()) <= 1) continue;
                neighbors[kept++] = node;
            }
            return kept;
        }
    }
}
