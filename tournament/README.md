# Playtests and automated tournaments

Run commands from the **repository root**. Use [the play server](../README.md#play-server)
to fight the mobs yourself, [scenarios](#scenarios) to compare candidates
against the same scripted opponents, or a [round-robin](#round-robins) to
see which profiles beat each other. [Experiment results](../EXPERIMENTS.md)
are recorded separately.

## Player sessions

`./gradlew runPlay` starts the arena server. Joining starts a series.
See the [quick start](../README.md#play-server) for a blinded comparison,
in-game commands and the post-session report.

| Option | Default | Meaning |
|---|---|---|
| `-Pprofiles` | [PlaySeries pool](../src/main/java/dev/alex/mobai/tournament/PlaySeries.java) | Comma-separated [ranger and melee IDs](../docs/ranger.md), e.g. `edge_rotate_pathfinder,melee:raider_adaptive`. |
| `-Pscenarios` | empty | Run a human scenario series instead: scenario IDs, `raider`, `heights` or `all`. `-Prounds` is rounds per scenario. |
| `-PscenarioRanger` | empty | For `heights` scenarios, put this ranger in the candidate role and play the other side yourself. |
| `-Prounds` | `5` | Rounds each for Feint, Kestrel and Merlin if selected. |
| `-PotherRounds` | `2` | Rounds each for all other selected opponents. |
| `-Pblind` | `false` | Hide the profile on the nametag, sidebar and round messages. |
| `-PplayMap` | All | Exact arena name or prefix, e.g. `canopy` or `canopy-2`. |
| `-Pmapset` | `standard` | Arena set: `standard`, `tactical`, `all` (standard + tactical) or `heights` (paired decks). |
| `-PplayTicks` | `2400` | Round time limit in ticks (20 ticks per second). |
| `-Pkit` | `standard` | Starting kit: `standard`, `diamond` (full diamond armour), `archer`, `brawler`, `potions` or `builder`. |

The server resets health, hunger and the selected kit each round. The
`standard` kit includes a bow, diamond sword, full iron armour, a shield, 128 arrows,
32 bread and a lava bucket. `diamond` is the same with full diamond armour
and steak instead of bread.
Switch with `/alexai kit <name>`: `archer` adds
arrows and speed potions, `brawler` has a shield and golden apples, `potions`
includes splash healing, and `builder` supplies blocks, ladders and water.

**Manual tests in an existing world** use separate commands and logs:

- `/alexai duel a` and `/alexai duel b` start individual rounds against
  `kiter_finish` and the default ranger, with labels shuffled once at launch.
  End a round with `/alexai duel stop`. See `human-<timestamp>/` and
  `human-label-map.json` under `tournament/results/`.
- `/alexai series start` runs a blinded pool of rangers. Use
  `/alexai series next` or `/alexai series stop`. The results and
  `mapping.json` are in `tournament/results/live-<timestamp>/`.

## Scenarios

For a quick comparison of two candidates against three player proxies
(2 × 3 × 32 = 192 bouts):

```sh
./gradlew runTournament -Prounds=32 -Ptraces=false \
  -Pprofiles=edge_rotate_kestrel,edge_rotate_falcon_feint \
  -Pscenarios=player_proxy,player_strafe,player_pounce
```

Use `-Pscenarios=all` for the whole suite. Each scenario supplies its own
opponent, starting health, food, arena selection and spawn adjustments.
Candidates play the same schedule. Self-play pairings are skipped.

| Focus | Scenario IDs |
|---|---|
| Player proxies | `player_proxy`, `player_strafe`, `player_pounce` |
| Raider pressure | `raider_open`, `raider_flank`, `raider_shadow`, `raider_undercroft`, `raider_cutoff` |
| Legacy melee rush | `covered_rush`, `zigzag_rush`, `armored_rush`, `weapon_switch`, `spiral_rush`, `wounded_rusher` |
| Sightlines and cover | `locked_angle`, `layered_aperture`, `wounded_camper`, `known_peek`, `blind_corner` |
| Moving opponents | `equal_open`, `equal_forest`, `pressure_mirror`, `erratic_mobile` |
| Health and recovery | `hp_advantage`, `hp_disadvantage`, `both_critical`, `recovering_enemy`, `recovering_retreat` |
| Bait and retreat | `retreat_bait`, `feigned_weakness` |

The raider scenarios all use the stronger benchmark duelist in full iron
armour and a 20 HP player-sized body. `raider_open` starts on visible ground;
`raider_flank` uses a full-distance approach; `raider_shadow` uses `raider_ghost`
on the dense layouts, while the other four use `raider_adaptive`.
`raider_undercroft` starts under the candidate's platform; `raider_cutoff` starts on the
candidate's usual stair exit. The old six rush IDs remain available explicitly
for comparisons with earlier runs, but are not part of `-Pscenarios=all`.

Use `-Pscenarios=raider` for all five. For an A/B comparison, override the
opponent on each scheduled map and side with `-Praiders`:

```sh
./gradlew runTournament -Prounds=32 -Ptraces=false -Pprofiles=edge_rotate_kestrel \
  -Pscenarios=raider -Praiders=raider,raider_global,raider_ghost,raider_intercept,raider_adaptive
python3 tournament/analyze_raider.py tournament/results/pilot-TIMESTAMP
```

`analyze_raider.py` reports observed reaches and hits even without traces.
`preDmg` is HP lost by first sampled reach (or bout end if never reached).
`found` and `spotted` are distances at first target acquisition by the
raider and its opponent, respectively. `streak` is the longest continuous
exposure in ticks before reach, `hidden` is concealed travel in blocks.
`detour` and `fails` count selected alternatives and failed or stuck routes.
`planUs` measures tactical search microseconds per bout tick. Trace-derived
hit gaps are approximate: two-tick positions may already include knockback.

**Headless melee diagnostics** (explicit only): `raider_contact` starts both
fighters two blocks apart with normal movement and removes the ranger's bow.
`raider_trade` additionally disables AI and movement, using the normal game
damage calculation and the fighters' 13/20-tick cooldowns. Left acts one tick
earlier; rematches swap sides. `raider_trade_15`, `raider_trade_10`, and
`raider_trade_5` reduce the raider's starting HP. Use an even round count:

```sh
./gradlew runTournament -Prounds=32 -Pprofiles=edge_rotate_kestrel \
  -Pscenarios=raider_trade,raider_trade_15,raider_trade_10,raider_trade_5,raider_contact \
  -Praiders=raider_adaptive,raider
```

The three player proxies still use 20 HP and full iron armour. `player_proxy`
uses an erratic archer. `player_strafe` changes direction or pauses every
12–35 ticks while drawing. It switches to a sword within seven blocks,
or twelve against an opponent below 45% HP. `player_pounce` uses the same
behaviour but starts closer, with the candidate at 40% HP. These are
scripted stress tests; use real play sessions to assess how the AI feels.

### Elevated fighting scenarios

```sh
./gradlew runTournament -Pmapset=heights -Pscenarios=heights -Prounds=32 \
  -Pprofiles=merlin_v2,merlin -Ptraces=true
python3 tournament/analyze_scenarios.py RUN --paired --reference merlin_v2
python3 tournament/analyze_merlin.py RUN --profile merlin --traces
./gradlew runPlay -Pmapset=heights -Pscenarios=bridge_duel,stair_ambush
./gradlew runPlay -Pmapset=heights -Pscenarios=heights -PscenarioRanger=merlin -Prounds=2
```

The opt-in `heights` set has 16 rotationally symmetric layouts: decks four
to seven blocks up, one- or two-wide bridges, and two cover arrangements.
Each deck has outer and inner stairs. Stairs from the ground also reach both
bridge bays. Near each spawn is a raised home overwatch reached by two
coverless one-wide bridges: one directly from the spawn-side antechamber and
one perpendicular from an arena-side landing, so a shot along either bridge
can knock a rusher off. A contested two-tier dais occupies the centre, with
four gangways from the decks and bridges and low cover on its crown. Tests
check all starts for walkability and two-way access.
The existing `all` selections keep their original schedules. Use the
`heights` map set with the `heights` scenario group or individual IDs:

| ID | Test |
|---|---|
| `high_ground` | Both fighters start on the ground near opposing stair approaches. Does either climb? |
| `bridge_duel` | Kestrel faces the candidate across a narrow bridge. |
| `tower_assault` | The candidate starts below a deck held by Merlin v1. |
| `stair_ambush` | A concealed adaptive raider approaches the candidate's deck from the stair foot. |
| `crossfire` | Merlin v1 and the candidate have diagonal views and two crossing routes. |
| `recovery_pressure` | The candidate starts at 55% health and 13 food against a healthy Kestrel. |

`-Pmapset=heights -Pscenarios=strongpoints` selects a separate five-scenario
suite in either `runTournament` or `runPlay`. The original `heights` schedule
is unchanged. Use `-PscenarioRanger=merlin` in `runPlay` to attack Merlin's
position yourself.

Run both groups together with `-Pscenarios=heights,strongpoints`. For example:

```sh
./gradlew runTournament -Pmapset=heights -Pscenarios=heights,strongpoints \
  -Pprofiles=merlin,merlin_v3 -Prounds=128 -Ptraces=false
python3 tournament/analyze_scenarios.py RUN --paired --reference merlin_v3
```

| ID | Test |
|---|---|
| `watch_defence` | Defend a home overwatch against an adaptive raider near the spawn-side stairs. |
| `watch_race` | Both fighters start on the ground near opposite approaches to one overwatch. |
| `watch_flank` | A ghost raider starts below the overwatch between its two approaches. |
| `watch_breach` | An adaptive raider starts partway across the arena-side bridge. |
| `watch_assault` | Attack a home overwatch held by Merlin Duel. Self-play with Duel is skipped. |

Starts are rotated 180° for the rematch, preserving the roles.
`-Pmapset=heights` without scenarios
still runs ordinary round-robins from the corner platforms.

Platform labels describe the corner structures. For actual starting
positions after scenario placement, read `spawnLeft` and `spawnRight`
in `bouts.jsonl` or `playerSpawn` and `opponentSpawn` in `rounds.jsonl`.
Each is a world-space `[x, y, z]` array.

With `-PscenarioRanger=merlin`, you can defend the tower against Merlin
or try to stop his climb in `high_ground`. You take the opponent's position,
health fraction and food while retaining your player kit. The summary and
round log identify these matchups as `scenario/profile`. Without the option,
you play the candidate against the listed benchmark.

### Player scenario series

To fight the new raider setups yourself instead of running candidates against
them, start the play server with a scenario list:

```sh
./gradlew runPlay -Pscenarios=raider -Prounds=3
```

The human takes the candidate's starting health and position for each round;
the raider gets the scenario's opponent kit and spawn. `-Pscenarios` also
accepts explicit IDs such as `raider_undercroft,raider_cutoff`, or `all` for
the whole suite. In game you can start a fresh series with
`/alexai scenario raider_flank` for any active scenario ID.

See [Scenario.java](../src/main/java/dev/alex/mobai/tournament/Scenario.java)
for the exact matchups and [TournamentRunner.java](../src/main/java/dev/alex/mobai/tournament/TournamentRunner.java)
for equipment, routes and temporary terrain.

## Round-robins

Omit `-Pscenarios` to play all distinct pairs of selected rangers:

```sh
./gradlew runTournament -Prounds=32 -Ptraces=false \
  -Pprofiles=legacy,planner,edge_rotate_tenacious,edge_rotate_cascade,edge_rotate_kestrel
```

`-Pmapset=tactical` runs the positioning arena set with the same schedule and
controls; combine it with scenarios or round-robins to compare positioning
behaviour against a `-Pmapset=standard` baseline.

`-Pmode=melee` runs ranger vs duelist and duelist vs duelist.
`-Pmode=both` adds ranger vs ranger. Select duelists with
`-Pmelee=raider,raider_adaptive,raider_global` (no `melee:` prefix here).
Default is `rush,cover,edge,raider_adaptive,raider_ghost`.

### Headless settings

- **Schedule:** `-Prounds` counts fights per pairing (default 20). Consecutive
  fights swap sides on the same map. Use multiples of 32 for equal coverage
  of both sides on all 16 arenas. Some scenarios restrict the map pool.
- **Limit:** `-Pticks=1600` allows 80 seconds of game time. Leaving the
  arena is a loss. `-Parenas=16` and `-Pconcurrent=16` allow one active
  bout per arena. The server stops after the run.
- **Map set:** `-Pmapset=standard` (default) is the original 16-arena mix.
  `-Pmapset=tactical` replaces the pool with 16 positioning-focused arenas:
  four copies each of `castle`, `ramparts`, `spans` and `towers`, with
  multi-floor keeps, wall-walks, thin bridges, sparse vertical exits and compact
  spawn platforms. `-Pmapset=all` interleaves both families; use
  `-Parenas=32` to build the complete combined pool. Earlier standard runs stay
  comparable because the default pool is unchanged. `-Pmapset=heights` selects
  the [paired deck layouts](#elevated-fighting-scenarios).
- **Speed:** tick sprint is on by default. Use `-Psprint=false` for
  real-time pacing. Join `localhost:25566` to spectate; `/alexai duel watch`
  returns you to the overview.
- **Controls:** `-PrangerBread=false` removes bread. `-PrangerMelee=false`
  disables ranger melee, or append `:bow` to just one ranger ID, e.g.
  `-Pprofiles=edge_rotate_kestrel,edge_rotate_kestrel:bow`.
- **Storage:** `-Ptraces=false` skips the per-round position files. Keep
  traces for diagnosing individual fights; turn them off for large runs.

## Parallel servers

[`parallel.sh`](parallel.sh) builds once and starts eight servers on ports
25566–25573. Each uses its own world, logs and results. The script accepts
environment variables instead of Gradle options. For a full scenario run:

```sh
ROUNDS=192 TRACES=false HEAP=1100M SCENARIOS=all \
PROFILES=edge_rotate_tenacious,edge_rotate_cascade,edge_rotate_kestrel \
./tournament/parallel.sh
```

`HEAP` is **per server** (default `2G`). Use a multiple of 16 rounds to
balance the shards. At 256 rounds each shard visits every arena for an
unrestricted pairing. Run one sharded tournament at a time; the first
shard also shares its port with the single-server runner.
If a spectator server is using 25566, set `ORG_GRADLE_PROJECT_tournamentPort=25666`
for `parallel.sh` to use ports 25666–25673 instead (`-PtournamentPort=25666`
for a direct Gradle invocation).

### Merlin comparison

The default comparison pool is Kestrel, Feint and Merlin. To measure
the incremental changes to Feint, run:

```sh
ROUNDS=64 TRACES=false HEAP=1100M \
PROFILES=edge_rotate_falcon_feint,merlin_v1,merlin_v2,merlin \
./tournament/parallel.sh
python3 tournament/analyze_merlin.py RUN --profile merlin --terrain --outcomes
```

`analyze_merlin.py` checks complete side-swapped pairs and reports approximate
95% intervals on direct scores using the mean of each rematch pair. Use
`analyze_scenarios.py --paired` for common opponents. Planning time is in
microseconds per bout tick and includes the new pre-contact overlook search.
Compare on the same machine and with similar load.

With `--traces`, the Merlin report instead counts bouts containing climbs,
dodges or a rise of at least three blocks from spawn (the first sampled
position on older runs).
`upByContact` and `upAfter` split the samples at first target acquisition
by either fighter. A bout can qualify for both. `upShots` counts shots at
that relative height after contact. Two-tick samples can include jumps.

For individual decisions, enable traces. `decisionA` and `decisionB` (play:
`decision`) contain the latest scored choice or null. Deduplicate consecutive
samples by the decision's entity `tick`. `situation` records the trigger;
`maneuverA` and `maneuverB` (play: `maneuver`) describe movement at the time
of the sample. Scores are relative utilities;
missing alternatives were unavailable. `confidence` is the largest normalized
forecast weight, not a measured hit probability. `ROUTE_REJECTED` indicates
fallback to the usual controller. Summary-only runs still record counts under
`metricsLeft` and `metricsRight`, including decisions, relocations, rejected
routes, partial sight ticks and learned reactions. The totals include decisions
between trace samples. `alternatives` counts forecast locations across searches.

Compare `merlin_v1` and `merlin_v2` to isolate footwork, or `merlin_duel`
and `merlin` for tactical movement and draw timing. Run `-Pmapset=tactical`
on both spawn sides. `exposureA/B` (play: `exposure`) estimates the visible
fraction of a ranger from nine weighted body samples every two ticks.
`idleExposedSamples` counts movement below 0.04 blocks while exposed;
`clippedSamples` counts exposure despite blocked eye contact. `longestExposedIdle`
is in ticks and `closeShots` counts new shots sampled within 15 blocks.
These diagnostics use the observer's actual position and never guide the AI.

`chargeA/B` (play: `charge`) is the current bow use time. `cancelledDraws`
counts charge drops without a shot between consecutive server ticks.
`lateCancels` starts at 15 ticks; `chargeLost` caps each loss at 20.
`sprintCancels`, `swordCancels` and `mealCancels` describe the state observed
on cancellation. `readyVisibleTicks` and `readyBlindTicks` count fully drawn
combat ticks by sight, before the final trajectory check. `protectedDraws`
counts ticks reserving an open lane for release. `shoulderSightTicks` counts
all side sightings. `shoulderShots` includes shoulder and lower side samples;
`slotShots` counts releases at the additional head and ankle corners. `learnedSwitches`
counts releases with materially changed lead, and `flankPredictions` counts
flank searches with at least one predicted exit. `timingChanges` counts
delayed redraws by the experimental `merlin_rhythm` profile.

`highSamples` and `highShots` use the deck elevation on `heights` and four
blocks above the arena base elsewhere (including spawns). `aboveSamples`
requires two blocks over the opponent. `climbs` counts increases between
grounded samples, `falls` drops of at least three. `bridgeSamples` and
`bridgeCrossings` track grounded bridge use on `heights` only; a crossing
visits both ends in a single traversal. `overlookStarts` counts deliberate
ascents, `overlookGains` counts routes gaining at least three grounded
blocks, and `overlookArrivals` counts reaching the chosen destination.
Spotting an opponent mid-climb can end a survey before arrival.

`postSearches` counts strongpoint searches. `postStarts`, `postArrivals`
and `postAborts` count navigation starts, arrivals and route failures.
`bridgeEscapes` counts attempted sprints across a second span. `postHoldTicks`
includes guarding before contact; `postShots` counts combat releases under
the strongpoint plan. `overwatchSamples` and `daisSamples` count two-tick
samples over either home overwatch and the central dais, respectively.
`overwatchShots` and `daisShots` assign shots since the last sample to the
current region, regardless of which controller fired.

With traces enabled, `shots.jsonl` records observer-only projectile
telemetry per bout: a side-local shot ID, projectile UUID, launch tick and
position, chosen aim sample (`torso`, `head`, `low*`, `shoulder*`, `crown*`
or `ankle*`), expected flight time, observed block/entity impact or expiration,
damage, closest approach to the defender and the defender's position at
launch and closest approach. Target positions after loss of sight appear
only in this observer file. `plan.jsonl` records capped per-main-search
timing samples for the opening survey and combat searches; `metricsLeft`
and `metricsRight` carry the matching totals (`survey*` and `combat*` plus
`overlook*` starts, route nodes, planned Y, grounded gain, committed ticks
and stop reasons). `python3 tournament/analyze_shots.py RUN` and
`python3 tournament/analyze_plan.py RUN` summarise those files;
`python3 tournament/analyze_trace.py RUN --profile PROFILE` and
`python3 tournament/analyze_close.py RUN` report trace movement and
close-pressure diagnostics.

`outcomes` groups choices by action. `withShot` counts decisions followed
by at least one shot before another decision or 60 ticks, whichever comes
first. `dealt` and `taken` use damage events within the same window, so an
arrow in flight can count towards a later choice. Headless results use
actual HP lost; play counts NeoForge health damage to the targeted player.
These are associations; the actions have different starting conditions.

To reproduce the focused common-opponent comparison:

```sh
./gradlew runTournament -Prounds=96 -Ptraces=false \
  -Pprofiles=edge_rotate_falcon_feint,merlin \
  -Pscenarios=raider_undercroft,raider_open,known_peek,player_pounce,equal_forest,blind_corner
python3 tournament/analyze_scenarios.py RUN --paired --reference edge_rotate_falcon_feint
```

## Reading results

Start with `summary.md`. A win scores one point, a draw half and a loss
zero. **Score is different from win rate.** Check draws and first contact
alongside score, especially on obstructed maps.

Use the actual run directory in place of `RUN` below:

- Single server: `tournament/results/pilot-<timestamp>/`
- Eight servers: `tournament/results/pilot-<timestamp>-shards8/aggregated/`

Both contain `bouts.jsonl` and, with traces enabled, `round-*.jsonl`.
The [merger](aggregate.py) checks for missing or duplicate rounds and
unequal pair counts. See `shards.json` for its report.

**Scenario results** (Python 3):

```sh
python3 tournament/analyze_scenarios.py RUN --paired --reference edge_rotate_kestrel
```

`--paired` checks matching schedules and keeps both sides of each rematch
together when estimating 95% intervals. They measure variation on the tested
maps and opponents. Filter with `--scenarios player_strafe,player_pounce`,
group by spawn with `--platforms`, or export per-scenario data with `--json`.

For mixed combat, inspect `metricsLeft` and `metricsRight` in `bouts.jsonl`.
`commits` counts Falcon melee commitments (including forced counters and
approaches abandoned before Feint equips the sword);
`connected` counts engagements with at least one successful swing.
`pursuitTicks`, `pursuitRoutes` and `pursuitFailures` distinguish closing
from contact. `disengages` counts returns to ranged tactics; a bout can end
during an engagement. `quickReturns` counts returns to the bow within six
ticks of switching to the sword. `swordDamage` and `arrowDamage` count HP
removed from tournament mobs, including killing blows.

**Round-robin results** (the environment setup uses `uv` on first install):

```sh
./tournament/analysis-env.sh
tournament/.venv/bin/python tournament/analyze_roundrobin.py RUN \
  --reference edge_rotate_tenacious --matrix
```

`--matrix` writes `matchups.csv` and `matchups.svg` in score order. Read
each row against the numbered column; hover for the exact pairing. The
Bradley–Terry fit uses decisive bouts and accounts for spawn side.

**Investigating behaviour:** `python3 tournament/compare.py RUN --by opponent`
also supports `--by arena`, `--by terrain`, `--by opening`, `--arena maze-2`
and `--against planner,utility`. Trace-only measurements show `-` if traces
are absent. For specialised comparisons, see [food controls](analyze_food.py),
[cover tuning](analyze_factorial.py) and [raider movement](analyze_raider.py)
(`python3 tournament/analyze_raider.py RUN`, including first-hit distance and
approach turns from the per-round traces).

| Metric | Interpretation |
|---|---|
| `noContact`, `firstTick` | Bouts without target acquisition; mean first acquisition tick in bouts with contact. |
| `stalled%`, `recovered%`, `replyTicks` | Four unanswered shots; whether and how soon the ranger replied. Estimated from two-tick traces. |
| `peeks`, `changes` | Shots from cover and completed moves to a different post. |
| `slipWalks`, `slipSprints`, `slipVaults` | Non-sprinting and sprinting dodges. Vaults are a subset of walks. |
| `jumpPeeks`, `jumpShots` | Attempts to see over cover and shots released during those attempts. |
| `planUs/tick` | Movement and decision time including path requests, divided by bout ticks. |

## Arenas

The play and headless servers build 16 arenas of 66×66 blocks. The default
`standard` set uses layouts `canopy`, `hills`, `maze`, `peaks`, `pillars`,
`plains`, `procedural`, `ruins`, `town` and `village`; some appear twice with
different seeds. Starting sight isn't guaranteed. Before contact, mobs survey
waypoints near the centre and then try a widening spiral without knowing the
other spawn.

The `tactical` set adds four positioning-focused layouts, four copies each
with varied compact spawn platforms and some geometry shifts:

- `castle`: a three-storey keep with two stairwells per floor transition,
  partitioned rooms with 1-wide doorways, a crenellated curtain wall with four
  wall-walk stairs, courtyard barricades and four 1-wide bridges with cover
  bays from the wall-walks to the keep's first floor.
- `ramparts`: two walled compounds with two wall-walk stairs each, courtyard
  clutter, a central two-level tower with a raised perch, two ground stairs,
  and three bridge routes with covered mid-span bays.
- `spans`: a sunken basin with four elevated platforms in a 1-wide bridge
  cycle, two upper perches, three rim access stairs, three basin exits, low
  basin cover walls, and cover-bayed bridge piers.
- `towers`: four towers with upper turrets of different heights linked by a
  square of 1-wide bridges with covered mid-bays, four ground access stairs,
  and a cluttered central courtyard.

Tactical layouts keep a few tree planters on their open ground, use 1-wide
interior/bridge openings deliberately, place low cover and clutter to break
sightlines into fighting lanes, and leave several ways back up from low areas
or bridge falls. A GameTest (`tactical_arenas`) builds the tactical set and
checks that both spawns are mutually reachable and that no reachable cell is a
one-way sink; this check does not run during normal arena generation.

Platform labels encode shape, size, rise, rail, overhang, position and stair
direction. For example, `sq9x9-r5-crenel-oh0@13,13E` means a square 9×9 deck
five blocks up, crenellated rails, flush supports and east-facing stairs at
`13,13`. `oh1` marks a one-block overhang. Platform traits vary with layout,
so a difference by platform alone doesn't establish the cause.
