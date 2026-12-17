package dev.alex.mobai.ranger;

import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** One sample per event, not per tick. The two neutral prior samples damp
 * one-off reactions. Forget half the evidence every twelve seconds. */
final class OpponentHabits {
    static final class Rate {
        private double yes, total;
        private int last;

        private double weight(int now) {
            return Math.pow(0.5, (now - last) / 240.0);
        }

        void add(int now, boolean occurred) {
            double decay = weight(now);
            yes = yes * decay + (occurred ? 1 : 0);
            total = total * decay + 1;
            last = now;
        }

        double estimate(int now) {
            double decay = weight(now);
            return (1 + yes * decay) / (2 + total * decay);
        }
    }

    private final Rate reverses = new Rate();
    private final Rate rushesShot = new Rate();
    private final Rate rushesMeal = new Rate();
    private final Rate holdsDraw = new Rate();
    private Vec3 vanished, direction;
    private int lostAt;
    private boolean drawing, eating;
    private int responseAt;
    private Vec3 origin, observer;
    private Rate response;

    void observe(Ranger mob, SightHistory sight) {
        int now = mob.tickCount;
        if (sight.unseen > 0) {
            if (sight.unseen == 1 && sight.motion.horizontalDistance() > 0.06) {
                vanished = sight.lastSeen;
                direction = sight.motion.horizontal().normalize();
                lostAt = now;
            }
            drawing = false;
        } else {
            if (vanished != null) {
                if (now - lostAt <= 50 && now - lostAt >= 3) {
                    reverses.add(now, sight.lastSeen.subtract(vanished).dot(direction) < -0.3);
                    mob.metrics().reactionSamples++;
                }
                vanished = null;
            }
            int charge = sight.last.draw();
            if (drawing && (charge == 0 || charge >= 28)) {
                holdsDraw.add(now, charge >= 28);
                mob.metrics().reactionSamples++;
                drawing = false;
            }
            if (charge >= 16 && charge < 28) drawing = true;
        }
        boolean meal = mob.getUseItem().is(Items.BREAD);
        if (meal && !eating && sight.unseen <= 4) watch(mob, sight, rushesMeal);
        eating = meal;
        if (response != null && now >= responseAt) {
            // Both distances use our position at the trigger; backing away
            // ourselves must not look like the opponent backed away.
            if (sight.unseen == 0 && now <= responseAt + 5) {
                response.add(now, origin.distanceTo(observer) - sight.lastSeen.distanceTo(observer) > 1.1);
                mob.metrics().reactionSamples++;
                response = null;
            } else if (now > responseAt + 5) response = null;
        }
    }

    void released(Ranger mob, SightHistory sight) { watch(mob, sight, rushesShot); }

    private void watch(Ranger mob, SightHistory sight, Rate event) {
        response = event;
        origin = sight.lastSeen;
        observer = mob.getEyePosition();
        responseAt = mob.tickCount + 10;
    }

    double reversal(int now) { return reverses.estimate(now); }
    double afterShot(int now) { return rushesShot.estimate(now); }
    double afterMeal(int now) { return rushesMeal.estimate(now); }
    double hold(int now) { return holdsDraw.estimate(now); }
}
