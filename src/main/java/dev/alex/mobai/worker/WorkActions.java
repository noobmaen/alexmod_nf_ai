package dev.alex.mobai.worker;

import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.SpatialIndex.Resource;
import dev.alex.mobai.worker.WorkPlan.Step;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.neoforge.common.CommonHooks;

final class WorkActions {
    static boolean perform(ServerLevel level, Worker mob, WorkPlan task) {
        return switch (task.step()) {
            case EAT -> {
                if (mob.getInventory().removeItemType(Items.BREAD, 1).isEmpty()) yield false;
                mob.heal(4);
                mob.hunger = Math.max(0, mob.hunger - 50);
                mob.playSound(SoundEvents.GENERIC_EAT.value());
                yield true;
            }
            case HARVEST, CHOP, MINE -> gather(level, mob, task);
            case PLANKS -> craft(level, mob, Items.OAK_PLANKS, 1, Items.OAK_LOG);
            case STICKS -> craft(level, mob, Items.STICK, 1, Items.OAK_PLANKS, Items.OAK_PLANKS);
            case BREAD -> craft(level, mob, Items.BREAD, 3, Items.WHEAT, Items.WHEAT, Items.WHEAT);
            case PICKAXE -> craft(level, mob, Items.WOODEN_PICKAXE, 3,
                    Items.OAK_PLANKS, Items.OAK_PLANKS, Items.OAK_PLANKS,
                    Items.AIR, Items.STICK, Items.AIR,
                    Items.AIR, Items.STICK, Items.AIR);
            case PICK_UP -> false; // Handled by Mob's pickup tick.
        };
    }

    private static boolean gather(ServerLevel level, Worker mob, WorkPlan task) {
        BlockPos pos = task.target();
        BlockState state = level.getBlockState(pos);
        if (Resource.identify(state) != task.step().resource || !level.getGameRules().get(GameRules.BLOCK_DROPS)
                || !CommonHooks.canEntityDestroy(level, pos, mob)) return false;
        SimpleContainer pack = mob.getInventory();
        ItemStack tool = ItemStack.EMPTY;
        if (task.step() == Step.MINE) {
            if (!level.getBlockState(pos.above()).isAir() || pos.getY() < mob.getHomePosition().getY()) return false;
            tool = pack.getItems().stream().filter(stack -> stack.is(Items.WOODEN_PICKAXE)).findFirst().orElse(ItemStack.EMPTY);
            if (tool.isEmpty() || !tool.isCorrectToolForDrops(state)) return false;
        }
        List<ItemStack> drops = Block.getDrops(state, level, pos, null, mob, tool);
        if (!level.destroyBlock(pos, false, mob)) return false;
        if (!tool.isEmpty()) tool.hurtAndBreak(1, level, mob, _ -> {});
        drops.forEach(stack -> mob.collect(level, stack));
        if (task.step() == Step.HARVEST && pack.countItem(Items.WHEAT_SEEDS) > 0
                && level.isEmptyBlock(pos) && Blocks.WHEAT.defaultBlockState().canSurvive(level, pos)
                && level.setBlock(pos, Blocks.WHEAT.defaultBlockState(), Block.UPDATE_ALL)) {
            pack.removeItemType(Items.WHEAT_SEEDS, 1);
            level.gameEvent(mob, GameEvent.BLOCK_PLACE, pos);
            mob.playSound(SoundEvents.CROP_PLANTED);
        }
        SpatialIndex.of(level).invalidate(pos);
        mob.notes.forget(pos);
        return true;
    }

    /** Match a real server recipe with copies of actual ingredients before consuming anything. */
    private static boolean craft(ServerLevel level, Worker mob, Item expected, int width, Item... pattern) {
        SimpleContainer pack = mob.getInventory();
        int[] used = new int[pack.getContainerSize()];
        List<ItemStack> inputs = new ArrayList<>();
        for (Item item : pattern) {
            if (item == Items.AIR) {
                inputs.add(ItemStack.EMPTY);
                continue;
            }
            int slot = 0;
            while (slot < used.length && (!pack.getItem(slot).is(item) || pack.getItem(slot).getCount() <= used[slot])) slot++;
            if (slot == used.length) return false;
            used[slot]++;
            inputs.add(pack.getItem(slot).copyWithCount(1));
        }
        CraftingInput input = CraftingInput.of(width, pattern.length / width, inputs);
        var match = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level);
        if (match.isEmpty()) return false;
        var recipe = match.get().value();
        ItemStack output = recipe.assemble(input);
        if (!output.is(expected)) return false;
        var remainders = recipe.getRemainingItems(input);
        for (int i = 0; i < used.length; i++) if (used[i] > 0) pack.removeItem(i, used[i]);
        mob.collect(level, output);
        for (ItemStack stack : remainders) if (!stack.isEmpty()) mob.collect(level, stack);
        return true;
    }
}
