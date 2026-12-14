#!/usr/bin/env python3
"""Summarise the player and ranger from a play-server session.

The ranger's trace is deliberately much richer than `rounds.jsonl`: it records
both positions, the player's aim, health, food and item use every two ticks.
This script turns that into the first-order statistics needed for a
player-behaviour benchmark: how much the player moves, how often it reverses,
how settled its aim is, how long it holds a draw, and whether it returns to the
same spots.
"""
import argparse
import json
import math
from collections import defaultdict
from pathlib import Path


def load_jsonl(path):
    if not path.is_file():
        return []
    with path.open() as stream:
        return [json.loads(line) for line in stream if line.strip()]


def distance(a, b):
    return math.dist(a, b)


def angle_between(a, b):
    if not a or not b:
        return 0.0
    la, lb = math.hypot(*a), math.hypot(*b)
    if la < 0.05 or lb < 0.05:
        return 0.0
    cosine = max(-1.0, min(1.0, (a[0] * b[0] + a[1] * b[1]) / (la * lb)))
    return math.degrees(math.acos(cosine))


def player_stats(samples):
    samples = sorted(samples, key=lambda sample: sample["t"])
    moved = 0
    steps = 0
    reversals = 0
    settled = 0
    aim_samples = 0
    draws = []
    draw_start = None
    previous = None
    previous_move = None
    stationary_hits = defaultdict(int)
    revisits = 0
    for sample in samples:
        p = sample["p"]
        pos, yaw, pitch = p[0:3], p[3], p[4]
        using = bool(p[7])
        if previous is not None:
            step = distance(pos, previous["pos"])
            steps += 1
            if step > 0.12:
                moved += 1
                move = (pos[0] - previous["pos"][0], pos[2] - previous["pos"][2])
                if angle_between(move, previous_move) > 60:
                    reversals += 1
                previous_move = move
            else:
                stationary_hits[(round(pos[0] / 1.5), round(pos[2] / 1.5))] += 1
            if abs(yaw - previous["yaw"]) < 3 and abs(pitch - previous["pitch"]) < 3:
                settled += 1
            aim_samples += 1
        if using and draw_start is None:
            draw_start = sample["t"]
        elif not using and draw_start is not None:
            draws.append(sample["t"] - draw_start)
            draw_start = None
        previous = {"pos": pos, "yaw": yaw, "pitch": pitch}
    revisits = sum(1 for count in stationary_hits.values() if count >= 20)
    return {
        "ticks": len(samples),
        "move_fraction": moved / steps if steps else 0.0,
        "reversals": reversals,
        "settled_aim_fraction": settled / aim_samples if aim_samples else 0.0,
        "draws": draws,
        "mean_draw": sum(draws) / len(draws) if draws else 0.0,
        "stationary_spots": revisits,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path, help="tournament/results/play-<stamp>")
    parser.add_argument("--json", action="store_true", help="print machine-readable output")
    args = parser.parse_args()

    rounds = load_jsonl(args.run / "rounds.jsonl")
    traces = load_jsonl(args.run / "trace.jsonl")
    by_round = defaultdict(list)
    for sample in traces:
        by_round[sample["round"]].append(sample)

    per_round = {}
    for row in rounds:
        stats = player_stats(by_round.get(row["round"], []))
        per_round[row["round"]] = {
            "profile": row.get("profile", ""),
            "arena": row.get("arena", ""),
            "result": row.get("result", ""),
            "player": stats,
            "ranger": {
                "repeat": row.get("spotRepeat", 0),
                "streak": row.get("spotStreak", 0),
                "punished": row.get("punished", 0),
                "relocations": row.get("relocations", 0),
                "pressure": row.get("pressureTicks", 0),
                "finish": row.get("finishTicks", 0),
                "recover": row.get("recoverTicks", 0),
            },
        }

    draws = [d for value in per_round.values() for d in value["player"]["draws"]]
    total = len(per_round)
    summary = {
        "rounds": total,
        "player_win_rate": sum(1 for r in per_round.values() if r["result"] == "player") / total if total else 0,
        "player_move_fraction": sum(r["player"]["move_fraction"] for r in per_round.values()) / total if total else 0,
        "player_settled_aim": sum(r["player"]["settled_aim_fraction"] for r in per_round.values()) / total if total else 0,
        "player_reversals": sum(r["player"]["reversals"] for r in per_round.values()) / total if total else 0,
        "player_mean_draw": sum(draws) / len(draws) if draws else 0,
        "player_stationary_spots": sum(r["player"]["stationary_spots"] for r in per_round.values()),
        "ranger_repeat": sum(r["ranger"]["repeat"] for r in per_round.values()),
        "ranger_max_streak": max((r["ranger"]["streak"] for r in per_round.values()), default=0),
        "ranger_punished": sum(r["ranger"]["punished"] for r in per_round.values()),
        "ranger_relocations": sum(r["ranger"]["relocations"] for r in per_round.values()),
        "ranger_pressure_ticks": sum(r["ranger"]["pressure"] for r in per_round.values()),
        "ranger_finish_ticks": sum(r["ranger"]["finish"] for r in per_round.values()),
    }

    if args.json:
        print(json.dumps({"summary": summary, "rounds": per_round}, indent=2))
        return

    print(f"run={args.run}")
    print(f"rounds={summary['rounds']} player_wins={summary['player_win_rate']:.0%}")
    print(f"player move fraction={summary['player_move_fraction']:.2f} "
          f"settled aim={summary['player_settled_aim']:.2f} "
          f"direction reversals/round={summary['player_reversals']:.1f} "
          f"mean draw={summary['player_mean_draw']:.1f} ticks")
    print(f"player stationary spots (>=20 samples)={summary['player_stationary_spots']}")
    print(f"ranger repeated peeks={summary['ranger_repeat']} "
          f"longest streak={summary['ranger_max_streak']} "
          f"punished repeats={summary['ranger_punished']} "
          f"relocations={summary['ranger_relocations']}")
    print(f"ranger stance ticks pressure={summary['ranger_pressure_ticks']} "
          f"finish={summary['ranger_finish_ticks']}")


if __name__ == "__main__":
    main()
