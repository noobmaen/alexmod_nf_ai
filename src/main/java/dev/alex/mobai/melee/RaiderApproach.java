package dev.alex.mobai.melee;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Long-range cover approach for the tournament raider. Instead of scanning a
 * few blocks around its own feet, it plans a route across the arena: a flanking
 * curve through hidden waypoints toward a staging cell on the target's blind
 * side, then a timed sprint-jump pounce. The route is based on the last
 * sighting and a scenario hint, never on live omniscient tracking.
 */
final class RaiderApproach {
    private static final int MAX_ROUTE = 9;

    private Vec3 eye;
    private Vec3 feet;
    private Vec3 facing = Vec3.ZERO;
    private float yaw;
    private boolean drawing;
    private int seenAt = -1;
    private Vec3 lastKnown;
    private Vec3 lastKnownEye;
    private Vec3 plannedFor;
    private float plannedYaw;

    private final List<Vec3> route = new ArrayList<>();
    private int routeIndex;
    private int nextPlan;
    private int nextRoute;
    private int nextStageProbe;
    private int nextOrbit;
    private double orbitAngle;
    private int stageTicks;
    private Vec3 progressAt;
    private int nextProgress;
    private int nextDeparture;
    private int departureTicks;
    private int nextCommitMove;
    private int routeStuck;
    private boolean stageHidden;
    private int failedHops;
    private boolean committed;
    private boolean routeReady;

    void reset() {
        eye = null;
        feet = null;
        facing = Vec3.ZERO;
        lastKnown = null;
        lastKnownEye = null;
        plannedFor = null;
        route.clear();
        routeIndex = 0;
        nextPlan = 0;
        nextRoute = 0;
        nextStageProbe = 0;
        nextOrbit = 0;
        orbitAngle = 0;
        stageTicks = 0;
        progressAt = null;
        nextProgress = 0;
        nextDeparture = 0;
        departureTicks = 0;
        nextCommitMove = 0;
        routeStuck = 0;
        stageHidden = false;
        failedHops = 0;
        committed = false;
        routeReady = false;
        seenAt = -1;
    }

    void observe(LivingEntity target, int now) {
        eye = target.getEyePosition();
        feet = target.position();
        facing = target.getLookAngle().horizontal();
        if (facing.lengthSqr() > 1.0E-4) facing = facing.normalize();
        yaw = target.getYRot();
        drawing = target.isUsingItem() && target.isHolding(Items.BOW);
        seenAt = now;
        lastKnown = feet;
        lastKnownEye = eye;
    }

    /** Enter the final chase; the ordinary melee attack takes over from here. */
    void contact() {
        committed = true;
        route.clear();
        routeIndex = 0;
    }

    /**
     * @return true while the planner is driving movement. False means the
     *     caller may use its ordinary direct chase.
     */
    boolean tick(ServerLevel level, Melee mob, LivingEntity target, boolean visible, int now) {
        if (visible && target != null) observe(target, now);
        if (!visible && lastKnown == null && mob.approachHint() == null) return false;

        Vec3 goalFeet;
        Vec3 goalEye;
        float goalYaw;
        if (visible && target != null) {
            goalFeet = target.position();
            goalEye = target.getEyePosition();
            goalYaw = target.getYRot();
        } else if (!visible && mob.lastAttackerPos() != null
                && now - mob.lastAttackerAt() < 80) {
            goalFeet = mob.lastAttackerPos();
            goalEye = goalFeet.add(0, 1.62, 0);
            goalYaw = yaw;
            lastKnown = goalFeet;
            lastKnownEye = goalEye;
        } else if (lastKnown != null) {
            goalFeet = lastKnown;
            goalEye = lastKnownEye;
            goalYaw = yaw;
        } else {
            BlockPos hint = mob.approachHint();
            goalFeet = Vec3.atBottomCenterOf(hint);
            goalEye = goalFeet.add(0, 1.62, 0);
            goalYaw = 0;
            lastKnown = goalFeet;
            lastKnownEye = goalEye;
        }
        if (!visible && now - seenAt > 120 * 20) {
            mob.setTarget(null);
            mob.getNavigation().stop();
            mob.setSprinting(false);
            return false;
        }

        mob.targetVisible = visible;
        boolean concealed = hidden(level, mob, goalEye, mob.position());
        mob.raiderHiddenTicks += concealed ? 1 : 0;
        mob.raiderExposedTicks += concealed ? 0 : 1;
        if (visible) mob.getLookControl().setLookAt(goalEye.x, goalEye.y, goalEye.z, 45, 30);

        // A raider spawned on a deck must first reach its own stairs. Trying
        // to navigate straight across the void is what pins it to the spawn
        // lip while arrows accumulate.
        BlockPos departure = mob.departureHint();
        if (departure != null) {
            Vec3 foot = Vec3.atBottomCenterOf(departure);
            if (mob.position().distanceTo(foot) < 4.0 || departureTicks++ > 240) {
                mob.clearDepartureHint();
                departureTicks = 0;
            } else if (!visible || mob.position().distanceTo(goalFeet) > 18) {
                mob.shieldUp(mob.hasShield() && (visible || mob.approachHint() != null));
                mob.setSprinting(true);
                if (!canPath(mob)) return true;
                if (now >= nextDeparture) {
                    nextDeparture = now + 8;
                    var path = mob.getNavigation().createPath(departure, 4, 96);
                    if (path != null && path.canReach()) {
                        mob.getNavigation().moveTo(path, 1.0);
                    } else {
                        mob.getNavigation().moveTo(foot.x, foot.y, foot.z, 1.0);
                    }
                }
                return true;
            }
        }
        double gap = mob.position().distanceTo(goalFeet);
        double horizontal = mob.position().subtract(goalFeet).horizontal().distanceTo(Vec3.ZERO);
        double vertical = Math.abs(mob.getY() - goalFeet.y);
        // The final chase starts once the target is visible and either close,
        // not covering this side, or already in close-quarters range. Do not
        // call a target five blocks above a deck "close": that is a job for a
        // stair/undercroft route, not a wall push.
        if (visible && target != null) {
            double alignment = facing.dot(mob.position().subtract(goalFeet).horizontal().normalize());
            boolean aimed = drawing && alignment > 0.55;
            // No cover is more expensive than a straight sprint. With the
            // shield up through the open stretch, close early instead of
            // circling the arena while arrows accumulate.
            double commitGap = mob.hasShield() ? 24.0 : aimed ? 5.2 : 18.0;
            if (routeReady && !stageHidden && horizontal < 30.0 && vertical < 2.0 || gap < 3.2 && vertical < 1.6
                    || horizontal < commitGap && vertical < 2.0 || committed && vertical < 2.0 && gap < 26) {
                commit(level, mob, target, now);
                return true;
            }
        }

        boolean needsPlan = !routeReady || plannedFor == null
                || plannedFor.distanceToSqr(goalFeet) > 16
                || Math.abs(deltaAngle(plannedYaw, goalYaw)) > 1.8 && visible;
        if (needsPlan && now >= nextPlan) plan(level, mob, goalFeet, goalEye, goalYaw, now);

        mob.raiderRouteIndex = routeIndex;
        mob.raiderStageTicks = stageTicks;
        if (routeIndex < route.size() && now >= nextProgress) {
            nextProgress = now + 12;
            if (progressAt != null && progressAt.distanceToSqr(mob.position()) < 0.09) {
                if (++routeStuck >= 2) {
                    routeIndex++;
                    routeStuck = 0;
                    failedHops = 0;
                    nextRoute = now;
                }
            } else {
                routeStuck = 0;
            }
            progressAt = mob.position();
        }
        if (routeIndex < route.size()) {
            follow(level, mob, now);
            return true;
        }

        // The staging cell is reached. Wait briefly for a clean commitment,
        // then keep searching toward the last sighting: a defender on a deck
        // must be climbed after, not stared at from below.
        stageTicks++;
        if (visible && target != null && stageTicks > 10) {
            commit(level, mob, target, now);
            return true;
        }
        if (!visible && mob.position().distanceTo(goalFeet) < 13) {
            // The last sighting is behind a trunk or lip. Clear the corners in
            // a short orbit instead of holding a blind line forever.
            if (now >= nextOrbit && canPath(mob)) {
                nextOrbit = now + 11;
                orbitAngle += 0.82;
                for (double radius : new double[]{3.5, 5.0, 6.5}) {
                    Vec3 probe = goalFeet.add(Math.cos(orbitAngle) * radius, 0,
                            Math.sin(orbitAngle) * radius);
                    Vec3 cell = standableOrNull(level, mob, probe, 2);
                    if (cell == null) continue;
                    var path = mob.getNavigation().createPath(BlockPos.containing(cell), 2, 96);
                    if (path != null && path.canReach()) {
                        mob.getNavigation().moveTo(path, 1.0);
                    } else if (CoverEdge.clearWalk(level, mob, mob.position(), cell)) {
                        mob.forcedStep(cell);
                    } else {
                        mob.getNavigation().moveTo(cell.x, cell.y, cell.z, 1.0);
                    }
                    break;
                }
            }
        }
        if (stageTicks > 24) {
            mob.setSprinting(true);
            if (!canPath(mob)) return true;
            var direct = mob.getNavigation().createPath(BlockPos.containing(goalFeet), 8, 128);
            if (direct != null && direct.canReach()) {
                mob.getNavigation().moveTo(direct, 1.0);
            } else {
                mob.getNavigation().moveTo(goalFeet.x, goalFeet.y, goalFeet.z, 1.0);
            }
            if (stageTicks > 300) {
                mob.clearApproachHint();
                mob.setTarget(null);
                mob.getNavigation().stop();
                mob.setSprinting(false);
                return false;
            }
        } else {
            hold(level, mob, goalEye, now);
        }
        return true;
    }

    private void commit(ServerLevel level, Melee mob, LivingEntity target, int now) {
        if (!committed) mob.raiderCommits++;
        committed = true;
        route.clear();
        routeIndex = 0;
        mob.setSprinting(true);
        mob.getLookControl().setLookAt(target, 45, 30);
        // Direct steering follows the live target instead of snapping to the
        // centre of its current block. That removes the last-metre turns and
        // lets the move controller sprint-jump in a straight line.
        if (mob.targetVisible && directChase(level, mob, target)) {
            mob.raiderDirectTicks++;
            mob.forcedStep(target.position());
            return;
        }
        if (!canPath(mob)) return;
        var navigation = mob.getNavigation();
        boolean sameTarget = navigation.getPath() != null && !navigation.getPath().isDone()
                && target.blockPosition().equals(navigation.getTargetPos());
        if (now >= nextCommitMove || !sameTarget) {
            nextCommitMove = now + 12;
            var path = navigation.createPath(target.blockPosition(), 1, 128);
            if (path != null && path.canReach()) {
                navigation.moveTo(path, 1.0);
            } else {
                navigation.moveTo(target.blockPosition().getX() + 0.5, target.getY(),
                        target.blockPosition().getZ() + 0.5, 1.0);
            }
        }
    }

    private static boolean directChase(ServerLevel level, Melee mob, LivingEntity target) {
        Vec3 goal = target.position();
        Vec3 from = mob.onGround() ? mob.position() : new Vec3(mob.getX(), goal.y, mob.getZ());
        if (Math.abs(from.y - goal.y) > 0.01) {
            // A jumping target should not break steering: follow its ground
            // column when the mob itself is standing.
            if (mob.onGround() && Math.abs(target.getY() - mob.getY()) <= 1.2) {
                goal = new Vec3(goal.x, mob.getY(), goal.z);
            } else {
                return false;
            }
        }
        return CoverEdge.clearWalk(level, mob, from, goal);
    }

    private void hold(ServerLevel level, Melee mob, Vec3 goalEye, int now) {
        mob.setSprinting(false);
        mob.getNavigation().stop();
        if (now >= nextStageProbe) {
            nextStageProbe = now + 14;
            Vec3 direction = goalEye.subtract(mob.getEyePosition()).horizontal();
            if (direction.lengthSqr() > 0.01) {
                direction = direction.normalize();
                Vec3 side = new Vec3(-direction.z, 0, direction.x);
                double sign = ((now / 14) & 1) == 0 ? 1 : -1;
                Vec3 probe = mob.position().add(side.scale(sign * 0.7));
                if (CoverEdge.clearWalk(level, mob, mob.position(), probe)) mob.forcedStep(probe);
            }
        }
    }

    private void follow(ServerLevel level, Melee mob, int now) {
        Vec3 waypoint = route.get(routeIndex);
        double distance = mob.position().distanceTo(waypoint);
        if (distance < 1.35) {
            routeIndex++;
            stageTicks = 0;
            failedHops = 0;
            return;
        }
        mob.setSprinting(true);
        if (!canPath(mob)) return;
        if (distance <= 2.5 && CoverEdge.clearWalk(level, mob, mob.position(), waypoint)) {
            if (now >= nextRoute) {
                mob.forcedStep(waypoint);
                nextRoute = now + 4;
            }
            return;
        }
        if (now < nextRoute) return;
        var navigation = mob.getNavigation();
        BlockPos goal = BlockPos.containing(waypoint);
        if (navigation.getPath() != null && !navigation.getPath().isDone()
                && goal.equals(navigation.getTargetPos())) {
            return;
        }
        if (!SpatialIndex.of(level).requestWalk()) return;
        nextRoute = now + 10;
        var path = navigation.createPath(goal, 4, 96);
        if (path != null && path.canReach() && navigation.moveTo(path, 1.0)) {
            failedHops = 0;
            return;
        }
        // The pathfinder can decline a cell at the edge of a platform even
        // when the cell itself is standable. Let vanilla travel smooth a path
        // toward it before abandoning the hop.
        mob.getNavigation().moveTo(waypoint.x, waypoint.y, waypoint.z, 1.0);
        if (++failedHops >= 2) {
            routeIndex++;
            failedHops = 0;
            nextRoute = now + 4;
        }
    }

    private void plan(ServerLevel level, Melee mob, Vec3 goalFeet, Vec3 goalEye, float goalYaw, int now) {
        route.clear();
        routeIndex = 0;
        stageTicks = 0;
        failedHops = 0;
        routeStuck = 0;
        plannedFor = goalFeet;
        plannedYaw = goalYaw;
        nextPlan = now + (mob.targetVisible ? 26 : 48);
        mob.raiderPlans++;

        Vec3 stage = chooseStage(level, mob, goalFeet, goalEye, goalYaw);
        if (stage == null) return;

        boolean shadow = mob.profile() == MeleeProfile.SHADOW;
        double bulge = Math.clamp(mob.position().distanceTo(stage) * 0.22, 2.5, shadow ? 6.0 : 10.0);
        Vec3 direct = stage.subtract(mob.position());
        direct = new Vec3(direct.x, 0, direct.z);
        if (direct.lengthSqr() < 1.0E-4) direct = new Vec3(1, 0, 0);
        Vec3 lateral = new Vec3(-direct.z, 0, direct.x).normalize();
        int[] signs = {1, -1};
        double bestScore = Double.NEGATIVE_INFINITY;
        List<Vec3> best = List.of();
        for (int sign : signs) {
            List<Vec3> candidate = curve(level, mob, stage, direct, lateral.scale(sign), bulge, goalEye);
            if (candidate.isEmpty()) continue;
            double hiddenScore = 0;
            double lastDistance = 0;
            for (Vec3 point : candidate) {
                lastDistance += Math.min(point.distanceTo(mob.position()), 64);
                if (hidden(level, mob, goalEye, point)) hiddenScore += 1;
            }
            double score = hiddenScore * 18 - lastDistance * 0.12;
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        if (best.isEmpty()) {
            best = List.of(stage);
        }
        for (Vec3 point : best) {
            if (route.size() >= MAX_ROUTE) break;
            if (route.isEmpty() && point.distanceToSqr(mob.position()) < 1) continue;
            if (!route.isEmpty() && route.get(route.size() - 1).distanceToSqr(point) < 1.5) continue;
            route.add(point);
        }
        if (route.isEmpty() || route.get(route.size() - 1).distanceToSqr(stage) > 2) route.add(stage);
        if (route.size() > MAX_ROUTE) {
            route.subList(MAX_ROUTE, route.size()).clear();
            route.set(MAX_ROUTE - 1, stage);
        }
        routeIndex = 0;
        routeReady = true;
        mob.raiderRouteLength += route.size();
        Vec3 toStage = stage.subtract(goalFeet).horizontal();
        if (toStage.lengthSqr() > 0.01 && facing.lengthSqr() > 0.01) {
            mob.raiderFlankDeg = (int) Math.round(Math.toDegrees(
                    Math.acos(Math.clamp(facing.dot(toStage.normalize()), -1, 1))));
        }
    }

    /**
     * Sample a curved route and pull each sample to the nearest hidden standable
     * cell. A pro raider uses the whole arena rather than a local cover scan.
     */
    private List<Vec3> curve(ServerLevel level, Melee mob, Vec3 stage, Vec3 direct, Vec3 lateral,
                             double bulge, Vec3 goalEye) {
        List<Vec3> points = new ArrayList<>(MAX_ROUTE);
        int samples = 5;
        for (int i = 1; i <= samples; i++) {
            double t = i / (double) samples;
            Vec3 nominal = mob.position().lerp(stage, t).add(lateral.scale(bulge * Math.sin(Math.PI * t)));
            Vec3 point = coverCell(level, mob, nominal, goalEye);
            if (point == null) return List.of();
            points.add(point);
        }
        return points;
    }

    private Vec3 chooseStage(ServerLevel level, Melee mob, Vec3 goalFeet, Vec3 goalEye, float goalYaw) {
        boolean shadow = mob.profile() == MeleeProfile.SHADOW;
        double[] radii = shadow ? new double[]{2.5, 4.5, 6.5, 8.5} : new double[]{3.5, 5.5, 7.5, 10.5};
        Vec3 forward = facing.lengthSqr() > 0.01 ? facing : yawVector(goalYaw);
        Vec3 bestHidden = null;
        double hiddenScore = Double.NEGATIVE_INFINITY;
        Vec3 bestExposed = null;
        double exposedScore = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 12; i++) {
            double angle = i * Math.PI / 6;
            for (double radius : radii) {
                Vec3 nominal = goalFeet.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
                Vec3 cell = standableOrNull(level, mob, nominal, 1);
                if (cell == null) continue;
                Vec3 bearing = cell.subtract(goalFeet).horizontal();
                if (bearing.lengthSqr() < 0.01) continue;
                bearing = bearing.normalize();
                double separation = Math.acos(Math.clamp(forward.dot(bearing), -1, 1));
                if (separation < 1.05) continue;
                boolean concealed = hidden(level, mob, goalEye, cell);
                double score = (concealed ? 45 : 0) + separation * 5
                        - Math.abs(radius - (shadow ? 4.5 : 5.5)) * 8
                        - mob.position().distanceTo(cell) * 0.2;
                if (concealed) {
                    if (score > hiddenScore) {
                        hiddenScore = score;
                        bestHidden = cell;
                    }
                } else if (score > exposedScore) {
                    exposedScore = score;
                    bestExposed = cell;
                }
            }
        }
        stageHidden = bestHidden != null;
        if (bestHidden != null) return bestHidden;
        if (bestExposed != null) return bestExposed;
        // No ring cell is reachable (for example a target directly below a
        // deck). Use the nearest standable cell to the target and let the
        // navigator find the stairs.
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (Math.abs(dx) < 2 && Math.abs(dz) < 2) continue;
                Vec3 cell = standableOrNull(level, mob,
                        goalFeet.add(dx, 0, dz), 2);
                if (cell != null) return cell;
            }
        }
        return null;
    }

    private Vec3 standableOrNull(ServerLevel level, Melee mob, Vec3 nominal, int maxDown) {
        BlockPos base = BlockPos.containing(nominal);
        for (int dy = 0; dy >= -maxDown; dy--) {
            BlockPos pos = base.above(dy);
            if (mob.isWithinHome(pos) && PositionQuery.canStand(level, mob, pos)) {
                return Vec3.atBottomCenterOf(pos);
            }
        }
        for (int dy = 1; dy <= 3; dy++) {
            BlockPos pos = base.above(dy);
            if (mob.isWithinHome(pos) && PositionQuery.canStand(level, mob, pos)) {
                return Vec3.atBottomCenterOf(pos);
            }
        }
        return null;
    }

    private Vec3 coverCell(ServerLevel level, Melee mob, Vec3 nominal, Vec3 goalEye) {
        Vec3 bestExposed = null;
        double bestExposedDistance = Double.MAX_VALUE;
        Vec3 bestHidden = null;
        double bestHiddenDistance = Double.MAX_VALUE;
        BlockPos center = BlockPos.containing(nominal);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 2; dy >= -2; dy--) {
                    if (nominal.y + dy < nominal.y - 1) continue;
                    BlockPos pos = center.offset(dx, dy, dz);
                    if (!mob.isWithinHome(pos) || !PositionQuery.canStand(level, mob, pos)) continue;
                    Vec3 point = Vec3.atBottomCenterOf(pos);
                    double distance = point.distanceToSqr(nominal);
                    if (distance < bestExposedDistance) {
                        bestExposedDistance = distance;
                        bestExposed = point;
                    }
                    if (distance < bestHiddenDistance && hidden(level, mob, goalEye, point)) {
                        bestHiddenDistance = distance;
                        bestHidden = point;
                    }
                }
            }
        }
        return bestHidden != null ? bestHidden : bestExposed;
    }

    private static boolean hidden(ServerLevel level, Melee mob, Vec3 observerEye, Vec3 feet) {
        if (observerEye == null) return false;
        double eyeHeight = mob.getEyeHeight();
        return !PositionQuery.clearSight(level, mob, observerEye, feet.add(0, 0.25, 0))
                && !PositionQuery.clearSight(level, mob, observerEye, feet.add(0, eyeHeight * 0.65, 0))
                && !PositionQuery.clearSight(level, mob, observerEye, feet.add(0, eyeHeight, 0));
    }

    private static boolean canPath(Melee mob) {
        return mob.onGround() || mob.isInLiquid() || mob.isPassenger();
    }

    private static Vec3 yawVector(float yaw) {
        double radians = Math.toRadians(yaw);
        return new Vec3(-Math.sin(radians), 0, Math.cos(radians));
    }

    private static double deltaAngle(float a, float b) {
        double difference = Math.abs(a - b) % 360;
        return difference > 180 ? 360 - difference : difference;
    }
}
