package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.BoutSurvey;
import dev.alex.mobai.ai.CombatInventory;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.Duelist;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

public final class Ranger extends Monster implements Duelist {
    static final int SIGHT = 112;
    private static final float WALK_SPEED = 0.1F;
    private RangerProfile profile = RangerProfile.DEFAULT;
    private final CombatInventory inventory = new CombatInventory(this);
    final CoverMemory terrain = new CoverMemory();
    private int bout;
    /** Counted for tournament telemetry; never read by the AI. */
    public int arrowsFired;
    public int meleeHits;
    public int peekShots;
    public int coverChanges;
    public int sideSwaps;
    public int rotateTries;
    public long planNanos;

    public Ranger(EntityType<? extends Ranger> type, Level level) {
        super(type, level);
        moveControl = new RangerMoveControl(this);
        inventory.set(0, new ItemStack(Items.BOW));
        inventory.set(1, new ItemStack(Items.IRON_SWORD));
        getNavigation().setMaxVisitedNodesMultiplier(0.2F);
        applyEquipment();
    }

    public RangerProfile profile() {
        return profile;
    }

    @Override public CombatInventory inventory() { return inventory; }

    void edgeStep(Vec3 destination) {
        ((RangerMoveControl) moveControl).edgeStep(destination);
    }

    public void setProfile(RangerProfile profile) {
        this.profile = profile == null ? RangerProfile.DEFAULT : profile;
        applyEquipment();
    }

    private void applyEquipment() {
        int slot = inventory.find(Items.BOW);
        if (slot < 0) return;
        ItemStack bow = inventory.get(slot);
        if (!profile.punch()) {
            bow.remove(DataComponents.ENCHANTMENTS);
            return;
        }
        try {
            var punch = level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PUNCH);
            ItemEnchantments.Mutable enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            enchantments.set(punch, 2);
            bow.set(DataComponents.ENCHANTMENTS, enchantments.toImmutable());
        } catch (RuntimeException ignored) {
            // Enchantment lookup is server-registry dependent; the bow still works without it.
        }
    }

    /** 0 means normal gameplay; non-zero restricts perception to the same duel. */
    @Override
    public int bout() {
        return bout;
    }

    @Override
    public void setBout(int bout) {
        this.bout = bout;
    }

    @Override
    public String fighterId() {
        return profile.id();
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes().add(Attributes.FOLLOW_RANGE, SIGHT)
                .add(Attributes.MAX_HEALTH, 28).add(Attributes.MOVEMENT_SPEED, WALK_SPEED);
    }

    @Override
    protected float getFlyingSpeed() {
        return isSprinting() ? 0.026F : super.getFlyingSpeed();
    }

    @Override
    public boolean removeWhenFarAway(double distSqr) {
        return getTarget() == null || distSqr > SIGHT * SIGHT;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        inventory.save(output);
        terrain.save(output);
        output.putBoolean("RangerPlayerMovement", true);
        output.putString("RangerProfile", profile.id());
        if (bout != 0) output.putInt("RangerBout", bout);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        profile = RangerProfile.byId(input.getStringOr("RangerProfile", RangerProfile.DEFAULT.id()));
        bout = input.getIntOr("RangerBout", 0);
        applyEquipment();
        // Old saves persist the original base speed even after changing the entity defaults.
        if (!input.getBooleanOr("RangerPlayerMovement", false) && getAttributeBaseValue(Attributes.MOVEMENT_SPEED) == 0.30) {
            getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(WALK_SPEED);
        }
        inventory.load(input, Items.BOW, Items.IRON_SWORD);
        terrain.load(input);
        applyEquipment();
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new RangerGoal(this));
        goalSelector.addGoal(2, new BoutSurvey(this, level -> profile == RangerProfile.PLANNER_GLOBAL
                ? RegionPlan.opening(level, this) : null));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }
}
