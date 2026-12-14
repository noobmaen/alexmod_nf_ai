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

    static boolean release(ServerLevel level, Ranger mob, LivingEntity target, Vec3 motion) {
        ItemStack bow = mob.getMainHandItem();
        ItemStack ammo = mob.getProjectile(bow);
        if (ammo.isEmpty()) return false;
        var arrow = ProjectileUtil.getMobArrow(mob, ammo, 1, bow);
        Vec3 start = arrow.position();
        Vec3 point = target.getBoundingBox().getCenter();
        if (!PositionQuery.clearSight(level, mob, start, point)) point = target.getEyePosition();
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
                            .getType() != HitResult.Type.MISS) return false;
                    pos = end;
                    step = step.scale(DRAG).add(0, -arrow.getGravity(), 0);
                }
                Projectile.spawnProjectileUsingShoot(arrow, level, ammo, direction.x, direction.y, direction.z, SPEED, 0.18F);
                mob.arrowsFired++;
                mob.playSound(SoundEvents.SKELETON_SHOOT, 1, 1);
                return true;
            }
            remaining = gap;
            travel += speed;
            fall += down;
            speed *= DRAG;
            down = down * DRAG + arrow.getGravity();
        }
        return false;
    }
}
