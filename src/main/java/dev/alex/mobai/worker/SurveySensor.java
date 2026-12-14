package dev.alex.mobai.worker;

import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.SpatialIndex.Resource;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.Sensor;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

public final class SurveySensor extends Sensor<Worker> {
    private int cursor;

    public SurveySensor() { super(5); }

    @Override
    public Set<MemoryModuleType<?>> requires() {
        return Set.of(MemoryModuleType.NEAREST_LIVING_ENTITIES, MemoryModuleType.DANGER_DETECTED_RECENTLY,
                MemoryModuleType.ATTACK_TARGET, AlexAI.NOISE.get());
    }

    @Override
    protected void doTick(ServerLevel level, Worker mob) {
        long now = level.getGameTime();
        List<Vec3> dangers = new ArrayList<>();
        int checks = 0;
        // Vanilla's list is proximity sorted, but includes hidden entities. Only record verified snapshots.
        for (LivingEntity other : mob.getBrain().getMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES).orElse(List.of())) {
            if (!other.isAlive() || other.level() != level || other.isSpectator()
                    || !(other instanceof Enemy || other instanceof Player player && !player.isCreative())) continue;
            Vec3 delta = other.getEyePosition().subtract(mob.getEyePosition());
            if (delta.lengthSqr() > 144 || (delta.lengthSqr() > 9 && mob.getLookAngle().dot(delta.normalize()) < 0.25)) continue;
            if (++checks > 8) break;
            if (!isEntityTargetable(level, mob, other)) continue;
            dangers.add(other.getEyePosition());
            if (other instanceof Player) mob.notes.encounter(other.blockPosition(), now);
        }
        if (!dangers.isEmpty()) {
            mob.threats = List.copyOf(dangers);
            mob.getBrain().setMemoryWithExpiry(MemoryModuleType.DANGER_DETECTED_RECENTLY, true, 60);
        }

        // Sweep 5 x 3 x 5 cells over multiple updates, starting with the mob's own elevation.
        SpatialIndex index = SpatialIndex.of(level);
        BlockPos center = SpatialIndex.cell(mob.blockPosition());
        int rays = 0;
        for (int i = 0; i < 5; i++) {
            int n = (cursor++ % 75 + 12) % 75;
            int y = switch (n / 25) { case 0 -> 0; case 1 -> -4; default -> 4; };
            BlockPos origin = center.offset((n % 5 - 2) * 4, y, (n / 5 % 5 - 2) * 4);
            for (BlockPos pos : index.candidates(level, origin)) {
                if (!mob.isWithinHome(pos) || pos.distToCenterSqr(mob.position()) > 100) continue;
                Resource resource = Resource.identify(level.getBlockState(pos));
                if (resource == Resource.STONE && (pos.getY() < mob.getHomePosition().getY()
                        || !level.getBlockState(pos.above()).isAir())) continue;
                if (++rays > 10) return;
                if (PositionQuery.visible(level, mob, mob.getEyePosition(), pos)) mob.notes.observe(pos, resource, now);
            }
        }
    }
}
