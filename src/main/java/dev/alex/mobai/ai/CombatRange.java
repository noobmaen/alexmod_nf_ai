package dev.alex.mobai.ai;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.phys.Vec3;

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

    /**
     * Whether the target's active, armed shield would block a melee hit from
     * the attacker. Uses vanilla's frontal 90-degree block arc and ignores a
     * shield still inside its arming delay.
     */
    public static boolean blockedByShield(LivingEntity attacker, LivingEntity target) {
        if (attacker == null || target == null || target.getItemBlockingWith() == null) return false;
        Vec3 view = target.calculateViewVector(0.0F, target.getYHeadRot());
        Vec3 toAttacker = attacker.position().subtract(target.position());
        toAttacker = new Vec3(toAttacker.x, 0.0, toAttacker.z);
        if (toAttacker.lengthSqr() < 1.0E-6) return true;
        toAttacker = toAttacker.normalize();
        return view.x * toAttacker.x + view.z * toAttacker.z >= 0.0;
    }
}
