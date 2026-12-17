package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.EdgeTuning;
import dev.alex.mobai.ai.SpatialIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Owns a short cover cycle. A missed window hands control back to the tempo planner. */
final class EdgePlan {
    private enum Phase { APPROACH, HIDE, PEEK, RETURN, CROSS }

    private CoverEdge edge;
    private EdgeTuning tuning = EdgeTuning.DEFAULT;
    private Phase phase;
    private int deadline;
    private int retry;
    private int shots;
    private BlockPos avoid;
    private int avoidUntil;
    private int peekLead;
    private boolean drawSideAdjusted;
    private boolean firstDrawChoice = true;
    private int exposedSince = -1;
    private boolean corrected;
    private Vec3 mealSpot;

    boolean canDraw() {
        return edge == null || phase == Phase.HIDE || phase == Phase.PEEK;
    }

    boolean peeking() {
        return edge != null && phase == Phase.PEEK;
    }

    boolean active() {
        return edge != null;
    }

    double risk(Ranger mob, Vec3 observer) {
        return edge == null ? 0 : mob.exchanges.risk(edge.peek().add(0, mob.getEyeHeight(), 0), observer);
    }

    /** Finish stepping behind a known post at item-use speed. Revalidate it
     * against new sightings and hand it back to the normal cycle after eating. */
    boolean tuck(ServerLevel level, Ranger mob, SightHistory sight) {
        if (edge == null || sight.lastSeen == null || sight.unseen > 60 || !near(level, mob)
                || !edge.protectedAt(level, mob, sight.lastSeen, edge.hide())) return false;
        phase = Phase.RETURN;
        // Eating calls tuck every tick. Keep a live margin after the meal
        // instead of letting the original approach deadline expire in cover.
        deadline = Math.max(deadline, mob.tickCount + 16);
        if (mob.profile().has(RangerProfile.Trait.FOOTWORK)) {
            if (mealSpot == null || !edge.protectedAt(level, mob, sight.lastSeen, mealSpot)) {
                mealSpot = centerShadow(level, mob, sight, true);
                if (!mealSpot.equals(edge.hide())) mob.metrics().coverCorrections++;
            }
            if (!CoverEdge.clearWalk(level, mob, mob.position(), mealSpot)) return false;
            mob.exchanges.action = "tucked_meal";
            mob.edgeStep(mealSpot);
        } else mob.edgeStep(edge.hide());
        return true;
    }

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, RangerPlan movement) {
        int now = mob.tickCount;
        mealSpot = null;
        tuning = mob.profile().edgeTuning();
        Vec3 eye = sight.lastSeen;
        double gap = mob.getEyePosition().distanceTo(eye);
        // Peeking behind a post is for an opponent who can shoot back. If a
        // visible player is charging with a sword (or sprinting in armour),
        // waiting out the cover cycle only gives away the approach.
        if (mob.profile().shootsRushers() && mob.getTarget() != null
                && (sight.unseen == 0
                    ? !sight.last.using() && (!sight.last.bow() || mob.exchanges.rushesMelee())
                    : mob.exchanges.rushesMelee())) {
            return abandon(mob);
        }
        // A benchmark camper keeps its post long after a player would assume
        // the ranger has given up; everyone else keeps the original limits.
        int farLimit = mob.profile().camping() ? 76 : 56;
        int unseenLimit = mob.profile().camping() ? 240 : 60;
        if (gap < 8 || gap > farLimit || sight.unseen > unseenLimit
                || sight.unseen == 0 && !(mob.getTarget() instanceof Player) && !sight.last.bow()) {
            return abandon(mob);
        }
        if (edge == null) {
            if (now < retry || sight.unseen > 6 || !mob.onGround()
                    || mob.isUsingItem() && mob.getTicksUsingItem() >= 12) return false;
            retry = now + 16;
            edge = CoverEdge.find(level, mob, mob.terrain, eye, now < avoidUntil ? avoid : null, null, false, tuning);
            if (edge == null) return false;
            corrected = false;
            if (mob.profile().avoidsLanes() && !mob.exchanges.mobileDuel() && risk(mob, eye) >= 5) return abandon(mob);
            movement.reset();
            phase = Phase.APPROACH;
            deadline = now + 55;
            shots = 0;
            if (!near(level, mob) && (!SpatialIndex.of(level).requestWalk()
                    || !movement.divert(mob, BlockPos.containing(edge.hide()), eye))) return abandon(mob);
        }
        if (now >= deadline || !CoverMemory.solid(level, edge.post())) return abandon(mob);
        if (phase == Phase.APPROACH && !near(level, mob)) {
            if (mob.getNavigation().isDone() && mob.onGround()) return abandon(mob);
            mob.setSprinting(true);
            return true;
        }
        mob.setSprinting(false);
        // The opponent has already answered this exact opening. Try another
        // post or the other side; if neither is reachable, stop feeding them
        // the same shot and hand the fight to the mobile planner.
        if (phase == Phase.HIDE && mob.profile().spotAware() && edge != null
                && (mob.positions.shouldRelocate(edge.peek(), now)
                    || mob.positions.punishedSpot(edge.peek(), now))) {
            mob.positions.relocationWanted();
            if (rotate(level, mob, eye, false) || switchSide(level, mob, eye)) {
                mob.positions.relocated();
                return true;
            }
            mob.positions.relocationFailed();
            mob.positions.beginDynamic(now, 50);
            return abandon(mob);
        }
        if (phase == Phase.PEEK) {
            if (mob.profile().has(RangerProfile.Trait.FOOTWORK)) {
                mob.exchanges.action = "peek";
                // The shoulder can clear a post well before the eye does.
                // Allow the short transition to a shot, not a long wait at
                // a blocked angle. Try the other side once, then move on.
                if (!edge.protectedAt(level, mob, eye, mob.position())) {
                    if (exposedSince < 0) exposedSince = now;
                    if (now - exposedSince >= 16 && mob.getTicksUsingItem() >= 20) {
                        if (corrected || !switchSide(level, mob, eye)) return abandon(mob);
                        corrected = true;
                        mob.metrics().coverCorrections++;
                        return true;
                    }
                } else exposedSince = -1;
            }
            // Don't wait exposed at a stale angle if the target has moved.
            if (mob.position().distanceToSqr(edge.peek()) < 0.08 * 0.08) deadline = Math.min(deadline, now + 3);
            mob.edgeStep(edge.peek());
            return true;
        }
        if (!edge.protectedAt(level, mob, eye, edge.hide())) {
            CoverEdge aligned = CoverEdge.around(level, mob, eye, edge.post(), null, tuning);
            if (aligned == null || phase == Phase.CROSS
                    || !CoverEdge.clearWalk(level, mob, mob.position(), aligned.hide())) return abandon(mob);
            edge = aligned;
        }
        if (phase == Phase.APPROACH) {
            phase = Phase.RETURN;
            deadline = now + 16;
        }
        if (phase == Phase.CROSS && (RangerPlan.incomingArrow(level, mob) != null
                || !CoverEdge.clearWalk(level, mob, mob.position(), edge.hide()))) return abandon(mob);
        // A small correction inside the same shadow can overlap the draw.
        double tolerance = phase == Phase.HIDE && mob.profile().has(RangerProfile.Trait.FOOTWORK) ? 0.24 : 0.065;
        if (!mob.onGround() || mob.position().distanceToSqr(edge.hide()) > tolerance * tolerance
                || !edge.protectedAt(level, mob, eye, mob.position())) {
            if (phase == Phase.HIDE) {
                if (!mob.profile().has(RangerProfile.Trait.FOOTWORK) || !near(level, mob)) return abandon(mob);
                phase = Phase.RETURN;
                deadline = now + 10;
                mob.metrics().coverCorrections++;
            }
            towardCover(mob);
            return true;
        }
        if (phase != Phase.HIDE) {
            if (phase == Phase.CROSS) mob.coverChanges++;
            if (shots >= tuning.shotsBeforeTurn()) {
                if (tuning.movePost() && rotate(level, mob, eye, false)) return true;
                // No safe crossing: vary the side instead of repeating the same peek.
                shots = 0;
                if (tuning.swapSide() && switchSide(level, mob, eye)) return true;
            }
            if (mob.profile().has(RangerProfile.Trait.FOOTWORK) && phase == Phase.RETURN
                    && (sight.motion.horizontalDistanceSqr() > 0.0025 || sight.prepared())) {
                Vec3 safer = centerShadow(level, mob, sight, false);
                if (!safer.equals(edge.hide())) {
                    edge = new CoverEdge(edge.post(), safer, edge.peek(), edge.score());
                    mob.metrics().coverCorrections++;
                }
            }
            phase = Phase.HIDE;
            peekLead = mob.profile().timedPeek() ? coveredTravel(level, mob, sight) : 0;
            // Reappearance timing is itself a tell. After a punished peek,
            // return at a less regular interval instead of the same cadence.
            int wait = 36;
            if (mob.profile().spotAware() && mob.positions.punishedRecently(now)) {
                wait = 26 + mob.getRandom().nextInt(16);
            }
            deadline = now + wait;
        }
        if (mob.isUsingItem() && mob.getTicksUsingItem() >= 20 - peekLead) {
            if (!CoverEdge.clearWalk(level, mob, mob.position(), edge.peek())) return abandon(mob);
            if (mob.profile().timedPeek() && !drawSideAdjusted && sight.prepared()) {
                // A held draw at the expected opening cannot hit a new side.
                // Vary the side rather than leaning into the prepared arrow.
                boolean flip = firstDrawChoice || mob.getRandom().nextBoolean();
                firstDrawChoice = false;
                drawSideAdjusted = true;
                if (flip && switchSide(level, mob, eye)) return true;
            }
            drawSideAdjusted = false;
            phase = Phase.PEEK;
            exposedSince = -1;
            deadline = now + 36;
            // Count the exposure itself, not only successful releases: a
            // human can punish the appearance before the ranger fires.
            mob.positions.recordAppearance(edge.peek(), now);
            mob.edgeStep(edge.peek());
        } else {
            if (mob.profile().has(RangerProfile.Trait.FOOTWORK)) mob.exchanges.action = "tucked";
            mob.edgeStep(edge.hide());
        }
        return true;
    }

    /** Maximize the worst clearance across plausible next viewing angles.
     * The current eye must still be fully screened, even if the predicted
     * movement reverses. Keep the original peek and its clear return lane. */
    private Vec3 centerShadow(ServerLevel level, Ranger mob, SightHistory sight, boolean meal) {
        Vec3 eye = sight.lastSeen;
        Vec3 forward = eye.subtract(edge.hide()).horizontal().normalize();
        Vec3 across = new Vec3(-forward.z, 0, forward.x);
        Vec3 future = eye.add(sight.motion.horizontal().scale(meal ? 10 : 6));
        Vec3 step = edge.peek().subtract(edge.hide()).normalize();
        var column = CoverMemory.column(level, edge.post());
        Vec3 best = edge.hide();
        int high = -1;
        // A meal lasts much longer than a peek. Test both sides of the
        // original hide point and a second strip closer to the wall, where
        // the same post screens a wider range of opponent movement.
        for (int i = 0; i < (meal ? 22 : 7); i++) {
            int j = i % 11;
            double offset = ((j + 1) / 2) * (j % 2 == 0 ? 0.055 : -0.055);
            Vec3 feet = edge.hide().add(step.scale(offset));
            if (i >= 11) feet = feet.add(forward.scale(0.20));
            if (!edge.protectedAt(level, mob, eye, feet)
                    || !CoverEdge.clearWalk(level, mob, edge.hide(), feet)
                    || !CoverEdge.clearWalk(level, mob, mob.position(), feet)) continue;
            var body = mob.getDimensions(mob.getPose()).makeBoundingBox(feet);
            int margin = clearance(column, body, eye, future, across, meal);
            if (margin > high) {
                high = margin;
                best = feet;
                if (high == 6) break;
            }
        }
        return best;
    }

    private static int clearance(AABB column, AABB body, Vec3 eye, Vec3 future, Vec3 across, boolean meal) {
        for (int j = 1; j <= 6; j++) {
            Vec3 shift = across.scale(j * (meal ? 0.55 : 0.30));
            var padded = body.inflate(j * (meal ? 0.012 : 0.03), 0.002, j * (meal ? 0.012 : 0.03));
            if (!CoverMemory.hides(column, eye, padded)
                    || !CoverMemory.hides(column, future.add(shift), padded)
                    || !CoverMemory.hides(column, future.subtract(shift), padded)) return j - 1;
        }
        return 6;
    }

    /** Overlap the last part of the draw with the blind part of the step.
     * Find the tangent to the post, not the end of the peek (which includes
     * spare travel). Round down and leave a tick of margin for momentum. */
    private int coveredTravel(ServerLevel level, Ranger mob, SightHistory sight) {
        Vec3 eye = sight.lastSeen;
        // Against a held draw count only fully screened travel. Otherwise
        // time the opening to the eye, so a safe reload doesn't cost a turn.
        boolean guarded = mob.profile().has(RangerProfile.Trait.FOOTWORK) && sight.prepared();
        var column = CoverMemory.column(level, edge.post());
        Vec3 start = mob.profile().has(RangerProfile.Trait.FOOTWORK)
                ? edge.hide().add(0, mob.getEyeHeight(), 0) : mob.getEyePosition();
        Vec3 end = edge.peek().add(0, mob.getEyeHeight(), 0);
        double low = 0, high = 1;
        for (int i = 0; i < 6; i++) {
            double mid = (low + high) / 2;
            boolean covered = guarded
                    ? CoverMemory.hides(column, eye, mob.getBoundingBox().move(start.lerp(end, mid).subtract(mob.getEyePosition())))
                    : column.clip(start.lerp(end, mid), eye).isPresent();
            if (covered) low = mid;
            else high = mid;
        }
        // On ordinary ground a drawing ranger walks about 0.043 blocks/tick.
        return Math.clamp((int) (low * start.distanceTo(end) / 0.043) - 1, 0, 16);
    }

    void released(ServerLevel level, Ranger mob, SightHistory sight) {
        mob.peekShots++;
        corrected = false;
        mob.positions.recordRelease(mob.position(), mob.tickCount);
        drawSideAdjusted = false;
        phase = Phase.RETURN;
        deadline = mob.tickCount + 16;
        if (++shots >= tuning.shotsBeforeTurn() && tuning.movePost()
                && !sight.last.using() && RangerPlan.incomingArrow(level, mob) == null
                && rotate(level, mob, sight.lastSeen, true)) return;
        // Override this tick's outward input immediately; the bow slowdown is gone.
        mob.edgeStep(edge.hide());
    }

    private boolean rotate(ServerLevel level, Ranger mob, Vec3 eye, boolean window) {
        mob.rotateTries++;
        CoverEdge next = CoverEdge.find(level, mob, mob.terrain, eye, edge.post(), edge, window, tuning);
        if (next == null) return false;
        edge = next;
        phase = Phase.CROSS;
        deadline = mob.tickCount + 40;
        shots = 0;
        towardCover(mob);
        return true;
    }

    /** Use the other side of the current post even when the tuning forbids it. */
    private boolean switchSide(ServerLevel level, Ranger mob, Vec3 eye) {
        CoverEdge other = CoverEdge.around(level, mob, eye, edge.post(), edge.peek(), tuning);
        if (other == null || !CoverEdge.clearWalk(level, mob, mob.position(), other.hide())) return false;
        edge = other;
        mob.sideSwaps++;
        shots = 0;
        phase = Phase.RETURN;
        deadline = mob.tickCount + 12;
        towardCover(mob);
        return true;
    }

    private void towardCover(Ranger mob) {
        Vec3 point = edge.hide();
        mob.setSprinting(phase == Phase.CROSS && mob.position().distanceToSqr(point) > 1);
        mob.edgeStep(point);
    }

    private boolean near(ServerLevel level, Ranger mob) {
        return mob.onGround() && mob.position().distanceToSqr(edge.hide()) <= 1.6 * 1.6
                && CoverEdge.clearWalk(level, mob, mob.position(), edge.hide());
    }

    private boolean abandon(Ranger mob) {
        drawSideAdjusted = false;
        if (edge != null) {
            avoid = edge.post();
            avoidUntil = mob.tickCount + 65;
            retry = mob.tickCount + 15;
            mob.getNavigation().stop();
            edge = null;
        }
        return false;
    }
}
