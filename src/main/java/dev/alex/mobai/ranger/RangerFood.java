package dev.alex.mobai.ranger;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.food.FoodConstants;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/** FoodData.tick requires a ServerPlayer. Keep its 26.4 rules and save keys for a mob. */
public final class RangerFood {
    private int food = FoodConstants.MAX_FOOD;
    private float saturation = FoodConstants.START_SATURATION;
    private float exhaustion;
    private int timer;

    public int getFoodLevel() { return food; }
    public float getSaturationLevel() { return saturation; }
    public boolean hasEnoughFood() { return food > FoodConstants.SPRINT_LEVEL; }

    /** Scenario setup: start a bout on a chosen food budget. */
    public void setFoodLevel(int level) {
        food = Math.clamp(level, 0, FoodConstants.MAX_FOOD);
        if (saturation > food) saturation = food;
    }

    void eat(FoodProperties meal) {
        food = Math.min(FoodConstants.MAX_FOOD, food + meal.nutrition());
        saturation = Math.min(food, saturation + meal.saturation());
    }

    public void exhaust(float amount) {
        exhaustion = Math.min(40, exhaustion + amount);
    }

    public void travel(Mob mob, Vec3 start) {
        if (mob.isPassenger()) return;
        boolean submerged = mob.isSwimming() || mob.isUnderWater();
        boolean water = submerged || mob.isInWater();
        if (!water && (!mob.isSprinting() || !mob.onGround() || mob.onClimbable())) return;
        Vec3 delta = mob.position().subtract(start);
        int cm = Math.round((float) (submerged ? delta.length() : delta.horizontalDistance()) * 100);
        exhaust((water ? FoodConstants.EXHAUSTION_SWIM : FoodConstants.EXHAUSTION_SPRINT) * cm * 0.01F);
    }

    public void tick(ServerLevel level, Mob mob) {
        Difficulty difficulty = level.getDifficulty();
        if (exhaustion > FoodConstants.EXHAUSTION_DROP) {
            exhaustion -= FoodConstants.EXHAUSTION_DROP;
            if (saturation > 0) saturation = Math.max(0, saturation - 1);
            else if (difficulty != Difficulty.PEACEFUL) food = Math.max(0, food - 1);
        }
        if (!hasEnoughFood() && mob.isSprinting()) mob.setSprinting(false);
        if (food >= FoodConstants.HEAL_LEVEL && mob.canHealNaturally()
                && level.getGameRules().get(GameRules.NATURAL_HEALTH_REGENERATION)) {
            boolean fast = food == FoodConstants.MAX_FOOD && saturation > 0;
            if (++timer >= (fast ? FoodConstants.HEALTH_TICK_COUNT_SATURATED : FoodConstants.HEALTH_TICK_COUNT)) {
                float cost = fast ? Math.min(saturation, FoodConstants.EXHAUSTION_HEAL) : FoodConstants.EXHAUSTION_HEAL;
                mob.healNaturally(cost / FoodConstants.EXHAUSTION_HEAL);
                exhaust(cost);
                timer = 0;
            }
        } else if (food == 0) {
            if (++timer >= FoodConstants.HEALTH_TICK_COUNT) {
                if (mob.getHealth() > 10 || difficulty == Difficulty.HARD
                        || difficulty == Difficulty.NORMAL && mob.getHealth() > 1) {
                    mob.hurtServer(level, mob.damageSources().starve(), 1);
                }
                timer = 0;
            }
        } else {
            timer = 0;
        }
    }

    void save(ValueOutput out) {
        out.putInt("foodLevel", food);
        out.putFloat("foodSaturationLevel", saturation);
        out.putFloat("foodExhaustionLevel", exhaustion);
        out.putInt("foodTickTimer", timer);
    }

    void load(ValueInput in) {
        food = Math.clamp(in.getIntOr("foodLevel", FoodConstants.MAX_FOOD), 0, FoodConstants.MAX_FOOD);
        saturation = Math.clamp(in.getFloatOr("foodSaturationLevel", FoodConstants.START_SATURATION), 0, food);
        exhaustion = Math.clamp(in.getFloatOr("foodExhaustionLevel", 0), 0, 40);
        timer = Math.clamp(in.getIntOr("foodTickTimer", 0), 0, FoodConstants.HEALTH_TICK_COUNT - 1);
    }
}
