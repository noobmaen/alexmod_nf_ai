"""Compare ranger profiles using the runner's two-tick traces (Python 3)."""
import argparse
import json
from collections import Counter, defaultdict
from pathlib import Path


def trace(path):
    """Count interrupted draws and time from the fourth unanswered shot to a reply."""
    sides = ("a", "b")
    stats = {s: Counter() for s in sides}
    unanswered = Counter()
    waiting = {}
    previous = None
    with path.open() as stream:
        for line in stream:
            row = json.loads(line)
            if previous:
                for s, other in (("a", "b"), ("b", "a")):
                    if row[s][5] > previous[s][5]:
                        unanswered[s] = 0
                        if s in waiting:
                            stats[s]["recoveries"] += 1
                            stats[s]["delay"] += row["t"] - waiting.pop(s)
                    elif row[other][5] > previous[other][5]:
                        unanswered[s] += 1
                        if unanswered[s] == 4:
                            stats[s]["stalled"] = 1
                            stats[s]["streaks"] += 1
                            waiting[s] = row["t"]
                    if previous[s][4] and not row[s][4] and previous[s][5] == row[s][5]:
                        stats[s]["cancel"] += 1
            previous = row
    return stats


def ratio(n, d):
    return f"{n / d:.2f}" if d else "-"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--against", help="comma-separated common opponents")
    parser.add_argument("--arena", help="exact map name, e.g. ruins or ruins-2")
    parser.add_argument("--by", choices=("opponent", "arena", "terrain", "opening"))
    args = parser.parse_args()
    if not (args.run / "summary.md").is_file():
        parser.error("No summary.md: the run is incomplete. Check the tournament server log.")
    opponents = args.against.split(",") if args.against else None
    groups = defaultdict(Counter)
    with (args.run / "bouts.jsonl").open() as bouts:
        for line in bouts:
            r = json.loads(line)
            if args.arena and r["arena"] != args.arena:
                continue
            if opponents and not {r["left"], r["right"]}.intersection(opponents):
                continue
            stats = trace(args.run / f"round-{r['round']:02d}.jsonl")
            for key, side, opposite in (("a", "Left", "Right"), ("b", "Right", "Left")):
                name, other = r[side.lower()], r[opposite.lower()]
                if name in ("rush", "cover", "edge") or (opponents and other not in opponents):
                    continue
                arena = r["arena"].split("-")[0]
                terrain = "open" if arena in ("plains", "pit") else "obstructed"
                opening = "blocked" if r.get("blockedStart") else "clear" if "blockedStart" in r else "unknown"
                split = {"arena": arena, "terrain": terrain, "opponent": other, "opening": opening}.get(args.by, "")
                c = groups[name, split]
                c.update(stats[key])
                if "firstContact" in r:
                    c["noContact"] += r["firstContact"] < 0
                    if r["firstContact"] >= 0:
                        c["contacts"] += 1
                        c["first"] += r["firstContact"]
                c.update(games=1, wins=r["winner"] == name, draws=r["winner"] == "draw",
                         dealt=r["damageTo" + opposite], taken=r["damageTo" + side],
                         shots=r["shots" + side], idle=r["idleVisible" + side],
                         hits=r.get("rangerHits" + side, 0),
                         peeks=r.get("peeks" + side, 0), changes=r.get("changes" + side, 0),
                         swaps=r.get("swaps" + side, 0), tries=r.get("tries" + side, 0),
                         exposed=r["visible" + side], ticks=r["ticks"],
                         nanos=r.get("planNanos" + side, 0))
    if not groups:
        parser.error("No ranger bouts matched those filters.")
    print("profile group W L D score% dealt taken meleeHits cancels/shot stalled% recovered% replyTicks idle% planUs/tick noContact firstTick peeks changes swaps tries")
    for (name, split), c in sorted(groups.items()):
        n, w, d = c["games"], c["wins"], c["draws"]
        print(name, split or "all", w, n - w - d, d, ratio(100 * w + 50 * d, n),
              ratio(c["dealt"], n), ratio(c["taken"], n), c["hits"], ratio(c["cancel"], c["shots"]),
              ratio(100 * c["stalled"], n), ratio(100 * c["recoveries"], c["streaks"]),
              ratio(c["delay"], c["recoveries"]), ratio(100 * c["idle"], c["exposed"]),
              ratio(c["nanos"], 1000 * c["ticks"]), c.get("noContact", "-"), ratio(c["first"], c["contacts"]),
              c["peeks"], c["changes"], c["swaps"], c["tries"])


if __name__ == "__main__":
    main()
