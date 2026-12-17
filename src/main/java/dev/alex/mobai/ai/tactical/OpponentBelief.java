package dev.alex.mobai.ai.tactical;

import dev.alex.mobai.ai.PositionQuery;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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

    public record Forecast(Vec3 eye, double probability) {}
    private record Visit(Node node, int steps) {}

    /** A bounded flood from the observation, with one representative per
     * direction of travel. Conditioning on empty cells is only valid while
     * searching; a visible opponent's future locations aren't empty evidence. */
    public List<Forecast> forecast(ServerLevel level, PathfinderMob mob, int now, double reversal) {
        if (!sighted || age(now) > 100) return List.of();
        int age = age(now);
        BlockPos origin = BlockPos.containing(feet);
        double gap = mob.position().distanceTo(feet);
        if (gap > 32 || !level.isLoaded(origin)) return List.of();
        Vec3 forward = motion.lengthSqr() > 0.0025 ? motion.normalize()
                : feet.subtract(mob.position()).horizontal().normalize();
        Vec3 side = new Vec3(-forward.z, 0, forward.x);
        Vec3 expected = feet.add(motion.scale(Math.min(16, age + 8)));
        int limit = Math.clamp(2 + age / 4, 3, 8);
        Vec3[] points = new Vec3[5];
        double[] scores = new double[5];
        try (TerrainGraph graph = new TerrainGraph(level, mob, (int) gap + limit + 4)) {
            var queue = new ArrayDeque<Visit>();
            var visited = new HashSet<BlockPos>();
            queue.add(new Visit(new Node(origin.getX(), origin.getY(), origin.getZ()), 0));
            visited.add(origin);
            int budget = 72;
            while (!queue.isEmpty() && budget-- > 0) {
                var visit = queue.removeFirst();
                BlockPos pos = visit.node.asBlockPos();
                if (visit.steps < limit) {
                    for (Node next : graph.neighbors(visit.node)) {
                        if (visited.add(next.asBlockPos())) queue.addLast(new Visit(next, visit.steps + 1));
                    }
                }
                Vec3 candidate = Vec3.atBottomCenterOf(pos);
                Vec3 view = candidate.add(0, eye.y - feet.y, 0);
                if (age > 0 && (cleared.contains(pos) || PositionQuery.clearSight(level, mob, mob.getEyePosition(), view))) {
                    cleared.add(pos);
                    continue;
                }
                Vec3 offset = candidate.subtract(feet);
                double along = offset.dot(forward), across = offset.dot(side);
                int sector = visit.steps == 0 ? 0 : Math.abs(along) >= Math.abs(across)
                        ? (along > 0 ? 1 : 2) : (across > 0 ? 3 : 4);
                double prior = switch (sector) {
                    case 0 -> motion.lengthSqr() < 0.0025 ? 4 : 0.7;
                    case 1 -> 2 * (1 - reversal);
                    case 2 -> 2 * reversal;
                    default -> 0.8;
                };
                double distance = candidate.distanceTo(expected);
                double score = prior / (1 + distance * distance * 0.35 + visit.steps * 0.08);
                if (score > scores[sector]) {
                    points[sector] = view;
                    scores[sector] = score;
                }
            }
        }
        double sum = 0;
        for (double score : scores) sum += score;
        var result = new ArrayList<Forecast>(5);
        for (int i = 0; i < points.length; i++) {
            if (points[i] != null) result.add(new Forecast(points[i], scores[i] / sum));
        }
        return List.copyOf(result);
    }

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
