# Gantt progress (brief item 12): design

Status: draft for review, 2026-12-07. Brief: https://claude.ai/artifact/9XfizeF942369S5A4wEU5o (item 12, "Progress or % complete"). Follows the Gantt work merged in #9277 and #9299.

## Intent

A Gantt author wants to show how much of each task is done by filling in the bar. A bar whose filled part ends before the Today line is a task running late. The reference picture is a bar with a solid left part and a lighter remainder out to the End date, with the Today line crossing the chart. The brief calls this the most requested missing Gantt feature. Today there is no progress field, so authors cannot show it at all.

## Goals

- A fourth Gantt binding, **Progress**, one measure with one value per bar.
- On a modern chart each bar with a progress value draws the done share (the Progress fraction 0 to 1 of the bar's length, from Start) in the bar's own color and the remainder in a lighter tint of that color.
- Lateness reads from the picture: the done share against the existing Today line (#8511). No new late/on-time logic.
- A Gantt with no Progress bound, or a row with no Progress value, draws exactly as it does today.
- Progress works through everything a bar already works through: tooltip, hover and selection, highlight, animation, faceted charts, brushed charts, and PNG, PDF and SVG export.

## Non-goals

- Dependency arrows and critical path (items 15, 16), and group summary bars (item 14). They appear in the reference picture and have their own specs.
- A separate fill color or a color field for the done share ("no extra fill color for now").
- Baseline vs actual (item 13). A progress fill does not replace two bars.
- Computing progress from dates, or from Today. The author supplies the value.
- A progress text label on the bar. Text on bars already works through the Text slot.
- Classic (`VizContext.LEGACY`) charts. The Progress slot and the fill are modern-only, as with the other Gantt features since #9277.

## Anti-goals (a failure even if it technically works)

- Any change to how an existing Gantt looks or what it binds, when Progress is not bound.
- Two bars for one task (an overlaid fill bar) that double hover, selection, tooltip and export targets.
- A fill that disagrees with the Today line, for example one drawn from the wrong end or clamped wrongly.

## Constraints

- Gantt data is not aggregated: one data row is one bar. Progress is read per row, as Start and End are.
- Repo files are CRLF. Edit with the Edit tool, not whole-file rewrites.
- The existing bar-color rule stays: in a modern chart a color field that is not constant per (task, Start, End) colors the milestones only and the bars get one static color (the limitation documented with #9299). The tint is derived from whatever color the bar gets.
- The one-bar-per-segment rule from #9299 stays. On a modern Gantt the bar element draws one bar per distinct combination of every bound column except the milestone's own (the milestone field and the fields of the milestone's Shape, Size, Text and Color; see `GraphGenerator.getGanttMilestoneColumns` and `GanttSegmentSelector`). So the task (Y) dimensions, Start, End, the bars' Color field, facet/X dimensions and any other bound dimension each make separate bars when they differ. Progress is a column like these: it is NOT in the milestone's set, so rows that differ in Progress are separate bars. Rows that differ only in the milestone collapse to one bar. Rows with a blank End, or with Start = End and a milestone value, draw no bar. Classic charts draw one bar per row. Known limit that already exists for categories: separate bars with identical Start and End share the task's line and draw over each other in row order. This spec does not change that.
- Gate every visual change on `vizContext.modern`.
- New user-visible strings go in `core/src/main/resources/inetsoft/util/srinter.properties` and the locale files next to it.
- Do not commit during a session unless asked.

## Approaches

1. **Draw the fill inside the bar (chosen).** `IntervalElement`/`BarVO` gets an optional per-bar progress value and draws two rects: the done share and the remainder. One bar, one hover target. Cost: a new per-bar attribute through the graph engine and the SVG/PNG/PDF painters.
2. **Overlay a second bar** from Start to Start + progress × length in a darker color, using a second `IntervalElement`. Reuses the interval code. Rejected: two bars per task for hover, selection, tooltip, highlight and export, and a second element competes with the planned-vs-actual rule. It also needs a hidden computed End.
3. **Gradient fill** (a gradient stop at the progress point). Simple to paint, but the edge is blurred and the tint is not a stated lighter color. Rejected as the look in the picture is a hard edge.

Approach 1 was recommended to the user together with the units question and they replied "go with your proposal". Confirm at review.

## Behavior

**Author.** Drops a measure on a new Progress slot in the Gantt binding editor, beside Start, End and Milestone. Any numeric measure is accepted. A date or string dimension is refused with the existing slot-drop message pattern. The slot takes one field (a second field is refused, as for Milestone).

**Units (decided 2026-12-07, user).** Progress is always read as a fraction 0 to 1 (0.4 = 40%). A value below 0 draws as 0 (empty), above 1 draws full, and a blank, null or non-numeric value draws a plain bar (no fill, no tint). A field stored as 0 to 100 needs a worksheet column that divides by 100. The first draft read percent-formatted fields as 0 to 1 and plain fields as 0 to 100; this was replaced after the live check found no UI to set the format (user decision 2026-12-07). The tooltip line reads "Progress: N%" with N = fraction x 100, e.g. 0.4 gives 40%, 1.5 gives 100%, -5 gives 0%.

**Same task, Start and End with different Progress.** Two rows with the same task, Start and End but different Progress draw as two half-height bars stacked in the task's lane (observed live), not as an exact overlap.

**Viewer.** Each bar with a progress value shows the done share in the bar's color from Start and the remainder in a tint of that color. A bar at 0 shows only the tint. A bar at 100 shows no tint. The tint is the same hue as the bar and lighter; the amount is a builder's call (see below). The tooltip adds a "Progress" line (formatted per the field). Legend: no new entry.

**Interaction with other Gantt features.**
- Zero-duration rows and milestone-only rows draw no bar, so no fill.
- A bar whose End is before its Start is already a skipped row; unchanged.
- Faceted and brushed charts: the same rule per cell and per brushed subset.
- Row sort "By value on Start": unaffected.
- Milestones and their labels are unaffected and draw on top of the bar as today.

## Touch points (from the milestone slot, which is the model to follow)

- Binding model: `GanttChartInfo` and `GanttVSChartInfo` (field, RT field, XML read/write, copy, equals, reset). The Milestone slot is the closest template; its field is also referenced in `ChartVSAssembly`, `ChartVSAssemblyInfo`, `ChangeChartProcessor`, `ChangeChartTypeProcessor`.
- Binding services: `ChartDndHandler.dropToGantt`, `VSAssemblyInfoHandler`, `VSChartDataHandler`, `ChartBindingModel`, `ChartInfoModelBuilder`, `VSChartBindingFactory`, `ChartRefModelFactoryService`.
- Dialogs that list the Gantt fields: `ChartPropertyDialogService`, `HighlightDialogService`, `HyperlinkDialogService`, `ChartPlotOptionsPaneModel`.
- Graph generation: `GraphGenerator` Gantt branch (create the progress column reference, add it to the bar element, add it to the selector key) and `GanttGraphGenerator`. `GraphUtil` and `VSFrameVisitor` reference the Milestone field and likely need the same.
- Graph engine: `IntervalElement`, `BarVO` (draw), and the export painters. Region/tooltip: `ChartRegionHandler`, `PlotArea`.
- Portal UI: `chart-binding-model.ts`, `binding-editor.component.ts`, `chart-high-low-pane.component.html`, `shape-field-mc.component.ts` (Milestone slot UI), `change-chart-ref-event.ts`, `graph-util.ts`, `chart-context-helper.ts`, and their specs.

## Left to the builder

- The tint amount (suggest blending the bar color roughly 70% toward white, checked against the light and dark modern themes and the Today line contrast). Record the choice in a test.
- Whether the per-bar value travels as a data column on the element or as a new `IntervalElement` property. Prefer whatever keeps brushed (`adata`) and faceted data consistent without a second data pass.
- Wording of the slot label and the drop-refusal message.
- Test layout: follow `GanttBarPerSegmentTest`, `GanttEdgeMilestoneTest` and `ChartDndHandlerGanttDropTest`.

## Review focus

- A Gantt with Progress unbound must be unchanged (rendering, XML, tests).
- Progress at 0, 0.4, 1, over 1, negative and blank (always read as a fraction 0 to 1).
- Same task, same dates, different Progress (and likewise a different category): separate bars, as the rule above says; they overlap exactly and draw in row order. Decided with the user: exact overlaps stay as they are; a lane layout for them would be a separate, general change. (Superseded by the live observation: they draw as two half-height bars stacked in the task's lane.)
- Rows that differ only in the milestone (date, shape, text, size, milestone color) and carry the same Progress: still one bar.
- Facets, brushing, PNG/PDF/SVG export, and the Viewer.
- Existing saved dashboards open unchanged (new XML attribute is optional).

## Calls made while writing this (mine, not agreed with the user; correct me)

1. The slot is called "Progress" and appears in the same row of slots as Start, End and Milestone.
2. The tooltip shows progress; no on-bar text label.
3. Superseded 2026-12-07: Progress is always read as a fraction 0 to 1; there is no percent-format rule and no per-chart switch.
4. **Progress works with or without a Milestone bound.** The reference picture has no milestones. Today the bar/milestone split in `GraphGenerator` (`isGanttMilestoneChart`) needs a bound Milestone, so the plain bar path and the split path both carry Progress to the bar element, and both are tested.
5. **The fill ends at the true date**, Start + progress × (End − Start), even when the bar is clipped by an axis minimum/maximum or a brush. It is not a share of the clipped rectangle, so it always agrees with the Today line. A reversed or flipped time axis still fills from Start.
6. Superseded 2026-12-07: there is no percent-format rule. Progress is always a fraction 0 to 1 (clamped); a field stored as 0 to 100 needs a worksheet column that divides by 100. The slot's help text reads "Numeric Measure (0 to 1)".
7. **The two rects live in the existing bar group** and behave as one bar: one hover/selection target, dim and highlight apply to both, the grow animation scales the group. No new element kind in the SVG pipeline or the front end. PNG and PDF draw the same two rects.
8. **The tint follows the bar's final color**, including a highlight rule or a selected/dimmed state. If the bar color is so light the tint is not distinguishable, the builder blends toward the other side so the two parts stay different; record the rule in a test.
9. **Progress is available in the tooltip only.** It is not added to the highlight-condition or hyperlink-parameter field lists beyond what Milestone already gets by the shared Gantt field handling; the builder follows Milestone's treatment in `HighlightDialogService` and `HyperlinkDialogService` and does not add UI there.
10. **Index shifts.** The Gantt field arrays (`names`, the `[start, end, milestone]` tuples in `GraphGenerator`, `ChartRegionHandler`, `PlotArea`, brushed `adata`) take Progress as a fourth entry at the end, so existing indices do not move.
