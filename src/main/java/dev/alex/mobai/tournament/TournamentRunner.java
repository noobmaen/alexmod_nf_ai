package dev.alex.mobai.tournament;

import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ai.Duelist;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.melee.Melee;
import dev.alex.mobai.melee.MeleeProfile;
import dev.alex.mobai.ranger.Ranger;
import dev.alex.mobai.ranger.RangerProfile;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/**
 * Automated round-robin over behaviour combinations, mirrored spawn corners,
 * stratified arenas. One bout per arena runs at a time, all on the server
 * thread. Bout ids keep perception isolated, so seven arenas can be simulated
 * in the same tick.
 */
final class TournamentRunner {
    private static final String STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());

    private final MinecraftServer server;
    private final boolean rangerMelee = Boolean.parseBoolean(System.getProperty("alexai.tournament.rangerMelee", "true"));
    private final boolean rangerBread = Boolean.parseBoolean(System.getProperty("alexai.tournament.rangerBread", "true"));
    /** Per-round position traces are large; large statistical runs can keep summaries only. */
    private final boolean traces = Boolean.parseBoolean(System.getProperty("alexai.tournament.traces", "true"));
    private final ServerLevel level;
    private final Path root;
    private final List<Arena> arenas = new ArrayList<>();
    private final List<Result> results = new ArrayList<>();
    private final Map<String, Deque<RoundSpec>> queues = new LinkedHashMap<>();
    private final Map<String, Bout> active = new LinkedHashMap<>();
    private final Map<String, Long> readyAt = new HashMap<>();
    private int roundsPerPairing;
    private int plannedBouts;
    private int boardWidthChars = 24;
    private int shard;
    private int shards;
    private int maxTicks;
    private int concurrency;
    private int nextArena;
    private long startAt;
    private long haltAt;
    private long nextBoard;
    private boolean done;
    private Path dir;
    private BufferedWriter boutsOut;
    private BufferedWriter shotsOut;
    private BufferedWriter planOut;
    private long wallStart;

    TournamentRunner(MinecraftServer server, ServerLevel level, Path root) {
        this.server = server;
        this.level = level;
        this.root = root;
    }

    void start() {
        shards = Math.max(1, Integer.getInteger("alexai.tournament.shards", 1));
        shard = Math.floorMod(Integer.getInteger("alexai.tournament.shard", 0), shards);
        String requested = System.getProperty("alexai.tournament.run", "").trim();
        dir = requested.isEmpty() ? root.resolve("pilot-" + STAMP) : Path.of(requested).toAbsolutePath();
        try {
            Files.createDirectories(dir);
            boutsOut = Files.newBufferedWriter(dir.resolve("bouts.jsonl"), StandardCharsets.UTF_8);
            if (traces) {
                shotsOut = Files.newBufferedWriter(dir.resolve("shots.jsonl"), StandardCharsets.UTF_8);
                planOut = Files.newBufferedWriter(dir.resolve("plan.jsonl"), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        roundsPerPairing = Integer.getInteger("alexai.tournament.rounds", 20);
        maxTicks = Integer.getInteger("alexai.tournament.ticks", 1600);
        int arenaCount = Integer.getInteger("alexai.tournament.arenas", 16);
        String mapset = System.getProperty("alexai.tournament.mapset", "standard");
        arenas.addAll(ArenaBuilder.build(level, arenaCount, mapset));
        int stale = purgeStaleDuelists();
        // Nothing outside the arenas should run: no natural spawns, no block
        // random ticks, no weather or daylight drift during a measurement.
        var rules = level.getGameRules();
        rules.set(GameRules.SPAWN_MOBS, false, server);
        rules.set(GameRules.SPAWN_MONSTERS, false, server);
        rules.set(GameRules.RANDOM_TICK_SPEED, 0, server);
        rules.set(GameRules.ADVANCE_WEATHER, false, server);
        rules.set(GameRules.ADVANCE_TIME, false, server);
        concurrency = Math.max(1, Math.min(arenas.size(),
                Integer.getInteger("alexai.tournament.concurrent", arenas.size())));
        // Several bouts plan paths on the same tick; the shipped 12-walk budget is for normal play.
        SpatialIndex.of(level).setWalkBudget(12 * concurrency);
        for (Arena arena : arenas) queues.put(arena.name(), new ArrayDeque<>());

        String mode = System.getProperty("alexai.tournament.mode", "ranger");
        List<Contender> rangers = java.util.Arrays.stream(
                        System.getProperty("alexai.tournament.profiles", RangerProfile.COMPARISON).split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(id -> contender(id, false))
                .distinct()
                .toList();
        List<Contender> melees = java.util.Arrays.stream(
                        System.getProperty("alexai.tournament.melee", "rush,cover,edge,raider_adaptive,raider_ghost").split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(id -> contender(id, true))
                .distinct()
                .toList();
        List<Scenario> scenarioSpecs = new ArrayList<>();
        String scenarioList = System.getProperty("alexai.tournament.scenarios", "").trim();
        if (scenarioList.equalsIgnoreCase("heights")) {
            scenarioSpecs.addAll(Scenario.heights());
        } else if (scenarioList.equalsIgnoreCase("raider")) {
            scenarioSpecs.addAll(Scenario.all().stream().filter(s -> s.id().startsWith("raider_")).toList());
        } else if (scenarioList.equalsIgnoreCase("all")) {
            scenarioSpecs.addAll(Scenario.all());
        } else if (!scenarioList.isEmpty()) {
            for (String id : scenarioList.split(",")) {
                String name = id.trim();
                if (!name.isEmpty()) scenarioSpecs.add(name.startsWith("raider_trade") || name.equals("raider_contact")
                        ? Scenario.diagnostic(name) : Scenario.byId(name));
            }
        }

        List<Pairing> pairings = new ArrayList<>();
        if (!scenarioSpecs.isEmpty()) {
            // Scenario runs test the named candidates against the scenario's
            // opponent only. Benchmark-vs-benchmark bouts would not answer a
            // question about the candidate.
            int selfPlay = 0;
            String variants = System.getProperty("alexai.tournament.raiders", "");
            List<Contender> overrides = variants.isBlank() ? List.of()
                    : java.util.Arrays.stream(variants.split(",")).map(id -> contender(id.trim(), true)).distinct().toList();
            for (Scenario scenario : scenarioSpecs) {
                List<Contender> opponents = !overrides.isEmpty() && scenario.id().startsWith("raider_")
                        ? overrides : List.of(scenarioContender(scenario));
                for (Contender ranger : rangers) {
                    if ((scenario.id().startsWith("raider_trade") || scenario.id().equals("raider_contact"))
                            && (!rangerMelee || ranger.bowOnly())) {
                        throw new IllegalArgumentException("Melee diagnostics require ranger melee enabled");
                    }
                    // Self-play cannot attribute a win to the candidate.
                    for (Contender opponent : opponents) {
                        if (ranger.id().equals(opponent.id())) {
                            selfPlay++;
                            continue;
                        }
                        pairings.add(new Pairing(ranger, opponent, scenario));
                    }
                }
            }
            if (selfPlay > 0) {
                System.out.println("[alexai-tournament] skipped " + selfPlay + " self-play scenario pairings");
            }
            if (pairings.isEmpty()) throw new IllegalArgumentException("Every scenario pairing was self-play");
        } else {
            boolean cross = "melee".equalsIgnoreCase(mode) || "both".equalsIgnoreCase(mode);
            boolean rangerPairs = "ranger".equalsIgnoreCase(mode) || "both".equalsIgnoreCase(mode);
            if (!cross && !rangerPairs) rangerPairs = true;
            if (cross) {
                // Main focus: every ranger variant against every melee variant.
                for (Contender ranger : rangers) {
                    for (Contender melee : melees) pairings.add(new Pairing(ranger, melee, null));
                }
                // Approaches are also comparable directly, without a ranger's
                // ranged pressure deciding the whole bout.
                for (int i = 0; i < melees.size(); i++) {
                    for (int j = i + 1; j < melees.size(); j++) {
                        pairings.add(new Pairing(melees.get(i), melees.get(j), null));
                    }
                }
            }
            if (rangerPairs) {
                // Distinct variants only: i < j, so never the same profile against itself.
                for (int i = 0; i < rangers.size(); i++) {
                    for (int j = i + 1; j < rangers.size(); j++) {
                        pairings.add(new Pairing(rangers.get(i), rangers.get(j), null));
                    }
                }
            }
        }

        int maxName = 0;
        for (Pairing pairing : pairings) {
            maxName = Math.max(maxName, Math.max(pairing.left().id().length(), pairing.right().id().length()));
        }
        boardWidthChars = Math.max(24, maxName + 12);
        int bouts = 0;
        int totalBouts = 0;
        int pairingIndex = 0;
        // Contiguous blocks of rematches keep every shard on all arenas; the
        // arena rotates each rematch, so a block of at least 16 covers the set.
        int rematches = (roundsPerPairing + 1) / 2;
        int rematchesPerShard = Math.max(1, (rematches + shards - 1) / shards);
        for (Pairing pairing : pairings) {
            List<Arena> pool = pairing.scenario() == null ? arenas
                    : arenas.stream().filter(pairing.scenario()::accepts).toList();
            // Scenario layout filters name standard layouts; on a different
            // mapset (e.g. tactical) fall back to the whole active pool.
            if (pool.isEmpty() && pairing.scenario() != null && !pairing.scenario().requiresHeights()) pool = arenas;
            if (pool.isEmpty()) throw new IllegalArgumentException("No arenas for scenario " + pairing.scenario().id());
            for (int r = 0; r < roundsPerPairing; r++) {
                // Two consecutive rematches share an arena with opposite corners, so every
                // arena visit is side-balanced. Scenario candidates share the same rotation.
                int offset = pairing.scenario() == null ? pairingIndex : scenarioSpecs.indexOf(pairing.scenario());
                Arena arena = pool.get(((r / 2) + offset) % pool.size());
                boolean swapped = (r & 1) == 1;
                Contender left = swapped ? pairing.right() : pairing.left();
                Contender right = swapped ? pairing.left() : pairing.right();
                // Shard whole rematches, so each server sees both spawn sides on
                // the same arena. Round ids stay global for merging afterwards.
                int block = Math.min(shards - 1, (r / 2) / rematchesPerShard);
                if (block == shard) {
                    queues.get(arena.name()).add(new RoundSpec(totalBouts + 1, arena, left, right, 2000 + totalBouts,
                            pairing.scenario(), pairing.scenario() == null ? null : pairing.left()));
                    bouts++;
                }
                totalBouts++;
            }
            pairingIndex++;
        }
        startAt = level.getGameTime() + Integer.getInteger("alexai.tournament.delay", 100);
        wallStart = System.nanoTime();
        plannedBouts = bouts;
        String speed = accelerate();
        updateBoard(level.getGameTime());
        System.out.println("[alexai-tournament] mode=" + mode + " mapset=" + mapset + " arenas=" + arenas.size()
                + " rangers=" + rangers.stream().map(Contender::id).toList()
                + " melee=" + melees.stream().map(Contender::id).toList()
                + " scenarios=" + scenarioSpecs.stream().map(Scenario::id).toList()
                + " roundsPerPairing=" + roundsPerPairing + " bouts=" + bouts + "/" + totalBouts
                + (shards > 1 ? " shard=" + shard + "/" + shards : "")
                + " concurrent=" + concurrency
                + " maxTicks=" + maxTicks + " stale=" + stale + " speed=" + speed
                + " traces=" + traces + " out=" + dir);
    }

    // NBT loading can fall back to a default; a mislabeled A/B control cannot.
    private Contender contender(String id, boolean melee) {
        boolean bowOnly = !melee && id.endsWith(":bow");
        String profile = bowOnly ? id.substring(0, id.length() - 4) : id;
        String actual = melee ? MeleeProfile.byId(profile).id() : RangerProfile.byId(profile).id();
        if (!actual.equalsIgnoreCase(profile)) throw new IllegalArgumentException("Unknown tournament profile: " + id);
        return new Contender(actual, melee, bowOnly && rangerMelee);
    }

    /** Scenario opponents use the same {@code melee:profile} spelling as the play server. */
    private Contender scenarioContender(Scenario scenario) {
        String spec = scenario.opponent();
        boolean melee = spec.startsWith("melee:");
        return contender(melee ? spec.substring(6) : spec, melee);
    }

    /**
     * Headless bouts do not need real-time pacing. Vanilla's tick sprint drains
     * a tick budget with no wall-clock wait, so the same simulation runs several
     * times faster. An explicit tickrate is available for gentler runs.
     */
    private String accelerate() {
        if (Boolean.parseBoolean(System.getProperty("alexai.tournament.sprint", "true"))) {
            int ticks = Integer.getInteger("alexai.tournament.sprintTicks", 20_000_000);
            server.tickRateManager().requestGameToSprint(ticks);
            return "sprint(" + ticks + ")";
        }
        float rate = Float.parseFloat(System.getProperty("alexai.tournament.tickrate", "0"));
        if (rate > 0) {
            server.tickRateManager().setTickRate(rate);
            return String.format(Locale.ROOT, "%.1f tps", rate);
        }
        return "20 tps";
    }

    /**
     * A killed run can leave persistent bout mobs in the saved world. They would
     * look like extra fights in the arena, so remove anything from an old bout.
     */
    private int purgeStaleDuelists() {
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Arena arena : arenas) {
            minX = Math.min(minX, arena.min().getX());
            minZ = Math.min(minZ, arena.min().getZ());
            maxX = Math.max(maxX, arena.min().getX() + arena.size());
            maxZ = Math.max(maxZ, arena.min().getZ() + arena.size());
        }
        AABB box = new AABB(minX - 32, 0, minZ - 32, maxX + 32, 320, maxZ + 32);
        int purged = 0;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, box)) {
            if (mob instanceof Duelist duelist && duelist.bout() != 0) {
                mob.discard();
                purged++;
            }
        }
        for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, box)) arrow.discard();
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box)) item.discard();
        return purged;
    }

    void tick() {
        long now = level.getGameTime();
        if (haltAt > 0) {
            if (now >= haltAt) {
                haltAt = 0;
                server.halt(false);
            }
            return;
        }
        if (done || now < startAt) return;
        if (now >= nextBoard) {
            nextBoard = now + 20;
            updateBoard(now);
        }

        var iterator = active.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (entry.getValue().tick(now)) {
                entry.getValue().close();
                iterator.remove();
                readyAt.put(entry.getKey(), now + 20);
            }
        }
        // Start at the rotating cursor so one-at-a-time runs move between
        // arenas instead of draining the first arena's queue before moving on.
        int start = nextArena;
        for (int scanned = 0; scanned < arenas.size() && active.size() < concurrency; scanned++) {
            int index = (start + scanned) % arenas.size();
            Arena arena = arenas.get(index);
            if (active.containsKey(arena.name()) || now < readyAt.getOrDefault(arena.name(), 0L)) continue;
            Deque<RoundSpec> queue = queues.get(arena.name());
            if (queue.isEmpty()) continue;
            RoundSpec spec = queue.poll();
            try {
                active.put(arena.name(), new Bout(spec, now));
                nextArena = (index + 1) % arenas.size();
            } catch (RuntimeException e) {
                System.out.println("[alexai-tournament] bout " + spec.round() + " could not start: " + e);
                queue.clear();
            }
        }
        if (active.isEmpty() && queues.values().stream().allMatch(Deque::isEmpty)) finishAll(now);
    }

    /** A safe viewing point above the middle of the six-arena grid. */
    Vec3 spectatorPos() {
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Arena arena : arenas) {
            minX = Math.min(minX, arena.min().getX());
            minZ = Math.min(minZ, arena.min().getZ());
            maxX = Math.max(maxX, arena.min().getX() + arena.size());
            maxZ = Math.max(maxZ, arena.min().getZ() + arena.size());
        }
        return new Vec3((minX + maxX) / 2.0, arenas.get(0).min().getY() + 38, (minZ + maxZ) / 2.0);
    }

    /** Spectating focus: the sole active arena, or the overview if zero or several are live. */
    WatchTarget watchTarget() {
        if (active.size() == 1) {
            Arena arena = active.values().iterator().next().arena;
            BlockPos center = arena.center();
            Vec3 at = new Vec3(center.getX() + 0.5, arena.min().getY() + 28, center.getZ() + 0.5);
            return new WatchTarget("arena:" + arena.name(), "arena " + arena.name(), at, 72.0F);
        }
        return new WatchTarget("overview", "tournament overview", spectatorPos(), 55.0F);
    }

    record WatchTarget(String key, String label, Vec3 pos, float pitch) {}

    private final class Bout {
        private final RoundSpec spec;
        private final Arena arena;
        private final Mob a;
        private final Mob b;
        private final long start;
        private final boolean blockedStart;
        private AngleFixture fixture;
        private Mob deckGuard;
        private PlatformRush rush;
        private boolean stationaryTrade;
        private boolean contactWarmup;
        private final float startA;
        private final float startB;
        private final Vec3 spawnA;
        private final Vec3 spawnB;
        private int firstContact = -1;
        private double firstContactDistance = -1;
        private final BufferedWriter out;
        private Vec3 lastA;
        private Vec3 lastB;
        private int samples;
        private int visibleA;
        private int visibleB;
        private int idleA;
        private int idleB;
        private int blindA;
        private int blindB;
        private int blindIdleA;
        private int blindIdleB;
        private double distanceSum;
        private final MatchMetrics.Approach approachA = new MatchMetrics.Approach();
        private final MatchMetrics.Approach approachB = new MatchMetrics.Approach();
        private final MatchMetrics.Position positioningA = new MatchMetrics.Position();
        private final MatchMetrics.Position positioningB = new MatchMetrics.Position();
        private final Map<UUID, ArrowTrace> arrows = new LinkedHashMap<>();
        private final Map<UUID, PendingImpact> pendingImpacts = new HashMap<>();
        private final Map<UUID, PendingDamage> pendingDamage = new HashMap<>();
        private int seenSeqA;
        private int seenSeqB;
        private boolean closed;

        private Bout(RoundSpec spec, long now) {
            this.spec = spec;
            this.arena = spec.arena();
            // The queue already swaps contenders. Keep the physical sides fixed.
            this.a = spawn(arena, arena.spawnA(), spec.left(), spec.boutId());
            this.b = spawn(arena, arena.spawnB(), spec.right(), spec.boutId());
            int evicted = evictOthers(spec.arena(), a, b);
            if (evicted > 0) {
                System.out.println("[alexai-tournament] evicted " + evicted + " foreign duelists from " + spec.arena().name());
            }
            if (spec.scenario() != null) applyScenario(spec.scenario(), spec.candidate());
            startA = a.getHealth();
            startB = b.getHealth();
            face(a, b);
            face(b, a);
            blockedStart = !PositionQuery.clearSight(level, (PathfinderMob) a, a.getEyePosition(), b.getEyePosition());
            if (a instanceof Ranger ranger) ranger.arrowsFired = 0;
            if (b instanceof Ranger ranger) ranger.arrowsFired = 0;
            this.start = now;
            spawnA = a.position();
            spawnB = b.position();
            lastA = spawnA;
            lastB = spawnB;
            if (!traces) {
                out = null;
                return;
            }
            try {
                out = Files.newBufferedWriter(dir.resolve(String.format(Locale.ROOT, "round-%02d.jsonl", spec.round())),
                        StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /**
         * Apply the scenario's starting health and food. The candidate is the
         * pairing's first contender regardless of which physical side it drew.
         */
        private void applyScenario(Scenario scenario, Contender candidate) {
            boolean leftCandidate = candidate != null && candidate.equals(spec.left());
            Mob guard = leftCandidate ? a : b;
            Mob other = leftCandidate ? b : a;
            SpawnPlatform guardPlatform = leftCandidate ? arena.platformA() : arena.platformB();
            SpawnPlatform otherPlatform = leftCandidate ? arena.platformB() : arena.platformA();
            boolean meleeOpponent = scenario.opponent().startsWith("melee:");
            if (scenario.requiresHeights()) {
                Vec3[] starts = arena.heights().starts(arena, scenario, leftCandidate);
                guard.snapTo(starts[0]);
                other.snapTo(starts[1]);
            }
            if (meleeOpponent || scenario.opponent().equals("bench_locked")
                    || scenario.id().equals("player_proxy") || scenario.opponent().equals("bench_skirmisher")) {
                other.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
                other.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                other.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                other.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
                other.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
            }
            BlockPos opening = scenario.requiresHeights() ? guard.blockPosition() : null;
            if (other instanceof Melee melee && meleeOpponent) {
                if (scenario.id().equals("spiral_rush")) {
                    opening = guardPlatform.centerBlock();
                    guard.snapTo(guardPlatform.local(1, -2, 0));
                    melee.snapTo(guardPlatform.local(-2, 2, -3));
                    // The defender is already holding the deck. Don't let
                    // pre-contact surveying take it down the opposite stairs.
                    deckGuard = guard;
                    guard.setNoAi(true);
                }
                boolean covered = scenario.id().equals("covered_rush");
                if (covered || scenario.id().equals("zigzag_rush")) {
                    guard.snapTo(guardPlatform.spawn());
                    melee.snapTo(otherPlatform.spawn());
                    deckGuard = guard;
                    guard.setNoAi(true);
                    int seed = ((spec.round() - 1) % roundsPerPairing) / 2;
                    rush = new PlatformRush(level, melee, guard, otherPlatform, guardPlatform, seed, covered);
                    melee.setRushRoute(rush);
                }
                if (scenario.id().equals("raider_undercroft")) {
                    // Start below the deck, out of the defender's sight, and
                    // make the planned route use the internal spiral stairs.
                    guard.snapTo(guardPlatform.spawn());
                    BlockPos under = guardPlatform.cell(2, 2, guardPlatform.floorY());
                    Vec3 standing = groundPoint(melee, Vec3.atBottomCenterOf(under));
                    if (standing != null) melee.snapTo(standing.x, standing.y, standing.z);
                    opening = guardPlatform.centerBlock();
                } else if (scenario.id().equals("raider_cutoff")) {
                    // The raider holds the outer stair landing, cutting off the
                    // defender's usual way down before climbing after it.
                    guard.snapTo(guardPlatform.spawn());
                    Vec3 landing = guardPlatform.local(
                            guardPlatform.halfWidth() + guardPlatform.rise() + 2.5, 0.5,
                            -guardPlatform.rise());
                    Vec3 standing = groundPoint(melee, landing);
                    if (standing != null) melee.snapTo(standing.x, standing.y, standing.z);
                    opening = guardPlatform.centerBlock();
                } else if (scenario.id().equals("raider_flank") || scenario.id().equals("raider_shadow")
                        || scenario.id().equals("raider_open")) {
                    opening = guardPlatform.centerBlock();
                }
                melee.armoredRush(scenario.id().equals("weapon_switch"), opening);
                if (scenario.id().startsWith("raider_trade") || scenario.id().equals("raider_contact")) {
                    stationaryTrade = scenario.id().startsWith("raider_trade");
                    startContact((Ranger) guard, melee, leftCandidate);
                }
                if (opening != null && melee.profile().plans()) melee.setApproachHint(opening);
                if (melee.profile().plans() && !melee.profile().tactical() && (scenario.id().equals("raider_flank")
                        || scenario.id().equals("raider_shadow"))) {
                    Vec3 foot = otherPlatform.local(otherPlatform.halfWidth() + otherPlatform.rise() + 2.5,
                            0.5, -otherPlatform.rise());
                    Vec3 standing = groundPoint(melee, foot);
                    if (standing != null) melee.setDepartureHint(BlockPos.containing(standing));
                }
            }
            if (scenario.opponent().equals("bench_locked")) {
                fixture = new AngleFixture(level, arena, guard, other, leftCandidate, scenario.id().equals("layered_aperture"));
            }
            float healthA = leftCandidate ? scenario.rangerHealth() : scenario.opponentHealth();
            float healthB = leftCandidate ? scenario.opponentHealth() : scenario.rangerHealth();
            int foodA = leftCandidate ? scenario.rangerFood() : scenario.opponentFood();
            int foodB = leftCandidate ? scenario.opponentFood() : scenario.rangerFood();
            startHealth(a, healthA, foodA);
            startHealth(b, healthB, foodB);
            if (scenario.shrink() > 0) {
                Vec3 pa = closer(a, a.position(), scenario.shrink());
                Vec3 pb = closer(b, b.position(), scenario.shrink());
                if (other instanceof Melee || scenario.id().equals("recovering_retreat")
                        || scenario.opponent().equals("bench_skirmisher")) {
                    // A rush or retreat needs a visible ground start, not a rooftop
                    // or enclosed room. Prefer an open ground pair around the centre.
                    Vec3[] pair = openPair(a, b, scenario.shrink());
                    if (pair != null) {
                        pa = pair[0];
                        pb = pair[1];
                    } else {
                        for (int i = 0; i < 21; i++) {
                            int dz = (i % 2 == 0 ? 1 : -1) * ((i + 1) / 2);
                            Vec3 from = ground(a, pa, dz);
                            Vec3 to = ground(b, pb, dz);
                            if (from != null && to != null && PositionQuery.clearSight(level, (PathfinderMob) a,
                                    from.add(0, a.getEyeHeight(), 0), to.add(0, b.getEyeHeight(), 0))) {
                                pa = from;
                                pb = to;
                                break;
                            }
                        }
                    }
                }
                a.snapTo(pa.x, pa.y, pa.z);
                b.snapTo(pb.x, pb.y, pb.z);
                a.setDeltaMovement(Vec3.ZERO);
                b.setDeltaMovement(Vec3.ZERO);
                if (other instanceof Melee melee && melee.profile().plans()) {
                    melee.setApproachHint(guard.blockPosition());
                }
            }
        }

        private void startContact(Ranger ranger, Melee melee, boolean leftCandidate) {
            if (!ranger.inventory().equip(Items.IRON_SWORD)) {
                throw new IllegalArgumentException("Melee diagnostics require ranger melee enabled");
            }
            int bow = ranger.inventory().find(Items.BOW);
            if (bow >= 0) ranger.inventory().set(bow, ItemStack.EMPTY);
            ranger.setNoAi(true);
            melee.setNoAi(true);
            contactWarmup = !stationaryTrade;
            int sign = leftCandidate ? 1 : -1;
            for (int dz = -6; dz <= 6; dz++) {
                for (int dx = -4; dx <= 4; dx++) {
                    Vec3 standing = groundPoint(ranger, Vec3.atBottomCenterOf(arena.center().offset(dx, 0, dz)));
                    if (standing == null) continue;
                    BlockPos middle = BlockPos.containing(standing);
                    if (!PositionQuery.canStand(level, ranger, middle.offset(-sign, 0, 0))
                            || !PositionQuery.canStand(level, melee, middle.offset(sign, 0, 0))) continue;
                    ranger.snapTo(standing.add(-sign, 0, 0));
                    melee.snapTo(standing.add(sign, 0, 0));
                    return;
                }
            }
            throw new IllegalStateException("No flat contact start in " + arena.name());
        }

        /** Use actual vanilla damage, equipment and healing. Suppress movement,
         * including knockback. Physical left gets a one-tick lead, then sides swap. */
        private void trade(Mob attacker, Mob defender, long elapsed) {
            int cooldown = attacker instanceof Melee ? Melee.ARMORED_COOLDOWN : Ranger.MELEE_COOLDOWN;
            if (elapsed < 0 || elapsed % cooldown != 0 || !attacker.isAlive() || !defender.isAlive()) return;
            if (!attacker.isWithinMeleeAttackRange(defender)) throw new IllegalStateException("Lost trade contact");
            if (attacker.doHurtTarget(level, defender) && attacker instanceof Ranger ranger) ranger.meleeHits++;
            defender.setDeltaMovement(Vec3.ZERO);
        }

        private Vec3 ground(Mob mob, Vec3 point, int dz) {
            BlockPos base = BlockPos.containing(point.x, arena.min().getY(), point.z + dz);
            for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3}) {
                BlockPos pos = base.above(dy);
                if (PositionQuery.canStand(level, (PathfinderMob) mob, pos)) return Vec3.atBottomCenterOf(pos);
            }
            return null;
        }

        private Vec3 groundPoint(Mob mob, Vec3 point) {
            BlockPos base = BlockPos.containing(point.x, arena.min().getY(), point.z);
            for (int dy : new int[]{0, 1, -1, 2, -2}) {
                BlockPos pos = base.above(dy);
                if (!arena.contains(Vec3.atBottomCenterOf(pos))) continue;
                if (PositionQuery.canStand(level, (PathfinderMob) mob, pos)) return Vec3.atBottomCenterOf(pos);
            }
            return null;
        }

        /** Find two open, mutually visible ground spots near the arena centre. */
        private Vec3[] openPair(Mob left, Mob right, double shrink) {
            Vec3 center = Vec3.atBottomCenterOf(arena.center());
            Vec3 axis = new Vec3(right.getX() - left.getX(), 0, right.getZ() - left.getZ());
            if (axis.lengthSqr() < 0.01) axis = new Vec3(1, 0, 0);
            double separation = Math.clamp(left.position().distanceTo(right.position()) * (1 - shrink), 10, 22);
            axis = axis.normalize();
            Vec3 perp = new Vec3(-axis.z, 0, axis.x);
            for (int lateral = 0; lateral <= 20; lateral++) {
                for (int sign : lateral == 0 ? new int[]{1} : new int[]{1, -1}) {
                    for (int along : new int[]{0, 2, -2, 4, -4, 6, -6, 8, -8}) {
                        Vec3 aPoint = center.add(axis.scale(separation / 2 + along))
                                .add(perp.scale(sign * lateral));
                        Vec3 bPoint = center.subtract(axis.scale(separation / 2 + along))
                                .subtract(perp.scale(sign * lateral));
                        Vec3 from = groundPoint(left, aPoint);
                        Vec3 to = groundPoint(right, bPoint);
                        if (from == null || to == null || from.distanceToSqr(to) < 36) continue;
                        if (PositionQuery.clearSight(level, (PathfinderMob) left,
                                from.add(0, left.getEyeHeight(), 0), to.add(0, right.getEyeHeight(), 0))
                                && PositionQuery.clearSight(level, (PathfinderMob) right,
                                to.add(0, right.getEyeHeight(), 0), from.add(0, left.getEyeHeight(), 0))) {
                            return new Vec3[]{from, to};
                        }
                    }
                }
            }
            return null;
        }

        private void startHealth(Mob mob, float fraction, int food) {
            mob.setHealth(Math.max(1, mob.getMaxHealth() * Math.clamp(fraction, 0.05F, 1.0F)));
            if (mob instanceof Ranger ranger) ranger.getFoodData().setFoodLevel(food);
        }

        /** Find standable ground closer to the centre, keeping the original spot if none exists. */
        private Vec3 closer(Mob mob, Vec3 spawn, double amount) {
            Vec3 center = Vec3.atBottomCenterOf(arena.center());
            for (double fraction = amount; fraction > 0.02; fraction -= 0.04) {
                Vec3 mid = spawn.lerp(center, fraction);
                BlockPos base = BlockPos.containing(mid);
                for (int dy = 8; dy >= -10; dy--) {
                    BlockPos pos = base.above(dy);
                    if (!arena.contains(Vec3.atBottomCenterOf(pos))) continue;
                    if (PositionQuery.canStand(level, (PathfinderMob) mob, pos)) return Vec3.atBottomCenterOf(pos);
                }
            }
            return spawn;
        }

        private void syncShots(long now) {
            if (a instanceof Ranger ranger && ranger.shotSequence > seenSeqA) {
                seenSeqA = ranger.shotSequence;
                if (ranger.lastShot != null) addArrow(ranger.lastShot, "left", now);
            }
            if (b instanceof Ranger ranger && ranger.shotSequence > seenSeqB) {
                seenSeqB = ranger.shotSequence;
                if (ranger.lastShot != null) addArrow(ranger.lastShot, "right", now);
            }
        }

        private void addArrow(Ranger.ShotTelemetry info, String side, long now) {
            ArrowTrace trace = new ArrowTrace(info, side, (int) (now - start));
            LivingEntity defender = side.equals("left") ? b : a;
            trace.targetLaunch = defender.position();
            arrows.put(info.arrow(), trace);
            PendingImpact impact = pendingImpacts.remove(info.arrow());
            if (impact != null) applyImpact(trace, impact.ray(), impact.now());
            PendingDamage damage = pendingDamage.remove(info.arrow());
            if (damage != null) applyDamage(trace, damage.target(), damage.amount(), damage.now());
        }

        private void sampleArrows(long now) {
            int tick = (int) (now - start);
            for (ArrowTrace trace : arrows.values()) {
                if (!trace.outcome.equals("active")) continue;
                if (level.getEntity(trace.uuid) instanceof AbstractArrow arrow) {
                    updateClosest(trace, arrow.position(), tick);
                    trace.lastPos = arrow.position();
                    trace.lastTick = tick;
                } else {
                    trace.outcome = "expired";
                    trace.outcomeTick = tick;
                    trace.lastTick = tick;
                }
            }
        }

        private void updateClosest(ArrowTrace trace, Vec3 pos, int tick) {
            LivingEntity defender = trace.side.equals("left") ? b : a;
            Vec3 center = defender.getBoundingBox().getCenter();
            double distance = pos.distanceTo(center);
            if (distance < trace.closest || trace.closestTick < 0) {
                trace.closest = distance;
                trace.closestBox = Math.sqrt(defender.getBoundingBox().distanceToSqr(pos));
                trace.closestTick = tick;
                trace.closestPos = pos;
                trace.targetClosest = defender.position();
            }
        }

        private void applyImpact(ArrowTrace trace, HitResult ray, long now) {
            if (!trace.outcome.equals("active") || trace.impactTick >= 0) return;
            trace.impactTick = (int) (now - start);
            trace.outcomeTick = trace.impactTick;
            trace.outcomePos = ray.getLocation();
            trace.lastPos = ray.getLocation();
            trace.lastTick = trace.impactTick;
            updateClosest(trace, ray.getLocation(), trace.impactTick);
            if (ray instanceof EntityHitResult entityHit) {
                trace.outcome = "entity";
                trace.entity = entityHit.getEntity().getUUID().toString();
                trace.entityType = entityHit.getEntity().getType().getDescriptionId();
            } else if (ray instanceof BlockHitResult blockHit) {
                trace.outcome = "block";
                trace.block = blockHit.getBlockPos().toShortString();
            } else {
                trace.outcome = "miss";
            }
        }

        private void applyDamage(ArrowTrace trace, LivingEntity target, float amount, long now) {
            trace.damage += amount;
            trace.lastTick = (int) (now - start);
            if (trace.entity == null || trace.entity.isEmpty()) trace.entity = target.getUUID().toString();
            if (trace.entityType == null || trace.entityType.isEmpty()) trace.entityType = target.getType().getDescriptionId();
            if (trace.outcome.equals("active")) {
                trace.outcome = "entity";
                trace.outcomeTick = (int) (now - start);
                trace.outcomePos = trace.lastPos;
            }
        }

        boolean projectileImpact(Projectile projectile, HitResult ray, long now) {
            if (!traces || !(projectile instanceof AbstractArrow arrow)) return false;
            UUID id = arrow.getUUID();
            ArrowTrace trace = arrows.get(id);
            if (trace == null) {
                if (projectile.getOwner() != a && projectile.getOwner() != b) return false;
                pendingImpacts.put(id, new PendingImpact(ray, now));
                return true;
            }
            applyImpact(trace, ray, now);
            return true;
        }

        boolean arrowDamage(UUID id, LivingEntity target, float amount, long now) {
            if (!traces) return false;
            ArrowTrace trace = arrows.get(id);
            if (trace == null) {
                if (!pendingImpacts.containsKey(id)) return false;
                pendingDamage.put(id, new PendingDamage(target, amount, now));
                return true;
            }
            applyDamage(trace, target, amount, now);
            return true;
        }

        void finishArrow(ArrowTrace trace, long now) {
            if (trace.outcome.equals("active")) {
                trace.outcome = "bout_end";
                trace.outcomeTick = (int) (now - start);
                trace.outcomePos = trace.lastPos;
            }
        }

        private boolean tick(long now) {
            if (traces) {
                syncShots(now);
                sampleArrows(now);
            }
            if (contactWarmup && now - start >= 3) {
                a.setNoAi(false);
                b.setNoAi(false);
                contactWarmup = false;
            }
            if (stationaryTrade) {
                // Allow the equipment changes to update attribute modifiers first.
                trade(a, b, now - start - 4);
                trade(b, a, now - start - 5);
            }
            if (rush != null) rush.sample();
            if (deckGuard != null && (now - start >= 40 || rush == null && deckGuard.hasLineOfSight(deckGuard == a ? b : a))) {
                deckGuard.setNoAi(false);
                deckGuard = null;
            }
            approachA.sample(level, a, b, (int) (now - start), startA);
            approachB.sample(level, b, a, (int) (now - start), startB);
            if (firstContact < 0 && (a.getTarget() == b || b.getTarget() == a)) {
                firstContact = (int) (now - start);
                firstContactDistance = a.distanceTo(b);
            }
            if (a.isRemoved() || b.isRemoved() || !a.isAlive() || !b.isAlive()
                    || !arena.contains(a.position()) || !arena.contains(b.position()) || now - start >= maxTicks) {
                finish(now);
                return true;
            }
            sample(now);
            return false;
        }

        private void sample(long now) {
            positioningA.tick(a);
            positioningB.tick(b);
            if ((now & 1) != 0) return;
            Vec3 positionA = a.position();
            Vec3 positionB = b.position();
            boolean seesA = PositionQuery.clearSight(level, (PathfinderMob) b, b.getEyePosition(), a.getBoundingBox().getCenter());
            boolean seesB = PositionQuery.clearSight(level, (PathfinderMob) a, a.getEyePosition(), b.getBoundingBox().getCenter());
            boolean movedA = positionA.distanceToSqr(lastA) > 4.0E-4;
            boolean movedB = positionB.distanceToSqr(lastB) > 4.0E-4;
            samples++;
            if (seesA) {
                visibleA++;
                if (!movedA) idleA++;
            }
            if (seesB) {
                visibleB++;
                if (!movedB) idleB++;
            } else {
                // A cannot see B (seesB is A's own view), so this is blind-search time for A.
                blindA++;
                if (!movedA) blindIdleA++;
            }
            if (!seesA) {
                blindB++;
                if (!movedB) blindIdleB++;
            }
            distanceSum += a.distanceTo(b);
            double exposureA = positioningA.sample(level, a, b, arena);
            double exposureB = positioningB.sample(level, b, a, arena);
            lastA = positionA;
            lastB = positionB;
            if (out == null) return;
            try {
                out.write(String.format(Locale.ROOT,
                        "{\"t\":%d,\"a\":[%.2f,%.2f,%.2f,%.1f,%b,%d],\"b\":[%.2f,%.2f,%.2f,%.1f,%b,%d],"
                                + "\"exposureA\":%.4f,\"exposureB\":%.4f,\"maneuverA\":\"%s\",\"maneuverB\":\"%s\","
                                + "\"chargeA\":%d,\"chargeB\":%d,\"decisionA\":%s,\"decisionB\":%s}\n",
                        now - start, positionA.x, positionA.y, positionA.z, a.getHealth(), a.getUseItem().is(Items.BOW), shots(a),
                        positionB.x, positionB.y, positionB.z, b.getHealth(), b.getUseItem().is(Items.BOW), shots(b),
                        exposureA, exposureB, MatchMetrics.maneuver(a), MatchMetrics.maneuver(b),
                        MatchMetrics.charge(a), MatchMetrics.charge(b), MatchMetrics.decision(a), MatchMetrics.decision(b)));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void finish(long now) {
            int ticks = (int) (now - start);
            boolean aDead = a.isRemoved() || !a.isAlive();
            boolean bDead = b.isRemoved() || !b.isAlive();
            boolean aOut = !arena.contains(a.position());
            boolean bOut = !arena.contains(b.position());
            String winner;
            if (aDead && !bDead) winner = spec.right().id();
            else if (bDead && !aDead) winner = spec.left().id();
            else if (aOut && !bOut) winner = spec.right().id();
            else if (bOut && !aOut) winner = spec.left().id();
            else winner = "draw";
            String reason = aDead || bDead ? "death" : (aOut || bOut) ? "left" : "timeout";

            Result result = new Result(spec.round(), arena.name(),
                    arena.platformLeft(), arena.platformRight(), spawnA, spawnB,
                    spec.left().id(), spec.right().id(), winner, ticks,
                    startA + healed(a) - a.getHealth(), startB + healed(b) - b.getHealth(),
                    shots(a), shots(b), samples == 0 ? 0.0 : distanceSum / samples,
                    visibleA, visibleB, idleA, idleB, samples, reason,
                    blindA, blindB, blindIdleA, blindIdleB,
                    a instanceof Ranger ra ? ra.planNanos : a instanceof Melee ma ? ma.planNanos : 0,
                    b instanceof Ranger rb ? rb.planNanos : b instanceof Melee mb ? mb.planNanos : 0,
                    a instanceof Ranger ra ? ra.meleeHits : 0, b instanceof Ranger rb ? rb.meleeHits : 0,
                    a instanceof Ranger ra ? ra.peekShots : 0, b instanceof Ranger rb ? rb.peekShots : 0,
                    a instanceof Ranger ra ? ra.coverChanges : 0, b instanceof Ranger rb ? rb.coverChanges : 0,
                    a instanceof Ranger ra ? ra.sideSwaps : 0, b instanceof Ranger rb ? rb.sideSwaps : 0,
                    a instanceof Ranger ra ? ra.rotateTries : 0, b instanceof Ranger rb ? rb.rotateTries : 0,
                    a instanceof Melee ma ? ma.edgesPassed : 0, b instanceof Melee mb ? mb.edgesPassed : 0,
                    healed(a), healed(b), food(a), food(b),
                    a instanceof Ranger ra ? ra.breadEaten : 0, b instanceof Ranger rb ? rb.breadEaten : 0,
                    a instanceof Ranger ra ? ra.tuckedMeals : 0, b instanceof Ranger rb ? rb.tuckedMeals : 0,
                    a instanceof Ranger ra ? ra.restTicks : 0, b instanceof Ranger rb ? rb.restTicks : 0,
                    a instanceof Ranger ra ? ra.directSteps : 0, b instanceof Ranger rb ? rb.directSteps : 0,
                    a instanceof Ranger ra ? ra.jumpSteps : 0, b instanceof Ranger rb ? rb.jumpSteps : 0,
                    a instanceof Ranger ra ? ra.stairBypasses : 0, b instanceof Ranger rb ? rb.stairBypasses : 0,
                    blockedStart, firstContact,
                    spec.scenario() == null ? "" : spec.scenario().id(),
                    spec.candidate() == null ? "" : spec.candidate().id(),
                    a instanceof Ranger ra ? ra.repeatPeeks() : 0, b instanceof Ranger rb ? rb.repeatPeeks() : 0,
                    a instanceof Ranger ra ? ra.maxPeekStreak() : 0, b instanceof Ranger rb ? rb.maxPeekStreak() : 0,
                    a instanceof Ranger ra ? ra.uniqueSpots() : 0, b instanceof Ranger rb ? rb.uniqueSpots() : 0,
                    a instanceof Ranger ra ? ra.punishedPeeks() : 0, b instanceof Ranger rb ? rb.punishedPeeks() : 0,
                    a instanceof Ranger ra ? ra.relocations() : 0, b instanceof Ranger rb ? rb.relocations() : 0,
                    a instanceof Ranger ra ? ra.relocationFailures() : 0, b instanceof Ranger rb ? rb.relocationFailures() : 0,
                    a instanceof Ranger ra ? ra.pressureTicks : 0, b instanceof Ranger rb ? rb.pressureTicks : 0,
                    a instanceof Ranger ra ? ra.finishTicks : 0, b instanceof Ranger rb ? rb.finishTicks : 0,
                    a instanceof Ranger ra ? ra.recoverTicks : 0, b instanceof Ranger rb ? rb.recoverTicks : 0,
                    a instanceof Ranger ra && ra.targetRecovered, b instanceof Ranger rb && rb.targetRecovered,
                    firstContactDistance,
                    a instanceof Melee ma ? ma.raiderPlans : 0, b instanceof Melee mb ? mb.raiderPlans : 0,
                    approachA.hidden(a), approachB.hidden(b),
                    approachA.exposed(a), approachB.exposed(b),
                    a instanceof Melee ma ? ma.raiderFlankDeg : 0, b instanceof Melee mb ? mb.raiderFlankDeg : 0,
                    a instanceof Melee ma ? ma.raiderCommits : 0, b instanceof Melee mb ? mb.raiderCommits : 0,
                    a instanceof Melee ma ? ma.meleeDodges : 0, b instanceof Melee mb ? mb.meleeDodges : 0,
                    a instanceof Melee ma ? ma.meleeJinks : 0, b instanceof Melee mb ? mb.meleeJinks : 0);
            results.add(result);
            writeShots(this, now);
            writePlan(this);
            writeBout(result, approachA.report(a), approachB.report(b), rush);
            if (a != null) a.discard();
            if (b != null) b.discard();
            if (fixture != null) fixture.restore();
            var box = arena.bounds().inflate(4);
            for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, box)) arrow.discard();
            for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box)) item.discard();
        }

        private record PendingImpact(HitResult ray, long now) {}
        private record PendingDamage(LivingEntity target, float amount, long now) {}

        final class ArrowTrace {
            final UUID uuid;
            final String side;
            final String profile;
            final int shot;
            final int launchTick;
            final Vec3 launch;
            final String aimSample;
            final Vec3 aimPoint;
            final double expectedFlight;
            final float power;
            final int charge;
            String outcome = "active";
            int impactTick = -1;
            int outcomeTick = -1;
            Vec3 outcomePos;
            String block = "";
            String entity = "";
            String entityType = "";
            float damage;
            double closest = Double.MAX_VALUE;
            double closestBox = Double.MAX_VALUE;
            int closestTick = -1;
            Vec3 closestPos;
            Vec3 targetLaunch;
            Vec3 targetClosest;
            int lastTick = -1;
            Vec3 lastPos;

            ArrowTrace(Ranger.ShotTelemetry info, String side, int launchTick) {
                this.uuid = info.arrow();
                this.side = side;
                this.profile = side.equals("left") ? spec.left().id() : spec.right().id();
                this.shot = info.sequence();
                this.launchTick = launchTick;
                this.launch = info.position();
                this.aimSample = info.sample();
                this.aimPoint = info.aimPoint();
                this.expectedFlight = info.expectedFlight();
                this.power = info.power();
                this.charge = info.charge();
                this.lastPos = info.position();
                this.lastTick = launchTick;
            }

            String toJson(int round) {
                return String.format(Locale.ROOT,
                        "{\"round\":%d,\"side\":\"%s\",\"profile\":\"%s\",\"shot\":%d,"
                                + "\"id\":\"%s:%d\",\"uuid\":\"%s\",\"t\":%d,\"launchTick\":%d,"
                                + "\"launch\":%s,\"aimSample\":\"%s\",\"aimPoint\":%s,"
                                + "\"expectedFlight\":%.2f,\"charge\":%d,\"power\":%.3f,"
                                + "\"outcome\":\"%s\",\"impactTick\":%d,\"outcomeTick\":%d,\"impact\":%s,"
                                + "\"block\":\"%s\",\"entity\":\"%s\",\"entityType\":\"%s\","
                                + "\"damage\":%.2f,\"closest\":%.2f,\"closestBox\":%.2f,"
                                + "\"closestTick\":%d,\"closestPos\":%s,\"targetLaunch\":%s,"
                                + "\"targetClosest\":%s,\"lastTick\":%d,\"lastPos\":%s}",
                        round, side, profile, shot, side, shot, uuid, launchTick, launchTick,
                        arr(launch), aimSample, arr(aimPoint), expectedFlight, charge, power,
                        outcome, impactTick, outcomeTick, arr(outcomePos), block, entity, entityType,
                        damage, closest == Double.MAX_VALUE ? -1 : closest,
                        closestBox == Double.MAX_VALUE ? -1 : closestBox, closestTick,
                        arr(closestPos), arr(targetLaunch), arr(targetClosest), lastTick, arr(lastPos));
            }

            private static String arr(Vec3 v) {
                return v == null ? "null" : String.format(Locale.ROOT, "[%.2f,%.2f,%.2f]", v.x, v.y, v.z);
            }
        }

        private void close() {
            if (closed) return;
            closed = true;
            if (out == null) return;
            try {
                out.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

    }

    /** Observer-only projectile events. Never read by the mob AI. */
    void projectileImpact(Projectile projectile, HitResult ray) {
        if (!traces || !(projectile instanceof AbstractArrow)) return;
        long now = level.getGameTime();
        for (Bout bout : active.values()) {
            if (bout.projectileImpact(projectile, ray, now)) return;
        }
    }

    void damage(LivingDamageEvent.Post event) {
        if (!traces) return;
        if (!(event.getSource().getDirectEntity() instanceof AbstractArrow arrow)) return;
        long now = level.getGameTime();
        for (Bout bout : active.values()) {
            if (bout.arrowDamage(arrow.getUUID(), event.getEntity(), event.getHealthDamage(), now)) return;
        }
    }

    private void writePlan(Bout bout) {
        if (planOut == null) return;
        try {
            writePlanSide(bout, "left", bout.a);
            writePlanSide(bout, "right", bout.b);
            planOut.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void writePlanSide(Bout bout, String side, Mob mob) throws IOException {
        if (!(mob instanceof Ranger ranger)) return;
        planOut.write(String.format(Locale.ROOT,
                "{\"round\":%d,\"side\":\"%s\",\"profile\":\"%s\",\"surveySamplesNanos\":%s,\"combatSamplesNanos\":%s}\n",
                bout.spec.round(), side, ranger.profile().id(),
                longArray(ranger.surveySearchSamples, ranger.surveySearchSampleCount),
                longArray(ranger.combatSearchSamples, ranger.combatSearchSampleCount)));
    }

    private static String longArray(long[] values, int count) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            if (i > 0) out.append(',');
            out.append(values[i]);
        }
        return out.append(']').toString();
    }

    private void writeShots(Bout bout, long now) {
        if (shotsOut == null) return;
        try {
            for (Bout.ArrowTrace shot : bout.arrows.values()) {
                bout.finishArrow(shot, now);
                shotsOut.write(shot.toJson(bout.spec.round()));
                shotsOut.write('\n');
            }
            shotsOut.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void updateBoard(long now) {
        List<TournamentBoard.Row> rows = new ArrayList<>(15);
        rows.add(TournamentBoard.Row.stat("Bouts", results.size() + "/" + plannedBouts, ChatFormatting.WHITE));
        rows.add(TournamentBoard.Row.stat("Active", active.size() + "/" + concurrency, ChatFormatting.GREEN));
        rows.add(TournamentBoard.Row.empty());
        rows.add(TournamentBoard.Row.heading("Fights"));

        int fightSlots = 5;
        int shown = active.size() > fightSlots ? fightSlots - 1 : active.size();
        var iterator = active.values().iterator();
        for (int i = 0; i < shown; i++) rows.add(fightRow(iterator.next()));
        if (active.size() > shown) {
            rows.add(TournamentBoard.Row.text(Component.literal("+" + (active.size() - shown) + " more")
                    .withStyle(ChatFormatting.GRAY)));
        }
        while (rows.size() < 4 + fightSlots) rows.add(TournamentBoard.Row.empty());

        rows.add(TournamentBoard.Row.empty());
        rows.add(TournamentBoard.Row.heading("Win rate"));
        Map<String, int[]> records = new HashMap<>();
        for (Result result : results) {
            records.computeIfAbsent(result.left(), k -> new int[2])[1]++;
            records.computeIfAbsent(result.right(), k -> new int[2])[1]++;
            if (!result.winner().equals("draw")) records.get(result.winner())[0]++;
        }
        List<Map.Entry<String, int[]>> ranking = records.entrySet().stream()
                .filter(entry -> entry.getValue()[1] > 0)
                .sorted((a, b) -> {
                    int cmp = Long.compare((long) b.getValue()[0] * a.getValue()[1],
                            (long) a.getValue()[0] * b.getValue()[1]);
                    if (cmp != 0) return cmp;
                    cmp = Integer.compare(b.getValue()[1], a.getValue()[1]);
                    return cmp != 0 ? cmp : a.getKey().compareTo(b.getKey());
                })
                .limit(4)
                .toList();
        for (int i = 0; i < ranking.size(); i++) {
            Map.Entry<String, int[]> entry = ranking.get(i);
            int wins = entry.getValue()[0];
            int games = entry.getValue()[1];
            Component left = Component.literal((i + 1) + ". ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(entry.getKey()).withStyle(ChatFormatting.WHITE));
            Component right = Component.literal(Math.round(100.0 * wins / games) + "%").withStyle(ChatFormatting.YELLOW);
            rows.add(new TournamentBoard.Row(left, right));
        }
        while (rows.size() < 15) rows.add(TournamentBoard.Row.empty());

        TournamentBoard.update(level, Component.literal("AlexAI Tournament")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), rows, boardWidthChars);
    }

    private TournamentBoard.Row fightRow(Bout bout) {
        RoundSpec spec = bout.spec;
        String arena = TournamentBoard.arenaTag(spec.arena().name());
        String leftId = spec.left().id();
        String rightId = spec.right().id();
        int budget = Math.max(2, boardWidthChars - arena.length() - 1 - 3);
        int leftBudget = budget / 2;
        int rightBudget = budget - leftBudget;
        if (leftId.length() < leftBudget) {
            rightBudget += leftBudget - leftId.length();
        } else if (rightId.length() < rightBudget) {
            leftBudget += rightBudget - rightId.length();
        }
        String left = TournamentBoard.midpoint(leftId, Math.max(1, leftBudget));
        String right = TournamentBoard.midpoint(rightId, Math.max(1, rightBudget));
        Component line = Component.literal(arena + " ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(left).withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" v ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(right).withStyle(ChatFormatting.WHITE));
        return TournamentBoard.Row.text(line);
    }

    private Mob spawn(Arena arena, Vec3 at, Contender contender, int bout) {
        BlockPos pos = BlockPos.containing(at);
        Mob mob = (contender.melee() ? AlexAI.MELEE.get() : AlexAI.RANGER.get())
                .spawn(level, pos, EntitySpawnReason.COMMAND);
        if (mob == null) throw new IllegalStateException("Could not spawn " + contender.id() + " at " + pos);
        if (mob instanceof Ranger ranger) {
            ranger.setProfile(RangerProfile.byId(contender.profile()));
            if (!rangerBread) {
                int slot = ranger.inventory().find(Items.BREAD);
                if (slot >= 0) ranger.inventory().set(slot, ItemStack.EMPTY);
            }
            if (!rangerMelee || contender.bowOnly()) {
                int slot = ranger.inventory().find(Items.IRON_SWORD);
                if (slot >= 0) ranger.inventory().set(slot, ItemStack.EMPTY);
            }
        }
        else if (mob instanceof Melee melee) melee.setProfile(MeleeProfile.byId(contender.id()));
        if (mob instanceof Duelist duelist) duelist.setBout(bout);
        mob.setCustomName(Component.literal((contender.melee() ? "Melee " : "Ranger ") + contender.id())
                .withStyle(contender.melee() ? ChatFormatting.RED : ChatFormatting.AQUA));
        mob.setCustomNameVisible(true);
        mob.setHomeTo(arena.center(), 40);
        mob.setPersistenceRequired();
        mob.setHealth(mob.getMaxHealth());
        mob.setDeltaMovement(Vec3.ZERO);
        return mob;
    }

    private static int shots(Mob mob) {
        return mob instanceof Ranger ranger ? ranger.arrowsFired : 0;
    }

    private static float healed(Mob mob) {
        return mob instanceof Ranger ranger ? ranger.regenerated : 0;
    }

    private static int food(Mob mob) {
        return mob instanceof Ranger ranger ? ranger.getFoodData().getFoodLevel() : -1;
    }

    /** Guarantees at most the current pair inside an arena, even after a crashed run. */
    private int evictOthers(Arena arena, Mob keepA, Mob keepB) {
        AABB box = arena.bounds().inflate(3);
        int evicted = 0;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, box)) {
            if (mob == keepA || mob == keepB || !(mob instanceof Duelist)) continue;
            mob.discard();
            evicted++;
        }
        for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, box)) arrow.discard();
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box)) item.discard();
        return evicted;
    }

    private static void face(LivingEntity from, LivingEntity to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        from.setYRot(yaw);
        from.setYHeadRot(yaw);
        from.setYBodyRot(yaw);
    }

    private void writeBout(Result r, String metricsA, String metricsB, PlatformRush rush) {
        try {
            boutsOut.write(String.format(Locale.ROOT,
                    "{\"round\":%d,\"arena\":\"%s\",\"platformLeft\":\"%s\",\"platformRight\":\"%s\","
                            + "\"spawnLeft\":%s,\"spawnRight\":%s,"
                            + "\"left\":\"%s\",\"right\":\"%s\",\"winner\":\"%s\",\"ticks\":%d,"
                            + "\"damageToLeft\":%.1f,\"damageToRight\":%.1f,\"shotsLeft\":%d,\"shotsRight\":%d,"
                            + "\"meanDistance\":%.2f,\"samples\":%d,"
                            + "\"visibleLeft\":%d,\"visibleRight\":%d,\"idleVisibleLeft\":%d,\"idleVisibleRight\":%d,"
                            + "\"blindLeft\":%d,\"blindRight\":%d,\"blindIdleLeft\":%d,\"blindIdleRight\":%d,"
                            + "\"planNanosLeft\":%d,\"planNanosRight\":%d,"
                            + "\"rangerHitsLeft\":%d,\"rangerHitsRight\":%d,"
                            + "\"peeksLeft\":%d,\"peeksRight\":%d,\"changesLeft\":%d,\"changesRight\":%d,"
                            + "\"swapsLeft\":%d,\"swapsRight\":%d,\"triesLeft\":%d,\"triesRight\":%d,"
                            + "\"edgesLeft\":%d,\"edgesRight\":%d,"
                            + "\"healedLeft\":%.2f,\"healedRight\":%.2f,\"foodLeft\":%d,\"foodRight\":%d,"
                            + "\"breadLeft\":%d,\"breadRight\":%d,"
                            + "\"tucksLeft\":%d,\"tucksRight\":%d,\"restTicksLeft\":%d,\"restTicksRight\":%d,"
                            + "\"stepsLeft\":%d,\"stepsRight\":%d,\"jumpStepsLeft\":%d,\"jumpStepsRight\":%d,"
                            + "\"bypassesLeft\":%d,\"bypassesRight\":%d,"
                            + "\"blockedStart\":%b,\"firstContact\":%d,\"firstContactDistance\":%.2f,"
                            + "\"approachPlansLeft\":%d,\"approachPlansRight\":%d,"
                            + "\"approachHiddenLeft\":%d,\"approachHiddenRight\":%d,"
                            + "\"approachExposedLeft\":%d,\"approachExposedRight\":%d,"
                            + "\"flankDegLeft\":%d,\"flankDegRight\":%d,"
                            + "\"commitsLeft\":%d,\"commitsRight\":%d,"
                            + "\"dodgesLeft\":%d,\"dodgesRight\":%d,"
                            + "\"jinksLeft\":%d,\"jinksRight\":%d,"
                            + "\"scenario\":\"%s\",\"candidate\":\"%s\","
                            + "\"spotRepeatLeft\":%d,\"spotRepeatRight\":%d,"
                            + "\"spotStreakLeft\":%d,\"spotStreakRight\":%d,"
                            + "\"spotsLeft\":%d,\"spotsRight\":%d,"
                            + "\"punishedLeft\":%d,\"punishedRight\":%d,"
                            + "\"relocationsLeft\":%d,\"relocationsRight\":%d,"
                            + "\"relocationFailsLeft\":%d,\"relocationFailsRight\":%d,"
                            + "\"pressureTicksLeft\":%d,\"pressureTicksRight\":%d,"
                            + "\"finishTicksLeft\":%d,\"finishTicksRight\":%d,"
                            + "\"recoverTicksLeft\":%d,\"recoverTicksRight\":%d,"
                            + "\"recoveredLeft\":%b,\"recoveredRight\":%b,"
                            + "\"metricsLeft\":%s,\"metricsRight\":%s,\"reason\":\"%s\"%s}\n",
                    r.round(), r.arena(), r.platformLeft(), r.platformRight(),
                    MatchMetrics.coordinates(r.spawnLeft()), MatchMetrics.coordinates(r.spawnRight()),
                    r.left(), r.right(), r.winner(), r.ticks(),
                    r.damageToLeft(), r.damageToRight(), r.shotsLeft(), r.shotsRight(),
                    r.meanDistance(), r.samples(), r.visibleLeft(), r.visibleRight(), r.idleLeft(), r.idleRight(),
                    r.blindLeft(), r.blindRight(), r.blindIdleLeft(), r.blindIdleRight(),
                    r.planNanosLeft(), r.planNanosRight(), r.rangerHitsLeft(), r.rangerHitsRight(),
                    r.peeksLeft(), r.peeksRight(), r.changesLeft(), r.changesRight(),
                    r.swapsLeft(), r.swapsRight(), r.triesLeft(), r.triesRight(),
                    r.edgesLeft(), r.edgesRight(),
                    r.healedLeft(), r.healedRight(), r.foodLeft(), r.foodRight(), r.breadLeft(), r.breadRight(),
                    r.tucksLeft(), r.tucksRight(), r.restTicksLeft(), r.restTicksRight(),
                    r.stepsLeft(), r.stepsRight(), r.jumpStepsLeft(), r.jumpStepsRight(),
                    r.bypassesLeft(), r.bypassesRight(),
                    r.blockedStart(), r.firstContact(), r.firstContactDistance(),
                    r.raiderPlansLeft(), r.raiderPlansRight(),
                    r.raiderHiddenLeft(), r.raiderHiddenRight(),
                    r.raiderExposedLeft(), r.raiderExposedRight(),
                    r.raiderFlankLeft(), r.raiderFlankRight(),
                    r.raiderCommitsLeft(), r.raiderCommitsRight(),
                    r.dodgesLeft(), r.dodgesRight(),
                    r.jinksLeft(), r.jinksRight(),
                    r.scenario(), r.candidate(),
                    r.repeatLeft(), r.repeatRight(), r.streakLeft(), r.streakRight(),
                    r.spotsLeft(), r.spotsRight(), r.punishedLeft(), r.punishedRight(),
                    r.relocationsLeft(), r.relocationsRight(),
                    r.relocationFailsLeft(), r.relocationFailsRight(),
                    r.pressureTicksLeft(), r.pressureTicksRight(),
                    r.finishTicksLeft(), r.finishTicksRight(),
                    r.recoverTicksLeft(), r.recoverTicksRight(),
                    r.recoveredLeft(), r.recoveredRight(),
                    metricsA, metricsB, r.reason(), rush == null ? "" : rush.telemetry()));
            boutsOut.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void finishAll(long now) {
        if (boutsOut != null) {
            try {
                boutsOut.close();
                if (shotsOut != null) shotsOut.close();
                if (planOut != null) planOut.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        writeSummary();
        updateBoard(now);
        System.out.println("[alexai-tournament] finished " + results.size() + " bouts; results in " + dir);
        done = true;
        haltAt = now + Math.max(1, Integer.getInteger("alexai.tournament.linger", 200));
    }

    private void writeSummary() {
        Map<String, Integer> wins = new LinkedHashMap<>();
        Map<String, Integer> games = new LinkedHashMap<>();
        Map<String, Integer> arenaWins = new LinkedHashMap<>();
        Map<String, Integer> scenarioWins = new LinkedHashMap<>();
        Map<String, Integer> scenarioGames = new LinkedHashMap<>();
        Map<String, int[]> headToHead = new LinkedHashMap<>();
        int draws = 0;
        double ticks = 0;
        double distance = 0;
        int visible = 0;
        int idle = 0;
        int blind = 0;
        int blindIdle = 0;
        double repeats = 0;
        double streaks = 0;
        double punished = 0;
        int recovered = 0;
        for (Result r : results) {
            games.merge(r.left(), 1, Integer::sum);
            games.merge(r.right(), 1, Integer::sum);
            if (r.winner().equals("draw")) draws++;
            else wins.merge(r.winner(), 1, Integer::sum);
            if (!r.winner().equals("draw")) arenaWins.merge(r.arena() + "/" + r.winner(), 1, Integer::sum);
            if (!r.scenario().isEmpty()) {
                String key = r.scenario() + "/" + r.candidate();
                scenarioGames.merge(key, 1, Integer::sum);
                if (r.winner().equals(r.candidate())) scenarioWins.merge(key, 1, Integer::sum);
            }
            String first = r.left().compareTo(r.right()) <= 0 ? r.left() : r.right();
            String second = r.left().compareTo(r.right()) <= 0 ? r.right() : r.left();
            String key = first + " vs " + second + (r.scenario().isEmpty() ? "" : " [" + r.scenario() + "]");
            int[] score = headToHead.computeIfAbsent(key, k -> new int[3]);
            if (r.winner().equals(first)) score[0]++;
            else if (r.winner().equals(second)) score[1]++;
            else score[2]++;
            ticks += r.ticks();
            distance += r.meanDistance();
            visible += r.visibleLeft() + r.visibleRight();
            idle += r.idleLeft() + r.idleRight();
            blind += r.blindLeft() + r.blindRight();
            blindIdle += r.blindIdleLeft() + r.blindIdleRight();
            repeats += r.repeatLeft() + r.repeatRight();
            streaks += r.streakLeft() + r.streakRight();
            punished += r.punishedLeft() + r.punishedRight();
            if (r.recoveredLeft() || r.recoveredRight()) recovered++;
        }
        StringBuilder out = new StringBuilder();
        out.append("# Ranger tournament pilot\n\n");
        out.append("Generated ").append(STAMP).append("\n\n");
        out.append("- Bouts: ").append(results.size()).append("\n");
        out.append("- Draws: ").append(draws).append("\n");
        out.append("- Rounds per pairing: ").append(roundsPerPairing).append("\n");
        out.append("- Ranger melee enabled: ").append(rangerMelee).append("\n");
        out.append("- Ranger bread enabled: ").append(rangerBread).append("\n");
        out.append("- Tick limit: ").append(maxTicks).append("\n");
        out.append("- Concurrency: ").append(concurrency).append("\n");
        out.append("- Wall time: ").append(String.format(Locale.ROOT, "%.1f", (System.nanoTime() - wallStart) / 1.0E9)).append(" s\n");
        out.append("- Mean duration: ").append(String.format(Locale.ROOT, "%.1f", results.isEmpty() ? 0 : ticks / results.size() / 20.0)).append(" s\n");
        out.append("- Mean distance: ").append(String.format(Locale.ROOT, "%.1f", results.isEmpty() ? 0 : distance / results.size())).append(" blocks\n");
        out.append("- Exposure samples (both sides): ").append(visible).append("\n");
        out.append("- Idle while visible: ").append(idle).append("\n");
        out.append("- Blind samples (own view blocked): ").append(blind).append("\n");
        out.append("- Idle while blind: ").append(blindIdle).append("\n\n");
        if (!results.isEmpty()) {
            out.append("- Mean repeated peeks per side: ")
                    .append(String.format(Locale.ROOT, "%.2f", repeats / results.size() / 2.0)).append("\n");
            out.append("- Mean longest peek streak: ")
                    .append(String.format(Locale.ROOT, "%.2f", streaks / results.size() / 2.0)).append("\n");
            out.append("- Mean punished repeat peeks: ")
                    .append(String.format(Locale.ROOT, "%.2f", punished / results.size() / 2.0)).append("\n");
            out.append("- Bouts where an opponent recovered after dropping low: ").append(recovered).append("\n\n");
        }
        out.append("## Wins\n\n| profile | wins | games | win% |\n|---|---|---|---|\n");
        for (var entry : wins.entrySet()) {
            int played = games.getOrDefault(entry.getKey(), 0);
            out.append("| ").append(entry.getKey()).append(" | ").append(entry.getValue()).append(" | ")
                    .append(played).append(" | ")
                    .append(String.format(Locale.ROOT, "%.0f%%", played == 0 ? 0 : 100.0 * entry.getValue() / played))
                    .append(" |\n");
        }
        for (var entry : games.entrySet()) {
            if (wins.containsKey(entry.getKey())) continue;
            out.append("| ").append(entry.getKey()).append(" | 0 | ").append(entry.getValue()).append(" | 0% |\n");
        }
        out.append("| draw | ").append(draws).append(" | ").append(results.size() * 2).append(" | |\n\n");
        out.append("## Arena breakdown\n\n| arena/profile | wins |\n|---|---|\n");
        for (var entry : arenaWins.entrySet()) out.append("| ").append(entry.getKey()).append(" | ").append(entry.getValue()).append(" |\n");
        out.append("\n## Head-to-head\n\n| pairing | first | second | draws |\n|---|---|---|---|\n");
        for (var entry : headToHead.entrySet()) {
            out.append("| ").append(entry.getKey()).append(" | ").append(entry.getValue()[0]).append(" | ")
                    .append(entry.getValue()[1]).append(" | ").append(entry.getValue()[2]).append(" |\n");
        }
        if (!scenarioGames.isEmpty()) {
            out.append("\n## Scenarios\n\n| scenario/candidate | wins | games | win% |\n|---|---:|---:|---:|\n");
            for (var entry : scenarioGames.entrySet()) {
                int won = scenarioWins.getOrDefault(entry.getKey(), 0);
                out.append("| ").append(entry.getKey()).append(" | ").append(won).append(" | ")
                        .append(entry.getValue()).append(" | ")
                        .append(String.format(Locale.ROOT, "%.1f%%", 100.0 * won / entry.getValue()))
                        .append(" |\n");
            }
        }
        out.append('\n');
        for (Result r : results) {
            out.append(String.format(Locale.ROOT,
                    "- R%02d %s: %s in %.1fs [%s] (dmg %.0f/%.0f, dist %.0f, idle %d/%d)%n",
                    r.round(), r.arena(),
                    r.winner().equals("draw") ? "draw" : r.winner() + " beat "
                            + (r.winner().equals(r.left()) ? r.right() : r.left()),
                    r.ticks() / 20.0, r.reason(), r.damageToLeft(), r.damageToRight(), r.meanDistance(), r.idleLeft(), r.idleRight()));
        }
        try {
            Files.writeString(dir.resolve("summary.md"), out.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.out.println(out);
    }

    private record RoundSpec(int round, Arena arena, Contender left, Contender right, int boutId,
                             Scenario scenario, Contender candidate) {}

    private record Pairing(Contender left, Contender right, Scenario scenario) {}

    private record Contender(String profile, boolean melee, boolean bowOnly) {
        String id() { return bowOnly ? profile + ":bow" : profile; }
    }

    private record Result(int round, String arena, String platformLeft, String platformRight,
                          Vec3 spawnLeft, Vec3 spawnRight,
                          String left, String right, String winner, int ticks,
                          float damageToLeft, float damageToRight, int shotsLeft, int shotsRight, double meanDistance,
                          int visibleLeft, int visibleRight, int idleLeft, int idleRight, int samples, String reason,
                          int blindLeft, int blindRight, int blindIdleLeft, int blindIdleRight,
                          long planNanosLeft, long planNanosRight, int rangerHitsLeft, int rangerHitsRight,
                          int peeksLeft, int peeksRight, int changesLeft, int changesRight,
                          int swapsLeft, int swapsRight, int triesLeft, int triesRight,
                          int edgesLeft, int edgesRight,
                          float healedLeft, float healedRight, int foodLeft, int foodRight, int breadLeft, int breadRight,
                          int tucksLeft, int tucksRight, int restTicksLeft, int restTicksRight,
                          int stepsLeft, int stepsRight, int jumpStepsLeft, int jumpStepsRight,
                          int bypassesLeft, int bypassesRight,
                          boolean blockedStart, int firstContact,
                          String scenario, String candidate,
                          int repeatLeft, int repeatRight, int streakLeft, int streakRight,
                          int spotsLeft, int spotsRight, int punishedLeft, int punishedRight,
                          int relocationsLeft, int relocationsRight,
                          int relocationFailsLeft, int relocationFailsRight,
                          int pressureTicksLeft, int pressureTicksRight,
                          int finishTicksLeft, int finishTicksRight,
                          int recoverTicksLeft, int recoverTicksRight,
                          boolean recoveredLeft, boolean recoveredRight,
                          double firstContactDistance,
                          int raiderPlansLeft, int raiderPlansRight,
                          int raiderHiddenLeft, int raiderHiddenRight,
                          int raiderExposedLeft, int raiderExposedRight,
                          int raiderFlankLeft, int raiderFlankRight,
                          int raiderCommitsLeft, int raiderCommitsRight,
                          int dodgesLeft, int dodgesRight,
                          int jinksLeft, int jinksRight) {}
}
