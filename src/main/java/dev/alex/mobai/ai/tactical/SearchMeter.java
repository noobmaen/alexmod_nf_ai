package dev.alex.mobai.ai.tactical;

/** Observer-only counters for bounded tactical searches. Never read by the AI.
 * A snapshot is taken around one top-level search on the server thread. */
public final class SearchMeter {
    public static long calls, nodes, rays, refusals, pathStarts;

    private SearchMeter() {}

    public static long[] snapshot() {
        return new long[]{calls, nodes, rays, refusals, pathStarts};
    }

    public static long[] delta(long[] before) {
        return new long[]{calls - before[0], nodes - before[1], rays - before[2],
                refusals - before[3], pathStarts - before[4]};
    }
}
