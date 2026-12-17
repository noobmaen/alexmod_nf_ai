package dev.alex.mobai.ranger;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Per-target observations that survive changes of movement plan. */
public final class ExchangeMemory {
    /** Output only. Keep the same schema for the play and headless servers. */
    public static final class Metrics {
        public int escapeStarts, escapes, exitTicks, laneStarts, laneChanges, laneShots, repeatedLaneHits;
        public int initiativeStarts, initiativeTicks, initiativeShots, apertureTicks, apertureShots;
        public int breakoutStarts, descents, breakouts;
        public int jumpPeeks, jumpShots;
        public int slipSprints, slipWalks, slipVaults;
        public int leadShots, longestLeadDrought, blockedShots;
        public int weakShots, weakHits, weakChargeTicks;
        public int weakLethalShots;
        public float weakDamage, contactDamage, recoveredDuringLead;
        public int commits, connected, disengages, pursuitTicks, pursuitRoutes, pursuitFailures;
        public int swordSwitches, bowReturns, quickReturns;
        public float swordDamage, arrowDamage;
        public int forecasts, alternatives, decisions, relocations, routeRejects, pursuitVetoes, interceptChoices;
        public int reactionSamples, mealDeferrals, partialSightTicks;
        public int drawSteps, coverCorrections, coveredFlanks;
        public int exposedSamples, idleExposedSamples, clippedSamples, longestExposedIdle, closeShots;
        public int cancelledDraws, lateCancels, chargeLost, sprintCancels, mealCancels, swordCancels;
        public int readyVisibleTicks, readyBlindTicks, protectedDraws, learnedSwitches;
        public int highSamples, aboveSamples, highShots, climbs, falls, bridgeSamples, bridgeCrossings;
        public int overlookStarts, overlookGains, overlookArrivals, flankPredictions;
        public int postStarts, postArrivals, postHoldTicks, postShots, postAborts, postSearches;
        public int bridgeEscapes;
        public int overwatchSamples, overwatchShots, daisSamples, daisShots;
        public int overlookRouteNodes, overlookPlannedY, overlookGroundedGain, overlookCommitTicks;
        public int overlookContactStops, overlookDangerStops, overlookReplacedStops, overlookDeadlineStops, overlookArrivalStops;
        public int surveyAttempts, surveySearchCalls, surveyNodes, surveyRays, surveyRefusals, surveyPathStarts;
        public int combatAttempts, combatSearchCalls, combatNodes, combatRays, combatRefusals, combatPathStarts;
        public long surveyNanos, surveySearchNanos, combatNanos, combatSearchNanos;
        public int shoulderShots, shoulderSightTicks, slotShots;
        public int timingChanges;
        public final Map<String, Outcome> outcomes = new LinkedHashMap<>();
    }

    public static final class Outcome {
        public int choices, shots, withShot;
        public float dealt, taken;
    }

    public record Decision(int tick, String situation, String selected, double draw, Double intercept,
                           Double relocate, double confidence, double rushProbability, int hypotheses) {}
    Decision decision;
    private Outcome outcome;
    private boolean fired;

    void decided(Decision choice) {
        decision = choice;
        metrics.decisions++;
        outcome = metrics.outcomes.computeIfAbsent(choice.selected(), key -> new Outcome());
        outcome.choices++;
        fired = false;
    }

    /** Attribute events to the last decision for at most 60 ticks. */
    Outcome outcome(int tick) {
        return decision != null && tick >= decision.tick() && tick - decision.tick() < 60 ? outcome : null;
    }

    private record Lane(Vec3 observer, Vec3 exposed, int tick, float cost) {
        boolean matches(Vec3 eye, Vec3 opponent) {
            return observer.distanceToSqr(opponent) < 3 * 3 && sameLane(observer, exposed, eye);
        }
    }
    private final ArrayDeque<Lane> lanes = new ArrayDeque<>();
    private final ArrayDeque<Lane> replies = new ArrayDeque<>();
    final Metrics metrics;

    final SightHistory sight = new SightHistory();
    final OpponentModel opponent = new OpponentModel();

    private int lastLandedHit;
    String action = "normal";
    private Vec3 seen;
    private int seenAt;
    private int contactUntil;
    private boolean hurtInContact;
    private Vec3 releasedFrom;
    private Vec3 releasedAt;
    private int releaseTick;
    private float theirHealth = -1;
    private float armor;
    private float meleeTaken = 7;
    private float meleeDealt = 6;
    private boolean bow;
    private boolean rushing;
    private boolean mobileDuel;
    private int leadAge;
    private int dry;
    private int blocked;
    private int missStreak;
    private int attackTick = -1000;
    private float attackHealth = -1;
    private boolean attackPending;
    private int followupUntil = -1;
    private boolean initiative;
    private boolean weakPending;

    ExchangeMemory(Metrics metrics) {
        this.metrics = metrics;
    }

    /** The only update of encounter evidence, before any movement or item
     * controller runs. Health and damage events are public even in cover. */
    boolean observe(ServerLevel level, Ranger mob, LivingEntity target) {
        int now = mob.tickCount;
        boolean landed = mob.getLastHurtMob() == target && mob.getLastHurtMobTimestamp() != lastLandedHit;
        if (landed) {
            lastLandedHit = mob.getLastHurtMobTimestamp();
            mob.positions.recordHitDealt(now);
            opponent.onHit();
        }
        Vec3 point = mob.distanceToSqr(target) <= Ranger.SIGHT * Ranger.SIGHT
                ? RangerBow.aimPoint(level, mob, mob.getEyePosition(), target) : null;
        if (point == null) sight.loseSight(level, mob);
        else {
            sight.observe(mob, target, point);
            // Eye and bounding-box centers may differ by floating-point noise.
            if (Math.abs(point.x - sight.lastCenter.x) > 1e-6
                    || Math.abs(point.z - sight.lastCenter.z) > 1e-6) metrics.shoulderSightTicks++;
        }
        if (sight.partialTicks > 0) metrics.partialSightTicks++;
        float hp = target.getHealth();
        if (theirHealth >= 0 && hp < theirHealth - 0.01) {
            missStreak = 0;
            attackPending = false;
        } else if (attackPending && now - attackTick >= 40) {
            resolveAttack(hp);
        }
        opponent.observe(mob, hp / Math.max(1, target.getMaxHealth()), sight);
        mob.stance().update(mob.getHealth(), mob.getMaxHealth(), hp, target.getMaxHealth());
        action = "normal";
        while (!lanes.isEmpty() && now - lanes.getFirst().tick > 180) lanes.removeFirst();
        while (!replies.isEmpty() && now - replies.getFirst().tick > 100) replies.removeFirst();
        if (sight.unseen == 0) {
            seen = sight.lastSeen;
            seenAt = now;
            armor = sight.last.armor();
            bow = sight.last.bow();
            Vec3 delta = seen.subtract(mob.getEyePosition());
            // A closing opponent can switch to a sword at the last moment, so
            // closing speed, not sprinting or the item in hand, shows the rush.
            rushing = !sight.last.using()
                    && sight.motion.dot(delta.horizontal().normalize()) < -0.12;
            if (delta.lengthSqr() <= 4 * 4) contactUntil = now + 30;
        }
        if (landed && theirHealth > hp) {
            var source = target.getLastDamageSource(4);
            if (source != null && source.getEntity() == mob && source.getDirectEntity() == mob) {
                meleeDealt = theirHealth - hp;
            } else if (releasedFrom != null && now - releaseTick < 40) {
                // Credit the angle at release, not the hide point reached
                // during flight or a different flank later in the exchange.
                replies.addLast(new Lane(releasedAt, releasedFrom, now, theirHealth - hp));
                if (weakPending && source != null && source.getDirectEntity() instanceof AbstractArrow) {
                    metrics.weakHits++;
                    metrics.weakDamage += theirHealth - hp;
                    weakPending = false;
                }
                releasedFrom = null;
            }
        }
        if (mob.stance().pressuring()) {
            if (theirHealth >= 0 && hp > theirHealth) metrics.recoveredDuringLead += hp - theirHealth;
            metrics.longestLeadDrought = Math.max(metrics.longestLeadDrought, ++leadAge);
        } else leadAge = 0;
        theirHealth = hp;
        dry++;
        // A mobile opponent can close temporarily while drawing or strafing.
        // Fall back to the ordinary duel unless there is evidence of a rush,
        // a settled angle, a genuine obstruction, or a hit from this lane.
        boolean hitLane = risk(mob.getEyePosition(), sight.lastSeen) >= 5;
        mobileDuel = mob.profile().selective() && bow && !hitLane
                && !opponent.stationary() && !(armor >= 6 && rushing) && !stalled();
        return point != null;
    }

    void flanked(boolean press, int tick) {
        initiative = press;
        followupUntil = tick + 35;
    }

    void weakShot(Ranger mob, int charge) {
        shot(mob);
        weakPending = true;
        metrics.weakShots++;
        metrics.weakChargeTicks += charge;
        metrics.weakLethalShots++;
    }

    private void resolveAttack(float hp) {
        if (!attackPending) return;
        if (hp < attackHealth - 0.01) missStreak = 0;
        else missStreak++;
        attackPending = false;
    }

    int missStreak() { return missStreak; }

    void shot(Ranger mob) {
        int tick = mob.tickCount;
        if (attackPending) resolveAttack(theirHealth);
        attackPending = true;
        attackTick = tick;
        attackHealth = theirHealth;
        if (outcome(tick) != null) {
            outcome.shots++;
            if (!fired) outcome.withShot++;
            fired = true;
        }
        opponent.onRelease();
        weakPending = false;
        releasedFrom = mob.getEyePosition();
        releasedAt = seen;
        releaseTick = tick;
        if (leadAge > 0) metrics.leadShots++;
        if (action.equals("initiative") || tick <= followupUntil && initiative) metrics.initiativeShots++;
        else if (action.equals("lane") || tick <= followupUntil) metrics.laneShots++;
        followupUntil = -1;
        if (action.equals("aperture")) metrics.apertureShots++;
        if (action.equals("jump_peek")) metrics.jumpShots++;
        leadAge = dry = blocked = 0;
    }

    void obstructed() {
        metrics.blockedShots++;
        blocked++;
    }

    void hurt(Ranger mob, float cost, boolean projectile) {
        if (outcome(mob.tickCount) != null) outcome.taken += cost;
        if (mob.tickCount <= contactUntil) {
            hurtInContact = true;
            metrics.contactDamage += cost;
        }
        if (!projectile) {
            meleeTaken = Math.max(4, cost);
            return;
        }
        if (seen == null || mob.tickCount - seenAt > 40) return;
        Vec3 here = mob.getEyePosition();
        if (risk(here, seen) > 0) metrics.repeatedLaneHits++;
        lanes.addLast(new Lane(seen, here, mob.tickCount, cost));
        if (lanes.size() > 8) lanes.removeFirst();
    }

    /** An extra two blocks of depth may require no change of aim at all. */
    static boolean sameLane(Vec3 observer, Vec3 from, Vec3 to) {
        Vec3 a = from.subtract(observer);
        Vec3 b = to.subtract(observer);
        if (a.dot(b) <= 0) return false;
        double lateral = b.cross(a.normalize()).length();
        return lateral < Math.max(1.35, b.length() * 0.095);
    }

    double risk(Vec3 eye, Vec3 opponent) {
        double cost = 0;
        for (Lane lane : lanes) {
            if (lane.matches(eye, opponent)) cost += lane.cost;
        }
        if (cost == 0) return 0;
        double credit = 0;
        for (Lane reply : replies) {
            if (reply.matches(eye, opponent)) credit += reply.cost;
        }
        return cost - Math.min(credit, cost * 0.5);
    }

    /** A favourable ranged lead is not permission to trade at contact. */
    boolean canTrade(Ranger mob) {
        float hit = expectedHit();
        return theirHealth <= hit || Math.ceil(theirHealth / hit) * 20 + 6
                < Math.ceil(mob.getHealth() / meleeTaken) * 13;
    }

    float expectedHit() { return Math.min(meleeDealt, Math.max(2, 6 - armor * 0.19F)); }
    float expectedLoss() { return meleeTaken; }

    boolean threatens(Ranger mob, SightHistory sight) {
        if (seen == null || sight.unseen > 22 || canTrade(mob)) return false;
        Vec3 delta = seen.subtract(mob.getEyePosition());
        double gap = delta.length();
        if (gap > 11 || bow && !rushing && gap > 3.5) return false;
        double closing = -sight.motion.dot(delta.normalize());
        double contact = Math.max(0, gap - 3) / Math.max(rushing ? 0.25 : 0.12, closing);
        int charge = mob.getUseItem().is(Items.BOW) ? mob.getTicksUsingItem() : 0;
        return gap < 5 || contact < Math.max(9, 24 - charge);
    }

    int leadAge() { return leadAge; }
    boolean hurtInContact() { return hurtInContact; }
    boolean mobileDuel() { return mobileDuel; }
    boolean armoredRush() { return rushing && armor >= 6; }
    boolean armoredArcher() { return bow && armor >= 6 && !rushing; }
    boolean recentlyClose(Ranger mob) {
        return seen != null && mob.tickCount - seenAt <= SightHistory.RUSH_MEMORY
                && mob.getEyePosition().distanceToSqr(seen) <= 36;
    }
    boolean rushesMelee() { return rushing; }
    boolean obstructedRepeatedly() { return blocked >= 3; }
    boolean stalled() { return blocked >= 3 || dry >= 70; }
}
