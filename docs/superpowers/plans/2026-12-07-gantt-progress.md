# Gantt Progress Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a Progress binding to the modern Gantt chart. Each bar with a progress value draws its done share in the bar's color and the remainder in a lighter tint.

**Architecture:** Progress is a fourth Gantt slot modeled on Milestone, a numeric measure that never takes part in the time scale or the aesthetics. The bar element's geometry carries a normalized fraction read per row in `IntervalElement.createGeometry`. `BarVO` splits its own bar into two rects inside the existing SVG group, so hover, dim, animation and export keep treating it as one bar.

**Tech Stack:** Java 21, JUnit 5 (`core/src/test/java/...`), Angular + Vitest (`web/projects/portal`).

**Spec:** `docs/superpowers/specs/2026-12-07-gantt-progress-design.md` (approved). Read it first. Item numbers "call N" below refer to its "Calls made while writing this".

## Global Constraints

- Modern charts only: gate every behavior change on `vizContext.modern`. Classic (`VizContext.LEGACY`) Gantt must draw and bind exactly as before.
- A Gantt with no Progress bound, and a row with no Progress value, must draw exactly as today (rendering, XML, existing tests).
- Units (decided): a Progress field whose format is a percent format is read as 0 to 1; any other numeric field as 0 to 100. Below 0 draws as 0, above the maximum draws full. Blank, null or non-numeric draws a plain bar. Superseded 2026-12-07: always 0..1 (fraction, clamped; no percent-format rule).
- The fill ends at the true date, Start + progress x (End - Start), not at a share of the clipped rectangle (call 5). It always grows from the Start end, also on a reversed time axis.
- Bars stay one per distinct combination of every bound column except the milestone's own (#9299). Progress is not in the milestone set, so rows differing in Progress are separate bars; exactly overlapping bars are not changed.
- Tooltip only: no highlight/hyperlink UI for Progress beyond what Milestone already gets (call 9). No on-bar label, no fill color field, no legend entry.
- New field arrays take Progress as the fourth entry, so existing indices do not move (call 10).
- Repo files are CRLF. Edit with the Edit tool, never a script that rewrites whole files.
- User preference: do not commit, and no mid-session Maven builds. Each task lists its test command; run them when asked or at the end. Staging/committing is the user's call.
- New user-visible strings go in `core/src/main/resources/inetsoft/util/srinter.properties` and the four locale files `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties`.
- Run Java tests as `./mvnw -o test -pl core -Dtest=<Class> -Dmaven.repo.local=Q:/m`; all new Java test classes carry `@Tag("core")`. Run web specs as `cd web && npx ng test portal --include=<spec path> --watch=false`.

## Review Focus

Each line has its test in the task named after it.

- Progress 0, 100, over 100, negative, blank, non-numeric: fill is empty, full, full, empty, plain bar, plain bar (Tasks 3, 4).
- Superseded 2026-12-07: always 0..1. Values 0, 0.4, 1, over 1, negative, blank (Task 3).
- Same task, same dates, different Progress: two bars, and rows that differ only in the milestone with equal Progress: one bar (Task 3).
- A bar clipped by an axis minimum: the fill still ends at the true date; and a reversed axis fills from Start (Task 4).
- Existing saved dashboards open unchanged, and a Gantt switched to another chart type does not lose or orphan the field (Task 1).

## Order

Tasks 1 to 7 in order. Task 3 needs Task 1; Task 4 needs Task 3; Task 5 needs Tasks 1 and 3; Task 6 needs Tasks 1 and 2. Task 7 (verification) is last.

---

### Task 1: Binding model

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/graph/GanttChartInfo.java`, `GanttVSChartInfo.java`, `core/src/main/java/inetsoft/uql/viewsheet/ChartVSAssembly.java` (`removeStartEndBindingCol`, ~1176), `core/src/main/java/inetsoft/web/binding/handler/VSAssemblyInfoHandler.java` (`validateChartColumns`, ~770), `VSChartDataHandler.java` (`fixChartInfo`, ~1108), `core/src/main/java/inetsoft/report/internal/graph/ChangeChartTypeProcessor.java` (`copyFromGantt`, ~1530)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/graph/GanttProgressBindingTest.java` (new; copy the Spring/`@SreeHome` header from `GanttBarPerSegmentTest`)

**Interfaces:**
- Produces on `GanttChartInfo`: `ChartRef getProgressField()`, `ChartRef getRTProgressField()`, `void setProgressField(ChartRef)`. On `GanttVSChartInfo` additionally `void setRTProgressField(VSChartRef)`. XML: optional `<progress>` and runtime `<rprogress>`, mirroring `<milestone>`/`<rmilestone>`.
- Produces: `getGanttFields(boolean runtime)` is unchanged (it feeds aesthetic aggregates, so Progress must not enter it). New `GanttChartInfo.getProgressRefs(boolean runtime): List<ChartAggregateRef>` returns the Progress ref or an empty list.

- [ ] **Step 1: Write failing tests** in `GanttProgressBindingTest`: `testProgressXmlRoundTrip` (set Progress, `writeContents` then `parseContents` into a new info, `getProgressField().getFullName()` equal); `testOldXmlLoadsWithoutProgress` (an info with no `<progress>` parses and `getProgressField()` is null); `testProgressInFieldsAndMergedRuntimeFields` (`getFields()` and `getMergedRTFields()` contain it once `update` has run, `getBindingRefs(true)` contains it); `testProgressNotAnAestheticAggregate` (`getAestheticAggregateRefs()` and `getGanttFields(false)` do not contain it); `testCloneAndEquals` (clone equals; changing only Progress breaks `equalsContent`); `testRemoveFieldsClearsProgress`; `testChangeToBarKeepsProgressAsMeasure` (via `ChangeChartTypeProcessor` from Gantt to another type the Progress field becomes a Y measure and `getProgressField()` is null afterwards).
- [ ] **Step 2: Run, expect FAIL** (methods missing). `./mvnw -o test -pl core -Dtest=GanttProgressBindingTest -Dmaven.repo.local=Q:/m`
- [ ] **Step 3: Implement** the field, getters/setters, `getProgressRefs` and every site the Milestone field occupies in `GanttVSChartInfo` (lines noted in the research: setters, `getBindingRefs`, `getFields`, `removeFields`, `writeContents`/`parseContents`, `clone`, `equalsContent`, `renameDepended`, `getDynamicValues`, `update` incl. the r-field null-then-fill, `getMergedRTFields`, both `getFieldByName`, `replaceField`). `setProgressField` must not call `updateChartTypes()`. Add the null-out of Progress where the three handlers null Start/End/Milestone when a source column is removed or unavailable; add Progress to the `copyFromGantt` list.
- [ ] **Step 4: Run the new test plus `GanttMilestoneSeedTest` and `ChartDndHandlerGanttDropTest`; expect PASS.**

---

### Task 2: Drop handling and binding model plumbing

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/region/ChartConstants.java`, `inetsoft/report/composition/graph/GraphUtil.java` (`isGanttRegion`, ~3666), `inetsoft/web/binding/handler/ChartDndHandler.java` (`dropToGantt` ~709, `removeDragFields` ~1042, `markFields` ~1451, new private `isProgressRegion` beside `isMilestoneRegion` ~1660), `inetsoft/web/binding/model/ChartBindingModel.java`, `inetsoft/web/binding/model/graph/OriginalDescriptor.java`, `inetsoft/web/binding/service/ChartInfoModelBuilder.java` (~217 build, ~407 paste), `inetsoft/web/binding/service/graph/ChartRefModelFactoryService.java` (~146), `core/src/main/resources/inetsoft/util/srinter.properties` and the four locale files
- Test: extend `core/src/test/java/inetsoft/web/binding/handler/ChartDndHandlerGanttDropTest.java`

**Interfaces:**
- Produces: `ChartConstants.DROP_REGION_PROGRESS = 23` (TS mirror in Task 7); `OriginalDescriptor.PROGRESS = "Progress"`; `ChartBindingModel.getProgressField()/setProgressField(ChartRefModel)`; srinter keys `common.DataEditor.ganttProgressNumeric` = "Progress takes a numeric measure." and the label `Progress=Progress` and `Progress\ Measure=Numeric Measure (0 to 1)`.

- [ ] **Step 1: Write failing tests** in `ChartDndHandlerGanttDropTest`: `testNumericMeasureLandsOnProgress` (a `VSChartAggregateRef` with `originalDataType` `XSchema.DOUBLE` dropped on `DROP_REGION_PROGRESS` ends in `getProgressField()`, formula `NONE`, no notes); `testNumericDimensionConvertsToProgressMeasure` (a numeric dimension becomes a `ChartAggregateRef`, 1 note, no date error); `testDateOrStringRejectedOnProgress` (`assertThrows(MessageException.class, ...)` with the `ganttProgressNumeric` text, `getProgressField()` stays null); `testSecondProgressReplacesFirstWithNote` (note text is the `ganttMilestoneOneField`-style message, new key `common.DataEditor.ganttProgressOneField` = "Progress takes one field."); `testProgressDoesNotGetMilestoneColorOrShape` (after a modern drop the ref has no `GShape.FILLED_DIAMOND` frame and `fixMilestoneColor` was not applied); `testStartEndMilestoneUnchanged` (the existing parameterized tests still pass).
- [ ] **Step 2: Run, expect FAIL** (no region 23). `./mvnw -o test -pl core -Dtest=ChartDndHandlerGanttDropTest -Dmaven.repo.local=Q:/m`
- [ ] **Step 3: Implement.** In `dropToGantt` add a Progress branch before the Milestone `else`: numeric gate with `XSchema.isNumericType`, dimension conversion generalized from `toGanttMeasure` (reuse it with a type check parameter; keep its date behavior for the other slots), formula `NONE`, the Start/End-style color path and no shape frame, the one-field note. Wire the remaining files per Interfaces. Add keys to all five property files (fr/ja/zh get an English placeholder value and a note in the plan's PR text that translations are pending; follow the existing unicode-escape style).
- [ ] **Step 4: Run `ChartDndHandlerGanttDropTest`, `GanttDurationHintTest`; expect PASS.**

---

### Task 3: Element carries a normalized progress fraction

Superseded 2026-12-07: always 0..1. `progressFraction(Object)` takes one argument; there is no `setProgressPercent` or `isPercentProgress`, and the percent-format tests are gone.

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/element/IntervalElement.java` (`createGeometry` ~181, fields ~1089, `equalsContent` ~903), `inetsoft/graph/geometry/IntervalGeometry.java`, `inetsoft/report/composition/graph/GanttGraphGenerator.java` (`addGanttFields` ~288, time scale ~309, `getChartRef` ~625, new helper), `inetsoft/report/composition/graph/GraphGenerator.java` (Gantt branch ~4501, `initElement` Gantt loop ~5276, `names` use at ~7064), `inetsoft/report/composition/graph/GraphUtil.java` (`getChartRef` ~2263)
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttProgressElementTest.java` (new; use `GanttBarPerSegmentTest.plot` as the model, adding an optional Progress aggregate and a `percentFormat` switch)

**Interfaces:**
- Produces on `IntervalElement`: `void setProgressVar(String column)` / `String getProgressVar()`, `void setProgressPercent(boolean)`, `static double progressFraction(Object value, boolean percent)` (NaN for null or non-numeric; otherwise `value/100` or `value` for percent, clamped to [0, 1]). On `IntervalGeometry`: `double getProgress()` (NaN when none).
- Produces on `GanttGraphGenerator`: `boolean isPercentProgress(ChartAggregateRef ref)`: `Format f = GraphUtil.getFormat(ref.getTextFormat())`, falling back to `getDefaultFormat(GraphUtil.getName(ref))`; true when `f instanceof DecimalFormat d && (d.toPattern().indexOf('%') >= 0 || d.getMultiplier() == 100)`.
- Consumes: Task 1's `getRTProgressField()`.

- [ ] **Step 1: Write failing tests** in `GanttProgressElementTest` (modern, with and without a Milestone): `testFractionFromPlainField` (values 0, 40, 100, 150, -5, null, "x" give fractions 0, 0.4, 1, 1, 0, NaN, NaN on the bars' `IntervalGeometry.getProgress()`); `testFractionFromPercentFormat` (field with `PERCENT_FORMAT`: 0.4 gives 0.4, 1.5 gives 1); `testBareZeroToOneFieldReadsAsPlain` (0.4 with no format gives 0.004); `testProgressNotInTimeScale` (the Y `TimeScale` min/max equal those of the same chart without Progress); `testNoProgressChartUnchanged` (no Progress bound: every `getProgress()` is NaN and the bar count equals the baseline); `testClassicIgnoresProgress` (not modern: NaN everywhere); `testDifferentProgressMakesSeparateBars` (same task, Start, End, Progress 20 and 60: 2 bars; with a Milestone column varying and equal Progress: 1 bar); `testProgressWorksWithoutMilestone`; `testMilestonePointDoesNotTakeProgressVar` (the milestone `PointElement` has exactly one var, the milestone).
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=GanttProgressElementTest -Dmaven.repo.local=Q:/m`
- [ ] **Step 3: Implement.** `addGanttFields` adds `getRTProgressField()` as index 3 (null when absent, same missing-column error as the others). Keep index 3 out of the `TimeScale` and the `scales.put(ganttFields[0])` list. In `initElement` change the point branch from `i >= 2` to `i == 2` and never `addVar`/`addInterval` for index 3. In the Gantt branch, when `vizContext.modern && names.length > 3 && names[3] != null`, set `elem.setProgressVar(names[3])` and `setProgressPercent(isPercentProgress(...))`. `createGeometry` stores `progressFraction(data.getData(progressVar, i), percent)` on the geometry. Brushed passes use the `ALL_HEADER_PREFIX` name already placed in `names[3]`. Include the new properties in `equalsContent`.
- [ ] **Step 4: Run the new test plus `GanttBarPerSegmentTest`, `GanttEdgeMilestoneTest`, `ModernGanttEndTest`; expect PASS.**

---

### Task 4: Draw the two parts in the bar

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/visual/BarVO.java` (constructor ~56-164 for the done-share logic extent, `paintBar` ~390-428), `inetsoft/graph/geometry/IntervalGeometry.java` if the interval is needed there
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttProgressRenderTest.java` (new; copy `FunnelStageStepRenderTest`: stub `SVGSupport._CACHE[0]` with a mock, paint `vgraph.paintGraph(g, false)` into an ARGB image, read pixels with `image.getRGB(x, H - 1 - y)`)

**Interfaces:**
- Consumes: `IntervalGeometry.getProgress()` (Task 3).
- Produces: `static Color BarVO.progressTint(Color bar)` returning the bar color blended about 70% toward white with alpha preserved; when the tint would be indistinguishable from the bar (channel distance under 24 on every channel) it blends toward black by 25% instead (call 8). Done share is drawn in `getFillColor()` (the bar's final color, including highlight); the remainder in `progressTint(getFillColor())`.

- [ ] **Step 1: Write failing tests**: `testHalfFilledBar` (progress 50: left half of the bar's pixels equal the bar color, right half equals `progressTint(barColor)`, with Start at the left on a normal axis); `testZeroAndFull` (0 gives only tint pixels, 100 only the bar color); `testNoProgressBarIsSolid` (NaN: the bar is one color and the image equals a chart rendered without the slot); `testFillEndsAtTrueDateWhenClipped` (axis minimum set inside the bar: the boundary pixel sits at `map(Start + p*(End-Start))`, not at p of the visible rect); `testReversedAxisFillsFromStart`; `testTintAlwaysDistinct` (a near-white bar color still gives a different remainder); `testHighlightColorDrivesBothParts`; `testSvgGroupHoldsBothRects` (with a recording `Graphics2D` on the SVG path, both fills occur between `beginAnnotationGroup` and `endAnnotationGroup`, one group per bar).
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=GanttProgressRenderTest -Dmaven.repo.local=Q:/m`
- [ ] **Step 3: Implement** in `BarVO`: compute the done-share extent in the same logic space as the bar (`interval x fraction`, through `coord.getIntervalSize`, anchored at the Start end, which is the side away from the base; confirm direction with the reversed-axis test) so it is not derived from the clipped rect, then in `paintBar` fill the whole path with the tint and the done share (clipped to `path`) with the bar color. Apply the existing alpha/texture/border logic to both. Do nothing when the fraction is NaN. Do not change `getShapes()` or the SVG group attributes, so hover, dim and animation are untouched.
- [ ] **Step 4: Run `GanttProgressRenderTest`, `ModernMarkBrightnessTest`, `FunnelStageStepRenderTest`, `GanttBarPerSegmentTest`; expect PASS.**

---

### Task 5: Tooltip

Superseded 2026-12-07: always 0..1 (0.4 gives "Progress: 40%", 1.5 gives 100%, -5 gives 0%); no percent-format rule.

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/region/PlotArea.java` (`getToolTip` ~926: the Gantt branch at ~1112 and the format lookup in `InternalGraphFormats` ~3954), `GraphGenerator.java` (`_tip_columns_` hint ~5746)
- Test: `core/src/test/java/inetsoft/report/composition/region/GanttProgressTooltipTest.java` (new; copy the setup of the nearest existing Gantt tooltip test under `core/src/test/java/inetsoft/report/composition/region`)

**Interfaces:**
- Consumes: `getRTProgressField()` (Task 1), the element progress var (Task 3).
- Produces: a tooltip line "Progress: 40%" for a plain field with value 40, and "Progress: 40%" for a percent field with value 0.4, so both read the same way; blank Progress adds no line.

- [ ] **Step 1: Write failing tests**: `testTooltipShowsProgressLine`, `testTooltipProgressFormatFromField`, `testNoProgressLineWhenBlank`, `testCustomTooltipIndicesUnchanged` (Progress appended at the end of the field list).
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement.** Append `getRTProgressField()` after Milestone in the `list` at ~1112 so it is in `allfields`; put its column in the bar element's `_tip_columns_` hint so it lands in `others`; supply its format directly (the tooltip format lookup sees element vars, frames and scales but not refs), using the same percent rule as `isPercentProgress`.
- [ ] **Step 4: Run the new test and the existing region/tooltip tests; expect PASS.**

---

### Task 6: Portal UI

**Files:**
- Modify (under `web/projects/portal/src/app/`): `binding/data/chart/chart-binding-model.ts`, `binding/editor/binding-editor.component.ts` (~487), `binding/editor/chart/chart-high-low-pane.component.html` (~79-103), `binding/services/chart/chart-editor.service.ts` (`getDNDType` ~160), `binding/services/chart/vs-chart-editor.service.ts` (`isFieldAcceptable` ~231), `binding/util/graph-util.ts` (~113, ~834), `binding/event/change-chart-ref-event.ts` (~39-45, both lists), `binding/services/assistant/chart-context-helper.ts` (~92), `binding/services/assistant/types/chart-binding-info.ts`, `common/util/chart-constants.ts` (~102)
- Test: extend `binding/services/chart/vs-chart-editor.service.spec.ts`; new `binding/editor/chart/chart-high-low-pane-gantt.spec.ts` if the pane can be rendered with the existing helpers, else extend the nearest editor spec

**Interfaces:**
- Consumes: `DROP_REGION_PROGRESS = 23` (Task 2) and the srinter label keys.
- Produces: `ChartBindingModel.progressField?: ChartRef`, field type string `"progress"`.

- [ ] **Step 1: Write failing specs** in `vs-chart-editor.service.spec.ts`: `accepts a numeric measure on the progress slot`, `refuses a date measure and a string dimension on the progress slot`, `still gates start, end and milestone on date`; in the pane spec: `renders a Progress row after Milestone for a Gantt` and `does not render it for a non-Gantt`; `getDNDType("progress")` returns `DROP_REGION_PROGRESS`; `change-chart-ref-event` carries `progressField`.
- [ ] **Step 2: Run, expect FAIL.** `cd web && npx ng test portal --include=projects/portal/src/app/binding/services/chart/vs-chart-editor.service.spec.ts --watch=false`
- [ ] **Step 3: Implement** per the files above. `isFieldAcceptable` accepts a numeric measure for `"progress"` (measure refType with numeric dtype), keeping the date check for the other three. `getBindingRefs` includes Progress; `getAestheticAggregateRefs` does not; the aesthetics-allowed function returns false for `"progress"`. The pane row uses `_#(Progress)` and the displayLabel `_#(Progress Measure)`.
- [ ] **Step 4: Run the touched specs and the three `binding-editor` specs; expect PASS.**

---

### Task 7: Verification and docs

**Files:**
- Modify: `docs/superpowers/gantt-verification/README.md` (add a Progress section with the scenarios actually run); Gantt help text if one lists the slots (search `ganttDateField` neighbors).

- [ ] **Step 1: Broad Java run.** `./mvnw -o test -pl core -Dtest='Gantt*,ModernGantt*,ModernMark*,ChartDndHandler*,VSChartBindingHandler*,ChangeChart*' -Dmaven.repo.local=Q:/m`; expect 0 failures.
- [ ] **Step 2: Live check** on a worktree server with a dashboard containing: Progress 0, 40, 100, 150, blank; (superseded 2026-12-07: always 0..1, no percent-formatted case); two rows with the same task and dates and different Progress; a milestone column; an axis minimum inside a bar; PNG export and the Viewer. Record what you saw in the README. A Gantt without Progress is compared to the same dashboard before the change.
- [ ] **Step 3: Gallery e2e.** Run the Gallery suite (the `epic-gallery-regression` skill) and confirm ProjectManagement still matches base, since classic charts must not change.
- [ ] **Step 4: Hand over** a summary of what ran and any translations still to be checked (fr/ja/zh).
