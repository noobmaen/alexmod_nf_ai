package dev.alex.mobai.ai.tactical;

import dev.alex.mobai.ai.PositionQuery;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** One search permit buys a walk from our feet and, in combat, a second
 * walk from the observation. Both use the same lazy collision graph. */
public final class PostSearch {
    public record Post(BlockPos feet, int bridges, int edges, int cover, int room) {
        public double defence() {
            return 5 * bridges + Math.min(3, edges) + Math.min(2, cover) + 0.5 * room;
        }
    }

    public record Option(Post post, Path path, int travel, int contact, List<BlockPos> approach) {}
    private record Step(Node node, Step from, double ticks, double priority) {}
    private record Candidate(Post post, Step step, double score) {}

    private PostSearch() {}

    /** A drop has to be deep enough to prevent stepping straight back up.
     * An entrance is a supported span with drops on both sides for two
     * consecutive blocks. Don't confuse walls or flat corridors with spans. */
    private static boolean drop(TerrainGraph graph, BlockPos pos) {
        return graph.region.getBlockState(pos.below()).isAir()
                && graph.region.getBlockState(pos.below(2)).isAir()
                && graph.region.getBlockState(pos.below(3)).isAir();
    }

    /** A two-cell span must intersect a checkerboard. Reject open fields,
     * ordinary spawn stairs and solid roofs before paying for a full walk. */
    private static boolean possibleSpan(TerrainGraph graph) {
        BlockPos start = graph.start.asBlockPos();
        var cursor = new BlockPos.MutableBlockPos();
        for (int x = -22; x <= 22; x++) {
            for (int z = -22 + (x & 1); z <= 22; z += 2) {
                for (int dy = -1; dy <= 9; dy++) {
                    cursor.setWithOffset(start, x, dy - 1, z);
                    if (graph.region.getBlockState(cursor).isAir()) continue;
                    cursor.move(Direction.UP);
                    if (!graph.region.getBlockState(cursor).isAir()) continue;
                    if (drop(graph, cursor.east()) && drop(graph, cursor.west())
                            || drop(graph, cursor.north()) && drop(graph, cursor.south())) return true;
                }
            }
        }
        return false;
    }

    private static Post inspect(TerrainGraph graph, BlockPos feet) {
        int bridges = 0, edges = 0, cover = 0, room = 0;
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            int narrow = 0;
            Direction across = dir.getClockWise();
            for (int i = 1; i <= 6; i++) {
                BlockPos p = feet.relative(dir, i);
                if (!graph.region.getBlockState(p).isAir()) {
                    if (i <= 3) cover++;
                    break;
                }
                if (graph.region.getBlockState(p.below()).isAir()) {
                    if (drop(graph, p)) edges++;
                    break;
                }
                if (i == 1) room++;
                if (drop(graph, p.relative(across)) && drop(graph, p.relative(across, -1))) {
                    if (++narrow >= 2) {
                        bridges++;
                        break;
                    }
                } else narrow = 0;
            }
        }
        return new Post(feet, bridges, edges, cover, room);
    }

    private static double duration(Node a, Node b) {
        return 3.5 * Math.hypot(a.x - b.x, a.z - b.z) + (b.y > a.y ? 5 : b.y < a.y ? 1 : 0)
                + Math.max(0, b.costMalus);
    }

    public static List<Option> search(ServerLevel level, PathfinderMob mob, Vec3 observedFeet) {
        SearchMeter.calls++;
        boolean opening = observedFeet == null;
        try (TerrainGraph graph = new TerrainGraph(level, mob, 36)) {
            if (opening && !possibleSpan(graph)) return List.of();
            var candidates = new ArrayList<Candidate>();
            var queue = new PriorityQueue<>(Comparator.comparingDouble(Step::priority));
            var visited = new HashSet<BlockPos>();
            queue.add(new Step(graph.start, null, 0, 0));
            int budget = opening ? 1200 : 220;
            int scoring = 0;
            while (!queue.isEmpty() && budget > 0) {
                Step step = queue.remove();
                Node node = step.node;
                BlockPos pos = node.asBlockPos();
                if (!visited.add(pos)) continue;
                budget--;
                SearchMeter.nodes++;
                Node[] neighbors = graph.neighbors(node);
                if (step.from == null || neighbors.length >= 3 && node.y >= graph.start.y - 1) {
                    Post post = inspect(graph, pos);
                    if (step.from == null || post.room >= 2 && (post.bridges > 0 || post.edges > 0)) {
                        double score = post.defence() + 0.8 * (node.y - graph.start.y) - step.ticks * 0.04;
                        if (!opening) {
                            double gap = Vec3.atBottomCenterOf(pos).distanceTo(observedFeet);
                            score += Math.min(18, gap) * 0.35;
                        }
                        candidates.add(new Candidate(post, step, score));
                        if (post.bridges >= 2 && post.room >= 3) budget = Math.min(budget, 24);
                        if (++scoring >= 96) break;
                    }
                }
                for (Node next : neighbors) {
                    if (node.y - next.y > 2 || visited.contains(next.asBlockPos())) continue;
                    double time = step.ticks + duration(node, next);
                    if (time > (opening ? 176 : 73)) continue;
                    double priority = time;
                    if (opening) priority += 2.6 * Math.sqrt(mob.getHomePosition().distSqr(next.asBlockPos()))
                            - 11 * (next.y - graph.start.y);
                    queue.add(new Step(next, step, time, priority));
                }
            }
            // Keep the current position even when a distant fort scores highly.
            var shortlist = new ArrayList<Candidate>();
            if (!opening) shortlist.add(candidates.getFirst());
            candidates.sort(Comparator.comparingDouble(Candidate::score).reversed());
            for (Candidate c : candidates) {
                if (opening && (c.post.bridges == 0 || c.post.room < 3)) continue;
                if (shortlist.stream().anyMatch(old -> old.post.feet.distSqr(c.post.feet) < 4)) continue;
                if (!PositionQuery.canStand(level, mob, c.post.feet)) continue;
                shortlist.add(c);
                if (shortlist.size() == 8) break;
            }
            if (shortlist.isEmpty() || !opening && shortlist.size() == 1
                    && shortlist.getFirst().post.bridges == 0 && shortlist.getFirst().post.edges == 0) return List.of();
            Step[] approaches = new Step[shortlist.size()];
            if (!opening) approach(level, mob, graph, BlockPos.containing(observedFeet), shortlist, approaches);
            List<Option> result = new ArrayList<>();
            for (int i = 0; i < shortlist.size(); i++) {
                Candidate c = shortlist.get(i);
                var path = new ArrayList<Node>();
                for (Step s = c.step; s != null; s = s.from) path.add(s.node);
                Collections.reverse(path);
                var lane = new ArrayList<BlockPos>();
                for (Step s = approaches[i]; s != null; s = s.from) lane.add(s.node.asBlockPos());
                Collections.reverse(lane);
                // An unfinished flood proves no safety. Fall back to the
                // unobstructed sprint instead of treating it as unreachable.
                double contact = opening ? 0 : approaches[i] != null ? approaches[i].ticks
                        : Math.max(0, (observedFeet.distanceTo(Vec3.atBottomCenterOf(c.post.feet)) - 3.3) * 3.5);
                result.add(new Option(c.post, new Path(path, c.post.feet, true),
                        (int) Math.ceil(c.step.ticks), (int) contact, List.copyOf(lane)));
            }
            return result;
        }
    }

    /** Dijkstra to the first cell within striking distance of each position.
     * Use the eye-to-body distance so a lower stair may already be dangerous. */
    private static void approach(ServerLevel level, PathfinderMob mob, TerrainGraph graph, BlockPos origin,
                                 List<Candidate> goals, Step[] found) {
        var queue = new PriorityQueue<>(Comparator.comparingDouble(Step::ticks));
        var best = new HashMap<BlockPos, Double>();
        queue.add(new Step(new Node(origin.getX(), origin.getY(), origin.getZ()), null, 0, 0));
        best.put(origin, 0.0);
        int remaining = goals.size(), budget = 840;
        while (!queue.isEmpty() && remaining > 0 && budget > 0) {
            Step step = queue.remove();
            Node n = step.node;
            if (step.ticks > best.get(n.asBlockPos())) continue;
            budget--;
            SearchMeter.nodes++;
            for (int i = 0; i < goals.size(); i++) {
                if (found[i] != null) continue;
                BlockPos pos = goals.get(i).post.feet;
                double y = n.y + 1.62 - pos.getY();
                double dy = y - Math.clamp(y, 0, 1.8);
                double dx = Math.max(0, Math.abs(n.x - pos.getX()) - 0.3);
                double dz = Math.max(0, Math.abs(n.z - pos.getZ()) - 0.3);
                if (dx * dx + dy * dy + dz * dz <= 9
                        && PositionQuery.clearSight(level, mob, Vec3.atBottomCenterOf(n.asBlockPos()).add(0, 1.62, 0),
                                Vec3.atBottomCenterOf(pos).add(0, mob.getEyeHeight(), 0))) {
                    found[i] = step;
                    remaining--;
                }
            }
            for (Node next : graph.neighbors(n)) {
                double time = step.ticks + duration(n, next);
                BlockPos pos = next.asBlockPos();
                if (time >= best.getOrDefault(pos, Double.POSITIVE_INFINITY)) continue;
                best.put(pos, time);
                queue.add(new Step(next, step, time, time));
            }
        }
    }
}
