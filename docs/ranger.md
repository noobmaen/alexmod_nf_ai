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
| `edge_rotate_kestrel` | Previous default. Cascade's movement plus jump peeks over low walls. |
| `edge_rotate_falcon` | Kestrel with adaptive pursuit, close-range counters and a return to ranged play when the trade turns bad. |
| `edge_rotate_falcon_pressure` | Accepts a longer approach and a smaller health advantage. |
| `edge_rotate_falcon_selective` | Closes only for a clear advantage, an interrupted meal or a forced counter. |
| `edge_rotate_falcon_duelist` | Opens space between swings and cuts back in as the cooldown ends. |
| `edge_rotate_falcon_prime` | Breaks off unproductive chases early, measures target travel and times shots against a closing shield. |
| `edge_rotate_pathfinder` | Kestrel with experimental visibility-aware routes on longer relocations and escapes. |
| `edge_rotate_cascade` | Holds a productive long view, jumps over low arrows and keeps watching visible arrows briefly after losing sight of the shooter. |
| `edge_rotate_kestrel_weak_best` | Kestrel with experimental partial-shot combo-break and sprint-interrupt triggers. |
| `edge_rotate_flow` | Times steps out of cover and predicts when to sidestep. Useful for testing the same movement without the jumps over low arrows. |
| `edge_rotate_tenacious` | Replans an escape immediately if a melee threat is still within six blocks. |
| `legacy` | Holds cover and gives up when sight is lost. |

To isolate one change, try `edge_rotate_sync` for timed peeks or
`edge_rotate_slip` for predictive sidesteps. Flow combines the two. Three
variants add one behaviour each to Flow: `edge_rotate_vault` jumps over low
arrows, `edge_rotate_afterimage` watches for incoming arrows for up to ten
ticks after losing sight, and `edge_rotate_overwatch` holds range. Cascade
combines all three.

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
Kestrel and Falcon profiles wait for a full draw. Experimental profiles
(`edge_rotate_kestrel_weak_*`) test partial releases for a close melee combo
break, a fleeting cover window, an incoming-arrow dodge, a guaranteed finisher
and a sprint interrupt. They are selectable for testing but none is the
default: in the final 3,840-bout round-robin and 19,200-bout scenario suite
they were neutral to slightly worse overall and did not improve the melee-rush
scenarios. If an incoming arrow would cross its hitbox, the ranger checks the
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
| Why did it take this route or change its distance? | `RangerPlan`, `RegionPlan`, `TacticalPlan`, `ManeuverPlan` |
| How does it choose an opening or dodge? | `EdgePlan`, `AperturePlan`, `SlipPlan`, `RangerMoveControl` |
| What happened during the exchange? | `ExchangeMemory`, `RangerBow`, `RangerFood` |
| How do I reproduce a behaviour in isolation? | [RangerTests.java](../src/main/java/dev/alex/mobai/ranger/RangerTests.java) |
