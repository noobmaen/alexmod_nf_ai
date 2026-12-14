# Woodland Worker

In a Creative world, use the Woodland Worker Spawn Egg or
`/summon alexai:worker ~ ~ ~`. The worker establishes a 16-block home
radius on its first AI tick.

Right-click with an empty hand to inspect its inventory and home coordinates
and toggle the action bar. Sneak-right-click empty-handed to collect supplies.

## Things to try

- **Mining:** Place two oak logs, a crafting table and an exposed stone block
  on a flat dirt yard. Leave air above the stone. The worker gathers wood,
  crafts planks and sticks, makes a wooden pickaxe and mines cobblestone.
- **Farming:** Provide irrigated, mature wheat and a crafting table. The
  worker harvests, replants if it has seeds, bakes bread and eats when hungry
  or hurt. You can drop seeds, wheat, bread, oak logs, oak planks, sticks or
  wooden pickaxes to supply it.
- **Survival:** Let it see a Survival player or hostile mob. It interrupts
  work, seeks shelter and replans from its remaining supplies when danger
  passes. It ignores Creative and Spectator players.

Gathering requires mob griefing and block drops. The worker can remove
**player-placed** oak logs and exposed stone. It stops at inventory targets
and needs an existing workstation and farmland.

## Implementation

The [worker package](../src/main/java/dev/alex/mobai/worker/) uses a vanilla
`Brain`. `SurveySensor` records visible threats; sounds provide approximate,
short-lived locations. `WorkPlan` compares short task chains, `WorkBehavior`
commits to one step at a time and `WorkActions` checks server recipes and
collects block loot.

The shared [spatial index](../src/main/java/dev/alex/mobai/ai/SpatialIndex.java)
caches resource candidates in 4×4×4 cells. Workers check visibility before
remembering a resource and reserve work positions to avoid competing claims.
Field notes, home, hunger and inventory persist. Paths and reservations are
temporary. `WorkerTests` covers gathering, farming, save/load and interruptions.
