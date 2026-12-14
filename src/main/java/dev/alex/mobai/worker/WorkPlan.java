package dev.alex.mobai.worker;

import dev.alex.mobai.ai.FieldNotes.Site;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.SpatialIndex.Resource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.neoforge.event.EventHooks;

/** Re-decompose from actual inventory after every step: completed prerequisites survive interruptions. */
record WorkPlan(String goal, Step step, BlockPos target, double score) {
    enum Step {
        EAT(null, 15), PICK_UP(null, 0), HARVEST(Resource.WHEAT, 10), CHOP(Resource.OAK, 45),
        PLANKS(null, 10), STICKS(null, 10), PICKAXE(Resource.TABLE, 20), BREAD(Resource.TABLE, 15),
        MINE(Resource.STONE, 35);

        final Resource resource;
        final int duration;
        Step(Resource resource, int duration) {
            this.resource = resource;
            this.duration = duration;
        }
    }

    static WorkPlan choose(ServerLevel level, Worker mob, long now) {
        var index = SpatialIndex.of(level);
        var sites = new EnumMap<Resource, Site>(Resource.class);
        boolean mayGather = EventHooks.canEntityGrief(level, mob) && level.getGameRules().get(GameRules.BLOCK_DROPS);
        for (Site site : mob.notes.sites()) {
            if (site.retryAfter() > now || !mob.isWithinHome(site.pos()) || !level.isLoaded(site.pos())
                    || !index.available(site.pos(), mob.getId()) || !mayGather && site.kind() != Resource.TABLE) continue;
            Site previous = sites.get(site.kind());
            if (previous == null || cost(mob, site, now) < cost(mob, previous, now)) sites.put(site.kind(), site);
        }

        SimpleContainer pack = mob.getInventory();
        List<WorkPlan> options = new ArrayList<>();
        int bread = pack.countItem(Items.BREAD);
        if (bread > 0 && (mob.hunger >= 50 || mob.getHealth() < mob.getMaxHealth())) {
            options.add(new WorkPlan("Recover", Step.EAT, null, 1 + mob.hunger / 100.0));
        }
        if (mob.canPickUpLoot() && EventHooks.canEntityGrief(level, mob)) {
            mob.getBrain().getMemory(MemoryModuleType.NEAREST_VISIBLE_WANTED_ITEM)
                    .filter(item -> item.isAlive() && !item.hasPickUpDelay() && mob.isWithinHome(item.blockPosition())
                            && mob.hasLineOfSight(item) && mob.wantsToPickUp(level, item.getItem()))
                    .ifPresent(item -> options.add(new WorkPlan("Gather", Step.PICK_UP, item.blockPosition(), 0.83)));
        }
        if (bread < 3) {
            boolean bake = pack.countItem(Items.WHEAT) >= 3 && sites.containsKey(Resource.TABLE);
            if (bake || pack.countItem(Items.WHEAT) < 9) {
                offer(options, sites, mob, now, "Food", bake ? Step.BREAD : Step.HARVEST,
                        0.56 + mob.hunger * 0.004 - bread * 0.08 + (bake ? 0.1 : 0));
            }
        }
        if (pack.countItem(Items.COBBLESTONE) < 8 && sites.containsKey(Resource.STONE)) {
            if (pack.countItem(Items.WOODEN_PICKAXE) > 0) {
                offer(options, sites, mob, now, "Stone", Step.MINE, 0.62);
            } else if (sites.containsKey(Resource.TABLE)) {
                boolean sticks = pack.countItem(Items.STICK) >= 2;
                int planks = pack.countItem(Items.OAK_PLANKS);
                Step next;
                if (planks < (sticks ? 3 : 5)) next = pack.countItem(Items.OAK_LOG) > 0 ? Step.PLANKS : Step.CHOP;
                else next = sticks ? Step.PICKAXE : Step.STICKS;
                offer(options, sites, mob, now, "Stone", next, 0.68);
            }
        }
        if (pack.countItem(Items.OAK_LOG) < 2 && pack.countItem(Items.OAK_PLANKS) == 0) {
            offer(options, sites, mob, now, "Wood", Step.CHOP, 0.4);
        }
        return options.stream().max(Comparator.comparingDouble(WorkPlan::score)).orElse(null);
    }

    private static double cost(Worker mob, Site site, long now) {
        return Math.sqrt(site.pos().distSqr(mob.blockPosition())) * 0.012 + site.failures() * 0.04
                + mob.notes.risk(site.pos(), now) + Math.clamp((now - site.seen()) / 24000.0, 0, 0.2);
    }

    private static void offer(List<WorkPlan> options, EnumMap<Resource, Site> sites, Worker mob,
                              long now, String goal, Step step, double utility) {
        if (step.resource == null) options.add(new WorkPlan(goal, step, null, utility));
        else if (sites.containsKey(step.resource)) {
            Site site = sites.get(step.resource);
            double score = utility - cost(mob, site, now);
            if (score > 0.1) options.add(new WorkPlan(goal, step, site.pos(), score));
        }
    }
}
