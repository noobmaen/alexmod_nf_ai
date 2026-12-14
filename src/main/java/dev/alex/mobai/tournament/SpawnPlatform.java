package dev.alex.mobai.tournament;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * One spawn platform's geometry. Local coordinates use +u along the outer
 * staircase and +v across it, centred on the spawn block. Every variant keeps
 * the same 5x5 inner stair core so movement and the stair-rush benchmarks work
 * on all shapes.
 */
public record SpawnPlatform(Shape shape, int width, int depth, int rise, Rail rail,
                            int overhang, int stairDx, int stairDz, Vec3 spawn) {
    public enum Shape { SQUARE, RECT, CROSS, OCTAGON }
    public enum Rail { PARAPET, CRENEL, OPEN }

    public int halfWidth() { return width / 2; }
    public int halfDepth() { return depth / 2; }

    /** Number of block layers between the deck top and the outer stair foot. */
    public int steps() { return Math.max(1, rise - 1); }

    public int floorY() { return (int) Math.round(spawn.y) - rise; }

    public BlockPos centerBlock() {
        return new BlockPos((int) Math.floor(spawn.x), (int) Math.round(spawn.y), (int) Math.floor(spawn.z));
    }

    public int supportU() { return halfWidth() - overhang; }
    public int supportV() { return halfDepth() - overhang; }

    public boolean inDeck(int u, int v) {
        int hu = halfWidth(), hv = halfDepth();
        if (Math.abs(u) > hu || Math.abs(v) > hv) return false;
        return switch (shape) {
            case SQUARE, RECT -> true;
            case CROSS -> Math.abs(u) <= 2 || Math.abs(v) <= 2;
            case OCTAGON -> Math.abs(u) + Math.abs(v) <= hu + hv - 2;
        };
    }

    public boolean onSupport(int u, int v) {
        if (!inDeck(u, v) || Math.abs(u) <= 2 && Math.abs(v) <= 2) return false;
        int su = supportU(), sv = supportV();
        return Math.abs(u) == su && Math.abs(v) <= sv
                || Math.abs(v) == sv && Math.abs(u) <= su;
    }

    public boolean stairGap(int u, int v) {
        return u == halfWidth() && (v == 0 || v == 1) && inDeck(u, v);
    }

    /** A world block cell at local (u, v) and absolute feet/block height y. */
    public BlockPos cell(int u, int v, int y) {
        int cx = (int) Math.floor(spawn.x);
        int cz = (int) Math.floor(spawn.z);
        return new BlockPos(cx + u * stairDx - v * stairDz, y, cz + u * stairDz + v * stairDx);
    }

    /** A world point at local block offsets (u, v) with vertical offset from spawn feet. */
    public Vec3 local(double u, double v, double yOffset) {
        return new Vec3(spawn.x + u * stairDx - v * stairDz,
                spawn.y + yOffset, spawn.z + u * stairDz + v * stairDx);
    }

    /** Convert a world position back into local deck coordinates. */
    public double[] toLocal(Vec3 point) {
        double dx = point.x - spawn.x, dz = point.z - spawn.z;
        return new double[]{dx * stairDx + dz * stairDz, -dx * stairDz + dz * stairDx};
    }

    /** Horizontal reach of the outer stairs and landing plus a one-block margin. */
    public int clearRadius() {
        return Math.max(halfWidth(), halfDepth()) + rise + 2;
    }

    public String kind() {
        String prefix = switch (shape) {
            case SQUARE -> "sq";
            case RECT -> "rect";
            case CROSS -> "cross";
            case OCTAGON -> "oct";
        };
        return prefix + width + "x" + depth + "-r" + rise + "-"
                + rail.name().toLowerCase(Locale.ROOT) + "-oh" + overhang;
    }

    public String stairLabel() {
        if (stairDx > 0) return "E";
        if (stairDx < 0) return "W";
        if (stairDz > 0) return "S";
        return "N";
    }

    /** Descriptive label including the platform's position inside its arena. */
    public String label(BlockPos arenaMin) {
        int x = centerBlock().getX() - arenaMin.getX();
        int z = centerBlock().getZ() - arenaMin.getZ();
        return kind() + "@" + x + "," + z + stairLabel();
    }

    @Override public String toString() {
        return kind() + " " + width + "x" + depth + " rise=" + rise + " rail=" + rail
                + " overhang=" + overhang + " stair=" + stairLabel();
    }
}
