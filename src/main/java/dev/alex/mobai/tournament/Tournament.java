package dev.alex.mobai.tournament;

import com.mojang.brigadier.context.CommandContext;
import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ranger.Ranger;
import dev.alex.mobai.ranger.RangerProfile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.UserWhiteListEntry;
import net.minecraft.world.Difficulty;
import net.minecraft.world.clock.ClockTimeMarkers;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Developer-only harness. Automation is enabled by {@code -Dalexai.tournament=pilot};
 * the human-round command is always available but harmless in normal play.
 */
public final class Tournament {
    private static final Map<String, RangerProfile> BLIND = new LinkedHashMap<>();
    private static final Map<UUID, String> WATCHERS = new LinkedHashMap<>();
    private static TournamentRunner runner;
    private static PlaySetup play;
    private static HumanSession human;
    private static Series series;
    private static boolean registered;

    static {
        RangerProfile a = RangerProfile.byId(System.getProperty("alexai.tournament.humanA", "kiter_finish"));
        RangerProfile b = RangerProfile.byId(System.getProperty("alexai.tournament.humanB", RangerProfile.DEFAULT.id()));
        boolean flip = ThreadLocalRandom.current().nextBoolean();
        BLIND.put("A", flip ? b : a);
        BLIND.put("B", flip ? a : b);
    }

    private Tournament() {}

    public static void register() {
        if (registered) return;
        registered = true;
        NeoForge.EVENT_BUS.addListener(Tournament::onServerStarted);
        NeoForge.EVENT_BUS.addListener(Tournament::onServerTick);
        NeoForge.EVENT_BUS.addListener(Tournament::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(Tournament::onPlayerJoin);
        NeoForge.EVENT_BUS.addListener(Tournament::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(Tournament::onPlayerDamage);
        NeoForge.EVENT_BUS.addListener(Tournament::onProjectileImpact);
    }

    private static void onProjectileImpact(ProjectileImpactEvent event) {
        if (runner != null) runner.projectileImpact(event.getProjectile(), event.getRayTraceResult());
    }

    private static void onPlayerDamage(LivingDamageEvent.Post event) {
        if (runner != null) runner.damage(event);
        if (play != null && event.getEntity() instanceof ServerPlayer player
                && event.getSource().getEntity() instanceof Ranger ranger && ranger.getTarget() == player
                && event.getHealthDamage() > 0) {
            ranger.creditDamage(event.getSource(), event.getHealthDamage());
        }
    }

    static Path root() {
        return Path.of(System.getProperty("alexai.tournament.out", "tournament-results")).toAbsolutePath();
    }

    private static void onServerStarted(ServerStartedEvent event) {
        String mode = System.getProperty("alexai.tournament");
        if (mode == null || runner != null || play != null) return;
        ServerLevel level = event.getServer().overworld();
        configure(level);
        if (mode.equalsIgnoreCase("play")) {
            play = new PlaySetup(event.getServer(), level);
            return;
        }
        runner = new TournamentRunner(event.getServer(), level, root());
        runner.start();
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (runner != null) {
            runner.tick();
            followWatchedArena(event.getServer());
        }
        if (play != null) play.tick();
        if (series != null) {
            series.tick();
            if (series.finished()) series = null;
        } else if (human != null) {
            human.tick();
            if (human.finished()) human = null;
        }
    }

    /** Automated bouts ignore players; put a joining dev client above the grid to watch. */
    private static void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (play != null && event.getEntity() instanceof ServerPlayer player) {
            play.join(player);
            return;
        }
        if (runner == null || !(event.getEntity() instanceof ServerPlayer player)) return;
        player.setGameMode(GameType.SPECTATOR);
        Vec3 at = runner.spectatorPos();
        player.teleportTo(player.level(), at.x, at.y, at.z, java.util.Set.of(), 0.0F, 55.0F, true);
        player.sendSystemMessage(Component.literal(
                "Tournament spectator. /alexai watch follows the active arena."));
    }

    private static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (play != null && event.getEntity() instanceof ServerPlayer player) play.respawn(player);
    }

    private static int watch(CommandContext<CommandSourceStack> context) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.literal("Only a player can spectate"));
            return 0;
        }
        if (runner == null) {
            context.getSource().sendFailure(Component.literal("No tournament is running"));
            return 0;
        }
        TournamentRunner.WatchTarget target = runner.watchTarget();
        WATCHERS.put(player.getUUID(), target.key());
        showWatchTarget(player, target);
        return 1;
    }

    private static void followWatchedArena(MinecraftServer server) {
        if (WATCHERS.isEmpty() || runner == null) return;
        TournamentRunner.WatchTarget target = runner.watchTarget();
        var iterator = WATCHERS.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                iterator.remove();
                continue;
            }
            if (entry.getValue().equals(target.key())) continue;
            entry.setValue(target.key());
            showWatchTarget(player, target);
        }
    }

    private static void showWatchTarget(ServerPlayer player, TournamentRunner.WatchTarget target) {
        player.setGameMode(GameType.SPECTATOR);
        Vec3 at = target.pos();
        player.teleportTo(player.level(), at.x, at.y, at.z, java.util.Set.of(), 0.0F, target.pitch(), true);
        player.sendSystemMessage(Component.literal("Watching " + target.label()));
    }

    private static void configure(ServerLevel level) {
        MinecraftServer server = level.getServer();
        server.setDifficulty(Difficulty.NORMAL, true);
        // A headless tournament has no players; the default 60s pause would freeze it.
        if (server instanceof DedicatedServer dedicated) {
            dedicated.setPauseWhenEmptySeconds(0);
            // The dev client launches as "Dev" with the offline UUID. Allowlist just that user.
            NameAndId dev = new NameAndId(UUID.nameUUIDFromBytes("OfflinePlayer:Dev".getBytes(StandardCharsets.UTF_8)), "Dev");
            var whiteList = server.getPlayerList().getWhiteList();
            if (!whiteList.isWhiteListed(dev)) {
                whiteList.add(new UserWhiteListEntry(dev));
                System.out.println("[alexai-tournament] allowlisted Dev for spectating");
            }
        }
        var rules = level.getGameRules();
        rules.set(GameRules.SPAWN_MOBS, false, server);
        rules.set(GameRules.ADVANCE_WEATHER, false, server);
        rules.set(GameRules.ADVANCE_TIME, false, server);
        level.setRainLevel(0);
        level.setThunderLevel(0);
        try {
            server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK)
                    .get(WorldClocks.OVERWORLD)
                    .ifPresent(clock -> server.clockManager().moveToTimeMarker(clock, ClockTimeMarkers.NOON));
        } catch (RuntimeException e) {
            System.out.println("[alexai-tournament] could not set noon: " + e);
        }
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("alexai")
                .then(Commands.literal("duel")
                        .then(Commands.literal("a").executes(context -> startHuman(context, "A")))
                        .then(Commands.literal("b").executes(context -> startHuman(context, "B")))
                        .then(Commands.literal("watch").executes(Tournament::watch))
                        .then(Commands.literal("stop").executes(Tournament::stopHuman)))
                .then(Commands.literal("series")
                        .then(Commands.literal("start").executes(Tournament::startSeries))
                        .then(Commands.literal("next").executes(Tournament::nextSeries))
                        .then(Commands.literal("stop").executes(Tournament::stopSeries)))
                .then(fightCommand())
                .then(scenarioCommand())
                .then(kitCommand())
                .then(Commands.literal("watch").executes(Tournament::watch))
                .then(Commands.literal("next").executes(Tournament::nextRound))
                .then(Commands.literal("stop").executes(Tournament::stopPlay))
                .then(Commands.literal("clear").executes(Tournament::clearFights)));
    }

    private static int nextRound(CommandContext<CommandSourceStack> context) {
        if (play == null) {
            context.getSource().sendFailure(Component.literal("This server is not in play mode"));
            return 0;
        }
        play.next();
        return 1;
    }

    private static int stopPlay(CommandContext<CommandSourceStack> context) {
        if (play == null) {
            context.getSource().sendFailure(Component.literal("This server is not in play mode"));
            return 0;
        }
        play.stop();
        context.getSource().sendSuccess(() -> Component.literal("Player tournament stopped"), false);
        return 1;
    }

    /**
     * Literal subcommands rather than a string argument: 26.4 builds the
     * suggestion tree at startup and rejects argument types it cannot serialize.
     */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> fightCommand() {
        var fight = Commands.literal("fight").executes(context -> fight(context, RangerProfile.DEFAULT.id()));
        for (String spec : PlaySetup.specs()) {
            fight.then(Commands.literal(spec).executes(context -> fight(context, spec)));
        }
        return fight;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> scenarioCommand() {
        var scenario = Commands.literal("scenario");
        for (Scenario spec : java.util.stream.Stream.concat(Scenario.all().stream(), Scenario.elevated().stream()).toList()) {
            scenario.then(Commands.literal(spec.id()).executes(context -> scenario(context, spec.id())));
        }
        return scenario;
    }

    private static int scenario(CommandContext<CommandSourceStack> context, String id) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.literal("Only a player can start a scenario"));
            return 0;
        }
        if (play == null) {
            context.getSource().sendFailure(Component.literal("This server is not in play mode"));
            return 0;
        }
        if (Scenario.byId(id).requiresHeights() && !"heights".equalsIgnoreCase(System.getProperty("alexai.play.mapset"))) {
            context.getSource().sendFailure(Component.literal("Start runPlay with -Pmapset=heights"));
            return 0;
        }
        play.scenario(player, id);
        context.getSource().sendSuccess(() -> Component.literal("Scenario series: " + id), false);
        return 1;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> kitCommand() {
        var kit = Commands.literal("kit").executes(context -> kit(context, PlaySetup.DEFAULT_KIT));
        for (String name : PlaySetup.kits()) {
            kit.then(Commands.literal(name).executes(context -> kit(context, name)));
        }
        return kit;
    }

    private static int kit(CommandContext<CommandSourceStack> context, String name) {
        ServerPlayer player = context.getSource().getPlayer();
        if (player == null) {
            context.getSource().sendFailure(Component.literal("Only a player can take a kit"));
            return 0;
        }
        if (play == null) {
            context.getSource().sendFailure(Component.literal("This server is not in play mode"));
            return 0;
        }
        play.kit(player, name);
        return 1;
    }

    private static int fight(CommandContext<CommandSourceStack> context, String spec) {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("Only a player can start a fight"));
            return 0;
        }
        if (play == null) {
            source.sendFailure(Component.literal("This server is not in play mode (start with -Palexai.tournament=play)"));
            return 0;
        }
        try {
            play.fight(player, spec);
            return 1;
        } catch (RuntimeException e) {
            source.sendFailure(Component.literal(e.getMessage() + ". Profiles: " + String.join(", ", PlaySetup.specs())));
            return 0;
        }
    }

    private static int clearFights(CommandContext<CommandSourceStack> context) {
        if (play == null) {
            context.getSource().sendFailure(Component.literal("This server is not in play mode"));
            return 0;
        }
        play.clear();
        context.getSource().sendSuccess(() -> Component.literal("Cleared spawned opponents"), false);
        return 1;
    }

    private static int startHuman(CommandContext<CommandSourceStack> context, String label) {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("Only a player can start a duel"));
            return 0;
        }
        if (human != null) {
            source.sendFailure(Component.literal("A duel is already running"));
            return 0;
        }
        if (series != null) {
            source.sendFailure(Component.literal("A live series is already running"));
            return 0;
        }
        RangerProfile profile = BLIND.get(label);
        if (profile == null) {
            source.sendFailure(Component.literal("Unknown label"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        Vec3 direction = player.getViewVector(1.0F).horizontal().normalize();
        BlockPos pos = BlockPos.containing(player.getX() + direction.x * 12, player.getY(), player.getZ() + direction.z * 12);
        Ranger mob = AlexAI.RANGER.get().spawn(level, pos, EntitySpawnReason.COMMAND);
        if (mob == null) {
            source.sendFailure(Component.literal("No room to spawn the ranger"));
            return 0;
        }
        mob.setProfile(profile);
        mob.setBout(0);
        mob.setHomeTo(player.blockPosition(), 40);
        mob.setPersistenceRequired();
        mob.setCustomName(Component.literal("Ranger " + label).withStyle(net.minecraft.ChatFormatting.AQUA));
        mob.setCustomNameVisible(true);
        face(mob, player);
        writeMapping();
        human = new HumanSession(level, player, mob, label, root());
        source.sendSuccess(() -> Component.literal("Ranger " + label + " engaged. /alexai duel stop to end."), false);
        return 1;
    }

    private static int stopHuman(CommandContext<CommandSourceStack> context) {
        if (human == null) {
            context.getSource().sendFailure(Component.literal("No duel is running"));
            return 0;
        }
        human.stop("stopped");
        human = null;
        context.getSource().sendSuccess(() -> Component.literal("Duel stopped and recorded"), false);
        return 1;
    }

    private static int startSeries(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        if (runner != null) {
            source.sendFailure(Component.literal("Wait for the tournament run to finish"));
            return 0;
        }
        if (human != null || series != null) {
            source.sendFailure(Component.literal("A duel or series is already running"));
            return 0;
        }
        series = new Series(source.getLevel(), player, root());
        series.start();
        return 1;
    }

    private static int nextSeries(CommandContext<CommandSourceStack> context) {
        if (series == null) {
            context.getSource().sendFailure(Component.literal("No live series is running"));
            return 0;
        }
        series.next();
        if (series.finished()) series = null;
        return 1;
    }

    private static int stopSeries(CommandContext<CommandSourceStack> context) {
        if (series == null) {
            context.getSource().sendFailure(Component.literal("No live series is running"));
            return 0;
        }
        series.stop();
        series = null;
        return 1;
    }

    private static void writeMapping() {
        Path map = root().resolve("human-label-map.json");
        try {
            Files.createDirectories(map.getParent());
            Files.writeString(map, "{\"A\":\"" + BLIND.get("A").id() + "\",\"B\":\"" + BLIND.get("B").id() + "\"}\n",
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.out.println("[alexai-tournament] could not write label map: " + e);
        }
    }

    private static void face(LivingEntity from, LivingEntity to) {
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        from.setYRot(yaw);
        from.setYHeadRot(yaw);
        from.setYBodyRot(yaw);
    }
}
