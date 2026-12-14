# Component interaction scope: how a component responds to brush and drill filter

**Status:** draft for study. Not filed in Redmine, not reviewed, nothing implemented.
**Origin:** chart menu and toolbar review (Look and Feel epic 74519). The review found that two chart
actions reach other components on the dashboard, and that a designer cannot control that reach. This is
feature work, not look and feel, so it is written up separately from the epic.
**Companion doc:** `2026-12-12-chart-interaction-discoverability-design.md` holds the smaller fixes that
can ship without this feature: names, state indicators and clear controls, Drill Up Filter, the
right-click menu and the toolbar. This doc covers only the per-component response setting and
the Highlight mode for tables.

## 1. Problem

On a dashboard whose components share a data table, two chart actions change the other components:

- **Drill Down / Drill Up Filter** (`chart drill-down`, `chart drill-up`)
- **Brush Chart** (`chart brush`)

Zoom to Selection, Exclude Data and the axis drill (Drill Down/Up Axis) stay on the chart acted on.

Two things are hard for designers today (making the reach visible to viewers is in the companion doc):

1. **There is no way to opt a component out.** `Enable Drilling` turns off only the drill-level change.
   A component with it off is still filtered (see 2.2).
2. **The same action looks different per component.** A chart highlights brushed rows, a table or
   crosstab silently filters them.

## 2. Evidence

### 2.1 Observed behavior

Dashboard `Dashboard/test-drill-scope` (public root of the local test server), all components on
`TestDataV7 > CHART_TEST_DATA`: A, B bar charts by year; C bar chart by category; D crosstab by year;
E table; F freehand table (rows by year). Actions were performed on chart A, except where noted.

| Component | Drill Down Filter (2023) | Brush (2023) | Brush (Technology, selected in C) |
|---|---|---|---|
| A, chart acted on | Filtered to 2023, drilled to quarters | 2023 highlighted, others dimmed | Technology portion highlighted in every year |
| B, chart, same date axis | Filtered to 2023, drilled to quarters | 2023 highlighted, others dimmed | Technology portion highlighted |
| C, chart, category axis | Values cut to 2023 | 2023 portion highlighted inside dimmed bars | Technology bar selected |
| D, crosstab | Filtered, drilled to quarters. Enable Drilling off: filtered, stays at year level | Only the 2023 row | Three year rows, Technology values |
| E, table | Filtered to 2023 | Only 2023 rows | Technology rows only |
| F, freehand table | Filtered to 2023, stays at year level | Only the 2023 row | Three year rows, Technology sums |

Also observed: Zoom and Exclude on A changed only A. Axis drill on A changed only A, but the other
charts were redrawn with identical values. Only one brush is active at a time; a new brush replaces
the earlier one everywhere. Drill Up Filter appeared in the kebab only after clicking an x-axis label of
the filtered chart (not with a bar selected). Not tested: gauges and other output components.

### 2.2 What the code does (read, not all traced)

- **Brush.** `Viewsheet.setBrush(table, chart)` registers one brush source per data table and clears the
  brush of every other chart on that table. `ViewsheetSandbox.getBrushingChart(vname)` finds the
  brushing chart for any `DataVSAssembly` or `OutputVSAssembly` with the same table.
  `TableVSAQuery` and `CalcTableVSAQuery` apply it through `setSharedCondition` (a filter condition).
  A chart keeps the full data and marks the brushed rows (`BrushDataSet`, `BrushedMarks`).
  `getBrushingChart(vname)` returns the brushing chart only for a `DataVSAssembly` or `OutputVSAssembly`
  (so gauges and other output components are brushed too, by code: `OutputVSAQuery`, not yet tested) and
  checks no per-component setting. A table in detail mode skips it (`TableVSAQuery`: `!isDetail()`). The
  only related switch found is the sandbox-wide `isIgnoreFiltering` flag, which is not per component and
  whose meaning here is not yet checked.
- **Drill filter.** `VSDrillHandler.processDrillAction` applies the drill filter to the acted-on chart,
  then changes the drill level of every other `DrillFilterVSAssembly` (implemented only by
  `ChartVSAssembly` and `CrosstabVSAssembly`) on the same source. A code comment states that a component
  with Enable Drilling off "keeps its level; it is only filtered". **Not yet traced:** where the drill
  filter condition reaches components that are not `DrillFilterVSAssembly` (C, E, F were filtered).
- **Zoom / Exclude.** `VSChartZoomService` sets `setZoomSelection` / `setExcludeSelection` on the chart
  only, and clears that chart's brush (the two are exclusive).

## 3. Goals and non-goals

**Goals**
- A designer can control, per component, how it responds to brush and drill-filter from other components.
- Existing dashboards behave exactly as today unless a designer changes a setting.

**Non-goals**
- Changing what Zoom, Exclude and axis drill do.
- Renaming actions, reordering menus and showing filter or brush state (companion doc).
- Selection list / range slider interaction, unless the open questions below pull them in.

## 4. Proposal A: per-component response setting

Add a component property, working name **Respond to other components**, with values:

| Value | Meaning |
|---|---|
| Filter | Apply the other component's selection as a filter (today's behavior for tables, crosstabs, charts under drill filter) |
| Highlight | Show the selected data marked, keep the rest visible (today's behavior for charts under brush) |
| Ignore | Do not react |

Defaults reproduce today: charts Highlight for brush and Filter for drill filter; tables, crosstabs and
freehand tables Filter for both. The setting lives next to Enable Drilling (Properties > Advanced).

Open choice: **one setting for both sources, or one per source** (Brush, Drill filter). One setting is
simpler to explain; two match the fact that a designer may want brush highlights but no drill filter.

Where it would apply (to be confirmed by tracing):
- brush: `ViewsheetSandbox.getBrushingChart`, and the chart-side `BrushDataSet` path;
- drill filter: the filter step of `VSDrillHandler.processDrillAction` and wherever the condition reaches
  non-drill components, plus the existing Enable Drilling check for the level change;
- persistence: assembly info XML for each component type, default absent = current behavior;
- script API: the property should be readable and writable from scripts like other assembly properties.

## 5. Proposal B: Highlight for tables

Make Highlight real for tables, crosstabs and freehand tables, so one brush looks the same everywhere:
matching rows or cells are marked, other rows stay visible. Open questions: how to mark in a crosstab
(cells versus headers), behavior with paging and sorting, interaction with existing table highlights and
conditional formats, cost across the table, crosstab and calc table render paths. Independent of
Proposal A; A alone only offers Filter and Ignore for these components.

## 6. Prior art (from general knowledge, verify before citing)

- Power BI "Edit interactions": per target visual, choose Filter, Highlight or None for a source visual.
- Tableau filter and highlight actions: the designer picks which sheets an action targets.
- Looker: cross-filtering per dashboard, with a filter indicator on affected tiles.

## 7. Compatibility and risk

- Defaults must reproduce current behavior; the XML property is absent for existing dashboards.
- Scheduled and exported dashboards: confirm brush and drill filter state is not applied or is handled the
  same as today.
- Embedded viewsheets and the web-component embed: confirm they route the same events.
- The one-brush-per-table rule limits how far Ignore helps: ignoring components still share a table.
- Wizard and AI-assistant generated dashboards must not start writing the property unprompted.

## 8. Open questions

1. One setting or one per source (brush, drill filter)?
2. Does Ignore also apply to the selection list and range slider filters, or only chart-originated actions?
3. Should the brushing chart itself be affected by another chart's brush (today a new brush replaces it)?
4. Can a designer already turn off brush response somewhere? No per-component setting found in `getBrushingChart` (see 2.2); a script or the sandbox-wide `isIgnoreFiltering` flag is not ruled out.
5. Gauges and other output components: by code they are brushed (see 2.2). Drill filter and the live behavior are not tested.
6. Should Highlight for tables be in scope at all, or is Filter plus an indicator enough?
7. Naming: "Respond to other components" versus the product's existing terms.

## 9. Test plan

Reuse `Dashboard/test-drill-scope`. Add a gauge and a second table on a different source. Repeat the
checks in 2.1 for each setting value, and for Enable Drilling on and off. Note the crosstab D in the saved
dashboard currently has Enable Drilling off.

## 10. Related

- `chart-card-design/Zoom naming - ticket.md`: renames Zoom Chart to "Zoom to Selection" and unifies Clear
  Zoom / View All Data. Overlaps the naming suggestions from the menu review.
- `2026-12-12-chart-interaction-discoverability-design.md`: toolbar, right-click menu, state, labels.
