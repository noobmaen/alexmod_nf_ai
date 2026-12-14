package dev.alex.mobai.tournament;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement;
import net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.phys.Vec3;

/** Builds the arena grid with optional relief, layered cover and a town. */
public final class ArenaBuilder {
    private static final String[] LAYOUT_NAMES =
            {"canopy", "pillars", "peaks", "ruins", "procedural", "plains", "hills", "maze", "town", "village"};
    private static final int CANOPY = 0;
    private static final int PILLARS = 1;
    private static final int PEAKS = 2;
    private static final int RUINS = 3;
    private static final int PROCEDURAL = 4;
    private static final int PLAINS = 5;
    private static final int HILLS = 6;
    private static final int MAZE = 7;
    private static final int TOWN = 8;
    private static final int VILLAGE = 9;
    /** No fully flat control map: every arena has terrain, obstacles or trees. */
    private static final int[] SEQUENCE = {
            MAZE, HILLS, PROCEDURAL, PLAINS, RUINS, MAZE, HILLS, TOWN,
            PLAINS, RUINS, CANOPY, CANOPY, PILLARS, PEAKS, VILLAGE, VILLAGE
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
    private static final BlockState COBBLE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState PLANKS = Blocks.OAK_PLANKS.defaultBlockState();
    private static final BlockState LOG = Blocks.OAK_LOG.defaultBlockState();

    private record Style(SpawnPlatform.Shape shape, int width, int depth, int rise,
                         SpawnPlatform.Rail rail, int overhang) {}

    private record Placement(int ax, int az, int adx, int adz, Style a,
                             int bx, int bz, int bdx, int bdz, Style b) {}

    private static final Style CLASSIC =
            new Style(SpawnPlatform.Shape.SQUARE, 9, 9, 5, SpawnPlatform.Rail.PARAPET, 1);
    private static final Style FLUSH =
            new Style(SpawnPlatform.Shape.SQUARE, 9, 9, 5, SpawnPlatform.Rail.PARAPET, 0);
    private static final Style CRENEL =
            new Style(SpawnPlatform.Shape.SQUARE, 9, 9, 5, SpawnPlatform.Rail.CRENEL, 0);
    private static final Style BIG_CRENEL =
            new Style(SpawnPlatform.Shape.SQUARE, 11, 11, 6, SpawnPlatform.Rail.CRENEL, 1);
    private static final Style WIDE_LOW =
            new Style(SpawnPlatform.Shape.RECT, 11, 7, 4, SpawnPlatform.Rail.PARAPET, 0);
    private static final Style LONG_OPEN =
            new Style(SpawnPlatform.Shape.RECT, 7, 11, 5, SpawnPlatform.Rail.OPEN, 0);
    private static final Style WIDE_OVER =
            new Style(SpawnPlatform.Shape.RECT, 11, 9, 6, SpawnPlatform.Rail.OPEN, 1);
    private static final Style NARROW_CRENEL =
            new Style(SpawnPlatform.Shape.RECT, 7, 9, 4, SpawnPlatform.Rail.CRENEL, 0);
    private static final Style CROSS_OPEN =
            new Style(SpawnPlatform.Shape.CROSS, 9, 9, 5, SpawnPlatform.Rail.OPEN, 0);
    private static final Style CROSS_CRENEL =
            new Style(SpawnPlatform.Shape.CROSS, 9, 9, 4, SpawnPlatform.Rail.CRENEL, 1);
    private static final Style OCT_OPEN =
            new Style(SpawnPlatform.Shape.OCTAGON, 9, 9, 5, SpawnPlatform.Rail.OPEN, 1);
    private static final Style OCT_CRENEL =
            new Style(SpawnPlatform.Shape.OCTAGON, 11, 9, 6, SpawnPlatform.Rail.CRENEL, 1);
    private static final Style OCT_PARAPET =
            new Style(SpawnPlatform.Shape.OCTAGON, 11, 11, 4, SpawnPlatform.Rail.PARAPET, 0);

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
            BlockPos min = new BlockPos(x, FLOOR_Y, z);
            Placement placement = placement(i);
            SpawnPlatform platformA = platform(min, placement.ax, placement.az,
                    placement.adx, placement.adz, placement.a);
            SpawnPlatform platformB = platform(min, placement.bx, placement.bz,
                    placement.bdx, placement.bdz, placement.b);
            String base = LAYOUT_NAMES[layout] + "-" + (copy + 1);
            String name = base + "-" + platformA.kind() + "_vs_" + platformB.kind();
            Arena arena = new Arena(name, min, SIZE, platformA, platformB);
            validate(arena);
            prepare(level, arena, layout, i);
            arenas.add(arena);
        }
        return arenas;
    }

    private static SpawnPlatform platform(BlockPos min, int x, int z, int dx, int dz, Style style) {
        Vec3 spawn = new Vec3(min.getX() + x + 0.5, min.getY() + style.rise, min.getZ() + z + 0.5);
        return new SpawnPlatform(style.shape, style.width, style.depth, style.rise, style.rail,
                style.overhang, dx, dz, spawn);
    }

    /** Deliberately varied platform positions, sizes, shapes, rails and overhangs. */
    private static Placement placement(int index) {
        return switch (index % 16) {
            case 0 -> new Placement(15, 17, 1, 0, CLASSIC, 50, 48, -1, 0, BIG_CRENEL);
            case 1 -> new Placement(15, 45, 1, 0, WIDE_LOW, 49, 18, -1, 0, OCT_CRENEL);
            case 2 -> new Placement(15, 33, 1, 0, CRENEL, 49, 33, -1, 0, WIDE_OVER);
            case 3 -> new Placement(33, 15, 0, 1, LONG_OPEN, 33, 49, 0, -1, CROSS_OPEN);
            case 4 -> new Placement(16, 14, 1, 0, OCT_OPEN, 38, 50, 0, -1, FLUSH);
            case 5 -> new Placement(48, 14, -1, 0, BIG_CRENEL, 16, 49, 1, 0, NARROW_CRENEL);
            case 6 -> new Placement(17, 33, 0, 1, CLASSIC, 48, 30, 0, -1, CRENEL);
            case 7 -> new Placement(15, 15, 1, 0, CROSS_CRENEL, 50, 50, -1, 0, OCT_CRENEL);
            case 8 -> new Placement(33, 16, 1, 0, LONG_OPEN, 33, 50, -1, 0, CROSS_OPEN);
            case 9 -> new Placement(18, 48, 0, -1, FLUSH, 48, 17, 0, 1, OCT_OPEN);
            case 10 -> new Placement(16, 17, 1, 0, CRENEL, 49, 47, 0, -1, CLASSIC);
            case 11 -> new Placement(34, 15, 0, 1, WIDE_LOW, 33, 49, 0, -1, OCT_CRENEL);
            case 12 -> new Placement(15, 34, 1, 0, BIG_CRENEL, 50, 34, -1, 0, NARROW_CRENEL);
            case 13 -> new Placement(18, 16, 1, 0, CROSS_OPEN, 47, 49, 0, -1, LONG_OPEN);
            case 14 -> new Placement(13, 13, 1, 0, CRENEL, 52, 52, -1, 0, FLUSH);
            default -> new Placement(13, 52, 1, 0, CROSS_OPEN, 52, 13, -1, 0, OCT_OPEN);
        };
    }

    private static void validate(Arena arena) {
        int minX = arena.min().getX(), minZ = arena.min().getZ();
        int maxX = minX + arena.size() - 1, maxZ = minZ + arena.size() - 1;
        int ground = arena.min().getY();
        for (SpawnPlatform p : new SpawnPlatform[]{arena.platformA(), arena.platformB()}) {
            if (p.width() % 2 == 0 || p.depth() % 2 == 0 || p.width() < 7 || p.depth() < 7
                    || p.supportU() < 3 || p.supportV() < 3 || p.rise() < 4 || p.rise() > 6
                    || p.floorY() != ground) {
                throw new IllegalStateException("Invalid platform " + p + " in " + arena.name());
            }
            for (int u = -p.halfWidth(); u <= p.halfWidth(); u++) {
                for (int v = -p.halfDepth(); v <= p.halfDepth(); v++) {
                    if (Math.abs(u) <= 2 && Math.abs(v) <= 2 && !p.inDeck(u, v)) {
                        throw new IllegalStateException("Platform core missing at " + u + "," + v
                                + " in " + arena.name());
                    }
                    if (!p.inDeck(u, v)) continue;
                    BlockPos cell = p.cell(u, v, ground);
                    if (cell.getX() <= minX || cell.getX() >= maxX
                            || cell.getZ() <= minZ || cell.getZ() >= maxZ) {
                        throw new IllegalStateException("Platform outside " + arena.name() + ": " + p);
                    }
                }
            }
            for (int i = 0; i <= p.steps() + 2; i++) {
                for (int v = 0; v <= 1; v++) {
                    BlockPos cell = p.cell(p.halfWidth() + 1 + i, v, ground);
                    if (cell.getX() <= minX || cell.getX() >= maxX
                            || cell.getZ() <= minZ || cell.getZ() >= maxZ) {
                        throw new IllegalStateException("Platform stairs outside " + arena.name() + ": " + p);
                    }
                }
            }
        }
    }

    /** 0 flat, 1 ripple, 2 hills, 3 woodland, 4 jagged mountains. */
    private static int relief(int layout) {
        return switch (layout) {
            case PEAKS -> 4;
            case CANOPY -> 3;
            case HILLS -> 2;
            case PILLARS, RUINS, PROCEDURAL, PLAINS -> 1;
            default -> 0;
        };
    }

    private static void prepare(ServerLevel level, Arena arena, int layout, int seedIndex) {
        BlockPos min = arena.min();
        int maxX = min.getX() + arena.size() - 1;
        int maxZ = min.getZ() + arena.size() - 1;
        int relief = relief(layout);
        boolean natural = relief > 0 || layout == CANOPY || layout == MAZE || layout == VILLAGE;
        load(level, min.getX() - 16, min.getZ() - 16, maxX + 16, maxZ + 16);

        for (int x = min.getX() - 2; x <= maxX + 2; x++) {
            for (int z = min.getZ() - 2; z <= maxZ + 2; z++) {
                for (int y = BOTTOM - 2; y <= min.getY() + 22; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.getBlockState(pos).isAir()) level.setBlock(pos, AIR, 2);
                }
            }
        }
        int[][] terrain = layout == PEAKS ? peaksHeight(arena, seedIndex) : null;
        for (int x = min.getX(); x <= maxX; x++) {
            for (int z = min.getZ(); z <= maxZ; z++) {
                int surface = surface(arena, x, z, relief, seedIndex, terrain);
                column(level, x, z, surface, natural,
                        layout == PEAKS && surface >= arena.min().getY() + 2);
            }
        }
        if (relief > 0) {
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            int largestStep = 0;
            for (int x = min.getX(); x <= maxX; x++) {
                for (int z = min.getZ(); z <= maxZ; z++) {
                    int surface = surface(arena, x, z, relief, seedIndex, terrain);
                    low = Math.min(low, surface);
                    high = Math.max(high, surface);
                    if (x < maxX) largestStep = Math.max(largestStep,
                            Math.abs(surface - surface(arena, x + 1, z, relief, seedIndex, terrain)));
                    if (z < maxZ) largestStep = Math.max(largestStep,
                            Math.abs(surface - surface(arena, x, z + 1, relief, seedIndex, terrain)));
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
            case PILLARS -> {
                pillars(level, arena, random, relief, 26, seedIndex);
                layeredPlatforms(level, arena, random, relief, seedIndex);
            }
            case PEAKS -> ravines(level, arena, random, relief, seedIndex, terrain);
            case RUINS -> ruins(level, arena, random, relief, seedIndex);
            case PROCEDURAL -> {
                pillars(level, arena, random, relief, 14, seedIndex);
                ruins(level, arena, random, relief, seedIndex);
                trees(level, arena, random, relief, seedIndex, 26, 5);
            }
            case PLAINS -> trees(level, arena, random, relief, seedIndex, 26, 5);
            case HILLS -> pillars(level, arena, random, relief, 8, seedIndex);
            case MAZE -> maze(level, arena, random);
            case TOWN -> town(level, arena, random, relief, seedIndex);
            case VILLAGE -> village(level, arena);
            default -> { }
        }
        spawnPlatforms(level, arena);
    }

    /** Place a vanilla plains village in the centre, clipped to the arena walls. */
    private static void village(ServerLevel level, Arena arena) {
        try {
            var registry = level.registryAccess();
            var holder = registry.lookupOrThrow(Registries.STRUCTURE).getOrThrow(BuiltinStructures.VILLAGE_PLAINS);
            if (!(holder.value() instanceof JigsawStructure jigsaw)) return;
            ChunkGenerator generator = level.getChunkSource().getGenerator();
            RandomState randomState = level.getChunkSource().randomState();
            int startX = arena.center().getX();
            int startZ = arena.center().getZ();
            // Generate on the world's actual ground height so terrain-matching
            // street pieces join correctly, then lift the finished pieces onto
            // this floating arena.
            int worldGround = generator.getFirstFreeHeight(startX, startZ,
                    net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level, randomState);
            BlockPos start = new BlockPos(startX, worldGround, startZ);
            var context = new Structure.GenerationContext(registry, generator, generator.getBiomeSource(),
                    randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED), randomState,
                    level.getStructureTemplateManager(), level.getSeed(), ChunkPos.containing(start), level,
                    biome -> true);
            var stub = JigsawPlacement.addPieces(context, jigsaw.getStartPool(), Optional.empty(), 6,
                    start, true, Optional.empty(), new JigsawStructure.MaxDistance(26),
                    PoolAliasLookup.EMPTY, JigsawStructure.DEFAULT_DIMENSION_PADDING,
                    JigsawStructure.DEFAULT_LIQUID_SETTINGS);
            if (stub.isEmpty()) {
                System.out.println("[alexai-tournament] " + arena.name() + " village=failed");
                return;
            }
            PiecesContainer pieces = stub.get().getPiecesBuilder().build();
            if (pieces == null) {
                System.out.println("[alexai-tournament] " + arena.name() + " village=failed");
                return;
            }
            int lift = arena.min().getY() - worldGround;
            BlockPos placedStart = start.above(lift);
            for (StructurePiece piece : pieces.pieces()) piece.move(0, lift, 0);
            BoundingBox clip = new BoundingBox(
                    arena.min().getX() + 1, arena.min().getY() - 6, arena.min().getZ() + 1,
                    arena.min().getX() + arena.size() - 2, arena.min().getY() + 30,
                    arena.min().getZ() + arena.size() - 2);
            for (StructurePiece piece : pieces.pieces()) {
                if (piece instanceof PoolElementStructurePiece pool) {
                    pool.place(level, level.structureManager(), generator, level.getRandom(),
                            clip, placedStart, false);
                }
            }
            BoundingBox bounds = pieces.calculateBoundingBox();
            // Decorative entities would distract the duelists.
            for (Mob mob : level.getEntitiesOfClass(Mob.class, arena.bounds().inflate(2))) mob.discard();
            System.out.println("[alexai-tournament] " + arena.name() + " village=plains pieces="
                    + pieces.pieces().size() + " bounds=" + bounds.minX() + "," + bounds.minY() + ","
                    + bounds.minZ() + ".." + bounds.maxX() + "," + bounds.maxY() + "," + bounds.maxZ());
        } catch (RuntimeException failure) {
            System.out.println("[alexai-tournament] " + arena.name() + " village=failed " + failure);
        }
    }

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
                if (spawnPocket(arena, x, z) || random.nextInt(10) < 2) continue;
                for (int y = 0; y < 3; y++) level.setBlock(new BlockPos(x, base + y, z), WALL, 2);
                walls++;
            }
        }
        for (int z = min.getZ() + 7; z < maxZ - 3; z += 9) {
            for (int x = min.getX() + 3; x <= maxX - 3; x++) {
                if (spawnPocket(arena, x, z) || random.nextInt(10) < 2) continue;
                for (int y = 0; y < 3; y++) level.setBlock(new BlockPos(x, base + y, z), WALL, 2);
                walls++;
            }
        }
        int stairs = 0;
        for (int x = min.getX() + 7; x < maxX - 3; x += 9) {
            for (int z : new int[]{min.getZ() + 12, min.getZ() + 34, min.getZ() + 54}) {
                if (spawnPocket(arena, x, z) || spawnPocket(arena, x + 2, z + 2)) continue;
                if (!level.getBlockState(new BlockPos(x, base, z)).is(Blocks.STONE_BRICKS)) continue;
                stairs += stairToTop(level, x, z, base, false);
            }
        }
        for (int z = min.getZ() + 7; z < maxZ - 3; z += 9) {
            for (int x : new int[]{min.getX() + 12, min.getX() + 34, min.getX() + 54}) {
                if (spawnPocket(arena, x, z) || spawnPocket(arena, x + 2, z + 2)) continue;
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
        column(level, x, z, surface, natural, false);
    }

    private static void column(ServerLevel level, int x, int z, int surface, boolean natural, boolean rocky) {
        for (int y = BOTTOM; y <= surface; y++) {
            BlockState state;
            if (y == surface) state = rocky ? STONE : natural ? GRASS : STONE;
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
        if (relief == 0) return flat;
        double dx = x - (arena.min().getX() + arena.size() / 2.0);
        double dz = z - (arena.min().getZ() + arena.size() / 2.0);
        double height = (noise(x, z, seed, 24.0) - 0.5) * 5.2
                + (noise(x, z, seed + 101, 10.0) - 0.5) * 2.4;
        if (relief == 1) {
            return flat + Math.max(-1, Math.min(1, (int) Math.round(height * 0.65)));
        }
        if (relief == 3) {
            double roll = (noise(x, z, seed + 23, 30.0) - 0.5) * 6.8
                    + (noise(x, z, seed + 61, 13.0) - 0.5) * 2.4;
            return flat + Math.max(-3, Math.min(3, (int) Math.round(roll * 0.8)));
        }
        if (relief == 4) {
            return flat + rawPeaks(arena, x, z, seed);
        }
        boolean north = (seed & 1) == 0;
        double towardsRidge = north ? dz : -dz;
        double step = 2.6 + (seed % 3) * 0.7;
        double shelf = step / (1.0 + Math.exp((towardsRidge + 12) * 3.0));
        boolean eastRamp = (seed & 2) != 0;
        if (eastRamp ? dx > 8 : dx < -8) {
            double ramp = eastRamp ? (dx - 8) / 24.0 : (-dx - 8) / 24.0;
            shelf *= Math.clamp(ramp, 0, 1);
        }
        height += shelf;
        height *= spawnBlend(arena, x, z);
        return flat + Math.max(-2, Math.min(4, (int) Math.round(height)));
    }

    private static int surface(Arena arena, int x, int z, int relief, int seed, int[][] terrain) {
        if (terrain != null) {
            return terrain[x - arena.min().getX()][z - arena.min().getZ()];
        }
        return surfaceY(arena, x, z, relief, seed);
    }

    /** Jagged mountain relief: steep cliff plateaus with low winding valleys. */
    private static int rawPeaks(Arena arena, int x, int z, int seed) {
        double ridge = 1.0 - Math.abs(noise(x, z, seed + 37, 20.0) * 2.0 - 1.0);
        double fine = 1.0 - Math.abs(noise(x, z, seed + 89, 8.0) * 2.0 - 1.0);
        double coarse = noise(x, z, seed + 127, 31.0);
        double mountain = (ridge * 0.72 + coarse * 0.28) * spawnBlend(arena, x, z);
        double relative;
        if (mountain > 0.56) {
            relative = 4 + Math.round((mountain - 0.56) / 0.44 * 6.0 + fine * 2.0);
        } else if (mountain > 0.48) {
            relative = 1 + Math.round((mountain - 0.48) / 0.08 * 2.0);
        } else {
            relative = noise(x, z, seed + 301, 7.0) < 0.28 ? -1 : 0;
        }
        return (int) Math.clamp(relative, -2, 12);
    }

    /**
     * Build steep jagged mountain terrain. High plateaus block most sightlines
     * and are mostly impassable except via one carved canyon linking the spawns
     * and a stepped ridge path to one summit. The tops remain open viewpoints.
     */
    private static int[][] peaksHeight(Arena arena, int seed) {
        int size = arena.size();
        int[][] height = new int[size][size];
        int flat = arena.min().getY() - 1;
        int minX = arena.min().getX(), minZ = arena.min().getZ();
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                height[i][j] = rawPeaks(arena, minX + i, minZ + j, seed);
            }
        }
        Vec3 a = peaksLanding(arena.platformA(), minX, minZ, size);
        Vec3 b = peaksLanding(arena.platformB(), minX, minZ, size);
        // Low winding canyon from one spawn landing to the other.
        double mx = (a.x + b.x) * 0.5, mz = (a.z + b.z) * 0.5;
        double dx = b.x - a.x, dz = b.z - a.z;
        double length = Math.max(1, Math.hypot(dx, dz));
        double bend = ((seed & 1) == 0 ? 1 : -1) * (8 + seed % 5);
        double cx = mx - dz / length * bend, cz = mz + dx / length * bend;
        var canyon = new ArrayList<int[]>();
        for (int step = 0; step <= 240; step++) {
            double t = step / 240.0;
            double u = 1 - t;
            double x = u * u * a.x + 2 * u * t * cx + t * t * b.x;
            double z = u * u * a.z + 2 * u * t * cz + t * t * b.z;
            int ci = (int) Math.round(x), cj = (int) Math.round(z);
            for (int oi = -3; oi <= 3; oi++) {
                for (int oj = -3; oj <= 3; oj++) {
                    int i = ci + oi, j = cj + oj;
                    if (i < 1 || j < 1 || i >= size - 1 || j >= size - 1) continue;
                    if (oi * oi + oj * oj > 10) continue;
                    if (height[i][j] > 0) height[i][j] = 0;
                    canyon.add(new int[]{i, j});
                }
            }
        }
        // Flatten the stair landings and the ground immediately below them.
        flattenPeak(height, a, minX, minZ, size, 3);
        flattenPeak(height, b, minX, minZ, size, 3);

        // Find a high summit in the interior and carve a one-block-wide
        // stepped ridge route up from the nearest suitable canyon cell.
        int peakI = -1, peakJ = -1, peakH = 3;
        for (int i = 7; i < size - 7; i++) {
            for (int j = 7; j < size - 7; j++) {
                if (height[i][j] > peakH) {
                    peakH = height[i][j];
                    peakI = i;
                    peakJ = j;
                }
            }
        }
        if (peakI >= 0 && !canyon.isEmpty()) {
            int[] start = null;
            double best = Double.MAX_VALUE;
            for (int[] cell : canyon) {
                double d = Math.hypot(cell[0] - peakI, cell[1] - peakJ);
                if (d >= peakH + 4 && d < best) {
                    best = d;
                    start = cell;
                }
            }
            if (start == null) start = canyon.get(0);
            int steps = (int) Math.ceil(Math.hypot(peakI - start[0], peakJ - start[1]));
            int i = start[0], j = start[1];
            for (int k = 0; k <= steps; k++) {
                double t = steps == 0 ? 1 : (double) k / steps;
                int ci = (int) Math.round(start[0] + (peakI - start[0]) * t);
                int cj = (int) Math.round(start[1] + (peakJ - start[1]) * t);
                if (ci < 1 || cj < 1 || ci >= size - 1 || cj >= size - 1) continue;
                int level = (int) Math.round(peakH * t);
                height[ci][cj] = level;
                if (k > 0) {
                    int prevLevel = (int) Math.round(peakH * (k - 1) / steps);
                    if (Math.abs(level - prevLevel) > 1) level = prevLevel + Integer.signum(level - prevLevel);
                    height[ci][cj] = level;
                }
                i = ci;
                j = cj;
            }
        }
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) height[i][j] += flat;
        }
        return height;
    }

    private static Vec3 peaksLanding(SpawnPlatform p, int minX, int minZ, int size) {
        Vec3 landing = p.local(p.halfWidth() + p.rise() + 1.5, 0.5, -p.rise());
        double i = Math.clamp(landing.x - minX, 2, size - 3);
        double j = Math.clamp(landing.z - minZ, 2, size - 3);
        return new Vec3(i, 0, j);
    }

    private static void flattenPeak(int[][] height, Vec3 point, int minX, int minZ, int size, int radius) {
        int ci = (int) Math.round(point.x), cj = (int) Math.round(point.z);
        for (int oi = -radius; oi <= radius; oi++) {
            for (int oj = -radius; oj <= radius; oj++) {
                int i = ci + oi, j = cj + oj;
                if (i < 1 || j < 1 || i >= size - 1 || j >= size - 1
                        || oi * oi + oj * oj > radius * radius) continue;
                height[i][j] = 0;
            }
        }
    }

    private static double spawnBlend(Arena arena, int x, int z) {
        double blend = 1;
        for (SpawnPlatform platform : new SpawnPlatform[]{arena.platformA(), arena.platformB()}) {
            Vec3 spawn = platform.spawn();
            double distance = Math.hypot(x + 0.5 - spawn.x, z + 0.5 - spawn.z);
            double radius = Math.max(platform.halfWidth(), platform.halfDepth()) + 1.0;
            double t = Math.clamp((distance - radius) / 8.0, 0, 1);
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

    // ---------------------------------------------------------------- town
    /** Two rows of houses around a central street, with roof bridges. */
    private static void town(ServerLevel level, Arena arena, RandomSource random, int relief, int seed) {
        int minX = arena.min().getX();
        int minZ = arena.min().getZ();
        int center = arena.center().getZ();
        int ground = maxGround(level, arena, minX + 2, minZ + 2, 62, 62, relief, seed);
        List<int[]> north = new ArrayList<>();
        List<int[]> south = new ArrayList<>();
        if (random.nextInt(6) != 0) north.add(lot(level, arena, random, minX + 2, minX + 16,
                minZ + 2, minZ + 22, 3, 10, 15, 12, 20, ground, true, relief, seed));
        int[] northCentral = lot(level, arena, random, minX + 18, minX + 47, minZ + 2, center - 3,
                3, 26, 30, 20, 29, ground, true, relief, seed);
        north.add(northCentral);
        if (random.nextInt(6) != 0) north.add(lot(level, arena, random, minX + 50, minX + 63,
                minZ + 2, minZ + 22, 2, 10, 15, 12, 20, ground, true, relief, seed));
        if (random.nextInt(6) != 0) south.add(lot(level, arena, random, minX + 2, minX + 16,
                center + 9, minZ + 61, 1, 10, 15, 12, 20, ground, false, relief, seed));
        int[] southCentral = lot(level, arena, random, minX + 18, minX + 47, center + 3, minZ + 62,
                3, 26, 30, 20, 29, ground, false, relief, seed);
        south.add(southCentral);
        if (random.nextInt(6) != 0) south.add(lot(level, arena, random, minX + 50, minX + 63,
                center + 9, minZ + 61, 3, 10, 15, 12, 20, ground, false, relief, seed));
        int bridges = 0;
        for (List<int[]> row : List.of(north, south)) {
            for (int i = 1; i < row.size(); i++) {
                if (roofBridge(level, row.get(i - 1), row.get(i), true)) bridges++;
            }
        }
        if (roofBridge(level, northCentral, southCentral, false)) bridges++;
        StringBuilder sizes = new StringBuilder();
        for (int[] h : north) sizes.append(sizes.length() == 0 ? "" : " ").append(h[2]).append('x').append(h[3]).append('/').append(h[4]);
        for (int[] h : south) sizes.append(sizes.length() == 0 ? "" : " ").append(h[2]).append('x').append(h[3]).append('/').append(h[4]);
        System.out.println("[alexai-tournament] " + arena.name() + " town houses="
                + (north.size() + south.size()) + " roofs=" + sizes + " bridges=" + bridges);
    }

    private static int[] lot(ServerLevel level, Arena arena, RandomSource random,
                             int x0, int x1, int z0, int z1, int storeys,
                             int minW, int maxW, int minD, int maxD,
                             int ground, boolean facesSouth, int relief, int seed) {
        int lotW = x1 - x0 + 1;
        int lotD = z1 - z0 + 1;
        int w = Math.min(lotW, minW + random.nextInt(Math.max(1, maxW - minW + 1)));
        int d = Math.min(lotD, minD + random.nextInt(Math.max(1, maxD - minD + 1)));
        if (Math.abs(w - d) < 3) {
            if (w + 3 <= Math.min(lotW, maxW)) w += 3;
            else if (d + 3 <= Math.min(lotD, maxD)) d += 3;
            else if (w - 3 >= minW) w -= 3;
            else if (d - 3 >= minD) d -= 3;
        }
        int x = x0 + random.nextInt(Math.max(1, lotW - w + 1));
        int z = z0 + random.nextInt(Math.max(1, lotD - d + 1));
        if (!townCellFree(arena, x, z, w, d)) {
            x = x0;
            z = z0;
        }
        return house(level, arena, random, x, z, w, d, storeys, ground, facesSouth, relief, seed);
    }

    private static boolean townCellFree(Arena arena, int x, int z, int w, int d) {
        int minX = arena.min().getX(), minZ = arena.min().getZ();
        if (x < minX + 2 || z < minZ + 2 || x + w > minX + arena.size() - 2
                || z + d > minZ + arena.size() - 2) return false;
        if (z <= arena.center().getZ() + 2 && z + d - 1 >= arena.center().getZ() - 2) return false;
        for (int px = x; px < x + w; px++) {
            for (int pz = z; pz < z + d; pz++) {
                if (spawnPocket(arena, px, pz)) return false;
            }
        }
        return true;
    }

    private static int[] house(ServerLevel level, Arena arena, RandomSource random, int x, int z,
                               int w, int d, int storeys, int ground, boolean facesSouth,
                               int relief, int seed) {
        int base = ground + 1;
        int roof = base + 4 * storeys - 1;
        for (int dx = 0; dx < w; dx++) {
            for (int dz = 0; dz < d; dz++) {
                for (int y = surfaceY(arena, x + dx, z + dz, relief, seed); y <= ground; y++) {
                    level.setBlock(new BlockPos(x + dx, y, z + dz), COBBLE, 2);
                }
            }
        }
        int doorX = x + w / 2;
        for (int story = 0; story < storeys; story++) {
            int feet = base + 4 * story;
            for (int dx = 0; dx < w; dx++) {
                for (int dz = 0; dz < d; dz++) {
                    boolean edge = dx == 0 || dz == 0 || dx == w - 1 || dz == d - 1;
                    if (!edge) continue;
                    boolean corner = (dx == 0 || dx == w - 1) && (dz == 0 || dz == d - 1);
                    boolean door = story == 0 && dx == doorX - x && dz == (facesSouth ? d - 1 : 0);
                    boolean window = !corner && !door && ((dx + dz + story) % 3 == 0);
                    // Most openings are two blocks tall so they can be walked
                    // through; a quarter keep a sill for a plain window.
                    boolean tall = window && ((dx * 3 + dz * 5 + story) & 3) != 0;
                    for (int y = feet; y <= feet + 2; y++) {
                        if (door && y <= feet + 1) continue;
                        if (tall && y <= feet + 1) continue;
                        if (window && !tall && y == feet + 1) continue;
                        level.setBlock(new BlockPos(x + dx, y, z + dz), corner ? LOG : PLANKS, 2);
                    }
                }
            }
            for (int i = 0; i < 4; i++) {
                for (int dx = 1; dx <= 2 && dx < w - 1; dx++) {
                    level.setBlock(new BlockPos(x + dx, feet + i, z + 1 + i), PLANKS, 2);
                }
            }
            if (w >= 18) {
                int px = x + w / 2;
                for (int dz = 1; dz < d - 1; dz++) {
                    if (Math.abs(dz - d / 2) <= 1) continue;
                    for (int y = feet; y <= feet + 2; y++) {
                        level.setBlock(new BlockPos(px, y, z + dz), PLANKS, 2);
                    }
                }
            }
            if (d >= 18) {
                int pz = z + d / 2;
                for (int dx = 1; dx < w - 1; dx++) {
                    if (Math.abs(dx - w / 2) <= 1) continue;
                    for (int y = feet; y <= feet + 2; y++) {
                        level.setBlock(new BlockPos(x + dx, y, pz), PLANKS, 2);
                    }
                }
            }
            for (int dx = 0; dx < w; dx++) {
                for (int dz = 0; dz < d; dz++) {
                    if (dx >= 1 && dx <= 2 && dz >= 1 && dz <= Math.min(5, d - 2)) continue;
                    level.setBlock(new BlockPos(x + dx, feet + 3, z + dz), PLANKS, 2);
                }
            }
        }
        for (int dx = 0; dx < w; dx++) {
            for (int dz = 0; dz < d; dz++) {
                boolean edge = dx == 0 || dz == 0 || dx == w - 1 || dz == d - 1;
                if (!edge) continue;
                boolean corner = (dx == 0 || dx == w - 1) && (dz == 0 || dz == d - 1);
                if (!corner && (dx + dz) % 3 == 0) continue;
                level.setBlock(new BlockPos(x + dx, roof + 1, z + dz), WALL, 2);
                if (corner) level.setBlock(new BlockPos(x + dx, roof + 2, z + dz), WALL, 2);
            }
        }
        for (int dx = 1; dx <= 2 && dx < w - 1; dx++) {
            for (int dz = 1; dz <= Math.min(5, d - 2); dz++) {
                level.setBlock(new BlockPos(x + dx, roof, z + dz), AIR, 2);
            }
        }
        return new int[]{x, z, w, d, storeys, roof};
    }

    private static boolean roofBridge(ServerLevel level, int[] a, int[] b, boolean alongX) {
        if (a[5] != b[5]) return false;
        int roof = a[5];
        if (alongX) {
            int from = a[0] + a[2];
            int to = b[0] - 1;
            int z0 = Math.max(a[1], b[1]);
            int z1 = Math.min(a[1] + a[3], b[1] + b[3]) - 1;
            if (to < from || to - from > 10 || z1 - z0 < 1) return false;
            int z = z0 + (z1 - z0 - 1) / 2;
            for (int x = from; x <= to; x++) {
                for (int dz = 0; dz <= 1; dz++) {
                    level.setBlock(new BlockPos(x, roof, z + dz), PLANKS, 2);
                }
            }
            for (int dz = 0; dz <= 1; dz++) {
                level.setBlock(new BlockPos(from - 1, roof + 1, z + dz), AIR, 2);
                level.setBlock(new BlockPos(to + 1, roof + 1, z + dz), AIR, 2);
            }
            return true;
        }
        int from = a[1] + a[3];
        int to = b[1] - 1;
        int x0 = Math.max(a[0], b[0]);
        int x1 = Math.min(a[0] + a[2], b[0] + b[2]) - 1;
        if (to < from || to - from > 20 || x1 - x0 < 1) return false;
        int x = x0 + (x1 - x0 - 1) / 2;
        for (int z = from; z <= to; z++) {
            for (int dx = 0; dx <= 1; dx++) {
                level.setBlock(new BlockPos(x + dx, roof, z), PLANKS, 2);
            }
        }
        for (int dx = 0; dx <= 1; dx++) {
            level.setBlock(new BlockPos(x + dx, roof + 1, from - 1), AIR, 2);
            level.setBlock(new BlockPos(x + dx, roof + 1, to + 1), AIR, 2);
        }
        return true;
    }

    // -------------------------------------------------------- pillar terraces
    private static void layeredPlatforms(ServerLevel level, Arena arena, RandomSource random,
                                         int relief, int seed) {
        int[][] sites = {{16, 42}, {34, 8}};
        int built = 0;
        int levels = 0;
        for (int[] site : sites) {
            int x = arena.min().getX() + site[0];
            int z = arena.min().getZ() + site[1];
            int w = 13;
            int d = 13;
            if (!platformClear(level, arena, x, z, w, d, groundStairRise())) continue;
            int ground = maxGround(level, arena, x, z, w, d, relief, seed);
            int decks = 1 + random.nextInt(3);
            int deck = ground + 5;
            deckFloor(level, x, z, w, d, deck);
            deckSupports(level, arena, x, z, w, d, ground, deck, relief, seed);
            groundStairs(level, arena, x, z, w, d, ground, deck);
            int px = x, pz = z, pw = w, pd = d, py = deck;
            for (int f = 1; f < decks; f++) {
                int nx = px + 2, nz = pz + 2, nw = pw - 4, nd = pd - 4, ny = py + 2;
                if (nw < 5) break;
                rimStairs(level, nx, nz, nw, nd, py, ny);
                deckFloor(level, nx, nz, nw, nd, ny);
                px = nx; pz = nz; pw = nw; pd = nd; py = ny;
            }
            built++;
            levels += decks;
        }
        System.out.println("[alexai-tournament] " + arena.name() + " terraces=" + built
                + " levels=" + levels);
    }

    private static int groundStairRise() {
        return 5;
    }

    private static boolean platformClear(ServerLevel level, Arena arena, int x, int z, int w, int d, int rise) {
        int minX = arena.min().getX(), minZ = arena.min().getZ();
        if (x - 1 < minX || z - 1 < minZ || x + w + rise >= minX + arena.size()
                || z + d + 2 >= minZ + arena.size()) return false;
        for (int dx = -1; dx <= w + rise; dx++) {
            for (int dz = -1; dz <= d + 1; dz++) {
                int px = x + dx, pz = z + dz;
                if (spawnPocket(arena, px, pz)) return false;
                if (pz >= arena.center().getZ() - 2 && pz <= arena.center().getZ() + 2) return false;
                for (int y = arena.min().getY() - 3; y <= arena.min().getY() + 2; y++) {
                    if (level.getBlockState(new BlockPos(px, y, pz)).is(Blocks.WATER)) return false;
                }
            }
        }
        return true;
    }

    private static int maxGround(ServerLevel level, Arena arena, int x, int z, int w, int d, int relief, int seed) {
        int high = arena.min().getY() - 2;
        for (int dx = 0; dx < w; dx++) {
            for (int dz = 0; dz < d; dz++) {
                high = Math.max(high, surfaceY(arena, x + dx, z + dz, relief, seed));
            }
        }
        return high;
    }

    private static void deckFloor(ServerLevel level, int x, int z, int w, int d, int y) {
        for (int dx = 0; dx < w; dx++) {
            for (int dz = 0; dz < d; dz++) {
                level.setBlock(new BlockPos(x + dx, y, z + dz), STONE, 2);
                boolean edge = dx == 0 || dz == 0 || dx == w - 1 || dz == d - 1;
                boolean corner = (dx == 0 || dx == w - 1) && (dz == 0 || dz == d - 1);
                if (edge && (corner || (dx + dz) % 3 != 0)) {
                    level.setBlock(new BlockPos(x + dx, y + 1, z + dz), WALL, 2);
                }
            }
        }
    }

    private static void deckSupports(ServerLevel level, Arena arena, int x, int z, int w, int d,
                                     int ground, int deck, int relief, int seed) {
        for (int dx = 0; dx < w; dx += 4) {
            for (int dz = 0; dz < d; dz += 4) {
                int px = x + dx, pz = z + dz;
                int surface = surfaceY(arena, px, pz, relief, seed);
                for (int y = surface + 1; y < deck; y++) {
                    level.setBlock(new BlockPos(px, y, pz), WALL, 2);
                }
            }
        }
    }

    private static void groundStairs(ServerLevel level, Arena arena, int x, int z, int w, int d,
                                     int ground, int deck) {
        int edge = x + w;
        int zc = z + d / 2 - 1;
        int rise = deck - ground;
        for (int i = 0; i < rise; i++) {
            int sx = edge + (rise - 1 - i);
            int sy = ground + 1 + i;
            for (int dz = 0; dz <= 1; dz++) {
                level.setBlock(new BlockPos(sx, sy, zc + dz), STONE, 2);
            }
        }
        for (int y = deck + 1; y <= deck + 2; y++) {
            for (int dz = 0; dz <= 1; dz++) {
                level.setBlock(new BlockPos(edge - 1, y, zc + dz), AIR, 2);
            }
        }
    }

    private static void rimStairs(ServerLevel level, int x, int z, int w, int d,
                                  int lower, int upper) {
        int edge = x + w;
        int zc = z + 2;
        int rise = upper - lower;
        for (int i = 0; i < rise; i++) {
            int sx = edge + (rise - 1 - i);
            int sy = lower + 1 + i;
            for (int dz = 0; dz <= 1; dz++) {
                level.setBlock(new BlockPos(sx, sy, zc + dz), STONE, 2);
            }
        }
        for (int y = upper + 1; y <= upper + 2; y++) {
            for (int dz = 0; dz <= 1; dz++) {
                level.setBlock(new BlockPos(edge - 1, y, zc + dz), AIR, 2);
            }
        }
    }

    // ------------------------------------------------------- spawn platforms
    private static final int[][] STAIR_RING = {
            {-2, 0}, {-2, 1}, {-2, 2}, {-1, 2}, {0, 2}, {1, 2}, {2, 2}, {2, 1},
            {2, 0}, {2, -1}, {2, -2}, {1, -2}, {0, -2}, {-1, -2}, {-2, -2}, {-2, -1}
    };

    private static void spawnPlatforms(ServerLevel level, Arena arena) {
        for (SpawnPlatform platform : new SpawnPlatform[]{arena.platformA(), arena.platformB()}) {
            buildPlatform(level, arena, platform);
            System.out.println("[alexai-tournament] " + arena.name() + " platform="
                    + platform.label(arena.min()) + " shape=" + platform.shape()
                    + " size=" + platform.width() + "x" + platform.depth()
                    + " rise=" + platform.rise() + " rail=" + platform.rail()
                    + " overhang=" + platform.overhang() + " stair=" + platform.stairLabel()
                    + " spawn=" + String.format(java.util.Locale.ROOT, "%.1f,%.1f,%.1f",
                    platform.spawn().x, platform.spawn().y, platform.spawn().z));
        }
        System.out.println("[alexai-tournament] " + arena.name() + " spawnPlatforms=2");
    }

    private static void buildPlatform(ServerLevel level, Arena arena, SpawnPlatform p) {
        int ground = arena.min().getY();
        int deck = ground + p.rise() - 1;
        int hu = p.halfWidth(), hv = p.halfDepth();
        int steps = p.steps();

        // Footprint, undercroft, floor and deck.
        for (int u = -hu; u <= hu; u++) {
            for (int v = -hv; v <= hv; v++) {
                if (!p.inDeck(u, v)) continue;
                level.setBlock(p.cell(u, v, ground - 1), STONE, 2);
                for (int y = ground; y < deck; y++) level.setBlock(p.cell(u, v, y), AIR, 2);
            }
        }
        for (int u = -hu; u <= hu; u++) {
            for (int v = -hv; v <= hv; v++) {
                if (!p.inDeck(u, v)) continue;
                level.setBlock(p.cell(u, v, deck), STONE, 2);
                for (int y = deck + 1; y <= deck + 5; y++) level.setBlock(p.cell(u, v, y), AIR, 2);
            }
        }

        // Central service column and the support ring. With an overhang the
        // deck extends past the support ring, leaving an exposed lip.
        for (int u = -1; u <= 1; u++) {
            for (int v = -1; v <= 1; v++) {
                for (int y = ground - 2; y < deck; y++) level.setBlock(p.cell(u, v, y), WALL, 2);
            }
        }
        for (int u = -hu; u <= hu; u++) {
            for (int v = -hv; v <= hv; v++) {
                if (!p.onSupport(u, v)) continue;
                for (int y = ground + 2; y < deck; y++) level.setBlock(p.cell(u, v, y), WALL, 2);
            }
        }

        // Internal spiral stairs down through the deck opening.
        int spiral = Math.min(steps, STAIR_RING.length - 1);
        for (int i = 0; i <= spiral; i++) {
            level.setBlock(p.cell(STAIR_RING[i][0], STAIR_RING[i][1], deck - 1 - i), STONE, 2);
        }
        for (int i = spiral + 1; i < STAIR_RING.length; i++) {
            level.setBlock(p.cell(STAIR_RING[i][0], STAIR_RING[i][1], ground - 1), STONE, 2);
        }
        for (int u : new int[]{-2, -1}) {
            for (int v = 0; v <= 1; v++) level.setBlock(p.cell(u, v, deck), AIR, 2);
        }
        for (int i = 0; i <= Math.min(2, spiral); i++) {
            level.setBlock(p.cell(STAIR_RING[i][0], STAIR_RING[i][1], deck), AIR, 2);
        }

        // Outer staircase along +u with a cleared landing on the ground.
        for (int i = 0; i <= steps; i++) {
            int y = deck - 1 - i;
            for (int v = 0; v <= 1; v++) {
                for (int sy = ground - 2; sy <= y; sy++) {
                    level.setBlock(p.cell(hu + 1 + i, v, sy), STONE, 2);
                }
                for (int sy = y + 1; sy <= y + 4; sy++) {
                    level.setBlock(p.cell(hu + 1 + i, v, sy), AIR, 2);
                }
            }
        }
        int landing = hu + 1 + steps;
        for (int d = 1; d <= 2; d++) {
            for (int v = 0; v <= 1; v++) {
                level.setBlock(p.cell(landing + d, v, ground - 1), STONE, 2);
                for (int sy = ground; sy <= ground + 4; sy++) {
                    level.setBlock(p.cell(landing + d, v, sy), AIR, 2);
                }
            }
        }

        // Parapet, crenellations or an open deck edge.
        for (int u = -hu; u <= hu; u++) {
            for (int v = -hv; v <= hv; v++) {
                if (!p.inDeck(u, v) || p.stairGap(u, v)) continue;
                boolean edge = !p.inDeck(u + 1, v) || !p.inDeck(u - 1, v)
                        || !p.inDeck(u, v + 1) || !p.inDeck(u, v - 1);
                if (!edge) continue;
                boolean block = switch (p.rail()) {
                    case PARAPET -> true;
                    case OPEN -> false;
                    case CRENEL -> ((Math.abs(u) + Math.abs(v)) & 1) == 0;
                };
                if (block) level.setBlock(p.cell(u, v, deck + 1), WALL, 2);
            }
        }
    }

    /** Shared with the stair-descent GameTests. */
    public static void platform(ServerLevel level, BlockPos spawn, int ground, int dir) {
        int cx = spawn.getX();
        int cz = spawn.getZ();
        int deck = spawn.getY() - 1;
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int y = deck + 1; y <= deck + 4; y++) air(level, cx + dx, y, cz + dz);
                level.setBlock(new BlockPos(cx + dx, deck, cz + dz), WALL, 2);
            }
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int y = ground - 2; y < deck; y++) air(level, cx + dx, y, cz + dz);
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int y = ground - 2; y < deck; y++) {
                    level.setBlock(new BlockPos(cx + dx, y, cz + dz), WALL, 2);
                }
            }
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (Math.abs(dx) != 3 && Math.abs(dz) != 3) continue;
                for (int y = ground + 2; y < deck; y++) {
                    level.setBlock(new BlockPos(cx + dx, y, cz + dz), WALL, 2);
                }
            }
        }
        int[][] ring = {{-2, 0}, {-2, 1}, {-2, 2}, {-1, 2}, {0, 2}, {1, 2}, {2, 2}, {2, 1},
                {2, 0}, {2, -1}, {2, -2}, {1, -2}, {0, -2}, {-1, -2}, {-2, -2}, {-2, -1}};
        // Descend exactly to floor level; hard-coding eleven steps buried the
        // short platforms' stairs below the arena.
        int steps = Math.max(1, deck - ground);
        int spiral = Math.min(steps, ring.length - 1);
        for (int i = 0; i <= spiral; i++) {
            int rx = ring[i][0] * dir;
            int rz = ring[i][1];
            level.setBlock(new BlockPos(cx + rx, deck - 1 - i, cz + rz), STONE, 2);
        }
        // Floor the rest of the shaft so a short spiral cannot leave open holes
        // next to the last step.
        for (int i = spiral + 1; i < ring.length; i++) {
            int rx = ring[i][0] * dir;
            int rz = ring[i][1];
            level.setBlock(new BlockPos(cx + rx, ground - 1, cz + rz), STONE, 2);
        }
        int outer = -2 * dir;
        int inner = outer + (outer > 0 ? -1 : 1);
        for (int x : new int[]{outer, inner}) {
            for (int dz = 0; dz <= 1; dz++) air(level, cx + x, deck, cz + dz);
        }
        // The spiral turns as it drops; the deck corner over that turn clipped
        // the head of anything entering, so open the next ring cell too.
        for (int i = 0; i <= Math.min(2, spiral); i++) {
            air(level, cx + ring[i][0] * dir, deck, cz + ring[i][1]);
        }
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (Math.abs(dx) != 4 && Math.abs(dz) != 4) continue;
                boolean gap = dx == 4 * dir && dz >= 0 && dz <= 1;
                if (!gap) level.setBlock(new BlockPos(cx + dx, deck + 1, cz + dz), WALL, 2);
            }
        }
        for (int i = 0; i <= steps; i++) {
            int x = cx + dir * (5 + i);
            int y = deck - 1 - i;
            for (int dz = 0; dz <= 1; dz++) {
                for (int sy = ground - 2; sy <= y; sy++) {
                    level.setBlock(new BlockPos(x, sy, cz + dz), STONE, 2);
                }
                for (int sy = y + 1; sy <= y + 3; sy++) air(level, x, sy, cz + dz);
            }
        }
        // Clear a short landing so the bottom step never dead-ends into a maze
        // wall or ruin; previously the last step opened straight into terrain.
        int endX = cx + dir * (5 + steps);
        for (int d = 1; d <= 2; d++) {
            for (int dz = 0; dz <= 1; dz++) {
                for (int sy = ground; sy <= ground + 2; sy++) {
                    air(level, endX + dir * d, sy, cz + dz);
                }
            }
        }
    }

    private static void air(ServerLevel level, int x, int y, int z) {
        level.setBlock(new BlockPos(x, y, z), AIR, 2);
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
            if (spawnPocket(arena, x, z)) continue;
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
            if (spawnPocket(arena, x, z) || spawnPocket(arena, x + width - 1, z + width - 1)) continue;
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
            if (sx <= min.getX() || sx >= maxX || sz <= min.getZ() || sz >= maxZ || spawnPocket(arena, sx, sz)) return;
            int ground = surfaceY(arena, sx, sz, relief, seed);
            if (level.getBlockState(new BlockPos(sx, ground, sz)).is(Blocks.WATER)) return;
            int tall = steps - k + 1;
            for (int y = 1; y <= tall; y++) level.setBlock(new BlockPos(sx, ground + y, sz), STONE, 2);
        }
    }

    /** Four long meandering ravines with ramp ends and 2-wide land bridges. */
    private static void ravines(ServerLevel level, Arena arena, RandomSource random,
                                int relief, int seed, int[][] terrain) {
        int length = arena.size() - 12;
        int built = 0;
        for (int zOffset : new int[]{12, 50}) {
            buildRavine(level, arena, random, true, zOffset, length, relief, seed, terrain);
            built++;
        }
        for (int xOffset : new int[]{22, 44}) {
            buildRavine(level, arena, random, false, xOffset, length, relief, seed, terrain);
            built++;
        }
        System.out.println("[alexai-tournament] " + arena.name() + " ravines=" + built + " length=" + length);
    }

    private static void buildRavine(ServerLevel level, Arena arena, RandomSource random,
                                    boolean horizontal, int offset, int length,
                                    int relief, int seed, int[][] terrain) {
        BlockPos min = arena.min();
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
                if (spawnPocket(arena, px, pz)) continue;
                int top = surface(arena, px, pz, relief, seed, terrain);
                for (int d = 0; d < depth; d++) {
                    level.setBlock(new BlockPos(px, top - d, pz), AIR, 2);
                }
                level.setBlock(new BlockPos(px, top - depth, pz), STONE, 2);
            }
        }
    }

    private static void ruins(ServerLevel level, Arena arena, RandomSource random, int relief, int seed) {
        BlockPos min = arena.min();
        for (int i = 0; i < 20; i++) {
            int x = min.getX() + 4 + random.nextInt(arena.size() - 8);
            int z = min.getZ() + 4 + random.nextInt(arena.size() - 8);
            if (spawnPocket(arena, x, z)) continue;
            boolean alongX = random.nextBoolean();
            int length = 3 + random.nextInt(5);
            int height = 1 + random.nextInt(3);
            for (int step = 0; step < length; step++) {
                int px = alongX ? x + step : x;
                int pz = alongX ? z : z + step;
                if (px >= min.getX() + arena.size() || pz >= min.getZ() + arena.size()) break;
                // Ruins deliberately allow walls across the opening sightline.
                if (spawnPocket(arena, px, pz)) break;
                int base = surfaceY(arena, px, pz, relief, seed) + 1;
                if (level.getBlockState(new BlockPos(px, base - 1, pz)).is(Blocks.WATER)) continue;
                for (int y = 0; y < height; y++) level.setBlock(new BlockPos(px, base + y, pz), STONE, 2);
            }
        }
    }

    private static boolean padClear(Arena arena, int x, int z, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (spawnPocket(arena, x + dx, z + dz)) return false;
            }
        }
        return true;
    }

    private static boolean spawnPocket(Arena arena, int x, int z) {
        return inSpawnPocket(arena.platformA(), x, z) || inSpawnPocket(arena.platformB(), x, z);
    }

    private static boolean inSpawnPocket(SpawnPlatform platform, int x, int z) {
        double radius = platform.clearRadius();
        Vec3 spawn = platform.spawn();
        return Math.abs(x + 0.5 - spawn.x) <= radius && Math.abs(z + 0.5 - spawn.z) <= radius;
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
