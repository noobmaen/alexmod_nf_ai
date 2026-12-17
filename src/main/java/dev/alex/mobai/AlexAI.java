package dev.alex.mobai;

import dev.alex.mobai.melee.Melee;
import dev.alex.mobai.melee.MeleeTests;
import dev.alex.mobai.ranger.Ranger;
import dev.alex.mobai.ranger.RangerTests;
import dev.alex.mobai.tournament.Tournament;
import dev.alex.mobai.tournament.TournamentTests;
import dev.alex.mobai.worker.SurveySensor;
import dev.alex.mobai.worker.Worker;
import dev.alex.mobai.worker.WorkerTests;
import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.DispenseBehaviorIds;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.sensing.SensorType;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.SpawnEggItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(AlexAI.ID)
public final class AlexAI {
    public static final String ID = "alexai";
    private static final DeferredRegister.Entities ENTITIES = DeferredRegister.createEntities(ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister<SensorType<?>> SENSORS = DeferredRegister.create(Registries.SENSOR_TYPE, ID);
    private static final DeferredRegister<MemoryModuleType<?>> MEMORIES = DeferredRegister.create(Registries.MEMORY_MODULE_TYPE, ID);

    public static final DeferredHolder<EntityType<?>, EntityType<Worker>> WORKER = ENTITIES.registerEntityType(
            "worker", Worker::new, MobCategory.CREATURE, builder -> builder.sized(0.6F, 1.8F).eyeHeight(1.62F));
    public static final DeferredHolder<EntityType<?>, EntityType<Ranger>> RANGER = ENTITIES.registerEntityType(
            "ranger", Ranger::new, MobCategory.MONSTER, builder -> builder.sized(0.6F, 1.8F).eyeHeight(1.62F)
                    .notInPeaceful().clientTrackingRange(10).updateInterval(2));
    public static final DeferredHolder<EntityType<?>, EntityType<Melee>> MELEE = ENTITIES.registerEntityType(
            "melee", Melee::new, MobCategory.MONSTER, builder -> builder.sized(0.6F, 1.8F).eyeHeight(1.62F)
                    .notInPeaceful().clientTrackingRange(10).updateInterval(2));
    private static final Supplier<SpawnEggItem> EGG = ITEMS.registerItem("worker_spawn_egg", SpawnEggItem::new,
            props -> props.spawns(WORKER.get()).dispensed(DispenseBehaviorIds.SPAWN_EGG));
    private static final Supplier<SpawnEggItem> RANGER_EGG = ITEMS.registerItem("ranger_spawn_egg", SpawnEggItem::new,
            props -> props.spawns(RANGER.get()).dispensed(DispenseBehaviorIds.SPAWN_EGG));
    private static final Supplier<SpawnEggItem> MELEE_EGG = ITEMS.registerItem("melee_spawn_egg", SpawnEggItem::new,
            props -> props.spawns(MELEE.get()).dispensed(DispenseBehaviorIds.SPAWN_EGG));
    public static final Supplier<SensorType<SurveySensor>> SURVEY = SENSORS.register("survey", () -> new SensorType<>(SurveySensor::new));
    public static final Supplier<MemoryModuleType<BlockPos>> NOISE = MEMORIES.register("noise", () -> new MemoryModuleType<>(Optional.empty()));

    public AlexAI(IEventBus bus) {
        ENTITIES.register(bus);
        ITEMS.register(bus);
        SENSORS.register(bus);
        MEMORIES.register(bus);
        WorkerTests.register(bus);
        RangerTests.register(bus);
        MeleeTests.register(bus);
        TournamentTests.register(bus);
        Tournament.register();
        bus.addListener((EntityAttributeCreationEvent event) -> {
            event.put(WORKER.get(), Worker.attributes().build());
            event.put(RANGER.get(), Ranger.attributes().build());
            event.put(MELEE.get(), Melee.attributes().build());
        });
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
                event.accept(EGG.get());
                event.accept(RANGER_EGG.get());
                event.accept(MELEE_EGG.get());
            }
        });
    }
}
