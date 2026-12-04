# Gantt Brief: Remaining Items Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship the Gantt changes from the "Gantt Chart Brief" that PR #8510 and PR #8511 did not cover, in the brief's agreed order, so milestones and bars draw correctly without worksheet workarounds.

**Architecture:** Almost everything lives in three places: `GanttGraphGenerator` / `GraphGenerator.createElement0` (the two elements: an `IntervalElement` for bars and a `PointElement` tagged `HINT_GANTT_MILESTONE` for diamonds), the graph engine's elements/visuals (`IntervalElement`, `PointElement`, `PointVO`), and the binding layer (`ChartDndHandler.dropToGantt`, `VSChartBindingHandler`). Each task is independent and ships behind a test that reproduces the brief's finding first. Items 12 to 16 (progress, baseline, groups, dependencies, critical path) are deferred to their own specs (see the last section).

**Tech Stack:** Java 21, JUnit 5 (`core/src/test/java/...`), Angular/Vitest only for Task 8.

**Spec:** the brief, https://claude.ai/artifact/9XfizeF942369S5A4wEU5o (sections "Changes: one list", "Decisions" agreed 2026-11-05). Related design already in progress and out of scope here: `docs/superpowers/specs/2026-11-13-gantt-legend-milestone-symbol-design.md`.

## Already covered (do not redo)

| Brief item | Status | Where |
|---|---|---|
| 9 Today line | Done | #8511: Targets tab on a Gantt, `GraphTarget.GANTT_TIME_AXIS`, `TODAY` value, `GanttGraphGenerator.getTimeTargetField()` |
| 2 (legend glyph only) | Done | #8122, #8510: `ColorLegend` / `ColorLegendItem` draw the milestone shape per entry |
| 4 (partly) | Done for modern charts | #8426 end padding (`TimeScale.setEndPadRatio`), #8861 label every tick (`setLabelFit`). Not done: room for a milestone at the start of the axis (the end side is sized from chart padding, not the marker), min/max/interval controls (Task 6) |

Everything below is what is left. Verify each "Not done" claim in the first step of its task before writing code, since the brief was written before some of these landed.

## Global Constraints

- Decisions from the brief (agreed 2026-11-05), verbatim where they set copy: labels go above the diamond, staggered in two vertical levels, hidden (tooltip kept) if they still collide; legend shows only fields the author bound and drops the "Measures: Start, Milestone" block; Shape and Text stay, scoped to the milestone, no fourth slot; a milestone on a bar's start or end is drawn centred on the exact date, on top of the bar, with a white outline; a dropped date dimension converts to a measure with a short note, a non-date keeps the existing error `common.DataEditor.ganttDateField`; a second field in Milestone shows "Milestone takes one field. Unpivot your table to use several."
- Do not change non-Gantt chart types or the classic (`VizContext.LEGACY`) Gantt look unless the task says so; gate visual changes on `vizContext.modern` as the existing Gantt code does.
- Repo files are CRLF; edit with the Edit tool, not scripts that rewrite whole files.
- User preference: no commits and no mid-session Maven builds. Each task's "run" steps list the command for the final build; run them only when asked or at the end. Do not commit.
- New user-visible strings go in `core/src/main/resources/inetsoft/util/srinter.properties` (and the locale files this repo keeps next to it).

## Review Focus

- A Gantt with no milestone field bound must be unchanged by every task (most likely to regress).
- Blank Start, End or Milestone values in some rows: no exception, other rows still draw (the brief says today the mark vanishes silently).
- Two milestones on the same task and the same date (tie case) and a milestone on exactly the bar's Start or End.
- A date dimension with a date level (e.g. Month) dropped on a slot, versus a non-date dimension.
- Brushed charts (`adata != null`) and PNG/PDF export, because the scale and element code has separate branches for them (`GraphGenerator` ~2348).

## Order

Brief's agreed order is 1, 2, 4 first. Tasks are numbered to follow it, with the cheap, independent fixes (3, 7, 8) after because they do not touch the element model.

---

### Task 1: One bar per task segment (brief item 1)

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/graph/GraphGenerator.java` (`createElement0`, Gantt branch ~4156) and/or `GanttGraphGenerator.java`
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttBarPerSegmentTest.java` (new; copy the graph setup from `ModernGanttEndTest`)

**Interfaces:**
- Produces: a rule "rows with the same task (all Y dimensions), Start and End draw one bar". The milestone `PointElement` still sees every row.

- [ ] **Step 1: Reproduce.** Write `testDuplicateRowsDrawOneBar`: dataset with task "Gamma", Start/End identical on 3 rows with milestones on 3 different dates. Assert the interval element's visual objects for Gamma number 1 and the point element's number 3. Also `testDistinctSegmentsKeepOwnBars` (same task, two different Start/End pairs: 2 bars).
- [ ] **Step 2: Run, expect FAIL** on bar count 3 vs 1. `./mvnw test -pl core -Dtest=GanttBarPerSegmentTest`
- [ ] **Step 3: Implement.** Decide where to dedupe: prefer giving only the bar element a deduplicated view of the data (a `DataSet` wrapper keyed on Y dims + Start + End) and leaving the point element on the full set. Check first whether `GraphElement` can take its own dataset (`GraphElementSubDataSet` is the existing mechanism); if it cannot, dedupe in the bar element's visual-object creation instead. Keep brushed (`adata`) data consistent.
- [ ] **Step 4: Run, expect PASS**, plus `ModernGanttEndTest` and `ModernGanttTicksTest`.

---

### Task 2: Scope Shape, Text and Color to the milestone (brief item 2, remainder)

**Files:**
- Modify: `GraphGenerator.java` (frame assignment for the Gantt elements, ~4990-5013 and `fixShapeFrame`), `inetsoft/graph/guide/legend/ColorLegend.java` if the legend still splits
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttMilestoneAestheticScopeTest.java` (new)

**Interfaces:**
- Consumes: the milestone `PointElement` created in Task 1's neighbour code (`HINT_GANTT_MILESTONE`).
- Produces: bars carry no shape frame, no text/label from the Text slot, and a color frame only if Color is bound to a bar-level field.

- [ ] **Step 1: Reproduce (code read first).** Confirm where Shape/Text/Color frames reach the `IntervalElement` (line ~5010 applies the shape frame to every Gantt element: `elem.getShapeFrame() == null || GraphTypes.isGantt(chartType)`). Write `testBarsHaveNoShapeOrTextFrame` (Shape and Text bound to a Name field; assert interval element `getShapeFrame()` is null and `getTextFrame()` is null, point element keeps both) and `testEmptyMilestoneRowsAddNoLegendEntries` (rows with null milestone add no entry; one color legend block).
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement** in the frame-assignment code: skip shape and text frames for the bar element, and drop null-milestone rows from the milestone-colored legend. Keep #8510's per-entry shape behaviour (`ColorLegendMilestoneShapeTest` must still pass).
- [ ] **Step 4: Run** `-Dtest=GanttMilestoneAestheticScopeTest,ColorLegendMilestoneShapeTest,ColorLegendItemShapeTest`; expect PASS.

---

### Task 3: Accept date dimensions on a Gantt slot (brief item 3)

**Files:**
- Modify: `core/src/main/java/inetsoft/web/binding/handler/VSChartBindingHandler.java` (`createChartRef` ~380 builds a `VSChartDimensionRef` for dimensions; `dropToGantt` ~317 returns early when `!ref.isMeasure()`), `ChartDndHandler.java` (`dropToGantt` ~660, same early return)
- Modify: `srinter.properties` (two strings)
- Test: `core/src/test/java/inetsoft/web/binding/handler/ChartDndHandlerGanttDropTest.java` (new)

**Interfaces:**
- Produces: `ChartRef ChartDndHandler.toGanttMeasure(ChartRef dim)` returning a `VSChartAggregateRef` (formula `AggregateFormula.NONE`, `setOriginalDataType` from the dimension) for a date dimension, throwing `MessageException(common.DataEditor.ganttDateField)` for a non-date.

- [ ] **Step 1: Write failing tests.** `testDateDimensionDropBecomesMeasure` (drop a date `VSChartDimensionRef` on `DROP_REGION_START`; assert `getStartField()` is a `ChartAggregateRef` with formula NONE), `testNonDateDimensionKeepsError`, `testSecondMilestoneFieldReplacesAndWarns` (assert the message `Milestone takes one field. Unpivot your table to use several.` is surfaced).
- [ ] **Step 2: Run, expect FAIL** (today the drop returns silently).
- [ ] **Step 3: Implement** the conversion before the `isMeasure()` guard in both `dropToGantt` methods, then continue the existing flow. Surface the "converted to a measure" note through the existing drop-landing feedback (`Landing` in `VSChartBindingHandler`); if it has no non-blocking notice, use the same channel the second-milestone message uses and flag that in the PR.
- [ ] **Step 4: Run, expect PASS.**

---

### Task 4: Keep milestones on the bar's line (brief item 8) and draw zero-duration rows (item 7)

**Files:**
- Modify: `GraphGenerator.java` (Gantt branch ~4156: bar `setZeroHeight`, milestone collision/lane settings), possibly `inetsoft/graph/element/PointElement.java`
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttMilestoneLaneTest.java` (new)

- [ ] **Step 1: Reproduce.** `testMilestoneSharesParentBarLane` (parent key on Y, child row with Start = End and a milestone): assert the diamond's y centre equals the bar row's centre. `testZeroDurationRowDrawsTick`: Start = End, no milestone: assert one visual object with width > 0. `testBlankEndStillDraws` documents the decision on blank End (the brief leaves it open: default to drawing nothing and covering it with a test that pins "no exception").
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement.** Item 7: `elem.setZeroHeight(n)` on the Gantt `IntervalElement` (the setter exists; check the transposed Gantt actually applies it along time). Item 8: stop the milestone point taking a sub-lane (check the collision modifier on the point element and any dodge applied because Y has a parent dimension), and for Start = End with a milestone value draw only the diamond.
- [ ] **Step 4: Run, expect PASS.**

---

### Task 5: Milestone label placement (brief item 5)

**Files:**
- Modify: `inetsoft/graph/visual/PointVO.java` (milestone label logic ~292), `GraphGenerator.java` (label placement for the milestone element)
- Test: `core/src/test/java/inetsoft/graph/visual/GanttMilestoneLabelTest.java` (new)

- [ ] **Step 1: Write failing tests.** `testLabelAboveDiamond`; `testCloseLabelsStaggerInTwoLevels` (two milestones a few pixels apart: label y positions differ); `testStillCollidingLabelHidden` (three close ones: the third is not drawn, its tooltip is still available).
- [ ] **Step 2: Run, expect FAIL.**
- [ ] **Step 3: Implement** placement per the Decision row: above, then second level, then hide. Reuse any existing label-collision helper in `GraphElement`/`VO` before writing one.
- [ ] **Step 4: Run, expect PASS.** Also check the SVG fade-in class on milestone labels (`PointVO` ~292) still applies.

---

### Task 6: Keep edge milestones whole, and axis controls (brief item 4, remainder)

No arbitrary padding. The plot makes room for a milestone only when one sits at an end of the time axis, and the room is the marker's own half-size, so the marker is never cut off and the date stays exact.

**Files:**
- Modify: `GanttGraphGenerator.fixGanttCoord` (today only `time.setEndPadRatio(endPadRatio(padding.right, plot))` exists, sized from the chart's right padding, not from the marker), `inetsoft/graph/scale/TimeScale.java` (`setEndPadRatio` ~368; add the start-side counterpart), axis property dialog model/UI for min, max, interval (Angular `web/projects/portal/src/app/...` axis dialog, find via the existing scale-minimum field)
- Read for the marker size: the milestone `PointElement`'s size frame as built in `GraphGenerator.createElement0` (~4173) and `ModernMarkSizes`
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttEdgeMilestoneTest.java` (new)

**Interfaces:**
- Produces: `static double GanttGraphGenerator.edgeRoomRatio(double markerHalfPx, double plotPx)`, the range fraction that makes `markerHalfPx` pixels of room on an axis `plotPx` pixels wide (same shape as the existing `endPadRatio`, whose `plotPx > 2 * pad` guard it should keep). Used for each end that needs it.
- Produces: `TimeScale.setStartPadRatio(double)`, mirroring `setEndPadRatio`.

- [ ] **Step 1: Verify the gap.** Read `TimeScale.setEndPadRatio` and the label-fit code that uses it, and confirm the end pad exists for the last tick label rather than for markers (the two needs can overlap; neither should shrink the other). Check whether a start-side pad exists and whether the axis dialog already exposes minimum, maximum and increment for a Gantt time axis (the brief says the time scale has increment and tick-count settings).
- [ ] **Step 2: Write failing tests** in `GanttEdgeMilestoneTest`, asserting on the milestone visual objects' bounds against the plot bounds, not on exact date ranges (the pixel-to-date conversion is approximate):
  - `testMilestoneAtAxisStartIsWhole`: milestone on the earliest date, its bounds lie inside the plot.
  - `testMilestoneAtAxisEndIsWhole`: same for the latest date (the brief's Gamma on 2026-05-01).
  - `testInteriorMilestonesLeaveRangeUnchanged`: no milestone at either end, the scale range equals the range without this change.
  - `testNoMilestoneFieldUnchanged`: a Gantt with no milestone bound has an identical range to today.
  - `testMarkerBiggerThanDefaultStillFits`: the room follows the marker's configured size.
  - `testAuthorMinMaxRespected`: an author minimum/maximum is not extended.
- [ ] **Step 3: Run, expect FAIL** (start side cut off, and end side sized from the chart padding). `./mvnw test -pl core -Dtest=GanttEdgeMilestoneTest`
- [ ] **Step 4: Implement** in `fixGanttCoord`: find whether the milestone data holds a value equal to the scale's minimum and/or maximum (with the brushed `adata` case included), take the marker half-size in pixels from the milestone element's size frame, and set the start and end ratios only for the ends that need it. Keep the end pad that serves the last tick label; use the larger of the two needs, not their sum. Keep the modern-only gate used today; leave the classic look alone.
- [ ] **Step 5: Axis controls.** If the axis dialog lacks minimum, maximum or interval for a Gantt time axis, expose them (author values win over the room added in Step 4), and add a Vitest spec next to the dialog component.
- [ ] **Step 6: Run, expect PASS**, plus `ModernGanttEndTest` and `ModernGanttTicksTest`.
- [ ] **Step 7: Labels.** Decide with Task 5 whether a milestone label at an edge shifts inward or the same room covers its width; record the decision in Task 5's test (`GanttMilestoneLabelTest`), not here.

---

### Task 7: Row order (brief item 6)

**Files:**
- Modify: the Y-dimension sort handling for Gantt in `GanttGraphGenerator` / binding layer (find where task rows get their alphabetical sort), `GanttChartInfo` if a new option is stored
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttRowOrderTest.java` (new)

- [ ] **Step 1: Find what exists.** Check whether the existing dimension sort option "original order" works on a Gantt Y dimension; if so this task is only a UI/default change.
- [ ] **Step 2: Write failing tests.** `testAsInDataOrderKeepsRowSequence`, `testSortByStartDate`.
- [ ] **Step 3: Implement** the two options named in the brief ("as in data", "sort by Start").
- [ ] **Step 4: Run, expect PASS.**

---

### Task 8: Small items (brief items 10 and 11)

**Files:**
- Modify: where the model switches "show values" off for Gantt (search `isGantt` in `ChartPropertyDialogService` / `ChartPlotOptionsPaneModel`); product docs for Start plus duration
- Test: `core/src/test/java/inetsoft/web/graph/model/dialog/GanttShowValuesTest.java` (new)

- [ ] **Step 1: Write failing test** `testShowValuesEnabledForGantt` against the plot options pane model.
- [ ] **Step 2: Run, expect FAIL.** Then enable it and confirm bar labels draw in a rendering test; if they do not, fall back to documenting the Text route (the brief allows either).
- [ ] **Step 3: Document** the worksheet formula (End = Start + duration) in the Gantt help text. Native Duration slot is out of scope (M).

---

## Deferred (need their own spec first)

Items 12 progress, 13 baseline vs actual, 14 collapsible groups and summary bars, 15 dependencies, 16 critical path. The brief says 13 and 14 need a design and test drilling first, 15 is XL, and 16 depends on 15. Item 12 is the most requested; propose speccing it right after Task 8.

## Open questions for review

1. The "converted to a measure" note in Task 3: is there an existing non-blocking notice channel in the binding landing, or should the note use the message dialog?
2. Blank End: draw a marker (as for item 7) or stay empty? The plan pins "no exception, nothing drawn".
3. Task 6: should classic charts also keep edge milestones whole, or modern only as today?
4. Task 6: the axis range now depends on whether a milestone is at an edge. The plan accepts that, since the dates stay exact. Prefer a constant half-marker margin instead?
