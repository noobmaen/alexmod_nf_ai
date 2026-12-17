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
from html import escape
from pathlib import Path

import numpy as np
import pandas as pd
import statsmodels.api as sm
import statsmodels.formula.api as smf

# Arena groups used by the analysis output. Unknown layouts fall under "other".
GROUPS = {
    "canopy": "forest", "maze": "maze", "ruins": "ruins", "procedural": "structured",
    "town": "town", "village": "village", "peaks": "peaks",
    "hills": "open", "pillars": "open", "pit": "open", "plains": "open",
    "castle": "castle", "ramparts": "ramparts", "spans": "spans", "towers": "towers", "heights": "heights",
}


def write_matrix(path, games, reference):
    """Order both axes by overall score. Leave unplayed matchups blank."""
    standings = games.groupby("v").score.mean().sort_values(ascending=False)
    matrix = games.pivot_table(index="v", columns="o", values="score", aggfunc="mean")
    matrix = matrix.reindex(index=standings.index, columns=standings.index)
    matrix.insert(0, "overall", standings)
    matrix.mul(100).to_csv(path / "matchups.csv", index_label="profile", float_format="%.2f")

    labels = [v.removeprefix("edge_rotate_") for v in standings.index]
    start = max(322, 148 + 10 * max(map(len, labels)))
    size = 38 * len(labels)
    width, height = max(720, start + size + 34), size + 220
    svg = [
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}">',
        '<style>text {font-family:sans-serif; font-variant-numeric:tabular-nums} g:hover rect {stroke:#17273a}</style>',
        '<rect width="100%" height="100%" fill="#fafbfc"/>',
    ]

    def text(x, y, value, font=14, anchor="start", color="#213044", weight=400):
        svg.append(f'<text x="{x}" y="{y}" text-anchor="{anchor}" font-size="{font}" '
                   f'fill="{color}" font-weight="{weight}">{escape(str(value))}</text>')

    text(30, 40, "Woodland Ranger    /    Head-to-head score", 26, weight=700)
    text(30, 71, f"{len(labels)} variants   ·   {len(games)//2:,} bouts   ·   "
                 f"{games.arena.nunique()} arenas   ·   Draws count half", 16)
    text(30, 110, "#", weight=700)
    text(66, 110, "Profile", weight=700)
    text(start - 16, 110, "Score", anchor="end", weight=700)
    for i, (name, row) in enumerate(matrix.iterrows()):
        bold = 700 if i == 0 or name == reference else 400
        y = 128 + i * 38
        text(30, y + 23, i + 1, weight=bold)
        text(66, y + 23, labels[i], 16, weight=bold)
        text(start - 16, y + 23, f"{row.overall:.1%}", 15, "end", weight=bold)
        text(start + i * 38 + 18, 110, i + 1, 14, "middle", weight=bold)
        for j, other in enumerate(standings.index):
            x = start + j * 38
            score = row[other]
            if pd.isna(score):
                text(x + 18, y + 23, "—", 13, "middle")
                continue
            intensity = min(1, abs(score - 0.5) / 0.4) ** 0.78
            rgb = (18, 120, 112) if score >= 0.5 else (201, 78, 40)
            fill = "#" + "".join(f"{round(240 + (c - 240) * intensity):02x}" for c in rgb)
            svg.append(f'<g><title>{escape(name)} vs {escape(other)}: {score:.2%}</title>'
                       f'<rect x="{x}" y="{y}" width="36" height="36" rx="4" fill="{fill}"/>')
            text(x + 18, y + 23, f"{100*score:.0f}", 13, "middle", "white" if intensity > 0.7 else "#102035")
            svg.append("</g>")
    text(30, height - 52, "Row vs numbered column (%). Teal: above 50%. Orange: below 50%.", 15, weight=600)
    text(30, height - 26, "Labels omit the edge_rotate_ prefix. Hover over a cell for the full matchup.")
    svg.append("</svg>")
    (path / "matchups.svg").write_text("\n".join(svg), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run", type=Path)
    parser.add_argument("--reference", help="variant to compare against")
    parser.add_argument("--matrix", action="store_true",
                        help="write matchups.csv and matchups.svg in score order")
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
    # Current arena ids include copy numbers and both platform descriptions.
    bouts["group"] = bouts.arena.str.split("-", n=1).str[0].map(GROUPS).fillna("other")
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
    if args.matrix:
        write_matrix(path, p, reference)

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
    if matches.pair.nunique() < 2:
        print("\nClustered estimates need at least two pairings with decisive bouts.")
        return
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
            variance = a.var(ddof=1) / len(a) + c.var(ddof=1) / len(c)
            if variance == 0:
                # Two perfect sweeps do not estimate an infinite precision.
                continue
            diffs.append(a.mean() - c.mean())
            variances.append(variance)
        if not diffs:
            continue
        w = 1 / np.array(variances)
        d = np.sum(w * diffs) / w.sum()
        sd = np.sqrt(1 / w.sum())
        print(f"{v:26s} {100*d:+5.1f}pp  95% [{100*(d-1.96*sd):+5.1f},{100*(d+1.96*sd):+5.1f}]  "
              f"z={d/sd:+5.2f}")

    print("\nScore difference vs reference by arena group:")
    groups = sorted(p.group.unique())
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
