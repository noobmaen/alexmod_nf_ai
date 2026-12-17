# Experiment log

Chronological, append-only record of AI experiments. New entries go at the
bottom with a timestamp. Raw result directories stay under `tournament/results/`
(not tracked by Git); summaries below capture the decision-relevant numbers.
Scores count draws as half a win, and `CI` is the paired 95% interval against
the stated reference.

## 2026-12-14 19:50 — warden recovery and asymmetric lower-body visibility

- Changes: asymmetric any-part eye visibility for targeting; `RangerBow`
  tries visible torso/legs/feet points until the projectile arc clears;
  new `edge_rotate_warden` (strike + recovery pause behind cover when hurt)
  and `edge_rotate_watch` (24-tick prepared-draw poise).
- Run: `pilot-20261214-warden-shards8`, 22 scenarios, 64 rounds/profile.
- Result: strike 79.4%, warden 78.3%, master 74.8%, bound 67.7%; paired
  warden-vs-strike −1.1pp (CI −3.1 to +1.0). Zero no-contact bouts after the
  town spawn fix.
- Decision: keep warden/watch as experimental controls; lower-body visibility
  retained. All 41 GameTests passed (`low_feet` added).

## 2026-12-14 19:52 — longer prepared-draw poise (`edge_rotate_watch`)

- Run: `pilot-20261214-watch-shards8`, 22 scenarios, 64 rounds/profile.
- Result: watch 79.2%, strike 78.7%, master 80.1%, bound 71.7%; paired
  watch-vs-strike +0.5pp (CI −1.5 to +2.5).
- Decision: no overall gain; watch remains experimental.

## 2026-12-14 19:58 — stationary-bow trade experiment (`edge_rotate_trade`)

- Hypothesis: stop cycling cover when the opponent is stationary with a bow
  and trade shots directly (`known_peek` weakness).
- Run: `pilot-20261214-trade-known-shards8`, `known_peek`, 128 rounds/profile.
- Result: strike 49.2%, master 47.7%, trade 44.1%, bound 43.8%; paired
  trade-vs-strike −5.1pp (CI −14.7 to +4.6).
- Decision: removed the trade flag; not beneficial.

## 2026-12-14 20:02 — unsmoothed motion lead (`edge_rotate_precise`)

- Change: use raw per-tick observed target velocity instead of smoothed lead.
- Run: `pilot-20261214-precise-shards8`, 22 scenarios, 64 rounds/profile.
- Result: precise 79.3%, strike 78.4%, master 78.8%, bound 70.5%; paired
  precise-vs-strike +0.8pp (CI −1.2 to +2.8). Gain on `blind_corner`, loss on
  `recovering_enemy`.
- Decision: remain experimental.

## 2026-12-14 20:08 — human play session and `player_proxy`

- Session: `play-20261214-200136` (8 rounds; test player 5–3 overall):
  `edge_rotate_strike` 0–2, `edge_rotate_bound` 1–1,
  `edge_rotate_master` 1–1, `edge_rotate_precise` 1–1.
- Trace stats: player move fraction 0.67, settled aim 0.74, 17.5 direction
  reversals/round, mean draw 34.9 ticks, aim p90 2.03°/tick; losses included
  close-range sword pressure and long healing fights.
- Change: added `player_proxy` scenario (mobile erratic archer, 20 HP, full
  iron armour, all arenas) as a higher-durability player-like benchmark.
- Decision: keep `player_proxy` in the scenario suite.

## 2026-12-14 20:11 — predator and first tenacious screen

- Profiles: `edge_rotate_predator` (strike + spot memory + pressure/finish +
  persistent model + bait guard), first `edge_rotate_tenacious` (always replan
  escape on stop).
- Run: `pilot-20261214-predator32-shards8`, 23 scenarios (including
  `player_proxy`), 32 rounds/profile.
- Result: strike 79.3%, predator 76.6% (vs strike −2.7pp, CI −5.3 to −0.03),
  tenacious 76.3% (vs strike −3.0pp, CI −5.9 to −0.04; but `known_peek`
  57.8% vs 45.3% and `player_proxy` 79.7% vs 78.1%); bound 71.9%.
  Predator lost heavily on `feigned_weakness`.
- Decision: keep predator as negative control; diagnose tenacious escape
  restarts (it kept restarting escapes even after opening the gap).

## 2026-12-14 20:14 — control profiles on `known_peek`

- Run: `pilot-20261214-known-profiles-shards8`, only `known_peek`, 128
  rounds/profile.
- Result: deep_hold 52.0%, spot 47.7%, veteran 47.3%, strike 46.1%, bound
  42.6%, pressure 40.6%, guarded 39.5%. Static post (`deep_hold`) won this
  camp/matchup; rotation was costing camp/peek uptime.
- Decision: test fixed-post strike variants.

## 2026-12-14 20:17 — first fixed-post anchor screen and player proxy

- Profile: `edge_rotate_anchor` (strike + fixed post, no rotate/swap).
- Run: `pilot-20261214-anchor32-shards8`, 23 scenarios, 32 rounds/profile.
- Result: anchor 80.0%, strike 79.7%, deep_hold 69.2%, bound 70.4%. Anchor
  beat bound +9.5pp (CI +6.3 to +12.7) and `player_proxy` +20.3pp vs bound
  (85.9% vs 65.6%).
- Decision: validate with more rounds.

## 2026-12-14 20:20 — mobile/player-proxy screen 128 rounds

- Run: `pilot-20261214-mobile128-shards8`, `player_proxy`, `known_peek`,
  `equal_forest`, `blind_corner`, `pressure_mirror`, 128 rounds/profile.
- Profiles: bound, strike, anchor, new `edge_rotate_swerve` (sidestep arrows
  during cover).
- Result: anchor 61.2%, strike 59.5%, swerve 58.0%, bound 54.7%; paired
  anchor-vs-strike +1.6pp (CI −2.1 to +5.4), swerve-vs-strike −1.5pp
  (CI −5.3 to +2.3).
- Decision: swerve not beneficial; anchor needs full 23-scenario validation.

## 2026-12-14 20:22 — full 128-round confirmation of strike and anchor

- Run: `pilot-20261214-anchor128-shards8`, 23 scenarios, 128
  rounds/profile, 2,944 bouts/profile.
- Result: anchor 79.1%, strike 79.1%, bound 70.9%; both anchor and strike
  +8.2pp vs bound (CI +6.7 to +9.8), anchor-vs-strike −0.05pp (CI −1.4 to
  +1.3). 8 no-contact bouts out of 8,832.
- Decision: anchor is a tied alternative, not an upgrade over strike.

## 2026-12-14 20:26 — sentinel and provisioner screen

- Profiles: `edge_rotate_sentinel` (anchor + compromised-post relocation) and
  `edge_rotate_provisioner` (eat in protected cover, proactive bread at empty
  saturation when hurt).
- Run: `pilot-20261214-mobile2-128-shards8`, 5 mobile scenarios, 128
  rounds/profile.
- Result: anchor 60.3%, strike 59.6%, sentinel 58.9%, provisioner 58.8%,
  bound 55.5%; provisioner healed 13.9 vs 10.9 HP but raised timeouts
  208 vs 181. Neither beat strike (sentinel-vs-strike −0.7pp, CI −4.4 to
  +3.0; provisioner-vs-strike −0.9pp, CI −4.7 to +3.0).
- Decision: both remain experimental controls.

## 2026-12-14 20:31 — shallow-peek variants

- Profiles: `edge_rotate_whisper` (fixed post, shallow 0.08-block peek) and
  `edge_rotate_shallow_strike` (shallow peek, normal rotation).
- Run: `pilot-20261214-peek128-shards8`, 5 mobile scenarios, 128
  rounds/profile.
- Result: anchor 63.4%, strike 61.2%, whisper 60.2%, bound 54.8%,
  shallow_strike 54.4%. Paired whisper-vs-strike −1.0pp (CI −4.7 to +2.7);
  shallow_strike-vs-strike −6.8pp (CI −10.8 to −2.8).
- Decision: shallow peeks hurt; both remain controls.

## 2026-12-14 20:33 — promote `edge_rotate_strike` to default

- Evidence: stable +7 to +11pp paired lead over `edge_rotate_bound` across
  platform (11,264 bouts), repeated 22-scenario 5,632-bout runs, and the
  23-scenario `anchor128` run.
- Change: `RangerProfile.DEFAULT = EDGE_ROTATE_STRIKE`; play-series strong
  pool updated; README usage updated.
- Verification: all 41 GameTests passed.

## 2026-12-14 20:36 — refined tenacious escape (targeted 128)

- Change: `edge_rotate_tenacious` re-plans an escape immediately only while
  a melee threat remains within 6 blocks on stop; otherwise it uses the normal
  cooldown/draw window. Fixes the earlier escape-spam regression.
- Run: `pilot-20261214-tenacious128-shards8`, 9 rush/mobile/player-proxy
  scenarios, 128 rounds/profile.
- Result: tenacious 73.9%, strike 68.3%, bound 48.0%; paired
  tenacious-vs-strike +5.6pp (CI +2.9 to +8.2). Rush scores: armored 91.8%,
  covered 83.6%, spiral 89.1%, weapon_switch 86.3%, zigzag 72.3%.
- Decision: run full 23-scenario validation.

## 2026-12-14 20:39 — full tenacious validation and promotion

- Run: `pilot-20261214-tenacious-full128-shards8`, 23 scenarios, 128
  rounds/profile, 2,944 bouts/profile.
- Result: tenacious 82.5%, anchor 80.5%, strike 79.8%, bound 71.6%;
  tenacious-vs-strike +2.7pp (CI +1.4 to +4.1), anchor-vs-strike +0.7pp
  (CI −0.5 to +2.0). Tenacious gains on rush scenarios (`zigzag_rush` 78.9%
  vs 62.5% for strike, `armored_rush` 92.2% vs 79.7%, `weapon_switch` 87.1%
  vs 75.8%) and is close on mobile/player_proxy.
- Decision: promote `edge_rotate_tenacious` to default; all 41 GameTests
  passed.

## 2026-12-14 20:43 — steadfast (tenacious + fixed post)

- Run: `pilot-20261214-steadfast128-shards8`, 23 scenarios, 128
  rounds/profile.
- Result: tenacious 81.6%, steadfast 81.4%; paired steadfast-vs-tenacious
  −0.2pp (CI −1.5 to +1.1). Steadfast gained on `known_peek` (+13.7pp) and
  `player_proxy` (+5.5pp) but lost on `covered_rush` (-7.4pp).
- Decision: keep steadfast as experimental alternative.

## 2026-12-14 20:46 — vigil (adaptive fixed post)

- Change: hold the post only against active bow opponents, otherwise rotate.
- Run: `pilot-20261214-vigil128-shards8`, 23 scenarios, 128 rounds/profile.
- Result: tenacious 80.7%, vigil 80.5%; paired vigil-vs-tenacious −0.1pp
  (CI −1.4 to +1.2). Vigil improved `known_peek` (+7.8pp) and `erratic_mobile`
  (+4.7pp) but lost on `hp_disadvantage` and `feigned_weakness`.
- Decision: keep vigil as experimental control; tenacious remains default.

## 2026-12-14 20:52 — bulwark (deficit-aware flanking)

- Change: `edge_rotate_bulwark` suppresses offensive lane/initiative flanking
  while behind on normalised health.
- Run: `pilot-20261214-bulwark128-shards8`, 7 defensive/mobile scenarios, 128
  rounds/profile.
- Result: tenacious 63.7%, bulwark 62.2%, bound 61.7%; paired
  bulwark-vs-tenacious −1.6pp (CI −4.8 to +1.7). Bulwark improved
  `hp_disadvantage` (61.3% vs tenacious 52.7%) but lost `known_peek`,
  `retreat_bait` and `feigned_weakness`.
- Decision: keep bulwark as experimental control; tenacious remains default.

## 2026-12-14 21:06 — head-to-head round-robin of recent profiles

- Run: `pilot-20261214-head2head-shards8`, 7 ranger profiles, 21 pairings,
  256 rounds/pairing, all 16 arenas, 5,376 bouts.
- Profiles: bound, strike, anchor, tenacious, steadfast, vigil, bulwark.
- Context: 1,699 timeouts (31.6% draws; 1,704 draws total) and 336 bouts with
  no first contact; direct mirror matches are much drawier than scenario runs.
- Overall score by profile: vigil 52.4%, anchor 50.8%, steadfast 50.8%, bound
  50.6%, strike 49.1%, tenacious 48.4%, bulwark 47.8%. Versus tenacious
  (Bradley-Terry, inverse-variance): vigil +3.5pp (95% CI +0.3 to +6.7),
  steadfast +1.4pp (−1.9 to +4.6), anchor +1.2pp (−2.0 to +4.4), strike
  +0.8pp (−2.4 to +4.0), bulwark +0.4pp (−2.8 to +3.6), bound +2.1pp
  (−1.1 to +5.3).
- Selected direct pair scores (row vs column): anchor beat tenacious 54.3%
  (99–80–77) but lost to vigil 46.7%; vigil beat tenacious 53.1%
  (98–78–80), strike 52.7%, anchor 53.3% and bulwark 53.5%; tenacious beat
  strike 50.2% and bulwark 53.3% but lost to anchor/steadfast/vigil.
- Decision: head-to-head is close and draw-heavy; vigil's edge is borderline
  and does not outweigh its scenario-suite tie, so tenacious remains the
  default. No profile change.

## 2026-12-14 21:19 — time the step around a post

- `edge_rotate_sync` starts walking during the last part of the draw based on
  the visible column's shadow and the ranger's slowed movement. Full draw and
  current sight are still required. `pilot-20261214-sync-shards8`, 96 rounds
  × 8 scenarios × 2 profiles: Sync 67.2%, Tenacious 64.8% (+2.41pp, CI −0.9
  to +5.7). Suggestive, not decisive.

## 2026-12-14 21:22 — movement and timing screen

- `edge_rotate_slip` predicts a crossing of the ranger's hitbox and checks
  how much sideways travel fits before contact, including momentum and the
  change in speed after release. `edge_rotate_flow` adds Sync to Slip.
- Added `player_strafe` and `player_pounce`, using `bench_skirmisher` with
  iron armour, a tendency to keep drawing through its changes of direction,
  and a close-range sword switch. Pounce starts the ranger wounded. These are
  scripted stress tests, not human win-rate estimates.
- `pilot-20261214-flow-screen-shards8`: 4,608 bouts (96 rounds × 12 scenarios
  × 4 profiles). Tenacious 69.0%, Sync 71.4% (+2.47pp, CI −0.1 to +5.1),
  Slip 75.6% (+6.64pp, CI +4.1 to +9.1), Flow 80.0% (+11.02pp, CI +8.5 to
  +13.6). Flow went 834–143–175 vs Tenacious's 696–259–197. On
  `player_strafe`, mean damage taken fell from 25.8 to 15.7 HP and shots
  increased from 9.1 to 10.3. Selected Flow for broader testing.

## 2026-12-14 21:25 — blind exploration and head-to-head screen

- All 336 no-contact bouts in the previous 5,376-bout round-robin were on
  Peaks. `pilot-20261214-route-traces` (32 bouts) showed one side stuck on
  the platform, the other at a single canyon waypoint. After the first circuit
  `BoutSurvey` now also samples new bearings, radii and elevations; all profiles
  share the change. The round-robin analysis now groups platform-suffixed
  arena names by layout.
- `pilot-20261214-flow-duels-shards8`: 256 rounds × 15 pairings, 3,840 bouts,
  755 draws, zero no-contact bouts. On Peaks 218/240 ended in a death. Maze
  still produced 323/480 timeouts; the two profiles that hold a clear view at
  range (Patrol and Overwatch) each went without a shot only twice in 80
  maze-1 bouts, compared to 40 for Tenacious.
- Overall scores: Vault 60.3%, Overwatch 58.0%, Flow 57.7%, Patrol 43.8%,
  Tenacious 41.2%, Vigil 39.0%. Vault vs Tenacious 141–67–48, Overwatch
  151–59–46, Flow 138–65–53. Vault beat Flow 114–89–53. Vault adds jumps
  over low crossings to Flow; Overwatch adds Patrol's range decision to Flow.
  Test against player-style opponents before selecting the default.

## 2026-12-14 21:29 — full player and scenario comparison

- `pilot-20261214-flow-full-shards8`, `SCENARIOS=all`, 128 rounds × 25
  scenarios × 5 profiles, 16,000 bouts (1,600-tick limit), zero no-contact.
  Afterimage is Flow with evasions continuing for up to 10 ticks after the
  opponent vanishes, provided the arrow itself is visible. Cascade combines
  this with Vault and Overwatch.

| Profile | W–L–D | Score | Paired difference vs Tenacious (95% CI) |
|---|---:|---:|---:|
| Tenacious | 2387–523–290 | 79.1% | — |
| Afterimage | 2593–327–280 | 85.4% | +6.28pp (+4.9 to +7.6) |
| Flow | 2620–328–252 | 85.8% | +6.69pp (+5.4 to +8.0) |
| Vault | 2602–330–268 | 85.5% | +6.37pp (+5.1 to +7.7) |
| Cascade | 2696–284–220 | 87.7% | +8.56pp (+7.2 to +9.9) |

- Cascade led Flow by 1.87pp (CI +0.7 to +3.0). Mean damage taken fell
  from 14.7 HP with Tenacious to 10.8; mean duration from 29.6 s to 26.0 s.
  Movement planning averaged 25.4 vs 33.6 μs/tick in this run.
- Across `player_proxy`, `player_strafe`, `player_pounce`, Cascade scored
  79.2% (291–67–26) vs 63.8% (222–116–46), +15.36pp (CI +10.3 to +20.4).
  Individual scores were 89.8 vs 74.2, 88.7 vs 67.6, and 59.0 vs 49.6%.
  The pounce difference alone was inconclusive. Damage taken fell from
  20.7 to 14.3 HP across the three. `known_peek` improved 49.2 → 59.4%.
- Six rush scenarios including `wounded_rusher`: Cascade 87.4% vs Tenacious
  88.5%, −1.11pp (CI −3.3 to +1.1). Ranged exchanges account for the gain.
  Cascade advances to a direct comparison and fresh rematches.

## 2026-12-14 21:32 — finding a vertical opening

- `pilot-20261214-cascade-duels-shards8`, 512 rounds × 6 pairings, 3,072
  bouts, 625 draws, zero no-contact. Kestrel adds a jump to Cascade when an
  opening is probable above the current obstruction. The decision uses the
  last sighting. Release requires a current view of the opponent.
- Overall Kestrel 60.5%, Cascade 56.0%, Vault 51.0%, Tenacious 32.5%.
  Kestrel vs Tenacious 298–92–122 (70.1%), vs Vault 245–178–89 (56.5%),
  vs Cascade 221–172–119 (54.8%). In the direct Tenacious pairing, Kestrel
  averaged 10.8 shots and 19.1 HP taken vs 9.2 shots and 31.8 HP taken.
- Of 7,348 jump peeks by Kestrel, 2,163 led to a release during the jump.
  In 28 bouts (all Maze) it tried at least 15 times with no jump release.
  The following broad round-robin used this initial version. For the retest,
  check the opening each tick at jump height and seek a new lane after two
  unsuccessful attempts from the same angle.

## 2026-12-14 21:37 — 24-profile round-robin across generations

- `pilot-20261214-generations-shards8`, 276 pairings × 64 fights, 17,664
  bouts. Verified two bouts **per side, per arena, per pairing** on all 16
  arenas. No equipment bonuses. Each variant played 1,472 bouts. There were
  2,935 draws (2,922 timeouts), zero no-contact bouts and 146 bouts with
  no shots by either side, 137 of those on Maze.
- The last two columns give the row's score in its 64 direct fights
  against the named opponent. `aggregated/matchups.csv` and `matchups.svg`
  contain the full matrix. See the [run command](tournament/README.md#24-profile-comparison).

| Rank | Profile | W–L–D | Score | vs Tenacious | vs Kestrel |
|---:|---|---:|---:|---:|---:|
| 1 | `edge_rotate_kestrel` | 1100–167–205 | 81.7% | 83.6% | — |
| 2 | `edge_rotate_cascade` | 1027–215–230 | 77.6% | 67.2% | 46.1% |
| 3 | `edge_rotate_flow` | 999–218–255 | 76.5% | 61.7% | 46.1% |
| 4 | `edge_rotate_vault` | 991–235–246 | 75.7% | 60.2% | 43.0% |
| 5 | `edge_rotate_strike` | 788–403–281 | 63.1% | 47.7% | 32.0% |
| 6 | `edge_rotate_tenacious` | 771–394–307 | 62.8% | — | 16.4% |
| 7 | `edge_rotate_bound` | 754–409–309 | 61.7% | 57.8% | 28.1% |
| 8 | `planner` | 803–490–179 | 60.6% | 43.8% | 13.3% |
| 9 | `hybrid` | 786–493–193 | 60.0% | 39.1% | 14.8% |
| 10 | `edge_peek` | 735–453–284 | 59.6% | 49.2% | 16.4% |
| 11 | `edge_rotate_sweep` | 711–467–294 | 58.3% | 46.9% | 26.6% |
| 12 | `utility` | 671–552–249 | 54.0% | 35.9% | 18.0% |
| 13 | `planner_tempo` | 687–587–198 | 53.4% | 30.5% | 11.7% |
| 14 | `kiter_finish` | 515–454–503 | 52.1% | 46.1% | 31.2% |
| 15 | `planner_global` | 667–666–139 | 50.0% | 32.8% | 10.9% |
| 16 | `kiter_jink` | 471–478–523 | 49.8% | 51.6% | 28.9% |
| 17 | `guard` | 336–903–233 | 30.7% | 21.9% | 4.7% |
| 18 | `legacy_aim` | 327–948–197 | 28.9% | 16.4% | 3.1% |
| 19 | `guard_mutual` | 303–944–225 | 28.2% | 16.4% | 6.2% |
| 20 | `legacy` | 311–964–197 | 27.8% | 16.4% | 3.9% |
| 21 | `kiter_search` | 293–965–214 | 27.2% | 10.2% | 7.0% |
| 22 | `kiter` | 266–1011–195 | 24.7% | 10.9% | 10.2% |
| 23 | `orbit` | 202–1078–192 | 20.2% | 7.8% | 2.3% |
| 24 | `evasive` | 215–1235–22 | 15.4% | 1.6% | 0.0% |

- Kestrel had a positive record in all 23 matchups, including 60–1–3 vs
  Legacy, 54–5–5 vs Planner Tempo, 48–5–11 vs Tenacious and 30–25–9 vs
  Cascade. The top four were all new profiles with both timed peeks and
  predictive footwork. Kestrel's weakest layout was Maze (73.4%); its
  strongest was Pillars (89.1%). The decisive-game Bradley–Terry fit,
  controlling for spawn side, put Kestrel +241 Elo relative to Tenacious.
  Use the larger focused runs for individual matchups.
- Restricting the comparison to the same 19 older opponents (1,216 fights
  per profile), Tenacious scored 69.3% and Kestrel 85.8%. Kestrel won 964
  of these games outright vs 716 for Tenacious.

## 2026-12-14 21:38 — limit unproductive jump peeks

- `pilot-20261214-kestrel-retest`, 512 fresh fights with Tenacious, 16 per
  side on each map. Revised Kestrel 326–81–105, 73.9% (CI 70.9 to 76.9%).
  It fired at least once in every bout. Jump releases rose from 576/2,428
  attempts to 664/1,992 compared with the previous 512 direct bouts. Fights
  with ≥15 jumps and no jump release fell from 12 to 4 (just one on Maze).
  Maze timeouts remain common: 44/64 vs 42/64. This is a check on behaviour,
  not evidence of a significant score change vs the first Kestrel.

## 2026-12-14 21:41 — full Kestrel confirmation

- `pilot-20261214-kestrel-confirm-shards8`, 192 rounds × 25 scenarios × 3
  candidates, 14,400 fights with 1,096 draws and zero no-contact bouts.
  Rematches used both sides of each map with the same schedule per candidate.
  Intervals measure rematch uncertainty on this suite.

| Test | Bouts/profile | Tenacious | Cascade | Kestrel | Kestrel − Tenacious (pp, 95% CI) |
|---|---:|---:|---:|---:|---:|
| All 25 | 4,800 | 79.0% | 87.8% | 88.3% | +9.35 (+8.3 to +10.4) |
| Original 23 | 4,416 | 81.0% | 88.7% | 89.8% | +8.82 (+7.8 to +9.9) |
| Six melee rush tests | 1,152 | 86.9% | 88.1% | 88.2% | +1.35 (−0.4 to +3.1) |
| Three player proxies | 576 | 63.8% | 80.1% | 77.3% | +13.54 (+9.4 to +17.7) |
| `player_proxy` | 192 | 79.2% | 86.2% | 88.8% | +9.64 (+4.3 to +14.9) |
| `player_strafe` | 192 | 69.3% | 88.8% | 88.8% | +19.53 (+12.6 to +26.5) |
| `player_pounce` | 192 | 43.0% | 65.4% | 54.4% | +11.46 (+2.4 to +20.5) |

- W–L–D: Tenacious 3564–781–455, Cascade 4045–417–338, Kestrel 4089–408–303.
  Kestrel won 85.2% outright, up from 74.3%. Bouts in which the ranger never
  fired fell from 231 to 70. Of its 5,389 non-sprinting dodges, 1,575 used
  a jump. Separately it released 2,000 shots during 6,057 vertical peeks.
  Kestrel vs Tenacious: mean damage taken 10.4 vs 14.8 HP, duration 25.3 vs
  29.9 seconds, movement planning 28.2 vs 33.0 μs/tick. Kestrel also gained
  on `hp_disadvantage` (85.2 vs 56.5%), `blind_corner` (73.2 vs 56.0%) and
  `known_peek` (58.9 vs 50.3%). There was no clear melee rush difference.
- Against Cascade, Kestrel was +0.55pp overall (CI −0.3 to +1.4) and −2.78pp
  on the three proxies (CI −6.3 to +0.8). In `player_pounce` it trailed by
  10.94pp (CI −19.0 to −2.8), although only 38/192 fights had a jump peek.
  Check this separately with more rounds before interpreting that difference.

## 2026-12-14 21:44 — player-proxy rematches and default

- `pilot-20261214-kestrel-players-shards8`, 6,912 fresh bouts. Each candidate
  played each proxy 768 times: 24 starts per side on every one of 16 arenas.
  There were 593 draws and zero no-contact bouts.

| Test | Tenacious | Cascade | Kestrel | Kestrel − Tenacious (pp, 95% CI) |
|---|---:|---:|---:|---:|
| `player_proxy` | 76.6% | 86.8% | 88.5% | +11.91 (+9.0 to +14.8) |
| `player_strafe` | 67.3% | 89.0% | 88.0% | +20.64 (+16.9 to +24.4) |
| `player_pounce` | 40.0% | 59.4% | 60.6% | +20.57 (+16.4 to +24.8) |
| All three | 61.3% | 78.4% | 79.0% | +17.71 (+15.6 to +19.8) |

- W–L–D: Tenacious 1282–760–262, Cascade 1717–408–179, Kestrel 1745–407–152.
  Kestrel took 13.55 HP per bout vs Tenacious's 20.22. The apparent disadvantage
  vs Cascade on `player_pounce` did not repeat (+1.17pp, CI −2.8 to +5.2).
  Pooling both runs' proxy bouts, Kestrel and Cascade were essentially tied
  (−0.05pp, CI −1.6 to +1.5). These are scripted opponents, not human players.
- Decision: promote `edge_rotate_kestrel` for its clear improvement over the
  previous default across player proxies and the full suite, plus its stronger
  direct duel results. Keep Cascade selectable. The build and all 45 required
  GameTests passed with Kestrel as default.

## 2026-12-15 00:25 — human-held peeks, eating movement and late sword switches

- A human session (`play-20261214-223312`, 12 rounds) exposed a round-5
  failure: Kestrel began inching around a tree with a bow already drawn while
  the player held a full draw aimed at the expected opening. The arrow landed
  while the ranger's body was visible but its own eye line was still blocked.
- The first fix waited behind cover while any opponent held a prepared bow,
  then resumed after the estimated arrow flight. The player noticed the
  patience while aiming (`play-20261214-232332`: canopy-only 16-round old/new
  sample: player beat old Cascade 4–0 and split new 2–2; beat old Kestrel 1–3
  but split new 3–1), but bot traces showed why waiting alone was too passive:
  - `pilot-20261214-234531-shards8`, 128 direct fights per pair: new Kestrel
    30–63–35 and new Cascade 32–63–33 against their old versions. New profiles
    spent 13.7% of samples stationary while using a bow vs 10.3% old, with
    stationary draw runs reaching 23.8 samples vs 9.2 and peek shots falling
    from 2.82 to 1.02 per bout.
  - `pilot-20261214-234721-shards8`, 64 rounds × 25 scenarios: new Kestrel
    84.0% vs 89.3% old; new Cascade 81.8% vs 86.8% old. In `locked_angle` new
    profiles drew all 64 bouts while old won all 64; trace round 1537 showed
    the ranger using its bow 99% of ticks, moving 1.4 blocks in 1,600 ticks
    and firing zero shots. New draws also rose sharply on `blind_corner` and
    `equal_forest` against `edge_rotate_sweep`.
- Decision: do not wait out a held draw. When the opponent has a near-ready
  bow at a timed-peek opening, the ranger changes to the opposite side before
  stepping out; the first switch is deterministic for tests and later switches
  are random. The same rule runs against players and mobs. Final validation:
  - `pilot-20261215-001832-shards8`, 128 rounds × 25 scenarios: Kestrel
    88.12% vs 88.31% before; Cascade 86.66% vs 86.89% before (paired 95% CI for
    Kestrel vs old Kestrel −0.19pp, −1.3 to +0.9). No major regression.
  - `pilot-20261215-002205-shards8`, 256 direct rounds: new Kestrel 49.4%
    (97–100–59) vs old Kestrel; new Cascade 53.1% (108–92–56) vs old Cascade.
- Canopy traces showed bread meals holding the ranger still for all 32 ticks
  (16 two-tick samples; usually 0.00–0.2 blocks moved). Eating now uses the
  normal item-use speed slowdown (0.2×, matching a player eating) while
  steering away or toward cover; a new `meal_move` GameTest checks motion and
  the slowdown.
- Traces also showed players closing rapidly while still holding a bow and
  switching to a sword at contact. `chargingMelee` no longer requires a weapon
  other than a bow, and `rushesMelee` is used where a held bow previously
  missed the threat. `rush_bow` tests an unarmored bow-holding closer. The
  default kit comment now correctly says iron armor.
- All 48 required GameTests pass.

## 2026-12-15 02:10 — player bow mechanics and partial-shot experiments

- The ranger's bow now follows ordinary player mechanics: `BowItem`'s
  nonlinear charge curve, one-degree launch spread, inherited shooter motion,
  full-charge critical arrows, the player shoot sound and bow durability. The
  mob-arrow path (fixed speed, difficulty-scaled damage, no critical roll) was
  removed. Ammunition is still infinite for now, as requested. A GameTest
  compares partial and full ranger launches directly against the vanilla
  charge speed and critical flag.
- A shared partial-shot policy first checks for a collision-free predicted
  player arrow, enough damage to apply knockback, a clean damage cooldown,
  and no raised shield. It rejects long or speculative shots, does not replace
  a nearly completed full draw, and only fires when waiting would lose the
  shot. Five isolated profiles test the reasons: `weak_escape` (close melee
  combo break and a short retreat sprint), `weak_window` (cover/opening about
  to close), `weak_evade` (incoming arrow dodge), `weak_lethal` (armor-adjusted
  guaranteed finisher), and `weak_knockback` (sprint interrupt). A sixth
  profile, `weak_best`, combines escape and knockback for anti-melee play.
- An earlier screen was invalid because the weak profiles did not inherit
  Kestrel's jump-peek path (`ManeuverPlan` used an exact profile identity
  check). All final runs below use the corrected inheritance. Telemetry
  records weak shots, charges, hits and per-trigger counts; killing blows are
  undercounted in `weakHits` because the target disappears before the next
  observation, so score is the primary outcome measure.
- `pilot-20261215-weak-final-wave1-rr-shards8`: 256 rounds × 15 pairings,
  3,840 bouts. Kestrel scored 51.4%; escape 48.0% (−2.3pp, 95% CI −6.2 to
  +1.6), window 50.9% (+0.4pp, −3.5 to +4.3), evade 49.7% (−1.6pp, −5.6 to
  +2.3), lethal 49.6% (−3.2pp, −7.1 to +0.8), knockback 50.4% (−0.2pp, −4.1
  to +3.7). Escape and knockback fired only once and zero times respectively
  against bow-using round-robin opponents once the safety gates were applied.
- `pilot-20261215-weak-final-wave1-scen-shards8`: 128 rounds × 25 scenarios ×
  6 profiles, 19,200 bouts. Kestrel scored 88.0%; escape 88.4% (+0.41pp, CI
  −0.8 to +1.6), knockback 88.1% (+0.06pp), lethal 87.9% (−0.14pp), evade
  87.7% (−0.34pp), window 87.6% (−0.44pp). Escape landed 931 of 1,189 partial
  shots and reduced mean contact damage from 4.12 to 3.78 HP, but its melee
  rush results were mixed (armored −5.1pp, spiral −6.6pp; weapon switch +5.5pp,
  zig-zag +3.1pp). Window landed 768 of 1,012 but did not improve overall score.
- `pilot-20261215-weak-wave2b-rr-shards8` (256 rounds, 1,536 bouts) and
  `pilot-20261215-weak-wave2-scen-shards8` (128 rounds × 25 × 4, 12,800
  bouts) compared escape, knockback and `weak_best` against Kestrel. In the
  scenario suite Kestrel scored 88.4%, escape 88.2% (−0.14pp, CI −1.3 to
  +1.0), knockback 87.9% (−0.52pp, −1.7 to +0.6) and `weak_best` 87.8%
  (−0.61pp, −1.7 to +0.5). `weak_best` landed 996 of 1,283 partial shots but
  was also slightly behind in the round-robin and lost 5.9pp on `armored_rush`
  and 4.3pp on `spiral_rush`.
- Decision: keep `edge_rotate_kestrel` as the default with player bow
  mechanics; none of the partial-shot profiles improved the overall or melee
  evidence enough to promote, so they remain selectable experiments. The
  player-bow change and the failed weak-shot promotion are both covered by
  the GameTest suite (50 required tests pass).

## 2026-12-15 04:13 — global approaches and melee controls

- Baseline `pilot-20261215-035950` and final `pilot-20261215-041233`:
  `-Prounds=32 -Ptraces=false -Pprofiles=edge_rotate_kestrel,edge_rotate_cascade,edge_rotate_tenacious -Pscenarios=raider`
  (baseline used the same five IDs explicitly). Raider **wins** went from
  38/480 (5 draws) to 204/480 (no draws). Per 96 bouts: open 13→63,
  flank 4→32, shadow 9→21, undercroft 8→56, cutoff 4→32. Final: 436
  reached melee and 427 landed a hit. Mean per-bout search cost 35 µs/tick.
  At first sampled reach, raiders still at full HP won 141/188; those
  below 12 HP won 8/122. This split is observational, not a controlled trade.
- `pilot-20261215-040447`: initial 800-bout screen against Kestrel. Adaptive
  reached melee in 93% vs the curve control's 73%, but won only 29/160.
  `pilot-20261215-040634` traces exposed a 3-block ledge stall. Allowing
  vanilla-safe drops, retrying from other angles and taking immediate contact
  instead of waiting for a jump raised adaptive wins to 70/160 vs Kestrel
  in `pilot-20261215-040753`. The combined change also includes perception,
  movement and shield timing; the full improvement cannot be attributed to
  route search alone.
- `pilot-20261215-041139`: 320 melee diagnostic bouts with the regular kits,
  Kestrel without a bow and a two-block start. The two raider profiles
  (`raider` and `raider_adaptive`) together went 64/64 at both 20 and 15 HP
  in stationary trades and 0/64 at both 10 and 5 HP. They won 64/64 mobile
  contact bouts at full health. Three ranger hits cost 11.3 HP in the
  stationary test. These are repeated deterministic controls, not evidence
  for win probabilities against humans.
- Decision: retain existing stats. Promote `raider_adaptive` to default melee
  and use `raider_ghost` in the shadow scenario. Retain the curve profiles
  as controls and `edge_rotate_pathfinder` as an experimental ranger. In
  `pilot-20261215-041354`, Pathfinder went 35–30 with 31 draws against
  Kestrel (52.6% score). Too small a sample to change the ranger default.

## 2026-12-15 04:56 — Falcon mixed-combat screen

- Extracted the adaptive raider's direct interception, exposure-aware routing
  and alternate approach into `Pursuit`. The ranger keeps its equipment,
  movement, attack reach, 20-tick swing cooldown and Kestrel cover cycle.
  Falcon evaluates the approach before Kestrel takes an escape path, checks
  for a viable full draw, and respects damage cooldown at contact. Only a
  visible opponent updates the pursuit estimate.
- `pilot-20261215-falcon-alpha-rr-shards8`: 128 rounds per pair, 1,280 bouts.
  The spectator server occupied port 25566; shard 0 was recovered on 25666.
  All eight shards verified after re-aggregation. Kestrel and Falcon scored
  53.5% each across the field, selective 51.1%, duelist 47.7%, pressure 44.2%.
  Direct W/L/D vs Kestrel: Falcon 47/56/25, selective 46/55/27, duelist
  52/55/21, pressure 48/63/17. None won the direct comparison.
- Across the 512 direct bouts, 344 had no Falcon commitment, 96 had at
  least one commitment but no melee hit, and 72 connected. Scores were
  41%, 42% and 81% respectively. These groups are selected by outcome of
  the approach, not evidence that forcing more approaches wins.
- Follow-up `edge_rotate_falcon_prime`: check progress before spending a
  second draw's worth of time chasing, retain useful bow charge against
  retreating opponents, and take short visible openings. Use consecutive
  sightings for motion lead: vanilla grounded velocity already includes
  friction and downward gravity. A closing shield can delay a prepared
  shot until the guard drops.
- `pilot-20261215-falcon-alpha-scen-shards8`: 64 rounds × 24 scenarios
  × 5 profiles = 7,680 bouts. Kestrel scored 80.7%, selective 82.0%
  (+1.30pp, CI −0.7 to +3.3), duelist 81.0% (+0.33pp), Falcon 79.4%
  (−1.27pp), pressure 78.8% (−1.92pp). All four intervals include zero.
  Duelist had the highest raider score, 63.1% vs Kestrel's 58.9%.
  `pilot-20261215-falcon-alpha-legacy-shards8`: 64 rounds × 6 older
  rush scenarios × 5 profiles = 1,920 bouts. Scores were 99.2–100%;
  these opponents leave little room to distinguish the variants.
- `pilot-20261215-falcon-prime-screen`: Prime 146–73 with 37 draws
  vs Kestrel (64.3% score; 128 side-swapped pairs). Arrow damage was
  30.70 vs 22.84 HP/bout; sword damage was 0.35 vs 0.36. The advantage
  here was ranged. Only 15 of 228 sword engagements produced a hit.
- `pilot-20261215-falcon-prime-rush`: after adding the shield hold,
  32 rounds × 8 scenarios × 2 profiles = 512 bouts. Raider score 73.4%
  vs 63.8% (+9.69pp, CI +0.8 to +18.6); player proxies 79.7% vs 80.7%
  (−1.04pp, CI −12.3 to +10.2). Against raiders Prime scored 3.34
  sword hits vs 2.61, with 11.25 vs 8.98 sword damage and 7.76 vs 9.54
  arrow damage. In contrast to the bow duels, 2.85 of 3.43 commitments
  per bout connected. This is a screen, not an isolated shield comparison.

## 2026-12-15 05:03 — Late sword reveal and mixed-combat controls

- `edge_rotate_falcon_feint` retains Prime's shot timing and lead, but
  keeps the bow idle in hand while closing until within 4.5 blocks and
  uses the duelist's spacing between swings.
- `pilot-20261215-falcon-melee-control`: 32 rounds × 8 scenarios × 3
  profiles, 768 bouts. Against the five raiders, `edge_rotate_falcon_prime:bow`
  scored 24.1%, Prime 62.5% (+38.4pp, CI +29.5 to +47.4), Feint 71.3%
  (+47.2pp, CI +39.5 to +54.9). Both mixed profiles landed 3.28 sword
  hits per raider bout. Across the three player proxies both scored 77.1%
  vs 74.5% for the control; both intervals include zero. Removing the
  sword also bypasses the opening, shield timing and pursuit decisions.
  This measures the mixed policy as a whole, not just sword damage.
- `pilot-20261215-falcon-beta-rr-shards8`: 192 rounds/pair, 576 bouts.
  Prime beat Kestrel 97/69/26 (57.3%), Feint beat Kestrel 106/65/21
  (60.7%), and Prime beat Feint 92/76/24 (54.2%). Prime equipped the
  sword 1.02 times per bout vs Feint's 0.44, with 20.8% vs 30.3% of
  approaches connecting. These comparisons do not establish a clear
  winner between the two Falcons.
- `pilot-20261215-falcon-beta-scen-shards8`: 64 rounds × 24 scenarios
  × 3 profiles = 4,608 bouts. Both Falcons scored 83.8% vs Kestrel's
  80.4% (Prime +3.39pp, CI +1.3 to +5.4; Feint +3.39pp, +1.2 to +5.5).
  Raider scores were Prime 68.0%, Feint 65.9%, Kestrel 56.6%; player
  proxies 75.0%, 80.7%, 75.3%. Selected Feint for confirmation for its
  lower switch count, higher conversion and performance against the
  player proxies and Kestrel. Both variants regressed by 18.8pp on
  `layered_aperture`, motivating a focused armored-archer check.

## 2026-12-15 05:08 — Falcon Feint against Kestrel

- `pilot-20261215-falcon-final-rr`: Feint won 284, lost 182 and drew 46
  (55.5% outright wins; 60.0% score, 95% CI 56.1–63.8% over 256
  side-swapped pairs). Arrow damage was 28.54 vs 22.80 HP/bout, sword
  damage 1.29 vs 0.92, planning 20.23 vs 21.39 µs/tick. Feint scored
  80.5% on hills and 71.1% in mazes, but only 32.8% on peaks (32 bouts).
- `pilot-20261215-falcon-angle-shards8`: 640 bouts. Avoiding long charges
  into armored archers still left `layered_aperture` at 85.2% vs 100%.
  The three player proxies scored 81.5% vs 72.4%. After this check, Feint
  also retained protected peeks and required a second sighting in the open
  against non-rushing armored archers. The direct duel uses unarmored rangers.
- Selected Feint as the default based on the direct confirmation and the
  24-scenario screen. Build and all 60 GameTests passed with Feint as default.
- `pilot-20261215-falcon-final-legacy`: 64 rounds × 6 rush scenarios × 2
  profiles, 768 bouts. Feint won 383/384 (99.74%) vs Kestrel's 379/384
  (98.70%). Feint matched or beat Kestrel in all six scenarios, taking
  7.47 vs 9.13 contact damage per bout.
- `pilot-20261215-falcon-final-scen-shards8`: 256 rounds × 24 scenarios
  × 2 profiles, 12,288 bouts, 0 verification problems. Feint scored
  85.3% vs Kestrel's 81.5% (+3.85pp, paired 95% CI +2.8 to +4.9).
  Raiders scored 66.7% vs 58.1% (+8.55pp, CI +5.4 to +11.7); the three
  player proxies scored 83.0% vs 76.6% (+6.38pp, CI +3.1 to +9.7).
  Feint averaged 5.28 shots, 0.88 melee hits, 3.39 sword damage and
  19.66 arrow damage per bout, vs Kestrel's 5.84, 0.60, 2.11 and 20.95.
  Its largest gains were `raider_open` (+21.3pp), `player_pounce`
  (+10.5pp), `blind_corner` (+10.2pp), `known_peek` (+10.0pp) and
  `raider_flank` (+8.8pp). Regressions included `locked_angle`
  (−2.9pp, CI −5.7 to −0.2) and `pressure_mirror` (−4.3pp, CI −9.1
  to +0.5).

## 2026-12-17 00:49 — Merlin: perception, spatial prediction and two-turn lookahead

- Baseline: use `4a7a4f0` for the historical Feint implementation and the
  archived experimental presets. The control in these runs is the recompiled
  Feint with shared observation fixes, including distinguishing a torso view
  from a partial sighting and observing opponent timing during maneuvers.
- Focused schedule: `raider_undercroft`, `raider_open`, `known_peek`,
  `player_pounce`, `equal_forest` and `blind_corner`. These are selected
  problem cases, so the scores are not comparable to the 24-scenario average.
- `pilot-20261217-004907`: 32 rounds × 6 scenarios × 5 profiles, 960 bouts.
  Feint 71.1%, `merlin_sight` 70.1%, `merlin_space` 59.1%, `merlin_plan`
  64.1%, `merlin` 55.2%. Merlin relocated 4.94 times per bout. This first
  screen included a pursuit veto in the spatial stage; it does not isolate
  the effect of spatial search alone.
- Made pursuit an explicit proposal, scored only feasible interceptions,
  kept productive draws and introduced a cooldown after moving.
  `pilot-20261217-005152`: 96 rounds × 6 scenarios × 2 profiles, 1,152 bouts.
  Merlin 67.9% vs Feint 72.1% (−4.25pp, CI −8.5 to −0.0). Merlin relocated
  1.20 times per bout and used 17.7 vs 13.7 µs of planning per bout tick.
  `pilot-20261217-005316`: Merlin 118 wins, 97 losses, 41 draws directly
  against Feint (54.1%, paired 95% CI 48.8–59.4%). The traces included 185
  scored decisions with no alternative to continuing ranged play.

## 2026-12-17 00:56 — Merlin: restrict searches to real decisions

- Skip single-action decisions, protect a maneuver already in progress, and
  let the ordinary controller try the first escape. Penalize destinations
  the opponent could reach first. Keep both options in the trace when the
  planner rejects a proposed pursuit.
- `pilot-20261217-005618`: 96 rounds × 6 scenarios × 2 profiles, 1,152 bouts.
  Merlin scored 68.7% vs Feint 71.2% (−2.52pp, CI −6.7 to +1.7).
  `raider_undercroft` improved to 57.3% vs 49.0% (+8.3pp, CI −4.2 to
  +20.8), but `player_pounce` fell to 56.2% vs 71.9% (−15.6pp, CI −25.4
  to −5.9). `equal_forest` and `blind_corner` combined had 9 Merlin timeouts
  vs 7 for Feint. Both averaged 16.1 µs of planning per bout tick. Merlin
  averaged 0.83 decisions, 0.40 relocations and 7.43 reaction samples per bout.
- `pilot-20261217-005620`: 512 direct bouts. Merlin won 195, lost 239 and
  drew 78 (45.7% score, 95% CI 42.0–49.4% over 256 side-swapped pairs).
  Planning cost 19.9 vs 18.4 µs/tick. All 573 decisions in the summaries
  were present in the two-tick traces and had at least two scored options.
- Decision: keep Feint as default. The two direct runs used different
  policies; do not pool them. The focused results do not support promotion
  or demonstrate a gain from learning alone. Keep the four cumulative
  presets available for further comparisons.

## 2026-12-17 02:50 — Tactical arena mapset and focused Merlin vs Feint

- Added `-Pmapset=standard|tactical|all` with 16 tactical arenas (four
  variants each of `castle`, `ramparts`, `spans`, `towers`). Scenarios with
  standard-only arena filters fall back to the active mapset's full pool.
  `tactical_arenas` GameTest passes all variants with `sinks=0`.
- `pilot-20261217-022911-rr-standard-shards8`: 256 rounds/pair, 7 profiles,
  5,376 bouts. Feint 56.1%, Merlin 54.9%, `merlin_v1` 52.6%, `merlin_space`
  51.3%, `merlin_plan` 50.8%, `merlin_sight` 49.6%, Kestrel 34.6%. Merlin
  was −3.8pp vs Feint (CI −7.3 to −0.3); direct Feint–Merlin 94–124–38
  (Merlin 55.9% score).
- `pilot-20261217-023429-rr-tactical-shards8`: same schedule on tactical.
  `merlin_plan` 53.6%, `merlin_v1` 53.5%, Feint 52.7%, Merlin 52.0%,
  `merlin_sight` 51.3%, `merlin_space` 49.6%, Kestrel 37.3%. Merlin −0.6pp
  vs Feint (CI −4.3 to +3.0); `merlin_v1` +4.4pp, `merlin_plan` +2.5pp.
  Peeks roughly doubled, timeouts and mean distance lower (22.6 vs 26.5
  blocks). Spawn-side bias was much larger (left −22.2pp vs −9.3pp).
- `pilot-20261217-023240-scen-tactical-shards8`: all 23 scenarios on
  tactical, 64 rounds × 2 profiles, 3,072 bouts. Merlin 80.0% vs Feint
  79.8% (+0.2pp, CI −1.9 to +2.3). Merlin gains: `player_pounce` +14.1pp,
  `erratic_mobile` +12.5pp, `hp_disadvantage` +8.6pp. Feint gains:
  `raider_cutoff` −14.1pp (CI −25.9 to −2.2), `raider_open` −9.4pp,
  `player_strafe` −8.6pp.
- Focused head-to-heads, 4,000 bouts each (500/server):
  - `pilot-20261217-023802-focus-standard-shards8`: Feint 1684 – Merlin
    1682, 634 draws (50.0% each).
  - `pilot-20261217-024105-focus-tactical-shards8`: Merlin 1812 – Feint
    1710, 478 draws (Merlin 51.3%). Merlin led `castle` 53.2%, `spans` 51.5%,
    `towers` 51.5%; Feint led `ramparts` 51.1%.
  - `pilot-20261217-024333-focus-tactical-plan-shards8`: Feint 1820 –
    `merlin_plan` 1788, 392 draws (Feint 50.4%). Plan led `castle` 50.6%,
    `spans` 51.2%, `towers` 52.0%; Feint led `ramparts` 55.5%.
- Tactical set compresses Feint's overall edge and rewards positioning;
  base Merlin is the strongest Merlin variant overall, with `merlin_plan`
  slightly stronger on three tactical layouts but much weaker on `ramparts`.

## 2026-12-17 03:08 — Merlin: draw footwork and full-body exposure

- Changes: `merlin` keeps `merlin_v1` as its predecessor. Added full-body
  firing exposure checks, short lateral steps that preserve a draw, short-lane
  steps for one-block gaps, a walkable return-to-cover score for firing spots
  and covered routes for longer flanks. Cover selection favors a deeper
  protected tuck for meals. During eating, `tuck` keeps its deadline alive so
  the original approach timeout no longer expires in cover. Added observer-side
  exposure telemetry (`exposedSamples`, `idleExposedSamples`, `clippedSamples`,
  `longestExposedIdle`, `closeShots`, `coveredFlanks`). Added GameTests
  `merlin_footwork`, `merlin_shadow` and `merlin_corridor`; a meal test was
  deferred after it reached an intended aggressive lane.
- `pilot-20261217-025305`: 3,072 direct bouts on all 32 arenas (1,024 per
  pairing, side-swapped rematches). Merlin 451–402–171 vs `merlin_v1`
  (52.39% score, paired 95% CI 49.92–54.87; tactical 51.27% CI 48.24–54.30,
  standard 53.52% CI 49.61–57.42). Merlin 431–445–148 vs Feint (49.32% CI
  46.57–52.07; tactical 51.66% CI 47.87–55.45, standard 46.97% CI
  43.00–50.95). On tactical layouts: castle 53.12%, ramparts 52.73%, spans
  46.88%, towers 53.91% (Merlin vs Feint).
- Exposure in direct play fell while close-range output held: vs `merlin_v1`
  idle-exposed share 14.65% vs 19.53%, mean longest exposed idle 14.4 vs 20.8
  ticks, close-shot share 31.73% vs 31.60%. Vs Feint: idle 13.85% vs 22.17%,
  longest idle 13.2 vs 21.5 ticks, close shots 29.24% vs 27.62%. Planning
  averaged 24.15 vs 17.28 µs/tick vs `merlin_v1` and 22.50 vs 14.48 vs Feint.
- `pilot-20261217-025325`: 8 scenarios × 64 rounds/profile from the tactical
  and standard sets, 1,024 bouts/profile. Merlin 82.5%, `merlin_v1` 81.2%,
  Feint 81.5%; paired vs `merlin_v1` +1.32pp (CI −1.3 to +3.9), vs Feint
  +0.98pp (CI −1.6 to +3.6). Combined idle-exposed share 14.59% vs 21.21%
  (`merlin_v1`) and 21.64% (Feint); close-shot share 55.79% vs 56.32% and
  54.92%. Scenario score on tactical maps 79.04% vs 79.82% (`merlin_v1`) and
  76.82% (Feint); standard 84.53% vs 81.95% and 84.30%.
- Decision: keep Feint as default and `merlin` experimental. Footwork and
  body protection cut exposed idle time across both harnesses and improved
  the direct matchup vs `merlin_v1`, but the confidence intervals cross zero
  against Feint overall and Merlin still trails on standard maps.
  Follow-up: give `merlin_meal` a deterministic stance/health setup before
  re-enabling it. All 67 registered GameTests passed; that meal test is not
  registered.

## 2026-12-17 — Merlin: side shots, dodges and elevation

The old `merlin` is now `merlin_v2`. Scores include half a win for a draw.
The statistical runs below use `HEAP=1100M TRACES=false ./tournament/parallel.sh`
with eight servers, 16 arenas, 1,600 ticks and ordinary gear. Each name is
the `STAMP` in `tournament/results/pilot-<STAMP>-shards8/`. Use
`python3 tournament/analyze_merlin.py RUN --profile ID --terrain --outcomes`
for direct fights and `python3 tournament/analyze_scenarios.py RUN --paired
--reference merlin_v2` for shared opponents. Approximate 95% intervals treat
each side-swapped rematch pair as one observation. They describe repeat
play on these layouts. The screens tested multiple candidates; use the
separate confirmation runs for effect sizes.

### Screening

- `pilot-heights-traces` (384 fights, 32 per scenario and candidate):
  neither Feint nor v2 reached deck height in `high_ground`. The original
  camper in `tower_assault` lost too readily. Replaced it with v1 before
  scoring variants. This pilot and the first standard screen predate the
  fix that preserves telemetry across target acquisition.
- `merlin-tempo-standard` (`MAPSET=standard`, 1,024 per pair, 6,144 fights):
  `merlin_tempo` scored 51.0% against v2 (48.5–53.6%), `merlin_adaptive`
  52.1% (49.5–54.7%). Across their opponents, tempo lost 94.1 charge
  ticks per fight vs v2's 93.9. The intervention count alone overstates
  its value. Adaptive changed about five releases per fight.
- `merlin-heights-screen` (`MAPSET=heights SCENARIOS=heights`, 192 rounds,
  8,064 fights): Feint 53.1%, v2 54.2%, adaptive 55.9%, flank 58.2%,
  height 58.6%, tempo 58.9%, and an initial four-way combination 58.4%.
  This early `merlin` combined tempo, height, flank and adaptive. In
  `high_ground` it averaged 6.39 high shots vs 0.11 for v2, with four
  timeouts vs 26, but first contact took 101 vs 24 ticks. In 32 more
  `high_ground` fights from `pilot-merlin-climb-trace` (128 fights total)
  the combination reached deck height by first contact in 30 and still
  sampled at deck height after contact in 22. Sight often interrupted
  the route before its final node. Added `overlookGains` to separate
  grounded height gain from exact arrivals.
- `merlin-angles-tactical` (`MAPSET=tactical`, 384 per pair, 5,760 fights):
  `merlin_angle` 69.7% in the pool, `merlin_evade` 54.8%, the four-way
  combination 45.3%, height 44.4%, v2 43.6%, Feint 42.2%. Angle scored
  74.9% vs v2 (71.2–78.6%), including 66.7% castle, 67.7% ramparts,
  82.3% spans and 82.8% towers. Against v2, 4.19 of 7.97 shots per fight
  used a side ray. Evade alone drew 109 of 384 against v2. Tested the
  two together as `merlin_duel`. Kept adaptive and flank out of the
  next combination because the first combined policy showed little
  improvement over v2 on these layouts.
- `merlin-duel-standard` (`MAPSET=standard`, 512 per pair, 5,120 fights):
  the new `merlin` (angle, evade, tempo and height) scored 74.1% against
  v2, 74.9% against Feint, 63.2% against angle, and exactly 50% against
  duel (194–194–124). Aim and dodging drove the improvement here. Against
  v2, Merlin fired 17.07 vs 14.78 arrows per fight, dealt 28.86 vs 14.44
  arrow HP and lost 82.93 vs 89.67 charge ticks. Maze and hills accounted
  for 73 of the 91 draws in this matchup.
- `pilot-merlin-angle-trace`: 128 tactical fights with this build vs v2.
  The new ranger took 490 side shots and used `dodge` in 108 fights.
  On spans it started a climb in all 32, reaching three blocks above its
  starting height after contact in 27, with 61 such shots. All 15 draws
  involved active exchanges (at least 15 shots by Merlin). Compare with
  `pilot-20261217-024833`: no post-contact rises of three blocks from spawn
  in 192 historical tactical fights. Inspect with
  `python3 tournament/analyze_merlin.py RUN --traces`.
- `pilot-merlin-ranged-trace`: 96 standard fights against v2. Maze and hills
  accounted for 12 of 16 draws. In `hills-2`, rounds 13, 45, 77 and 78
  ended with 61 arrows per side and both archers at full health. In the first
  three of these, the enemy had 18–19 ticks of charge at every sample just
  before Merlin fired. Both could dodge during the same recovery window.

### Confirmation

- `merlin-confirm-heights`, 9,216 fights:

  ```sh
  ROUNDS=384 HEAP=1100M TRACES=false MAPSET=heights SCENARIOS=heights \
    PROFILES=merlin,merlin_duel,merlin_v2,edge_rotate_falcon_feint ./tournament/parallel.sh
  ```

  | Scenario | Merlin | Duel | v2 | Feint |
  |---|---:|---:|---:|---:|
  | Bridge duel | 92.6% | 93.4% | 51.7% | 51.3% |
  | Crossfire | 91.9% | 92.2% | 50.4% | 49.9% |
  | High ground | 88.7% | 86.1% | 50.3% | 49.1% |
  | Recovery pressure | 94.5% | 95.4% | 74.9% | 68.1% |
  | Stair ambush | 76.0% | 71.1% | 65.1% | 65.1% |
  | Tower assault | 52.0% | 57.8% | 43.8% | 41.7% |
  | Overall | 82.6% | 82.7% | 56.0% | 54.2% |

  Merlin gained 26.61 percentage points vs v2 (CI +24.3 to +28.9).
  Compared with duel, −0.04 points (−1.9 to +1.8); 55 draws vs 89 and
  46.5 vs 36.3 µs of measured planning per tick. The two extra tactics
  gave no clear overall score gain. They changed how the fights played
  out: on `high_ground`, Merlin fired 6.22 high shots per bout vs 0.03
  for duel, with six timeouts vs 23. First contact took 101 vs 24 ticks.
  Across all six scenarios, 478 of 749 climbs gained three grounded
  blocks, with nine arrivals at the chosen spot. `tower_assault` remains
  the weakest scenario for both new candidates.
- `merlin-confirm-standard`, 6,144 fights:

  ```sh
  ROUNDS=1024 HEAP=1100M TRACES=false MAPSET=standard \
    PROFILES=merlin,merlin_v2,edge_rotate_falcon_feint,merlin_rhythm ./tournament/parallel.sh
  ```

  Merlin scored 75.10% vs v2 (72.9–77.3%; 18.0% draws) and 76.22% vs
  Feint (74.0–78.5%; 16.7% draws). Against v2 it fired 16.58 vs 14.05
  arrows, dealt 28.47 vs 13.74 arrow HP and lost 76.89 vs 87.78 charge
  ticks per fight. The left side scored 44.3% in this pairing.

  `merlin_rhythm` experimentally delayed the next draw by 6–10 ticks after
  repeated misses at similar draw timing. It scored 51.66% head-to-head
  against Merlin (49.3–54.0%), 74.17% against v2 and 75.24% against Feint.
  In `hills-2` against v2 and Feint it changed timing in 127 of 128 fights
  but still timed out 123 times vs Merlin's 124. Keep it separate. The
  traces identified a correlation; changing cadence alone did little to
  break the stalemate.
- `merlin-confirm-scenarios`, 9,216 fights, all 24 original scenarios:

  ```sh
  ROUNDS=96 HEAP=1100M TRACES=false MAPSET=standard SCENARIOS=all \
    PROFILES=merlin,merlin_duel,merlin_v2,edge_rotate_falcon_feint ./tournament/parallel.sh
  ```

  | Group | Per candidate | Merlin | Duel | v2 | Feint | Merlin − v2 (95% CI, pp) |
  |---|---:|---:|---:|---:|---:|---:|
  | All | 2,304 | 92.1% | 92.2% | 86.6% | 87.3% | +5.5 (+4.1 to +6.9) |
  | Player proxies | 288 | 89.1% | 89.8% | 84.2% | 86.5% | +4.9 (+0.3 to +9.4) |
  | Raiders | 480 | 74.2% | 74.7% | 70.2% | 67.4% | +4.0 (−0.5 to +8.4) |

  Every fight reached contact. Merlin and Duel each drew 18. Their
  overall difference was −0.13 points (−1.31 to +1.05). `known_peek`
  improved from 52.6% for v2 to 90.1% for Merlin. Check `player_pounce`
  and `raider_undercroft` in future runs: Merlin trailed Duel by 5.7
  and 5.2 points respectively, though neither difference was conclusive.
  Measured planning time was 60.3 µs/tick for Merlin, 47.0 for Duel
  and 44.7 for v2. These timings include server contention.
- `pilot-merlin-confirm-tactical`, 768 fights on one server:

  ```sh
  ./gradlew runTournament -Pmapset=tactical -Prounds=128 -Ptraces=false \
    -Pprofiles=merlin,merlin_duel,merlin_v2,edge_rotate_falcon_feint
  ```

  Merlin scored 75.78% against v2 (70.2–81.3%) and 82.81% against
  Feint (76.4–89.3%). Duel scored 78.12% and 83.98% respectively.
  Head-to-head Merlin scored only 40.23% against Duel (32.8–47.7%),
  with 19.5% draws and 20.07 vs 24.90 arrow HP. The weakest layout was
  `towers` (29.7%, just 32 fights). Side effects were large: the left
  fighter scored 33.2% in the pairing. Repeat with more pairs and
  separate draw protection from climbing before changing either.

### Selection and limitations

Across 12 campaigns, 51,168 new fights included 736 with traces. Keep
the tactical build as `merlin`: it tied Duel head-to-head on standard
maps and closely matched it across both shared-opponent suites while
using more elevation. The tactical head-to-head deficit, extra planning
time and delayed contact on `high_ground` are real costs to investigate.
Keep Feint as the default until the new movement has been tested by
players. No new human matches were recorded. The [follow-up plan](docs/merlin-investigation.md)
includes blinded sessions, targeted experiments and suggested thresholds.

All 74 required GameTests passed, including the player role swap on every
Heights layout. The final telemetry correction ignores floating-point
noise between eye and body centers when counting `shoulderSightTicks`;
earlier runs slightly overcount this field, even on controls. Release
counts (`shoulderShots`) and combat behavior are unaffected.

## 2026-12-17 19:25 — Merlin investigation: reproducible traces and isolated variants

- Base revision: `af19a89` plus the uncommitted investigation telemetry,
  `merlin_duel_draw`/`merlin_duel_height` diagnostic presets and the rejected
  `merlin_patient`/`merlin_lane` controls in this working tree.
- Equipment and harness: standard ranger kit (melee and bread enabled), 8 parallel
  shards with 16 concurrent arenas per shard, 1,100 MB heap per shard, sprint on,
  tick limit 1,600. Every run below used the same gear and side swaps; raw result
  directories are local and gitignored under `tournament/results/`.
- Changes recorded before the runs: trace-only `shots.jsonl` (projectile UUID,
  side shot ID, launch tick/position, chosen aim sample, expected flight, observed
  block/entity/expiration, damage, closest approach and observer target positions),
  `plan.jsonl` survey/combat samples, `overlook*` stop/route metrics and
  `survey*`/`combat*` search counters. The AI never reads either trace file.
  `merlin_duel_draw` adds only `KEEP_DRAW` to Duel; `merlin_duel_height` adds only
  `OVERLOOK` to Duel. `merlin_patient` delays retrying a failed survey until the
  ranger moves; `merlin_lane` adds a covered relocation after five unanswered
  arrows when the bow is empty and the opponent has just released.

| Run | Profiles | Mapset / scenarios | Rounds/pairing | Traces | Result directory |
|---|---|---|---:|---|---|
| tactical baseline | `merlin,merlin_duel,merlin_v2` | `tactical` | 1,024 | false | `pilot-merlin-baseline-tactical-shards8/aggregated` |
| tactical replay | `merlin,merlin_duel` | `tactical` | 128 | true | `pilot-merlin-tactical-trace-shards8/aggregated` |
| heights replay | `merlin,merlin_duel` | `heights` / all 6 heights scenarios | 32 | true | `pilot-merlin-heights-trace-shards8/aggregated` |
| standard long-range | `merlin,merlin_v2` | `standard` | 128 | true | `pilot-merlin-ranged-trace-20261217-shards8/aggregated` |
| close confirmation | `merlin,merlin_duel,merlin_v2,edge_rotate_falcon_feint` | `player_pounce,raider_undercroft,raider_cutoff` | 512 | false | `pilot-merlin-close-512-shards8/aggregated` |
| close trace | same four | same three | 32 | true | `pilot-merlin-close-trace-shards8/aggregated` |
| close isolation | `merlin,merlin_duel,merlin_duel_draw,merlin_duel_height` | same three | 256 | false | `pilot-merlin-close-isolated-shards8/aggregated` |
| heights isolation | `merlin,merlin_duel,merlin_duel_height,merlin_patient` | `heights` / all 6 | 128 | false | `pilot-merlin-heights-isolated-shards8/aggregated` |
| lane screen | `merlin,merlin_lane` | `standard` / `all` 24 scenarios | 128 | false | `pilot-merlin-screen-lane-shards8/aggregated` |
| lane direct | `merlin,merlin_lane,merlin_duel` | `standard` | 512 | false | `pilot-merlin-lane-direct-shards8/aggregated` |

### Results

- **Tactical reproduction.** In 1,024 fights, Merlin scored 47.56% against Duel
  (paired 95% CI 45.0–50.1%, 21.1% draws); the left-side score in that pairing was
  33.7% when Merlin was left and 38.6% when Duel was left, so the arena side effect
  remained large. Per layout Merlin scored 48.6% (`castle`), 49.4% (`ramparts`),
  44.0% (`spans`) and 51.8% (`towers`); the earlier 29.7% `towers` reading did not
  reproduce at 256 fights/layout. Merlin beat v2 78.27% and Duel beat v2 77.39%.
  Planning time on the baseline was 45.1–43.2 µs/tick for Merlin–Duel, 28.3–27.4
  for Merlin–v2 and 24.0–22.6 for Duel–v2; timings are sensitive to contention.
- **Tactical trace (128 fights).** Merlin scored 45.31% against Duel (CI
  37.2–53.5%, 20.3% draws). Trace-observed 2-tick first health drops (median ticks,
  Merlin/Duel): `castle` 297/298, `ramparts` 140/159.5, `spans` 478/706.5,
  `towers` 438/398. Median ticks from the end of a dodge to the next own release
  (Merlin/Duel): `castle` 57/32, `ramparts` 47/35, `spans` 21/21, `towers` 49/44.
  Share of Merlin shots launched at least 2 blocks above the target and hit rate:
  `castle` 13 shots/53.8%, `ramparts` 69/47.8%, `spans` 651/10.9%, `towers`
  57/24.6%. The `spans` climbing trace had 649/684 Merlin shots from ≥5 blocks
  above the defender (71 hits); most misses passed the defender and struck the
  deck/parapet behind. Merlin made 0.03/0.72/1.59/0.38 climb runs per fight on
  `castle`/`ramparts`/`spans`/`towers`; exposed share of the 40 ticks after a
  climb was 0.55/0.71/0.56/0.35. Shot-outcome blocks were 44%/67%/88%/74% by
  layout (Duel 44%/55%/77%/74%). `merlin` was slower to return fire after a dodge
  on three layouts, but `spans` was the layout where both climbed and stalled.
- **Heights replay (384 traced scenario fights).** Merlin 81.5% vs Duel 79.2%
  (paired difference +2.34pp, CI −4.2 to +8.9; 15 draws). Scenario highlights:
  `high_ground` 81.2% vs 93.8% (first contact 101 vs 24 ticks; 6.03 vs 0.00 high
  shots/fight), `stair_ambush` 81.2% vs 59.4% (+21.9pp, CI +4.1 to +39.7),
  `tower_assault` 53.1% vs 42.2% (CI −10.5 to +32.4). Overlook starts were 0.36
  per fight overall, growing to 1.25 on `high_ground` (14.2 route nodes, 6.09
  grounded blocks gained per fight, 98.2 committed ticks); stop reasons summed to
  contact 0.20, danger 0.03, replaced 0.00, deadline 0.12 and arrival 0.01 per
  fight. `high_ground` averaged 1.25 climb starts per fight and `stair_ambush`
  0.50; the visible cost was delayed first contact and exposed post-climb ticks.
- **Isolated height/draw changes.** On the 256-round close suite, Duel scored
  70.8%; `merlin_duel_draw` 71.2% (+0.39pp, CI −3.7 to +4.5) and
  `merlin_duel_height` 69.5% (−1.37pp, CI −5.2 to +2.5) were effectively neutral;
  Merlin (both changes) was 68.4% (−2.47pp, CI −6.3 to +1.4), not evidence of a
  simple draw-protection cause. On 128-round heights scenarios, `merlin_duel_height`
  scored 79.9% vs Duel 80.9% (−1.04pp, CI −4.4 to +2.3): `high_ground` improved
  +4.7pp while `tower_assault` fell 10.6pp (high shots 5.6 vs 0, first contact 101
  vs 24). `merlin_patient` scored 79.9% vs Merlin 82.6% (−2.67pp, CI −5.9 to +0.6)
  and did not improve climb gains or contact time; reject the longer retry.
- **Standard long-range trace (128 fights, Merlin vs v2).** Merlin 81.25% (CI
  74.3–88.2%, 14.1% draws). `hills` had 8/16 draws (50%), `maze` 10/16 (62.5%).
  `hills-2` produced 8/8 timeouts: Merlin averaged 54.4 shots/fight, 424/435
  (97.5%) ended as `block`, only 10 hit entities (79 damage over 8 fights) and
  6/8 fights had zero Merlin damage. `maze-1/2` had 5/8 draws each, with 83% of
  Merlin shots ending as blocks. Median launches within 2 blocks of the previous
  launch were 51.6/fight on `hills-2` and 22.0/fight on each maze copy; only
  8/520 hills and 5/413 maze blocked shots passed within 0.5 blocks of the
  defender (`closestBox`), so most block outcomes were misses that struck terrain
  behind the moving defender, not immediate rail clipping. There were 7/16
  zero-damage fights on hills (both profiles) and 3/16 (Merlin) vs 10/16 (v2) on
  maze; healing erased some damage in 7/16 and 6/16 fights respectively. Survey
  searches were absent on hills/maze (`sAttempt` 0) but costly on other layouts
  (p50 1.3–1.9 ms, p95 4–11 ms per call in traced fights); `planUs` was
  contention-inflated and is not used for the decision.
- **Close pressure confirmation (1,536 fights/candidate across three scenarios).**
  `player_pounce`: Merlin 73.9% vs Duel 75.3% (−1.4pp, CI −5.7 to +3.0);
  `raider_undercroft`: 57.8% vs 59.6% (−1.8pp, CI −7.2 to +3.6);
  `raider_cutoff`: 75.0% vs 81.4% (−6.4pp, CI −11.0 to −1.9). Overall Merlin
  68.9% vs Duel 72.1% (−3.19pp, CI −5.9 to −0.4); Feint 64.9% and v2 60.9%.
  Traced 32-round diagnostics (Merlin/Duel medians or means): `player_pounce`
  contact 1/1, first own hit 25/25, late cancels 0.44/0.56, charge lost 18.6/22.1,
  sword switches 0.38/0.44, contact damage 1.9/2.0, escapes 0.38/0.50.
  `raider_cutoff` contact 17/16, first hit 61/52.5, loss before first shot
  2.58/1.97 HP, late cancels 0.22/0.44, charge lost 19.4/24.8, sword switches
  3.16/2.94, contact damage 20.9/21.7, escapes 0.47/0.34. `raider_undercroft`
  contact 79/86.5, first hit 114.5/139.5, loss before first shot 7.43/4.35 HP,
  late cancels 0.38/0.31, charge lost 29.1/29.2, sword switches 3.81/3.97,
  contact damage 24.9/24.4, escapes 0.22/0.25. The close deficit therefore remains
  real, chiefly on `raider_cutoff`; draw protection alone did not create it.
- **Lane-change screen.** Against the same 24 scenario opponents at 128 rounds,
  `merlin_lane` scored 92.5% vs Merlin 93.0% (−0.41pp, CI −1.4 to +0.6) but
  increased draws (32 vs 23) and timeouts (29 vs 21), and the forest/maze/mobile
  subset was −1.64pp (CI −3.0 to −0.3). Direct 512-round standard games gave
  `merlin_lane` 49.32% vs Merlin (CI 45.7–52.9%, 25.2% draws), with hills 51.6%
  draws and maze 73.4% draws; it did not break the hills/maze stalemates. Player
  proxy `player_pounce` rose to 81.6% vs 73.4% in the 128-round screen, but the
  overall and hills/maze evidence rejects keeping the change.
- **Decision.** Keep `merlin` as the tactical candidate and Feint as default.
  Keep `merlin_duel_draw` and `merlin_duel_height` as diagnostic controls;
  retain `merlin_patient` and `merlin_lane` only as rejected experimental
  controls (no default/profile change). The strongest actionable signals are
  the replicated `raider_cutoff` deficit, the zero-evasion long-range standoffs
  on `hills-2`/maze (shots miss moving targets and hit terrain behind), and the
  `high_ground` contact delay; immediate rail clipping is not the dominant
  failure. The proposed player sessions and blinded blocks still require a
  human player and were not run; no difference in fun or readability is claimed.
- **Verification.** All 74 GameTests passed after the telemetry, diagnostic
  presets and rejected controls were added.

## 2026-12-17 23:00 — changed `heights` map: home overwatches and central dais

- **Map changed before these runs.** Each spawn now has a raised home
  overwatch reached by two coverless, one-wide bridges (spawn-side and
  perpendicular arena-side), and one contested two-tier dais occupies the
  centre. Results below are on the modified map and are not comparable with
  earlier `heights` runs.
- **Falcon Feint vs Merlin scenario pilot** (`pilot-20261217-225119`):
  `-Pmapset=heights -Pscenarios=heights -Prounds=32`
  `-Pprofiles=edge_rotate_falcon_feint,merlin -Ptraces=true`, 384 bouts.
  Merlin 71.6% vs Falcon 59.6% (paired +12.0pp, CI +4.6 to +19.3). Largest
  scenario gaps: `high_ground` +31.2pp, `recovery_pressure` +20.3pp,
  `crossfire` +14.1pp; `stair_ambush` −9.4pp (not significant).
- **Four-profile head-to-head** (`pilot-20261217-225412`): same map, no
  scenarios, `-Pprofiles=merlin,merlin_duel,merlin_v1,edge_rotate_falcon_feint`
  `-Prounds=64 -Ptraces=true`, 384 bouts, 60 draws. Overall score: Merlin Duel
  77.3%, Merlin 66.7%, Merlin v1 29.4%, Falcon 26.6%. Direct scores (draws
  half): Merlin 45.3% vs Duel 53.1%; Merlin 81.3% vs v1 18.8%; Falcon 26.6%
  vs Merlin 73.4%; Duel 90.6% vs v1 9.4%; Falcon 13.3% vs Duel 86.7%;
  Falcon 39.8% vs v1 60.2%.
- **Four-profile scenario confirmation** (`pilot-20261217-225704`): heights
  scenarios, 128 rounds, `-Ptraces=false`, 2,688 bouts, 215 draws. Overall:
  Merlin 76.6%, Duel 75.8%, Falcon 55.3% (Merlin +21.3pp, Duel +20.5pp vs
  Falcon); Merlin v1 58.3% over its three non-self scenarios. Duel led
  `tower_assault` (55.9% vs Merlin 49.2%); Merlin led `crossfire` (84.0% vs
  78.5%) and `recovery_pressure` (93.4% vs 89.1%).
- **Decision:** keep the modified `heights` layout. All 74 GameTests passed,
  including heights reachability and zero one-way sinks.

## 2026-12-17 — Merlin strongpoints and firing slots

The previous `merlin` is now `merlin_v3`. All tests in this section use the
revised arena. Scores count draws as half. The scenario comparisons use the
same opponents, layouts and sides, with the two sides kept together for the
approximate 95% intervals. Runs are under `tournament/results/`.

- **Diagnosis:** in `pilot-20261217-225412` and `pilot-20261217-225119`, Merlin
  visited either home overwatch in 5 of 384 bouts and the central dais in
  67. Counts use two-tick samples, subtract the arena origin from world
  positions and include the platform's raised cover. The six-scenario
  confirmation `pilot-20261217-225704` recorded 154 overlook starts and
  zero exact arrivals; 28 climbs gained at least three blocks. A sighting
  could interrupt navigation even on an otherwise useful route.
- **Search isolation:** `pilot-watch-isolation-shards8/aggregated` (2,816
  bouts, 64 rounds per candidate and scenario). Four candidates played all
  six `heights` and five `strongpoints` scenarios. Across the five melee
  starts, the opening survey alone (`merlin_watch`) scored 69.7%, combat
  search alone (`merlin_defence`) 70.3%, v3 70.3%, and both together
  (`merlin` in this run, now `merlin_post`) 78.4%, +8.13pp [2.4, 13.8].
  Across all eleven starts, the combined change was +2.56pp [−1.2, 6.3].
- **Firing slots:** `pilot-slots-check` (128 direct Heights bouts).
  `merlin_slots` scored 62.5% against v3 [54.9%, 70.1%], including 15.6%
  draws. It released 1.73 shots per bout at the additional head and ankle
  samples. Both sides used the usual bow, ammunition, charge and spread.
- **Combination:** `pilot-watch-combined-shards8/aggregated` (4,224 bouts,
  128 rounds). `merlin` in this run combined the two searches, firing slots
  and a bridge escape, now `merlin_castle`. It scored 76.1% vs v3 71.0%
  (+5.08pp [2.2, 7.9]) and slots alone 74.6%. Versus v3, the melee subset
  gained 4.22pp [−0.2, 8.6] and the ranged subset 5.79pp [2.1, 9.5].
  In `watch_race` the combined candidate fired 2.03 shots per bout from
  the overwatch. In `watch_breach` it fell once per bout and scored only
  50.8%; a rusher already on the bridge remains dangerous.
- **Opening tradeoff:** `pilot-watch-v4-direct` (128 rounds per pair, no
  scenarios). The combination scored 46.9% against v3 and just 35.2%
  against Duel, while v3 scored 48.8% against Duel. Beginning every fight
  by descending from a raised spawn to climb another tower was costly.
  `pilot-watch-pressure` (48 rounds on the three proxies and five raider
  scenarios, after adding a cheap terrain check) gave 80.7% vs v3 82.3%
  (−1.56pp [−5.7, 2.6]). No clear advantage on that suite.
- **Detours:** `pilot-watch-mixed-shards8/aggregated` (128 rounds per pair).
  Rejecting openings that descend at least three blocks (`merlin` in this
  run) recovered 53.5% vs v3 and 49.6% vs Duel. But it visited the
  overwatch in only 2.7% of bouts and scored 77.3% against the adaptive
  raider. `merlin_castle` reached the overwatch in every bout and scored
  95.3% against the same raider, vs 70.3% for v3. Shortening a long
  approach's guard to just 32 ticks (`pilot-watch-scout-shards8/aggregated`)
  scored 68.8% against the raider and 43.0% against v3. Discarded.
  The restricted opening scored 48.8% against v3 on standard and tactical
  arenas (`pilot-watch-v4-other`, 256 bouts, 22.7% draws).
- **Breach:** `pilot-watch-brace-shards8/aggregated` (1,024 bouts). A
  proactive diagonal sprint when a return hit could send Merlin over an
  edge still led to a fall in every `watch_breach` bout, and lost 4.79pp
  [−9.0, −0.6] across four melee starts. Removed that maneuver.
- **Guard duration:** `pilot-watch-shift-shards8/aggregated` (1,280 bouts,
  128 per pair). After a long approach, holding for up to 290 ticks
  (`merlin_sentry` in this run) scored 89.8% against the adaptive raider,
  54.7% against v3 and 50.4% against Duel. Switching to a second angle
  partway through a 250-tick hold (`merlin` in this run) scored 88.7%,
  53.1% and 42.6%, respectively. The two guards drew 37.5% head-to-head.
  Selected the simpler 290-tick guard for `merlin`. The original 150-tick
  combination remains available as `merlin_castle`.

### Confirmation of the selected Merlin

All four runs below used the final profile, with traces disabled. The
scenario groups share layouts and sides within a run. Repeated matches
use the same 16 Heights layouts; the intervals describe match variation
on these maps. No human playtest was performed.

| Run and selection | Bouts per candidate | Merlin | v3 | Difference and paired 95% interval |
|---|---:|---:|---:|---:|
| `pilot-watch-final-shards8`, all eleven starts | 1,408 | 78.6% | 71.6% | +7.03pp [4.2, 9.8] |
| Original `heights` group | 768 | 80.6% | 73.8% | +6.84pp [3.2, 10.5] |
| `strongpoints` group | 640 | 76.2% | 68.9% | +7.27pp [2.9, 11.7] |
| Melee subset across both groups | 640 | 79.8% | 71.2% | +8.67pp [4.3, 13.0] |
| `pilot-watch-final-pressure-shards8`, five raiders and three player proxies | 512 | 82.1% | 79.1% | +3.03pp [−1.0, 7.0] |

Across the eleven starts, draws fell from 67 to 47 with no missed contacts.
Merlin fired 1,466 shots from the overwatches vs 243 for v3. In `watch_race`
it reached one in 86/128 bouts vs 0/128 and fired 2.13 shots per bout from
there. The largest gain was `stair_ambush` (78.9% vs 59.0%). It still fell
in every `watch_breach` bout, scoring 60.9% vs 53.9%. `recovery_pressure`
was slightly lower (89.8% vs 90.6%). The pressure suite was mixed, including
84.4% vs 93.8% on `raider_shadow` and 72.7% vs 78.1% on `player_pounce`.

`pilot-watch-final-direct` ran on one server with 16 concurrent arenas,
128 rounds for each of six pairings, from the normal Heights spawns.
Merlin reached an overwatch in 384/384 fights vs 8/384 for v3. Against the
adaptive raider, Merlin won 110/128 (85.9%) vs v3's 81/128 (63.3%), with
no draws. It took 8.64 vs 15.47 HP in contact. Merlin scored 53.9% against
v3 [45.0%, 62.8%] and 56.3% against Duel [48.3%, 64.2%], with 12.5%
and 15.6% draws respectively. Neither direct bow comparison establishes
superiority. Total measured planning time divided by total bout ticks
was 34.5 µs for Merlin and 22.1 µs for v3 per ranger tick. These are elapsed
times for instrumented planning, excluding the rest of the server tick.

`pilot-watch-final-other` used all 32 standard and tactical arenas, 256
direct bouts against v3. Merlin scored 57.6% [52.6%, 62.7%] (60.2% standard,
55.1% tactical). Draws were common at 30.1%.

```sh
ROUNDS=128 TRACES=false MAPSET=heights SCENARIOS=heights,strongpoints \
  PROFILES=merlin,merlin_v3 ./tournament/parallel.sh
./gradlew runTournament -Pmapset=heights -Pmode=both -Pmelee=raider_adaptive \
  -Pprofiles=merlin,merlin_v3,merlin_duel -Prounds=128 -Ptraces=false
```

All 75 required GameTests passed, including visibility through narrow
openings, broken crossings, stair approach times, guard expiry and
reachable starts in both roles.
