package dev.alex.mobai.melee;

import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.tactical.OpponentBelief;
import dev.alex.mobai.ai.tactical.Pursuit;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** The long approach and the last few blocks have different steering needs.
 * A direct chase lasts only while it is still walkable and observed. */
final class TacticalApproach {
    private final Pursuit pursuit = new Pursuit();
    private final OpponentBelief belief = pursuit.belief;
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
    private int holdUntil;
    private int nextHold;
    private int misses;
    private int failedPlans;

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
        Pursuit.Style style = switch (mob.profile()) {
            case RAIDER_ADAPTIVE -> Pursuit.Style.ADAPTIVE;
            case RAIDER_GHOST -> Pursuit.Style.GHOST;
            case RAIDER_INTERCEPT -> Pursuit.Style.INTERCEPT;
            default -> Pursuit.Style.GLOBAL;
        };
        mob.shieldUp(mob.hasShield() && visible && gap > 5);
        mob.setSprinting(true);
        mob.coveredRoute = false;
        Vec3 step = visible && gap < (chasing ? 10 : 7) ? pursuit.direct(level, mob, now, style) : null;
        if (step != null) {
            mob.forcedStep(step);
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
        if (!visible && belief.sighted() && style.watchesFacing() && pursuit.approaching(mob)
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
                && !(visible && !pursuit.predicted() && style.predicts() && belief.motion().lengthSqr() > 0.025 && now >= replan)) {
            if (navigation.getPath() == route) return;
            // A temporary dodge stops navigation. Resume only if the next
            // edge remains adjacent; a displacement may require a new path.
            if (route.getNextEntityPos(mob).distanceToSqr(mob.position()) < 2.5
                    && navigation.moveTo(route, 1)) return;
        }
        if (now < replan || !SpatialIndex.of(level).requestTacticalSearch(false)) return;
        long start = System.nanoTime();
        var result = pursuit.find(level, mob, now, style,
                failedPlans > 0, now < avoidUntil ? blocked : null);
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
        if (pursuit.predicted()) mob.intercepts++;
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
}
