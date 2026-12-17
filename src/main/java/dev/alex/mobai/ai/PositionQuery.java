package dev.alex.mobai.ai;

import dev.alex.mobai.ai.tactical.SearchMeter;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Select a place to stand independently of the object being interacted with. */
public final class PositionQuery {
    public static boolean canStand(ServerLevel level, PathfinderMob mob, BlockPos pos) {
        return level.isLoaded(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)
                && level.getFluidState(pos).isEmpty()
                && level.noCollision(mob, mob.getDimensions(mob.getPose()).makeBoundingBox(Vec3.atBottomCenterOf(pos)));
    }

    public static boolean visible(ServerLevel level, PathfinderMob mob, Vec3 eye, BlockPos target) {
        if (!level.isLoaded(target)) return false;
        SearchMeter.rays++;
        BlockHitResult hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(target),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mob));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(target);
    }

    /** Unlike a block interaction, even the last block can occlude a point in space. */
    public static boolean clearSight(ServerLevel level, PathfinderMob mob, Vec3 eye, Vec3 point) {
        if (!level.isLoaded(BlockPos.containing(point))) return false;
        SearchMeter.rays++;
        return level.clip(new ClipContext(eye, point,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob)).getType() == HitResult.Type.MISS;
    }

    public static BlockPos approach(ServerLevel level, PathfinderMob mob, BlockPos target,
                                    Set<BlockPos> excluded, ToDoubleFunction<BlockPos> preference) {
        SpatialIndex index = SpatialIndex.of(level);
        BlockPos best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (BlockPos pos : BlockPos.betweenClosed(target.offset(-2, -2, -2), target.offset(2, 1, 2))) {
            if (!mob.isWithinHome(pos) || excluded.contains(pos) || !index.available(pos, mob.getId())
                    || !level.isLoaded(pos) || pos.equals(target) || pos.below().equals(target)) continue;
            Vec3 feet = Vec3.atBottomCenterOf(pos);
            Vec3 eye = feet.add(0, mob.getEyeHeight(), 0);
            if (target.distToCenterSqr(eye) > 8.4) continue;
            double score = preference.applyAsDouble(pos) - 0.08 * feet.distanceTo(mob.position())
                    - 0.05 * target.distSqr(pos) + (pos.equals(mob.blockPosition()) ? 0.5 : 0);
            if (score <= bestScore || !canStand(level, mob, pos)
                    || !visible(level, mob, eye, target)) continue;
            bestScore = score;
            best = pos.immutable();
        }
        return best;
    }
}
