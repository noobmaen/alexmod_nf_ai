#!/usr/bin/env python3
"""Bradley-Terry and paired comparisons for a headless tournament run.

Usage:
    python tournament/analyze_roundrobin.py <run-or-aggregated-dir> \
        [--reference edge_rotate] [--exclude rush,cover,edge]

Needs numpy, pandas and statsmodels from the in-repository environment:
    tournament/analysis-env.sh
    tournament/.venv/bin/python tournament/analyze_roundrobin.py ...
"""
import argparse
from collections import defaultdict
from pathlib import Path

import numpy as np
import pandas as pd
import statsmodels.api as sm
import statsmodels.formula.api as smf

# Arena groups used by the analysis output. Unknown arenas keep their own name.
GROUPS = {
    "canopy": "forest", "canopy-2": "forest",
    "maze": "maze", "maze-2": "maze", "maze-3": "maze",
    "ruins": "ruins", "ruins-2": "ruins",
    "procedural": "structured", "procedural-2": "structured",
    "town": "town",
    "hills": "open", "hills-2": "open", "hills-3": "open",
    "pillars": "open", "pit": "open", "plains": "open", "plains-2": "open",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--reference", help="variant to compare against")
    parser.add_argument("--exclude", default="rush,cover,edge",
                        help="comma-separated ids to leave out (melee by default)")
    args = parser.parse_args()

    path = args.run
    if (path / "aggregated" / "bouts.jsonl").is_file():
        path = path / "aggregated"
    bouts = pd.read_json(path / "bouts.jsonl", lines=True)
    excluded = {name.strip() for name in args.exclude.split(",") if name.strip()}
    names = sorted({*bouts.left, *bouts.right} - excluded)
    if len(names) < 2:
        raise SystemExit(f"need at least two variants, found {names}")
    bouts = bouts[bouts.left.isin(names) & bouts.right.isin(names)].copy()
    bouts["pair"] = [tuple(sorted(x)) for x in zip(bouts.left, bouts.right)]
    bouts["group"] = bouts.arena.map(GROUPS).fillna("other")
    bouts["left_won"] = (bouts.winner == bouts.left).astype(int)
    bouts["draw"] = bouts.winner == "draw"
    reference = args.reference or ("edge_rotate" if "edge_rotate" in names else names[0])
    if reference not in names:
        raise SystemExit(f"reference {reference} is not in {names}")

    print(f"run={path} bouts={len(bouts)} pairs={bouts.pair.nunique()} "
          f"draws={bouts.draw.sum()} reference={reference}")

    rows = []
    for _, r in bouts.iterrows():
        for side, other in (("Left", "Right"), ("Right", "Left")):
            v = r[side.lower()]
            if v not in names:
                continue
            rows.append(dict(
                v=v, o=r[other.lower()], arena=r.arena, group=r.group,
                pair=tuple(sorted((v, r[other.lower()]))),
                score=1.0 if r.winner == v else 0.5 if r.winner == "draw" else 0.0,
                decided=r.winner != "draw", won=r.winner == v,
                ticks=max(1, r.ticks), peeks=r["peeks" + side],
                moves=r.get("changes" + side, 0), swaps=r.get("swaps" + side, 0),
                tries=r.get("tries" + side, 0), dealt=r["damageTo" + other],
                taken=r["damageTo" + side], timeout=r.reason == "timeout"))
    p = pd.DataFrame(rows)
    p["logticks"] = np.log(p.ticks)

    print("\nVariant rates:")
    print(f"{'variant':26s} {'games':>6s} {'score%':>7s} {'decisive%':>10s} "
          f"{'timeout%':>9s} {'peeks':>6s} {'moves':>6s} {'swaps':>6s} {'tries':>6s} {'dealt':>6s}")
    for v in names:
        g = p[p.v == v]
        dec = g[g.decided]
        print(f"{v:26s} {len(g):6d} {100*g.score.mean():7.1f} "
              f"{100*dec.won.mean() if len(dec) else 0:10.1f} "
              f"{100*g.timeout.mean():9.1f} {g.peeks.mean():6.2f} "
              f"{g.moves.mean():6.2f} {g.swaps.mean():6.2f} {g.tries.mean():6.2f} "
              f"{g.dealt.mean():6.2f}")

    matches = bouts[~bouts.draw]
    X = pd.DataFrame(0.0, index=matches.index, columns=[v for v in names if v != reference])
    for v in X.columns:
        X.loc[matches.left == v, v] += 1.0
        X.loc[matches.right == v, v] -= 1.0
    X["left_side"] = 1.0
    fit = sm.GLM(matches.left_won, X, family=sm.families.Binomial()).fit(
        cov_type="cluster", cov_kwds={"groups": matches.pair})
    scale = 400 / np.log(10)
    print("\nBradley-Terry Elo relative to reference (cluster-robust by pairing):")
    print(f"{reference:26s} {0:+7.1f}  (reference)")
    for v in names:
        if v == reference:
            continue
        print(f"{v:26s} {scale*fit.params[v]:+7.1f}  +/- {scale*1.96*fit.bse[v]:5.1f}")
    print(f"{'left spawn':26s} {scale*fit.params['left_side']:+7.1f}  "
          f"({100*(np.exp(fit.params['left_side'])/(1+np.exp(fit.params['left_side']))-0.5):+.1f}pp)")

    print("\nScore difference vs reference (inverse-variance across opponents):")
    for v in names:
        if v == reference:
            continue
        diffs, variances = [], []
        for o in names:
            if o in (v, reference):
                continue
            a = p[(p.v == v) & (p.o == o)].score
            c = p[(p.v == reference) & (p.o == o)].score
            if len(a) < 2 or len(c) < 2:
                continue
            diffs.append(a.mean() - c.mean())
            variances.append(a.var(ddof=1) / len(a) + c.var(ddof=1) / len(c))
        if not diffs:
            continue
        w = 1 / np.array(variances)
        d = np.sum(w * diffs) / w.sum()
        sd = np.sqrt(1 / w.sum())
        print(f"{v:26s} {100*d:+5.1f}pp  95% [{100*(d-1.96*sd):+5.1f},{100*(d+1.96*sd):+5.1f}]  "
              f"z={d/sd:+5.2f}")

    print("\nScore difference vs reference by arena group:")
    groups = [g for g in ("forest", "maze", "ruins", "town", "structured", "open", "other")
              if (p.group == g).any()]
    for v in names:
        if v == reference:
            continue
        cells = []
        for group in groups:
            a = p[(p.v == v) & (p.group == group)].score
            c = p[(p.v == reference) & (p.group == group)].score
            if len(a) < 2 or len(c) < 2:
                continue
            diff = a.mean() - c.mean()
            sd = np.sqrt(a.var(ddof=1) / len(a) + c.var(ddof=1) / len(c))
            cells.append(f"{group[:4]} {100*diff:+5.1f}+-{100*1.96*sd:4.1f}")
        print(f"{v:26s} " + "  ".join(cells))

    # A non-peeking control has a structural zero, not a finite log rate.
    totals = p.groupby("v").peeks.sum()
    peeking = totals[totals > 0].index
    if reference not in peeking or len(peeking) < 2:
        print("\nPeek rate ratios unavailable: need a peeking reference and comparator.")
    else:
        sample = p[p.v.isin(peeking)]
        formula = f"peeks ~ C(v, Treatment(reference='{reference}')) + C(group) + C(o)"
        peek = smf.glm(formula, data=sample, offset=sample.logticks, family=sm.families.Poisson()).fit(
            cov_type="cluster", cov_kwds={"groups": sample.pair})
        print("\nPeek rate ratios vs reference (peeking profiles only, Poisson, exposure ticks):")
        for v in peeking:
            if v == reference:
                continue
            key = f"C(v, Treatment(reference='{reference}'))[T.{v}]"
            b, se = peek.params[key], peek.bse[key]
            print(f"{v:26s} x{np.exp(b):4.2f}  95% [{np.exp(b-1.96*se):4.2f},{np.exp(b+1.96*se):4.2f}]")

    print("\nTimeout rate by arena group (%):")
    table = (p.pivot_table(index="v", columns="group", values="timeout", aggfunc="mean")
             .mul(100).round(1).reindex(names))
    print(table.to_string())


if __name__ == "__main__":
    main()
