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
