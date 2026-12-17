package dev.alex.mobai.tournament;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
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
            {"canopy", "pillars", "peaks", "ruins", "procedural", "plains", "hills", "maze", "town", "village",
                    "castle", "ramparts", "spans", "towers", "heights"};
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
    private static final int CASTLE = 10;
    private static final int RAMPARTS = 11;
    private static final int SPANS = 12;
    private static final int TOWERS = 13;
    private static final int HEIGHTS = 14;
    /** No fully flat control map: every arena has terrain, obstacles or trees. */
    private static final int[] SEQUENCE = {
            MAZE, HILLS, PROCEDURAL, PLAINS, RUINS, MAZE, HILLS, TOWN,
            PLAINS, RUINS, CANOPY, CANOPY, PILLARS, PEAKS, VILLAGE, VILLAGE
    };
    /** Positioning-focused layouts. All 16 slots are tactical, four copies each. */
    private static final int[] TACTICAL_SEQUENCE = {
            CASTLE, SPANS, RAMPARTS, TOWERS,
            CASTLE, SPANS, RAMPARTS, TOWERS,
            CASTLE, SPANS, RAMPARTS, TOWERS,
            CASTLE, SPANS, RAMPARTS, TOWERS
    };

    enum ArenaSet {
        STANDARD, TACTICAL, ALL, HEIGHTS;

        static ArenaSet parse(String value) {
            String key = value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
            if (key.isEmpty() || key.equals("standard")) return STANDARD;
            if (key.equals("tactical")) return TACTICAL;
            if (key.equals("heights")) return HEIGHTS;
            if (key.equals("all")) return ALL;
            throw new IllegalArgumentException("Unknown arena mapset: " + value + " (use standard, tactical, heights or all)");
        }
    }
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
    /** Compact 7x7 spawn platforms keep tactical corner/edge pockets clear of structures. */
    private static final Style COMPACT_PARAPET =
            new Style(SpawnPlatform.Shape.SQUARE, 7, 7, 4, SpawnPlatform.Rail.PARAPET, 0);
    private static final Style COMPACT_CRENEL =
            new Style(SpawnPlatform.Shape.SQUARE, 7, 7, 4, SpawnPlatform.Rail.CRENEL, 0);
    private static final Style COMPACT_OPEN =
            new Style(SpawnPlatform.Shape.SQUARE, 7, 7, 4, SpawnPlatform.Rail.OPEN, 0);

    private ArenaBuilder() {}

    static List<Arena> build(ServerLevel level, int count) {
        return build(level, count, "standard");
    }

    static List<Arena> build(ServerLevel level, int count, String mapset) {
        return build(level, count, ArenaSet.parse(mapset));
    }

    static List<Arena> build(ServerLevel level, int count, ArenaSet set) {
        return build(level, count, set, BASE_X, BASE_Z, false);
    }

    /** GameTest entry point: builds every tactical arena in a far world corner and runs reachability checks. */
    static List<Arena> validateTacticalArenas(ServerLevel level) {
        build(level, TACTICAL_SEQUENCE.length, ArenaSet.TACTICAL, 1024, 1024, true);
        return build(level, 16, ArenaSet.HEIGHTS, 1536, 1024, true);
    }

    private static List<Arena> build(ServerLevel level, int count, ArenaSet set,
                                     int baseX, int baseZ, boolean validateTactical) {
        List<Arena> arenas = new ArrayList<>();
        int columns = Math.max(1, (int) Math.ceil(Math.sqrt(count)));
        int[] copies = new int[LAYOUT_NAMES.length];
        for (int i = 0; i < count; i++) {
            boolean tactical;
            int slot;
            if (set == ArenaSet.STANDARD) {
                tactical = false;
                slot = i % SEQUENCE.length;
            } else if (set == ArenaSet.TACTICAL || set == ArenaSet.HEIGHTS) {
                tactical = true;
                slot = i % TACTICAL_SEQUENCE.length;
            } else {
                // Interleaved so a small ALL run samples both families; -Parenas=32 builds all 32.
                tactical = (i & 1) == 1;
                slot = (i / 2) % SEQUENCE.length;
            }
            int layout = set == ArenaSet.HEIGHTS ? HEIGHTS : tactical ? TACTICAL_SEQUENCE[slot] : SEQUENCE[slot];
            int x = baseX + (i % columns) * SPACING;
            int z = baseZ + (i / columns) * SPACING;
            int copy = copies[layout]++;
            BlockPos min = new BlockPos(x, FLOOR_Y, z);
            Placement placement = tactical ? tacticalPlacement(layout, copy) : placement(slot);
            SpawnPlatform platformA = platform(min, placement.ax, placement.az,
                    placement.adx, placement.adz, placement.a);
            SpawnPlatform platformB = platform(min, placement.bx, placement.bz,
                    placement.bdx, placement.bdz, placement.b);
            String base = LAYOUT_NAMES[layout] + "-" + (copy + 1);
            String name = base + "-" + platformA.kind() + "_vs_" + platformB.kind();
            Arena arena = new Arena(name, min, SIZE, platformA, platformB, layout == HEIGHTS ? new Heights(copy) : null);
            validate(arena);
            prepare(level, arena, layout, i, copy, validateTactical);
            arenas.add(arena);
        }
        return arenas;
    }

    private static boolean isTactical(int layout) {
        return layout >= CASTLE;
    }

    private static Style compactStyle(int variant) {
        return switch (Math.floorMod(variant, 3)) {
            case 0 -> COMPACT_PARAPET;
            case 1 -> COMPACT_CRENEL;
            default -> COMPACT_OPEN;
        };
    }

    /** Tactical spawns use compact platforms at positions deliberately clear of the structures. */
    private static Placement tacticalPlacement(int layout, int variant) {
        Style a = compactStyle(variant);
        Style b = compactStyle(variant + 1);
        return switch (layout) {
            case HEIGHTS -> new Placement(8, 8, 1, 0, a, 57, 57, -1, 0, a);
            case CASTLE, SPANS -> new Placement(8, 8, 1, 0, a, 57, 57, -1, 0, b);
            case RAMPARTS -> new Placement(8, 33, 0, 1, a, 57, 33, 0, -1, b);
            case TOWERS -> new Placement(33, 8, 1, 0, a, 33, 57, -1, 0, b);
            default -> throw new IllegalArgumentException("Not a tactical layout: " + layout);
        };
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
            case 7 -> new Placement(14, 33, 1, 0, CROSS_CRENEL, 51, 33, -1, 0, OCT_CRENEL);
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

    private static void prepare(ServerLevel level, Arena arena, int layout, int seedIndex, int variant,
                                boolean validateTactical) {
        BlockPos min = arena.min();
        int maxX = min.getX() + arena.size() - 1;
        int maxZ = min.getZ() + arena.size() - 1;
        int relief = relief(layout);
        boolean natural = relief > 0 || layout == CANOPY || layout == MAZE || layout == VILLAGE;
        load(level, min.getX() - 16, min.getZ() - 16, maxX + 16, maxZ + 16);

        for (int x = min.getX() - 2; x <= maxX + 2; x++) {
            for (int z = min.getZ() - 2; z <= maxZ + 2; z++) {
                for (int y = BOTTOM - 2; y <= min.getY() + Arena.TOP_ABOVE_FLOOR; y++) {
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
            case HEIGHTS -> arena.heights().build(level, arena);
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
            case CASTLE -> {
                castle(level, arena, variant);
                aFewTrees(level, arena, random, new int[][]{{4, 30}, {61, 30}, {30, 4}, {35, 61}}, 4);
            }
            case RAMPARTS -> {
                ramparts(level, arena, variant);
                aFewTrees(level, arena, random, new int[][]{{5, 6}, {60, 6}, {5, 59}, {60, 59}}, 4);
            }
            case SPANS -> {
                spans(level, arena, variant);
                aFewTrees(level, arena, random, new int[][]{{5, 32}, {60, 32}, {32, 5}, {32, 60}}, 4);
            }
            case TOWERS -> {
                towers(level, arena, variant);
                aFewTrees(level, arena, random, new int[][]{{5, 8}, {60, 8}, {5, 57}, {60, 57}}, 4);
            }
            default -> { }
        }
        spawnPlatforms(level, arena);
        if (validateTactical && isTactical(layout)) validateReachability(level, arena);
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

    // ------------------------------------------------------------ tactical
    private static void block(ServerLevel level, Arena arena, int x, int h, int z, BlockState state) {
        level.setBlock(new BlockPos(arena.min().getX() + x, arena.min().getY() + h,
                arena.min().getZ() + z), state, 2);
    }

    static void fill(ServerLevel level, Arena arena, int x0, int h0, int z0,
                             int x1, int h1, int z1, BlockState state) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int h = Math.min(h0, h1); h <= Math.max(h0, h1); h++) {
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                    block(level, arena, x, h, z, state);
                }
            }
        }
    }

    /** Solid staircase rising away from its foot; {@code k=1} is the lowest one-block step. */
    private static void stairColumn(ServerLevel level, Arena arena, int x, int z, int topH, int bottomH,
                                    BlockState state) {
        fill(level, arena, x, bottomH, z, x, topH, z, state);
    }

    /**
     * A few ornamental/sightline trees on the flat tactical maps. Uses the same
     * vanilla tree features as the canopy layout, with a small grass planter so
     * they root cleanly on the stone tactical ground.
     */
    private static void aFewTrees(ServerLevel level, Arena arena, RandomSource random, int[][] sites, int max) {
        var features = level.registryAccess().lookupOrThrow(Registries.FEATURE);
        var spruce = features.getOrThrow(TreeFeatures.SPRUCE);
        var oak = features.getOrThrow(TreeFeatures.OAK);
        var fancy = features.getOrThrow(TreeFeatures.FANCY_OAK);
        int placed = 0;
        for (int[] site : sites) {
            if (placed >= max) break;
            int lx = site[0], lz = site[1];
            int wx = arena.min().getX() + lx;
            int wz = arena.min().getZ() + lz;
            if (spawnPocket(arena, wx, wz)) continue;
            if (lx < 2 || lz < 2 || lx >= arena.size() - 2 || lz >= arena.size() - 2) continue;
            BlockPos origin = new BlockPos(wx, arena.min().getY(), wz);
            if (!level.getBlockState(origin.below()).isSolid()
                    || !level.getBlockState(origin).isAir()
                    || !level.getBlockState(origin.above()).isAir()) continue;
            // Plant a small grass patch and clear any accidental overlap.
            level.setBlock(origin.below(), GRASS, 2);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos p = origin.below().offset(dx, 0, dz);
                    if (level.getBlockState(p).is(Blocks.STONE)) level.setBlock(p, GRASS, 2);
                }
            }
            int pick = random.nextInt(100);
            var tree = pick < 35 ? spruce : pick < 78 ? oak : fancy;
            if (tree.value().place(level, level.getChunkSource().getGenerator(), random, origin)) {
                placed++;
            }
        }
        System.out.println("[alexai-tournament] " + arena.name() + " tacticalTrees=" + placed);
    }

    /** Low ground-level clutter that skips spawn pockets so platforms/stairs stay clear. */
    private static void clutter(ServerLevel level, Arena arena, int x, int z, int height, BlockState state) {
        if (spawnPocket(arena, arena.min().getX() + x, arena.min().getZ() + z)) return;
        fill(level, arena, x, 0, z, x, height - 1, z, state);
    }

    private static void clutterSegment(ServerLevel level, Arena arena, int x0, int z0, int x1, int z1,
                                       int height, BlockState state) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                clutter(level, arena, x, z, height, state);
            }
        }
    }

    /**
     * 3x3 landing bay on a 1-wide bridge with two low cover teeth and a support pier.
     * The main lane stays walkable; the side cells make small fighting alcoves.
     */
    private static void bridgeBay(ServerLevel level, Arena arena, int cx, int cz, int deckH,
                                  boolean alongX, int supportFloorH) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                block(level, arena, cx + dx, deckH, cz + dz, PLANKS);
            }
        }
        if (alongX) {
            block(level, arena, cx, deckH + 1, cz - 1, WALL);
            block(level, arena, cx, deckH + 1, cz + 1, WALL);
        } else {
            block(level, arena, cx - 1, deckH + 1, cz, WALL);
            block(level, arena, cx + 1, deckH + 1, cz, WALL);
        }
        fill(level, arena, cx, supportFloorH, cz, cx, deckH - 1, cz, WALL);
    }

    // ---------------------------------------------------------------- castle
    /**
     * Multi-storey keep, crenellated curtain wall with four wall-walks stairs,
     * courtyard clutter, four thin bridges with cover bays, and interior rooms.
     */
    private static void castle(ServerLevel level, Arena arena, int variant) {
        int bridgeN = 34 + (variant & 1);
        int bridgeS = 31 - (variant & 1);
        // Curtain wall ring: x/z 18..47, two blocks thick, walk surface at feet height 4.
        for (int x = 18; x <= 47; x++) {
            for (int z = 18; z <= 47; z++) {
                boolean ring = x <= 19 || x >= 46 || z <= 19 || z >= 46;
                if (!ring) continue;
                fill(level, arena, x, 0, z, x, 3, z, WALL);
            }
        }
        // Outer crenellations with a few gaps for firing positions.
        for (int x = 18; x <= 47; x++) {
            for (int z = 18; z <= 47; z++) {
                boolean outer = x == 18 || x == 47 || z == 18 || z == 47;
                if (!outer || ((x + z) & 1) != 0) continue;
                if ((x == 30 || x == 35 || z == 30 || z == 35) && ((x + z) % 4 == 0)) continue;
                block(level, arena, x, 4, z, WALL);
            }
        }
        // North and south gates through the two-thick wall (lintel remains at h=3).
        fill(level, arena, 32, 0, 18, 33, 2, 19, AIR);
        fill(level, arena, 30, 0, 46, 31, 2, 47, AIR);
        // Four courtyard stairs: north and south 2-wide, west and east 2-wide.
        for (int k = 1; k <= 4; k++) {
            int x = 25 + k;
            for (int z = 20; z <= 21; z++) stairColumn(level, arena, x, z, k - 1, 0, WALL);
        }
        for (int k = 1; k <= 4; k++) {
            int x = 40 - k;
            for (int z = 44; z <= 45; z++) stairColumn(level, arena, x, z, k - 1, 0, WALL);
        }
        for (int k = 1; k <= 4; k++) {
            int z = 28 + k;
            for (int x = 20; x <= 21; x++) stairColumn(level, arena, x, z, k - 1, 0, WALL);
        }
        for (int k = 1; k <= 4; k++) {
            int z = 33 - k;
            for (int x = 44; x <= 45; x++) stairColumn(level, arena, x, z, k - 1, 0, WALL);
        }
        // Keep shell x/z 25..40, ground through third storey.
        for (int x = 25; x <= 40; x++) {
            for (int z = 25; z <= 40; z++) {
                boolean edge = x == 25 || x == 40 || z == 25 || z == 40;
                if (edge) fill(level, arena, x, 0, z, x, 10, z, WALL);
            }
        }
        // Floor slabs at feet heights 4 and 8, roof slab at feet height 12.
        fill(level, arena, 26, 3, 26, 39, 3, 39, STONE);
        fill(level, arena, 26, 7, 26, 39, 7, 39, STONE);
        fill(level, arena, 25, 11, 25, 40, 11, 40, STONE);
        // Ground -> floor 1: NW and SW stairwells.
        for (int k = 1; k <= 4; k++) {
            for (int z = 26; z <= 27; z++) stairColumn(level, arena, 25 + k, z, k - 1, 0, STONE);
            for (int z = 36; z <= 37; z++) stairColumn(level, arena, 25 + k, z, k - 1, 0, STONE);
        }
        fill(level, arena, 26, 3, 26, 28, 3, 27, AIR);
        fill(level, arena, 26, 3, 36, 28, 3, 37, AIR);
        // Floor 1 -> floor 2: SE and SW stairwells.
        for (int k = 1; k <= 4; k++) {
            for (int z = 38; z <= 39; z++) stairColumn(level, arena, 40 - k, z, 3 + k, 4, STONE);
            for (int z = 31; z <= 32; z++) stairColumn(level, arena, 25 + k, z, 3 + k, 4, STONE);
        }
        fill(level, arena, 37, 7, 38, 39, 7, 39, AIR);
        fill(level, arena, 26, 7, 31, 28, 7, 32, AIR);
        // Floor 2 -> roof: NE and SW stairwells.
        for (int k = 1; k <= 4; k++) {
            for (int x = 37; x <= 38; x++) stairColumn(level, arena, x, 25 + k, 7 + k, 8, STONE);
            for (int z = 34; z <= 35; z++) stairColumn(level, arena, 25 + k, z, 7 + k, 8, STONE);
        }
        fill(level, arena, 37, 11, 26, 38, 11, 28, AIR);
        fill(level, arena, 26, 11, 34, 28, 11, 35, AIR);
        // Ground-floor doors: 2-wide north gate plus 1-wide south, west and east side doors.
        fill(level, arena, 32, 0, 25, 33, 1, 25, AIR);
        fill(level, arena, 29, 0, 40, 29, 1, 40, AIR);
        fill(level, arena, 25, 0, 33, 25, 1, 33, AIR);
        fill(level, arena, 40, 0, 32, 40, 1, 32, AIR);
        // Floor-1 doors onto four bridges and arrow-slit windows.
        int bridgeWestZ = 35;
        int bridgeEastZ = 38;
        fill(level, arena, bridgeN, 4, 25, bridgeN, 5, 25, AIR);
        fill(level, arena, bridgeS, 4, 40, bridgeS, 5, 40, AIR);
        fill(level, arena, 25, 4, bridgeWestZ, 25, 5, bridgeWestZ, AIR);
        fill(level, arena, 40, 4, bridgeEastZ, 40, 5, bridgeEastZ, AIR);
        for (int[] slit : new int[][]{{25, 5, 29}, {25, 5, 38}, {40, 5, 29}, {40, 5, 35},
                {30, 5, 25}, {37, 5, 25}, {32, 5, 40}, {36, 5, 40}}) {
            block(level, arena, slit[0], slit[1], slit[2], AIR);
        }
        // Floor-2 arrow slits.
        for (int[] slit : new int[][]{{25, 9, 29}, {25, 9, 36}, {40, 9, 29}, {40, 9, 36},
                {29, 9, 25}, {35, 9, 25}, {29, 9, 40}, {35, 9, 40}}) {
            block(level, arena, slit[0], slit[1], slit[2], AIR);
        }
        // Interior partitions with 1-wide doorways: rooms and sightline breaks on each storey.
        // Ground storey.
        fill(level, arena, 26, 0, 32, 31, 2, 32, WALL);
        fill(level, arena, 28, 0, 32, 28, 1, 32, AIR);
        fill(level, arena, 35, 0, 33, 35, 2, 39, WALL);
        fill(level, arena, 35, 0, 36, 35, 1, 36, AIR);
        // Floor 1.
        fill(level, arena, 33, 4, 28, 33, 6, 33, WALL);
        fill(level, arena, 33, 4, 30, 33, 5, 30, AIR);
        fill(level, arena, 31, 4, 36, 36, 6, 36, WALL);
        fill(level, arena, 33, 4, 36, 33, 5, 36, AIR);
        // Floor 2.
        fill(level, arena, 32, 8, 31, 38, 10, 31, WALL);
        fill(level, arena, 35, 8, 31, 35, 9, 31, AIR);
        fill(level, arena, 31, 8, 33, 31, 10, 38, WALL);
        fill(level, arena, 31, 8, 36, 31, 9, 36, AIR);
        // Roof parapet with corner merlons and low central cover walls.
        for (int x = 25; x <= 40; x++) {
            for (int z = 25; z <= 40; z++) {
                boolean edge = x == 25 || x == 40 || z == 25 || z == 40;
                if (!edge) continue;
                boolean corner = (x == 25 || x == 40) && (z == 25 || z == 40);
                if (corner) {
                    block(level, arena, x, 12, z, WALL);
                    block(level, arena, x, 13, z, WALL);
                } else if (((x + z) & 1) == 0) {
                    block(level, arena, x, 12, z, WALL);
                }
            }
        }
        fill(level, arena, 31, 12, 27, 31, 12, 30, WALL);
        fill(level, arena, 31, 12, 33, 34, 12, 33, WALL);
        fill(level, arena, 38, 12, 35, 39, 12, 35, WALL);
        fill(level, arena, 29, 12, 38, 30, 12, 38, WALL);
        // Four 1-wide bridges with mid-span 3x3 cover bays and support piers.
        for (int z = 20; z <= 24; z++) block(level, arena, bridgeN, 3, z, PLANKS);
        for (int z = 41; z <= 45; z++) block(level, arena, bridgeS, 3, z, PLANKS);
        for (int x = 20; x <= 24; x++) block(level, arena, x, 3, bridgeWestZ, PLANKS);
        for (int x = 41; x <= 45; x++) block(level, arena, x, 3, bridgeEastZ, PLANKS);
        bridgeBay(level, arena, bridgeN, 22, 3, false, 0);
        bridgeBay(level, arena, bridgeS, 43, 3, false, 0);
        bridgeBay(level, arena, 22, bridgeWestZ, 3, true, 0);
        bridgeBay(level, arena, 43, bridgeEastZ, 3, true, 0);
        // Courtyard cover crates and barricades, kept clear of stairs, doors and piers.
        clutterSegment(level, arena, 21, 23, 21, 24, 2, PLANKS);
        clutterSegment(level, arena, 23, 24, 23, 24, 1, LOG);
        clutterSegment(level, arena, 44, 23, 44, 24, 2, PLANKS);
        clutterSegment(level, arena, 45, 24, 45, 24, 1, COBBLE);
        clutterSegment(level, arena, 21, 43, 22, 43, 2, WALL);
        clutterSegment(level, arena, 21, 42, 21, 42, 1, PLANKS);
        clutterSegment(level, arena, 44, 43, 44, 43, 2, PLANKS);
        clutterSegment(level, arena, 45, 43, 45, 43, 1, WALL);
        clutterSegment(level, arena, 24, 23, 24, 23, 1, PLANKS);
        clutterSegment(level, arena, 41, 24, 41, 24, 1, PLANKS);
        // Outside: staggered barricades and rubble lanes around both gates.
        clutterSegment(level, arena, 25, 14, 29, 15, 2, WALL);
        clutterSegment(level, arena, 36, 14, 40, 15, 2, WALL);
        clutterSegment(level, arena, 23, 50, 28, 51, 2, WALL);
        clutterSegment(level, arena, 34, 50, 39, 51, 2, WALL);
        clutterSegment(level, arena, 11, 26, 12, 26, 2, PLANKS);
        clutterSegment(level, arena, 11, 40, 12, 40, 2, PLANKS);
        clutterSegment(level, arena, 53, 26, 54, 26, 2, PLANKS);
        clutterSegment(level, arena, 53, 40, 54, 40, 2, PLANKS);
        clutterSegment(level, arena, 19, 10, 19, 11, 1, COBBLE);
        clutterSegment(level, arena, 46, 10, 46, 11, 1, COBBLE);
        System.out.println("[alexai-tournament] " + arena.name()
                + " castle keep=3storeys bridges=4 wallStairs=4 variants=" + variant);
    }

    // -------------------------------------------------------------- ramparts
    /**
     * Two walled courts with two wall-walk stairs each, a central two-level tower
     * reached by two ground stairs, and three bridge routes with cover bays.
     */
    private static void ramparts(ServerLevel level, Arena arena, int variant) {
        compoundWall(level, arena, 22, 4, 43, 19, true);
        compoundWall(level, arena, 22, 46, 43, 61, false);
        fill(level, arena, 32, 0, 18, 33, 2, 19, AIR);
        fill(level, arena, 32, 0, 46, 33, 2, 47, AIR);
        // North courtyard: two wall-walk stairs.
        for (int k = 1; k <= 6; k++) {
            for (int z = 6; z <= 7; z++) stairColumn(level, arena, 26 + k, z, k - 1, 0, WALL);
            for (int x = 40; x <= 41; x++) stairColumn(level, arena, x, 10 + k, k - 1, 0, WALL);
        }
        // South courtyard: two wall-walk stairs.
        for (int k = 1; k <= 6; k++) {
            for (int z = 58; z <= 59; z++) stairColumn(level, arena, 39 - k, z, k - 1, 0, WALL);
            for (int x = 24; x <= 25; x++) stairColumn(level, arena, x, 54 - k, k - 1, 0, WALL);
        }
        // Central intermediate tower (top feet 6) with a small raised perch (feet 8).
        fill(level, arena, 30, 0, 29, 36, 5, 35, WALL);
        fill(level, arena, 32, 6, 32, 34, 7, 34, WALL);
        block(level, arena, 32, 8, 32, WALL);
        for (int[] c : new int[][]{{30, 29}, {36, 29}, {30, 35}, {36, 35}, {30, 32}}) {
            block(level, arena, c[0], 6, c[1], WALL);
        }
        // Perch stairs from the tower deck (feet 6 -> 8) on the east side.
        stairColumn(level, arena, 35, 34, 6, 6, WALL);
        stairColumn(level, arena, 35, 33, 7, 6, WALL);
        // Direct bridge with mid-bay, plus the route through the central tower.
        for (int z = 20; z <= 45; z++) block(level, arena, 26, 5, z, PLANKS);
        for (int z = 20; z <= 28; z++) block(level, arena, 33, 5, z, PLANKS);
        for (int z = 36; z <= 45; z++) block(level, arena, 33, 5, z, PLANKS);
        bridgeBay(level, arena, 26, 33, 5, false, 0);
        bridgeBay(level, arena, 33, 24, 5, false, 0);
        bridgeBay(level, arena, 33, 40, 5, false, 0);
        // Two ground stairs onto the central tower: east and north sides.
        for (int k = 1; k <= 6; k++) stairColumn(level, arena, 43 - k, 32, k - 1, 0, WALL);
        for (int k = 1; k <= 6; k++) stairColumn(level, arena, 35, 22 + k, k - 1, 0, WALL);
        // Structured clutter in the compounds and middle ground.
        clutterSegment(level, arena, 26, 11, 30, 11, 2, WALL);
        clutterSegment(level, arena, 26, 12, 26, 12, 1, PLANKS);
        clutterSegment(level, arena, 37, 8, 37, 10, 2, WALL);
        clutterSegment(level, arena, 26, 12, 26, 14, 1, PLANKS);
        clutterSegment(level, arena, 36, 52, 36, 56, 2, WALL);
        clutterSegment(level, arena, 39, 49, 39, 50, 2, PLANKS);
        clutterSegment(level, arena, 28, 55, 31, 55, 2, WALL);
        clutterSegment(level, arena, 38, 55, 38, 55, 1, COBBLE);
        for (int[] c : new int[][]{{20, 25}, {20, 40}, {45, 25}, {45, 40}}) {
            fill(level, arena, c[0], 0, c[1], c[0], 1, c[1], WALL);
        }
        clutterSegment(level, arena, 20, 28, 22, 28, 2, WALL);
        clutterSegment(level, arena, 44, 28, 46, 28, 2, WALL);
        clutterSegment(level, arena, 35, 28, 38, 28, 1, PLANKS);
        clutterSegment(level, arena, 44, 43, 46, 43, 2, COBBLE);
        clutterSegment(level, arena, 20, 43, 22, 43, 2, COBBLE);
        clutterSegment(level, arena, 10, 21, 12, 21, 2, PLANKS);
        clutterSegment(level, arena, 10, 44, 12, 44, 2, PLANKS);
        clutterSegment(level, arena, 53, 21, 55, 21, 2, PLANKS);
        clutterSegment(level, arena, 53, 44, 55, 44, 2, PLANKS);
        System.out.println("[alexai-tournament] " + arena.name()
                + " ramparts compounds=2 bridges=3 wallStairs=4 towerStairs=2 perch=1 variants=" + variant);
    }

    private static void compoundWall(ServerLevel level, Arena arena, int x0, int z0, int x1, int z1, boolean north) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean ring = x <= x0 + 1 || x >= x1 - 1 || z <= z0 + 1 || z >= z1 - 1;
                if (!ring) continue;
                fill(level, arena, x, 0, z, x, 5, z, WALL);
            }
        }
        int middleEdge = north ? z1 : z0;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean outer = x == x0 || x == x1 || z == z0 || z == z1;
                if (!outer || z == middleEdge) continue;
                if (((x + z) & 1) != 0) continue;
                block(level, arena, x, 6, z, WALL);
            }
        }
    }

    // ----------------------------------------------------------------- spans
    /**
     * Sunken basin with four elevated platforms in a bridge cycle, three rim
     * stairs, three basin exits, two upper perches and cover bays on the spans.
     */
    private static void spans(ServerLevel level, Arena arena, int variant) {
        fill(level, arena, 18, -1, 18, 47, -4, 47, AIR);
        fill(level, arena, 18, -5, 18, 47, -5, 47, STONE);
        // Three basin exits: west 2-wide, south 1-wide, north 1-wide.
        for (int k = 1; k <= 4; k++) {
            for (int z = 31; z <= 32; z++) stairColumn(level, arena, 22 - k, z, -5 + k, -4, WALL);
            stairColumn(level, arena, 34, 43 + k, -5 + k, -4, WALL);
            stairColumn(level, arena, 29, 22 - k, -5 + k, -4, WALL);
        }
        // Four solid platforms, tops at feet height 6.
        int[][] platforms = {{19, 18}, {40, 18}, {19, 41}, {40, 41}};
        for (int[] p : platforms) {
            fill(level, arena, p[0], -4, p[1], p[0] + 6, 5, p[1] + 6, WALL);
            block(level, arena, p[0], 6, p[1], WALL);
            block(level, arena, p[0] + 6, 6, p[1], WALL);
            block(level, arena, p[0], 6, p[1] + 6, WALL);
            block(level, arena, p[0] + 6, 6, p[1] + 6, WALL);
        }
        // Upper perches: P2 (NE) feet 9, P3 (SW) feet 10.
        fill(level, arena, 42, 6, 20, 44, 8, 22, WALL);
        fill(level, arena, 21, 6, 43, 23, 9, 45, WALL);
        block(level, arena, 42, 9, 20, WALL);
        block(level, arena, 21, 10, 45, WALL);
        // P2 perch stairs on the east ring (rise 3).
        for (int k = 1; k <= 3; k++) stairColumn(level, arena, 45, 24 - k, 5 + k, 6, WALL);
        // P3 perch stairs on the east ring (rise 4).
        for (int k = 1; k <= 4; k++) stairColumn(level, arena, 24, 47 - k, 5 + k, 6, WALL);
        // Thin 1-wide bridge cycle at feet height 6.
        for (int x = 26; x <= 39; x++) {
            block(level, arena, x, 5, 21, PLANKS);
            block(level, arena, x, 5, 44, PLANKS);
        }
        for (int z = 25; z <= 40; z++) {
            block(level, arena, 43, 5, z, PLANKS);
            block(level, arena, 22, 5, z, PLANKS);
        }
        // Cover bays on all four spans, with pier columns rising out of the basin.
        bridgeBay(level, arena, 32, 21, 5, true, -4);
        bridgeBay(level, arena, 32, 44, 5, true, -4);
        bridgeBay(level, arena, 43, 32, 5, false, -4);
        bridgeBay(level, arena, 22, 33, 5, false, -4);
        // Three rim-to-platform staircases: 2-wide north to P1, 1-wide north to P2, 1-wide south to P4.
        for (int k = 1; k <= 6; k++) {
            int z = 11 + k;
            for (int x = 22; x <= 23; x++) stairColumn(level, arena, x, z, k - 1, 0, WALL);
            stairColumn(level, arena, 43, z, k - 1, 0, WALL);
            stairColumn(level, arena, 43, 54 - k, k - 1, 0, WALL);
        }
        // Structured low cover and rubble on the basin floor.
        for (int[] c : new int[][]{{28, 28}, {37, 28}, {28, 37}, {37, 37}}) {
            fill(level, arena, c[0], -4, c[1], c[0], -3, c[1], COBBLE);
        }
        fill(level, arena, 26, -4, 27, 30, -3, 27, WALL);
        fill(level, arena, 35, -4, 38, 39, -3, 38, WALL);
        fill(level, arena, 31, -4, 30, 32, -4, 30, PLANKS);
        fill(level, arena, 34, -4, 35, 34, -3, 35, COBBLE);
        fill(level, arena, 27, -4, 35, 27, -4, 36, PLANKS);
        fill(level, arena, 39, -4, 29, 39, -4, 30, PLANKS);
        // Rim clutter flanking the approach lanes.
        clutterSegment(level, arena, 14, 28, 14, 29, 2, WALL);
        clutterSegment(level, arena, 14, 34, 14, 35, 2, WALL);
        clutterSegment(level, arena, 30, 52, 31, 52, 2, PLANKS);
        clutterSegment(level, arena, 36, 52, 37, 52, 2, COBBLE);
        clutterSegment(level, arena, 18, 14, 20, 14, 2, WALL);
        clutterSegment(level, arena, 47, 14, 47, 16, 2, WALL);
        clutterSegment(level, arena, 16, 45, 17, 46, 1, PLANKS);
        clutterSegment(level, arena, 49, 16, 50, 16, 1, PLANKS);
        System.out.println("[alexai-tournament] " + arena.name()
                + " spans basinDepth=4 platforms=4 perches=2 bridges=4 bays=4 rimStairs=3 exits=3 variants=" + variant);
    }

    // ---------------------------------------------------------------- towers
    /**
     * Four corner towers with upper turrets, a square of cover-bayed thin
     * bridges, four ground access stairs and a clutter-filled central courtyard.
     */
    private static void towers(ServerLevel level, Arena arena, int variant) {
        int[][] bases = {{13, 19}, {44, 19}, {13, 38}, {44, 38}};
        for (int[] b : bases) {
            fill(level, arena, b[0], 0, b[1], b[0] + 8, 5, b[1] + 8, WALL);
            for (int dx = 0; dx <= 8; dx += 8) {
                for (int dz = 0; dz <= 8; dz += 8) block(level, arena, b[0] + dx, 6, b[1] + dz, WALL);
            }
        }
        // Upper turrets: NW feet 8, NE feet 10, SW feet 9, SE feet 8.
        fill(level, arena, 15, 6, 21, 19, 7, 25, WALL);
        fill(level, arena, 46, 6, 21, 50, 9, 25, WALL);
        fill(level, arena, 15, 6, 40, 19, 8, 44, WALL);
        fill(level, arena, 47, 6, 41, 49, 7, 43, WALL);
        // Small cover blocks on the turret tops.
        block(level, arena, 15, 8, 24, WALL);
        block(level, arena, 46, 10, 22, WALL);
        block(level, arena, 15, 9, 41, WALL);
        block(level, arena, 47, 8, 42, WALL);
        // Turret stairs up from the base decks.
        for (int k = 1; k <= 2; k++) stairColumn(level, arena, 20, 27 - k, 5 + k, 6, WALL);
        for (int k = 1; k <= 4; k++) stairColumn(level, arena, 51, 27 - k, 5 + k, 6, WALL);
        for (int k = 1; k <= 3; k++) stairColumn(level, arena, 20, 46 - k, 5 + k, 6, WALL);
        for (int k = 1; k <= 2; k++) stairColumn(level, arena, 50, 45 - k, 5 + k, 6, WALL);
        // Square of 1-wide bridges at feet height 6, with covered mid-bays.
        for (int x = 22; x <= 43; x++) {
            block(level, arena, x, 5, 23, PLANKS);
            block(level, arena, x, 5, 42, PLANKS);
        }
        for (int z = 28; z <= 37; z++) {
            block(level, arena, 17, 5, z, PLANKS);
            block(level, arena, 48, 5, z, PLANKS);
        }
        bridgeBay(level, arena, 32, 23, 5, true, 0);
        bridgeBay(level, arena, 32, 42, 5, true, 0);
        bridgeBay(level, arena, 17, 32, 5, false, 0);
        bridgeBay(level, arena, 48, 33, 5, false, 0);
        // Four ground access stairs, one to each tower base.
        for (int k = 1; k <= 6; k++) {
            stairColumn(level, arena, 17, 12 + k, k - 1, 0, WALL);
            stairColumn(level, arena, 48, 12 + k, k - 1, 0, WALL);
            stairColumn(level, arena, 17, 53 - k, k - 1, 0, WALL);
            stairColumn(level, arena, 48, 53 - k, k - 1, 0, WALL);
        }
        // Structured courtyard clutter: cover pillars, staggered barricades and crates.
        for (int[] c : new int[][]{{27, 31}, {38, 31}, {27, 35}, {38, 35}}) {
            fill(level, arena, c[0], 0, c[1], c[0], 1, c[1], WALL);
        }
        clutterSegment(level, arena, 28, 33, 30, 33, 2, WALL);
        clutterSegment(level, arena, 35, 33, 37, 33, 2, WALL);
        clutterSegment(level, arena, 32, 30, 33, 30, 1, PLANKS);
        clutterSegment(level, arena, 30, 36, 31, 36, 1, PLANKS);
        clutterSegment(level, arena, 26, 22, 29, 22, 2, WALL);
        clutterSegment(level, arena, 37, 25, 40, 25, 2, WALL);
        clutterSegment(level, arena, 27, 47, 29, 47, 2, WALL);
        clutterSegment(level, arena, 36, 45, 39, 45, 2, WALL);
        clutterSegment(level, arena, 23, 26, 23, 27, 1, PLANKS);
        clutterSegment(level, arena, 41, 24, 41, 25, 1, PLANKS);
        clutterSegment(level, arena, 23, 44, 23, 45, 1, COBBLE);
        clutterSegment(level, arena, 41, 44, 41, 45, 1, COBBLE);
        System.out.println("[alexai-tournament] " + arena.name()
                + " towers=4 turrets=4 bridges=4 bays=4 groundStairs=4 variants=" + variant);
    }

    // ------------------------------------------------- tactical reachability
    private static final int[] STEP_X = {1, -1, 0, 0};
    private static final int[] STEP_Z = {0, 0, 1, -1};

    /**
     * GameTest-only safety check: both spawns connect in both directions and no
     * reachable cell is a one-way sink (for example a basin with no usable stair
     * exit). Drops are directed edges, so falling is allowed but trapping is not.
     */
    private static void validateReachability(ServerLevel level, Arena arena) {
        int size = arena.size();
        int minX = arena.min().getX(), minZ = arena.min().getZ(), baseY = arena.min().getY();
        int minY = baseY - 6, maxY = baseY + Arena.TOP_ABOVE_FLOOR - 1;
        int levels = maxY - minY + 1;
        int total = size * size * levels;
        int[] id = new int[total];
        Arrays.fill(id, -1);
        int[] xs = new int[total], ys = new int[total], zs = new int[total];
        int count = 0;
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                for (int y = minY; y <= maxY; y++) {
                    BlockPos feet = new BlockPos(minX + x, y, minZ + z);
                    if (!level.getBlockState(feet.below()).isSolid()
                            || !level.getBlockState(feet).isAir()
                            || !level.getBlockState(feet.above()).isAir()) continue;
                    int idx = ((x * size + z) * levels) + (y - minY);
                    id[idx] = count;
                    xs[count] = x;
                    ys[count] = y;
                    zs[count] = z;
                    count++;
                }
            }
        }
        int[][] out = new int[count][4];
        int[] outN = new int[count];
        List<List<Integer>> inList = new ArrayList<>(count);
        for (int i = 0; i < count; i++) inList.add(new ArrayList<>());
        for (int i = 0; i < count; i++) {
            int x = xs[i], y = ys[i], z = zs[i];
            for (int d = 0; d < 4; d++) {
                int nx = x + STEP_X[d], nz = z + STEP_Z[d];
                if (nx < 0 || nz < 0 || nx >= size || nz >= size) continue;
                int target = cellId(id, size, levels, minY, nx, y, nz);
                if (target < 0) {
                    int up = cellId(id, size, levels, minY, nx, y + 1, nz);
                    if (up >= 0 && level.getBlockState(new BlockPos(minX + x, y + 2, minZ + z)).isAir()) {
                        target = up;
                    } else {
                        BlockPos near = new BlockPos(minX + nx, y, minZ + nz);
                        if (level.getBlockState(near).isAir() && level.getBlockState(near.above()).isAir()) {
                            for (int yy = y - 1; yy >= minY; yy--) {
                                if (!level.getBlockState(new BlockPos(minX + nx, yy, minZ + nz)).isSolid()) {
                                    continue;
                                }
                                int landing = cellId(id, size, levels, minY, nx, yy + 1, nz);
                                if (landing >= 0) target = landing;
                                break;
                            }
                        }
                    }
                }
                if (target < 0) continue;
                out[i][outN[i]++] = target;
                inList.get(target).add(i);
            }
        }
        int[][] in = new int[count][];
        for (int i = 0; i < count; i++) {
            List<Integer> list = inList.get(i);
            int[] edges = new int[list.size()];
            for (int j = 0; j < edges.length; j++) edges[j] = list.get(j);
            in[i] = edges;
        }
        int spawnA = spawnCell(arena, id, size, levels, minX, minZ, minY, arena.spawnA());
        int spawnB = spawnCell(arena, id, size, levels, minX, minZ, minY, arena.spawnB());
        if (spawnA == spawnB) {
            throw new IllegalStateException("Tactical arena " + arena.name() + " spawns share one cell");
        }
        boolean[] forwardA = bfs(spawnA, out);
        boolean[] forwardB = bfs(spawnB, out);
        if (!forwardA[spawnB] || !forwardB[spawnA]) {
            throw new IllegalStateException("Tactical arena " + arena.name()
                    + " has disconnected spawns: A->B=" + forwardA[spawnB] + " B->A=" + forwardB[spawnA]);
        }
        boolean[] reverseA = bfs(spawnA, in);
        boolean[] reverseB = bfs(spawnB, in);
        if (arena.heights() != null) {
            for (Scenario scenario : Scenario.elevated()) {
                for (boolean left : new boolean[]{true, false}) {
                    for (Vec3 point : arena.heights().starts(arena, scenario, left)) {
                        int cell = spawnCell(arena, id, size, levels, minX, minZ, minY, point);
                        if (!forwardA[cell] || !reverseA[cell]) {
                            throw new IllegalStateException(arena.name() + " disconnected " + scenario.id() + " " + point);
                        }
                    }
                }
            }
        }
        List<String> sinks = new ArrayList<>();
        int sinkCount = 0;
        int reachable = 0;
        for (int i = 0; i < count; i++) {
            boolean forward = forwardA[i] || forwardB[i];
            boolean canReturn = reverseA[i] || reverseB[i];
            if (!forward) continue;
            reachable++;
            if (canReturn) continue;
            sinkCount++;
            if (sinks.size() < 5) {
                sinks.add((minX + xs[i]) + "," + ys[i] + "," + (minZ + zs[i]));
            }
        }
        if (sinkCount > 0) {
            throw new IllegalStateException("Tactical arena " + arena.name() + " has " + sinkCount
                    + " reachable one-way sink cells, e.g. " + sinks);
        }
        System.out.println("[alexai-tournament] " + arena.name()
                + " reachable=" + reachable + " sinks=0 spawnsConnected=1");
    }

    private static int cellId(int[] id, int size, int levels, int minY, int x, int y, int z) {
        if (x < 0 || z < 0 || x >= size || z >= size) return -1;
        int yi = y - minY;
        if (yi < 0 || yi >= levels) return -1;
        return id[((x * size + z) * levels) + yi];
    }

    private static int spawnCell(Arena arena, int[] id, int size, int levels,
                                 int minX, int minZ, int minY, Vec3 spawn) {
        int x = (int) Math.floor(spawn.x) - minX;
        int z = (int) Math.floor(spawn.z) - minZ;
        int y = (int) Math.round(spawn.y);
        int cell = cellId(id, size, levels, minY, x, y, z);
        if (cell < 0) {
            throw new IllegalStateException("Tactical arena " + arena.name()
                    + " spawn platform cell is not walkable: " + (minX + x) + "," + y + "," + (minZ + z));
        }
        return cell;
    }

    private static boolean[] bfs(int start, int[][] graph) {
        boolean[] seen = new boolean[graph.length];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        seen[start] = true;
        queue.add(start);
        while (!queue.isEmpty()) {
            int v = queue.poll();
            for (int w : graph[v]) {
                if (seen[w]) continue;
                seen[w] = true;
                queue.add(w);
            }
        }
        return seen;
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
