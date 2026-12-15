package dev.alex.mobai.ai;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.AttackRange;

/**
 * Melee reach shared by every combat mob. It uses the player's attack-range
 * check (eye to target hitbox, including the weapon's attack-range component
 * and hitbox margin) at 90% of the player's reach.
 */
public final class CombatRange {
    public static final float REACH_FACTOR = 0.9F;

    private CombatRange() {}

    public static boolean withinReach(LivingEntity attacker, LivingEntity target) {
        if (target == null || !target.isAlive()) return false;
        ItemStack weapon = attacker.getMainHandItem();
        AttackRange base = attacker.getAttackRangeWith(weapon);
        AttackRange mob = new AttackRange(
                base.minReach() * REACH_FACTOR,
                base.maxReach() * REACH_FACTOR,
                base.minCreativeReach(),
                base.maxCreativeReach(),
                base.hitboxMargin(),
                base.mobFactor());
        return mob.isInRange(attacker, target.getBoundingBox(), 0.0);
    }
}
