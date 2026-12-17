package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.tactical.SearchMeter;
import dev.alex.mobai.ai.tactical.OpponentBelief.Forecast;
import dev.alex.mobai.ranger.ExchangeSearch.Action;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Per encounter. Resolve competing discretionary actions before Falcon can
 * commit. Actual contact, guard timing and an existing pursuit take priority. */
final class MerlinPlan {
    private final boolean search;
    private final OpponentHabits habits;
    private final LeadModel lead;
    private final OverlookPlan overlook;
    private int reconsider;
    private int expires;
    private int nextMove;
    private int lastRelease = -1000;
    private int nextTimingChange;
    private int failedUntil;
    private BlockPos failed;
    private Path route;
    private boolean fleeing;
    private boolean vetoOpening;

    MerlinPlan(RangerProfile profile) {
        search = profile.has(RangerProfile.Trait.LOOKAHEAD);
        habits = profile.has(RangerProfile.Trait.HABITS) ? new OpponentHabits() : null;
        lead = profile.has(RangerProfile.Trait.LEARN_LEAD) ? new LeadModel() : null;
        overlook = profile.has(RangerProfile.Trait.OVERLOOK) ? new OverlookPlan() : null;
    }

    void observe(Ranger mob, SightHistory sight) {
        if (habits != null && sight.last != null) habits.observe(mob, sight);
        if (lead != null) lead.observe(mob, sight);
        if (sight.exposed == 1 || sight.unseen == 1) {
            vetoOpening = false;
            reconsider = 0;
        }
    }

    Vec3 aim(Ranger mob, SightHistory sight) {
        return lead == null ? sight.motion : lead.aim(mob, sight);
    }

    void released(Ranger mob, SightHistory sight) {
        if (habits != null) habits.released(mob, sight);
        lastRelease = mob.tickCount;
        vetoOpening = false;
        reconsider = 0;
    }

    /** Simultaneous shots give both archers a free dodge during recovery.
     * After repeated misses vary the pause before drawing again so the next
     * arrow arrives during their draw. Never delay a ready shot. */
    int extraRecovery(Ranger mob, SightHistory sight, OpponentModel opponent) {
        if (!mob.profile().has(RangerProfile.Trait.BREAK_SYNC) || mob.tickCount < nextTimingChange
                || opponent.attempts() < 5 || !sight.last.bow() || sight.exposed < 12
                || sight.lastSeen.distanceToSqr(mob.getEyePosition()) < 20 * 20
                || opponent.observedDraw() < 17 && opponent.recovery(mob.tickCount) < 3) return 0;
        nextTimingChange = mob.tickCount + 120;
        mob.metrics().timingChanges++;
        return 6 + mob.getRandom().nextInt(5);
    }

    boolean deferMeal(Ranger mob, SightHistory sight) {
        if (habits == null || sight.lastSeen == null || sight.unseen > 20
                || !mob.getFoodData().hasEnoughFood() || habits.afterMeal(mob.tickCount) < 0.68
                || sight.lastSeen.distanceToSqr(mob.getEyePosition()) > 18 * 18) return false;
        mob.metrics().mealDeferrals++;
        return true;
    }

    boolean allowPursuit() { return !vetoOpening; }

    void cancel(Ranger mob) {
        if (overlook != null) overlook.cancel(mob);
        if (route != null && route == mob.getNavigation().getPath()) {
            mob.getNavigation().stop();
            mob.setSprinting(false);
        }
        route = null;
        vetoOpening = false;
    }

    /** True owns movement this tick. Any invalidation or exhausted budget
     * hands control back to the normal controllers, never an idle wait. */
    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, OpponentModel model,
                 RangerPlan movement, int nextDraw, int nextSwing, float health, boolean opening) {
        int now = mob.tickCount;
        boolean visible = sight.unseen == 0;
        var enemy = sight.last;
        double gap = sight.lastSeen.distanceTo(mob.getEyePosition());
        int charge = mob.getUseItem().is(Items.BOW) ? mob.getTicksUsingItem() : 0;
        boolean blocked = mob.exchanges.obstructedRepeatedly();
        if (visible && (enemy.inReach() || gap < 4.5 || enemy.blocking() && gap < 12 || charge >= 18 && !blocked)
                || !mob.getFoodData().hasEnoughFood() || mob.hurtTime > 7
                || mob.isUsingItem() && !mob.getUseItem().is(Items.BOW)) {
            cancel(mob);
            return false;
        }
        if (route != null) {
            if (route == mob.getNavigation().getPath() && !route.isDone() && now < expires
                    && (fleeing ? gap < 12 : !visible || blocked)
                    && (now % 2 != 0 || RangerPlan.incomingHitTicks(level, mob) > 8)) {
                return follow(mob);
            }
            cancel(mob);
        }
        if (overlook != null) {
            if (opening) overlook.cancel(mob);
            else if (overlook.tick(level, mob, sight)) {
                mob.inventory().equip(Items.BOW);
                return true;
            }
        }
        // A brief occlusion is often the blind portion of a productive
        // cover cycle. A partial view may still be producing clean shots.
        boolean blind = sight.unseen >= 32 && sight.unseen <= 100 && gap <= 32;
        boolean stale = blocked || mob.exchanges.stalled() && sight.partialTicks >= 10;
        // Give the ordinary first escape and any route already making
        // progress a chance. Reconsider the position if contact repeats.
        boolean pinned = visible && gap < 8 && charge < 8 && mob.exchanges.hurtInContact()
                && mob.exchanges.threatens(mob, sight);
        boolean leaveLane = mob.profile().has(RangerProfile.Trait.LEAVE_LANE)
                && visible && mob.exchanges.missStreak() >= 5 && charge < 8
                && enemy.draw() <= 0 && !enemy.using() && model.recovery(now) > 0;
        boolean canMove = now >= nextMove && (pinned || leaveLane || (blind || visible && stale)
                && now - lastRelease >= 55 && (charge < 10 || blocked || sight.unseen > 55)
                && (mob.getNavigation().isDone() || sight.unseen >= 75 || blocked));
        if ((!canMove && !opening) || gap > 48 || !mob.onGround() || !search && opening) {
            vetoOpening = false;
            return false;
        }
        if (!opening) vetoOpening = false;
        if (now < reconsider) return false;
        vetoOpening = false;
        reconsider = now + (opening || pinned ? 7 : 14);
        if (RangerPlan.incomingHitTicks(level, mob) < 9) return false;
        long[] searchBefore = SearchMeter.snapshot();
        long searchStart = System.nanoTime();
        boolean refused = !SpatialIndex.of(level).requestTacticalSearch(false);
        try {
        if (refused) return false;

        double reversal = habits == null ? 0.5 : habits.reversal(now);
        List<Forecast> forecast = sight.belief.forecast(level, mob, now, reversal);
        if (forecast.isEmpty()) {
            // Fall back to the normal region search if all exits have been checked.
            if (!visible) return false;
            forecast = List.of(new Forecast(sight.lastSeen, 1));
        }
        mob.metrics().forecasts++;
        mob.metrics().alternatives += forecast.size();
        boolean pressure = !enemy.bow() || mob.exchanges.rushesMelee() || model.closingOn(mob.getEyePosition());
        boolean retreat = !opening && pressure && gap < 12 && !mob.exchanges.canTrade(mob);
        Vantage best = canMove ? Vantage.best(level, mob, sight, forecast, retreat, now < failedUntil ? failed : null) : null;
        if (!opening && best == null) return false;
        var here = Vantage.evaluate(level, mob, sight, forecast, mob.position());
        var there = best == null ? null : best.position();
        double closing = -sight.motion.horizontal().dot(sight.lastSeen.subtract(mob.getEyePosition()).horizontal().normalize());
        double rush = Math.clamp((pressure ? 0.73 : 0.25) + closing
                + (habits == null || now - lastRelease > 22 ? 0 : (habits.afterShot(now) - 0.5) * 0.65), 0.05, 0.95);
        int incoming = Math.max(1, 20 - enemy.draw()) + (int) (gap / 3) + model.recovery(now);
        if (habits != null && enemy.draw() >= 16 && habits.hold(now) > 0.68) incoming += 6;
        ExchangeSearch.Decision decision;
        if (search) {
            var state = new ExchangeSearch.Snapshot(here, there, mob.getHealth(), health,
                    Math.max(0, nextDraw - now) + Math.max(0, 20 - charge),
                    Math.max(1, Math.max(nextSwing - now, enemy.immunity() - 10)), incoming,
                    enemy.bow(), enemy.blocking(), opening, closing, rush,
                    mob.exchanges.expectedHit(), mob.exchanges.expectedLoss());
            decision = ExchangeSearch.decide(state);
        } else {
            double stay = here.quality() + 4 * here.view();
            Double move = there == null ? null : there.quality() + 4 * there.view() - 0.06 * there.travel();
            decision = new ExchangeSearch.Decision(move != null && move > stay + 1 ? Action.RELOCATE : Action.DRAW,
                    stay, null, move);
        }
        double confidence = 0;
        for (Forecast f : forecast) confidence = Math.max(confidence, f.probability());
        Action choice = decision.action();
        String selection = choice.name();
        if (choice == Action.RELOCATE) {
            boolean ok = retreat ? movement.escape(mob, best.feet(), sight.lastSeen)
                    : movement.divert(mob, best.feet(), sight.lastSeen);
            if (ok && !mob.getNavigation().isDone()) {
                route = mob.getNavigation().getPath();
                fleeing = retreat;
                expires = now + Math.min(42, there.travel() + 8);
                // Allow time to exploit the view before trying another route.
                nextMove = expires + (retreat ? 22 : 52);
                mob.metrics().relocations++;
            } else {
                mob.metrics().routeRejects++;
                failed = best.feet();
                failedUntil = now + 60;
                selection = "ROUTE_REJECTED";
            }
        } else if (choice == Action.DRAW && opening) {
            vetoOpening = true;
            mob.metrics().pursuitVetoes++;
        } else if (choice == Action.INTERCEPT) mob.metrics().interceptChoices++;
        String situation = blind ? "search" : pinned ? "pinned" : blocked ? "blocked" : opening ? "opening" : "stalled";
        mob.exchanges.decided(new ExchangeMemory.Decision(now, situation,
                selection, decision.draw(), decision.intercept(), decision.relocate(), confidence, rush, forecast.size()));
        return route != null && follow(mob);
        } finally {
            mob.recordCombatSearch(System.nanoTime() - searchStart, SearchMeter.delta(searchBefore), refused);
        }
    }

    private boolean follow(Ranger mob) {
        mob.inventory().equip(Items.BOW);
        mob.exchanges.action = fleeing ? "create_space" : "watch_exits";
        mob.setSprinting(fleeing || route.getNodeCount() - route.getNextNodeIndex() > 2);
        return true;
    }
}
