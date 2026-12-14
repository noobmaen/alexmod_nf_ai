package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Predict the vanilla arrow entity's discrete movement in loaded Minecraft blocks. */
final class RangerBow {
    private static final float SPEED = 3.0F;
    private static final double DRAG = 0.99F;

    /**
     * Pick the first visible point on the target, trying the torso and head
     * first and then lower body/feet samples. This lets the ranger shoot
     * under a low canopy when the upper body is occluded.
     */
    static Vec3[] aimPoints(LivingEntity target) {
        var box = target.getBoundingBox();
        double cx = (box.minX + box.maxX) * 0.5;
        double cz = (box.minZ + box.maxZ) * 0.5;
        double height = box.maxY - box.minY;
        Vec3[] points = new Vec3[6];
        points[0] = box.getCenter();
        points[1] = target.getEyePosition();
        double[] fractions = {0.30, 0.18, 0.10, 0.04};
        for (int i = 0; i < fractions.length; i++) {
            points[i + 2] = new Vec3(cx, box.minY + height * fractions[i], cz);
        }
        return points;
    }

    static Vec3 aimPoint(ServerLevel level, net.minecraft.world.entity.PathfinderMob mob,
                         Vec3 start, LivingEntity target) {
        if (target.level() != level) return null;
        for (Vec3 point : aimPoints(target)) {
            if (PositionQuery.clearSight(level, mob, start, point)) return point;
        }
        return null;
    }

    static boolean release(ServerLevel level, Ranger mob, LivingEntity target, Vec3 motion, Vec3 lockedAim) {
        ItemStack bow = mob.getMainHandItem();
        ItemStack ammo = mob.getProjectile(bow);
        if (ammo.isEmpty()) return false;
        var arrow = ProjectileUtil.getMobArrow(mob, ammo, 1, bow);
        Vec3 start = arrow.position();
        // A clear eye-to-body ray is not enough: the projectile's finite
        // gravity arc can still clip a low canopy. Try visible body points
        // from torso down to feet until an actual trajectory clears.
        for (Vec3 visible : aimPoints(target)) {
            if (!PositionQuery.clearSight(level, mob, start, visible)) continue;
            Vec3 point = visible;
            Vec3 aim = motion;
            if (lockedAim != null) {
                point = start.add(lockedAim.scale(point.distanceTo(start)));
                aim = Vec3.ZERO;
            }
            Vec3 direction = solve(level, mob, start, point, aim, arrow.getGravity());
            if (direction == null) continue;
            Projectile.spawnProjectileUsingShoot(arrow, level, ammo, direction.x, direction.y, direction.z, SPEED, 0.18F);
            mob.arrowsFired++;
            mob.playSound(SoundEvents.SKELETON_SHOOT, 1, 1);
            return true;
        }
        return false;
    }

    /** Preview from a hypothetical standing point. Release always checks again
     * with the actual entity, current sight, motion and projectile gravity. */
    static boolean preview(ServerLevel level, Ranger mob, Vec3 eye, SightHistory sight) {
        Vec3 start = eye.subtract(0, 0.1, 0);
        Vec3 point = PositionQuery.clearSight(level, mob, start, sight.lastCenter) ? sight.lastCenter : sight.lastSeen;
        return solve(level, mob, start, point, Vec3.ZERO, 0.05) != null;
    }

    private static Vec3 solve(ServerLevel level, Ranger mob, Vec3 start, Vec3 point, Vec3 motion, double gravity) {
        Vec3 offset = point.subtract(start);
        // Sum the vanilla per-tick displacement, interpolating the final partial tick.
        double travel = 0, fall = 0, speed = SPEED, down = 0;
        double remaining = offset.length();
        for (int tick = 1; tick <= 40; tick++) {
            Vec3 goal = offset.add(motion.scale(tick)).add(0, fall + down, 0);
            double gap = goal.length() - travel - speed;
            if (gap <= 0) {
                double fraction = remaining / (remaining - gap);
                Vec3 direction = offset.add(motion.scale(tick - 1 + fraction)).add(0, fall + down * fraction, 0);
                Vec3 step = direction.normalize().scale(SPEED);
                Vec3 pos = start;
                for (int i = 1; i <= tick; i++) {
                    Vec3 end = pos.add(i == tick ? step.scale(fraction) : step);
                    if (level.clip(new ClipContext(pos, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob))
                            .getType() != HitResult.Type.MISS) return null;
                    pos = end;
                    step = step.scale(DRAG).add(0, -gravity, 0);
                }
                return direction;
            }
            remaining = gap;
            travel += speed;
            fall += down;
            speed *= DRAG;
            down = down * DRAG + gravity;
        }
        return null;
    }
}
