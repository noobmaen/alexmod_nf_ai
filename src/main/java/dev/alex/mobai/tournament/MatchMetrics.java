package dev.alex.mobai.tournament;

import com.google.gson.Gson;
import dev.alex.mobai.ranger.Ranger;
import net.minecraft.world.entity.Mob;

final class MatchMetrics {
    private static final Gson JSON = new Gson();

    static String json(Mob mob) {
        return mob instanceof Ranger ranger ? JSON.toJson(ranger.metrics()) : "{}";
    }
}
