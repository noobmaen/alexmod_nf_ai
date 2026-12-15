package dev.alex.mobai.ai.tactical;

import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.phys.Vec3;

/** Shared observation geometry for real sightings and simulated path nodes. */
public final class BodySight {
    static final double[] LOWER = {0.30, 0.18, 0.10, 0.04};

    public static Vec3[] points(LivingEntity target) {
        var box = target.getBoundingBox();
        Vec3 center = box.getCenter();
        Vec3[] points = new Vec3[2 + LOWER.length];
        points[0] = center;
        points[1] = target.getEyePosition();
        for (int i = 0; i < LOWER.length; i++) {
            points[i + 2] = new Vec3(center.x, box.minY + box.getYsize() * LOWER[i], center.z);
        }
        return points;
    }

    public static Vec3 visible(ServerLevel level, PathfinderMob mob, Vec3 start, LivingEntity target) {
        if (target.level() != level) return null;
        for (Vec3 point : points(target)) {
            if (PositionQuery.clearSight(level, mob, start, point)) return point;
        }
        return null;
    }
}
