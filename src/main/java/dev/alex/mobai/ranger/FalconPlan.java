package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.tactical.Pursuit;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Per-opponent commitment, layered over Kestrel. RANGED hands movement back
 * to the cover/escape planner. FINISH_DRAW protects a short firing window. */
final class FalconPlan {
    enum Action { RANGED, FINISH_DRAW, PURSUE, CONTACT }

    private final Pursuit pursuit = new Pursuit();
    private final SlipPlan slip = new SlipPlan();
    private boolean committed;
    private boolean connected;
    private boolean trading;
    private int deadline;
    private int retry;
    private int nextRoute;
    private int checkAt;
    private int closingCheck;
    private double previousGap;
    private int guardSince = -1;
    private Vec3 progress;
    private Vec3 plannedFor;
    private BlockPos blocked;
    private int failures;
    private int side = 1;

    void observe(LivingEntity target, int now) {
        pursuit.belief.observe(target, now);
    }

    boolean active() { return committed; }

    boolean reveal(Ranger mob) {
        return mob.profile() != RangerProfile.EDGE_ROTATE_FALCON_FEINT
                || pursuit.belief.feet().distanceToSqr(mob.position()) < 4.5 * 4.5;
    }

    /** A closing guard has to drop to attack. Keep the shot ready for that
     * opening, but don't wait indefinitely against a stationary blocker. */
    boolean waitingForGuard(int now) {
        return guardSince >= 0 && now - guardSince < 28;
    }

    Action choose(Ranger mob, LivingEntity target, int nextSwing, int nextDraw, boolean noBow) {
        int now = mob.tickCount;
        var belief = pursuit.belief;
        if (belief.feet() == null) return Action.RANGED;
        int unseen = belief.age(now);
        double gap = belief.feet().distanceTo(mob.position());
        boolean prime = mob.profile().prime();
        if (prime && unseen == 0 && !noBow && !committed && gap > 3.5 && gap < 12
                && target.isBlocking() && pursuit.approaching(mob)) {
            if (guardSince < 0) guardSince = now;
        } else {
            guardSince = -1;
        }
        if (unseen > 0) {
            // Only finish an existing approach around a corner. No hidden target
            // reads, and no sprint to a stale observation after a long absence.
            if (committed && now < deadline && unseen <= 16 && failures < 2 && gap > 1.5) {
                return Action.PURSUE;
            }
            return disengage(mob);
        }
        // Even the pressure variant won't start a pursuit beyond this range.
        if (!committed && !noBow && gap > 17) return Action.RANGED;
        boolean contact = mob.isWithinMeleeAttackRange(target);
        boolean pressure = mob.profile() == RangerProfile.EDGE_ROTATE_FALCON_PRESSURE;
        boolean selective = mob.profile() == RangerProfile.EDGE_ROTATE_FALCON_SELECTIVE;
        boolean armored = target.getAttributeValue(Attributes.ARMOR) >= 6;
        boolean bow = target.isHolding(Items.BOW);
        boolean meal = target.getUseItem().has(DataComponents.FOOD);
        boolean lethal = target.getHealth() <= (armored ? 3 : 6);
        boolean ahead = mob.getHealth() >= target.getHealth() + 4;
        // A lightly equipped archer can switch too. Recheck the trade after
        // every hit, especially if a pursuit turns into an armored rush.
        trading = noBow || lethal || mob.exchanges.canTrade(mob)
                || !armored && mob.getHealth() + (pressure ? 5 : 0) >= target.getHealth();
        int ready = Math.max(nextSwing - now, target.damageCooldownTime - 10);
        int charge = mob.getUseItem().is(Items.BOW) ? mob.getTicksUsingItem() : 0;
        double closing = -belief.motion().dot(belief.feet().subtract(mob.position()).horizontal().normalize());
        double contactTicks = Math.max(0, gap - 3) / Math.max(0.08, closing);

        if (waitingForGuard(now)) return Action.FINISH_DRAW;
        // Keep Kestrel's protected peek and return movement rather than
        // stepping out to finish the draw against an armored bow user.
        if (prime && !committed && !noBow && !meal && gap > 5 && mob.exchanges.armoredArcher()) {
            return Action.RANGED;
        }

        // Preserve the full shot if it can land before contact. At point blank,
        // prefer a ready sword finisher to waiting for another bow tick.
        boolean timeToShoot = !contact && 20 - charge + gap / 3 <= contactTicks;
        if (charge > 0 && !mob.exchanges.obstructedRepeatedly() && gap < 10
                && !(contact && lethal && ready <= 0)
                && (charge >= 19 || charge >= 12 && (20 - charge <= ready || timeToShoot))) {
            return Action.FINISH_DRAW;
        }
        if (contact) {
            if (!committed) commit(mob, 24);
            return Action.CONTACT;
        }
        if (noBow) {
            if (!committed) commit(mob, 60);
            return Action.PURSUE;
        }
        if (committed) {
            // Don't spend a whole draw matching a retreating opponent's pace.
            // Allow time for the first turn around cover and for knockback.
            if (prime && now >= closingCheck) {
                if (gap > 4.5 && gap > previousGap - 1) return disengage(mob);
                closingCheck = now + 12;
                previousGap = gap;
            }
            if (now >= deadline || gap > (pressure ? 19 : 14) || failures >= 2
                    || (!trading && (gap > 4 || ready > 2)) || !mob.getFoodData().hasEnoughFood()) {
                return disengage(mob);
            }
            return Action.PURSUE;
        }
        // Prepare the slot a tick before a forced counter even when we should
        // otherwise kite. This is not permission to chase the knockback.
        boolean counter = gap < 4 && contactTicks <= 3 && ready <= 3;
        if (!counter) {
            if (now < retry || !trading || !mob.getFoodData().hasEnoughFood()
                    || Math.abs(belief.feet().y - mob.getY()) > 2.5) return Action.RANGED;
            double radius = selective ? 5 : pressure ? 13 : 8;
            if (lethal || meal || ahead && bow) radius += selective ? 2 : 4;
            if (gap > radius || selective && !(ahead || lethal || meal)) return Action.RANGED;
            if (prime && !meal && gap > 5 && (closing < -0.10 || charge >= 8)) return Action.RANGED;
            // Don't throw away a clean shot or run down a prepared sightline.
            double intercept = (gap - 3) / Math.max(0.08, 0.28 + closing);
            int shot = Math.max(0, nextDraw - now) + 20 - charge;
            boolean aiming = target.getUseItem().is(Items.BOW)
                    && belief.facing().dot(mob.position().subtract(belief.feet()).horizontal().normalize()) > 0.7;
            if (aiming && target.getTicksUsingItem() + intercept >= 20 && gap > 5
                    || !meal && !mob.exchanges.stalled() && intercept > shot + (pressure ? 18 : 4)) {
                return Action.RANGED;
            }
        }
        commit(mob, (int) (gap * 4) + 16);
        return Action.PURSUE;
    }

    private void commit(Ranger mob, int duration) {
        committed = true;
        connected = false;
        deadline = mob.tickCount + duration;
        closingCheck = mob.tickCount + 14;
        previousGap = pursuit.belief.feet().distanceTo(mob.position());
        failures = nextRoute = 0;
        plannedFor = progress = null;
        blocked = null;
        mob.getNavigation().stop();
        mob.metrics().commits++;
    }

    Action disengage(Ranger mob) {
        if (committed) {
            committed = false;
            retry = mob.tickCount + (connected ? 12 : 32);
            mob.getNavigation().stop();
            mob.setSprinting(false);
            mob.metrics().disengages++;
        }
        return Action.RANGED;
    }

    void hit(Ranger mob) {
        if (!connected) mob.metrics().connected++;
        connected = true;
        closingCheck = mob.tickCount + Ranger.MELEE_COOLDOWN;
        deadline = mob.tickCount + Ranger.MELEE_COOLDOWN + 12;
    }

    void pursue(ServerLevel level, Ranger mob, OpponentModel opponent, int nextSwing) {
        int now = mob.tickCount;
        Vec3 goal = pursuit.belief.feet();
        double gap = goal.distanceTo(mob.position());
        mob.metrics().pursuitTicks++;
        mob.exchanges.action = "intercept";
        if (slip.tick(level, mob, 0, 0, opponent)) {
            mob.setSprinting(slip.sprint(now));
            return;
        }
        if (gap < 4.5 && pursuit.belief.age(now) == 0 && nextSwing - now > 6
                && mob.profile().spacesSwings()) {
            space(level, mob, nextSwing);
            return;
        }
        mob.setSprinting(true);
        Vec3 step = gap < 9 ? pursuit.direct(level, mob, now, Pursuit.Style.ADAPTIVE) : null;
        if (step != null) {
            mob.edgeStep(step);
            plannedFor = progress = null;
            failures = nextRoute = 0;
            return;
        }
        if (!mob.onGround() && !mob.isInLiquid()) return;
        var nav = mob.getNavigation();
        if (progress != null && now >= checkAt) {
            if (mob.position().distanceToSqr(progress) < 0.36) {
                if (!nav.isDone()) blocked = nav.getPath().getNextNodePos();
                nav.stop();
                failures++;
                mob.metrics().pursuitFailures++;
            }
            progress = mob.position();
            checkAt = now + 16;
        }
        if (now < nextRoute || !nav.isDone() && plannedFor != null && plannedFor.distanceToSqr(goal) < 4
                || !SpatialIndex.of(level).requestTacticalSearch(false)) return;
        if (progress == null) {
            progress = mob.position();
            checkAt = now + 16;
        }
        var route = pursuit.find(level, mob, now, Pursuit.Style.ADAPTIVE, failures > 0, blocked);
        mob.metrics().pursuitRoutes++;
        nextRoute = now + 10;
        if (route == null || !nav.moveTo(route.path(), 1)) {
            failures++;
            mob.metrics().pursuitFailures++;
            return;
        }
        plannedFor = goal;
        mob.concealedRoute = route.detour() ? nav.getPath() : null;
    }

    /** Back out during recovery, then cut back in for the next swing. */
    void space(ServerLevel level, Ranger mob, int nextSwing) {
        mob.getNavigation().stop();
        mob.setSprinting(false);
        Vec3 delta = pursuit.belief.feet().subtract(mob.position()).horizontal();
        if (delta.lengthSqr() < 0.01 || !mob.onGround()) return;
        boolean duelist = mob.profile().spacesSwings();
        boolean backOff = !trading || duelist && nextSwing - mob.tickCount > 6;
        double distance = waitingForGuard(mob.tickCount) ? 12 : backOff ? 3.6 : 2.35;
        double radial = Math.clamp(delta.length() - distance, -1, 0.65);
        Vec3 front = delta.normalize();
        Vec3 across = new Vec3(-front.z, 0, front.x).scale(duelist ? 1 : 0.55);
        for (int i = 0; i < 2; i++) {
            Vec3 step = mob.position().add(front.scale(radial)).add(across.scale(side));
            if (CoverEdge.clearWalk(level, mob, mob.position(), step)) {
                mob.edgeStep(step);
                return;
            }
            side = -side;
        }
    }
}
