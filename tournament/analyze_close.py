#!/usr/bin/env python3
"""Close-pressure diagnostics from traced scenario bouts."""
import argparse
import json
import statistics
from collections import defaultdict
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    args = parser.parse_args()
    path = args.run / "aggregated" if (args.run / "aggregated" / "bouts.jsonl").is_file() else args.run
    bouts = [json.loads(line) for line in (path / "bouts.jsonl").open() if line.strip()]
    shots = [json.loads(line) for line in (path / "shots.jsonl").open() if line.strip()] \
        if (path / "shots.jsonl").is_file() else []
    shots_by = defaultdict(list)
    for shot in shots:
        shots_by[(shot["round"], shot["side"])].append(shot)
    rows = [b for b in bouts if b.get("scenario")]
    groups = defaultdict(list)
    for b in rows:
        for side in ("left", "right"):
            prof = b[side]
            key = (b["scenario"], prof)
            own = "Left" if side == "left" else "Right"
            trace = path / f"round-{b['round']:02d}.jsonl"
            samples = [json.loads(line) for line in trace.open() if line.strip()] if trace.is_file() else []
            own_shots = sorted(shots_by.get((b["round"], side), []), key=lambda s: s["launchTick"])
            first_shot = own_shots[0]["launchTick"] if own_shots else -1
            hits = [s["impactTick"] for s in own_shots if s.get("damage", 0) > 0 and s.get("impactTick", -1) >= 0]
            first_hit = min(hits) if hits else -1
            first_loss = -1
            loss_before_shot = 0.0
            last_health = None
            for sample in samples:
                health = sample["a" if side == "left" else "b"][3]
                if last_health is not None and health < last_health - 0.01:
                    if first_loss < 0:
                        first_loss = sample["t"]
                    if first_shot < 0 or sample["t"] < first_shot:
                        loss_before_shot += last_health - health
                last_health = health
            m = b["metrics" + own]
            score = 0.5 if b["winner"] == "draw" else float(b["winner"] == prof)
            groups[key].append({
                "score": score,
                "firstContact": b.get("firstContact", -1),
                "firstShot": first_shot,
                "firstHit": first_hit,
                "firstLoss": first_loss,
                "lossBeforeShot": loss_before_shot,
                "lateCancels": m.get("lateCancels", 0),
                "chargeLost": m.get("chargeLost", 0),
                "swordSwitches": m.get("swordSwitches", 0),
                "contactDamage": m.get("contactDamage", 0),
                "escapes": m.get("escapes", 0),
                "routeRejects": m.get("routeRejects", 0),
                "protectedDraws": m.get("protectedDraws", 0),
            })
    print(f"run={path} scenario_bouts={len(rows)}")
    header = f"{'scenario/profile':38}{'n':>5}{'score':>8}{'contact':>8}{'shot':>7}{'hit':>7}{'hit-contact':>12}{'loss<shot':>10}{'lateCancel':>11}{'chargeLost':>11}{'swordSw':>8}{'contactDmg':>11}{'escapes':>8}{'rejected':>9}"
    print(header)
    for key in sorted(groups):
        values = groups[key]
        n = len(values)
        mean = lambda name: statistics.mean(v[name] for v in values)
        hit = [v["firstHit"] for v in values if v["firstHit"] >= 0]
        contact = [v["firstContact"] for v in values if v["firstContact"] >= 0]
        delta = [v["firstHit"] - v["firstContact"] for v in values
                 if v["firstHit"] >= 0 and v["firstContact"] >= 0]
        med = lambda name: statistics.median(v[name] for v in values)
        print(f"{key[0] + '/' + key[1]:38}{n:5d}{mean('score'):8.1%}"
              f"{med('firstContact') if contact else -1:8.1f}{med('firstShot'):7.1f}"
              f"{med('firstHit') if hit else -1:7.1f}"
              f"{statistics.median(delta) if delta else -1:12.1f}{mean('lossBeforeShot'):10.2f}"
              f"{mean('lateCancels'):11.2f}{mean('chargeLost'):11.1f}{mean('swordSwitches'):8.2f}"
              f"{mean('contactDamage'):11.1f}{mean('escapes'):8.2f}{mean('routeRejects'):9.2f}")


if __name__ == "__main__":
    main()
