package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.item.component.UseEffects;
import net.minecraft.world.phys.Vec3;

final class RangerMoveControl extends MoveControl<Ranger> {
    private int nextJump;
    private Vec3 takeoff;

    RangerMoveControl(Ranger mob) {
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
        if (mob.getTarget() == null && !mob.isSprinting()) return;

        // MoveControl normally uses the attribute as both acceleration and input.
        // Players instead have normalized input, reduced by the held item's use effects.
        if (!moving && operation != Operation.JUMPING) return;
        float input = 0.98F;
        if (mob.isUsingItem()) {
            input *= mob.getUseItem().getOrDefault(DataComponents.USE_EFFECTS, UseEffects.DEFAULT).speedMultiplier();
        }
        mob.setZza(input);
        if (mob.isSprinting()) {
            // Running away means actually turning away, never sprint-strafing backwards.
            mob.setYRot(yaw(direction));
            mob.getLookControl().setLookAt(mob.getEyePosition().add(direction.scale(4)));
            if (moving && mob.onGround() && mob.tickCount >= nextJump && canJump((ServerLevel) mob.level(), direction)) {
                mob.getJumpControl().jump();
                takeoff = direction;
                nextJump = mob.tickCount + 12;
            }
            return;
        }
        Vec3 look = mob.getLookControl().getWantedPosition();
        if (look == null || operation == Operation.JUMPING) return;
        Vec3 front = look.subtract(mob.position()).horizontal().normalize();
        mob.setYRot(yaw(front));
        mob.setYBodyRot(mob.getYRot());
        mob.setZza((float) direction.dot(front) * input);
        mob.setXxa((float) (direction.x * front.z - direction.z * front.x) * input);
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
