package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.EdgeTuning;
import dev.alex.mobai.ai.SpatialIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * Player-habit benchmarks. They are deliberately not stronger than the
 * ranger's own planners; each one isolates a pattern that a human can exploit:
 * repeating one post, acting erratically, retreating to bait a chase, or
 * healing after a bad exchange.
 *
 * <p>The camper's aim is handled by {@code RangerGoal}; this class moves the
 * retreat-based benchmarks.
 */
final class BenchmarkPlan {
    private enum Phase { READY, FLEE, HOLD }

    private Phase phase = Phase.READY;
    private BlockPos hide;
    private int until;
    private int retry;
    private int turn;
    private int side;

    /** Unlike the erratic control, don't sprint-cancel a draw at random.
     * Strafe for a variable interval, occasionally plant, and let the normal
     * navigation planner pursue a sighting that doesn't reappear. */
    boolean strafe(ServerLevel level, Ranger mob, SightHistory sight, RangerPlan movement) {
        int now = mob.tickCount;
        if (sight.unseen > 16 || mob.getEyePosition().distanceToSqr(sight.lastSeen) > 42 * 42) {
            return movement.maneuver(level, mob, sight, true, sight.unseen > 0, 18);
        }
        if (now >= turn) {
            turn = now + 12 + mob.getRandom().nextInt(24);
            if (mob.getRandom().nextInt(3) == 0) side = 0;
            else if (side == 0) side = mob.getRandom().nextBoolean() ? 1 : -1;
            else side = -side;
        }
        mob.getNavigation().stop();
        if (side != 0 && mob.onGround()) {
            Vec3 forward = sight.lastSeen.subtract(mob.position()).horizontal().normalize();
            Vec3 dest = mob.position().add(new Vec3(-forward.z, 0, forward.x).scale(side * 0.9));
            if (CoverEdge.clearWalk(level, mob, mob.position(), dest)) mob.edgeStep(dest);
            else {
                side = 0;
                turn = now + 4;
            }
        }
        return false;
    }

    boolean tick(ServerLevel level, Ranger mob, SightHistory sight, RangerPlan movement) {
        BenchmarkStyle style = mob.profile().benchmark();
        if (style == null || style == BenchmarkStyle.CAMPER || style == BenchmarkStyle.ERRATIC) return false;
        Vec3 seen = sight.lastSeen;
        if (seen == null) return false;
        int now = mob.tickCount;
        boolean visible = sight.unseen == 0;
        float fraction = mob.getHealth() / Math.max(1, mob.getMaxHealth());

        if (phase == Phase.READY) {
            if (now < retry) return normal(level, mob, sight, movement);
            boolean trigger = switch (style) {
                case BAIT -> visible && mob.getEyePosition().distanceToSqr(seen) < 34 * 34;
                case SUSTAIN -> fraction < 0.72F;
                case FEIGN -> fraction < 0.55F;
                default -> false;
            };
            if (!trigger) return normal(level, mob, sight, movement);
            hide = findHide(level, mob, seen);
            if (hide == null) {
                retry = now + 40;
                return normal(level, mob, sight, movement);
            }
            phase = Phase.FLEE;
            until = now + 60;
            return true;
        }

        if (phase == Phase.FLEE) {
            boolean near = mob.position().distanceToSqr(Vec3.atBottomCenterOf(hide)) < 1.44;
            if (near) {
                phase = Phase.HOLD;
                until = now + holdTicks(style, mob);
                mob.getNavigation().stop();
                mob.setSprinting(false);
                return false;
            }
            if (now >= until) {
                // Could not reach the spot; try again later rather than standing exposed.
                phase = Phase.READY;
                retry = now + 30;
                hide = null;
                return false;
            }
            mob.setSprinting(true);
            if (now >= retry && SpatialIndex.of(level).requestWalk()) {
                retry = now + 6;
                movement.divert(mob, hide, seen);
            }
            return true;
        }

        // HOLD: stay out of sight until the benchmark's own condition says return.
        mob.getNavigation().stop();
        boolean done = switch (style) {
            case BAIT -> now >= until;
            case SUSTAIN -> now >= until || fraction >= 0.90F;
            case FEIGN -> now >= until || visible && mob.getEyePosition().distanceToSqr(seen) < 12 * 12;
            default -> true;
        };
        if (done) {
            phase = Phase.READY;
            retry = now + (style == BenchmarkStyle.SUSTAIN ? 40 : 70);
            hide = null;
        }
        return false;
    }

    private static int holdTicks(BenchmarkStyle style, Ranger mob) {
        return switch (style) {
            case BAIT -> 20 + mob.getRandom().nextInt(27);
            case SUSTAIN -> 100;
            case FEIGN -> 40;
            default -> 20;
        };
    }

    /** Ordinary ranged movement between bait attempts. */
    private static boolean normal(ServerLevel level, Ranger mob, SightHistory sight, RangerPlan movement) {
        return movement.maneuver(level, mob, sight, false, false, mob.profile().optimalRange());
    }

    private static BlockPos findHide(ServerLevel level, Ranger mob, Vec3 danger) {
        CoverEdge edge = CoverEdge.find(level, mob, mob.terrain, danger, null, null, false, EdgeTuning.DEFAULT);
        return edge == null ? null : BlockPos.containing(edge.hide());
    }
}
