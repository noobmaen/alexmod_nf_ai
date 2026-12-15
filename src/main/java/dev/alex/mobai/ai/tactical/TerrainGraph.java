package dev.alex.mobai.ai.tactical;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;

/** Lazy 3-D graph shared by the searches in one decision. Never retain chunks,
 * entity-specific path maluses or mutable nodes across world ticks. */
final class TerrainGraph implements AutoCloseable {
    private final ServerLevel level;
    private final PathfinderMob mob;
    private final BlockPos origin;
    private final int radius;
    private final WalkNodeEvaluator walk = new WalkNodeEvaluator();
    private final Map<Node, Node[]> edges = new IdentityHashMap<>();
    private final Node[] buffer = new Node[8];
    final PathNavigationRegion region;
    final Node start;

    TerrainGraph(ServerLevel level, PathfinderMob mob, int radius) {
        this.level = level;
        this.mob = mob;
        this.origin = mob.blockPosition();
        this.radius = radius;
        // PathNavigationRegion uses getChunkNow. Include a halo for collision checks.
        int r = radius + 3;
        region = new PathNavigationRegion(level, origin.offset(-r, -r, -r), origin.offset(r, r, r));
        var vanilla = mob.getNavigation().getNodeEvaluator();
        walk.setCanPassDoors(vanilla.canPassDoors());
        walk.setCanOpenDoors(vanilla.canOpenDoors());
        walk.setCanFloat(vanilla.canFloat());
        walk.setCanWalkOverFences(vanilla.canWalkOverFences());
        walk.prepare(region, mob);
        start = walk.getStart();
    }

    Node[] neighbors(Node node) {
        Node[] cached = edges.get(node);
        if (cached != null) return cached;
        int count = walk.getNeighbors(buffer, node);
        int kept = 0;
        for (int i = 0; i < count; i++) {
            Node next = buffer[i];
            BlockPos pos = next.asBlockPos();
            if (node.y - next.y > 3 || next.costMalus < 0 || origin.distSqr(pos) > radius * radius
                    || !level.isLoaded(pos) || !level.getWorldBorder().isWithinBounds(pos)) continue;
            if (!mob.isWithinHome(pos) && (mob.isWithinHome()
                    || mob.getHomePosition().distSqr(pos) >= mob.getHomePosition().distSqr(node.asBlockPos()))) continue;
            buffer[kept++] = next;
        }
        Node[] result = Arrays.copyOf(buffer, kept);
        edges.put(node, result);
        return result;
    }

    @Override public void close() {
        walk.done();
    }
}
