package dev.alex.mobai.ai;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.phys.Vec3;

/** One tick of precise steering. Does not change position, velocity or speed limits. */
public abstract class EdgeMoveControl<T extends PathfinderMob> extends MoveControl<T> {
    private Vec3 edge;
    private boolean forced;

    protected EdgeMoveControl(T mob) {
        super(mob);
    }

    public void edgeStep(Vec3 destination) {
        mob.getNavigation().stop();
        edge = destination;
        forced = false;
    }

    /** A step that remains valid while the mob has only a last-known target. */
    public void forcedStep(Vec3 destination) {
        mob.getNavigation().stop();
        edge = destination;
        forced = true;
    }

    protected boolean tickEdge(float limit) {
        if (edge == null) return false;
        Vec3 point = edge;
        edge = null;
        boolean force = forced;
        forced = false;
        if (mob.getTarget() == null && !mob.isUsingItem() && !force) return false;
        if (mob.isSprinting()) {
            setWantedPosition(point.x, point.y, point.z, 1);
            return false;
        }
        setWait();
        float speed = (float) mob.getAttributeValue(Attributes.MOVEMENT_SPEED);
        mob.setSpeed(speed);
        Vec3 look = mob.getLookControl().getWantedPosition();
        Vec3 front = (look == null ? mob.getLookAngle() : look.subtract(mob.position())).horizontal().normalize();
        mob.setYRot(yaw(front));
        mob.setYBodyRot(mob.getYRot());
        // Brake against residual motion rather than running past a sub-block stop.
        Vec3 input = point.subtract(mob.position()).scale(0.55).subtract(mob.getDeltaMovement()).horizontal()
                .scale(1 / Math.max(speed, 0.001));
        if (input.lengthSqr() > limit * limit) input = input.normalize().scale(limit);
        mob.setZza((float) input.dot(front));
        mob.setXxa((float) (input.x * front.z - input.z * front.x));
        return true;
    }

    protected static float yaw(Vec3 direction) {
        return (float) Math.toDegrees(Mth.atan2(-direction.x, direction.z));
    }
}
