package dev.alex.mobai.tournament;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One bounded arena. {@code min} is the interior floor block position (feet height). */
record Arena(String name, BlockPos min, int size, SpawnPlatform platformA, SpawnPlatform platformB, Heights heights) {
    BlockPos center() {
        return new BlockPos(min.getX() + size / 2, min.getY(), min.getZ() + size / 2);
    }

    /** Spawn platforms stay low enough for pathfinding and viewers to leave. */
    static final int SPAWN_RISE = 5;
    /** Tactical layouts build multi-storey keeps and towers above the old ceiling. */
    static final int TOP_ABOVE_FLOOR = 28;

    Vec3 spawnA() {
        return platformA.spawn();
    }

    Vec3 spawnB() {
        return platformB.spawn();
    }

    String platformLeft() {
        return platformA.label(min);
    }

    String platformRight() {
        return platformB.label(min);
    }

    AABB bounds() {
        return new AABB(min.getX(), min.getY() - 7, min.getZ(),
                min.getX() + size, min.getY() + TOP_ABOVE_FLOOR, min.getZ() + size);
    }

    boolean contains(Vec3 pos) {
        AABB box = bounds();
        return pos.x >= box.minX && pos.x <= box.maxX && pos.y >= box.minY && pos.y <= box.maxY
                && pos.z >= box.minZ && pos.z <= box.maxZ;
    }
}
