package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Receding local routes: sight range is independent of the pathfinding budget. */
final class RangerPlan {
    private enum Mode { CLOSE, CIRCLE, RETREAT, REPOSITION, SHELTER, RETURN }
    private Mode mode;
    private int side = 1;
    private int nextTurn;
    private int nextPlan;
    private int retreatUntil;
    private int nextRetreat;
    private int nextJump;
    private boolean takingCover;
    private final Set<BlockPos> failed = new HashSet<>();

    void reset() {
        mode = null;
        takingCover = false;
        retreatUntil = 0;
        failed.clear();
    }

    /** Returns true when the ranger commits to running instead of drawing. */
    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, boolean blocked) {
        if (mob.profile().advances()) return advance(level, mob, sight);
        if (mob.profile().orbits()) return orbit(mob, sight);

        Vec3 relative = sight.lastSeen.subtract(mob.position()).horizontal();
        double distance = relative.length();
        double projected = relative.add(sight.motion.scale(10)).length();
        Mode desired;
        if (sight.cover != null || blocked || sight.partialTicks > 0) desired = Mode.REPOSITION;
        else if (Math.min(distance, projected) < (mode == Mode.RETREAT ? 23 : 17)) desired = Mode.RETREAT;
        else if (distance > (mode == Mode.CLOSE ? 32 : 39)) desired = Mode.CLOSE;
        else desired = Mode.CIRCLE;

        var navigation = mob.getNavigation();
        int now = mob.tickCount;
        if (mode != desired) {
            mode = desired;
            navigation.stop();
            failed.clear();
            takingCover = false;
            nextPlan = now;
        }
        // A short escape between draws, followed by a window in which a player can catch up.
        if (mode == Mode.RETREAT && now >= nextRetreat && !mob.isUsingItem()) {
            retreatUntil = now + 15;
            nextRetreat = now + 55;
        }
        boolean run = switch (mode) {
            case CLOSE -> distance > 76;
            case RETREAT -> now < retreatUntil;
            case REPOSITION -> distance > 12 && (sight.unseen == 0 || sight.unseen > 6 || !mob.isUsingItem());
            case CIRCLE -> takingCover && !navigation.isDone() && !mob.isUsingItem();
            default -> throw new IllegalStateException("Withdrawal managed separately");
        };
        if (now < nextPlan || !(mob.onGround() || mob.isInWater()) || !SpatialIndex.of(level).requestWalk()) {
            return run;
        }
        if (now >= nextTurn) {
            side = -side;
            nextTurn = now + 24 + mob.getRandom().nextInt(24);
        }
        Vec3 forward = distance > 0.1 ? relative.normalize() : new Vec3(1, 0, 0);
        boolean mobile = !mob.profile().holdsCover();
        boolean exposed = mob.profile().shelterAware() && exposedTo(level, mob, sight.lastSeen);
        if (!mobile && !exposed && mode != Mode.RETREAT && !blocked && sight.unseen == 0 && sight.partialTicks == 0
                && distance < 64 && protectedView(level, mob, mob.position(), sight.lastSeen, mob.profile().mutualCover())) {
            // Hold a good position instead of strafing straight out of it.
            navigation.stop();
            nextPlan = now + 10;
            takingCover = false;
            return false;
        }
        BlockPos best = choose(level, mob, sight, forward);
        if (!route(mob, best, sight.lastSeen)) {
            takingCover = false;
            side = -side;
            nextPlan = now + 5;
            return run;
        }
        nextPlan = now + (run ? 12 : mode == Mode.REPOSITION ? 8 : 16);
        takingCover = !mobile && mode == Mode.CIRCLE
                && protectedView(level, mob, Vec3.atBottomCenterOf(best), sight.lastSeen, mob.profile().mutualCover());
        if (mode == Mode.CIRCLE) return takingCover && !mob.isUsingItem();
        return run;
    }

    /**
     * Evasive advance: keep a lateral offset from the target, flip direction,
     * jump periodically, and sprint in bursts while still drawing between them.
     */
    private boolean advance(ServerLevel level, Ranger mob, SightHistory sight) {
        int now = mob.tickCount;
        if (now >= nextTurn) {
            side = -side;
            nextTurn = now + 16 + mob.getRandom().nextInt(18);
        }
        if (now >= nextPlan) {
            LivingEntity target = mob.getTarget();
            Vec3 goal = target != null ? target.position() : sight.lastSeen;
            if (goal != null) {
                Vec3 flat = goal.subtract(mob.position()).horizontal();
                if (flat.lengthSqr() > 0.01) {
                    Vec3 lateral = new Vec3(-flat.z, 0, flat.x).normalize()
                            .scale(side * (2 + mob.getRandom().nextDouble() * 2));
                    Vec3 dest = goal.add(lateral);
                    mob.getNavigation().moveTo(dest.x, goal.y, dest.z, 1.2);
                }
            }
            nextPlan = now + 8;
        }
        if (mob.onGround() && now >= nextJump) {
            mob.getJumpControl().jump();
            nextJump = now + 20 + mob.getRandom().nextInt(25);
        }
        return (now % 60) < 24;
    }

    /**
     * Close orbit: hold a 4-11 block band, strafe on a circle, and sprint only
     * when the opponent is too close or too far.
     */
    private boolean orbit(Ranger mob, SightHistory sight) {
        int now = mob.tickCount;
        Vec3 relative = sight.lastSeen.subtract(mob.position()).horizontal();
        double distance = relative.length();
        if (distance < 0.01) return false;
        if (now >= nextTurn) {
            side = -side;
            nextTurn = now + 14 + mob.getRandom().nextInt(14);
        }
        if (now >= nextPlan) {
            Vec3 forward = relative.normalize();
            Vec3 lateral = new Vec3(-forward.z, 0, forward.x);
            Vec3 dest = sight.lastSeen.subtract(forward.scale(6)).add(lateral.scale(side * 3.5));
            mob.getNavigation().moveTo(dest.x, mob.getY(), dest.z, 1.1);
            nextPlan = now + 8;
        }
        if (mob.onGround() && now >= nextJump && distance < 10) {
            mob.getJumpControl().jump();
            nextJump = now + 24 + mob.getRandom().nextInt(22);
        }
        return distance < 4 || distance > 14;
    }

    private BlockPos choose(ServerLevel level, Ranger mob, SightHistory sight, Vec3 forward) {        Vec3 lateral = new Vec3(-forward.z * side, 0, forward.x * side);
        BlockPos best = null;
        double high = Double.NEGATIVE_INFINITY;
        // Sample both long steps and short escapes, including the opposite side of an obstacle.
        for (int i = 0; i < 16; i++) {
            double angle = (i % 8) * Math.PI / 4;
            Vec3 step = forward.scale(Math.cos(angle)).add(lateral.scale(Math.sin(angle))).scale(i < 8 ? 9 : 4);
            BlockPos base = BlockPos.containing(mob.position().add(step));
            for (int y : HEIGHTS) {
                BlockPos pos = base.above(y);
                if (!mob.isWithinHome(pos) || failed.contains(pos) || !PositionQuery.canStand(level, mob, pos)) continue;
                Vec3 eye = Vec3.atBottomCenterOf(pos).add(0, mob.getEyeHeight(), 0);
                double gap = eye.subtract(sight.lastSeen).horizontalDistance();
                double across = step.dot(lateral);
                double score = switch (mode) {
                    case CLOSE -> -gap + 0.1 * across;
                    case RETREAT -> gap + 0.05 * across;
                    case CIRCLE -> -Math.abs(gap - 26) + 0.25 * across + 0.75 * Math.abs(across);
                    case REPOSITION -> -Math.abs(gap - 8) + 0.25 * across + 0.2 * Math.abs(across) + y;
                    default -> throw new IllegalStateException("Withdrawal managed separately");
                };
                score += y * 0.8;
                boolean clear = PositionQuery.clearSight(level, mob, eye, sight.lastSeen);
                if (mode == Mode.REPOSITION || mode == Mode.CIRCLE) {
                    if (!clear) score -= 12;
                    if (sight.cover != null && !PositionQuery.clearSight(level, mob, eye, sight.cover)) score -= 10;
                }
                if (mode == Mode.REPOSITION) score += clear ? 14 : -18;
                boolean safeCover = !mob.profile().shelterAware() || !exposedTo(level, mob, sight.lastSeen);
                if (mob.profile().holdsCover() && safeCover && mode == Mode.CIRCLE && gap >= 16 && gap < 64
                        && !PositionQuery.clearSight(level, mob, sight.lastSeen, eye)
                        && protectedView(level, mob, Vec3.atBottomCenterOf(pos), sight.lastSeen, mob.profile().mutualCover())) score += 18;
                if (score > high) {
                    high = score;
                    best = pos;
                }
                break;
            }
        }
        return best;
    }

    private static boolean protectedView(ServerLevel level, Ranger mob, Vec3 feet, Vec3 seen, boolean mutual) {        Vec3 eye = feet.add(0, mob.getEyeHeight(), 0);
        if (!screened(level, mob, feet.add(0, 0.65, 0), seen) || !PositionQuery.clearSight(level, mob, eye, seen)) {
            return false;
        }
        if (!mutual) return true;
        // A one-way view is not cover: if the opponent's eye can see the head or body, keep moving.
        return !PositionQuery.clearSight(level, mob, seen, eye)
                && !PositionQuery.clearSight(level, mob, seen, feet.add(0, 0.9, 0));
    }

    // Only credit nearby blocks as our own shelter; the opponent's wall isn't ours.
    /** True when the opponent's last observed eye can see the ranger's eye or body. */
    private static boolean exposedTo(ServerLevel level, Ranger mob, Vec3 seen) {
        return PositionQuery.clearSight(level, mob, seen, mob.getEyePosition())
                || PositionQuery.clearSight(level, mob, seen, mob.getBoundingBox().getCenter());
    }

    private static boolean screened(ServerLevel level, Ranger mob, Vec3 point, Vec3 danger) {
        Vec3 end = point.lerp(danger, Math.min(1, 9 / point.distanceTo(danger)));
        return level.isLoaded(BlockPos.containing(end)) && !PositionQuery.clearSight(level, mob, point, end);
    }

    private static boolean sheltered(ServerLevel level, Ranger mob, Vec3 feet, Vec3 danger) {
        return screened(level, mob, feet.add(0, mob.getEyeHeight(), 0), danger)
                && screened(level, mob, feet.add(0, 0.9, 0), danger)
                && screened(level, mob, feet.add(0, 0.25, 0), danger);
    }

    boolean withdraw(ServerLevel level, Ranger mob, Engagement engagement) {
        var navigation = mob.getNavigation();
        int now = mob.tickCount;
        Mode desired = engagement.intent() == Engagement.Intent.RETURN ? Mode.RETURN : Mode.SHELTER;
        if (mode != desired) {
            reset();
            mode = desired;
            navigation.stop();
            nextPlan = now;
        }
        if (now < nextPlan || !mob.onGround() || !SpatialIndex.of(level).requestWalk()) return !navigation.isDone();
        Vec3 danger = engagement.danger();
        if (mode == Mode.SHELTER && sheltered(level, mob, mob.position(), danger)) {
            navigation.stop();
            nextPlan = now + 10;
            return false;
        }
        if (!navigation.isDone()) {
            nextPlan = now + 6;
            return true;
        }
        Vec3 home = Vec3.atBottomCenterOf(mob.getHomePosition());
        Vec3 heading = mode == Mode.RETURN ? home.subtract(mob.position()) : mob.position().subtract(danger);
        Vec3 forward = heading.horizontal().normalize();
        double high = Double.NEGATIVE_INFINITY;
        BlockPos best = null;
        for (int i = 0; i < 24; i++) {
            double length = 4 + 4 * (i / 8);
            Vec3 step = forward.yRot((float) ((i % 8) * Math.PI / 4)).scale(length);
            BlockPos base = BlockPos.containing(mob.position().add(step));
            for (int y : HEIGHTS) {
                BlockPos pos = base.above(y);
                if (failed.contains(pos) || !PositionQuery.canStand(level, mob, pos)) continue;
                Vec3 feet = Vec3.atBottomCenterOf(pos);
                double homeDistance = feet.distanceTo(home);
                if (!mob.isWithinHome(pos) && homeDistance >= mob.position().distanceTo(home)) continue;
                double score = -homeDistance;
                if (mode == Mode.SHELTER) {
                    if (step.dot(forward) < -1) continue;
                    score = 0.45 * step.dot(forward) - 0.25 * homeDistance;
                    if (sheltered(level, mob, feet, danger)) score += 40 - length;
                }
                if (score > high) {
                    best = pos;
                    high = score;
                }
                break;
            }
        }
        nextPlan = now + 6;
        return route(mob, best, danger);
    }

    private boolean route(Ranger mob, BlockPos best, Vec3 danger) {
        // Explicit path length keeps the 112-block follow attribute from growing the search region.
        var navigation = mob.getNavigation();
        Path path = best == null ? null : navigation.createPath(best, 0, 20);
        if (path == null || !path.canReach() || !safeRoute(path, mob, danger) || !navigation.moveTo(path, 1)) {
            if (best == null || failed.size() >= 8) failed.clear();
            if (best != null) failed.add(best);
            return false;
        }
        failed.clear();
        return true;
    }

    private static final int[] HEIGHTS = {0, 1, -1, 2, -2};

    private boolean safeRoute(Path path, Ranger mob, Vec3 seen) {
        double initial = mob.position().subtract(seen).horizontalDistance();
        for (int i = 1; i < path.getNodeCount(); i++) {
            if (mob.isWithinHome() && !mob.isWithinHome(path.getNodePos(i))) return false;
            if (path.getNode(i - 1).y - path.getNode(i).y > 1) return false;
            if ((mode == Mode.RETREAT || mode == Mode.SHELTER)
                    && path.getEntityPosAtNode(mob, i).subtract(seen).horizontalDistance() < initial - 1) {
                return false;
            }
        }
        return true;
    }
}
