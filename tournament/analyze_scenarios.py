#!/usr/bin/env python3
"""Per-scenario candidate comparison for a headless tournament run.

Draws count as half a win. The difference against a reference candidate is
reported with an approximate z score, treating bouts as independent. The
candidates do not play each other; they play the same scenario opponents, so
the comparison is a common-opponent comparison.

Use --paired with matched schedules to estimate uncertainty across rematches
on the tested maps. This does not measure generalisation to other opponents.
"""
import argparse
import json
import math
import re
import statistics
from collections import Counter, defaultdict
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


def score(row, profile=None):
    if row["winner"] == "draw":
        return 0.5
    return float(row["winner"] == (profile or row["candidate"]))


def cell_stats(rows, candidate):
    n = len(rows)
    if n == 0:
        return {"n": 0, "w": 0, "d": 0, "l": 0, "score": 0.0, "var": 0.0, "ticks": 0.0,
                "metrics": {}, "plan_us_tick": 0.0, "no_contact": 0}
    x = [score(r, candidate) for r in rows]
    mean = sum(x) / n
    variance = sum((v - mean) ** 2 for v in x) / max(1, n - 1)
    sides = ["Left" if r["left"] == candidate else "Right" for r in rows]
    metrics = [r.get("metrics" + side, {}) for r, side in zip(rows, sides)]
    averages = {key: sum(m.get(key, 0) for m in metrics) / n
                for key in sorted({k for m in metrics for k, v in m.items() if isinstance(v, (int, float))})}
    outcomes = defaultdict(Counter)
    for m in metrics:
        for action, totals in m.get("outcomes", {}).items():
            outcomes[action].update(totals)
    micros = sum(r.get("planNanos" + side, 0) for r, side in zip(rows, sides)) / 1000
    return {
        "n": n,
        "w": sum(1 for r in rows if r["winner"] == candidate),
        "d": sum(1 for r in rows if r["winner"] == "draw"),
        "l": sum(1 for r in rows if r["winner"] not in (candidate, "draw")),
        "score": mean,
        "var": variance,
        "ticks": sum(r["ticks"] for r in rows) / n,
        "score_left": statistics.mean(v for r, v in zip(rows, x) if r["left"] == candidate)
                      if "Left" in sides else None,
        "score_right": statistics.mean(v for r, v in zip(rows, x) if r["right"] == candidate)
                       if "Right" in sides else None,
        "metrics": averages,
        "outcomes": outcomes,
        "plan_us_tick": micros / max(1, sum(r["ticks"] for r in rows)),
        "no_contact": sum(r.get("firstContact", 0) < 0 for r in rows),
    }


def zscore(a, b):
    if a["n"] == 0 or b["n"] == 0:
        return 0.0
    diff = a["score"] - b["score"]
    se = math.sqrt(a["var"] / a["n"] + b["var"] / b["n"])
    return diff / se if se > 0 else 0.0


def paired_comparison(grouped, scenarios, candidate, reference):
    """Keep both spawn sides together and the scenario weights fixed."""
    differences = []
    variance = 0.0
    for scenario in scenarios:
        def schedule(profile):
            rows = sorted(grouped[scenario, profile], key=lambda r: r["round"])
            return [(r["arena"], r["left"] == profile, score(r)) for r in rows]

        a, b = schedule(candidate), schedule(reference)
        if (len(a) != len(b) or len(a) < 4 or len(a) % 2
                or any(x[:2] != y[:2] for x, y in zip(a, b))
                or any(x[0] != y[0] or x[1] == y[1] for x, y in zip(a[::2], a[1::2]))):
            raise SystemExit(f"{scenario}: need matching maps and complete opposite-side pairs for {candidate} and {reference}")
        delta = [x[2] - y[2] for x, y in zip(a, b)]
        pairs = [(x + y) / 2 for x, y in zip(delta[::2], delta[1::2])]
        variance += len(pairs) * statistics.variance(pairs)
        differences.extend(pairs)
    mean = statistics.mean(differences)
    margin = 1.96 * math.sqrt(variance) / len(differences)
    return {"pairs": len(differences), "delta": mean,
            "ci95": [mean - margin, mean + margin] if margin > 0 else None}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--reference", default="edge_rotate_bound")
    parser.add_argument("--paired", action="store_true", help="compare matched opposite-side rematches")
    parser.add_argument("--platforms", action="store_true", help="group results by starting spawn platform")
    parser.add_argument("--scenarios", help="restrict to a comma-separated scenario list")
    parser.add_argument("--json", action="store_true")
    args = parser.parse_args()
    path, bouts = load_bouts(args.run)
    rows = [r for r in bouts if r.get("scenario") and r.get("candidate")]
    if args.scenarios:
        selected = {name.strip() for name in args.scenarios.split(",")}
        missing = selected - {r["scenario"] for r in rows}
        if missing:
            parser.error("unknown scenarios: " + ", ".join(sorted(missing)))
        rows = [r for r in rows if r["scenario"] in selected]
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
    if args.paired:
        for candidate in candidates:
            if candidate != reference:
                overall[candidate]["paired"] = paired_comparison(grouped, scenarios, candidate, reference)
                for scenario in scenarios:
                    table[scenario][candidate]["paired"] = paired_comparison(grouped, [scenario], candidate, reference)

    platform_table = None
    if args.platforms:
        platform_table = {}
        for candidate in candidates:
            groups = defaultdict(list)
            for row in rows:
                if row["candidate"] != candidate:
                    continue
                field = "platformLeft" if row["left"] == candidate else "platformRight"
                label = row.get(field)
                if label:
                    groups[label].append(row)
            platform_table[candidate] = {
                label: cell_stats(group, candidate) for label, group in sorted(groups.items())
            }

    if args.json:
        report = {
            "path": str(path), "reference": reference,
            "overall": overall, "scenarios": table,
        }
        if platform_table is not None:
            report["platforms"] = platform_table
        print(json.dumps(report, indent=2))
        return

    print(f"run={path} reference={reference}")
    width = max(24, max(map(len, candidates)) + 1)
    label_width = max(13, 1 + max(len(c.removeprefix("edge_rotate_")) for c in candidates))
    print(f"{'scenario':22}" + "".join(f"{c.removeprefix('edge_rotate_'):>{label_width}}" for c in candidates))
    for scenario in scenarios:
        line = f"{scenario:22}"
        for candidate in candidates:
            cell = table[scenario][candidate]
            line += f"{100 * cell['score']:{label_width - 1}.1f}%"
        print(line)
    print()
    uncertainty = "   paired 95% CI (pp)" if args.paired else ""
    print(f"{'candidate':{width}}{'score':>8}{'n':>6}{'diff vs ref':>13}{uncertainty}")
    for candidate in candidates:
        cell = overall[candidate]
        ref = overall[reference]
        diff = 100 * (cell["score"] - ref["score"])
        print(f"{candidate:{width}}{100 * cell['score']:7.1f}%{cell['n']:6d}{diff:+12.2f}pp"
              + uncertainty_text(cell, ref, args.paired))
    print()
    if any(cell["metrics"] for cell in overall.values()):
        print("## Candidate means per bout (drought in ticks, planning in us/tick, noContact is a count)")
        print(f"{'candidate':{width}}" + "".join(f"{key:>10}" for key in
              ("escapes", "contactHP", "laneMoves", "repeatHit", "leadShots", "drought", "healedOpp",
               "apShots", "plan", "noContact")))
        for candidate, cell in overall.items():
            m = cell["metrics"]
            values = [m.get(k, 0) for k in ("escapes", "contactDamage", "laneChanges", "repeatedLaneHits",
                                            "leadShots", "longestLeadDrought", "recoveredDuringLead", "apertureShots")]
            print(f"{candidate:{width}}" + "".join(f"{v:10.2f}" for v in values)
                  + f"{cell['plan_us_tick']:10.1f}{cell['no_contact']:10d}")
        print()
    if any("slipWalks" in cell["metrics"] for cell in overall.values()):
        print("## Movement per bout (vaults included in walks)")
        keys = ("slipWalks", "slipSprints", "slipVaults", "jumpPeeks", "jumpShots")
        print(f"{'candidate':{width}}" + "".join(f"{key:>13}" for key in keys))
        for candidate, cell in overall.items():
            print(f"{candidate:{width}}" + "".join(f"{cell['metrics'].get(k, 0):13.2f}" for k in keys))
        print()
    if any("swordSwitches" in cell["metrics"] for cell in overall.values()):
        print("## Mixed combat per bout (damage in HP)")
        keys = ("swordDamage", "arrowDamage", "swordSwitches", "quickReturns", "commits",
                "connected", "disengages", "pursuitTicks", "pursuitRoutes", "pursuitFailures")
        print(f"{'candidate':{width}}" + "".join(f"{key:>{len(key) + 2}}" for key in keys))
        for candidate, cell in overall.items():
            print(f"{candidate:{width}}" + "".join(f"{cell['metrics'].get(k, 0):{len(k) + 2}.2f}" for k in keys))
        print()
    if any(cell["metrics"].get("forecasts") for cell in overall.values()):
        print("## Merlin planning per bout")
        keys = ("forecasts", "alternatives", "decisions", "interceptChoices", "pursuitVetoes",
                "relocations", "routeRejects", "reactionSamples", "mealDeferrals", "partialSightTicks")
        print(f"{'candidate':{width}}" + "".join(f"{key:>{len(key) + 2}}" for key in keys))
        for candidate, cell in overall.items():
            print(f"{candidate:{width}}" + "".join(f"{cell['metrics'].get(k, 0):{len(k) + 2}.2f}" for k in keys))
        print()
    if any("exposedSamples" in cell["metrics"] for cell in overall.values()):
        print("## Positioning (two-tick samples, idle and clipped as shares of exposed samples)")
        print(f"{'candidate':{width}}{'exposed/bout':>14}{'idle':>10}{'clipped':>10}{'steps/bout':>13}{'adjust/bout':>13}")
        for candidate, cell in overall.items():
            m = cell["metrics"]
            n = m.get("exposedSamples", 0)
            idle = m.get("idleExposedSamples", 0) / n if n else 0
            clipped = m.get("clippedSamples", 0) / n if n else 0
            print(f"{candidate:{width}}{n:14.2f}{idle:10.1%}{clipped:10.1%}"
                  f"{m.get('drawSteps', 0):13.2f}{m.get('coverCorrections', 0):13.2f}")
        print()
    if any("chargeLost" in cell["metrics"] for cell in overall.values()):
        print("## Candidate score by side (L/R), including draws at half credit")
        print(f"{'scenario':22}" + "".join(f"{c.removeprefix('edge_rotate_'):>{max(16,label_width)}}" for c in candidates))
        for scenario in scenarios:
            line = f"{scenario:22}"
            for candidate in candidates:
                cell = table[scenario][candidate]
                sides = [cell.get(k) for k in ("score_left", "score_right")]
                scores = "/".join(f"{s:.1%}" if s is not None else "-" for s in sides)
                line += f"{scores:>{max(16,label_width)}}"
            print(line)
        print()
        print("## Draws and terrain per bout (samples every two ticks)")
        keys = ("lateCancels", "chargeLost", "readyBlindTicks", "highSamples", "aboveSamples",
                "highShots", "climbs", "falls", "bridgeCrossings", "overlookStarts", "overlookGains", "overlookArrivals",
                "overlookRouteNodes", "overlookGroundedGain", "overlookCommitTicks", "overlookPlannedY",
                "overlookContactStops", "overlookDangerStops", "overlookReplacedStops", "overlookDeadlineStops", "overlookArrivalStops")
        print(f"{'candidate':{width}}" + "".join(f"{key:>{len(key) + 2}}" for key in keys))
        for candidate, cell in overall.items():
            print(f"{candidate:{width}}" + "".join(f"{cell['metrics'].get(k, 0):{len(k) + 2}.2f}" for k in keys))
        print()
    if any(cell["metrics"].get("postSearches") or cell["metrics"].get("slotShots")
           or cell["metrics"].get("overwatchSamples") for cell in overall.values()):
        print("## Strongpoints per bout (holds include pre-contact guard ticks)")
        keys = ("postSearches", "postStarts", "postArrivals", "postAborts", "postHoldTicks", "postShots",
                "bridgeEscapes", "overwatchSamples", "overwatchShots", "daisSamples", "daisShots", "slotShots")
        print(f"{'candidate':{width}}" + "".join(f"{key:>{len(key) + 2}}" for key in keys))
        for candidate, cell in overall.items():
            print(f"{candidate:{width}}" + "".join(f"{cell['metrics'].get(k, 0):{len(k) + 2}.2f}" for k in keys))
        print()
    if any(cell["metrics"].get("surveyAttempts") or cell["metrics"].get("combatAttempts")
           for cell in overall.values()):
        print("## Search cost per bout (survey and combat; nanos are per search attempt)")
        keys = ("surveyAttempts", "surveySearchCalls", "surveyNodes", "surveyRays", "surveyRefusals",
                "surveyPathStarts", "surveySearchNanos", "combatAttempts", "combatSearchCalls",
                "combatNodes", "combatRays", "combatRefusals", "combatPathStarts", "combatSearchNanos")
        print(f"{'candidate':{width}}" + "".join(f"{key:>{max(10, len(key) + 2)}}" for key in keys))
        for candidate, cell in overall.items():
            m = cell["metrics"]
            values = []
            for key in keys:
                value = m.get(key, 0)
                if key.endswith("SearchNanos"):
                    attempts = m.get(key.replace("SearchNanos", "Attempts"), 0)
                    value = value / max(1, attempts) / 1000
                values.append(f"{value:>{max(10, len(key) + 2)}.1f}")
            print(f"{candidate:{width}}" + "".join(values))
        print()
    if any(cell.get("outcomes") for cell in overall.values()):
        print("## Outcomes per decision (until next choice or 60 ticks)")
        print(f"{'candidate':{width}}{'action':>16}{'n':>8}{'with shot':>12}{'dealt':>10}{'taken':>10}")
        for candidate, cell in overall.items():
            for action, totals in sorted(cell.get("outcomes", {}).items()):
                count = totals["choices"]
                print(f"{candidate:{width}}{action:>16}{count:8d}{totals['withShot']/count:12.1%}"
                      f"{totals['dealt']/count:10.2f}{totals['taken']/count:10.2f}")
        print()
    if platform_table is not None:
        print()
        print("## Score by starting spawn platform")
        labels = sorted({label for by_candidate in platform_table.values() for label in by_candidate})
        width = max([len(text) for text in labels] + [8])
        print(f"{'platform':{width}}" + "".join(f"{c.replace('edge_rotate_', ''):>14}" for c in candidates))
        for label in labels:
            line = f"{label:{width}}"
            for candidate in candidates:
                cell = platform_table[candidate].get(label)
                line += f"{100 * cell['score']:13.1f}%" if cell and cell["n"] else f"{'-':>14}"
            print(line)
        traits = ("shape", "size", "rise", "rail", "overhang", "stair", "quadrant")
        by_trait = {}
        for candidate in candidates:
            by_trait[candidate] = defaultdict(lambda: defaultdict(list))
            for row in rows:
                if row["candidate"] != candidate:
                    continue
                field = "platformLeft" if row["left"] == candidate else "platformRight"
                label = row.get(field)
                if not label:
                    continue
                for trait, value in platform_traits(label).items():
                    if trait in traits:
                        by_trait[candidate][trait][value].append(row)
        for trait in traits:
            values = sorted({v for candidate in candidates for v in by_trait[candidate][trait]})
            if not values:
                continue
            tw = max([len(trait)] + [len(v) for v in values])
            print()
            print(f"### Platform trait: {trait}")
            print(f"{'value':{tw}}" + "".join(f"{c.replace('edge_rotate_', ''):>14}" for c in candidates))
            for value in values:
                line = f"{value:{tw}}"
                for candidate in candidates:
                    group = by_trait[candidate][trait].get(value, [])
                    line += (f"{100 * sum(score(r) for r in group) / len(group):13.1f}%"
                             if group else f"{'-':>14}")
                print(line)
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
                         f"{100 * (cell['score'] - ref['score']):+.1f}pp"
                         + uncertainty_text(cell, ref, args.paired))
        print(f"{scenario:22} " + "; ".join(parts))


def platform_traits(label):
    """Split a label such as sq9x9-r5-crenel-oh1@13,13E into comparable traits."""
    head, _, placement = label.partition("@")
    match = re.fullmatch(r"([a-z]+)(\d+x\d+)-r(\d+)-([a-z]+)-oh(\d+)", head)
    if not match:
        return {"kind": head, "facing": placement[-1:] if placement else ""}
    shape, size, rise, rail, overhang = match.groups()
    x, _, rest = placement.partition(",")
    z = rest[:-1] if rest and rest[-1:].isalpha() else rest
    try:
        corner = ("N" if int(z) < 33 else "S") + ("W" if int(x) < 33 else "E")
    except ValueError:
        corner = "?"
    return {
        "shape": shape, "size": size, "rise": "r" + rise, "rail": rail,
        "overhang": "oh" + overhang, "stair": placement[-1:] if placement else "?",
        "quadrant": corner,
    }


def uncertainty_text(cell, ref, paired):
    if not paired:
        return f" (z={zscore(cell, ref):+.2f})"
    if cell is ref:
        return ""
    ci = cell["paired"]["ci95"]
    return f"   [{100 * ci[0]:+.1f}, {100 * ci[1]:+.1f}]" if ci else "   (no variation)"


if __name__ == "__main__":
    main()
