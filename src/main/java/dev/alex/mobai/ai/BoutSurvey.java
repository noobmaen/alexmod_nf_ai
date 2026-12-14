package dev.alex.mobai.ai;

import java.util.EnumSet;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

/** Before first contact, explore the shared arena without knowing the other spawn. */
public class BoutSurvey extends Goal {
    private static final int[][] OFFSETS = {{0, 0}, {0, 9}, {9, 0}, {0, -9}, {-9, 0}};
    private static final int[] HEIGHTS = {0, 1, -1, 2, -2};
    private static final int[] RELIEF = {0, 1, -1, 2, -2, 3, -3, 4, -4, 5, 6, 7, 8, 9, 10, 11, 12};
    private final PathfinderMob mob;
    private final Function<ServerLevel, BlockPos> opening;
    private int waypoint;
    private int retry;
    private int deadline;
    private boolean playerArena;

    public BoutSurvey(PathfinderMob mob) {
        this(mob, level -> null);
    }

    public BoutSurvey(PathfinderMob mob, Function<ServerLevel, BlockPos> opening) {
        this.mob = mob;
        this.opening = opening;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    public void enablePlayerArena() {
        playerArena = true;
    }

    @Override public boolean canUse() {
        return (playerArena || mob instanceof Duelist duelist && duelist.bout() != 0)
                && mob.hasHome() && mob.getTarget() == null;
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void tick() {
        var navigation = mob.getNavigation();
        int now = mob.tickCount;
        if (now < retry || !navigation.isDone() && now < deadline) return;
        ServerLevel level = (ServerLevel) mob.level();
        if (!mob.onGround() || !SpatialIndex.of(level).requestWalk()) return;
        retry = now + 6;
        BlockPos base = waypoint == 0 ? opening.apply(level) : null;
        // A whole circuit can be underground, unreachable, or lead back
        // to the current cell. Interleave a widening spiral after that
        // circuit. Each attempt still costs at most one ordinary path.
        boolean explore = waypoint >= OFFSETS.length && (waypoint - OFFSETS.length) % 2 == 0;
        if (explore) {
            int index = (waypoint - OFFSETS.length) / 2;
            double angle = index * 2.399963; // golden angle; vary bearings on successive circuits
            int radius = 6 + 5 * (index % 6);
            base = mob.getHomePosition().offset((int) Math.round(Math.cos(angle) * radius), 0,
                    (int) Math.round(Math.sin(angle) * radius));
        } else if (base == null) {
            int[] offset = OFFSETS[waypoint % OFFSETS.length];
            base = mob.getHomePosition().offset(offset[0], 0, offset[1]);
        }
        waypoint++;
        for (int dy : explore ? RELIEF : HEIGHTS) {
            BlockPos pos = base.above(dy);
            if (!mob.isWithinHome(pos) || !PositionQuery.canStand(level, mob, pos)) continue;
            if (pos.distToCenterSqr(mob.position()) < 2) return;
            var path = approach(level, pos);
            if (path != null && path.canReach() && navigation.moveTo(path, 1)) {
                mob.setSprinting(true);
                deadline = now + 110;
            }
            return;
        }
    }

    protected Path approach(ServerLevel level, BlockPos pos) {
        return mob.getNavigation().createPath(pos, 0, 40);
    }

    @Override public void stop() {
        mob.getNavigation().stop();
        mob.setSprinting(false);
    }
}
