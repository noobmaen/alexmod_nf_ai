package dev.alex.mobai.worker;

import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.SpatialIndex.Resource;
import dev.alex.mobai.worker.WorkPlan.Step;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.behavior.BlockPosTracker;
import net.minecraft.world.entity.ai.behavior.OneShot;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.Vec3;
import static net.minecraft.world.entity.ai.memory.MemoryModuleType.*;

/** One instance per Brain. Vanilla owns the path and controls; this behavior owns intent. */
final class WorkBehavior extends OneShot<Worker> {
    private WorkPlan plan;
    private BlockPos stand;
    private final Set<BlockPos> rejected = new HashSet<>();
    private long nextDecision;
    private long deadline;
    private long nextWander;
    private long nextEscape;
    private long workingSince = -1;
    private boolean fleeing;

    @Override
    public Set<MemoryModuleType<?>> getRequiredMemories() {
        return Set.of(WALK_TARGET, LOOK_TARGET, PATH, HURT_BY, DANGER_DETECTED_RECENTLY,
                NEAREST_VISIBLE_WANTED_ITEM, AlexAI.NOISE.get());
    }

    @Override
    public boolean trigger(ServerLevel level, Worker mob, long now) {
        if ((now + mob.getId()) % 5 != 0 && mob.hurtTime == 0) return false;
        var brain = mob.getBrain();
        SpatialIndex index = SpatialIndex.of(level);
        if (brain.hasMemoryValue(DANGER_DETECTED_RECENTLY) || brain.hasMemoryValue(HURT_BY) || mob.hurtTime > 0) {
            if (!fleeing) {
                end(mob, index);
                fleeing = true;
            }
            escape(level, mob, index, now);
            return true;
        }
        if (fleeing) {
            fleeing = false;
            mob.threats = List.of();
            stopWalking(mob);
        }
        if (!mob.isWithinHome()) {
            if (plan != null) end(mob, index);
            if (!brain.hasMemoryValue(WALK_TARGET) && index.requestWalk()) {
                brain.setMemory(WALK_TARGET, new WalkTarget(mob.getHomePosition(), 1, 2));
            }
            mob.status = "Returning home";
            return true;
        }
        if (plan == null) {
            if (now < nextDecision) return false;
            nextDecision = now + 15;
            WorkPlan choice = WorkPlan.choose(level, mob, now);
            if (choice == null) {
                idle(mob, index, now);
                return true;
            }
            stopWalking(mob);
            plan = choice;
            deadline = now + 200;
            mob.status = plan.goal() + " > " + plan.step() + " (" + Math.round(plan.score() * 100) + ")";
        }
        BlockPos target = plan.target();
        if (target != null) {
            if (now >= deadline || !level.isLoaded(target) || !index.available(target, mob.getId())) {
                fail(mob, index, now);
                return true;
            }
            index.reserve(target, mob.getId());
            // MoveToTargetSink clears both memories as it stops. Let it finish before replacing the walk.
            if (brain.hasMemoryValue(PATH) && !brain.hasMemoryValue(WALK_TARGET)) return true;
            if (plan.step() == Step.PICK_UP) {
                var item = brain.getMemory(NEAREST_VISIBLE_WANTED_ITEM).orElse(null);
                if (item == null || !item.isAlive() || !item.blockPosition().equals(target)) end(mob, index);
                else if (!brain.hasMemoryValue(WALK_TARGET) && index.requestWalk()) {
                    brain.setMemory(WALK_TARGET, new WalkTarget(target, 1, 0));
                }
                return true;
            }
            if (stand != null && !index.available(stand, mob.getId())) {
                fail(mob, index, now);
                return true;
            }
            if (stand != null) index.reserve(stand, mob.getId());
            boolean inReach = target.distToCenterSqr(mob.getEyePosition()) <= 9 && !target.equals(mob.blockPosition().below());
            if (!inReach || !PositionQuery.visible(level, mob, mob.getEyePosition(), target)) {
                workingSince = -1;
                approach(level, mob, index, now);
                return true;
            }
            // Only correct a stale observation after actually seeing the location again.
            Resource actual = Resource.identify(level.getBlockState(target));
            if (actual != plan.step().resource) {
                mob.notes.observe(target, actual, now);
                end(mob, index);
                return true;
            }
            if (brain.hasMemoryValue(WALK_TARGET)) stopWalking(mob);
            brain.setMemoryWithExpiry(LOOK_TARGET, new BlockPosTracker(target), 12);
        }

        if (workingSince == -1) workingSince = now;
        mob.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        if (now - workingSince >= plan.step().duration) {
            if (WorkActions.perform(level, mob, plan)) {
                mob.jobsDone++;
                end(mob, index);
            } else fail(mob, index, now);
        }
        return true;
    }

    private void approach(ServerLevel level, Worker mob, SpatialIndex index, long now) {
        if (mob.getBrain().hasMemoryValue(WALK_TARGET) || !index.requestWalk()) return;
        if (stand != null) {
            index.release(stand, mob.getId());
            rejected.add(stand);
        }
        stand = rejected.size() >= 3 ? null : PositionQuery.approach(level, mob, plan.target(), rejected,
                pos -> -mob.notes.risk(pos, now));
        if (stand == null) {
            fail(mob, index, now);
            return;
        }
        index.reserve(stand, mob.getId());
        mob.getBrain().setMemory(WALK_TARGET, new WalkTarget(stand, 1, 0));
    }

    private void escape(ServerLevel level, Worker mob, SpatialIndex index, long now) {
        mob.status = "Withdrawing | " + mob.threats.size() + " seen";
        if (mob.getBrain().hasMemoryValue(PATH) && !mob.getBrain().hasMemoryValue(WALK_TARGET)) return;
        if (now < nextEscape || !index.requestWalk()) return;
        nextEscape = now + 25;
        Vec3 destination = LandRandomPos.getPos(mob, 9, 3, pos -> {
            double nearest = 16;
            Vec3 eye = Vec3.atBottomCenterOf(pos).add(0, mob.getEyeHeight(), 0);
            int exposed = 0;
            for (int i = 0; i < mob.threats.size(); i++) {
                Vec3 danger = mob.threats.get(i);
                nearest = Math.min(nearest, eye.distanceTo(danger));
                if (i < 2 && PositionQuery.visible(level, mob, eye, BlockPos.containing(danger))) exposed++;
            }
            return nearest - 5 * exposed - mob.notes.risk(pos, now) - 0.02 * pos.distSqr(mob.getHomePosition());
        });
        if (destination != null) mob.getBrain().setMemory(WALK_TARGET, new WalkTarget(destination, 1.4F, 0));
    }

    private void idle(Worker mob, SpatialIndex index, long now) {
        var brain = mob.getBrain();
        var sound = brain.getMemory(AlexAI.NOISE.get());
        if (sound.isPresent()) {
            brain.setMemoryWithExpiry(LOOK_TARGET, new BlockPosTracker(sound.get()), 25);
            mob.status = "Listening";
            return;
        }
        mob.status = "Surveying";
        if (now < nextWander || brain.hasMemoryValue(WALK_TARGET) || !index.requestWalk()) return;
        nextWander = now + 80;
        Vec3 pos = LandRandomPos.getPos(mob, 6, 2, p -> -mob.notes.risk(p, now));
        if (pos != null && mob.isWithinHome(pos)) brain.setMemory(WALK_TARGET, new WalkTarget(pos, 0.75F, 0));
    }

    private void fail(Worker mob, SpatialIndex index, long now) {
        if (plan.target() != null) mob.notes.failed(plan.target(), now);
        mob.status = "Retry later: " + plan.step();
        nextDecision = now + 25;
        end(mob, index);
    }

    private static void stopWalking(Worker mob) {
        mob.getBrain().eraseMemory(WALK_TARGET);
        mob.getNavigation().stop();
    }

    private void end(Worker mob, SpatialIndex index) {
        if (plan != null && plan.target() != null) index.release(plan.target(), mob.getId());
        if (stand != null) index.release(stand, mob.getId());
        stand = null;
        plan = null;
        workingSince = -1;
        rejected.clear();
        stopWalking(mob);
        mob.getBrain().eraseMemory(LOOK_TARGET);
    }
}
