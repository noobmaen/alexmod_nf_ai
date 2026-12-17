package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.tactical.OpponentBelief;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Per-opponent observations. No player reference or hidden position enters the planner. */
final class SightHistory {
    static final int RUSH_MEMORY = 12;
    final OpponentBelief belief = new OpponentBelief();
    record Sighting(boolean bow, boolean using, int draw, boolean blocking, boolean eating,
                    boolean sprinting, float armor, int immunity, boolean inReach) {}
    Sighting last;

    boolean prepared() {
        return last != null && last.draw > 0 && unseen <= 32 && last.draw + unseen >= 18;
    }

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

    void observe(Ranger mob, LivingEntity target, Vec3 visiblePoint) {
        belief.observe(target, mob.tickCount);
        last = new Sighting(target.isHolding(Items.BOW), target.isUsingItem(),
                target.getUseItem().is(Items.BOW) ? target.getTicksUsingItem() : 0,
                target.isBlocking(), target.getUseItem().has(DataComponents.FOOD), target.isSprinting(),
                (float) target.getAttributeValue(Attributes.ARMOR), target.damageCooldownTime,
                mob.isWithinMeleeAttackRange(target));
        Vec3 eye = belief.eye();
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
            motion = unseen > 0 || velocity.lengthSqr() > 1 ? Vec3.ZERO : motion.lerp(velocity, 0.6);
        } else {
            // Server player movement comes from packets, not just getDeltaMovement().
            motion = unseen > 0 || delta.lengthSqr() > 1 ? Vec3.ZERO : motion.lerp(delta.horizontal(), 0.45);
        }
        lastSeen = eye;
        lastCenter = target.getBoundingBox().getCenter();
        unseen = 0;
        exposed++;
        clearTicks++;
        if (edge != null && (eye.distanceToSqr(edge) > 12 || clearTicks > 30)) {
            cover = null;
            edge = null;
        }
        // BodySight tests the center first. A lower sample is a real sighting
        // but must not be mistaken for an unobstructed view of the torso.
        if (visiblePoint.equals(lastCenter)) {
            partialTicks = 0;
        } else {
            edge = eye;
            cover = lastCenter;
            clearTicks = 0;
            partialTicks++;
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
