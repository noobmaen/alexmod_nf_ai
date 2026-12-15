#!/usr/bin/env python3
"""Compare melee raider opponents against rangers using tournament traces.

Usage: python3 tournament/analyze_raider.py RUN [RUN ...]

Shows raider win rate per scenario and trace-derived approach metrics:
first-hit tick, melee hit distance from the two-tick positions, hits per
bout, and the last two seconds before first contact (speed and sharp turns).
"""
import json
import math
import statistics
import sys
from collections import defaultdict
from pathlib import Path


def percentile(values, fraction):
    if not values:
        return None
    ordered = sorted(values)
    return ordered[min(len(ordered) - 1, int(fraction * len(ordered)))]


def trace_metrics(path, side, other):
    samples = [json.loads(line) for line in path.open() if line.strip()]
    first_hit = None
    previous = None
    for index, row in enumerate(samples):
        if previous is not None and row[other][3] < previous[other][3] - 0.05:
            first_hit = index
            break
        previous = row
    hit_gaps = []
    previous = None
    for row in samples:
        if previous is not None and row[other][3] < previous[other][3] - 0.05:
            hit_gaps.append(math.hypot(row[side][0] - row[other][0], row[side][2] - row[other][2]))
        previous = row
    if first_hit is None:
        return {"hitTick": None, "gaps": hit_gaps, "speed": None, "turns": None}
    samples = samples[:first_hit + 1]
    window = samples[-column_window(samples):]
    speed = []
    turns = 0
    last_direction = None
    for previous, row in zip(window, window[1:]):
        dt = max(1, row["t"] - previous["t"])
        dx = row[side][0] - previous[side][0]
        dz = row[side][2] - previous[side][2]
        step = math.hypot(dx, dz)
        speed.append(step / dt)
        if step > 0.04:
            direction = (dx / step, dz / step)
            if last_direction is not None:
                dot = max(-1.0, min(1.0, direction[0] * last_direction[0] + direction[1] * last_direction[1]))
                if math.degrees(math.acos(dot)) > 80:
                    turns += 1
            last_direction = direction
    return {
        "hitTick": samples[-1]["t"],
        "gaps": hit_gaps,
        "speed": statistics.mean(speed) if speed else 0.0,
        "turns": turns,
    }


def column_window(samples):
    if len(samples) < 2:
        return len(samples)
    end = samples[-1]["t"]
    return sum(1 for row in samples if row["t"] >= end - 120)


def summarize(run):
    rows = [json.loads(line) for line in (run / "bouts.jsonl").open() if line.strip()]
    groups = defaultdict(list)
    for row in rows:
        side = "a" if row["left"] in ("raider", "shadow") else "b" if row["right"] in ("raider", "shadow") else None
        if side is None:
            continue
        profile = row["left"] if side == "a" else row["right"]
        other = "b" if side == "a" else "a"
        candidate = row["right"] if side == "a" else row["left"]
        trace = run / f"round-{row['round']:02d}.jsonl"
        metrics = trace_metrics(trace, side, other) if trace.is_file() else {"hitTick": None, "gaps": [], "speed": None, "turns": None}
        groups[(row["scenario"], profile, candidate)].append((row, metrics))
    return groups


def summarize_groups(groups, title):
    print(title)
    print(f"{'opponent':16} {'raider':7} {'bouts':>5} {'W':>4} {'D':>3} {'L':>4} {'score%':>7}"
          f" {'hit%':>6} {'first':>7} {'gap50':>6} {'gap90':>6} {'hits':>5}"
          f" {'speed':>6} {'turns':>6}")
    combined = defaultdict(list)
    for key, values in sorted(groups.items()):
        scenario, profile, candidate = key
        combined[(profile, candidate)].extend(values)
        print_row(f"{scenario}/{candidate.replace('edge_rotate_', '')}", profile, values)
    print()
    print("All scenarios:")
    for (profile, candidate), values in sorted(combined.items()):
        print_row(f"{candidate.replace('edge_rotate_', '')}/{profile}", profile, values)
    print()


def print_row(label, profile, values):
    n = len(values)
    wins = sum(row["winner"] == profile for row, _ in values)
    draws = sum(row["winner"] == "draw" for row, _ in values)
    score = 100 * (wins + 0.5 * draws) / n
    hit_rows = [m for _, m in values if m["hitTick"] is not None]
    gaps = [gap for _, m in values for gap in m["gaps"]]
    gap50 = percentile(gaps, 0.5)
    gap90 = percentile(gaps, 0.9)
    hits = statistics.mean(len(m["gaps"]) for _, m in values) if values else 0
    first = statistics.mean(m["hitTick"] for m in hit_rows) if hit_rows else None
    speed = statistics.mean(m["speed"] for m in hit_rows if m["speed"] is not None) if hit_rows else None
    turns = statistics.mean(m["turns"] for m in hit_rows if m["turns"] is not None) if hit_rows else None
    def fmt(value, digits=2, suffix=""):
        return "-" if value is None else f"{value:.{digits}f}{suffix}"
    print(f"{label:16} {profile:7} {n:5d} {wins:4d} {draws:3d} {n - wins - draws:4d} {score:7.1f}"
          f" {100 * len(hit_rows) / n:6.1f} {fmt(first, 1):>7} {fmt(gap50):>6} {fmt(gap90):>6}"
          f" {hits:5.1f} {fmt(speed, 3):>6} {fmt(turns, 1):>6}")


def main():
    if len(sys.argv) < 2:
        raise SystemExit(__doc__)
    for arg in sys.argv[1:]:
        run = Path(arg)
        if not (run / "bouts.jsonl").is_file():
            raise SystemExit(f"No bouts.jsonl in {run}")
        summarize_groups(summarize(run), f"\nrun={run}")


if __name__ == "__main__":
    main()
