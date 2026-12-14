# Alex's Mob AI

Minecraft Java 26.4 · NeoForge 26.4.0.31-beta · Java 25 · ModDevGradle

## Try the Woodland Ranger

On Easy, Normal or Hard, use a Woodland Ranger Spawn Egg or summon one on an
open field with `/summon alexai:ranger ~ ~ ~`. Start in Creative, move 60–100
blocks away, then switch to Survival. Keep the ranger inside simulation distance.
There is no natural spawning. Creative and Spectator players are ignored.

* **Sight:** a fully visible player can be spotted up to 112 blocks away. Vanilla
  visibility modifiers apply. A lost target is hunted around its last known
  position; outside duels the default search lasts up to 15 seconds.
  `planner_global` allows 45 seconds for a wider search.
* **Choosing fights:** the ranger treats its initial position as home. It limits
  local destinations to a 48-block radius and can abandon an outward chase
  earlier. After breaking off it remembers the area or direction for 20 seconds.
  A visible player who closes to within 10 blocks can still draw its attention.
* **Movement:** against a visible bow user the ranger adjusts its distance
  based on recent evasions and interruptions. Against a rusher it can turn
  and sprint away for 15 ticks, at most once per 55 ticks. It uses
  player walking speed, sprint acceleration and bow slowdown. It must stop
  sprinting to draw, so a player can close the gap during a sustained chase.
* **Cover:** the ranger can break sight, draw behind nearby blocks and
  reappear. `SightHistory` remembers the last visible position and
  movement. `Engagement` decides whether to flank, seek shelter or return home.
  Partial exposure and lost sight now trigger a reposition/search that **keeps
  the target**, instead of dropping it and waiting. In duels it keeps hunting;
  only real damage or low health makes it break off. An unseen hit supplies a
  direction, not the hidden player's current location.
* **Bow:** it can draw within 76 blocks. It estimates movement from recent
  observations and checks the predicted path for blocks before releasing a
  vanilla arrow. Changing direction or taking cover can still make it miss.

The ranger uses a server-side vanilla `Goal` and `GroundPathNavigation`.
`ranger/RangerPlan` scores nearby destinations and shares the worker's per-level
walk budget. `RangerMoveControl` handles strafing and jumps. The planner uses
short local paths even at long sight distances. `planner_global` can instead
request a longer route to a selected region. Large mazes and complex
vertical terrain can still defeat it. Baritone isn't required: its published
26.3 build uses a client player context, while this mob runs on a 26.4 server.

The `alexai:ranger` GameTest checks an older save's movement speed, detection
at 96 blocks, a moving target, draw slowdown, sprint-jump retreat, a successful
melee rush and disengagement in Creative. Other scenarios check a pillar, a
pit, taking and holding low cover, leaving an exposed opening for shelter,
reacting to an unseen hit and breaking off a lure. They run in separate
batches so each ranger can only see its own test player.

Try the wider positioning experiment with
`/summon alexai:ranger ~ ~ ~ {RangerProfile:"planner_global"}`.

## Try the Woodland Duelist

The melee opponent exists to pressure the ranger, not as a balanced player mob.
Summon one with `/summon alexai:melee ~ ~ ~` or the Woodland Duelist Spawn Egg.
It carries an iron sword, sprints, and sprint-jumps on clear level stretches.
It uses the same bout-aware targeting as the ranger, so it fights players in
normal play and same-bout opponents during tournament bouts.

Two profiles are available through NBT:

```mcfunction
/summon alexai:melee ~ ~ ~ {MeleeProfile:"rush"}
/summon alexai:melee ~ ~ ~ {MeleeProfile:"cover"}
```

`rush` runs straight in. `cover` first seeks a nearby spot the opponent cannot
see, then closes. The ranger's profiles are selectable the same way with
`RangerProfile` (`legacy`, `legacy_aim`, `guard`, `guard_mutual`, `guard_shelter`,
`kiter`, `kiter_search`, `kiter_shelter`, `evasive`, `kiter_evade`, `kiter_press`,
`kiter_jink`, `kiter_weave`, `kiter_duel`, `kiter_finish`, `orbit`, `utility`,
`planner`, `planner_tempo`, `planner_global`, `hybrid`). The promoted default is `planner_tempo`;
`/summon alexai:ranger ~ ~ ~` uses it.

### Combat inventory

Both combat mobs have nine hotbar slots (0–8) and 27 reserve slots (9–35).
Rangers start with a bow and iron sword. Every profile can switch to melee
at close range, interrupting a draw, and switch back when the opponent moves
away. Duelists start with their sword. `CombatInventory` selects items by
slot, can swap a reserve stack into the hotbar and keeps the selected stack
in vanilla main-hand equipment. Other items and the selection persist under
`CombatInventory`. The slots accept ordinary item stacks, including supplies
for future potion and building actions.

For the blinded live series against every variant:

```mcfunction
/alexai series start
/alexai series next
/alexai series stop
```

The series gives every non-cheat variant two matches and the strong variants
(`planner_tempo`, `planner`, `utility`) two extra. Labels are shuffled; the mapping is written under
`tournament/results/live-<timestamp>/mapping.json` and not shown until the end.
The sidebar tracks the current label, match number, player/ranger wins and
remaining matches; each ranger has an aqua `Ranger <label>` nametag.

## Play server

A dedicated server for fighting the AI yourself:

```sh
./gradlew runPlay
```

The joiner is opped, is not made a spectator, and is automatically placed in
the arena tournament: it builds the same 16-arena map as the headless harness
(now floating at `y=30`), teleports the player into a random arena for each
round, alternates which corner the player starts from, and pits them against
every bot in shuffled order. The three strongest
variants (`planner_tempo`, `planner`, `utility`) get 5 rounds each; all other
ranger and melee variants get 2. Rounds end on death, leaving the arena or a
2-minute cap. The sidebar shows progress and score; results and a per-profile
summary are written to `tournament/results/play-<timestamp>/`.

`run-play/` is a throwaway superflat world regenerated on each launch, with
16-chunk view and simulation distance.

* `/alexai kit` – list or switch loadouts. Default `standard`: bow, diamond
  sword, 128 arrows, 32 bread, a lava bucket and a full iron armour set.
  `archer` trades chest and leg armour for 256 arrows and swiftness potions;
  `brawler` has a diamond sword, shield and golden apples; `potions` adds
  splash healing; `builder` adds blocks, a water bucket and ladders. Every kit
  also gets a lava bucket. Arrows go into the 27 main-inventory slots rather
  than the hotbar, and the selected kit is reapplied at the start of each round.
* `/alexai next` – skip the current round.
* `/alexai stop` – end the tournament.
* `/alexai fight` – leave the tournament and summon a single opponent 12
  blocks in front of you. `/alexai fight <profile>` picks any ranger or melee
  profile, for example `planner_global`, `kiter_jink` or `melee:cover`.
  `/alexai clear` removes it.

Natural mob spawning is off and time is fixed at noon so fights are repeatable.
Keep-inventory is on, so a death leaves the chosen kit in place, and arrows and
bread are topped up between rounds. After death the player respawns inside the
round's arena and the next round starts three seconds later, so the respawn
click never overlaps a new round. Opponent name tags carry no information
through walls: they appear only within 24 blocks (26 to hide again) and with
direct line of sight. The server listens on `localhost:25565`; stop it with
Ctrl-C or by killing the Gradle run.

## Tournament harness

Ranger and melee tactics can be compared headlessly:

* `legacy` holds cover and gives up when sight is lost.
* `legacy_aim` adds vertical lead against sprint-jumping targets.
* `guard` holds cover and keeps hunting around the last known position.
* `guard_mutual` only holds cover that also hides it from the opponent.
* `kiter` keeps moving and gives up when sight is lost.
* `kiter_search` keeps moving and keeps hunting.
* `evasive` advances with lateral strafes, sprint bursts and jumps; no cover planner.
* `kiter_shelter` adds exposure-aware reactions to the kiter/search base.
* `guard_shelter` adds exposure-aware cover and no duel hit-hiding to the guard base.
* `kiter_evade` adds geometric sidesteps away from incoming arrows.
* `kiter_press` keeps a blocked draw charged and holds a closer 20-block band.
* `kiter_jink` combines evasion and persistent draw with shorter strafe reversals.
* `kiter_weave` isolates the shorter strafe reversals from evasion and draw changes.
* `kiter_duel` adds shoot-first: a fully drawn bow releases before a sidestep.
* `kiter_finish` adds a low-health close-out that cuts the range to 13 blocks.
* `utility` scores the immediate choices of continuing a draw, pressing forward,
  sidestepping or buying time behind cover. Recent interruptions increase the
  value of finishing a turn.
* `planner` compares three-action sequences under two different estimates of
  the opponent's timing, then reconsiders the first action as observations change.
* `planner_tempo` also remembers observed evasions, estimates recovery from the
  opponent's visible actions and moves during its own cooldown. **Default.**
* `planner_global` adds a 7×7 map of candidate regions around home. It looks for
  an overlook, room to move back toward the interior, or a new view of the
  opponent's last known neighborhood. It remembers recently visited and failed
  regions, revisits its choice after 48 ticks or a change of situation, and
  leaves short-range decisions to the tempo planner.
* `hybrid` switches from utility to lookahead after interruptions, repeated
  unsuccessful attempts or a conflict near the end of a draw.
* melee `rush` sprint-jumps straight in; melee `cover` approaches via unseen spots.
* `legacy_punch` and `legacy_aim_punch` are **reference-only** Punch II builds and
  are never promoted; Punch is treated as cheating for the real AI.

Run a ranger-vs-ranger round-robin (different variants, never self-play):

```sh
./gradlew runTournament -Pmode=ranger -Prounds=20 -Pticks=800 -Pconcurrent=16 -Psprint=true
```

Run ranger-vs-melee:

```sh
./gradlew runTournament -Pmode=melee -Prounds=20 -Pconcurrent=16 -Psprint=true
```

Run both in one session, which is the default evaluation:

```sh
./gradlew runTournament -Pmode=both -Prounds=20 -Pconcurrent=16 -Psprint=true \
  -Pprofiles=legacy,legacy_aim,guard_mutual,kiter_search
```

Sprint is the recommended setting for tests and is on by default. It uses
vanilla's tick sprint to run the same simulation as fast as the CPU allows;
a 480-bout both-mode run takes about 17 seconds of simulation after startup.
Use `-Psprint=false` for real-time pacing, or `-Ptickrate=100` for a fixed
faster rate.

`-Prounds` is the number of rematches per pairing. Use multiples of 32 for
equal time on both sides of all 16 arenas. Override `-Pprofiles=...`
and `-Pmelee=...` as needed. The summary reports wins, games and win percentage
per profile plus a head-to-head table, so ranger-vs-ranger and ranger-vs-melee
results stay separable. The ranger pairings use distinct variants (`i < j`),
so a profile is never paired against itself.

For a tactical A/B run with matched opponents:

```sh
./gradlew runTournament -Pmode=ranger -Prounds=64 \
  -Pprofiles=kiter_finish,kiter_jink,kiter_press,utility,planner,planner_tempo,planner_global,hybrid
python3 tournament/compare.py tournament/results/pilot-YYYYMMDD-HHMMSS --against kiter_jink,kiter_press
```

Repeat with `-PrangerMelee=false` for a bow-only control, or use
`-Pprofiles=planner_tempo,planner_tempo:bow` to vary only the loadout within
one pairing. Replace the example directory with the actual run directory.
`--by opponent`, `--by arena`, `--by terrain` and `--by opening` split the results.
The open terrain group is plains and pit. The opening split uses
eye-to-eye visibility at spawn. `noContact` counts bouts where neither side
acquired the other. `firstTick` averages the tick of first acquisition among
bouts with contact.

To compare the two planners on the obstructed map and in the full rotation:

```sh
./gradlew runTournament -Pmode=both -Prounds=256 \
  -Pprofiles=planner_global,planner_tempo,utility,kiter_finish
python3 tournament/compare.py tournament/results/pilot-YYYYMMDD-HHMMSS --arena ruins --by opponent
python3 tournament/compare.py tournament/results/pilot-YYYYMMDD-HHMMSS --by opening
```

Score gives a draw half a point. `meleeHits` is the total number of successful
ranger melee hits. `stalled%` counts fights with four consecutive
unanswered shots; `recovered%` and `replyTicks` measure whether and how soon
the ranger replied with a shot after the fourth, irrespective of melee actions.
Cancellations and streaks are estimates
from two-tick samples. `planUs/tick` is wall time in the movement/decision
step divided by bout ticks, including local path requests and excluding the
rest of the server tick.

### Tactical benchmark (2026-12-14)

Two 2,560-bout ranger runs, 256 per pairing, 800 ticks per bout, all 16
arenas. Results are W–L–D. The corrected scheduler swaps contestants once
per rematch. These runs used a clear starting lane in both ruins arenas,
before the obstructed opening was restored.

| Profile | Bow only | Melee enabled | Score with melee |
|---|---:|---:|---:|
| `planner_tempo` | 772–177–75 | 759–188–77 | 77.9% |
| `planner` | 538–305–181 | 538–296–190 | 61.8% |
| `utility` | 466–318–240 | 458–328–238 | 56.3% |
| `kiter_duel` | 60–524–440 | 71–516–437 | 28.3% |
| `kiter_finish` | 33–545–446 | 41–539–444 | 25.7% |

With melee enabled `planner_tempo` beat the previous default `kiter_finish`
220–8–28, leading on all 16 arenas. Against the common opponent `kiter_duel`,
the fraction of bouts with four unanswered shots fell from 64.8% to 0%.
Spawn side and tick order still matter: `planner_tempo` won 40/128 on the left
and 112/128 on the right against `planner`, so keep the paired starts.

The initial melee rule often committed to a chase that never reached the
opponent. Requiring near-term contact against bow users reduced losses against
`kiter_finish:bow` from 28 to 3 in 128 games, with draws rising from 4 to 24.
The final mixed run had melee hits in 72 of 2,560 ranger bouts. In a separate
loadout A/B, `planner_tempo` went 60–66–2 against its own bow-only control,
128–0–0 against `rush` and 114–14–0 against `cover`. The main gain came from
the decision policy. `/alexai duel` compares the two defaults in blinded player
rounds. Raw telemetry is ignored under `tournament/results/` (runs `021922`,
`022850`, `022532` and `022702`).

### Arenas and first contact

The tournament starts a dedicated server in a throwaway minimal superflat world (one
bedrock layer under a void biome) and builds sixteen larger arenas at `0,0`,
floating at `y=30` (`canopy`, `pillars`, `pit`, `ruins`, `procedural`,
`plains`, `hills`, `maze`, duplicated with new seeds). Only the arena chunks
exist; no overworld terrain, weather or daylight cycle is simulated. Arenas
are 66×66, 50% larger per side than the first set. There is no fully flat
control map. `plains`, `ruins` and `procedural` use seed-varied one-block
relief; `hills` combines seeded value noise (multi-block hills and valleys,
+4/-2) with a randomized cliff side, position and ramp, and eases both spawns
into flat ground instead of leaving one in a pit and the other on a plateau.
`pillars` uses 2–4 block wide, 6–12 block high stone pillars with jagged,
broken tops; about half have an external staircase so they can be climbed.
Overlapping pillars merge into larger masses by design. `maze` is an irregular
grid of stone-brick walls, 7-wide walkways and door gaps, with four raised
platforms at height 2–3, stepped access on the south side and low parapets on
top; wall tops are reached by 1-block stair columns. `canopy` is a dense mixed
forest of spruce, oak and large fancy oak, 50+ trees per arena; it appears twice.
Trees are rooted on the actual slope. Spawn lanes and pockets are flat, and all
arenas have a solid foundation. The canopy, pillars, ruins, procedural and
plains layouts each contain two open ponds, at least 10×10 blocks and exactly
two water blocks deep, with sand banks and dry spawn lanes. `-Parenas=16`
controls the total and the default concurrency is the arena count.

`ruins` has a wall across the starting sightline; `ruins-2` has an open start.
In automated bouts a low-priority survey goal moves both mob types toward
waypoints around the arena center until normal perception finds an opponent.
`planner_global` first chooses an observation point with views of several
approaches. Surveying uses the shared home position and terrain, never the
other spawn or an unseen entity. The `blind_start` and `sweep` GameTests
cover first contact behind a wall and a player hidden for 18 seconds.

In the 3,584-bout global positioning comparison (`pilot-20261214-023815`),
all 224 obstructed starts reached contact and dealt damage. Against the
same four opponents on `ruins`, first contact averaged 25.7 ticks for
`planner_global` and 43.4 for `planner_tempo`. Faster contact didn't translate
to a consistent win advantage: global went 119–127–10 against tempo across
the rotation. `planner_tempo` remains the default.

Three bouts against melee `cover` had both mobs idle in view for over 150
samples. After limiting unsuccessful melee chases, a 1,024-bout rematch
(`pilot-20261214-024128`) had no such stalls. All 64 obstructed fights in
that rematch ended before the cap.

One bout runs per arena at the same time, so up to sixteen bouts are simulated in
the same server tick. Each round alternates spawn corners per arena visit, so a
side advantage cancels within the arena. Bouts are capped by `-Pticks`; a bout
ends on death, leaving the bounds, or the cap. Leaving is a loss, because
otherwise "return home" would be an exploit. The server halts itself after
`-Plinger` ticks (default 200) following the last bout.

The pit arena keeps a solid stone base and now has four long meandering
ravines: about 54 blocks long, 3–5 wide and up to 3 deep, with tapered ramp ends
and 2-wide land bridges across every 18 blocks. There is no open hole to the
terrain below. Canopy, procedural and plains use the vanilla spruce feature
rooted on the surface, with the starting lane kept clear.

The server allowlists the default dev user (`Dev`, offline UUID), disables the
empty-server pause, and waits `-Pdelay` ticks (default 100) before the first
bout. Joining puts you in Spectator above the arena grid; `/alexai watch`
returns you there. Automated bouts ignore players, so spectating cannot affect
the result. At startup the harness removes bout-tagged mobs left behind by an
interrupted run, so stale fights cannot appear alongside a new bout.

Results are written to `tournament/results/pilot-<timestamp>/` (ignored by Git):
`bouts.jsonl`, one telemetry file per round, and `summary.md` with wins,
damage, mean distance, exposure samples and **idle-while-visible** samples.
The last metric is there specifically to catch a ranger that "wins" by standing
still while the opponent can see it. Each bout also records whether it ended by
`death`, `left` or `timeout`.

While a run is active, a sidebar scoreboard shows completed/planned bouts,
active fights (arena and pairing) and the current win leaders. Every duelist has
a visible nametag (`Ranger <profile>` in aqua, `Melee <profile>` in red).

Duels use a per-entity `bout` id. A ranger only perceives opponents with the
same id, so concurrent bouts do not interact and spectators are never targets.
The baseline profile is selectable, not a separate build: the same code path is
used and the kiter checks are gated by `RangerProfile`.

Human rounds are blinded and manual. In any client:

```mcfunction
/alexai duel a
/alexai duel b       # after the first round; labels are shuffled once per launch
/alexai duel stop
```

Each session writes `tournament/results/human-<timestamp>/` with per-tick
positions, health, exposure and a summary line. The label-to-profile mapping is
written to `human-label-map.json`; do not open it until the five rounds per
label are done. Five rounds is anecdotal, not a ranking.

Caveats: the automated bout RNG is not fully deterministic, procedural arenas
are seeded but Minecraft's own random ticks and pathfinding remain stochastic,
and concurrent bouts share one server thread. Sixteen bouts at once finish 20 rounds
in about two minutes on this machine; use `-Prounds` and `-Pticks` for smoke
tests before a long run. For many more rounds, sharding across server processes
would be the next step; the in-server runner is the simpler default.

## Try the Woodland Worker

Launch **Client**, create a Creative world, and use the Woodland Worker Spawn Egg
or `/summon alexai:worker ~ ~ ~`. There is no natural spawning yet.

* **Inspect:** right-click with an empty hand to see inventory and home coordinates
  and toggle the live action bar. Sneak-right-click empty-handed to collect supplies.
* **Mining:** place two oak logs, a crafting table and an exposed stone block within
  a few blocks of the worker. Use a flat dirt yard; the stone should sit **on** the
  ground, with air above. Watch it collect logs, craft planks and sticks, visit the
  table to make a wooden pickaxe, and mine cobblestone.
* **Food:** provide irrigated, mature wheat and a crafting table. It harvests,
  replants if it has seeds, bakes bread and eats when hungry or hurt. Drop spare
  seeds, wheat, bread, oak logs, oak planks, sticks or wooden pickaxes to supply it.
* **Survival:** let it see a Survival player or hostile mob. It interrupts work,
  tries to get out of sight and replans from its actual supplies when danger fades.
  Creative and Spectator players do not count as threats.

The worker's first AI tick establishes a 16-block home radius. It can remove **player-placed**
oak logs and exposed stone as well as natural ones. Gathering requires mob griefing and
block drops. Work is bounded by inventory targets (e.g. eight cobblestone); it does
not excavate tunnels, create farmland or place its own workstation.

## Development

```sh
./gradlew build                    # build/libs/alexai-0.1.0.jar
./gradlew runGameTestServer         # automated integration tests
./gradlew runClient
```

Use the Gradle wrapper. The Java toolchain resolver can provision a JDK 25.
For Eclipse, use JavaSE-25 and **File → Import → Gradle → Existing Gradle Project**.
Alternatively, to generate a standalone Eclipse project, mapped source attachments,
launch files and run arguments from the command line:

```sh
./gradlew -Declipse.application=org.eclipse.ui.ide.workbench eclipse --no-configuration-cache
```

Import that project with **Existing Projects into Workspace** without copying it.
The launch configurations under `.eclipse/configurations/` use Eclipse's `bin/main`
output. After a Gradle clean or version change, regenerate, refresh and rebuild the
project before launching. The client, server, data and GameTestServer runs share `run/`.

## How the worker AI works

Source root: `src/main/java/dev/alex/mobai/`.

* `worker/Worker` extends `PathfinderMob` and ticks a vanilla `Brain`. The 26.4
  `Brain.provider` registers memory requirements from sensors and behaviors. Core
  activities use `Swim`, `LookAtTargetSink`, `MoveToTargetSink` and `InteractWithDoor`.
  No competing goal selector writes to navigation.
* `worker/SurveySensor` filters vanilla proximity results by visibility, attention
  and range. It snapshots observed threats and writes an expiring danger memory.
  A `DynamicGameEventListener` stores imprecise, short-lived sound locations.
* `ai/SpatialIndex` caches resource candidates in 4×4×4 cells per level. Cached
  candidates still need a sight check before entering personal `ai/FieldNotes`.
  Notes, encounter counts, failed-trip cooldowns, home, hunger and inventory persist.
  Raw entity references, reservations and paths are transient.
* `ai/PositionQuery` scores standable interaction positions independently of the
  resource. Vanilla navigation tries the selected position; failures trigger
  alternative positions and eventually a cooldown. Resource and position leases
  prevent workers claiming the same spot indefinitely.
* `worker/WorkPlan` compares the utility of short, hand-authored task chains.
  `worker/WorkBehavior` commits to one step, interrupts for danger, and chooses
  again after completion. `worker/WorkActions` rechecks available ingredients
  against the server recipe manager and collects actual block loot. Vanilla
  `HarvestFarmland` requires a farmer villager, hence the custom wheat task.

The shared index limits cell rebuilds and new walk requests per level per tick.
Those are operation limits, not a measured tick-time guarantee. This prototype
has not been profiled at hundreds of agents.

`worker/WorkerTests` covers gathering through mining, harvest through eating,
save/load, interrupted work, occlusion with multiple threats and competing claims.
