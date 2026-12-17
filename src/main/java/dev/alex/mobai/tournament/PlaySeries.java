package dev.alex.mobai.tournament;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.melee.Melee;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec3;

/**
 * Automatic player tournament: every arena is used, each bot appears the
 * configured number of times, and the player is moved to a new random arena
 * for every round. Results are written under tournament/results.
 */
final class PlaySeries {
    private static final String STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());
    private static final int GRACE = 40;
    private static final int BETWEEN = 60;
    private final ServerLevel level;
    private final UUID owner;
    private ServerPlayer player;
    private final List<Arena> arenas;
    private final Path dir;
    private final List<String> order = new ArrayList<>();
    private final Map<String, int[]> stats = new LinkedHashMap<>();
    private final Map<String, Scenario> scenarios = new LinkedHashMap<>();
    private final boolean scenarioMode;
    private final String scenarioRanger = System.getProperty("alexai.play.scenarioRanger", "").trim();
    private final BufferedWriter out;
    private final BufferedWriter trace;
    private final int maxTicks;
    private final int boardWidthChars;
    private final boolean blind = Boolean.getBoolean("alexai.play.blind");
    private final java.util.function.Consumer<ServerPlayer> refresh;
    private int index;
    private Mob current;
    private Arena arena;
    private Vec3 playerSpawn;
    private Vec3 opponentSpawn;
    private boolean playerOnLeft;
    private Vec3 lastPlayerPos;
    private MatchMetrics.Position positioning;
    private int playerIdleVisible;
    private float minPlayerHealth = 1;
    private boolean playerRecovered;
    private long start;
    private long graceUntil;
    private long nextRound;
    private int playerWins;
    private int rangerWins;
    private int draws;
    private boolean awaitingRespawn;
    private boolean finished;

    PlaySeries(ServerLevel level, ServerPlayer player, List<Arena> arenas, Path root,
               java.util.function.Consumer<ServerPlayer> refresh) {
        this.level = level;
        this.owner = player.getUUID();
        this.player = player;
        this.arenas = arenas;
        this.dir = root.resolve("play-" + STAMP);
        this.maxTicks = Integer.getInteger("alexai.play.ticks", 2400);
        this.refresh = refresh;
        String scenarioList = System.getProperty("alexai.play.scenarios", "").trim();
        scenarioMode = !scenarioList.isEmpty();
        if (scenarioMode) {
            List<Scenario> selected = new ArrayList<>();
            if (scenarioList.equalsIgnoreCase("heights")) {
                selected.addAll(Scenario.heights());
            } else if (scenarioList.equalsIgnoreCase("all")) {
                selected.addAll(Scenario.all());
            } else if (scenarioList.equalsIgnoreCase("raider")) {
                selected.addAll(Scenario.all().stream()
                        .filter(scenario -> scenario.id().startsWith("raider_")).toList());
            } else {
                for (String id : scenarioList.split(",")) {
                    if (!id.isBlank()) selected.add(Scenario.byId(id.trim()));
                }
            }
            int rounds = Math.max(1, Integer.getInteger("alexai.play.rounds", 5));
            for (Scenario scenario : selected) {
                if (scenario.requiresHeights() && arenas.stream().noneMatch(scenario::accepts)) {
                    throw new IllegalArgumentException(scenario.id() + " requires -Pmapset=heights");
                }
                String spec = scenario.id();
                if (scenario.requiresHeights() && !scenarioRanger.isEmpty()) {
                    scenario = scenario.against(RangerProfile.byId(scenarioRanger).id());
                    spec += "/" + scenario.opponent();
                }
                scenarios.put(spec, scenario);
                for (int i = 0; i < rounds; i++) order.add(spec);
            }
        } else {
            List<String> specs = new ArrayList<>();
            for (String id : System.getProperty("alexai.play.profiles",
                    RangerProfile.COMPARISON + ","
                            + "melee:rush,melee:cover,melee:edge,melee:raider_adaptive,melee:raider_ghost").split(",")) {
                if (id.isBlank()) continue;
                String spec = PlaySetup.normalize(id);
                if (spec == null) throw new IllegalArgumentException("Unknown play profile: " + id);
                specs.add(spec);
            }
            // The strongest variants get a longer sample; every other bot is a short check.
            List<String> strong = Arrays.asList(System.getProperty("alexai.play.strong",
                    RangerProfile.COMPARISON).split(","));
            int strongRounds = Math.max(1, Integer.getInteger("alexai.play.rounds", 5));
            int otherRounds = Math.max(1, Integer.getInteger("alexai.play.otherRounds", 2));
            for (String spec : specs) {
                int rounds = strong.contains(spec) ? strongRounds : otherRounds;
                for (int i = 0; i < rounds; i++) order.add(spec);
            }
        }
        Collections.shuffle(order);
        int maxLabel = 0;
        for (String spec : new java.util.LinkedHashSet<>(order)) {
            stats.put(spec, new int[3]);
            maxLabel = Math.max(maxLabel, label(spec).length());
        }
        boardWidthChars = Math.max(28, Math.max(26, maxLabel + 8));
        try {
            Files.createDirectories(dir);
            this.out = Files.newBufferedWriter(dir.resolve("rounds.jsonl"), StandardCharsets.UTF_8);
            this.trace = Files.newBufferedWriter(dir.resolve("trace.jsonl"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.out.println("[alexai-play] series " + order.size() + " rounds -> " + dir);
    }

    boolean owns(ServerPlayer candidate) {
        return candidate != null && owner.equals(candidate.getUUID());
    }

    /** Respawn creates a new ServerPlayer instance, so rebind by UUID. */
    private void refreshPlayer() {
        ServerPlayer live = level.getServer().getPlayerList().getPlayer(owner);
        if (live != null) player = live;
    }

    boolean finished() {
        return finished;
    }

    void tick() {
        if (finished) return;
        refreshPlayer();
        long now = level.getGameTime();
        if (current != null) PlaySetup.updateTag(player, current);
        // Death leaves the client on the respawn screen until the player clicks.
        // Do not start the next round from under that screen.
        if (awaitingRespawn) {
            if (!player.isAlive()) return;
            awaitingRespawn = false;
            // If the client landed on the world floor, bring it back into the
            // round's arena before the next round is scheduled.
            if (playerSpawn != null && !arena.contains(player.position())) {
                player.teleportTo(level, playerSpawn.x, playerSpawn.y, playerSpawn.z,
                        java.util.Set.of(), 0.0F, 0.0F, true);
            }
            nextRound = now + BETWEEN;
            return;
        }
        if (current == null) {
            if (now >= nextRound && player.isAlive()) launch(now);
            return;
        }
        if (now < graceUntil) return;
        if (current.isNoAi()) current.setNoAi(false);
        if (!current.isAlive() || current.isRemoved()) {
            finishRound("player", now, "death");
        } else if (!player.isAlive()) {
            finishRound("ranger", now, "death");
        } else if (!arena.contains(player.position())) {
            finishRound("ranger", now, "left");
        } else if (now - start >= maxTicks) {
            finishRound("draw", now, "timeout");
        } else {
            sample(now);
        }
    }

    void skip() {
        if (finished) return;
        if (current != null) finishRound("skipped", level.getGameTime(), "skipped");
        else nextRound = 0;
    }

    void stop() {
        if (finished) return;
        if (current != null) finishRound("skipped", level.getGameTime(), "stopped");
        finish();
    }

    /** Backstop in case a respawn happens outside the configured arena point. */
    void respawn(ServerPlayer respawned) {
        player = respawned;
        if (playerSpawn == null || !player.isAlive()) return;
        player.teleportTo(level, playerSpawn.x, playerSpawn.y, playerSpawn.z,
                java.util.Set.of(), 0.0F, 0.0F, true);
    }

    private void launch(long now) {
        String spec = order.get(index);
        Scenario scenario = scenarioMode ? scenarios.get(spec) : null;
        arena = scenario == null ? pickArena() : pickArena(scenario);
        clean(arena);
        // Alternate corners each round, like the headless tournament's rematches.
        boolean swapped = (index & 1) == 1;
        playerOnLeft = !swapped;
        SpawnPlatform playerPlatform = swapped ? arena.platformB() : arena.platformA();
        SpawnPlatform opponentPlatform = swapped ? arena.platformA() : arena.platformB();
        playerSpawn = playerPlatform.spawn();
        opponentSpawn = opponentPlatform.spawn();
        player.setGameMode(GameType.SURVIVAL);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5);
        player.clearFire();
        player.removeAllEffects();
        player.setDeltaMovement(Vec3.ZERO);
        player.teleportTo(level, playerSpawn.x, playerSpawn.y, playerSpawn.z,
                java.util.Set.of(), yaw(playerSpawn, opponentSpawn), 0.0F, true);
        // Use the current ServerPlayer instance, not the one captured when the
        // series started: respawn replaces the instance while the UUID stays.
        refresh.accept(player);
        Mob mob = PlaySetup.spawn(level, BlockPos.containing(opponentSpawn),
                scenario == null ? spec : scenario.opponent());
        if (mob == null) {
            finishRound("skipped", now, "no spawn room");
            nextRound = now + BETWEEN;
            return;
        }
        mob.setHomeTo(arena.center(), 48);
        if (mob instanceof Ranger ranger) ranger.enableArenaSurvey();
        mob.setPersistenceRequired();
        if (scenario != null) {
            Vec3[] placed = scenarioPlacement(scenario, mob, playerPlatform, opponentSpawn);
            playerSpawn = placed[0];
            opponentSpawn = placed[1];
            player.teleportTo(level, playerSpawn.x, playerSpawn.y, playerSpawn.z,
                    java.util.Set.of(), yaw(playerSpawn, opponentSpawn), 0.0F, true);
            configureOpponent(scenario, mob, player.blockPosition(), opponentPlatform);
            mob.snapTo(opponentSpawn.x, opponentSpawn.y, opponentSpawn.z);
            mob.setDeltaMovement(Vec3.ZERO);
            player.setHealth(Math.max(1, player.getMaxHealth() * scenario.rangerHealth()));
            player.getFoodData().setFoodLevel(scenario.rangerFood());
            player.getFoodData().setSaturation(5);
            if (mob instanceof Ranger ranger) ranger.getFoodData().setFoodLevel(scenario.opponentFood());
        }
        mob.setHealth(Math.max(1, mob.getMaxHealth()
                * (scenario == null ? 1 : scenario.opponentHealth())));
        mob.setCustomName(Component.literal(blind ? "Opponent" : label(spec))
                .withStyle(spec.startsWith("melee") || scenario != null && scenario.opponent().startsWith("melee")
                        ? ChatFormatting.RED : ChatFormatting.AQUA));
        mob.setCustomNameVisible(true);
        mob.setNoAi(true);
        // Respawn inside this arena rather than on the superflat world floor.
        // Vanilla only honours a non-bed spawn point when the config is forced;
        // this is what /spawnpoint uses.
        player.setRespawnPosition(new ServerPlayer.RespawnConfig(
                LevelData.RespawnData.of(level.dimension(), BlockPos.containing(playerSpawn),
                        yaw(playerSpawn, opponentSpawn), 0.0F), true), false);
        current = mob;
        start = now;
        graceUntil = now + GRACE;
        lastPlayerPos = null;
        positioning = new MatchMetrics.Position();
        playerIdleVisible = 0;
        minPlayerHealth = 1;
        playerRecovered = false;
        nextRound = 0;
        index++;
        player.sendSystemMessage(Component.literal("Round " + index + "/" + order.size() + " in "
                + arena.name() + (blind ? "" : " — " + label(spec))).withStyle(ChatFormatting.GOLD));
        updateBoard();
    }

    /** Place the human candidate and scenario opponent before the round starts. */
    private Vec3[] scenarioPlacement(Scenario scenario, Mob opponent, SpawnPlatform playerPlatform,
                                     Vec3 opponentSpawn) {
        if (scenario.requiresHeights()) {
            return arena.heights().playerStarts(arena, scenario, playerOnLeft, !scenarioRanger.isEmpty());
        }
        Vec3 playerAt = playerSpawn;
        Vec3 opponentAt = opponentSpawn;
        if (scenario.id().equals("raider_open") || scenario.shrink() > 0) {
            Vec3[] pair = openPair(player, opponent, scenario.shrink());
            if (pair != null) {
                playerAt = pair[0];
                opponentAt = pair[1];
            }
        }
        if (scenario.id().equals("raider_undercroft")) {
            playerAt = playerPlatform.spawn();
            Vec3 under = groundPoint(opponent,
                    Vec3.atBottomCenterOf(playerPlatform.cell(2, 2, playerPlatform.floorY())));
            if (under != null) opponentAt = under;
        } else if (scenario.id().equals("raider_cutoff")) {
            playerAt = playerPlatform.spawn();
            Vec3 landing = playerPlatform.local(playerPlatform.halfWidth() + playerPlatform.rise() + 2.5,
                    0.5, -playerPlatform.rise());
            Vec3 under = groundPoint(opponent, landing);
            if (under != null) opponentAt = under;
        }
        return new Vec3[]{playerAt, opponentAt};
    }

    private void configureOpponent(Scenario scenario, Mob mob, BlockPos hint, SpawnPlatform opponentPlatform) {
        if (mob instanceof Melee melee) {
            mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
            mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            mob.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            mob.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
            mob.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
            melee.armoredRush(scenario.id().equals("weapon_switch"), hint);
            if (melee.profile().plans()) {
                melee.setApproachHint(hint);
                if (!melee.profile().tactical() && (scenario.id().equals("raider_flank") || scenario.id().equals("raider_shadow"))) {
                    Vec3 foot = opponentPlatform.local(
                            opponentPlatform.halfWidth() + opponentPlatform.rise() + 2.5,
                            0.5, -opponentPlatform.rise());
                    Vec3 standing = groundPoint(mob, foot);
                    if (standing != null) melee.setDepartureHint(BlockPos.containing(standing));
                }
            }
        }
    }

    /** Two open, mutually visible ground spots near the arena centre. */
    private Vec3[] openPair(LivingEntity left, LivingEntity right, double shrink) {
        Vec3 center = Vec3.atBottomCenterOf(arena.center());
        Vec3 axis = new Vec3(right.getX() - left.getX(), 0, right.getZ() - left.getZ());
        if (axis.lengthSqr() < 0.01) axis = new Vec3(1, 0, 0);
        double separation = Math.clamp(left.position().distanceTo(right.position()) * (1 - shrink), 10, 22);
        axis = axis.normalize();
        Vec3 perp = new Vec3(-axis.z, 0, axis.x);
        PathfinderMob acting = right instanceof PathfinderMob mob ? mob : null;
        if (acting == null) return null;
        for (int lateral = 0; lateral <= 20; lateral++) {
            for (int sign : lateral == 0 ? new int[]{1} : new int[]{1, -1}) {
                for (int along : new int[]{0, 2, -2, 4, -4, 6, -6, 8, -8}) {
                    Vec3 aPoint = center.add(axis.scale(separation / 2 + along))
                            .add(perp.scale(sign * lateral));
                    Vec3 bPoint = center.subtract(axis.scale(separation / 2 + along))
                            .subtract(perp.scale(sign * lateral));
                    Vec3 from = groundPoint(acting, aPoint);
                    Vec3 to = groundPoint(acting, bPoint);
                    if (from == null || to == null || from.distanceToSqr(to) < 36) continue;
                    if (PositionQuery.clearSight(level, acting,
                            from.add(0, left.getEyeHeight(), 0), to.add(0, right.getEyeHeight(), 0))
                            && PositionQuery.clearSight(level, acting,
                            to.add(0, right.getEyeHeight(), 0), from.add(0, left.getEyeHeight(), 0))) {
                        return new Vec3[]{from, to};
                    }
                }
            }
        }
        return null;
    }

    private Vec3 groundPoint(Mob mob, Vec3 point) {
        BlockPos base = BlockPos.containing(point);
        for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3}) {
            BlockPos pos = base.above(dy);
            if (!arena.contains(Vec3.atBottomCenterOf(pos))) continue;
            if (mob instanceof PathfinderMob pathfinder && PositionQuery.canStand(level, pathfinder, pos)) {
                return Vec3.atBottomCenterOf(pos);
            }
            if (level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(),
                    net.minecraft.core.Direction.UP)
                    && level.noCollision(mob, mob.getDimensions(mob.getPose())
                    .makeBoundingBox(Vec3.atBottomCenterOf(pos)))) {
                return Vec3.atBottomCenterOf(pos);
            }
        }
        return null;
    }

    private Arena pickArena(Scenario scenario) {
        List<Arena> pool = arenas.stream().filter(scenario::accepts).toList();
        if (pool.isEmpty()) pool = arenas;
        if (pool.isEmpty()) throw new IllegalArgumentException("No play arena for scenario " + scenario.id());
        if (pool.size() == 1) return pool.get(0);
        Arena pick;
        do {
            pick = pool.get(player.getRandom().nextInt(pool.size()));
        } while (pick == arena);
        return pick;
    }

    /**
     * Two-tick samples for both combatants. This is the raw material for
     * player-behaviour models: positions, aim, health, food, item use, and the
     * ranger's shot count. It is also the smallest useful record of whether the
     * player was standing still in plain sight.
     */
    private void sample(long now) {
        Vec3 pos = player.position();
        boolean visible = player.hasLineOfSight(current);
        if (lastPlayerPos != null && visible && pos.distanceToSqr(lastPlayerPos) < 0.0004) playerIdleVisible++;
        lastPlayerPos = pos;
        float fraction = player.getHealth() / Math.max(1, player.getMaxHealth());
        minPlayerHealth = Math.min(minPlayerHealth, fraction);
        if (minPlayerHealth <= 0.30F && fraction > 0.38F) playerRecovered = true;
        positioning.tick(current);
        if ((now & 1) != 0) return;
        double exposure = positioning.sample(level, current, player, arena);
        try {
            trace.write(String.format(Locale.ROOT,
                    "{\"round\":%d,\"t\":%d,\"p\":[%.2f,%.2f,%.2f,%.1f,%.1f,%.1f,%d,%b,%b],"
                            + "\"r\":[%.2f,%.2f,%.2f,%.1f,%b,%d],\"visible\":%b,\"maneuver\":\"%s\","
                            + "\"exposure\":%.4f,\"charge\":%d,\"playerItem\":\"%s\",\"opponentItem\":\"%s\",\"decision\":%s}\n",
                    index, now - start, pos.x, pos.y, pos.z, player.getYRot(), player.getXRot(),
                    player.getHealth(), player.getFoodData().getFoodLevel(),
                    player.isUsingItem(), player.isSprinting(),
                    current.getX(), current.getY(), current.getZ(), current.getHealth(),
                    current.isUsingItem(), current instanceof Ranger ranger ? ranger.arrowsFired : 0,
                    visible, MatchMetrics.maneuver(current), exposure, MatchMetrics.charge(current),
                    player.getMainHandItem().getItem(), current.getMainHandItem().getItem(), MatchMetrics.decision(current)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void finishRound(String result, long now, String reason) {
        String spec = order.get(index - 1);
        int ticks = (int) (now - start);
        float health = current == null ? 0 : Math.max(0, current.getHealth());
        int shots = current instanceof Ranger ranger ? ranger.arrowsFired : 0;
        int playerArrows = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(Items.ARROW)) playerArrows += stack.getCount();
        }
        int[] score = stats.get(spec);
        if (result.equals("player")) {
            playerWins++;
            score[0]++;
        } else if (result.equals("ranger")) {
            rangerWins++;
            score[1]++;
        } else if (result.equals("draw")) {
            draws++;
            score[2]++;
        }
        try {
            out.write(String.format(Locale.ROOT,
                    "{\"round\":%d,\"arena\":\"%s\",\"platformLeft\":\"%s\",\"platformRight\":\"%s\","
                            + "\"playerPlatform\":\"%s\",\"opponentPlatform\":\"%s\","
                            + "\"playerSpawn\":%s,\"opponentSpawn\":%s,"
                            + "\"profile\":\"%s\",\"result\":\"%s\",\"reason\":\"%s\","
                            + "\"ticks\":%d,\"playerHealth\":%.1f,\"opponentHealth\":%.1f,\"shots\":%d,"
                            + "\"opponentFood\":%d,\"bread\":%d,\"healed\":%.2f,\"bypasses\":%d,"
                            + "\"peeks\":%d,\"changes\":%d,\"swaps\":%d,\"tries\":%d,\"edges\":%d,"
                            + "\"playerArrows\":%d,\"playerIdleVisible\":%d,\"playerRecovered\":%b,"
                            + "\"spotRepeat\":%d,\"spotStreak\":%d,\"spots\":%d,\"punished\":%d,"
                            + "\"relocations\":%d,\"relocationFails\":%d,"
                            + "\"pressureTicks\":%d,\"finishTicks\":%d,\"recoverTicks\":%d,"
                            + "\"targetRecovered\":%b,\"metrics\":%s}\n",
                    index, arena == null ? "" : arena.name(),
                    arena == null ? "" : arena.platformLeft(),
                    arena == null ? "" : arena.platformRight(),
                    arena == null ? "" : (playerOnLeft ? arena.platformLeft() : arena.platformRight()),
                    arena == null ? "" : (playerOnLeft ? arena.platformRight() : arena.platformLeft()),
                    MatchMetrics.coordinates(playerSpawn), MatchMetrics.coordinates(opponentSpawn),
                    spec, result, reason, ticks,
                    Math.max(0, player.getHealth()), health, shots,
                    current instanceof Ranger ranger ? ranger.getFoodData().getFoodLevel() : -1,
                    current instanceof Ranger ranger ? ranger.breadEaten : 0,
                    current instanceof Ranger ranger ? ranger.regenerated : 0.0F,
                    current instanceof Ranger ranger ? ranger.stairBypasses : 0,
                    current instanceof Ranger ranger ? ranger.peekShots : 0,
                    current instanceof Ranger ranger ? ranger.coverChanges : 0,
                    current instanceof Ranger ranger ? ranger.sideSwaps : 0,
                    current instanceof Ranger ranger ? ranger.rotateTries : 0,
                    current instanceof Melee melee ? melee.edgesPassed : 0,
                    playerArrows, playerIdleVisible, playerRecovered,
                    current instanceof Ranger ranger ? ranger.repeatPeeks() : 0,
                    current instanceof Ranger ranger ? ranger.maxPeekStreak() : 0,
                    current instanceof Ranger ranger ? ranger.uniqueSpots() : 0,
                    current instanceof Ranger ranger ? ranger.punishedPeeks() : 0,
                    current instanceof Ranger ranger ? ranger.relocations() : 0,
                    current instanceof Ranger ranger ? ranger.relocationFailures() : 0,
                    current instanceof Ranger ranger ? ranger.pressureTicks : 0,
                    current instanceof Ranger ranger ? ranger.finishTicks : 0,
                    current instanceof Ranger ranger ? ranger.recoverTicks : 0,
                    current instanceof Ranger ranger && ranger.targetRecovered, MatchMetrics.json(current)));
            out.flush();
            trace.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (current != null) current.discard();
        current = null;
        System.out.println("[alexai-play] round " + index + (blind ? "" : " " + spec) + ": " + result + " (" + reason + ")");
        if (index >= order.size()) {
            finish();
            return;
        }
        if (!player.isAlive()) awaitingRespawn = true;
        nextRound = now + BETWEEN;
        player.sendSystemMessage(Component.literal(result.equals("player") ? "Win" : result.equals("draw")
                ? "Draw" : "Loss").withStyle(result.equals("player") ? ChatFormatting.GREEN
                : result.equals("draw") ? ChatFormatting.YELLOW : ChatFormatting.RED)
                .append(Component.literal((blind ? "" : " vs " + spec) + " (" + reason + ")").withStyle(ChatFormatting.GRAY)));
        if (!player.isAlive() && index < order.size()) {
            player.sendSystemMessage(Component.literal("Click respawn; the next round starts 3s after you are back.")
                    .withStyle(ChatFormatting.GRAY));
        }
        updateBoard();
    }

    private void finish() {
        if (finished) return;
        finished = true;
        try {
            out.close();
            trace.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        StringBuilder summary = new StringBuilder("# Player tournament\n\n");
        summary.append("Generated ").append(STAMP).append("\n\n");
        summary.append("- Rounds: ").append(index - (current == null ? 0 : 1)).append("\n");
        summary.append("- Wins: ").append(playerWins).append("  Losses: ").append(rangerWins)
                .append("  Draws: ").append(draws).append("\n\n");
        summary.append(scenarioMode ? "| scenario | W | L | D |\n|---|---|---|---|\n"
                : "| profile | W | L | D |\n|---|---|---|---|\n");
        for (var entry : stats.entrySet()) {
            summary.append("| ").append(entry.getKey()).append(" | ").append(entry.getValue()[0]).append(" | ")
                    .append(entry.getValue()[1]).append(" | ").append(entry.getValue()[2]).append(" |\n");
        }
        try {
            Files.writeString(dir.resolve("summary.md"), summary.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (current != null) current.discard();
        current = null;
        player.sendSystemMessage(Component.literal("Series complete: " + playerWins + " wins, "
                + rangerWins + " losses, " + draws + " draws. " + dir).withStyle(ChatFormatting.GOLD));
        updateBoard();
        System.out.println(summary);
    }

    private void updateBoard() {
        List<TournamentBoard.Row> rows = new ArrayList<>();
        rows.add(TournamentBoard.Row.stat("Round", Math.min(index, order.size()) + "/" + order.size(),
                ChatFormatting.WHITE));
        rows.add(TournamentBoard.Row.stat("Arena", arena == null ? "-" : TournamentBoard.arenaTag(arena.name()),
                ChatFormatting.WHITE));
        if (!blind && index > 0 && index <= order.size()) {
            String spec = order.get(index - 1);
            rows.add(TournamentBoard.Row.text(Component.literal("vs ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(label(spec)).withStyle(spec.startsWith("melee")
                            ? ChatFormatting.RED : ChatFormatting.WHITE))));
        } else {
            rows.add(TournamentBoard.Row.empty());
        }
        rows.add(TournamentBoard.Row.empty());
        rows.add(TournamentBoard.Row.stat("Player", String.valueOf(playerWins), ChatFormatting.GREEN));
        rows.add(TournamentBoard.Row.stat("Bots", String.valueOf(rangerWins), ChatFormatting.RED));
        rows.add(TournamentBoard.Row.stat("Draws", String.valueOf(draws), ChatFormatting.YELLOW));
        rows.add(TournamentBoard.Row.stat("HP",
                Math.max(0, (int) player.getHealth()) + "/" + (int) player.getMaxHealth(), ChatFormatting.WHITE));
        if (current instanceof Ranger ranger) {
            rows.add(TournamentBoard.Row.stat("Opponent HP",
                    (int) Math.ceil(current.getHealth()) + "/" + (int) current.getMaxHealth(), ChatFormatting.RED));
            rows.add(TournamentBoard.Row.stat("Ranger food", ranger.getFoodData().getFoodLevel() + "/20",
                    ChatFormatting.YELLOW));
        } else {
            rows.add(TournamentBoard.Row.stat("Opponent HP",
                    current == null ? "-" : Math.max(0, (int) current.getHealth()) + "/20", ChatFormatting.RED));
            rows.add(TournamentBoard.Row.stat("Ranger food", "-", ChatFormatting.GRAY));
        }
        TournamentBoard.update(level, Component.literal("AlexAI Player Tournament")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), rows, boardWidthChars);
    }

    private Arena pickArena() {
        if (arenas.size() == 1) return arenas.get(0);
        Arena pick;
        do {
            pick = arenas.get(player.getRandom().nextInt(arenas.size()));
        } while (pick == arena);
        return pick;
    }

    private void clean(Arena target) {
        var box = target.bounds().inflate(3);
        for (Mob mob : level.getEntitiesOfClass(Mob.class, box)) {
            if (mob instanceof dev.alex.mobai.ai.Duelist) mob.discard();
        }
        for (AbstractArrow arrow : level.getEntitiesOfClass(AbstractArrow.class, box)) arrow.discard();
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box)) item.discard();
    }

    private String label(String spec) {
        Scenario scenario = scenarios.get(spec);
        if (scenario != null) {
            return scenario.id() + " (" + (scenario.opponent().startsWith("melee")
                    ? "Melee " + scenario.opponent().substring(6) : "Ranger " + scenario.opponent()) + ")";
        }
        return spec.startsWith("melee") ? "Melee " + spec.substring(6) : "Ranger " + spec;
    }

    private static float yaw(Vec3 from, Vec3 to) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }
}
