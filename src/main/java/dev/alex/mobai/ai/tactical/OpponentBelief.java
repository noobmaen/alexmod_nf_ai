package dev.alex.mobai.ai.tactical;

import dev.alex.mobai.ai.PositionQuery;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.phys.Vec3;

/** Per encounter. Only observe() receives a visible entity. A hint has no
 * facing, motion, or implied knowledge of the opponent's subsequent movement. */
public final class OpponentBelief {
    private Vec3 feet;
    private Vec3 eye;
    private Vec3 motion = Vec3.ZERO;
    private Vec3 facing = Vec3.ZERO;
    private int stamp;
    private boolean sighted;
    private final Set<BlockPos> cleared = new HashSet<>();

    public void hint(BlockPos pos, int now) {
        feet = Vec3.atBottomCenterOf(pos);
        eye = feet.add(0, 1.62, 0);
        stamp = now;
    }

    public void observe(LivingEntity target, int now) {
        Vec3 delta = sighted && stamp + 1 == now ? target.position().subtract(feet).horizontal() : Vec3.ZERO;
        motion = delta.lengthSqr() > 0.6 || stamp + 1 != now ? Vec3.ZERO : motion.lerp(delta, 0.35);
        feet = target.position();
        eye = target.getEyePosition();
        facing = target.getLookAngle().horizontal().normalize();
        stamp = now;
        sighted = true;
        cleared.clear();
    }

    public Vec3 feet() { return feet; }
    public Vec3 eye() { return eye; }
    public Vec3 motion() { return motion; }
    public Vec3 facing() { return facing; }
    public int age(int now) { return now - stamp; }
    public boolean sighted() { return sighted; }

    /** Spread through actual exits, not through walls. Project short-term motion
     * onto that graph. After losing sight, prune positions we have inspected.
     * This small flood is performed only on replans near the last sighting. */
    public BlockPos estimate(ServerLevel level, PathfinderMob mob, int now, boolean predict) {
        BlockPos origin = BlockPos.containing(feet);
        int age = age(now);
        double gap = mob.position().distanceTo(feet);
        if (gap > 32 || !level.isLoaded(origin) || age == 0 && (!predict || motion.lengthSqr() < 0.008)
                || !sighted && gap > 6) return origin;
        Vec3 projected = feet.add(motion.scale(predict ? Math.min(20, age + gap * 1.2) : 0));
        if (age > 0 && gap > 10 && motion.lengthSqr() < 0.008) return origin;
        int range = (int) Math.clamp(3 + age / 6 + projected.distanceTo(feet), 4, 14);
        try (TerrainGraph terrain = new TerrainGraph(level, mob, (int) gap + range + 4)) {
            var queue = new ArrayDeque<Node>();
            var visited = new HashSet<BlockPos>();
            queue.add(new Node(origin.getX(), origin.getY(), origin.getZ()));
            visited.add(origin);
            BlockPos best = origin;
            double high = Double.NEGATIVE_INFINITY;
            int budget = age == 0 ? 48 : 128;
            while (!queue.isEmpty() && budget-- > 0) {
                Node node = queue.removeFirst();
                BlockPos pos = node.asBlockPos();
                for (Node next : terrain.neighbors(node)) {
                    if (next.asBlockPos().distSqr(origin) <= range * range && visited.add(next.asBlockPos())) {
                        queue.addLast(next);
                    }
                }
                if (cleared.contains(pos)) continue;
                Vec3 point = Vec3.atBottomCenterOf(pos);
                double score = -point.distanceTo(projected) - 0.12 * point.distanceTo(mob.position());
                if (score <= high) continue;
                if (age > 0 && (point.distanceToSqr(mob.position()) < 2
                        || PositionQuery.clearSight(level, mob, mob.getEyePosition(), point.add(0, 1.5, 0)))) {
                    cleared.add(pos);
                    continue;
                }
                high = score;
                best = pos;
            }
            return best;
        }
    }
}
