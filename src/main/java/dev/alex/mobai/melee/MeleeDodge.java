package dev.alex.mobai.melee;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.Vec3;

/** Short sidestep-like evasion for an approaching duelist. An incoming arrow
 * that would cross the hitbox is met with a lateral sprint step or a hop, so a
 * rush does not simply run through a prepared shot. */
final class MeleeDodge {
    private record Threat(Vec3 side, double offset, double width, double time) {}

    private Vec3 destination;
    private int until;
    private int nextScan;
    private int side = 1;

    void reset() {
        destination = null;
        until = 0;
        nextScan = 0;
    }

    boolean tick(ServerLevel level, Melee mob, int now) {
        if (now < until && destination != null) {
            mob.edgeStep(destination);
            return true;
        }
        if (now < nextScan || !mob.onGround()) return false;
        nextScan = now + 2;
        Threat threat = incoming(level, mob);
        if (threat == null) return false;
        Vec3 position = mob.position();
        Vec3 sideVector = threat.side;
        int pick = threat.offset >= 0 ? -side : side;
        side = -pick;
        Vec3 end = position.add(sideVector.scale(pick * Math.clamp(threat.width + 0.75, 0.8, 2.0)));
        if (!CoverEdge.clearWalk(level, mob, position, end)) {
            end = position.add(sideVector.scale(-pick * 1.4));
            if (!CoverEdge.clearWalk(level, mob, position, end)) return false;
        }
        destination = end;
        until = now + Math.max(2, Math.min(6, (int) Math.ceil(threat.time)));
        mob.setSprinting(true);
        mob.meleeDodges++;
        // A low arrow can be hopped with the sprint jump as well as sidestepped;
        // choose a hop on alternating threats when there is headroom.
        if ((mob.tickCount & 1) == 0 && threat.time >= 3 && threat.time <= 7
                && level.noCollision(mob, mob.getBoundingBox()
                .expandTowards(end.subtract(position)).expandTowards(0, 1.25, 0))) {
            mob.getJumpControl().jump();
        }
        return true;
    }

    private static Threat incoming(ServerLevel level, Melee mob) {
        Threat first = null;
        for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class,
                mob.getBoundingBox().inflate(24))) {
            if (arrow.isRemoved() || arrow.onGround() || arrow.getOwner() == mob) continue;
            Vec3 velocity = arrow.getDeltaMovement();
            if (velocity.horizontalDistanceSqr() < 0.25) continue;
            Vec3 delta = mob.position().subtract(arrow.position());
            double time = delta.horizontal().dot(velocity) / velocity.horizontalDistanceSqr();
            if (time < 0.5 || time > 8 || first != null && time >= first.time) continue;
            Vec3 side = new Vec3(-velocity.z, 0, velocity.x).normalize();
            double offset = delta.dot(side);
            double width = (mob.getBbWidth() / 2 + 0.34) * (Math.abs(side.x) + Math.abs(side.z));
            if (Math.abs(offset) > width + 0.5) continue;
            double height = velocity.y * time - delta.y - arrow.getGravity() * time * (time - 1) / 2;
            if (height < -0.4 || height > mob.getBbHeight() + 0.4
                    || !PositionQuery.clearSight(level, mob, mob.getEyePosition(), arrow.position())) continue;
            first = new Threat(side, offset, width, time);
        }
        return first;
    }
}
