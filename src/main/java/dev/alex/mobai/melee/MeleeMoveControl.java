package dev.alex.mobai.melee;

import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.phys.Vec3;

/** Sprint-jumping movement without the ranger's bow slowdown. */
final class MeleeMoveControl extends MoveControl<Melee> {
    private int nextJump;
    private Vec3 takeoff;

    MeleeMoveControl(Melee mob) {
        super(mob);
    }

    @Override
    public void tick() {
        mob.setXxa(0);
        if (mob.onGround() || !mob.isSprinting()) takeoff = null;
        boolean moving = hasWanted();
        Vec3 direction = takeoff != null ? takeoff : new Vec3(wantedX - mob.getX(), 0, wantedZ - mob.getZ()).normalize();
        if (moving) mob.setYRot(yaw(direction));
        super.tick();
        if (mob.getTarget() == null || (!moving && operation != Operation.JUMPING)) return;

        mob.setZza(1.0F);
        if (mob.isSprinting()) {
            mob.setYRot(yaw(direction));
            if (moving && mob.onGround() && mob.tickCount >= nextJump && canJump((ServerLevel) mob.level(), direction)) {
                mob.getJumpControl().jump();
                takeoff = direction;
                nextJump = mob.tickCount + 12;
            }
        } else {
            mob.setYRot(yaw(direction));
        }
    }

    private static float yaw(Vec3 direction) {
        return (float) Math.toDegrees(Mth.atan2(-direction.x, direction.z));
    }

    private boolean canJump(ServerLevel level, Vec3 direction) {
        var path = mob.getNavigation().getPath();
        if (path == null || path.isDone() || mob.getDeltaMovement().dot(direction) < 0.12) return false;
        Vec3 remaining = Vec3.atBottomCenterOf(path.getTarget()).subtract(mob.position());
        if (remaining.dot(direction) < 5 || remaining.normalize().dot(direction) < 0.92) return false;
        for (int i = 1; i <= 6; i++) {
            Vec3 point = mob.position().add(direction.scale(i));
            if (!PositionQuery.canStand(level, mob, BlockPos.containing(point))
                    || !level.noCollision(mob, mob.getBoundingBox().move(direction.scale(i)).expandTowards(0, 1.3, 0))) {
                return false;
            }
        }
        return true;
    }
}
