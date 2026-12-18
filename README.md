# Alex's Mob AI

A Minecraft Java mod for fighting and testing the **Woodland Ranger**. The
default ranger, **Falcon Feint**, shoots from cover, dodges arrows and
switches to a sword as it closes on a vulnerable opponent. You can fight it yourself or run
automated matches between AI profiles.

Try the experimental **Merlin** planner with `/alexai fight merlin` on the
play server. It can guard narrow crossings, shoot through gaps in parapets
and dodge during a flank. See [Merlin and its controls](docs/ranger.md#merlin)
and the [elevated fighting scenarios](tournament/README.md#elevated-fighting-scenarios).

Minecraft Java 26.4 · NeoForge 26.4.0.31-beta · Java 25

## Try the ranger in your world

Run `./gradlew runClient` from the repository root. Create a world with
commands enabled and set the difficulty to Easy, Normal or Hard. In Creative,
use a Woodland Ranger Spawn Egg or summon one:

```mcfunction
/summon alexai:ranger ~ ~ ~
```

Move 60–100 blocks away, keep the ranger within simulation distance and
switch to Survival. Rangers ignore Creative and Spectator players and don't
spawn naturally. To try another profile, specify it when summoning:

```mcfunction
/summon alexai:ranger ~ ~ ~ {RangerProfile:"edge_rotate_kestrel"}
```

## Play server

For **six rounds each against Merlin and Falcon Feint**, start a blinded series:

```sh
./gradlew runPlay -Pblind=true -Prounds=6 -PotherRounds=6 \
  -Pprofiles=merlin,edge_rotate_falcon_feint
```

To fight Merlin from the bridges, decks and stairs instead:

```sh
./gradlew runPlay -Pmapset=heights -Pscenarios=heights -PscenarioRanger=merlin -Prounds=2
```

For five starts around the home overwatch, change `-Pscenarios=heights` to
`-Pscenarios=strongpoints`. Try `-Pscenarios=watch_defence` to rush Merlin
from the foot of the stairs.

In another terminal, run `./gradlew runClient` and join `localhost:25565`.
The series starts when you join. Opponents are shuffled, arenas are chosen
at random and starting sides alternate. Each round ends on death, leaving
the arena or a two-minute timeout. The server recreates `run-play/world`
on each launch.

| In-game command | Action |
|---|---|
| `/alexai kit` | Equip the standard kit. Use `/alexai kit brawler`, for example, to switch; `/alexai kit diamond` gives full diamond armour. |
| `/alexai next` | Skip the current round. |
| `/alexai stop` | End the series and write the summary. |
| `/alexai fight` | Leave the series and spawn a single default ranger. |
| `/alexai fight edge_rotate_flow` | Fight a specific profile. Use `melee:edge` for a duelist. |
| `/alexai scenario raider_flank` | Start a scenario series against the raider setups; `-Pscenarios=raider` makes this the default series. |
| `/alexai clear` | Remove the manually spawned opponent. |

For a human scenario series, pass `-Pscenarios=raider` or explicit scenario
IDs. The player takes the candidate's starting health and position; the raider
uses the scenario setup. See [scenario play](tournament/README.md#player-scenario-series).

Set `-Prounds` and `-PotherRounds` to the same value for equal match counts.
To include the earlier Tenacious profile, append `,edge_rotate_tenacious` to the
profile list. To practise in the forest, pass `-PplayMap=canopy` separately.

### Review a session

Open `tournament/results/play-<timestamp>/summary.md` after the series.
Blinding hides profiles in game but records them in `rounds.jsonl` alongside
the movement samples in `trace.jsonl`. For a breakdown by opponent and
starting platform, substitute your session directory below:

```sh
python3 tournament/analyze_play.py tournament/results/play-YYYYMMDD-HHMMSS --platforms
```

## Build and test

Use the Gradle wrapper from the repository root. It can provision JDK 25.

```sh
./gradlew build                # Mod jar in build/libs/
./gradlew runGameTestServer    # Minecraft integration tests
```

<details>
<summary>Eclipse setup</summary>

Use JavaSE-25 and **File → Import → Gradle → Existing Gradle Project**.
For a standalone project with launch configurations and mapped sources, run:

```sh
./gradlew -Declipse.application=org.eclipse.ui.ide.workbench eclipse --no-configuration-cache
```

Import via **Existing Projects into Workspace** without copying the project.
The launch configurations under `.eclipse/configurations/` use `bin/main`.
After a Gradle clean or version change, regenerate, refresh and rebuild.

</details>

## Guides

- [Ranger AI and profiles](docs/ranger.md) — Falcon's tactics, other profiles and the melee duelist.
- [Tournaments](tournament/README.md) — play options, automated scenarios, round-robins and analysis.
- [Experiment log](EXPERIMENTS.md) — dated results and decisions, oldest first. Add new findings there.
- [Woodland Worker](docs/worker.md) — gathering, crafting and farming.

## License

The project code is licensed under the MIT License — see [LICENSE](LICENSE).
The NeoForged MDK template files remain under their original license; see
[TEMPLATE_LICENSE.txt](TEMPLATE_LICENSE.txt).
