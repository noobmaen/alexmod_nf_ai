package dev.alex.mobai.ai;

import net.minecraft.core.NonNullList;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Nine hotbar slots and three storage rows. Vanilla equipment owns the selected stack. */
public final class CombatInventory {
    public static final int HOTBAR = 9;
    public static final int SIZE = 36;
    private final NonNullList<ItemStack> slots = NonNullList.withSize(SIZE, ItemStack.EMPTY);
    private final Mob owner;
    private int selected;

    public CombatInventory(Mob owner) {
        this.owner = owner;
    }

    public ItemStack get(int slot) {
        return slot == selected ? owner.getMainHandItem() : slots.get(slot);
    }

    public void set(int slot, ItemStack stack) {
        if (slot == selected) {
            owner.stopUsingItem();
            owner.setItemSlot(EquipmentSlot.MAINHAND, stack);
        } else {
            slots.set(slot, stack);
        }
    }

    public int find(Item item) {
        for (int i = 0; i < HOTBAR; i++) {
            if (get(i).is(item)) return i;
        }
        return -1;
    }

    public boolean equip(Item item) {
        if (owner.getMainHandItem().is(item)) return true;
        int slot = find(item);
        if (slot < 0) return false;
        select(slot);
        return true;
    }

    /** Move a reserve stack into the hotbar without losing either stack. */
    public void swap(int first, int second) {
        if (first == second) return;
        ItemStack a = get(first);
        ItemStack b = get(second);
        set(first, b);
        set(second, a);
    }

    public void select(int slot) {
        if (slot < 0 || slot >= HOTBAR) throw new IllegalArgumentException("Invalid hotbar slot " + slot);
        if (slot == selected) return;
        owner.stopUsingItem();
        slots.set(selected, owner.getMainHandItem());
        selected = slot;
        owner.setItemSlot(EquipmentSlot.MAINHAND, slots.set(selected, ItemStack.EMPTY));
    }

    public void save(ValueOutput output) {
        ValueOutput inventory = output.child("CombatInventory");
        inventory.putInt("Selected", selected);
        ContainerHelper.saveAllItems(inventory, slots);
    }

    /** Old saves have only vanilla equipment. Preserve it and supply the new secondary slot once. */
    public void load(ValueInput input, Item primary, Item secondary) {
        slots.clear();
        selected = 0;
        var saved = input.child("CombatInventory");
        if (saved.isPresent()) {
            selected = Math.clamp(saved.get().getIntOr("Selected", 0), 0, HOTBAR - 1);
            ContainerHelper.loadAllItems(saved.get(), slots);
            slots.set(selected, ItemStack.EMPTY);
        } else {
            if (owner.getMainHandItem().isEmpty()) set(0, new ItemStack(primary));
            if (secondary != null && !get(0).is(secondary)) set(1, new ItemStack(secondary));
        }
    }
}
