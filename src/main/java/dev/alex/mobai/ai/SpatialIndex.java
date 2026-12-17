package dev.alex.mobai.ai;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import dev.alex.mobai.ai.tactical.SearchMeter;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Server-thread only. Shared candidates aren't observations until a sensor verifies them. */
public final class SpatialIndex {
    public enum Resource {
        TABLE, WHEAT, OAK, STONE;

        public static Resource identify(BlockState state) {
            if (state.is(Blocks.CRAFTING_TABLE)) return TABLE;
            if (state.is(Blocks.WHEAT) && ((CropBlock) state.getBlock()).isMaxAge(state)) return WHEAT;
            if (state.is(Blocks.OAK_LOG)) return OAK;
            if (state.is(Blocks.STONE)) return STONE;
            return null;
        }
    }

    private record Cell(long updated, List<BlockPos> candidates) {}
    private record Lease(int owner, long expires) {}
    private static final Map<ServerLevel, SpatialIndex> LEVELS = new WeakHashMap<>();
    private final LinkedHashMap<BlockPos, Cell> cells = new LinkedHashMap<>(256, 0.75f, true);
    private final Map<BlockPos, Lease> leases = new HashMap<>();
    private long tick = -1;
    private int scans;
    private int walks;
    private int tacticalSearches;
    private int walkBudget = 12;

    public static SpatialIndex of(ServerLevel level) {
        SpatialIndex index = LEVELS.computeIfAbsent(level, _ -> new SpatialIndex());
        long now = level.getGameTime();
        if (index.tick != now) {
            index.tick = now;
            index.scans = 48;
            index.walks = index.walkBudget;
            index.tacticalSearches = Math.max(1, index.walkBudget / 4);
            if (now % 40 == 0) index.leases.values().removeIf(lease -> lease.expires <= now);
        }
        return index;
    }

    public static BlockPos cell(BlockPos pos) {
        return new BlockPos(pos.getX() & ~3, pos.getY() & ~3, pos.getZ() & ~3);
    }

    public List<BlockPos> candidates(ServerLevel level, BlockPos origin) {
        if (!level.isLoaded(origin)) return List.of();
        Cell cached = cells.get(origin);
        if (cached != null && tick - cached.updated < 60) return cached.candidates;
        if (scans == 0) return List.of();
        scans--;
        List<BlockPos> positions = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin, origin.offset(3, 3, 3))) {
            if (Resource.identify(level.getBlockState(pos)) != null) positions.add(pos.immutable());
        }
        cells.put(origin, new Cell(tick, List.copyOf(positions)));
        if (cells.size() > 4096) cells.pollFirstEntry();
        return positions;
    }

    public void invalidate(BlockPos pos) {
        cells.remove(cell(pos));
    }

    public boolean requestWalk() {
        if (walks == 0) return false;
        walks--;
        return true;
    }

    /** A two-pass route with ray casts is much costlier than a local walk.
     * Rangers already paid for their walk when choosing a destination. */
    public boolean requestTacticalSearch(boolean walkReserved) {
        if (tacticalSearches == 0 || !walkReserved && !requestWalk()) {
            SearchMeter.refusals++;
            return false;
        }
        tacticalSearches--;
        return true;
    }

    /** Harness only: normal play keeps the default 12 walks per level per tick. */
    public void setWalkBudget(int budget) {
        walkBudget = Math.max(1, budget);
        walks = walkBudget;
        tacticalSearches = Math.max(1, walkBudget / 4);
    }

    public boolean available(BlockPos pos, int owner) {
        Lease lease = leases.get(pos);
        return lease == null || lease.owner == owner || lease.expires <= tick;
    }

    public void reserve(BlockPos pos, int owner) {
        leases.put(pos, new Lease(owner, tick + 40));
    }

    public void release(BlockPos pos, int owner) {
        leases.computeIfPresent(pos, (_, lease) -> lease.owner == owner ? null : lease);
    }
}
