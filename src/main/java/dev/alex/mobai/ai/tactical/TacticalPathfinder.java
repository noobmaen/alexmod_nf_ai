package dev.alex.mobai.ai.tactical;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Bounded weighted A*. The caller owns a SpatialIndex walk permit. The
 * observer is an estimate, never a reference to a hidden opponent. */
public final class TacticalPathfinder {
    public record Policy(double exposure, double proximity, int tolerance, int maxDrop, Vec3 attention) {
        public static final Policy RELOCATE = new Policy(1.75, 0.6, 0, 1, Vec3.ZERO);
    }

    public record Route(Path path, boolean detour, double exposed, double longest, int expanded) {}

    private record Step(Node node, Step parent, double cost, double priority, double streak) {}

    /** Search outwards from the feet, favouring ascending branches. The caller
     * reserves one tactical search. Return the actual walk to the best view. */
    public static Path overlook(ServerLevel level, PathfinderMob mob, ToDoubleFunction<BlockPos> view) {
        SearchMeter.calls++;
        try (TerrainGraph graph = new TerrainGraph(level, mob, 18)) {
            var open = new PriorityQueue<>(Comparator.comparingDouble(Step::priority));
            var visited = new IdentityHashMap<Node, Boolean>();
            open.add(new Step(graph.start, null, 0, 0, 0));
            Step best = null;
            double high = 0;
            int views = 0, budget = 220;
            while (!open.isEmpty() && budget > 0) {
                Step step = open.remove();
                if (visited.put(step.node, true) != null) continue;
                budget--;
                SearchMeter.nodes++;
                int rise = step.node.y - graph.start.y;
                Node[] neighbors = graph.neighbors(step.node);
                if (rise >= 3 && neighbors.length >= 2) {
                    double score = view.applyAsDouble(step.node.asBlockPos()) + Math.min(6, rise) - 0.38 * step.cost;
                    if (score > high) {
                        high = score;
                        best = step;
                    }
                    if (++views == 24) break;
                }
                for (Node next : neighbors) {
                    if (visited.containsKey(next) || next.y < step.node.y - 1 || next.y < graph.start.y - 1) continue;
                    double cost = step.cost + step.node.distanceTo(next) + next.costMalus + (next.y > step.node.y ? 0.5 : 0);
                    if (cost > 24) continue;
                    double priority = cost - 2.7 * (next.y - graph.start.y);
                    open.add(new Step(next, step, cost, priority, 0));
                }
            }
            if (best == null) return null;
            SearchMeter.pathStarts++;
            return new Path(nodes(best), best.node.asBlockPos(), true);
        }
    }

    private record Candidate(Path path, double travel, double exposed, double longest, double first, double lastRun) {
        double score(double weight) {
            return travel + weight * (exposed + 0.4 * longest + 0.25 * first + 0.4 * lastRun);
        }
    }

    private final TerrainGraph graph;
    private final VisibilityField field;
    private final BlockPos goal;
    private final Vec3 observer;
    private final Policy policy;
    private final BlockPos avoid;
    private int expanded;

    private TacticalPathfinder(TerrainGraph graph, PathfinderMob mob, BlockPos goal, Vec3 observer,
                               Policy policy, BlockPos avoid) {
        this.graph = graph;
        this.goal = goal;
        this.observer = observer;
        this.policy = policy;
        this.avoid = avoid;
        field = new VisibilityField(graph.region, mob, observer, policy.attention);
    }

    public static Route find(ServerLevel level, PathfinderMob mob, BlockPos goal, Vec3 observer,
                             Policy policy, BlockPos avoid) {
        SearchMeter.calls++;
        double gap = Math.sqrt(mob.blockPosition().distSqr(goal));
        int radius = Math.clamp((int) Math.ceil(Math.max(gap + 14, mob.position().distanceTo(observer) + 2)), 20, 64);
        // A distant destination is approached in legs. Don't cast rays through
        // missing terrain (or treat a missing chunk as an occluder).
        if (observer.distanceToSqr(mob.position()) > (radius - 1) * (radius - 1)
                || !level.isLoaded(BlockPos.containing(observer))) {
            policy = new Policy(0, policy.proximity, policy.tolerance, policy.maxDrop, policy.attention);
        }
        try (TerrainGraph graph = new TerrainGraph(level, mob, radius)) {
            Route route = new TacticalPathfinder(graph, mob, goal, observer, policy, avoid).choose();
            if (route != null) SearchMeter.pathStarts++;
            return route;
        }
    }

    private Route choose() {
        Step fast = search(0, 640);
        if (fast.parent == null) return null;
        Candidate best = evaluate(fast);
        boolean detour = false;
        if (policy.exposure > 0 && best.travel > 4 && best.exposed > 1.5) {
            Step covered = search(policy.exposure, Math.clamp((int) (best.travel * 14), 96, 720));
            if (covered.parent != null && distance(covered.node) <= Math.max(policy.tolerance, distance(fast.node))) {
                Candidate other = evaluate(covered);
                if (other.travel <= best.travel * 1.65 + 4
                        && other.score(policy.exposure) + 0.5 < best.score(policy.exposure)) {
                    best = other;
                    detour = true;
                }
            }
        }
        return new Route(best.path, detour, best.exposed, best.longest, expanded);
    }

    private double distance(Node n) {
        return Math.sqrt(goal.distSqr(n.asBlockPos()));
    }

    private double travel(Node a, Node b) {
        double cost = a.distanceTo(b) + b.costMalus + (b.y > a.y ? 0.65 : 0);
        if (avoid != null && avoid.equals(b.asBlockPos())) cost += 20;
        if (policy.proximity > 0) {
            double gap = Vec3.atBottomCenterOf(b.asBlockPos()).distanceTo(observer);
            cost += policy.proximity * Math.max(0, 8 - gap);
        }
        return cost;
    }

    private Step search(double weight, int budget) {
        var open = new PriorityQueue<>(Comparator.comparingDouble(Step::priority));
        Map<Node, Step> best = new IdentityHashMap<>();
        Step closest = new Step(graph.start, null, 0, 0, 0);
        open.add(closest);
        best.put(graph.start, closest);
        double nearest = distance(graph.start);
        while (!open.isEmpty() && budget > 0) {
            Step step = open.remove();
            if (best.get(step.node) != step) continue;
            double remaining = distance(step.node);
            if (remaining <= policy.tolerance) return step;
            if (remaining < nearest) {
                nearest = remaining;
                closest = step;
            }
            budget--;
            expanded++;
            SearchMeter.nodes++;
            for (Node next : graph.neighbors(step.node)) {
                if (step.node.y - next.y > policy.maxDrop) continue;
                double cost = step.cost + travel(step.node, next);
                Step old = best.get(next);
                if (old != null && old.cost <= cost) continue;
                double risk = weight == 0 ? 0 : field.risk(next);
                double length = step.node.distanceTo(next);
                double streak = risk == 0 ? 0 : step.streak + length;
                cost += weight * length * risk * (0.8 + Math.min(0.65, streak * 0.09));
                if (old != null && old.cost <= cost) continue;
                double priority = cost + distance(next) * (1.35 + weight * 0.5);
                Step candidate = new Step(next, step, cost, priority, streak);
                best.put(next, candidate);
                open.add(candidate);
            }
        }
        return closest;
    }

    private static ArrayList<Node> nodes(Step end) {
        var nodes = new ArrayList<Node>();
        for (Step s = end; s != null; s = s.parent) nodes.add(s.node);
        Collections.reverse(nodes);
        return nodes;
    }

    /** Rescore complete alternatives including crossings between node centres.
     * Penalize a long uninterrupted reveal and being detected far from the goal. */
    private Candidate evaluate(Step end) {
        var nodes = nodes(end);
        double travel = 0, exposed = 0, streak = 0, longest = 0, first = 0;
        for (int i = 1; i < nodes.size(); i++) {
            Node a = nodes.get(i - 1);
            Node b = nodes.get(i);
            travel += travel(a, b);
            if (policy.exposure == 0) continue;
            Vec3 mid = Vec3.atBottomCenterOf(a.asBlockPos()).lerp(Vec3.atBottomCenterOf(b.asBlockPos()), 0.5);
            double risk = (field.risk(mid) + field.risk(b)) * 0.5;
            if (risk > 0 && exposed == 0) first = distance(b);
            exposed += risk * a.distanceTo(b);
            streak = risk > 0 ? streak + a.distanceTo(b) : 0;
            longest = Math.max(longest, streak);
        }
        Path path = new Path(nodes, goal, distance(end.node) <= policy.tolerance);
        return new Candidate(path, travel, exposed, longest, first, streak);
    }
}
