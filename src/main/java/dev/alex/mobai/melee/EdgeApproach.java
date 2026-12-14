package dev.alex.mobai.melee;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.EdgeTuning;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Chain short, forward-only cover visits. Only observe() sees the opponent. */
final class EdgeApproach {
    private enum Phase { APPROACH, FEINT, TUCK, SLIDE }

    private Vec3 eye;
    private Vec3 feet;
    private int seenAt;
    private boolean drawing;
    private boolean ranged;
    private CoverEdge edge;
    private Phase phase;
    private BlockPos previous;
    private Vec3 lastSlide;
    private int deadline;
    private int nextScan;
    private int nextRoute;
    private int searchTurn;

    void contact() {
        edge = null;
        nextRoute = 0;
    }

    void observe(LivingEntity target, int now) {
        eye = target.getEyePosition();
        feet = target.position();
        ranged = target.isHolding(Items.BOW);
        drawing = ranged && target.isUsingItem();
        seenAt = now;
        searchTurn = 0;
    }

    void tick(ServerLevel level, Melee mob) {
        int now = mob.tickCount;
        if (eye == null || mob.bout() == 0 && now - seenAt >= 120 * 20) {
            mob.setTarget(null);
            mob.getNavigation().stop();
            mob.setSprinting(false);
            return;
        }
        mob.getLookControl().setLookAt(eye.x, eye.y, eye.z, 65, 50);
        double gap = mob.position().distanceTo(feet);
        if (edge != null && (gap < (ranged ? 5 : 12) || now >= deadline || !CoverMemory.solid(level, edge.post()))) {
            leave(mob, 8);
        }
        // Trees only buy time against projectiles. Against a visible sword,
        // walking round them hands over the first hit, so close directly.
        if (edge == null && ranged && gap > 7 && now >= nextScan
                && now - seenAt < 40 && mob.onGround()) {
            nextScan = now + 5;
            edge = choose(level, mob, gap);
            if (edge != null) {
                phase = Phase.APPROACH;
                deadline = now + 40;
                mob.getNavigation().stop();
                nextRoute = now;
            }
        }
        if (edge != null && visit(level, mob)) return;

        // Close the final fraction of a block even if vanilla navigation has
        // already declared the adjacent cell reached.
        if (now == seenAt && gap < 3 && CoverEdge.clearWalk(level, mob, mob.position(), feet)) {
            step(mob, feet);
            return;
        }
        mob.setSprinting(true);
        if (now < nextRoute || !SpatialIndex.of(level).requestWalk()) return;
        nextRoute = now + 7;
        Vec3 dest = feet;
        if (now > seenAt && gap < 2.5) {
            // Look around the last sighting instead of tracking through a wall.
            if (!mob.getNavigation().isDone()) return;
            double angle = searchTurn++ * Math.PI / 2;
            BlockPos probe = BlockPos.containing(feet.add(3 * Math.cos(angle), 0, 3 * Math.sin(angle)));
            if (!mob.isWithinHome(probe) || !PositionQuery.canStand(level, mob, probe)) return;
            dest = Vec3.atBottomCenterOf(probe);
        }
        mob.getNavigation().moveTo(dest.x, dest.y, dest.z, 1.2);
    }

    private CoverEdge choose(ServerLevel level, Melee mob, double gap) {
        CoverEdge best = null;
        double high = Double.NEGATIVE_INFINITY;
        for (BlockPos post : mob.terrain.nearby(level, mob)) {
            if (post.equals(previous) || post.distToCenterSqr(mob.position()) > 9 * 9
                    || !CoverMemory.solid(level, post)) continue;
            CoverEdge candidate = CoverEdge.around(level, mob, eye, post, null, EdgeTuning.DEFAULT);
            if (candidate == null) continue;
            double travel = mob.position().distanceTo(candidate.hide());
            double gain = gap - feet.distanceTo(candidate.hide());
            if (gain < 1.2 || gain < travel * 0.4) continue;
            double score = gain * 1.6 - candidate.score();
            if (score > high) {
                best = candidate;
                high = score;
            }
        }
        if (best != null && lastSlide != null && best.peek().subtract(best.hide()).dot(lastSlide) > 0) {
            CoverEdge opposite = CoverEdge.around(level, mob, eye, best.post(), best.peek(), EdgeTuning.DEFAULT);
            if (opposite != null) best = opposite;
        }
        return best;
    }

    private boolean visit(ServerLevel level, Melee mob) {
        int now = mob.tickCount;
        if (phase == Phase.APPROACH || phase == Phase.TUCK) {
            double distance = mob.position().distanceTo(edge.hide());
            if (distance > 0.09 || !mob.onGround()) {
                if (distance <= 1.6 && CoverEdge.clearWalk(level, mob, mob.position(), edge.hide())) {
                    step(mob, edge.hide());
                } else {
                    mob.setSprinting(true);
                    if (now >= nextRoute && SpatialIndex.of(level).requestWalk()) {
                        nextRoute = now + 10;
                        var path = mob.getNavigation().createPath(BlockPos.containing(edge.hide()), 0, 14);
                        if (path == null || !path.canReach() || !mob.getNavigation().moveTo(path, 1.2)) {
                            leave(mob, 8);
                            return false;
                        }
                    }
                }
                return true;
            }
            if (!edge.protectedAt(level, mob, eye, mob.position())) {
                leave(mob, 5);
                return false;
            }
            if (phase == Phase.TUCK) {
                CoverEdge other = CoverEdge.around(level, mob, eye, edge.post(), edge.peek(), EdgeTuning.DEFAULT);
                if (other != null) edge = other;
                phase = Phase.SLIDE;
            } else {
                // Show one edge briefly against a drawn bow, then change sides.
                // Never wait behind a tree for the opponent to lower their bow.
                phase = drawing && now - seenAt < 20 ? Phase.FEINT : Phase.SLIDE;
                deadline = now + 22;
            }
        }
        Vec3 side = edge.peek().subtract(edge.hide()).normalize();
        Vec3 dest = edge.peek();
        if (phase == Phase.SLIDE) {
            // Clearing the eye isn't enough: make room for the shoulders to
            // pass the corner before handing movement back to the sprint.
            Vec3 wide = dest.add(side.scale(mob.getBbWidth() / 2 + 0.12));
            if (CoverEdge.clearWalk(level, mob, mob.position(), wide)) dest = wide;
        }
        if (mob.position().distanceToSqr(dest) > 0.12 * 0.12) {
            step(mob, dest);
            return true;
        }
        if (phase == Phase.FEINT) {
            phase = Phase.TUCK;
            step(mob, edge.hide());
            return true;
        }
        lastSlide = side;
        mob.edgesPassed++;
        leave(mob, 1);
        return false;
    }

    private static void step(Melee mob, Vec3 point) {
        mob.setSprinting(false);
        mob.edgeStep(point);
    }

    private void leave(Melee mob, int delay) {
        previous = edge.post();
        edge = null;
        mob.getNavigation().stop();
        nextScan = mob.tickCount + delay;
        nextRoute = mob.tickCount;
    }
}
