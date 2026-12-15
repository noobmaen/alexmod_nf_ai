package dev.alex.mobai.melee;

import dev.alex.mobai.ai.EdgeMoveControl;
import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** Sprint-jumping movement without the ranger's bow slowdown. */
final class MeleeMoveControl extends EdgeMoveControl<Melee> {
    private int nextJump;
    private Vec3 takeoff;
    private int nextJink;
    private int jinkUntil;
    private float jinkAngle;

    MeleeMoveControl(Melee mob) {
        super(mob);
    }

    @Override
    public void tick() {
        mob.setXxa(0);
        if (mob.onGround() || !mob.isSprinting()) takeoff = null;
        if (tickEdge(1)) return;
        boolean moving = hasWanted();
        Vec3 direction = takeoff != null ? takeoff : new Vec3(wantedX - mob.getX(), 0, wantedZ - mob.getZ()).normalize();
        // A pro closer does not run in a straight line while an archer is
        // looking at it. Periodic lateral cuts spoil the lead without giving
        // up forward progress.
        Vec3 travel = direction;
        double goalDistance = mob.getTarget() == null ? Double.MAX_VALUE
                : mob.distanceToSqr(mob.getTarget());
        if (mob.targetVisible && mob.isSprinting() && goalDistance > 6 * 6
                && (mob.profile().plans() || mob.armored)) {
            boolean pro = mob.profile().plans();
            if (mob.tickCount >= nextJink) {
                nextJink = mob.tickCount + (pro ? 4 : 8) + mob.getRandom().nextInt(pro ? 6 : 10);
                jinkAngle = (mob.getRandom().nextBoolean() ? 1 : -1)
                        * ((pro ? 0.30F : 0.18F) + mob.getRandom().nextFloat() * (pro ? 0.38F : 0.24F));
                jinkUntil = mob.tickCount + (pro ? 3 : 5) + mob.getRandom().nextInt(pro ? 4 : 5);
                mob.meleeJinks++;
            }
            if (mob.tickCount < jinkUntil) direction = direction.yRot(jinkAngle);
        }
        if (moving) mob.setYRot(yaw(direction));
        super.tick();
        if (!moving && operation != Operation.JUMPING) return;

        mob.setZza(mob.armored ? 0.98F : 1.0F);
        if (mob.isSprinting()) {
            mob.setYRot(yaw(direction));
            if (moving && mob.onGround() && mob.tickCount >= nextJump
                    && canJump((ServerLevel) mob.level(), travel)) {
                mob.getJumpControl().jump();
                takeoff = travel;
                nextJump = mob.tickCount + 12;
            }
        } else {
            mob.setYRot(yaw(direction));
        }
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
