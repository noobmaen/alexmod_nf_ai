package dev.alex.mobai.ai;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A personal, sparse map of observed trunk/wall columns. Angles aren't terrain:
 * recompute them from the last sighting, even when reusing an old landmark. */
public final class CoverMemory {
    private static final int CAPACITY = 64;
    private final LinkedHashSet<BlockPos> posts = new LinkedHashSet<>();
    private int nextSurvey;
    private Vec3 surveyedAt;

    public Collection<BlockPos> nearby(ServerLevel level, PathfinderMob mob) {
        // A sprinting duelist can cross the entire survey radius between scans.
        if (mob.tickCount < nextSurvey && surveyedAt != null && surveyedAt.distanceToSqr(mob.position()) < 4 * 4) {
            return posts;
        }
        nextSurvey = mob.tickCount + 24;
        surveyedAt = mob.position();
        BlockPos here = mob.blockPosition();
        Vec3 eye = mob.getEyePosition();
        posts.removeIf(p -> level.isLoaded(p) && !solid(level, p));
        for (BlockPos p : BlockPos.betweenClosed(here.offset(-9, 0, -9), here.offset(9, 0, 9))) {
            if (!level.isLoaded(p) || !full(level, p.above())) continue;
            BlockPos base = full(level, p) ? p.immutable() : p.above();
            if (!solid(level, base) || !mob.isWithinHome(base)) continue;
            if (!PositionQuery.visible(level, mob, eye, base.above())
                    && !PositionQuery.visible(level, mob, eye, base)) continue;
            posts.addLast(base);
            if (posts.size() > CAPACITY) posts.removeFirst();
        }
        return posts;
    }

    public static boolean solid(ServerLevel level, BlockPos p) {
        return level.isLoaded(p) && full(level, p) && full(level, p.above());
    }

    private static boolean full(ServerLevel level, BlockPos p) {
        return level.getBlockState(p).isCollisionShapeFullBlock(level, p);
    }

    public static AABB column(ServerLevel level, BlockPos p) {
        return new AABB(p).expandTowards(0, full(level, p.above(2)) ? 2 : 1, 0);
    }

    /** The tempo fallback must not mistake a screened eye for protected ground. */
    public boolean sheltered(ServerLevel level, PathfinderMob mob, Vec3 eye, Vec3 feet) {
        AABB body = mob.getDimensions(mob.getPose()).makeBoundingBox(feet).inflate(0.025, 0.002, 0.025);
        for (BlockPos p : nearby(level, mob)) {
            if (p.distToCenterSqr(feet) > 9 * 9 || !solid(level, p)) continue;
            if (hides(column(level, p), eye, body)) return true;
        }
        return false;
    }

    /**
     * The shadow of ONE convex solid from an eye is convex. Containing all
     * vertices therefore contains the entire box, including every point of
     * every edge and face. Independent world ray hits do not have this property.
     */
    public static boolean hides(AABB column, Vec3 eye, AABB body) {
        if (column.contains(eye) || column.intersects(body)) return false;
        for (int i = 0; i < 8; i++) {
            Vec3 corner = new Vec3((i & 1) == 0 ? body.minX : body.maxX,
                    (i & 2) == 0 ? body.minY : body.maxY, (i & 4) == 0 ? body.minZ : body.maxZ);
            if (column.clip(eye, corner).isEmpty()) return false;
        }
        return true;
    }

    public void save(ValueOutput out) {
        if (!posts.isEmpty()) out.store("CoverPosts", BlockPos.CODEC.listOf(), List.copyOf(posts));
    }

    public void load(ValueInput in) {
        posts.clear();
        in.read("CoverPosts", BlockPos.CODEC.listOf()).orElse(List.of()).stream().limit(CAPACITY).forEach(posts::add);
        nextSurvey = 0;
    }
}
