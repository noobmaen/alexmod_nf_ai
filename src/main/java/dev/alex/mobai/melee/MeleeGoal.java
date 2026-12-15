package dev.alex.mobai.melee;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.Duelist;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.tactical.BodySight;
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
    private static final TargetingConditions RANGE = TargetingConditions.forCombat().range(96).ignoreLineOfSight();
    private final Melee mob;
    private int nextScan;
    private int nextAttack;
    private int nextCover;
    private BlockPos cover;
    private EdgeApproach approach;
    private RaiderApproach raider;
    private TacticalApproach tactical;
    private MeleeDodge dodge;
    private int strafeSign = 1;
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
        return mob.getTarget() != null ? validTarget(mob.getTarget())
                : mob.profile().plans() && mob.approachHint() != null;
    }

    private boolean validTarget(LivingEntity target) {
        if (target == null || target == mob || !target.isAlive() || target.level() != mob.level()
                || mob.isAlliedTo(target)) return false;
        if (mob.bout() == 0) return target instanceof Player player && !player.isCreative() && !player.isSpectator();
        return target instanceof Duelist other && other.bout() == mob.bout();
    }

    private boolean sees(LivingEntity target) {
        ServerLevel level = (ServerLevel) mob.level();
        return mob.profile().tactical() ? RANGE.test(level, mob, target)
                && BodySight.visible(level, mob, mob.getEyePosition(), target) != null
                : SIGHT.test(level, mob, target);
    }

    private void scan() {
        nextScan = mob.tickCount + 8 + mob.getRandom().nextInt(4);
        LivingEntity current = mob.getTarget();
        LivingEntity best = validTarget(current) ? current : null;
        if (best == null && !mob.profile().tactical() && mob.lastAttacker() != null
                && mob.tickCount - mob.lastAttackerAt() < 100
                && validTarget(mob.lastAttacker())) {
            best = mob.lastAttacker();
        }
        boolean lost = best == null || current == null || (mob.profile() == MeleeProfile.EDGE || mob.profile().plans())
                && !sees(current);
        double score = lost ? Double.MAX_VALUE : mob.distanceToSqr(current) * 0.7;
        if (mob.bout() == 0) {
            for (Player candidate : mob.level().players()) {
                if (candidate == current || candidate.isCreative()) continue;
                if (!sees(candidate)) continue;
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
                if (!sees(candidate)) continue;
                double distance = mob.distanceToSqr(candidate);
                if (distance < score) {
                    best = candidate;
                    score = distance;
                }
            }
        }
        if (current != best) {
            approach = null;
            tactical = null;
            if (raider != null) raider.reset();
        }
        mob.setTarget(best);
    }

    @Override
    public void tick() {
        // canUse() isn't called while this goal runs on a last sighting or hint.
        if (mob.profile().plans() && mob.tickCount >= nextScan) scan();
        if (mob.profile().tactical() && tactical == null) tactical = new TacticalApproach();
        LivingEntity target = mob.getTarget();
        if (target == null && mob.profile().plans() && mob.approachHint() != null) {
            mob.targetVisible = false;
            if (tactical != null) {
                tactical.tick((ServerLevel) mob.level(), mob, mob.tickCount);
                return;
            }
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
        boolean visible = edge || plans ? sees(target) : mob.hasLineOfSight(target);
        if (!visible && tactical == null && mob.tickCount - mob.lastHurtByTarget < 25
                && mob.distanceToSqr(target) < 9.0
                && PositionQuery.clearSight(level, mob, mob.getEyePosition(),
                        target.getBoundingBox().getCenter())) {
            visible = true;
        }
        mob.targetVisible = visible;
        if (!edge && !plans || visible) mob.getLookControl().setLookAt(target, 45, 30);
        if (edge) {
            if (approach == null) approach = new EdgeApproach();
            if (visible) approach.observe(target, mob.tickCount);
        } else if (tactical != null) {
            if (visible) {
                mob.clearApproachHint();
                tactical.observe(target, mob.tickCount);
            }
        } else if (plans && raider == null) {
            raider = new RaiderApproach();
        }

        if (mob.armored && visible && mob.distanceToSqr(target) < 5 * 5) mob.inventory().equip(Items.DIAMOND_SWORD);
        if (visible && mob.isWithinMeleeAttackRange(target)) {
            if (tactical != null) tactical.contact(mob);
            if (edge) approach.contact();
            if (raider != null) raider.contact();
            if (!mob.armored) mob.inventory().equip(Items.IRON_SWORD);
            mob.getNavigation().stop();
            boolean proFighter = mob.armored || mob.profile().plans();
            mob.setSprinting(proFighter);
            if (mob.tickCount >= nextAttack) {
                // A moving opponent may already be out of reach by the time
                // we land. Tactical profiles take the first contact immediately.
                if (tactical == null && proFighter && mob.onGround() && mob.distanceToSqr(target) > 2.0 * 2.0
                        && mob.tickCount >= nextJumpAttack) {
                    // Player-style jump attack: leave the ground, then swing on
                    // the fall.
                    mob.getJumpControl().jump();
                    nextJumpAttack = mob.tickCount + 18;
                    nextAttack = mob.tickCount + 6;
                    return;
                }
                mob.swingForAttack(InteractionHand.MAIN_HAND);
                mob.doHurtTarget(level, target);
                nextAttack = mob.tickCount + (mob.armored ? Melee.ARMORED_COOLDOWN : 20);
            } else if (proFighter) {
                // Continuous orbit instead of one-tick forced steps: keep
                // pressure at our reach without stopping or reversing between
                // attacks. Only change sides when the current arc is blocked.
                Vec3 toTarget = target.position().subtract(mob.position()).horizontal();
                if (toTarget.lengthSqr() > 0.01) {
                    Vec3 forward = toTarget.normalize();
                    double distance = toTarget.length();
                    double radial = distance > 2.15 ? 0.35 : distance < 1.55 ? -0.3 : 0.0;
                    Vec3 step = orbitStep(mob, forward, radial, strafeSign);
                    if (!CoverEdge.clearWalk(level, mob, mob.position(), step)) {
                        strafeSign = -strafeSign;
                        step = orbitStep(mob, forward, radial, strafeSign);
                        if (!CoverEdge.clearWalk(level, mob, mob.position(), step)) return;
                    }
                    mob.forcedStep(step);
                }
            }
            return;
        }

        if (dodge == null) dodge = new MeleeDodge();
        if (tactical != null) {
            tactical.tick(level, mob, mob.tickCount);
            dodge.tick(level, mob, mob.tickCount);
            return;
        } else if (plans) {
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

    private static Vec3 orbitStep(Melee mob, Vec3 forward, double radial, int sign) {
        Vec3 side = new Vec3(-forward.z, 0, forward.x).scale(0.42 * sign);
        return mob.position().add(side).add(forward.scale(radial));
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
        nextJumpAttack = 0;
        cover = null;
        approach = null;
        tactical = null;
        mob.coveredRoute = false;
        if (raider != null) raider.reset();
        if (dodge != null) dodge.reset();
    }
}
