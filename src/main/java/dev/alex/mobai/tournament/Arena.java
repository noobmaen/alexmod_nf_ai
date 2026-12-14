package dev.alex.mobai.tournament;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One bounded arena. {@code min} is the interior floor block position (feet height). */
record Arena(String name, BlockPos min, int size) {
    BlockPos center() {
        return new BlockPos(min.getX() + size / 2, min.getY(), min.getZ() + size / 2);
    }

    /** Spawn platforms stay low enough for pathfinding and viewers to leave. */
    static final int SPAWN_RISE = 5;

    Vec3 spawnA() {
        double inset = size * 0.15;
        return new Vec3(min.getX() + inset, min.getY() + SPAWN_RISE, min.getZ() + size / 2.0 + 0.5);
    }

    Vec3 spawnB() {
        double inset = size * 0.15;
        return new Vec3(min.getX() + size - inset, min.getY() + SPAWN_RISE, min.getZ() + size / 2.0 + 0.5);
    }

    AABB bounds() {
        return new AABB(min.getX(), min.getY() - 7, min.getZ(),
                min.getX() + size, min.getY() + 16, min.getZ() + size);
    }

    boolean contains(Vec3 pos) {
        AABB box = bounds();
        return pos.x >= box.minX && pos.x <= box.maxX && pos.y >= box.minY && pos.y <= box.maxY
                && pos.z >= box.minZ && pos.z <= box.maxZ;
    }
}
