package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CombatRange;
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
    private static final TargetingConditions SIGHT_RANGE = TargetingConditions.forCombat().range(Ranger.SIGHT)
            .ignoreLineOfSight();
    private final Ranger mob;
    private final RangerPlan plan = new RangerPlan();
    private final BlindDescent descent = new BlindDescent();
    private EdgePlan edge;
    private ManeuverPlan maneuver;
    private FalconPlan falcon;
    private MerlinPlan merlin;
    private SlipPlan earlySlip;
    private int swordSince;
    private boolean maneuvering;
    private Vec3 lockedAim;
    private Vec3 lockedFeet;
    private final Engagement engagement = new Engagement();
    private LivingEntity tracked;
    private OpponentModel opponent;
    private SightHistory sight = new SightHistory();
    private int nextScan;
    private int nextDraw;
    private int nextWeak;
    private int nextAttempt;
    private int repositionUntil;
    private int nextSwing;
    private int nextChase;
    private int chaseUntil;
    private int retryMelee;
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
        return hungry && mob.tickCount >= retryMeal && mob.inventory().find(Items.BREAD) >= 0;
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
            if (!visible || mob.distanceToSqr(mob.getTarget()) >= 8 * 8) {
                if (edge != null) {
                    if (!edge.tuck(level, mob, sight)) edge = null;
                    else if (mob.profile().has(RangerProfile.Trait.FOOTWORK)) return true;
                }
                moveDuringMeal(level, mob);
                return true;
            }
            mob.stopUsingItem();
            retryMeal = mob.tickCount + 40;
            edge = null;
            return false;
        }
        if (!needsMeal()) return false;
        if (merlin != null && merlin.deferMeal(mob, sight)) return false;
        // A meaningful lead is worth more than a non-urgent loaf. Keep eating
        // when food is low enough to stop sprinting or regeneration.
        if (mob.pressureActive() && mob.stance().pressuring()
                && mob.getFoodData().getFoodLevel() > 10) return false;
        if (visible && (mob.distanceToSqr(mob.getTarget()) < 32 * 32
                || mob.isUsingItem() && mob.getTicksUsingItem() >= 12)) return false;
        if (!mob.inventory().equip(Items.BREAD)) return false;
        mob.strongpoint.stop(mob);
        if (merlin != null) merlin.cancel(mob);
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
            mob.strongpoint.stop(mob);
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
        nextScan = mob.tickCount + (current == null && mob.profile().has(RangerProfile.Trait.OBSERVATIONS)
                ? 3 : 8 + mob.getRandom().nextInt(4));
        LivingEntity best = current;
        // Stick to the current opponent unless a much closer one shows up or sight was lost.
        double score = current == null || current != tracked || sight.unseen > 0 || sight.lastSeen == null
                ? Double.MAX_VALUE : mob.position().distanceToSqr(sight.belief.feet()) * 0.6;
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
        if (best != current) mob.setTarget(best);
    }

    /** Also covers targets assigned outside scan(), e.g. by another mod. */
    private void beginEncounter(LivingEntity target) {
        if (tracked != null) mob.strongpoint.clear(mob);
        if (merlin != null) merlin.cancel(mob);
        descent.cancel(mob);
        tracked = target;
        engagement.start();
        // Keep bout totals (including the opening survey); forget tactical evidence.
        mob.exchanges = new ExchangeMemory(mob.metrics());
        sight = mob.exchanges.sight;
        opponent = mob.exchanges.opponent;
        plan.reset();
        plan.model(opponent, mob.profile());
        edge = null;
        repositionUntil = 0;
        chaseUntil = 0;
        retryMelee = 0;
        restUntil = 0;
        huntUntil = 0;
        hunting = false;
        maneuver = mob.profile().adaptiveMovement() ? new ManeuverPlan() : null;
        falcon = mob.profile().falcon() ? new FalconPlan(sight) : null;
        merlin = mob.profile().has(RangerProfile.Trait.PREDICTION) ? new MerlinPlan(mob.profile()) : null;
        earlySlip = mob.profile().has(RangerProfile.Trait.EARLY_SLIP) ? new SlipPlan() : null;
        maneuvering = false;
        lockedAim = null;
        lockedFeet = mob.position();
        mob.positions.reset();
        mob.stance().reset();
        mob.pressureTicks = 0;
        mob.finishTicks = 0;
        mob.recoverTicks = 0;
        mob.targetRecovered = false;
        mob.pressureBlocked = false;
        pressureBlockedUntil = 0;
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
        if (target != tracked) beginEncounter(target);
        boolean visible = mob.exchanges.observe(level, mob, target);
        if (visible) descent.cancel(mob);
        if (merlin != null) merlin.observe(mob, sight);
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
        engagement.assess(level, mob, sight);
        if (engagement.intent() != Engagement.Intent.FIGHT) {
            mob.strongpoint.clear(mob);
            if (merlin != null) merlin.cancel(mob);
            descent.cancel(mob);
            mob.setTarget(null);
            tracked = null;
            sight = new SightHistory();
            withdraw(level);
            return;
        }
        if (crossing || sight.lastSeen == null) return;

        if (mob.charge() >= 20) {
            if (visible) mob.metrics().readyVisibleTicks++;
            else mob.metrics().readyBlindTicks++;
        }

        Vec3 look = sight.lastSeen;
        // A camper keeps watching the opening where the opponent habitually
        // appears, rather than the empty point where it vanished.
        if (!visible && mob.profile().camping()) {
            Vec3 habitual = opponent.habitual(mob.tickCount);
            if (habitual != null) look = habitual;
        }
        mob.getLookControl().setLookAt(look.x, look.y, look.z, 65, 50);
        long start = mob.bout() == 0 ? 0 : System.nanoTime();
        if (visible && mob.profile().has(RangerProfile.Trait.PARTIAL) && mob.isUsingItem()) tryWeakShot(level, target);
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
                && sight.unseen <= SightHistory.RUSH_MEMORY
                && mob.exchanges.rushesMelee() && mob.getNavigation().isDone();
        if (!visible && !poised && !mob.strongpoint.active() && (falcon == null || !falcon.active())
                && !(maneuver != null && maneuver.escaping())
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
            boolean fresh = mob.profile().has(RangerProfile.Trait.KEEP_DRAW) && sight.exposed <= 2;
            if (!jumping && !fresh && mob.tickCount < nextAttempt) return;
            boolean peek = edge != null && edge.peeking();
            // Confirm the lane before trading with an armored archer. The
            // first glimpse after an occlusion gives us no travel estimate.
            if (!peek && sight.exposed < 2 && (!mob.profile().prime() || mob.exchanges.armoredArcher())) return;
            nextAttempt = mob.tickCount + (peek || jumping ? 1 : 4);
            Vec3 lead = merlin == null ? sight.motion : merlin.aim(mob, sight);
            if (RangerBow.release(level, mob, target, lead, lockedAim)) {
                if (mob.strongpoint.active()) mob.metrics().postShots++;
                if (lead.distanceToSqr(sight.motion) > 0.0001) mob.metrics().learnedSwitches++;
                if (merlin != null) merlin.released(mob, sight);
                if (maneuver != null) maneuver.released(mob);
                mob.exchanges.shot(mob);
                repositionUntil = 0;
                mob.stopUsingItem();
                nextDraw = mob.tickCount + 6;
                if (merlin != null && !peek) nextDraw += merlin.extraRecovery(mob, sight, opponent);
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
        // Damage immunity would swallow the arrow (or replace a stronger hit
        // with a weaker one), wasting both the charge and the opportunity.
        if (target.getInvulnerableTime() > shot.flightTicks() + 1) return false;
        boolean eating = target.isUsingItem() && !target.getUseItem().is(Items.BOW);
        if (target.isBlocking() || RangerBow.estimatedDamage(target, shot.impactSpeed()) < target.getHealth()
                || shot.distance() > 12 || shot.flightTicks() > 10
                || sight.motion.length() * shot.flightTicks() > (eating ? 1.2 : 0.8)) return false;
        if (!RangerBow.launch(level, mob, shot)) return false;
        boolean peek = edge != null && edge.peeking();
        if (maneuver != null) maneuver.released(mob);
        mob.exchanges.weakShot(mob, charge);
        repositionUntil = 0;
        mob.stopUsingItem();
        nextDraw = now + 6;
        nextWeak = now + 30;
        if (peek) edge.released(level, mob, sight);
        return true;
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
        boolean pursuing = falcon.active();
        var action = mob.inventory().find(Items.IRON_SWORD) < 0 ? falcon.disengage(mob)
                : falcon.choose(mob, target.getHealth(), nextSwing, nextDraw, noBow);
        boolean opening = action == FalconPlan.Action.OPENING;
        boolean discretionary = !pursuing && !noBow && (opening || action == FalconPlan.Action.RANGED)
                && !maneuver.committed(mob.tickCount);
        if (mob.profile().has(RangerProfile.Trait.DEFEND_POST)) {
            if (discretionary && (edge == null || !edge.active())
                    && mob.strongpoint.combat(level, mob, sight, nextDraw)) {
                merlin.cancel(mob);
                mob.inventory().equip(Items.BOW);
                edge = null;
                return true;
            }
            mob.strongpoint.stop(mob);
        }
        if (merlin != null) {
            if (discretionary && (edge == null || !edge.active() || mob.exchanges.stalled())) {
                if (merlin.tick(level, mob, sight, opponent, plan, nextDraw, nextSwing, target.getHealth(), opening)) {
                    edge = null;
                    return true;
                }
                if (opening && !merlin.allowPursuit()) return false;
            } else merlin.cancel(mob);
        }
        if (action == FalconPlan.Action.RANGED) return false;
        if (opening) falcon.accept(mob);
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
        boolean sword = mob.getMainHandItem().is(Items.IRON_SWORD);
        double gap = visible ? mob.distanceToSqr(target) : Double.POSITIVE_INFINITY;
        boolean noBow = mob.inventory().find(Items.BOW) < 0;
        if (falcon != null && takeOpening(level, target, sword, noBow)) return;
        // Cover approaches and flank commitments otherwise bypass TacticalPlan
        // for the whole flight. An observed crossing may interrupt either.
        if (earlySlip != null && !sword && !noBow && sight.unseen <= 10 && !maneuver.escaping()
                && !mob.exchanges.threatens(mob, sight) && !maneuver.jumpPeeking(mob.tickCount)
                && earlySlip.tick(level, mob, mob.charge(), Math.max(0, nextDraw - mob.tickCount), opponent)) {
            mob.setSprinting(earlySlip.sprint(mob.tickCount));
            mob.exchanges.action = "dodge";
            return;
        }
        // A newly reopened firing lane can vanish on the next tick. Take it
        // before a routine flank/cover reset spends an already charged bow.
        if (visible && mob.profile().has(RangerProfile.Trait.KEEP_DRAW) && mob.charge() >= 18
                && gap >= 7 * 7 && (edge == null || !edge.active()) && !maneuver.committed(mob.tickCount)
                && !mob.exchanges.obstructedRepeatedly() && !mob.exchanges.threatens(mob, sight)
                && (sight.exposed <= 3 || sight.partialTicks > 0 || mob.exchanges.stalled())
                && RangerPlan.incomingHitTicks(level, mob) > 5
                && RangerBow.preview(level, mob, mob.getEyePosition(), sight)) {
            mob.setSprinting(false);
            mob.getNavigation().stop();
            mob.exchanges.action = "hold_window";
            mob.metrics().protectedDraws++;
            return;
        }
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
                && sight.last.bow() && !mob.exchanges.rushesMelee();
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
            hunting &= mob.tickCount < huntUntil;
            plan.hunting(hunting);
            if (!hunting) {
                if (edge == null) edge = new EdgePlan();
                if (edge.tick(level, mob, sight, plan)) return;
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
        if (CombatRange.blockedByShield(mob, target)) return false;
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
        mob.strongpoint.clear(mob);
        descent.cancel(mob);
        tracked = null;
        maneuver = null;
        falcon = null;
        merlin = null;
        earlySlip = null;
        lockedAim = null;
        edge = null;
        hunting = false;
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
