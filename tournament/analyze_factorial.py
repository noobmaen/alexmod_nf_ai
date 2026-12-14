#!/usr/bin/env python3
"""2x2x2 analysis of the edge-rotate tuning cells.

    python tournament/analyze_factorial.py <run-or-aggregated-dir> [--write]

Cells (movePost, swapSide, deepPeek):
    edge_peek                  0 0 0
    edge_rotate                1 1 0   control
    edge_rotate_steady         1 0 0
    edge_rotate_flip           0 1 0
    edge_rotate_deep           1 1 1
    edge_rotate_deep_steady    1 0 1
    edge_rotate_deep_flip      0 1 1
    edge_rotate_deep_hold      0 0 1

Needs numpy, pandas and statsmodels from the in-repository environment:
    tournament/analysis-env.sh
    tournament/.venv/bin/python tournament/analyze_factorial.py ...
"""
import argparse
from pathlib import Path

import numpy as np
import pandas as pd
import statsmodels.api as sm
import statsmodels.formula.api as smf

CELL = {
    "edge_peek": (0, 0, 0),
    "edge_rotate": (1, 1, 0),
    "edge_rotate_steady": (1, 0, 0),
    "edge_rotate_flip": (0, 1, 0),
    "edge_rotate_deep": (1, 1, 1),
    "edge_rotate_deep_steady": (1, 0, 1),
    "edge_rotate_deep_flip": (0, 1, 1),
    "edge_rotate_deep_hold": (0, 0, 1),
}
REF = "edge_rotate"
GROUPS = {
    "canopy": "forest", "canopy-2": "forest",
    "maze": "maze", "maze-2": "maze", "maze-3": "maze",
    "ruins": "ruins", "ruins-2": "ruins",
    "procedural": "structured", "procedural-2": "structured",
    "town": "town",
    "hills": "low", "hills-2": "low", "hills-3": "low",
    "pillars": "low", "pit": "low", "plains": "low", "plains-2": "low",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--write", action="store_true",
                        help="write analysis-factorial.md into the run directory")
    args = parser.parse_args()
    path = args.run
    if (path / "aggregated" / "bouts.jsonl").is_file():
        path = path / "aggregated"
    lines = []

    def say(text=""):
        print(text)
        lines.append(text)

    bouts = pd.read_json(path / "bouts.jsonl", lines=True)
    present = [v for v in CELL if v in set(bouts.left) | set(bouts.right)]
    missing = [v for v in CELL if v not in present]
    if len(present) < 2:
        raise SystemExit(f"need at least two tuning cells, found {present}")
    bouts = bouts[bouts.left.isin(present) & bouts.right.isin(present)].copy()
    bouts["pair"] = [tuple(sorted(x)) for x in zip(bouts.left, bouts.right)]
    bouts["group"] = bouts.arena.map(GROUPS).fillna("other")
    bouts["left_won"] = (bouts.winner == bouts.left).astype(int)
    bouts["draw"] = bouts.winner == "draw"
    say(f"run={path} bouts={len(bouts)} pairs={bouts.pair.nunique()} "
        f"draws={bouts.draw.sum()}")
    if missing:
        say(f"missing cells: {', '.join(missing)} (interactions may be weak)")

    rows = []
    for _, r in bouts.iterrows():
        for side, other in (("Left", "Right"), ("Right", "Left")):
            v = r[side.lower()]
            if v not in CELL:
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

    say("\nBehaviour check and surface rates:")
    for v in present:
        g = p[p.v == v]
        dec = g[g.decided]
        say(f"{v:27s} score={100*g.score.mean():5.1f}%  "
            f"decisive={100*dec.won.mean() if len(dec) else 0:5.1f}%  "
            f"moves={g.moves.mean():.2f}  swaps={g.swaps.mean():.2f}  "
            f"tries={g.tries.mean():.2f}  peeks={g.peeks.mean():.2f}  "
            f"timeout={100*g.timeout.mean():4.1f}%  dealt={g.dealt.mean():.2f}")

    # ---- 2x2x2 logistic model, one row per decisive bout ----
    matches = bouts[~bouts.draw].copy()

    def code(v):
        mv, sw, dp = CELL[v]
        return 2 * mv - 1, 2 * sw - 1, 2 * dp - 1

    X = pd.DataFrame(0.0, index=matches.index, columns=["move", "swap", "deep", "left_side"])
    for i, r in matches.iterrows():
        lm, ls, ld = code(r.left)
        rm, rs, rd = code(r.right)
        X.at[i, "move"], X.at[i, "swap"], X.at[i, "deep"] = lm - rm, ls - rs, ld - rd
    X["left_side"] = 1.0
    for name, (a, b) in {"move_x_swap": ("move", "swap"), "move_x_deep": ("move", "deep"),
                         "swap_x_deep": ("swap", "deep")}.items():
        X[name] = X[a] * X[b]
    X["move_x_swap_x_deep"] = X["move"] * X["swap"] * X["deep"]
    fit = sm.GLM(matches.left_won, X, family=sm.families.Binomial()).fit(
        cov_type="cluster", cov_kwds={"groups": matches.pair})
    say("\n2x2x2 factorial effects on win probability (logit; per toggle = coefficient/2):")
    for name in X.columns:
        if name == "left_side":
            continue
        per, se = fit.params[name] / 2, fit.bse[name] / 2
        say(f"{name:20s} {per:+6.3f} +/- {1.96*se:5.3f}  OR {np.exp(per):4.2f}  "
            f"z={per/se:+5.2f}")
    say(f"{'left spawn':20s} {fit.params['left_side']:+.3f} "
        f"(z={fit.params['left_side']/fit.bse['left_side']:+.1f})")

    Xc = X.copy()
    for name in ("move", "swap", "deep"):
        Xc[name + "_x_cover"] = X[name] * ((matches.group != "low").astype(int))
    fitc = sm.GLM(matches.left_won, Xc, family=sm.families.Binomial()).fit(
        cov_type="cluster", cov_kwds={"groups": matches.pair})
    say("\nMain effects split into low-cover and cover maps (logit per toggle):")
    for name in ("move", "swap", "deep"):
        base = fitc.params[name] / 2
        inter = fitc.params[name + "_x_cover"] / 2
        se_low = 1.96 * fitc.bse[name] / 2
        se_cover = 1.96 * np.hypot(fitc.bse[name], fitc.bse[name + "_x_cover"]) / 2
        say(f"{name:6s} low {base:+6.3f} +/- {se_low:4.2f}   cover {base+inter:+6.3f} "
            f"+/- {se_cover:4.2f}")

    say("\nScore difference vs control (inverse-variance across opponents):")
    for v in present:
        if v == REF:
            continue
        diffs, variances = [], []
        for o in present:
            if o in (v, REF):
                continue
            a = p[(p.v == v) & (p.o == o)].score
            c = p[(p.v == REF) & (p.o == o)].score
            if len(a) < 2 or len(c) < 2:
                continue
            diffs.append(a.mean() - c.mean())
            variances.append(a.var(ddof=1) / len(a) + c.var(ddof=1) / len(c))
        if not diffs:
            continue
        w = 1 / np.array(variances)
        d = np.sum(w * diffs) / w.sum()
        sd = np.sqrt(1 / w.sum())
        say(f"{v:27s} {100*d:+5.1f}pp  95% [{100*(d-1.96*sd):+5.1f},{100*(d+1.96*sd):+5.1f}]  "
            f"z={d/sd:+5.2f}")

    Xb = pd.DataFrame(0.0, index=matches.index, columns=[v for v in present if v != REF])
    for v in Xb.columns:
        Xb.loc[matches.left == v, v] += 1.0
        Xb.loc[matches.right == v, v] -= 1.0
    Xb["left_side"] = 1.0
    bt = sm.GLM(matches.left_won, Xb, family=sm.families.Binomial()).fit(
        cov_type="cluster", cov_kwds={"groups": matches.pair})
    scale = 400 / np.log(10)
    say("\nBradley-Terry Elo vs control:")
    say(f"{REF:27s} {0:+6.1f}  (reference)")
    for v in present:
        if v == REF:
            continue
        say(f"{v:27s} {scale*bt.params[v]:+6.1f} +/- {scale*1.96*bt.bse[v]:5.1f}")

    peek = smf.glm(f"peeks ~ C(v, Treatment(reference='{REF}')) + C(group)",
                   data=p, offset=p.logticks, family=sm.families.Poisson()).fit(
        cov_type="cluster", cov_kwds={"groups": p.pair})
    say("\nPeek rate ratios vs control (Poisson, exposure ticks):")
    for v in present:
        if v == REF:
            continue
        key = f"C(v, Treatment(reference='{REF}'))[T.{v}]"
        if key not in peek.params:
            continue
        b, se = peek.params[key], peek.bse[key]
        say(f"{v:27s} x{np.exp(b):4.2f}  95% [{np.exp(b-1.96*se):4.2f},{np.exp(b+1.96*se):4.2f}]")

    say("\nTimeout rate by arena group (%):")
    table = (p.pivot_table(index="v", columns="group", values="timeout", aggfunc="mean")
             .mul(100).round(1).reindex(present))
    say(table.to_string())

    if args.write:
        target = path / "analysis-factorial.md"
        target.write_text("\n".join(lines) + "\n")
        print(f"\nwritten {target}")


if __name__ == "__main__":
    main()
