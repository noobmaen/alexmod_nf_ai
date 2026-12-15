package dev.alex.mobai.melee;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.tactical.OpponentBelief;
import dev.alex.mobai.ai.tactical.TacticalPathfinder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** The long approach and the last few blocks have different steering needs.
 * A direct chase lasts only while it is still walkable and observed. */
final class TacticalApproach {
    private final OpponentBelief belief = new OpponentBelief();
    private Path route;
    private Vec3 plannedFor;
    private Vec3 progress;
    private int nextCheck;
    private int replan;
    private int expires;
    private BlockPos blocked;
    private int avoidUntil;
    private boolean chasing;
    private boolean detour;
    private boolean predicted;
    private int holdUntil;
    private int nextHold;
    private int misses;
    private int failedPlans;
    private int retryAngle;

    void observe(LivingEntity target, int now) {
        belief.observe(target, now);
        misses = 0;
    }

    void contact(Melee mob) {
        mob.shieldUp(false);
        mob.coveredRoute = false;
        route = null;
        chasing = false;
    }

    void tick(ServerLevel level, Melee mob, int now) {
        if (belief.feet() == null && mob.approachHint() != null) belief.hint(mob.approachHint(), now);
        if (belief.feet() == null || belief.age(now) > 400 || misses >= 5) {
            mob.clearApproachHint();
            mob.setTarget(null);
            mob.getNavigation().stop();
            mob.shieldUp(false);
            mob.setSprinting(false);
            return;
        }
        Vec3 target = belief.feet();
        double gap = target.distanceTo(mob.position());
        boolean visible = belief.age(now) == 0 && belief.sighted();
        boolean adaptive = mob.profile() == MeleeProfile.RAIDER_ADAPTIVE;
        boolean ghost = mob.profile() == MeleeProfile.RAIDER_GHOST;
        boolean predict = adaptive || mob.profile() == MeleeProfile.RAIDER_INTERCEPT;
        boolean approaching = belief.motion().dot(mob.position().subtract(target).horizontal().normalize()) > 0.12;
        mob.shieldUp(mob.hasShield() && visible && gap > 5);
        mob.setSprinting(true);
        mob.coveredRoute = false;
        if (visible && gap < (chasing ? 10 : 7) && close(level, mob, target, predict)) {
            if (!chasing) mob.raiderCommits++;
            chasing = true;
            failedPlans = 0;
            progress = null;
            route = null;
            mob.raiderDirectTicks++;
            return;
        }
        chasing = false;

        // A brief wait can let a closing opponent clear a corner on their own.
        if (!visible && belief.sighted() && (ghost || adaptive) && approaching
                && gap < 6 && belief.age(now) < 10 && now >= nextHold) {
            holdUntil = now + 6;
            nextHold = now + 60;
        }
        if (visible) holdUntil = 0;
        if (now < holdUntil) {
            mob.getNavigation().stop();
            mob.setSprinting(false);
            mob.raiderStageTicks++;
            return;
        }

        var navigation = mob.getNavigation();
        if (route != null && !route.isDone()) {
            mob.raiderRouteIndex = route.getNextNodeIndex();
            mob.coveredRoute = detour && (!visible || gap > 10);
            if (now >= nextCheck) {
                nextCheck = now + 18;
                if (progress != null && progress.distanceToSqr(mob.position()) < 0.36) {
                    blocked = route.getNextNodePos();
                    avoidUntil = now + 70;
                    mob.routeFailures++;
                    route = null;
                    navigation.stop();
                    replan = now;
                }
                progress = mob.position();
            }
        }
        if (!mob.onGround() && !mob.isInLiquid()) return;
        if (route != null && !route.isDone() && now < expires && plannedFor.distanceToSqr(target) < 9
                && !(visible && !predicted && predict && belief.motion().lengthSqr() > 0.025 && now >= replan)) {
            if (navigation.getPath() == route) return;
            // A temporary dodge stops navigation. Resume only if the next
            // edge remains adjacent; a displacement may require a new path.
            if (route.getNextEntityPos(mob).distanceToSqr(mob.position()) < 2.5
                    && navigation.moveTo(route, 1)) return;
        }
        if (now < replan || !SpatialIndex.of(level).requestTacticalSearch(false)) return;
        long start = System.nanoTime();
        BlockPos goal = belief.estimate(level, mob, now, predict);
        predicted = !goal.equals(BlockPos.containing(target)) && belief.motion().lengthSqr() > 0.008;
        if (failedPlans > 0) {
            goal = alternate(level, mob, goal);
            predicted = false;
        }
        double weight = ghost ? 3.4 : adaptive ? (visible && approaching ? 0.65 : 2.2)
                : predict ? 0.85 : 1.55;
        // Stale observations should not force long detours around empty ground.
        weight *= Math.clamp(1.2 - belief.age(now) / 120.0, 0.15, 1);
        Vec3 attention = ghost || adaptive ? belief.facing().scale(Math.max(0, 1 - belief.age(now) / 40.0)) : Vec3.ZERO;
        var policy = new TacticalPathfinder.Policy(weight, 0, 1, 3, attention);
        Vec3 observer = predicted && !visible ? Vec3.atBottomCenterOf(goal).add(0, 1.62, 0) : belief.eye();
        var result = TacticalPathfinder.find(level, mob, goal, observer, policy,
                now < avoidUntil ? blocked : null);
        mob.planNanos += System.nanoTime() - start;
        mob.raiderPlans++;
        replan = now + (visible ? 10 : 16);
        if (result == null || !navigation.moveTo(result.path(), 1)) {
            mob.routeFailures++;
            if (!visible) misses++;
            // An inaccessible ledge must not consume a full search every ten
            // ticks. Retry from a different angle on the next planning turn.
            failedPlans++;
            replan = now + Math.min(60, 10 * failedPlans);
            route = null;
            return;
        }
        failedPlans = 0;
        route = navigation.getPath();
        plannedFor = target;
        detour = result.detour();
        mob.coveredRoute = detour;
        if (detour) mob.detours++;
        if (predicted) mob.intercepts++;
        mob.routeExpansions += result.expanded();
        mob.raiderRouteLength += route.getNodeCount();
        expires = now + (visible ? 32 : 60);
        if (progress == null) {
            progress = mob.position();
            nextCheck = now + 18;
        }
        if (belief.facing().lengthSqr() > 0.01) {
            Vec3 entry = route.getEntityPosAtNode(mob, Math.max(0, route.getNodeCount() - 5));
            double facing = belief.facing().dot(entry.subtract(target).horizontal().normalize());
            mob.raiderFlankDeg = (int) Math.round(Math.toDegrees(Math.acos(Math.clamp(facing, -1, 1))));
        }
    }

    private BlockPos alternate(ServerLevel level, Melee mob, BlockPos goal) {
        Vec3 forward = belief.feet().subtract(mob.position()).horizontal().normalize();
        // Change the approach bearing rather than being pinned directly
        // below a ledge. Never infer the enemy's position from this probe.
        for (int i = 0; i < 6; i++) {
            int turn = retryAngle++ % 6;
            Vec3 offset = forward.yRot((float) ((turn % 2 == 0 ? 1 : -1) * (1 + turn / 2) * Math.PI / 4));
            BlockPos base = BlockPos.containing(mob.position().add(offset.scale(5)));
            for (int dy : new int[]{0, -1, 1, -2, 2, -3}) {
                BlockPos pos = base.above(dy);
                if (mob.isWithinHome(pos) && PositionQuery.canStand(level, mob, pos)) return pos;
            }
        }
        return goal;
    }

    private boolean close(ServerLevel level, Melee mob, Vec3 target, boolean predict) {
        if (Math.abs(mob.getY() - target.y) > 1.25) return false;
        Vec3 from = mob.position();
        if (!mob.onGround()) from = new Vec3(from.x, target.y, from.z);
        Vec3 aim = new Vec3(target.x, from.y, target.z);
        if (predict) {
            Vec3 lead = aim.add(belief.motion().scale(Math.min(5, from.distanceTo(aim) * 0.8)));
            if (CoverEdge.clearWalk(level, mob, from, lead)) {
                mob.forcedStep(lead);
                return true;
            }
        }
        if (!CoverEdge.clearWalk(level, mob, from, aim)) return false;
        mob.forcedStep(aim);
        return true;
    }
}
