# Gantt Baseline Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add Baseline Start and Baseline End bindings to the modern Gantt chart. A row with both values draws a thin strip under its bar spanning the planned dates; the strip color is fixed (gray by default) or follows the bar's color, muted.

**Architecture:** Two more Gantt slots after Progress, `[start, end, milestone, progress, baselineStart, baselineEnd]`, copied from Progress item by item (binding model, XML, drop regions, portal) with one difference: the baseline fields join the time scale. `IntervalElement` reads the two values per row into the geometry; `BarVO` paints the strip inside its own visual object, below the bar, which does not move. A row with a baseline and no drawable bar becomes a strip-only geometry.

**Tech Stack:** Java 21, JUnit 5 (`core/src/test/java/...`), Angular + Vitest (`web/projects/portal`).

**Spec:** `docs/superpowers/specs/2026-12-08-gantt-baseline-design.md` (approved 2026-12-08). Read it first. The Progress plan `docs/superpowers/plans/2026-12-07-gantt-progress.md` and commit `109462fbe5` show every file and line this plan says to "copy".

## Global Constraints

- Modern charts only: gate every behavior change on `vizContext.modern`. Classic (`VizContext.LEGACY`) Gantt must bind and draw exactly as before; a baseline drop is ignored there.
- A Gantt with no baseline bound draws and saves exactly as today. A bar is drawn at the same position and size whether or not its row, or the chart, has a baseline.
- Field arrays are `[start, end, milestone, progress, baselineStart, baselineEnd]`, a null kept for an unbound field so earlier indices do not move.
- Both baseline slots take date measures only (a date dimension is converted to a measure with a note), are kept out of the aesthetics and out of the milestone column set. A strip needs both slots; one alone draws no strip.
- Strip geometry, constants in one place: height 30% of the bar's height clamped to 3 to 8 px; 2 px gap below the bar's bottom edge; hidden when the gap and strip do not fit in the lane below the bar; the bar is never resized. Extent in the bar's logic space (true dates, so an axis bound that cuts it does not move its end, and a reversed axis runs from the right end). Corners like the bar, radius capped by the strip's height. A zero-length baseline is a tick at least 2 px wide; reversed dates are drawn between the dates.
- Color: Fixed (default, neutral gray when none is set) or Same as bar, muted. A baseline-only row has no bar color, so it uses Fixed in both modes.
- Rows of one task that differ in a baseline value are separate bars (#9299 segment rule); rows that differ only in the milestone stay one bar.
- No legend entry, no texture, no several baselines, no variance coloring.
- Repo files are CRLF. Edit with the Edit tool, never a script that rewrites whole files.
- User preference: do not commit, and no mid-session Maven builds beyond the test commands in each task; staging and committing is the user's call.
- New user-visible strings go in `core/src/main/resources/inetsoft/util/srinter.properties` and `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties` (fr, ja, zh start as English placeholders).
- Run Java tests as `./mvnw -o test -pl core -Dtest=<Class> -Dmaven.repo.local=Q:/m`; every new Java test class carries `@Tag("core")`. Run web specs as `cd web && npx ng test portal --include=<spec path> --watch=false`.

## Review Focus

Each line has its test in the task named after it.

- Only one of the two baseline slots bound: no strip on any row, bars unchanged (Tasks 3, 5).
- A baseline earlier than every Start or later than every End: the time axis covers it and the strip is not clipped (Task 3).
- Baseline blank, zero-length, reversed, or in the wrong order of dates: bar only, tick of at least 2 px, strip between the dates (Task 5).
- A tiny lane, or a size frame that makes the bar fill the lane: the strip is hidden and the bar is the same size and place as without a baseline (Task 5).
- An old dashboard opens unchanged, and a Gantt switched to another chart type neither loses nor orphans the baseline fields (Task 1).
- A baseline-only row in the follow-bar mode, and a row whose End is blank or whose Start equals End with a milestone: strip (and diamond) draw, no phantom bar or extra sub-lane (Task 4).

## Order

Tasks 1 to 8 in order. Task 3 needs Task 1; Task 4 needs Task 3; Task 5 needs Tasks 3 and 4; Task 6 needs Tasks 1, 3 and 5; Task 7 needs Tasks 1 and 2. Task 8 (verification) is last.

---

### Task 1: Binding model

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/graph/GanttChartInfo.java`, `GanttVSChartInfo.java`, `core/src/main/java/inetsoft/uql/viewsheet/ChartVSAssembly.java` (`removeStartEndBindingCol`), `core/src/main/java/inetsoft/web/binding/handler/VSAssemblyInfoHandler.java` (`validateChartColumns`), `VSChartDataHandler.java` (`fixChartInfo`), `core/src/main/java/inetsoft/report/internal/graph/ChangeChartTypeProcessor.java` (`copyFromGantt`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/graph/GanttBaselineBindingTest.java` (new; copy the header of `GanttProgressBindingTest`)

**Interfaces:**
- Produces on `GanttChartInfo`: `ChartRef getBaselineStartField()`, `getRTBaselineStartField()`, `void setBaselineStartField(ChartRef)`, and the same three for `BaselineEnd`; `Color getBaselineColor()` (null = default gray), `void setBaselineColor(Color)`, `boolean isBaselineFollowsBar()`, `void setBaselineFollowsBar(boolean)`. `GanttVSChartInfo` also gets `setRTBaselineStartField(VSChartRef)` and `setRTBaselineEndField(VSChartRef)`.
- XML: optional `<baselineStart>`, `<baselineEnd>`, runtime `<rbaselineStart>`, `<rbaselineEnd>` mirroring `<progress>`/`<rprogress>`; the style is one optional element `<baselineStyle follow="true" color="#rrggbb"/>` written only when not default.
- Produces: `GanttChartInfo.getBaselineRefs(boolean runtime): List<ChartAggregateRef>` (both refs, empty list when either is missing). `getGanttFields(boolean runtime)` is unchanged (it feeds aesthetic aggregates).

- [ ] **Step 1: Write failing tests** in `GanttBaselineBindingTest`: `testXmlRoundTrip` (both fields and a custom color plus `follow=true` survive `writeContents`/`parseContents`); `testDefaultStyleWritesNothing` (default style adds no `<baselineStyle>`); `testOldXmlLoadsWithoutBaseline` (fields null, color null, follow false); `testFieldsInBindingAndMergedRuntimeFields` (both in `getFields()`, `getMergedRTFields()`, `getBindingRefs(true)` once, after `update`); `testNotAestheticAggregates` (`getAestheticAggregateRefs()` and `getGanttFields(false)` do not contain them); `testCloneAndEquals` (clone equals; changing only a baseline field, the color, or `follow` breaks `equalsContent`); `testRemoveFieldsClearsBaseline`; `testChangeToBarKeepsBaselineAsMeasures` (via `ChangeChartTypeProcessor` the two fields become measures and the getters return null afterwards).
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=GanttBaselineBindingTest -Dmaven.repo.local=Q:/m`
- [ ] **Step 3: Implement** the fields and every site Progress occupies in `GanttVSChartInfo` (setters without `updateChartTypes()`, `getBindingRefs`, `getFields`, `removeFields`, write/parse, `clone`, `equalsContent`, `renameDepended`, `getDynamicValues`, `update` with the r-field null-then-fill, `getMergedRTFields`, both `getFieldByName`, `replaceField`). Add the two fields wherever the three handlers null Start/End/Milestone/Progress, and to the `copyFromGantt` list. The color and follow flag are plain members: cloned, compared, cleared by `removeFields`, not part of `getFields()`.
- [ ] **Step 4: Run the new test plus `GanttProgressBindingTest`, `GanttMilestoneSeedTest`; expect PASS.**

---

### Task 2: Drop handling and binding model plumbing

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/region/ChartConstants.java`, `inetsoft/report/composition/graph/GraphUtil.java` (`isGanttRegion`), `inetsoft/web/binding/handler/ChartDndHandler.java` (`dropToGantt`, `removeDragFields`, `markFields`, private `isBaselineRegion` beside `isProgressRegion`), `inetsoft/web/binding/model/ChartBindingModel.java`, `inetsoft/web/binding/model/graph/OriginalDescriptor.java`, `inetsoft/web/binding/service/ChartInfoModelBuilder.java` (build and paste/set paths), `inetsoft/web/binding/service/graph/ChartRefModelFactoryService.java`, `core/src/main/resources/inetsoft/util/srinter.properties` and the four locale files
- Test: extend `core/src/test/java/inetsoft/web/binding/handler/ChartDndHandlerGanttDropTest.java`

**Interfaces:**
- Consumes: Task 1's setters.
- Produces: `ChartConstants.DROP_REGION_BASELINE_START = 24`, `DROP_REGION_BASELINE_END = 25` (TS mirrors in Task 7); `OriginalDescriptor.BASELINE_START = "BaselineStart"`, `BASELINE_END = "BaselineEnd"`; on `ChartBindingModel`: `getBaselineStartField()/setBaselineStartField(ChartRefModel)`, the same for End, `getBaselineColor()/setBaselineColor(String)` (null = default), `isBaselineFollowsBar()/setBaselineFollowsBar(boolean)`; srinter keys `common.DataEditor.ganttBaselineDate` = "Baseline takes a date measure.", `common.DataEditor.ganttBaselineStartOneField` = "Baseline Start takes one field.", `common.DataEditor.ganttBaselineEndOneField` = "Baseline End takes one field.", `Baseline\ Start=Baseline Start`, `Baseline\ End=Baseline End`.

- [ ] **Step 1: Write failing tests** in `ChartDndHandlerGanttDropTest`: `testDateMeasureLandsOnBaselineStartAndEnd`; `testDateDimensionConvertsToBaselineMeasureWithNote` (1 note, formula `NONE`); `testNonDateRejectedOnBaseline` (`assertThrows(MessageException.class, ...)` with the `ganttBaselineDate` text, field stays null); `testSecondBaselineStartReplacesFirstWithNote`; `testBaselineIgnoredOnClassic` (`!ctx.modern`: drop leaves both fields null); `testBaselineGetsNoMilestoneShapeOrColor`; `testBindingModelCarriesColorAndFollow` (builder output then set path round trips color and flag); the existing Start/End/Milestone/Progress tests stay green.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=ChartDndHandlerGanttDropTest -Dmaven.repo.local=Q:/m`
- [ ] **Step 3: Implement.** In `dropToGantt` add a Baseline branch reusing the Start/End date gate and the `toGanttMeasure` conversion; two regions, one slot each; wire the remaining files like the Progress commit. Add the keys to all five property files.
- [ ] **Step 4: Run `ChartDndHandlerGanttDropTest`, `GanttDurationHintTest`; expect PASS.**
- [ ] **Step 5: Keep `ConstantScopeImmutableTest` green.** The two new public `ChartConstants` entries are exposed to scripts: in `core/src/test/java/inetsoft/util/script/graal/ConstantScopeImmutableTest.java` raise `EXPECTED_SIZES` for Chart 221 to 223 and StyleConstant 511 to 513, and run that test; expect PASS.

---

### Task 3: Element carries the baseline per row; the axis covers it

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/element/IntervalElement.java` (properties, `createGeometry`, `equalsContent`), `inetsoft/graph/geometry/IntervalGeometry.java`, `inetsoft/report/composition/graph/GanttGraphGenerator.java` (`addGanttFields`, `getGanttFields`, `getChartRef`), `inetsoft/report/composition/graph/GraphGenerator.java` (Gantt element branch, `initElement` Gantt loop, `getGanttSegmentKeys`, `getGanttMilestoneColumns`, `_tip_columns_`), `inetsoft/report/composition/graph/GraphUtil.java` (`getChartRef`)
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttBaselineElementTest.java` (new; model it on `GanttProgressElementTest`, adding optional baseline aggregates)

**Interfaces:**
- Consumes: Task 1's `getRTBaselineStartField()`, `getRTBaselineEndField()`, `getBaselineColor()`, `isBaselineFollowsBar()`.
- Produces on `IntervalElement`: `setBaselineVars(String start, String end)` (null clears), `String getBaselineStartVar()`, `String getBaselineEndVar()`, `setBaselineColor(Color)` / `Color getBaselineColor()` (null = default gray), `setBaselineFollowsBar(boolean)` / `boolean isBaselineFollowsBar()`. On `IntervalGeometry`: `double getBaselineFrom()` and `double getBaselineTo()` (the two dates mapped through the bar's own interval scale, NaN when either is missing, `from <= to` after ordering) and `boolean isStripOnly()` (Task 4 sets it; default false).

- [ ] **Step 1: Write failing tests** (modern, with and without a Milestone): `testBaselineReadPerRow` (two tasks with different baselines give geometries whose `getBaselineFrom/To` equal the mapped dates); `testBaselineJoinsTimeScale` (the Y `TimeScale` min/max cover a baseline that starts before every Start and ends after every End; a baseline inside the actual range leaves the range unchanged); `testTimeTargetStaysOnStart` (`getTimeTargetField` still names Start with baseline bound); `testOneSlotAloneIsNaN` (only Baseline Start bound: every `getBaselineFrom()` is NaN, bar count unchanged); `testNoBaselineChartUnchanged` (no slot bound: NaN everywhere, bar count equals the baseline run, same axis range); `testClassicIgnoresBaseline`; `testDifferentBaselineMakesSeparateBars` (same task, Start and End, baselines A and B: 2 bars; rows differing only in the milestone with equal baseline: 1 bar); `testBaselineNotAVarAndNotMilestoneColumn` (the milestone `PointElement` has one var; baseline columns are not in `getGanttMilestoneColumns`); `testReversedBaselineOrdered` (End before Start gives `from <= to`).
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=GanttBaselineElementTest -Dmaven.repo.local=Q:/m`
- [ ] **Step 3: Implement.** `addGanttFields` adds the baseline refs as indices 4 and 5 (null when absent, the same missing-column error). Change `getGanttFields()` from `limit(3)` to a filter on indices 0, 1, 2, 4, 5, so the time scale gets the baseline fields and progress stays out; `fields[0]` still names Start when bound. In `initElement` never `addVar`/`addInterval` for indices 4 and 5. In the Gantt branch set `elem.setBaselineVars(names[4], names[5])` only when `vizContext.modern` and both are non-null, plus the color and follow flag from the info. `createGeometry` reads both values per row, maps them through the interval var's scale, orders them, and stores them on the geometry. Add the baseline names to `getGanttSegmentKeys` and to the `_tip_columns_` hint (as Progress is), and include the new properties in `equalsContent`. Brushed passes use the ALL-prefixed names already placed in `names[4]`, `names[5]`.
- [ ] **Step 4: Run the new test plus `GanttProgressElementTest`, `GanttBarPerSegmentTest`, `GanttEdgeMilestoneTest`, `ModernGanttEndTest`, `GanttTargetAxisTest`; expect PASS.**

---

### Task 4: Strip-only segments (a baseline with no drawable bar)

This is the one part of the design not yet seen in the code. Step 1 is a spike: confirm the approach below works before writing the rest, and if it does not, stop and report instead of improvising.

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/graph/GanttSegmentSelector.java`, `inetsoft/graph/element/IntervalElement.java` (`createGeometry`, where `scale()` returns null for a blank Start (the bar var; End is its base)), `inetsoft/graph/geometry/IntervalGeometry.java`, `inetsoft/report/composition/graph/GraphGenerator.java` (selector construction)
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttBaselineStripOnlyTest.java` (new)

**Interfaces:**
- Consumes: Task 3's baseline properties and `IntervalGeometry.getBaselineFrom/To`.
- Produces: `IntervalGeometry.setStripOnly(boolean)` set for a segment with no bar. The selector takes two more constructor arguments, `String baselineStart, String baselineEnd` (null when not bound); a row it would drop for a blank End, or that is a Start = End milestone row, is kept when both baseline values are non-null. Approach: the kept row becomes a normal-looking geometry positioned as an ordinary bar of its task (so its lane position, and with it the strip's, matches rows that have a bar), flagged strip-only so `BarVO` (Task 5) paints and hit-tests only the strip. Where `scale()` returns null for a blank End, create that geometry from the baseline pair when the row has both baseline values, otherwise skip as today.

- [ ] **Step 1: Spike and write failing tests.** Read `IntervalElement.createGeometry` and `GanttSegmentSelector.accept`, confirm the approach, and write: `testBlankEndWithBaselineKeepsSegment` (geometry exists, `isStripOnly()`); `testBlankEndWithoutBaselineStillDropped`; `testNoStartOrEndWithBaselineKeepsSegment`; `testMilestoneRowWithBaselineKeepsDiamondAndSegment` (the diamond `PointElement` still has its point and the bar element has one strip-only geometry); `testStripOnlyTakesNoExtraSubLane` (a strip-only task sits at the same lane position as a task with a bar, and a chart of only strip-only rows has the same lane geometry as one of only bar rows); `testSegmentRuleWithStripOnly` (two strip-only rows of one task with different baselines are two segments).
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=GanttBaselineStripOnlyTest -Dmaven.repo.local=Q:/m`
- [ ] **Step 3: Implement** the selector arguments and the geometry creation as above; pass the baseline names where `GraphGenerator` builds the selector (~4542).
- [ ] **Step 4: Run the new test plus `GanttBarPerSegmentTest`, `GanttEdgeMilestoneTest`, `GanttMilestoneLaneTest`; expect PASS.**

---

### Task 5: Paint the strip

**Files:**
- Create: `core/src/main/java/inetsoft/graph/visual/GanttBaselineStrip.java` (the constants and the pure layout and color functions)
- Modify: `core/src/main/java/inetsoft/graph/visual/BarVO.java` (constructor beside the progress setup, `paintBar` or its caller, `getShapes`, tooltip hit area)
- Test: `core/src/test/java/inetsoft/graph/visual/GanttBaselineStripTest.java` (new, pure functions) and `core/src/test/java/inetsoft/report/composition/graph/GanttBaselineRenderTest.java` (new; copy the setup of `GanttProgressRenderTest`)

**Interfaces:**
- Consumes: `IntervalGeometry.getBaselineFrom/To`, `isStripOnly()`, the element's `getBaselineColor()` and `isBaselineFollowsBar()` (Task 3, 4), `BarVO.progressTint(Color)`.
- Produces in `GanttBaselineStrip`: constants `HEIGHT_RATIO = 0.30`, `MIN_PX = 3`, `MAX_PX = 8`, `GAP_PX = 2`, `DEFAULT_COLOR` (a mid gray that reads on light and dark themes, checked in the live run); `static double stripHeight(double barPx)` = `clamp(HEIGHT_RATIO * barPx, MIN_PX, MAX_PX)`; `static double fit(double barPx, double lanePx)` returns the strip height, or 0 (hidden) when `GAP_PX + stripHeight(barPx)` exceeds the free space `(lanePx - barPx) / 2` below the bar; `static Color color(Color fixed, boolean followsBar, Color barColor)` = `fixed` or `DEFAULT_COLOR` when `!followsBar` or `barColor` is null (a strip-only row), else `BarVO.progressTint(barColor)`.

- [ ] **Step 1: Write failing tests.** Pure (`GanttBaselineStripTest`): `testHeightIsThirtyPercentClamped` (bar 10 gives 3, bar 20 gives 6, bar 40 gives 8, bar 100 gives 8); `testFitHidesWhenNoRoom` (a lane equal to the bar gives 0; a lane that leaves less than `GAP_PX + height` gives 0; the default half-lane bar gives the height); `testColorModes` (fixed, default gray when null, follow gives `progressTint(bar)`, follow with no bar color gives the fixed color). Render (`GanttBaselineRenderTest`, read pixels with `image.getRGB(x, H - 1 - y)`): `testStripBelowBarSpansBaselineDates` (strip pixels sit below the bar's bottom edge by `GAP_PX`, with the bar's own pixels identical to a chart with no baseline bound); `testBarDoesNotMoveWhenBaselineBound` (bar rect equal with and without the slots, and for a row with a blank baseline); `testStripHiddenInTinyLaneAndWhenSizeFrameFillsLane`; `testStripEndsAtTrueDateWhenAxisClips` and `testReversedAxisRunsFromRightEnd`; `testZeroLengthBaselineIsTwoPxTick`; `testReversedBaselineDrawnBetweenDates`; `testStripCornersRoundedWithRadiusCapped`; `testOneSlotAloneDrawsNoStrip`; `testStripOnlyRowDrawsStripAtSameHeightAsOthers` (and no bar pixels); `testFollowBarColorAndBaselineOnlyUsesFixed`; `testProgressFillStaysOnBarOnly`; `testSvgGroupHoldsStrip` (one annotation group per bar, strip drawn inside it); `testHitAreaForStripOnlyIsTheStripRect`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest='GanttBaselineStripTest,GanttBaselineRenderTest' -Dmaven.repo.local=Q:/m`
- [ ] **Step 3: Implement** `GanttBaselineStrip`, then in `BarVO`: compute the strip's extent in the bar's logic space from `getBaselineFrom/To` the way the progress extent is computed (not from the clipped rect), place it across the bar on the screen-lower side after `GAP_PX`, paint it with the color from `GanttBaselineStrip.color` using the bar's alpha and corner logic, inside the same SVG group, and add it to `getShapes()` only for a strip-only geometry. Skip when `fit` returns 0, when the geometry has no baseline, or when `isPolar()`. A strip-only geometry paints no bar. Never change the bar's own rect.
- [ ] **Step 4: Run both new tests plus `GanttProgressRenderTest`, `ModernMarkBrightnessTest`, `GanttBarPerSegmentTest`; expect PASS.**

---

### Task 6: Tooltip and row order

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/region/PlotArea.java` (`getToolTip`, the Gantt branch and the format lookup), `inetsoft/report/composition/graph/GanttGraphGenerator.java` (`applyStartOrder`, `StartOrder`)
- Test: `core/src/test/java/inetsoft/report/composition/region/GanttBaselineTooltipTest.java` (new; copy `GanttProgressTooltipTest`) and extend `core/src/test/java/inetsoft/report/composition/graph/GanttRowOrderTest.java`

**Interfaces:**
- Consumes: Task 3's baseline vars, Task 4's strip-only geometry.
- Produces: a tooltip line "Baseline: {start} to {end}" (dates formatted like Start and End) appended after the existing lines on a bar or its strip; a strip-only row shows the task's labels and that line only. `StartOrder` orders a task by its earliest Start and, when the task has no Start on any row, by its earliest Baseline Start.

- [ ] **Step 1: Write failing tests**: `testTooltipShowsBaselineLine`, `testBaselineDatesFormattedLikeStart`, `testNoBaselineLineWhenEitherBlank`, `testStripOnlyTooltipHasLabelsAndBaselineOnly` (no Start or End lines), `testCustomTooltipIndicesUnchanged`; in the row-order test `testTaskWithoutStartSortsByBaselineStart` and `testTaskWithStartIgnoresBaseline`.
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement.** Add the two baseline refs after Progress in the `list` at the Gantt branch of `getToolTip` so they land in `allfields`, supply their date format directly as Progress does, and make the line print only when both are present. Give `StartOrder` the Baseline Start column as a fallback.
- [ ] **Step 4: Run the new tests and the existing region and row-order tests; expect PASS.**

---

### Task 7: Portal UI

**Files:**
- Modify (under `web/projects/portal/src/app/`): `binding/data/chart/chart-binding-model.ts`, `binding/editor/binding-editor.component.ts`, `binding/editor/chart/chart-high-low-pane.component.html` (and its component `.ts` for the color control), `binding/services/chart/chart-editor.service.ts` (`getDNDType`), `binding/services/chart/vs-chart-editor.service.ts` (`isFieldAcceptable`), `binding/util/graph-util.ts`, `binding/event/change-chart-ref-event.ts`, `binding/services/assistant/chart-context-helper.ts`, `binding/services/assistant/types/chart-binding-info.ts`, `common/util/chart-constants.ts`
- Test: extend `binding/services/chart/vs-chart-editor.service.spec.ts`, `binding/event/change-chart-ref-event.spec.ts`, `binding/editor/chart/chart-high-low-pane-gantt.spec.ts`

**Interfaces:**
- Consumes: `DROP_REGION_BASELINE_START = 24`, `DROP_REGION_BASELINE_END = 25` (Task 2), the srinter labels.
- Produces: `ChartBindingModel.baselineStartField?: ChartRef`, `baselineEndField?: ChartRef`, `baselineColor?: string`, `baselineFollowsBar?: boolean`; field type strings `"baselineStart"`, `"baselineEnd"`.

- [ ] **Step 1: Write failing specs**: `accepts a date measure on the baseline slots`, `refuses a string or numeric non-date on the baseline slots`, `getDNDType returns the two baseline regions`, `change-chart-ref-event carries the baseline fields`; pane: `renders Baseline Start and Baseline End after Progress for a modern Gantt`, `does not render them on a classic Gantt or a non-Gantt`, `shows the color control with Fixed and Same as bar, muted`, `changing the mode or color updates the binding model`.
- [ ] **Step 2: Run, expect FAIL.** `cd web && npx ng test portal --include=projects/portal/src/app/binding/services/chart/vs-chart-editor.service.spec.ts --watch=false`
- [ ] **Step 3: Implement** per the files above, inside the same `@if (bindingModel.vizModern)` as Progress. `isFieldAcceptable` keeps the date gate for the two new types. `getBindingRefs` includes both fields; the aesthetics-allowed function returns false for them. The color control sits next to the two rows: a mode choice (Fixed, Same as bar, muted) and, in Fixed mode, a color picker with a reset to the default gray.
- [ ] **Step 4: Run the touched specs and the three `binding-editor` specs; expect PASS.**

---

### Task 8: Verification and docs

**Files:**
- Modify: `docs/superpowers/gantt-verification/README.md` (add a Baseline section with the scenarios actually run).

- [ ] **Step 1: Broad Java run.** `./mvnw -o test -pl core -Dtest='Gantt*,ModernGantt*,ModernMark*,ChartDndHandler*,VSChartBindingHandler*,ChangeChart*,ConstantScopeImmutableTest' -Dmaven.repo.local=Q:/m`; expect 0 failures. (`ConstantScopeImmutableTest` is already adjusted in Task 2.)
- [ ] **Step 2: Live check** on a worktree server with the reference layout: four tasks, a Today line, Progress together with a baseline, a blank-baseline row, a baseline-only row, a Start = End milestone with a baseline, tiny and tall lanes, a size frame that fills the lane, faceted and brushed charts, hover and selection, PNG and PDF export, light and dark theme, both color modes. Tune the four constants and the default gray by eye and record the final values. A Gantt without baseline is compared to the same dashboard before the change.
- [ ] **Step 3: Gallery e2e** (the `epic-gallery-regression` skill): ProjectManagement and every chart with no baseline still match base.
- [ ] **Step 4: Hand over** a summary of what ran, the tuned constants, and the fr, ja and zh strings still to be translated.
