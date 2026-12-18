# Chart rich title key run: demo follow-ups (D1 b, D4 b) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the key's swatches follow the colour legend's Symbol Size and its swatch-to-label gap, and stop the dialog
offering "Hide legend" when the key ends in "+N more".

**Architecture:** The legend item already reaches the key through `LegendKeySwatch`. The swatch tells the key layout
two more things: its height for the key's base size (scaled by the legend's Symbol Size over the default 12), and the
gap the legend leaves after it (5 px). `KeyLayout` uses both per entry, with the swatch clamped to the key's line.
Height decisions keep the stand-in (H1). The dialog's offer test gets one more input: whether the previewed key shows
every entry.

**Tech Stack:** Java 21 (core), JUnit 5.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-17-chart-rich-title-p2-legend-key-design.md` (§4.5, §4.8, §4.10)
plus the owner's demo decisions of 2026-12-18: D1 "b" (the label gap becomes the legend's 5 px and the swatch scales
with the colour legend's Symbol Size, default unchanged; the entry gap stays the density's) and D4 "b" (fix the
offer; the two-line key is a separate follow-up). The reviews behind them are
`E:/Temp/rich-title-p2-legend-2026-12-17/demo/limits/lm-1-gap.md` and `lm-4-nowrap.md`.

## Global Constraints

- Worktree `E:/StyleBI/git-worktree/rt-p2-legend`, branch `feature-84494` (community repo).
- A chart without a rich title, a classic chart, and a rich title without a key change in no byte: XML, client model
  JSON, export output. No XML attribute is added by this plan.
- The title-height path never builds a legend and never reads a swatch's scaled height; a key's height decisions use
  its stand-in width `metrics.size + metrics.symbolGap + m.width("00000000", font)`, unchanged (H1).
- At the legend's default Symbol Size (12) every swatch box, swatch top and SVG is identical to today's.
- A swatch never leaves the key's line: `0 <= swatchTop` and `swatchTop + swatchHeight <= ceil(m.height(font))`.
- Screen and every export use the same `ResolvedKeyEntry` boxes (the browser draws at the server's boxes).
- Code comments: one short clause, no issue/PR/design/ruling/mockup references.
- Core tests: `./mvnw -o test -pl core -Dtest=<Class>` from the worktree root; run each new or changed class alone.
  Layout tests use `FakeTextMeasurer`. Classes reaching `Common`, `SreeEnv`, `VizContext`, `Catalog` or a graph
  generator use the Spring header of `ChartSeriesTableTest`.
- Never `mvn install` (a running dev server loads core from the private m2). Never start, stop or kill servers.
- Subagents never `git add`/`git commit`; the controller commits.

## Review Focus

1. A legend Symbol Size of 50 (the maximum): the swatch is clamped to the key's line, centred, and the line height
   is unchanged.
2. Symbol Size 6 (the minimum): the swatch shrinks (round(8 × 6 / 12) = 4 at 11 px) and stays centred on the cap
   height.
3. A line-style legend (LineFrame): its swatch keeps its default-size box (width round(h × 30 / 12) at the line's
   height) at any Symbol Size, because the chart legend's own line is 30 px at any size.
4. An entry without a swatch: it keeps today's 0.3 em gap.
5. The offer: a key ending in "+N more" makes no offer by itself, but the text-run rule still applies.

---

### Task 1: Swatch size and label gap follow the legend

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/KeySwatch.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/KeyLayout.java`
- Modify: `core/src/main/java/inetsoft/report/composition/graph/LegendKeySwatch.java`
- Modify: `core/src/main/java/inetsoft/graph/guide/legend/LegendItem.java`
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleKeyLayoutTest.java`
- Test: `core/src/test/java/inetsoft/report/composition/graph/ChartKeyTableTest.java`

**Interfaces:**
- Produces, on `KeySwatch` (default methods, so other hosts and test fakes keep compiling):
  - `default int height(int base)`, returning `base`: the swatch's height when the key's base swatch size is `base`.
  - `default int labelGap(int base)`, returning `base`: the gap after the swatch when the key's own gap is `base`.
- Produces, on `LegendItem`: `public int getKeyLabelGap()`, returning the private `GAP` (5).
- `LegendKeySwatch.height(base)` = `Math.max(1, Math.round(base * symbolSize / (float) LegendItem.DEFAULT_SYMBOL_SIZE))`.
  `LegendKeySwatch.labelGap(base)` = `item.getKeyLabelGap()`.

- [ ] **Step 1: Write the failing tests**

In `RichTitleKeyLayoutTest`, with a fake `KeySwatch` (square: `width(h) = h`) that overrides `height` and `labelGap`:
- `scaledSwatchKeepsLineAndCentre`: font 11 px (FakeTextMeasurer), `height(b) = round(b × 15 / 12)`, `labelGap = 5`.
  Assert `swatchHeight == 10`, `swatchWidth == 10`, `textX == swatchX + 10 + 5`, and the swatch centred on the cap
  height: `swatchTop == ceil(ascent) - round(capHeight / 2 + 10 / 2f)`.
- `hugeSwatchIsClampedToTheLine`: `height(b) = round(b × 50 / 12)`. Assert
  `swatchHeight == ceil(m.height(font))`, `swatchTop >= 0`, `swatchTop + swatchHeight <= ceil(m.height(font))`, and the
  run's height equals the height of the same key with a default swatch.
- `defaultSwatchUnchanged`: a fake that overrides neither method gives today's numbers exactly: swatch height
  `round(0.75 × 11) = 8`, `textX = swatchX + 8 + round(0.3 × 11)`, today's top.
- `noSwatchKeepsTheFontGap`: an entry with a null swatch has `textX = x + 0 + round(0.3 × size)`.
- `standInIgnoresTheSwatch`: `standIn()` is equal for the scaled and the default fake.

In `ChartKeyTableTest` (it already builds graphs):
- `swatchFollowsSymbolSize`: a colour legend with `LegendSpec.setSymbolSize(15)`. The entry's swatch gives
  `height(8) == 10` and `labelGap(3) == 5`. With 12: `height(8) == 8`. With 13: `height(8) == 9`.
- `lineSwatchKeepsItsWidth`: a line-style legend at Symbol Size 15. `width(height(8)) == width(8)`, within 1 px.

- [ ] **Step 2: Run them and see them fail**

Run: `./mvnw -o test -pl core -Dtest=RichTitleKeyLayoutTest+ChartKeyTableTest`
Expected: compile errors or failures on the new methods.

- [ ] **Step 3: Implement**

- `KeySwatch`: the two default methods, with javadoc.
- `LegendItem.getKeyLabelGap()`.
- `LegendKeySwatch`: override both methods as in Interfaces. `equals`/`hashCode` already include `symbolSize`.
- `KeyLayout.of`: per entry, compute `swatchH[i] = swatch == null ? 0 : min(max(1, swatch.height(metrics.size)), lineH)`
  with `lineH = (int) Math.ceil(m.height(font))`, then `swatchW[i] = swatch.width(swatchH[i])` and
  `labelGap[i] = swatch == null ? metrics.symbolGap : swatch.labelGap(metrics.symbolGap)`. `entriesEnd` and `entries()`
  use `labelGap[i]`. `entries()` gives each entry its own height and top:
  `top = clamp(ceil(m.ascent(font)) - round(m.capHeight(font) / 2 + swatchH[i] / 2f), 0, lineH - swatchH[i])`, and
  passes `swatchH[i]` as `ResolvedKeyEntry`'s swatch height (its SVG is made at that height). `copy()` shares the new
  arrays. `standIn()` is unchanged.
- At `swatchH == metrics.size` the top formula equals today's `ceil(ascent) - metrics.lift(null)`; check that
  `Metrics.lift` uses the same rounding, and keep the result identical.

- [ ] **Step 4: Run the tests and see them pass**

Run: `./mvnw -o test -pl core -Dtest=RichTitleKeyLayoutTest+ChartKeyTableTest`, then each class alone, then the
other key classes: `RichTitleKeyFitTest`, `RichTitleLayoutTest`, `RichTitlePainterTest`, `RichTitleResolverKeyTest`,
`ChartRichTitleKeyHeightTest`, `LegendKeyFramesTest`.
Expected: all pass.

- [ ] **Step 5: Report** (the controller commits)

### Task 2: No "Hide legend" offer from a key that gives way

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDialogService.java`
- Test: `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleDialogServiceTest.java`

**Interfaces:**
- `isLegendOffer(ChartVSAssemblyInfo info, RichTitle rich, ChartSeriesTable table, List<ChartSeriesTable.Entry> entries,
  KeyEntries keys, boolean keyWhole)`: the key branch returns true only when `keyWhole`. Otherwise it falls through to
  the existing text-run rule.
- `preview0` computes `keyWhole` from the resolved title: false when any resolved run of kind `key` has a non-null
  `getMore()`; true otherwise. Use the `ResolvedRichTitle` already built there (no second resolve).

- [ ] **Step 1: Write the failing tests** in `RichTitleDialogServiceTest`, next to the existing `isLegendOffer` tests:
  - `keyGivingWayMakesNoOffer`: key with entries, colour legend shown, `keyWhole = false` → false.
  - `wholeKeyOffers`: the same with `keyWhole = true` → true.
  - `textRunsStillOfferBesideAKeyThatGivesWay`: `keyWhole = false`, and a shown text run names each legend series
    → true.
  - A test of the `keyWhole` computation over a `ResolvedRichTitle` with a key run that has `more` set, and one without.
    If it is a private helper, make it package-private and static.
- [ ] **Step 2: Run them and see them fail:** `./mvnw -o test -pl core -Dtest=RichTitleDialogServiceTest`
- [ ] **Step 3: Implement** as in Interfaces, and update the existing callers and tests of `isLegendOffer`.
- [ ] **Step 4: Run them and see them pass,** and run `RichTitleKeyDraftTest` too.
- [ ] **Step 5: Report** (the controller commits)
