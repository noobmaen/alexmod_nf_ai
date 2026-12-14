package dev.alex.mobai.ranger;

import com.mojang.authlib.GameProfile;
import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.PositionQuery;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class RangerTests {
    public static void register(IEventBus bus) {
        DeferredRegister<Consumer<GameTestHelper>> tests = DeferredRegister.create(Registries.TEST_FUNCTION, AlexAI.ID);
        tests.register("ranger", () -> RangerTests::ranger);
        tests.register("pillar", () -> RangerTests::pillar);
        tests.register("pit", () -> RangerTests::pit);
        tests.register("shelter", () -> RangerTests::shelter);
        tests.register("unseen", () -> RangerTests::unseen);
        tests.register("lure", () -> RangerTests::lure);
        tests.register("vantage", () -> RangerTests::vantage);
        tests.register("tactics", () -> RangerTests::tactics);
        tests.register("hotbar", () -> RangerTests::hotbar);
        tests.register("sweep", () -> RangerTests::sweep);
        tests.register("edge_peek", () -> test -> tree(test, RangerProfile.EDGE_PEEK));
        tests.register("edge_rotate", () -> test -> tree(test, RangerProfile.EDGE_ROTATE));
        tests.register(bus);
    }

    private static FakePlayer opponent(GameTestHelper test, Vec3 start) {
        var level = test.getLevel();
        FakePlayer player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "ranger-test"));
        player.setPermanentlyInvulnerable(false);
        player.setGameMode(GameType.SURVIVAL);
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(80);
        player.setHealth(80);
        player.connection.markClientLoaded();
        player.snapTo(test.absoluteVec(start));
        level.addNewPlayer(player);
        return player;
    }

    private static void simulate(GameTestHelper test, Ranger ranger, FakePlayer player, int lastTick, IntConsumer step) {
        test.onEachTick(() -> {
            int tick = (int) test.getTick();
            try {
                test.assertTrue(!ranger.isUsingItem() || !ranger.isSprinting(), "Sprinting during draw");
                step.accept(tick);
                if (tick == lastTick) test.succeed();
            } catch (Throwable failure) {
                test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
                throw failure;
            }
            if (tick == lastTick) {
                test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
                ranger.discard();
            }
        });
    }

    private static void ranger(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 6, 1, 12);
        // Exercise the movement test with the base speed an older world would restore.
        var registries = test.getLevel().registryAccess();
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
        ranger.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.30);
        ranger.saveWithoutId(output);
        var saved = output.buildResult();
        saved.remove("RangerPlayerMovement");
        ranger.load(TagValueInput.create(ProblemReporter.DISCARDING, registries, saved));
        FakePlayer player = opponent(test, new Vec3(102.5, 1, 6.5));
        for (int z = 10; z <= 14; z++) test.setBlock(9, 2, z, Blocks.BRICKS);
        simulate(test, ranger, player, 350, new IntConsumer() {
            boolean jumped;
            boolean caught;
            boolean checkedSpeed;
            Vec3 previous = ranger.position();

            @Override
            public void accept(int tick) {
                if (tick >= 36 && tick < 180) {
                    player.snapTo(test.absoluteVec(new Vec3(102.5, 1, 6.5 + (tick - 36) * 0.10)));
                }
                if (tick > 180 && tick < 340 && !caught) {
                    Vec3 chase = ranger.position().subtract(player.position()).horizontal().normalize();
                    player.snapTo(player.position().add(chase.scale(0.28)));
                    if (ranger.isSprinting() && ranger.getDeltaMovement().y > 0.2) jumped = true;
                    if (ranger.distanceTo(player) <= 3) caught = true;
                }
                if (!caught && ranger.onGround() && ranger.getTicksUsingItem() >= 18) {
                    double speed = ranger.position().subtract(previous).horizontalDistance();
                    test.assertTrue(speed < 0.055, "Too fast while drawing: " + speed);
                    checkedSpeed = true;
                }
                previous = ranger.position();
                switch (tick) {
                    case 20 -> {
                        test.assertTrue(ranger.getTarget() == null, "Saw a player through a wall");
                        test.assertEntityNotPresent(EntityTypes.ARROW);
                        for (int z = 10; z <= 14; z++) test.setBlock(9, 2, z, Blocks.AIR);
                    }
                    case 36 -> test.assertTrue(ranger.getTarget() == player, "No target at 96 blocks");
                    case 180 -> {
                        test.assertTrue(player.getHealth() < player.getMaxHealth(), "Failed to hit a moving player from range");
                        test.assertTrue(ranger.distanceTo(player) > 25, "Closed into melee");
                        player.snapTo(ranger.getX() + 14, player.getY(), ranger.getZ());
                    }
                    case 340 -> {
                        test.assertTrue(checkedSpeed, "Never measured draw movement");
                        test.assertTrue(jumped, "Did not sprint jump during retreat");
                        test.assertTrue(caught, "A sprinting player could not reach melee range");
                        player.setGameMode(GameType.CREATIVE);
                    }
                    case 350 -> test.assertTrue(ranger.getTarget() == null && !ranger.isUsingItem() && !ranger.isSprinting(),
                            "Continued fighting after switch to Creative");
                }
            }
        });
    }

    /** A long occlusion in normal play must not reveal a hidden player's position. */
    private static void sweep(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.PLANNER_GLOBAL);
        Vec3 start = ranger.position();
        FakePlayer player = opponent(test, new Vec3(38.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 470, tick -> {
            if (tick == 10 || tick == 370) {
                test.assertTrue(ranger.getTarget() == player, "Lost the search during a long occlusion");
                for (int x = 36; x <= 40; x++) {
                    for (int z = 10; z <= 14; z++) {
                        for (int y = 1; y <= 4; y++) {
                            if (x == 36 || x == 40 || z == 10 || z == 14 || y == 4) {
                                test.setBlock(x, y, z, tick == 10 ? Blocks.BRICKS : Blocks.AIR);
                            }
                        }
                    }
                }
            }
            if (tick == 360) {
                test.assertTrue(!ranger.hasLineOfSight(player) && ranger.arrowsFired == 0, "Acted through a solid wall");
                test.assertTrue(ranger.distanceToSqr(start) > 10 * 10, "Never moved to another region");
            }
            if (tick == 470) test.assertTrue(ranger.arrowsFired > 0, "Failed to resume play when sight returned");
        });
    }

    private static void tree(GameTestHelper test, RangerProfile profile) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 10);
        ranger.setProfile(profile);
        for (int y = 1; y <= 4; y++) {
            test.setBlock(10, y, 12, Blocks.OAK_LOG);
            test.setBlock(10, y, 15, Blocks.BIRCH_LOG);
        }
        FakePlayer player = opponent(test, new Vec3(35.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        BlockPos post = test.absolutePos(new BlockPos(10, 1, 12));
        Vec3 hide = Vec3.atBottomCenterOf(post).add(-1.05, 0, 0);
        AABB trunk = CoverMemory.column(test.getLevel(), post);
        AABB body = ranger.getDimensions(ranger.getPose()).makeBoundingBox(hide);
        AABB sliver = body.move(0, 0, 0.24);
        Vec3 eye = player.getEyePosition();
        test.assertTrue(!PositionQuery.clearSight(test.getLevel(), ranger, eye, sliver.getCenter())
                && PositionQuery.clearSight(test.getLevel(), ranger, eye,
                new Vec3(sliver.maxX, sliver.minY + 0.1, sliver.maxZ)), "Expected a thin exposed strip");
        test.assertTrue(CoverMemory.hides(trunk, eye, body) && !CoverMemory.hides(trunk, eye, sliver)
                && !CoverMemory.hides(new AABB(post.above()), eye, body), "Accepted exposed feet or side");
        boolean rotate = profile == RangerProfile.EDGE_ROTATE;
        if (rotate) player.startUsingItem(InteractionHand.MAIN_HAND);
        int duration = rotate ? 245 : 165;
        simulate(test, ranger, player, duration, new IntConsumer() {
            int peeks;
            int hiddenDraw;
            int returned;
            int lastShot;
            Vec3 start;
            Vec3 firstSide;

            @Override public void accept(int tick) {
                boolean hidden = fullyHidden(test, ranger, player.getEyePosition());
                if (ranger.isUsingItem() && ranger.getTicksUsingItem() < 20 && (hidden || hiddenDraw > 0)) {
                    test.assertTrue(hidden, "Part of the body came out before full draw");
                    if (hiddenDraw == 0) start = ranger.position();
                    hiddenDraw++;
                }
                if (ranger.peekShots > peeks) {
                    test.assertTrue(hiddenDraw >= 17, "Did not draw in cover: " + hiddenDraw);
                    test.assertTrue(ranger.position().distanceTo(start) < 0.85, "Overran the edge");
                    peeks++;
                    if (peeks == 1) firstSide = ranger.position().subtract(start);
                    if (rotate && peeks == 3) {
                        test.assertTrue(player.isUsingItem() && ranger.coverChanges == 0,
                                "Crossed open ground while player held a draw");
                        test.assertTrue(firstSide.dot(ranger.position().subtract(start)) < 0,
                                "Repeated the same side after declining a crossing");
                        player.stopUsingItem();
                    }
                    lastShot = tick;
                    hiddenDraw = 0;
                }
                if (peeks > returned && hidden) {
                    if (!rotate || peeks == 1) {
                        test.assertTrue(tick - lastShot <= 5, "Slow retreat after shot");
                    }
                    returned++;
                }
                if (tick == duration) {
                    test.assertTrue(peeks >= 3 && returned >= 2 && player.getHealth() < 80,
                            "Expected repeated peeks and real hits, got " + peeks + " peeks, "
                                    + returned + " returns, " + ranger.arrowsFired + " shots");
                    test.assertTrue((ranger.coverChanges > 0) == rotate,
                            "Wrong rotation behavior: " + ranger.coverChanges);
                    var registries = test.getLevel().registryAccess();
                    var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
                    ranger.saveWithoutId(output);
                    var saved = output.buildResult();
                    test.assertTrue(saved.read("CoverPosts", BlockPos.CODEC.listOf()).orElseThrow().contains(post),
                            "Trunk was missing from personal terrain memory");
                    var recalled = new CoverMemory();
                    recalled.load(TagValueInput.create(ProblemReporter.DISCARDING, registries, saved));
                    test.assertTrue(recalled.sheltered(test.getLevel(), ranger, eye, hide),
                            "Couldn't reuse a remembered tree");
                    test.setBlock(10, 1, 12, Blocks.AIR);
                    test.assertTrue(!recalled.sheltered(test.getLevel(), ranger, eye, hide),
                            "Relied on a stale trunk with missing bottom block");
                }
            }
        });
    }

    /** Independent world collision check of all extremes during an actual draw. */
    private static boolean fullyHidden(GameTestHelper test, Ranger ranger, Vec3 eye) {
        AABB b = ranger.getBoundingBox();
        for (double x : new double[]{b.minX, b.maxX}) {
            for (double y : new double[]{b.minY + 0.001, b.maxY}) {
                for (double z : new double[]{b.minZ, b.maxZ}) {
                    if (PositionQuery.clearSight(test.getLevel(), ranger, eye, new Vec3(x, y, z))) return false;
                }
            }
        }
        return true;
    }

    private static void hotbar(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.PLANNER_TEMPO);
        var inventory = ranger.inventory();
        inventory.set(8, new ItemStack(Items.COBBLESTONE, 12));
        inventory.swap(8, 35);
        inventory.equip(Items.IRON_SWORD);
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, test.getLevel().registryAccess());
        ranger.saveWithoutId(output);
        var saved = output.buildResult();
        inventory.select(0);
        inventory.set(35, ItemStack.EMPTY);
        ranger.load(TagValueInput.create(ProblemReporter.DISCARDING, test.getLevel().registryAccess(), saved));
        test.assertTrue(inventory.get(1) == ranger.getMainHandItem() && inventory.get(1).is(Items.IRON_SWORD)
                && inventory.get(0).is(Items.BOW) && inventory.get(35).getCount() == 12, "Lost inventory on reload");
        inventory.select(0);
        FakePlayer player = opponent(test, new Vec3(38.5, 1, 12.5));
        simulate(test, ranger, player, 90, tick -> {
            if (tick == 11) {
                test.assertTrue(ranger.isUsingItem(), "Expected an initial draw");
                player.snapTo(ranger.position().add(1, 0, 0));
            }
            if (tick == 21) {
                test.assertTrue(ranger.getMainHandItem().is(Items.IRON_SWORD) && !ranger.isUsingItem(),
                        "Did not interrupt draw to switch slots");
                test.assertTrue(ranger.meleeHits == 1 && player.getHealth() < 80, "Expected one melee hit");
                player.snapTo(test.absoluteVec(new Vec3(38.5, 1, 12.5)));
            }
            if (tick == 90) {
                test.assertTrue(ranger.getMainHandItem().is(Items.BOW) && ranger.arrowsFired > 0,
                        "Did not resume ranged play");
                test.assertTrue(inventory.get(1).is(Items.IRON_SWORD) && inventory.get(35).getCount() == 12,
                        "Switching slots displaced stored items");
            }
        });
    }

    /** A player can break sight mid-draw and switch equipment on reappearance. */
    private static void tactics(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.PLANNER);
        FakePlayer player = opponent(test, new Vec3(38.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 110, tick -> {
            if (tick == 12) {
                test.assertTrue(ranger.getTarget() == player && ranger.isUsingItem(), "No initial commitment");
                for (int z = 1; z <= 23; z++) {
                    for (int y = 1; y <= 4; y++) test.setBlock(24, y, z, Blocks.BRICKS);
                }
            }
            if (tick == 32) {
                test.assertTrue(ranger.getTicksUsingItem() >= 20, "Lost progress during a short occlusion");
                test.assertTrue(ranger.arrowsFired == 0, "Released while the player was hidden");
                for (int z = 1; z <= 23; z++) {
                    for (int y = 1; y <= 4; y++) test.setBlock(24, y, z, Blocks.AIR);
                }
            }
            if (tick == 40) {
                test.assertTrue(ranger.arrowsFired == 1, "Did not use the prepared draw on reappearance");
                player.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
            if (tick == 100) {
                test.assertTrue(ranger.arrowsFired >= 2, "Stalled after the player switched equipment");
                player.setGameMode(GameType.CREATIVE);
            }
            if (tick == 110) test.assertTrue(ranger.getTarget() == null, "Kept targeting a creative player");
        });
    }

    private static void pillar(GameTestHelper test) {
        for (int y = 1; y <= 4; y++) test.setBlock(32, y, 12, Blocks.BRICKS);
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.GUARD);
        FakePlayer player = opponent(test, new Vec3(34.5, 1, 13.7));
        simulate(test, ranger, player, 200, tick -> {
            if (tick == 10) test.assertTrue(ranger.getTarget() == player, "No initial sighting");
            if (tick >= 10 && tick <= 16) player.snapTo(test.absoluteVec(new Vec3(34.5, 1, 13.7 - (tick - 10) * 0.2)));
            if (tick == 17) test.assertTrue(!ranger.hasLineOfSight(player), "Pillar did not block sight");
            if (tick == 200) test.assertTrue(player.getHealth() < player.getMaxHealth(),
                    "Did not find an angle around the pillar");
        });
    }

    private static void pit(GameTestHelper test) {
        for (int x = 5; x <= 54; x++) {
            for (int z = 1; z <= 23; z++) {
                if (x != 40 || z != 12) test.setBlock(x, 2, z, Blocks.DIRT);
            }
        }
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 12, 3, 12);
        ranger.setProfile(RangerProfile.GUARD);
        FakePlayer player = opponent(test, new Vec3(40.5, 3, 12.5));
        // Vanilla jump heights, with a much longer hidden interval than the visible window.
        double[] jump = {0.42, 0.75, 1.00, 1.17, 1.25, 1.25, 1.18, 1.02, 0.80, 0.50, 0.12};
        simulate(test, ranger, player, 220, tick -> {
            if (tick >= 10) {
                int phase = tick % 32;
                double height = phase < jump.length ? jump[phase] : 0;
                player.snapTo(test.absoluteVec(new Vec3(40.5, 1 + height, 12.5)));
            }
            if (tick == 30) {
                test.assertTrue(!ranger.hasLineOfSight(player), "Pit did not block sight");
                test.assertEntityNotPresent(EntityTypes.ARROW);
            }
            if (tick == 220) test.assertTrue(player.getHealth() < player.getMaxHealth(),
                    "Repeated brief appearances defeated the ranger");
        });
    }

    private static void shelter(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 24, 1, 12);
        ranger.setProfile(RangerProfile.GUARD);
        FakePlayer player = opponent(test, new Vec3(50.5, 1, 12.5));
        Vec3 spawn = ranger.position();
        for (int z = 10; z <= 14; z++) {
            for (int y = 1; y <= 3; y++) test.setBlock(18, y, z, Blocks.BRICKS);
        }
        simulate(test, ranger, player, 220, tick -> {
            if (tick == 10) {
                test.assertTrue(ranger.getTarget() == player, "No initial sighting");
                for (int z = 1; z <= 23; z++) test.setBlock(26, 2, z, Blocks.BRICKS);
                test.assertTrue(!ranger.hasLineOfSight(player) && PositionQuery.clearSight(test.getLevel(), ranger,
                        player.getEyePosition(), ranger.getBoundingBox().getCenter()), "Expected just the lower gap");
            }
            if (tick == 20) {
                test.assertTrue(ranger.getTarget() == player, "Dropped the target instead of repositioning");
                test.assertTrue(!ranger.isUsingItem(), "Kept drawing through an obstructed view");
            }
            if (tick == 85) {
                for (int z = 1; z <= 23; z++) test.setBlock(26, 2, z, Blocks.AIR);
                test.assertTrue(ranger.position().distanceToSqr(spawn) > 9,
                        "Stood still while exposed: " + test.relativeVec(ranger.position()));
            }
            if (tick == 120) {
                for (int z = 10; z <= 14; z++) {
                    for (int y = 1; y <= 3; y++) test.setBlock(18, y, z, Blocks.AIR);
                }
            }
            if (tick == 140) {
                test.assertTrue(ranger.getTarget() == player, "Dropped the target while searching");
                player.snapTo(ranger.position().add(7, 0, 0));
            }
            if (tick == 160) test.assertTrue(ranger.getTarget() == player, "Ignored a new close threat");
            if (tick == 220) test.assertTrue(ranger.arrowsFired > 0 || ranger.isUsingItem(),
                    "Did not resume the attack after cover opened");
        });
    }

    private static void lure(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.GUARD);
        Vec3 home = ranger.position();
        FakePlayer player = opponent(test, new Vec3(43.5, 1, 12.5));
        simulate(test, ranger, player, 420, tick -> {
            if (tick == 10) test.assertTrue(ranger.getTarget() == player, "Never engaged");
            if (tick > 10 && tick < 240) player.snapTo(player.position().add(0.26, 0, 0));
            test.assertTrue(ranger.position().distanceTo(home) < 30, "Kept following the lure");
            if (tick == 420) test.assertTrue(ranger.position().distanceTo(home) < 6 && ranger.getTarget() == null,
                    "Did not return and stay home: " + test.relativeVec(ranger.position()));
        });
    }

    private static void unseen(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 24, 1, 12);
        ranger.setProfile(RangerProfile.GUARD);
        FakePlayer player = opponent(test, new Vec3(50.5, 1, 12.5));
        for (int z = 1; z <= 23; z++) test.setBlock(26, 2, z, Blocks.BRICKS);
        simulate(test, ranger, player, 45, tick -> {
            if (tick == 15) {
                test.assertTrue(ranger.getTarget() == null, "Acquired an unseen opponent");
                var impact = test.spawn(EntityTypes.SNOWBALL, 25, 1, 12);
                impact.setDeltaMovement(-1, 0, 0);
                ranger.hurtServer(test.getLevel(), ranger.damageSources().thrown(impact, player), 2);
                impact.discard();
            }
            if (tick == 45) {
                test.assertTrue(test.relativeVec(ranger.position()).x < 20, "Stood exposed after an unseen hit");
                test.assertTrue(ranger.getTarget() == null, "Impact revealed a hidden player");
                test.assertEntityNotPresent(EntityTypes.ARROW);
            }
        });
    }

    private static void vantage(GameTestHelper test) {
        for (int z = 15; z <= 23; z++) test.setBlock(21, 1, z, Blocks.BRICKS);
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 18, 1, 12);
        ranger.setProfile(RangerProfile.GUARD);
        FakePlayer player = opponent(test, new Vec3(44.5, 1, 12.5));
        simulate(test, ranger, player, 140, tick -> {
            if (tick == 100 || tick == 140) {
                test.assertTrue(ranger.hasLineOfSight(player) && !PositionQuery.clearSight(test.getLevel(), ranger,
                        player.getEyePosition(), ranger.position().add(0, 0.65, 0)), "Did not take and hold protected ground");
            }
            if (tick == 140) test.assertTrue(player.getHealth() < player.getMaxHealth(), "Did not use the protected view");
        });
    }
}
