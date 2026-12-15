package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.EdgeTuning;
import dev.alex.mobai.ai.SpatialIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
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
    private int counterWait;
    private int nextArrowScan;
    private int peekLead;
    private boolean drawSideAdjusted;
    private boolean firstDrawChoice = true;

    boolean canDraw() {
        return edge == null || phase == Phase.HIDE || phase == Phase.PEEK;
    }

    boolean peeking() {
        return edge != null && phase == Phase.PEEK;
    }

    /** This peek is within two ticks of being abandoned. */
    boolean closing(int now) {
        return peeking() && deadline - now <= 2;
    }

    int deadline() {
        return deadline;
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
        deadline = mob.tickCount + 16;
        mob.edgeStep(edge.hide());
        return true;
    }

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, RangerPlan movement,
                 OpponentModel opponent) {
        int now = mob.tickCount;
        tuning = mob.profile().edgeTuning();
        if (mob.profile().adaptivePost() && mob.getTarget() != null
                && mob.getTarget().isHolding(Items.BOW) && !mob.exchanges.rushesMelee()
                && !opponent.retreats()) {
            tuning = mob.profile().holdTuning();
        }
        Vec3 eye = sight.lastSeen;
        if (mob.profile().dodgesInCover() && mob.onGround() && now >= nextArrowScan) {
            nextArrowScan = now + 2;
            if (RangerPlan.incomingArrow(level, mob) != null) return evade(mob);
        }
        double gap = mob.getEyePosition().distanceTo(eye);
        // Peeking behind a post is for an opponent who can shoot back. If a
        // visible player is charging with a sword (or sprinting in armour),
        // waiting out the cover cycle only gives away the approach.
        if (mob.profile().shootsRushers() && mob.getTarget() != null
                && (sight.unseen == 0
                    ? !mob.getTarget().isUsingItem()
                        && (!mob.getTarget().isHolding(Items.BOW) || mob.exchanges.rushesMelee())
                    : mob.exchanges.rushesMelee())) {
            return abandon(mob);
        }
        // A benchmark camper keeps its post long after a player would assume
        // the ranger has given up; everyone else keeps the original limits.
        int farLimit = mob.profile().camping() ? 76 : 56;
        int unseenLimit = mob.profile().camping() ? 240 : 60;
        if (gap < 8 || gap > farLimit || sight.unseen > unseenLimit
                || sight.unseen == 0 && !(mob.getTarget() instanceof Player) && !mob.getTarget().isHolding(Items.BOW)) {
            return abandon(mob);
        }
        if (edge == null) {
            if (now < retry || sight.unseen > 6 || !mob.onGround()
                    || mob.isUsingItem() && mob.getTicksUsingItem() >= 12) return false;
            retry = now + 16;
            edge = CoverEdge.find(level, mob, mob.terrain, eye, now < avoidUntil ? avoid : null, null, false, tuning);
            if (edge == null) return false;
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
        if (!mob.onGround() || mob.position().distanceToSqr(edge.hide()) > 0.065 * 0.065
                || !edge.protectedAt(level, mob, eye, mob.position())) {
            if (phase == Phase.HIDE) return abandon(mob);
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
            phase = Phase.HIDE;
            peekLead = mob.profile().timedPeek() ? coveredTravel(level, mob, eye) : 0;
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
            if (mob.profile().shiftsPeekForDraw() && !drawSideAdjusted && readyToLoose(mob)) {
                // A held draw at the expected opening cannot hit a new side.
                // Vary the side rather than leaning into the prepared arrow.
                boolean flip = firstDrawChoice || mob.getRandom().nextBoolean();
                firstDrawChoice = false;
                drawSideAdjusted = true;
                if (flip && switchSide(level, mob, eye)) return true;
            }
            if (tuning.counterFire() && readyToLoose(mob) && counterWait++ < 12) {
                // Stepping out into a fully drawn bow trades shots at best. Wait
                // a few ticks for the opponent to release or lose the draw; the
                // cap keeps a standoff from becoming a stall.
                deadline = now + 36;
                mob.edgeStep(edge.hide());
                return true;
            }
            counterWait = 0;
            drawSideAdjusted = false;
            phase = Phase.PEEK;
            deadline = now + 36;
            // Count the exposure itself, not only successful releases: a
            // human can punish the appearance before the ranger fires.
            mob.positions.recordAppearance(edge.peek(), now);
            mob.edgeStep(edge.peek());
        } else {
            counterWait = 0;
            mob.edgeStep(edge.hide());
        }
        return true;
    }

    /** Overlap the last part of the draw with the blind part of the step.
     * Find the tangent to the post, not the end of the peek (which includes
     * spare travel). Round down and leave a tick of margin for momentum. */
    private int coveredTravel(ServerLevel level, Ranger mob, Vec3 eye) {
        var column = CoverMemory.column(level, edge.post());
        Vec3 start = mob.getEyePosition();
        Vec3 end = edge.peek().add(0, mob.getEyeHeight(), 0);
        double low = 0, high = 1;
        for (int i = 0; i < 6; i++) {
            double mid = (low + high) / 2;
            if (column.clip(start.lerp(end, mid), eye).isPresent()) low = mid;
            else high = mid;
        }
        // On ordinary ground a drawing ranger walks about 0.043 blocks/tick.
        return Math.clamp((int) (low * start.distanceTo(end) / 0.043) - 1, 0, 16);
    }

    void released(ServerLevel level, Ranger mob, SightHistory sight) {
        mob.peekShots++;
        mob.positions.recordRelease(mob.position(), mob.tickCount);
        counterWait = 0;
        drawSideAdjusted = false;
        phase = Phase.RETURN;
        deadline = mob.tickCount + 16;
        if (++shots >= tuning.shotsBeforeTurn() && tuning.movePost()
                && !mob.getTarget().isUsingItem() && RangerPlan.incomingArrow(level, mob) == null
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

    /** Whether the opponent currently holds a nearly or fully drawn bow. */
    private static boolean readyToLoose(Ranger mob) {
        LivingEntity target = mob.getTarget();
        return target != null && target.isHolding(Items.BOW) && target.isUsingItem()
                && target.getUseItem().is(Items.BOW) && target.getTicksUsingItem() >= 18;
    }

    private boolean near(ServerLevel level, Ranger mob) {
        return mob.onGround() && mob.position().distanceToSqr(edge.hide()) <= 1.6 * 1.6
                && CoverEdge.clearWalk(level, mob, mob.position(), edge.hide());
    }

    /** Drop the current cover cycle so the ordinary plan can sidestep. */
    private boolean evade(Ranger mob) {
        counterWait = 0;
        drawSideAdjusted = false;
        if (edge != null) {
            mob.getNavigation().stop();
            edge = null;
        }
        retry = mob.tickCount + 12;
        return false;
    }

    private boolean abandon(Ranger mob) {
        counterWait = 0;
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
