package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.tactical.TacticalPathfinder;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Receding local routes: sight range is independent of the pathfinding budget. */
final class RangerPlan {
    private enum Mode { CLOSE, CIRCLE, RETREAT, REPOSITION, SHELTER, RETURN }
    private Mode mode;
    private int side = 1;
    private int nextTurn;
    private int nextPlan;
    private int retreatUntil;
    private int nextRetreat;
    private int nextJump;
    private int nextDodgeScan;
    private int dodgeUntil;
    private int nextDodgePlan;
    private Vec3 dodgeDir = Vec3.ZERO;
    private boolean takingCover;
    private final Set<BlockPos> failed = new HashSet<>();
    private TacticalPlan tactics;
    private RegionPlan regions;
    private boolean hunting;
    private OpponentModel model;
    private boolean persistentModel;
    private final BenchmarkPlan benchmark = new BenchmarkPlan();
    private int erraticAction;
    private int erraticUntil;
    private int erraticSide = 1;
    private int erraticNextJump;

    void reset() {
        mode = null;
        takingCover = false;
        retreatUntil = 0;
        dodgeUntil = 0;
        tactics = null;
        regions = null;
        hunting = false;
        failed.clear();
        // The default profiles keep the pre-model reset semantics: a plan
        // change forgets the observed cadence. The adaptive profiles opt in.
        if (model != null && !persistentModel) model.resetTactics();
    }

    /** Persistent observations, owned by the goal rather than this plan. */
    void model(OpponentModel model, boolean persistent) {
        this.model = model;
        this.persistentModel = persistent;
    }

    /** Set by the hunter profile while it deliberately presses instead of peeking. */
    void hunting(boolean value) {
        hunting = value;
    }

    boolean hunting() {
        return hunting;
    }

    void released() {
        if (model != null) model.onRelease();
    }

    boolean wantsMelee() {
        return tactics != null && tactics.wantsMelee();
    }

    /** The next planned retreat sprint would begin now if the bow were lowered. */
    boolean retreatDue(int now) {
        return mode == Mode.RETREAT && now >= nextRetreat;
    }

    /** Returns true when the ranger commits to running instead of drawing. */
    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, boolean blocked, int cooldown) {
        BenchmarkStyle bench = mob.profile().benchmark();
        if (bench == BenchmarkStyle.SKIRMISHER) return benchmark.strafe(level, mob, sight, this);
        if (bench == BenchmarkStyle.BAIT || bench == BenchmarkStyle.SUSTAIN || bench == BenchmarkStyle.FEIGN) {
            return benchmark.tick(level, mob, sight, this);
        }
        if (mob.profile().advances()) return advance(level, mob, sight);
        if (mob.profile().erratic()) return erratic(level, mob, sight);
        if (mob.profile().orbits()) return orbit(mob, sight);
        LivingEntity lurking = mob.getTarget();
        boolean poised = sight.unseen <= mob.profile().rusherPoiseTicks()
                && mob.exchanges.rushesMelee();
        if (mob.profile().shootsRushers() && !blocked && lurking != null && mob.onGround()
                && (sight.unseen == 0 ? !lurking.isHolding(Items.BOW) || mob.exchanges.rushesMelee() : poised)) {
            double gap = mob.getEyePosition().distanceTo(sight.lastSeen);
            // Stand and shoot an opponent who brought a sword to a bow fight.
            // A short blind gap keeps the bow drawn at the last sighting, so
            // an attacker stepping out is met immediately instead of after a
            // cover cycle or a chase. Only close into melee when they reach us.
            if (gap >= 5 && gap <= 70) {
                mob.getNavigation().stop();
                takingCover = false;
                nextPlan = mob.tickCount + 4;
                return false;
            }
        }
        if (mob.profile().tactical()) {
            if (tactics == null) tactics = new TacticalPlan();
            if (model == null) model = new OpponentModel();
            if (model.rangedOpponent(mob, sight, mob.getTarget(), sight.unseen == 0)) {
                return tactics.tick(level, mob, sight, cooldown, this, model);
            }
        }
        // A sidestep interrupts both drawing and the current plan: the arrow is
        // already in the air, so it outranks returning fire for a few ticks.
        if (mob.profile().dodges() && dodge(level, mob)) return true;

        double range = mob.profile().optimalRange();
        LivingEntity target = mob.getTarget();
        if (mob.pressureActive()) {
            range = mob.stance().range(range);
        } else if (mob.profile().finishes() && target != null && sight.unseen == 0
                && target.getHealth() < target.getMaxHealth() * 0.55F) {
            // A wounded opponent is worth the extra risk: shorten the flight time
            // so the next arrows are much harder to sidestep.
            range = Math.min(range, 13);
        }
        Vec3 relative = sight.lastSeen.subtract(mob.position()).horizontal();
        double distance = relative.length();
        double projected = relative.add(sight.motion.scale(10)).length();
        Mode desired;
        if (sight.cover != null || blocked || sight.partialTicks > 0) desired = Mode.REPOSITION;
        else if (Math.min(distance, projected) < (mode == Mode.RETREAT ? range - 3 : range - 9)) desired = Mode.RETREAT;
        else if (distance > (mode == Mode.CLOSE ? range + 6 : range + 13)) desired = Mode.CLOSE;
        else desired = Mode.CIRCLE;

        var navigation = mob.getNavigation();
        int now = mob.tickCount;
        changeMode(mob, desired);
        // A short escape between draws, followed by a window in which a player can catch up.
        if (mode == Mode.RETREAT && now >= nextRetreat && !mob.isUsingItem()) {
            retreatUntil = now + 15;
            nextRetreat = now + 55;
        }
        boolean run = switch (mode) {
            case CLOSE -> distance > 76;
            case RETREAT -> now < retreatUntil;
            case REPOSITION -> distance > 12 && (sight.unseen == 0 || sight.unseen > 6 || !mob.isUsingItem());
            case CIRCLE -> takingCover && !navigation.isDone() && !mob.isUsingItem();
            default -> throw new IllegalStateException("Withdrawal managed separately");
        };
        return move(level, mob, sight, blocked, run, mob.pressureActive() ? range : mob.profile().optimalRange());
    }

    boolean maneuver(ServerLevel level, Ranger mob, SightHistory sight, boolean sprint, boolean reposition, double range) {
        Mode desired = reposition ? Mode.REPOSITION
                : mob.position().distanceTo(sight.lastSeen) > range + 2 ? Mode.CLOSE : Mode.CIRCLE;
        changeMode(mob, desired);
        return move(level, mob, sight, false, sprint, range);
    }

    private void changeMode(Ranger mob, Mode desired) {
        if (mode == desired) return;
        mode = desired;
        mob.getNavigation().stop();
        failed.clear();
        takingCover = false;
        nextPlan = mob.tickCount;
    }

    private boolean move(ServerLevel level, Ranger mob, SightHistory sight, boolean blocked, boolean run, double range) {
        int now = mob.tickCount;
        Vec3 relative = sight.lastSeen.subtract(mob.position()).horizontal();
        double distance = relative.length();
        var navigation = mob.getNavigation();
        if (now < nextPlan || !(mob.onGround() || mob.isInWater()) || !SpatialIndex.of(level).requestWalk()) {
            return run;
        }
        // A prolonged blind search can cycle around the same obstacle. Only
        // then spend the larger path budget on an unvisited vantage point.
        if (mob.profile() == RangerProfile.PLANNER_GLOBAL || mob.profile().sweeps() && sight.unseen > 60) {
            if (regions == null) regions = new RegionPlan();
            BlockPos region = regions.choose(level, mob, sight, mode == Mode.RETREAT, range);
            if (region != null) {
                if (!navigation.isDone() && region.equals(navigation.getTargetPos())
                        || route(mob, region, sight.lastSeen, 48)) {
                    nextPlan = now + 10;
                    return run;
                }
                regions.failed(now);
                nextPlan = now + 2;
                return run;
            }
        }
        if (now >= nextTurn) {
            side = -side;
            nextTurn = now + (mob.profile().jinks()
                    ? 10 + mob.getRandom().nextInt(12)
                    : 24 + mob.getRandom().nextInt(24));
        }
        Vec3 forward = distance > 0.1 ? relative.normalize() : new Vec3(1, 0, 0);
        boolean mobile = !mob.profile().holdsCover();
        boolean exposed = !mobile && mob.profile().shelterAware() && exposedTo(level, mob, sight.lastSeen);
        if (!mobile && !exposed && mode != Mode.RETREAT && !blocked && sight.unseen == 0 && sight.partialTicks == 0
                && distance < 64 && protectedView(level, mob, mob.position(), sight.lastSeen, mob.profile().mutualCover())) {
            // Hold a good position instead of strafing straight out of it.
            navigation.stop();
            nextPlan = now + 10;
            takingCover = false;
            return false;
        }
        BlockPos best = choose(level, mob, sight, forward, range, !mobile && !exposed);
        if (!route(mob, best, sight.lastSeen)) {
            takingCover = false;
            side = -side;
            nextPlan = now + 5;
            // A ranger that cannot find a route must not sprint in place: while
            // sprinting it refuses to draw, which turns a blocked edge into a
            // zero-shot standoff. Stop and shoot instead.
            return false;
        }
        nextPlan = now + (run ? 12 : mode == Mode.REPOSITION ? 8 : 16);
        takingCover = !mobile && mode == Mode.CIRCLE
                && protectedView(level, mob, Vec3.atBottomCenterOf(best), sight.lastSeen, mob.profile().mutualCover());
        if (mode == Mode.CIRCLE) return takingCover && !mob.isUsingItem();
        return run;
    }

    /**
     * Sidestep an arrow that is predicted to intersect the body. Detection is
     * geometric from the arrow's own observed velocity, so it works for any
     * shooter and never needs the hidden position of a distant opponent.
     */
    private boolean dodge(ServerLevel level, Ranger mob) {
        int now = mob.tickCount;
        // A fully charged arrow is worth more than a sidestep while healthy:
        // release first, then resume evading.
        if (mob.profile().shootFirst() && mob.isUsingItem() && mob.getTicksUsingItem() >= 18
                && mob.getHealth() > mob.getMaxHealth() * 0.4F) return false;
        if (now >= nextDodgeScan) {
            nextDodgeScan = now + 2;
            Vec3 escape = incomingArrow(level, mob);
            if (escape != null) {
                dodgeDir = escape;
                dodgeUntil = now + 8;
                nextDodgePlan = now;
            }
        }
        if (now >= dodgeUntil) return false;
        if (now >= nextDodgePlan) {
            Vec3 dest = mob.position().add(dodgeDir.scale(3.0));
            BlockPos pos = BlockPos.containing(dest);
            Path path = mob.getNavigation().createPath(pos, 0, 8);
            if (path != null && path.canReach()) {
                mob.getNavigation().moveTo(path, 1.2);
            } else {
                mob.getNavigation().moveTo(dest.x, mob.getY(), dest.z, 1.2);
            }
            nextDodgePlan = now + 3;
        }
        return true;
    }

    /** Ticks until the earliest incoming arrow reaches the body, or +infinity. */
    static double incomingHitTicks(ServerLevel level, Ranger mob) {
        Vec3 center = mob.getBoundingBox().getCenter();
        double best = Double.MAX_VALUE;
        for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, mob.getBoundingBox().inflate(18))) {
            if (arrow.isRemoved() || arrow.onGround() || arrow.getOwner() == mob) continue;
            Vec3 velocity = arrow.getDeltaMovement();
            double speedSqr = velocity.lengthSqr();
            if (speedSqr < 0.04) continue;
            Vec3 relative = center.subtract(arrow.position());
            double tick = relative.dot(velocity) / speedSqr;
            if (tick < 0 || tick > 14) continue;
            Vec3 miss = relative.subtract(velocity.scale(tick));
            if (miss.horizontalDistanceSqr() > 2.2 * 2.2 || miss.length() > 2.4) continue;
            best = Math.min(best, tick);
        }
        return best;
    }

    /** Perpendicular escape from the first arrow whose closest approach is the body. */
    static Vec3 incomingArrow(ServerLevel level, Ranger mob) {
        Vec3 center = mob.getBoundingBox().getCenter();
        Vec3 best = null;
        double bestTick = Double.MAX_VALUE;
        for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, mob.getBoundingBox().inflate(18))) {
            if (arrow.isRemoved() || arrow.onGround() || arrow.getOwner() == mob) continue;
            Vec3 velocity = arrow.getDeltaMovement();
            double speedSqr = velocity.lengthSqr();
            if (speedSqr < 0.04) continue;
            Vec3 relative = center.subtract(arrow.position());
            double tick = relative.dot(velocity) / speedSqr;
            if (tick < 0 || tick > 14) continue;
            Vec3 miss = relative.subtract(velocity.scale(tick));
            if (miss.horizontalDistanceSqr() > 2.2 * 2.2 || miss.length() > 2.4) continue;
            if (tick >= bestTick) continue;
            bestTick = tick;
            Vec3 lateral = new Vec3(-velocity.z, 0, velocity.x);
            Vec3 escape = miss.horizontal();
            if (escape.lengthSqr() < 0.09) {
                escape = lateral.lengthSqr() > 1.0E-4
                        ? lateral.normalize().scale(mob.getRandom().nextBoolean() ? 1 : -1)
                        : new Vec3(mob.getRandom().nextBoolean() ? 1 : -1, 0, 0);
            } else {
                escape = escape.normalize();
            }
            best = escape;
        }
        return best;
    }

    /**
     * Evasive advance: keep a lateral offset from the target, flip direction,
     * jump periodically, and sprint in bursts while still drawing between them.
     */
    private boolean advance(ServerLevel level, Ranger mob, SightHistory sight) {
        int now = mob.tickCount;
        if (now >= nextTurn) {
            side = -side;
            nextTurn = now + 16 + mob.getRandom().nextInt(18);
        }
        if (now >= nextPlan) {
            LivingEntity target = mob.getTarget();
            Vec3 goal = target != null ? target.position() : sight.lastSeen;
            if (goal != null) {
                Vec3 flat = goal.subtract(mob.position()).horizontal();
                if (flat.lengthSqr() > 0.01) {
                    Vec3 lateral = new Vec3(-flat.z, 0, flat.x).normalize()
                            .scale(side * (2 + mob.getRandom().nextDouble() * 2));
                    Vec3 dest = goal.add(lateral);
                    mob.getNavigation().moveTo(dest.x, goal.y, dest.z, 1.2);
                }
            }
            nextPlan = now + 8;
        }
        if (mob.onGround() && now >= nextJump) {
            mob.getJumpControl().jump();
            nextJump = now + 20 + mob.getRandom().nextInt(25);
        }
        return (now % 60) < 24;
    }

    /**
     * Close orbit: hold a 4-11 block band, strafe on a circle, and sprint only
     * when the opponent is too close or too far.
     */
    private boolean orbit(Ranger mob, SightHistory sight) {
        int now = mob.tickCount;
        Vec3 relative = sight.lastSeen.subtract(mob.position()).horizontal();
        double distance = relative.length();
        if (distance < 0.01) return false;
        if (now >= nextTurn) {
            side = -side;
            nextTurn = now + 14 + mob.getRandom().nextInt(14);
        }
        if (now >= nextPlan) {
            Vec3 forward = relative.normalize();
            Vec3 lateral = new Vec3(-forward.z, 0, forward.x);
            Vec3 dest = sight.lastSeen.subtract(forward.scale(6)).add(lateral.scale(side * 3.5));
            mob.getNavigation().moveTo(dest.x, mob.getY(), dest.z, 1.1);
            nextPlan = now + 8;
        }
        if (mob.onGround() && now >= nextJump && distance < 10) {
            mob.getJumpControl().jump();
            nextJump = now + 24 + mob.getRandom().nextInt(22);
        }
        return distance < 4 || distance > 14;
    }

    /**
     * Benchmark: irregular, player-like action sequences. Each action lasts
     * long enough to look deliberate, but the sequence is not optimised for
     * the current geometry. This is what breaks an opponent that has learned a
     * single cadence.
     */
    private boolean erratic(ServerLevel level, Ranger mob, SightHistory sight) {
        int now = mob.tickCount;
        if (now >= erraticUntil) {
            int roll = mob.getRandom().nextInt(100);
            erraticAction = roll < 36 ? 0 : roll < 62 ? 1 : roll < 80 ? 2 : 3;
            erraticUntil = now + 8 + mob.getRandom().nextInt(20);
            if (mob.getRandom().nextInt(3) == 0) erraticSide = -erraticSide;
            nextPlan = now;
        }
        Vec3 forward = sight.lastSeen.subtract(mob.position()).horizontal();
        if (forward.lengthSqr() < 0.01) return false;
        forward = forward.normalize();
        Vec3 lateral = new Vec3(-forward.z, 0, forward.x);
        boolean run = erraticAction == 1 || erraticAction == 2;
        if (now >= nextPlan && SpatialIndex.of(level).requestWalk()) {
            nextPlan = now + 6;
            if (erraticAction == 3) {
                mob.getNavigation().stop();
            } else {
                Vec3 step = switch (erraticAction) {
                    case 0 -> lateral.scale(erraticSide * (3 + mob.getRandom().nextDouble() * 3))
                            .add(forward.scale(1));
                    case 1 -> forward.scale(5 + mob.getRandom().nextDouble() * 3)
                            .add(lateral.scale(erraticSide * 2));
                    default -> forward.scale(-6 - mob.getRandom().nextDouble() * 3)
                            .add(lateral.scale(erraticSide * 2));
                };
                BlockPos base = BlockPos.containing(mob.position().add(step));
                for (int dy : HEIGHTS) {
                    BlockPos pos = base.above(dy);
                    if (mob.isWithinHome(pos) && PositionQuery.canStand(level, mob, pos)) {
                        mob.getNavigation().moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 1.0);
                        break;
                    }
                }
            }
        }
        if (mob.onGround() && now >= erraticNextJump && mob.getRandom().nextInt(70) == 0) {
            mob.getJumpControl().jump();
            erraticNextJump = now + 30;
        }
        return run;
    }

    private BlockPos choose(ServerLevel level, Ranger mob, SightHistory sight, Vec3 forward, double range, boolean holdCover) {
        Vec3 lateral = new Vec3(-forward.z * side, 0, forward.x * side);
        BlockPos best = null;
        double high = Double.NEGATIVE_INFINITY;
        // Sample both long steps and short escapes, including the opposite side of an obstacle.
        for (int i = 0; i < 16; i++) {
            double angle = (i % 8) * Math.PI / 4;
            Vec3 step = forward.scale(Math.cos(angle)).add(lateral.scale(Math.sin(angle))).scale(i < 8 ? 9 : 4);
            BlockPos base = BlockPos.containing(mob.position().add(step));
            for (int y : DESCEND) {
                BlockPos pos = base.above(y);
                if (!mob.isWithinHome(pos) || failed.contains(pos) || !PositionQuery.canStand(level, mob, pos)) continue;
                Vec3 eye = Vec3.atBottomCenterOf(pos).add(0, mob.getEyeHeight(), 0);
                double gap = eye.subtract(sight.lastSeen).horizontalDistance();
                double across = step.dot(lateral);
                double score = switch (mode) {
                    case CLOSE -> -gap + 0.1 * across;
                    case RETREAT -> gap + 0.05 * across;
                    case CIRCLE -> -Math.abs(gap - range) + 0.25 * across + 0.75 * Math.abs(across);
                    case REPOSITION -> -Math.abs(gap - 8) + 0.25 * across + 0.2 * Math.abs(across) + y;
                    default -> throw new IllegalStateException("Withdrawal managed separately");
                };
                score += y * 0.8;
                if (mob.profile().avoidsLanes() && !mob.exchanges.mobileDuel() && mode != Mode.RETREAT) {
                    score -= Math.min(20, mob.exchanges.risk(eye, sight.lastSeen) * 2);
                }
                boolean clear = PositionQuery.clearSight(level, mob, eye, sight.lastSeen);
                if (mode == Mode.REPOSITION || mode == Mode.CIRCLE) {
                    if (!clear) score -= 12;
                    if (sight.cover != null && !PositionQuery.clearSight(level, mob, eye, sight.cover)) score -= 10;
                }
                if (mode == Mode.REPOSITION) {
                    score += clear ? 14 : -18;
                    if (!clear && mob.profile() != RangerProfile.EDGE_ROTATE_BOUND_DIRECT
                            && lowerExposed(level, mob, Vec3.atBottomCenterOf(pos), sight.lastSeen)) score -= 12;
                }
                // Low cover screens the body while leaving the eyes clear.
                // Requiring a blocked reverse eye ray here rejected those same views.
                if (holdCover && mode == Mode.CIRCLE && gap >= 16 && gap < 64
                        && protectedView(level, mob, Vec3.atBottomCenterOf(pos), sight.lastSeen, mob.profile().mutualCover())) score += 18;
                if (score > high) {
                    high = score;
                    best = pos;
                }
                break;
            }
        }
        return best;
    }

    /** A blocked eye ray alone doesn't make a good place to stop. */
    static boolean lowerExposed(ServerLevel level, Ranger mob, Vec3 feet, Vec3 eye) {
        return PositionQuery.clearSight(level, mob, eye, feet.add(0, 0.25, 0))
                || PositionQuery.clearSight(level, mob, eye, feet.add(0, 0.9, 0));
    }

    private static boolean protectedView(ServerLevel level, Ranger mob, Vec3 feet, Vec3 seen, boolean mutual) {
        Vec3 eye = feet.add(0, mob.getEyeHeight(), 0);
        if (!screened(level, mob, feet.add(0, 0.65, 0), seen) || !PositionQuery.clearSight(level, mob, eye, seen)) {
            return false;
        }
        if (!mutual) return true;
        // A one-way view is not cover: if the opponent's eye can see the head or body, keep moving.
        return !PositionQuery.clearSight(level, mob, seen, eye)
                && !PositionQuery.clearSight(level, mob, seen, feet.add(0, 0.9, 0));
    }

    // Only credit nearby blocks as our own shelter; the opponent's wall isn't ours.
    /** True when the opponent's last observed eye can see the ranger's eye or body. */
    private static boolean exposedTo(ServerLevel level, Ranger mob, Vec3 seen) {
        return PositionQuery.clearSight(level, mob, seen, mob.getEyePosition())
                || PositionQuery.clearSight(level, mob, seen, mob.getBoundingBox().getCenter());
    }

    private static boolean screened(ServerLevel level, Ranger mob, Vec3 point, Vec3 danger) {
        Vec3 end = point.lerp(danger, Math.min(1, 9 / point.distanceTo(danger)));
        return level.isLoaded(BlockPos.containing(end)) && !PositionQuery.clearSight(level, mob, point, end);
    }

    static boolean sheltered(ServerLevel level, Ranger mob, Vec3 feet, Vec3 danger) {
        if (mob.profile().peeks()) return mob.terrain.sheltered(level, mob, danger, feet);
        return screened(level, mob, feet.add(0, mob.getEyeHeight(), 0), danger)
                && screened(level, mob, feet.add(0, 0.9, 0), danger)
                && screened(level, mob, feet.add(0, 0.25, 0), danger);
    }

    boolean withdraw(ServerLevel level, Ranger mob, Engagement engagement) {
        var navigation = mob.getNavigation();
        int now = mob.tickCount;
        Mode desired = engagement.intent() == Engagement.Intent.RETURN ? Mode.RETURN : Mode.SHELTER;
        if (mode != desired) {
            reset();
            mode = desired;
            navigation.stop();
            nextPlan = now;
        }
        if (now < nextPlan || !mob.onGround() || !SpatialIndex.of(level).requestWalk()) return !navigation.isDone();
        Vec3 danger = engagement.danger();
        if (mode == Mode.SHELTER && sheltered(level, mob, mob.position(), danger)) {
            navigation.stop();
            nextPlan = now + 10;
            return false;
        }
        if (!navigation.isDone()) {
            nextPlan = now + 6;
            return true;
        }
        Vec3 home = Vec3.atBottomCenterOf(mob.getHomePosition());
        Vec3 heading = mode == Mode.RETURN ? home.subtract(mob.position()) : mob.position().subtract(danger);
        Vec3 forward = heading.horizontal().normalize();
        double high = Double.NEGATIVE_INFINITY;
        BlockPos best = null;
        for (int i = 0; i < 24; i++) {
            double length = 4 + 4 * (i / 8);
            Vec3 step = forward.yRot((float) ((i % 8) * Math.PI / 4)).scale(length);
            BlockPos base = BlockPos.containing(mob.position().add(step));
            for (int y : HEIGHTS) {
                BlockPos pos = base.above(y);
                if (failed.contains(pos) || !PositionQuery.canStand(level, mob, pos)) continue;
                Vec3 feet = Vec3.atBottomCenterOf(pos);
                double homeDistance = feet.distanceTo(home);
                if (!mob.isWithinHome(pos) && homeDistance >= mob.position().distanceTo(home)) continue;
                double score = -homeDistance;
                if (mode == Mode.SHELTER) {
                    if (step.dot(forward) < -1) continue;
                    score = 0.45 * step.dot(forward) - 0.25 * homeDistance;
                    if (sheltered(level, mob, feet, danger)) score += 40 - length;
                }
                if (score > high) {
                    best = pos;
                    high = score;
                }
                break;
            }
        }
        nextPlan = now + 6;
        return route(mob, best, danger);
    }

    boolean divert(Ranger mob, BlockPos destination, Vec3 danger) {
        mode = null;
        // The next ordinary move must replace this temporary route.
        return route(mob, destination, danger);
    }

    boolean escape(Ranger mob, BlockPos destination, Vec3 danger) {
        mode = Mode.RETREAT;
        return route(mob, destination, danger);
    }

    private boolean route(Ranger mob, BlockPos best, Vec3 danger) {
        return route(mob, best, danger, 20);
    }

    private boolean route(Ranger mob, BlockPos best, Vec3 danger, int limit) {
        // Explicit path length keeps the 112-block follow attribute from growing the search region.
        var navigation = mob.getNavigation();
        Path path = null;
        boolean detour = false;
        if (best != null && mob.profile() == RangerProfile.EDGE_ROTATE_PATHFINDER
                && danger != null && best.distSqr(mob.blockPosition()) >= 36
                && mode != Mode.RETURN && mode != Mode.CIRCLE
                && SpatialIndex.of((ServerLevel) mob.level()).requestTacticalSearch(true)) {
            var route = TacticalPathfinder.find((ServerLevel) mob.level(), mob, best, danger,
                    TacticalPathfinder.Policy.RELOCATE, null);
            if (route != null && route.path().canReach() && safeRoute(route.path(), mob, danger)) {
                path = route.path();
                detour = route.detour();
            }
        }
        if (path == null && best != null) path = navigation.createPath(best, 0, limit);
        if (path == null || !path.canReach() || !safeRoute(path, mob, danger) || !navigation.moveTo(path, 1)) {
            if (best == null || failed.size() >= 8) failed.clear();
            if (best != null) failed.add(best);
            return false;
        }
        mob.concealedRoute = detour ? navigation.getPath() : null;
        failed.clear();
        return true;
    }

    /** Heights tried when selecting a local step. Descending entries let a
     *  ranger follow a short staircase instead of freezing at its lip. */
    private static final int[] HEIGHTS = {0, 1, -1, 2, -2};
    private static final int[] DESCEND = {0, 1, -1, 2, -2, -3, -4};

    private boolean safeRoute(Path path, Ranger mob, Vec3 seen) {
        double initial = mob.position().subtract(seen).horizontalDistance();
        for (int i = 1; i < path.getNodeCount(); i++) {
            if (mob.isWithinHome() && !mob.isWithinHome(path.getNodePos(i))) return false;
            if (path.getNode(i - 1).y - path.getNode(i).y > 1) return false;
            if ((mode == Mode.RETREAT || mode == Mode.SHELTER)
                    && path.getEntityPosAtNode(mob, i).subtract(seen).horizontalDistance() < initial - 1) {
                return false;
            }
        }
        return true;
    }
}
