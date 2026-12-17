package dev.alex.mobai.ai.tactical;

import dev.alex.mobai.ai.CoverEdge;
import dev.alex.mobai.ai.PositionQuery;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.phys.Vec3;

/** Shared raider/ranger interception. Only observations enter the search, never
 * the live target. The caller budgets searches and owns navigation. */
public final class Pursuit {
    public enum Style {
        GLOBAL, GHOST, INTERCEPT, ADAPTIVE;

        public boolean predicts() { return this == INTERCEPT || this == ADAPTIVE; }
        public boolean watchesFacing() { return this == GHOST || this == ADAPTIVE; }
    }

    public final OpponentBelief belief;

    public Pursuit() { this(new OpponentBelief()); }

    public Pursuit(OpponentBelief belief) { this.belief = belief; }
    private int retryAngle;
    private boolean predicted;

    public boolean predicted() { return predicted; }

    public boolean approaching(PathfinderMob mob) {
        return belief.motion().dot(mob.position().subtract(belief.feet()).horizontal().normalize()) > 0.12;
    }

    /** Steer to a sub-block intercept on flat ground, otherwise use a route. */
    public Vec3 direct(ServerLevel level, PathfinderMob mob, int now, Style style) {
        if (!belief.sighted() || belief.age(now) != 0) return null;
        Vec3 target = belief.feet();
        if (Math.abs(mob.getY() - target.y) > 1.25) return null;
        Vec3 from = mob.position();
        if (!mob.onGround()) from = new Vec3(from.x, target.y, from.z);
        Vec3 aim = new Vec3(target.x, from.y, target.z);
        if (style.predicts()) {
            Vec3 lead = aim.add(belief.motion().scale(Math.min(5, from.distanceTo(aim) * 0.8)));
            if (CoverEdge.clearWalk(level, mob, from, lead)) return lead;
        }
        return CoverEdge.clearWalk(level, mob, from, aim) ? aim : null;
    }

    public TacticalPathfinder.Route find(ServerLevel level, PathfinderMob mob, int now, Style style,
                                         boolean retry, BlockPos avoid) {
        boolean visible = belief.age(now) == 0 && belief.sighted();
        BlockPos goal = belief.estimate(level, mob, now, style.predicts());
        predicted = !goal.equals(BlockPos.containing(belief.feet())) && belief.motion().lengthSqr() > 0.008;
        if (retry) {
            goal = alternate(level, mob, goal);
            predicted = false;
        }
        double weight = switch (style) {
            case GHOST -> 3.4;
            case ADAPTIVE -> visible && approaching(mob) ? 0.65 : 2.2;
            case INTERCEPT -> 0.85;
            case GLOBAL -> 1.55;
        };
        // Stale observations should not force long detours around empty ground.
        weight *= Math.clamp(1.2 - belief.age(now) / 120.0, 0.15, 1);
        Vec3 attention = style.watchesFacing()
                ? belief.facing().scale(Math.max(0, 1 - belief.age(now) / 40.0)) : Vec3.ZERO;
        var policy = new TacticalPathfinder.Policy(weight, 0, 1, 3, attention);
        Vec3 observer = predicted && !visible ? Vec3.atBottomCenterOf(goal).add(0, 1.62, 0) : belief.eye();
        return TacticalPathfinder.find(level, mob, goal, observer, policy, avoid);
    }

    private BlockPos alternate(ServerLevel level, PathfinderMob mob, BlockPos goal) {
        Vec3 forward = belief.feet().subtract(mob.position()).horizontal().normalize();
        // Change the approach bearing rather than being pinned directly
        // below a ledge. Never infer the enemy's position from this probe.
        for (int i = 0; i < 6; i++) {
            int turn = retryAngle++ % 6;
            Vec3 offset = forward.yRot((float) ((turn % 2 == 0 ? 1 : -1) * (1 + turn / 2) * Math.PI / 4));
            BlockPos base = BlockPos.containing(mob.position().add(offset.scale(5)));
            for (int dy : new int[]{0, -1, 1, -2, 2, -3}) {
                BlockPos pos = base.above(dy);
                if (mob.isWithinHome(pos) && PositionQuery.canStand(level, mob, pos)) return pos;
            }
        }
        return goal;
    }
}
