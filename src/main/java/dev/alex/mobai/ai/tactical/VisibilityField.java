package dev.alex.mobai.ai.tactical;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Visibility from one estimated viewpoint. A visible foot at a deck lip
 * matters even when the observer's eyes cannot be seen in return. */
final class VisibilityField {
    private final Map<Node, Double> values = new IdentityHashMap<>();
    private final BlockGetter terrain;
    private final PathfinderMob mob;
    private final Vec3 eye;
    private final Vec3 attention;

    VisibilityField(BlockGetter terrain, PathfinderMob mob, Vec3 eye, Vec3 attention) {
        this.terrain = terrain;
        this.mob = mob;
        this.eye = eye;
        this.attention = attention;
    }

    double risk(Node node) {
        return values.computeIfAbsent(node, n -> risk(Vec3.atBottomCenterOf(n.asBlockPos())));
    }

    double risk(Vec3 feet) {
        // A recently watched exit is a worse reveal, not a hard vision cone.
        // Especially important against mobs, which can turn instantly.
        double alignment = attention.dot(feet.subtract(eye).horizontal().normalize());
        double watched = 1 + Math.max(0, alignment - 0.55) * 1.4;
        boolean head = clear(feet.add(0, mob.getEyeHeight(), 0));
        boolean body = clear(feet.add(0, mob.getBbHeight() * 0.5, 0));
        if (body) return watched * (head ? 1 : 1.35);
        if (head) return watched * 0.55;
        for (double fraction : BodySight.LOWER) {
            if (clear(feet.add(0, mob.getBbHeight() * fraction, 0))) return watched * 1.15;
        }
        return 0;
    }

    private boolean clear(Vec3 point) {
        SearchMeter.rays++;
        return terrain.clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, mob)).getType() == HitResult.Type.MISS;
    }
}
