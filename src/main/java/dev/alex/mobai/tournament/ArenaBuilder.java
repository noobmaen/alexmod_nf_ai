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
import net.minecraft.world.phys.Vec3;

/** Builds a 3x3 grid of 50%-larger arenas with optional multi-block relief. */
final class ArenaBuilder {
    private static final String[] LAYOUT_NAMES =
            {"canopy", "pillars", "pit", "ruins", "procedural", "plains", "hills", "maze"};
    private static final int CANOPY = 0;
    private static final int PILLARS = 1;
    private static final int PIT = 2;
    private static final int RUINS = 3;
    private static final int PROCEDURAL = 4;
    private static final int PLAINS = 5;
    private static final int HILLS = 6;
    private static final int MAZE = 7;
    /** No fully flat control map: every arena has terrain, obstacles or trees. */
    private static final int[] SEQUENCE = {
            MAZE, HILLS, PROCEDURAL, PLAINS, RUINS, MAZE, HILLS, PROCEDURAL,
            PLAINS, RUINS, CANOPY, CANOPY, PILLARS, PIT, MAZE, HILLS
    };
    private static final int SIZE = 66;
    private static final int SPACING = 88;
    private static final int BASE_X = 0;
    private static final int BASE_Z = 0;
    private static final int FLOOR_Y = 30;
    private static final int BOTTOM = 22;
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
        boolean natural = relief > 0 || layout == CANOPY || layout == MAZE;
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
                column(level, x, z, surfaceY(arena, x, z, relief, seedIndex), natural);
            }
        }
        if (relief > 0) {
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            int largestStep = 0;
            for (int x = min.getX(); x <= maxX; x++) {
                for (int z = min.getZ(); z <= maxZ; z++) {
                    int surface = surfaceY(arena, x, z, relief, seedIndex);
                    low = Math.min(low, surface);
                    high = Math.max(high, surface);
                    if (x < maxX) largestStep = Math.max(largestStep, Math.abs(surface - surfaceY(arena, x + 1, z, relief, seedIndex)));
                    if (z < maxZ) largestStep = Math.max(largestStep, Math.abs(surface - surfaceY(arena, x, z + 1, relief, seedIndex)));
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
        if (layout == CANOPY || layout == PILLARS
                || layout == RUINS || layout == PROCEDURAL || layout == PLAINS) {
            ponds(level, arena, random);
        }
        switch (layout) {
            case CANOPY -> trees(level, arena, random, relief, seedIndex, 150, 4);
            case PILLARS -> pillars(level, arena, random, relief, 26, seedIndex);
            case PIT -> ravines(level, arena, random);
            case RUINS -> ruins(level, arena, random, relief, true, seedIndex);
            case PROCEDURAL -> {
                pillars(level, arena, random, relief, 14, seedIndex);
                ruins(level, arena, random, relief, false, seedIndex);
                trees(level, arena, random, relief, seedIndex, 26, 5);
            }
            case PLAINS -> trees(level, arena, random, relief, seedIndex, 26, 5);
            case HILLS -> pillars(level, arena, random, relief, 8, seedIndex);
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
    private static int surfaceY(Arena arena, int x, int z, int relief, int seed) {
        int flat = arena.min().getY() - 1;
        if (relief == 0 || nearSpawn(arena, x, z)) return flat;
        double dx = x - (arena.min().getX() + arena.size() / 2.0);
        double dz = z - (arena.min().getZ() + arena.size() / 2.0);
        // Seeded value noise: each arena gets a different hill field instead of
        // one fixed sine pattern shared by every copy.
        double height = (noise(x, z, seed, 24.0) - 0.5) * 5.2
                + (noise(x, z, seed + 101, 10.0) - 0.5) * 2.4;
        if (relief == 1) {
            return flat + Math.max(-1, Math.min(1, (int) Math.round(height * 0.65)));
        }
        // A cliff with a ramp at one end, but its side, position and height vary
        // per seed so the map is not systematically lopsided.
        boolean north = (seed & 1) == 0;
        double towardsRidge = north ? dz : -dz;
        double step = 2.6 + (seed % 3) * 0.7;
        double shelf = step / (1.0 + Math.exp((towardsRidge + 12) * 3.0));
        boolean eastRamp = (seed & 2) != 0;
        if (eastRamp ? dx > 8 : dx < -8) {
            // Only one end is a walkable ramp; the rest keeps a sharp face.
            double ramp = eastRamp ? (dx - 8) / 24.0 : (-dx - 8) / 24.0;
            shelf *= Math.clamp(ramp, 0, 1);
        }
        height += shelf;
        // Ease both spawns into flat ground so one side is not in a pit while
        // the other sits on a plateau.
        height *= spawnBlend(arena, x, z);
        return flat + Math.max(-2, Math.min(4, (int) Math.round(height)));
    }

    /** 0 at the spawn pockets, 1 beyond the blend radius. */
    private static double spawnBlend(Arena arena, int x, int z) {
        double blend = 1;
        for (Vec3 spawn : new Vec3[]{arena.spawnA(), arena.spawnB()}) {
            double distance = Math.hypot(x + 0.5 - spawn.x, z + 0.5 - spawn.z);
            double t = Math.clamp((distance - 4) / 12.0, 0, 1);
            blend = Math.min(blend, t * t * (3 - 2 * t));
        }
        return blend;
    }

    private static double noise(int x, int z, int seed, double scale) {
        double fx = x / scale;
        double fz = z / scale;
        int x0 = (int) Math.floor(fx);
        int z0 = (int) Math.floor(fz);
        double tx = fx - x0;
        double tz = fz - z0;
        double sx = tx * tx * (3 - 2 * tx);
        double sz = tz * tz * (3 - 2 * tz);
        double low = lerp(hash(x0, z0, seed), hash(x0 + 1, z0, seed), sx);
        double high = lerp(hash(x0, z0 + 1, seed), hash(x0 + 1, z0 + 1, seed), sx);
        return lerp(low, high, sz);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double hash(int x, int z, int seed) {
        int h = x * 374761393 + z * 668265263 + seed * 1274126177;
        h = (h ^ (h >>> 13)) * 1103515245;
        h ^= h >>> 16;
        return (h & 0x7fffffff) / (double) 0x7fffffff;
    }

    /**
     * Mixed forest rooted on the actual surface: spruce, oak and large fancy oak.
     * The canopy layout gets many attempts, so trees crowd together.
     */
    private static void trees(ServerLevel level, Arena arena, RandomSource random, int relief, int seed,
                              int attempts, int spacing) {
        BlockPos min = arena.min();
        var features = level.registryAccess().lookupOrThrow(Registries.FEATURE);
        var spruce = features.getOrThrow(TreeFeatures.SPRUCE);
        var oak = features.getOrThrow(TreeFeatures.OAK);
        var fancy = features.getOrThrow(TreeFeatures.FANCY_OAK);
        List<BlockPos> roots = new java.util.ArrayList<>();
        int placed = 0;
        int large = 0;
        for (int i = 0; i < attempts; i++) {
            int x = min.getX() + 5 + random.nextInt(arena.size() - 10);
            int z = min.getZ() + 5 + random.nextInt(arena.size() - 10);
            if (nearSpawn(arena, x, z)) continue;
            int surface = surfaceY(arena, x, z, relief, seed);
            BlockPos origin = new BlockPos(x, surface + 1, z);
            if (!level.getBlockState(origin.below()).is(Blocks.GRASS_BLOCK)
                    || !level.getBlockState(origin).isAir()
                    || !level.getBlockState(origin.above()).isAir()) continue;
            boolean crowded = false;
            for (BlockPos root : roots) {
                if (root.distSqr(origin) < spacing * spacing) {
                    crowded = true;
                    break;
                }
            }
            if (crowded) continue;
            int pick = random.nextInt(100);
            var tree = pick < 38 ? spruce : pick < 78 ? oak : fancy;
            if (tree.value().place(level, level.getChunkSource().getGenerator(), random, origin)) {
                roots.add(origin);
                placed++;
                if (tree == fancy) large++;
            }
        }
        System.out.println("[alexai-tournament] " + arena.name() + " trees=" + placed + " largeOaks=" + large);
    }

    /**
     * Large stone pillars. Tops are jagged and roughly half have an external
     * staircase, so a ranger or player can climb one instead of treating it as
     * a pure wall.
     */
    private static void pillars(ServerLevel level, Arena arena, RandomSource random, int relief, int count, int seed) {
        BlockPos min = arena.min();
        int maxX = min.getX() + arena.size() - 1;
        int maxZ = min.getZ() + arena.size() - 1;
        int made = 0;
        for (int i = 0; i < count; i++) {
            int width = 2 + random.nextInt(3);
            int height = 6 + random.nextInt(7);
            int x = min.getX() + 5 + random.nextInt(arena.size() - 10 - width);
            int z = min.getZ() + 5 + random.nextInt(arena.size() - 10 - width);
            if (nearSpawn(arena, x, z) || nearSpawn(arena, x + width - 1, z + width - 1)) continue;
            // Pillars may merge into larger masses; that is intentional.
            buildPillar(level, arena, random, relief, seed, x, z, width, height, min, maxX, maxZ);
            made++;
        }
        System.out.println("[alexai-tournament] " + arena.name() + " large pillars=" + made);
    }

    private static void buildPillar(ServerLevel level, Arena arena, RandomSource random, int relief, int seed,
                                    int x, int z, int width, int height, BlockPos min, int maxX, int maxZ) {
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < width; dz++) {
                int surface = surfaceY(arena, x + dx, z + dz, relief, seed);
                if (level.getBlockState(new BlockPos(x + dx, surface, z + dz)).is(Blocks.WATER)) continue;
                int column = height + random.nextInt(3) - 1;
                // Broken edges leave ledges and a less flat silhouette.
                if (random.nextInt(5) == 0) column -= 2 + random.nextInt(2);
                for (int y = 1; y <= column; y++) {
                    level.setBlock(new BlockPos(x + dx, surface + y, z + dz), STONE, 2);
                }
            }
        }
        if (random.nextInt(100) >= 55) return;
        // Steps descend away from one face: walk in from the outside, climb one
        // block per step, then step onto the (one block higher) pillar top.
        int steps = Math.min(8, Math.max(1, height - 1));
        int side = random.nextInt(4);
        for (int k = 1; k <= steps; k++) {
            int sx = side == 0 ? x - k : side == 1 ? x + width - 1 + k : x + width / 2;
            int sz = side == 2 ? z - k : side == 3 ? z + width - 1 + k : z + width / 2;
            if (sx <= min.getX() || sx >= maxX || sz <= min.getZ() || sz >= maxZ || nearSpawn(arena, sx, sz)) return;
            int ground = surfaceY(arena, sx, sz, relief, seed);
            if (level.getBlockState(new BlockPos(sx, ground, sz)).is(Blocks.WATER)) return;
            int tall = steps - k + 1;
            for (int y = 1; y <= tall; y++) level.setBlock(new BlockPos(sx, ground + y, sz), STONE, 2);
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

    private static void ruins(ServerLevel level, Arena arena, RandomSource random, int relief, boolean crossLane, int seed) {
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
                // Ruins deliberately allow walls across the opening sightline.
                if (crossLane ? spawnPocket(arena, px, pz) : nearSpawn(arena, px, pz)) break;
                int base = surfaceY(arena, px, pz, relief, seed) + 1;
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
        return Math.abs(z - arena.center().getZ()) <= 3 || spawnPocket(arena, x, z);
    }

    private static boolean spawnPocket(Arena arena, int x, int z) {
        var a = arena.spawnA();
        var b = arena.spawnB();
        return (Math.abs(x + 0.5 - a.x) < 8 && Math.abs(z + 0.5 - a.z) < 8)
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
