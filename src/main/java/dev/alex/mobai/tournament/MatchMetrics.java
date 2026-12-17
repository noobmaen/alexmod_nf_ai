package dev.alex.mobai.tournament;

import com.google.gson.Gson;
import dev.alex.mobai.ai.tactical.BodySight;
import dev.alex.mobai.melee.Melee;
import dev.alex.mobai.ranger.Ranger;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.phys.Vec3;

final class MatchMetrics {
    private static final Gson JSON = new Gson();

    static String json(Mob mob) {
        return mob instanceof Ranger ranger ? JSON.toJson(ranger.metrics()) : "{}";
    }

    static String decision(Mob mob) {
        return mob instanceof Ranger ranger ? JSON.toJson(ranger.decision()) : "null";
    }

    static String maneuver(Mob mob) {
        return mob instanceof Ranger ranger ? ranger.maneuver() : "normal";
    }

    /** Observer-side diagnostic only. Sample every two ticks in both harnesses.
     * Include the lower body and both shoulders even when the head is hidden. */
    static final class Position {
        private int shots;
        private int idle;
        private Vec3 previous;

        double sample(ServerLevel level, Mob mob, LivingEntity observer) {
            if (!(mob instanceof Ranger ranger)) return 0;
            double area = BodySight.exposure(level, ranger, observer.getEyePosition(), ranger.position());
            var metrics = ranger.metrics();
            if (area > 0) {
                metrics.exposedSamples++;
                if (!observer.hasLineOfSight(ranger)) metrics.clippedSamples++;
            }
            if (area > 0 && previous != null && previous.distanceToSqr(ranger.position()) < 0.04 * 0.04) {
                metrics.idleExposedSamples++;
                idle += 2;
                metrics.longestExposedIdle = Math.max(metrics.longestExposedIdle, idle);
            } else idle = 0;
            if (ranger.distanceToSqr(observer) < 15 * 15) metrics.closeShots += ranger.arrowsFired - shots;
            previous = ranger.position();
            shots = ranger.arrowsFired;
            return area;
        }
    }

    /** Ground truth lives in the harness, isolated from the opponent model. */
    static final class Approach {
        private double acquiredAt = -1;
        private double detectedAt = -1;
        private int reachedAt = -1;
        private double damageBeforeReach;
        private int longestExposure;
        private double concealedTravel;
        private int exposedTicks;
        private int hiddenTicks;
        private transient int streak;
        private transient Vec3 previous;

        void sample(ServerLevel level, Mob mob, Mob other, int ticks, double startHealth) {
            if (!(mob instanceof Melee melee)) return;
            if (acquiredAt < 0 && mob.getTarget() == other) acquiredAt = mob.distanceTo(other);
            if (detectedAt < 0 && other.getTarget() == mob) detectedAt = mob.distanceTo(other);
            if (reachedAt >= 0) return;
            damageBeforeReach = startHealth - mob.getHealth();
            if (melee.meleeHits > 0 || melee.isWithinMeleeAttackRange(other)
                    && BodySight.visible(level, melee, melee.getEyePosition(), other) != null) {
                reachedAt = ticks;
                return;
            }
            if (BodySight.visible(level, (PathfinderMob) other, other.getEyePosition(), melee) != null) {
                exposedTicks++;
                longestExposure = Math.max(longestExposure, ++streak);
            } else {
                hiddenTicks++;
                streak = 0;
                if (previous != null) concealedTravel += previous.distanceTo(mob.position());
            }
            previous = mob.position();
        }

        int hidden(Mob mob) {
            if (!(mob instanceof Melee melee)) return 0;
            return melee.profile().tactical() ? hiddenTicks : melee.raiderHiddenTicks;
        }

        int exposed(Mob mob) {
            if (!(mob instanceof Melee melee)) return 0;
            return melee.profile().tactical() ? exposedTicks : melee.raiderExposedTicks;
        }

        String report(Mob mob) {
            if (!(mob instanceof Melee melee)) return json(mob);
            var metrics = JSON.toJsonTree(this).getAsJsonObject();
            metrics.addProperty("hits", melee.meleeHits);
            metrics.addProperty("firstHit", melee.firstHit);
            metrics.addProperty("detours", melee.detours);
            metrics.addProperty("failures", melee.routeFailures);
            metrics.addProperty("expanded", melee.routeExpansions);
            metrics.addProperty("intercepts", melee.intercepts);
            return JSON.toJson(metrics);
        }
    }
}
