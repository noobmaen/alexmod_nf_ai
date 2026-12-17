# Merlin: next investigation

## What to preserve

Keep `merlin` as the tactical candidate. A modest loss against bots is
acceptable if players find the movement more interesting and can read and
counter it. `merlin_duel` has the same wider aim and earlier dodges but
omits the new draw timing and elevation search. `merlin_v2` is the old
Merlin. Falcon Feint is still the default. Keep these controls fixed; add
each new idea under a separate ID in `RangerProfile`. Record the Git
revision, profiles, map set, rounds, concurrency, gear, trace settings and
result directory for every run. Results are local and gitignored.

Start with the [experiment log](../EXPERIMENTS.md) and
[tournament guide](../tournament/README.md). The latest bot runs give a
baseline for skill and movement. The previous human sessions predate these
changes. They cannot answer which version is more fun to fight.

**First bot check: reproduce the tactical head-to-head loss.** In
`pilot-merlin-confirm-tactical`, Merlin scored 40.2% against Duel in 128
fights, including 29.7% in 32 fights on `towers`. This is a different
test from the `tower_assault` scenario. Run the following before tuning:

```sh
ROUNDS=1024 HEAP=1100M TRACES=false MAPSET=tactical \
  PROFILES=merlin,merlin_duel,merlin_v2 ./tournament/parallel.sh
python3 tournament/analyze_merlin.py RUN --terrain --outcomes
```

If the loss persists, replay `merlin` vs `merlin_duel` with 128 traced
rounds. Inspect `towers` and `spans` first. Compare first damage, return
fire after a dodge, shots over the parapet and time exposed after a
climb. Run the two isolated variants in section 3. On `towers`, Merlin
gained three blocks just 0.19 times per fight in this matchup, so do not
assume climbing caused the deficit. Compare sides separately: across
the four tactical layouts, the left fighter scored only 33.2% here.

## 1. Test the player experience first

1. Use the same kit, player, arena family and round limit within each block.
   Start with this blinded 12-round block; both round flags matter because
   `merlin_duel` belongs to the shorter comparison group.

   ```sh
   ./gradlew runPlay -Pblind=true -Pmapset=tactical -PplayMap=spans \
     -Pprofiles=merlin,merlin_duel -Prounds=6 -PotherRounds=6
   ```

   Join `localhost:25565` with `./gradlew runClient` in another terminal.
   Repeat on `ramparts` and a standard layout such as `ruins`, with breaks
   between blocks. The server shuffles opponents and alternates sides
   globally. Check actual maps and spawns after each block: individual
   profiles need not get equal sides. Replay an imbalanced block before
   interpreting a small difference.
2. Before revealing the labels, record round number, interest, fairness and
   predictability on 1–5 scales. Write down when a move forced a new
   response, when the ranger looked stuck, and whether a hit seemed to
   pass through cover. Include approximate times and the player's tactic
   (aimed bow, strafe, rush, retreat to eat). Keep skipped rounds separate.
3. Use an unblinded diagnostic block for deliberate counterplay:

   ```sh
   ./gradlew runPlay -Pmapset=heights -PscenarioRanger=merlin \
     -Pscenarios=high_ground,tower_assault,stair_ambush,recovery_pressure -Prounds=3
   ```

   Contest the climb, hold the tower lip, rush up the stairs and interrupt
   recovery. Repeat with `merlin_duel`. This option swaps starting roles
   and resources while the player retains their kit. The two-second grace
   period lets the player move; record early pushes.
4. After the block, run `python3 tournament/analyze_play.py RUN` on the
   `tournament/results/play-…` directory. Join `rounds.jsonl` and
   `trace.jsonl` by round. Look at the 40 ticks around each note, including
   both positions, player aim, `charge`, `maneuver`, `exposure` and
   `decision`. Compare within player and layout. Prioritize a tactic that
   repeatedly changes player decisions without producing unfair hits.

## 2. Diagnose the two largest sources of repetitive fights

**Long-range stalemates.** Start with `pilot-merlin-ranged-trace` rounds
13, 45, 77 and 78 on `hills-2`. Each side fired 61 arrows. Changing draw
timing in `merlin_rhythm` still yielded 123 timeouts in 128 fights against
v2 and Feint on that layout. For a fresh trace sample:

```sh
./gradlew runTournament -Pmapset=standard -Prounds=128 -Ptraces=true \
  -Pprofiles=merlin,merlin_v2
python3 tournament/analyze_merlin.py RUN --terrain --outcomes
python3 tournament/analyze_merlin.py RUN --traces
```

- Split `hills-1` from `hills-2`, and separate both maze variants using the
  full `arena` field. Compare timeouts with decisive fights on the same
  side. Count repeated releases from within two blocks, time since damage,
  actual change in range, movement toward stairs, remaining charge when
  dodging, and navigation failures. Separate zero-damage fights from
  exchanges where healing erased damage.
- Add trace-only shot IDs, launch tick and position, chosen aim sample,
  expected flight time, observed impact block/entity or expiration, and
  closest approach to the defender. Match by projectile UUID and bout,
  including lethal hits. Keep target positions after loss of sight in
  observer telemetry only. A two-tick position trace alone cannot identify
  a miss caused by spread, terrain, or a late dodge.
- If arrows keep hitting rails, score clearance along the arc and try a
  lateral firing tile. If dodges dominate, test leaving the lane after
  5–8 consecutive misses without damage. In `MerlinPlan` try one covered
  move when the bow is empty and the opponent has just fired. Use
  `RangerPlan.divert` and the existing search budgets. Bound the commitment,
  abort on an incoming hit, rush or meal, and suppress repeated failed
  endpoints. Compare against staying high. Avoid special cases for map IDs.
- For mazes, check last-seen age and whether a previously rejected doorway
  is revisited. If the ranger circles a blind corner, try a short penalty
  on revisited exits in `Vantage` before changing the general aggression
  rules. Screen the hills and maze changes independently.

**Elevation and tower approaches.** `high_ground` produced 6.22 high shots
per fight vs 0.03 for Duel, but first contact took 101 vs 24 ticks.
`tower_assault` scored 52.0% vs Duel's 57.8%; the interval on that
difference includes zero. Replicate before treating this as a regression.

```sh
./gradlew runTournament -Pmapset=heights -Prounds=32 -Ptraces=true \
  -Pscenarios=high_ground,tower_assault,stair_ambush,bridge_duel \
  -Pprofiles=merlin,merlin_duel
python3 tournament/analyze_scenarios.py RUN --paired --reference merlin_duel
python3 tournament/analyze_merlin.py RUN --profile merlin --traces
```

- In `OverlookPlan` record planned height, route length, actual grounded
  gain, ticks committed and stop reason (contact, danger, path replaced,
  deadline or arrival). Separate opening surveys from combat climbs. Check
  damage taken en route and whether a shot followed within 40 ticks.
  Stopping early because a lane opened is often useful.
- Split by deck height, bridge width, screen height, rotation and attacker
  role. Check `spawnLeft`/`spawnRight` and relative elevation; raw
  `highSamples` includes starting on a tower. Inspect successful and failed
  ascents before changing weights.
- First test a cheaper intermediate landing with a usable firing arc and
  two exits. Separately try a covered side stair after the defender shoots.
  Penalize prolonged exposure on the last few nodes. Fall back immediately
  if a path fails. Retain the protected draw and arrow interruption rules.
  Add GameTests for a screened landing, an exposed shortcut, an unreachable
  tower and a threat arriving mid-climb.

## 3. Investigate close pressure and planning cost

- On the original suite Merlin trailed Duel by 5.7 points on `player_pounce`
  and 5.2 on `raider_undercroft`. Both intervals include zero. Repeat
  these and `raider_cutoff` at 512 rounds per candidate with the same
  equipment and side swaps. Then trace 32 rounds each. Compare first
  sight to first hit, bow charge lost, sword switching, damage before
  contact, escape paths and `contactDamage`. Check whether the player
  can reproduce the vulnerable moment with a close rush.
- Separate the draw and climb effects by testing two new profiles:
  `MERLIN_DUEL` plus `KEEP_DRAW` alone, and `MERLIN_DUEL` plus `OVERLOOK`
  alone. The existing tempo and height controls inherit v2, so they cannot
  isolate these interactions. If draw protection causes a late retreat,
  compare time to contact with time to release before protecting the shot.
  If the opening survey walks into a rush, test abandoning it on the first
  visible melee approach. Do not feed the hidden raider's position into
  the survey.
- On the original suite measured planning time was 60.3 vs 47.0 µs per
  tick for Merlin vs Duel. Repeat after warm-up at fixed concurrency.
  Measure survey and combat search separately: calls, nodes, ray casts,
  budget refusals, path starts and p50/p95 time. Verify CPU samples with
  a profiler. If searches on flat maps dominate, try a longer retry after
  finding no climb until the ranger moves several blocks. Check first
  contact and climb gains on the elevated maps before keeping the change.

## 4. Screen and confirm one change at a time

Run `./gradlew runGameTestServer` first. Use a new candidate ID and a
unique `STAMP` for each run. Run one sharded campaign at a time; servers
share compiled classes. Do not rebuild during a campaign. Examples below
assume `CANDIDATE` holds the new profile ID:

```sh
ROUNDS=256 HEAP=1100M TRACES=false MAPSET=heights SCENARIOS=heights \
  PROFILES="merlin,$CANDIDATE" ./tournament/parallel.sh
ROUNDS=128 HEAP=1100M TRACES=false MAPSET=standard SCENARIOS=all \
  PROFILES="merlin,$CANDIDATE" ./tournament/parallel.sh
python3 tournament/analyze_scenarios.py RUN --paired --reference merlin
python3 tournament/analyze_scenarios.py RUN --paired --reference merlin \
  --scenarios player_proxy,player_strafe,player_pounce
```

For a surviving change, run fresh direct comparisons on both `standard`
and `tactical` using the command below, changing `MAPSET` between runs.
Repeat the affected scenario group at 512 rounds. Keep some new geometry
and a player block out of tuning for the last check.

```sh
ROUNDS=1024 HEAP=1100M TRACES=false MAPSET=standard \
  PROFILES="merlin,$CANDIDATE,merlin_duel,edge_rotate_falcon_feint" ./tournament/parallel.sh
python3 tournament/analyze_merlin.py RUN --profile "$CANDIDATE" --terrain --outcomes
```

**Proposed decision criteria:** score draws as half wins and pair complete
side swaps. Report outright wins, draws, no-contact bouts, per-side score,
damage, first contact, protected shots, relative elevation and planning
time alongside the paired interval. Check player proxies and raiders
separately. For a movement change, start with a tolerance of three
percentage points on the overall common-opponent score. If the interval
includes a larger loss, collect more pairs before accepting it. Investigate
any recurring subgroup loss above five points. Aim to halve the targeted
timeouts without replacing them with losses. Compare planning cost under
the same server load; investigate a rise over 20%. These are suggested
thresholds for the next experiment.

Keep tactical movement when scores are close and player feedback favors
it. Reject changes that depend on unseen targets, bypass real arrow
collision or increase the level search budgets. Log failed attempts as
well as successes in `EXPERIMENTS.md`. Treat changing the default ranger
as a separate decision after new human sessions.
