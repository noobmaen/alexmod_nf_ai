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

/** A tournament opponent that knows the map. Run the flank, go under the
 * defender's platform and take the inside stairs. Switch to ordinary pursuit
 * on seeing a defender who has already left the high ground. */
final class PlatformRush extends Goal {
    private final Melee runner;
    private final Mob defender;
    private final BlockPos deck;
    private final List<BlockPos> route = new ArrayList<>();
    private int index;
    private int deadline;
    private int retry;
    private boolean done;
    private boolean climbed;
    private int entered = -1;
    private int defenderHeight;

    PlatformRush(ServerLevel level, Melee runner, Mob defender, BlockPos deck, int dir, int seed, boolean covered) {
        this.runner = runner;
        this.defender = defender;
        this.deck = deck;
        setFlags(EnumSet.of(Flag.MOVE, Flag.TARGET));
        BlockPos start = runner.blockPosition();
        route.add(start.offset(-dir * 9, -5, 0));
        int side = (seed & 1) == 0 ? 1 : -1;
        // The human traces had lateral offsets of roughly 3–12 blocks.
        if (!covered) waypoint(level, dir, 29, -side * (2 + seed % 4), false);
        waypoint(level, dir, 18, side * (6 + seed % 6), covered);
        waypoint(level, dir, 8, side * 6, covered);
        route.add(deck.offset(2 * dir, -5, 2));
        route.add(deck.offset(-2 * dir, -3, 2));
        route.add(deck.offset(-2 * dir, -1, 0));
    }

    private void waypoint(ServerLevel level, int dir, int distance, int lateral, boolean cover) {
        BlockPos fallback = null;
        Vec3 observer = Vec3.atBottomCenterOf(deck).add(0, defender.getEyeHeight(), 0);
        for (int offset : new int[]{0, 1, -1, 2, -2, 3, -3}) {
            for (int dy : new int[]{0, 1, -1, 2, -2}) {
                BlockPos pos = deck.offset(dir * distance, dy - 5, lateral + offset);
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

    @Override public boolean canUse() { return !done; }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    void sample() {
        Vec3 offset = runner.position().subtract(Vec3.atBottomCenterOf(deck));
        if (entered < 0 && Math.abs(offset.x) < 5 && Math.abs(offset.z) < 6 && offset.y < -2) {
            entered = runner.tickCount;
            defenderHeight = defender.blockPosition().getY() - deck.getY();
        }
        if (entered >= 0 && offset.horizontalDistance() < 3.5 && offset.y > -3.1 && offset.y < -0.5) climbed = true;
    }

    @Override public void tick() {
        int now = runner.tickCount;
        Vec3 offset = runner.position().subtract(Vec3.atBottomCenterOf(deck));
        if (runner.hasLineOfSight(defender) && (runner.distanceToSqr(defender) < 5 * 5
                || defender.getY() < deck.getY() - 2 && runner.distanceToSqr(defender) < 18 * 18)) {
            runner.setTarget(defender);
            done = true;
            return;
        }
        if (offset.horizontalDistance() < 9) runner.inventory().equip(Items.DIAMOND_SWORD);
        var nav = runner.getNavigation();
        if (deadline > 0 && (now > deadline || runner.position().distanceToSqr(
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
