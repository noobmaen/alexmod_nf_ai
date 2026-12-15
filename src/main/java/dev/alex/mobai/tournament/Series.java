package dev.alex.mobai.tournament;

import dev.alex.mobai.AlexAI;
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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * A blinded live series: every legitimate ranger variant at least twice, and the
 * named strong variants twice more. Labels are shuffled once per series.
 */
final class Series {
    private static final String STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());
    private static final int BOARD_WIDTH = 28;
    private final ServerLevel level;
    private final ServerPlayer player;
    private final Path dir;
    private final List<String> labels = new ArrayList<>();
    private final Map<String, RangerProfile> profiles = new LinkedHashMap<>();
    private final BufferedWriter out;
    private int index = -1;
    private HumanSession current;
    private boolean finished;
    private int playerWins;
    private int rangerWins;
    private int stopped;

    Series(ServerLevel level, ServerPlayer player, Path root) {
        this.level = level;
        this.player = player;
        this.dir = root.resolve("live-" + STAMP);
        try {
            Files.createDirectories(dir);
            this.out = Files.newBufferedWriter(dir.resolve("series.jsonl"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void start() {
        List<RangerProfile> pool = new ArrayList<>();
        for (String id : System.getProperty("alexai.tournament.series",
                "legacy,legacy_aim,evasive,guard,guard_mutual,guard_shelter,kiter,kiter_search,kiter_shelter,orbit,"
                        + "kiter_evade,kiter_press,kiter_jink,kiter_weave,kiter_duel,kiter_finish,utility,planner,planner_tempo,planner_global,hybrid,"
                        + "edge_peek,edge_rotate,edge_rotate_sweep,edge_rotate_bound,edge_rotate_tenacious,"
                        + RangerProfile.DEFAULT.id()).split(",")) {
            RangerProfile profile = RangerProfile.byId(id.trim());
            if (!profile.referenceOnly() && !pool.contains(profile)) pool.add(profile);
        }
        List<String> strong = java.util.Arrays.stream(
                System.getProperty("alexai.tournament.strong", "planner_tempo,planner,utility," + RangerProfile.DEFAULT.id()).split(","))
                .map(String::trim).toList();
        List<RangerProfile> order = new ArrayList<>();
        for (RangerProfile profile : pool) {
            order.add(profile);
            order.add(profile);
            if (strong.contains(profile.id())) {
                order.add(profile);
                order.add(profile);
            }
        }
        Collections.shuffle(order, new Random(System.nanoTime()));
        for (RangerProfile profile : order) {
            String label = label(labels.size());
            labels.add(label);
            profiles.put(label, profile);
        }
        writeMapping();
        System.out.println("[alexai-tournament] live series " + order.size() + " matches -> " + dir);
        next();
    }

    void tick() {
        if (current != null) current.tick();
    }

    void next() {
        if (finished) return;
        if (current != null) {
            String result = current.result();
            current.stop(result);
            record(labels.get(index), result);
            current = null;
        }
        index++;
        if (index >= labels.size()) {
            finish();
            return;
        }
        spawn();
    }

    void stop() {
        if (current != null) {
            String result = current.result();
            current.stop(result);
            record(labels.get(index), result);
            current = null;
        }
        finish();
    }

    boolean finished() {
        return finished;
    }

    private void spawn() {
        String label = labels.get(index);
        RangerProfile profile = profiles.get(label);
        Vec3 direction = player.getViewVector(1.0F).horizontal().normalize();
        BlockPos base = BlockPos.containing(player.position().add(direction.scale(18)));
        BlockPos pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, base);
        Ranger mob = AlexAI.RANGER.get().spawn(level, pos, EntitySpawnReason.COMMAND);
        if (mob == null) {
            pos = BlockPos.containing(player.position().add(direction.scale(12)));
            mob = AlexAI.RANGER.get().spawn(level, pos, EntitySpawnReason.COMMAND);
        }
        if (mob == null) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("Could not spawn the next ranger."));
            finish();
            return;
        }
        mob.setProfile(profile);
        mob.setBout(0);
        mob.setHomeTo(player.blockPosition(), 40);
        mob.setPersistenceRequired();
        mob.setHealth(mob.getMaxHealth());
        mob.setTarget(player);
        mob.setCustomName(Component.literal("Ranger " + label).withStyle(ChatFormatting.AQUA));
        mob.setCustomNameVisible(true);
        face(mob);
        current = new HumanSession(level, player, mob, label, dir.resolve(String.format(Locale.ROOT, "match-%02d", index + 1)));
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                "Match " + (index + 1) + "/" + labels.size() + ": Ranger " + label
                        + ". /alexai series next when the fight is over."));
        updateBoard();
    }

    private void face(Ranger mob) {
        double dx = player.getX() - mob.getX();
        double dz = player.getZ() - mob.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        mob.setYRot(yaw);
        mob.setYHeadRot(yaw);
        mob.setYBodyRot(yaw);
    }

    private void record(String label, String result) {
        RangerProfile profile = profiles.get(label);
        if (result.equals("player")) playerWins++;
        else if (result.equals("ranger")) rangerWins++;
        else stopped++;
        try {
            out.write(String.format(Locale.ROOT,
                    "{\"match\":%d,\"label\":\"%s\",\"profile\":\"%s\",\"result\":\"%s\"}\n",
                    index + 1, label, profile.id(), result));
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        updateBoard();
    }

    private void updateBoard() {
        List<TournamentBoard.Row> rows = new ArrayList<>();
        int match = Math.min(index + 1, labels.size());
        rows.add(TournamentBoard.Row.stat("Match", match + "/" + labels.size(), ChatFormatting.WHITE));
        rows.add(TournamentBoard.Row.stat("Ranger",
                index >= 0 && index < labels.size() ? labels.get(index) : "-", ChatFormatting.WHITE));
        rows.add(TournamentBoard.Row.empty());
        rows.add(TournamentBoard.Row.stat("Player wins", String.valueOf(playerWins), ChatFormatting.GREEN));
        rows.add(TournamentBoard.Row.stat("Ranger wins", String.valueOf(rangerWins), ChatFormatting.RED));
        rows.add(TournamentBoard.Row.stat("Stopped", String.valueOf(stopped), ChatFormatting.GRAY));
        rows.add(TournamentBoard.Row.stat("Remaining", String.valueOf(Math.max(0, labels.size() - match)),
                ChatFormatting.WHITE));
        TournamentBoard.update(level, Component.literal("AlexAI Live Series")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), rows, BOARD_WIDTH);
    }

    private void finish() {
        finished = true;
        try {
            out.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<TournamentBoard.Row> rows = new ArrayList<>();
        rows.add(TournamentBoard.Row.heading("Series complete"));
        rows.add(TournamentBoard.Row.stat("Player wins", String.valueOf(playerWins), ChatFormatting.GREEN));
        rows.add(TournamentBoard.Row.stat("Ranger wins", String.valueOf(rangerWins), ChatFormatting.RED));
        rows.add(TournamentBoard.Row.stat("Stopped", String.valueOf(stopped), ChatFormatting.GRAY));
        TournamentBoard.update(level, Component.literal("AlexAI Live Series")
                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), rows, BOARD_WIDTH);
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                "Series complete (" + labels.size() + " matches). Mapping: " + dir.resolve("mapping.json")
                        + ". Tell the assistant you are done."));
    }

    private void writeMapping() {
        StringBuilder json = new StringBuilder("{");
        for (int i = 0; i < labels.size(); i++) {
            if (i > 0) json.append(',');
            json.append('"').append(labels.get(i)).append("\":\"")
                    .append(profiles.get(labels.get(i)).id()).append('"');
        }
        json.append("}\n");
        try {
            Files.writeString(dir.resolve("mapping.json"), json.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String label(int index) {
        if (index < 26) return String.valueOf((char) ('A' + index));
        return "A" + (index - 25);
    }
}
