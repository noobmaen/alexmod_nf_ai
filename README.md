# Alex's Mob AI

Minecraft Java 26.4 · NeoForge 26.4.0.31-beta · Java 25 · ModDevGradle

## Try the Woodland Ranger

On Easy, Normal or Hard, use a Woodland Ranger Spawn Egg or summon one on an
open field with `/summon alexai:ranger ~ ~ ~`. Start in Creative, move 60–100
blocks away, then switch to Survival. Keep the ranger inside simulation distance.
There is no natural spawning. Creative and Spectator players are ignored.

* **Sight:** a fully visible player can be spotted up to 112 blocks away. Vanilla
  visibility modifiers apply. A lost target is hunted around its last known
  position. The default `edge_rotate_tenacious` tries a new region after three
  seconds out of sight and remembers its opponent for up to two minutes.
  Outside duels `planner_global` allows 45 seconds and `planner_tempo` allows 15.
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
  reappear. The [edge profiles](#cover-geometry-and-memory) specialize in
  short peeks around trees. `SightHistory` remembers the last visible position and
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
short local paths even at long sight distances. `planner_global` and
the sweep family (including `edge_rotate_bound`) can request a longer route to a selected region. Large mazes and complex
vertical terrain can still defeat it. Baritone isn't required: its published
26.3 build uses a client player context, while this mob runs on a 26.4 server.

The `alexai:ranger` GameTest checks an older save's movement speed, detection
at 96 blocks, a moving target, draw slowdown, sprint-jump retreat, a successful
melee rush and disengagement in Creative. Other scenarios check a pillar, a
pit, taking and holding low cover, leaving an exposed opening for shelter,
reacting to an unseen hit and breaking off a lure. `canopy_steps` and
`blind_steps` use the tournament spawn platform and a low leaf ceiling.
They check that the ranger uses the interior stairs and finds the player,
both after losing sight and from a blind opening on the opposite side.
`forced_steps` seals the interior exit and checks that the ranger still
gets through. `break_contact`, `rush_switch`, `rush_fire` and `deck_exit`
check escape movement, equipment changes, shooting a visible sword rusher
and keeping a viable draw. `lane_change` and `lead_window` require follow-up
shots after moving. `low_feet` checks acquiring and shooting a target whose
feet are visible under a low canopy, and `aperture` and `layered_view` check a
closing opening and a narrow one formed by two walls. The tests run in separate batches
so each ranger can only see its own test player. There are 41 required
GameTests in total.

Try the wider positioning experiment with
`/summon alexai:ranger ~ ~ ~ {RangerProfile:"planner_global"}`.

## Try the Woodland Duelist

The melee opponent exists to pressure the ranger, not as a balanced player mob.
Summon one with `/summon alexai:melee ~ ~ ~` or the Woodland Duelist Spawn Egg.
It carries an iron sword, sprints, and sprint-jumps on clear level stretches.
It uses the same bout-aware targeting as the ranger, so it fights players in
normal play and same-bout opponents during tournament bouts.

Three profiles are available through NBT:

```mcfunction
/summon alexai:melee ~ ~ ~ {MeleeProfile:"rush"}
/summon alexai:melee ~ ~ ~ {MeleeProfile:"cover"}
/summon alexai:melee ~ ~ ~ {MeleeProfile:"edge"}
```

`rush` runs straight in. `cover` first seeks a nearby spot the opponent cannot
see, then closes. `edge` advances via successive trunks and wall ends, using
the same whole-body cover checks and strafe controls as `edge_rotate`. If it
sees you drawing, it can show one side of the tree, tuck back in and leave
on the other side. Trees only buy time against projectiles, so a sword
opponent gets a direct approach instead. It remembers your last sighting
for up to two minutes and switches to a direct approach at close range.

The ranger's profiles are selectable the same way with
`RangerProfile` (`legacy`, `legacy_aim`, `guard`, `guard_mutual`, `guard_shelter`,
`kiter`, `kiter_search`, `kiter_shelter`, `evasive`, `kiter_evade`, `kiter_press`,
`kiter_jink`, `kiter_weave`, `kiter_duel`, `kiter_finish`, `orbit`, `utility`,
`planner`, `planner_tempo`, `planner_global`, `hybrid`, `edge_peek`, `edge_rotate`,
`edge_rotate_quick`, `edge_rotate_patient`, `edge_rotate_bold`,
`edge_rotate_careful`, `edge_rotate_deep`, `edge_rotate_shallow`,
`edge_rotate_steady`, `edge_rotate_sweep`, `edge_rotate_bound`,
`edge_rotate_spot`, `edge_rotate_pressure`, `edge_rotate_veteran`,
`edge_rotate_guarded`, `edge_rotate_escape`, `edge_rotate_lane`,
`edge_rotate_initiative`, `edge_rotate_aperture`, `edge_rotate_lookahead`,
`edge_rotate_master`, `edge_rotate_selective`, `edge_rotate_breakout`,
`edge_rotate_strike`, `edge_rotate_volley`, `edge_rotate_breakaway`,
`edge_rotate_warden`, `edge_rotate_watch`, `edge_rotate_precise`,
`edge_rotate_predator`, `edge_rotate_tenacious`, `edge_rotate_anchor`,
`edge_rotate_swerve`, `edge_rotate_sentinel`, `edge_rotate_provisioner`,
`edge_rotate_whisper`, `edge_rotate_shallow_strike`, `edge_rotate_steadfast`,
`edge_rotate_vigil`). The promoted default is
`edge_rotate_tenacious`; `/summon alexai:ranger ~ ~ ~` uses it.
`edge_rotate_strike` and the earlier `edge_rotate_bound` remain selectable.

### Combat inventory

Both combat mobs have nine hotbar slots (0–8) and 27 reserve slots (9–35).
Rangers start with a bow, iron sword and 32 bread. Every profile can switch to melee
at close range, interrupting a draw, and switch back when the opponent moves
away. Duelists start with their sword. `CombatInventory` selects items by
slot, can swap a reserve stack into the hotbar and keeps the selected stack
in vanilla main-hand equipment. Other items and the selection persist under
`CombatInventory`. The slots accept ordinary item stacks, including supplies
for future potion and building actions.

### Ranger health and hunger

Rangers have 28 HP and start with 20 food and 5 saturation. Like players,
they spend exhaustion on sprinting, swimming, jumps, successful melee attacks,
damage taken and natural healing. At 6 food or less they cannot sprint.
Regeneration follows the server's natural regeneration rule: fast at full
food with saturation, slow at 18+ otherwise. Empty food causes starvation
according to difficulty. The four vanilla food fields persist alongside health
and inventory. Use `/data get entity @e[type=alexai:ranger,limit=1,sort=nearest] foodLevel`
to inspect one. The play-series sidebar shows ranger health and food.

An injured ranger can eat whenever hungry; a healthy one waits until it can
use a whole loaf. It prefers a break in sight or a gap of at least 32 blocks,
and interrupts eating if a visible opponent closes inside 8 blocks.
Bread takes the normal 32 ticks to consume and restores food and saturation,
not HP directly. Empty stacks stay empty across saves.

The `alexai:ranger_food` GameTest compares health, food and saturation against
a vanilla fake player's `FoodData` on every tick of a 320-tick sequence. It
also checks interrupted meals, old inventories, depletion and save/reload.

### Blinded series

For the blinded live series against the standard profile pool:

```mcfunction
/alexai series start
/alexai series next
/alexai series stop
```

The series gives each included variant two matches and the strong variants
(`edge_rotate_tenacious`, `planner_tempo`, `planner`, `utility`) two extra. Labels are shuffled; the mapping is written under
`tournament/results/live-<timestamp>/mapping.json` and not shown until the end.
The sidebar tracks the current label, match number, player/ranger wins and
remaining matches; each ranger has an aqua `Ranger <label>` nametag.

## Play server

A dedicated server for fighting the AI yourself:

```sh
./gradlew runPlay
```

For a blinded 24-round test of the default and three experiments, use:

```sh
./gradlew runPlay -Pblind=true \
  -Pprofiles=edge_rotate_bound,edge_rotate_selective,edge_rotate_strike,edge_rotate_master \
  -Prounds=6 -PotherRounds=6
```

`-Pblind=true` hides the profile on the nametag, sidebar and round messages.
The results still include the profile for each round. To try the combined
profile directly, use `/alexai fight edge_rotate_master`.

For a focused tree-cover comparison, start the play server with:

```sh
./gradlew runPlay -Pprofiles=edge_peek,edge_rotate -PplayMap=canopy -PotherRounds=5
```

`-PplayMap` matches an exact arena name or a prefix, such as `canopy`,
`canopy-2` or `ruins` (arena names include the platform variant, listed in
the sidebar and below). Omit it for the full rotation. For individual fights use
`/alexai fight edge_peek`, `/alexai fight edge_rotate` or `/alexai fight melee:edge`.
For five rounds against the sliding duelist on a wooded map:

```sh
./gradlew runPlay -Pprofiles=melee:edge -PplayMap=canopy -PotherRounds=5
```

In `play-20261214-200136` the test player won 5 of 8 rounds against
`bound`, `strike`, `master` and `precise` (two rounds each): `strike` went
0–2, while the other three each went 1–1. The traces showed frequent
close-range sword pressure and healing during long fights; the `player_proxy`
scenario and the tenacious-escape experiment were added from those traces.

The joiner is opped, is not made a spectator, and is automatically placed in
the arena tournament: it builds the same 16-arena map as the headless harness
(now floating at `y=30`), teleports the player into a random arena for each
round, alternates which corner the player starts from, and pits them against
the selected bots in shuffled order. Four benchmark
variants (`edge_rotate_tenacious`, `planner_tempo`, `planner`, `utility`) get 5 rounds each; all other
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
  opponent's visible actions and moves during its own cooldown.
* `planner_global` adds a 7×7 map of candidate regions around home. It looks for
  an overlook, room to move back toward the interior, or a new view of the
  opponent's last known neighborhood. It remembers recently visited and failed
  regions, revisits its choice after 48 ticks or a change of situation, and
  leaves short-range decisions to the tempo planner.
* `edge_peek` uses the tempo planner between cover opportunities. It draws
  behind a trunk or wall, strafes out at vanilla item-use speed, and reverses
  on the tick a fully charged shot clears the edge. It can reuse a good position.
* `edge_rotate` also looks for a new position after two peeks. It can move
  behind a continuous wall or sprint across a short, clear gap when it sees
  an undrawn opponent and estimates enough time before the next full shot.
  If neither works, it tries the other side of the same cover.
* `edge_rotate_quick`, `_patient`, `_bold`, `_careful`, `_deep`, `_shallow`
  and `_steady` are single-setting experiments around `edge_rotate`.
  * `quick` turns after one shot; `patient` after three.
  * `bold` allows a longer open crossing (+10 ticks of estimated window);
    `careful` requires a shorter one (-8).
  * `deep` steps 0.24 blocks past the sight line instead of 0.08;
    `shallow` steps only until the eye clears.
  * `steady` moves to a new post but never switches sides at the same one.
  These are tournament variants, not additional defaults.
* `edge_rotate_deep_light`/`_deep_heavy`/`_deep_max`/`_deep_48`/`_deep_56`
  sweep the peek clearance from 0.16 to 0.56 blocks, and
  `edge_rotate_wall_light`/`_wall_heavy` split trunk and wall clearance.
  `edge_rotate_deep_hold` keeps the deep peek but never rotates.
* Three variants share `edge_rotate_deep_max`'s 0.40 clearance.
  `edge_rotate_sheltered` waits for five consecutive ticks out of sight before
  eating in a fight, unless hunger prevents sprinting. `edge_rotate_sweep`
  tries a new region after 60 ticks without sight. `edge_rotate_survival`
  combines both changes.
* Three recovery experiments start from `edge_rotate_sweep`.
  `edge_rotate_tuck` keeps steering to a nearby hiding point while eating
  and checks that the post is still usable each tick. `edge_rotate_rest` can
  pause out of sight at 65% HP or less while saturated. It aims to recover
  6 HP, with a 120-tick window and a 160-tick cooldown. Sight returning
  or a new hit ends the pause. `edge_rotate_refuge` combines both behaviors.
* `edge_rotate_glide`, `edge_rotate_bound` and `edge_rotate_skip` use the
  sweep profile's choices but steer short sidesteps directly on clear ground.
  `glide` blends the intended step with current momentum. **`bound`** (the
  previous default) can also jump if the longer landing lane is level and has
  headroom. `skip` shortens the sprint commitment from five ticks to two on
  jumps. Blocked lanes fall back to ordinary navigation.
* `edge_rotate_counter` waits a few ticks inside cover while the opponent
  holds a fully drawn bow, then peeks. `edge_rotate_counter_light` repeats
  that at the 0.24 clearance. `edge_rotate_hunter` also leaves cover for a
  bounded 13-block press after 110 ticks without a landed arrow. Both were
  tested and lost (see the tuning sweep below); they remain as controls.
* `edge_rotate_spot` remembers the exposure spots that already cost it health.
  If the opponent answers the same opening repeatedly, it tries another post,
  then the other side, then hands the fight to mobile movement for a bounded
  window instead of feeding the same shot. Unpunished repetition is not
  penalised: a working post is still worth keeping.
* `edge_rotate_pressure` adds a health-aware stance above the existing plans.
  A normalised lead prefers pressing and shortens the fight; a wounded
  opponent triggers a close-out; a wounded ranger prefers recovery. The ranger
  reads the opponent's health at all times, but geometry still requires sight.
* `edge_rotate_veteran` combines both and keeps an opponent model across plan
  resets: draw cadence, evasions, mobility, retreats and habitual eye positions.
* `edge_rotate_guarded` is the same as veteran, except pressure is withheld for
  100 ticks whenever the opponent looks stationary or keeps opening the
  distance. That is the camper/bait pattern the AI benchmarks punish; a mobile
  bow opponent still gets the close-out.
* The [player-style experiments](#player-style-positioning-experiments)
  test escape routes, changes of angle, pressure and narrow openings.
* `bench_camper`, `bench_locked`, `bench_erratic`, `bench_bait`, `bench_sustain` and
  `bench_feign` are benchmark opponents, not candidates. They reproduce the
  habits that exploit a static AI and are excluded from the default lists.
* `hybrid` switches from utility to lookahead after interruptions, repeated
  unsuccessful attempts or a conflict near the end of a draw.
* melee `rush` sprint-jumps straight in; melee `cover` approaches via unseen spots;
  melee `edge` chains covered approaches and slides past corners.
* `legacy_punch` and `legacy_aim_punch` are **reference-only** Punch II builds and
  are never promoted; Punch is treated as cheating for the real AI.

### Cover geometry and memory

The edge profiles remember up to 64 observed solid columns in `CoverPosts`
on the entity. They recheck the blocks before use and compute the hiding
and firing positions from the last observed eye position. Only the approach
uses ordinary pathfinding; the final steps use continuous steering and braking.

A hiding position must put the ranger's entire padded collision box in the
shadow of **one solid column**. Its shadow is convex, so checking that it
contains all eight corners also covers the edges, legs and interior. Eight
independent rays hitting unrelated blocks would not establish that. The
profiles prefer extra horizontal clearance for Minecraft's projectile hit
margin. This tests direct visibility from the last sighting, not immunity
to arcing shots or an opponent moving while unseen. A release still needs
current sight and a clear simulated arrow path.

The `edge_peek` and `edge_rotate` GameTests use a survival fake player
and oak and birch trunks. They check a thin exposed strip, hidden draws,
sub-block peeks, hits, returns, changing sides, crossing and terrain changes.

### Running comparisons

The headless server uses port 25566 so it can start while `runPlay` uses 25565.
Run a ranger-vs-ranger round-robin (different variants, never self-play):

```sh
./gradlew runTournament -Pmode=ranger -Prounds=32 -Pticks=1600 -Pconcurrent=16 -Psprint=true
```

Run ranger-vs-melee:

```sh
./gradlew runTournament -Pmode=melee -Prounds=20 -Pconcurrent=16 -Psprint=true
```

Run both in one session:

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
results stay separable. Melee mode also pairs the melee profiles against each
other, so `rush`, `cover` and `edge` can be compared directly. The ranger
pairings use distinct variants (`i < j`), so a profile is never paired against
itself.

### Parallel servers

A run can be split across independent server processes. Each shard has its own
world directory, port (`25566 + shard`), result folder and Gradle run
configuration, so prepared argument files never collide. Rematch blocks are
sharded contiguously: each server sees both spawn sides, and with at least
`32 × shards` rounds each shard also visits all 16 arenas per pairing.

```sh
ROUNDS=1024 MODE=ranger \
PROFILES=edge_peek,edge_rotate,edge_rotate_steady,edge_rotate_flip \
./tournament/parallel.sh

python3 tournament/compare.py \
  tournament/results/pilot-YYYYMMDD-HHMMSS-shards8/aggregated --by opponent
```

The script builds once, launches `runTournamentShard0` … `runTournamentShard7`,
waits for all of them and merges the shards into
`tournament/results/pilot-<stamp>-shards8/aggregated`. The merger writes a
sorted `bouts.jsonl`, links every trace file, and checks for duplicate or
missing rounds and unequal pair counts. It writes `summary.md` plus
`shards.json`; `compare.py` and the analysis scripts accept the aggregated
directory. Per-shard logs and results remain in `shard-N/`. The server heap
defaults to 2 GB per shard; override with `-Pheap=3G`.

The launcher always uses eight shards; `ROUNDS` should be divisible by 16.
Single-server `runTournament` still works, and its manual
`-Pshard`/`-Pshards` split remains available.

For richer statistics than `compare.py`, the repository includes a persistent
analysis environment at `tournament/.venv` (ignored by Git, recreated by the
script):

```sh
tournament/analysis-env.sh          # once per checkout; idempotent

# Any round-robin or echo of several variants:
tournament/.venv/bin/python tournament/analyze_roundrobin.py \
  tournament/results/pilot-.../aggregated --reference edge_rotate

# The 2x2x2 edge tuning cells (movePost, swapSide, deepPeek):
tournament/.venv/bin/python tournament/analyze_factorial.py \
  tournament/results/pilot-.../aggregated --write
```

`analyze_roundrobin.py` fits Bradley-Terry strengths (cluster-robust by
pairing), decisive win rates, paired score effects, per-arena-group effects,
peek rates and timeout rates. `analyze_factorial.py` reports the factorial
main effects and interactions, Elo, paired effects and the same mechanism
checks, and can write `analysis-factorial.md` beside the run.

For a tactical A/B run with matched opponents:

```sh
./gradlew runTournament -Pmode=ranger -Prounds=64 \
  -Pprofiles=kiter_finish,kiter_jink,kiter_press,utility,planner,planner_tempo,planner_global,hybrid
python3 tournament/compare.py tournament/results/pilot-YYYYMMDD-HHMMSS --against kiter_jink,kiter_press
```

Repeat with `-PrangerBread=false` (`RANGER_BREAD=false` for `parallel.sh`)
for a no-bread control. Rangers still start with full food and 5 saturation.
Repeat with `-PrangerMelee=false` for a bow-only control, or use
`-Pprofiles=planner_tempo,planner_tempo:bow` to vary only the loadout within
one pairing. Replace the example directory with the actual run directory.
`--by opponent`, `--by arena`, `--by terrain` and `--by opening` split the results.
The open terrain group is plains and hills. The opening split uses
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

`peeks` counts shots released during a peek. `changes` counts completed
rotations to another position, excluding side switches at the same post.
These counters also appear in the play server's `rounds.jsonl`. For a melee
duelist, `edges` counts completed slides out of cover (`edgesLeft` and
`edgesRight` in the headless `bouts.jsonl`).
`bread`, `healed` and `finalFood` are per-bout averages for rangers. `tucks`
counts meals started with a valid hiding point, and `restTicks` measures
recovery pauses excluding time spent eating. `steps` counts direct sidesteps
and `jumpSteps` counts the subset requesting a jump. `bypasses` counts
alternate routes found for blind descents. Damage
includes HP lost and then regenerated. The trace's use flag tracks bow draws,
so finishing a meal doesn't count as cancelling a draw.
Score gives a draw half a point. `meleeHits` is the total number of successful
ranger melee hits. `stalled%` counts fights with four consecutive
unanswered shots; `recovered%` and `replyTicks` measure whether and how soon
the ranger replied with a shot after the fourth, irrespective of melee actions.
Cancellations and streaks are estimates
from two-tick samples. `planUs/tick` is wall time in the movement/decision
step divided by bout ticks, including local path requests and excluding the
rest of the server tick.

### Food and search comparison (2026-12-14)

The headless cap is now 1,600 ticks (80 seconds). Each row compares two
runs with identical pairings, maps and sides, with natural regeneration
enabled in both. The 800-tick test used four profiles and the 1,600-tick test
used six. Duration includes timeouts. Bread increased average duration on all
16 maps in both comparisons.

| Tick limit | Bouts per arm | Seconds without → with bread | HP regenerated per ranger | Timeout rate |
|---|---:|---:|---:|---:|
| 800 | 768 | 29.12 → 32.39 | 4.03 → 8.04 | 34.2% → 49.1% |
| 1,600 | 960 | 34.18 → 43.59 | 3.93 → 11.58 | 8.4% → 18.0% |

```sh
profiles=edge_rotate_deep_max,edge_rotate_sheltered,edge_rotate_sweep,edge_rotate_survival,kiter_finish,planner_tempo
./gradlew runTournament -Pprofiles="$profiles" -Prounds=64 -Pticks=1600 -PrangerBread=false
./gradlew runTournament -Pprofiles="$profiles" -Prounds=64 -Pticks=1600
tournament/.venv/bin/python tournament/analyze_food.py \
  tournament/results/pilot-20261214-food-long-control tournament/results/pilot-20261214-food-long
```

In the 1,920-bout `food-factor` and 960-bout `food-long` runs, against
`kiter_finish` and `planner_tempo`, enabling the sweep reduced timeouts from
274/768 to 222/768. Score was similar (63.2% → 64.3%). Delaying meals
until five ticks out of sight scored 62.0% vs 65.6% without the delay.
The 3,584-bout `food-confirm` run included all three melee controls.
`edge_rotate_sweep` scored 68.6% overall, close to `edge_rotate_deep_max`
at 68.8%. It went 92–25–11 against `planner_tempo` and 303–81–0
against the three melee profiles combined.

The final `food-rematch` ran 3,072 bouts (16 per side on each map per
pairing). `edge_rotate_sweep` beat the previous default `planner_tempo`
359–124–29. Against `kiter_finish` the sweep reduced timeouts from 278/512
to 199/512, turning draws into both wins and losses. Its score advantage
over `edge_rotate_deep_max` against common opponents was inconclusive
(+1.2 percentage points, 95% interval −2.2 to +4.5). The reason to prefer
the sweep over that control is fewer stalls.

```sh
ROUNDS=512 TICKS=1600 MODE=ranger \
PROFILES=kiter_finish,edge_rotate_sweep,planner_tempo,edge_rotate_deep_max \
./tournament/parallel.sh
```

### Recovery and movement experiments (2026-12-14)

`refuge-screen` tested the four recovery combinations against each other,
`planner` and `kiter_finish` (1,920 bouts). `refuge-direct` repeated just
the four-way round robin with the profile order reversed (1,536 bouts).
The combined profile healed 13.05 HP per bout vs 12.00 for sweep in the
first run, but scored 51.7% vs 55.2%. In the second run it went 101–127–28
against sweep. Neither recovery change was promoted. The `alexai:refuge`
GameTest verifies an interrupted recovery when a tree disappears.

`edge_rotate_bound` led all four movement runs. The `alexai:footwork`
GameTest checks a blocked lane, a low ceiling and an actual jump. Each
run used all 16 maps from both sides with an 80-second limit. Scores count
draws as half a win; compare within rows because the opponents vary.

| Tournament | Bouts | Bound | Sweep |
|---|---:|---:|---:|
| `step-screen` | 1,920 | 58.4% | 50.9% |
| `step-confirm` | 3,840 | 59.9% | 56.4% |
| `step-holdout` | 4,608 | 57.7% | 55.3% |
| `step-mixed` | 3,456 | 69.7% | 66.0% |

Excluding the screen, against the same other ranger profiles (3,072 games
each), bound gained 3.6 percentage points, with about 13% timeouts for
both. Head-to-head was close: bound scored 50.8% in 1,248 games. The
advantage against varied opponents motivated the promotion.

```sh
ROUNDS=768 MODE=ranger \
PROFILES=edge_rotate_sweep,edge_rotate_bound,planner,edge_rotate_deep_max \
./tournament/parallel.sh
```

### Edge comparison (2026-12-14, before food)

`pilot-20261214-040212` ran 2,560 bouts, 256 per pairing across 16 arenas.
Each pairing played eight times from each side of each map. Results are W–L–D.

| Profile | vs `planner_tempo` | vs `planner_global` | vs `kiter_finish` |
|---|---:|---:|---:|
| `edge_peek` | 178–73–5 | 186–66–4 | 132–15–109 |
| `edge_rotate` | 178–72–6 | 190–60–6 | 139–18–99 |

Both edge profiles fired from cover in all 96 of their respective canopy
bouts against those three controls. Against each other, `edge_rotate` went
123–119–14. It completed just eight post changes in 1,024 appearances.
The positions were effective against both planners, but the high draw count
against `kiter_finish` and rare crossings make player testing important.

```sh
./gradlew runTournament -Pmode=ranger -Prounds=256 \
  -Pprofiles=edge_peek,edge_rotate,planner_tempo,planner_global,kiter_finish
python3 tournament/compare.py tournament/results/pilot-YYYYMMDD-HHMMSS --by opponent
```

### Edge tuning sweep (2026-12-14)

After the spawn platforms were lowered to five blocks, four sharded ranger
runs measured the edge cycle:

| Run | Bouts | Result |
|---|---:|---|
| `pilot-20261214-0648` | 39,936 | 2x2x2 factorial: deep peek +2.6 to +4.0pp; `movePost` and `swapSide` neutral (z=0.2 and -1.5) |
| `pilot-20261214-0705` | 23,040 | clearance sweep: 0.40-0.56 best at +3.1 to +4.0pp over 0.08; peeks 2.4-2.6/bout vs 1.6 |
| `pilot-20261214-0745` | 36,864 | counter-fire -3.8pp and hunter -12.1pp against the 0.40 cell; both rejected |
| `pilot-20261214-0815` | 33,792 | 30-profile round robin: edge family takes the top nine places |

The factorial also confirmed that `edge_peek` (no rotation) and `edge_rotate`
score the same; rotation is kept for player variety, not for win rate. Deeper
peeks pay most on forest, maze and ruin maps (+10 to +20pp in those groups)
and are neutral on open ground. `deep_hold`, `deep_48` and `deep_56` are
within noise of `deep_max`, so 0.40 is a safe middle.

In the 30-profile run the best cell, `edge_rotate_deep`, scored 67.8% over
1,856 games (Elo +156 over `planner_tempo`). For comparison: `planner` 62.0%,
`utility` 57.0%, `kiter_finish` 55.3%, `planner_tempo` 54.7%, `legacy` 34.9%.
Every edge variant placed above every legacy profile, so the edge advantage
is not an artifact of edge-vs-edge pairings. `kiter_finish` remains the
toughest opponent (about 53% score with many draws) and is the target for
the next change.

```sh
ROUNDS=64 MODE=both \
PROFILES=legacy,legacy_aim,guard,guard_mutual,guard_shelter,kiter,kiter_search,\
kiter_shelter,evasive,orbit,utility,planner,planner_tempo,planner_global,hybrid,\
kiter_evade,kiter_press,kiter_jink,kiter_weave,kiter_duel,kiter_finish,edge_peek,\
edge_rotate,edge_rotate_deep_hold,edge_rotate_deep,edge_rotate_deep_max,\
edge_rotate_deep_48,edge_rotate_deep_56,edge_rotate_counter,edge_rotate_hunter \
./tournament/parallel.sh
```

### Adaptive cover, health pressure and benchmarks (2026-12-14)

Four candidate profiles build on `edge_rotate_bound`:

| Profile | Added behaviour |
|---|---|
| `edge_rotate_spot` | Compromised-post memory and a mobile fallback |
| `edge_rotate_pressure` | HP-aware pressure, finish and recovery |
| `edge_rotate_veteran` | Both, plus a persistent opponent model |
| `edge_rotate_guarded` | Veteran, but pressure is withheld against camper/bait habits |

`PositionMemory` records each exposure, whether or not an arrow followed, then
attributes incoming damage in the following 40 ticks to that spot. A spot
becomes compromised after two punished visits, or a punished visit followed by
repeated returns. The edge cycle first tries another post, then the other side
of the current post, and finally switches to ordinary mobile movement for 50
ticks. This is deliberately conditional. An unpunished series keeps the same
post.

`CombatStance` uses the fraction of each side's own maximum health, so the
ranger's 28 HP and a player's 20 HP start level. Entering `PRESSURE` needs a
0.22 lead; leaving it needs the lead to fall below 0.14. `FINISH` starts at 0.32
opponent health with a 0.10 lead, or at 0.55 with a 0.35 lead, and shortens the
preferred range to at most 9 blocks (11 for `PRESSURE`), retaining shorter
tactical ranges. `RECOVER` starts at 0.34 ranger health and lengthens the
range. The opponent's health is read even while it is out of sight; its
position never is.

The stance changes existing decisions instead of replacing them:

* `PRESS` is cheaper and `RESET` less attractive once ahead.
* The preferred range shortens while finishing and lengthens while recovering.
* The ranger stops taking non-urgent meals during a lead.
* A wounded ranger may use the recovery pause even without the refuge profile.

The opponent model keeps draw cadence, evasions, interruptions, mobility,
retreats and recent eye positions. For the adaptive profiles those observations
survive `RangerPlan.reset()`, so changing from cover to movement does not erase
what the ranger just learned. The control profiles keep the old reset semantics
so they remain comparable with earlier runs.

The benchmark opponents are separate profiles:

| Benchmark | Habit |
|---|---|
| `bench_camper` | Holds one post forever, never rotates, aims at your habitual opening |
| `bench_locked` | Returns to a calibrated position and limits aim changes while tracking |
| `bench_erratic` | Commits to irregular player-like action sequences |
| `bench_bait` | Breaks contact on approach, waits, then returns |
| `bench_sustain` | Hides and regenerates when wounded |
| `bench_feign` | Looks beaten, then turns when followed |

They use the ranger's bow and movement. Scenarios can override health and
armour. A benchmark only enters a run when named or supplied by a scenario.

### Scenario tournaments

Scenario runs start both sides in the situation being measured. The candidate
is always the profile from `PROFILES`; the scenario supplies the opponent,
health, food, arena filter and optional closer starting positions.

```sh
./gradlew runTournament -Pmode=ranger -Prounds=64 -Pticks=1600 \
  -Pscenarios=hp_advantage,recovering_enemy,known_peek,retreat_bait \
  -Pprofiles=edge_rotate_bound,edge_rotate_spot,edge_rotate_veteran
```

Available scenarios:

* `equal_open`, `equal_forest`, `pressure_mirror`, `erratic_mobile`
* `hp_advantage`, `hp_disadvantage`, `recovering_enemy`
* `both_critical`, `feigned_weakness`, `retreat_bait`
* `blind_corner`, `known_peek`
* `armored_rush`, `weapon_switch`, `spiral_rush`, `wounded_rusher`
* `covered_rush`, `zigzag_rush` (platform approach from the attacker's spawn)
* `locked_angle`, `layered_aperture`, `wounded_camper`, `recovering_retreat`
* `player_proxy` (mobile erratic archer with 20 HP and full iron armour, a
  higher-durability stand-in for the observed player behaviour)

All shards, both spawn sides and the arena rotation still apply. The scenario
name and candidate are written to `bouts.jsonl`, and `summary.md` gains a
per-scenario table. With `tournament/parallel.sh`, pass `SCENARIOS=...`.

### New telemetry

Ranger bouts now record position-memory and stance counters per side:
`spotRepeat*`, `spotStreak*`, `spots*`, `punished*`, `relocations*`,
`relocationFails*`, `pressureTicks*`, `finishTicks*`, `recoverTicks*` and
`recovered*`. The summary reports mean repeated peeks, mean longest streak,
mean punished repeats and how often an opponent recovered after dropping low.

The play server writes `trace.jsonl` beside `rounds.jsonl`: a two-tick sample of
both positions, the player's yaw and pitch, health, food, item use and sprint
state, and the ranger's shot count. `rounds.jsonl` also gains
`playerIdleVisible`, `playerRecovered` and the same spot/pressure counters.
This is the raw material for player-behaviour benchmarks; `known_peek` covers
the predictable-camper case first. Summarise a session with:

```sh
python3 tournament/analyze_play.py tournament/results/play-<timestamp>
```

It reports movement fraction, settled-aim fraction, direction reversals, mean
draw time, stationary spots and the ranger's repeat/relocation counters.
For new sessions it separates bow draws from other item use and prints
results and execution metrics by profile. For older traces it uses all
item-use samples. The aim rates use consecutive samples within a draw,
with yaw differences wrapped at 180°. Pass `--json` for per-round details.

The adaptive profiles are experiments, not a promoted default. A
16-bout smoke run is enough to verify the harness, not to rank them: the
predictive camper is still a hard control, and it can win the opening before
the ranger ever reaches a peek. Run the full scenario set with both spawn sides
before promoting anything:

```sh
ROUNDS=64 TICKS=1600 MODE=ranger \
PROFILES=edge_rotate_bound,edge_rotate_spot,edge_rotate_pressure,edge_rotate_veteran,edge_rotate_guarded \
SCENARIOS=equal_open,equal_forest,hp_advantage,hp_disadvantage,recovering_enemy,retreat_bait,known_peek \
./tournament/parallel.sh
```

### Player-style positioning experiments

These are separate additions to `edge_rotate_bound`. The escape, lane,
initiative and aperture behaviors together form `edge_rotate_master`.

* `edge_rotate_escape` estimates contact time from visible movement, recent
  sightings and draw progress. It compares melee exchanges using observed
  armor, health and damage. When outmatched it can prepare a walkable descent,
  sprint to an exit with room beyond it, or defend actual contact without
  chasing knockback. A bounded follow-up window prevents continuous running.
* `edge_rotate_lane` remembers recent projectile damage even outside peeks.
  It measures whether another position would require an aim change from the
  last observed opponent's perspective, credits productive exchanges, and
  penalizes dangerous angles in ordinary movement and post selection.
* `edge_rotate_initiative` measures time without a release **during a lead**.
  It can interrupt unproductive holds, use a short lateral route, then search
  farther after 100 ticks. It gives a working cover cycle time to finish.
  When a new shot opens it allows one draw, interrupted by incoming fire,
  lost sight or a close threat in the combined profile.
* `edge_rotate_aperture` samples short walkable strips on the current level.
  It refines positions to 0.05 blocks, including a fine sweep between blocked
  samples after losing sight. It checks a simulated trajectory, estimates
  reverse exposure with nine body samples, and favors openings that tolerate
  a little movement. After release it yields to mobile movement for 30 ticks.
  This is a local search, not an exhaustive map scan.
  The single-column test still certifies full concealment; a shot still needs
  current sight. `alexai:layered_view` checks a sub-block opening formed by
  two offset walls.
* `edge_rotate_lookahead` isolates three-action search versus bound's immediate
  utility scoring. It is not part of `master`.
* `edge_rotate_selective` uses the combined tactics but keeps the default
  movement during a mobile bow exchange. It can switch when the opponent
  settles, rushes in armour, puts the bow away, or the exchange stalls.
  A hit from the current lane overrides that exception so the ranger relocates
  instead of accepting a second arrow along the same sightline.
* `edge_rotate_strike` adds direct fire against a visible opponent charging
  without a bow (or sprinting in armour). It holds a draw through a short
  sight break and avoids finishing a point-blank draw against an armoured
  rusher unless the shot is lethal, escaping before contact instead.
* `edge_rotate_volley` is strike with vertical target lead for sprint-jumping
  opponents. It tied strike overall in the paired comparison.
* `edge_rotate_breakaway` adds a bonus for escape destinations that break the
  opponent's sightline. It tied strike overall (76.5% vs 77.4%, paired −0.9pp,
  interval −2.8 to +1.1) with mixed scenario effects and remains experimental.
* `edge_rotate_warden` adds bounded behind-cover recovery to strike when
  wounded. In a 5,632-bout comparison it scored 78.3% vs strike 79.4%
  (paired −1.1pp, interval −3.1 to +1.0), with no-contact eliminated after
  the town spawn fix; it remains experimental.
* `edge_rotate_watch` keeps a prepared bow draw through 24 ticks of occlusion
  instead of 12, so a target emerging from cover or stairs can be met
  immediately. In `pilot-20261214-watch-shards8` it scored 79.2% vs strike
  78.7% (paired +0.5pp, interval −1.5 to +2.5), so it remains experimental.
* `edge_rotate_precise` uses the unsmoothed per-tick target motion for arrow
  lead instead of the smoothed velocity estimate. In
  `pilot-20261214-precise-shards8` it scored 79.3% vs strike 78.4% (paired
  +0.8pp, interval −1.2 to +2.8), with a notable gain on `blind_corner` and a
  loss on `recovering_enemy`; it remains experimental.
* `edge_rotate_anchor` keeps strike's tactics but holds its chosen cover post
  instead of rotating or swapping sides. In the 128-round, 23-scenario
  `pilot-20261214-anchor128-shards8` run it tied strike at 79.1% (both +8.2pp
  over bound; paired anchor-vs-strike −0.05pp, interval −1.4 to +1.3). It is
  stronger on `known_peek`, `blind_corner` and some rush scenarios and remains
  selectable as an alternative.
* `edge_rotate_whisper` combines anchor's fixed post with a shallow 0.08-block
  peek; it scored 60.2% vs strike 61.2% in a 128-round mobile screen (paired
  −1.0pp, interval −4.7 to +2.7) and remains experimental.
* `edge_rotate_shallow_strike` uses a shallow peek but rotates normally; it
  scored 54.4% vs strike 61.2% (paired −6.8pp, interval −10.8 to −2.8) and
  remains a control.
* `edge_rotate_swerve` tries to sidestep an incoming arrow during the cover
  cycle by temporarily dropping cover; it scored 58.0% vs strike 59.5%
  (paired −1.5pp, interval −5.3 to +2.3) and remains an experimental control.
* `edge_rotate_sentinel` is anchor plus compromised-post relocation; it scored
  58.9% vs strike 59.6% in the 128-round mobile screen (paired −0.7pp,
  interval −4.4 to +3.0).
* `edge_rotate_provisioner` allows eating behind a protected post and can eat
  to refill empty saturation when wounded. It healed more (13.9 vs 10.9 HP)
  but increased timeouts (208 vs 181) and scored 58.8% vs strike 59.6%
  (paired −0.9pp, interval −4.7 to +3.0), so it remains experimental.
* `edge_rotate_predator` adds spot memory, health pressure/finish, a persistent
  opponent model and the camper/bait pressure guard to strike. In the
  23-scenario `pilot-20261214-predator32-shards8` screen it scored 76.6% vs
  strike 79.3% (paired −2.65pp, interval −5.3 to −0.03), with a large loss in
  `feigned_weakness`; it remains an experimental negative control.
* `edge_rotate_tenacious` re-plans an escape immediately while a melee threat
  is still within 6 blocks instead of pausing to redraw. An earlier version
  also restarted escapes after opening the gap and lost ground; the refined
  version scored 73.9% vs strike 68.3% across nine rush/mobile/player-proxy
  scenarios (`pilot-20261214-tenacious128-shards8`, paired +5.6pp, interval
  +2.9 to +8.2), gaining 10–15pp on every rush scenario. The full
  128-round, 23-scenario validation (`pilot-20261214-tenacious-full128-shards8`,
  2,944 bouts per profile) scored tenacious 82.5%, anchor 80.5%, strike 79.8%
  and bound 71.6%; tenacious beat strike by +2.7pp (paired interval +1.4 to
  +4.1) and was promoted to default.
* `edge_rotate_steadfast` adds anchor's fixed cover post to tenacious. In a
  128-round, 23-scenario run it tied tenacious (81.4% vs 81.6%, paired −0.2pp,
  interval −1.5 to +1.1), gaining on `known_peek` and `player_proxy` but
  losing on some rush cases; it remains experimental.
* `edge_rotate_vigil` holds its post only while facing an active bow opponent
  and otherwise uses tenacious rotation. It tied tenacious (80.5% vs 80.7%,
  paired −0.1pp, interval −1.4 to +1.2), with better `known_peek` and worse
  `feigned_weakness`/`hp_disadvantage`; it remains experimental.
* Shooting uses asymmetric visibility: an eye ray may hit any visible part of
  the target (torso, head, legs or feet), while the target can only see and
  attack the ranger if a ray from the target's eye hits some part of the
  ranger. `RangerBow` tries visible body points from torso to feet until a
  projectile trajectory actually clears intervening cover, so legs under a
  low canopy can be targeted. `alexai:low_feet` covers this case.
* `edge_rotate_breakout` is an earlier evacuation experiment that leaves a
  high deck when a closing opponent goes underneath. It lost ground in the
  rush screens and remains experimental only.
* `covered_rush` sends the attacker from its own spawn platform, using cover
  where available; `zigzag_rush` uses an erratic route. Both now follow the
  actual platform orientation and stair landing for all 16 arena variants.

The rush scenarios use a 20 HP iron-armored duelist with player-like movement
and a diamond sword. `weapon_switch` shows a bow until the final approach;
`spiral_rush` uses the real internal stairs. `bench_locked` is a 20 HP
iron-armored ranger that returns to its calibrated spot and retains aim
through occlusion. Its tracking limit of 1.66°/tick is the 90th percentile
of two-tick aim changes per tick during item use in `play-20261214-163619`.
The fixed-angle scenes temporarily install a mirrored test floor and restore
the arena afterward. These opponents are proxies, not recordings of a player.

```sh
./gradlew runTournament -Prounds=32 -Pticks=1600 -Ptraces=false \
  -Pprofiles=edge_rotate_bound,edge_rotate_master,edge_rotate_selective,edge_rotate_escape \
  -Pscenarios=armored_rush,weapon_switch,spiral_rush,wounded_rusher,locked_angle,layered_aperture,wounded_camper,recovering_retreat,known_peek,hp_advantage,equal_open,equal_forest,retreat_bait,erratic_mobile
python3 tournament/analyze_scenarios.py tournament/results/pilot-YYYYMMDD-HHMMSS --paired
```

Scenario candidates share map order and spawn offsets. `--paired` checks
the schedule, groups both sides of each rematch together and reports
approximate 95% intervals for differences in score, with fixed scenario
weights. They describe repeat runs on these maps and opponents. Restrict
the comparison with e.g. `--scenarios equal_open,equal_forest,erratic_mobile`.
`--platforms` groups each candidate's score by its starting platform label
(`platformLeft`/`platformRight` in the bout) so platform-shape, rail,
overhang and position effects can be compared. Draws count as half a win.
The JSON report includes per-scenario metrics and, with `--platforms`, the
platform breakdown.

`metricsLeft` and
`metricsRight` in `bouts.jsonl` and `metrics` in `rounds.jsonl` distinguish
stance time (recorded for **all** profiles) from actual actions. `escapeStarts`
counts accepted routes; `escapes` requires a larger visible gap of at least
eight blocks. `contactDamage` counts damage from the opponent within 30 ticks
of visible close contact. `laneChanges` requires a different, reacquired angle.
`laneShots` and `initiativeShots` include the first release within 35 ticks of
ending the maneuver. `longestLeadDrought` measures the longest stretch of lead
ticks without a bow release; `recoveredDuringLead` measures opponent HP gained.
`trace.jsonl` in play sessions includes visibility, held items and maneuver.

### Player-style comparison (2026-12-14)

`pilot-20261214-ranger-selective-shards8` completed 40,960 bouts, 256 for
each of eight profiles in each of 20 scenarios. All bouts reached contact.
Scores count draws as half a win. The intervals below are paired differences
against `edge_rotate_bound`, in percentage points.

After adding the direct-fire/early-escape changes and the platform-strike
scenarios, `pilot-20261214-iter2-shards8` ran 5,632 bouts (64 per profile and
scenario over 22 scenarios, including `covered_rush` and `zigzag_rush`).
`edge_rotate_strike` scored 76.2% (paired +12.04pp vs bound, 95% interval
+9.4 to +14.7), ahead of selective 73.0% (+8.88pp), master 72.1% (+7.99pp)
and bound 64.1%. On the five rush scenarios strike scored 71.4% vs selective
65.0%, master 69.7% and bound 41.9%; on mobile bow scenarios it was 76.0% vs
bound 77.9% (interval crosses zero). `pilot-20261214-iter3-shards8` repeated
the comparison with `edge_rotate_volley`: strike 76.8%, volley 76.7%
(difference −0.14pp, interval −2.4 to +2.2), so vertical lead had no clear
overall benefit and strike remained the candidate improved profile. The
larger scenario runs above later promoted strike to the default.

| Profile suffix | Score | Difference | Approx. 95% interval |
|---|---:|---:|---:|
| `bound` | 66.9% | — | — |
| `selective` | 73.6% | +6.63 | +5.3 to +8.0 |
| `master` | 73.1% | +6.21 | +4.9 to +7.6 |
| `escape` | 70.8% | +3.92 | +2.6 to +5.2 |
| `lane` | 69.3% | +2.40 | +1.2 to +3.6 |
| `aperture` | 67.3% | +0.37 | −0.8 to +1.6 |
| `initiative` | 66.5% | −0.40 | −1.6 to +0.8 |
| `lookahead` | 66.5% | −0.45 | −1.7 to +0.8 |

Most of the gain came from `armored_rush`, `weapon_switch` and `spiral_rush`:
selective scored 72.6% versus bound's 37.9%. Across the other 17 scenarios
the difference was +1.7 points. On `locked_angle`, selective scored 77.5%
versus 62.5%, but `layered_aperture` was 91.8% versus 94.3%. The isolated
lane and aperture profiles scored 98.4% and 97.7% there; combining the
behaviours did not preserve those results.

In `hp_advantage`, the mean longest gap between releases during a lead fell
from 323 ticks to 218 with selective and 192 with master. The opponent still
recovered 12.4 and 11.5 HP respectively, versus 11.2 HP against bound.
Across `equal_open`, `equal_forest` and `erratic_mobile`, selective scored
73.9% versus 77.1% for bound (difference −3.2 points, interval −6.6 to +0.3).
`edge_rotate_bound` was the default during these early comparisons. Later
128-round scenario runs kept `edge_rotate_strike` and `edge_rotate_anchor`
about 8pp ahead of bound (79.1% vs 70.9%, paired interval +6.7 to +9.8pp),
and the new `player_proxy` scenario put strike and anchor about 15pp ahead of
bound; `edge_rotate_strike` was promoted, and the subsequent 128-round
`tenacious-full128` run then promoted `edge_rotate_tenacious` (+2.7pp over
strike). Human play samples are still small (the test player went 5–3 against
bound/strike/master/precise in `play-20261214-200136`), so further live series
remain useful.

```sh
ROUNDS=256 TICKS=1600 TRACES=false HEAP=1200M \
PROFILES=edge_rotate_bound,edge_rotate_master,edge_rotate_selective,edge_rotate_escape,edge_rotate_lane,edge_rotate_aperture,edge_rotate_initiative,edge_rotate_lookahead \
SCENARIOS=armored_rush,weapon_switch,spiral_rush,wounded_rusher,locked_angle,layered_aperture,wounded_camper,recovering_retreat,known_peek,hp_advantage,equal_open,equal_forest,retreat_bait,erratic_mobile,hp_disadvantage,recovering_enemy,both_critical,blind_corner,feigned_weakness,pressure_mirror \
./tournament/parallel.sh
python3 tournament/analyze_scenarios.py tournament/results/pilot-YYYYMMDD-HHMMSS-shards8 --paired
```

### Platform-effect tournament (2026-12-14)

`pilot-20261214-platforms-shards8` ran 11,264 bouts: 128 per profile and
scenario over the 22 scenarios, 4 profiles and all 16 varied arenas (one
`peaks` and two `village` arenas). `edge_rotate_strike` scored 75.4% (paired
+9.36pp vs bound, 95% interval +7.7 to +11.0), selective 74.2%, master 73.4%
and bound 66.1%. Of the 11,264 bouts, 1,542 were draws and 312 lacked contact;
all 312 were on the first corner-placed town spawns for the three stationary
benchmark scenarios. Moving the town platforms back to the central street
axis (`de8b22c`) produced 0 no-contact bouts in a 384-bout follow-up.

Starting-platform traits on the strike profile (all scenarios pooled; traits
are confounded with arena layout and opponent mix):

| Trait | Higher score | Lower score |
|---|---|---|
| Rail | open 83.7% | crenel 70.9%, parapet 70.7% |
| Deck | flush `oh0` 77.6% | overhang `oh1` 72.7% |
| Size | 7×11 87.8% | 11×11 65.2% |
| Shape | cross 81.0%, rect 79.2%, octagon 76.4% | square 70.8% |
| Rise | r5 78.5% | r6 70.1%, r4 68.2% |
| Stair | S 81.4%, N 76.2% | E 71.6%, W 75.8% |
| Quadrant | NE 80.6% | SW 69.3% |

On the `peaks` arena specifically, strike scored 85.0% vs bound 71.9%
(80 bouts each profile; all reached contact). The follow-up
`pilot-20261214-breakaway-shards8` (5,632 bouts, 64 per profile/scenario)
compared the sight-breaking escape variant: strike 77.4%, breakaway 76.5%,
master 74.9%, bound 68.3%. `pilot-20261214-warden-shards8` repeated the
64-round comparison after the town contact fix: strike 79.4% (+11.72pp vs
bound, interval +9.4 to +14.0), warden 78.3%, master 74.8%, bound 67.7%,
with zero no-contact bouts. `pilot-20261214-watch-shards8` and
`pilot-20261214-precise-shards8` repeated the 22-scenario comparison for the
longer-poise and direct-motion aim variants: watch 79.2% vs strike 78.7%,
precise 79.3% vs strike 78.4%, neither differing significantly from strike. The
23-scenario 32-round `pilot-20261214-predator32-shards8` screen added
`player_proxy`: strike 79.3%, predator 76.6%, tenacious 76.3%, bound 71.9%;
on `player_proxy` strike scored 78.1%, tenacious 79.7%, bound and predator
73.4%. The larger `pilot-20261214-anchor128-shards8` run (128 rounds over all
23 scenarios, 2,944 bouts per profile) confirmed strike 79.1% and anchor 79.1%
versus bound 70.9%, with eight no-contact bouts out of 8,832. Mobile-screen
128-round runs (`mobile128`, `mobile2-128`, `peek128`) confirmed strike and
anchor at 59–63% versus bound ~55%, and tested swerve, sentinel, provisioner,
whisper and shallow-strike variants; none beat strike. The full
128-round `pilot-20261214-tenacious-full128-shards8` run then compared
tenacious (82.5%), anchor (80.5%), strike (79.8%) and bound (71.6%):
tenacious gained on the rush scenarios (`zigzag_rush` 78.9% vs 62.5% for
strike, `armored_rush` 92.2% vs 79.7%, `weapon_switch` 87.1% vs 75.8%) while
remaining close on mobile/player-proxy scenarios. The subsequent 128-round
`pilot-20261214-steadfast128-shards8` and `pilot-20261214-vigil128-shards8`
runs tested fixed-post/adaptive-post combinations against tenacious:
steadfast 81.4% vs tenacious 81.6%, vigil 80.5% vs tenacious 80.7%, both
paired intervals spanning zero.

### Spawn platforms

The 16 arenas use deliberately varied spawn platforms. Each platform keeps
the same 5×5 inner spiral-stair core for pathfinding and scenario routing,
but differs in position, facing, size (7×9 to 11×11), shape (square,
rectangle, cross, octagon), height (4–6 blocks), rail type (solid parapet,
alternating crenellations, or open edge), and support inset: `oh0` is flush
with its support walls while `oh1` leaves a one-block unsupported deck lip
(overhang). Stairs descend along the platform's `E/W/S/N` facing.

Arena names and logs include both platform labels, for example
`village-1-sq9x9-r5-crenel-oh0_vs_sq9x9-r5-parapet-oh0`. Every bout in
`bouts.jsonl` and every play round in `rounds.jsonl` also carries
`platformLeft` and `platformRight` with shape, size, rise, rail, overhang,
coordinates relative to the arena and stair direction:
`sq9x9-r5-crenel-oh0@13,13E`. Use
`python3 tournament/analyze_scenarios.py RUN --platforms` to group scores by
starting platform and summarize by shape, size, rise, rail, overhang, stair
facing and corner quadrant. Play rounds also record `playerPlatform` and
`opponentPlatform`; summarize human play by starting platform with
`python3 tournament/analyze_play.py RUN --platforms`.

`village-1` and `village-2` (previously the third maze/hills copies) generate
standard Minecraft plains villages in the arena centre using the vanilla
jigsaw pool, clipped to the arena floor. Decorative entities are removed so
only the duelists remain.

Platform geometry is also used by the benchmarks: `spiral_rush` places its
combatants relative to the defender's internal stairs, and
`covered_rush`/`zigzag_rush` route from the attacker's actual stair landing
and climb the defender's actual stair direction. `ArenaBuilder.validate`
checks every platform footprint and stair landing against the arena bounds at
startup. A ranger whose local route fails still stops instead of sprinting
in place; before that older change `edge_rotate vs planner_tempo` drew all 64
bouts at 0 shots, after it 46-16-2 with 10.3 shots per bout.

### Melee edge comparison (2026-12-14)

`pilot-20261214-043348` ran 5,376 bouts, 256 per pairing: every melee profile
against six rangers, plus melee mirror pairings. Every bout ended in a death
and every spawn reached contact.

| Melee vs six rangers | Wins | Win% | Damage dealt | Mean length |
|---|---:|---:|---:|---:|
| `edge` | 268/1,536 | 17.4% | 11.2 | 219 t |
| `cover` | 165/1,536 | 10.7% | 7.2 | 167 t |
| `rush` | 16/1,536 | 1.0% | 3.7 | 137 t |

Melee mirrors: `cover` beat `rush` 142–114 and `edge` 147–109;
`edge` beat `rush` 131–125. The sliding approach is a clear gain against
bows, near even against a rusher, and slightly behind `cover` in a pure
melee duel. Against a visible sword it therefore closes directly instead of
walking round trees. It completed 805 slides in 1,536 ranger bouts, none on
`hills`, `pillars`, `peaks` or `plains`, and about 1.4 per bout on `canopy-2`
and the mazes.

```sh
./gradlew runTournament -Pmode=melee -Pmelee=rush,cover,edge \
  -Pprofiles=planner_tempo,planner_global,edge_peek,edge_rotate,kiter_finish,utility -Prounds=256
```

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
floating at `y=30` (`canopy`, `pillars`, `peaks`, `ruins`, `procedural`,
`plains`, `hills`, `maze`, `town`, `village`, several duplicated with new seeds). Only the arena chunks
exist; no overworld terrain, weather or daylight cycle is simulated. Arenas
are 66×66, 50% larger per side than the first set. There is no fully flat
control map. `plains`, `pillars`, `ruins`, `procedural` and `town` use seed-varied
one-block relief; `hills` combines seeded value noise (multi-block hills and
valleys, +4/-2) with a randomized cliff side, position and ramp. `canopy` now
uses a third, walkable rolling relief (±3, maximum one-block steps) under its
dense trees, which are rooted on the actual slope. Both spawns ease into flat
ground instead of leaving one in a pit and the other on a plateau.
`pillars` uses 2–4 block wide, 6–12 block high stone pillars with jagged,
broken tops; about half have an external staircase so they can be climbed.
Overlapping pillars merge into larger masses by design. Two sites also get
terraced decks on support pillars: up to three levels, each two blocks smaller
on a side than the one below, with two-to-four block ceiling spaces, gaps in
the parapets, external ground stairs and short rim stairs between decks.
The default sequence trades the second procedural copy for `town`: two rows of simple houses
around the central street. Footprints vary from small cottages to roughly
30×29-block halls (usually rectangular), with 1–3 storeys, internal corner
stairs to every floor and the roof, open doorways and plain window holes
rather than glass. Same-height neighbouring roofs are linked by two-wide
bridges, including across the street, so roofs are reachable from other
houses. Large houses have a partition and a wide internal doorway. `maze` is an irregular
grid of stone-brick walls, 7-wide walkways and door gaps, with four raised
platforms at height 2–3, stepped access on the south side and low parapets on
top; wall tops are reached by 1-block stair columns. `canopy` is a dense mixed
forest of spruce, oak and large fancy oak, 50+ trees per arena; it appears twice.
All arenas have a solid foundation. The canopy, pillars, ruins, procedural and
plains layouts each contain two open ponds, at least 10×10 blocks and exactly
two water blocks deep, with sand banks and dry spawn pockets. `-Parenas=16`
controls the total and the default concurrency is the arena count.

There is no cleared row between the spawns. Instead each spawn is a 9×9 stone
platform five blocks above the arena floor, with a one-block parapet. A 5×5
spiral stair descends inside the platform (solid 3×3 core, one-wide steps and
an opening in the deck), and a two-wide straight staircase leaves the
centre-facing side down to the floor. Both routes are one-block steps that
mobs and players can walk. The platforms are built after the terrain, so they
cut cleanly through trees, walls and terraces. Starting sight is no longer
guaranteed by carving a passage; the duelists begin on high ground and can
survey or descend when a tree or roof blocks the line.

On a blind approach, rangers check upcoming stairs for a one-way view:
can someone below see the ranger's legs or torso while its eyes are
obstructed? They use the last sighting and sample possible standing spots
downhill, without querying a hidden player's location. If an exposed stair
is ahead, a second bounded path search excludes that lane and disallows
drops greater than one block. The ranger tries to rejoin beyond the stairs
and resumes normal decisions when sight returns. If the stair is the only
way down, it tries to sprint through. The same lower-body check penalizes
ordinary repositioning spots where the last observed opponent can see the
ranger's body but the ranger lacks a clear view back. `edge_rotate_bound_direct`
keeps the old route selection as an A/B control.

In `pilot-20261214-stairs-confirm-shards8` (2,560 bouts), the ranger took
the inside stairs in 32/32 openings on the west `canopy` platform versus
0/32 for the control. Against the three common opponents the profiles scored
61.65% and 61.26% respectively (768 games each). This is a fix for the
one-way exposure, with no clear overall score advantage.

In automated bouts a low-priority survey goal moves both mob types toward
waypoints around the arena center until normal perception finds an opponent.
Player tournaments also enable this survey for rangers. `planner_global` first
chooses an observation point with views of several approaches. Surveying uses
the shared home position and terrain, never the other spawn or an unseen
entity. The `blind_start` and `sweep` GameTests cover first contact behind a
wall and a player hidden for 18 seconds.

In the 3,584-bout global positioning comparison (`pilot-20261214-023815`),
all 224 obstructed starts reached contact and dealt damage. Against the
same four opponents on `ruins`, first contact averaged 25.7 ticks for
`planner_global` and 43.4 for `planner_tempo`. Faster contact didn't translate
to a consistent win advantage: global went 119–127–10 against tempo across
the rotation. `planner_tempo` was the default at the time.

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

The `peaks` arena replaces the old pit layout with jagged mountainous terrain:
ridged value noise raises steep stone-capped plateaus and peaks up to about ten
blocks above the base floor (surface 28–39 on the first instance, maximum
horizontal step 9). Most low canyons have closed or low sightlines, while
summit tops are open viewpoints. A winding low canyon connects the two spawn
landings, and a stepped ridge route climbs one interior summit so the arena
stays traversable. Four long meandering ravines (~54 blocks long, 3–5 wide, up
to 3 deep) are still carved from the actual mountain surface, with tapered ramp
ends and 2-wide land bridges every 18 blocks; there is no open hole to the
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
