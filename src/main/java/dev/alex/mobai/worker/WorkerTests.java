package dev.alex.mobai.worker;

import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ai.SpatialIndex.Resource;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class WorkerTests {
    public static void register(IEventBus bus) {
        DeferredRegister<Consumer<GameTestHelper>> tests = DeferredRegister.create(Registries.TEST_FUNCTION, AlexAI.ID);
        tests.register("mine", () -> WorkerTests::mine);
        tests.register("farm", () -> WorkerTests::farm);
        tests.register("memory", () -> WorkerTests::memory);
        tests.register("interrupt", () -> WorkerTests::interrupt);
        tests.register("sight", () -> WorkerTests::sight);
        tests.register("share", () -> WorkerTests::share);
        tests.register(bus);
    }

    private static void mine(GameTestHelper test) {
        Worker worker = test.spawn(AlexAI.WORKER.get(), 3, 1, 4);
        test.setBlock(3, 1, 2, Blocks.OAK_LOG);
        test.setBlock(4, 1, 2, Blocks.OAK_LOG);
        test.setBlock(5, 1, 4, Blocks.CRAFTING_TABLE);
        test.setBlock(8, 1, 6, Blocks.STONE);
        test.succeedWhen(() -> {
            test.assertTrue(worker.getInventory().countItem(Items.COBBLESTONE) == 1, describe(worker));
            test.assertBlockPresent(Blocks.AIR, 8, 1, 6);
            test.assertTrue(worker.getInventory().countItem(Items.WOODEN_PICKAXE) == 1, "Missing crafted tool");
            test.assertTrue(worker.getInventory().countItem(Items.OAK_PLANKS) == 3, "Incorrect material consumption");
        });
    }

    private static void farm(GameTestHelper test) {
        Worker worker = test.spawn(AlexAI.WORKER.get(), 4, 1, 4);
        worker.hunger = 85;
        worker.getInventory().addItem(new ItemStack(Items.WHEAT_SEEDS, 3));
        test.setBlock(4, 1, 6, Blocks.CRAFTING_TABLE);
        test.setBlock(5, 0, 1, Blocks.WATER);
        for (int x = 4; x <= 6; x++) {
            test.setBlock(x, 0, 2, Blocks.FARMLAND.defaultBlockState().setValue(FarmlandBlock.MOISTURE, 7));
            test.setBlock(x, 1, 2, Blocks.WHEAT.defaultBlockState().setValue(CropBlock.AGE, 7));
        }
        test.succeedWhen(() -> {
            test.assertTrue(worker.hunger < 50, describe(worker));
            for (int x = 4; x <= 6; x++) {
                test.assertBlockPresent(Blocks.WHEAT, x, 1, 2);
                test.assertTrue(test.getBlockState(new BlockPos(x, 1, 2)).getValue(CropBlock.AGE) < 7, "Crop not replanted");
            }
        });
    }

    private static void memory(GameTestHelper test) {
        Worker worker = test.spawn(AlexAI.WORKER.get(), 4, 1, 4);
        worker.setHomeTo(worker.blockPosition(), 16);
        worker.getInventory().addItem(new ItemStack(Items.WHEAT, 2));
        BlockPos table = test.absolutePos(new BlockPos(4, 1, 3));
        worker.notes.observe(table, Resource.TABLE, 1);
        worker.notes.failed(table, 2);
        worker.notes.encounter(table, 3);
        var registries = test.getLevel().registryAccess();
        var out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
        worker.saveWithoutId(out);
        Worker loaded = new Worker(AlexAI.WORKER.get(), test.getLevel());
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, registries, out.buildResult()));
        test.assertTrue(loaded.getInventory().countItem(Items.WHEAT) == 2, "Inventory lost");
        test.assertTrue(loaded.hasHome() && loaded.getHomePosition().equals(worker.blockPosition()), "Home lost");
        test.assertTrue(loaded.notes.sites().stream().anyMatch(s -> s.pos().equals(table) && s.retryAfter() > 2), "Failure lost");
        test.assertTrue(loaded.notes.risk(table, 4) > 0, "Encounter lost");
        test.succeed();
    }

    private static void interrupt(GameTestHelper test) {
        Worker worker = test.spawn(AlexAI.WORKER.get(), 4, 1, 4);
        test.setBlock(4, 1, 5, Blocks.OAK_LOG);
        worker.notes.observe(test.absolutePos(new BlockPos(4, 1, 5)), Resource.OAK, test.getLevel().getGameTime());
        test.runAfterDelay(20, () -> worker.getBrain().setMemoryWithExpiry(MemoryModuleType.DANGER_DETECTED_RECENTLY, true, 80));
        test.runAfterDelay(75, () -> {
            test.assertBlockPresent(Blocks.OAK_LOG, 4, 1, 5);
            test.assertTrue(worker.status.startsWith("Withdrawing"), describe(worker));
        });
        test.succeedWhen(() -> test.assertTrue(worker.getInventory().countItem(Items.OAK_LOG) == 1, describe(worker)));
    }

    private static void sight(GameTestHelper test) {
        Worker worker = test.spawn(AlexAI.WORKER.get(), 5, 1, 5);
        worker.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
        test.spawnWithNoFreeWill(EntityTypes.HUSK, 5, 1, 7);
        test.spawnWithNoFreeWill(EntityTypes.HUSK, 6, 1, 7);
        for (int x = 5; x <= 6; x++) test.setBlock(x, 2, 6, Blocks.BRICKS);
        test.runAfterDelay(35, () -> {
            test.assertTrue(worker.threats.isEmpty(), "Detected mobs through a solid wall");
            for (int x = 5; x <= 6; x++) test.setBlock(x, 2, 6, Blocks.AIR);
        });
        test.succeedWhen(() -> {
            test.assertTrue(test.getTick() > 35 && worker.threats.size() == 2, "Expected two visible threats");
            test.assertTrue(worker.getBrain().hasMemoryValue(MemoryModuleType.DANGER_DETECTED_RECENTLY), "No danger memory");
        });
    }

    private static void share(GameTestHelper test) {
        Worker left = test.spawn(AlexAI.WORKER.get(), 3, 1, 5);
        Worker right = test.spawn(AlexAI.WORKER.get(), 7, 1, 5);
        BlockPos log = new BlockPos(5, 1, 5);
        test.setBlock(log, Blocks.OAK_LOG);
        for (Worker mob : new Worker[]{left, right}) {
            mob.notes.observe(test.absolutePos(log), Resource.OAK, test.getLevel().getGameTime());
        }
        test.runAfterDelay(25, () -> test.assertTrue(left.status.contains("CHOP") != right.status.contains("CHOP"),
                "Two workers should not claim a single log"));
        test.succeedWhen(() -> {
            test.assertBlockPresent(Blocks.AIR, log);
            test.assertTrue(left.getInventory().countItem(Items.OAK_LOG) + right.getInventory().countItem(Items.OAK_LOG) == 1,
                    "Exactly one log should be collected");
        });
    }

    private static String describe(Worker worker) {
        return worker.status + " at " + worker.blockPosition() + " " + worker.getInventory() + " sites: " + worker.notes.sites();
    }
}
