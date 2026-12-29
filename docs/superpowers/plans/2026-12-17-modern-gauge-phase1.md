# Modern Gauge Face Family (Phase 1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a "modern" gauge face (thin neutral track, rounded value arc, outer threshold band, pointer dot, target tick, large centre value) that is drawn in code by the existing server renderer, so it works for viewer, PNG, PDF and email export and appears in the existing face picker.

**Architecture:** One new renderer class, `ModernArcVSGauge extends DefaultFullVSGauge`, plus transparent placeholder SVG assets so the inherited panel/needle/label pipeline runs unchanged. The new class overrides only the `fillHighlight` hook (track, value arc, target tick) and the needle drawing (pointer dot). Thresholds reuse `fillRanges`; the value label reuses `DefaultFullVSGauge.drawValueLabel`. No new assembly, dialog, or property is introduced.

**Tech Stack:** Java 21, Java2D / Batik SVGGraphics2D (`SVGSupport`), JUnit 5 + Spring test context (same harness as `RangeGradientEndColorTest`), Angular 19 + Vitest for the one frontend change.

**Spec:** `docs/gauge-research/gauge-implementation-analysis.md` (Phase 1 section), `docs/gauge-research/gauge-mapping-mockups.html` (cards A, B, D, G), and `docs/gauge-research/gauge-research.md` (design rules 1-15).

## Spike results this plan depends on (verified by reading code on branch `epic-74519`)

- `fillRanges` paints **static range bands from min to max**; it is not a progress fill (`DefaultVSGauge.fillRanges0`). The value is shown only by the needle today.
- A **value-progress arc primitive already exists**: `RotatedFullVSGauge.drawNeedleColor` calls `fillRange(...)` from the beginning angle to the value angle, using `info.getValueFillColor()`, else CSS `GAUGE_VALUE_FILL`, else a face default, configured by a `<valueFill fill radius width>` element in `gauge.xml`.
- `DefaultVSGauge.getContentImage` and `getContentSvg` both call `fillRanges`, `fillHighlight` (empty hook, `DefaultVSGauge.java:149`), `drawTicksAndValues`, then the needle. Both require `panelPath`; the SVG path also merges `needlePath`/`needleCirclePath` (`drawSVGNeedle`).
- `DefaultFullVSGauge` draws the centre value (font auto-fit, shared across same-size same-face gauges, `valueFmt` colour) and merges a label-background SVG (`labelPath`).
- **Face ids:** `VSGauge.getGauge(id)` adds the theme id; `PortalThemesManager.getColorTheme()` returns the constant `"granite"` (index 6). The picker lists only ids > 10000 (`VSGauge.getPrefixIDs`), and every such id ends in `6`. So one registered id per modern face is enough. Picker thumbnails are rendered by `GetImageController.processGetFaceImage` (`/getFaceImage/{type}/{id}`, value 90, 100x100), so a modern face appears automatically.
- **Only 14 faces are user-visible today, all `flat` theme.** The vista/real/alloy/glass art is reachable only through legacy ids (<= 10000) in old saved dashboards.
- **Range slots:** five rows plus a final blend colour (`RangeGradientEndColorTest`). Ranges have colours and values only; **there are no range names**, so a text status ("At risk") has no data source in Phase 1.
- `targetValue` is read only by `BulletGraphGauge` today.

## Global Constraints

- No new assembly type, no new dialog fields, no new persisted XML attributes on `GaugeVSAssemblyInfo`. Existing saved dashboards must render unchanged (old faces untouched).
- New face ids are > 10000 and end in `6`; chosen free prefixes: `1100` and `1101` (existing prefixes: 1001, 1011-1014, 1021, 1022, 1024, 1041, 1081, 1090-1092, 1300).
- Drawing must work on both `BufferedImage` Graphics2D and `SVGSupport` SVG Graphics2D. Do not use `BufferedImageOp` blur or glow in Phase 1 (SVG path does not support it; see the note in `DefaultVSGauge.fillRange` about `LinearGradientPaint`).
- Do not edit `gauge.xml` entries for existing faces. Do not change `GaugeVSAssemblyInfo.DEFAULT_FACE_ID` (10120) in this plan (see Task 9).
- Per project preferences: **no intermediate builds and no commits during execution**. Test commands below are for the final verification run by the user; steps that say "Run" are executed at that point. Source files follow the repo's CRLF line endings (see the `reference_repo_line_endings` memory); edit with tools that preserve CRLF.
- Java files carry the AGPL header used in sibling files. Use 3-space indentation like the surrounding code.
- Strings shown to users go through `inetsoft.util.Catalog`.

## Review Focus

- A gauge with **min >= max, or majorInc <= 0**, must render an empty panel, not throw (base class already guards; the override must not bypass it). Test pins no exception and a non-blank-or-blank image consistently.
- **Value outside [min, max]** (script-set, or data row beyond the range) clamps the arc to the ends; target outside the range draws no tick.
- **Value null or non-numeric / unbound gauge** renders an empty track, no value arc, no dot.
- **Tiny sizes** (e.g. 60x60) and non-square sizes keep the label inside the image; arc widths scale with `scale`.
- **Script-written ranges** that shrink or grow the band array (the #76909 / #78086 family) do not break the modern face and the value arc colour still follows the active band.
- **Dark dashboards:** with a light foreground colour on the format, track and ticks must stay visible (not fixed dark grey).

---

### Task 1: Face registration and renderer skeleton

**Files:**
- Create: `core/src/main/java/inetsoft/report/gui/viewsheet/gauge/ModernArcVSGauge.java`
- Create: `core/src/main/resources/inetsoft/report/gui/viewsheet/gauge/svg/modern/panel.svg`, `needle.svg`, `needleCircle.svg`, `label.svg` (each a transparent 200x200 `<svg>` with no shapes)
- Modify: `core/src/main/resources/inetsoft/report/gui/viewsheet/gauge/gauge.xml` (append two `<face>` entries after the last existing face, before `</VSGauge>`)
- Test: `core/src/test/java/inetsoft/report/gui/viewsheet/gauge/ModernArcVSGaugeTest.java`

**Interfaces:**
- Consumes: `DefaultFullVSGauge` (protected `parseXML`, `fillHighlight`, `drawNeedle`, `drawSVGNeedle`), `VSGauge.getGauge(int)`, `VSGauge.getPrefixIDs()`.
- Produces: `public class ModernArcVSGauge extends DefaultFullVSGauge`; face ids `11006` (240°, 200x200) and `11016` (180°, 200x130); test helper `static BufferedImage renderImage(GaugeVSAssemblyInfo info, int w, int h)` and `static Document renderSvg(...)` in the test class (copy the setup pattern from `RangeGradientEndColorTest.render(...)`, lines ~467-530: `VSGauge.getGauge(info.getFace())`, `setAssemblyInfo`, `setPixelSize`).

- [ ] **Step 1: Write failing tests** in `ModernArcVSGaugeTest`: `registersBothModernFaces()` asserts `VSGauge.getGauge(11006)` and `getGauge(11016)` are `instanceof ModernArcVSGauge`; `modernFacesAppearInPicker()` asserts `Arrays.asList(VSGauge.getPrefixIDs())` contains `"11000"` and `"11010"`; `rendersWithoutErrorAsImageAndSvg()` renders both outputs at 200x200 for an info with min 0, max 100, value 62 and asserts the image is 200x200 and the SVG document has a root `<svg>`.
- [ ] **Step 2: Run** `./mvnw test -pl core -Dtest=ModernArcVSGaugeTest` — expected FAIL (class and ids missing).
- [ ] **Step 3: Implement** the class (empty overrides, delegating to `super`), the four transparent SVGs, and the two `gauge.xml` faces: `<face classname="inetsoft.report.gui.viewsheet.gauge.ModernArcVSGauge" id="11006" center.x="100" center.y="100" width="200" height="200" angle="240">` with `<image>` pointing at the `svg/modern/*` files, `<range rangeRadius="96" rangeWidth="4" fillRanges="true" sRoundRanges="false"/>`, `<value valueRadius="0" .../>`, tick elements with `visible="false"`, and a `<label y="118" width="130" height="44">` with `<labelImage>svg/modern/label.svg</labelImage>`. `11016` is the same with `angle="180"`, `height="130"`, `center.y="105"`, `label y="62"`. Mirror attribute names exactly from face `10116` (gauge.xml lines 42-60).
- [ ] **Step 4: Run** the same command — expected PASS.

### Task 2: Track and rounded value arc

**Files:**
- Modify: `ModernArcVSGauge.java`; `gauge.xml` (add `<modern trackRadius="82" trackWidth="14"/>` child to both faces); `ModernArcVSGaugeTest.java`

**Interfaces:**
- Consumes: Task 1 skeleton; `fillRange(Graphics2D, Point2D center, double beginRadian, double endRadian, Color c1, Color c2, double radius, double width, boolean roundBegin, boolean roundEnd, boolean gradient)`; `getValueDrawingBeginRadian()`, `getRadianBetweenBeginAndEnd()`, `getTotalValue(GaugeVSAssemblyInfo)` (package-private static on `DefaultFullVSGauge`).
- Produces: `@Override public void fillHighlight(Graphics2D g)` drawing the full-span track then the value arc; parse of the `<modern>` element into fields `trackRadius`, `trackWidth` (both scaled in `setScale`, like `RotatedFullVSGauge.valueFillRadius/valueFillWidth`).

- [ ] **Step 1: Write failing tests**: `valueArcCoversProportionalSweep()` renders value 50 on min 0 / max 100 at 200x200 and samples pixels along the track radius: the pixel at 25% of the sweep has the value colour, the pixel at 75% has the track colour; `valueArcHasRoundedEnd()` asserts a pixel just past the arc end (inside the cap radius) is value-coloured while the same offset on a flat-cap render of the same face is not (compare to `roundEnd=false` by asserting the cap pixel alpha > 0).
- [ ] **Step 2: Run** `./mvnw test -pl core -Dtest=ModernArcVSGaugeTest` — expected FAIL.
- [ ] **Step 3: Implement** `fillHighlight`: draw the track with `fillRange(g, center, begin, begin - span, trackColor, trackColor, trackRadius, trackWidth, true, true, false)` and the value arc from `begin` to `begin - span * clampedRate` with round caps, using a placeholder value colour constant until Task 3. Clamp the rate to [0,1] using `getTotalValue`.
- [ ] **Step 4: Run** the test class — expected PASS.

### Task 3: Value arc colour rule

**Files:** Modify `ModernArcVSGauge.java`, `ModernArcVSGaugeTest.java`

**Interfaces:**
- Consumes: Task 2 `fillHighlight`; `GaugeVSAssemblyInfo.getValueFillColor()`, `getRanges()`, `getRangeRenderColors()`; `CSSDictionary` lookup as in `RotatedFullVSGauge.drawNeedleColor`.
- Produces: `private Color resolveValueColor(GaugeVSAssemblyInfo info, double value)` with this precedence: explicit `valueFillColor` > colour of the range band containing the value (bands are ascending upper bounds, ignore null colours, last band extends to max) > CSS `GAUGE_VALUE_FILL` > default blue `new Color(0x257DE0)`.

- [ ] **Step 1: Write failing tests**: `explicitValueFillColorWins()`, `valueColourFollowsContainingBand()` (ranges 40/70/100 with red/amber/green, value 62 → amber), `valueColourFallsBackToDefaultWhenNoRanges()`, and `scriptShortenedRangesStillPickBand()` (design ranges of 5 rows, then `setRanges`/`setRangeColors` with 3, value in the second band).
- [ ] **Step 2: Run** the test class — expected FAIL.
- [ ] **Step 3: Implement** `resolveValueColor` and use it in `fillHighlight`.
- [ ] **Step 4: Run** the test class — expected PASS.

### Task 4: Pointer dot and target tick

**Files:** Modify `ModernArcVSGauge.java`, `ModernArcVSGaugeTest.java`

**Interfaces:**
- Consumes: Task 2 geometry; `GaugeVSAssemblyInfo.getTarget()` and `getTargetValue()` (design-time string, blank when unset).
- Produces: overrides `drawNeedle(Graphics2D)` and `drawSVGNeedle(Graphics2D)` that draw a filled dot (white fill, 2.5px ink-coloured ring, radius `trackWidth * 0.55`) centred on the track at the value angle, and a private `drawTargetTick(Graphics2D)` called from `fillHighlight` that strokes a 2.5px ink-coloured radial tick across the track at the target angle only when a target is set and `min <= target <= max`.

- [ ] **Step 1: Write failing tests**: `pointerDotSitsAtValueAngle()`, `targetTickDrawnWhenSet()`, `noTargetTickWhenTargetUnset()`, `noTargetTickWhenTargetOutsideRange()`.
- [ ] **Step 2: Run** the test class — expected FAIL.
- [ ] **Step 3: Implement** the three methods. Both needle overrides share one private `drawPointer(Graphics2D)`; neither merges `needlePath`.
- [ ] **Step 4: Run** the test class — expected PASS.

### Task 5: Centre value typography

**Files:** Modify `gauge.xml` (`<label>` block tuning for both faces), `ModernArcVSGauge.java` (only if the inherited layout is wrong), `ModernArcVSGaugeTest.java`

**Interfaces:**
- Consumes: `DefaultFullVSGauge.drawValueLabel` / `formatTotalValue`, face `<label y width height>`; end-of-range tick labels via the `calculateValuesDrawingFlags` override pattern in `SectorVSGauge`.
- Produces: tick labels limited to the two end values (override `calculateValuesDrawingFlags` to flag only first and last, as `SectorVSGauge` does); label box sized so a 4-digit value with a 14px minimum font fits at 100x100.

- [ ] **Step 1: Write failing tests**: `onlyEndTickLabelsAreDrawn()` (assert exactly two glyph draws other than the centre value, via a recording Graphics2D like `RangeGradientEndColorTest`), `valueLabelStaysInsideImageAtSmallSize()` (render 60x60 and 300x120; assert no non-transparent pixel on the outermost 1px frame).
- [ ] **Step 2: Run** the test class — expected FAIL.
- [ ] **Step 3: Implement** the override and tune the `<label>` geometry until the tests pass.
- [ ] **Step 4: Run** the test class — expected PASS.

### Task 6: Format-driven ink for dark surfaces

**Files:** Modify `ModernArcVSGauge.java`, `ModernArcVSGaugeTest.java`

**Interfaces:**
- Consumes: `labelFmt` and `valueFmt` (`VSCompositeFormat`, set in `VSGauge.setAssemblyInfo`), `labelFmt.getForeground()`.
- Produces: `private Color inkColor()` returning `labelFmt.getForeground()` (default dark grey when null); track colour = `inkColor()` at 12% alpha; pointer ring and target tick use `inkColor()`; the pointer dot fill uses the format background when opaque, else white.

- [ ] **Step 1: Write failing tests**: `trackFollowsForegroundColour()` renders twice (foreground `#191919`, then `#EFEFEF`) and asserts the sampled track pixel's RGB follows each (light foreground gives a light track); `trackNeverFullyOpaque()` asserts the track alpha is below 255.
- [ ] **Step 2: Run** the test class — expected FAIL.
- [ ] **Step 3: Implement** `inkColor()` and replace the Task 2-4 constants.
- [ ] **Step 4: Run** the test class — expected PASS.
- [ ] **Step 5: Verify manually** (not automatable): open a gauge with a modern face on a dark-shell dashboard and confirm the default foreground is readable. **Open question:** the spike did not confirm whether the dark shell sets a light default foreground on gauges (`VSObjectChromeDefaults` is the place to check, plus the `shell-dark-gauge-faces.spec.ts` assumptions). If it does not, add a dark default in `VSObjectChromeDefaults` instead of a new property.

### Task 7: Accessible description

**Files:**
- Modify: `core/src/main/java/inetsoft/web/viewsheet/model/VSGaugeModel.java`, `web/projects/portal/src/app/vsobjects/model/output/vs-gauge-model.ts`, `web/projects/portal/src/app/vsobjects/objects/output/gauge/vs-gauge.component.html`
- Test: `core/src/test/java/inetsoft/web/viewsheet/model/VSGaugeModelSummaryTest.java` (new), `web/projects/portal/src/app/vsobjects/objects/output/gauge/vs-gauge.component.spec.ts`

**Interfaces:**
- Consumes: `GaugeVSAssemblyInfo` value/min/max/target getters, `VSImageable.formatValue`, `Catalog`.
- Produces: `public String getSummary()` on `VSGaugeModel` returning e.g. `"Gauge1: 62 of 100, target 75"` (target clause omitted when unset); TS `summary?: string` on `VSGaugeModel`; the `<img>` `[attr.alt]` becomes `model.summary || (model.objectType + ' ' + model.absoluteName)`.

- [ ] **Step 1: Write failing tests**: Java `summaryIncludesValueRangeAndTarget()` and `summaryOmitsTargetWhenUnset()`; Vitest `usesModelSummaryAsAltText()` and `fallsBackToTypeAndNameWhenSummaryMissing()`.
- [ ] **Step 2: Run** `./mvnw test -pl core -Dtest=VSGaugeModelSummaryTest` and `cd web && npx vitest run projects/portal/src/app/vsobjects/objects/output/gauge/vs-gauge.component.spec.ts` — expected FAIL.
- [ ] **Step 3: Implement** the model field, the TS interface change, and the template binding. This benefits every face, not only the modern one.
- [ ] **Step 4: Run** the same commands — expected PASS.

### Task 8: Export parity and regression guard

**Files:** Test: `ModernArcVSGaugeTest.java`; read (do not change unless a bug appears): `core/src/main/java/inetsoft/report/io/viewsheet/AbstractVSExporter.java` (~line 818), `core/src/main/java/inetsoft/uql/viewsheet/internal/VsToReportConverter.java` (~line 2853)

**Interfaces:**
- Consumes: Tasks 1-6; `VSGauge.getGauge(face)` as the exporters call it.
- Produces: tests that fail if the SVG output omits the track, value arc, or pointer, or if the image and SVG disagree on the arc end angle.

- [ ] **Step 1: Write failing tests**: `svgContainsTrackValueArcAndPointer()` (parse the SVG, assert at least three path/circle elements beyond the empty panel and that one path uses the resolved value colour); `imageAndSvgAgreeOnValueArcEnd()` (rasterise the SVG via `SVGSupport.transcodeSVGImage` or compare arc-end coordinates, tolerance 2px); `rendersEmptyForInvalidRange()` (min 10 / max 10 and majorInc 0: no exception).
- [ ] **Step 2: Run** the test class — expected FAIL for any divergence found, otherwise PASS immediately (a guard test is allowed to pass on first run; if so, mutate the Task 2 sweep angle temporarily to prove it fails, then revert).
- [ ] **Step 3: Fix** any divergence in `ModernArcVSGauge` (not in the exporters).
- [ ] **Step 4: Manual check** (not automatable here): export one dashboard containing both modern faces to PNG, PDF and email, and compare against the viewer. Redmine #67304, #57821, #57666, #58500 describe earlier export defects on specific faces; look for the same symptoms.

### Task 9: Decision gate, not code (needs sign-off before doing)

- [ ] **Step 1:** Show the rendered modern faces beside the old picker tiles to product/design. Decide whether to (a) leave defaults alone, (b) add the modern faces to the wizard recommendation list (`VSGaugeRecommendationFactory`, currently `90820, 10920, 10120`), or (c) change `GaugeVSAssemblyInfo.DEFAULT_FACE_ID`. Option (c) changes the look of every new gauge and must not ship silently. Record the decision in this file.
- [ ] **Step 2 (only if (b) chosen):** add the id to `VSGaugeRecommendationFactory` and a wizard preview asset `web/projects/portal/src/assets/vs-wizard/gauge-11006.svg` plus the dark twin `assets/shell-dark/vs-wizard/gauge-11006-dark.svg`; extend `gauge-face-type.ts` and its spec.

## Out of scope (follow-up plans)

Notched ruler and segmented faces, a static glow (needs an SVG-safe approach), text status labels (ranges carry no names, so this needs a model change), count-up/sweep animation, sparklines and concentric rings (Phase 2), and the quarter/eighth shapes.

## Self-review

- **Spec coverage:** analysis Phase 1 bullets map to tasks: thin track + rounded value arc (2), outer threshold band (reuse `fillRanges`, covered by Task 3's ranges tests and the gauge.xml `<range>` entry in Task 1), pointer dot and target tick (4), big centre value (5), dark ink (6), alt text (7), export (8), defaults (9). **Status text is deliberately dropped** because ranges have no names; this corrects mockup card G.
- **Type consistency:** `ModernArcVSGauge`, `resolveValueColor`, `inkColor`, `drawPointer`, `fillHighlight` names are used the same way across tasks; ids 11006/11016 are used consistently.
- **Proportion:** roughly one task per visible capability; no function bodies are given except where the spike fixed the approach.
- **Not run:** none of this was compiled or executed; line numbers and signatures come from reading the code and may drift.

## Amendment (2026-12-17, after reviewing the added reference images): style presets and rules

Source: `docs/gauge-research/gauge-style-system.html` (interactive) and the new images in `docs/gauge-research/refs/`. Two findings change scope:

- **Progress bar and bullet are in scope as modern faces.** The thermometer and sliding-scale output forms were removed (Redmine #76546), so there is no linear progress gauge today. The existing Bullet face (`BulletGraphGauge`, face 90826) delegates to the shared `BulletGraphPresenter` (`report/painter/BulletGraphPresenter.java`), which also backs table-cell bullets and honours only the first three ranges (`setRange1..3`). **Do not restyle the shared presenter**; add new classes instead.
- **Style is chosen by face id, data by existing properties.** No new dialog field. Each face is a preset of geometry, caps, indicator and label layout.

### Face catalogue (all ids > 10000, ending in 6; picker lists them by numeric id)

| Id | Class | Preset |
|---|---|---|
| 11006 | `ModernArcVSGauge` | 240° arc, round caps, value dot (Tasks 1-8 above) |
| 11016 | `ModernArcVSGauge` | 180° semicircle, round caps, value dot |
| 11026 | `ModernArcVSGauge` | Ring: 330° from 12 o'clock clockwise, round caps, no dot, caption under value |
| 11036 | `ModernArcVSGauge` | 180° instrument: flat caps, wide track, axis ticks, no dot, target as a bar across the track |
| 11046 | `ModernProgressBarVSGauge` (new, extends `VSGauge`) | Horizontal rounded bar, value at the right, optional range strip under the track |
| 11056 | `ModernBulletVSGauge` (new, extends `VSGauge`) | Range bands as background (up to the same five slots), rounded thin value bar, target tick, axis ticks |

### Rules every preset follows

1. **Value colour precedence:** `valueFillColor` > colour of the range band containing the value > accent (CSS `GAUGE_VALUE_FILL`, else `#257DE0`). One implementation (`resolveValueColor`, Task 3) shared by all classes via a small package-private helper.
2. **Caps:** round caps are inset by half the stroke so the visible end lands exactly on the nominal track ends (value at min shows a start dot; value at max ends flush). Range bands keep butt ends. Reuse the `getAngleAdjustment()` idea in `fillRange`.
3. **Ranges** render as a thin outer butt-ended band on arcs, a thin strip under the track on the progress bar, and as the background bands on the bullet.
4. **Existing Gradient checkbox (`rangeGradient`)**, same property, meaning per case: ranges defined -> the value mark sweeps from the start band colour to the active band colour (tip equals the active colour); no ranges -> tonal sweep of the accent (light to full); off -> solid. Arcs use short segments (or a chord `LinearGradientPaint`, as `fillRange` does) because Java2D has no conic gradient and the SVG renderer only supports `LinearGradientPaint`; bars use a native linear gradient.
5. **Indicator:** arcs 240/180-round: cap plus value dot; ring and bars: the cap/bar end only; flat instrument: none. Target tick only when `targetValue` is set and inside [min,max].
6. **Out of scope until a model change:** caption and secondary text ("43 of 50 GB", "+35 vs avg"). Until then a Text object under the gauge.

### New tasks (append after Task 8; each follows the same test-first step pattern as Tasks 2-4)

- **Task 8a: Gradient semantics.** Test names: `gradientWithRangesEndsOnActiveBandColour`, `gradientWithoutRangesIsTonalAccent`, `gradientOffIsSolid`, `roundCapAtMaxEndsFlushWithTrack`, `roundCapAtMinDrawsStartDot`. Signature: `private Color valueColorAt(double positionPct, double valuePct)` in `ModernArcVSGauge`.
- **Task 8b: Ring and flat-instrument presets.** Register 11026 and 11036; add preset fields to the `<modern>` element (`span`, `startAngle`, `caps`, `dot`, `axisTicks`); test that 11026 draws a 330° track and no dot, and 11036 draws flat caps and axis ticks.
- **Task 8c: `ModernProgressBarVSGauge` (11046).** Test names: `barFillProportionalToValue`, `barHasRoundedEnds`, `rangeStripUnderTrack`, `targetTickDrawnWhenSet`, `rendersInBothImageAndSvg`.
- **Task 8d: `ModernBulletVSGauge` (11056).** Test names: `honoursAllRangeSlots` (not only the first three), `barAndTargetPositions`, `rendersInBothImageAndSvg`. Leave `BulletGraphGauge` and `BulletGraphPresenter` untouched.

### Open decisions for you

1. Are both 180° variants (round 11016 and flat instrument 11036) wanted, or only one?
2. Should the ring (11026) ship in Phase 1? The research ranks full circles worst for reading, though the 2025 smartwatch study favours radial bars for completion ratio.
3. Gradient default: new modern faces start with Gradient off (clean solid colour); the preview page does the same.

## Amendment 2 (2026-12-28): defaults, renumbering, embed path

Source: `docs/gauge-research/gauge-server-vs-client.html` (Parts 1-3) and `docs/gauge-research/reports/Gauge claims and embeddable widgets.md`.

- **Embed path:** a one-gauge viewsheet in `<inetsoft-viewer>` is accepted as sufficient, so a new custom element is out of scope. Phase 1 (server-drawn faces) works there unchanged.
- **Face ids renumbered so the recommended default is first in the picker (it sorts by numeric id):** 11006 Semicircle 180° round (new default), 11016 Arc 240°, 11026 Ring 330° (full-circle variant), 11036 Semicircle 180° flat instrument, 11046 Progress bar, 11056 Bullet. Replace the earlier 11006=240° / 11016=180° mapping in Tasks 1-8d.
- **Dark mode and colours come from the modern-viz system, not from the format foreground.** Replace Task 6's `inkColor()` derivation with `VizContext.of(info)` plus the existing helpers: accent `VSChartPaletteDefaults.activePalette(ctx)[0]`, status colours `VSObjectChromeDefaults.trafficLightColors(ctx)`, target and bar `bulletTargetColor/bulletBarColor(ctx)`, bullet bands `bulletBandColors(ctx)`, card `cardBackground(ctx)`. Track = ink at 12-14% alpha. Legacy assemblies (`!ctx.modern`) keep today's colours.
- **New task (after Task 8): seed modern defaults.** In `GaugeVSAssemblyInfo` override `seedChromeDefaults(VizContext ctx)` following `CheckBoxVSAssemblyInfo` (~lines 431-450): when `ctx.modern`, seed face 11006 and the accent as `valueFillColor`; do nothing for legacy or restore contexts (`ctx.keepsStored(...)`). Tests: `modernAssemblyIsSeededWithFace11006`, `legacyAssemblyKeepsFace10120`, `restoredLegacyGaugeKeepsStoredFace`. This replaces the Task 9 "change `DEFAULT_FACE_ID`" option: the default changes only for new modern assemblies.
- **Defaults behaviour:** gradient off, round caps, value dot on, ranges none until the author adds them, end scale labels, ticks hidden.
- **Degrade ladder in Java (new Task 5a):** by pixel width W: >=200 full; 140-199 no scale labels or caption; 100-139 arc plus number only; <100 number only (bars drop labels). Test names: `dropsScaleLabelsBelow200px`, `numberOnlyBelow100px`.
- **Wording fix:** gauges render as SVG shown through `<img>` (`getGaugeSVG` first, PNG only for `BulletGraphGauge` and failures); exports rasterize.
- **Client renderer:** stays an optional later phase; it requires numeric fields in `VSGaugeModel`, a new Angular renderer and a server-drawn twin for exports.
