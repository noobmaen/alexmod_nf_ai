#!/usr/bin/env python3
"""Summarise survey/combat planning cost from bouts metrics and plan samples."""
import argparse
import json
import math
import statistics
from collections import defaultdict
from pathlib import Path


def load(run):
    path = run / "aggregated" if (run / "aggregated" / "bouts.jsonl").is_file() else run
    bouts = [json.loads(line) for line in (path / "bouts.jsonl").open() if line.strip()]
    plan = []
    source = path / "plan.jsonl"
    if source.is_file():
        plan = [json.loads(line) for line in source.open() if line.strip()]
    return path, bouts, plan


def percentile(values, fraction):
    if not values:
        return float("nan")
    values = sorted(values)
    return values[min(len(values) - 1, max(0, math.ceil(fraction * len(values)) - 1))]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--terrain", action="store_true")
    args = parser.parse_args()
    path, bouts, plan = load(args.run)
    by_round = {row["round"]: row for row in bouts}
    samples = defaultdict(list)
    for row in plan:
        bout = by_round.get(row["round"])
        key = (bout.get("scenario") or bout["arena"].split("-")[0]) if bout else ""
        label = f"{row['profile']} / {key}" if args.terrain else row["profile"]
        samples[("survey", label)].extend(row.get("surveySamplesNanos", []))
        samples[("combat", label)].extend(row.get("combatSamplesNanos", []))
    groups = defaultdict(list)
    for bout in bouts:
        for side in ("left", "right"):
            profile = bout[side]
            key = bout.get("scenario") or bout["arena"].split("-")[0]
            label = f"{profile} / {key}" if args.terrain else profile
            groups[label].append((bout, side == "left", profile))

    print(f"run={path} bouts={len(bouts)} plan_samples={len(plan)}")
    print(f"{'group':34}{'n':>6}{'planUs':>8}{'sAttempt':>9}{'sCalls':>8}{'sNodes':>8}"
          f"{'sRays':>7}{'sRefuse':>8}{'sStarts':>8}{'sUs':>8}{'sP50':>7}{'sP95':>7}"
          f"{'cAttempt':>9}{'cCalls':>8}{'cNodes':>8}{'cRays':>7}{'cRefuse':>8}{'cStarts':>8}"
          f"{'cUs':>8}{'cP50':>7}{'cP95':>7}")
    for label, rows in sorted(groups.items()):
        n = len(rows)
        totals = defaultdict(float)
        ticks = 0
        for bout, left, _ in rows:
            m = bout.get("metricsLeft" if left else "metricsRight", {})
            ticks += bout["ticks"]
            for key in ("surveyAttempts", "surveySearchCalls", "surveyNodes", "surveyRays",
                        "surveyRefusals", "surveyPathStarts", "surveySearchNanos",
                        "combatAttempts", "combatSearchCalls", "combatNodes", "combatRays",
                        "combatRefusals", "combatPathStarts", "combatSearchNanos"):
                totals[key] += m.get(key, 0)
            totals["planNanos"] += bout.get("planNanosLeft" if left else "planNanosRight", 0)
        survey = samples[("survey", label)]
        combat = samples[("combat", label)]
        per = lambda key: totals[key] / n
        survey_nanos = per("surveySearchNanos") / max(1, totals["surveyAttempts"])
        combat_nanos = per("combatSearchNanos") / max(1, totals["combatAttempts"])
        print(f"{label:34}{n:6d}{totals['planNanos'] / max(1, ticks) / 1000:8.1f}"
              f"{per('surveyAttempts'):9.1f}{per('surveySearchCalls'):8.1f}{per('surveyNodes'):8.1f}"
              f"{per('surveyRays'):7.1f}{per('surveyRefusals'):8.2f}{per('surveyPathStarts'):8.2f}"
              f"{survey_nanos / 1000:8.2f} {percentile(survey, .5) / 1000:8.2f} {percentile(survey, .95) / 1000:8.2f}"
              f"{per('combatAttempts'):9.1f}{per('combatSearchCalls'):8.1f}{per('combatNodes'):8.1f}"
              f"{per('combatRays'):7.1f}{per('combatRefusals'):8.2f}{per('combatPathStarts'):8.2f}"
              f"{combat_nanos / 1000:8.2f} {percentile(combat, .5) / 1000:8.2f} {percentile(combat, .95) / 1000:8.2f}")


if __name__ == "__main__":
    main()
