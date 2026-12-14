package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.Duelist;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

/** One owner for movement, sight memory and item use, updated before vanilla navigation. */
final class RangerGoal extends Goal {
    private static final TargetingConditions SIGHT = TargetingConditions.forCombat().range(Ranger.SIGHT);
    private static final TargetingConditions SIGHT_RANGE = TargetingConditions.forCombat().range(Ranger.SIGHT)
            .ignoreLineOfSight();
    private final Ranger mob;
    private final RangerPlan plan = new RangerPlan();
    private final BlindDescent descent = new BlindDescent();
    private EdgePlan edge;
    private ManeuverPlan maneuver;
    private boolean maneuvering;
    private Vec3 lockedAim;
    private Vec3 lockedFeet;
    private final Engagement engagement = new Engagement();
    private final OpponentModel opponent = new OpponentModel();
    private SightHistory sight = new SightHistory();
    private int nextScan;
    private int nextDraw;
    private int nextAttempt;
    private int repositionUntil;
    private int nextSwing;
    private int nextChase;
    private int chaseUntil;
    private int retryMelee;
    private int lastLandedHit;
    private int nextHunt;
    private int huntUntil;
    private boolean hunting;
    private int retryMeal;
    private int restUntil;
    private int nextRest;
    private float restGoal;
    private int pressureBlockedUntil;

    RangerGoal(Ranger mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.TARGET));
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public boolean canUse() {
        if (!mob.hasHome()) mob.setHomeTo(mob.blockPosition(), 48);
        if (!hasEquipment()) return needsMeal();
        engagement.checkImpact(mob, sight);
        if (engagement.intent() != Engagement.Intent.FIGHT) return true;
        if (mob.tickCount >= nextScan) scan(getServerLevel(mob), null);
        return validTarget(mob.getTarget()) || needsMeal();
    }

    @Override
    public boolean canContinueToUse() {
        if (engagement.intent() != Engagement.Intent.FIGHT) return !engagement.finished(mob);
        return mob.getTarget() == null ? needsMeal() : hasEquipment() && validTarget(mob.getTarget());
    }

    private boolean needsMeal() {
        int food = mob.getFoodData().getFoodLevel();
        boolean hungry = food < 20 && (food <= 15 || mob.canHealNaturally());
        boolean resaturate = mob.profile().proactiveMeals() && stockNeeded() && food == 20
                && mob.getFoodData().getSaturationLevel() <= 0.1F;
        return (hungry || resaturate) && mob.tickCount >= retryMeal && mob.inventory().find(Items.BREAD) >= 0;
    }

    /** Proactive resaturation is only worth a loaf when actually hurt. */
    private boolean stockNeeded() {
        return mob.getHealth() < mob.getMaxHealth() * 0.75F;
    }

    /** Commit to the normal item-use time unless an opponent closes the gap. */
    private boolean eat(ServerLevel level, boolean visible) {
        if (mob.getTarget() != null && !mob.exchanges.mobileDuel() && mob.getFoodData().hasEnoughFood()
                && (maneuver != null && maneuver.escaping()
                || mob.profile().escapes() && mob.exchanges.threatens(mob, sight)
                || mob.profile().initiative() && mob.stance().pressuring() && mob.getFoodData().getFoodLevel() > 10)) {
            if (mob.getUseItem().is(Items.BREAD)) mob.stopUsingItem();
            return false;
        }
        if (mob.getUseItem().is(Items.BREAD)) {
            boolean tucked = mob.profile().eatsInCover() && edge != null
                    && edge.tuck(level, mob, sight);
            if (tucked || !visible || mob.distanceToSqr(mob.getTarget()) >= 8 * 8) {
                if (!tucked && edge != null && !edge.tuck(level, mob, sight)) edge = null;
                if (!tucked) moveDuringMeal(level, mob);
                return true;
            }
            mob.stopUsingItem();
            retryMeal = mob.tickCount + 40;
            edge = null;
            return false;
        }
        if (!needsMeal()) return false;
        // A meaningful lead is worth more than a non-urgent loaf. Keep eating
        // when food is low enough to stop sprinting or regeneration.
        if (mob.pressureActive() && mob.stance().pressuring()
                && mob.getFoodData().getFoodLevel() > 10) return false;
        // A momentary break in sight isn't a meal window. Keep the current
        // action until the opening lasts, unless hunger already prevents sprinting.
        if (mob.profile().shelteredMeals() && mob.getTarget() != null
                && mob.getFoodData().hasEnoughFood() && sight.unseen < 5) return false;
        boolean tucked = mob.profile().eatsInCover() && edge != null
                && edge.tuck(level, mob, sight);
        if (!tucked && visible && (mob.distanceToSqr(mob.getTarget()) < 32 * 32
                || mob.isUsingItem() && mob.getTicksUsingItem() >= 12)) return false;
        if (!mob.inventory().equip(Items.BREAD)) return false;
        mob.getNavigation().stop();
        mob.getMoveControl().setWait();
        mob.setSprinting(false);
        if (mob.profile().tucks() && edge != null && edge.tuck(level, mob, sight)) mob.tuckedMeals++;
        else edge = null;
        plan.reset();
        mob.startUsingItem(InteractionHand.MAIN_HAND);
        return true;
    }

    /** Eating slows movement through the held item's use effects, but it should
     * not root the ranger in place. Keep backing away or toward cover while the
     * meal continues. */
    private void moveDuringMeal(ServerLevel level, Ranger mob) {
        if (!mob.onGround()) return;
        Vec3 origin = mob.position();
        Vec3 away = Vec3.ZERO;
        if (sight.lastSeen != null) {
            away = origin.subtract(sight.lastSeen);
            away = new Vec3(away.x, 0, away.z);
        }
        if (away.lengthSqr() < 1.0E-4) {
            Vec3 look = mob.getLookAngle();
            away = new Vec3(look.x, 0, look.z);
        }
        if (away.lengthSqr() < 1.0E-4) away = new Vec3(-1, 0, 0);
        away = away.normalize();
        Vec3 best = null;
        double high = Double.NEGATIVE_INFINITY;
        for (double angle : new double[]{0, 0.55, -0.55, 1.1, -1.1, 1.65, -1.65, 2.2, -2.2, Math.PI}) {
            Vec3 dir = away.yRot((float) angle).normalize();
            for (double distance : new double[]{2.5, 1.5, 0.8}) {
                Vec3 point = origin.add(dir.scale(distance));
                if (!PositionQuery.canStand(level, mob, BlockPos.containing(point))
                        || !CoverEdge.clearWalk(level, mob, origin, point)) continue;
                double score = dir.dot(away) * 2;
                if (sight.lastSeen != null) {
                    score += Vec3.atBottomCenterOf(BlockPos.containing(point))
                            .distanceTo(sight.lastSeen) * 0.15;
                    if (!PositionQuery.clearSight(level, mob,
                            point.add(0, mob.getEyeHeight(), 0), sight.lastSeen)) score += 3;
                }
                if (score > high) {
                    high = score;
                    best = point;
                }
                break;
            }
        }
        if (best != null) mob.edgeStep(best);
    }

    /** Spend a bounded part of an occlusion on fast regeneration. Eating
     * still costs time and a loaf, and the same deadline spans multiple meals. */
    private boolean recover(ServerLevel level) {
        int now = mob.tickCount;
        if (!mob.profile().rests() && !(mob.profile().pressures() && mob.stance().recovering())) return false;
        if (sight.unseen < 2 || sight.lastSeen == null || mob.hurtTime > 0
                || mob.getEyePosition().distanceToSqr(sight.lastSeen) < 10 * 10
                || !level.getGameRules().get(GameRules.NATURAL_HEALTH_REGENERATION)) {
            restUntil = 0;
            return false;
        }
        if (mob.getFoodData().getFoodLevel() < 20 || mob.getFoodData().getSaturationLevel() <= 0) return false;
        float ceiling = mob.profile().rests() ? 0.65F : 0.50F;
        if (now >= restUntil) {
            if (now < nextRest || mob.getHealth() > mob.getMaxHealth() * ceiling || sight.unseen > 42) return false;
            restUntil = now + 120;
            nextRest = restUntil + 160;
            restGoal = Math.min(mob.getMaxHealth(), mob.getHealth() + 6);
            mob.getNavigation().stop();
            mob.getMoveControl().setWait();
            mob.setSprinting(false);
            mob.stopUsingItem();
            plan.reset();
            edge = null;
        }
        if (mob.getHealth() >= restGoal) {
            restUntil = 0;
            return false;
        }
        mob.restTicks++;
        return true;
    }

    private boolean hasEquipment() {
        return mob.inventory().find(Items.BOW) >= 0 || mob.inventory().find(Items.IRON_SWORD) >= 0;
    }

    private boolean validTarget(LivingEntity target) {
        if (target == null || target == mob || !target.isAlive() || target.level() != mob.level()
                || mob.isAlliedTo(target)) return false;
        if (mob.bout() == 0) return target instanceof Player player && !player.isCreative() && !player.isSpectator();
        return target instanceof Duelist other && other.bout() == mob.bout();
    }

    private void scan(ServerLevel level, LivingEntity current) {
        nextScan = mob.tickCount + 8 + mob.getRandom().nextInt(4);
        LivingEntity best = current;
        // Stick to the current opponent unless a much closer one shows up or sight was lost.
        double score = current == null || sight.unseen > 0 ? Double.MAX_VALUE : mob.distanceToSqr(current) * 0.6;
        if (mob.bout() == 0) {
            for (Player candidate : level.players()) {
                if (candidate == current || candidate.isCreative() || !SIGHT_RANGE.test(level, mob, candidate)
                        || RangerBow.aimPoint(level, mob, mob.getEyePosition(), candidate) == null
                        || !engagement.accepts(mob, candidate.getEyePosition())) continue;
                double distance = mob.distanceToSqr(candidate);
                if (distance < score) {
                    best = candidate;
                    score = distance;
                }
            }
        } else {
            // Duels never look at players; spectators must not become targets.
            for (Mob candidate : level.getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(Ranger.SIGHT))) {
                if (candidate == current || candidate == mob || !(candidate instanceof Duelist other)
                        || other.bout() != mob.bout() || !candidate.isAlive()) continue;
                if (!SIGHT_RANGE.test(level, mob, candidate)
                        || RangerBow.aimPoint(level, mob, mob.getEyePosition(), candidate) == null
                        || !engagement.accepts(mob, candidate.getEyePosition())) continue;
                double distance = mob.distanceToSqr(candidate);
                if (distance < score) {
                    best = candidate;
                    score = distance;
                }
            }
        }
        if (best != current) {
            descent.cancel(mob);
            mob.setTarget(best);
            engagement.start();
            sight = new SightHistory();
            plan.reset();
            edge = null;
            repositionUntil = 0;
            chaseUntil = 0;
            retryMelee = 0;
            restUntil = 0;
            lastLandedHit = 0;
            nextHunt = 0;
            huntUntil = 0;
            hunting = false;
            // A new opponent starts with a clean exchange history, not the
            // previous fight's cadence or compromised posts.
            opponent.reset();
            maneuver = mob.profile().adaptiveMovement() ? new ManeuverPlan() : null;
            maneuvering = false;
            lockedAim = null;
            lockedFeet = mob.position();
            mob.exchanges = new ExchangeMemory();
            mob.positions.reset();
            mob.stance().reset();
            mob.pressureTicks = 0;
            mob.finishTicks = 0;
            mob.recoverTicks = 0;
            mob.targetRecovered = false;
            mob.pressureBlocked = false;
            pressureBlockedUntil = 0;
        }
    }

    @Override
    public void tick() {
        if (!canContinueToUse()) return;
        ServerLevel level = getServerLevel(mob);
        if (mob.tickCount >= nextScan && hasEquipment()) scan(level, mob.getTarget());
        LivingEntity target = mob.getTarget();
        if (!validTarget(target)) {
            if (engagement.intent() != Engagement.Intent.FIGHT) withdraw(level);
            else eat(level, false);
            return;
        }
        boolean landed = mob.getLastHurtMob() == target && mob.getLastHurtMobTimestamp() != lastLandedHit;
        if (landed) {
            // A landed arrow ends the hunt; the next dry spell may start a new one.
            lastLandedHit = mob.getLastHurtMobTimestamp();
            nextHunt = 0;
            mob.positions.recordHitDealt(mob.tickCount);
            opponent.onHit();
        }
        Vec3 visiblePoint = mob.distanceToSqr(target) <= (double) Ranger.SIGHT * Ranger.SIGHT
                ? RangerBow.aimPoint(level, mob, mob.getEyePosition(), target) : null;
        boolean visible = visiblePoint != null;
        if (visible) {
            descent.cancel(mob);
            sight.observe(level, mob, target, visiblePoint);
        } else {
            sight.loseSight(level, mob);
        }
        // Health is readable even through terrain. Geometry never is.
        opponent.observe(mob, target, visible);
        mob.stance().update(mob.getHealth(), mob.getMaxHealth(), target.getHealth(), target.getMaxHealth());
        mob.exchanges.observe(mob, target, sight, landed, opponent);
        if (visible && mob.profile() == RangerProfile.BENCH_LOCKED) trackOpening(level);
        // A player who stands still or repeatedly opens the distance is not a
        // target for a close-out: that is exactly the camper/bait pattern the
        // AI benchmarks punish. Guarded profiles keep the pressure stance for
        // mobile opponents and fight normally against these habits.
        if (mob.profile().guarded() && (opponent.stationary() || opponent.retreats())) {
            pressureBlockedUntil = mob.tickCount + 100;
        }
        mob.pressureBlocked = mob.tickCount < pressureBlockedUntil;
        switch (mob.stance().mode()) {
            case PRESSURE -> mob.pressureTicks++;
            case FINISH -> mob.finishTicks++;
            case RECOVER -> mob.recoverTicks++;
            default -> { }
        }
        mob.targetRecovered = opponent.recoveredAfterLow();
        boolean crossing = descent.continuing(mob);
        if (!crossing && eat(level, visible)) return;
        if (!crossing && (mob.profile().rests() || mob.profile().pressures()) && recover(level)) return;
        if (!mob.profile().advances()) {
            engagement.assess(level, mob, sight);
            if (engagement.intent() != Engagement.Intent.FIGHT) {
                descent.cancel(mob);
                mob.setTarget(null);
                sight = new SightHistory();
                withdraw(level);
                return;
            }
        }
        if (crossing || sight.lastSeen == null) return;

        Vec3 look = sight.lastSeen;
        // A camper keeps watching the opening where the opponent habitually
        // appears, rather than the empty point where it vanished.
        if (!visible && mob.profile().camping()) {
            Vec3 habitual = opponent.habitual(mob.tickCount);
            if (habitual != null) look = habitual;
        }
        mob.getLookControl().setLookAt(look.x, look.y, look.z, 65, 50);
        long start = mob.bout() == 0 ? 0 : System.nanoTime();
        chooseAction(level, target, visible);
        boolean poised = mob.profile().shootsRushers() && !visible
                && sight.unseen <= mob.profile().rusherPoiseTicks()
                && mob.exchanges.rushesMelee() && mob.getNavigation().isDone();
        if (!visible && !poised && !(maneuver != null && maneuver.escaping())
                && descent.redirect(level, mob, sight.lastSeen)) {
            edge = null;
            plan.reset();
            mob.stopUsingItem();
            mob.setSprinting(true);
        }
        if (mob.bout() != 0) mob.planNanos += System.nanoTime() - start;
        if (!mob.getMainHandItem().is(Items.BOW)) return;
        if (mob.isSprinting() || edge != null && !edge.canDraw()
                || mob.getEyePosition().distanceToSqr(sight.lastSeen) > 76 * 76) {
            if (mob.isUsingItem()) mob.stopUsingItem();
            return;
        }
        if (mob.tickCount < nextDraw) return;
        if (!mob.isUsingItem()) {
            mob.startUsingItem(InteractionHand.MAIN_HAND);
        } else if (visible && mob.getTicksUsingItem() >= 20) {
            // The arc may clear for only one tick near the top of a jump.
            boolean jumping = maneuvering && maneuver.jumpPeeking(mob.tickCount);
            if (!jumping && mob.tickCount < nextAttempt) return;
            boolean peek = edge != null && edge.peeking();
            if (!peek && sight.exposed < 2) return;
            nextAttempt = mob.tickCount + (peek || jumping ? 1 : 4);
            if (RangerBow.release(level, mob, target, sight.motion, lockedAim)) {
                if (maneuver != null) maneuver.released(mob);
                mob.exchanges.shot(mob);
                plan.released();
                repositionUntil = 0;
                mob.stopUsingItem();
                nextDraw = mob.tickCount + 6;
                if (peek) edge.released(level, mob, sight);
            } else {
                mob.exchanges.obstructed();
                if (mob.profile().persistentDraw()) return;
                // The old behaviour abandons the draw and sprints sideways. The
                // persistent variant keeps the bow charged and lets the normal
                // strafe open an angle for the next release attempt.
                repositionUntil = mob.tickCount + 20;
            }
        }
    }

    /** The fixed-angle benchmark keeps its previous direction through occlusion.
     * 1.66 degrees/tick was the play trace's 90th percentile while using an item. */
    private void trackOpening(ServerLevel level) {
        Vec3 start = mob.getEyePosition().subtract(0, 0.1, 0);
        Vec3 point = PositionQuery.clearSight(level, mob, start, sight.lastCenter)
                ? sight.lastCenter : sight.lastSeen;
        Vec3 direction = point.subtract(start).normalize();
        if (lockedAim == null) lockedAim = direction;
        double angle = Math.acos(Math.clamp(lockedAim.dot(direction), -1, 1));
        if (angle <= Math.toRadians(0.5)) return;
        double turn = Math.toRadians(1.66);
        if (angle <= turn) {
            lockedAim = direction;
            return;
        }
        Vec3 tangent = direction.subtract(lockedAim.scale(lockedAim.dot(direction))).normalize();
        if (tangent.lengthSqr() == 0) tangent = new Vec3(-lockedAim.z, 0, lockedAim.x).normalize();
        if (tangent.lengthSqr() == 0) tangent = new Vec3(1, 0, 0);
        lockedAim = lockedAim.scale(Math.cos(turn)).add(tangent.scale(Math.sin(turn)));
    }

    private void chooseAction(ServerLevel level, LivingEntity target, boolean visible) {
        boolean sword = mob.getMainHandItem().is(Items.IRON_SWORD);
        double gap = visible ? mob.distanceToSqr(target) : Double.POSITIVE_INFINITY;
        boolean noBow = mob.inventory().find(Items.BOW) < 0;
        if (maneuver != null && !noBow && maneuver.tick(level, mob, sight, opponent, plan, edge)) {
            edge = null;
            chaseUntil = 0;
            mob.inventory().equip(Items.BOW);
            if (!maneuvering) plan.reset();
            maneuvering = true;
            return;
        }
        maneuvering = false;
        // Navigation can finish in an adjacent cell just outside actual reach.
        // Give the other plan a turn instead of restarting that same chase forever.
        if (sword && visible && chaseUntil > 0 && mob.tickCount >= chaseUntil && !mob.isWithinMeleeAttackRange(target)) {
            retryMelee = mob.tickCount + 40;
        }
        boolean canSwitch = mob.tickCount >= retryMelee || visible && mob.isWithinMeleeAttackRange(target);
        // All profiles can respond to contact. Keep a short commitment after
        // switching so knockback doesn't cause a slot change every tick.
        boolean ranged = visible && mob.profile().tactical()
                && target.isHolding(Items.BOW) && !mob.exchanges.rushesMelee();
        boolean engage = ranged
                ? sword && mob.tickCount < chaseUntil && gap < 4 * 4
                : gap <= 3.5 * 3.5 || sword && mob.tickCount < chaseUntil && gap < 8 * 8;
        if (visible && mob.profile() == RangerProfile.BENCH_SKIRMISHER) {
            double commit = target.getHealth() < target.getMaxHealth() * 0.45 ? 12 : 7;
            engage = gap <= commit * commit || sword && mob.tickCount < chaseUntil && gap < 14 * 14;
        }
        if (mob.profile().escapes() && !mob.exchanges.mobileDuel() && !noBow && !mob.exchanges.canTrade(mob)) {
            // A trapped ranger may defend itself, but never chase the knockback.
            canSwitch = visible && mob.isWithinMeleeAttackRange(target);
            engage = canSwitch && !(mob.getUseItem().is(Items.BOW) && mob.getTicksUsingItem() >= 19);
        }
        if (visible && (canSwitch && engage || noBow) && mob.inventory().equip(Items.IRON_SWORD)) {
            melee(level, target, !sword);
            return;
        }
        if (!mob.inventory().equip(Items.BOW)) {
            mob.getNavigation().stop();
            mob.setSprinting(false);
            return;
        }
        if (sword) plan.reset();
        if (mob.profile() == RangerProfile.BENCH_LOCKED) {
            mob.getNavigation().stop();
            mob.setSprinting(false);
            if (mob.onGround() && mob.position().distanceToSqr(lockedFeet) < 36
                    && CoverEdge.clearWalk(level, mob, mob.position(), lockedFeet)) mob.edgeStep(lockedFeet);
            return;
        }
        plan.model(opponent, mob.profile().modelsOpponent() || mob.profile().spotAware()
                || mob.profile().pressures());
        // A compromised post hands this fight back to mobile manoeuvre for a
        // bounded window. The point is not to find a better tree immediately:
        // it is to stop feeding the opponent the same opening.
        boolean dynamicCover = mob.profile().spotAware() && mob.positions.dynamic(mob.tickCount);
        if (dynamicCover) {
            edge = null;
            if (hunting) {
                hunting = false;
                plan.hunting(false);
            }
        }
        // A health advantage makes waiting behind cover less valuable. This is
        // conditional on the stance, so it cannot recreate the old
        // unconditional hunter, which lost ground against every control.
        if (mob.pressureActive() && mob.stance().finishing()) {
            hunting = true;
            huntUntil = mob.tickCount + 60;
        }
        if (mob.profile().peeks() && !dynamicCover) {
            // Hunter profiles leave cover for a bounded press when the fight has
            // gone too long without landing a hit, then return to peeking.
            boolean hunt = hunting;
            if (mob.profile().hunts() && !hunt && mob.tickCount >= nextHunt
                    && mob.tickCount - lastLandedHit > 110) {
                hunt = true;
                huntUntil = mob.tickCount + 70;
            }
            if (hunt && mob.tickCount >= huntUntil) {
                hunt = false;
                nextHunt = mob.tickCount + 120;
            }
            hunting = hunt;
            plan.hunting(hunt);
            if (!hunt) {
                if (edge == null) edge = new EdgePlan();
                if (edge.tick(level, mob, sight, plan, opponent)) return;
            } else {
                edge = null;
            }
        } else if (hunting) {
            hunting = false;
            plan.hunting(false);
        }
        boolean run = plan.tick(level, mob, sight, mob.tickCount < repositionUntil, Math.max(0, nextDraw - mob.tickCount));
        if (visible && canSwitch && plan.wantsMelee() && mob.inventory().equip(Items.IRON_SWORD)) {
            melee(level, target, true);
        } else if (mob.isSprinting() != run) {
            mob.setSprinting(run);
        }
    }

    private void melee(ServerLevel level, LivingEntity target, boolean switched) {
        edge = null;
        int now = mob.tickCount;
        if (switched) {
            mob.getNavigation().stop();
            nextSwing = Math.max(nextSwing, now + 1);
            nextChase = now;
            chaseUntil = now + 24;
        }
        if (mob.isWithinMeleeAttackRange(target)) {
            mob.getNavigation().stop();
            mob.setSprinting(false);
            if (now >= nextSwing) {
                mob.swingForAttack(InteractionHand.MAIN_HAND);
                if (mob.doHurtTarget(level, target)) mob.meleeHits++;
                nextSwing = now + 20;
                nextDraw = now + 6;
                chaseUntil = now + 24;
            }
        } else {
            mob.setSprinting(true);
            if (now >= nextChase && SpatialIndex.of(level).requestWalk()) {
                nextChase = now + 5;
                mob.getNavigation().moveTo(target, 1);
            }
        }
    }

    private void withdraw(ServerLevel level) {
        if (mob.isUsingItem()) mob.stopUsingItem();
        engagement.checkImpact(mob, sight);
        mob.getLookControl().setLookAt(engagement.danger());
        boolean run = plan.withdraw(level, mob, engagement);
        if (mob.isSprinting() != run) mob.setSprinting(run);
    }

    @Override
    public void stop() {
        descent.cancel(mob);
        maneuver = null;
        lockedAim = null;
        edge = null;
        hunting = false;
        lastLandedHit = 0;
        nextHunt = 0;
        huntUntil = 0;
        mob.stopUsingItem();
        if (!mob.inventory().equip(Items.BOW)) mob.inventory().equip(Items.IRON_SWORD);
        mob.setTarget(null);
        mob.getNavigation().stop();
        mob.getMoveControl().setWait();
        mob.setSprinting(false);
        plan.reset();
        engagement.start();
        sight = new SightHistory();
    }
}
