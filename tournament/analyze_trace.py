#!/usr/bin/env python3
"""Trace diagnostics for Merlin movement, damage timing and shot outcomes."""
import argparse
import json
import math
import statistics
from collections import Counter, defaultdict
from pathlib import Path


def load(run):
    path = run / "aggregated" if (run / "aggregated" / "bouts.jsonl").is_file() else run
    bouts = [json.loads(line) for line in (path / "bouts.jsonl").open() if line.strip()]
    shots_path = path / "shots.jsonl"
    shots = [json.loads(line) for line in shots_path.open() if line.strip()] if shots_path.is_file() else []
    return path, bouts, shots


def layout(row):
    return row.get("scenario") or row["arena"].split("-")[0]


def side_key(side):
    return "a" if side == "left" else "b"


def trace_rows(path, round_id):
    trace = path / f"round-{round_id:02d}.jsonl"
    if not trace.is_file():
        return []
    return [json.loads(line) for line in trace.open() if line.strip()]


def median(values):
    return statistics.median(values) if values else float("nan")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--profile", default="merlin")
    parser.add_argument("--json", action="store_true")
    args = parser.parse_args()
    path, bouts, shots = load(args.run)
    shots_by_round_side = defaultdict(list)
    for shot in shots:
        shots_by_round_side[(shot["round"], shot["side"])].append(shot)

    groups = defaultdict(lambda: defaultdict(list))
    for bout in bouts:
        name = bout["left"]
        side = "left" if name == args.profile else "right" if bout["right"] == args.profile else None
        if side is None:
            continue
        other = bout["right"] if side == "left" else bout["left"]
        key = layout(bout)
        rows = trace_rows(path, bout["round"])
        own = side_key(side)
        opp = "b" if own == "a" else "a"
        own_shots = sorted(shots_by_round_side.get((bout["round"], side), []), key=lambda s: s["launchTick"])
        opp_shots = sorted(shots_by_round_side.get((bout["round"], "right" if side == "left" else "left"), []),
                           key=lambda s: s["launchTick"])

        # Trace-derived maneuver runs, exposure and health.
        dodge_runs = []
        dodge_start = None
        climb_runs = []
        climb_start = None
        exposed_after_climb = []
        damage_after_climb = []
        samples = []
        previous_health = None
        first_damage_tick = -1
        previous_t = 0
        for row in rows:
            own_state = row[own]
            x, y, z, health, bow, own_shot_count = own_state
            maneuver = row.get("maneuver" + own.upper())
            exposed = row.get("exposure" + own.upper(), 0)
            samples.append(row)
            if maneuver == "dodge":
                if dodge_start is None:
                    dodge_start = row["t"]
            else:
                if dodge_start is not None:
                    dodge_runs.append((dodge_start, previous_t))
                    dodge_start = None
            if maneuver == "climb":
                if climb_start is None:
                    climb_start = row["t"]
            elif climb_start is not None:
                climb_runs.append((climb_start, previous_t))
                climb_start = None
            previous_t = row["t"]
            if previous_health is not None and health < previous_health - 0.01:
                if first_damage_tick < 0:
                    first_damage_tick = row["t"]
                if climb_runs and row["t"] - climb_runs[-1][1] <= 60:
                    damage_after_climb.append(row["t"] - climb_runs[-1][1])
            previous_health = health
        if dodge_start is not None:
            dodge_runs.append((dodge_start, previous_t))
        if climb_start is not None:
            climb_runs.append((climb_start, previous_t))
        for start, end in climb_runs:
            after = [r for r in rows if end < r["t"] <= end + 40]
            if after:
                exposed_after_climb.append(sum(1 for r in after
                                               if r.get("exposure" + own.upper(), 0) > 0) / len(after))

        # Return fire after a dodge.
        return_delays = []
        for start, end in dodge_runs:
            nxt = next((s for s in own_shots if s["launchTick"] > end), None)
            if nxt is not None:
                return_delays.append(nxt["launchTick"] - end)
        stats = groups[key]
        stats["bouts"].append(1)
        stats["winner"].append(0.5 if bout["winner"] == "draw" else float(bout["winner"] == args.profile))
        if bout.get("firstContact", -1) >= 0:
            stats["firstContact"].append(bout["firstContact"])
        else:
            stats["noContact"].append(1)
        for tag, own_list in (("own", own_shots), ("opp", opp_shots)):
            first_dmg = [s["impactTick"] for s in own_list
                         if s.get("damage", 0) > 0 and s.get("impactTick", -1) >= 0]
            if tag == "own":
                stats[tag + "DamageTick"].append(min(first_dmg) if first_dmg else first_damage_tick)
            else:
                opp_health = [[r[opp][3], r["t"]] for r in rows]
                opp_first = -1
                prev = None
                for h, t in opp_health:
                    if prev is not None and h < prev - 0.01 and opp_first < 0:
                        opp_first = t
                    prev = h
                stats[tag + "DamageTick"].append(min(first_dmg) if first_dmg else opp_first)
            stats[tag + "Shots"].append(len(own_list))
            stats[tag + "Damage"].append(sum(s.get("damage", 0) for s in own_list))
            for shot in own_list:
                delta = shot.get("launch", [0, 0, 0])[1] - shot.get("targetLaunch", [0, 0, 0])[1]
                bucket = "above" if delta >= 2 else "below" if delta <= -2 else "level"
                stats[tag + "Elev_" + bucket].append(1)
                if shot.get("outcome") == "entity" and shot.get("damage", 0) > 0:
                    stats[tag + "ElevHit_" + bucket].append(1)
                if shot.get("outcome") == "block":
                    stats[tag + "Blocked_" + bucket].append(1)
        stats["dodgeRuns"].append(len(dodge_runs))
        stats["returnFire"].extend(return_delays)
        stats["climbRuns"].append(len(climb_runs))
        stats["exposedAfterClimb"].extend(exposed_after_climb)
        stats["damageAfterClimb"].extend(damage_after_climb)
        # health loss timing from trace fallback
        if own_shots:
            stats["shotOutcomes"].extend(s.get("outcome", "?") for s in own_shots)

    print(f"run={path} profile={args.profile}")
    header = ("layout", "n", "score", "firstDamage", "oppFirst", "returnFire", "shots", "oppShots",
              "above", "aboveHit", "blocked", "climb", "expAfterClimb", "dmgAfterClimb")
    print(" ".join(f"{h:>14}" for h in header))
    for key in sorted(groups):
        s = groups[key]
        n = len(s["bouts"])
        fmt = lambda name: median([v for v in s[name] if v is not None])
        own_d = [v for v in s["ownDamageTick"] if v >= 0]
        opp_d = [v for v in s["oppDamageTick"] if v >= 0]
        above = len(s["ownElev_above"])
        above_hit = len(s["ownElevHit_above"])
        blocked = sum(s["ownBlocked_above"] + s["ownBlocked_level"] + s["ownBlocked_below"])
        values = [
            n,
            f"{statistics.mean(s['winner']):.1%}",
            f"{median(own_d):.1f}" if own_d else "-",
            f"{median(opp_d):.1f}" if opp_d else "-",
            f"{median(s['returnFire']):.1f}" if s["returnFire"] else "-",
            f"{statistics.mean(s['ownShots']):.1f}",
            f"{statistics.mean(s['oppShots']):.1f}",
            above,
            f"{above_hit / above:.1%}" if above else "-",
            blocked,
            f"{statistics.mean(s['climbRuns']):.2f}",
            f"{statistics.mean(s['exposedAfterClimb']):.2f}" if s["exposedAfterClimb"] else "-",
            f"{median(s['damageAfterClimb']):.1f}" if s["damageAfterClimb"] else "-",
        ]
        print(f"{key:20}" + " ".join(f"{str(v):>14}" for v in values))
    if args.json:
        print(json.dumps({k: {kk: vv for kk, vv in v.items()} for k, v in groups.items()}, indent=2))


if __name__ == "__main__":
    main()
