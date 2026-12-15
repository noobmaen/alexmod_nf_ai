package dev.alex.mobai.ranger;

import java.util.ArrayDeque;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.ai.attributes.Attributes;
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
        public int weakEscapeShots, weakWindowShots, weakEvadeShots, weakLethalShots, weakKnockbackShots;
        public float weakDamage, contactDamage, recoveredDuringLead;
        public int commits, connected, disengages, pursuitTicks, pursuitRoutes, pursuitFailures;
        public int swordSwitches, bowReturns, quickReturns;
        public float swordDamage, arrowDamage;
    }

    private record Lane(Vec3 observer, Vec3 exposed, int tick, float cost) {
        boolean matches(Vec3 eye, Vec3 opponent) {
            return observer.distanceToSqr(opponent) < 3 * 3 && sameLane(observer, exposed, eye);
        }
    }
    private final ArrayDeque<Lane> lanes = new ArrayDeque<>();
    private final ArrayDeque<Lane> replies = new ArrayDeque<>();
    final Metrics metrics = new Metrics();
    String action = "normal";
    private Vec3 seen;
    private int seenAt;
    private int contactUntil;
    private Vec3 releasedFrom;
    private Vec3 releasedAt;
    private int releaseTick;
    private float theirHealth = -1;
    private float armor;
    private float meleeTaken = 7;
    private float meleeDealt = 6;
    private boolean bow;
    private boolean rushing;
    private boolean chargingMelee;
    private boolean mobileDuel;
    private int leadAge;
    private int dry;
    private int blocked;
    private int followupUntil = -1;
    private boolean initiative;
    private boolean weakPending;

    void observe(Ranger mob, LivingEntity target, SightHistory sight, boolean landed, OpponentModel opponent) {
        int now = mob.tickCount;
        action = "normal";
        while (!lanes.isEmpty() && now - lanes.getFirst().tick > 180) lanes.removeFirst();
        while (!replies.isEmpty() && now - replies.getFirst().tick > 100) replies.removeFirst();
        if (sight.unseen == 0) {
            seen = sight.lastSeen;
            seenAt = now;
            armor = (float) target.getAttributeValue(Attributes.ARMOR);
            bow = target.isHolding(Items.BOW);
            Vec3 delta = seen.subtract(mob.getEyePosition());
            // A closing opponent can switch to a sword at the last moment, so
            // closing speed, not sprinting or the item in hand, shows the rush.
            rushing = !target.isUsingItem()
                    && sight.motion.dot(delta.horizontal().normalize()) < -0.12;
            chargingMelee = rushing;
            if (delta.lengthSqr() <= 4 * 4) contactUntil = now + 30;
        }
        float hp = target.getHealth();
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
    }

    void flanked(boolean press, int tick) {
        initiative = press;
        followupUntil = tick + 35;
    }

    void weakShot(Ranger mob, String trigger, int charge) {
        shot(mob);
        weakPending = true;
        metrics.weakShots++;
        metrics.weakChargeTicks += charge;
        switch (trigger) {
            case "escape" -> metrics.weakEscapeShots++;
            case "window" -> metrics.weakWindowShots++;
            case "evade" -> metrics.weakEvadeShots++;
            case "lethal" -> metrics.weakLethalShots++;
            case "knockback" -> metrics.weakKnockbackShots++;
            default -> { }
        }
    }

    void shot(Ranger mob) {
        int tick = mob.tickCount;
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
        if (mob.tickCount <= contactUntil) metrics.contactDamage += cost;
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
        float hit = Math.min(meleeDealt, Math.max(2, 6 - armor * 0.19F));
        return theirHealth <= hit || Math.ceil(theirHealth / hit) * 20 + 6
                < Math.ceil(mob.getHealth() / meleeTaken) * 13;
    }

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
    boolean mobileDuel() { return mobileDuel; }
    boolean armoredRush() { return rushing && armor >= 6; }
    boolean armoredArcher() { return bow && armor >= 6 && !rushing; }
    boolean chargingMelee() { return chargingMelee; }
    boolean rushesMelee() { return chargingMelee || armoredRush(); }
    boolean obstructedRepeatedly() { return blocked >= 3; }
    boolean stalled() { return blocked >= 3 || dry >= 70; }
}
