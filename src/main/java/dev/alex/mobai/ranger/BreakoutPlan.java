package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import java.util.ArrayList;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/**
 * Leave a confined high position once a closing opponent is committed below
 * or beside it. We keep fighting during the visible approach; this only takes
 * over when the opponent is hidden or underneath us, and picks the exit that
 * puts the most space between us and the last sighting. No arena coordinates
 * or hidden positions are used.
 */
final class BreakoutPlan {
    private record Option(BlockPos end, double score) {}
    private Path path;
    private int deadline;
    private int retry;

    boolean active() { return path != null; }

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, OpponentModel opponent, RangerPlan movement) {
        int now = mob.tickCount;
        Vec3 seen = sight.lastSeen;
        if (path == null) {
            if (now < retry || seen == null || !mob.onGround() || !mob.getFoodData().hasEnoughFood()
                    || seen.distanceToSqr(mob.getEyePosition()) > 24 * 24
                    || mob.getEyeY() - seen.y < 1.8 || !opponent.closingOn(mob.getEyePosition())) return false;
            double horizontal = mob.getEyePosition().subtract(seen).horizontalDistance();
            // A visible target still approaching in the open is a bow fight.
            // If they vanish while closing, allow the time it takes to reach
            // the base before treating the quiet as an ambush; ducking behind
            // a distant tree should not immediately empty the deck.
            if (sight.unseen < 2 && horizontal > 7) return false;
            double expected = Math.max(4, (horizontal - 4) / opponent.closingSpeed(mob.getEyePosition()) - 12);
            if (sight.unseen < expected || sight.unseen > 90) return false;
            if (!SpatialIndex.of(level).requestWalk()) return false;
            retry = now + 8;
            if (!findStairs(level, mob, movement, seen)) return false;
            mob.exchanges.metrics.breakoutStarts++;
            deadline = now + 48;
        }
        if (now >= deadline || mob.getNavigation().getPath() != path || !mob.getFoodData().hasEnoughFood()
                || sight.unseen == 0 && sight.lastSeen.distanceToSqr(mob.getEyePosition()) < 4 * 4) return finish(mob);
        if (path.isDone()) {
            mob.exchanges.metrics.breakouts++;
            mob.exchanges.metrics.descents++;
            return finish(mob);
        }
        mob.exchanges.action = "descend";
        // A sprint resolves the stair before the opponent reaches the deck.
        mob.setSprinting(true);
        return true;
    }

    private boolean finish(Ranger mob) {
        if (path == mob.getNavigation().getPath()) mob.getNavigation().stop();
        path = null;
        mob.setSprinting(false);
        retry = mob.tickCount + 35;
        return false;
    }

    private boolean findStairs(ServerLevel level, Ranger mob, RangerPlan movement, Vec3 seen) {
        BlockPos here = mob.blockPosition();
        var choices = new ArrayList<Option>();
        // The deck opening and the first two steps both count as a usable stair.
        for (int dy : new int[]{0, -1, 1, 2}) {
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                for (int ahead = -2; ahead <= 6; ahead++) {
                    for (int side = -4; side <= 4; side++) {
                        BlockPos rim = here.above(dy).relative(dir, ahead).relative(dir.getClockWise(), side);
                        BlockPos first = rim.relative(dir).below();
                        if (!PositionQuery.canStand(level, mob, first)
                                || !PositionQuery.canStand(level, mob, rim)) continue;
                        BlockPos end = first;
                        while (rim.getY() - end.getY() < 6
                                && PositionQuery.canStand(level, mob, end.relative(dir).below())) {
                            end = end.relative(dir).below();
                        }
                        if (rim.getY() - end.getY() < 4 || !mob.isWithinHome(end)) continue;
                        Vec3 landing = Vec3.atBottomCenterOf(end);
                        double gap = landing.subtract(seen).horizontalDistance();
                        // Only use the long outside stair, not the spiral under
                        // our own deck (the likely way the opponent is coming).
                        if (landing.subtract(mob.position()).horizontalDistance() < 4.5
                                || gap < 3) continue;
                        double score = gap - landing.distanceTo(mob.position()) * 0.15
                                - Math.abs(rim.getY() - mob.getBlockY()) * 2;
                        choices.add(new Option(end, score));
                    }
                }
            }
        }
        choices.sort(Comparator.comparingDouble(Option::score).reversed());
        for (int i = 0; i < Math.min(4, choices.size()); i++) {
            if (i > 0 && !SpatialIndex.of(level).requestWalk()) break;
            Option option = choices.get(i);
            if (!movement.divert(mob, option.end, seen)) continue;
            path = mob.getNavigation().getPath();
            if (path != null && !path.isDone()) return true;
            path = null;
        }
        return false;
    }
}
