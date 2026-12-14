package dev.alex.mobai.melee;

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

/** Chase, sprint-jump and melee. The cover variant briefly breaks line of sight first. */
final class MeleeGoal extends Goal {
    private static final TargetingConditions SIGHT = TargetingConditions.forCombat().range(96);
    private final Melee mob;
    private int nextScan;
    private int nextAttack;
    private int nextCover;
    private BlockPos cover;
    private EdgeApproach approach;

    MeleeGoal(Melee mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.TARGET));
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public boolean canUse() {
        if (mob.tickCount < nextScan) return false;
        scan();
        return validTarget(mob.getTarget());
    }

    @Override
    public boolean canContinueToUse() {
        return validTarget(mob.getTarget());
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
        if (current != best) approach = null;
        mob.setTarget(best);
    }

    @Override
    public void tick() {
        LivingEntity target = mob.getTarget();
        if (!validTarget(target)) return;
        ServerLevel level = (ServerLevel) mob.level();
        boolean edge = mob.profile() == MeleeProfile.EDGE;
        boolean visible = edge ? SIGHT.test(level, mob, target) : mob.hasLineOfSight(target);
        if (!edge || visible) mob.getLookControl().setLookAt(target, 45, 30);
        if (edge) {
            if (approach == null) approach = new EdgeApproach();
            if (visible) approach.observe(target, mob.tickCount);
        }

        if (mob.armored && visible && mob.distanceToSqr(target) < 5 * 5) mob.inventory().equip(Items.DIAMOND_SWORD);
        if (visible && mob.isWithinMeleeAttackRange(target)) {
            if (edge) approach.contact();
            if (!mob.armored) mob.inventory().equip(Items.IRON_SWORD);
            mob.getNavigation().stop();
            mob.setSprinting(false);
            if (mob.tickCount >= nextAttack) {
                mob.swingForAttack(InteractionHand.MAIN_HAND);
                mob.doHurtTarget(level, target);
                nextAttack = mob.tickCount + (mob.armored ? 13 : 20);
            }
            return;
        }

        if (edge) {
            approach.tick(level, mob);
            return;
        }
        mob.setSprinting(true);
        if (mob.profile().usesCover() && mob.distanceTo(target) > 10) {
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
        cover = null;
        approach = null;
    }
}
