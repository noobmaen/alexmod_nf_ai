package dev.alex.mobai.ranger;

import dev.alex.mobai.ai.PositionQuery;
import dev.alex.mobai.ai.SpatialIndex;
import dev.alex.mobai.ai.tactical.PostSearch;
import dev.alex.mobai.ai.tactical.PostSearch.Option;
import dev.alex.mobai.ai.tactical.SearchMeter;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Per ranger. Recheck the survey objective against the observed approach
 * before spending a draw. Never keep opponent evidence across encounters. */
final class StrongpointPlan {
    private static final int COMBAT_HOLD = 34;
    private BlockPos preferred;
    private BlockPos destination;
    private Path route;
    private int deadline;
    private int nextSurvey;
    private int nextCombat;
    private int lastProgress;
    private int node;
    private int holdUntil;
    private int contactAt;
    private boolean priming;
    private boolean resume;
    private boolean crossing;
    private int guardTicks;

    boolean active() { return destination != null; }

    void clear(Ranger mob) {
        stop(mob);
        preferred = null;
        nextCombat = 0;
    }

    void endSurvey(Ranger mob) {
        // BoutSurvey.stop clears navigation. Keep the remaining walk until
        // the first combat decision, which may discard it.
        if (mob.getTarget() != null && route != null && mob.profile().has(RangerProfile.Trait.DEFEND_POST)) {
            resume = true;
        } else stop(mob);
    }

    void stop(Ranger mob) {
        if (route != null && mob.getNavigation().getPath() == route) {
            mob.getNavigation().stop();
            mob.setSprinting(false);
        }
        if (priming && mob.getTarget() == null && mob.getUseItem().is(Items.BOW)) mob.stopUsingItem();
        priming = false;
        resume = false;
        crossing = false;
        if (mob.getTarget() == null) preferred = null;
        route = null;
        destination = null;
    }

    boolean survey(ServerLevel level, Ranger mob) {
        int now = mob.tickCount;
        if (!active()) {
            if (now < nextSurvey || !mob.onGround() || !mob.getFoodData().hasEnoughFood()) return false;
            nextSurvey = now + 600;
            if (!search(level, mob, null, 0, false)) return false;
            preferred = destination;
        }
        if (route != null && !advance(level, mob)) return false;
        if (route != null) return true;
        if (now >= holdUntil || !atPost(mob)) {
            stop(mob);
            return false;
        }
        // A player can ready a bow while guarding an empty crossing too.
        if (!mob.isUsingItem() && mob.inventory().equip(Items.BOW)) {
            mob.startUsingItem(InteractionHand.MAIN_HAND);
            priming = true;
        }
        return hold(mob);
    }

    private boolean selectOpening(ServerLevel level, Ranger mob, List<Option> options) {
        Option best = null;
        double high = 3;
        for (Option o : options) {
            var post = o.post();
            Vec3 eye = Vec3.atBottomCenterOf(post.feet()).add(0, mob.getEyeHeight(), 0);
            BlockPos center = mob.getHomePosition();
            Vec3 view = new Vec3(center.getX() + 0.5, eye.y - 1, center.getZ() + 0.5);
            double score = post.defence() - 0.035 * o.travel()
                    + (PositionQuery.clearSight(level, mob, eye, view) ? 2 : 0);
            if (score > high) {
                high = score;
                best = o;
            }
        }
        return best != null && start(mob, best);
    }

    /** Cheap relief check before expanding a walk. A post may be level with us
     * across a gap, or at the head of stairs with a clear drop to one side. */
    private static boolean relief(ServerLevel level, BlockPos start, int radius) {
        for (int x = -radius; x <= radius; x += 3) {
            for (int z = -radius; z <= radius; z += 3) {
                BlockPos p = start.offset(x, 0, z);
                if (!level.isLoaded(p)) continue;
                if (level.getBlockState(p.below()).isAir() && level.getBlockState(p.below(3)).isAir()
                        || !level.getBlockState(p.above(3)).isAir() && !level.getBlockState(p.above(2)).isAir()) return true;
            }
        }
        return false;
    }

    private boolean search(ServerLevel level, Ranger mob, SightHistory sight, int nextDraw, boolean escape) {
        Vec3 enemy = sight == null ? null : sight.belief.feet();
        if (preferred == null && !relief(level, mob.blockPosition(), enemy == null ? 15 : 6)) return false;
        long start = System.nanoTime();
        long[] before = SearchMeter.snapshot();
        boolean refused = !SpatialIndex.of(level).requestTacticalSearch(false);
        try {
            if (refused) {
                if (enemy == null) nextSurvey = mob.tickCount + 3;
                else nextCombat = mob.tickCount + 3;
                return false;
            }
            mob.metrics().postSearches++;
            var options = PostSearch.search(level, mob, enemy);
            if (options.isEmpty()) return false;
            return sight == null ? selectOpening(level, mob, options)
                    : selectCombat(level, mob, sight, nextDraw, escape, options);
        } finally {
            long nanos = System.nanoTime() - start;
            if (enemy == null) mob.recordSurveySearch(nanos, SearchMeter.delta(before), refused);
            else mob.recordCombatSearch(nanos, SearchMeter.delta(before), refused);
        }
    }

    boolean combat(ServerLevel level, Ranger mob, SightHistory sight, int nextDraw) {
        int now = mob.tickCount;
        Vec3 enemy = sight.belief.feet();
        boolean melee = !sight.last.bow();
        double gap = enemy.distanceTo(mob.position());
        if (gap > 32 || sight.unseen > 38 || sight.unseen == 0 && (sight.last.inReach() || gap < 4)
                || !mob.getFoodData().hasEnoughFood() || mob.hurtTime > 6
                || !melee && (!mob.exchanges.stalled() || gap < 12)
                || RangerPlan.incomingHitTicks(level, mob) <= 8) {
            stop(mob);
            return false;
        }
        if (resume) {
            resume = false;
            if (!melee || gap < 12 || !winsRace(enemy) || !mob.getNavigation().moveTo(route, 1)) {
                stop(mob);
            } else {
                route = mob.getNavigation().getPath();
                contactAt = deadline;
            }
        }
        if (route != null) {
            if ((!crossing && gap < 6 && enemy.y >= mob.getY() - 1) || now >= contactAt - 6) {
                stop(mob);
                return false;
            }
            if (!advance(level, mob)) return false;
            if (route != null) return true;
        }
        if (active()) {
            if (atPost(mob) && now < holdUntil && now < contactAt - 4
                    && !mob.exchanges.obstructedRepeatedly() && (gap >= 7 || enemy.y < mob.getY() - 2
                    || mob.charge() + (gap - 3) * 3.5 >= 21)) return hold(mob);
            stop(mob);
        }
        boolean escape = melee && sight.unseen == 0 && gap <= 9 && gap >= 5 && mob.charge() < 9
                && !mob.exchanges.canTrade(mob) && mob.profile().has(RangerProfile.Trait.BRIDGE_EXIT);
        if (now < nextCombat || !mob.onGround() || (!escape && gap < 6 && enemy.y >= mob.getY() - 2)
                || (mob.charge() >= 17 && sight.unseen == 0 && !mob.exchanges.obstructedRepeatedly())) return false;
        nextCombat = now + (melee ? 44 : 96);
        return search(level, mob, sight, nextDraw, escape);
    }

    private boolean selectCombat(ServerLevel level, Ranger mob, SightHistory sight, int nextDraw,
                                 boolean escape, List<Option> options) {
        int now = mob.tickCount;
        if (escape && options.getFirst().contact() < 20) {
            for (Option o : options) {
                if (o.travel() < 16 || o.post().bridges() == 0 || o.post().room() < 3
                        || o.contact() < o.travel() + 2 || !crossesSpan(level, o.path(), sight.belief.feet())) continue;
                if (!start(mob, o)) continue;
                mob.metrics().bridgeEscapes++;
                contactAt = now + o.contact() + 6;
                crossing = true;
                return advance(level, mob);
            }
        }
        Option best = null;
        double high = Double.NEGATIVE_INFINITY;
        int ready = Math.max(0, nextDraw - now) + 20 - Math.min(20, mob.charge());
        for (Option o : options) {
            double score = value(level, mob, sight, o, ready);
            if (o.travel() == 0) score += 1.5;
            if (score > high) {
                best = o;
                high = score;
            }
        }
        if (best == null || best.travel() == 0 && (sight.last.bow() || best.contact() - sight.unseen < ready + 2
                || best.post().bridges() == 0 && best.post().edges() == 0)) return false;
        if (!start(mob, best)) return false;
        contactAt = now + best.contact() - sight.unseen;
        if (route != null) return advance(level, mob);
        return hold(mob);
    }

    /** The second landing can buy space even when there isn't time to
     * redraw there. Reject paths that pass too close to the rusher. */
    private static boolean crossesSpan(ServerLevel level, Path path, Vec3 enemy) {
        int span = 0;
        for (int i = 1; i < path.getNodeCount(); i++) {
            BlockPos p = path.getNodePos(i);
            if (p.getY() != path.getNodePos(0).getY() || p.distToCenterSqr(enemy) < 16) return false;
            if (level.getBlockState(p.east().below()).isAir() && level.getBlockState(p.west().below()).isAir()
                    || level.getBlockState(p.north().below()).isAir() && level.getBlockState(p.south().below()).isAir()) span++;
        }
        return span >= 2 && Vec3.atBottomCenterOf(path.getTarget()).distanceTo(enemy) >= 8;
    }

    /** Only continue if the enemy cannot beat us to the stair or the
     * landing. Once separated vertically the pursuer must climb too. */
    private boolean winsRace(Vec3 enemy) {
        double ticks = 0;
        for (int i = route.getNextNodeIndex(); i < route.getNodeCount(); i++) {
            BlockPos p = route.getNodePos(i);
            boolean up = i > 0 && p.getY() > route.getNodePos(i - 1).getY();
            ticks += up ? 9 : 4;
            double distance = Vec3.atBottomCenterOf(p).subtract(enemy).horizontalDistance();
            double theirTicks = Math.max(0, distance - 3.5) * 3.5 + Math.max(0, p.getY() - enemy.y - 2) * 5;
            if (ticks > theirTicks) return false;
            if (up && p.getY() >= enemy.y + 4) return true;
        }
        return true;
    }

    /** Compare firing cycles against a direct rush down the fastest walkable
     * approach and an opponent staying near the last sighting. A bow user can
     * return fire during the relocation itself. */
    private double value(ServerLevel level, Ranger mob, SightHistory sight, Option o, int ready) {
        var post = o.post();
        boolean moving = o.travel() > 0;
        int contact = o.contact() - sight.unseen;
        int shot = moving ? o.travel() + 20 : ready;
        if (moving && (contact < shot + 3 || post.room() < 2)) return Double.NEGATIVE_INFINITY;
        Vec3 feet = Vec3.atBottomCenterOf(post.feet());
        Vec3 eye = feet.add(0, mob.getEyeHeight(), 0);
        boolean clear = RangerBow.preview(level, mob, eye, sight);
        boolean archer = sight.last.bow();
        if (archer && moving && (!clear || post.cover() == 0)) return Double.NEGATIVE_INFINITY;
        double value = 0;
        for (int tick = shot; tick <= 104; tick += 26) {
            double wait = clear ? 1 : 0;
            double rush = 0;
            if (tick + 2 < contact && !o.approach().isEmpty()) {
                int index = (tick + sight.unseen) * (o.approach().size() - 1) / Math.max(1, o.contact());
                Vec3 target = Vec3.atBottomCenterOf(o.approach().get(index)).add(0, 1.35, 0);
                if (PositionQuery.clearSight(level, mob, eye, target)) rush = 1;
            } else if (tick + 2 < contact) rush = wait;
            value += (archer ? 0.8 * wait + 0.2 * rush : 0.2 * wait + 0.8 * rush) * (5 - tick * 0.022);
        }
        if (moving && value == 0) return Double.NEGATIVE_INFINITY;
        if (archer) value += Vantage.returnLane(level, mob, sight, feet) - mob.exchanges.risk(eye, sight.lastSeen);
        if (preferred != null && preferred.distSqr(post.feet()) <= 4) value += 1;
        return value + Math.min(5, post.defence() * 0.35) - o.travel() * 0.04;
    }

    private boolean start(Ranger mob, Option option) {
        // A distant crossing can still be empty when we arrive. Allow time
        // for the other approach to develop before giving up the high ground.
        guardTicks = option.travel() > 72 && mob.profile().has(RangerProfile.Trait.LONG_WATCH) ? 290 : 150;
        if (option.travel() > 0) {
            if (!mob.getNavigation().moveTo(option.path(), 1)) return false;
            route = mob.getNavigation().getPath();
            SearchMeter.pathStarts++;
            mob.metrics().postStarts++;
            node = -1;
            deadline = mob.tickCount + 32 + 2 * option.travel();
        } else {
            mob.getNavigation().stop();
            holdUntil = mob.tickCount + (mob.getTarget() == null ? guardTicks : COMBAT_HOLD);
        }
        destination = option.post().feet();
        return true;
    }

    private boolean atPost(Ranger mob) {
        return mob.getBlockY() == destination.getY()
                && Vec3.atBottomCenterOf(destination).distanceToSqr(mob.position()) < 1.5;
    }

    private boolean advance(ServerLevel level, Ranger mob) {
        int now = mob.tickCount;
        if (atPost(mob) && mob.onGround()) {
            mob.getNavigation().stop();
            mob.setSprinting(false);
            route = null;
            mob.metrics().postArrivals++;
            holdUntil = now + (mob.getTarget() == null ? guardTicks : COMBAT_HOLD);
            return true;
        }
        if (route.getNextNodeIndex() != node) {
            node = route.getNextNodeIndex();
            lastProgress = now;
        }
        if (mob.getNavigation().getPath() != route || route.isDone() || now >= deadline
                || now - lastProgress > 26 || now % 8 == 0 && !PositionQuery.canStand(level, mob, destination)) {
            mob.metrics().postAborts++;
            stop(mob);
            return false;
        }
        mob.exchanges.action = "take_post";
        mob.setSprinting(true);
        return true;
    }

    private boolean hold(Ranger mob) {
        mob.setSprinting(false);
        mob.exchanges.action = "guard_post";
        mob.metrics().postHoldTicks++;
        return true;
    }
}
