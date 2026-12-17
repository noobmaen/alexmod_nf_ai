# Woodland Ranger

[Play a match](../README.md#play-server) · [Run a tournament](../tournament/README.md) · [Experiment log](../EXPERIMENTS.md)

## Choosing an opponent

Use the same ranger ID in `RangerProfile` when summoning, `/alexai fight`
on the play server, and `-Pprofiles` in Gradle. A saved ranger keeps its
profile. The [profile enum](../src/main/java/dev/alex/mobai/ranger/RangerProfile.java)
lists every ID and defines the default.

| Profile | What to look for |
|---|---|
| `edge_rotate_falcon_feint` (default) | Prime with duelist spacing. Keeps the bow in hand while sprinting and shows the sword only near contact. |
| `merlin` (experimental) | Guards narrow crossings, estimates how long a rush will take, and shoots through gaps in cover. |
| `edge_rotate_kestrel` | Previous default. Cascade's movement plus jump peeks over low walls. |
| `edge_rotate_falcon_prime` | Breaks off unproductive chases early, measures target travel and times shots against a closing shield. |
| `edge_rotate_pathfinder` | Kestrel with experimental visibility-aware routes on longer relocations and escapes. |
| `edge_rotate_cascade` | Holds a productive long view, jumps over low arrows and keeps watching visible arrows briefly after losing sight of the shooter. |
| `edge_rotate_kestrel_weak_lethal` | Diagnostic for an early release against a nearly defeated opponent. |
| `edge_rotate_flow` | Times steps out of cover and predicts when to sidestep. Useful for testing the same movement without the jumps over low arrows. |
| `edge_rotate_tenacious` | Replans an escape immediately if a melee threat is still within six blocks. |
| `legacy` | Holds cover and gives up when sight is lost. |

To isolate one change, try `edge_rotate_sync` for timed peeks or
`edge_rotate_slip` for predictive sidesteps. Flow combines the two.
`edge_rotate_vault` jumps over low arrows. Cascade also watches incoming
arrows for ten ticks after losing sight and holds productive long views.

## Merlin

See the [investigation plan](merlin-investigation.md) for the next player
sessions, trace checks, experiments and criteria for keeping a change.

These are cumulative presets. Compare them on the same maps and sides:

1. `edge_rotate_falcon_feint` is the control. Use Git revision `4a7a4f0`
   to reproduce the original implementation before the shared perception fixes.
2. `merlin_sight` retains exchange history across movement resets and scans
   more frequently before first contact.
3. `merlin_space` evaluates potential views of a hidden or stalled opponent.
   A search visits at most 72 local walkable nodes, keeps up to five weighted
   hypotheses and discards inspected locations. The ranger ranks nearby
   positions by visibility, exposure, elevation, previously hit lanes, travel,
   escape options and whether the opponent could reach them first.
4. `merlin_plan` compares keeping the draw, intercepting and relocating under
   two possible opponent responses. It estimates the best follow-up within a
   60-tick horizon. Only the chosen move requests a path. Contact, existing
   commitments and guard timing still use Falcon's rules.
5. `merlin_v1` adapts to reversals after disappearing, prolonged draws and
   approaches after the ranger shoots or starts eating. Evidence has a
   240-tick half-life and is discarded on target change.
6. `merlin_v2` adds draw-preserving steps, including shorter moves in narrow
   openings. It checks shoulder, torso and foot exposure, ranks firing spots
   with a walkable return to cover, and compares covered routes for longer
   flanks. Behind a post it checks the whole body against plausible changes
   in viewing angle, allowing a deeper tuck for a meal. An active push or
   urgent dodge takes priority over routine footwork.
7. `merlin_v3` adds wider aim, earlier dodges, draw timing and high ground.
8. `merlin` adds strongpoint selection and defence. When the shoulders
   are hidden, it also checks the corners of the head and ankles. Every
   release still requires a visible point inside the hitbox and a clear arc.

The following comparisons each add one change to `merlin_v2`:

| Profile | Change |
|---|---|
| `merlin_angle` | If the centerline is hidden, check both sides of the actual hitbox at shoulder and leg height. Test those points at release if every central trajectory fails. |
| `merlin_evade` | Check for visible arrows every grounded combat tick when eligible, even during cover approaches and flanks. Estimate remaining flight with air drag and the hit margin at impact. |
| `merlin_tempo` | Protect a nearly charged shot when a safe lane reopens, retry immediately on reacquisition and allow jump peeks with a little more lateral speed. |
| `merlin_height` | Look for a reachable climb before first contact in arenas or during a stalled bow exchange. |
| `merlin_flank` | Rate flank endpoints against the opponent's likely exits after losing sight. |
| `merlin_adaptive` | Learn how much of a strafe persists over an arrow flight, separately for drawing and free movement. Interrupted observations are discarded and the evidence halves every 180 ticks. |

`merlin_duel` combines angle and evade. `merlin_duel_draw` adds only the
draw protection (`KEEP_DRAW`) to Duel, while `merlin_duel_height` adds only
the elevation search (`OVERLOOK`) to Duel; they isolate the two changes that
`merlin_v3` also carries. `merlin_patient` waits longer after finding no climb
until the ranger has moved several blocks. `merlin_lane` adds a covered
relocation after five unanswered shots when its bow is empty and the opponent
has just released. `merlin_rhythm` adds an occasional 6–10 tick pause
before drawing again after repeatedly missing an archer on a similar firing
cadence. It did little to resolve long-range stalemates. Flank prediction
and adaptive lead also remain separate experiments.

The original elevation search visits at most 220
walkable nodes and scores up to 24 views at least three blocks higher.
Before contact, Merlin checks visibility around home. In combat it checks
the last known lane, a possible arrow arc, exits and prior damage. It
abandons the climb for a close threat, a viable charged shot or a timeout.
The [heights suite](../tournament/README.md#elevated-fighting-scenarios)
includes starts below, on and across the decks.

### Strongpoints

`merlin_watch` adds an opening survey to v3. In an arena, Merlin searches
up to 1,200 walkable nodes, including routes that descend before climbing.
It looks for a platform with room to move beside a narrow span with drops
on both sides. A second such entrance adds value, particularly if Merlin can
watch both from the same spot. It can draw while guarding an empty crossing,
then resumes exploration. The opening survey has no opponent position or
knowledge of the layout ID.

`merlin_defence` adds the combat search to v3. `merlin_post` combines both
searches. At first contact Merlin checks whether a melee opponent could cut
off the climb. During a rush or stalled bow duel, it compares up to eight
positions including its current one. It explores up to 220 nodes from its
feet and 840 from the last sighting, using one collision graph per decision.
The second walk estimates time to a clear melee strike, including the cost
of climbing. Missing routes fall back to a direct sprint estimate. Merlin
compares firing opportunities over 104 ticks if the opponent rushes or stays
put, subtracting time already spent out of sight. A sprint costs the current
draw. An incoming arrow, a breach, or a stalled route can interrupt the plan.

`merlin_slots` isolates the extra aim points on v3. `merlin_castle` adds
those aim points to `merlin_post` and can sprint across a second bridge
if it beats the attacker to the landing. These opening surveys guard for
up to 150 ticks. `merlin` extends that to 290 ticks after a climb or detour
estimated to take over 72 ticks. That gives slower approaches time to come
into view. A sighting immediately hands control to the combat planner.

In tournament output, `postHoldTicks` includes guarding before contact,
while `postShots` counts releases controlled by the combat plan.
`overwatchShots` and `daisShots`
use the sampled arena position regardless of which controller fired.
Only the tournament harness knows the boundaries of those regions.

The planner runs at decision points, under the level's path budget. It checks
a possible interception before committing to pursuit. A blocked view, a long
loss of sight or repeated contact can trigger a search for a new position.
If the search budget is exhausted or navigation rejects a route, the ordinary
controllers take over. Predicted positions inform movement; a release still
requires a visible target and a clear trajectory.

Saved rangers with the ID `merlin` use the updated policy. Select
`merlin_v3` to compare against the previous version.
Old saves migrate retired IDs to a supported relative on load, e.g.
`edge_rotate_kestrel_weak_best` to `edge_rotate_kestrel`. Commands and
tournament pools require current IDs. Historical results retain their original
labels; use the corresponding revision to replay retired experiments.

## Ranged tactics shared by Kestrel and Falcon

**Finding you.** A fully exposed player can be spotted up to 112 blocks
away, subject to vanilla visibility modifiers. Once you break sight, the
ranger searches around the last sighting. After three seconds it can try
another region. It can remember a target for up to two minutes. An unseen
hit gives it a direction, not your current position.

**Choosing a route.** The ranger normally stays within 48 blocks of home.
It can abandon an outward chase and avoid that direction for 20 seconds.
Closing to within ten blocks in plain sight can draw it back into the fight.
On a blind descent it checks whether someone below could see its legs while
its own view is blocked. It can take another staircase or sprint through
if there's no alternative.

**Using cover.** To hide behind a tree or wall, the ranger checks that
one solid column conceals its entire padded hitbox from the last sighting.
It estimates how far it can walk before seeing past the column and starts
moving while it finishes drawing. If the opponent already holds a near-ready
bow on that side, it changes to the opposite side before stepping out. At a
low wall it can try a jump instead. Two unsuccessful jumps at the same angle
prompt a search for a different lane.

**Shooting and dodging.** The bow uses player rules: the nonlinear vanilla
charge curve, one-degree spread, inherited shooter movement, full-charge
critical arrows and bow durability. Ammunition is infinite for now. The ranger
can draw within 76 blocks. It checks visible points from torso to feet and
verifies that the arrow's path clears the terrain before releasing. The
Kestrel, Falcon and Merlin presets wait for a full draw except for the
explicit `weak_lethal` diagnostic. Earlier partial-shot results are in the
[experiment log](../EXPERIMENTS.md). If an incoming arrow would cross its hitbox, the ranger checks the
ground on either side and how far it can move before impact. A sidestep or a
low-arrow jump can preserve the draw. Sprinting cancels it.

**Close range.** A visible rush can interrupt the cover cycle. Closing speed
marks a melee threat even while the opponent still holds a bow; the ranger
does not assume they will wait to switch to a sword. It compares the time to
contact with the remaining draw and looks for a walkable escape. At contact
it can switch to an iron sword, then return to the bow as the gap opens.
Melee combatants (ranger and duelist alike) use the player's eye-to-hitbox
attack-range check at 90% of the player's reach.

## Fighting Falcon

Try `/alexai fight edge_rotate_falcon_feint` on the play server. At distance,
Falcon uses Kestrel's full draws, timed peeks and dodges. When an opening
appears it compares time to contact with time to shoot. A drawn bow pointed
at it discourages a long approach. A wounded opponent or a meal can justify
closing earlier. At contact it can finish a nearly ready shot and delay its
sword swing until the previous hit's damage cooldown expires.

The approach uses the adaptive raider's covered route search and short-range
interception. If sight breaks, Falcon can follow the last observation around
a corner for up to 16 ticks. A failed approach gets a retry from another
angle, then gives the bow a turn. A close counter against a stronger melee
opponent need not turn into a chase. The ranger uses its usual kit, movement
speed, hunger and 20-tick melee cooldown.

Prime and Feint check whether they are actually gaining ground after the
initial sprint. They can shoot on the first visible tick of an opening and
hold a full draw for up to 28 ticks against a closing shield. Against an
armored archer, they prefer a protected peek and take a second observation
before firing in the open. For lead, they measure travel between consecutive
sightings and bound the vertical projection of a jump. Breaking sight resets
that estimate.

## Health and supplies

Rangers start with 28 HP, 20 food, 5 saturation, a bow, an iron sword and
32 bread. Movement, damage, melee hits and natural healing cost exhaustion.
At 6 food or less a ranger cannot sprint. Bread takes 32 ticks to eat and
restores food and saturation; healing follows the server's natural
regeneration rule. Eating uses the same movement slowdown as a player using
food, and the ranger keeps moving away or toward cover while eating. A visible
opponent closing inside eight blocks can interrupt a meal.

The play sidebar shows health and food. In a regular world, inspect the
nearest ranger with `/data get entity @e[type=alexai:ranger,limit=1,sort=nearest] foodLevel`.
Both combat mobs save their selected slot and inventory under `CombatInventory`.

## Woodland Duelist

The duelist is a melee opponent for testing how the ranger handles a rush.
Summon one with `/summon alexai:melee ~ ~ ~ {MeleeProfile:"edge"}` or use a
Woodland Duelist Spawn Egg.

| `MeleeProfile` | Play server ID | Approach |
|---|---|---|
| `rush` | `melee:rush` | Sprint directly in, jumping on clear stretches. |
| `cover` | `melee:cover` | Seek a nearby hidden position before closing. |
| `edge` | `melee:edge` | Advance around successive trunks and wall ends against a bow user; close directly against a sword. |
| `raider_adaptive` (default) | `melee:raider_adaptive` | Compare fast and concealed paths, anticipate motion, and wait briefly for a closing opponent around a corner. |
| `raider_global` | `melee:raider_global` | Balance distance and exposure without leading a moving target. |
| `raider_ghost` | `melee:raider_ghost` | Prefer concealment and avoid recently watched exits. |
| `raider_intercept` | `melee:raider_intercept` | Prioritise speed and predicted destinations. |
| `raider`, `shadow` | `melee:raider`, `melee:shadow` | Earlier curved-waypoint controls. |

### Tactical routing in a normal world

Try `/summon alexai:ranger ~ ~ ~ {RangerProfile:"edge_rotate_pathfinder"}`
or `/summon alexai:melee ~ ~ ~ {MeleeProfile:"raider_adaptive"}` in survival.
The [shared planner](../src/main/java/dev/alex/mobai/ai/tactical/) builds a
local graph from loaded Minecraft chunks using the mob's ground navigation
rules. The graph lasts one planning decision, so changed terrain is included
when the mob replans. Search is bounded to 64 blocks per leg and subject to
a per-level work budget. Longer journeys can use partial paths.

The planner compares a fast route with one that prices exposure to the last
observed or estimated viewpoint. Both are checked between nodes as well as at
the nodes themselves. A long continuous reveal and an exposed final approach
cost extra. A recent look direction increases the cost of a watched exit;
looking away doesn't make a visible mob invisible. Raiders project observed
motion onto nearby walkable cells and discard inspected positions when
searching. A scenario may supply an initial search point. The planner needs
no spawn coordinates or prebuilt map in ordinary play.

## Code map

The [ranger package](../src/main/java/dev/alex/mobai/ranger/) runs on the
server using vanilla goals and ground navigation.

| Question | Start here |
|---|---|
| What does the ranger know and when does it disengage? | `RangerGoal`, `SightHistory`, `Engagement`, `OpponentModel` |
| What does Merlin predict, learn and compare? | `OpponentBelief`, `OpponentHabits`, `Vantage`, `ExchangeSearch`, `MerlinPlan`, `OverlookPlan`, `PostSearch`, `StrongpointPlan`, `LeadModel` |
| Why did it take this route or change its distance? | `RangerPlan`, `RegionPlan`, `TacticalPlan`, `ManeuverPlan` |
| How does it choose an opening or dodge? | `EdgePlan`, `AperturePlan`, `SlipPlan`, `RangerMoveControl` |
| What happened during the exchange? | `ExchangeMemory`, `RangerBow`, `RangerFood` |
| How do I reproduce a behaviour in isolation? | [RangerTests.java](../src/main/java/dev/alex/mobai/ranger/RangerTests.java) |
