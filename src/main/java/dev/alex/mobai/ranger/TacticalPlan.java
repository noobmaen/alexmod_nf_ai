package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ranger.TacticalChoice.Action;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Per-opponent execution. Only this side of the planner touches the level. */
final class TacticalPlan {
    private int nextScan;
    private int nextCover;
    private int until;
    private Action action = Action.DRAW;
    private Vec3 stepEnd;
    private SlipPlan slip;

    boolean wantsMelee() {
        return action == Action.MELEE;
    }

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, int cooldown, RangerPlan movement,
                 OpponentModel model) {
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
        boolean blind = sight.unseen > 0 || sight.partialTicks > 0;
        if (mob.profile().predictiveStep() && !mob.profile().has(RangerProfile.Trait.EARLY_SLIP)
                && (!blind || mob.profile().watchCrossing() && sight.unseen <= 10)) {
            if (slip == null) slip = new SlipPlan();
            if (slip.tick(level, mob, charge, cooldown, model)) {
                action = Action.DRAW;
                return slip.sprint(now);
            }
        }
        if (blind) {
            action = Action.DRAW;
            if (movement.drawStep(level, mob, sight, charge, cooldown, false)) return false;
            // Pre-charge while crossing a short blind spot, then peek at walking speed.
            return movement.maneuver(level, mob, sight, sight.unseen > 40 && gap > 12, true, 10);
        }

        Vec3 escape = null;
        if (!mob.profile().predictiveStep() && now >= nextScan) {
            nextScan = now + 2;
            escape = RangerPlan.incomingArrow(level, mob);
        }
        boolean fragile = mob.getHealth() <= mob.getMaxHealth() * 0.35;
        BlockPos cover = null;
        if (escape == null && (model.interruptions() >= 1 || fragile) && now >= nextCover && mob.onGround()) {
            nextCover = now + 16;
            cover = nearbyCover(level, mob, sight.lastSeen);
        }
        int travel = cover == null ? 0 : (int) Math.ceil(mob.position().distanceTo(Vec3.atBottomCenterOf(cover)) / 0.28);
        boolean tempo = mob.profile().tempo();
        int recovery = tempo ? model.recovery(now) : 0;
        int incoming = escape != null ? 3 : (int) (gap / 3) + Math.max(1, 20 - model.observedDraw()) + recovery;
        int ready = Math.max(0, 20 - charge) + cooldown;
        int misses = tempo ? Math.max(model.attempts(), model.evasions()) : model.attempts();
        // A visible retreat can turn an apparently short switch into a long chase.
        // Re-evaluate the draw instead if contact is more than a few ticks away.
        int contact = 0;
        if (gap < 4 && mob.inventory().find(Items.IRON_SWORD) >= 0) {
            double projected = sight.lastSeen.add(sight.motion.scale(5)).distanceTo(mob.getEyePosition());
            if (mob.isWithinMeleeAttackRange(mob.getTarget())) contact = 1;
            else if (projected < 3.2) contact = 1 + (int) Math.ceil(Math.max(0, projected - 2) / 0.28);
        }
        CombatStance.Mode stance = mob.pressureActive()
                ? mob.stance().mode() : CombatStance.Mode.BALANCED;
        var state = new TacticalChoice.State(gap, ready, incoming, model.cadence(), model.interruptions(), misses,
                escape != null, fragile, travel, contact, action, stance);
        action = TacticalChoice.decide(mob.profile(), state);
        if (action == Action.MELEE) return false;
        if (action == Action.EVADE || action == Action.RESET) {
            boolean dodge = action == Action.EVADE;
            stepEnd = null;
            if (dodge && mob.profile().directStep() && step(level, mob, escape)) {
                if (charge > 0) model.onInterrupted();
                nextScan = now + 9;
                return true;
            }
            BlockPos destination = dodge ? BlockPos.containing(mob.position().add(escape.scale(3))) : cover;
            if (SpatialIndex.of(level).requestWalk() && movement.divert(mob, destination, sight.lastSeen)) {
                if (charge > 0) model.onInterrupted();
                // A short, non-renewable sidestep leaves time for another draw.
                until = now + (dodge ? 5 : travel + 30);
                if (dodge) nextScan = now + 9;
                else nextCover = now + 80;
                return true;
            }
            action = Action.DRAW;
        }
        double range = misses >= 2 || model.interruptions() >= 2 ? 7 : 12;
        if (movement.hunting() && !mob.pressureActive()) range = 13;
        if (tempo && model.evasions() > 0 && !(mob.pressureActive() && mob.stance().recovering())) range = 5;
        if (mob.pressureActive()) range = mob.stance().range(range);
        // Don't keep trying to shorten the distance at the edge of the home range.
        boolean canAdvance = mob.getHomePosition().distToCenterSqr(mob.position()) < 32 * 32;
        boolean push = action == Action.PRESS || tempo && (gap > 36 || cooldown > 0 && gap > range + 2);
        if (mob.profile().holdRange() && gap > 20 && gap < 62
                && misses < 2 && !mob.exchanges.obstructedRepeatedly()) {
            // Hold elevation while the exchange is productive. After two
            // misses, resume the ordinary advance to shorten the distance.
            if (mob.getEyeY() >= sight.lastSeen.y - 0.5 && mob.hurtTime == 0) {
                mob.getNavigation().stop();
                movement.drawStep(level, mob, sight, charge, cooldown, true);
                return false;
            }
            push = cooldown > 0;
        }
        boolean sprint = gap > 76 || canAdvance && push;
        if (!sprint && movement.drawStep(level, mob, sight, charge, cooldown, false)) return false;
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
        boolean jump = CoverEdge.clearWalk(level, mob, start, start.add(direction.scale(4.5)))
                && level.noCollision(mob, mob.getBoundingBox().expandTowards(direction.scale(4.5)).expandTowards(0, 1.3, 0));
        if (jump) {
            mob.getJumpControl().jump();
            mob.jumpSteps++;
        }
        mob.directSteps++;
        until = mob.tickCount + 5;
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
