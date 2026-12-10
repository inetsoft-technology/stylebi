# Gantt collapsible groups and summary bars (brief item 14): design

Status: draft for review, 2026-12-10. Brief: https://claude.ai/artifact/9XfizeF942369S5A4wEU5o (item 14). Mockup of the behavior agreed with the user: `2026-12-10-gantt-collapsible-groups-mockup.html` in this folder (hand-drawn, three states: detail, drill up on Area, drill up on Site).

## Intent

A Gantt with grouped task rows (several Y dimensions, for example Site > Area > TC) is flat today: every task is a bar, there is no row that stands for a group, and a long plan cannot be read at the level of a site or an area. The author wants the viewer to drill up on an axis level and see that level as one summary bar per group, then drill down to bring the tasks back. The summary bar must carry what the task bars carry: the span, the baseline, the progress and the milestones.

Who it is for: dashboard authors who build project or program views (the Progress Overview dashboards are the reference), and the viewers who read them.

## Goals

- Drilling up on a Y level hides every level below it and draws that level as one summary bar per group. Drilling down brings the next level back.
- A summary bar spans the earliest Start to the latest End of everything beneath it.
- The summary row carries the roll-up of the baseline (earliest baseline start to latest baseline end) and of the progress (duration-weighted average, see Data rules).
- The milestones of the hidden rows stay visible, drawn on the parent's row at their own dates.
- It works on plain worksheet columns. The Y dimension order is the hierarchy. No cube, no worksheet hierarchy, no extra query, no filter.
- It reuses the existing axis drill controls (the modern axis drill buttons and the Drill Up and Drill Down actions) as the way to switch level.
- Modern charts only, like every Gantt feature since #9277.

## Non-goals

- Per-group expand and collapse (open Site 01 while Site 02 stays collapsed). Concept B in the conversation. This design keeps the state shape able to grow into it (see State) but does not build it.
- Dependency arrows and critical path (items 15, 16).
- Classic (`VizContext.LEGACY`) charts.
- Saving the collapsed level in the dashboard as the author's choice. This design keeps it as viewer state. An initial level the author can set is an open point.
- Re-using the drill filter or the cube hierarchy for Gantt rows. Gantt Y fields that already drill through a cube or a date level keep their existing drill and get no collapse control.

## Anti-goals (a failure even if it technically works)

- A summary bar that disagrees with its children: a span that misses a child, a baseline that is not the min/max of the children's baselines, a progress that looks finished when it is not.
- Collapsing hides information the viewer needs: a child milestone (overdue or failed assessments) disappears when its group is collapsed.
- A collapsed chart that is slower than the detail chart, or that runs a new query on every click.
- State that survives wrongly: a collapsed level that stays after the author changes the binding, or one viewer's click changing another viewer's chart.
- Authors have to build worksheet columns (a duration column, Min/Max formulas) to get a summary.

## Constraints

- Gantt data is not aggregated: one data row is one bar. The rows stay as they are and the summary is computed from them in the generator. This is the point of the chosen approach: weights, baselines and milestones all come from row-level data.
- The one-bar-per-segment rule (#9299, `GanttSegmentSelector`) stays for the detail bars.
- A blank End draws no bar, and Start = End with a milestone draws only the diamond. A row without a bar adds nothing to a summary span.
- Progress is a fraction from 0 to 1, clamped, with blank meaning "no value" (item 12 design). Baseline needs both values to draw (item 13 design).
- The time axis covers the baseline dates already; a summary span lies inside the children's span, so it never needs the axis to grow.
- Exports (PNG, PDF, SVG, Excel) draw the collapsed chart as the viewer sees it.
- Source of the Y order: `GanttVSChartInfo` Y fields, outer to inner. Nothing in the binding model changes.

## Approaches

**1. Re-bind through the existing drill.** Drill up removes the lowest Y field; Start and End become Min and Max at the remaining level. Reuses the drill handler and UI. Rejected: it needs a defined hierarchy on the columns, aggregation drops the child milestones, a duration-weighted progress needs a duration column the author must build, and the baseline fields need Min/Max formulas that nothing sets automatically.

**2. Keep the detail rows and collapse at draw time (chosen).** The chart keeps its bindings and its rows. A viewer-level "deepest visible level" setting, switched by the existing axis drill controls, tells the Gantt generator which Y fields give rows. The generator draws the detail bars only for rows at the deepest level, and one summary bar per group computed from the rows below. Milestones keep drawing at their own dates on the parent's row. Costs: new viewer state, new generator work, a new meaning for the axis drill controls on plain Gantt Y fields.

**3. A second chart or table for the summary.** Not a drill of the same chart, so it does not meet the goal. Dropped.

The user picked approach 2 on 2026-12-10 after seeing the mockup.

## Design

### The hierarchy and the state

- The Y fields of the Gantt, outer to inner, are the levels: level 0 is the outermost field. With N Y fields the viewer state is `deepestLevel`, an integer from 0 to N-1. The author's binding is the fully expanded state, `deepestLevel = N-1`.
- The viewer clicks the pill on the field that should become the summary level. A drill-up on the field at level i sets `deepestLevel = i`: the fields below i go away and level i draws as summary bars. A drill-down on the field at level i sets `deepestLevel = i + 1`, and only when i is the deepest visible level. A control the current state cannot act on stays dimmed, as the modern axis drill pills already do for a direction a field cannot drill.
- States for Site (0) > Area (1) > TC (2), the three Y fields of the Progress Overview dashboard:

| State | Up on Site | Up on Area | Up on TC | Down on Site | Down on Area | Down on TC |
|---|---|---|---|---|---|---|
| Fully expanded (`deepestLevel` 2, the binding) | to 0 | to 1 | dimmed | dimmed | dimmed | dimmed |
| Area summaries (1) | to 0 | dimmed | not shown (no axis field) | dimmed | to 2 | not shown |
| Site summaries (0) | dimmed | not shown | not shown | to 1 | not shown | not shown |

- The axis shows only the fields at levels 0 to `deepestLevel`: the labels and pills of the hidden fields are removed with their rows. The outer fields keep their usual nested labels. (My call.)
- The state is per viewer session (the runtime viewsheet), not saved with the dashboard. It resets when the author changes the Y bindings, and a Refresh keeps it (my default; see open points).
- Exports and print started from the viewer's session draw the viewer's level. A scheduled export, an email run, or any fresh runtime viewsheet draws the author's binding (fully expanded). A bookmark does not store the level in this version. (My call.)
- Different from the cube drill: it adds no filter and no query. It changes what the generator draws from the rows it already has.
- State shape: a single level number now. Per-group expand later would replace it with a set of collapsed group keys; nothing in the generator should assume a single number beyond reading it through one accessor.

### What is drawn at the collapsed level

At `deepestLevel = d`, rows are one per distinct combination of the Y fields 0..d.

- **Summary bar:** one per row, from the earliest Start to the latest End of the bars beneath it, drawn as a plain bar (no end caps) in a neutral dark color so it reads as a roll-up and not as a task. The default is a themed neutral (a dark slate on light, a light slate on dark). The author does not set it in this version (open point).
- **Baseline strip:** drawn under the summary bar when at least one child has both baseline values: earliest baseline start to latest baseline end over the children that have both. Same strip geometry as item 13.
- **Progress:** the duration-weighted average of the children's progress. See Data rules.
- **Milestones:** by default every milestone of the hidden rows is drawn on the parent's row at its own date, with its own shape, color and label rules (items 2, 5, 8). Nothing about a milestone changes when its group collapses. Whether the summary view should draw them at all is undecided: the user wants to see how crowded it gets first, so the generator must make "draw milestones in the summary view" a single switch (one flag read in one place) that can be turned off without touching anything else. See open point 6.
- **Task bars of hidden levels:** not drawn.
- **Label:** a small count after the right end of the bar, worded as the tooltip: "N tasks", "1 task" for one, with no field name (the mockup's "3 TC" is superseded).
- **Row order:** parent rows keep the order the Y dimension sort gives them (the item 6 options). No new order.
- **Single Y field:** no hierarchy, no control, no change.

### Data rules

- **Which rows count:** only rows that draw a task bar count toward the span, the baseline and the progress. A milestone-only row (Start = End with a milestone value, which draws only a diamond) and a row with no Start or End do not count. They draw their diamonds and nothing else. (My call.)
- **Span:** min of Start and max of End over the counted rows. A group with no counted row beneath it draws no summary bar, and its milestones still draw as diamonds on the parent row. A milestone date outside the summary span simply sits beside the bar.
- **Baseline:** min of Baseline Start and max of Baseline End over the descendant rows that have both. Fewer than one such row draws no strip.
- **Progress:** over the descendant rows that have a bar and a progress value, the sum of progress x duration divided by the sum of duration, where duration is End minus Start. Rows without a progress value are left out of both sums. If no row qualifies, or the total duration is 0, the summary bar draws plain, as an unbound row does today. A Start = End row has duration 0, so it weighs nothing.
- **Fill geometry:** the fill is the weighted percentage of the summary span, measured from the summary Start. It does not end at a true date the way a single bar's fill does, because a summary span can contain gaps and overlaps, so it can differ from the Today line. The tooltip says "Progress: N%" so the viewer reads the number, not the position.
- **Duplicates:** the one-bar-per-segment rule runs first, so identical stacked rows count once.
- **Dates and time zones:** all in the data's own epoch values, as the bars use. No conversion.

### Interaction with other features

- **Tooltip:** "Summary of N tasks", the span, the baseline span if any, the progress if any, and the group's names.
- **Hover, selection, brush:** hover highlights the summary bar and dims the rest as bars do. Selecting a summary bar selects by the group's own dimension values (Site = 01, Area = T1: Area 001), so brushing and linking filter to everything beneath the group, as a click on that axis label does. It does not list the leaf rows. (My call.)
- **Animation:** the summary bars fade in with the same rules and timing as bars; a switch of level re-runs the entrance.
- **Facets, zoom, scroll:** the Y fields form the facet rows; collapsing shortens the plot, and the existing scroll, "resize plot" and minimum-height rules apply to the new row count.
- **Item 6 row order, items 7 and 8 (zero-duration rows, milestone lane):** unchanged for detail rows. A summary row has no sub-lanes: summary, baseline and milestones share one row.
- **Targets and the Today line:** unaffected.
- **Existing drill:** a Gantt Y field with a cube or date-level drill keeps that drill and gets no collapse control. Mixing both on one chart is out of scope; if any Y field has the existing drill, collapse is off for the chart. (My call, open point.)
- **Legend:** no new entry. The summary bar is read by its look, as the baseline strip is. At any collapsed level the bars' color-field legend is hidden (the summary bars are drawn in the neutral color, not by that field); the milestone legends show as at the expanded level.
- **Dark and light themes:** the summary color follows the theme.

## What is left to the builder

- How the generator produces the summary: a derived dataset grouped by the visible fields, handed to a separate interval element, or a mode of the existing bar element, in the way the baseline strip was added to the bar's visual object. Either must keep the one-bar-per-segment rule and the segment selector working on the detail rows.
- The exact Gantt field array order and where the viewer state lives (the runtime values on `ChartVSAssemblyInfo`, `ChartTree`, or a new holder), and how it is reset on a binding change.
- How the axis model reports a level for a plain Gantt Y field (`GraphBuilder.getAxisDrillLevels`, `DrillLevel`) so the modern axis pills and the Drill Up and Drill Down actions appear, and how the drill events reach the new state handler instead of the filter handler (`VSChartDrillHandler`).
- Whether the facet coordinate can take fewer Y fields at draw time without rebuilding the data set, and how summary and detail rows share one plot.
- The tooltip, hover and selection regions of a summary bar, and the PNG, PDF and SVG paint paths.
- The count label, if it ships.

## Tests

- Span: groups with children that overlap, have gaps, share an end date, and have a blank-End child.
- Baseline: children with both, one, and none of the baseline values.
- Progress: the weighted example (10 months at 100%, 10 at 50%, 20 at 0% gives 37.5%), children without progress, all-zero duration, a Start = End child, and a value above 1 and below 0 (clamped before weighting).
- Milestones: a child milestone appears on the parent row at the right date at every collapsed level, and with the switch off none appear and nothing else changes.
- State: drill up on each level, drill down, a control that cannot act stays dimmed, state resets when the binding changes, two viewers do not share state.
- Three Y fields, two Y fields, one Y field (no control), a date-level Y field (existing drill wins, no collapse).
- Exports: PNG, PDF, SVG at each level; tooltip text; hover and selection on a summary bar; entrance animation on switching.
- No regression of the one-bar-per-segment rule and of items 6, 7, 8, 12, 13 at the fully expanded level.
- A live check on the modern Progress Overview dashboard at each level, including the baseline and progress fields bound.

## Size

L (three to six weeks with tests), as the brief sized it. Roughly: summary computation and drawing, the state and its handler, the axis control wiring, and tests and exports.

## Open points

Defaults are written in the design; these are the choices that are the author's to change.

1. **Initial level.** Default: none, the dashboard always opens fully expanded and the viewer clicks. An author-set opening level would need a saved property (field, dialog, XML) and makes the size larger than L.
2. **Refresh.** Default: a Refresh keeps the viewer's level.
3. **Summary color and label.** Default: a fixed themed neutral, and the count label ships. Say if either should change.
4. **Cube or date-level drill present.** Default: collapse is off for a chart with either. Say if both must work together.
5. **Per-group collapse.** Default: the viewer-level setting only; opening one group while the others stay collapsed is a follow-up (concept B).
6. **Milestones in the summary view.** Default: drawn. The user wants to judge the crowding on real dashboards (Progress Overview) before deciding, and may turn them off for summary rows. The design keeps this a one-place switch. If they end up off, the "milestones stay visible" goal and its test change, and a group's overdue or failed assessment is no longer visible when collapsed, so a replacement signal (a count, or a status mark on the summary bar) would be needed.

## Calls made while reviewing the draft

Settled by the writer, not by the user: milestone-only rows do not count toward the span, baseline or progress; the axis drops the labels of hidden fields; the pill on the field that becomes the summary level is the one the viewer clicks, with the state table above; scheduled exports and bookmarks use the author's binding; selecting a summary bar selects by the group's own dimension values.

## Build notes

- Milestone switch: `gantt.summary.milestones` (SreeEnv, default true). Off: no child milestones on summary rows.
- Brushed charts (the target of a brush, adata set) draw fully expanded and show no collapse control. A brush SOURCE chart (bconds set, adata null) can still collapse; there is no service-side signal to tell them apart.
- No second element: at a collapsed level the one bar element becomes the summary element (summary flag and color on `IntervalElement`/`IntervalGeometry`); the segment selector is not installed then.
- The drill service changes the level with the hint `VIEW_CHANGED` (clears the cached graph and adds the chart to the view list, no requery). This was reasoned from the code; the live check below was not run.
- Summary bar: a plain bar in the summary color, no end caps (removed after the user's review); the progress split and the baseline strip paint as on a task bar.
- Count label: shipped as a LABEL column of the summary data set, reading "N tasks" ("1 task" for one) with no field name, from the catalog keys `{0} tasks` and `1 task` beside the tooltip's `Summary of {0} tasks` / `Summary of 1 task` (N from the COUNT column), positioned by the normal value-label rules, not by special placement. Its position and any collision were not checked live.
- Legend at a collapsed level: the summary bar element takes a static color, so the bars' color-field legend is not shown at any collapsed level; the milestone frames are scoped as at the expanded level (the bar-level test of a field reads the task rows by every Y level, the summary rows left out).
- Known wording and polish items: the span line is labelled Min(Start) - Max(End); a custom tooltip format is ignored for summary bars.
- Regression run: 311 tests in the Gantt, modern Gantt, graph builder, plot area and drill classes, 1 failure, the known `GanttProgressRenderTest.testRoundedStartEndHasNoTintHalo`. Frontend specs `chart-tool-selection.spec.ts` (24) and `axis-drill.spec.ts` (8) pass.
- Live check on the modern Progress Overview dashboard (final build): the axis pills, the state, restore, reset on reload, level kept over resize and Refresh, the right-click Drill Up Axis entries and Show Summary Data (no synthetic rows or columns) all behave as specified. NOT as specified: no summary bar is drawn at a collapsed level (0 bar elements; only milestone diamonds at the Site level; no baseline, progress or count label), so tooltip, hover, selection, count label and milestone crowding could not be judged. The data has separate rows for a task's bar (Start/End set) and its milestones (Start/End blank), unlike the unit-test fixtures. Open until fixed.
