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

    /** Estimate exposed area at a standing point. Use the projected width of
     * the square hitbox, so a diagonal view can still catch a shoulder.
     * This is a risk estimate, not proof of concealment like CoverMemory.hides. */
    public static double exposure(ServerLevel level, PathfinderMob mob, Vec3 observer, Vec3 feet) {
        Vec3 front = feet.subtract(observer).horizontal().normalize();
        // The extreme points of a square as seen diagonally are opposite
        // corners. Projecting the diagonal onto a perpendicular line can
        // put the sample *outside* the hitbox at oblique angles.
        Vec3 side = new Vec3(-Math.signum(front.z), 0, Math.signum(front.x)).scale(mob.getBbWidth() * 0.48);
        double height = mob.getBbHeight();
        int exposed = 0;
        for (int i = -1; i <= 1; i++) {
            Vec3 column = feet.add(side.scale(i));
            int weight = i == 0 ? 2 : 1;
            if (PositionQuery.clearSight(level, mob, observer, column.add(0, 0.12, 0))) exposed += weight;
            if (PositionQuery.clearSight(level, mob, observer, column.add(0, height * 0.5, 0))) exposed += weight * 2;
            if (PositionQuery.clearSight(level, mob, observer, column.add(0, mob.getEyeHeight(), 0))) exposed += weight;
        }
        return exposed / 16.0;
    }
}
