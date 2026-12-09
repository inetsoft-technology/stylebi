# Gantt baseline vs actual (brief item 13): design

Status: draft for review, 2026-12-08 (bar position settled with the user). Brief: https://claude.ai/artifact/9XfizeF942369S5A4wEU5o (item 13, "Baseline against actual"). Follows the Gantt work merged in #9277, #9299 and #9426 (Progress, item 12).

## Intent

A Gantt author wants each task to show its planned dates beside its current dates, so a plan that slipped or ran long is visible at a glance. The reference picture (`baselineGantt.png`, "Style 1") has two bars stacked vertically in each task's row: the main bar on top for the current (actual) dates, and a thinner, muted bar underneath for the planned (baseline) dates. A task that has not started shows only its baseline strip. Today there is one Start/End pair per row, so the plan cannot be shown at all.

## Goals

- Two new Gantt bindings, **Baseline Start** and **Baseline End**: date measures, one value each per bar, modern charts only.
- A row with both baseline values draws a thin strip under its bar, spanning the baseline dates, in a muted default color (neutral gray). The author can change the strip's color, or have it follow the bar's color, muted.
- A row with an actual bar and no baseline value draws exactly as a bar does today. A row with a baseline but no actual (the picture's "Launch") draws the strip alone.
- The time axis covers the baseline dates, so a baseline that starts earlier or ends later than the actual is never clipped.
- The strip works through everything a bar already works through: tooltip, hover and selection, animation, faceted and brushed charts, and PNG, PDF and SVG export.
- The strip stays in proportion at any lane height (see Strip geometry).
- Progress (item 12) keeps working: the done fill stays on the actual bar only.

## Non-goals

- The red overrun in the reference picture (the part of the actual bar that runs past the baseline end). It was an illustration; do not build variance coloring.
- A legend entry for the baseline. Authors read the strip by its position under the bar. Revisit if tests show confusion (one Power BI visual lost users over a legend that could not tell baseline from actual).
- "Style 2" of the reference picture, if it is a different look (for example an overlay or hatched ghost bar). Only Style 1 is in scope.
- Several baselines per task (MS Project's Baseline 1 to 10). One baseline pair.
- Computing the baseline from other data, or from a worksheet. The author supplies the two dates.
- Dependency arrows, critical path, group summary bars (items 14 to 16).
- Classic (`VizContext.LEGACY`) charts. The slots and the strip are modern-only, as with every Gantt feature since #9277.

## Anti-goals (a failure even if it technically works)

- Any change to how an existing Gantt looks or what it binds, when no baseline is bound.
- The baseline taking a sub-lane and shrinking the actual bar, or two bars for one task that double hover, selection, tooltip and export targets.
- Any movement of the bar: a bar is drawn at the same position and size whether or not its row, or the chart, has a baseline.
- A strip that disagrees with the axis: clipped, drawn from the wrong end, or hidden by an axis bound that cuts the actual bar.

## Constraints

- Gantt data is not aggregated: one data row is one bar. Baseline Start and End are read per row, as Start and End are.
- The one-bar-per-segment rule from #9299 stays. The bar element draws one bar per distinct combination of every bound column except the milestone's own (`GanttSegmentSelector`, `GraphGenerator.getGanttMilestoneColumns`). The baseline columns are bound columns outside the milestone's set, so rows that differ in a baseline value are separate bars. Rows that differ only in the milestone collapse to one bar, and its baseline with it. The known limit for separate bars with identical Start and End (they share the task's line and draw over each other) is unchanged.
- A blank End draws no bar and a Start = End row with a milestone value draws only the diamond. Both rules stay for the actual bar. A baseline on such a row still draws its strip (see Data rules).
- Gate every visual change on `vizContext.modern`.
- Repo files are CRLF. Edit with the Edit tool, not whole-file rewrites.
- New user-visible strings go in `core/src/main/resources/inetsoft/util/srinter.properties` and the locale files next to it.
- Do not commit during a session unless asked.

## Approaches

**A. A baseline strip painted by the existing bar (chosen).** The bar element gets the two baseline fields per row and the bar's visual object paints the strip in its own lane, the way item 12 paints the done share inside the bar. The strip can never collide with the bar, the segment rule keeps working, hover, selection, animation and export carry over because the strip is part of the bar's visual object. Cost: a baseline-only row has no actual bar to carry the strip, so it needs a special case, and the strip has no aesthetics frame of its own (its color is a plain setting, fixed or borrowed from the bar's frame).

**B. A second bar element for the baseline.** A Tableau-style second layer, with its own color/texture frame, tooltip and legend entry, and baseline-only rows work naturally. Cost: the engine has no way to give two elements fixed shares of one lane, so that would be new, and brushing, faceting and the segment rule need a second pass. Largest and riskiest option. Not chosen.

**C. Data shape only.** One row per task per kind (Baseline or Actual), colored by a Kind field. No engine work, but every author builds a worksheet, which undoes item 1's goal. Not chosen.

Chosen by the user on 2026-12-08: A.

## Design

### Bindings

- Six entries in the Gantt field arrays: `[start, end, milestone, progress, baselineStart, baselineEnd]`, a null kept for an unbound field so earlier indices do not move (the same convention as Progress).
- Both slots accept date measures only, with the existing drop rules: a date dimension is converted to a measure with a short note, anything else gets the existing error text. A drop is ignored when `!ctx.modern`, as for Progress.
- Both slots are kept out of the aesthetics (color, shape, size, text), and out of the milestone's column set.
- Persistence, clone, equals, change-chart-type, column removal, and the binding editor follow Progress item by item (binding model, runtime fields, XML, `ChartDndHandler` drop region, `ChartInfoModelBuilder`, portal model, binding pane). Two new drop regions. The portal shows the two rows after Progress, inside `@if (bindingModel.vizModern)`.
- Both fields are needed for a strip. With only one of the two slots bound, no row draws a strip.

### Time axis

Unlike Progress, the baseline fields join the time scale: `GanttGraphGenerator.getGanttFields()` (today limited to the first three entries) must also return the two baseline fields, so the axis range covers them. `getTimeTargetField()` stays on Start. The Today line is unaffected.

### Data rules

| Row | Draws |
|---|---|
| Start, End and both baseline values | the bar and the strip |
| Start, End, no baseline (either value blank) | the bar only, in its usual position (the same as with a baseline) |
| Both baseline values, no Start or End | the strip alone (the picture's "Launch"); no actual bar, no sub-lane |
| Blank End, baseline present | the strip alone |
| Start = End with a milestone value, baseline present | the diamond and the strip |
| Baseline Start = Baseline End | a tick at least 2 screen px wide, as the zero-duration bar is |
| Baseline End before Baseline Start | the strip between the two dates, whichever is earlier |

A strip alone sits in the same lower position as the strips of rows that have a bar, so the strips line up down the chart (my call). It must not create a bar-shaped hit area, a sub-lane, or a legend entry for a bar that is not drawn. Hovering it shows the task's labels and the two baseline dates only, with no Start or End lines (my call); its hit area is the strip's own rectangle. How the bar element carries a bar-less segment is left to the builder (see Open points).

Rows of one task that differ in a baseline value are separate bars, each with its own strip, by the segment rule above. Strips of rows that share a Start and End therefore draw over each other, the same known limit that exists for Progress and categories (my call: consistent with Progress, not changed here).

### Strip geometry

- Height: 30% of the actual bar's height, never less than 3 px and never more than 8 px. The cap stops a chart with a few tall lanes from getting a fat strip.
- Gap: 2 px between the bar's bottom edge and the strip's top edge.
- Position: the bar stays exactly where it is today, centered in its lane. The strip hangs in the free space below it. Nothing about the bar, the milestone diamond or the hit area moves when the baseline slots are bound (decided by the user, 2026-12-08, over centering the group).
- Tiny lanes: if the gap and the strip do not fit in the lane below the bar, the strip is hidden. The bar is never resized. The tooltip still shows the baseline dates.
- The bar's usual size: with no size frame the bar is half the lane (`BarVO.getBarSize`), so a quarter of the lane is free below it by default. A size frame can make the bar fill the lane, and then the strip is hidden by the rule above.
- All four numbers (30%, 3 px, 8 px, 2 px) are constants in one place; they are checked by eye in a live run and may be tuned.
- Horizontal extent: the strip spans the baseline dates in the bar's own logic space, so it ends at the true dates even when an axis bound cuts it, and runs from the right end on a reversed axis (the same rule as the Progress fill).
- Corners: rounded like the bar, with the radius capped by the strip's height.
- Color: the strip has a color mode, a new property of the Gantt binding model, persisted, cloned and compared like Progress, and set from a control next to the baseline rows. Two modes (decided by the user, 2026-12-08):
  - **Fixed** (the default): a static color. When none is set, a neutral gray resolved at render time so it reads on the light and dark themes.
  - **Same as bar, muted**: the strip takes the color the bar has on that row from the bar's color frame, drawn muted (lighter or with reduced alpha; the exact treatment is left to the builder, and must stay distinguishable from the bar on light and dark themes). With no color frame on the bars, the bar's default color is used. A baseline-only row has no bar color, so its strip uses the Fixed color.
  - A strip with its own color frame (a separate field coloring the strip) is out of scope; it needs a second element (approach B).
- Texture: not in this item (my call). The author asked for "potentially a custom color or texture"; color is built, texture is a follow-up.

### Interaction with other features

- **Progress:** unchanged; the fill is on the actual bar only, the strip is never filled.
- **Tooltip:** hovering the bar or the strip shows the bar's tooltip with the two baseline dates appended ("Baseline: start to end"), formatted like Start and End.
- **Hover, dim, selection, animation:** the strip belongs to the bar's group and behaves with it.
- **Brushed charts, facets:** the baseline columns travel like Start, End and Progress (the brushed pass names the 'all' columns).
- **Row order:** `applyStartOrder` sorts a task by its earliest Start; when a task has no Start on any row (baseline only) it falls back to the earliest Baseline Start.
- **Export:** PNG, PDF and SVG draw the strip as part of the bar.

## What is left to the builder

- How the bar element represents a segment with a baseline and no actual bar (an interval geometry whose actual end is blank, a flag, or a separate lightweight geometry), as long as the anti-goals hold.
- The exact placement of the strip's color control in the binding pane (my suggestion: next to the two baseline rows).
- Tuning of the four constants after a live run.
- Names of the new srinter keys and the labels "Baseline Start" and "Baseline End" (fr, ja and zh start as English placeholders).

## Tests

- Java, `@Tag("core")`: binding model (XML round trip, clone, equals, column removal, change chart type); drop handling (date measure, date dimension conversion note, non-date error, ignored on classic); element/generator (the fields reach the time scale; the axis covers an earlier baseline); render tests for the strip numbers (30%, 3 and 8 px clamps, 2 px gap, bar position unchanged by a baseline, hide when it does not fit, reversed axis, axis-clipped bar, zero-length tick, alpha, rounded corners, both color modes including a baseline-only row in the follow-bar mode) and the data-rules table (including baseline-only rows and no extra sub-lane); tooltip.
- Portal specs: the two rows only on a modern chart, the drop region ids, the numeric/date gate.
- Live check on a dev server: the reference layout with four tasks, a Today line, Progress together with a baseline, a blank baseline row, a baseline-only row, tiny and tall lanes, faceted and brushed charts, hover and selection, PNG and PDF export, light and dark theme.
- The Gallery e2e suite must still match base for charts with no baseline bound.

## Size

M by the brief's scale (the brief says M to L). The engine work is the strip painting and the baseline-only segment; the binding plumbing is a copy of Progress with two fields.

## Open points

- The baseline-only segment (above) is the only part of the design that I have not seen in the code; the builder's first step is to confirm the element can carry it without a sub-lane.
- Style 2 of the reference picture is not visible in the file given. If it is a wanted second look, it is a separate item.
