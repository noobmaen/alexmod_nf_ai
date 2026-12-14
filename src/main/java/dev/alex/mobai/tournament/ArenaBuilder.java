package dev.alex.mobai.tournament;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Builds a 3x3 grid of 50%-larger arenas with optional multi-block relief. */
final class ArenaBuilder {
    private static final String[] LAYOUT_NAMES =
            {"field", "canopy", "pillars", "pit", "ruins", "procedural", "plains", "hills", "maze"};
    private static final int FIELD = 0;
    private static final int CANOPY = 1;
    private static final int PILLARS = 2;
    private static final int PIT = 3;
    private static final int RUINS = 4;
    private static final int PROCEDURAL = 5;
    private static final int PLAINS = 6;
    private static final int HILLS = 7;
    private static final int MAZE = 8;
    /** Flat/open layouts are deliberately rare; most slots are broken terrain or maze. */
    private static final int[] SEQUENCE = {
            MAZE, HILLS, PROCEDURAL, PLAINS, RUINS, MAZE, HILLS, PROCEDURAL,
            PLAINS, RUINS, FIELD, CANOPY, PILLARS, PIT, MAZE, HILLS
    };
    private static final int SIZE = 66;
    private static final int SPACING = 88;
    private static final int BASE_X = 0;
    private static final int BASE_Z = 0;
    private static final int FLOOR_Y = 200;
    private static final int BOTTOM = 192;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState DIRT = Blocks.DIRT.defaultBlockState();
    private static final BlockState GRASS = Blocks.GRASS_BLOCK.defaultBlockState();
    private static final BlockState WALL = Blocks.STONE_BRICKS.defaultBlockState();
    private static final BlockState SAND = Blocks.SAND.defaultBlockState();
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();

    private ArenaBuilder() {}

    static List<Arena> build(ServerLevel level, int count) {
        List<Arena> arenas = new ArrayList<>();
        int columns = Math.max(1, (int) Math.ceil(Math.sqrt(count)));
        int[] copies = new int[LAYOUT_NAMES.length];
        for (int i = 0; i < count; i++) {
            int layout = SEQUENCE[i % SEQUENCE.length];
            int x = BASE_X + (i % columns) * SPACING;
            int z = BASE_Z + (i / columns) * SPACING;
            int copy = copies[layout]++;
            String name = LAYOUT_NAMES[layout] + (copy == 0 ? "" : "-" + (copy + 1));
            Arena arena = new Arena(name, new BlockPos(x, FLOOR_Y, z), SIZE);
            prepare(level, arena, layout, i);
            arenas.add(arena);
        }
        return arenas;
    }

    /** 0 flat, 1 gentle one-block relief, 2 multi-block hills and valleys. */
    private static int relief(int layout) {
        return switch (layout) {
            case RUINS, PROCEDURAL, PLAINS -> 1;
            case HILLS -> 2;
            default -> 0;
        };
    }

    private static void prepare(ServerLevel level, Arena arena, int layout, int seedIndex) {
        BlockPos min = arena.min();
        int maxX = min.getX() + arena.size() - 1;
        int maxZ = min.getZ() + arena.size() - 1;
        int relief = relief(layout);
        boolean natural = relief > 0 || layout == FIELD || layout == CANOPY || layout == MAZE;
        load(level, min.getX() - 16, min.getZ() - 16, maxX + 16, maxZ + 16);

        for (int x = min.getX() - 2; x <= maxX + 2; x++) {
            for (int z = min.getZ() - 2; z <= maxZ + 2; z++) {
                for (int y = BOTTOM - 2; y <= min.getY() + 22; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.getBlockState(pos).isAir()) level.setBlock(pos, AIR, 2);
                }
            }
        }
        for (int x = min.getX(); x <= maxX; x++) {
            for (int z = min.getZ(); z <= maxZ; z++) {
                column(level, x, z, surfaceY(arena, x, z, relief), natural);
            }
        }
        if (relief > 0) {
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            int largestStep = 0;
            for (int x = min.getX(); x <= maxX; x++) {
                for (int z = min.getZ(); z <= maxZ; z++) {
                    int surface = surfaceY(arena, x, z, relief);
                    low = Math.min(low, surface);
                    high = Math.max(high, surface);
                    if (x < maxX) largestStep = Math.max(largestStep, Math.abs(surface - surfaceY(arena, x + 1, z, relief)));
                    if (z < maxZ) largestStep = Math.max(largestStep, Math.abs(surface - surfaceY(arena, x, z + 1, relief)));
                }
            }
            System.out.println("[alexai-tournament] " + arena.name() + " relief=" + relief
                    + " surface=" + low + ".." + high + " maxStep=" + largestStep);
        }
        for (int x = min.getX() - 1; x <= maxX + 1; x++) {
            for (int z = min.getZ() - 1; z <= maxZ + 1; z++) {
                if (x != min.getX() - 1 && x != maxX + 1 && z != min.getZ() - 1 && z != maxZ + 1) continue;
                for (int y = BOTTOM; y <= min.getY() + 9; y++) {
                    level.setBlock(new BlockPos(x, y, z), WALL, 2);
                }
            }
        }

        RandomSource random = RandomSource.create(9173L + seedIndex * 131L);
        // Mazes and ravines already provide hard navigation; give the other
        // layouts two open-water obstacles with a guaranteed 2-block depth.
        if (layout == FIELD || layout == CANOPY || layout == PILLARS
                || layout == RUINS || layout == PROCEDURAL || layout == PLAINS) {
            ponds(level, arena, random);
        }
        switch (layout) {
            case CANOPY -> trees(level, arena, random, relief);
            case PILLARS -> pillars(level, arena, random, relief, 24);
            case PIT -> ravines(level, arena, random);
            case RUINS -> ruins(level, arena, random, relief);
            case PROCEDURAL -> {
                pillars(level, arena, random, relief, 12);
                ruins(level, arena, random, relief);
                trees(level, arena, random, relief);
            }
            case PLAINS -> trees(level, arena, random, relief);
            case HILLS -> pillars(level, arena, random, relief, 7);
            case MAZE -> maze(level, arena, random);
            default -> { }
        }
    }

    /**
     * Carve up to two open ponds, each at least 10x10 with two water layers.
     * A solid sand bank at water level keeps the pool from leaking into lower
     * terrain, and the spawn lane/pockets are excluded by {@link #padClear}.
     */
    private static void ponds(ServerLevel level, Arena arena, RandomSource random) {
        BlockPos min = arena.min();
        int base = min.getY();
        int built = 0;
        int surface = 0;
        for (int[] center : new int[][]{{16, 16}, {50, 50}}) {
            int width = 10 + random.nextInt(4);
            int depth = 10 + random.nextInt(4);
            int cx = min.getX() + center[0];
            int cz = min.getZ() + center[1];
            int x0 = cx - width / 2;
            int z0 = cz - depth / 2;
            if (!padClear(arena, cx, cz, Math.max(width, depth) / 2 + 2)) continue;
            // One-block sand bank, raised to the water surface so no side can drain.
            for (int x = x0 - 1; x <= x0 + width; x++) {
                for (int z = z0 - 1; z <= z0 + depth; z++) {
                    boolean inside = x >= x0 && x < x0 + width && z >= z0 && z < z0 + depth;
                    if (inside) continue;
                    for (int y = base; y <= base + 8; y++) level.setBlock(new BlockPos(x, y, z), AIR, 2);
                    for (int y = base - 3; y <= base - 1; y++) level.setBlock(new BlockPos(x, y, z), SAND, 2);
                }
            }
            // Sand bed and exactly two source-water layers (top flush with the bank).
            for (int x = x0; x < x0 + width; x++) {
                for (int z = z0; z < z0 + depth; z++) {
                    for (int y = base; y <= base + 8; y++) level.setBlock(new BlockPos(x, y, z), AIR, 2);
                    level.setBlock(new BlockPos(x, base - 3, z), SAND, 2);
                    level.setBlock(new BlockPos(x, base - 2, z), WATER, 2);
                    level.setBlock(new BlockPos(x, base - 1, z), WATER, 2);
                }
            }
            built++;
            surface += width * depth;
            System.out.println("[alexai-tournament] " + arena.name() + " pond=" + width + "x" + depth
                    + "x2 at " + x0 + "," + z0);
        }
        if (built > 0) {
            System.out.println("[alexai-tournament] " + arena.name() + " ponds=" + built
                    + " waterArea=" + surface + " depth=2");
        }
    }

    private static void maze(ServerLevel level, Arena arena, RandomSource random) {
        BlockPos min = arena.min();
        int maxX = min.getX() + arena.size() - 1;
        int maxZ = min.getZ() + arena.size() - 1;
        int base = min.getY();
        int walls = 0;
        for (int x = min.getX() + 7; x < maxX - 3; x += 9) {
            for (int z = min.getZ() + 3; z <= maxZ - 3; z++) {
                if (nearSpawn(arena, x, z) || random.nextInt(10) < 2) continue;
                for (int y = 0; y < 3; y++) level.setBlock(new BlockPos(x, base + y, z), WALL, 2);
                walls++;
            }
        }
        for (int z = min.getZ() + 7; z < maxZ - 3; z += 9) {
            for (int x = min.getX() + 3; x <= maxX - 3; x++) {
                if (nearSpawn(arena, x, z) || random.nextInt(10) < 2) continue;
                for (int y = 0; y < 3; y++) level.setBlock(new BlockPos(x, base + y, z), WALL, 2);
                walls++;
            }
        }
        int stairs = 0;
        for (int x = min.getX() + 7; x < maxX - 3; x += 9) {
            for (int z : new int[]{min.getZ() + 12, min.getZ() + 34, min.getZ() + 54}) {
                if (nearSpawn(arena, x, z) || nearSpawn(arena, x + 2, z + 2)) continue;
                if (!level.getBlockState(new BlockPos(x, base, z)).is(Blocks.STONE_BRICKS)) continue;
                stairs += stairToTop(level, x, z, base, false);
            }
        }
        for (int z = min.getZ() + 7; z < maxZ - 3; z += 9) {
            for (int x : new int[]{min.getX() + 12, min.getX() + 34, min.getX() + 54}) {
                if (nearSpawn(arena, x, z) || nearSpawn(arena, x + 2, z + 2)) continue;
                if (!level.getBlockState(new BlockPos(x, base, z)).is(Blocks.STONE_BRICKS)) continue;
                stairs += stairToTop(level, x, z, base, true);
            }
        }
        int platforms = platforms(level, arena, base);
        System.out.println("[alexai-tournament] " + arena.name() + " maze walls=" + walls
                + " stairs=" + stairs + " platforms=" + platforms);
    }

    /** Raised 5-6 block platforms at mixed heights, each with a stepped south side. */
    private static int platforms(ServerLevel level, Arena arena, int base) {
        BlockPos min = arena.min();
        int maxX = min.getX() + arena.size() - 1;
        int maxZ = min.getZ() + arena.size() - 1;
        int[][] specs = {{14, 14, 3, 5}, {42, 18, 2, 5}, {18, 44, 3, 6}, {48, 46, 2, 5}};
        int built = 0;
        for (int[] spec : specs) {
            int x = min.getX() + spec[0];
            int z = min.getZ() + spec[1];
            int height = spec[2];
            int size = spec[3];
            if (!padClear(arena, x + size / 2, z + size / 2, size / 2 + 3)) continue;
            if (z + size + height >= maxZ || x + size >= maxX) continue;
            for (int dx = 0; dx < size; dx++) {
                for (int dz = 0; dz < size; dz++) {
                    for (int y = 0; y < height; y++) {
                        level.setBlock(new BlockPos(x + dx, base + y, z + dz), WALL, 2);
                    }
                }
            }
            for (int d = 0; d < height; d++) {
                int columnHeight = height - d;
                int sz = z + size + d;
                for (int dx = 0; dx < size; dx++) {
                    for (int y = 0; y < columnHeight; y++) {
                        level.setBlock(new BlockPos(x + dx, base + y, sz), WALL, 2);
                    }
                }
            }
            // Low parapet with gaps so the top is useful cover rather than a bare slab.
            for (int dx = 0; dx < size; dx += 2) {
                level.setBlock(new BlockPos(x + dx, base + height, z), WALL, 2);
                level.setBlock(new BlockPos(x + dx, base + height, z + size - 1), WALL, 2);
            }
            built++;
        }
        return built;
    }

    /** Three 1-block steps beside a wall, ending level with its 3-block top. */
    private static int stairToTop(ServerLevel level, int x, int z, int base, boolean alongX) {
        for (int i = 0; i < 3; i++) {
            int sx = alongX ? x + i : x + 1;
            int sz = alongX ? z + 1 : z + i;
            if (!level.getBlockState(new BlockPos(sx, base, sz)).isAir()) return 0;
            for (int y = 0; y <= i; y++) {
                level.setBlock(new BlockPos(sx, base + y, sz), WALL, 2);
            }
        }
        return 1;
    }

    private static void column(ServerLevel level, int x, int z, int surface, boolean natural) {
        for (int y = BOTTOM; y <= surface; y++) {
            BlockState state;
            if (y == surface) state = natural ? GRASS : STONE;
            else if (natural && y >= surface - 3) state = DIRT;
            else state = STONE;
            level.setBlock(new BlockPos(x, y, z), state, 2);
        }
    }

    /**
     * Spawn lane and pockets stay flat. Relief 1 is the old one-block ripple;
     * relief 2 adds overlapping hills/valleys up to +4/-2, still walkable slopes.
     */
    private static int surfaceY(Arena arena, int x, int z, int relief) {
        int flat = arena.min().getY() - 1;
        if (relief == 0 || nearSpawn(arena, x, z)) return flat;
        double dx = x - (arena.min().getX() + arena.size() / 2.0);
        double dz = z - (arena.min().getZ() + arena.size() / 2.0);
        double height;
        if (relief == 1) {
            height = Math.sin(dx * 0.17) * Math.cos(dz * 0.14) * 1.7
                    + Math.sin((dx + dz) * 0.08) * 0.9;
            return flat + Math.max(-1, Math.min(1, (int) Math.round(height)));
        }
        height = Math.sin(dx * 0.09) * Math.cos(dz * 0.08) * 2.8
                + Math.sin((dx + dz) * 0.05) * 1.8
                + 2.0 * Math.exp(-((dx - 16) * (dx - 16) + (dz + 10) * (dz + 10)) / 260.0)
                + 1.6 * Math.exp(-((dx + 20) * (dx + 20) + (dz - 16) * (dz - 16)) / 300.0)
                - 1.2;
        // A north shelf with a sharp south face; the west end is a ramp, the rest is cliff.
        double shelf = 3.6 / (1.0 + Math.exp((dz + 12) * 3.0));
        if (dx < -8) shelf *= Math.max(0, Math.min(1, (dx + 32) / 24.0));
        height += shelf;
        return flat + Math.max(-2, Math.min(4, (int) Math.round(height)));
    }

    /** Real spruce features rooted on the actual surface, slopes included. */
    private static void trees(ServerLevel level, Arena arena, RandomSource random, int relief) {
        BlockPos min = arena.min();
        var spruce = level.registryAccess().lookupOrThrow(Registries.FEATURE).getOrThrow(TreeFeatures.SPRUCE);
        int[][] spots = {
                {12, 12}, {24, 50}, {36, 16}, {50, 50}, {58, 22}, {15, 58},
                {54, 10}, {8, 42}, {42, 38}, {28, 28}, {18, 22}, {46, 58}
        };
        int placed = 0;
        for (int[] spot : spots) {
            int x = min.getX() + spot[0];
            int z = min.getZ() + spot[1];
            if (nearSpawn(arena, x, z)) continue;
            int surface = surfaceY(arena, x, z, relief);
            BlockPos origin = new BlockPos(x, surface + 1, z);
            if (!level.getBlockState(origin.below()).is(Blocks.GRASS_BLOCK)
                    || !level.getBlockState(origin).isAir()
                    || !level.getBlockState(origin.above()).isAir()
                    || !level.getBlockState(origin.above(2)).isAir()) continue;
            if (spruce.value().place(level, level.getChunkSource().getGenerator(), random, origin)) {
                placed++;
            }
        }
        System.out.println("[alexai-tournament] " + arena.name() + " spruce trees=" + placed);
    }

    private static void pillars(ServerLevel level, Arena arena, RandomSource random, int relief, int count) {
        BlockPos min = arena.min();
        for (int i = 0; i < count; i++) {
            int x = min.getX() + 4 + random.nextInt(arena.size() - 8);
            int z = min.getZ() + 4 + random.nextInt(arena.size() - 8);
            if (nearSpawn(arena, x, z)) continue;
            int base = surfaceY(arena, x, z, relief) + 1;
            if (level.getBlockState(new BlockPos(x, base - 1, z)).is(Blocks.WATER)) continue;
            int height = 2 + random.nextInt(4);
            for (int y = 0; y < height; y++) level.setBlock(new BlockPos(x, base + y, z), STONE, 2);
        }
    }

    /** Four long meandering ravines with ramp ends and 2-wide land bridges. */
    private static void ravines(ServerLevel level, Arena arena, RandomSource random) {
        int length = arena.size() - 12;
        int built = 0;
        for (int zOffset : new int[]{12, 50}) {
            buildRavine(level, arena, random, true, zOffset, length);
            built++;
        }
        for (int xOffset : new int[]{22, 44}) {
            buildRavine(level, arena, random, false, xOffset, length);
            built++;
        }
        System.out.println("[alexai-tournament] " + arena.name() + " ravines=" + built + " length=" + length);
    }

    private static void buildRavine(ServerLevel level, Arena arena, RandomSource random,
                                    boolean horizontal, int offset, int length) {
        BlockPos min = arena.min();
        int base = min.getY();
        int halfWidth = 1 + random.nextInt(2);
        double phase = random.nextDouble() * Math.PI * 2;
        for (int step = 0; step < length; step++) {
            // Two solid slices every 18 blocks form land bridges across the chasm.
            if (step % 18 < 2) continue;
            int depth = 1 + Math.min(2, Math.min(step, length - 1 - step) / 2);
            int meander = (int) Math.round(2 * Math.sin(step * 0.19 + phase));
            int x = horizontal ? min.getX() + 6 + step : min.getX() + offset + meander;
            int z = horizontal ? min.getZ() + offset + meander : min.getZ() + 6 + step;
            for (int w = -halfWidth; w <= halfWidth; w++) {
                int px = horizontal ? x : x + w;
                int pz = horizontal ? z + w : z;
                if (nearSpawn(arena, px, pz)) continue;
                for (int d = 0; d < depth; d++) {
                    level.setBlock(new BlockPos(px, base - 1 - d, pz), AIR, 2);
                }
                level.setBlock(new BlockPos(px, base - 1 - depth, pz), STONE, 2);
            }
        }
    }

    private static void ruins(ServerLevel level, Arena arena, RandomSource random, int relief) {
        BlockPos min = arena.min();
        for (int i = 0; i < 20; i++) {
            int x = min.getX() + 4 + random.nextInt(arena.size() - 8);
            int z = min.getZ() + 4 + random.nextInt(arena.size() - 8);
            if (nearSpawn(arena, x, z)) continue;
            boolean alongX = random.nextBoolean();
            int length = 3 + random.nextInt(5);
            int height = 1 + random.nextInt(3);
            for (int step = 0; step < length; step++) {
                int px = alongX ? x + step : x;
                int pz = alongX ? z : z + step;
                if (px >= min.getX() + arena.size() || pz >= min.getZ() + arena.size()) break;
                int base = surfaceY(arena, px, pz, relief) + 1;
                if (level.getBlockState(new BlockPos(px, base - 1, pz)).is(Blocks.WATER)) continue;
                for (int y = 0; y < height; y++) level.setBlock(new BlockPos(px, base + y, pz), STONE, 2);
            }
        }
    }

    private static boolean padClear(Arena arena, int x, int z, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (nearSpawn(arena, x + dx, z + dz)) return false;
            }
        }
        return true;
    }

    private static boolean nearSpawn(Arena arena, int x, int z) {
        var a = arena.spawnA();
        var b = arena.spawnB();
        boolean lane = Math.abs(z + 0.5 - (arena.min().getZ() + arena.size() / 2.0 + 0.5)) <= 3.5;
        return lane
                || (Math.abs(x + 0.5 - a.x) < 8 && Math.abs(z + 0.5 - a.z) < 8)
                || (Math.abs(x + 0.5 - b.x) < 8 && Math.abs(z + 0.5 - b.z) < 8);
    }

    private static void load(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
                level.getChunk(cx, cz);
            }
        }
    }
}
