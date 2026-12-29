# SDD ledger — plan: docs/superpowers/plans/2026-12-17-modern-gauge-phase1.md

Executed inline on 2026-12-28 on branch epic-74519 (no worktree, no commits, nothing built or run, per the user's standing preferences).

## Rulings

- Ruling: tests written but NOT run, no red-then-green evidence — standing preference "no intermediate builds, no commits; user builds at the end" overrides the skill's per-step test runs — cost if wrong: compile or assertion errors surface only at the user's build; pixel-geometry assertions in ModernGaugeTest are the likeliest to need tuning.
- Ruling: the modern faces extend `VSGauge` directly (like `BulletGraphGauge`), not `DefaultFullVSGauge` — the inherited pipeline needs a panel image, needle art and a label background, scales fixed fields on every `adjust()`, and squares the size in `AssemblyImageService.getGaugeAssembly` — cost: the label-font sync across same-size gauges (`adjustValueLabelFont`) is not reused; the value font is fitted per gauge instead.
- Ruling: SVG delivery enabled by a marker on `ModernVSGauge` in `AssemblyImageService.getGaugeSVG` (was `instanceof DefaultVSGauge` only), and a null SVG graphics now falls back to the raster image — cost: a behaviour change in the gauge image path; only modern faces are affected.
- Ruling: SVG canvas uses the scaled content size, not the pixel size, so a non-square face is not pinned to the top-left of a larger canvas — cost: content alignment now follows the host div's flex alignment, like the PNG path.
- Ruling: face ids use picker prefix ids 11000, 11010, 11020, 11040, 11050 (full ids 11006, 11016, 11026, 11046, 11056); the flat instrument (11036) is deferred by the user.
- Ruling: modern colours come from `VizContext.of(VizMark.MODERN_LIGHT|DARK)` helpers (`VSChartPaletteDefaults`, `VSObjectChromeDefaults`), light or dark follows the assembly's own `VizContext`; only change to existing code is a new public `VSObjectChromeDefaults.inkColor(ctx)` — the plan's earlier "format foreground" derivation is replaced (Amendment 2). Format foreground and CSS `GAUGE_VALUE_FILL` are not consulted — cost: author text-colour overrides do not apply to modern faces in Phase 1.
- Ruling: NO target tick on the arc and ring faces — the dialog only exposes Target for the Bullet face, `targetValue` defaults to "80" for every gauge (so a tick would appear everywhere), and its XML round trip writes `targetValue` but reads `target` (default "8"), so "blank means off" is unreliable. The modern bullet draws its target like the existing Bullet does; the dialog's Target field and the gradient hide/show now follow `isTargetSupported()` (faces 90820 and 11050) — cost: no target on dials until the persistence quirk is fixed.
- Ruling: the modern default is NOT seeded into new gauges. `seedChromeDefaults` also runs on every restore (`reseedAfterRestore`) and on Modernize/Revert, and the mark is stamped after the info is constructed, so seeding the face would flip existing gauges or author choices. The faces are selectable in the picker; making one the default for new modern assemblies needs a creation-time hook (follow-up) — cost: Task "seed modern defaults" of Amendment 2 is not done.
- Ruling: `rangeGradient` defaults to true for every gauge (`RangeOutputVSAssemblyInfo.gradientValue = "true"`), so a modern face with no ranges shows the tonal sweep by default, not solid. The earlier "gradient off by default" idea applies only to the mockups — cost: default modern gauges are tonal-gradient; authors can untick Gradient.
- Ruling: the arc faces draw the gradient as one chord-direction `LinearGradientPaint` (the only gradient the SVG path supports). On a ring the colour does not follow the arc; that limitation is shown in `gauge-server-vs-client.html`.
- Ruling: not done: Task 8b flat instrument (deferred), static glow, caption text, status labels (ranges have no names), wizard recommendation (Task 9 decision), client renderer.

## Tasks

- Task 1-4 (faces, style, arc, value colour, dot, texts): code written (ModernVSGauge, ModernGaugeStyle, ModernArcVSGauge, gauge.xml faces, svg/modern panels); tests in ModernGaugeTest; NOT RUN.
- Task 5/5a (centre value, degrade ladder): in ModernVSGauge.ladder and the faces; ladderThresholds test; NOT RUN.
- Task 6 (dark via VizContext): ModernGaugeStyle.of; NOT RUN.
- Task 7 (alt text): VSGaugeModel.summary/getSummary, vs-gauge-model.ts, vs-gauge.component.html, 2 Vitest tests, VSGaugeModelSummaryTest; NOT RUN.
- Task 8a (gradient semantics): ModernGaugeStyle.gradientStops + Face.valuePaint; tests; NOT RUN.
- Task 8b (ring): face 11020 via ModernArcVSGauge; flat instrument deferred.
- Task 8c/8d (progress bar 11040, bullet 11050): classes + tests; dialog Target/gradient follow isTargetSupported(); NOT RUN.
- Seeding task: NOT DONE (see ruling).

## Final review (fresh code-reviewer subagent, read-only; nothing compiled or run)

- Final: fixed gradientStops used `activeBand >= 0` although a default gauge has range rows but no colours, so the stops were identical — now requires a coloured band — test tonalGradientGetsDarkerAlongTheArc (not run).
- Final: fixed pointer dot covered the minimum start dot — dot skipped at rate 0 — test valueAtTheMinimumStillShowsAStartDot (not run).
- Final: fixed three tests sampled pixels under the pointer dot or the bullet target tick (valueAboveTheMaximum..., tonalGradient..., bulletHonoursAllFiveRangeRows) — samples moved clear of them (not run).
- Final: fixed dead import in ModernProgressBarVSGauge and the misplaced Javadoc around VSObjectChromeDefaults.inkColor.
- Final: minor (deferred): SVG canvas uses the int-truncated content size, up to 1 px smaller than the assembly, and the drop shadow option silently does nothing on modern faces (the shadow merge looks for the first path or circle in the blank panel).
- Final: minor (deferred): svgOutputContainsTheTrackAndTheValueArc needs a Batik SVGSupport implementation on the core test classpath; if absent it fails at assertNotNull (verify on first run, then assume or skip).
- Final: the reviewer hand-verified exact-pixel assertions for the semicircle sweep, band and explicit colours, 240 and ring, progress bar and bullet bar/target.
