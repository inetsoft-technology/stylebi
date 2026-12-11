# Gantt Task Dependencies Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** On a modern Gantt, four opt-in binding fields (Task ID, Predecessor, Link Type, Lag) draw elbow arrows from a predecessor's bar to its successor's bar, with hover on arrows and on bars, a tooltip, and a one-row-per-bar Show Summary Data.

**Architecture:** The links come from the joined table (one row per link). A new `LinkElement` / `LinkGeometry` / `LinkVO` (an `ElementVO`, so exports, hover and tooltips work) reads every row of the data set, parses links, and builds each path lazily from the live `BarVO` bounds of the two tasks after layout (the `PointVO.postLayoutText` pattern). The four fields are `VSChartDimensionRef`s on `GanttVSChartInfo`, ignored by the one-bar-per-segment rule so link rows never split or repeat a bar.

**Tech Stack:** Java 21 (core graph engine, Spring STOMP/REST handlers), Angular (portal binding pane, `chart-inline-svg.directive.ts`), JUnit 5, vitest via `ng test`.

**Spec:** `docs/superpowers/specs/2026-12-10-gantt-dependencies-design.md` (and its mockup `...-mockup.html`). Read both before Task 1. Where this plan departs from the spec's assumptions, the plan says so under "Changes from the spec".

## Changes from the spec (found while mapping the code)

- `GanttSummaryRollup` (segment key built in `GanttGraphGenerator.addSummaryRows`) and `StartOrder` already ignore extra bound columns, so they need no change; the spec assumed they did. `GanttSegmentSelector` is installed only when a milestone is bound, so it must also be installed when link fields are bound (Task 3).
- Task ID, Predecessor, Link Type and Lag are all `VSChartDimensionRef` (not NONE measures). A numeric id or lag column arrives from the binding tree as a measure and needs a new measure-to-dimension converter on drop (Task 6). Dimension refs get `XConstants.SORT_NONE` so the row order is unchanged. Lag is parsed as a number when links are built; text that is not a number is lag 0.
- Show Summary Data has no "one row per bar" step today; Task 9 builds it.

## Global Constraints

- Modern charts only (`VizContext.modern`); classic Gantt and every chart with the four fields unbound must behave exactly as today.
- No arrows when the Gantt is collapsed (`ChartVSAssemblyInfo.isGanttCollapsed()`), when Task ID or Predecessor is unbound, or when either end's bar is not drawn; links never cross facets. Self links are ignored; duplicate (predecessor, successor, type) links draw once; cycles draw as given.
- Link grammar: Predecessor value is a list separated by `,` or `;`; token = `id`, `idTYPE`, `idTYPE+n`, `idTYPE-n` (TYPE = FS, SS, FF, SF, case-insensitive; n = days). A token that exactly equals a known task id is that id. Bound Link Type / Lag fields give the type and lag of a bare token; a token's own part wins. Ids match as trimmed raw text; an integral number matches by its integral text (`1`, `1.0`, `"1"`). Lag is display-only; a non-numeric lag is 0.
- Edges: FS leaves the predecessor's end and enters the successor's start; SS start to start; FF end to end; SF predecessor's start to successor's end. Elbow polylines with an 8 px stub and an arrowhead at the successor; line width 1.25 px; one neutral theme-aware colour (light `#5D6879`, dark `#9AA5B5`) set by the generator and changeable from a chart script (`LinkElement.setLinkColor`); z-index 55 (below bars, z 60); `isInPlot()` false; labels draw above arrows.
- Tooltip text: `{predecessor name} -> {task name}`, the type spelled out (`finish-to-start`, `start-to-start`, `finish-to-finish`, `start-to-finish`) and the lag (`+2 days`, `0`, `-1 day`).
- Show Summary Data: one row per bar, Predecessor cell = the packed list (`T02,T03`, `T04SS+2`), Link Type and Lag cells empty. Show Detail Data unchanged.
- Keep CRLF line endings on every file (the repo is CRLF; rewriting a file with LF flips the whole file). Edit existing files with the Edit tool only; write new files then convert to CRLF.
- Do not commit; the user commits. Execute in a git worktree created from `origin/epic-74519` (see the memory note "Dev server from a git worktree").
- Tests run from the worktree root: `./mvnw -q test -pl core -Dtest=<Classes> -Dmaven.repo.local=Q:/m -Dsurefire.failIfNoSpecifiedTests=false` (`-q` prints nothing on success; read counts from `core/target/surefire-reports`; if "Attempt to recreate a file for type ..." appears, delete `core/target/generated-test-sources/test-annotations`). Frontend: `cd web && npx ng test portal --include='**/<spec>.spec.ts' --watch=false`. Gantt test boilerplate: copy `GanttSummaryRealShapeTest` / `GanttBarPerSegmentTest` (`@ExtendWith(SpringExtension.class) @ContextConfiguration(classes = BaseTestConfiguration.class, initializers = ConfigurationContextInitializer.class) @SreeHome @Tag("core")`, `info.setVizMark(VizMark.MODERN_LIGHT)`).
- Known failures that are not this work: `GanttProgressRenderTest.testRoundedStartEndHasNoTintHalo`, two `ModernAxisLabelHitRegionTest` cases.

## Review Focus

Inputs the spec implies that no task would otherwise test; each has its test in the named task.

1. A link whose predecessor appears later in the data, or whose predecessor/successor is filtered out or unknown: no exception, no arrow (Task 4, Task 5).
2. Fan-out rows with Predecessor bound and NO milestone bound: each task still draws one bar (the selector must exist without a milestone) (Task 3).
3. Collapsed levels and summary counts with link rows: a task counts once, no arrows (Task 3, Task 5).
4. A faceted Gantt (X or extra Y dims) with a link across facets: no arrow, no exception (Task 5).
5. Id edge cases: a task id that ends in a type-like suffix (`TASKSS`), numeric ids `1` / `1.0`, duplicate and self links (Task 1).
6. A one-day (zero-width) task and a milestone-only task as link endpoints (Task 4, Task 5).

---

### Task 1: Link model and parser (pure)

**Files:**
- Create: `core/src/main/java/inetsoft/graph/element/GanttLinkType.java`, `GanttLink.java`, `GanttLinkParser.java`, `GanttLinkSet.java`
- Test: `core/src/test/java/inetsoft/graph/element/GanttLinkParserTest.java`

**Interfaces:**
- Produces:
  ```java
  public enum GanttLinkType { FS, SS, FF, SF;
     public static GanttLinkType of(String text, GanttLinkType fallback); }  // case-insensitive 2-letter code
  public record GanttLink(String predecessor, String successor, GanttLinkType type, double lag) {}
  public final class GanttLinkParser {
     public static String idKey(Object value);   // null -> null; trimmed text; integral Number -> long text
     public static List<GanttLink> parse(Object successorId, Object predecessorValue, Object typeValue,
                                         Object lagValue, Set<String> knownIds);
     public static String pack(List<GanttLink> links);  // "T02,T03,T04SS+2": id, then TYPE only when not FS or lag != 0, then signed integral lag when != 0
  }
  public final class GanttLinkSet { public boolean add(GanttLink link); public List<GanttLink> links(); }
  ```
  `GanttLinkSet.add` ignores self links and a repeat of (predecessor, successor, type) and returns whether it added; first wins.

- [ ] **Step 1: Write the failing tests** `GanttLinkParserTest` (names and assertions): `aBareIdIsFinishToStartWithLagZero`; `typeAndLagFromTheToken` (`T04SS+2` gives SS, 2.0; `T06FS-1` gives FS, -1.0); `commaAndSemicolonSeparate` (`T02,T03;T04`); `boundTypeAndLagFillABareToken` and `aTokenOwnPartWinsOverBoundFields`; `anExactKnownIdWinsOverATypeSuffix` (known `TASKSS` yields id `TASKSS`, FS); `numbersMatchByIntegralText` (idKey(1), idKey(1.0), idKey("1") all `"1"`); `blankAndMalformedTokensAreSkipped` (empty, `+2` and `SS` yield no link; an id that is not in `knownIds` is still returned, because dropping unknown ids is the link element's job, not the parser's); `aNonNumericLagIsZero`; `packRoundTripsTheSpecExamples` (`[T02 FS 0, T03 FS 0, T04 SS +2]` packs to `T02,T03,T04SS+2`; FF 0 packs `T07FF`; FS -1 packs `T06FS-1`); `theLinkSetIgnoresSelfAndDuplicateLinks`.
- [ ] **Step 2: Run, confirm failure** (classes missing).
- [ ] **Step 3: Implement** the four classes per the interfaces and the grammar in Global Constraints.
- [ ] **Step 4: Run** `GanttLinkParserTest`. Expected: all pass.

---

### Task 2: Binding model (server): four dimension fields on `GanttVSChartInfo`

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/graph/GanttChartInfo.java`, `GanttVSChartInfo.java`, `core/src/main/java/inetsoft/report/composition/graph/GanttGraphGenerator.java` (`addGanttFields` ~421-452, `getChartRef` override ~763), `core/src/main/java/inetsoft/report/composition/graph/GraphUtil.java` (`getChartRef` ~2349-2371)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/graph/GanttLinkBindingTest.java` (pattern: `GanttProgressBindingTest`)

**Interfaces:**
- Produces on `GanttChartInfo`/`GanttVSChartInfo` (design-time `VSChartRef` plus `RT` twins, exactly like Progress): `getTaskIdField()`, `getRTTaskIdField()`, `setTaskIdField(VSChartRef)`, `setRTTaskIdField(VSChartRef)`; the same four methods for `PredecessorField`, `LinkTypeField`, `LagField`. XML children `<taskId> <predecessor> <linkType> <lag>` and runtime twins `<rtaskId> <rpredecessor> <rlinkType> <rlag>`. The generator's field name array grows to 10: `[start, end, milestone, progress, baselineStart, baselineEnd, taskId, predecessor, linkType, lag]`, null kept for an unbound field (indices 0 to 5 unchanged).

- [ ] **Step 1: Write the failing tests** `GanttLinkBindingTest`: `eachFieldIsReadBack` (set, get; RT twin set by `update`); `theFieldsAreInMergedRTFields` (so they become query columns; order: after Baseline End); `xmlRoundTripKeepsTheFields` (write, parse; a file without the elements loads with null fields); `cloneAndEqualsContentCoverTheFields`; `renameDependedRenamesTheFields`; `removeFieldsClearsThem`; `getFieldByNameFindsTheFields`; and `theGeneratorNamesCarryTheFields`: build a modern Gantt over a `DefaultDataSet` with the four columns, `GraphGenerator.getGenerator(...).createEGraph()` succeeds and a chart with a missing bound column throws the existing `aggrInvalid` `MessageException`.
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** in every place Progress and Baseline are enumerated in `GanttVSChartInfo`: declarations (~967-980), accessors, `getBindingRefs`, `getFields`, `removeFields`, `writeContents`/`parseContents`, `clone`, `equalsContent`, `renameDepended`, `getDynamicValues`, `update(...)`, RT accessors, `getMergedRTFields`, both `getFieldByName` overloads, `replaceField`. Do NOT add them to `GanttChartInfo.getGanttFields` (that list is Start/End/Milestone aggregates only). Extend `GraphUtil.getChartRef` and `GanttGraphGenerator.getChartRef`.
- [ ] **Step 4: Run** `GanttLinkBindingTest`, then `GanttProgressBindingTest`, `GanttBaselineBindingTest`, `GanttSummaryChartTest` (no regression).

---

### Task 3: Task identity: link rows never split or repeat a bar

**Files:**
- Modify: `core/src/main/java/inetsoft/report/composition/graph/GraphGenerator.java` (the Gantt branch ~4639-4661 where `GanttSegmentSelector` is installed; `getGanttMilestoneColumns(bar, point, names)` ~3965-4003), `GanttGraphGenerator.java` if `names` plumbing needs it
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttLinkIdentityTest.java`

**Interfaces:**
- Consumes: the 10-name array from Task 2 (indices 6 to 9). Produces: the selector's ignored set contains the Predecessor, Link Type and Lag column names (indices 7, 8, 9) and their `ALL_`-prefixed copies, never the Task ID (index 6); the selector is installed when modern, not summary, and (a milestone is bound OR any link field is bound).

- [ ] **Step 1: Write the failing tests** (`GanttLinkIdentityTest`, fixture = the 16 joined mock rows with a Gantt over `name`/`id`): `fanOutRowsDrawOneBarPerTask` (11 `BarVO`, with and without a milestone field bound; `IntervalGeometry` tuples distinct); `aTaskWithNoLinkRowIsStillDrawn` (T01); `unboundLinkFieldsLeaveTheChartUnchanged` (BarVO count and bounds equal the same chart with the columns absent); `collapsedSummaryCountsATaskOnce` (a 2-Y-dim fixture collapsed to the group level: the summary's `taskCount` and label equal the number of distinct tasks, not link rows); `milestoneRowsAreNotDuplicatedByLinkRows` (a task with two link rows and a milestone value on each draws ONE diamond per distinct milestone date: if `PointElement` currently draws one per row, dedupe milestone rows that differ only in link columns, mirroring the segment selector; say in the test what the pre-change behaviour was).
- [ ] **Step 2: Run, confirm failure** (at least `fanOutRowsDrawOneBarPerTask` without a milestone fails).
- [ ] **Step 3: Implement** the selector install condition and the ignored-set additions; add the milestone dedupe only if the test shows duplicates.
- [ ] **Step 4: Run** `GanttLinkIdentityTest`, then `GanttBarPerSegmentTest`, `GanttSummaryChartTest`, `GanttSummaryRealShapeTest`, `GanttMilestoneLaneTest`, `GanttRowOrderTest`, `GanttFacetedTest` (no regression).

---

### Task 4: The link element: FS arrows between matched bars

**Files:**
- Create: `core/src/main/java/inetsoft/graph/element/LinkElement.java`, `core/src/main/java/inetsoft/graph/geometry/LinkGeometry.java`, `core/src/main/java/inetsoft/graph/visual/LinkVO.java`
- Modify: `core/src/main/java/inetsoft/graph/element/IntervalElement.java` (`setTaskVar(String)`), `core/src/main/java/inetsoft/graph/geometry/IntervalGeometry.java` (`getTaskId()`/`setTaskId(String)`), `core/src/main/java/inetsoft/graph/geometry/PointGeometry.java` (same, for milestone-only tasks), `core/src/main/java/inetsoft/report/composition/graph/GraphGenerator.java` (create the element LAST in the Gantt branch, after the milestone point, ~4695, so `graph.getElement(0)` stays the bar)
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttLinkChartTest.java`

**Interfaces:**
- Produces:
  ```java
  public final class LinkElement extends GraphElement {   // graph.element
     public LinkElement(String taskVar, String predecessorVar, String linkTypeVar, String lagVar);
     public void setLinkColor(Color c); public Color getLinkColor();
  }
  public final class LinkGeometry extends ElementGeometry { public GanttLink getLink(); public String getPredecessorName(); public String getTaskName(); }
  public final class LinkVO extends ElementVO { ... }     // z 55, isInPlot()==false, requiresDodge()==false, getVOTexts() empty
  ```
  `LinkElement.createGeometry(DataSet, GGraph)` reads ALL rows of the data set it is given (it has no row selector), builds a `GanttLinkSet` with `GanttLinkParser`, and adds one `LinkGeometry` per link; because geometries are created once per facet cell with the cell's data, a link across cells is never built. `LinkVO.layoutText(VGraph)` remembers the vgraph (the `PointVO` pattern); `postLayoutText()` and `getBounds/getShapes/paint` resolve the two tasks lazily from the live `BarVO`s in that vgraph (a task's bars: those whose `IntervalGeometry.getTaskId()` equals the id, span = union of bounds; a milestone-only task: its `PointVO`) and compute the path from their current bounds, re-keyed on those bounds, never caching a `BarVO` across passes. When either task has no bar in the vgraph the VO has empty bounds and paints nothing.
- The generator creates the element only when Task ID and Predecessor are bound, the chart is modern, and `!isGanttSummary()` (not collapsed); it sets the colour from the theme (`vizContext.dark`).

- [ ] **Step 1: Write the failing tests** `GanttLinkChartTest` with the mock data fixture (11 tasks, 15 links as joined rows): `fifteenLinksProduceFifteenLinkVOs`; `eachFsPathStartsAtThePredecessorsEndAndEndsAtTheSuccessorsStart` (compare the first and last points of the VO's path with the two `BarVO` bounds, tolerance 1.5 px; use only the FS links of the fixture here); `aBackwardLinkStillResolves` (T11 -> T10 yields a VO although T11 is listed later); `aLinkToATaskThatIsNotDrawnDrawsNothing` (drop T07's rows from the data: the T07 links yield no visible VO paint); `unboundPredecessorOrTaskIdCreatesNoLinkElement` (chart identical to today); `theLinkElementIsAddedLast` (`graph.getElement(0)` is still the bar element); `aZeroWidthTaskIsAnEndpoint` (T11, one day) .
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** the three classes, the task-id plumbing (`IntervalElement.setTaskVar`, set from names index 6 in `GraphGenerator`'s Gantt branch; `IntervalGeometry`/`PointGeometry` task id read from the row) and the generator wiring. Task 4's `LinkVO` draws FS only with a simple elbow (stub, vertical, stub); no lead loop yet.
- [ ] **Step 4: Run** `GanttLinkChartTest`, then the Gantt regression set (`GanttBarPerSegmentTest`, `GanttMilestoneLaneTest`, `GanttSummaryChartTest`, `GanttFacetedTest`, `GanttSummaryRenderTest`).

---

### Task 5: All link types, routing, look and the guard behaviours

**Files:**
- Create: `core/src/main/java/inetsoft/graph/visual/GanttLinkRouter.java`
- Modify: `LinkVO.java`
- Test: `core/src/test/java/inetsoft/graph/visual/GanttLinkRouterTest.java`; extend `GanttLinkChartTest`; render test `core/src/test/java/inetsoft/report/composition/graph/GanttLinkRenderTest.java` (pattern: `GanttSummaryRenderTest`, incl. its `SVGSupport` stub)

**Interfaces:**
- Produces: `public final class GanttLinkRouter { public static List<Point2D> route(Rectangle2D from, Rectangle2D to, GanttLinkType type, double stub); }` working in the screen space the bars' bounds are in (the Gantt is transposed: x is time, the bounds' y extent is the lane). Returns the polyline's points (first on the predecessor's edge, last on the successor's edge), 8 px stubs, per the mockup: FS with room (one elbow); FS when the successor starts at or before the predecessor's end (out, along the gap between the two lanes, in; if the gap is under 6 px the horizontal run stays on the lane line); SS (out to the left of the earlier start, across, in); FF (out to the right of the later end, across, in); SF (out of the predecessor's start, to the successor's end).

- [ ] **Step 1: Write the failing tests** `GanttLinkRouterTest` (pure): one test per type with simple rectangles asserting the exact points (first, last, count, that every segment is horizontal or vertical), the lead loop (successor starts before the predecessor ends), the backward SF case (successor ends before the predecessor starts), a zero-width bar, and the packed-lane case (gap < 6 px: still returns a valid orthogonal path). `GanttLinkChartTest`: `allFifteenMockLinksHaveOrthogonalPathsEndingOnTheCorrectEdges` (per type the end points match the table in Global Constraints); `aSelfLinkAndADuplicateLinkAreNotDrawn`; `aCycleIsDrawnAsGiven`; `noLinkVOsWhenCollapsed` (collapsed level: no element); `noLinkAcrossFacets`; `numericIdsMatch` (Task ID 1 against Predecessor "1.0"). `GanttLinkRenderTest`: `theArrowIsPaintedInTheLinkColourBelowTheBars` (pixel on the polyline equals the colour; a pixel where it crosses a bar shows the bar colour; the arrowhead exists at the successor's edge), `darkThemeUsesTheDarkColour`, `anArrowDoesNotWidenThePlot` (plot bounds equal the same chart without the link element).
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** `GanttLinkRouter` and the LinkVO paint (1.25 px line, filled arrowhead about 5 px; `getPaintBounds()` covers the whole path including the head and stubs); use the router for `getBounds/getShapes` too (`getShapes` returns thin per-segment rectangles about 5 px wide for hit regions).
- [ ] **Step 4: Run** the three classes, then the Task 4 set.

---

### Task 6: Binding handlers (server): drop, convert, clean-up

**Files (all modify unless noted):**
- `core/src/main/java/inetsoft/report/composition/region/ChartConstants.java` (`DROP_REGION_TASK_ID = 26`, `DROP_REGION_PREDECESSOR = 27`, `DROP_REGION_LINK_TYPE = 28`, `DROP_REGION_LAG = 29`; verify the next free values), `core/src/main/java/inetsoft/report/composition/graph/GraphUtil.java` (`isGanttRegion`)
- `core/src/main/java/inetsoft/web/binding/handler/ChartDndHandler.java` (`dropToGantt` ~686-880: a dimension branch per new region; `removeDragFields` ~1140-1165, `removeBindingRefs` ~1597-1620, the region helpers ~1695/1750-1800; new `toGanttDimension` converter)
- `core/src/main/java/inetsoft/web/binding/model/ChartBindingModel.java` (+4 `ChartRefModel` fields and accessors), `core/src/main/java/inetsoft/web/binding/model/graph/OriginalDescriptor.java`, `core/src/main/java/inetsoft/web/binding/service/ChartInfoModelBuilder.java` (`build` ~219-256, `apply` ~429-440), `core/src/main/java/inetsoft/web/binding/service/graph/ChartRefModelFactoryService.java` (`findChartRef` ~152-162)
- `core/src/main/java/inetsoft/web/binding/handler/VSAssemblyInfoHandler.java` (~770-795), `VSChartDataHandler.java` (~1062-1160), `core/src/main/java/inetsoft/uql/viewsheet/ChartVSAssembly.java` (`removeStartEndBindingCol` ~1198-1229), `core/src/main/java/inetsoft/report/internal/graph/ChangeChartTypeProcessor.java` (`copyFromGantt` ~1539-1580: skip the four new fields)
- `core/src/test/java/inetsoft/util/script/graal/ConstantScopeImmutableTest.java:348` (`EXPECTED_SIZES`: add 4 to both numbers of `Chart` and `StyleConstant`; read the current values first)
- Test: `core/src/test/java/inetsoft/web/binding/handler/ChartDndGanttLinkTest.java` (follow how existing handler tests build a `ChartVSAssemblyInfo` + `ChartDndHandler`; if none exist, test through the smallest public method)

**Interfaces:**
- Produces: dropping a column on a link region stores a `VSChartDimensionRef` with `setOrder(XConstants.SORT_NONE)` (any column type; a measure from the tree is converted by `toGanttDimension(VSChartAggregateRef) -> VSChartDimensionRef`); the model round-trips through `ChartInfoModelBuilder.build/apply`; removing the column, changing the source, converting a field to measure, or switching chart type clears or skips the fields as for Progress; the numeric `DROP_REGION_*` values are shared with the frontend (`chart-constants.ts`).

- [ ] **Step 1: Write the failing tests** `ChartDndGanttLinkTest`: `droppingATextColumnOnTaskIdStoresASortNoneDimension`; `droppingANumericColumnConvertsItToADimension`; `dropOnEachOfTheFourRegions`; `theModelRoundTripsThroughBuildAndApply`; `removingTheWorksheetColumnClearsTheField`; `changingTheSourceClearsFieldsWhoseColumnIsMissing`; `convertingTheDimensionToMeasureClearsTheGanttSlot`; `switchingAwayFromGanttDoesNotTurnTheLinkFieldsIntoYFields`; `droppingOnANonGanttChartIsRefused`. The constant-size test is updated, not new.
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** the list above. Dimension refs must never make the query grouped: assert in a test that `ChartVSAQuery`'s ungrouped decision (`AggregateInfo.isAggregated`) is unchanged with the four fields bound (Start/End stay NONE aggregates).
- [ ] **Step 4: Run** `ChartDndGanttLinkTest`, `ConstantScopeImmutableTest`, the existing `*Dnd*Test`/`ChartInfoModelBuilder` tests that touch Gantt (grep `Gantt` under `core/src/test/java/inetsoft/web/binding`), and `GanttLinkBindingTest`.

---

### Task 7: Binding pane (frontend)

**Files (all modify):**
- `web/projects/portal/src/app/binding/editor/chart/chart-high-low-pane.component.html` (~79-135: four `<field-pane>` slots inside `@if (bindingModel.vizModern)`, after Baseline End), `web/projects/portal/src/app/binding/data/chart/chart-binding-model.ts` (:87-88), `web/projects/portal/src/app/common/util/chart-constants.ts` (:110-118), `.../binding/services/chart/chart-editor.service.ts` (`getDNDType` ~175-185), `.../binding/services/chart/vs-chart-editor.service.ts` (`isDropPaneAccept` ~228-240: the four panes accept any field), `.../binding/util/graph-util.ts` (`getAllRefs` ~112-118; `isRefConvertEnabled` ~836-840 so no convert menu appears), `.../binding/event/change-chart-ref-event.ts:40-41`, `.../binding/editor/binding-editor.component.ts` (~495-505 "has binding"), the AI assistant helper `.../binding/services/assistant/chart-context-helper.ts` and `types/chart-binding-info.ts` (optional: add the four fields), `core/src/main/resources/inetsoft/util/srinter.properties` and `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties` (labels `Task ID`, `Predecessor`, `Link Type`, `Lag`, and the messages the Progress slots use)
- Specs to extend: `chart-high-low-pane-gantt.spec.ts`, `change-chart-ref-event.spec.ts`, `vs-chart-editor.service.spec.ts`

**Interfaces:**
- Consumes: the four region constants (Task 6). Produces: four optional slots, modern charts only, with the field types `taskIdField`, `predecessorField`, `linkTypeField`, `lagField` in `ChartBindingModel` and the drop constants in `chart-constants.ts` kept equal to the Java ones.

- [ ] **Step 1: Write the failing specs:** the Gantt pane shows the four slots only when `vizModern` (and not for a classic Gantt); `isDropPaneAccept` accepts a text, numeric and date field on each of them; `change-chart-ref-event` keeps the four fields when another ref changes; `isRefConvertEnabled` is false for the four field types.
- [ ] **Step 2: Run** `cd web && npx ng test portal --include='**/chart-high-low-pane-gantt.spec.ts' --watch=false` (and the other two). Expected: the new cases fail.
- [ ] **Step 3: Implement** the template, model, constants, services and labels. Check whether the dimension editor opened from a Gantt slot offers options that make no sense there (sort, ranking, date level): hide the ones the Gantt x/y panes already hide; list anything left in the report.
- [ ] **Step 4: Run** the three specs plus `binding-editor.component.display.tl.spec.ts`. Expected: pass.

---

### Task 8: Hover, tooltip and regions (server SVG + client)

**Files:**
- Modify: `core/src/main/java/inetsoft/util/graphics/SVGSupport.java` (constants `ANNOTATION_LINK = "inetsoft-link"` and `ATTR_TASK`), `BarVO.java` (write `data-task` on the bar's annotation group when its geometry has a task id), `LinkVO.java` (`beginAnnotationGroup("inetsoft-link", {row, col, source, target})`), `utils/inetsoft-xml-formats/src/main/java/inetsoft/util/graphics/animation/SVGAnimationDOMInjector.java` (hover `:has()` dim rules lists ~3657-3690 and the entrance branch ~215-235: arrows fade in after the bars), `core/src/main/java/inetsoft/report/composition/graph/VGraphPair.java` (`applyAnimationHint` ~2324-2420: a flag when link VOs exist), `core/src/main/java/inetsoft/report/composition/region/PlotArea.java` (`getToolTip` branch before the generic code for `LinkGeometry`, like `getGanttSummaryToolTip`), `core/src/main/java/inetsoft/web/graph/GraphBuilder.java` (`createChartRegion`: a link region carries a unique row id and no selection data), `web/projects/portal/src/app/graph/objects/chart-inline-svg.directive.ts` (`HOVER_CLASSES` ~202-204; an arrow index like `relationEdges` ~1001-1006 keyed by `data-source`/`data-target`; a bar hover activates its arrows like `activateRelationNeighbors` ~698-732; an arrow hover highlights it), `web/projects/portal/src/app/graph/objects/chart-plot-area.component.ts` (~849-884: hover lookup accepts link regions), `web/projects/portal/src/app/graph/model/chart-tool.ts` (`getSelectedString`: a link region never builds a selection)
- Test: `core/src/test/java/inetsoft/report/composition/region/GanttLinkTooltipTest.java` (pattern: `GanttSummaryTooltipTest`); `GanttLinkRenderTest` (SVG attrs); frontend specs `chart-tool-selection.spec.ts` and a new/extended spec for the directive (find the existing directive spec first)

**Interfaces:**
- Produces: arrow `<g class="inetsoft-link" data-row data-col data-source data-target>`, bars `data-task`; tooltip text per Global Constraints; link regions with a unique id outside the data rows (positive or negative, builder chooses, must never equal a data row) and a `noselect`-style marker so a click never sends `INDEX:`.

- [ ] **Step 1: Write the failing tests:** Java `GanttLinkTooltipTest` (`theTooltipNamesBothTasksTheTypeAndTheLag` for FS 0, SS +2, FS -1; `aTaskWithoutANameUsesItsId`), `theSvgGroupCarriesSourceAndTargetIds`, `barsCarryTheirTaskId`, `linkRegionsHaveUniqueIdsAndNoSelectionData`; frontend: `a click on a link region builds no selection string`, `hovering a bar activates the arrows whose source or target is its task`, `hovering an arrow activates only that arrow`, and normal bars/regions unchanged.
- [ ] **Step 2: Run, confirm failure** (Java and frontend).
- [ ] **Step 3: Implement** the server and client changes. The hover CSS lists in `SVGAnimationDOMInjector` must dim non-active arrows when a bar is active, and must not change the existing bar, label and relation rules.
- [ ] **Step 4: Run** the Java tests plus `GanttLinkRenderTest`, `GanttSummaryTooltipTest`, `GraphBuilderAxisHiddenTest`; the frontend specs plus `chart-tool-selection.spec.ts`.

---

### Task 9: Show Summary Data: one row per bar

**Files:**
- Create: `core/src/main/java/inetsoft/report/composition/graph/GanttTaskRowsDataSet.java`
- Modify: `core/src/main/java/inetsoft/web/viewsheet/controller/chart/VSChartShowDataService.java` (`getShownDataSet` ~148-173)
- Test: `core/src/test/java/inetsoft/web/viewsheet/controller/chart/VSChartShowDataGanttLinkTest.java` (pattern: `VSChartShowDataGanttTest`)

**Interfaces:**
- Produces: `GanttTaskRowsDataSet(DataSet base, String taskVar, String predecessorVar, String linkTypeVar, String lagVar, Set<String> ignored)` keeping the first row of each task (same identity as the segment selector), replacing the Predecessor cell with `GanttLinkParser.pack(that task's links)` and emptying the Link Type and Lag cells; `VSChartShowDataService.getShownDataSet` wraps the shown data set with it when the Gantt has link fields bound and the call is for Summary Data. Detail Data is untouched.

- [ ] **Step 1: Write the failing tests:** `summaryDataHasOneRowPerBar` (11 rows for the mock data); `thePredecessorCellIsThePackedList` (T04 `T02,T03`; T08 `T04SS+2,T07FF`; T01 empty); `linkTypeAndLagCellsAreEmpty`; `detailDataIsUnchanged` (16 rows, original cells); `unboundLinkFieldsLeaveTheDataAlone`.
- [ ] **Step 2: Run, confirm failure.**
- [ ] **Step 3: Implement** the data set (model on `GanttSummaryDataSet`: `AbstractDataSetFilter`, override the data/row-count/header hooks consistently) and the service branch.
- [ ] **Step 4: Run** the new test and `VSChartShowDataGanttTest`.

---

### Task 10: Live check, regression and the example

**Files:**
- Create: `community-examples/gantt-dependencies/tasks.csv`, `links.csv` and `README.md` (the mock data and the join recipe from the spec; no examples.zip change)
- Modify: `docs/superpowers/specs/2026-12-10-gantt-dependencies-design.md` ("Build notes": what changed from the plan, the live findings)

- [ ] **Step 1: Regression.** Run `-Dtest='Gantt*Test,ModernGantt*Test,GraphBuilder*Test,PlotArea*Test,VSChartDrillServiceGanttTest,VSChartShowData*Test,DrillLegendKeyTest'` and the frontend specs touched in Tasks 7 and 8. Expected: only the known pre-existing failures.
- [ ] **Step 2: Live check** (dev server from the worktree: see the memory note "Dev server from a git worktree"; rebuild the portal bundle, `process-aot` once, copy the server config dirs). In the Composer: import the two CSVs as embedded tables, LEFT-join `tasks.id = links.successor_id`, build a Gantt on the join (Y = name; Start, End; Task ID = id; Predecessor = predecessor_id; Link Type = type; Lag = lag). Check: 11 bars and 15 arrows with the endpoints in the spec's table; unbound Link Type draws all FS; packed list via a column `T02,T03,T04SS+2`; hover on an arrow shows the tooltip; hover on a bar highlights its arrows; drill up (collapsed) hides arrows; a Selection list filtering out T07 removes its arrows; Show Summary Data has 11 rows with a packed Predecessor and Show Detail Data the repeated rows; PNG export shows the arrows; do not Save the dashboard. Take screenshots and read them.
- [ ] **Step 3: Write the findings** into the spec's Build notes, list anything that did not match, and leave all changes uncommitted.
