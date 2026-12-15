package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Per-opponent observations. No player reference or hidden position enters the planner. */
final class SightHistory {
    Vec3 lastSeen;
    Vec3 lastCenter;
    Vec3 motion = Vec3.ZERO;
    Vec3 cover;
    int unseen;
    int exposed;
    int partialTicks;
    private Vec3 edge;
    private int clearTicks;
    private Vec3 delta = Vec3.ZERO;

    void observe(ServerLevel level, Ranger mob, LivingEntity target, Vec3 center) {
        Vec3 eye = target.getEyePosition();
        delta = lastSeen == null || unseen > 0 ? Vec3.ZERO : eye.subtract(lastSeen);
        if (mob.profile().prime()) {
            // LivingEntity stores velocity *after* ground friction and gravity.
            // Measure actual travel across consecutive sightings instead. In
            // particular, a stationary archer isn't falling at 0.078 blocks/tick.
            Vec3 horizontal = delta.horizontal();
            if (exposed == 0 || horizontal.lengthSqr() > 0.6) motion = Vec3.ZERO;
            else motion = motion.horizontal().lerp(horizontal, 0.55);
            if (!target.onGround() && exposed > 0 && Math.abs(delta.y) < 0.8) {
                // A jump reverses in flight. Predict a bounded displacement
                // rather than extending takeoff speed all the way to impact.
                double flight = Math.clamp(eye.distanceTo(mob.getEyePosition()) / 3, 1, 25);
                double ticks = Math.min(flight, 6);
                double rise = delta.y * ticks - 0.04 * ticks * (ticks + 1);
                motion = motion.add(0, Math.clamp(rise, -1.1, 1.1) / flight, 0);
            }
        } else if (!(target instanceof Player)) {
            // Mobs are server-simulated; use the exact velocity, including jump motion.
            Vec3 velocity = target.getDeltaMovement();
            motion = unseen > 0 || velocity.lengthSqr() > 1 ? Vec3.ZERO
                    : mob.profile().preciseMotion() ? velocity : motion.lerp(velocity, 0.6);
        } else {
            // Server player movement comes from packets, not just getDeltaMovement().
            Vec3 tracked = mob.profile().verticalLead() ? delta : delta.horizontal();
            motion = unseen > 0 || delta.lengthSqr() > 1 ? Vec3.ZERO
                    : mob.profile().preciseMotion() ? tracked : motion.lerp(tracked, 0.45);
        }
        lastSeen = eye;
        lastCenter = center;
        unseen = 0;
        exposed++;
        clearTicks++;
        if (edge != null && (eye.distanceToSqr(edge) > 12 || clearTicks > 30)) {
            cover = null;
            edge = null;
        }
        if (exposed % 5 == 1) {
            if (PositionQuery.clearSight(level, mob, mob.getEyePosition(), center)) {
                partialTicks = 0;
            } else {
                edge = eye;
                cover = center;
                clearTicks = 0;
                partialTicks += 5;
            }
        }
    }

    void loseSight(ServerLevel level, Ranger mob) {
        exposed = 0;
        partialTicks = 0;
        if (++unseen != 1 || lastSeen == null) return;
        edge = lastSeen;
        clearTicks = 0;
        // Infer which part of the last visible area is occluded. Check motion first,
        // then nearby points in the view plane. These are hypotheses, not sightings.
        Vec3 front = edge.subtract(mob.position()).horizontal().normalize();
        Vec3 side = new Vec3(-front.z, 0, front.x);
        cover = edge;
        for (Vec3 offset : new Vec3[]{delta.normalize(), side, side.reverse(), new Vec3(0, -0.8, 0)}) {
            Vec3 probe = edge.add(offset);
            if (!PositionQuery.clearSight(level, mob, mob.getEyePosition(), probe)) {
                cover = probe;
                break;
            }
        }
    }
}
