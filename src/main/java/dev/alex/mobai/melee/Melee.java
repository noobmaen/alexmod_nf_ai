package dev.alex.mobai.melee;

import dev.alex.mobai.ai.BoutSurvey;
import dev.alex.mobai.ai.CombatInventory;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.Duelist;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/** Fast melee duelist used to pressure the ranger in tournament bouts. */
public final class Melee extends Monster implements Duelist {
    private final CombatInventory inventory = new CombatInventory(this);
    final CoverMemory terrain = new CoverMemory();
    public int edgesPassed;
    private MeleeProfile profile = MeleeProfile.DEFAULT;
    private int bout;

    public Melee(EntityType<? extends Melee> type, Level level) {
        super(type, level);
        moveControl = new MeleeMoveControl(this);
        inventory.set(0, new ItemStack(Items.IRON_SWORD));
        getNavigation().setMaxVisitedNodesMultiplier(0.5F);
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.FOLLOW_RANGE, 96)
                .add(Attributes.MAX_HEALTH, 24)
                .add(Attributes.MOVEMENT_SPEED, 0.13)
                .add(Attributes.ATTACK_DAMAGE, 6)
                .add(Attributes.ATTACK_KNOCKBACK, 0.8)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.2);
    }

    @Override
    protected float getFlyingSpeed() {
        return isSprinting() ? 0.026F : super.getFlyingSpeed();
    }

    public MeleeProfile profile() {
        return profile;
    }

    @Override public CombatInventory inventory() { return inventory; }

    void edgeStep(Vec3 destination) {
        ((MeleeMoveControl) moveControl).edgeStep(destination);
    }

    public void setProfile(MeleeProfile profile) {
        this.profile = profile == null ? MeleeProfile.DEFAULT : profile;
    }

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

    @Override
    public boolean removeWhenFarAway(double distSqr) {
        return getTarget() == null || distSqr > 96 * 96;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        inventory.save(output);
        terrain.save(output);
        output.putString("MeleeProfile", profile.id());
        if (bout != 0) output.putInt("MeleeBout", bout);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        profile = MeleeProfile.byId(input.getStringOr("MeleeProfile", MeleeProfile.DEFAULT.id()));
        bout = input.getIntOr("MeleeBout", 0);
        inventory.load(input, Items.IRON_SWORD, null);
        terrain.load(input);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeGoal(this));
        goalSelector.addGoal(2, new BoutSurvey(this));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }
}
