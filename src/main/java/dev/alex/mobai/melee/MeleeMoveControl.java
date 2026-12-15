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
    private float jinkTarget;

    MeleeMoveControl(Melee mob) {
        super(mob);
    }

    @Override
    public void tick() {
        mob.setXxa(0);
        if (mob.onGround() || !mob.isSprinting()) takeoff = null;
        if (tickEdge(1)) return;
        boolean moving = hasWanted();
        Vec3 direction = takeoff;
        if (direction == null && moving) {
            Vec3 wanted = new Vec3(wantedX - mob.getX(), 0, wantedZ - mob.getZ());
            if (wanted.lengthSqr() > 1.0E-8) direction = wanted.normalize();
        }
        Vec3 travel = direction;
        if (direction != null && takeoff == null && mob.onGround() && mob.isSprinting()) {
            direction = applyJink(direction);
        } else if (jinkAngle != 0.0F) {
            jinkTarget = 0.0F;
            jinkAngle = approach(jinkAngle, 0.0F, 0.12F);
        }
        if (moving && direction != null) mob.setYRot(yaw(direction));
        super.tick();
        if (!moving && operation != Operation.JUMPING) return;
        if (direction == null) return;

        mob.setZza(mob.armored ? 0.98F : 1.0F);
        if (mob.isSprinting()) {
            mob.setYRot(yaw(direction));
            if (moving && mob.onGround() && mob.tickCount >= nextJump
                    && travel != null && canJump((ServerLevel) mob.level(), travel)) {
                mob.getJumpControl().jump();
                takeoff = travel;
                nextJump = mob.tickCount + 12;
            }
        }
    }

    /**
     * A pro closer does not run in a straight line while an archer is looking
     * at it. The cut is eased in and out so path corrections do not read as
     * sudden turns on the spot. Close to the target the jink fades out.
     */
    private Vec3 applyJink(Vec3 direction) {
        boolean jink = !mob.coveredRoute && mob.targetVisible && mob.getTarget() != null
                && mob.distanceToSqr(mob.getTarget()) > 8 * 8
                && (mob.profile().plans() || mob.armored);
        if (jink) {
            boolean pro = mob.profile().plans();
            if (mob.tickCount >= nextJink) {
                nextJink = mob.tickCount + (pro ? 6 : 8) + mob.getRandom().nextInt(pro ? 6 : 10);
                jinkTarget = (mob.getRandom().nextBoolean() ? 1 : -1)
                        * ((pro ? 0.24F : 0.16F) + mob.getRandom().nextFloat() * (pro ? 0.26F : 0.18F));
                jinkUntil = mob.tickCount + (pro ? 4 : 5) + mob.getRandom().nextInt(pro ? 4 : 5);
                mob.meleeJinks++;
            }
            if (mob.tickCount >= jinkUntil) jinkTarget = 0.0F;
        } else {
            jinkTarget = 0.0F;
        }
        jinkAngle = approach(jinkAngle, jinkTarget, 0.09F);
        if (Math.abs(jinkAngle) < 0.005F) jinkAngle = 0.0F;
        return jinkAngle == 0.0F ? direction : direction.yRot(jinkAngle);
    }

    private boolean canJump(ServerLevel level, Vec3 direction) {
        if (mob.coveredRoute) return false;
        if (mob.getDeltaMovement().dot(direction) < 0.1) return false;
        var path = mob.getNavigation().getPath();
        boolean pathed = path != null && !path.isDone() && path.getTarget() != null;
        Vec3 remaining = pathed
                ? Vec3.atBottomCenterOf(path.getTarget()).subtract(mob.position())
                : new Vec3(wantedX - mob.getX(), 0, wantedZ - mob.getZ());
        remaining = new Vec3(remaining.x, 0, remaining.z);
        double distance = remaining.length();
        double minimum = pathed ? 5.0 : 2.5;
        if (distance < minimum || remaining.normalize().dot(direction) < 0.92) return false;
        double look = pathed ? 6.0 : Math.min(4.0, distance);
        for (int i = 1; i <= look; i++) {
            Vec3 point = mob.position().add(direction.scale(i));
            if (!PositionQuery.canStand(level, mob, BlockPos.containing(point))
                    || !level.noCollision(mob, mob.getBoundingBox().move(direction.scale(i)).expandTowards(0, 1.3, 0))) {
                return false;
            }
        }
        return true;
    }

    private static float approach(float from, float to, float step) {
        if (from < to) return Math.min(to, from + step);
        return Math.max(to, from - step);
    }
}
