package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
/** Decides whether the encounter is worth continuing, independently of navigation. */
final class Engagement {
    enum Intent { FIGHT, SHELTER, RETURN }

    private static final int EDGE_MEMORY = 120 * 20;

    private Intent intent = Intent.FIGHT;
    private Vec3 avoided;
    private boolean lured;
    private int avoidUntil;
    private int withdrawUntil;
    private int lastImpact = -200;
    private int lastContact;
    private int pressure;
    private int stalled;
    private double nearestHome;
    private double closestSearch = Double.POSITIVE_INFINITY;

    Intent intent() { return intent; }
    Vec3 danger() { return avoided; }

    void start() {
        intent = Intent.FIGHT;
        stalled = 0;
        closestSearch = Double.POSITIVE_INFINITY;
        nearestHome = Double.POSITIVE_INFINITY;
    }

    /** Regaining sight cancels a stalled search even if no arrow landed. */
    void sighted() {
        stalled = 0;
        closestSearch = Double.POSITIVE_INFINITY;
    }

    private void searching(Ranger mob, SightHistory sight) {
        if (sight.lastSeen == null) return;
        double distance = mob.position().distanceTo(sight.lastSeen);
        if (distance < closestSearch - 0.5) {
            closestSearch = distance;
            stalled = 0;
        } else {
            stalled++;
        }
    }

    boolean accepts(Ranger mob, Vec3 point) {
        if (mob.getEyePosition().distanceToSqr(point) < 10 * 10) return true;
        if (intent != Intent.FIGHT) return false;
        if (avoided == null || mob.tickCount >= avoidUntil) return true;
        if (lured) {
            Vec3 home = Vec3.atCenterOf(mob.getHomePosition());
            Vec3 outward = avoided.subtract(home).horizontal().normalize();
            return point.subtract(home).dot(outward) < 40;
        }
        return point.distanceToSqr(avoided) > 16 * 16;
    }

    private void leave(Ranger mob, Vec3 point, Intent reason) {
        intent = reason;
        avoided = point;
        lured = reason == Intent.RETURN;
        withdrawUntil = mob.tickCount + (reason == Intent.RETURN ? 180 : 100);
        avoidUntil = mob.tickCount + 400;
    }

    /** A hit can arrive before the first sighting. Only use the incoming entity's motion in that case. */
    void checkImpact(Ranger mob, SightHistory sight) {
        var source = mob.getLastDamageSource(6);
        int stamp = mob.getLastHurtByMobTimestamp();
        if (stamp <= lastImpact || source == null || !(source.getEntity() instanceof LivingEntity attacker)
                || attacker == mob || !(source.getDirectEntity() instanceof Projectile projectile)) return;
        pressure = stamp - lastImpact > 100 ? 1 : pressure + 1;
        lastImpact = stamp;
        // The shelter-aware profiles refuse to hide once a duel opponent is engaging them.
        if (mob.bout() != 0 && mob.profile().shelterAware()) return;
        // A hit arriving after a peek must not erase the remembered opponent.
        if (mob.profile().peeks() && attacker == mob.getTarget() && sight.lastSeen != null
                && sight.unseen < EDGE_MEMORY) return;
        if (sight.lastSeen == null || sight.unseen > 0 || sight.cover != null || pressure >= 2
                || mob.getHealth() < mob.getMaxHealth() * 0.45F) {
            Vec3 danger = sight.lastSeen != null ? sight.lastSeen
                    : mob.getEyePosition().subtract(projectile.getDeltaMovement().horizontal().normalize().scale(24));
            leave(mob, danger, Intent.SHELTER);
        }
    }

    void assess(ServerLevel level, Ranger mob, SightHistory sight) {
        checkImpact(mob, sight);
        if (intent != Intent.FIGHT || sight.lastSeen == null) return;
        Vec3 home = Vec3.atBottomCenterOf(mob.getHomePosition());
        double away = home.distanceTo(mob.position());
        double opponent = home.distanceTo(sight.lastSeen);
        double gap = sight.lastSeen.distanceTo(mob.getEyePosition());
        nearestHome = Math.min(nearestHome, opponent);
        if (gap > 38 && (away >= 40 || (away >= 14 && opponent > nearestHome + 16))) {
            leave(mob, sight.lastSeen, Intent.RETURN);
            return;
        }

        // A short loss of sight can be worth investigating. Don't repeat a losing search.
        if (sight.unseen == 0 && mob.getLastHurtMobTimestamp() > lastContact && mob.getLastHurtMob() == mob.getTarget()) {
            lastContact = mob.getLastHurtMobTimestamp();
            stalled = 0;
            pressure = 0;
        }
        if (!mob.profile().searches()) {
            legacyAssess(level, mob, sight, gap);
            return;
        }
        if (sight.unseen == 0) sighted();
        else searching(mob, sight);

        // Duels keep hunting around the last known position; only real damage breaks them off.
        if (mob.bout() != 0) return;
        // Normal play eventually gives up and returns home rather than searching forever.
        // Holding cover isn't a stalled pursuit. Use the full memory window.
        boolean expired;
        if (mob.profile().peeks()) expired = sight.unseen >= EDGE_MEMORY;
        else if (mob.profile() == RangerProfile.PLANNER_GLOBAL) expired = sight.unseen >= 900;
        else expired = sight.unseen >= 300 || stalled >= 240;
        if (expired) leave(mob, sight.lastSeen, Intent.RETURN);
    }

    /** The shipped pre-search behaviour, kept for the legacy and kiter comparisons. */
    private void legacyAssess(ServerLevel level, Ranger mob, SightHistory sight, double gap) {
        stalled = sight.cover == null ? Math.max(0, stalled - 2) : stalled + 1;
        if (sight.unseen >= 100 || stalled >= 120 || (sight.partialTicks >= 20 && gap > 14
                && PositionQuery.clearSight(level, mob, sight.lastSeen, mob.getBoundingBox().getCenter()))) {
            leave(mob, sight.lastSeen, Intent.SHELTER);
        } else if (sight.unseen > 0 && sight.cover != null && (sight.unseen - 1) % 8 == 0) {
            if (!PositionQuery.clearSight(level, mob, sight.cover, mob.getEyePosition())
                    && (PositionQuery.clearSight(level, mob, sight.cover, mob.getBoundingBox().getCenter())
                    || PositionQuery.clearSight(level, mob, sight.cover, mob.position().add(0, 0.25, 0)))) {
                leave(mob, sight.cover, Intent.SHELTER);
            }
        }
    }

    boolean finished(Ranger mob) {
        return mob.tickCount >= withdrawUntil || (intent == Intent.RETURN
                && mob.getHomePosition().distToCenterSqr(mob.position()) < 4 * 4);
    }
}
