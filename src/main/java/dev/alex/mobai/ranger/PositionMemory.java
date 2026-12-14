package dev.alex.mobai.ranger;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/**
 * Remembers where this ranger actually exposed itself and what that exposure
 * cost. A "spot" is a small horizontal neighbourhood, not one block: moving a
 * few centimetres along a wall does not produce a new opening to the opponent.
 *
 * <p>The entry point is a fired arrow during a peek. If an incoming arrow lands
 * within a short window after that, the spot is punished. Repeated, unanswered
 * appearances at the same spot then mark it compromised. The ranger does not
 * need to know where the opponent is aiming; it only needs the exchange that
 * already happened.
 */
final class PositionMemory {
    private static final int CAPACITY = 24;
    private static final double RADIUS = 0.8;
    private static final double RADIUS_SQR = RADIUS * RADIUS;
    /** A spot used again inside this window continues the same streak. */
    private static final int SESSION_GAP = 140;
    /** A hit this soon after a release is attributable to that exposure. */
    private static final int PUNISH_WINDOW = 40;
    /** How long a detected 'punished' spot changes meal timing. */
    private static final int FRESH_PUNISH = 100;

    private static final class Spot {
        final Vec3 feet;
        int lastTick;
        int appearances;
        int releases;
        int hitsDealt;
        int punished;
        int punishedTick = -1000;
        int streak;

        Spot(Vec3 feet, int tick) {
            this.feet = feet;
            this.lastTick = tick;
        }
    }

    private final List<Spot> spots = new ArrayList<>();
    private int forcedUntil;
    private int lastPunishTick = -1000;

    // Tournament and play telemetry. Never read by the AI.
    int repeatAppearances;
    int maxStreak;
    int punishedRepeeks;
    int punishedTotal;
    int relocations;
    int relocationFailures;
    int relocationWanted;

    void reset() {
        spots.clear();
        forcedUntil = 0;
        lastPunishTick = -1000;
        repeatAppearances = 0;
        maxStreak = 0;
        punishedRepeeks = 0;
        punishedTotal = 0;
        relocations = 0;
        relocationFailures = 0;
        relocationWanted = 0;
    }

    /** Record an exposure even when no arrow was released from it. */
    void recordAppearance(Vec3 feet, int now) {
        Spot spot = nearest(feet, now);
        if (spot != null) {
            spot.appearances++;
            spot.streak++;
            spot.lastTick = now;
            repeatAppearances++;
            maxStreak = Math.max(maxStreak, spot.streak);
            if (spot.punished > 0) punishedRepeeks++;
        } else {
            spot = new Spot(feet, now);
            spot.appearances = 1;
            spot.streak = 1;
            spots.add(spot);
            if (spots.size() > CAPACITY) spots.remove(0);
            maxStreak = Math.max(maxStreak, 1);
        }
    }

    /** Record the instant of exposure, normally the tick an arrow is released. */
    void recordRelease(Vec3 feet, int now) {
        Spot spot = nearest(feet, now);
        if (spot == null || now - spot.lastTick > 14) {
            // A shot from a spot that was not registered as a peek still counts.
            recordAppearance(feet, now);
            spot = nearest(feet, now);
        }
        if (spot != null) spot.releases++;
    }

    void recordHitDealt(int now) {
        Spot spot = recent(now, PUNISH_WINDOW * 2);
        if (spot != null) spot.hitsDealt++;
    }

    /** Damage arriving soon after an exposure points at that exposure. */
    void recordHitTaken(int now) {
        Spot spot = recent(now, PUNISH_WINDOW);
        if (spot == null) return;
        spot.punished++;
        spot.punishedTick = now;
        spot.streak = 0;
        punishedTotal++;
        lastPunishTick = now;
    }

    /**
     * The first punished peek is enough to avoid repeating that exact opening.
     * A spot that also produced a hit of its own is earning its exposure, so it
     * is not treated as compromised by a single return.
     */
    boolean punishedSpot(Vec3 peek, int now) {
        Spot spot = nearest(peek, now);
        if (spot == null || spot.punished == 0 || spot.hitsDealt > 0) return false;
        return now - spot.punishedTick <= FRESH_PUNISH;
    }

    /**
     * A spot is compromised when the opponent has already answered it at least
     * once and the ranger keeps returning. One punished exchange is not enough:
     * a human can land a lucky shot. Two punished visits, or a long unanswered
     * series after a hit, are.
     */
    boolean shouldRelocate(Vec3 peek, int now) {
        Spot spot = nearest(peek, now);
        if (spot == null) return false;
        if (spot.punished >= 2) return true;
        if (spot.punished >= 1 && spot.streak >= 2 && spot.hitsDealt == 0) return true;
        return spot.punished >= 1 && spot.releases >= 4 && spot.hitsDealt == 0;
    }

    boolean punishedRecently(int now) {
        return now - lastPunishTick <= FRESH_PUNISH;
    }

    void relocated() {
        relocations++;
        // A new post earns a clean slate for that spot, not for the fight.
        forcedUntil = 0;
    }

    void relocationWanted() {
        relocationWanted++;
    }

    void relocationFailed() {
        relocationFailures++;
    }

    void beginDynamic(int now, int ticks) {
        forcedUntil = Math.max(forcedUntil, now + ticks);
    }

    boolean dynamic(int now) {
        return now < forcedUntil;
    }

    int uniqueSpots() {
        return spots.size();
    }

    private Spot nearest(Vec3 feet, int now) {
        Spot best = null;
        double score = RADIUS_SQR;
        for (Spot spot : spots) {
            double distance = spot.feet.distanceToSqr(feet);
            boolean continuing = now - spot.lastTick <= SESSION_GAP;
            // A far-away revisit in time still counts if it is almost the same point.
            if (distance <= score && (continuing || distance < 0.04)) {
                score = distance;
                best = spot;
            }
        }
        return best;
    }

    private Spot recent(int now, int ticks) {
        Spot best = null;
        int latest = Integer.MIN_VALUE;
        for (Spot spot : spots) {
            if (now - spot.lastTick <= ticks && spot.lastTick > latest) {
                latest = spot.lastTick;
                best = spot;
            }
        }
        return best;
    }
}
