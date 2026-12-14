package dev.alex.mobai.tournament;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ranger.Ranger;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** A live round against a human player, recorded for later comparison. */
final class HumanSession {
    private static final String STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now());
    private static final int MAX_TICKS = 2400;

    private final ServerLevel level;
    private final ServerPlayer player;
    private final Ranger mob;
    private final String label;
    private final Path dir;
    private final BufferedWriter out;
    private final long start;
    private Vec3 last;
    private int samples;
    private int visible;
    private int idle;
    private double distanceSum;
    private boolean finished;

    HumanSession(ServerLevel level, ServerPlayer player, Ranger mob, String label, Path root) {
        this.level = level;
        this.player = player;
        this.mob = mob;
        this.label = label;
        this.dir = root.resolve("human-" + STAMP);
        this.start = level.getGameTime();
        this.last = mob.position();
        try {
            Files.createDirectories(dir);
            this.out = Files.newBufferedWriter(dir.resolve("round-" + label + "-" + start + ".jsonl"), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void tick() {
        if (finished) return;
        long now = level.getGameTime();
        if (mob.isRemoved() || !mob.isAlive()) {
            stop("player");
            return;
        }
        if (player.isRemoved() || !player.isAlive()) {
            stop("ranger");
            return;
        }
        if (now - start >= MAX_TICKS) {
            stop("timeout");
            return;
        }
        if ((now & 1) == 0) {
            Vec3 pos = mob.position();
            boolean sees = PositionQuery.clearSight(level, mob, player.getEyePosition(), mob.getBoundingBox().getCenter());
            boolean moved = pos.distanceToSqr(last) > 4.0E-4;
            samples++;
            if (sees) {
                visible++;
                if (!moved) idle++;
            }
            distanceSum += mob.distanceTo(player);
            try {
                out.write(String.format(Locale.ROOT, "{\"t\":%d,\"mob\":[%.2f,%.2f,%.2f,%.1f],\"player\":[%.2f,%.2f,%.2f,%.1f],\"visible\":%b}\n",
                        now - start, pos.x, pos.y, pos.z, mob.getHealth(),
                        player.getX(), player.getY(), player.getZ(), player.getHealth(), sees));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            last = pos;
        }
    }

    String result() {
        if (mob.isRemoved() || !mob.isAlive()) return "player";
        if (player.isRemoved() || !player.isAlive()) return "ranger";
        return "stopped";
    }

    void stop(String reason) {
        if (finished) return;
        finished = true;
        try {
            out.close();
            String summary = String.format(Locale.ROOT,
                    "{\"label\":\"%s\",\"profile\":\"%s\",\"result\":\"%s\",\"ticks\":%d,\"rangerHealth\":%.1f,"
                            + "\"playerHealth\":%.1f,\"shots\":%d,\"meanDistance\":%.2f,\"visible\":%d,\"idleVisible\":%d}\n",
                    label, mob.profile().id(), reason, level.getGameTime() - start,
                    Math.max(0.0F, mob.getHealth()), Math.max(0.0F, player.getHealth()), mob.arrowsFired,
                    samples == 0 ? 0.0 : distanceSum / samples, visible, idle);
            Files.writeString(dir.resolve("summary.jsonl"), summary, StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            System.out.println("[alexai-tournament] human round " + label + " ended: " + reason + " -> " + dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        mob.discard();
    }

    boolean finished() {
        return finished;
    }

    String label() {
        return label;
    }
}
