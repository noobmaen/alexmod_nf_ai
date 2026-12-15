package dev.alex.mobai.melee;

import dev.alex.mobai.ai.BoutSurvey;
import dev.alex.mobai.ai.CombatInventory;
import dev.alex.mobai.ai.CombatRange;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.Duelist;
import dev.alex.mobai.ranger.Ranger;
import dev.alex.mobai.ranger.RangerFood;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/** Fast melee duelist used to pressure the ranger in tournament bouts. */
public final class Melee extends Monster implements Duelist {
    public static final int ARMORED_COOLDOWN = 13;
    private final CombatInventory inventory = new CombatInventory(this);
    final CoverMemory terrain = new CoverMemory();
    public int edgesPassed;
    private MeleeProfile profile = MeleeProfile.DEFAULT;
    private int bout;
    private BlockPos opening;
    private BlockPos approachHint;
    private BlockPos departureHint;
    boolean armored;
    boolean targetVisible;
    public int raiderPlans;
    public int raiderDirectTicks;
    public int raiderHiddenTicks;
    public int raiderExposedTicks;
    public int raiderRouteLength;
    public int raiderRouteIndex;
    public int raiderStageTicks;
    public int raiderFlankDeg;
    public int raiderCommits;
    public int meleeDodges;
    public int meleeJinks;
    public long planNanos;
    public int detours;
    public int routeFailures;
    public int routeExpansions;
    public int intercepts;
    public int meleeHits;
    public int firstHit = -1;
    boolean coveredRoute;
    public int lastHurtByTarget = -1;
    private LivingEntity lastAttacker;
    private int lastAttackerAt = -1;
    private Vec3 lastAttackerPos;

    public LivingEntity lastAttacker() {
        return lastAttacker;
    }

    public int lastAttackerAt() {
        return lastAttackerAt;
    }

    public Vec3 lastAttackerPos() {
        return lastAttackerPos;
    }
    private RangerFood rushFood;
    private boolean shieldRaised;

    public boolean hasShield() {
        return getItemBySlot(EquipmentSlot.OFFHAND).is(Items.SHIELD);
    }

    public void shieldUp(boolean up) {
        if (up == shieldRaised) return;
        shieldRaised = up;
        if (up) {
            startUsingItem(InteractionHand.OFF_HAND);
        } else {
            stopUsingItem();
        }
    }

    public void setRushRoute(Goal route) {
        rushFood = new RangerFood();
        goalSelector.addGoal(0, route);
    }

    public void setApproachHint(BlockPos hint) {
        approachHint = hint;
    }

    public BlockPos approachHint() {
        return approachHint;
    }

    public void clearApproachHint() {
        approachHint = null;
    }

    public void setDepartureHint(BlockPos hint) {
        departureHint = hint;
    }

    public BlockPos departureHint() {
        return departureHint;
    }

    public void clearDepartureHint() {
        departureHint = null;
    }

    @Override public void tick() {
        super.tick();
        if (rushFood != null && isAlive() && level() instanceof ServerLevel level) rushFood.tick(level, this);
        if (profile.tactical()) return;
        // A shield is for arrows, not a melee wall. If an attacker is already
        // inside sword range, lower it and acknowledge them even when the
        // eye-to-eye targeting test is blocked at the platform lip.
        LivingEntity close = null;
        for (var candidate : level().players()) {
            if (!candidate.isAlive() || candidate.isCreative()
                    || candidate.isSpectator() || isAlliedTo(candidate)) continue;
            if (distanceToSqr(candidate) <= 5.0 * 5.0 && (close == null
                    || distanceToSqr(candidate) < distanceToSqr(close))) {
                close = candidate;
            }
        }
        if (close != null) {
            shieldUp(false);
            if (getTarget() == null) setTarget(close);
        } else if (getTarget() != null && distanceToSqr(getTarget()) <= 4.0 * 4.0) {
            shieldUp(false);
        }
    }

    @Override public void setSprinting(boolean sprinting) {
        super.setSprinting(sprinting && (rushFood == null || rushFood.hasEnoughFood()));
    }

    @Override public void travel(Vec3 input) {
        Vec3 start = position();
        super.travel(input);
        if (rushFood != null) rushFood.travel(this, start);
    }

    @Override public void jumpFromGround() {
        super.jumpFromGround();
        if (rushFood != null) rushFood.exhaust(isSprinting()
                ? FoodConstants.EXHAUSTION_SPRINT_JUMP : FoodConstants.EXHAUSTION_JUMP);
    }

    @Override public boolean doHurtTarget(ServerLevel level, Entity target) {
        if (!super.doHurtTarget(level, target)) return false;
        if (meleeHits++ == 0) firstHit = tickCount;
        if (rushFood != null) rushFood.exhaust(FoodConstants.EXHAUSTION_ATTACK);
        return true;
    }

    @Override protected void actuallyHurt(ServerLevel level, DamageSource source, float damage) {
        float hp = getHealth();
        super.actuallyHurt(level, source, damage);
        if (getHealth() < hp) Ranger.recordDamage(source, hp - getHealth());
        if (rushFood != null && getHealth() < hp) rushFood.exhaust(source.getFoodExhaustion());
        if (getHealth() < hp && source.getEntity() instanceof LivingEntity attacker
                && attacker != this && !isAlliedTo(attacker)) {
            lastAttacker = attacker;
            lastAttackerAt = tickCount;
            if (profile.tactical() && !hasLineOfSight(attacker)) {
                // A projectile arriving after its owner disappeared provides a
                // bearing only. Never copy the owner's live position through terrain.
                lastAttackerPos = source.getDirectEntity() instanceof Projectile projectile
                        ? position().subtract(projectile.getDeltaMovement().horizontal().normalize().scale(18))
                        : null;
                if (getTarget() == null && lastAttackerPos != null && approachHint == null) {
                    setApproachHint(BlockPos.containing(lastAttackerPos));
                }
                shieldUp(false);
                return;
            }
            lastAttackerPos = attacker.position();
            if (getTarget() == null || getTarget() == attacker) lastHurtByTarget = tickCount;
            // Being hit is a sighting: turn toward the attacker even when the
            // exact eye-to-eye ray is blocked by a lip or crenellation.
            if (getTarget() == null) setTarget(attacker);
            setApproachHint(BlockPos.containing(attacker.position()));
            shieldUp(false);
        }
    }

    /** Tournament-only standard-kit proxy, with the player's movement and
     * health rather than the duelist's bonus damage and knockback. */
    public void armoredRush(boolean showBow, BlockPos opening) {
        armored = true;
        this.opening = opening;
        getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.1);
        getAttribute(Attributes.ATTACK_DAMAGE).setBaseValue(1);
        // A player's sprint hit carries a small amount of knockback; keeping
        // it lets the closer interrupt a reload instead of standing in a trade.
        getAttribute(Attributes.ATTACK_KNOCKBACK).setBaseValue(0.4);
        getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0);
        inventory.set(0, new ItemStack(Items.DIAMOND_SWORD));
        // The shield covers the open stretch against arrows only; it is down
        // in sword range so the melee exchange is not a free wall.
        if (profile.plans()) setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        if (showBow) {
            inventory.set(1, new ItemStack(Items.BOW));
            inventory.select(1);
        }
    }

    public Melee(EntityType<? extends Melee> type, Level level) {
        super(type, level);
        moveControl = new MeleeMoveControl(this);
        inventory.set(0, new ItemStack(Items.IRON_SWORD));
        getNavigation().setMaxVisitedNodesMultiplier(0.5F);
        // Arena approaches include undercrofts and side doors. Ground
        // navigation otherwise remaps a target below a deck to the surface
        // above it, which is the wrong side of the floor.
        if (getNavigation() instanceof GroundPathNavigation navigation) {
            navigation.setCanPathToTargetsBelowSurface(true);
        }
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

    void forcedStep(Vec3 destination) {
        ((MeleeMoveControl) moveControl).forcedStep(destination);
    }

    public void setProfile(MeleeProfile profile) {
        this.profile = profile == null ? MeleeProfile.DEFAULT : profile;
        getNavigation().setMaxVisitedNodesMultiplier(this.profile.plans() ? 1.0F : 0.5F);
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
    public boolean isWithinMeleeAttackRange(LivingEntity target) {
        return CombatRange.withinReach(this, target);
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
        setProfile(MeleeProfile.byId(input.getStringOr("MeleeProfile", MeleeProfile.DEFAULT.id())));
        bout = input.getIntOr("MeleeBout", 0);
        inventory.load(input, Items.IRON_SWORD, null);
        terrain.load(input);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new MeleeGoal(this));
        goalSelector.addGoal(2, new BoutSurvey(this, level -> opening));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }
}
