# Agent Notes

## Project Goal
To build the smartest possible AI for a player-like ranger mob, using pro pvp tactics and advanced algorithms.


## Test servers

- `./gradlew runPlay` — dedicated player-vs-mob test server; join with `./gradlew runClient`.
- `./gradlew runTournament` — headless mob-vs-mob tournament server (`tournament/parallel.sh` for sharded runs).

See `tournament/README.md` for options, modes and result locations.


## Browsing Minecraft and NeoForge sources

Decompiled, NeoForge-patched Minecraft 26.4 and NeoForge 26.4.0.31-beta sources are unpacked once under `repo/` for fast terminal/agent browsing. `repo/` is gitignored and must be treated as read-only reference (do not edit files there).

| Location | Contents |
|---|---|
| `repo/minecraft-26.4/net/minecraft/` | Patched Minecraft Java sources (`net/minecraft` package) |
| `repo/minecraft-26.4/assets/`, `data/` | Vanilla assets and data-pack JSON |
| `repo/neoforge-26.4.0.31-beta/net/neoforged/` | NeoForge API/loader Java sources |
| `repo/neoforge-26.4.0.31-beta/assets/`, `data/` | NeoForge assets and data |


Sources are decompiled (with occasional decompiler artifacts) and include inline NeoForge patches; they are not pristine Mojang sources. The mod's own code is under `src/main/java/dev/alex/mobai/`.

### Regenerating the unpacked sources

The archives are produced by the NeoForge ModDev Gradle plugin. If `repo/` is missing after a version bump or cache cleanup, recreate the versioned directories from the jars:

```bash
mkdir -p repo/minecraft-26.4 repo/neoforge-26.4.0.31-beta
unzip -q build/moddev/artifacts/minecraft-patched-26.4.0.31-beta-sources.jar \
  -d repo/minecraft-26.4
unzip -q ~/.gradle/caches/modules-2/files-2.1/net.neoforged/neoforge/26.4.0.31-beta/ca93ff66a352f18487c736ee7a4cf5b91a4b8170/neoforge-26.4.0.31-beta-sources.jar \
  -d repo/neoforge-26.4.0.31-beta
```

If the Minecraft or NeoForge version in `gradle.properties` changes, locate the matching jar paths (for example with `find build/moddev ~/.gradle/caches/modules-2/files-2.1/net.neoforged -name '*sources.jar'`) and unpack into new version-named directories. `./gradlew clean` removes `build/`, including the ModDev source jar, so rerun a Gradle task (such as `./gradlew compileJava`) before re-extracting if needed.
