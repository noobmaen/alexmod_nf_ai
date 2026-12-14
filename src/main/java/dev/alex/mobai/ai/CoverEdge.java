package dev.alex.mobai.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Two continuous positions, not pathfinding nodes. Use navigation only to get close. */
public record CoverEdge(BlockPos post, Vec3 hide, Vec3 peek, double score) {
    public static CoverEdge find(ServerLevel level, PathfinderMob mob, CoverMemory terrain, Vec3 eye,
                                 BlockPos avoid, CoverEdge from, boolean clearWindow, EdgeTuning tuning) {
        CoverEdge best = null;
        for (BlockPos post : terrain.nearby(level, mob)) {
            if (post.equals(avoid) || post.distToCenterSqr(mob.position()) > 9 * 9
                    || !CoverMemory.solid(level, post)) continue;
            CoverEdge edge = around(level, mob, eye, post, null, tuning);
            if (edge == null || best != null && edge.score >= best.score) continue;
            if (from != null && !from.crossing(level, mob, eye, edge, clearWindow, tuning)) continue;
            best = edge;
        }
        return best;
    }

    public static CoverEdge around(ServerLevel level, PathfinderMob mob, Vec3 eye, BlockPos post,
                                   Vec3 previousPeek, EdgeTuning tuning) {
        Vec3 center = Vec3.atBottomCenterOf(post);
        Vec3 away = center.subtract(eye).horizontal();
        double depth = Math.max(Math.abs(away.x), Math.abs(away.z));
        if (depth < 5) return null;
        // Stand just beyond the far face; align with the projected trunk, not
        // the center of the adjacent block (particularly important on diagonals).
        Vec3 hide = center.add(away.scale(1.15 / depth));
        Vec3 side = Math.abs(away.x) >= Math.abs(away.z) ? new Vec3(0, 0, 1) : new Vec3(1, 0, 0);
        AABB column = CoverMemory.column(level, post);
        AABB body = box(mob, hide);
        if (!CoverMemory.hides(column, eye, body.inflate(0.055, 0.005, 0.055))
                || !walkable(level, mob, hide)) return null;
        double cost = mob.position().distanceTo(hide);
        CoverEdge best = null;
        for (int sign : new int[]{-1, 1}) {
            Vec3 step = side.scale(sign);
            if (previousPeek != null && previousPeek.subtract(hide).dot(step) > 0) continue;
            // A wall can extend the shadow away from the open edge. Only join
            // full, touching columns; never bridge a window or gap.
            BlockPos inside = post.offset((int) -step.x, 0, (int) -step.z);
            boolean wall = CoverMemory.solid(level, inside);
            AABB screen = wall
                    ? new AABB(post).minmax(new AABB(inside)).expandTowards(0, 1, 0) : column;
            for (int i = 1; i <= 12; i++) {
                Vec3 probe = hide.add(step.scale(i * 0.1));
                if (!walkable(level, mob, probe)) break;
                Vec3 view = probe.add(0, mob.getEyeHeight(), 0);
                if (column.clip(view, eye).isPresent() || !PositionQuery.clearSight(level, mob, view, eye)) continue;
                // Leave a little spare travel if the eye clears before the
                // projectile does. A wide wall benefits from a deeper step; a
                // narrow trunk only needs the body clear, and each extra
                // centimetre is exposure.
                Vec3 peek = probe.add(step.scale(wall ? tuning.wallExtra() : tuning.peekExtra()));
                if (!walkable(level, mob, peek)) peek = probe;
                // Minecraft enlarges arrow collision by up to 0.3 blocks.
                // Prefer that extra lateral clearance over a shorter step.
                Vec3 deep = hide.subtract(step.scale(0.16));
                boolean wide = CoverMemory.hides(screen, eye, box(mob, deep).inflate(0.3, 0, 0.3))
                        && CoverMemory.hides(column, eye, box(mob, deep).inflate(0.055, 0.005, 0.055))
                        && walkable(level, mob, deep);
                Vec3 ready = hide;
                for (int j = 1; !wide && j <= 5; j++) {
                    Vec3 closer = hide.add(step.scale(j * 0.04));
                    if (!CoverMemory.hides(column, eye, box(mob, closer).inflate(0.10, 0.005, 0.10))
                            || !walkable(level, mob, closer)) break;
                    ready = closer;
                }
                if (wide) ready = deep;
                double score = cost + 2.2 * ready.distanceTo(peek) + 0.1 * mob.position().distanceTo(peek)
                        - (wide ? 1.5 : 0);
                if (best == null || score < best.score) best = new CoverEdge(post, ready, peek, score);
                break;
            }
        }
        return best;
    }

    public boolean protectedAt(ServerLevel level, PathfinderMob mob, Vec3 eye, Vec3 feet) {
        return CoverMemory.solid(level, post)
                && CoverMemory.hides(CoverMemory.column(level, post), eye, box(mob, feet).inflate(0.025, 0.002, 0.025));
    }

    private boolean crossing(ServerLevel level, PathfinderMob mob, Vec3 eye, CoverEdge next,
                             boolean clearWindow, EdgeTuning tuning) {
        double distance = mob.position().distanceTo(next.hide);
        if (hide.distanceTo(next.hide) < 2 || distance > 8
                || !clearWalk(level, mob, mob.position(), next.hide)) return false;
        // A short sprint from the release point can beat a fresh full draw.
        // Reserve three ticks for acceleration and stopping, plus flight time.
        int travel = 3 + (int) Math.ceil(distance / 0.28);
        int window = 20 + (int) (eye.distanceTo(next.hide) / 3) + tuning.crossBonus();
        if (clearWindow && travel < window) return true;
        // Otherwise only change ends behind an unbroken wall. Because the
        // shadow is convex, the swept body between two hidden stops is hidden.
        if (post.getX() != next.post.getX() && post.getZ() != next.post.getZ()) return false;
        for (BlockPos p : BlockPos.betweenClosed(post, next.post)) {
            if (!CoverMemory.solid(level, p)) return false;
        }
        AABB wall = new AABB(post).minmax(new AABB(next.post)).expandTowards(0, 1, 0);
        return CoverMemory.hides(wall, eye, mob.getBoundingBox()) && CoverMemory.hides(wall, eye, box(mob, next.hide));
    }

    public static boolean clearWalk(ServerLevel level, PathfinderMob mob, Vec3 start, Vec3 end) {
        if (Math.abs(start.y - end.y) > 0.01) return false;
        int steps = (int) Math.ceil(start.distanceTo(end) * 5);
        for (int i = 1; i <= steps; i++) {
            if (!walkable(level, mob, start.lerp(end, (double) i / steps))) return false;
        }
        return true;
    }

    private static AABB box(PathfinderMob mob, Vec3 feet) {
        return mob.getDimensions(mob.getPose()).makeBoundingBox(feet);
    }

    private static boolean walkable(ServerLevel level, PathfinderMob mob, Vec3 feet) {
        BlockPos pos = BlockPos.containing(feet);
        return level.isLoaded(pos) && mob.isWithinHome(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                && level.getFluidState(pos).isEmpty() && level.noCollision(mob, box(mob, feet));
    }
}
