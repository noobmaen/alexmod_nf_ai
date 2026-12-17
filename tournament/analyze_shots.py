#!/usr/bin/env python3
"""Diagnose projectile outcomes from trace-only shots.jsonl and position traces.

Each shot record is matched by run/round/side, projectile UUID and side id.
Observer telemetry may include target positions after sight is lost; the AI
never reads shots.jsonl or plan.jsonl.
"""
import argparse
import json
import math
import statistics
from collections import Counter, defaultdict
from pathlib import Path


def load(path):
    name = "aggregated" if (path / "aggregated" / "bouts.jsonl").is_file() else ""
    path = path / name if name else path
    bouts = [json.loads(line) for line in (path / "bouts.jsonl").open() if line.strip()]
    shots_path = path / "shots.jsonl"
    shots = [json.loads(line) for line in shots_path.open() if line.strip()] if shots_path.is_file() else []
    return path, bouts, shots


def median(values):
    return statistics.median(values) if values else float("nan")


def percentile(values, fraction):
    if not values:
        return float("nan")
    ordered = sorted(values)
    index = min(len(ordered) - 1, max(0, math.ceil(fraction * len(ordered)) - 1))
    return ordered[index]


def layout(shot, bouts_by_round):
    bout = bouts_by_round.get(shot["round"], {})
    return bout.get("scenario") or bout.get("arena", "?").split("-")[0]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--profile")
    parser.add_argument("--terrain", action="store_true", help="split by arena layout or scenario")
    parser.add_argument("--json", action="store_true")
    args = parser.parse_args()
    path, bouts, shots = load(args.run)
    if not shots:
        raise SystemExit(f"No shots.jsonl in {path}; run with traces enabled")
    by_round = {row["round"]: row for row in bouts}
    selected = [s for s in shots if not args.profile or s.get("profile") == args.profile]
    bouts_by_profile = defaultdict(list)
    for shot in selected:
        bout = by_round.get(shot["round"])
        if bout:
            bouts_by_profile[(shot["profile"], layout(shot, by_round))].append(bout)

    def summarize(shots):
        n = len(shots)
        outcomes = Counter(s.get("outcome", "?") for s in shots)
        aim = Counter(s.get("aimSample", "?") for s in shots)
        hits = [s for s in shots if s.get("outcome") == "entity" and s.get("damage", 0) > 0]
        closest = [s["closest"] for s in shots if s.get("closest", -1) >= 0]
        closest_box = [s["closestBox"] for s in shots if s.get("closestBox", -1) >= 0]
        flight = [s["expectedFlight"] for s in shots if s.get("expectedFlight")]
        return {
            "shots": n,
            "damage": sum(s.get("damage", 0) for s in shots),
            "hits": len(hits),
            "hit_rate": len(hits) / n if n else 0,
            "outcomes": dict(outcomes),
            "aim": dict(aim),
            "closest_median": median(closest),
            "closest_p10": percentile(closest, 0.1),
            "closest_box_median": median(closest_box),
            "expected_flight_median": median(flight),
        }

    def print_row(label, summary):
        outcomes = summary["outcomes"]
        n = max(1, summary["shots"])
        print(f"{label:28}{summary['shots']:8d}{summary['damage']:9.2f}"
              f"{summary['hit_rate']:8.1%}"
              f"{outcomes.get('block', 0) / n:8.1%}"
              f"{outcomes.get('entity', 0) / n:8.1%}"
              f"{outcomes.get('expired', 0) / n:8.1%}"
              f"{outcomes.get('bout_end', 0) / n:8.1%}"
              f"{summary['closest_median']:8.2f}"
              f"{summary['closest_p10']:8.2f}"
              f"{summary['expected_flight_median']:8.2f}")

    print(f"run={path} shots={len(selected)}")
    print(f"{'layout/profile':28}{'shots':>8}{'damage':>9}{'hit%':>8}{'block%':>8}"
          f"{'entity%':>8}{'expire%':>8}{'end%':>8}{'closest':>8}{'p10box':>8}{'flight':>8}")
    groups = defaultdict(list)
    for shot in selected:
        groups[layout(shot, by_round)].append(shot)
    for key in sorted(groups):
        print_row(key, summarize(groups[key]))
    print_row("ALL", summarize(selected))
    print()
    profile_groups = defaultdict(list)
    for shot in selected:
        profile_groups[shot.get("profile", "?")].append(shot)
    for profile in sorted(profile_groups):
        data = summarize(profile_groups[profile])
        print(f"{profile}: shots={data['shots']} damage={data['damage']:.2f} "
              f"hit={data['hit_rate']:.1%} outcomes={data['outcomes']} aim={data['aim']}")
    if args.json:
        print(json.dumps({key: summarize(rows) for key, rows in groups.items()}, indent=2))


if __name__ == "__main__":
    main()
