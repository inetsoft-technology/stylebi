# Gantt Critical Path Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A saved, opt-in "Show critical path" option turns a modern Gantt with arrows into a critical-path view: critical bars and arrows red with a dashed halo, every other bar muted blue-grey, slack drawn as a hatched extension, tooltips naming the slack.

**Architecture:** A pure calculation (`GanttWorkCalendar`, `GanttCriticalPath`) works out per-link and per-task slack from the task dates and the parsed links (Monday to Friday week). `IntervalElement` (bars) and `LinkElement` (arrows) each call one shared helper on the full rows of their facet cell, so both see the same result without sharing state; the bar geometry carries the critical flag and slack span, `BarVO` paints them, `LinkVO` paints critical arrows. The option is a boolean on `GanttVSChartInfo` persisted like the baseline style and set from a checkbox next to it in the Gantt binding pane.

**Tech Stack:** Java 21 (core graph engine, JUnit 5), Angular + Vitest (binding pane).

**Spec:** `docs/superpowers/specs/2026-12-11-gantt-critical-path-design.md` (mockup `2026-12-11-gantt-critical-path-mockup.html` in the same folder, variant A, light and dark). Read both. The mockup's "How each link comes out" table is the reference fixture.

## Global Constraints

- Work in a worktree off `epic-74519` (branch `gantt-critical-path`); the dev-server procedure is in memory note `reference_worktree_dev_server.md`.
- Do NOT commit, push or open a PR; the author commits manually. Where a task would commit, stop and report instead. Do not run full builds or `install`; run only the named test classes (`./mvnw test -pl core -Dtest=<Class>` from the repo root, and `npx vitest run <spec>` in `web/`).
- Keep each file's existing CRLF line endings: change existing files with the Edit tool only (never `sed -i`); a new file is written, then converted to CRLF. No debug code left behind.
- Modern charts only; requires Task ID and Predecessor bound (the link element exists); never at a collapsed (summary) level; never on a classic chart; never in the brushed all-data pass (`all`). Option off or any requirement unmet: the chart must be byte-identical to today's (nothing created, nothing painted differently).
- Working week: Monday to Friday, built in. A weekend date counts as the next working day. Only the date part of Start and End is used (data's own time zone: the server default zone for `java.util.Date`).
- Defaults (set by `GraphGenerator`, script-settable on the elements): critical `#E5383B` light / `#FF5C5F` dark; muted fill `#9DB2CC` with edge `#7890AD` light / `#4D5F7D` with edge `#7188AB` dark; halo = critical colour dashed 1.3 px with 14% alpha fill (16% dark); hatch = `#8A97AA` light / `#7488A6` dark at 45 degrees, 1.4 px lines, dashed 1 px edge; critical arrows 2.4 px, other arrows as today.
- A task's tooltip line: "On the critical path" or "Slack: N working day(s)"; a task outside the network gets no line; the arrow gets the same kind of line. All strings go through the locale catalog (`_#(...)` in the UI, the server catalog in Java, as the item 15 arrow tooltip does).
- Spec deviation to report back: a Start or End that is a plain number (not a date type) excludes the task from the network in version 1.

## Review Focus

1. **A cycle in the links** must leave that cell drawn as with the option off, and never throw or loop (Task 1 test, Task 3 render test).
2. **Weekend dates, datetimes and a null End** (milestone rows): a Saturday End counts as Monday; a datetime keeps only its date; a null End uses the Start (Task 1 and Task 2 tests).
3. **Facets**: two facet cells with the same task ids are separate projects with separate slack (Task 3 test).
4. **A very long chain** (10,000 tasks in a line) must not overflow the stack or take noticeable time (Task 1 test).
5. **Option on but Task ID or Predecessor unbound, a collapsed level, or the brushed all-data pass**: the drawing equals the option-off drawing (Task 3 and Task 4 tests).

---

### Task 1: Calendar and critical-path calculation (pure classes)

**Files:**
- Create: `core/src/main/java/inetsoft/graph/element/GanttWorkCalendar.java`
- Create: `core/src/main/java/inetsoft/graph/element/GanttCriticalPath.java`
- Test: `core/src/test/java/inetsoft/graph/element/GanttWorkCalendarTest.java`, `GanttCriticalPathTest.java` (same folder as `GanttLinkParserTest`)

**Interfaces:**
- Consumes: `GanttLink(String predecessor, String successor, GanttLinkType type, double lag)` (record) and `GanttLinkType {FS, SS, FF, SF}` from the same package.
- Produces:
  - `GanttWorkCalendar`: `static LocalDate adjust(LocalDate d)` (Saturday and Sunday become the next Monday); `static LocalDate addWorkingDays(LocalDate d, int n)` (n may be negative; the start is adjusted first); `static int workingDaysBetween(LocalDate from, LocalDate to)` (both adjusted; the number of working-day steps from `from` to `to`, negative when `to` is earlier); `static int calendarDaysAfter(LocalDate end, int workingDays)` (calendar days from `end` to the working day that is `workingDays` later, so a Friday plus 1 is 3).
  - `GanttCriticalPath`: `record Task(String id, LocalDate start, LocalDate end)`; `record Result(Set<String> criticalTasks, Set<GanttLink> criticalLinks, Map<String,Integer> taskSlack, Map<GanttLink,Integer> linkSlack)` with `static final Result EMPTY` and `boolean isEmpty()`; `static Result compute(Collection<Task> tasks, List<GanttLink> links)`.

- [ ] **Step 1: Write the failing calendar tests** in `GanttWorkCalendarTest`: Saturday 2027-01-02 adjusts to 2027-01-04; `addWorkingDays(2026-12-24, 2)` is 2026-12-28; `addWorkingDays(2027-01-01, 1)` is 2027-01-04; `addWorkingDays(2027-01-04, -1)` is 2027-01-01; `workingDaysBetween(2026-12-30, 2027-01-04)` is 3 (Dec 31, Jan 1, Jan 4); `workingDaysBetween(2027-01-06, 2027-01-12)` is 4; `workingDaysBetween(2027-01-12, 2027-01-06)` is -4; `calendarDaysAfter(2027-01-06, 3)` is 5 (the three working days after Wed Jan 6 are Thu Jan 7, Fri Jan 8 and Mon Jan 11).
- [ ] **Step 2: Run** `./mvnw test -pl core -Dtest=GanttWorkCalendarTest` and see it fail to compile.
- [ ] **Step 3: Implement `GanttWorkCalendar`** with `java.time` only.
- [ ] **Step 4: Run** the same test, expect PASS.
- [ ] **Step 5: Write the failing critical-path tests** in `GanttCriticalPathTest`, using the 11-task fixture below (Task ids T01..T11; Mon 2026-12-14 is day one):

  | Task | Start | End |
  |---|---|---|
  | T01 | 2026-12-14 | 2026-12-16 |
  | T02 | 2026-12-17 | 2026-12-23 |
  | T03 | 2026-12-17 | 2026-12-22 |
  | T04 | 2026-12-24 | 2026-12-31 |
  | T05 | 2026-12-24 | 2026-12-30 |
  | T06 | 2027-01-01 | 2027-01-05 |
  | T07 | 2027-01-06 | 2027-01-11 |
  | T08 | 2026-12-28 | 2027-01-11 |
  | T09 | 2027-01-05 | 2027-01-06 |
  | T10 | 2027-01-04 | 2027-01-11 |
  | T11 | 2027-01-12 | 2027-01-12 |

  Links (predecessor, successor, type, lag) with the expected link slack in working days: T01-T02 FS 0 → 0; T01-T03 FS 0 → 0; T02-T04 FS 0 → 0; T03-T04 FS 0 → 1; T02-T05 FS 0 → 0; T04-T06 FS 0 → 0; T05-T06 FS 0 → 1; T06-T07 FS 0 → 0; T04-T08 SS +2 → 0; T07-T08 FF 0 → 0; T06-T09 FS -1 → 0; T11-T10 SF 0 → 0; T07-T11 FS 0 → 0; T08-T11 FS 0 → 0; T09-T11 FS 0 → 3. Assert: every `linkSlack` above; `criticalTasks` equals {T01,T02,T04,T06,T07,T08,T11}; `criticalLinks` equals the eight links T01-T02, T02-T04, T04-T06, T06-T07, T04-T08, T07-T08, T07-T11, T08-T11; `taskSlack` T03 1, T05 1, T09 3, T10 1, T11 0 (the T11 assertion is the regression for the project-finish bound: its SF link to T10 must not give it slack). Also separate tests: a cycle (A→B, B→A) returns `Result.EMPTY`; a link naming a task not in `tasks` is ignored; a task in no link is absent from every set and does not move the project finish (give it a later End than the network's); a task with a null `end` is not passed in (the caller substitutes Start), so test a one-day task; a violated link (successor starts before allowed) has link slack 0; a chain of 10,000 FS tasks, one per working day, computes in under one second and yields all of them critical.
- [ ] **Step 6: Run** `./mvnw test -pl core -Dtest=GanttCriticalPathTest`, expect FAIL (class missing).
- [ ] **Step 7: Implement `GanttCriticalPath.compute`.** Algorithm (not derivable from the signature):
  1. Network = tasks named by at least one link whose other end is also in `tasks`; drop other links. Project finish = latest `end` over the network.
  2. Allowed date of a link for the successor's edge: FS `addWorkingDays(P.end, 1 + lag)`; SS `addWorkingDays(P.start, lag)`; FF `addWorkingDays(P.end, lag)`; SF `addWorkingDays(P.start, -1 + lag)` (lag rounded to the nearest whole working day). Compared with the successor's start (FS, SS) or end (FF, SF). `linkSlack = max(0, workingDaysBetween(allowed, edge))`.
  3. Task slack: `min(workingDaysBetween(end, finish) clamped at 0, min over outgoing links of linkSlack + slack(successor))`, computed in reverse topological order with an iterative Kahn pass (never recursion). If the pass cannot order every network task, return `Result.EMPTY`.
  4. `criticalTasks` = slack 0; `criticalLinks` = links whose `linkSlack + slack(successor)` is 0.
- [ ] **Step 8: Run** both test classes, expect PASS. Stop; do not commit.

### Task 2: Reading the task dates from a cell's rows

**Files:**
- Create: `core/src/main/java/inetsoft/graph/element/GanttCriticalPathRows.java`
- Test: `core/src/test/java/inetsoft/graph/element/GanttCriticalPathRowsTest.java` (build a small `DefaultDataSet` the way `LinkElementTest` does)

**Interfaces:**
- Consumes: `GanttCriticalPath` (Task 1); `GanttLinkParser.parse(Object taskId, Object predecessors, Object type, Object lag, Set<String> knownIds)`, `GanttLinkParser.idKey(Object)`, `LinkElement.matchNumericId(GanttLink, Set<String>)`, `GanttLinkSet` (existing, see `LinkElement.createGeometry`).
- Produces: `public final class GanttCriticalPathRows` with `public record Columns(String task, String predecessor, String linkType, String lag, String start, String end)` (the last four nullable except `start`/`end`) and `public static GanttCriticalPath.Result compute(DataSet rows, Columns cols)`; plus `public static List<GanttLink> readLinks(DataSet rows, Columns cols)` that `LinkElement.createGeometry` will also use (Task 3) so the link parsing exists once.

- [ ] **Step 1: Write the failing tests:** (a) the 11-task fixture as rows (one row per link, tasks without a link have one row) gives the same critical sets as Task 1; (b) a task with two rows (different Start/End) uses the earliest Start and the latest End; (c) a null End uses the Start (a milestone row), so a one-day task can be critical; (d) a `java.util.Date`, a `java.sql.Timestamp` and a `LocalDate` value all read as the same date, and a Saturday End counts as the next Monday; (e) a `Number` Start excludes that task (no exception) and a string that does not parse excludes it; (f) a cell with no link column or no rows returns `Result.EMPTY`.
- [ ] **Step 2: Run** `./mvnw test -pl core -Dtest=GanttCriticalPathRowsTest`, expect FAIL.
- [ ] **Step 3: Implement `readLinks` by moving the link-reading loop out of `LinkElement.createGeometry`** (lines 112-171: id map, `GanttLinkParser.parse`, `matchNumericId`, `GanttLinkSet.add`) into the new class, keeping `LinkElement`'s behaviour identical (its existing tests must still pass); implement `compute` on top of it with a private date reader that accepts `java.util.Date`, `java.time` types and nothing else.
- [ ] **Step 4: Run** `GanttCriticalPathRowsTest`, `LinkElementTest`, `GanttLinkParserTest`, expect PASS. Stop; do not commit.

### Task 3: Drawing: bars, arrows, halo, hatch

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/element/IntervalElement.java` (new fields next to `baselineColor`/`summaryColor`; `createGeometry` near line 471-486; `equalsContent` near line 1197-1202)
- Modify: `core/src/main/java/inetsoft/graph/geometry/IntervalGeometry.java` (per-bar critical state, like `setBaseline`/`setTaskId`)
- Modify: `core/src/main/java/inetsoft/graph/visual/BarVO.java` (`getFillColor` line 422, `paint` line 334, a new `paintCriticalDecor` next to `paintBaselineStrip` line 492)
- Modify: `core/src/main/java/inetsoft/graph/element/LinkElement.java`, `core/src/main/java/inetsoft/graph/geometry/LinkGeometry.java`, `core/src/main/java/inetsoft/graph/visual/LinkVO.java` (critical arrow style)
- Test: `core/src/test/java/inetsoft/report/composition/graph/GanttCriticalPathRenderTest.java` (model it on `GanttLinkRenderTest` and `GanttLinkChartTest`), `GanttCriticalPathFacetedTest.java` (model: `GanttFacetedTest`)

**Interfaces:**
- Consumes: `GanttCriticalPathRows.Columns/compute` (Task 2).
- Produces (all setters script-visible with `@TernMethod` like the neighbouring setters):
  - `IntervalElement.setCriticalPath(GanttCriticalPathRows.Columns cols, Color critical, Color muted, Color mutedEdge, Color hatch)` and `getCriticalColumns()`; null columns means the view is off.
  - `LinkElement.setCriticalPath(GanttCriticalPathRows.Columns cols, Color critical)` with `getCriticalColor()`.
  - `IntervalGeometry.setCriticalState(int state, double slackFrom, double slackTo)` where state is `NONE=0, CRITICAL=1, MUTED=2` and the slack span is in the bar's logic space (NaN for none); `getCriticalState()`.
  - `LinkGeometry.setCritical(boolean)` / `isCritical()`.

- [ ] **Step 1: Write the failing render test** `GanttCriticalPathRenderTest`: build the 11-task chart (modern, Task ID and Predecessor bound, as `GanttLinkRenderTest` does) with the option on and render to an image; assert by sampling pixels that the bar of T04 is `#E5383B`, T03's bar is `#9DB2CC`, a pixel just after T03's end (inside its slack span) is the hatch colour family and not the plot background, the arrow T04-T06 is red and thicker than T05-T06, and the dashed halo exists around T04 (a pixel 3 px outside the bar edge differs from the background). Same chart with the option off: the image is identical to one rendered with no critical-path calls (compare bytes). A cycle in the links: identical to option off. Unbound Task ID, collapsed level and the brushed all-data pass: identical to option off.
- [ ] **Step 2: Write the failing faceted test** `GanttCriticalPathFacetedTest`: two facet cells with the same ids but different dates give different critical sets per cell (assert through the geometries each cell makes).
- [ ] **Step 3: Run** both, expect FAIL.
- [ ] **Step 4: Implement the bar side.** In `IntervalElement.createGeometry` after the baseline block: if columns are set and the data has the columns, `compute(data, cols)` once per call; for each bar's task id set `IntervalGeometry.setCriticalState`: CRITICAL if in `criticalTasks`, MUTED otherwise (every bar of the chart, including tasks outside the network, as the mockup shows); for a MUTED bar of a network task with slack > 0 also map the slack span `[end, end + calendarDaysAfter(end, slack)]` through the bar's own scale like `mapBaseline` (build a value of the End value's own class from the `LocalDate`). An empty result (cycle, no network) sets nothing. `BarVO`: `getFillColor` returns the critical or muted colour when the state is set (the progress tint derives from it unchanged); `paint` draws, before the bar, the halo (CRITICAL) and the hatch (slack span, clipped to the plot, in screen space via `transformShape` like `getStripBounds`, both orientations) and gives MUTED bars the muted edge; hatch and halo never change the bar's bounds or hit area. Add the colours and columns to `equalsContent`.
- [ ] **Step 5: Implement the arrow side.** `LinkElement.createGeometry` calls `GanttCriticalPathRows.compute` once per call when its columns are set and sets `LinkGeometry.setCritical` on each link in `criticalLinks`; `LinkVO.paint`/`paintArrow` draw a critical link in the critical colour, 2.4 px, with a matching head, above the ordinary arrows and below nothing else changes; add to `equalsContent`.
- [ ] **Step 6: Run** the two new test classes plus `GanttLinkRenderTest`, `GanttLinkChartTest`, `GanttBaselineRenderTest`, `GanttProgressRenderTest`, `GanttSummaryRenderTest`, expect PASS (the existing ones prove nothing else moved). Stop; do not commit.

### Task 4: The option: saved property, binding pane, generator gate

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/graph/GanttChartInfo.java` (interface, next to `isBaselineFollowsBar` line 195)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/graph/GanttVSChartInfo.java` (field near line 1338, reset line 364, XML write line 462 and read line 617-629, equals line 738, clone like `baselineFollowsBar`)
- Modify: `core/src/main/java/inetsoft/web/binding/model/ChartBindingModel.java` (next to line 639-652 and 785), `core/src/main/java/inetsoft/web/binding/service/ChartInfoModelBuilder.java` (lines 273 and 464)
- Modify: `core/src/main/java/inetsoft/report/composition/graph/GraphGenerator.java` (Gantt bar block near line 4673-4722)
- Modify: `web/projects/portal/src/app/binding/data/chart/chart-binding-model.ts` (line 96), `web/projects/portal/src/app/binding/event/change-chart-ref-event.ts` (the two destructuring lines 40-41), `web/projects/portal/src/app/binding/editor/chart/chart-high-low-pane.component.ts` and `.html` (checkbox under the Baseline row, line 162-177), locale files that hold `Gantt Baseline Fixed` (add `Show Critical Path`)
- Test: the existing Java test that round-trips `GanttVSChartInfo` baseline style (find with `grep -rl baselineFollowsBar core/src/test`; add a sibling test method or class `GanttCriticalPathOptionTest`), `core/src/test/java/inetsoft/report/composition/graph/GanttCriticalPathGateTest.java`, `web/projects/portal/src/app/binding/editor/chart/chart-high-low-pane-gantt.spec.ts` (add cases)

**Interfaces:**
- Produces: `GanttChartInfo.isShowCriticalPath()` / `setShowCriticalPath(boolean)`; `ChartBindingModel.showCriticalPath` (boolean, TS `showCriticalPath?: boolean`).

- [ ] **Step 1: Write the failing Java tests:** XML round trip of `showCriticalPath=true` and `false`; a file saved without it loads as false; clone keeps it; `equalsContent`/`equals` differ when it differs; `ChartInfoModelBuilder` copies it both directions. Gate test (model: `GanttLinkChartTest`): option on with Task ID and Predecessor bound on a modern chart gives a bar element and a link element with critical columns set and the colours above (light and dark); option on with either unbound, or a summary level, or classic, leaves `getCriticalColumns()` null on both; the brushed `all` pass is left null.
- [ ] **Step 2: Write the failing Vitest cases** in `chart-high-low-pane-gantt.spec.ts`: the checkbox renders only for a Gantt, is disabled unless `taskIdField` and `predecessorField` are set, toggling sets `bindingModel.showCriticalPath` and calls the same editor-service change the baseline controls call.
- [ ] **Step 3: Run** the Java tests (`-Dtest=GanttCriticalPathGateTest,...`) and `npx vitest run projects/portal/src/app/binding/editor/chart/chart-high-low-pane-gantt.spec.ts` from `web/`, expect FAIL.
- [ ] **Step 4: Implement** the property exactly along the `baselineFollowsBar` precedent (interface, field, reset to false, XML attribute on the existing baseline-style node or a sibling node as the precedent suggests, parse, equals, clone, model, builder both directions, TS model, event destructuring, pane checkbox with the disabled rule and the `_#(Show Critical Path)` label). In `GraphGenerator` gate: `vizContext.modern && !summary && !all && ginfo.isShowCriticalPath() && taskVar != null`; then `elem.setCriticalPath(cols, ...)` and `ganttLinks.setCriticalPath(cols, ...)` with `Columns(taskVar, base name of names[7], base name of names[8] or null, base name of names[9] or null, names[0], names[1])` and the default colours chosen by `vizContext.dark`.
- [ ] **Step 5: Run** the Java and Vitest tests from step 3 plus `GanttCriticalPathRenderTest`, expect PASS. Stop; do not commit.

### Task 5: Tooltips and legend

**Files:**
- Modify: the code that builds the Gantt arrow tooltip from item 15 (find with `grep -rn "Link Type" core/src/main/java` and the arrow's `LinkVO`/`LinkGeometry` tooltip path) and the bar tooltip path for a Gantt bar (the same place that adds the baseline or progress lines, find with `grep -rn "getProgress" core/src/main/java/inetsoft/web`)
- Modify: `GraphGenerator.java` (legend handling next to the summary-view legend hide)
- Modify: server catalog (the file holding the item 15 arrow tooltip strings)
- Test: extend `GanttLinkRenderTest`-style or `GanttCriticalPathGateTest` with tooltip assertions

**Interfaces:**
- Consumes: `IntervalGeometry.getCriticalState()`, `LinkGeometry.isCritical()` (Task 3) and the per-task and per-link slack from `GanttCriticalPath.Result` (carry slack on the geometries: add `setSlackDays(int)` to both, filled in Task 3's creation code; add that to Task 3 if the builder finds it cheaper there).

- [ ] **Step 1: Write the failing tests:** T04's bar tooltip ends with "On the critical path"; T03's with "Slack: 1 working day"; T09's with "Slack: 3 working days"; a task outside the network has no extra line; arrow T07-T08 says "On the critical path", arrow T03-T04 says "Slack: 1 working day"; with the option off no line appears; with the option on the colour legend is not created (as in the summary view).
- [ ] **Step 2: Run** them, expect FAIL.
- [ ] **Step 3: Implement** the tooltip lines at the two places found, singular for 1, plural otherwise, and the legend rule.
- [ ] **Step 4: Run** the tests plus the existing Gantt tooltip and legend tests (`GanttSummaryLegendAlignmentTest`, `GanttMilestoneLabelTest`), expect PASS. Stop; do not commit.

### Task 6: Live check on the example

**Files:**
- Modify: `community-examples/gantt-dependencies/README.md` (a short section on the option; the example data's tasks are the same shape)

- [ ] **Step 1:** In the worktree dev server, open the saved `Gantt Dependencies Example` dashboard (recreate it from `community-examples/gantt-dependencies/` if missing, per the README), switch the option on in the binding pane, and check against the mockup: seven red bars with halos, eight bold red arrows, muted blue-grey rest, hatches after T03, T05, T09, light and dark theme, tooltips, PNG export, collapsing a group (view off), save and reload (option persists), Task ID unbound (checkbox disabled, chart unchanged). Report every deviation; fix those that are bugs in this feature and list the rest.
- [ ] **Step 2:** Add the README section (what the option does, the Monday to Friday rule, that status colours are replaced while it is on). Stop; do not commit.
