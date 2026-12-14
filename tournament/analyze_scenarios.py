#!/usr/bin/env python3
"""Per-scenario candidate comparison for a headless tournament run.

Draws count as half a win. The difference against a reference candidate is
reported with an approximate z score, treating bouts as independent. The
candidates do not play each other; they play the same scenario opponents, so
the comparison is a common-opponent comparison.
"""
import argparse
import json
import math
from collections import defaultdict
from pathlib import Path


def load_bouts(path):
    if (path / "aggregated" / "bouts.jsonl").is_file():
        path = path / "aggregated"
    bouts = []
    with (path / "bouts.jsonl").open() as stream:
        for line in stream:
            if line.strip():
                bouts.append(json.loads(line))
    return path, bouts


def cell_stats(rows, candidate):
    n = len(rows)
    if n == 0:
        return {"n": 0, "w": 0, "d": 0, "l": 0, "score": 0.0, "var": 0.0, "ticks": 0.0}
    x = [1.0 if r["winner"] == candidate else 0.5 if r["winner"] == "draw" else 0.0 for r in rows]
    mean = sum(x) / n
    variance = sum((v - mean) ** 2 for v in x) / max(1, n - 1)
    return {
        "n": n,
        "w": sum(1 for r in rows if r["winner"] == candidate),
        "d": sum(1 for r in rows if r["winner"] == "draw"),
        "l": sum(1 for r in rows if r["winner"] not in (candidate, "draw")),
        "score": mean,
        "var": variance,
        "ticks": sum(r["ticks"] for r in rows) / n,
    }


def zscore(a, b):
    if a["n"] == 0 or b["n"] == 0:
        return 0.0
    diff = a["score"] - b["score"]
    se = math.sqrt(a["var"] / a["n"] + b["var"] / b["n"])
    return diff / se if se > 0 else 0.0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--reference", default="edge_rotate_bound")
    parser.add_argument("--json", action="store_true")
    args = parser.parse_args()
    path, bouts = load_bouts(args.run)
    rows = [r for r in bouts if r.get("scenario") and r.get("candidate")]
    if not rows:
        raise SystemExit(f"no scenario bouts in {path}")
    grouped = defaultdict(list)
    for row in rows:
        grouped[(row["scenario"], row["candidate"])].append(row)
    candidates = sorted({r["candidate"] for r in rows})
    scenarios = sorted({r["scenario"] for r in rows})
    reference = args.reference if args.reference in candidates else candidates[0]

    table = {}
    for scenario in scenarios:
        table[scenario] = {}
        for candidate in candidates:
            table[scenario][candidate] = cell_stats(grouped[(scenario, candidate)], candidate)

    overall = {c: cell_stats([r for r in rows if r["candidate"] == c], c) for c in candidates}

    if args.json:
        print(json.dumps({
            "path": str(path), "reference": reference,
            "overall": overall, "scenarios": table,
        }, indent=2))
        return

    print(f"run={path} reference={reference}")
    print(f"{'scenario':22}" + "".join(f"{c.replace('edge_rotate_', ''):>13}" for c in candidates))
    for scenario in scenarios:
        line = f"{scenario:22}"
        for candidate in candidates:
            cell = table[scenario][candidate]
            line += f"{100 * cell['score']:12.1f}%"
        print(line)
    print()
    print(f"{'candidate':22}{'score':>8}{'n':>6}{'diff vs ref':>13}{'z':>8}")
    for candidate in candidates:
        cell = overall[candidate]
        ref = overall[reference]
        diff = 100 * (cell["score"] - ref["score"])
        print(f"{candidate:22}{100 * cell['score']:7.1f}%{cell['n']:6d}{diff:+12.2f}pp{zscore(cell, ref):+8.2f}")
    print()
    print(f"## Differences vs {reference} by scenario")
    for scenario in scenarios:
        ref = table[scenario][reference]
        parts = []
        for candidate in candidates:
            if candidate == reference:
                continue
            cell = table[scenario][candidate]
            parts.append(f"{candidate.replace('edge_rotate_', '')} "
                         f"{100 * (cell['score'] - ref['score']):+.1f}pp (z={zscore(cell, ref):+.2f})")
        print(f"{scenario:22} " + "; ".join(parts))


if __name__ == "__main__":
    main()
