package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.Vec3;

/** Short-horizon movement choices for an open exchange. A sprint costs the
 * current draw, so try keeping it first, including the faster steps available
 * immediately after release. Never steer through a wall or off a ledge. */
final class SlipPlan {
    private record Crossing(Vec3 side, double offset, double width, double height, double time) {}
    private Vec3 end;
    private int until;
    private int sprintUntil;
    private int nextScan;

    boolean tick(ServerLevel level, Ranger mob, int charge, int cooldown, OpponentModel model) {
        int now = mob.tickCount;
        if (now >= until) {
            if (!mob.onGround() || now < nextScan) return false;
            nextScan = now + (mob.profile().has(RangerProfile.Trait.EARLY_SLIP) ? 1 : 2);
            Crossing threat = incoming(level, mob);
            if (threat == null) return false;
            // Count lateral momentum, not speed towards or away from the shooter.
            double drift = mob.getDeltaMovement().dot(threat.side);
            double offset = threat.offset + drift * 2;
            int sign = offset >= 0 ? 1 : -1;
            if (!choose(level, mob, threat, sign, offset, charge, cooldown)
                    && !choose(level, mob, threat, -sign, offset, charge, cooldown)) return false;
            if (now < sprintUntil) {
                if (charge > 0) model.onInterrupted();
                mob.exchanges.metrics.slipSprints++;
            } else {
                mob.exchanges.metrics.slipWalks++;
            }
            mob.directSteps++;
        }
        mob.edgeStep(end);
        return true;
    }

    boolean sprint(int now) {
        return now < sprintUntil;
    }

    private boolean choose(ServerLevel level, Ranger mob, Crossing threat, int sign, double offset,
                           int charge, int cooldown) {
        Vec3 direction = threat.side.scale(sign);
        int ticks = (int) Math.ceil(threat.time);
        int ready = Math.max(0, 20 - charge);
        double need = threat.width - sign * offset;
        // Approximate acceleration from rest on ordinary ground. Allow a tick
        // for braking and count only the free steps before contact.
        int free = cooldown > 0 ? cooldown : charge > 0 ? Math.max(0, ticks - ready) : 0;
        double walk = 0.043 * (ticks - 1) + 0.17 * Math.max(0, Math.min(5, free) - 1);
        boolean run = need > walk && ready > 1 && mob.getFoodData().hasEnoughFood();
        boolean jump = run && need > 0.28 * (ticks - 1);
        Vec3 start = mob.position();
        Vec3 stop = start.add(direction.scale(Math.clamp(need + 0.45, 0.55, 2.0)));
        if (!CoverEdge.clearWalk(level, mob, start, stop)) return false;
        if (mob.profile().vault() && run && charge > 0
                && ticks >= 4 && ticks <= 8 && threat.height < 1.0 && mob.getDeltaMovement().horizontalDistance() < 0.08
                && level.noCollision(mob, mob.getBoundingBox().expandTowards(stop.subtract(start)).expandTowards(0, 1.3, 0))) {
            run = false;
            mob.getJumpControl().jump();
            mob.jumpSteps++;
            mob.exchanges.metrics.slipVaults++;
        } else if (jump && CoverEdge.clearWalk(level, mob, start, start.add(direction.scale(4.5)))
                && level.noCollision(mob, mob.getBoundingBox().expandTowards(direction.scale(4.5)).expandTowards(0, 1.3, 0))) {
            mob.getJumpControl().jump();
            mob.jumpSteps++;
        } else if (run && need > 0.28 * ticks && charge > 5) {
            return false; // Too late to clear the hitbox. Keep the draw.
        }
        end = stop;
        until = mob.tickCount + ticks;
        sprintUntil = mob.tickCount + (run ? Math.min(ticks, 5) : 0);
        return true;
    }

    /** Project onto the sideways axis of an observed arrow. The width of the
     * square Minecraft hitbox on that axis is larger at diagonal angles. */
    private static Crossing incoming(ServerLevel level, Ranger mob) {
        Crossing first = null;
        for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, mob.getBoundingBox().inflate(26))) {
            if (arrow.isRemoved() || arrow.onGround() || arrow.getOwner() == mob) continue;
            Vec3 v = arrow.getDeltaMovement();
            if (v.horizontalDistanceSqr() < 0.25) continue;
            Vec3 delta = mob.position().subtract(arrow.position());
            double time = delta.horizontal().dot(v) / v.horizontalDistanceSqr();
            if (time < 0.5 || time > 9) continue;
            Vec3 side = new Vec3(-v.z, 0, v.x).normalize();
            double offset = delta.dot(side);
            double margin = 0.34;
            if (mob.profile().has(RangerProfile.Trait.EARLY_SLIP)) {
                // Invert the sum of successive drag factors. ProjectileUtil's
                // hit margin grows over the first eight flight ticks.
                time = Math.log1p(-0.01 * time) / Math.log(0.99);
                margin = 0.04 + Math.clamp((arrow.tickCount + Math.ceil(time) - 2) / 20, 0, 0.3);
            }
            if (first != null && time >= first.time) continue;
            double width = (mob.getBbWidth() / 2 + margin) * (Math.abs(side.x) + Math.abs(side.z));
            if (Math.abs(offset) > width + 0.45) continue;
            double height = v.y * time - delta.y - arrow.getGravity() * time * (time - 1) / 2;
            if (height < -0.4 || height > mob.getBbHeight() + 0.4
                    || !PositionQuery.clearSight(level, mob, mob.getEyePosition(), arrow.position())) continue;
            first = new Crossing(side, offset, width, height, time);
        }
        return first;
    }
}
