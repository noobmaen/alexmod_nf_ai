package dev.alex.mobai.tournament;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.melee.Melee;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** A tournament opponent that knows the map. Run the flank from its own
 * platform, cross the arena using cover or erratic lateral waypoints, go under
 * the defender's platform and climb the internal stairs. Switch to ordinary
 * pursuit on seeing a defender who has already left the high ground. */
final class PlatformRush extends Goal {
    private final ServerLevel level;
    private final Melee runner;
    private final Mob defender;
    private final SpawnPlatform defenderPlatform;
    private final List<BlockPos> route = new ArrayList<>();
    private int index;
    private int deadline;
    private int retry;
    private boolean done;
    private boolean climbed;
    private int entered = -1;
    private int defenderHeight;

    PlatformRush(ServerLevel level, Melee runner, Mob defender,
                 SpawnPlatform runnerPlatform, SpawnPlatform defenderPlatform,
                 int seed, boolean covered) {
        this.level = level;
        this.runner = runner;
        this.defender = defender;
        this.defenderPlatform = defenderPlatform;
        setFlags(EnumSet.of(Flag.MOVE, Flag.TARGET));
        int ground = defenderPlatform.floorY();

        BlockPos landing = standableNear(runnerPlatform.local(
                runnerPlatform.halfWidth() + runnerPlatform.rise() + 1.5, 0.5, -runnerPlatform.rise()), 2, ground);
        route.add(landing != null ? landing : runner.blockPosition());

        Vec3 defenderCenter = defenderPlatform.spawn();
        Vec3 attackerCenter = runnerPlatform.spawn();
        Vec3 approach = new Vec3(attackerCenter.x - defenderCenter.x, 0,
                attackerCenter.z - defenderCenter.z);
        if (approach.lengthSqr() < 0.01) approach = new Vec3(1, 0, 0);
        approach = approach.normalize();
        Vec3 lateral = new Vec3(-approach.z, 0, approach.x);
        int side = (seed & 1) == 0 ? 1 : -1;
        // The human traces had lateral offsets of roughly 3-12 blocks.
        if (!covered) waypoint(defenderCenter, approach, lateral, 29, -side * (2 + seed % 4), false, ground);
        waypoint(defenderCenter, approach, lateral, 18, side * (6 + seed % 6), covered, ground);
        waypoint(defenderCenter, approach, lateral, 8, side * 6, covered, ground);

        // Enter the undercroft and climb the canonical internal spiral stairs.
        int feet = (int) Math.round(defenderPlatform.spawn().y);
        route.add(defenderPlatform.cell(2, 2, ground));
        route.add(defenderPlatform.cell(-2, 2, feet - 3));
        route.add(defenderPlatform.cell(-2, 0, feet - 1));
    }

    private void waypoint(Vec3 deck, Vec3 approach, Vec3 lateral, int distance,
                          int lateralOffset, boolean cover, int ground) {
        BlockPos fallback = null;
        Vec3 observer = defender.getEyePosition();
        for (int offset : new int[]{0, 1, -1, 2, -2, 3, -3}) {
            double l = lateralOffset + offset;
            Vec3 nominal = new Vec3(deck.x + approach.x * distance - lateral.z * l,
                    0, deck.z + approach.z * distance + lateral.x * l);
            BlockPos base = new BlockPos((int) Math.floor(nominal.x), ground, (int) Math.floor(nominal.z));
            for (int dy : new int[]{0, 1, -1, 2, -2}) {
                BlockPos pos = base.above(dy);
                if (!PositionQuery.canStand(level, runner, pos)) continue;
                if (fallback == null) fallback = pos;
                if (!cover || !PositionQuery.clearSight(level, runner, observer,
                        Vec3.atBottomCenterOf(pos).add(0, runner.getEyeHeight(), 0))) {
                    route.add(pos);
                    return;
                }
            }
        }
        if (fallback != null) route.add(fallback);
    }

    private BlockPos standableNear(Vec3 point, int radius, int ground) {
        BlockPos base = new BlockPos((int) Math.floor(point.x), ground, (int) Math.floor(point.z));
        for (int r = 0; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    for (int dy : new int[]{0, 1, -1, 2, -2}) {
                        BlockPos pos = base.offset(dx, dy, dz);
                        if (PositionQuery.canStand(level, runner, pos)) return pos;
                    }
                }
            }
        }
        return null;
    }

    @Override public boolean canUse() { return !done; }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    void sample() {
        Vec3 offset = runner.position().subtract(defenderPlatform.spawn());
        double[] local = defenderPlatform.toLocal(runner.position());
        if (entered < 0 && Math.abs(local[0]) <= defenderPlatform.halfWidth() + 1
                && Math.abs(local[1]) <= defenderPlatform.halfDepth() + 1 && offset.y < -2) {
            entered = runner.tickCount;
            defenderHeight = defender.blockPosition().getY() - defenderPlatform.centerBlock().getY();
        }
        if (entered >= 0 && Math.hypot(local[0], local[1]) < 3.5
                && offset.y > -3.1 && offset.y < -0.5) climbed = true;
    }

    @Override public void tick() {
        int now = runner.tickCount;
        Vec3 offset = runner.position().subtract(defenderPlatform.spawn());
        if (runner.hasLineOfSight(defender) && (runner.distanceToSqr(defender) < 5 * 5
                || defender.getY() < defenderPlatform.spawn().y - 2
                && runner.distanceToSqr(defender) < 18 * 18)) {
            runner.setTarget(defender);
            done = true;
            return;
        }
        if (Math.hypot(offset.x, offset.z) < 9) runner.inventory().equip(Items.DIAMOND_SWORD);
        var nav = runner.getNavigation();
        if (index < route.size() && deadline > 0
                && (now > deadline || runner.position().distanceToSqr(
                        Vec3.atBottomCenterOf(route.get(index))) < 1.2)) {
            index++;
            deadline = retry = 0;
        }
        runner.setSprinting(true);
        if (now < retry || deadline > 0 && !nav.isDone() || !(runner.onGround() || runner.isInWater())) return;
        while (index < route.size()) {
            var path = nav.createPath(route.get(index), 0, 64);
            if (path != null && path.canReach() && nav.moveTo(path, 1)) {
                if (deadline == 0) deadline = now + 160;
                retry = now + 10;
                return;
            }
            index++;
            deadline = 0;
        }
        done = true;
    }

    @Override public void stop() {
        runner.getNavigation().stop();
        runner.setSprinting(false);
    }

    String telemetry() {
        return ",\"entryTick\":" + entered + ",\"defenderHeightAtEntry\":" + defenderHeight
                + ",\"insideClimb\":" + climbed;
    }
}
