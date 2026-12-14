#!/usr/bin/env bash
# Run the headless tournament across several independent server processes.
# Each shard has its own world directory, port and result folder; the merged
# run is written to <parent>/aggregated.
set -euo pipefail
cd "$(dirname "$0")/.."

shards=8
rounds="${ROUNDS:-256}"
mode="${MODE:-ranger}"
profiles="${PROFILES:-edge_peek,edge_rotate,edge_rotate_steady,edge_rotate_flip,edge_rotate_deep,edge_rotate_deep_steady,edge_rotate_deep_flip,edge_rotate_deep_hold}"
melee="${MELEE:-rush,cover,edge}"
scenarios="${SCENARIOS:-}"
traces="${TRACES:-true}"
ticks="${TICKS:-1600}"
concurrent="${CONCURRENT:-16}"
sprint="${SPRINT:-true}"
tickrate="${TICKRATE:-0}"
stamp="${STAMP:-$(date +%Y%m%d-%H%M%S)}"
parent="$(pwd)/tournament/results/pilot-${stamp}-shards${shards}"

if (( rounds % (2 * shards) != 0 )); then
    echo "warning: rounds=$rounds is not divisible by 2*shards; shard coverage will be uneven" >&2
fi

mkdir -p "$parent"
echo "Building once, then starting $shards servers..."
./gradlew --quiet classes

pids=()
for ((i = 0; i < shards; i++)); do
    # All servers share the classes directory. Never let a shard recompile
    # or replace resources while a sibling is loading the mod.
    ./gradlew "runTournamentShard$i" --no-configuration-cache -x compileJava -x processResources \
        -PrunDir="$parent/shard-$i" \
        -Prounds="$rounds" -Pmode="$mode" -Pprofiles="$profiles" \
        -Pscenarios="$scenarios" \
        -Ptraces="$traces" \
        -PrangerBread="${RANGER_BREAD:-true}" \
        -Psprint="$sprint" -Ptickrate="$tickrate" \
        -Pheap="${HEAP:-2G}" \
        -Pmelee="$melee" -Pticks="$ticks" -Pconcurrent="$concurrent" \
        >"$parent/shard-$i.log" 2>&1 &
    pids[$i]=$!
    echo "  shard $i: pid ${pids[$i]}, log $parent/shard-$i.log"
done

failed=0
for ((i = 0; i < shards; i++)); do
    if ! wait "${pids[$i]}"; then
        echo "shard $i failed; see $parent/shard-$i.log" >&2
        failed=1
    fi
done

python3 tournament/aggregate.py "$parent" "$shards" "$rounds" || failed=1
exit "$failed"
