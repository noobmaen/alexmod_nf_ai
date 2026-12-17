package dev.alex.mobai.tournament;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * A controlled starting condition for a tournament bout. Scenarios remove the
 * need to wait for a health lead, a retreat or a recovery to happen naturally:
 * each pairing starts already in the situation being measured.
 *
 * <p>Health values are fractions of each mob's own maximum. Food is an absolute
 * level (0..20); a recovering opponent needs food and saturation, not just time.
 */
record Scenario(String id, float rangerHealth, float opponentHealth, int rangerFood, int opponentFood,
                String opponent, List<String> arenas, double shrink) {
    static List<Scenario> all() {
        return List.of(
                new Scenario("raider_open", 1, 1, 20, 20, "melee:raider_adaptive", List.of(), 0.55),
                new Scenario("raider_flank", 1, 1, 20, 20, "melee:raider_adaptive", List.of(), 0),
                new Scenario("raider_shadow", 1, 1, 20, 20, "melee:raider_ghost",
                        List.of("canopy", "ruins", "maze", "pillars"), 0),
                new Scenario("raider_undercroft", 1, 1, 20, 20, "melee:raider_adaptive", List.of(), 0),
                new Scenario("raider_cutoff", 1, 1, 20, 20, "melee:raider_adaptive", List.of(), 0),
                new Scenario("locked_angle", 1, 1, 20, 20, "bench_locked", List.of(), 0),
                new Scenario("layered_aperture", 1, 1, 20, 20, "bench_locked", List.of(), 0),
                new Scenario("wounded_camper", 1, 0.3F, 20, 20, "bench_locked", List.of(), 0),
                new Scenario("recovering_retreat", 1, 0.3F, 20, 20, "bench_sustain", List.of(), 0.55),
                new Scenario("equal_open", 1.0F, 1.0F, 20, 20,
                        "bench_erratic", List.of("plains", "hills"), 0.0),
                new Scenario("equal_forest", 1.0F, 1.0F, 20, 20,
                        "edge_rotate_sweep", List.of("canopy", "ruins", "maze"), 0.10),
                new Scenario("hp_advantage", 1.0F, 0.50F, 20, 20,
                        "bench_sustain", List.of("plains", "ruins", "town"), 0.0),
                new Scenario("hp_disadvantage", 0.45F, 1.0F, 20, 20,
                        "bench_bait", List.of("canopy", "ruins", "maze"), 0.0),
                new Scenario("recovering_enemy", 1.0F, 0.25F, 20, 20,
                        "bench_sustain", List.of("plains", "ruins", "town"), 0.0),
                new Scenario("both_critical", 0.30F, 0.25F, 20, 20,
                        "bench_erratic", List.of("plains", "hills"), 0.15),
                new Scenario("retreat_bait", 0.80F, 0.90F, 20, 20,
                        "bench_bait", List.of("canopy", "ruins", "maze"), 0.0),
                new Scenario("blind_corner", 1.0F, 1.0F, 20, 20,
                        "edge_rotate_sweep", List.of("maze", "ruins"), 0.20),
                new Scenario("known_peek", 1.0F, 1.0F, 20, 20,
                        "bench_camper", List.of("canopy", "ruins"), 0.30),
                new Scenario("feigned_weakness", 0.80F, 0.50F, 20, 20,
                        "bench_feign", List.of("plains", "ruins"), 0.0),
                new Scenario("erratic_mobile", 1.0F, 1.0F, 20, 20,
                        "bench_erratic", List.of("canopy", "hills", "town"), 0.0),
                new Scenario("pressure_mirror", 0.70F, 0.70F, 20, 20,
                        "planner_global", List.of("plains", "ruins", "maze"), 0.0),
                new Scenario("player_proxy", 1.0F, 1.0F, 20, 20,
                        "bench_erratic", List.of(), 0.0),
                new Scenario("player_strafe", 1, 1, 20, 20, "bench_skirmisher", List.of(), 0.55),
                new Scenario("player_pounce", 0.40F, 1, 20, 20, "bench_skirmisher", List.of(), 0.85));
    }

    /** Opt-in: these placements require the paired deck geometry. */
    static List<Scenario> heights() {
        List<String> maps = List.of("heights");
        return List.of(
                new Scenario("high_ground", 1, 1, 20, 20, "merlin_v1", maps, 0),
                new Scenario("bridge_duel", 1, 1, 20, 20, "edge_rotate_kestrel", maps, 0),
                new Scenario("tower_assault", 1, 1, 20, 20, "merlin_v1", maps, 0),
                new Scenario("stair_ambush", 1, 1, 20, 20, "melee:raider_adaptive", maps, 0),
                new Scenario("crossfire", 1, 1, 20, 20, "merlin_v1", maps, 0),
                new Scenario("recovery_pressure", 0.55F, 1, 13, 20, "edge_rotate_kestrel", maps, 0));
    }

    boolean requiresHeights() { return arenas.contains("heights"); }

    static List<Scenario> strongpoints() {
        List<String> maps = List.of("heights");
        return List.of(
                new Scenario("watch_defence", 1, 1, 20, 20, "melee:raider_adaptive", maps, 0),
                new Scenario("watch_race", 1, 1, 20, 20, "melee:raider_adaptive", maps, 0),
                new Scenario("watch_flank", 1, 1, 20, 20, "melee:raider_ghost", maps, 0),
                new Scenario("watch_breach", 1, 1, 20, 20, "melee:raider_adaptive", maps, 0),
                new Scenario("watch_assault", 1, 1, 20, 20, "merlin_duel", maps, 0));
    }

    static List<Scenario> elevated() {
        return Stream.concat(heights().stream(), strongpoints().stream()).toList();
    }

    /** Play and tournament accept the same groups and individual IDs. */
    static List<Scenario> select(String names, boolean diagnostics) {
        var selected = new ArrayList<Scenario>();
        for (String token : names.split(",")) {
            String name = token.trim();
            if (name.isEmpty()) continue;
            switch (name.toLowerCase(Locale.ROOT)) {
                case "heights" -> selected.addAll(heights());
                case "strongpoints" -> selected.addAll(strongpoints());
                case "all" -> selected.addAll(all());
                case "raider" -> all().stream().filter(s -> s.id().startsWith("raider_")).forEach(selected::add);
                default -> selected.add(diagnostics && (name.startsWith("raider_trade") || name.equals("raider_contact"))
                        ? diagnostic(name) : byId(name));
            }
        }
        return selected;
    }

    /** In a play series the first role belongs to the player. Swap the
     * resources as well as the spawns when testing a ranger as candidate. */
    Scenario against(String ranger) {
        if (!requiresHeights()) throw new IllegalArgumentException("Role reversal requires a heights scenario");
        return new Scenario(id, opponentHealth, rangerHealth, opponentFood, rangerFood, ranger, arenas, shrink);
    }

    /** Previous rush benchmarks, kept for explicit comparisons with older runs. */
    static List<Scenario> legacy() {
        return List.of(
                new Scenario("covered_rush", 1, 1, 20, 20, "melee:rush", List.of(), 0),
                new Scenario("zigzag_rush", 1, 1, 20, 20, "melee:rush", List.of(), 0),
                new Scenario("armored_rush", 1, 1, 20, 20, "melee:rush", List.of(), 0.55),
                new Scenario("weapon_switch", 1, 1, 20, 20, "melee:rush", List.of(), 0.55),
                new Scenario("spiral_rush", 1, 1, 20, 20, "melee:rush", List.of(), 0),
                new Scenario("wounded_rusher", 1, 0.45F, 20, 20, "melee:rush", List.of(), 0.65));
    }

    /** Headless diagnostics: control the cost of reaching contact separately
     * from the damage race. Kept out of player sessions and the normal suite. */
    static Scenario diagnostic(String id) {
        float hp = switch (id) {
            case "raider_trade", "raider_contact" -> 1;
            case "raider_trade_15" -> 0.75F;
            case "raider_trade_10" -> 0.5F;
            case "raider_trade_5" -> 0.25F;
            default -> throw new IllegalArgumentException("Unknown diagnostic: " + id);
        };
        return new Scenario(id, 1, hp, 20, 20, "melee:raider_adaptive", List.of("plains"), 0);
    }

    static Scenario byId(String id) {
        for (Scenario scenario : all()) {
            if (scenario.id().equalsIgnoreCase(id)) return scenario;
        }
        for (Scenario scenario : legacy()) {
            if (scenario.id().equalsIgnoreCase(id)) return scenario;
        }
        for (Scenario scenario : elevated()) {
            if (scenario.id().equalsIgnoreCase(id)) return scenario;
        }
        throw new IllegalArgumentException("Unknown scenario: " + id);
    }

    /** Prefix matching lets a scenario select every copy of an arena layout. */
    boolean accepts(Arena arena) {
        if (arenas.isEmpty()) return true;
        for (String name : arenas) {
            if (arena.name().equals(name) || arena.name().startsWith(name + "-")) return true;
        }
        return false;
    }
}
