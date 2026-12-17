package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.BoutSurvey;
import dev.alex.mobai.ai.CombatInventory;
import dev.alex.mobai.ai.CombatRange;
import dev.alex.mobai.ai.CoverMemory;
import dev.alex.mobai.ai.Duelist;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

public final class Ranger extends Monster implements Duelist {
    public static final int MELEE_COOLDOWN = 20;
    static final int SIGHT = 112;
    private static final float WALK_SPEED = 0.1F;
    private RangerProfile profile = RangerProfile.DEFAULT;
    private final CombatInventory inventory = new CombatInventory(this);
    private final RangerFood food = new RangerFood();
    final CoverMemory terrain = new CoverMemory();
    final StrongpointPlan strongpoint = new StrongpointPlan();
    Path concealedRoute;
    /** Coordination spots and the exchanges they produced. */
    final PositionMemory positions = new PositionMemory();
    ExchangeMemory exchanges = new ExchangeMemory(new ExchangeMemory.Metrics());
    public ExchangeMemory.Metrics metrics() { return exchanges.metrics; }
    public String maneuver() { return exchanges.action; }
    public ExchangeMemory.Decision decision() { return exchanges.decision; }
    public int charge() { return getUseItem().is(Items.BOW) ? getTicksUsingItem() : 0; }
    private final CombatStance stance = new CombatStance();
    boolean pressureBlocked;
    private int bout;
    private BoutSurvey survey;
    /** Counted for tournament telemetry; never read by the AI. */
    public int arrowsFired;
    public int meleeHits;
    public int breadEaten;
    public float regenerated;
    public int tuckedMeals;
    public int restTicks;
    public int directSteps;
    public int jumpSteps;
    public int stairBypasses;
    public int peekShots;
    public int coverChanges;
    public int sideSwaps;
    public int rotateTries;
    public int pressureTicks;
    public int finishTicks;
    public int recoverTicks;
    public boolean targetRecovered;
    public long planNanos;
    /** Observer telemetry only; never read by the AI. */
    public record ShotTelemetry(int sequence, java.util.UUID arrow, int tick, Vec3 position,
                                Vec3 aimPoint, String sample, double expectedFlight, float power, int charge) {}
    public int shotSequence;
    public ShotTelemetry lastShot;
    /** Observer search-timing samples, capped per bout for trace reports. */
    public final long[] surveySearchSamples = new long[256];
    public int surveySearchSampleCount;
    public final long[] combatSearchSamples = new long[256];
    public int combatSearchSampleCount;

    public void recordSurveySearch(long nanos, long[] delta, boolean refused) {
        var m = metrics();
        m.surveyAttempts++;
        if (!refused) m.surveySearchCalls += delta[0];
        m.surveyNodes += delta[1];
        m.surveyRays += delta[2];
        m.surveyRefusals += delta[3];
        m.surveyPathStarts += delta[4];
        m.surveySearchNanos += nanos;
        if (surveySearchSampleCount < surveySearchSamples.length) surveySearchSamples[surveySearchSampleCount++] = nanos;
    }

    public void recordCombatSearch(long nanos, long[] delta, boolean refused) {
        var m = metrics();
        m.combatAttempts++;
        if (!refused) m.combatSearchCalls += delta[0];
        m.combatNodes += delta[1];
        m.combatRays += delta[2];
        m.combatRefusals += delta[3];
        m.combatPathStarts += delta[4];
        m.combatSearchNanos += nanos;
        if (combatSearchSampleCount < combatSearchSamples.length) combatSearchSamples[combatSearchSampleCount++] = nanos;
    }

    public Ranger(EntityType<? extends Ranger> type, Level level) {
        super(type, level);
        moveControl = new RangerMoveControl(this);
        inventory.set(0, new ItemStack(Items.BOW));
        inventory.set(1, new ItemStack(Items.IRON_SWORD));
        inventory.set(2, new ItemStack(Items.BREAD, 32));
        getNavigation().setMaxVisitedNodesMultiplier(0.2F);
    }

    public RangerProfile profile() {
        return profile;
    }

    public void enableArenaSurvey() {
        survey.enablePlayerArena();
    }

    @Override public CombatInventory inventory() { return inventory; }

    @Override
    public boolean isWithinMeleeAttackRange(LivingEntity target) {
        return CombatRange.withinReach(this, target);
    }

    /** The ranger currently has infinite arrows but otherwise launches them like a player. */
    @Override
    public ItemStack getProjectile(ItemStack heldWeapon) {
        return heldWeapon.getItem() instanceof BowItem ? new ItemStack(Items.ARROW) : ItemStack.EMPTY;
    }

    public RangerFood getFoodData() { return food; }

    CombatStance stance() { return stance; }

    /** Aggressive HP play, withheld for guarded profiles facing camper/bait habits. */
    boolean pressureActive() { return profile.pressures() && !pressureBlocked; }

    PositionMemory positions() { return positions; }

    /** Play-server telemetry accessors. */
    public int repeatPeeks() { return positions.repeatAppearances; }
    public int maxPeekStreak() { return positions.maxStreak; }
    public int uniqueSpots() { return positions.uniqueSpots(); }
    public int punishedPeeks() { return positions.punishedRepeeks; }
    public int punishedTotal() { return positions.punishedTotal; }
    public int relocations() { return positions.relocations; }
    public int relocationFailures() { return positions.relocationFailures; }
    public int relocationWanted() { return positions.relocationWanted; }

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel server && isAlive()) food.tick(server, this);
    }

    @Override
    public void healNaturally(float amount) {
        float before = getHealth();
        super.healNaturally(amount);
        regenerated += getHealth() - before;
    }

    @Override
    public void setSprinting(boolean sprinting) {
        super.setSprinting(sprinting && food.hasEnoughFood());
    }

    @Override
    public void travel(Vec3 input) {
        Vec3 start = position();
        super.travel(input);
        if (!level().isClientSide()) food.travel(this, start);
    }

    @Override
    public void jumpFromGround() {
        super.jumpFromGround();
        if (!level().isClientSide()) {
            food.exhaust(isSprinting() ? FoodConstants.EXHAUSTION_SPRINT_JUMP : FoodConstants.EXHAUSTION_JUMP);
        }
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        if (!super.doHurtTarget(level, target)) return false;
        food.exhaust(FoodConstants.EXHAUSTION_ATTACK);
        return true;
    }

    @Override
    protected void actuallyHurt(ServerLevel level, DamageSource source, float damage) {
        float before = getHealth();
        super.actuallyHurt(level, source, damage);
        if (getHealth() < before) {
            recordDamage(source, before - getHealth());
            food.exhaust(source.getFoodExhaustion());
            // Damage arriving just after a peek identifies the exposure, even
            // if the opponent was never visible from the ranger's side. Falls
            // and starvation have no attacker and must not punish a spot.
            if (source.getEntity() != null) positions.recordHitTaken(tickCount);
            if (getTarget() != null && source.getEntity() == getTarget()) {
                exchanges.hurt(this, before - getHealth(), source.getDirectEntity() instanceof Projectile);
            }
        }
    }

    /** Credit actual HP removed, including the final hit before a bout ends. */
    public static void recordDamage(DamageSource source, float lost) {
        if (source.getEntity() instanceof Ranger attacker && attacker.bout() != 0) {
            attacker.creditDamage(source, lost);
        }
    }

    public void creditDamage(DamageSource source, float lost) {
        var outcome = exchanges.outcome(tickCount);
        if (outcome != null) outcome.dealt += lost;
        if (source.getDirectEntity() == this) metrics().swordDamage += lost;
        else if (source.getDirectEntity() instanceof Projectile) metrics().arrowDamage += lost;
    }

    @Override
    protected void completeUsingItem() {
        ItemStack stack = getUseItem();
        var meal = stack.get(DataComponents.FOOD);
        int count = stack.getCount();
        boolean bread = stack.is(Items.BREAD);
        super.completeUsingItem();
        // Vanilla consumes the item, but FoodProperties only feeds Player instances.
        if (!level().isClientSide() && meal != null && stack.getCount() < count) {
            food.eat(meal);
            if (bread) breadEaten++;
        }
    }

    void edgeStep(Vec3 destination) {
        ((RangerMoveControl) moveControl).edgeStep(destination);
    }

    public void setProfile(RangerProfile profile) {
        this.profile = profile == null ? RangerProfile.DEFAULT : profile;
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
        food.save(output);
        terrain.save(output);
        output.putBoolean("RangerPlayerMovement", true);
        output.putString("RangerProfile", profile.id());
        if (bout != 0) output.putInt("RangerBout", bout);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        String saved = input.getStringOr("RangerProfile", RangerProfile.DEFAULT.id());
        profile = RangerProfile.fromSave(saved);
        bout = input.getIntOr("RangerBout", 0);
        // Old saves persist the original base speed even after changing the entity defaults.
        if (!input.getBooleanOr("RangerPlayerMovement", false) && getAttributeBaseValue(Attributes.MOVEMENT_SPEED) == 0.30) {
            getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(WALK_SPEED);
        }
        inventory.load(input, Items.BOW, Items.IRON_SWORD);
        food.load(input);
        // Legacy inventories predate food. Never refill a depleted saved stack.
        if ((input.child("CombatInventory").isEmpty() || input.getIntOr("foodLevel", -1) == -1)
                && inventory.find(Items.BREAD) < 0) {
            for (int i = 2; i < CombatInventory.HOTBAR; i++) {
                if (inventory.get(i).isEmpty()) {
                    inventory.set(i, new ItemStack(Items.BREAD, 32));
                    break;
                }
            }
        }
        terrain.load(input);
        int bow = inventory.find(Items.BOW);
        if (bow >= 0 && saved.toLowerCase(java.util.Locale.ROOT).endsWith("_punch")) {
            inventory.get(bow).remove(DataComponents.ENCHANTMENTS);
        }
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new RangerGoal(this));
        survey = new BoutSurvey(this, level -> profile.has(RangerProfile.Trait.GLOBAL)
                ? RegionPlan.opening(level, this) : null) {
            private final OverlookPlan overlook = new OverlookPlan();

            @Override public void tick() {
                if (profile.has(RangerProfile.Trait.OVERLOOK)) {
                    long start = bout == 0 ? 0 : System.nanoTime();
                    boolean climbing = profile.has(RangerProfile.Trait.SURVEY_POST)
                            && strongpoint.survey((ServerLevel) level(), Ranger.this);
                    if (climbing) overlook.cancel(Ranger.this);
                    else climbing = overlook.tick((ServerLevel) level(), Ranger.this, null);
                    if (bout != 0) planNanos += System.nanoTime() - start;
                    if (climbing) return;
                    exchanges.action = "survey";
                }
                super.tick();
            }

            @Override public void stop() {
                strongpoint.endSurvey(Ranger.this);
                overlook.cancel(Ranger.this);
                exchanges.action = "normal";
                super.stop();
            }

            @Override public boolean canUse() {
                return profile != RangerProfile.BENCH_LOCKED && super.canUse();
            }
            @Override protected Path approach(ServerLevel level, BlockPos pos) {
                Path path = super.approach(level, pos);
                Path alternate = BlindDescent.bypass(level, Ranger.this, path, null);
                return alternate == null ? path : alternate;
            }
        };
        goalSelector.addGoal(2, survey);
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }
}
