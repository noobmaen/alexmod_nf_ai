package dev.alex.mobai.melee;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.Duelist;
import dev.alex.mobai.ai.PositionQuery;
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
import net.minecraft.world.phys.Vec3;

/** Chase, sprint-jump and melee. The cover variant briefly breaks line of sight
 * first; the raider and shadow variants plan a long cover route before closing. */
final class MeleeGoal extends Goal {
    private static final TargetingConditions SIGHT = TargetingConditions.forCombat().range(96);
    private final Melee mob;
    private int nextScan;
    private int nextAttack;
    private int nextCover;
    private BlockPos cover;
    private EdgeApproach approach;
    private RaiderApproach raider;
    private MeleeDodge dodge;
    private int strafeSign = 1;
    private int nextStrafe;
    private int retreatUntil;
    private int nextJumpAttack;

    MeleeGoal(Melee mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.TARGET));
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public boolean canUse() {
        if (mob.tickCount < nextScan) return false;
        scan();
        return validTarget(mob.getTarget())
                || mob.profile().plans() && mob.approachHint() != null;
    }

    @Override
    public boolean canContinueToUse() {
        return validTarget(mob.getTarget())
                || mob.profile().plans() && mob.approachHint() != null;
    }

    private boolean validTarget(LivingEntity target) {
        if (target == null || target == mob || !target.isAlive() || target.level() != mob.level()
                || mob.isAlliedTo(target)) return false;
        if (mob.bout() == 0) return target instanceof Player player && !player.isCreative() && !player.isSpectator();
        return target instanceof Duelist other && other.bout() == mob.bout();
    }

    private void scan() {
        nextScan = mob.tickCount + 8 + mob.getRandom().nextInt(4);
        LivingEntity current = mob.getTarget();
        LivingEntity best = current;
        if (best == null && mob.lastAttacker() != null
                && mob.tickCount - mob.lastAttackerAt() < 100
                && validTarget(mob.lastAttacker())) {
            best = mob.lastAttacker();
        }
        boolean lost = current == null || mob.profile() == MeleeProfile.EDGE
                && !SIGHT.test((ServerLevel) mob.level(), mob, current);
        double score = lost ? Double.MAX_VALUE : mob.distanceToSqr(current) * 0.7;
        if (mob.bout() == 0) {
            for (Player candidate : mob.level().players()) {
                if (candidate == current || candidate.isCreative()) continue;
                if (!SIGHT.test((ServerLevel) mob.level(), mob, candidate)) continue;
                double distance = mob.distanceToSqr(candidate);
                if (distance < score) {
                    best = candidate;
                    score = distance;
                }
            }
        } else {
            for (Mob candidate : mob.level().getEntitiesOfClass(Mob.class, mob.getBoundingBox().inflate(96))) {
                if (candidate == current || candidate == mob || !(candidate instanceof Duelist other)
                        || other.bout() != mob.bout() || !candidate.isAlive()) continue;
                if (!SIGHT.test((ServerLevel) mob.level(), mob, candidate)) continue;
                double distance = mob.distanceToSqr(candidate);
                if (distance < score) {
                    best = candidate;
                    score = distance;
                }
            }
        }
        if (current != best) {
            approach = null;
            if (raider != null) raider.reset();
        }
        mob.setTarget(best);
    }

    @Override
    public void tick() {
        LivingEntity target = mob.getTarget();
        if (target == null && mob.profile().plans() && mob.approachHint() != null) {
            BlockPos hint = mob.approachHint();
            mob.shieldUp(mob.hasShield() && Vec3.atCenterOf(hint).distanceToSqr(mob.position()) > 4.5 * 4.5);
            if (raider == null) raider = new RaiderApproach();
            if (raider.tick((ServerLevel) mob.level(), mob, null, false, mob.tickCount)) return;
            return;
        }
        if (!validTarget(target)) return;
        ServerLevel level = (ServerLevel) mob.level();
        boolean plans = mob.profile().plans();
        boolean edge = mob.profile() == MeleeProfile.EDGE;
        boolean visible = edge || plans ? SIGHT.test(level, mob, target) : mob.hasLineOfSight(target);
        if (!visible && mob.tickCount - mob.lastHurtByTarget < 25
                && mob.distanceToSqr(target) < 9.0
                && PositionQuery.clearSight(level, mob, mob.getEyePosition(),
                        target.getBoundingBox().getCenter())) {
            visible = true;
        }
        mob.targetVisible = visible;
        if (!edge || visible) mob.getLookControl().setLookAt(target, 45, 30);
        if (edge) {
            if (approach == null) approach = new EdgeApproach();
            if (visible) approach.observe(target, mob.tickCount);
        } else if (plans && raider == null) {
            raider = new RaiderApproach();
        }

        if (mob.armored && visible && mob.distanceToSqr(target) < 5 * 5) mob.inventory().equip(Items.DIAMOND_SWORD);
        if (visible && mob.isWithinMeleeAttackRange(target)) {
            if (edge) approach.contact();
            if (raider != null) raider.contact();
            if (!mob.armored) mob.inventory().equip(Items.IRON_SWORD);
            mob.getNavigation().stop();
            boolean proFighter = mob.armored || mob.profile().plans();
            mob.setSprinting(proFighter);
            boolean reset = proFighter && mob.lastHurtByTarget >= 0
                    && mob.tickCount - mob.lastHurtByTarget < 7;
            if (reset) {
                Vec3 away = mob.position().subtract(target.position()).horizontal();
                if (away.lengthSqr() > 0.01) {
                    Vec3 step = mob.position().add(away.normalize().scale(0.75));
                    if (CoverEdge.clearWalk(level, mob, mob.position(), step)) mob.forcedStep(step);
                }
                return;
            }
            if (mob.tickCount >= nextAttack) {
                if (proFighter && mob.onGround() && mob.distanceToSqr(target) > 2.0 * 2.0
                        && mob.tickCount >= nextJumpAttack) {
                    // Player-style jump attack: leave the ground, then swing on
                    // the fall for the critical-hit multiplier.
                    mob.getJumpControl().jump();
                    nextJumpAttack = mob.tickCount + 18;
                    nextAttack = mob.tickCount + 6;
                    return;
                }
                mob.swingForAttack(InteractionHand.MAIN_HAND);
                mob.doHurtTarget(level, target);
                nextAttack = mob.tickCount + (mob.armored ? 13 : 20);
                if (proFighter) retreatUntil = mob.tickCount + 4;
            } else if (proFighter && mob.tickCount < retreatUntil) {
                // Reset the melee trade after a swing: step back out of the
                // defender's counter-reach, then re-enter on our own timing.
                Vec3 away = mob.position().subtract(target.position()).horizontal();
                if (away.lengthSqr() > 0.01) {
                    Vec3 step = mob.position().add(away.normalize().scale(0.8));
                    if (CoverEdge.clearWalk(level, mob, mob.position(), step)) mob.forcedStep(step);
                }
            } else if (proFighter && mob.tickCount >= nextStrafe) {
                nextStrafe = mob.tickCount + 3;
                strafeSign = -strafeSign;
                Vec3 side = target.position().subtract(mob.position()).horizontal();
                if (side.lengthSqr() > 0.01) {
                    Vec3 forward = side.normalize();
                    side = new Vec3(-forward.z, 0, forward.x).scale(0.5 * strafeSign)
                            .add(forward.scale(0.16));
                    Vec3 step = mob.position().add(side);
                    if (CoverEdge.clearWalk(level, mob, mob.position(), step)) mob.forcedStep(step);
                }
            }
            return;
        }

        if (dodge == null) dodge = new MeleeDodge();
        if (plans) {
            if (raider == null) raider = new RaiderApproach();
            boolean routed = raider.tick(level, mob, target, visible, mob.tickCount);
            // Let the route advance even while an arrow dodge overrides this
            // tick's steering. Dodging in place must not starve the approach.
            if (dodge.tick(level, mob, mob.tickCount)) return;
            if (routed) return;
        } else {
            if (dodge.tick(level, mob, mob.tickCount)) return;
            if (edge) {
                approach.tick(level, mob);
                return;
            }
        }

        mob.setSprinting(true);
        if (!plans && mob.profile().usesCover() && mob.distanceTo(target) > 10) {
            if (mob.tickCount >= nextCover) {
                cover = findCover(level, target);
                nextCover = mob.tickCount + 20;
            }
            if (cover != null && mob.position().distanceToSqr(Vec3.atBottomCenterOf(cover)) > 4) {
                if (mob.getNavigation().isDone() || mob.tickCount % 20 == 0) {
                    mob.getNavigation().moveTo(cover.getX() + 0.5, cover.getY(), cover.getZ() + 0.5, 1.2);
                }
                return;
            }
        }
        if (mob.getNavigation().isDone() || mob.tickCount % 10 == 0) {
            mob.getNavigation().moveTo(target, mob.armored ? 1 : 1.2);
        }
    }

    /** A nearby spot the target cannot see, biased toward closing the distance. */
    private BlockPos findCover(ServerLevel level, LivingEntity target) {
        Vec3 targetEye = target.getEyePosition();
        BlockPos best = null;
        double high = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 16; i++) {
            double angle = i * Math.PI / 8;
            int radius = i < 8 ? 9 : 13;
            BlockPos base = target.blockPosition().offset(
                    (int) Math.round(Math.cos(angle) * radius), 0, (int) Math.round(Math.sin(angle) * radius));
            for (int dy : new int[]{0, 1, -1, 2, -2}) {
                BlockPos pos = base.above(dy);
                if (!mob.isWithinHome(pos) || !PositionQuery.canStand(level, mob, pos)) continue;
                Vec3 eye = Vec3.atBottomCenterOf(pos).add(0, mob.getEyeHeight(), 0);
                if (PositionQuery.clearSight(level, mob, targetEye, eye)) continue;
                double score = -Vec3.atBottomCenterOf(pos).distanceToSqr(target.position())
                        - 0.02 * Vec3.atBottomCenterOf(pos).distanceToSqr(mob.position());
                if (score > high) {
                    high = score;
                    best = pos;
                }
                break;
            }
        }
        return best;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
        mob.setSprinting(false);
        mob.setTarget(null);
        mob.clearApproachHint();
        mob.targetVisible = false;
        mob.shieldUp(false);
        retreatUntil = 0;
        nextJumpAttack = 0;
        cover = null;
        approach = null;
        if (raider != null) raider.reset();
        if (dodge != null) dodge.reset();
    }
}
