package dev.alex.mobai.ai;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.alex.mobai.ai.SpatialIndex.Resource;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Bounded personal observations, including unsuccessful trips and recurring encounters. */
public final class FieldNotes {
    public record Site(BlockPos pos, Resource kind, long seen, long retryAfter, int failures) {
        static final Codec<Site> CODEC = RecordCodecBuilder.create(b -> b.group(
                BlockPos.CODEC.fieldOf("pos").forGetter(Site::pos),
                Codec.STRING.xmap(Resource::valueOf, Resource::name).fieldOf("kind").forGetter(Site::kind),
                Codec.LONG.fieldOf("seen").forGetter(Site::seen),
                Codec.LONG.fieldOf("retry").forGetter(Site::retryAfter),
                Codec.INT.fieldOf("failures").forGetter(Site::failures)
        ).apply(b, Site::new));
    }

    private record Sighting(BlockPos cell, long time, int visits) {
        static final Codec<Sighting> CODEC = RecordCodecBuilder.create(b -> b.group(
                BlockPos.CODEC.fieldOf("cell").forGetter(Sighting::cell),
                Codec.LONG.fieldOf("time").forGetter(Sighting::time),
                Codec.INT.fieldOf("visits").forGetter(Sighting::visits)
        ).apply(b, Sighting::new));
    }

    private final LinkedHashMap<BlockPos, Site> sites = new LinkedHashMap<>();
    private final LinkedHashMap<BlockPos, Sighting> encounters = new LinkedHashMap<>();

    public Collection<Site> sites() { return sites.values(); }
    public void forget(BlockPos pos) { sites.remove(pos); }

    public void observe(BlockPos pos, Resource kind, long now) {
        Site prior = sites.remove(pos);
        if (kind == null) return;
        if (prior != null && prior.kind != kind) prior = null;
        sites.put(pos, new Site(pos, kind, now, prior == null ? 0 : prior.retryAfter, prior == null ? 0 : prior.failures));
        if (sites.size() > 64) sites.pollFirstEntry();
    }

    public void failed(BlockPos pos, long now) {
        sites.computeIfPresent(pos, (_, old) -> {
            int failures = Math.min(5, old.failures + 1);
            return new Site(pos, old.kind, old.seen, now + 60L * failures, failures);
        });
    }

    public void encounter(BlockPos pos, long now) {
        BlockPos cell = SpatialIndex.cell(pos);
        Sighting prior = encounters.remove(cell);
        // Continuous visibility counts as one encounter, not one visit per sensor tick.
        int visits = prior == null ? 1 : Math.min(5, prior.visits + (now - prior.time > 200 ? 1 : 0));
        encounters.put(cell, new Sighting(cell, now, visits));
        if (encounters.size() > 24) encounters.pollFirstEntry();
    }

    public double risk(BlockPos pos, long now) {
        Sighting seen = encounters.get(SpatialIndex.cell(pos));
        return seen == null ? 0 : 0.1 * seen.visits * Math.max(0, 1 - (now - seen.time) / 24000.0);
    }

    public void save(ValueOutput out) {
        out.store("Sites", Site.CODEC.listOf(), List.copyOf(sites.values()));
        out.store("Encounters", Sighting.CODEC.listOf(), List.copyOf(encounters.values()));
    }

    public void load(ValueInput in) {
        sites.clear();
        encounters.clear();
        in.read("Sites", Site.CODEC.listOf()).orElse(List.of()).stream().limit(64).forEach(s -> sites.put(s.pos, s));
        in.read("Encounters", Sighting.CODEC.listOf()).orElse(List.of()).stream().limit(24).forEach(s -> encounters.put(s.cell, s));
    }
}
