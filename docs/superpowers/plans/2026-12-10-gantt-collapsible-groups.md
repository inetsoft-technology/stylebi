# Gantt Collapsible Groups and Summary Bars Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A modern Gantt with several Y dimensions lets the viewer drill up an axis level to see that level as one summary bar per group (earliest Start to latest End, baseline span, duration-weighted progress, child milestones kept), and drill down to bring the rows back.

**Architecture:** The chart keeps its bindings and its detail rows. A per-viewer transient level (`ganttDeepestLevel`) on `ChartVSAssemblyInfo` tells `GanttGraphGenerator` to truncate its Y dims, append computed summary rows to the single graph data set (marked by a role column), and draw them with a second `IntervalElement` in a summary look while the detail bar is not drawn. The existing modern axis drill pills and `/vschart/drill` event drive the level; a Gantt branch in `VSChartDrillService.doDrill` sets the level instead of re-binding the chart.

**Tech Stack:** Java 21 (core graph engine, Spring STOMP handlers), JUnit 5 + Mockito, Angular 17+ with vitest (one spec only).

**Spec:** `docs/superpowers/specs/2026-12-10-gantt-collapsible-groups-design.md` (mockup `2026-12-10-gantt-collapsible-groups-mockup.html`). Read both before Task 1.

## Global Constraints

- Modern charts only (`VizContext.modern`); classic Gantt unchanged.
- State is per viewer session, never saved: no XML (`writeAttributes`, `writeContents`, `parseAttributes`, `parseContents` stay untouched), not in bookmarks; fresh runtimes (scheduled export) draw the author's binding.
- No new query and no filter. Chart bindings are never modified by a collapse.
- Collapse is off when the chart has fewer than 2 Y dims, or any Y field already has a cube or date-level drill (`VSUtil.getChartDrillOp` non-empty), or the chart is brushed.
- Only rows that draw a task bar count toward a summary: Start and End both present, End not blank, and not a milestone-only row (Start = End with a milestone value). Milestone-only rows still draw their diamonds.
- Span = min Start to max End of counted rows. Baseline = min Baseline Start to max Baseline End over counted rows that have both. Progress = sum(progress x duration) / sum(duration) over counted rows with a progress value, duration = End minus Start, progress clamped to 0..1 first; no qualifying row or total duration 0 gives a plain bar. Fill = that fraction of the summary span from its Start.
- Default summary colors: `#3D4A5E` on light, `#B8C2D1` on dark; end caps; neutral, set in the generator, not by the author.
- Milestones in the summary view are drawn by default behind ONE switch, `GanttSummaryLevels.isMilestonesInSummary()`, read in one place (Task 5). Turning it off changes nothing else.
- Keep CRLF line endings on every file (the repo is CRLF; rewriting a file with LF flips the whole file).
- Do not commit. The user commits manually. Leave all changes in the working tree of this worktree.
- Tests: `./mvnw -q test -pl core -Dtest=<Class> -Dmaven.repo.local=Q:/m -Dsurefire.failIfNoSpecifiedTests=false` run from the worktree root (Q:\src\stylebi\.claude\worktrees\gantt-collapsible-groups). Gantt test boilerplate: copy `GanttBarPerSegmentTest.plot` and `GanttProgressRenderTest.render` (annotations `@ExtendWith(SpringExtension.class) @ContextConfiguration(classes = BaseTestConfiguration.class, initializers = ConfigurationContextInitializer.class) @SreeHome @Tag("core")`; modern needs `info.setVizMark(VizMark.MODERN_LIGHT)`).

## Review Focus

Inputs the spec implies that no task would otherwise test; each has its test in the named task.

1. A group whose children are all blank-End or milestone-only: no summary bar, its diamonds still draw, no exception (Task 2, Task 5).
2. A chart with one Y dim, or a Y dim that already has a date-level drill: no collapse, no controls, drawn as today (Task 6).
3. The author removes a Y dim or edits the binding while a viewer has the level collapsed: the level resets, never indexes past the Y count (Task 1).
4. A brushed chart or a faceted chart (X dims) with a collapsed level: draws, no exception; brushed draws expanded (Task 5).
5. Total child duration 0 (all Start = End) and children with out-of-range progress: plain bar, clamped weights (Task 2).

---

### Task 1: Viewer state on `ChartVSAssemblyInfo`

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java` (new transient field near the others at ~4132; `clone` ~1852; `copyViewInfo` ~2307, the `!Tool.equalsContent(cinfo, ninfo.cinfo)` block ~2473)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/GanttDeepestLevelTest.java` (pattern: `ResetCopyCreationDefaultsTest`)

**Interfaces:**
- Produces: `public int getGanttDeepestLevel()` (the level clamped to `0..yCount-1`; unset means `yCount-1`, fully expanded; `yCount` = `getVSChartInfo().getRTYFields().length`, 0 gives 0); `public void setGanttDeepestLevel(int level)`; `public boolean isGanttCollapsed()` (true when the clamped level is below `yCount-1`). Field: `private transient Integer ganttDeepestLevel`.

- [ ] **Step 1: Write the failing tests** `GanttDeepestLevelTest`: `unsetIsFullyExpanded` (3 Y dims, `getGanttDeepestLevel()==2`, `isGanttCollapsed()` false); `setLevelIsReadBack` (set 1, get 1, collapsed); `levelIsClampedToTheYCount` (set 9 gives 2; set -4 gives 0); `aCloneCarriesTheLevel`; `copyViewInfoKeepsTheLevelWhenTheBindingIsUnchanged`; `copyViewInfoResetsTheLevelWhenTheBindingChanges` (source info has a different Y list; target level back to unset).
- [ ] **Step 2: Run and confirm they fail** (methods not defined).
- [ ] **Step 3: Implement** the field and accessors; copy the field in `copyViewInfo` from the source info, setting it to null instead when `!Tool.equalsContent(cinfo, ninfo.cinfo)`; `clone` already copies primitives and boxed fields, do not reset it. Do not touch XML methods or `equalsContent`.
- [ ] **Step 4: Run** `GanttDeepestLevelTest`. Expected: all pass.

---

### Task 2: Summary roll-up computation

**Files:**
- Create: `core/src/main/java/inetsoft/report/composition/graph/GanttSummaryRollup.java`
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttSummaryRollupTest.java`

**Interfaces:**
- Produces:
  ```java
  final class GanttSummaryRollup {
     GanttSummaryRollup(DataSet data, String start, String end, String milestone,
                        String progress, String baselineStart, String baselineEnd);
     List<Summary> rollup(List<String> groupDims);
     record Summary(List<Object> keys, Object start, Object end, Object baselineStart,
                    Object baselineEnd, Double progress, int taskCount, int firstRow) {}
     static long toMillis(Object date);   // Date or Number
  }
  ```
  `milestone`, `progress`, `baselineStart`, `baselineEnd` may be null (unbound). `keys` holds the group values in `groupDims` order. A group with no counted row is omitted from the result. `start`, `end`, `baselineStart`, `baselineEnd` are the original cell objects (same type the data set holds), not converted. Group order is first appearance in the data. `firstRow` is the first data row of the group.
- Consumes: `DataSet` (`inetsoft.graph.data.DataSet`); read dates the way `IntervalElement` does (check its Date/Number handling at `IntervalElement.createGeometry` and mirror it in `toMillis`).

- [ ] **Step 1: Write the failing tests** (`DefaultDataSet`, header row first). Names and assertions:
  - `spanIsEarliestStartToLatestEnd`: groups A: rows (3..9), (1..4), (6..12) give start 1, end 12, taskCount 3.
  - `aBlankEndRowDoesNotCount`: a row with Start and blank End is not in taskCount or the span.
  - `aMilestoneOnlyRowDoesNotCount`: a row with Start = End and a milestone value is not counted; a Start = End row with no milestone is counted.
  - `aGroupWithNoCountedRowIsOmitted`.
  - `baselineSpansTheRowsThatHaveBoth`: one child with only Baseline Start is ignored; the others give min start and max end.
  - `noBaselineGivesNull`.
  - `progressIsDurationWeighted`: durations 10, 10, 20 with progress 1.0, 0.5, 0 gives 0.375 (assertEquals with delta 1e-9).
  - `progressClampsBeforeWeighting`: values 1.5 and -3 are read as 1 and 0.
  - `rowsWithoutProgressAreLeftOut`: they are in neither sum; if none have it, `progress()` is null.
  - `zeroTotalDurationGivesNullProgress`: all Start = End.
  - `groupsKeepFirstAppearanceOrderAndKeys`: two group dims, keys `["Site 01","Area 1"]`.
  - `unboundOptionalFieldsAreAllowed`: null milestone, progress, baseline names.
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** `GanttSummaryRollup` per the rules in Global Constraints. Reuse `IntervalElement.progressFraction(Object)` for the clamp (NaN means no value).
- [ ] **Step 4: Run** `GanttSummaryRollupTest`. Expected: all pass.

---

### Task 3: Data set carrying the summary rows

**Files:**
- Create: `core/src/main/java/inetsoft/report/composition/graph/GanttSummaryDataSet.java` (model on `report/composition/graph/UnionDataSet` and `graph/data/AbstractDataSetFilter`)
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttSummaryDataSetTest.java`

**Interfaces:**
- Consumes: `GanttSummaryRollup.Summary` (Task 2).
- Produces:
  ```java
  final class GanttSummaryDataSet extends AbstractDataSetFilter {
     static final String ROLE_COLUMN = "__gantt_summary_role";   // "summary" on summary rows, null on others
     static final String COUNT_COLUMN = "__gantt_summary_count"; // Integer taskCount, null on others
     static final String LABEL_COLUMN = "__gantt_summary_label"; // "3 TC", null on others
     GanttSummaryDataSet(DataSet base, List<GanttSummaryRollup.Summary> summaries,
                         List<String> groupDims, String start, String end,
                         String progress, String baselineStart, String baselineEnd);
     static boolean isSummary(DataSet data, int row);   // reads ROLE_COLUMN through any wrapper
  }
  ```
  Row count = base rows + summaries. Summary row cells: group dims from `keys`, start/end/baseline/progress from the summary, every other column null. Base rows answer from the base data set with the two new columns null. `getBaseRow` of a summary row returns -1, as `UnionDataSet` does.

- [ ] **Step 1: Write the failing tests:** `rowCountIsBasePlusSummaries`; `baseRowsAreUnchangedAndNotSummary`; `summaryRowCarriesTheRolledUpValues` (start, end, progress 0.375, count 3, label "3 TC", group key in the first dim, other dims null); `isSummaryReadsThroughAWrappingDataSet` (wrap in `new AliasedColumnDataSet` or the data set `GraphGenerator.getFixedDataSet` returns, and assert `isSummary` still works); `getBaseRowOfASummaryRowIsMinusOne`; `theNewColumnsAreInTheHeaders`.
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** the class. Column-type lookups (`getType`) for the two new columns return `String.class` and `Integer.class`; for the copied columns return the base column's type.
- [ ] **Step 4: Run** `GanttSummaryDataSetTest`. Expected: all pass.

---

### Task 4: Summary look on the bar element

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/element/IntervalElement.java` (new `summary` flag and `summaryColor`, with getters/setters near `baselineColor`), `core/src/main/java/inetsoft/graph/geometry/IntervalGeometry.java` (carry `isSummary()`/`getSummaryColor()` as it carries `getProgress`), `core/src/main/java/inetsoft/graph/visual/BarVO.java` (paint: neutral color, end caps; progress split and baseline strip keep working)
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttSummaryRenderTest.java` (pattern: `GanttProgressRenderTest.render`, including its `SVGSupport` stub)

**Interfaces:**
- Produces: `IntervalElement.setSummary(boolean)`, `boolean isSummary()`, `setSummaryColor(Color)`, `Color getSummaryColor()`; `IntervalGeometry.isSummary()`, `getSummaryColor()`. A summary bar is drawn in `summaryColor` (not the aesthetic frame color), with a 3 px cap at each end 4 px taller than the bar (the mockup: end caps), and still paints the progress split and the baseline strip.

- [ ] **Step 1: Write the failing tests** (render a one-row Gantt whose bar element has `setSummary(true)`, `setSummaryColor(new Color(0x3D4A5E))`): `aSummaryBarPaintsInTheSummaryColor` (pixel at the bar middle equals the color); `aSummaryBarHasEndCaps` (pixel just above the bar at its left edge column is the color, while for a normal bar it is the background); `aSummaryBarKeepsItsProgressSplit` (with progress 0.5 the left half is the color and the right half a lighter tint, as `BarVO.progressTint` gives); `aNormalBarIsUnchanged` (summary false: same pixels as today).
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** flag, geometry carry and paint. Caps go in `BarVO.paintBar` after the fill, in the summary color, clipped to the plot.
- [ ] **Step 4: Run** `GanttSummaryRenderTest`, then `GanttProgressRenderTest` and `GanttBaselineRenderTest` (no regression). Expected: pass.

---

### Task 5: Generator wiring

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/graph/GanttGraphGenerator.java` (`createEGraph0` ~87-125: truncate `ydims` after `addYDFields()`; read the level from the assembly info), `core/src/main/java/inetsoft/report/composition/graph/GraphGenerator.java` (the Gantt branch of `createElement0` ~4567-4655: summary element, selectors, milestone point)
- Create: `core/src/main/java/inetsoft/report/composition/graph/GanttSummaryLevels.java`
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttSummaryChartTest.java`

**Interfaces:**
- Consumes: Tasks 1 to 4; `GanttSummaryDataSet.isSummary`.
- Produces (`GanttSummaryLevels`, package-private final class with statics):
  ```java
  static boolean isEligible(VSChartInfo info, boolean modern, boolean brushed);   // see Global Constraints
  static boolean isMilestonesInSummary();   // default true; reads SreeEnv property "gantt.summary.milestones"
  static List<String> visibleYDims(List<String> ydims, int deepestLevel);        // first deepestLevel+1 names
  ```
  `GanttGraphGenerator` uses `ChartVSAssemblyInfo.getGanttDeepestLevel()` when built from an assembly (the `ChartInfo`-only constructors are always fully expanded). When `isEligible(...)` and `isGanttCollapsed()`: (1) `ydims` is cut to `visibleYDims`; (2) `data` (and `adata`) becomes `new GanttSummaryDataSet(...)` using `new GanttSummaryRollup(...).rollup(xdims + visible ydims)`; (3) the detail bar `IntervalElement` is not added; (4) a summary `IntervalElement` is added with `setSummary(true)`, the neutral color, `setProgressVar`/`setBaselineVars` as the detail bar has them, and a `GraphtDataSelector` accepting only rows where `isSummary(data,row)`; (5) the milestone `PointElement` keeps its rows but gets a selector that rejects summary rows, and is not added at all when `!isMilestonesInSummary()`. Verify `getGanttSegmentKeys`, `applyStartOrder` and `StartOrder` read the truncated `ydims` and `info.getRTYFields()` consistently; if `StartOrder` reads RT Y fields directly, make it use the truncated list.

- [ ] **Step 1: Write the failing tests** (`GanttSummaryChartTest`, modern, three Y dims Site, Area, TC, 7 TC rows over 2 sites as in the mockup, plus a milestone and progress and baseline field):
  - `fullyExpandedDrawsOneBarPerTask`: `setGanttDeepestLevel(2)`: 7 BarVOs, as today.
  - `areaLevelDrawsOneSummaryBarPerArea`: level 1: 5 BarVOs (one per Area), the first Area's bar spans earliest start to latest end (compare to the BarVO bounds via the time scale or assert through the `IntervalGeometry`), `isSummary` true; no detail bars.
  - `siteLevelDrawsOneSummaryBarPerSite`: level 0: 2 BarVOs.
  - `axisHasOnlyTheVisibleLevels`: at level 1 the coordinate has Site and Area scales and no TC scale (`vgraph.getCoordinate()` facet fields).
  - `childMilestonesDrawOnTheParentRow`: milestones count equals the child milestones at every level; each PointVO sits on its parent's row.
  - `milestonesCanBeSwitchedOff`: with the property set to false in the test (restore in `@AfterEach`), PointVO count is 0 at level 1 and the summary bars are unchanged.
  - `aGroupWithOnlyBlankEndChildrenDrawsNoSummaryButItsMilestones` (Review Focus 1).
  - `aFacetedGanttWithAnXDimCollapses` and `aBrushedChartDrawsFullyExpanded` (Review Focus 4: no exception; brushed shows 7 bars).
  - `oneYDimIsNeverCollapsed` (Review Focus 2): level setter has no effect, normal output.
  - `classicChartIsNeverCollapsed`.
  Count label (spec Design, "Label"): `GanttSummaryDataSet` also fills a text column `LABEL_COLUMN = "__gantt_summary_label"` (Task 3 adds it with `isSummary`-style access; value like `"3 TC"` built from `taskCount` and the name of the first hidden Y dim, plural-free) and the summary element uses it as its text field at the bar's right end, through the existing interval-element text label support (read how `IntervalElement` places a text label; if it cannot sit past the bar's end, leave the label out and say so in the final report, since the label is a suggestion in the spec).
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** `GanttSummaryLevels` and the generator changes. The brushed test needs a way to set brushing; follow `GanttFacetedTest` or the brush setup in `report/composition/graph` tests (search for `BrushDataSet` in tests); if no feasible setup exists, assert eligibility through `isEligible(info, true, true)` is false and drop the render assertion.
- [ ] **Step 4: Run** `GanttSummaryChartTest`, then `GanttBarPerSegmentTest`, `GanttProgressElementTest`, `GanttBaselineElementTest`, `GanttMilestoneLaneTest`, `GanttRowOrderTest`, `GanttFacetedTest`. Expected: all pass.

---

### Task 6: Axis controls for plain Gantt Y fields

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/VSUtil.java` (`getChartDrillOp` ~3042 or the call in `core/src/main/java/inetsoft/report/composition/region/AxisArea.java` ~116), `core/src/main/java/inetsoft/web/graph/GraphBuilder.java` (`getAxisDrillLevels` ~301, only if the client labels need the levels)
- Modify: `core/src/main/java/inetsoft/report/composition/graph/GanttSummaryLevels.java` (add the pure level functions)
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttSummaryLevelsTest.java`; frontend `web/projects/portal/src/app/graph/model/axis-drill.spec.ts` (one case)

**Interfaces:**
- Produces (in `GanttSummaryLevels`):
  ```java
  static String axisOp(int index, int deepestLevel, int count);   // "-", "+", "-+" or ""
  static int nextLevel(int deepestLevel, int index, boolean drillUp, int count);  // unchanged when the control is not enabled
  static boolean collapseAllowed(VSChartInfo info, boolean modern);  // >=2 Y dims, modern, no Y field with a cube/date drill op
  ```
  `axisOp(i, d, n)` = `(i < d ? "-" : "") + (i == d && i < n-1 ? "+" : "")`; fields with `i > d` get no entry (hidden). `nextLevel`: drill up on field i with `i < d` returns `i`; drill down on field i with `i == d && i < n-1` returns `i+1`; otherwise `d`.
  `AxisArea`/`VSUtil.getChartDrillOp`: for a modern Gantt Y dimension, when `collapseAllowed`, return `axisOp(index, getGanttDeepestLevel(), n)`; otherwise the existing behavior. The Y-axis field index for `axisFields[]` is the Y order (check the order `AxisArea` iterates; the outermost field is index 0).

- [ ] **Step 1: Write the failing tests** `GanttSummaryLevelsTest`: the full state table from the spec with `n = 3` (`axisOp(0,2,3)=="-"`, `axisOp(1,2,3)=="-"`, `axisOp(2,2,3)==""`, `axisOp(0,1,3)=="-"`, `axisOp(1,1,3)=="+"`, `axisOp(0,0,3)=="+"`); `nextLevel` for each enabled control and each disabled one (unchanged); `collapseAllowed` false for 1 Y dim, true for 3 plain dims, false when a Y field is a date with a date-level drill op (`GanttSummaryChartTest` style info); and an `AxisArea`-level test `axisAreaReportsOpsForAGanttYAxis` that builds a collapsed Gantt `ChartArea` (follow `PlotAreaGanttDimsTest`) and asserts `AxisArea.getAxisOps()` equals `{"-","+"}` at level 1.
  Frontend spec in `axis-drill.spec.ts`: `a Gantt-style axis with ops "-" and "+" gives two drill fields with the right dimmed directions` using the file's `axis(overrides)` helper.
- [ ] **Step 2: Run both, confirm failure** (Java: `GanttSummaryLevelsTest`; frontend: `cd web && npx ng test portal --include='**/axis-drill.spec.ts' --watch=false`).
- [ ] **Step 3: Implement** the functions and the `AxisArea` branch.
- [ ] **Step 4: Run** both again. Expected: pass. Also run `GraphBuilderAxisHiddenTest` and `GraphBuilderDrillEnabledTest`.

---

### Task 7: The drill event sets the level

**Files:**
- Modify: `core/src/main/java/inetsoft/web/viewsheet/controller/chart/VSChartDrillService.java` (`doDrill` ~85, before `chartDrillHandler.drill(...)`)
- Test: `core/src/test/java/inetsoft/web/viewsheet/controller/chart/VSChartDrillServiceGanttTest.java`

**Interfaces:**
- Consumes: `GanttSummaryLevels.collapseAllowed`, `nextLevel`, `ChartVSAssemblyInfo.setGanttDeepestLevel`.
- Behavior: in `doDrill`, when the chart is a modern Gantt, `collapseAllowed`, and the event's field is one of its Y dims at index `i`: compute `nextLevel(current, i, event.isDrillUp(), n)`; if it changes, set it on the assembly info, call `box.clearGraph(assemblyName)` (needed because `ViewsheetSandbox.getVGraphPair` reuses a cached pair unless `Tool.equalsContent` of the chart info differs, and the transient level is not part of that), skip `chartDrillHandler.drill(...)`, send the usual `SetVSBindingModelCommand`, and return `VSAssembly.OUTPUT_DATA_CHANGED` (no requery; verify in `ViewsheetSandbox.processChange` that this regenerates the chart model, and use `VIEW_CHANGED` if it does not). If the level does not change, return `VSAssembly.NONE_CHANGED`. Non-Gantt and non-collapsible charts take the existing path.

- [ ] **Step 1: Write the failing test** (extract the branch into a package-visible static helper `static int applyGanttCollapse(ChartVSAssemblyInfo info, String field, boolean drillUp)` returning the hint, so it can be tested without a runtime; the service calls it): `drillUpOnAreaSetsLevelOne`, `drillDownOnAreaSetsLevelTwo`, `aDisabledControlReturnsNoneChanged`, `aNonGanttChartReturnsMinusOneMeaningNotHandled` (use a sentinel constant `NOT_HANDLED = Integer.MIN_VALUE`), `aDateDrillGanttIsNotHandled`.
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** the helper and the call in `doDrill` (including `box.clearGraph`).
- [ ] **Step 4: Run** `VSChartDrillServiceGanttTest` and `DrillLegendKeyTest`. Expected: pass.

---

### Task 8: Summary tooltip and selection by group values

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/region/PlotArea.java` (`getToolTip` ~927 and the Gantt tooltip code ~1566-1710; `processGraphVO` ~270-420), `core/src/main/java/inetsoft/web/graph/GraphBuilder.java` (`createChartRegion` ~1114-1580) only if the region metadata must change
- Test: `core/src/test/java/inetsoft/report/composition/region/GanttSummaryTooltipTest.java` (pattern: `GanttProgressTooltipTest`, `GanttBaselineTooltipTest`)

**Interfaces:**
- Consumes: `GanttSummaryDataSet.COUNT_COLUMN`, `IntervalGeometry.isSummary()`.
- Produces: for a summary geometry the tooltip is `Summary of {N} tasks`, the group names, `Start - End` formatted as the bar tooltip formats them, `Baseline: from to to` when present, and `Progress: N%` (existing `0.#%` format) when the progress is not null. A summary region carries the group dimension names and values (not a row index), so a click or brush on it builds a selection with only the group dims (Site, Area), not TC. Read `ChartVSSelectionUtil.getVSSelection` (the `VALUE:` branch ~307) and `RegionMeta` to choose the metadata; summary rows have no base row.

- [ ] **Step 1: Write the failing tests:** `summaryTooltipHasCountSpanAndProgress`; `summaryTooltipOmitsProgressWhenNull`; `summaryTooltipOmitsBaselineWhenAbsent`; `aNormalBarTooltipIsUnchanged`; `aSummaryRegionSelectsByGroupValues` (builds the chart area for a level-1 Gantt, takes the first summary region, builds its selection through `ChartVSSelectionUtil` with the region's meta, and asserts the selection's points name only Site and Area).
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** the tooltip branch and the region metadata.
- [ ] **Step 4: Run** `GanttSummaryTooltipTest`, `GanttProgressTooltipTest`, `GanttBaselineTooltipTest`, `PlotAreaGanttDimsTest`. Expected: pass.

---

### Task 9: Live check, regression and docs

**Files:**
- Modify: `docs/superpowers/specs/2026-12-10-gantt-collapsible-groups-design.md` (record anything the build changed, the brushed-expanded call, and the milestone switch name)

- [ ] **Step 1:** Run the whole Gantt set: `-Dtest='Gantt*Test,ModernGantt*Test,GraphBuilder*Test,PlotArea*Test'`. Expected: no new failures versus a run of the same set on `origin/epic-74519` (record any that fail on both).
- [ ] **Step 2:** Install core with `-Dmaven.repo.local=Q:/m`, restart the dev server (see the memory note on the Windows server), and on the modern `Progress_Overview_embed (modern)` dashboard set Y to Site, Area, TC. Check: pills appear on the axis; drill up on Area gives one dark summary bar per Area with end caps; drill up on Site gives one per Site; drill down restores; child milestones show on the summary rows; a Refresh keeps the level; changing a Y binding resets it; PNG export from the viewer draws the viewer's level.
- [ ] **Step 3:** Judge crowding of milestones on the summary rows, and tell the user whether `gantt.summary.milestones=false` should become the default or an author option.
- [ ] **Step 4:** Update the spec's open points with what the live check showed. Leave all changes uncommitted.
