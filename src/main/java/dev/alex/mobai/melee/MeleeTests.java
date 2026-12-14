package dev.alex.mobai.melee;

import com.mojang.authlib.GameProfile;
import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ranger.Ranger;
import dev.alex.mobai.ranger.RangerProfile;
import java.util.HashSet;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MeleeTests {
    public static void register(IEventBus bus) {
        DeferredRegister<Consumer<GameTestHelper>> tests = DeferredRegister.create(Registries.TEST_FUNCTION, AlexAI.ID);
        tests.register("melee", () -> MeleeTests::melee);
        tests.register("duel", () -> MeleeTests::duel);
        tests.register("blind_start", () -> MeleeTests::blindStart);
        tests.register("melee_edge", () -> MeleeTests::edge);
        tests.register(bus);
    }

    private static FakePlayer opponent(GameTestHelper test, Vec3 start) {
        var level = test.getLevel();
        FakePlayer player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "melee-test"));
        player.setPermanentlyInvulnerable(false);
        player.setGameMode(GameType.SURVIVAL);
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(80);
        player.setHealth(80);
        player.connection.markClientLoaded();
        player.snapTo(test.absoluteVec(start));
        level.addNewPlayer(player);
        return player;
    }

    private static void melee(GameTestHelper test) {
        Melee melee = test.spawn(AlexAI.MELEE.get(), 4, 1, 4);
        FakePlayer player = opponent(test, new Vec3(4.5, 1, 16.5));
        boolean[] jumped = {false};
        boolean[] damaged = {false};
        test.onEachTick(() -> {
            int tick = (int) test.getTick();
            if (melee.isSprinting() && melee.getDeltaMovement().y > 0.2) jumped[0] = true;
            if (player.getHealth() < player.getMaxHealth()) damaged[0] = true;
            if (tick == 20) test.assertTrue(melee.getTarget() == player, "Melee did not acquire a player");
            if (tick == 240) {
                test.assertTrue(damaged[0], "Melee never landed a hit");
                test.assertTrue(jumped[0], "Melee never sprint-jumped");
                test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
                melee.discard();
                test.succeed();
            }
        });
    }

    /** A straight line is open, but the duelist should approach via more than one trunk. */
    private static void edge(GameTestHelper test) {
        BlockPos[] posts = {new BlockPos(12, 1, 12), new BlockPos(19, 1, 14), new BlockPos(26, 1, 12)};
        for (BlockPos post : posts) {
            for (int dy = 0; dy < 4; dy++) test.setBlock(post.above(dy), Blocks.OAK_LOG);
        }
        Melee melee = test.spawn(AlexAI.MELEE.get(), 6, 1, 10);
        melee.setProfile(MeleeProfile.EDGE);
        FakePlayer player = opponent(test, new Vec3(36.5, 1, 10.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        player.startUsingItem(InteractionHand.MAIN_HAND);
        var visited = new HashSet<BlockPos>();
        test.onEachTick(() -> {
            for (BlockPos post : posts) {
                BlockPos world = test.absolutePos(post);
                if (!melee.isSprinting() && world.distToCenterSqr(melee.position()) < 4
                        && CoverMemory.hides(CoverMemory.column(test.getLevel(), world),
                        player.getEyePosition(), melee.getBoundingBox())) visited.add(post);
            }
            if (test.getTick() != 220) return;
            test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            melee.discard();
            test.assertTrue(visited.size() >= 2 && melee.edgesPassed >= 2,
                    "Expected successive covered slides: " + visited + ", exits: " + melee.edgesPassed);
            test.assertTrue(player.getHealth() < 80, "Slid around cover but never closed into melee");
            test.succeed();
        });
    }

    /** Neither duelist can have a last sighting when a wall blocks both spawns. */
    private static void blindStart(GameTestHelper test) {
        for (int z = 9; z <= 15; z++) {
            for (int y = 1; y <= 4; y++) test.setBlock(23, y, z, Blocks.STONE);
        }
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 6, 1, 12);
        ranger.setProfile(RangerProfile.PLANNER_GLOBAL);
        Melee melee = test.spawn(AlexAI.MELEE.get(), 48, 1, 12);
        ranger.setBout(78);
        melee.setBout(78);
        BlockPos center = test.absolutePos(new BlockPos(27, 1, 12));
        ranger.setHomeTo(center, 40);
        melee.setHomeTo(center, 40);
        Vec3 startA = ranger.position();
        Vec3 startB = melee.position();
        test.assertTrue(!ranger.hasLineOfSight(melee), "Expected an obstructed opening");
        test.onEachTick(() -> {
            if (test.getTick() == 5) test.assertTrue(ranger.getTarget() == null && melee.getTarget() == null,
                    "Acquired an opponent before finding a view");
            if (ranger.getTarget() == melee && melee.getTarget() == ranger) {
                test.assertTrue(ranger.distanceToSqr(startA) > 1 && melee.distanceToSqr(startB) > 1,
                        "A duelist waited at spawn for the other to find it");
                ranger.discard();
                melee.discard();
                test.succeed();
            }
        });
    }

    private static void duel(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 6, 1, 12);
        Melee melee = test.spawn(AlexAI.MELEE.get(), 22, 1, 12);
        ranger.setBout(77);
        melee.setBout(77);
        BlockPos center = test.absolutePos(new BlockPos(14, 1, 12));
        ranger.setHomeTo(center, 40);
        melee.setHomeTo(center, 40);
        boolean[] damaged = {false};
        test.onEachTick(() -> {
            int tick = (int) test.getTick();
            if (ranger.getHealth() < ranger.getMaxHealth() || melee.getHealth() < melee.getMaxHealth()) damaged[0] = true;
            if (tick == 20) {
                test.assertTrue(ranger.getTarget() == melee, "Ranger did not target the melee bout opponent");
                test.assertTrue(melee.getTarget() == ranger, "Melee did not target the ranger bout opponent");
            }
            if (tick == 320) {
                test.assertTrue(damaged[0], "Neither side dealt damage");
                ranger.discard();
                melee.discard();
                test.succeed();
            }
        });
    }
}
