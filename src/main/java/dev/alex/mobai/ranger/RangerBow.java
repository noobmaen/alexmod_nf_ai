package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.tactical.BodySight;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Predict the vanilla player arrow's discrete movement in loaded Minecraft blocks. */
final class RangerBow {
    private static final double DRAG = 0.99F;
    static final float UNCERTAINTY = 1.0F;

    record Solution(Vec3 direction, double flightTicks, double impactSpeed) {}

    record Partial(int charge, float power, double speed, Vec3 direction, double flightTicks,
                   double impactSpeed, double distance, String sample, Vec3 aimPoint) {}

    record Pick(Solution solution, String sample, Vec3 aimPoint) {}

    /**
     * Pick the first visible point on the target, trying the torso and head
     * first and then lower body/feet samples. This lets the ranger shoot
     * under a low canopy when the upper body is occluded.
     */
    static Vec3[] aimPoints(LivingEntity target) {
        return BodySight.points(target);
    }

    static Vec3 aimPoint(ServerLevel level, Ranger mob, Vec3 start, LivingEntity target) {
        Vec3 center = BodySight.visible(level, mob, start, target);
        if (center != null || !mob.profile().has(RangerProfile.Trait.WIDE_AIM) || target.level() != level) return center;
        for (Vec3 point : shoulders(target, start)) {
            if (PositionQuery.clearSight(level, mob, start, point)) return point;
        }
        if (mob.profile().has(RangerProfile.Trait.FIRING_SLOTS)) {
            for (Vec3 point : corners(target, start)) {
                if (PositionQuery.clearSight(level, mob, start, point)) return point;
            }
        }
        return null;
    }

    /** A parapet can hide both shoulders while a sliver of the head
     * remains visible past a merlon. Project opposite horizontal corners
     * just inside the real hitbox, then check the corresponding ankles. */
    private static Vec3[] corners(LivingEntity target, Vec3 start) {
        var box = target.getBoundingBox();
        Vec3 center = box.getCenter();
        Vec3 side = new Vec3(-Math.signum(center.z - start.z) * box.getXsize() * 0.48, 0,
                Math.signum(center.x - start.x) * box.getZsize() * 0.48);
        Vec3 high = center.add(0, box.getYsize() * 0.45, 0);
        Vec3 low = center.add(0, -box.getYsize() * 0.42, 0);
        return new Vec3[]{high.add(side), high.subtract(side), low.add(side), low.subtract(side)};
    }

    /** Sample inside both projected edges of the hitbox. Centerline shots
     * remain preferable: a smaller margin leaves less room for spread. */
    private static Vec3[] shoulders(LivingEntity target, Vec3 start) {
        var box = target.getBoundingBox();
        Vec3 center = box.getCenter();
        Vec3 across = new Vec3(-Math.signum(center.z - start.z) * box.getXsize() * 0.43, 0,
                Math.signum(center.x - start.x) * box.getZsize() * 0.43);
        Vec3 top = center.add(0, box.getYsize() * 0.23, 0);
        Vec3 leg = center.add(0, -box.getYsize() * 0.24, 0);
        return new Vec3[]{top.add(across), top.subtract(across), leg.add(across), leg.subtract(across)};
    }

    /** Ordinary player bow release at the ranger's actual current charge. */
    static boolean release(ServerLevel level, Ranger mob, LivingEntity target, Vec3 motion, Vec3 lockedAim) {
        float power = power(mob);
        if (power < 0.1F) return false;
        float speed = power * 3.0F;
        ItemStack ammo = mob.getProjectile(mob.getMainHandItem());
        if (ammo.isEmpty()) return false;
        AbstractArrow preview = createArrow(level, mob, ammo, power == 1.0F);
        Vec3 start = preview.position();
        Vec3 sourceMove = sourceMove(mob);
        Pick pick = firstClear(level, mob, start, aimPoints(target), labels(target, false),
                motion, lockedAim, speed, sourceMove, preview.getGravity());
        boolean side = pick == null && mob.profile().has(RangerProfile.Trait.WIDE_AIM);
        if (side) {
            pick = firstClear(level, mob, start, shoulders(target, start), new String[]{"shoulder0", "shoulder1", "shoulder2", "shoulder3"},
                    motion, lockedAim, speed, sourceMove, preview.getGravity());
        }
        if (pick == null && mob.profile().has(RangerProfile.Trait.FIRING_SLOTS)) {
            pick = firstClear(level, mob, start, corners(target, start), new String[]{"crown0", "crown1", "ankle0", "ankle1"},
                    motion, lockedAim, speed, sourceMove, preview.getGravity());
        }
        if (pick == null || !launch(level, mob, ammo, power, pick.solution().direction(), speed,
                pick.sample(), pick.aimPoint(), pick.solution().flightTicks(), mob.getTicksUsingItem())) return false;
        if (side && pick.sample().startsWith("shoulder")) mob.metrics().shoulderShots++;
        else if (side) mob.metrics().slotShots++;
        return true;
    }

    private static String[] labels(LivingEntity target, boolean shoulders) {
        return new String[]{"torso", "head", "low0", "low1", "low2", "low3"};
    }

    private static Pick firstClear(ServerLevel level, Ranger mob, Vec3 start, Vec3[] points, String[] labels,
                                   Vec3 motion, Vec3 lockedAim, double speed, Vec3 sourceMove, double gravity) {
        for (int i = 0; i < points.length; i++) {
            Vec3 visible = points[i];
            if (!PositionQuery.clearSight(level, mob, start, visible)) continue;
            Vec3 point = visible;
            Vec3 aim = motion;
            if (lockedAim != null) {
                point = start.add(lockedAim.scale(point.distanceTo(start)));
                aim = Vec3.ZERO;
            }
            Solution solution = solve(level, mob, start, point, aim, speed, sourceMove, gravity);
            if (solution != null) return new Pick(solution, labels[i], visible);
        }
        return null;
    }

    /** Evaluate a partial shot without consuming ammunition or creating an entity. */
    static Partial partial(ServerLevel level, Ranger mob, LivingEntity target, Vec3 motion, Vec3 lockedAim) {
        int charge = mob.getTicksUsingItem();
        if (!mob.isUsingItem() || !mob.getUseItem().is(Items.BOW) || charge >= 20) return null;
        float power = BowItem.getPowerForTime(charge);
        if (power < 0.1F) return null;
        ItemStack bow = mob.getMainHandItem();
        if (!bow.is(Items.BOW)) return null;
        ItemStack ammo = mob.getProjectile(bow);
        if (ammo.isEmpty()) return null;
        float speed = power * 3.0F;
        AbstractArrow preview = createArrow(level, mob, ammo, false);
        Vec3 start = preview.position();
        Vec3 sourceMove = sourceMove(mob);
        Vec3[] points = aimPoints(target);
        String[] samples = labels(target, false);
        for (int i = 0; i < points.length; i++) {
            Vec3 visible = points[i];
            if (!PositionQuery.clearSight(level, mob, start, visible)) continue;
            Vec3 point = visible;
            Vec3 aim = motion;
            if (lockedAim != null) {
                point = start.add(lockedAim.scale(point.distanceTo(start)));
                aim = Vec3.ZERO;
            }
            Solution solution = solve(level, mob, start, point, aim, speed, sourceMove, preview.getGravity());
            if (solution == null) continue;
            return new Partial(charge, power, speed, solution.direction, solution.flightTicks,
                    solution.impactSpeed, start.distanceTo(visible), samples[i], visible);
        }
        return null;
    }

    /** Release exactly the shot that was evaluated, after revalidating its charge. */
    static boolean launch(ServerLevel level, Ranger mob, Partial shot) {
        if (shot == null || !mob.isUsingItem() || mob.getTicksUsingItem() != shot.charge
                || !mob.getUseItem().is(Items.BOW)) return false;
        float power = power(mob);
        if (Math.abs(power - shot.power) > 1e-5F) return false;
        ItemStack bow = mob.getMainHandItem();
        if (!bow.is(Items.BOW)) return false;
        ItemStack ammo = mob.getProjectile(bow);
        if (ammo.isEmpty()) return false;
        return launch(level, mob, ammo, power, shot.direction, (float) shot.speed,
                shot.sample(), shot.aimPoint(), shot.flightTicks(), shot.charge());
    }

    /** Ordinary player launch: current charge speed, one degree spread, inherited movement,
     * full-charge critical flag, ammunition use and bow durability. */
    private static boolean launch(ServerLevel level, Ranger mob, ItemStack ammo, float power,
                                  Vec3 direction, float speed, String sample, Vec3 aimPoint,
                                  double flightTicks, int charge) {
        if (!mob.getMainHandItem().is(Items.BOW) || ammo.isEmpty()) return false;
        boolean crit = power == 1.0F;
        AbstractArrow arrow = createArrow(level, mob, ammo, crit);
        ItemStack fired = ammo.copyWithCount(1);
        Vec3 source = sourceMove(mob);
        Projectile.spawnProjectile(arrow, level, fired, projectile -> {
            projectile.shoot(direction.x, direction.y, direction.z, speed, UNCERTAINTY);
            projectile.addDeltaMovement(source.x, source.y, source.z);
        });
        mob.getMainHandItem().hurtAndBreak(1, mob, InteractionHand.MAIN_HAND);
        mob.arrowsFired++;
        mob.lastShot = new Ranger.ShotTelemetry(++mob.shotSequence, arrow.getUUID(), mob.tickCount,
                arrow.position(), aimPoint, sample, flightTicks, power, charge);
        float pitch = 1.0F / (level.getRandom().nextFloat() * 0.4F + 1.2F) + power * 0.5F;
        level.playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.ARROW_SHOOT,
                SoundSource.PLAYERS, 1.0F, pitch);
        return true;
    }

    /** Non-critical damage at impact after the target's armor, using the player arrow's base damage. */
    static double estimatedDamage(LivingEntity target, double impactSpeed) {
        double damage = Math.ceil(Math.clamp(impactSpeed * 2.0, 0.0, 2.147483647E9));
        double armor = Math.max(0, target.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR));
        double toughness = Math.max(0, target.getAttributeValue(
                net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS));
        double reduction = Math.clamp(Math.max(armor / 5.0, armor - damage / (2.0 + toughness / 4.0)), 0.0, 20.0);
        return damage * (1.0 - reduction / 25.0);
    }

    private static float power(Ranger mob) {
        return mob.isUsingItem() && mob.getUseItem().is(Items.BOW)
                ? BowItem.getPowerForTime(mob.getTicksUsingItem()) : 0;
    }

    private static Vec3 sourceMove(Ranger mob) {
        Vec3 movement = mob.getKnownMovement();
        return new Vec3(movement.x, mob.onGround() ? 0 : movement.y, movement.z);
    }

    private static AbstractArrow createArrow(ServerLevel level, Ranger mob, ItemStack ammo, boolean crit) {
        ItemStack stack = ammo.copyWithCount(1);
        ArrowItem item = stack.getItem() instanceof ArrowItem arrow ? arrow : (ArrowItem) Items.ARROW;
        AbstractArrow arrow = item.createArrow(level, stack, mob, mob.getMainHandItem());
        arrow.setCritArrow(crit);
        return arrow;
    }

    /** Preview from a hypothetical standing point. Release always checks again
     * with the actual entity, current sight, motion and projectile gravity. */
    static boolean preview(ServerLevel level, Ranger mob, Vec3 eye, SightHistory sight) {
        Vec3 start = eye.subtract(0, 0.1, 0);
        Vec3 point = PositionQuery.clearSight(level, mob, start, sight.lastCenter) ? sight.lastCenter : sight.lastSeen;
        return solve(level, mob, start, point, Vec3.ZERO, 3.0F, Vec3.ZERO, 0.05) != null;
    }

    private static Solution solve(ServerLevel level, Ranger mob, Vec3 start, Vec3 point, Vec3 motion,
                                  double speed, Vec3 sourceMove, double gravity) {
        Vec3 offset = point.subtract(start);
        // Sum the vanilla per-tick displacement, interpolating the final partial tick.
        double travel = 0, fall = 0, down = 0, current = speed;
        double remaining = offset.length();
        for (int tick = 1; tick <= 40; tick++) {
            Vec3 drift = drift(sourceMove, tick);
            Vec3 goal = offset.add(motion.scale(tick)).add(0, fall + down, 0).subtract(drift);
            double gap = goal.length() - travel - current;
            if (gap <= 0) {
                double fraction = remaining / (remaining - gap);
                double partialTick = tick - 1 + fraction;
                Vec3 direction = offset.add(motion.scale(partialTick)).add(0, fall + down * fraction, 0)
                        .subtract(drift(sourceMove, partialTick));
                if (direction.lengthSqr() < 1.0E-9) return null;
                direction = direction.normalize();
                Vec3 velocity = direction.scale(speed).add(sourceMove);
                Vec3 pos = start;
                double impactSpeed = 0;
                for (int i = 1; i <= tick; i++) {
                    double stepFraction = i == tick ? fraction : 1;
                    Vec3 step = velocity.scale(stepFraction);
                    Vec3 end = pos.add(step);
                    if (level.clip(new ClipContext(pos, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob))
                            .getType() != HitResult.Type.MISS) return null;
                    pos = end;
                    impactSpeed = velocity.length();
                    if (i != tick) {
                        velocity = velocity.scale(DRAG).add(0, -gravity, 0);
                    }
                }
                return new Solution(direction, tick - 1 + fraction, impactSpeed);
            }
            remaining = gap;
            travel += current;
            fall += down;
            current *= DRAG;
            down = down * DRAG + gravity;
        }
        return null;
    }

    /** Displacement contributed by the shooter's own movement, matching shootFromRotation. */
    private static Vec3 drift(Vec3 sourceMove, double ticks) {
        int whole = (int) Math.floor(ticks);
        double fraction = ticks - whole;
        double sum = (1.0 - Math.pow(DRAG, whole)) / (1.0 - DRAG);
        if (fraction > 0) sum += Math.pow(DRAG, whole) * fraction;
        return sourceMove.scale(sum);
    }
}
