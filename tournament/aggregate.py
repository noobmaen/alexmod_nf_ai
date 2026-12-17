"""Merge parallel tournament shards into one analysable run directory."""
import json
import os
import sys
from collections import Counter, defaultdict
from pathlib import Path


def load_bouts(folder):
    path = folder / "bouts.jsonl"
    if not path.is_file():
        return []
    with path.open() as stream:
        return [json.loads(line) for line in stream if line.strip()]


def main():
    if len(sys.argv) not in (2, 4):
        raise SystemExit("usage: aggregate.py <parallel-run-directory> [shards rounds]")
    parent = Path(sys.argv[1]).resolve()
    shard_dirs = sorted((d for d in parent.glob("shard-*") if d.is_dir()),
                        key=lambda d: int(d.name.split("-")[-1]))
    if not shard_dirs:
        raise SystemExit(f"no shard-* directories in {parent}")

    rows, shard_counts, problems = [], {}, []
    if len(sys.argv) == 4:
        expected_dirs = {f"shard-{i}" for i in range(int(sys.argv[2]))}
        missing = expected_dirs - {d.name for d in shard_dirs}
        if missing:
            problems.append(f"missing shards: {sorted(missing)}")
    for folder in shard_dirs:
        bouts = load_bouts(folder)
        shard_counts[folder.name] = len(bouts)
        if not bouts:
            problems.append(f"{folder.name}: no bouts")
        if not (folder / "summary.md").is_file():
            problems.append(f"{folder.name}: no summary.md (incomplete?)")
        for row in bouts:
            row["_shard"] = folder.name
            rows.append(row)

    ids = [r["round"] for r in rows]
    duplicates = [i for i, n in Counter(ids).items() if n > 1]
    if duplicates:
        problems.append(f"duplicate round ids: {duplicates[:10]}")
    rows.sort(key=lambda r: r["round"])

    pair_counts = Counter(tuple(sorted((r["left"], r["right"]))) + ((r.get("scenario") or ""),) for r in rows)
    observed = max(pair_counts.values(), default=0)
    expected = int(sys.argv[3]) if len(sys.argv) == 4 else observed
    for pair, count in sorted(pair_counts.items()):
        if count != expected:
            problems.append(f"{pair}: {count} bouts, expected {expected}")

    merged = parent / "aggregated"
    merged.mkdir(exist_ok=True)
    with (merged / "bouts.jsonl").open("w") as stream:
        for row in rows:
            stream.write(json.dumps({k: v for k, v in row.items() if k != "_shard"}) + "\n")

    linked = 0
    have_traces = any(
        (parent / row["_shard"] / f"round-{row['round']:02d}.jsonl").is_file() for row in rows)
    for row in rows:
        source = parent / row["_shard"] / f"round-{row['round']:02d}.jsonl"
        target = merged / f"round-{row['round']:02d}.jsonl"
        if not source.is_file():
            # Large statistical runs can disable per-round traces.
            if have_traces:
                problems.append(f"missing trace {source}")
            continue
        if target.exists() or target.is_symlink():
            target.unlink()
        try:
            os.symlink(source, target)
        except OSError:
            target.write_bytes(source.read_bytes())
        linked += 1

    shots = []
    for folder in shard_dirs:
        source = folder / "shots.jsonl"
        if not source.is_file():
            continue
        with source.open() as stream:
            for line in stream:
                if line.strip():
                    row = json.loads(line)
                    row.pop("_shard", None)
                    shots.append(row)
    if shots:
        shots.sort(key=lambda r: (r.get("round", 0), r.get("side", ""), r.get("shot", 0)))
        with (merged / "shots.jsonl").open("w") as stream:
            for row in shots:
                stream.write(json.dumps(row) + "\n")
    plan = []
    for folder in shard_dirs:
        source = folder / "plan.jsonl"
        if source.is_file():
            with source.open() as stream:
                plan.extend(json.loads(line) for line in stream if line.strip())
    if plan:
        plan.sort(key=lambda r: (r.get("round", 0), r.get("side", "")))
        with (merged / "plan.jsonl").open("w") as stream:
            for row in plan:
                stream.write(json.dumps(row) + "\n")

    # ---- aggregated report -------------------------------------------------
    names = set()
    for row in rows:
        names.update((row["left"], row["right"]))
    wins, games, arena_wins = Counter(), Counter(), Counter()
    head = defaultdict(lambda: [0, 0, 0])
    score = Counter()
    scenario_score, scenario_games = Counter(), Counter()
    draws = 0
    left_wins = right_wins = 0
    ticks = distance = 0.0
    for row in rows:
        for side in ("left", "right"):
            games[row[side]] += 1
        if row["winner"] == "draw":
            draws += 1
        else:
            wins[row["winner"]] += 1
            arena_wins[row["arena"] + "/" + row["winner"]] += 1
            if row["winner"] == row["left"]:
                left_wins += 1
            else:
                right_wins += 1
        first, second = sorted((row["left"], row["right"]))
        scenario = row.get("scenario") or ""
        label = f"{first} vs {second}" + (f" [{scenario}]" if scenario else "")
        cell = head[label]
        if row["winner"] == first:
            cell[0] += 1
        elif row["winner"] == second:
            cell[1] += 1
        else:
            cell[2] += 1
        if scenario:
            scenario_games[f"{scenario}/{row.get('candidate') or row['left']}"] += 1
            if row["winner"] == (row.get("candidate") or row["left"]):
                scenario_score[f"{scenario}/{row.get('candidate') or row['left']}"] += 1
        for side, other in (("left", "right"), ("right", "left")):
            name = row[side]
            score[name] += 1.0 if row["winner"] == name else 0.5 if row["winner"] == "draw" else 0.0
        ticks += row["ticks"]
        distance += row["meanDistance"]

    out = []
    out.append("# Ranger tournament, parallel shards\n")
    out.append(f"- Shards: {len(shard_dirs)}")
    out.append(f"- Bouts: {len(rows)}")
    out.append(f"- Draws: {draws}")
    out.append(f"- Pairings: {len(pair_counts)}")
    out.append(f"- Bouts per pairing: {observed}")
    out.append(f"- Mean duration: {ticks / len(rows) / 20.0:.1f} s")
    out.append(f"- Mean distance: {distance / len(rows):.1f} blocks")
    out.append(f"- Decisive sides: left {left_wins}, right {right_wins}")
    out.append(f"- Per-shard bouts: " + ", ".join(f"{k}={v}" for k, v in sorted(shard_counts.items())))
    out.append(f"- Position traces: {'yes' if have_traces else 'disabled'}")
    if problems:
        out.append(f"- **Problems ({len(problems)}):** " + "; ".join(problems[:8]))
    out.append("")
    out.append("## Wins\n")
    out.append("| profile | wins | games | win% | score% |")
    out.append("|---|---:|---:|---:|---:|")
    for name in sorted(names, key=lambda n: (-score[n], n)):
        played = games[name]
        out.append(f"| {name} | {wins[name]} | {played} | "
                   f"{100.0 * wins[name] / played if played else 0:.1f}% | "
                   f"{100.0 * score[name] / played if played else 0:.1f}% |")
    out.append(f"| draw | {draws} | {len(rows) * 2} | | |")
    out.append("")
    out.append("## Head-to-head\n")
    out.append("| pairing | first | second | draws |")
    out.append("|---|---:|---:|---:|")
    for name, cell in sorted(head.items()):
        out.append(f"| {name} | {cell[0]} | {cell[1]} | {cell[2]} |")
    out.append("")
    out.append("## Arena wins\n")
    out.append("| arena/profile | wins |")
    out.append("|---|---:|")
    for name, count in sorted(arena_wins.items()):
        out.append(f"| {name} | {count} |")
    out.append("")
    if scenario_games:
        out.append("## Scenarios\n")
        out.append("| scenario/candidate | wins | games | win% |")
        out.append("|---|---:|---:|---:|")
        for name in sorted(scenario_games):
            games_played = scenario_games[name]
            out.append(f"| {name} | {scenario_score[name]} | {games_played} | "
                       f"{100.0 * scenario_score[name] / games_played:.1f}% |")
        out.append("")
    (merged / "summary.md").write_text("\n".join(out))
    (merged / "shards.json").write_text(json.dumps(
        {"shards": shard_counts, "bouts": len(rows), "problems": problems,
         "traces": linked, "pairs": len(pair_counts), "perPair": observed}, indent=2))

    print("\n".join(out[:9]))
    print(f"aggregated -> {merged}")
    if problems:
        print(f"\n{len(problems)} problem(s); see shards.json", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
