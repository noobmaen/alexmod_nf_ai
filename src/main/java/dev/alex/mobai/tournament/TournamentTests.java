package dev.alex.mobai.tournament;

import dev.alex.mobai.AlexAI;
import java.util.function.Consumer;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/** GameTest-only validation for generated tournament layouts. */
public final class TournamentTests {
    private TournamentTests() {}

    public static void register(IEventBus bus) {
        DeferredRegister<Consumer<GameTestHelper>> tests =
                DeferredRegister.create(Registries.TEST_FUNCTION, AlexAI.ID);
        tests.register("tactical_arenas", () -> TournamentTests::tacticalArenas);
        tests.register(bus);
    }

    private static void tacticalArenas(GameTestHelper test) {
        ArenaBuilder.validateTacticalArenas(test.getLevel());
        test.succeed();
    }
}
