# Gantt task dependencies (brief item 15): design

Status: draft for review, 2026-12-10. Brief: https://claude.ai/artifact/9XfizeF942369S5A4wEU5o (item 15; item 16, critical path, builds on this). Mockup: `2026-12-10-gantt-dependencies-mockup.html` in this folder (hand-drawn from the mock data, not rendered by StyleBI). Mock data the user supplied: `C:\Users\inetsoft\Downloads\tasks.txt` and `links.txt` (reproduced below).

## Intent

A project plan is a set of tasks and the links between them: this task cannot start until that one finishes. A Gantt shows the dates but not the links, so the viewer cannot see why a task is where it is or what a slipping task will push. The author wants arrows between the bars, drawn from data they already have, with no special packing step and no second data source.

Who it is for: authors of project and program dashboards (the Progress Overview dashboards are the reference) and the viewers who read them.

## Goals

- Draw an arrow from a predecessor's bar to its successor's bar for each link, on a modern Gantt.
- The four standard link types (finish-to-start, start-to-start, finish-to-finish, start-to-finish) leave and enter the bars at the matching edges.
- The author supplies the links by joining a links table onto the tasks table in the worksheet with a plain LEFT join. No new worksheet operation, no packing, no second table.
- The feature is opt-in: with Task ID and Predecessor unbound the chart is exactly what it is today and no arrows are drawn.
- Optional columns are really optional: with no Link Type column every link is finish-to-start, with no Lag column the lag is 0, and a Predecessor value that already is a packed list (`T02,T03,T04SS+2`) works with neither column.
- A task can have any number of predecessors and successors, and links may point forward or backward in the list.
- Arrows follow what the chart draws: a link whose two bars are not both drawn (filtered out, other facet, collapsed) draws nothing.
- Hover shows the link; the arrows are part of the same graph as the bars, so PNG, PDF, SVG and Excel image exports show them.

## Non-goals

- Critical path (item 16). It reads the same link list but is its own design.
- Checking that the dates obey the links (a "violated link" highlight). Tools disagree on what "lag 0" means and the data has no working-day calendar. Version 1 draws the links as given. See Conventions.
- A second "links" table read at runtime by the chart. A possible later stage; the generator will consume a plain list of links so the source can change without redoing the drawing.
- A new worksheet operation or wizard to pack links.
- Rolling arrows up to summary bars when a group is collapsed (item 14). Version 1 hides the arrows at a collapsed level (Decision 2).
- Editing links on the chart, or drag-to-link.
- Classic (`VizContext.LEGACY`) charts.

## Anti-goals (a failure even if it technically works)

- Adding the links changes the bars: a task drawn once per link, a task counted several times in a summary, or bars that move or resize because link columns split them.
- An arrow that points to the wrong edge or the wrong task, or one drawn when either bar is not.
- An unreadable tangle on a normal plan: arrows run through labels or hide bars.
- The author has to build something fragile (a packed text column with a custom format) to get started.
- A link column that silently drops tasks (a missing LEFT join) with no hint.
- A chart that is much slower because of the links.

## Constraints

- Modern charts only (`VizContext.modern`); classic Gantt unchanged.
- Gantt data is not aggregated: one data row is one bar. The joined data has one row per link, so rows repeat a task. The existing one-bar-per-segment rule (#9299, `GanttSegmentSelector`) collapses rows that differ only in milestone-owned columns. The link columns (Predecessor, Link Type, Lag) must be treated the same way, in every place that decides what a task is: the segment selector, the roll-up that counts tasks for summary bars (item 14: `GanttSummaryRollup` segment key; counting link rows as tasks would repeat the bug found in the final review of item 14), the task-key lists in `GraphGenerator`, and `StartOrder`.
- The time axis does not change. Arrows sit inside the plot and never widen the axis.
- Lag is a number of days in the data; the chart does not need a calendar and never converts lag into dates. Lag is display-only: it appears in the tooltip and no position is computed from it. A lag that is not a number is shown as 0; the link is never skipped because of its lag.
- Existing Gantt features (milestones, progress, baseline, summary bars, today line, row order) must be unchanged when the link fields are unbound.

## Data

### The mock data

`tasks` (one row per task):

```
id,name,start,end
T01,Requirements,2026-12-14,2026-12-16
T02,Design,2026-12-17,2026-12-23
T03,Database setup,2026-12-17,2026-12-22
T04,Backend dev,2026-12-24,2026-12-31
T05,Frontend dev,2026-12-24,2026-12-30
T06,Integration,2027-01-01,2027-01-05
T07,Testing,2027-01-06,2027-01-11
T08,Documentation,2026-12-28,2027-01-11
T09,Release prep,2027-01-05,2027-01-06
T10,Legacy support,2027-01-04,2027-01-11
T11,Release,2027-01-12,2027-01-12
```

`links` (one row per link, 15 rows):

```
predecessor_id,successor_id,type,lag
T01,T02,FS,0
T01,T03,FS,0
T02,T04,FS,0
T03,T04,FS,0
T02,T05,FS,0
T04,T06,FS,0
T05,T06,FS,0
T06,T07,FS,0
T04,T08,SS,2
T07,T08,FF,0
T06,T09,FS,-1
T11,T10,SF,0
T07,T11,FS,0
T08,T11,FS,0
T09,T11,FS,0
```

What the data exercises: T08 has two links from different tasks of different types (SS+2 from T04, FF from T07); T10's predecessor T11 appears later in the list (backward SF); T09 starts the day T06 ends (a lead, FS-1); T11 is a one-day task; a task in the middle (T04) is both a successor (of T02, T03) and a predecessor (of T06, T08).

### How the author gets the chart's data (join recipe)

1. In the worksheet, create two embedded tables from the CSV files (upload or paste): `tasks` and `links`.
2. Add a join: LEFT outer join, `tasks.id = links.successor_id` (tasks on the left, so tasks without links stay). Keep the columns `id, name, start, end, predecessor_id, type, lag`. The result has one row per link plus one row for each task with no link, 16 rows for the mock data: T01 once (empty predecessor), T04 twice, T11 three times, and so on.
3. Bind the Gantt chart to the joined table: Y = `name` (or `id`), Start = `start`, End = `end`, and the new fields Task ID = `id`, Predecessor = `predecessor_id`, Link Type = `type`, Lag = `lag`.

Only one join on the successor side is needed. The predecessor is itself a task with its own rows, so the chart finds its bar by its id; no second join and no dates of the predecessor in the row. If the source lists successors per task instead, swap the two id columns of the links table before joining (Decision 1: there is no Successor ID field).

The joined rows (what the chart gets):

| id | start | end | Predecessor ID | Link Type | Lag |
|---|---|---|---|---|---|
| T01 | 2026-12-14 | 2026-12-16 | | | |
| T02 | 2026-12-17 | 2026-12-23 | T01 | FS | 0 |
| T03 | 2026-12-17 | 2026-12-22 | T01 | FS | 0 |
| T04 | 2026-12-24 | 2026-12-31 | T02 | FS | 0 |
| T04 | 2026-12-24 | 2026-12-31 | T03 | FS | 0 |
| T05 | 2026-12-24 | 2026-12-30 | T02 | FS | 0 |
| T06 | 2027-01-01 | 2027-01-05 | T04 | FS | 0 |
| T06 | 2027-01-01 | 2027-01-05 | T05 | FS | 0 |
| T07 | 2027-01-06 | 2027-01-11 | T06 | FS | 0 |
| T08 | 2026-12-28 | 2027-01-11 | T04 | SS | 2 |
| T08 | 2026-12-28 | 2027-01-11 | T07 | FF | 0 |
| T09 | 2027-01-05 | 2027-01-06 | T06 | FS | -1 |
| T10 | 2027-01-04 | 2027-01-11 | T11 | SF | 0 |
| T11 | 2027-01-12 | 2027-01-12 | T07 | FS | 0 |
| T11 | 2027-01-12 | 2027-01-12 | T08 | FS | 0 |
| T11 | 2027-01-12 | 2027-01-12 | T09 | FS | 0 |

### The fields

Four new Gantt data fields on a modern chart. Like Progress and Baseline they are optional, null-kept in the Gantt field array (so earlier indices do not move), and have no effect when unbound:

| Field | Meaning | If unbound |
|---|---|---|
| Task ID | The value that identifies a task. Links refer to it. | No arrows. Task ID is required (decided with the author: existing datasets often have no id column, so the feature is opt-in and never guesses an id from a Y label). |
| Predecessor | A task id, or a packed list of links (below), per row. | No arrows. |
| Link Type | `FS`, `SS`, `FF` or `SF` (case-insensitive) for the row's link. | Every link is FS, unless a packed token carries its own type. |
| Lag | A number of days for the row's link. | 0, unless a packed token carries its own lag. |

A Predecessor value is read as a list: values separated by commas or semicolons, each `id`, `idTYPE` or `idTYPE+n` / `idTYPE-n` (type FS, SS, FF, SF; `n` days). So `T02,T03,T04SS+2` is three links on one row. A token carries its own type and lag; when the Link Type or Lag field is bound it supplies the type and lag of a bare token and a token's own part wins (my call: an explicit token is more specific). A token that exactly equals a known task id is that id even if it ends in two letters that look like a type (`TASKSS`); only otherwise are trailing letters read as a type. Blank, unknown or malformed tokens are skipped and logged at debug level; a task never fails to draw because of a link.

### Which links exist

The links are read from ALL rows of the graph data set, before the one-bar-per-segment selector drops the repeated rows (the same way the milestone element sees every row): after the selector, T04 would keep only its first row and lose the T03 link. Which bars are drawn is decided separately, by looking up the task ids among the bars the chart actually draws after layout. So the link element is a third consumer of the data set, next to the bar and the milestone element, and the selector change is only about what counts as a bar.

For every data row that has a Task ID and a Predecessor value, each token is a link `(predecessor id -> this row's task id, type, lag)`. A link is drawn when both its tasks have a bar on the plot and they are in the same facet (my call: links do not cross a facet boundary in version 1). Duplicates of one (predecessor, successor, type) count once; a lag that differs is a different link only if the type also differs, otherwise the first is kept. A link from a task to itself is ignored. Cycles are drawn as given; nothing validates the plan.

A task id that identifies several bars (a split task, or a plan and an actual that differ in a colour field and sit in sub-lanes of one row) means the task's span: the earliest start and the latest end of its bars, on the task's first bar lane (my call); the baseline strip does not count. A task that has no bar but has a milestone (a milestone-only task) is drawn at its diamond: the diamond is a zero-width bar at its date, so a link to or from it draws (my call).

Matching of ids: a Task ID value and a Predecessor token are compared as text of the raw value, trimmed and case-sensitive; a number is compared by its integral text (`1`, `1.0` and `"1"` all match `"1"`). Matching uses the raw value, not a formatted label.

### Conventions (not enforced)

Lag is in working days in the sample data and the dates there follow these rules: FS lag 0 means B starts the next working day after A ends; SS lag 0 B starts the same day A starts; FF B ends the same day A ends; SF B ends the working day before A starts; a negative lag is a lead (T06 to T09 is FS-1, so Release prep starts the day Integration ends). Other tools define "lag 0" a little differently, especially FS and SF. The chart does not depend on this: it draws links between the dates in the rows and shows the lag in the tooltip.

## Approaches

**Data delivery.**
1. *Fan-out join, normal worksheet operations (chosen).* One table, rows repeated per link, the bar rule extended so link columns do not split or repeat bars. Cheapest, standard for the product (a chart binds one table; filters, brush, MV, row security and dependency tracking keep working), and already how milestones are fed.
2. *Chart reads a second worksheet table.* Better data model for sources that store links as rows, but the research found no precedent: a new second-source binding with five column pickers, persistence, dependency and rename tracking, filter rules. Size L. Kept as a later stage; the drawing consumes a plain list of links either way.
3. *A built-in worksheet "pack links" operation or wizard.* A new assembly type is XL (about 25 files, MV and snapshot rules); a wizard that generates ordinary assemblies cannot build the join and aggregate objects without new code and can silently go wrong when a column is dropped. Not needed if the join works.

**Arrow drawing.**
1. *A graph element with its own visual objects, laid out after the bars (suggested).* The arrows are part of the VGraph, so every export path draws them and hover works through the existing SVG tagging. It needs the bars' final positions (post-layout), the same way milestone label placement does.
2. *Existing forms (`LineForm` and friends) fed computed points.* Forms draw at data coordinates; the builder checks whether they can be fed row-relative points and bar-edge offsets. If they can, this is smaller.
3. *A browser-side SVG overlay.* Rejected: PDF, PNG and Excel exports and the report path would not show the arrows.

The builder decides between 1 and 2 after reading how a form or element gets laid out; either must satisfy the requirements below.

## Design

### Endpoints per type

For a link from bar A (predecessor) to bar B (successor), with a bar's left and right edges at its start and end:

| Type | Leaves A at | Enters B at |
|---|---|---|
| FS | A's end (right edge) | B's start (left edge) |
| SS | A's start (left edge) | B's start (left edge) |
| FF | A's end (right edge) | B's end (right edge) |
| SF | A's start (left edge) | B's end (right edge) |

The arrow ends in an arrowhead at B. The path is made of horizontal and vertical segments with a short stub (about 8 px) out of each bar and into the target, so it reads as an elbow connector (the mockup). The row of a bar is the middle of its lane; a link between two milestone-only rows or a zero-width bar leaves and enters at the bar's single x.

### Routing

Plain elbow routing with no obstacle avoidance in version 1. An arrow runs at the middle of its bar's lane. When rows are packed with too little gap for the lead loop (less than about 6 px between the bars of two rows, or sub-lanes), the route still draws, with its horizontal run on the row line instead of in a gap; an arrow is never hidden for lack of space. Text gives way to arrows nowhere: bar labels and milestone labels are drawn on top of the arrows. The mockup is the reference for the common shapes: FS with room between the bars (one elbow), FS when the successor starts before or at the predecessor's end (lead or overlap: out, along the gap between the two rows, in), SS (out to the left of the earlier start, down, in), FF (out to the right of the later end, down, in). Arrows may cross bars or each other. Version 1 draws them below the bars and milestones so bars stay readable, and the arrowhead stops at the bar's edge (builder may tune the z-order). A bar's label must stay readable: arrows never draw over a bar's value label (builder's call how).

### Look

A single neutral colour by default, theme aware (light and dark), thin (about 1.25 px) with a small arrowhead; the link type is told by where the arrow leaves and enters, not by colour. The mockup uses a colour per type only to teach the shapes. The colour is reachable from a chart script like the summary bar colour (a setter on the link element), not a dialog setting (my call: same reasoning as item 14).

### Interaction

- Hover an arrow: highlights it and shows a tooltip: `{predecessor name} -> {task name}`, the type spelled out (finish-to-start, ...), and the lag (`+2 days`, `0`, `-1 day`). The names come from the Y dimension of the two rows, or the Task ID when no name is available.
- Hovering a bar highlights the arrows into and out of its task and dims the rest, as the existing hover dim does for bars (version 1; decided).
- Arrows are not selectable, brushable or hyperlinked.
- Animation: arrows fade in with the bars (the existing entrance timing; they follow the bars so the heads do not appear before their targets).

### Interaction with other Gantt features

- **Mixed levels and scrolling:** the collapse level is one setting for the whole chart (item 14), so there is no mixed state; the generator knows the level (`getGanttLevel`) and builds no link elements when it is below the deepest level. "Drawn" means a bar exists in the graph. Rows that are only out of view because the chart scrolls vertically are in the graph, so their arrows exist; a bar that a filter, brush or zoom removed is not in the graph, so its arrows do not.
- **Summary bars (item 14):** version 1 draws no arrows at a collapsed level (the bar element becomes the summary element; link rows never reach it as tasks). The task identity for the roll-up and for the segment selector ignores the link columns, so counts and progress do not change when the links are bound. Open point 2 covers rolled-up arrows.
- **Milestones, progress, baseline:** unchanged. Rows for milestones and rows for links are both "fan-out rows" of a task; the task identity excludes both sets of columns.
- **Row order, today line, time axis:** unchanged.
- **Filters, brush, zoom, drill filter:** an arrow draws only if both of its bars are drawn.
- **Facets:** links are resolved inside one facet; a link across facets draws nothing.
- **Scripts:** a chart script that replaces the data set sees the same joined rows as the generator; the arrows are built from the plotted data, so a replaced data set changes the arrows with it.
- **Show Summary Data / Show Detail Data (decided):** Show Summary Data lists one row per bar, the data behind what the chart draws; the Predecessor cell holds the task's links as the packed list (`T02,T03`, or `T04SS+2` for a non-default type or lag), and the Link Type and Lag cells are empty because they are folded into the list. Show Detail Data is unchanged and lists the underlying rows as the join gives them, repeats included. Implemented as a step in the Show Data service like the summary-row unwrap of item 14.

## Delivery

One release, built in stages so the riskiest part is proven first (my call):

1. **Link model.** The token parser and the pure link list (id, predecessor, type, lag), the task-identity changes (segment selector, roll-up key, `getGanttSegmentKeys`, `StartOrder`) so link columns never split or repeat bars. Pure Java, covered by unit tests, no UI.
2. **Arrows.** The arrow element or forms fed by the link list, all four types, routing, look, hover tagging; proven with unit tests and rendered images from fixtures built in code (the mock data), no binding UI yet. Start with FS to prove the post-layout positions, then SS, FF and SF.
3. **Binding.** The four slots in the Gantt binding model, persistence, drop targets, undo and copy-paste, with the join recipe checked on a real worksheet.
4. **Polish and live check.** Tooltip text and localisation, the script-reachable colour, the bar-hover highlight, the live check on a dashboard with the mock worksheet imported, and the follow-ups listed in the Decisions.

## What is left to the builder

- Element or form: how the arrows get the bars' final positions after layout, and the geometry/visual-object classes (or how forms are fed), the SVG tag/class for hover and the client directive change.
- The routing algorithm for the shapes in the mockup, including the lead loop and the SF case, and how a one-day or zero-width bar enters and leaves.
- The bindings: the four slots in the Gantt binding model, `GanttVSChartInfo` field arrays, `ChartInfoModelBuilder`, the drop targets in the binding pane, XML persistence, undo, copy and paste; and which places must treat the link columns as task-level (segment selector, roll-up key, `getGanttSegmentKeys`, `StartOrder`, the show-data unwrap).
- The token parser and its tests (a pure class), including the exact-id-wins rule.
- Hover, tooltip text and its localisation keys.
- Performance: a hash map by task id, one pass over rows, no quadratic work; a cap is not required but the builder states the cost at about 1000 links.

## Tests

- The mock data above: 15 links drawn, each with the right endpoints (assert the path's first and last points against the bars' edges), including the backward SF link, the dual links on T08 and the lead loop.
- Unbound Link Type: all links FS. Unbound Lag: lag 0. Unbound Predecessor: nothing drawn and the chart is identical to today's.
- Packed list: `T02,T03,T04SS+2` yields three links; `TASKSS` exact id wins; blank and malformed tokens are skipped.
- Bar identity: a task with several link rows is drawn once; a task with no link row is drawn; the number of BarVOs equals the number of tasks; a summary roll-up at a collapsed level counts each task once (the item 14 bug).
- Hidden or filtered bars: no arrow; arrows across facets: none.
- Self link, duplicate link, cycle: the first ignored, the second drawn once, the third drawn.
- Many predecessors on one task and many successors of one task.
- Rendering: the arrow is drawn above the plot background, below the bars; light and dark colours; export (PNG/SVG) contains the arrows.
- Frontend: the hover tag on an arrow highlights and shows the tooltip; no hover effect on bars when arrows are present is changed.
- Regression: every existing Gantt test (progress, baseline, summary, milestone, row order) unchanged with the link fields unbound.
- A live check on the Progress Overview style dashboard with the mock worksheet imported, at expanded and collapsed levels.

## Size

L (three to six weeks with tests): the arrow drawing and its hover are about half of it; the four binding slots with their persistence and UI are about a third; the token parser, the task-identity changes and the tests are the rest.

## Decisions

Settled with the author on 2026-12-10, one point at a time:

1. **No Successor ID slot.** The author joins on the successor side; a links table has both columns, so swapping the join column covers the other direction. A Successor slot can be added later without changing anything else.
2. **No arrows at a collapsed level.** Rolled-up arrows between summary bars could imply a dependency that is not there and can pile up; they are a possible later addition.
3. **One neutral, theme-aware arrow colour.** Reachable from a chart script (a setter on the link element), no dialog setting. The type is told by the arrow's geometry.
4. **Task ID is required.** The feature is opt-in through new binding fields; with Task ID or Predecessor unbound, no arrows and nothing else changes. No fallback to a Y dimension.
5. **Hovering a bar highlights its arrows in version 1.**
6. **Show Summary Data shows one row per bar** with the Predecessor cell as the packed list; **Show Detail Data is unchanged.**
7. **The second-table binding is not planned.** The door stays open: the drawing consumes a plain list of links, and the packed Predecessor list stays supported either way.
8. **Link problems (a Predecessor id that matches no task) are only logged at debug level.** A binding-pane hint is a possible follow-up if authors are confused.

## Build notes

Built 2026-12-10/11 (Tasks 1 to 10 of the plan). What changed from the plan:

- **Arrows are a graph element** (`LinkElement` / `LinkGeometry` / `LinkVO`, routed by `GanttLinkRouter`), laid out after the bars. The link element gets the same element dimensions as the bar element so it is built per facet cell. A link across cells is built with empty bounds and draws nothing.
- **Routing departures from the mockup:** SF enters from the right of the successor's end, pointing into the bar (this mirrors FS; the mockup entered inside the bar). FS with room bends right after the 8 px stub. The lead loop (successor starts at or before the predecessor's end) runs on the row line when rows are packed or sub-laned, and in the gap between rows otherwise.
- **The four fields are dimension fields** (Task ID, Predecessor, Link Type, Lag), modern-only drops, null-kept in the Gantt field array (indices 6 to 9). Drop regions `DROP_REGION_TASK_ID=26` to `LAG=29`.
- **Task identity:** `GanttSegmentSelector` is installed whenever any link field is bound, so link rows never split or repeat a bar. The milestone needed a dedupe (each diamond was drawn once per link row). A row with a blank End and no milestone draws no bar once a link field is bound (the selector's existing rule).
- **Show Summary Data** lists one row per bar (data behind what the chart draws). The Predecessor cell holds the packed list, built with the chart's own selector columns, `GanttLinkSet` and numeric id matching so it matches the drawn links. Link Type and Lag cells are empty. Blank-End, milestone-only and baseline-only rows stay as their own rows. Show Detail Data is unchanged.
- **Hover:** arrows carry their own region ids `-(1000000 + rootRow*256 + linkIndex)` and an SVG group `g.inetsoft-link` with `data-source` / `data-target`. The tooltip is `{predecessor} -> {successor}`, the type spelled out and the lag. The GraphBuilder "small area" tooltip skip exempts arrows.

### Live check (Task 10)

Dev server from the worktree, Composer, Playwright. Only the worksheet part of the join recipe could be built with the mock data: the tasks/links upload, the outer join on `tasks.id = links.successor_id` and the 16 rows (T01 with an empty predecessor) all worked. The dashboard needs a saved worksheet, and saving was not allowed in this session, so the chart checks ran on an existing saved worksheet (`gv_data`/`gv_parent`: Parent, Task, Start, End). That data has Task ID = Task and Predecessor = Parent, which gives two FS lead loops. Calculated fields added a packed list and a Link Type.

What matched the spec:

- The binding pane shows Task ID, Predecessor, Link Type and Lag after Baseline End on a modern Gantt. Text, date and calculated columns all drop onto them.
- Arrows draw live. Unbinding Predecessor (or all four fields) removes them and the bars are unchanged. Unbinding Link Type turns `ss` (lower case) links back into FS.
- A packed list from a calculated field (`Frontend,BackendSS+2`, `Backend;FrontendFF`) draws all four links with the right edges. The tooltips read "start-to-start / Lag: +2 days" and "finish-to-finish / Lag: 0".
- Hovering an arrow shows the tooltip and dims everything else. Hovering a bar highlights its arrows and dims the others. Moving away restores everything.
- Clicking an arrow selects nothing, in the Composer and in the viewer (Preview).
- A Selection List that removes a task removes its arrows, with no error.
- Show Summary Data gives one row per bar with the packed Predecessor. Show Details gives the raw rows.
- The exported PNG (Save as Image) contains the arrows.
- In dark mode the arrows draw light grey, readable on the dark plot.
- The server log has no ERROR or exception for the whole session.

What did not match, or is open:

1. **Split plot tiles dim part of an arrow.** A wide plot is drawn as several SVG tiles. When you hover a bar that sits in only one tile, the hovered task's arrow is highlighted in that tile but dimmed (0.2) in the next one. The arrow changes shade at the tile seam. This is the "split tiles" minor parked in Task 8, now confirmed visually.
2. **The tooltip tail is not on the hovered line.** The tooltip anchors at the top centre of the arrow's bounding box. For an elbow that point is on the predecessor's bar, so the arrow tooltip looks like it belongs to the bar (risk (b) of the Task 8 review).
3. **A bar under an arrowhead wins the highlight but not the tooltip.** Where an arrowhead meets a thin (zero-width) bar, the tooltip shows the arrow while the highlight follows the bar (risk (a)). This is minor because the arrow is lit in both cases.
4. **The same column on Y and Predecessor.** In Show Summary Data the packed list replaces that column's value. A task whose only link is a self-link (ignored) shows an empty Y value.
5. **SS from a bar that starts at the plot's left edge.** The 8 px stub is clamped to the plot edge, so the arrow's vertical run lies on the Y axis line and is hard to see.
6. **Not exercised:** drill up / collapse. No level pills appeared on this chart in the Composer or in Preview, even with the link fields unbound, so the cause is not this work; it was not investigated. The full 11-task / 15-link mock chart, the SF and lead-loop cases on it, and a chart script that sets the link colour were also not checked live (no saved mock worksheet). Unit tests cover them.
