package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ranger.TacticalChoice.Action;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Per-opponent observation and execution. Only this side of the planner touches the level. */
final class TacticalPlan {
    private boolean ranged;
    private int observedDraw;
    private int lastEnd;
    private int cadence = 26;
    private int interruptions;
    private int attempts;
    private int evasions;
    private int lastHit;
    private int nextScan;
    private int nextCover;
    private int until;
    private Action action = Action.DRAW;
    private Vec3 stepEnd;

    boolean rangedOpponent(Ranger mob, SightHistory sight) {
        if (sight.unseen > 0) {
            observedDraw = 0;
            lastEnd = 0;
            return ranged;
        }
        var target = mob.getTarget();
        ranged = target.isHolding(Items.BOW);
        if (target.isUsingItem() && target.getUseItem().is(Items.BOW)) {
            observedDraw++;
        } else {
            if (observedDraw > 0 && observedDraw < 20 && target.isSprinting()) {
                evasions = Math.min(3, evasions + 1);
            } else if (observedDraw >= 12) {
                evasions = Math.max(0, evasions - 1);
                int interval = mob.tickCount - lastEnd;
                if (lastEnd > 0 && interval >= 18 && interval <= 50) cadence = (cadence + interval) / 2;
                lastEnd = mob.tickCount;
            }
            observedDraw = 0;
        }
        if (mob.getLastHurtMob() == target && mob.getLastHurtMobTimestamp() != lastHit) {
            lastHit = mob.getLastHurtMobTimestamp();
            attempts = 0;
        }
        if (!ranged) {
            action = Action.DRAW;
            interruptions = 0;
        }
        return ranged;
    }

    void released() {
        interruptions = 0;
        attempts++;
        action = Action.DRAW;
    }

    boolean wantsMelee() {
        return action == Action.MELEE;
    }

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, int cooldown, RangerPlan movement) {
        int now = mob.tickCount;
        double gap = sight.lastSeen.distanceTo(mob.getEyePosition());
        int charge = mob.isUsingItem() ? mob.getTicksUsingItem() : 0;
        if (action == Action.EVADE && now < until) {
            if (stepEnd != null) mob.edgeStep(stepEnd);
            return true;
        }
        if (action == Action.RESET && now < until) {
            if (sight.unseen > 0 && RangerPlan.sheltered(level, mob, mob.position(), sight.lastSeen)) {
                mob.getNavigation().stop();
                if (charge < 16) return false;
            } else if (!mob.getNavigation().isDone()) {
                return true;
            }
        }
        if (sight.unseen > 0 || sight.partialTicks > 0) {
            action = Action.DRAW;
            // Pre-charge while crossing a short blind spot, then peek at walking speed.
            return movement.maneuver(level, mob, sight, sight.unseen > 40 && gap > 12, true, 10);
        }

        Vec3 escape = null;
        if (now >= nextScan) {
            nextScan = now + 2;
            escape = RangerPlan.incomingArrow(level, mob);
        }
        boolean fragile = mob.getHealth() <= mob.getMaxHealth() * 0.35;
        BlockPos cover = null;
        if (escape == null && (interruptions >= 1 || fragile) && now >= nextCover && mob.onGround()) {
            nextCover = now + 16;
            cover = nearbyCover(level, mob, sight.lastSeen);
        }
        int travel = cover == null ? 0 : (int) Math.ceil(mob.position().distanceTo(Vec3.atBottomCenterOf(cover)) / 0.28);
        boolean tempo = mob.profile().tempo();
        int recovery = tempo && lastEnd > 0 ? Math.max(0, lastEnd + cadence - 20 - now) : 0;
        int incoming = escape != null ? 3 : (int) (gap / 3) + Math.max(1, 20 - observedDraw) + recovery;
        int ready = Math.max(0, 20 - charge) + cooldown;
        int misses = tempo ? Math.max(attempts, evasions) : attempts;
        // A visible retreat can turn an apparently short switch into a long chase.
        // Re-evaluate the draw instead if contact is more than a few ticks away.
        int contact = 0;
        if (gap < 4 && mob.inventory().find(Items.IRON_SWORD) >= 0) {
            double projected = sight.lastSeen.add(sight.motion.scale(5)).distanceTo(mob.getEyePosition());
            if (mob.isWithinMeleeAttackRange(mob.getTarget())) contact = 1;
            else if (projected < 3.2) contact = 1 + (int) Math.ceil(Math.max(0, projected - 2) / 0.28);
        }
        var state = new TacticalChoice.State(gap, ready, incoming, cadence, interruptions, misses,
                escape != null, fragile, travel, contact, action);
        action = TacticalChoice.decide(mob.profile(), state);
        if (action == Action.MELEE) return false;
        if (action == Action.EVADE || action == Action.RESET) {
            boolean dodge = action == Action.EVADE;
            stepEnd = null;
            if (dodge && mob.profile().directStep() && step(level, mob, escape)) {
                if (charge > 0) interruptions++;
                nextScan = now + 9;
                return true;
            }
            BlockPos destination = dodge ? BlockPos.containing(mob.position().add(escape.scale(3))) : cover;
            if (SpatialIndex.of(level).requestWalk() && movement.divert(mob, destination, sight.lastSeen)) {
                if (charge > 0) interruptions++;
                // A short, non-renewable sidestep leaves time for another draw.
                until = now + (dodge ? 5 : travel + 30);
                if (dodge) nextScan = now + 9;
                else nextCover = now + 80;
                return true;
            }
            action = Action.DRAW;
        }
        double range = misses >= 2 || interruptions >= 2 ? 7 : 12;
        if (movement.hunting()) range = 13;
        if (tempo && evasions > 0) range = 5;
        // Don't keep trying to shorten the distance at the edge of the home range.
        boolean canAdvance = mob.getHomePosition().distToCenterSqr(mob.position()) < 32 * 32;
        boolean push = action == Action.PRESS || tempo && (gap > 36 || cooldown > 0 && gap > range + 2);
        boolean sprint = gap > 76 || canAdvance && push;
        return movement.maneuver(level, mob, sight, sprint, false, range);
    }

    /** A short, unobstructed sidestep doesn't need to detour through block
     * centers. Prefer a lane that preserves existing horizontal momentum. */
    boolean step(ServerLevel level, Ranger mob, Vec3 escape) {
        if (!mob.onGround() || !mob.getFoodData().hasEnoughFood()) return false;
        Vec3 start = mob.position();
        Vec3 momentum = mob.getDeltaMovement().horizontal();
        Vec3 direction = escape.add(momentum.scale(2)).normalize();
        if (direction.dot(escape) < 0.75) direction = escape;
        Vec3 end = start.add(direction.scale(2.5));
        if (!CoverEdge.clearWalk(level, mob, start, end)) return false;
        boolean jump = mob.profile() != RangerProfile.EDGE_ROTATE_GLIDE
                && CoverEdge.clearWalk(level, mob, start, start.add(direction.scale(4.5)))
                && level.noCollision(mob, mob.getBoundingBox().expandTowards(direction.scale(4.5)).expandTowards(0, 1.3, 0));
        if (jump) {
            mob.getJumpControl().jump();
            mob.jumpSteps++;
        }
        mob.directSteps++;
        until = mob.tickCount + (jump && mob.profile() == RangerProfile.EDGE_ROTATE_SKIP ? 2 : 5);
        stepEnd = end;
        mob.edgeStep(end);
        return true;
    }

    private static BlockPos nearbyCover(ServerLevel level, Ranger mob, Vec3 danger) {
        Vec3 forward = danger.subtract(mob.position()).horizontal().normalize();
        for (int radius = 2; radius <= 6; radius += 2) {
            for (int i = 0; i < 8; i++) {
                Vec3 step = forward.yRot((float) (i * Math.PI / 4)).scale(radius);
                BlockPos pos = BlockPos.containing(mob.position().add(step));
                if (mob.isWithinHome(pos) && PositionQuery.canStand(level, mob, pos)
                        && RangerPlan.sheltered(level, mob, Vec3.atBottomCenterOf(pos), danger)) return pos;
            }
        }
        return null;
    }
}
