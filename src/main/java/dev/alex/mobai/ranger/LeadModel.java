package dev.alex.mobai.ranger;

import net.minecraft.world.phys.Vec3;

/** Learn persistence of this opponent's lateral movement. Compare predictions
 * with subsequent sightings over an arrow's flight, including between shots.
 * Abort interrupted trials and reset the estimates on target changes. */
final class LeadModel {
    private record Trial(int due, Vec3 origin, Vec3 lateral, double projected, boolean drawing) {}
    private final Estimate free = new Estimate();
    private final Estimate drawing = new Estimate();
    private Trial trial;

    static final class Estimate {
        private double correlation;
        private double energy;
        private int last;

        void observe(int now, double predicted, double actual) {
            double decay = Math.pow(0.5, (now - last) / 180.0);
            correlation = decay * correlation + predicted * Math.clamp(actual, -1.5, 1.5);
            energy = decay * energy + predicted * predicted;
            last = now;
        }

        double scale(int now) {
            // Regularize towards the ordinary constant-velocity shot.
            double prior = 0.45 * Math.pow(2, Math.min(10, (now - last) / 180.0));
            return Math.clamp((correlation + prior) / (energy + prior), -0.2, 1.1);
        }
    }

    void observe(Ranger mob, SightHistory sight) {
        int now = mob.tickCount;
        if (sight.unseen != 0 || sight.exposed < 2) {
            trial = null;
            return;
        }
        if (trial != null) {
            if (now < trial.due) return;
            if (now == trial.due) {
                double actual = sight.lastSeen.subtract(trial.origin).dot(trial.lateral);
                (trial.drawing ? drawing : free).observe(now, trial.projected, actual);
            }
            trial = null;
        }
        Vec3 delta = sight.lastSeen.subtract(mob.getEyePosition());
        int flight = Math.clamp((int) Math.round(delta.length() / 2.85), 3, 16);
        Vec3 lateral = new Vec3(-delta.z, 0, delta.x).normalize();
        double projected = sight.motion.dot(lateral) * flight;
        if (Math.abs(projected) >= 0.15) {
            trial = new Trial(now + flight, sight.lastSeen, lateral, Math.clamp(projected, -1.5, 1.5), sight.last.draw() > 0);
        }
    }

    Vec3 aim(Ranger mob, SightHistory sight) {
        if (sight.exposed < 2 || !sight.last.bow()) return sight.motion;
        Vec3 delta = sight.lastSeen.subtract(mob.getEyePosition());
        if (delta.lengthSqr() < 9 * 9) return sight.motion;
        Vec3 side = new Vec3(-delta.z, 0, delta.x).normalize();
        double factor = (sight.last.draw() > 0 ? drawing : free).scale(mob.tickCount);
        return sight.motion.add(side.scale((factor - 1) * sight.motion.dot(side)));
    }
}
