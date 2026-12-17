#!/usr/bin/env python3
"""Compare direct opponents on side-swapped rematches, or diagnose movement from traces."""
import argparse
import json
import math
import statistics
from collections import Counter, defaultdict
from pathlib import Path

from analyze_scenarios import cell_stats, load_bouts, score


def trace_report(path, name, rows):
    """Measure changes relative to the spawn to exclude starting on a tower."""
    groups = defaultdict(Counter)
    for row in rows:
        if name not in (row["left"], row["right"]) or row.get("candidate") not in (None, "", name):
            continue
        side = "a" if name == row["left"] else "b"
        action = "maneuver" + side.upper()
        group = row.get("scenario") or row["arena"].split("-")[0]
        stats = groups[group]
        trace = path / f"round-{row['round']:02d}.jsonl"
        if not trace.exists():
            raise SystemExit(f"Missing {trace}: run with traces enabled")
        if not trace.stat().st_size:
            raise SystemExit(f"Empty trace: {trace}")
        contact = row.get("firstContact", -1)
        spawn = row.get("spawnLeft" if side == "a" else "spawnRight")
        first_y = spawn[1] if spawn else None
        previous = 0
        seen = set()
        with trace.open() as stream:
            for line in stream:
                sample = json.loads(line)
                pos = sample[side]
                if first_y is None:
                    first_y = pos[1]
                if sample.get(action) in ("climb", "dodge", "take_post", "guard_post"):
                    seen.add(sample[action])
                if contact >= 0 and pos[1] >= first_y + 3:
                    seen.add("upByContact" if sample["t"] <= contact else "upAfter")
                    if sample["t"] > contact:
                        stats["upShots"] += pos[5] - previous
                previous = pos[5]
        stats.update(seen)
        stats["bouts"] += 1
        stats["noContact"] += contact < 0
        stats["draws"] += row["winner"] == "draw"
    if not groups:
        raise SystemExit(f"No trace bouts for {name}")
    keys = ("bouts", "noContact", "draws", "climb", "upByContact", "upAfter", "upShots", "dodge", "take_post", "guard_post")
    print(f"{name}: bout counts except upShots (post-contact shots ≥3 blocks above start)")
    print(f"{'layout/scenario':22}" + "".join(f"{key:>13}" for key in keys))
    for group, stats in sorted(groups.items()):
        print(f"{group:22}" + "".join(f"{stats[key]:13d}" for key in keys))


def report(label, name, rows, outcomes):
    rows.sort(key=lambda r: r["round"])
    pairs = []
    for a, b in zip(rows[::2], rows[1::2]):
        if (a["arena"] != b["arena"] or a["left"] != b["right"] or a["right"] != b["left"]
                or a["round"] + 1 != b["round"]):
            raise SystemExit(f"Unmatched rematch at {a['round']} in {label}")
        pairs.append((score(a, name) + score(b, name)) / 2)
    if len(rows) % 2:
        raise SystemExit(f"Odd bout count for {label}")
    mean = statistics.mean(pairs)
    interval = "n/a"
    if len(pairs) > 1 and len(set(pairs)) > 1:
        margin = 1.96 * statistics.stdev(pairs) / math.sqrt(len(pairs))
        interval = f"{max(0, mean-margin):.1%}..{min(1, mean+margin):.1%}"
    n = len(rows)
    left_score = statistics.mean(score(r, r["left"]) for r in rows)
    print(f"\n{label}  n={n}  {name} score={mean:.2%}  paired 95% CI={interval}  "
          f"draws={sum(r['winner']=='draw' for r in rows)/n:.1%}  left-side score={left_score:.1%}")
    opponent = next(p for p in (rows[0]["left"], rows[0]["right"]) if p != name)
    keys = ("shots", "arrowDamage", "lateCancels", "chargeLost", "protectedDraws", "readyBlindTicks", "highShots",
            "overlookStarts", "overlookGains", "overlookArrivals", "overlookRouteNodes", "overlookGroundedGain",
            "overlookCommitTicks", "overlookPlannedY", "overlookContactStops", "overlookDangerStops",
            "overlookReplacedStops", "overlookDeadlineStops", "overlookArrivalStops", "flankPredictions", "learnedSwitches",
            "shoulderShots", "slipWalks", "timingChanges", "postSearches", "postStarts", "postArrivals",
            "postAborts", "postHoldTicks", "postShots", "bridgeEscapes", "overwatchShots", "daisShots", "slotShots", "planUs")
    available = {k for r in rows for side in ("Left", "Right") for k in r.get("metrics" + side, {})}
    keys = [k for k in keys if k in available or k in ("shots", "planUs")]
    print(f"{'profile':25}" + "".join(f"{key:>{max(8,len(key)+2)}}" for key in keys))
    for profile in (name, opponent):
        cell = cell_stats(rows, profile)
        means = cell["metrics"]
        means["shots"] = statistics.mean(r["shotsLeft" if r["left"] == profile else "shotsRight"] for r in rows)
        means["planUs"] = cell["plan_us_tick"]
        print(f"{profile:25}" + "".join(f"{means.get(k, 0):{max(8,len(k)+2)}.2f}" for k in keys))
        if outcomes:
            for action, c in sorted(cell["outcomes"].items()):
                count = c["choices"]
                print(f"  {action} n={count} with shot={c['withShot']/count:.1%} "
                      f"dealt={c['dealt']/count:.2f} taken={c['taken']/count:.2f}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--profile", default="merlin")
    parser.add_argument("--terrain", action="store_true", help="split by arena layout")
    parser.add_argument("--outcomes", action="store_true", help="report shots and damage per decision")
    parser.add_argument("--traces", action="store_true", help="instead summarize movement across traced bouts")
    args = parser.parse_args()
    path, rows = load_bouts(args.run)
    if args.traces:
        return trace_report(path, args.profile, rows)
    groups = defaultdict(list)
    for row in rows:
        if row.get("scenario") or args.profile not in (row["left"], row["right"]):
            continue
        opponent = row["right"] if row["left"] == args.profile else row["left"]
        groups[opponent].append(row)
        if args.terrain:
            groups[opponent + " / " + row["arena"].split("-")[0]].append(row)
    if not groups:
        parser.error("no direct matchups for this profile")
    for label, group in sorted(groups.items()):
        report(label, args.profile, group, args.outcomes)


if __name__ == "__main__":
    main()
