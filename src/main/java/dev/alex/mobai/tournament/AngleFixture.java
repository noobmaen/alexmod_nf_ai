package dev.alex.mobai.tournament;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Reversible, mirrored patch of terrain for calibrated-angle comparisons. */
final class AngleFixture {
    private final Map<BlockPos, BlockState> original = new HashMap<>();
    private final ServerLevel level;

    AngleFixture(ServerLevel level, Arena arena, Mob candidate, Mob camper, boolean left, boolean layered) {
        this.level = level;
        BlockPos center = arena.center().above(5);
        int sign = left ? 1 : -1;
        for (int x = -13; x <= 12; x++) {
            for (int z = -7; z <= 11; z++) {
                for (int y = -1; y <= 3; y++) {
                    // Opposite edges at x=7,z=0 and x=4,z=1 project to a
                    // ~0.22-block strip at the candidate's starting distance.
                    boolean wall = x == 6 && z < 0 && z >= -3
                            || layered && x == 4 && z >= 1 && z <= 4;
                    boolean low = x == 6 && z == 0 && y == 0;
                    boolean post = x == -6 && (z == 2 || z == 5);
                    boolean rim = x == -13 || x == 12 || z == -7 || z == 11;
                    BlockPos pos = center.offset(sign > 0 ? x : -x - 1, y, z);
                    BlockState state = y < 0 || (wall || post || rim) && y < 3 || low
                            ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    BlockState old = level.getBlockState(pos);
                    if (old != state) {
                        original.put(pos, old);
                        level.setBlock(pos, state, 2);
                    }
                }
            }
        }
        candidate.snapTo(center.getX() - sign * 7.4, center.getY(), center.getZ() + 4.60);
        camper.snapTo(center.getX() + sign * 8.6, center.getY(), center.getZ() - 0.50);
    }

    void restore() {
        original.forEach((pos, state) -> level.setBlock(pos, state, 2));
    }
}
