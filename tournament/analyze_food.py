"""Compare matched headless runs: python tournament/analyze_food.py WITHOUT_BREAD WITH_BREAD."""
import argparse
import json
from pathlib import Path

import pandas as pd


def load(path):
    if (path / "aggregated").is_dir():
        path /= "aggregated"
    if not (path / "summary.md").is_file():
        raise SystemExit(f"Incomplete run: {path}")
    shards = path / "shards.json"
    if shards.exists() and json.loads(shards.read_text())["problems"]:
        raise SystemExit(f"Incomplete shards: {path}")
    bouts = pd.read_json(path / "bouts.jsonl", lines=True).set_index("round").sort_index()
    if bouts.empty or bouts.index.tolist() != list(range(1, len(bouts) + 1)):
        raise SystemExit(f"Missing or duplicate rounds: {path}")
    if not (bouts.foodLeft.ge(0) & bouts.foodRight.ge(0)).all():
        raise SystemExit("Use ranger-only runs for the bread comparison")
    return bouts


def metrics(bouts):
    return pd.DataFrame({
        "seconds": bouts.ticks / 20,
        "timeout %": (bouts.reason == "timeout") * 100,
        "bread/ranger": (bouts.breadLeft + bouts.breadRight) / 2,
        "healed/ranger": (bouts.healedLeft + bouts.healedRight) / 2,
        "damage/ranger": (bouts.damageToLeft + bouts.damageToRight) / 2,
    })


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("without", type=Path)
    parser.add_argument("with_bread", type=Path)
    args = parser.parse_args()
    control, fed = load(args.without), load(args.with_bread)
    keys = ["arena", "left", "right"]
    if not control[keys].equals(fed[keys]):
        parser.error("The rounds, arenas and spawn sides must match")
    limits = set(fed.loc[fed.reason == "timeout", "ticks"]) | set(control.loc[control.reason == "timeout", "ticks"])
    if len(limits) > 1:
        parser.error("Different tick limits")
    a, b = metrics(control), metrics(fed)
    if a["bread/ranger"].any() or not b["bread/ranger"].any():
        parser.error("Expected no bread in the first run and some meals in the second")
    print(f"{len(fed)} matched rounds, {fed.arena.nunique()} arenas; duration includes capped fights")
    print(pd.DataFrame({"no bread": a.mean(), "32 bread": b.mean(), "delta": (b - a).mean()}).round(2))
    print("Arena mean duration changes (seconds):")
    print((b.seconds - a.seconds).groupby(fed.arena).mean().round(2).to_string())


if __name__ == "__main__":
    main()
