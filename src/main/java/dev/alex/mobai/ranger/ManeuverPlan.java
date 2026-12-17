package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.tactical.OpponentBelief.Forecast;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Short commitments that can interrupt a peek, draw or chase. A failed
 * route always hands the tick back to the ordinary fighting controller. */
final class ManeuverPlan {
    private enum Intent { ESCAPE, LANE, INITIATIVE }
    private record Option(BlockPos feet, double score, boolean window) {}
    private static final int[] HEIGHTS = {0, 1, -1, 2, -2, -3, -4, -5};
    private final AperturePlan aperture = new AperturePlan();
    private final BreakoutPlan breakout = new BreakoutPlan();
    private Path path;
    private Intent intent;
    private int deadline;
    private int nextEscape;
    private int nextFlank;
    private int nextCheck;
    private Vec3 progress;
    private Vec3 origin;
    private Vec3 observer;
    private int side = 1;
    private int drawUntil;
    private boolean holdWindow;
    private Vec3 exit;
    private int nextExitScan;
    private int jumpUntil;
    private int nextJump;
    private Vec3 jumpFrom;
    private Vec3 jumpTarget;
    private int jumpsWithoutShot;

    boolean escaping() { return intent == Intent.ESCAPE || breakout.active(); }

    boolean jumpPeeking(int now) { return now < jumpUntil; }

    boolean committed(int now) {
        return intent != null || breakout.active() || jumpPeeking(now) || now < drawUntil;
    }

    void released(Ranger mob) {
        if (intent != null) stop(mob);
        drawUntil = 0;
        jumpUntil = 0;
        jumpsWithoutShot = 0;
        aperture.released(mob.tickCount);
    }

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, OpponentModel opponent,
                 RangerPlan movement, EdgePlan edge) {
        ExchangeMemory memory = mob.exchanges;
        boolean failedWindow = false;
        if (mob.profile().kestrel() && intent == null
                && (edge == null || !edge.active())) {
            // A glimpse can refresh the last sighting every jump without
            // ever giving us time to fire. Try twice, then change the angle.
            if (jumpsWithoutShot > 0 && (jumpFrom.distanceToSqr(mob.position()) > 4
                    || jumpTarget.distanceToSqr(sight.lastSeen) > 9)) jumpsWithoutShot = 0;
            failedWindow = jumpsWithoutShot >= 2 && !jumpPeeking(mob.tickCount);
            if (!failedWindow && jumpPeek(level, mob, sight)) {
                aperture.reset();
                return true;
            }
        }
        if (mob.profile().has(RangerProfile.Trait.BREAKOUT) && intent == null
                && breakout.tick(level, mob, sight, opponent, movement)) {
            aperture.reset();
            return true;
        }
        if (memory.mobileDuel()) {
            if (intent != null) stop(mob);
            drawUntil = 0;
            return false;
        }
        RangerProfile profile = mob.profile();
        int now = mob.tickCount;
        double gap = sight.lastSeen.distanceTo(mob.getEyePosition());
        boolean danger = profile.escapes() && memory.threatens(mob, sight);
        int charge = mob.getUseItem().is(Items.BOW) ? mob.getTicksUsingItem() : 0;
        boolean charged = charge >= 20;
        boolean ready = charged && sight.unseen == 0 && sight.partialTicks == 0 && sight.exposed >= 2;
        if (intent != null) {
            if (escaping() && sight.unseen == 0 && gap >= Math.max(8, origin.distanceTo(observer) + 1)) {
                memory.metrics.escapes++;
                stop(mob);
            } else if (intent == Intent.LANE && sight.unseen == 0 && !ExchangeMemory.sameLane(observer, origin, mob.getEyePosition())
                    && memory.risk(mob.getEyePosition(), sight.lastSeen) == 0 && origin.distanceTo(mob.getEyePosition()) > 4) {
                memory.metrics.laneChanges++;
                stop(mob);
            } else if ((intent == Intent.INITIATIVE || intent == Intent.LANE
                    && mob.profile().has(RangerProfile.Trait.KEEP_DRAW) && memory.risk(mob.getEyePosition(), sight.lastSeen) < 4)
                    && sight.exposed >= 2 && !danger && gap >= 6
                    && RangerBow.preview(level, mob, mob.getEyePosition(), sight)) {
                stop(mob);
                mob.setSprinting(false);
                // Replanning immediately can walk us back behind the wall
                // before release. Give this window one draw, unless threatened.
                holdWindow = true;
                drawUntil = now + 22;
            } else if (now >= deadline || path != mob.getNavigation().getPath() || path.isDone()
                    || escaping() && sight.unseen == 0 && mob.isWithinMeleeAttackRange(mob.getTarget())
                    || !escaping() && (danger || gap < 5 || intent == Intent.INITIATIVE && memory.leadAge() == 0)
                    || now >= nextCheck && progress.distanceToSqr(mob.position()) < 0.25) {
                stop(mob);
            } else {
                if (now >= nextCheck) checkProgress(mob);
                return run(mob, sight);
            }
        }
        if (now < drawUntil && holdWindow && (danger || sight.unseen > 0
                || RangerPlan.incomingArrow(level, mob) != null)) drawUntil = 0;
        if (now < drawUntil && sight.unseen == 0 && gap > 2.8 && !mob.isSprinting()
                && !mob.getMainHandItem().is(Items.IRON_SWORD) && !memory.obstructedRepeatedly()) {
            mob.exchanges.action = "followup";
            movement.drawStep(level, mob, sight, charge, 0, true);
            return true;
        }
        if (danger) {
            // While the pursuer is below us, keep the draw but drift toward
            // the lip of a real walkable descent instead of a parapet.
            if (mob.onGround() && sight.unseen == 0 && gap > 3 && sight.lastSeen.y < mob.getEyeY() - 0.6) {
                if (now >= nextExitScan && SpatialIndex.of(level).requestWalk()) {
                    nextExitScan = now + 15;
                    exit = descent(level, mob, sight.lastSeen);
                }
                if (exit != null && !memory.obstructedRepeatedly() && (charge > 0 || gap > 5)
                        && CoverEdge.clearWalk(level, mob, mob.position(), exit)) {
                    mob.edgeStep(exit);
                    mob.setSprinting(false);
                    memory.action = "exit";
                    memory.metrics.exitTicks++;
                    return true;
                }
            }
            // A sprint can't outrun an equally fast pursuer indefinitely.
            // Finish a viable draw, or defend actual contact, before leaving.
            boolean lethalDraw = mob.getTarget() != null && mob.getTarget().getHealth() <= 5.5F;
            boolean deferDraw = profile.shootsRushers() && memory.armoredRush() && !lethalDraw;
            if (sight.unseen == 0 && (mob.isWithinMeleeAttackRange(mob.getTarget())
                    || !deferDraw && !memory.obstructedRepeatedly() && (charge >= 10 && gap > 3
                    || gap > 5 && sight.lastSeen.y < mob.getEyeY() - 2))) return false;
            if (now >= nextEscape && mob.onGround() && mob.getFoodData().hasEnoughFood()) {
                nextEscape = now + 5;
                if (start(level, mob, sight, movement, Intent.ESCAPE)) return run(mob, sight);
            }
            return false;
        }
        if (gap < 5 || gap > 60 || sight.unseen > 100) return false;
        double risk = memory.risk(mob.getEyePosition(), sight.lastSeen);
        boolean usingCover = edge != null && edge.active();
        if (usingCover) {
            risk = Math.max(risk, edge.risk(mob, sight.lastSeen));
            // A normal hide/draw/return cycle can take 45-55 ticks. Never
            // interpret our own concealment alone as the opponent escaping.
            if (risk < 5 && !memory.stalled()) return false;
        }
        boolean lane = profile.avoidsLanes()
                && (failedWindow || risk >= 9 || risk >= 5 && (opponent.stationary() || !memory.mobileDuel())
                || opponent.stationary() && memory.stalled() && (sight.unseen > 25 || sight.partialTicks > 0));
        boolean press = profile.initiative() && memory.leadAge() >= 30
                && (sight.unseen > 30 || sight.partialTicks > 10 || memory.stalled() || memory.leadAge() >= 60);
        if ((lane || press) && now >= nextFlank && mob.onGround() && mob.getFoodData().hasEnoughFood()
                && (!ready || memory.obstructedRepeatedly()) && !(charge >= 12 && sight.unseen < 28 && !memory.stalled())) {
            if (profile.has(RangerProfile.Trait.KEEP_DRAW) && charge >= 14 && sight.unseen <= 12
                    && !failedWindow && !memory.obstructedRepeatedly() && risk < 5
                    && (sight.unseen > 0 || RangerBow.preview(level, mob, mob.getEyePosition(), sight))) return false;
            nextFlank = now + 9;
            if (start(level, mob, sight, movement, lane ? Intent.LANE : Intent.INITIATIVE)) return run(mob, sight);
        }
        return profile.apertures() && !usingCover && !lane && risk < 4 && gap > 8 && sight.unseen <= 24
                && aperture.tick(level, mob, sight);
    }

    /** A lateral search can't see over a long, low wall. Try a short vertical
     * window only if the last sighting would actually clear at jump height. */
    private boolean jumpPeek(ServerLevel level, Ranger mob, SightHistory sight) {
        int now = mob.tickCount;
        if (!mob.getUseItem().is(Items.BOW) || mob.getTicksUsingItem() < 15
                || sight.lastSeen.distanceToSqr(mob.getEyePosition()) < 8 * 8) return false;
        if (!jumpPeeking(now)) {
            if (now < nextJump || !mob.onGround() || sight.unseen > 28
                    || sight.unseen < 2 && !mob.exchanges.obstructedRepeatedly()
                    || mob.getDeltaMovement().horizontalDistance()
                    > (mob.profile().has(RangerProfile.Trait.KEEP_DRAW) ? 0.085 : 0.045)) return false;
            nextJump = now + 4;
            Vec3 apex = mob.getEyePosition().add(0, 1.15, 0);
            if (!level.noCollision(mob, mob.getBoundingBox().expandTowards(0, 1.3, 0))
                    || !PositionQuery.clearSight(level, mob, apex, sight.lastSeen)
                    || !RangerBow.preview(level, mob, apex, sight)) return false;
            mob.getJumpControl().jump();
            mob.exchanges.metrics.jumpPeeks++;
            jumpFrom = mob.position();
            jumpTarget = sight.lastSeen;
            jumpsWithoutShot++;
            nextJump = now + 32;
            jumpUntil = now + 10;
        }
        mob.exchanges.action = "jump_peek";
        mob.setSprinting(false);
        mob.edgeStep(mob.position());
        return true;
    }

    private void stop(Ranger mob) {
        if (mob.getNavigation().getPath() == path) mob.getNavigation().stop();
        if (escaping()) {
            boolean stillClose = mob.profile().tenaciousEscape() && mob.exchanges.recentlyClose(mob);
            if (stillClose) {
                // A pursuer that is still close must not get a free pause while
                // the ranger stops to redraw. Re-plan the escape immediately.
                nextEscape = mob.tickCount - 1;
                holdWindow = false;
                drawUntil = mob.tickCount;
            } else {
                nextEscape = mob.tickCount + 27;
                holdWindow = false;
                drawUntil = mob.tickCount + 22;
            }
            mob.setSprinting(false);
        } else {
            nextFlank = mob.tickCount + 60;
            mob.exchanges.flanked(intent == Intent.INITIATIVE, mob.tickCount);
        }
        path = null;
        intent = null;
    }

    private void checkProgress(Ranger mob) {
        nextCheck = mob.tickCount + 10;
        progress = mob.position();
    }

    private boolean run(Ranger mob, SightHistory sight) {
        mob.exchanges.action = switch (intent) {
            case ESCAPE -> "escape";
            case LANE -> "lane";
            case INITIATIVE -> "initiative";
        };
        if (intent == Intent.INITIATIVE) mob.exchanges.metrics.initiativeTicks++;
        // Draw while approaching the last few steps of a new window.
        boolean near = path.getNodeCount() - path.getNextNodeIndex() <= 2;
        boolean window = sight.unseen == 0 && sight.partialTicks == 0 && !mob.exchanges.obstructedRepeatedly();
        mob.setSprinting(escaping() || !near && !(window && intent == Intent.INITIATIVE));
        return true;
    }

    private boolean start(ServerLevel level, Ranger mob, SightHistory sight, RangerPlan movement, Intent wanted) {
        SpatialIndex budget = SpatialIndex.of(level);
        if (!budget.requestWalk()) return false;
        boolean escape = wanted == Intent.ESCAPE;
        boolean wide = wanted == Intent.LANE || mob.exchanges.leadAge() >= 100;
        Vec3 eye = mob.getEyePosition();
        Vec3 seen = sight.lastSeen;
        Vec3 away = eye.subtract(seen).horizontal().normalize();
        if (away.lengthSqr() < 0.1) away = new Vec3(1, 0, 0);
        Vec3 across = new Vec3(-away.z, 0, away.x).scale(side);
        double initial = eye.distanceTo(seen);
        var choices = new ArrayList<Option>();
        if (escape && exit != null && mob.tickCount < nextExitScan + 16) {
            // The first step may be off-axis from every radial sample.
            // Follow it down only if the route still leads away from contact.
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos rim = BlockPos.containing(exit);
                BlockPos end = rim;
                for (int i = 1; i <= 5; i++) {
                    BlockPos next = end.relative(dir).below();
                    if (!mob.isWithinHome(next) || !PositionQuery.canStand(level, mob, next)) break;
                    end = next;
                }
                if (rim.getY() - end.getY() >= 2 && Vec3.atBottomCenterOf(end).distanceTo(seen) > initial + 2) {
                    choices.add(new Option(end, 40, false));
                }
            }
        }
        for (int i = 0; i < 24; i++) {
            double angle = i * Math.PI / 4;
            double distance = i < 8 ? 4 : i < 16 ? 7 : wide ? 13 : 10;
            Vec3 offset = away.scale(Math.cos(angle) * distance).add(across.scale(Math.sin(angle) * distance));
            BlockPos base = BlockPos.containing(mob.position().add(offset));
            for (int dy : HEIGHTS) {
                BlockPos pos = base.above(dy);
                if (!mob.isWithinHome(pos) || !PositionQuery.canStand(level, mob, pos)) continue;
                Vec3 end = Vec3.atBottomCenterOf(pos).add(0, mob.getEyeHeight(), 0);
                double gap = end.distanceTo(seen);
                if (escape && gap < initial + 2 || !escape && gap < 6) continue;
                double score;
                boolean window = false;
                if (escape) {
                    // A lateral exit from a dead end is often better than the
                    // most distant parapet. Prefer room for a second move.
                    score = gap - distance * 0.25 + 2.5 * Vantage.exits(level, mob, pos);
                } else {
                    if (wide && ExchangeMemory.sameLane(seen, eye, end)) continue;
                    double lateral = offset.dot(across);
                    boolean clear = PositionQuery.clearSight(level, mob, end, seen);
                    window = clear && RangerBow.preview(level, mob, end, sight);
                    score = (window ? 12 : clear ? 4 : 0) - Math.abs(gap - 11) * 0.6
                            + Math.abs(lateral) * (wide ? 0.8 : 0.35) + lateral * 0.12
                            - distance * 0.32 - mob.exchanges.risk(end, seen) * 2;
                    if (sight.cover != null && PositionQuery.clearSight(level, mob, end, sight.cover)) score += 5;
                    if (!clear && RangerPlan.lowerExposed(level, mob, end.subtract(0, mob.getEyeHeight(), 0), seen)) score -= 8;
                }
                choices.add(new Option(pos, score, window));
                break;
            }
        }
        choices.sort(Comparator.comparingDouble(Option::score).reversed());
        if (!escape && mob.profile().has(RangerProfile.Trait.FOOTWORK) && sight.last.bow()
                && choices.size() > 1 && budget.requestTacticalSearch(true)) {
            List<Forecast> exits = List.of();
            if (mob.profile().has(RangerProfile.Trait.CUT_OFF) && sight.unseen >= 5) {
                exits = sight.belief.forecast(level, mob, mob.tickCount, 0.5);
                if (!exits.isEmpty()) mob.metrics().flankPredictions++;
            }
            // Only pay for the detailed reverse view on the short list.
            for (int i = 0; i < Math.min(exits.isEmpty() ? 5 : 10, choices.size()); i++) {
                Option option = choices.get(i);
                if (!option.window && exits.isEmpty()) continue;
                Vec3 end = Vec3.atBottomCenterOf(option.feet);
                double score = option.score;
                if (option.window && i < 5) score += Vantage.returnLane(level, mob, sight, end);
                if (!exits.isEmpty()) {
                    // The last visible point may be an empty doorway. Prefer
                    // a cross-angle covering multiple likely routes beyond it.
                    Vec3 from = end.add(0, mob.getEyeHeight(), 0);
                    for (Forecast exit : exits) {
                        double gap = from.distanceTo(exit.eye());
                        double value = gap < 6 ? -9 : PositionQuery.clearSight(level, mob, from, exit.eye()) ? 9 : -4;
                        score += exit.probability() * value;
                    }
                }
                choices.set(i, new Option(option.feet, score, option.window));
            }
            choices.sort(Comparator.comparingDouble(Option::score).reversed());
        }
        side = -side;
        for (int i = 0; i < Math.min(4, choices.size()); i++) {
            if (i > 0 && !budget.requestWalk()) break;
            BlockPos pos = choices.get(i).feet;
            if (!(escape ? movement.escape(mob, pos, seen) : movement.divert(mob, pos, seen))) continue;
            path = mob.getNavigation().getPath();
            if (path == null || path.isDone()) continue;
            intent = wanted;
            deadline = mob.tickCount + (escape ? 27 : wide ? 58 : 36);
            origin = eye;
            observer = seen;
            checkProgress(mob);
            aperture.reset();
            switch (wanted) {
                case ESCAPE -> mob.exchanges.metrics.escapeStarts++;
                case LANE -> mob.exchanges.metrics.laneStarts++;
                case INITIATIVE -> mob.exchanges.metrics.initiativeStarts++;
            }
            return true;
        }
        return false;
    }

    private static Vec3 descent(ServerLevel level, Ranger mob, Vec3 seen) {
        Vec3 best = null;
        double high = 0;
        BlockPos here = mob.blockPosition();
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            for (int ahead = 0; ahead <= 5; ahead++) {
                for (int side = -3; side <= 3; side++) {
                    BlockPos rim = here.relative(dir, ahead).relative(dir.getClockWise(), side);
                    BlockPos first = rim.relative(dir).below();
                    if (!PositionQuery.canStand(level, mob, first)
                            || !PositionQuery.canStand(level, mob, first.relative(dir).below())) continue;
                    Vec3 stop = Vec3.atBottomCenterOf(rim);
                    double score = stop.subtract(seen).horizontalDistance() - mob.position().distanceTo(stop) * 0.4;
                    if (score <= high || stop.subtract(seen).horizontalDistance() < mob.position().subtract(seen).horizontalDistance()
                            || !CoverEdge.clearWalk(level, mob, mob.position(), stop)) continue;
                    high = score;
                    best = stop;
                }
            }
        }
        return best;
    }
}
