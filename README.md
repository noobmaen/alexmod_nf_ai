# Alex's Mob AI

Minecraft Java 26.4 · NeoForge 26.4.0.31-beta · Java 25 · ModDevGradle

## Try the Woodland Ranger

On Easy, Normal or Hard, use a Woodland Ranger Spawn Egg or summon one on an
open field with `/summon alexai:ranger ~ ~ ~`. Start in Creative, move 60–100
blocks away, then switch to Survival. Keep the ranger inside simulation distance.
There is no natural spawning. Creative and Spectator players are ignored.

* **Sight:** a fully visible player can be spotted up to 112 blocks away. Vanilla
  visibility modifiers apply. A lost target is hunted around its last known
  position; outside duels the search gives up and returns home after 15 seconds.
* **Choosing fights:** the ranger treats its initial position as home. It limits
  local destinations to a 48-block radius and can abandon an outward chase
  earlier. After breaking off it remembers the area or direction for 20 seconds.
  A visible player who closes to within 10 blocks can still draw its attention.
* **Movement:** in the open it circles at roughly 26 blocks. When rushed, it
  can turn and sprint away for 15 ticks, at most once per 55 ticks. It uses
  player walking speed, sprint acceleration and bow slowdown. It must stop
  sprinting to draw, so a player can close the gap during a sustained chase.
* **Cover:** the ranger prefers a position where it can see over nearby blocks
  and hold its ground. `SightHistory` remembers the last visible position and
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
short local paths even at long sight distances, so large mazes and complex
vertical terrain can still defeat it. Baritone isn't required: its published
26.3 build uses a client player context, while this mob runs on a 26.4 server.

The `alexai:ranger` GameTest checks an older save's movement speed, detection
at 96 blocks, a moving target, draw slowdown, sprint-jump retreat, a successful
melee rush and disengagement in Creative. Other scenarios check a pillar, a
pit, taking and holding low cover, leaving an exposed opening for shelter,
reacting to an unseen hit and breaking off a lure. They run in separate
batches so each ranger can only see its own test player.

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
`kiter_jink`, `kiter_weave`, `kiter_duel`, `kiter_finish`). The promoted default is
`kiter_finish`; `/summon alexai:ranger ~ ~ ~` uses it.

For the blinded live series against every variant:

```mcfunction
/alexai series start
/alexai series next
/alexai series stop
```

The series gives every non-cheat variant two matches and the strong variants
(`kiter_finish`, `kiter_duel`, `kiter_jink`) two extra. Labels are shuffled; the mapping is written under
`tournament/results/live-<timestamp>/mapping.json` and not shown until the end.
The sidebar tracks the current label, match number, player/ranger wins and
remaining matches; each ranger has an aqua `Ranger <label>` nametag.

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
* `kiter_finish` adds a low-health close-out that cuts the range to 13 blocks. **Default.**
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

`-Prounds` is the number of rematches per pairing. Override `-Pprofiles=...`
and `-Pmelee=...` as needed. The summary reports wins, games and win percentage
per profile plus a head-to-head table, so ranger-vs-ranger and ranger-vs-melee
results stay separable. The ranger pairings use distinct variants (`i < j`),
so a profile is never paired against itself.

Promotion log (2026-12-14): a 480-bout both-mode run on the superflat, pond
arenas produced `kiter_finish` 69 wins/144 (48%), `kiter_duel` 65 (45%),
`kiter_shelter` 65 (45%), `kiter_press` 59 (41%) and `kiter_jink` 58 (40%).
`kiter_finish` went 15–2 against the previous default `kiter_shelter`, 24–0
against melee `rush` and 22–2 against melee `cover`, so it was promoted.
The raw bout telemetry stays under `tournament/results/` and is not committed.

This starts a dedicated server in a throwaway minimal superflat world (one
bedrock layer under a void biome) and builds sixteen larger arenas at `0,0`,
floating at `y=200` (`field`, `canopy`, `pillars`, `pit`, `ruins`,
`procedural`, `plains`, `hills`, `maze`, duplicated with new seeds). Only the
arena chunks exist; no overworld terrain, weather or daylight cycle is
simulated. Arenas are 66×66, 50% larger per side than the first set. Flat/open layouts are deliberately rare (4 of 16):
`field` is the flat grass control; `plains`, `ruins` and `procedural` use
one-block relief; `hills` has multi-block hills/valleys (+4/-2), a sharp north
shelf with a cliff face and a west ramp, plus sparse rocks. `maze` is an
irregular grid of stone-brick walls, 7-wide walkways and door gaps, with four
raised platforms at height 2–3, stepped access on the south side and low parapets
on top; wall tops are reached by 1-block stair columns. Trees are rooted on the
actual slope. Spawn lanes and pockets are flat, and all arenas have a solid
foundation. The field, canopy, pillars, ruins, procedural and plains layouts
each contain two open ponds, at least 10×10 blocks and exactly two water blocks
deep, with sand banks and dry spawn lanes. `-Parenas=16` controls the total and
the default concurrency is the arena count.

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
