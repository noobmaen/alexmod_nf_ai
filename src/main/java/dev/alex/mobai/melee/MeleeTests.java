package dev.alex.mobai.melee;

import com.mojang.authlib.GameProfile;
import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.tactical.TacticalPathfinder;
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
import net.minecraft.world.entity.Mob;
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
        tests.register("melee_reach", () -> MeleeTests::reach);
        tests.register("raider_chase", () -> MeleeTests::raiderChase);
        tests.register("duel", () -> MeleeTests::duel);
        tests.register("blind_start", () -> MeleeTests::blindStart);
        tests.register("melee_edge", () -> MeleeTests::edge);
        tests.register("raider_cover", () -> MeleeTests::raiderCover);
        tests.register("raider_wall", () -> MeleeTests::raiderWall);
        tests.register("tactical_route", () -> MeleeTests::tacticalRoute);
        tests.register("tactical_player", () -> MeleeTests::tacticalPlayer);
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

    /** All combat mobs use the player's hitbox reach at 90% of its range. */
    private static void reach(GameTestHelper test) {
        Melee melee = test.spawn(AlexAI.MELEE.get(), 8, 1, 8);
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 16);
        FakePlayer player = opponent(test, new Vec3(11.3, 1, 8.5));
        for (Mob attacker : new Mob[]{melee, ranger}) {
            player.snapTo(attacker.getX() + 2.8, attacker.getY(), attacker.getZ());
            double near = Math.sqrt(player.getBoundingBox().distanceToSqr(attacker.getEyePosition()));
            test.assertTrue(near <= 2.7 && attacker.isWithinMeleeAttackRange(player),
                    "Expected a hit at eye-to-hitbox distance " + near);
            player.snapTo(attacker.getX() + 3.2, attacker.getY(), attacker.getZ());
            double far = Math.sqrt(player.getBoundingBox().distanceToSqr(attacker.getEyePosition()));
            test.assertTrue(far > 2.7 && !attacker.isWithinMeleeAttackRange(player),
                    "Expected no hit at eye-to-hitbox distance " + far);
        }
        test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        melee.discard();
        ranger.discard();
        test.succeed();
    }

    /** An open-ground raider closes directly, without close-range path turns. */
    private static void raiderChase(GameTestHelper test) {
        Melee melee = test.spawn(AlexAI.MELEE.get(), 4, 1, 4);
        melee.setProfile(MeleeProfile.RAIDER);
        FakePlayer player = opponent(test, new Vec3(4.5, 1, 20.5));
        melee.setHomeTo(test.absolutePos(new BlockPos(12, 1, 12)), 48);
        melee.setApproachHint(player.blockPosition());
        melee.armoredRush(false, player.blockPosition());
        boolean[] damaged = {false};
        Vec3[] previous = {melee.position()};
        Vec3[] previousDirection = {null};
        int[] turns = {0};
        test.onEachTick(() -> {
            Vec3 position = melee.position();
            Vec3 step = position.subtract(previous[0]);
            step = new Vec3(step.x, 0, step.z);
            if (player.getHealth() < player.getMaxHealth()) damaged[0] = true;
            double gap = melee.distanceTo(player);
            if (!damaged[0] && gap < 9 && gap > 2.7 && step.lengthSqr() > 0.0009) {
                Vec3 direction = step.normalize();
                if (previousDirection[0] != null && previousDirection[0].dot(direction) < 0) turns[0]++;
                previousDirection[0] = direction;
            }
            previous[0] = position;
            if (test.getTick() != 160) return;
            test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            melee.discard();
            test.assertTrue(damaged[0], "Raider did not reach the open target: pos=" + melee.position()
                    + " target=" + player.position() + " direct=" + melee.raiderDirectTicks
                    + " plans=" + melee.raiderPlans + " commits=" + melee.raiderCommits);
            test.assertTrue(melee.raiderDirectTicks > 0, "Raider did not use direct steering");
            test.assertTrue(turns[0] <= 2, "Raider turned on its heels near the target: " + turns[0]);
            test.succeed();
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

    /** The raider plans across the arena and reaches a target behind trunks. */
    private static void raiderCover(GameTestHelper test) {
        BlockPos[] posts = {new BlockPos(9, 1, 8), new BlockPos(12, 1, 13),
                new BlockPos(15, 1, 17), new BlockPos(19, 1, 21)};
        for (BlockPos post : posts) {
            for (int dy = 0; dy < 4; dy++) test.setBlock(post.above(dy), Blocks.OAK_LOG);
        }
        Melee melee = test.spawn(AlexAI.MELEE.get(), 4, 1, 6);
        melee.setProfile(MeleeProfile.RAIDER);
        melee.setHomeTo(test.absolutePos(new BlockPos(16, 1, 16)), 48);
        FakePlayer player = opponent(test, new Vec3(27.5, 1, 24.5));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        player.startUsingItem(InteractionHand.MAIN_HAND);
        melee.setApproachHint(player.blockPosition());
        boolean[] damaged = {false};
        test.onEachTick(() -> {
            if (player.getHealth() < player.getMaxHealth()) damaged[0] = true;
            if (test.getTick() != 600) return;
            test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            melee.discard();
            test.assertTrue(melee.raiderPlans > 0, "Raider never planned a route");
            test.assertTrue(melee.raiderRouteLength > 0, "Raider planned an empty route");
            test.assertTrue(damaged[0], "Raider never reached the target behind cover: pos=" + melee.position()
                    + " target=" + melee.getTarget() + " player=" + player.position()
                    + " plans=" + melee.raiderPlans + " route=" + melee.raiderRouteLength
                    + " index=" + melee.raiderRouteIndex + " stage=" + melee.raiderStageTicks
                    + " commits=" + melee.raiderCommits + " hidden=" + melee.raiderHiddenTicks
                    + " exposed=" + melee.raiderExposedTicks);
            test.succeed();
        });
    }

    /** A solid wall forces the planned route around an end rather than through it. */
    private static void raiderWall(GameTestHelper test) {
        for (int z = 4; z <= 20; z++) {
            for (int y = 1; y <= 4; y++) test.setBlock(18, y, z, Blocks.STONE);
        }
        Melee melee = test.spawn(AlexAI.MELEE.get(), 4, 1, 12);
        melee.setProfile(MeleeProfile.RAIDER);
        melee.setHomeTo(test.absolutePos(new BlockPos(16, 1, 12)), 48);
        FakePlayer player = opponent(test, new Vec3(28.5, 1, 12.5));
        melee.setApproachHint(player.blockPosition());
        boolean[] damaged = {false};
        test.onEachTick(() -> {
            if (player.getHealth() < player.getMaxHealth()) damaged[0] = true;
            if (test.getTick() != 620) return;
            test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            melee.discard();
            test.assertTrue(melee.raiderPlans > 0, "Raider never planned around the wall");
            test.assertTrue(damaged[0], "Raider did not find a route around the wall: pos=" + melee.position()
                    + " target=" + melee.getTarget() + " player=" + player.position()
                    + " plans=" + melee.raiderPlans + " route=" + melee.raiderRouteLength
                    + " index=" + melee.raiderRouteIndex + " stage=" + melee.raiderStageTicks
                    + " commits=" + melee.raiderCommits + " hidden=" + melee.raiderHiddenTicks
                    + " exposed=" + melee.raiderExposedTicks);
            test.succeed();
        });
    }

    /** A player-built wall shields a longer, parallel lane. Removing it must
     * change the next decision, even within the same tick. */
    private static void tacticalRoute(GameTestHelper test) {
        Melee mob = test.spawn(AlexAI.MELEE.get(), 4, 1, 10);
        mob.setNoAi(true);
        BlockPos goal = test.absolutePos(new BlockPos(32, 1, 10));
        Vec3 observer = test.absoluteVec(new Vec3(18.5, 2.6, 2.5));
        for (int x = 6; x <= 30; x++) {
            for (int y = 1; y <= 3; y++) test.setBlock(x, y, 12, Blocks.STONE);
        }
        var policy = new TacticalPathfinder.Policy(2.5, 0, 0, 1, Vec3.ZERO);
        var hidden = TacticalPathfinder.find(test.getLevel(), mob, goal, observer, policy, null);
        test.assertTrue(hidden != null && hidden.path().canReach() && hidden.detour()
                        && hidden.longest() < 12,
                "Did not trade travel for a long concealed crossing: " + hidden);
        for (int x = 6; x <= 30; x++) {
            for (int y = 1; y <= 3; y++) test.setBlock(x, y, 12, Blocks.AIR);
        }
        var open = TacticalPathfinder.find(test.getLevel(), mob, goal, observer, policy, null);
        test.assertTrue(open != null && !open.detour() && open.path().canReach()
                        && open.exposed() > hidden.exposed() + 10,
                "Route still depends on removed terrain: " + open);
        mob.discard();
        test.succeed();
    }

    /** Ordinary survival target, no arena, home or approach hint. The player
     * breaks sight behind a newly placed wall during pursuit. */
    private static void tacticalPlayer(GameTestHelper test) {
        Melee mob = test.spawn(AlexAI.MELEE.get(), 4, 1, 12);
        mob.setProfile(MeleeProfile.RAIDER_ADAPTIVE);
        FakePlayer player = opponent(test, new Vec3(30.5, 1, 12.5));
        test.onEachTick(() -> {
            if (test.getTick() == 16) {
                test.assertTrue(mob.getTarget() == player && mob.raiderPlans > 0, "No unhinted acquisition");
                for (int z = 5; z <= 18; z++) {
                    for (int y = 1; y <= 4; y++) test.setBlock(17, y, z, Blocks.STONE);
                }
            }
            if (test.getTick() == 22) test.assertTrue(!mob.targetVisible, "Player visible through a wall");
            if (test.getTick() > 22 && mob.meleeHits > 0) {
                test.assertTrue(mob.raiderPlans > 1, "Did not update the obstructed route");
                test.getLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
                mob.discard();
                test.succeed();
            }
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
