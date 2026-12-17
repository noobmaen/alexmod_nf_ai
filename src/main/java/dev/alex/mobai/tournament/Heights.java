package dev.alex.mobai.tournament;

import static dev.alex.mobai.tournament.ArenaBuilder.fill;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Rotationally paired decks with two crossings, two home overwatches and one
 * contested central dais. Each home overwatch is reached by two coverless,
 * one-wide bridges: one from the spawn side and one perpendicular from the
 * arena side. The layout and its diagnostic regions are private to the harness. */
record Heights(int variant) {
    int rise() { return 4 + (variant & 3); }
    private int width() { return 1 + ((variant >> 2) & 1); }

    private record Half(ServerLevel level, Arena arena, boolean left) {
        private int mirror(int i) { return left ? i : arena.size() - 1 - i; }

        void box(int x, int y, int z, int endX, int top, int endZ, BlockState block) {
            fill(level, arena, mirror(x), y, mirror(z), mirror(endX), top, mirror(endZ), block);
        }

        void plinth(BlockState wall, int x0, int z0, int x1, int z1, int feet) {
            box(x0, 0, z0, x1, feet - 1, z1, wall);
        }
    }

    void build(ServerLevel level, Arena arena) {
        int h = rise();
        int home = h + 1;
        var wall = Blocks.STONE_BRICKS.defaultBlockState();
        var wood = Blocks.OAK_PLANKS.defaultBlockState();
        for (boolean left : new boolean[]{true, false}) {
            Half half = new Half(level, arena, left);
            half.box(19, 0, 24, 24, h - 1, 41, wall);
            half.box(25, h - 1, 27, 40, h - 1, 26 + width(), wood);
            half.box(30, h - 1, 26, 35, h - 1, 29, wood);
            for (int k = 1; k <= h; k++) {
                half.box(18 - h + k, 0, 31, 18 - h + k, k - 1, 32, wall);
                half.box(25 + h - k, 0, 35, 25 + h - k, k - 1, 36, wall);
                half.box(32, 0, 26 - h + k, 33, k - 1, 26 - h + k, wall);
            }
            half.box(21, h, 29, 21, h + 1, 30, wall);
            half.box(23, h, 34, 24, h, 34, wall);
            half.box(19, h, 37, 20, h + 1, 37, wall);
            int screen = (variant & 8) == 0 ? 1 : 2;
            half.box(31, h, 28, 31, h + screen - 1, 29, wall);
            half.box(34, h, 26, 34, h + screen - 1, 26, wall);
            half.box(26, 0, 22, 27, screen, 23, wall);
            half.box(15, 0, 25, 16, 1, 27, wall);
            half.box(29, 0, 30, 30, screen - 1, 31, wall);
            half.box(35, 0, 24, 36, 1, 25, wall);
            half.box(21, 0, 18, 22, 1, 19, wall);
            half.box(24, 0, 15, 26, 0, 15, wood);

            // Home overwatch: one step above the decks and always above the
            // spawn platform. The spawn-side antechamber and the arena-side
            // landing are open slabs; only two one-wide, rail-less bridges
            // connect them, so a hit along either can knock a rusher off.
            half.plinth(wall, 19, 16, 24, 21, home);
            half.plinth(wall, 21, 10, 23, 12, home);
            half.plinth(wall, 28, 19, 30, 21, home);
            for (int k = 1; k < home; k++) {
                half.box(21 - home + k, 0, 11, 21 - home + k, k - 1, 12, wall);
                half.box(30 + home - k, 0, 20, 30 + home - k, k - 1, 21, wall);
            }
            half.box(22, home - 1, 13, 22, home - 1, 15, wood);
            half.box(25, home - 1, 20, 27, home - 1, 20, wood);
            // Waist-high crenels face south and east with gaps at the two bridge
            // mouths and firing slots between them. The west side stays open; the
            // south corners carry taller merlons for peeking over the decks.
            half.box(20, home, 16, 21, home, 16, wall);
            half.box(23, home, 16, 23, home, 16, wall);
            half.box(24, home, 17, 24, home, 19, wall);
            half.box(20, home, 21, 21, home, 21, wall);
            half.box(23, home, 21, 23, home, 21, wall);
            half.box(19, home, 21, 19, home + 1, 21, wall);
            half.box(24, home, 21, 24, home + 1, 21, wall);
        }

        // Contested central dais: a 6x6 step adjacent to the bridge hubs and a
        // 4x4 crown one block higher. Four routes make it contestable from
        // every deck and bridge; low corner merlons cover diagonal approaches
        // while leaving the middle of each edge open.
        fill(level, arena, 30, 0, 30, 35, home - 1, 35, wall);
        fill(level, arena, 31, 0, 31, 34, home, 34, wall);
        for (int[] corner : new int[][]{{31, 31}, {34, 31}, {31, 34}, {34, 34}}) {
            fill(level, arena, corner[0], home + 1, corner[1],
                    corner[0], home + 1, corner[1], wall);
        }
        fill(level, arena, 25, h - 1, 32, 29, h - 1, 33, wood);
        fill(level, arena, 36, h - 1, 32, 40, h - 1, 33, wood);
    }

    Vec3[] starts(Arena arena, Scenario scenario, boolean left) {
        int h = rise();
        return switch (scenario.id()) {
            case "high_ground" -> new Vec3[]{at(arena, left, 31, 0, 18), at(arena, !left, 31, 0, 18)};
            case "bridge_duel" -> new Vec3[]{at(arena, left, 26, h, 27), at(arena, left, 39, h, 27)};
            case "tower_assault" -> new Vec3[]{at(arena, left, 13, 0, 21), at(arena, left, 20, h, 24)};
            case "stair_ambush" -> new Vec3[]{at(arena, left, 21, h, 32), at(arena, left, 18 - h, 0, 31)};
            case "crossfire" -> new Vec3[]{at(arena, left, 22, h, 26), at(arena, !left, 22, h, 26)};
            case "recovery_pressure" -> new Vec3[]{at(arena, left, 20, h, 31), at(arena, left, 36, h, 27)};
            case "watch_defence" -> new Vec3[]{at(arena, left, 22, h + 1, 20), at(arena, left, 12, 0, 11)};
            case "watch_race" -> new Vec3[]{at(arena, left, 12, 0, 12), at(arena, left, 40, 0, 21)};
            case "watch_flank" -> new Vec3[]{at(arena, left, 21, h + 1, 18), at(arena, left, 28, 0, 9)};
            case "watch_breach" -> new Vec3[]{at(arena, left, 20, h + 1, 20), at(arena, left, 26, h + 1, 20)};
            case "watch_assault" -> new Vec3[]{at(arena, left, 35, 0, 16), at(arena, left, 22, h + 1, 19)};
            default -> throw new IllegalArgumentException(scenario.id());
        };
    }

    Vec3[] playerStarts(Arena arena, Scenario scenario, boolean playerLeft, boolean rangerCandidate) {
        if (!rangerCandidate) return starts(arena, scenario, playerLeft);
        Vec3[] pair = starts(arena, scenario, !playerLeft);
        return new Vec3[]{pair[1], pair[0]};
    }

    private Vec3 at(Arena arena, boolean left, int x, int y, int z) {
        int max = arena.size() - 1;
        return Vec3.atBottomCenterOf(arena.min().offset(left ? x : max - x, y, left ? z : max - z));
    }

    boolean bridge(BlockPos local) {
        return local.getY() == rise() && local.getX() >= 25 && local.getX() <= 40
                && (local.getZ() >= 26 && local.getZ() <= 29 || local.getZ() >= 36 && local.getZ() <= 39);
    }

    boolean overwatch(BlockPos local) {
        int x = local.getX(), z = local.getZ();
        return local.getY() >= rise() + 1
                && (x >= 19 && x <= 24 && z >= 16 && z <= 21 || x >= 41 && x <= 46 && z >= 44 && z <= 49);
    }

    boolean dais(BlockPos local) {
        return local.getY() >= rise() + 1 && local.getX() >= 30 && local.getX() <= 35
                && local.getZ() >= 30 && local.getZ() <= 35;
    }
}
