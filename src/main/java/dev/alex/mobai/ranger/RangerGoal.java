package dev.alex.mobai.ranger;

import java.util.EnumSet;
import dev.alex.mobai.ai.Duelist;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

/** One owner for movement, sight memory and item use, updated before vanilla navigation. */
final class RangerGoal extends Goal {
    private static final TargetingConditions SIGHT = TargetingConditions.forCombat().range(Ranger.SIGHT);
    private final Ranger mob;
    private final RangerPlan plan = new RangerPlan();
    private final Engagement engagement = new Engagement();
    private SightHistory sight = new SightHistory();
    private int nextScan;
    private int nextDraw;
    private int nextAttempt;
    private int repositionUntil;

    RangerGoal(Ranger mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.TARGET));
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public boolean canUse() {
        if (!mob.hasHome()) mob.setHomeTo(mob.blockPosition(), 48);
        if (!mob.getMainHandItem().is(Items.BOW)) return false;
        engagement.checkImpact(mob, sight);
        if (engagement.intent() != Engagement.Intent.FIGHT) return true;
        if (mob.tickCount < nextScan) return false;
        scan(getServerLevel(mob), null);
        return validTarget(mob.getTarget());
    }

    @Override
    public boolean canContinueToUse() {
        if (engagement.intent() != Engagement.Intent.FIGHT) return !engagement.finished(mob);
        return mob.getMainHandItem().is(Items.BOW) && validTarget(mob.getTarget());
    }

    private boolean validTarget(LivingEntity target) {
        if (target == null || target == mob || !target.isAlive() || target.level() != mob.level()
                || mob.isAlliedTo(target)) return false;
        if (mob.bout() == 0) return target instanceof Player;
        return target instanceof Duelist other && other.bout() == mob.bout();
    }

    private void scan(ServerLevel level, LivingEntity current) {
        nextScan = mob.tickCount + 8 + mob.getRandom().nextInt(4);
        LivingEntity best = current;
        // Stick to the current opponent unless a much closer one shows up or sight was lost.
        double score = current == null || sight.unseen > 0 ? Double.MAX_VALUE : mob.distanceToSqr(current) * 0.6;
        if (mob.bout() == 0) {
            for (Player candidate : level.players()) {
                if (candidate == current || candidate.isCreative() || !SIGHT.test(level, mob, candidate)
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
                if (!SIGHT.test(level, mob, candidate) || !engagement.accepts(mob, candidate.getEyePosition())) continue;
                double distance = mob.distanceToSqr(candidate);
                if (distance < score) {
                    best = candidate;
                    score = distance;
                }
            }
        }
        if (best != current) {
            mob.setTarget(best);
            engagement.start();
            sight = new SightHistory();
            plan.reset();
            repositionUntil = 0;
        }
    }

    @Override
    public void tick() {
        if (!canContinueToUse()) return;
        ServerLevel level = getServerLevel(mob);
        if (mob.tickCount >= nextScan) scan(level, mob.getTarget());
        LivingEntity target = mob.getTarget();
        if (!validTarget(target)) {
            if (engagement.intent() != Engagement.Intent.FIGHT) withdraw(level);
            return;
        }
        boolean visible = SIGHT.test(level, mob, target);
        if (visible) sight.observe(level, mob, target, target.getBoundingBox().getCenter());
        else sight.loseSight(level, mob);
        if (!mob.profile().advances()) {
            engagement.assess(level, mob, sight);
            if (engagement.intent() != Engagement.Intent.FIGHT) {
                mob.setTarget(null);
                sight = new SightHistory();
                withdraw(level);
                return;
            }
        }
        if (sight.lastSeen == null) return;

        mob.getLookControl().setLookAt(sight.lastSeen.x, sight.lastSeen.y, sight.lastSeen.z, 65, 50);
        boolean run = plan.tick(level, mob, sight, mob.tickCount < repositionUntil);
        if (mob.isSprinting() != run) mob.setSprinting(run);
        if (run || mob.getEyePosition().distanceToSqr(sight.lastSeen) > 76 * 76) {
            if (mob.isUsingItem()) mob.stopUsingItem();
            return;
        }
        if (mob.tickCount < nextDraw) return;
        if (!mob.isUsingItem()) {
            mob.startUsingItem(InteractionHand.MAIN_HAND);
        } else if (visible && sight.exposed >= 2 && mob.getTicksUsingItem() >= 20 && mob.tickCount >= nextAttempt) {
            nextAttempt = mob.tickCount + 4;
            if (RangerBow.release(level, mob, target, sight.motion)) {
                repositionUntil = 0;
                mob.stopUsingItem();
                nextDraw = mob.tickCount + 6;
            } else if (!mob.profile().persistentDraw()) {
                // The old behaviour abandons the draw and sprints sideways. The
                // persistent variant keeps the bow charged and lets the normal
                // strafe open an angle for the next release attempt.
                repositionUntil = mob.tickCount + 20;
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
        mob.stopUsingItem();
        mob.setTarget(null);
        mob.getNavigation().stop();
        mob.getMoveControl().setWait();
        mob.setSprinting(false);
        plan.reset();
        engagement.start();
        sight = new SightHistory();
    }
}
