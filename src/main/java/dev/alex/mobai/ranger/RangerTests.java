package dev.alex.mobai.ranger;

import com.mojang.authlib.GameProfile;
import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.tactical.BodySight;
import dev.alex.mobai.ai.tactical.PostSearch;
import dev.alex.mobai.ai.tactical.TacticalPathfinder;
import dev.alex.mobai.tournament.ArenaBuilder;
import java.util.List;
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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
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
        tests.register("ranger_food", () -> RangerTests::food);
        tests.register("refuge", () -> RangerTests::refuge);
        tests.register("footwork", () -> RangerTests::footwork);
        tests.register("slip", () -> test -> slip(test, false));
        tests.register("vault", () -> test -> slip(test, true));
        tests.register("canopy_steps", () -> test -> canopySteps(test, false, false));
        tests.register("blind_steps", () -> test -> canopySteps(test, true, false));
        tests.register("forced_steps", () -> test -> canopySteps(test, false, true));
        tests.register("sweep", () -> RangerTests::sweep);
        tests.register("stance", () -> RangerTests::stance);
        tests.register("spot_memory", () -> RangerTests::spotMemory);
        tests.register("break_contact", () -> RangerTests::breakContact);
        tests.register("rush_switch", () -> RangerTests::rushSwitch);
        tests.register("rush_bow", () -> RangerTests::rushBow);
        tests.register("rush_fire", () -> RangerTests::rushFire);
        tests.register("low_feet", () -> RangerTests::lowFeet);
        tests.register("aperture", () -> RangerTests::aperture);
        tests.register("layered_view", () -> RangerTests::layeredView);
        tests.register("deck_exit", () -> RangerTests::deckExit);
        tests.register("breakout", () -> RangerTests::breakout);
        tests.register("lane_change", () -> RangerTests::laneChange);
        tests.register("lead_window", () -> RangerTests::leadWindow);
        tests.register("edge_peek", () -> test -> tree(test, RangerProfile.EDGE_PEEK));
        tests.register("edge_rotate", () -> test -> tree(test, RangerProfile.EDGE_ROTATE));
        tests.register("timed_peek", () -> RangerTests::timedPeek);
        tests.register("held_draw", () -> RangerTests::heldDraw);
        tests.register("meal_move", () -> RangerTests::mealMove);
        tests.register("jump_peek", () -> RangerTests::jumpPeek);
        tests.register("player_bow", () -> RangerTests::playerBow);
        tests.register("weak_lethal", () -> RangerTests::weakLethal);
        tests.register("pathfinder", () -> RangerTests::pathfinder);
        tests.register("falcon_pursuit", () -> RangerTests::falconPursuit);
        tests.register("falcon_draw", () -> RangerTests::falconDraw);
        tests.register("falcon_corner", () -> RangerTests::falconCorner);
        tests.register("falcon_guard", () -> RangerTests::falconGuard);
        tests.register("falcon_shield", () -> RangerTests::falconShield);
        tests.register("falcon_shield_arc", () -> RangerTests::falconShieldArc);
        tests.register("falcon_feint", () -> RangerTests::falconFeint);
        tests.register("merlin_memory", () -> RangerTests::merlinMemory);
        tests.register("merlin_search", () -> RangerTests::merlinSearch);
        tests.register("merlin_exchange", () -> RangerTests::merlinExchange);
        tests.register("merlin_footwork", () -> RangerTests::merlinFootwork);
        tests.register("merlin_shadow", () -> RangerTests::merlinShadow);
        tests.register("merlin_corridor", () -> RangerTests::merlinCorridor);
        tests.register("merlin_overlook", () -> RangerTests::merlinOverlook);
        tests.register("merlin_post", () -> RangerTests::merlinPost);
        tests.register("merlin_lead", () -> RangerTests::merlinLead);
        tests.register("merlin_angle", () -> RangerTests::merlinAngle);
        tests.register("merlin_slip", () -> test -> slip(test, true, RangerProfile.MERLIN_EVADE));
        tests.register("merlin_window", () -> RangerTests::merlinWindow);
        tests.register("merlin_meal", () -> RangerTests::merlinMeal);
        tests.register(bus);
    }

    private static void merlinWindow(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.MERLIN_TEMPO);
        FakePlayer player = opponent(test, new Vec3(36.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 35, new IntConsumer() {
            int blocked;
            @Override public void accept(int tick) {
                if (blocked == 0 && ranger.charge() == 18) blocked = tick;
                if (blocked > 0) {
                    int age = tick - blocked;
                    if (age <= 4) {
                        test.assertTrue(ranger.charge() >= 18 && ranger.arrowsFired == 0,
                                "Lost the draw or shot through cover");
                    }
                    if (age == 0 || age == 4) {
                        for (int z = 9; z <= 15; z++) {
                            for (int y = 1; y <= 4; y++) test.setBlock(24, y, z, age == 0 ? Blocks.STONE : Blocks.AIR);
                        }
                    }
                    if (age == 6) test.assertTrue(ranger.arrowsFired == 1 && ranger.metrics().protectedDraws > 0,
                            "Missed the reopening");
                }
                if (tick == 35) test.assertTrue(blocked > 0 && tick - blocked >= 6, "Never tested the draw");
            }
        });
    }

    private static void merlinMeal(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 10);
        ranger.setProfile(RangerProfile.MERLIN);
        for (int y = 1; y <= 4; y++) test.setBlock(10, y, 12, Blocks.OAK_LOG);
        FakePlayer player = opponent(test, new Vec3(35.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 95, new IntConsumer() {
            int hidden;
            int eating;
            @Override public void accept(int tick) {
                // Trigger hunger on the first protected reload, with both
                // combatants still healthy and no incentive to chase.
                if (ranger.charge() > 0 && fullyHidden(test, ranger, player.getEyePosition()) && ++hidden == 3) {
                    ranger.getFoodData().setFoodLevel(15);
                }
                if (ranger.getUseItem().is(Items.BREAD)) {
                    eating++;
                    test.assertTrue(fullyHidden(test, ranger, player.getEyePosition()), "Exposed during meal");
                }
                if (tick == 95) test.assertTrue(eating >= 30 && ranger.tuckedMeals == 1
                                && ranger.breadEaten == 1 && ranger.arrowsFired > 0,
                        "Expected a protected meal and return to shooting: " + eating + " ticks, "
                                + ranger.tuckedMeals + " tucks, " + ranger.arrowsFired + " shots");
            }
        });
    }

    private static void merlinAngle(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        Ranger target = test.spawn(AlexAI.RANGER.get(), 22, 1, 12);
        ranger.setNoAi(true);
        target.setNoAi(true);
        target.snapTo(test.absoluteVec(new Vec3(22.5, 1, 12.93)));
        for (int y = 1; y <= 4; y++) test.setBlock(20, y, 12, Blocks.BRICKS);
        Vec3 eye = ranger.getEyePosition();
        ranger.setProfile(RangerProfile.MERLIN_V2);
        test.assertTrue(RangerBow.aimPoint(test.getLevel(), ranger, eye, target) == null, "Centerline should be hidden");
        ranger.setProfile(RangerProfile.MERLIN_ANGLE);
        Vec3 side = RangerBow.aimPoint(test.getLevel(), ranger, eye, target);
        test.assertTrue(side != null && target.getBoundingBox().contains(side), "Did not find an exposed shoulder");
        test.assertTrue(ranger.exchanges.observe(test.getLevel(), ranger, target)
                && ranger.metrics().shoulderSightTicks == 1, "Missed a side sighting");
        for (int y = 1; y <= 4; y++) test.setBlock(20, y, 13, Blocks.BRICKS);
        test.assertTrue(RangerBow.aimPoint(test.getLevel(), ranger, eye, target) == null, "Saw through a sealed wall");
        ranger.startUsingItem(InteractionHand.MAIN_HAND);
        test.runAfterDelay(23, () -> {
            test.assertTrue(ranger.charge() >= 20 && !RangerBow.release(test.getLevel(), ranger, target, Vec3.ZERO, null),
                    "Expected a blocked full draw");
            for (int y = 1; y <= 4; y++) test.setBlock(20, y, 13, Blocks.AIR);
            test.assertTrue(RangerBow.release(test.getLevel(), ranger, target, Vec3.ZERO, null)
                    && ranger.metrics().shoulderShots == 1 && ranger.arrowsFired == 1, "Missed the sole clear arc");
            target.snapTo(test.absoluteVec(new Vec3(22.5, 1, 12.825)));
            test.assertTrue(RangerBow.aimPoint(test.getLevel(), ranger, eye, target) == null, "Shoulder should be hidden");
            ranger.setProfile(RangerProfile.MERLIN_SLOTS);
            Vec3 corner = RangerBow.aimPoint(test.getLevel(), ranger, eye, target);
            test.assertTrue(corner != null && target.getBoundingBox().contains(corner), "Missed the narrow firing slot");
            for (int y = 1; y <= 4; y++) test.setBlock(20, y, 13, Blocks.BRICKS);
            test.assertTrue(RangerBow.aimPoint(test.getLevel(), ranger, eye, target) == null,
                    "Saw a corner through a closed firing slot");
            for (int y = 1; y <= 4; y++) test.setBlock(20, y, 13, Blocks.AIR);
            for (int y = 1; y <= 4; y++) test.setBlock(20, y, 12, Blocks.AIR);
            test.assertTrue(ranger.exchanges.observe(test.getLevel(), ranger, target)
                    && ranger.metrics().shoulderSightTicks == 1, "Counted a center sighting as a side sighting");
            test.succeed();
        });
    }

    private static void merlinPost(GameTestHelper test) {
        for (int x = 19; x <= 23; x++) {
            for (int z = 10; z <= 14; z++) test.setBlock(x, 4, z, Blocks.STONE);
        }
        for (int x = 16; x <= 18; x++) test.setBlock(x, 4, 12, Blocks.STONE);
        for (int i = 0; i < 4; i++) test.setBlock(12 + i, 1 + i, 12, Blocks.STONE);
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 21, 5, 12);
        ranger.setProfile(RangerProfile.MERLIN);
        ranger.setHomeTo(ranger.blockPosition(), 32);
        ranger.setNoAi(true);
        test.runAfterDelay(3, () -> {
            var level = test.getLevel();
            var opening = PostSearch.search(level, ranger, null);
            test.assertTrue(!opening.isEmpty() && opening.getFirst().post().bridges() == 1,
                    "Missed a level crossing into a defensible firing position");
            var below = PostSearch.search(level, ranger, test.absoluteVec(new Vec3(13.5, 1, 10.5))).getFirst();
            var near = PostSearch.search(level, ranger, test.absoluteVec(new Vec3(16.5, 5, 12.5))).getFirst();
            test.assertTrue(below.travel() == 0 && below.contact() > 30 && !below.approach().isEmpty()
                            && near.contact() < 12, "Did not account for the stair detour: " + below + " vs " + near);
            test.setBlock(17, 4, 12, Blocks.AIR);
            test.assertTrue(PostSearch.search(level, ranger, null).isEmpty(), "Kept using a broken bridge");
            test.setBlock(17, 4, 12, Blocks.STONE);
            ranger.setNoAi(false);
            ranger.setBout(7234);
        });
        test.runAfterDelay(33, () -> {
            test.assertTrue(ranger.metrics().postHoldTicks >= 20 && ranger.charge() >= 20
                    && ranger.arrowsFired == 0 && !ranger.isSprinting(), "Did not guard the crossing with a ready bow");
        });
        test.runAfterDelay(175, () -> {
            test.assertTrue(!ranger.strongpoint.active() && ranger.charge() == 0 && ranger.arrowsFired == 0,
                    "Kept guarding an empty crossing or fired without a target");
            test.succeed();
        });
    }

    private static void merlinOverlook(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 10, 1, 12);
        ranger.setProfile(RangerProfile.MERLIN_HEIGHT);
        ranger.setHomeTo(ranger.blockPosition(), 32);
        for (int x = 14; x <= 18; x++) {
            for (int z = 11; z <= 13; z++) {
                for (int y = 1; y <= 5; y++) test.setBlock(x, y, z, Blocks.STONE);
            }
        }
        test.runAfterDelay(3, () -> {
            var sealed = TacticalPathfinder.overlook(test.getLevel(), ranger, pos -> 10);
            test.assertTrue(sealed == null, "Planned a climb up a sheer wall");
            for (int k = 1; k <= 4; k++) {
                for (int y = 1; y <= k; y++) test.setBlock(14, y, 18 - k, Blocks.STONE);
            }
            var path = TacticalPathfinder.overlook(test.getLevel(), ranger, pos -> 10);
            test.assertTrue(path != null && path.canReach() && path.getTarget().getY() == ranger.getBlockY() + 5,
                    "Did not find the stair around the side");
            test.succeed();
        });
    }

    private static void merlinLead(GameTestHelper test) {
        var estimate = new LeadModel.Estimate();
        test.assertTrue(estimate.scale(0) == 1, "Changed a shot without evidence");
        for (int i = 1; i <= 8; i++) estimate.observe(i * 10, 0.6, -0.3);
        test.assertTrue(estimate.scale(80) < 0 && estimate.scale(2200) > 0.98, "Did not learn or forget reversals");
        for (int i = 9; i <= 40; i++) estimate.observe(i * 10, 0.8, 0.8);
        test.assertTrue(estimate.scale(400) > 0.85, "Failed to adapt to a sustained strafe");
        var memory = new ExchangeMemory(new ExchangeMemory.Metrics());
        memory.decided(new ExchangeMemory.Decision(20, "search", "RELOCATE", 0, null, 2.0, 1, 0, 1));
        test.assertTrue(memory.outcome(79) != null && memory.outcome(80) == null, "Decision window leaked");
        test.succeed();
    }

    /** A productive long view should still have lateral movement. */
    private static void merlinFootwork(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 10, 1, 12);
        ranger.setProfile(RangerProfile.MERLIN);
        FakePlayer player = opponent(test, new Vec3(39.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        Vec3 start = ranger.position();
        simulate(test, ranger, player, 55, new IntConsumer() {
            double across;
            @Override public void accept(int tick) {
                if (ranger.arrowsFired == 0) across = Math.max(across, Math.abs(ranger.getZ() - start.z));
                if (tick == 55) {
                    test.assertTrue(across > 0.45 && ranger.metrics().drawSteps > 0,
                            "Held still in an open lane: " + across);
                    test.assertTrue(ranger.arrowsFired >= 2,
                            "Lost the firing rhythm while stepping: shots=" + ranger.arrowsFired);
                }
            }
        });
    }

    /** A screened eye can leave the near shoulder visible. Check real body
     * corners while reloading, then shift the opponent across the opening. */
    private static void merlinShadow(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 10);
        ranger.setProfile(RangerProfile.MERLIN);
        for (int y = 1; y <= 4; y++) test.setBlock(10, y, 12, Blocks.OAK_LOG);
        FakePlayer player = opponent(test, new Vec3(35.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        Vec3 sliver = test.absoluteVec(new Vec3(9.35, 1, 12.82));
        Vec3 eye = player.getEyePosition();
        test.assertTrue(!PositionQuery.clearSight(test.getLevel(), ranger, eye, sliver.add(0, ranger.getEyeHeight(), 0))
                        && BodySight.exposure(test.getLevel(), ranger, eye, sliver) > 0,
                "A blocked eye ray hid an exposed shoulder");
        simulate(test, ranger, player, 125, new IntConsumer() {
            int protectedTicks;
            boolean shifted;
            @Override public void accept(int tick) {
                if (ranger.getUseItem().is(Items.BOW) && ranger.getTicksUsingItem() < 15) {
                    if (fullyHidden(test, ranger, player.getEyePosition())) protectedTicks++;
                    if (!shifted && protectedTicks == 6) {
                        player.snapTo(player.position().add(0, 0, 1.4));
                        shifted = true;
                    }
                }
                if (tick == 125) {
                    test.assertTrue(shifted && protectedTicks >= 24 && ranger.peekShots >= 2
                                    && ranger.arrowsFired >= 2, "Poor cover cycle: shifted=" + shifted
                            + ", " + protectedTicks + " protected ticks, " + ranger.peekShots + " peeks, "
                            + ranger.arrowsFired + " shots");
                }
            }
        });
    }

    /** One block between low rails: a normal lateral stride would collide.
     * Then present a close-range exchange without the long-view hold. */
    private static void merlinCorridor(GameTestHelper test) {
        for (int x = 5; x <= 20; x++) {
            test.setBlock(x, 1, 11, Blocks.STONE);
            test.setBlock(x, 1, 13, Blocks.STONE);
        }
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 10, 1, 12);
        ranger.setProfile(RangerProfile.MERLIN);
        FakePlayer player = opponent(test, new Vec3(39.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        Vec3 start = ranger.position();
        simulate(test, ranger, player, 75, new IntConsumer() {
            double travel;
            int fired;
            @Override public void accept(int tick) {
                if (tick <= 34) {
                    travel = Math.max(travel, ranger.position().subtract(start).horizontalDistance());
                    test.assertTrue(Math.abs(start.y - ranger.getY()) < 0.05, "Climbed over the rail");
                }
                if (tick == 34) {
                    fired = ranger.arrowsFired;
                    test.assertTrue(travel > 0.10 && ranger.metrics().drawSteps > 0 && fired > 0,
                            "Lost movement or shot in corridor: travel=" + travel + ", shots=" + fired);
                    player.snapTo(test.absoluteVec(new Vec3(22.5, 1, 12.5)));
                }
                if (tick == 75) test.assertTrue(ranger.arrowsFired > fired && ranger.distanceTo(player) < 15,
                        "Gave up the short-range exchange");
            }
        });
    }

    private static void merlinMemory(GameTestHelper test) {
        test.assertTrue(RangerProfile.DEFAULT == RangerProfile.EDGE_ROTATE_FALCON_FEINT
                        && !RangerProfile.DEFAULT.has(RangerProfile.Trait.LOOKAHEAD)
                        && RangerProfile.MERLIN.has(RangerProfile.Trait.LATE_SWITCH)
                        && RangerProfile.MERLIN.kestrel(), "Lost the comparison policy or inherited tactics");
        for (var trait : List.of(RangerProfile.Trait.SURVEY_POST, RangerProfile.Trait.DEFEND_POST,
                RangerProfile.Trait.FIRING_SLOTS)) {
            test.assertTrue(RangerProfile.MERLIN.has(trait) && !RangerProfile.MERLIN_V3.has(trait),
                    "Merlin and its v3 control must differ in " + trait);
        }
        test.assertTrue(RangerProfile.fromSave("edge_rotate_kestrel_weak_best") == RangerProfile.EDGE_ROTATE_KESTREL,
                "Retired profile lost its parent on load");
        try {
            RangerProfile.byId("edge_rotate_kestrel_weak_best");
            test.fail("An archived ID was accepted as an experimental control");
        } catch (IllegalArgumentException expected) {
            // Only saves can migrate.
        }
        var rate = new OpponentHabits.Rate();
        for (int i = 0; i < 6; i++) rate.add(i * 40, true);
        test.assertTrue(rate.estimate(200) > 0.75 && rate.estimate(2000) < 0.52, "Habits did not decay");
        for (int i = 6; i < 14; i++) rate.add(i * 40, false);
        test.assertTrue(rate.estimate(560) < 0.4, "Failed to unlearn a habit");
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.MERLIN);
        FakePlayer player = opponent(test, new Vec3(19.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        player.startUsingItem(InteractionHand.MAIN_HAND);
        var sight = new SightHistory();
        var model = new OpponentModel();
        var habits = new OpponentHabits();
        simulate(test, ranger, player, 23, tick -> {
            if (tick <= 19) {
                if (tick == 8) player.snapTo(player.position().add(-2, 0, 0));
                advanceUse(player);
                sight.observe(ranger, player, player.getBoundingBox().getCenter());
            } else {
                sight.loseSight(test.getLevel(), ranger);
            }
            model.observe(ranger, 1, sight);
            habits.observe(ranger, sight);
            if (tick == 3) habits.released(ranger, sight);
            if (tick == 19) {
                model.onRelease();
                model.resetTactics();
                test.assertTrue(model.observedDraw() >= 18, "Our release or plan reset erased their draw");
                player.stopUsingItem();
                player.snapTo(player.position().add(5, 0, 0));
            }
            if (tick == 23) {
                test.assertTrue(sight.prepared() && model.observedDraw() == 0
                                && sight.belief.feet().distanceToSqr(player.position()) > 16,
                        "Confused the remembered threat with a hidden update");
                test.assertTrue(habits.afterShot(ranger.tickCount) > 0.6 && habits.hold(ranger.tickCount) == 0.5
                                && new OpponentHabits().afterShot(ranger.tickCount) == 0.5,
                        "Missed a visible reaction, learned from a hidden ending or leaked between opponents");
            }
        });
    }

    private static void merlinSearch(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 12, 1, 12);
        ranger.setProfile(RangerProfile.MERLIN);
        FakePlayer player = opponent(test, new Vec3(24.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        var sight = new SightHistory();
        simulate(test, ranger, player, 50, tick -> {
            // Present the opening after landing. In the air Falcon can commit
            // immediately without a ground-based route comparison.
            if (tick == 4) {
                player.setHealth(18);
                player.snapTo(ranger.position().add(7, 0, 0));
            }
            if (tick == 8) {
                test.assertTrue(ranger.decision() != null && ranger.decision().intercept() != null,
                        "Did not compare a real opening with staying ranged: " + ranger.maneuver());
                player.snapTo(test.absoluteVec(new Vec3(24.5, 1, 12.5)));
                sight.observe(ranger, player, player.getBoundingBox().getCenter());
                for (int y = 1; y <= 4; y++) {
                    for (int z = 9; z <= 15; z++) test.setBlock(21, y, z, Blocks.BRICKS);
                }
            }
            if (tick == 18) {
                var views = sight.belief.forecast(test.getLevel(), ranger, ranger.tickCount, 0.5);
                double weight = 0;
                for (var v : views) {
                    weight += v.probability();
                    test.assertTrue(!PositionQuery.clearSight(test.getLevel(), ranger, ranger.getEyePosition(), v.eye()),
                            "Retained an inspected cell");
                }
                test.assertTrue(views.size() >= 2 && Math.abs(weight - 1) < 1e-6, "No weighted alternatives");
            }
            if (tick == 50) test.assertTrue(ranger.isWithinHome(), "Search left home");
        });
    }

    private static void merlinExchange(GameTestHelper test) {
        var open = new ExchangeSearch.Position(10, 1, 1, 3, 4, 0);
        var trapped = new ExchangeSearch.Position(7, 0, 1, 0, -4, 0);
        var exit = new ExchangeSearch.Position(14, 1, 0.45, 3, 6, 18);
        var ready = new ExchangeSearch.Snapshot(open, exit, 20, 4, 1, 15, 15, true, false,
                true, 0, 0.1, 6, 6);
        var danger = new ExchangeSearch.Snapshot(trapped, exit, 5, 20, 20, 15, 1, false, false,
                false, 0.25, 0.9, 4, 7);
        test.assertTrue(ExchangeSearch.decide(ready).action() == ExchangeSearch.Action.DRAW,
                "Discarded a ready finishing shot");
        var escape = ExchangeSearch.decide(danger);
        test.assertTrue(escape.action() == ExchangeSearch.Action.RELOCATE && escape.intercept() == null,
                "Remained in a blind dead end or proposed an unavailable action");
        test.succeed();
    }

    /** A low wall blocks the sprint but leaves the archer visible. A hit,
     * followed by a large separation, should produce exactly one sword visit. */
    private static void falconPursuit(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_FALCON_PRIME);
        test.setBlock(11, 1, 12, Blocks.STONE);
        FakePlayer player = opponent(test, new Vec3(15.5, 1, 12.5));
        player.setHealth(18);
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 90, tick -> {
            if (tick == 6) {
                test.assertTrue(ranger.metrics().pursuitRoutes > 0 && ranger.getMainHandItem().is(Items.IRON_SWORD),
                        "Did not plan around the obstruction");
            }
            if (tick == 40) {
                test.assertTrue(ranger.meleeHits == 1 && player.getHealth() < 18,
                        "Did not convert the approach into a hit: " + ranger.position());
                player.snapTo(test.absoluteVec(new Vec3(42.5, 1, 12.5)));
                player.setHealth(80);
                player.damageCooldownTime = 0;
            }
            if (tick == 90) {
                test.assertTrue(ranger.metrics().swordSwitches == 1 && ranger.metrics().bowReturns == 1
                                && ranger.arrowsFired > 0, "Failed to return cleanly to the bow");
            }
        });
    }

    /** Finish a ready shot, respect its damage cooldown, then counter at contact. */
    private static void falconDraw(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_FALCON_PRIME);
        FakePlayer player = opponent(test, new Vec3(32.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        simulate(test, ranger, player, 42, tick -> {
            if (ranger.getTicksUsingItem() >= 19 || ranger.arrowsFired > 0) {
                player.snapTo(ranger.position().add(2, 0, 0));
            }
            if (tick == 27) {
                test.assertTrue(ranger.arrowsFired == 1 && player.getHealth() < 80 && ranger.meleeHits == 0,
                        "Did not preserve the shot and wait for its damage cooldown");
                // FakePlayer.tick does not advance this vanilla timer.
                player.damageCooldownTime = 10;
            }
            if (tick == 42) test.assertTrue(ranger.meleeHits == 1,
                    "Spent the swing during immunity or failed to counter");
        });
    }

    /** Moving the opponent back into reach behind a solid wall must neither
     * produce a swing nor renew the original short pursuit. */
    private static void falconCorner(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_FALCON_PRIME);
        FakePlayer player = opponent(test, new Vec3(15.5, 1, 12.5));
        player.setHealth(16);
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 27, tick -> {
            if (tick == 5) {
                test.assertTrue(ranger.metrics().pursuitTicks > 0, "Never started the approach");
                for (int z = 1; z < 24; z++) {
                    for (int y = 1; y <= 4; y++) test.setBlock(11, y, z, Blocks.BRICKS);
                }
                player.snapTo(test.absoluteVec(new Vec3(12.5, 1, 12.5)));
            }
            if (tick == 27) {
                test.assertTrue(!ranger.hasLineOfSight(player) && player.getHealth() == 16 && ranger.meleeHits == 0,
                        "Attacked through the wall");
                test.assertTrue(ranger.metrics().disengages == 1 && ranger.getMainHandItem().is(Items.BOW),
                        "Hidden movement refreshed the chase");
            }
        });
    }

    /** A player approaches behind a shield, then drops it to switch items. */
    private static void falconGuard(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_FALCON_PRIME);
        FakePlayer player = opponent(test, new Vec3(23.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        player.startUsingItem(InteractionHand.OFF_HAND);
        simulate(test, ranger, player, 32, tick -> {
            if (tick <= 25) {
                advanceUse(player);
                player.snapTo(test.absoluteVec(new Vec3(23.5 - tick * 0.32, 1, 12.5)));
            }
            if (tick == 25) {
                test.assertTrue(player.isBlocking() && ranger.arrowsFired == 0 && ranger.getTicksUsingItem() >= 20,
                        "Gave up the prepared shot against a closing shield");
                player.stopUsingItem();
            }
            if (tick == 32) test.assertTrue(ranger.arrowsFired == 1 && player.getHealth() < 80,
                    "Missed the opening after the shield dropped");
        });
    }

    /** An armed shield facing the ranger blocks the swing without spending its cooldown. */
    private static void falconShield(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_FALCON_FEINT);
        FakePlayer player = opponent(test, new Vec3(10.5, 1, 12.5));
        player.setHealth(18);
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        player.startUsingItem(InteractionHand.OFF_HAND);
        for (int i = 0; i < 6; i++) advanceUse(player);
        simulate(test, ranger, player, 36, tick -> {
            if (tick < 31) {
                faceShield(player, ranger);
                advanceUse(player);
            }
            if (tick == 30) {
                test.assertTrue(player.isBlocking() && ranger.isWithinMeleeAttackRange(player)
                                && ranger.getMainHandItem().is(Items.IRON_SWORD) && ranger.meleeHits == 0
                                && player.getHealth() == 18,
                        "Attacked into the armed shield: hits=" + ranger.meleeHits + " hp=" + player.getHealth());
                player.stopUsingItem();
            }
            if (tick == 35) {
                test.assertTrue(ranger.meleeHits == 1 && player.getHealth() < 18,
                        "Did not swing once the shield dropped");
            }
        });
    }

    /** A shield held away from the ranger does not protect that side. */
    private static void falconShieldArc(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_FALCON_FEINT);
        FakePlayer player = opponent(test, new Vec3(10.5, 1, 12.5));
        player.setHealth(18);
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        player.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        player.startUsingItem(InteractionHand.OFF_HAND);
        for (int i = 0; i < 6; i++) advanceUse(player);
        int[] hitTick = {-1};
        simulate(test, ranger, player, 36, tick -> {
            advanceUse(player);
            double dx = ranger.getX() - player.getX();
            double dz = ranger.getZ() - player.getZ();
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)) + 180.0F;
            player.setYRot(yaw);
            player.setYHeadRot(yaw);
            player.setYBodyRot(yaw);
            if (hitTick[0] < 0 && ranger.meleeHits > 0) {
                hitTick[0] = tick;
                test.assertTrue(player.isBlocking(), "Hit landed after the shield lowered");
            }
            if (tick == 35) {
                test.assertTrue(hitTick[0] > 0 && player.getHealth() < 18,
                        "Shield facing away still blocked the swing");
            }
        });
    }

    private static void faceShield(FakePlayer player, LivingEntity target) {
        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
        player.setYBodyRot(yaw);
    }

    /** A retreat at sprint speed should end the first attempt without a slot
     * change. A sudden return to contact should still get a legal counter. */
    private static void falconFeint(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_FALCON_FEINT);
        FakePlayer player = opponent(test, new Vec3(15.5, 1, 12.5));
        player.setHealth(18);
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 29, tick -> {
            if (tick < 19) player.snapTo(ranger.position().add(7, 0, 0));
            if (tick == 6) test.assertTrue(ranger.isSprinting() && ranger.getMainHandItem().is(Items.BOW)
                    && !ranger.isUsingItem(), "Revealed the switch or drew while closing");
            if (tick == 19) {
                test.assertTrue(ranger.metrics().disengages == 1 && ranger.metrics().swordSwitches == 0,
                        "Kept chasing without gaining ground");
                player.snapTo(ranger.position().add(1.8, 0, 0));
            }
            if (tick == 29) test.assertTrue(ranger.meleeHits == 1 && ranger.metrics().swordSwitches == 1,
                    "Retry delay prevented a contact counter");
        });
    }

    /** A normal-world relocation must use the covered route, stay within
     * home and reach the destination even without any tournament metadata. */
    private static void pathfinder(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 4, 1, 10);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_PATHFINDER);
        ranger.setHomeTo(ranger.blockPosition(), 36);
        BlockPos goal = test.absolutePos(new BlockPos(32, 1, 10));
        Vec3 observer = test.absoluteVec(new Vec3(18.5, 2.6, 2.5));
        for (int x = 6; x <= 30; x++) {
            for (int y = 1; y <= 3; y++) test.setBlock(x, y, 12, Blocks.STONE);
        }
        boolean[] concealed = {false};
        test.onEachTick(() -> {
            if (test.getTick() == 5) {
                test.assertTrue(new RangerPlan().divert(ranger, goal, observer), "No relocation route");
                ranger.setSprinting(true);
            }
            if (!PositionQuery.clearSight(test.getLevel(), ranger, observer, ranger.getEyePosition())) concealed[0] = true;
            test.assertTrue(ranger.isWithinHome(), "Left home during relocation");
            if (test.getTick() == 330) test.fail("Relocation stalled: " + ranger.position()
                    + " goal=" + goal + " concealed=" + concealed[0] + " path=" + ranger.getNavigation().getPath());
            if (goal.distToCenterSqr(ranger.position()) < 2) {
                test.assertTrue(concealed[0], "Took the exposed shortcut");
                ranger.discard();
                test.succeed();
            }
        });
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

    private static void stance(GameTestHelper test) {
        CombatStance stance = new CombatStance();
        test.assertTrue(stance.update(28, 28, 20, 20) == CombatStance.Mode.BALANCED, "Equal HP was not balanced");
        test.assertTrue(stance.update(28, 28, 13, 20) == CombatStance.Mode.PRESSURE, "Lead was not pressure");
        // A lead this size would not open PRESSURE, but hysteresis keeps it.
        test.assertTrue(stance.update(28, 28, 16, 20) == CombatStance.Mode.PRESSURE, "Pressure flapped at the margin");
        test.assertTrue(stance.update(28, 28, 6, 20) == CombatStance.Mode.FINISH, "Wounded opponent was not a finish");
        test.assertTrue(stance.range(12) < 12 && stance.range(7) <= 7, "Finish lengthened the tactical range");
        stance.reset();
        test.assertTrue(stance.update(8, 28, 20, 20) == CombatStance.Mode.RECOVER, "Wounded ranger did not recover");
        test.assertTrue(stance.update(13, 28, 20, 20) == CombatStance.Mode.RECOVER, "Recovery flapped at the margin");
        test.assertTrue(stance.update(14, 28, 20, 20) == CombatStance.Mode.BALANCED, "Recovery did not end");
        test.succeed();
    }

    private static void spotMemory(GameTestHelper test) {
        Vec3 observer = new Vec3(0, 1.6, 0);
        Vec3 exposed = new Vec3(14, 1.6, 0);
        test.assertTrue(ExchangeMemory.sameLane(observer, exposed, exposed.add(5, 0, 0.3)),
                "A depth-only movement escaped a calibrated lane");
        test.assertTrue(!ExchangeMemory.sameLane(observer, exposed, exposed.add(0, 0, 4)),
                "A new angle was treated as the same exposure");
        PositionMemory memory = new PositionMemory();
        Vec3 spot = new Vec3(10.5, 30, 10.5);
        memory.recordRelease(spot, 10);
        memory.recordRelease(spot, 50);
        memory.recordRelease(spot, 90);
        test.assertTrue(memory.maxStreak >= 3, "Repeated spacing was not counted");
        test.assertTrue(!memory.shouldRelocate(spot, 91), "Unpunished repetition was treated as compromised");
        memory.recordHitTaken(95);
        test.assertTrue(memory.punishedRecently(95), "Recent punishment was not recorded");
        memory.recordRelease(spot, 130);
        memory.recordRelease(spot, 170);
        test.assertTrue(memory.shouldRelocate(spot.add(0.35, 0, 0), 171), "Punished repeat did not compromise the spot");
        memory.beginDynamic(200, 50);
        test.assertTrue(memory.dynamic(220) && !memory.dynamic(260), "Dynamic fallback window was wrong");
        memory.relocated();
        test.assertTrue(memory.relocations == 1 && !memory.dynamic(220), "Relocation did not clear fallback");
        // A player can hit the ranger as it appears, before it fires.
        PositionMemory exposure = new PositionMemory();
        Vec3 bare = new Vec3(20.5, 30, 20.5);
        exposure.recordAppearance(bare, 10);
        exposure.recordHitTaken(15);
        exposure.recordAppearance(bare, 50);
        exposure.recordAppearance(bare, 90);
        test.assertTrue(exposure.shouldRelocate(bare, 91), "Punished appearance without a release was ignored");
        // One punished peek is enough to vary the next appearance, unless the
        // spot is also producing hits of its own.
        PositionMemory first = new PositionMemory();
        Vec3 hot = new Vec3(30.5, 30, 30.5);
        first.recordAppearance(hot, 10);
        first.recordHitTaken(15);
        test.assertTrue(first.punishedSpot(hot, 20), "First punished peek did not request a change");
        first.recordHitDealt(20);
        test.assertTrue(!first.punishedSpot(hot, 21), "Productive spot was abandoned after one hit");
        RangerProfile guarded = RangerProfile.byId("edge_rotate_guarded");
        test.assertTrue(guarded.guarded() && guarded.pressures() && guarded.spotAware()
                && guarded.modelsOpponent(), "Guarded profile flags are inconsistent");
        test.assertTrue(!RangerProfile.EDGE_ROTATE_VETERAN.guarded(), "Veteran was unexpectedly guarded");
        test.succeed();
    }

    private static void breakContact(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 20, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_MASTER);
        FakePlayer player = opponent(test, new Vec3(24.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        OpponentModel model = new OpponentModel();
        SightHistory observations = new SightHistory();
        simulate(test, ranger, player, 35, tick -> {
            observations.observe(ranger, player, player.getBoundingBox().getCenter());
            model.observe(ranger, 1, observations);
            if (tick == 24) {
                test.assertTrue(model.stationary() && !model.retreats(), "Our retreat was attributed to the player");
                test.assertTrue(ranger.metrics().escapes > 0 && ranger.distanceTo(player) >= 7,
                        "Failed to make space before drawing");
            }
            test.assertTrue(ranger.meleeHits == 0, "Chose to trade despite a clear escape");
        });
    }

    private static void rushSwitch(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 20, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_SELECTIVE);
        FakePlayer player = opponent(test, new Vec3(25.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 26, tick -> {
            if (tick == 6) {
                test.assertTrue(ranger.exchanges.mobileDuel() && ranger.metrics().escapeStarts == 0,
                        "Abandoned an ordinary bow exchange");
                player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
                player.snapTo(ranger.position().add(4, 0, 0));
            }
            if (tick == 26) test.assertTrue(ranger.metrics().escapes > 0 && ranger.meleeHits == 0,
                    "Ignored an observed switch at close range");
        });
    }

    /** A closing opponent holding a bow is still dangerous before a late sword swap. */
    private static void rushBow(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 20, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_SELECTIVE);
        FakePlayer player = opponent(test, new Vec3(34.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 30, tick -> {
            if (tick >= 4) player.snapTo(player.position().add(-0.22, 0, 0));
            if (tick == 24) {
                test.assertTrue(ranger.exchanges.rushesMelee(),
                        "Closing bow-holder was not treated as a possible melee threat");
            }
        });
    }

    private static void rushFire(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 20, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_STRIKE);
        FakePlayer player = opponent(test, new Vec3(34.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        simulate(test, ranger, player, 45, tick -> {
            if (tick == 45) test.assertTrue(ranger.arrowsFired > 0,
                    "Stayed in cover against a visible sword rusher instead of shooting");
        });
    }

    private static void lowFeet(GameTestHelper test) {
        for (int y = 1; y <= 3; y++) test.setBlock(14, y, 12, Blocks.STONE_BRICKS);
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 14, 4, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_STRIKE);
        FakePlayer player = opponent(test, new Vec3(30.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        for (int x = 22; x <= 25; x++) {
            for (int z = 8; z <= 16; z++) test.setBlock(x, 4, z, Blocks.STONE_BRICKS);
        }
        simulate(test, ranger, player, 80, tick -> {
            if (tick == 12) {
                test.assertTrue(!ranger.hasLineOfSight(player), "Low canopy did not block upper-body sight");
                Vec3 point = RangerBow.aimPoint(test.getLevel(), ranger,
                        ranger.getEyePosition(), player);
                test.assertTrue(point != null, "No visible aim point under the canopy");
                test.assertTrue(ranger.getTarget() == player,
                        "Did not acquire feet-visible target: point=" + point);
            }
            if (tick == 80) {
                Vec3 fromArrow = ranger.getEyePosition().subtract(0, 0.1, 0);
                test.assertTrue(ranger.arrowsFired > 0,
                        "Did not fire at the visible feet under a low canopy: blocked="
                                + ranger.metrics().blockedShots + " using=" + ranger.isUsingItem()
                                + " charge=" + ranger.getTicksUsingItem()
                                + " aim=" + RangerBow.aimPoint(test.getLevel(), ranger, fromArrow, player)
                                + " target=" + (ranger.getTarget() == player));
                test.assertTrue(player.getHealth() < player.getMaxHealth(),
                        "Shot missed the visible feet: hp=" + player.getHealth()
                                + " arrows=" + ranger.arrowsFired);
            }
        });
    }

    private static void deckExit(GameTestHelper test) {
        BlockPos deck = test.absolutePos(new BlockPos(15, 6, 12));
        ArenaBuilder.platform(test.getLevel(), deck, deck.getY() - 5, 1);
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 16, 6, 10);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_ESCAPE);
        FakePlayer player = opponent(test, new Vec3(13.5, 3, 14.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        simulate(test, ranger, player, 24, tick -> {
            if (tick == 6) player.snapTo(test.absoluteVec(new Vec3(13.5, 4, 13.5)));
            if (tick == 15) player.snapTo(test.absoluteVec(new Vec3(13.5, 5, 12.5)));
            if (tick == 24) {
                test.assertTrue(ranger.metrics().exitTicks > 0, "Never prepared the open staircase");
                test.assertTrue(ranger.position().x > deck.getX() + 1.5, "Drifted toward the spiral");
                test.assertTrue(ranger.arrowsFired > 0, "Preparing to leave cancelled a safe draw");
            }
        });
    }

    private static void breakout(GameTestHelper test) {
        BlockPos deck = test.absolutePos(new BlockPos(55, 6, 12));
        ArenaBuilder.platform(test.getLevel(), deck, deck.getY() - 5, -1);
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 55, 6, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_BREAKOUT);
        ranger.setHomeTo(test.absolutePos(new BlockPos(33, 1, 12)), 48);
        FakePlayer player = opponent(test, new Vec3(30.5, 1, 17.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 130, tick -> {
            if (tick == 18) {
                test.assertTrue(ranger.getTarget() == player && ranger.metrics().breakoutStarts == 0,
                        "Left the platform during a visible ranged approach");
                test.assertTrue(ranger.getY() >= deck.getY(), "Gave up the deck too early");
            }
            if (tick < 39) {
                player.snapTo(test.absoluteVec(new Vec3(30.5 + 0.28 * tick, 1, 17.5)));
            }
            if (tick == 39) {
                // Opponent closes on the platform, then commits underneath it.
                player.snapTo(test.absoluteVec(new Vec3(53.5, 1, 12.5)));
                test.assertTrue(!ranger.hasLineOfSight(player), "Under-deck position was still visible");
            }
            if (tick == 130) {
                test.assertTrue(ranger.metrics().breakoutStarts == 1 && ranger.metrics().descents == 1,
                        "Did not leave after the opponent committed underneath");
                Vec3 seen = test.absoluteVec(new Vec3(36.94, 1, 17.5));
                test.assertTrue(ranger.getY() < deck.getY() - 2
                                && ranger.position().subtract(seen).horizontalDistance() > 6,
                        "Stayed on the deck or exited through the sighting");
            }
        });
    }

    private static void laneChange(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 18, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_LANE);
        FakePlayer player = opponent(test, new Vec3(35.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 100, tick -> {
            if (tick == 6) {
                test.assertTrue(ranger.getTarget() == player, "Did not see the opening");
                // Inject an expensive exchange outside the explicit peek cycle.
                ranger.exchanges.hurt(ranger, 10, true);
            }
            if (tick == 100) {
                test.assertTrue(ranger.metrics().laneChanges > 0, "Never broke the original sight line");
                test.assertTrue(ranger.arrowsFired > 0, "Continued relocating without shooting");
            }
        });
    }

    private static void leadWindow(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 18, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_INITIATIVE);
        FakePlayer player = opponent(test, new Vec3(33.5, 1, 12.5));
        player.setHealth(32);
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 110, tick -> {
            if (tick == 6) {
                test.assertTrue(ranger.getTarget() == player, "Never saw the wounded opponent");
                for (int z = 10; z <= 14; z++) {
                    for (int y = 1; y <= 3; y++) test.setBlock(24, y, z, Blocks.STONE);
                }
            }
            if (tick == 30) test.assertTrue(ranger.arrowsFired == 0, "Released through the screen");
            if (tick == 110) {
                test.assertTrue(ranger.metrics().initiativeStarts > 0, "Ignored a stalled lead");
                test.assertTrue(ranger.metrics().initiativeShots > 0, "Left the new opening before release");
                test.assertTrue(player.getHealth() < 32, "Failed to hit through the new opening");
            }
        });
    }

    private static void aperture(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 12, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_APERTURE);
        FakePlayer player = opponent(test, new Vec3(29.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        for (int z = 8; z <= 16; z++) test.setBlock(14, 1, z, Blocks.STONE);
        simulate(test, ranger, player, 40, tick -> {
            if (tick == 28) {
                test.assertTrue(ranger.metrics().apertureTicks > 0, "Missed a usable low opening");
                test.assertTrue(ranger.arrowsFired > 0, "Held the opening without releasing");
                for (int z = 8; z <= 16; z++) test.setBlock(14, 2, z, Blocks.STONE);
            }
            if (tick == 40) test.assertTrue(!ranger.maneuver().equals("aperture"), "Kept a sealed opening");
        });
    }

    /** Two offset walls project a gap narrower than the coarse search spacing.
     * The only input to the isolated planner is a remembered observation. */
    private static void layeredView(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 10, 1, 16);
        ranger.inventory().set(0, ItemStack.EMPTY);
        ranger.inventory().set(1, ItemStack.EMPTY);
        ranger.setHomeTo(ranger.blockPosition(), 40);
        ranger.setTarget(test.spawn(EntityTypes.COW, 40, 1, 12));
        ranger.snapTo(test.absoluteVec(new Vec3(10.6, 1, 16.8)));
        for (int y = 1; y <= 3; y++) {
            for (int i = 0; i < 4; i++) {
                test.setBlock(24, y, 11 - i, Blocks.STONE);
                test.setBlock(22, y, 13 + i, Blocks.STONE);
            }
        }
        SightHistory sight = new SightHistory();
        sight.lastSeen = test.absoluteVec(new Vec3(26.6, 2.62, 11.5));
        sight.lastCenter = test.absoluteVec(new Vec3(26.6, 1.9, 11.5));
        sight.unseen = 1;
        // A stalled exchange also warrants a search without a charged draw.
        for (int i = 0; i < 3; i++) ranger.exchanges.obstructed();
        var level = test.getLevel();
        test.assertTrue(!PositionQuery.clearSight(level, ranger, ranger.getEyePosition(), sight.lastSeen),
                "Layered fixture started with an open view");
        AperturePlan search = new AperturePlan();
        test.onEachTick(() -> {
            search.tick(level, ranger, sight);
            if (test.getTick() == 24) {
                test.assertTrue(ranger.metrics().apertureTicks > 0
                                && PositionQuery.clearSight(level, ranger, ranger.getEyePosition(), sight.lastSeen)
                                && RangerBow.preview(level, ranger, ranger.getEyePosition(), sight),
                        "Could not steer into a layered opening");
                test.succeed();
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
                        // A player-like one-degree spread makes a hit at this
                        // range probabilistic; check that the ranger is firing.
                        test.assertTrue(ranger.arrowsFired > 0, "Failed to fire at a moving player from range");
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

    /** A new wall cuts off a draw; only the top of a jump can see over it. */
    private static void jumpPeek(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_KESTREL);
        FakePlayer player = opponent(test, new Vec3(33.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 44, tick -> {
            if (tick == 11) {
                test.assertTrue(ranger.isUsingItem(), "Expected an initial draw");
                for (int z = 1; z <= 23; z++) {
                    for (int y = 1; y <= 2; y++) test.setBlock(14, y, z, Blocks.BRICKS);
                }
                test.assertTrue(!ranger.hasLineOfSight(player), "Wall did not break sight");
            }
            if (tick == 44) {
                test.assertTrue(ranger.metrics().jumpPeeks == 1 && ranger.metrics().jumpShots == 1
                                && player.getHealth() < 80,
                        "Did not convert the vertical window into a hit: " + ranger.metrics().jumpPeeks
                                + "/" + ranger.metrics().jumpShots);
            }
        });
    }

    /** A tree between two visits: step while charging, reach the opening
     * with a full draw, and immediately get back behind the trunk. */
    private static void timedPeek(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 10);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_SYNC);
        for (int y = 1; y <= 4; y++) test.setBlock(10, y, 12, Blocks.OAK_LOG);
        FakePlayer player = opponent(test, new Vec3(35.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 90, new IntConsumer() {
            Vec3 hidden;
            boolean moved;
            int first;
            boolean returned;

            @Override public void accept(int tick) {
                if (ranger.peekShots == 0 && ranger.getUseItem().is(Items.BOW)) {
                    if (hidden == null && fullyHidden(test, ranger, player.getEyePosition())) hidden = ranger.position();
                    if (hidden != null && ranger.getTicksUsingItem() < 20 && hidden.distanceTo(ranger.position()) > 0.15) {
                        moved = true;
                        test.assertTrue(!ranger.hasLineOfSight(player), "Cleared the trunk too early");
                    }
                }
                if (first == 0 && ranger.peekShots > 0) first = tick;
                if (first > 0 && tick <= first + 6 && fullyHidden(test, ranger, player.getEyePosition())) returned = true;
                if (tick == 90) {
                    test.assertTrue(moved && returned && ranger.peekShots >= 2 && ranger.arrowsFired >= 2,
                            "Expected two timed peeks and a safe return: " + moved + "/" + returned + "/"
                                    + ranger.peekShots + "/" + ranger.arrowsFired);
                }
            }
        });
    }

    /** A prepared draw aimed at the expected opening should be met from the
     * other side, rather than stalling or leaning into the arrow. */
    private static void heldDraw(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 10);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_KESTREL);
        for (int y = 1; y <= 4; y++) test.setBlock(10, y, 12, Blocks.OAK_LOG);
        FakePlayer player = opponent(test, new Vec3(35.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 110, new IntConsumer() {
            int firstShot = -1;

            @Override public void accept(int tick) {
                if (tick == 1) player.startUsingItem(InteractionHand.MAIN_HAND);
                if (tick < 110) advanceUse(player);
                if (firstShot < 0 && ranger.peekShots > 0) {
                    firstShot = tick;
                    test.assertTrue(ranger.sideSwaps > 0, "Peeked into the side covered by the held draw");
                }
                if (tick == 110) {
                    test.assertTrue(firstShot > 0 && ranger.arrowsFired > 0,
                            "Held draw: first peek tick=" + firstShot + ", swaps=" + ranger.sideSwaps
                                    + ", peeks=" + ranger.peekShots + ", shots=" + ranger.arrowsFired
                                    + ", player HP=" + player.getHealth());
                }
            }
        });
    }

    /** FakePlayer.tick is a no-op, so advance the vanilla item-use timer here. */
    private static void advanceUse(FakePlayer player) {
        if (!player.isUsingItem()) return;
        try {
            var field = LivingEntity.class.getDeclaredField("useItemRemaining");
            field.setAccessible(true);
            field.setInt(player, field.getInt(player) - 1);
        } catch (ReflectiveOperationException failure) {
            throw new RuntimeException(failure);
        }
    }

    /** Eating slows the ranger like a player using food, but must not freeze it. */
    private static void mealMove(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_KESTREL);
        ranger.getFoodData().setFoodLevel(15);
        FakePlayer player = opponent(test, new Vec3(45.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        Vec3 start = ranger.position();
        simulate(test, ranger, player, 45, tick -> {
            if (tick == 8) {
                test.assertTrue(ranger.getUseItem().is(Items.BREAD), "Did not start eating while far away");
            }
            if (tick == 30) {
                double moved = ranger.position().distanceTo(start);
                test.assertTrue(moved > 0.4 && moved < 2.5,
                        "Did not move at the eating slowdown: moved " + moved);
                test.assertTrue(!ranger.isSprinting(), "Sprinted while eating");
            }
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

    /** Same deck as the tournament; the low branches leave a one-way view of the middle treads. */
    private static void canopySteps(GameTestHelper test, boolean blind, boolean sealed) {
        int dir = blind ? -1 : 1;
        int x = blind ? 56 : 9;
        for (int i = 0; i <= 65; i++) {
            for (int z = 0; z < 25; z++) test.setBlock(i, 1, z, Blocks.GRASS_BLOCK);
        }
        BlockPos start = test.absolutePos(new BlockPos(x, 7, 12));
        ArenaBuilder.platform(test.getLevel(), start, start.getY() - 5, dir);
        if (sealed) {
            for (int i = 1; i <= 2; i++) {
                for (int z = 12; z <= 14; z++) test.setBlock(x - dir * i, 6, z, Blocks.STONE_BRICKS);
            }
        }
        for (int i = 13; i <= 19; i++) {
            for (int z = 9; z <= 16; z++) {
                test.setBlock(x + dir * i, 2, z, Blocks.GRASS_BLOCK);
            }
        }
        // The canopy reaches two blocks closer to the deck so the camper's
        // feet are hidden from above, while the lower eye line still sees the
        // ranger's stair treads. The relation is deliberately asymmetric.
        for (int i = 11; i <= 19; i++) {
            for (int z = 9; z <= 16; z++) {
                test.setBlock(x + dir * i, 5, z, Blocks.OAK_LEAVES.defaultBlockState()
                        .setValue(LeavesBlock.PERSISTENT, true));
            }
        }
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), x, 7, 12);
        ranger.setProfile(blind ? RangerProfile.EDGE_ROTATE_SWEEP : RangerProfile.EDGE_ROTATE_BOUND);
        ranger.setHomeTo(test.absolutePos(new BlockPos(33, 2, 12)), 48);
        ranger.enableArenaSurvey();
        Vec3 camp = new Vec3(x + dir * 17 + 0.5, 3, 13.45);
        FakePlayer player = opponent(test, blind ? camp : new Vec3(56.5, 7, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        Vec3 observer = test.absoluteVec(camp).add(0, player.getEyeHeight(), 0);
        Vec3 step = Vec3.atBottomCenterOf(start.offset(6 * dir, -2, 1));
        test.assertTrue(PositionQuery.clearSight(test.getLevel(), ranger, observer, step.add(0, 0.25, 0))
                && !PositionQuery.clearSight(test.getLevel(), ranger, observer, step.add(0, ranger.getEyeHeight(), 0)),
                "Fixture must expose legs before eyes");
        simulate(test, ranger, player, 260, new IntConsumer() {
            boolean descended;
            boolean reacquired;
            int exposed;
            int stairTicks;

            @Override public void accept(int tick) {
                if (tick == 6) {
                    if (!blind) test.assertTrue(ranger.getTarget() == player, "Missing initial sighting");
                    player.snapTo(test.absoluteVec(camp));
                    test.assertTrue(!ranger.hasLineOfSight(player), "Leaves did not obstruct sight");
                }
                if (tick < 6 || reacquired) return;
                Vec3 pos = test.relativeVec(ranger.position());
                if (pos.y < 3 && Math.abs(pos.x - x - 0.5) < 5) descended = true;
                if (!ranger.hasLineOfSight(player)) {
                    if (blind) test.assertTrue(ranger.getTarget() == null, "Tracked an unseen player");
                    if (PositionQuery.clearSight(test.getLevel(), ranger, observer, ranger.position().add(0, 0.25, 0))) {
                        exposed++;
                        if ((pos.x - x - 0.5) * dir > 4 && pos.y > 2.5) stairTicks++;
                    }
                } else if (ranger.getTarget() == player) {
                    if (sealed) {
                        test.assertTrue(!descended && stairTicks > 0 && stairTicks < 20,
                                "Failed to cross the only exit promptly: " + stairTicks + " exposed ticks");
                    } else {
                        test.assertTrue(descended && stairTicks == 0, "Missed the inside exit; exposed for " + stairTicks + " stair ticks");
                        test.assertTrue(exposed <= 5, "Lingered in a one-way view for " + exposed + " ticks");
                    }
                    reacquired = true;
                }
                if (tick == 260) test.assertTrue(reacquired, "Never found a clear view of the camper");
            }
        });
    }

    /** A harmless pass shouldn't cancel a draw. Use the free movement
     * immediately after release, or jump if the crossing comes earlier. */
    private static void slip(GameTestHelper test, boolean vault) {
        slip(test, vault, vault ? RangerProfile.EDGE_ROTATE_VAULT : RangerProfile.EDGE_ROTATE_FLOW);
    }

    private static void slip(GameTestHelper test, boolean vault, RangerProfile profile) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(profile);
        FakePlayer player = opponent(test, new Vec3(36.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 35, new IntConsumer() {
            boolean crossing;
            Vec3 from;

            @Override public void accept(int tick) {
                if (ranger.getTicksUsingItem() == 6) {
                    var miss = test.spawn(EntityTypes.ARROW, 23, 2, 16);
                    miss.setOwner(player);
                    miss.setDeltaMovement(-3, 0, 0);
                }
                if (ranger.getTicksUsingItem() == (vault ? 13 : 19) && !crossing) {
                    test.assertTrue(ranger.directSteps == 0, "Reacted to a distant miss");
                    from = ranger.position();
                    var incoming = test.spawn(EntityTypes.ARROW, 26, 2, 12);
                    incoming.setOwner(player);
                    incoming.snapTo(from.add(19, vault ? 1.3 : 1.65, 0));
                    incoming.setDeltaMovement(-3, 0, 0);
                    crossing = true;
                }
                if (tick == 35) {
                    test.assertTrue(crossing && ranger.arrowsFired == 1 && ranger.directSteps == 1
                                    && ranger.metrics().slipWalks == 1,
                            "Did not combine release with a sidestep: " + ranger.arrowsFired + "/" + ranger.directSteps);
                    boolean cleared = vault ? ranger.metrics().slipVaults == 1 : Math.abs(ranger.getZ() - from.z) > 0.6;
                    test.assertTrue(cleared && ranger.getHealth() == ranger.getMaxHealth(), "Did not clear the crossing");
                }
            }
        });
    }

    private static void footwork(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 10);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_BOUND);
        // Isolate normal movement controls from any competing navigation goal.
        ranger.inventory().set(0, ItemStack.EMPTY);
        ranger.inventory().set(1, ItemStack.EMPTY);
        ranger.setTarget(test.spawn(EntityTypes.COW, 20, 1, 10));
        Vec3 start = ranger.position();
        Vec3 across = new Vec3(1, 0, 0);
        TacticalPlan movement = new TacticalPlan();
        test.onEachTick(() -> {
            if (test.getTick() == 5) {
                test.setBlock(10, 1, 10, Blocks.BRICKS);
                test.assertTrue(!movement.step(test.getLevel(), ranger, across), "Steered through a wall");
                test.setBlock(10, 1, 10, Blocks.AIR);
                test.setBlock(10, 3, 10, Blocks.BRICKS);
                test.assertTrue(movement.step(test.getLevel(), ranger, across) && ranger.jumpSteps == 0,
                        "Expected a grounded step under a low ceiling");
                test.setBlock(10, 3, 10, Blocks.AIR);
                ranger.setSprinting(true);
                test.assertTrue(movement.step(test.getLevel(), ranger, across) && ranger.jumpSteps == 1,
                        "Did not choose the clear jump lane");
            }
            if (test.getTick() == 10) {
                test.assertTrue(ranger.getY() > start.y + 0.6 && ranger.getX() > start.x + 0.5,
                        "Movement controller did not perform the jump");
                test.succeed();
            }
        });
    }

    private static void refuge(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 10);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_REFUGE);
        for (int y = 1; y <= 4; y++) test.setBlock(10, y, 12, Blocks.OAK_LOG);
        FakePlayer player = opponent(test, new Vec3(35.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        simulate(test, ranger, player, 145, new IntConsumer() {
            boolean tired;
            boolean injured;
            int exposedAt;
            int paused;

            @Override public void accept(int tick) {
                if (!tired && ranger.getUseItem().is(Items.BOW) && fullyHidden(test, ranger, player.getEyePosition())) {
                    ranger.getFoodData().exhaust(24.5F);
                    tired = true;
                }
                if (!injured && ranger.getFoodData().getFoodLevel() < 20) {
                    ranger.setHealth(10);
                    injured = true;
                }
                if (ranger.getUseItem().is(Items.BREAD)) {
                    test.assertTrue(fullyHidden(test, ranger, player.getEyePosition()), "Walked out during meal");
                }
                if (exposedAt == 0 && ranger.restTicks >= 12) {
                    test.assertTrue(ranger.tuckedMeals == 1 && ranger.breadEaten == 1 && ranger.getHealth() > 10,
                            "Did not convert the meal into protected healing");
                    exposedAt = tick;
                    paused = ranger.restTicks;
                    for (int y = 1; y <= 4; y++) test.setBlock(10, y, 12, Blocks.AIR);
                }
                if (tick == 145) {
                    test.assertTrue(exposedAt > 0 && ranger.restTicks == paused && ranger.arrowsFired > 0,
                            "Did not break recovery and resume play when cover disappeared");
                }
            }
        });
    }

    private static void food(GameTestHelper test) {
        var level = test.getLevel();
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        var food = ranger.getFoodData();
        var inventory = ranger.inventory();
        test.assertTrue(inventory.get(2).is(Items.BREAD) && inventory.get(2).getCount() == 32,
                "Missing starting bread");
        FakePlayer player = opponent(test, new Vec3(38.5, 1, 12.5));
        try {
            player.setHealth(12);
            ranger.setHealth(12);
            // Same exhaustion inputs, including exact threshold, slow healing and starvation.
            for (int tick = 0; tick < 320; tick++) {
                float cost = tick == 0 ? 4 : tick >= 140 && tick < 162 ? 4.1F : 0;
                player.getFoodData().addExhaustion(cost);
                food.exhaust(cost);
                player.getFoodData().tick(player);
                food.tick(level, ranger);
                test.assertTrue(player.getFoodData().getFoodLevel() == food.getFoodLevel()
                        && player.getFoodData().getSaturationLevel() == food.getSaturationLevel()
                        && player.getHealth() == ranger.getHealth(), "Food diverged at tick " + tick);
                if (tick == 6) {
                    var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                    ranger.saveWithoutId(output);
                    food.exhaust(40);
                    food.tick(level, ranger);
                    ranger.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
                }
            }
        } finally {
            level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        }
        ranger.setSprinting(true);
        test.assertTrue(food.getFoodLevel() == 0 && !ranger.isSprinting(), "Starving ranger can sprint");
        test.onEachTick(() -> {
            if (test.getTick() == 20) {
                test.assertTrue(ranger.getUseItem().is(Items.BREAD) && inventory.get(2).getCount() == 32,
                        "Expected an unfinished meal");
                ranger.stopUsingItem();
            }
            if (test.getTick() == 61) {
                test.assertTrue(food.getFoodLevel() == 5 && food.getSaturationLevel() == 5
                        && inventory.get(2).getCount() == 31, "Interrupted meal spent bread or wrong nutrition");
            }
            if (test.getTick() == 165) {
                test.assertTrue(food.getFoodLevel() == 20 && inventory.get(2).getCount() == 28
                        && ranger.getMainHandItem().is(Items.BOW) && ranger.regenerated > 0,
                        "Failed to eat, regenerate and return to normal");
                inventory.set(2, ItemStack.EMPTY);
                var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                ranger.saveWithoutId(output);
                var saved = output.buildResult();
                ranger.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
                test.assertTrue(inventory.find(Items.BREAD) < 0, "Reload replenished empty supplies");
                saved.remove("foodLevel");
                ranger.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
                test.assertTrue(inventory.get(2).is(Items.BREAD) && inventory.get(2).getCount() == 32,
                        "Old inventory did not receive starting food");
                test.succeed();
            }
        });
    }

    private static void playerBow(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setNoAi(true);
        FakePlayer target = opponent(test, new Vec3(20.5, 1, 12.5));
        target.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        var level = test.getLevel();
        int[] stage = new int[1];
        double[] partialSpeed = new double[1];
        int bowDamage = ranger.getMainHandItem().getDamageValue();
        test.onEachTick(() -> {
            int tick = (int) test.getTick();
            if (tick == 2) ranger.startUsingItem(InteractionHand.MAIN_HAND);
            if (tick == 9 && stage[0] == 0) {
                int charge = ranger.getTicksUsingItem();
                test.assertTrue(charge >= 3 && charge < 20, "Unexpected partial charge: " + charge);
                var shot = RangerBow.partial(level, ranger, target, Vec3.ZERO, null);
                test.assertTrue(shot != null, "No player-style partial solution");
                partialSpeed[0] = BowItem.getPowerForTime(charge) * 3.0F;
                test.assertTrue(Math.abs(shot.speed() - partialSpeed[0]) < 1.0E-4, "Wrong player charge speed");
                test.assertTrue(RangerBow.launch(level, ranger, shot), "Partial launch failed");
                var arrows = level.getEntitiesOfClass(AbstractArrow.class, ranger.getBoundingBox().inflate(8),
                        arrow -> arrow.getOwner() == ranger);
                test.assertTrue(arrows.size() == 1, "Expected one partial arrow");
                AbstractArrow arrow = arrows.getFirst();
                test.assertTrue(!arrow.isCritArrow(), "A partial shot was marked critical");
                test.assertTrue(Math.abs(arrow.getDeltaMovement().length() - partialSpeed[0]) < 0.1,
                        "Arrow speed did not match the player bow");
                test.assertTrue(ranger.getMainHandItem().getDamageValue() > bowDamage, "Bow did not use durability");
                arrow.discard();
                ranger.stopUsingItem();
                stage[0] = 1;
            }
            if (tick == 11) ranger.startUsingItem(InteractionHand.MAIN_HAND);
            if (tick >= 31 && stage[0] == 1 && ranger.getTicksUsingItem() >= 20) {
                test.assertTrue(RangerBow.release(level, ranger, target, Vec3.ZERO, null), "Full release failed");
                var arrows = level.getEntitiesOfClass(AbstractArrow.class, ranger.getBoundingBox().inflate(8),
                        arrow -> arrow.getOwner() == ranger);
                test.assertTrue(arrows.size() == 1, "Expected one full arrow");
                AbstractArrow arrow = arrows.getFirst();
                test.assertTrue(arrow.isCritArrow(), "A full draw was not marked critical");
                test.assertTrue(Math.abs(arrow.getDeltaMovement().length() - 3.0) < 0.12,
                        "Full arrow did not use player launch speed");
                test.succeed();
            }
        });
    }

    private static void weakLethal(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setProfile(RangerProfile.EDGE_ROTATE_KESTREL_WEAK_LETHAL);
        FakePlayer player = opponent(test, new Vec3(15.5, 1, 12.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        player.startUsingItem(InteractionHand.MAIN_HAND);
        player.setHealth(2);
        simulate(test, ranger, player, 40, tick -> {
            if (tick == 40) {
                test.assertTrue(ranger.metrics().weakLethalShots > 0
                                && ranger.metrics().weakChargeTicks < 20 * ranger.metrics().weakShots,
                        "No partial lethal release: " + ranger.metrics().weakShots);
            }
        });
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
                        "Did not resume ranged play: hand=" + ranger.getMainHandItem()
                                + " fired=" + ranger.arrowsFired + " ammo=" + inventory.get(3).getCount()
                                + " charge=" + ranger.getTicksUsingItem());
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
            if (tick == 20) test.assertTrue(test.relativeVec(ranger.position()).z > 12.5,
                    "Initial movement was away from available low cover");
            if (tick == 100 || tick == 140) {
                test.assertTrue(ranger.hasLineOfSight(player) && !PositionQuery.clearSight(test.getLevel(), ranger,
                        player.getEyePosition(), ranger.position().add(0, 0.65, 0)), "Did not take and hold protected ground");
            }
            if (tick == 140) test.assertTrue(player.getHealth() < player.getMaxHealth(), "Did not use the protected view");
        });
    }
}
