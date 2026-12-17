package dev.alex.mobai.tournament;

import dev.alex.mobai.AlexAI;
import dev.alex.mobai.ranger.Ranger;
import java.util.function.Consumer;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/** GameTest validation for tournament layouts, roles and telemetry. */
public final class TournamentTests {
    private TournamentTests() {}

    public static void register(IEventBus bus) {
        DeferredRegister<Consumer<GameTestHelper>> tests =
                DeferredRegister.create(Registries.TEST_FUNCTION, AlexAI.ID);
        tests.register("tactical_arenas", () -> TournamentTests::tacticalArenas);
        tests.register("draw_metrics", () -> TournamentTests::drawMetrics);
        tests.register(bus);
    }

    private static void tacticalArenas(GameTestHelper test) {
        test.assertTrue(Scenario.select("heights,strongpoints", false).equals(Scenario.elevated())
                        && Scenario.select("heights,strongpoints", true).equals(Scenario.elevated())
                        && Scenario.heights().size() == 6 && Scenario.strongpoints().size() == 5,
                "Play and headless elevated schedules must match");
        var arenas = ArenaBuilder.validateTacticalArenas(test.getLevel());
        for (Arena arena : arenas) {
            for (Scenario scenario : Scenario.elevated()) {
                var match = scenario.against("merlin");
                test.assertTrue(match.opponent().equals("merlin") && match.opponentHealth() == scenario.rangerHealth()
                                && match.opponentFood() == scenario.rangerFood() && match.rangerHealth() == scenario.opponentHealth()
                                && match.rangerFood() == scenario.opponentFood(), "Role change lost starting resources");
                for (boolean left : new boolean[]{true, false}) {
                    var expected = arena.heights().starts(arena, scenario, left);
                    var positions = arena.heights().playerStarts(arena, match, !left, true);
                    test.assertTrue(positions[1].equals(expected[0]) && positions[0].equals(expected[1]),
                            "Player and candidate spawned in the wrong roles: " + scenario.id());
                }
            }
        }
        test.succeed();
    }

    private static void drawMetrics(GameTestHelper test) {
        Ranger ranger = test.spawn(AlexAI.RANGER.get(), 8, 1, 12);
        ranger.setNoAi(true);
        var position = new MatchMetrics.Position();
        ranger.startUsingItem(InteractionHand.MAIN_HAND);
        test.onEachTick(() -> {
            if (test.getTick() == 25 || test.getTick() == 51) {
                test.assertTrue(ranger.charge() >= 20, "Expected a full draw");
                ranger.stopUsingItem();
                if (test.getTick() == 51) ranger.arrowsFired++;
            }
            position.tick(ranger);
            if (test.getTick() == 26) ranger.startUsingItem(InteractionHand.MAIN_HAND);
            if (test.getTick() == 52) {
                var totals = ranger.metrics();
                test.assertTrue(totals.cancelledDraws == 1 && totals.lateCancels == 1 && totals.chargeLost == 20,
                        "A release counted as a cancellation, or charge loss exceeded the full draw");
                test.succeed();
            }
        });
    }
}
