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
    private FalconPlan falcon;
    private int swordSince;
    private boolean maneuvering;
    private Vec3 lockedAim;
    private Vec3 lockedFeet;
    private final Engagement engagement = new Engagement();
    private final OpponentModel opponent = new OpponentModel();
    private SightHistory sight = new SightHistory();
    private int nextScan;
    private int nextDraw;
    private int nextWeak;
    private int retreatUntil;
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
            falcon = mob.profile().falcon() ? new FalconPlan() : null;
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
            if (falcon != null) falcon.observe(target, mob.tickCount);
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
        if (!crossing && (falcon == null || !falcon.active()) && eat(level, visible)) return;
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
        if (visible && mob.profile().weak() && mob.isUsingItem()) tryWeakShot(level, target);
        boolean sword = mob.getMainHandItem().is(Items.IRON_SWORD);
        chooseAction(level, target, visible);
        if (!sword && mob.getMainHandItem().is(Items.IRON_SWORD)) {
            mob.metrics().swordSwitches++;
            swordSince = mob.tickCount;
        } else if (sword && mob.getMainHandItem().is(Items.BOW)) {
            mob.metrics().bowReturns++;
            if (mob.tickCount - swordSince < 6) mob.metrics().quickReturns++;
        }
        boolean poised = mob.profile().shootsRushers() && !visible
                && sight.unseen <= mob.profile().rusherPoiseTicks()
                && mob.exchanges.rushesMelee() && mob.getNavigation().isDone();
        if (!visible && !poised && (falcon == null || !falcon.active()) && !(maneuver != null && maneuver.escaping())
                && descent.redirect(level, mob, sight.lastSeen)) {
            edge = null;
            plan.reset();
            mob.stopUsingItem();
            mob.setSprinting(true);
        }
        if (mob.bout() != 0) mob.planNanos += System.nanoTime() - start;
        if (!mob.getMainHandItem().is(Items.BOW) || falcon != null && falcon.active()) return;
        if (mob.isSprinting() || edge != null && !edge.canDraw()
                || mob.getEyePosition().distanceToSqr(sight.lastSeen) > 76 * 76) {
            if (mob.isUsingItem()) mob.stopUsingItem();
            return;
        }
        if (mob.tickCount < nextDraw) return;
        if (!mob.isUsingItem()) {
            mob.startUsingItem(InteractionHand.MAIN_HAND);
        } else if (visible && mob.getTicksUsingItem() >= 20) {
            if (falcon != null && falcon.waitingForGuard(mob.tickCount)) return;
            // The arc may clear for only one tick near the top of a jump.
            boolean jumping = maneuvering && maneuver.jumpPeeking(mob.tickCount);
            if (!jumping && mob.tickCount < nextAttempt) return;
            boolean peek = edge != null && edge.peeking();
            // Confirm the lane before trading with an armored archer. The
            // first glimpse after an occlusion gives us no travel estimate.
            if (!peek && sight.exposed < 2 && (!mob.profile().prime() || mob.exchanges.armoredArcher())) return;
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

    /**
     * Release a genuine player partial shot only when waiting for a full draw
     * would surrender a tactically useful shot. The ordinary launch path still
     * handles speed, spread, damage, ammunition and bow durability.
     */
    private boolean tryWeakShot(ServerLevel level, LivingEntity target) {
        int now = mob.tickCount;
        if (now < nextWeak) return false;
        int charge = mob.getTicksUsingItem();
        if (charge < 3 || charge >= 20) return false;
        RangerBow.Partial shot = RangerBow.partial(level, mob, target, sight.motion, lockedAim);
        if (shot == null) return false;
        // A player's one-degree spread and the target's future motion make a
        // partial shot too speculative at long range or against a mover. Keep
        // those for full draws.
        if (shot.distance() > 15.0 || shot.flightTicks() > 19) return false;
        if (Math.tan(0.0173) * shot.distance() > 0.28) return false;
        // Damage immunity would swallow the arrow (or replace a stronger hit
        // with a weaker one), wasting both the charge and the opportunity.
        if (target.getInvulnerableTime() > shot.flightTicks() + 1) return false;
        String trigger = weakTrigger(level, target, shot, now);
        if (trigger == null) return false;
        // A one- or two-tick saving is not worth losing full-charge speed and
        // the critical roll. Only a guaranteed kill or immediate contact wins.
        if (20 - charge <= 2 && !trigger.equals("lethal")) return false;
        if (!RangerBow.launch(level, mob, shot)) return false;
        boolean peek = edge != null && edge.peeking();
        if (maneuver != null && !trigger.equals("escape")) maneuver.released(mob);
        mob.exchanges.weakShot(mob, trigger, charge);
        plan.released();
        repositionUntil = 0;
        mob.stopUsingItem();
        nextDraw = now + 6;
        nextWeak = now + 30;
        if (peek) edge.released(level, mob, sight);
        if (trigger.equals("escape")) beginRetreat(level, target);
        return true;
    }

    /** A partial escape shot is followed by a short sprint away, otherwise
     * firing while giving ground would not actually create any distance. */
    private void beginRetreat(ServerLevel level, LivingEntity target) {
        Vec3 away = mob.position().subtract(target.position()).horizontal();
        if (away.lengthSqr() < 0.01) return;
        away = away.normalize();
        for (int distance = 9; distance >= 5; distance--) {
            Vec3 point = mob.position().add(away.scale(distance));
            BlockPos destination = BlockPos.containing(point);
            if (!PositionQuery.canStand(level, mob, destination)
                    || !CoverEdge.clearWalk(level, mob, mob.position(), Vec3.atBottomCenterOf(destination))) continue;
            if (plan.escape(mob, destination, sight.lastSeen)) retreatUntil = mob.tickCount + 12;
            return;
        }
    }

    private String weakTrigger(ServerLevel level, LivingEntity target, RangerBow.Partial shot, int now) {
        if (target.isBlocking()) return null;
        RangerProfile profile = mob.profile();
        double travel = sight.motion.length() * shot.flightTicks();
        double gap = Math.sqrt(mob.distanceToSqr(target));
        double closing = closingSpeed(target);
        double contact = contactTicks(gap, closing);
        double damage = RangerBow.estimatedDamage(target, shot.impactSpeed());
        int remaining = 20 - shot.charge();
        boolean eating = target.isUsingItem() && !target.getUseItem().is(Items.BOW);
        // A finisher is worth an earlier release whenever this shot alone kills.
        if (profile.weakLethal() && damage >= target.getHealth()
                && shot.distance() <= 12 && shot.flightTicks() <= 10
                && travel <= (eating ? 1.2 : 0.8)) {
            return "lethal";
        }
        if (profile.weakEvade() && profile.dodges() && shot.power() >= 0.4F && shot.distance() <= 11
                && shot.flightTicks() <= 10 && travel <= 1.0) {
            double incoming = RangerPlan.incomingHitTicks(level, mob);
            if (incoming >= 3 && incoming <= 9 && shot.flightTicks() + 1 < incoming) return "evade";
        }
        // Melee combo break: the arrow must land before the next swing and
        // waiting for a full draw must cost the chance to create space.
        if (profile.weakEscape() && !target.isUsingItem()
                && gap >= 2.8 && gap <= 7.5 && shot.flightTicks() <= 8
                && travel <= Math.min(1.4, 0.22 * shot.flightTicks() + 0.15)
                && damage > 0.5 && (mob.exchanges.rushesMelee() || closing >= 0.10)
                && contact > shot.flightTicks() + 1 && contact < remaining + 4) {
            return "escape";
        }
        // A true last chance before the current cover/opening disappears. Never
        // spend a near-complete draw when a full shot could still get out.
        if (profile.weakWindow() && remaining >= 5 && shot.power() <= 0.85F
                && shot.distance() <= 12 && shot.flightTicks() <= 10
                && shot.flightTicks() <= remaining + 2 && travel <= 0.8) {
            boolean closingEdge = edge != null && edge.peeking()
                    && now + remaining >= edge.deadline() + 3;
            int horizon = remaining + 2;
            boolean losingSight = sight.motion.lengthSqr() > 0.0004
                    && !PositionQuery.clearSight(level, mob, mob.getEyePosition(),
                            target.getEyePosition().add(sight.motion.scale(horizon)));
            if (closingEdge || losingSight) return "window";
        }
        // Ranged tempo shot that interrupts a sprinting approach while the
        // target is still outside melee reach, but a full draw would be late.
        if (profile.weakKnockback() && !target.isUsingItem()
                && gap >= 4.0 && gap <= 11.5 && shot.flightTicks() <= 9
                && travel <= 1.4 && damage > 0.5
                && (target.isSprinting() || mob.exchanges.rushesMelee()) && closing >= 0.08
                && contact > shot.flightTicks() + 1 && contact < remaining + 5
                && (wounded() || contact < remaining + 2)) {
            return "knockback";
        }
        return null;
    }

    private double closingSpeed(LivingEntity target) {
        Vec3 toward = mob.position().subtract(target.position()).horizontal();
        if (toward.lengthSqr() < 0.01) return 0;
        return Math.max(0, sight.motion.horizontal().dot(toward.normalize()));
    }

    private static double contactTicks(double gap, double closing) {
        return Math.max(0, gap - 2.5) / Math.max(0.08, closing);
    }

    /** Partial shots are for escaping pressure when another hit could be fatal. */
    private boolean wounded() {
        return mob.getHealth() <= mob.getMaxHealth() * 0.45F;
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

    /** A pursuit owns movement before a cover maneuver can re-equip the bow. */
    private boolean takeOpening(ServerLevel level, LivingEntity target, boolean sword, boolean noBow) {
        if (mob.inventory().find(Items.IRON_SWORD) < 0) {
            falcon.disengage(mob);
            return false;
        }
        boolean pursuing = falcon.active();
        var action = falcon.choose(mob, target, nextSwing, nextDraw, noBow);
        if (action == FalconPlan.Action.RANGED) return false;
        edge = null;
        if (action == FalconPlan.Action.FINISH_DRAW) {
            mob.exchanges.action = "finish_draw";
            falcon.space(level, mob, nextSwing);
            return true;
        }
        if (!pursuing) {
            mob.stopUsingItem();
            plan.reset();
            maneuver = new ManeuverPlan();
        }
        if (!sword && (noBow || action == FalconPlan.Action.CONTACT || falcon.reveal(mob))) {
            mob.inventory().equip(Items.IRON_SWORD);
            nextSwing = Math.max(nextSwing, mob.tickCount + 1);
        }
        maneuvering = false;
        if (action == FalconPlan.Action.CONTACT) {
            mob.exchanges.action = "counter";
            if (mob.tickCount >= nextSwing && target.damageCooldownTime <= 10 && swing(level, target)) {
                falcon.hit(mob);
            }
            falcon.space(level, mob, nextSwing);
        } else {
            falcon.pursue(level, mob, opponent, nextSwing);
        }
        return true;
    }

    private void chooseAction(ServerLevel level, LivingEntity target, boolean visible) {
        if (mob.tickCount < retreatUntil) {
            edge = null;
            mob.setSprinting(true);
            return;
        }
        boolean sword = mob.getMainHandItem().is(Items.IRON_SWORD);
        double gap = visible ? mob.distanceToSqr(target) : Double.POSITIVE_INFINITY;
        boolean noBow = mob.inventory().find(Items.BOW) < 0;
        if (falcon != null && takeOpening(level, target, sword, noBow)) return;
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
        if (falcon == null && visible && (canSwitch && engage || noBow) && mob.inventory().equip(Items.IRON_SWORD)) {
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
        if (falcon == null && visible && canSwitch && plan.wantsMelee() && mob.inventory().equip(Items.IRON_SWORD)) {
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
                swing(level, target);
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

    private boolean swing(ServerLevel level, LivingEntity target) {
        mob.swingForAttack(InteractionHand.MAIN_HAND);
        boolean hit = mob.doHurtTarget(level, target);
        if (hit) mob.meleeHits++;
        nextSwing = mob.tickCount + Ranger.MELEE_COOLDOWN;
        nextDraw = mob.tickCount + 6;
        return hit;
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
        falcon = null;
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
