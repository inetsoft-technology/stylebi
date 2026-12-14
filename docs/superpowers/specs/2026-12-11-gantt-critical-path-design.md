# Gantt critical path (brief item 16): design

Status: draft for review, 2026-12-11. Brief: https://claude.ai/artifact/9XfizeF942369S5A4wEU5o (item 16; it builds on item 15, dependencies, merged in #9614). Mockup: `2026-12-11-gantt-critical-path-mockup.html` in this folder (hand-drawn from the 11-task example with the Monday to Friday week applied by hand, not rendered by StyleBI; the reference picture the author supplied is `C:\Users\inetsoft\Downloads\Gemini_Generated_Image_heosoeheosoeheos.jpeg`). Related designs: `2026-12-10-gantt-dependencies-design.md` (the link fields and arrows this builds on), `2026-12-10-gantt-collapsible-groups-design.md` (summary bars).

## Intent

With dependency arrows on, a viewer can see which task waits for which, but not which chain of tasks decides the project's end date, or how much a task could slip before it matters. The author wants a critical-path view: the tasks and links with zero slack are shown in red, everything else is muted, and a task that has slack shows how much, so a viewer sees at a glance what a delay would push.

Who it is for: authors and viewers of project and programme dashboards (the same people as item 15). The reference is the author's picture: red critical bars and arrows, muted blue-grey other bars, hatched slack.

## Goals

- An opt-in Gantt option, **Show critical path** (off by default). When it is on and the chart has Task ID and Predecessor bound, the chart becomes a critical-path view:
  - every critical task is drawn in red (fill and edge) with a dashed red halo, and its name label is red;
  - every critical link (arrow) is drawn bold in red;
  - every other bar is drawn in one muted blue-grey, replacing its normal fill and colour-frame colour;
  - a non-critical task in the network gets a hatched extension after its bar as long as the working days it could slip (its slack);
  - non-critical arrows are drawn as they are today.
- Slack and criticality are computed from the dates already in the data, with a built-in Monday to Friday working week. Nothing is moved or recomputed: bars stay where the data puts them.
- Tooltips say it: a bar's tooltip gains "On the critical path" or "Slack: N working days"; an arrow's tooltip gains the same kind of line.
- Several critical paths are all shown (T08 is critical beside the main chain in the example).
- Works in PNG, PDF, SVG and Excel image export (it is drawn by the graph, not the browser), in light and dark themes.

## Non-goals

- Holidays, other working weeks and per-project calendars. Monday to Friday is built in; a calendar setting is a possible later addition (open point 3).
- Rescheduling: the chart never recomputes start or end dates from durations and links (a forward-pass scheduler). It reads the dates as given.
- Showing violated links (a successor that starts before its link allows). Version 1 clamps such a link's slack to 0 and draws it like any other link.
- Resource levelling, cost, baseline slack, percent complete.
- Critical paths across facets (links never cross a facet cell; each cell is its own project).
- A per-task manual "critical" flag from the data.
- Recolouring milestone diamonds (open point 2) and new legend entries (open point 1).
- Classic charts, and the collapsed (summary) view of item 14: no critical path there, as there are no arrows there.

## Anti-goals (a failure even if it technically works)

- A task shown critical that has slack, or a critical task shown as having slack: the numbers must match a hand calculation with the working-week rule (the mockup table is the reference).
- A chart that changes when the option is off or when Task ID or Predecessor is unbound: both must be exactly today's chart.
- Slack hatches that widen the time axis, run past the plot, or collide with the next bar or label (a hatch that would pass the plot edge is clipped there, my call).
- A misleading highlight: a cycle in the links, or a task with no links, producing a "critical path" that means nothing.
- A noticeable slowdown on a large plan (the computation is one pass over the links, and the chart is rebuilt on every refresh and resize).

## Constraints

- Modern charts only; opt-in (option off by default); requires Task ID and Predecessor bound, so the link element exists. With the option on but the requirements unmet, the option is ignored (and its checkbox is disabled in the UI when the link fields are unbound).
- No arrows and no critical path at a collapsed level (item 14), and never on a classic chart.
- The link list exists (`LinkElement` builds a `GanttLinkSet` per facet cell from the cell's rows, with `knownIds` and numeric-id matching) and is reused rather than parsed a second time. **The task dates do not exist yet at that point**: the link element holds only ids, type and lag, and the bar spans it uses later are pixel rectangles read from the live bars. The computation therefore reads the Start and End values of the same rows from the dataset (new plumbing, part of stage 1). A task with several bars (rows with the same Task ID) uses the earliest Start and the latest End of its rows.
- Dates: only the date part of the Start and End values is used, in the data's own time zone; times are ignored. Start and End may be dates, datetimes or numbers the chart already treats as time; a value that cannot be read as a date excludes that task from the network. A task with a null End (a milestone row carries only a Start) uses its Start as its End, so milestones can be critical (my call). A weekend date counts as the next working day (builder states the exact rule and tests it).
- The mockup's colours are the defaults: critical red `#E5383B` (light) and `#FF5C5F` (dark); muted fill `#9DB2CC` with edge `#7890AD` (light) and `#4D5F7D` with edge `#7188AB` (dark). They are set by the generator and reachable from a chart script with setters like the summary colour and the arrow colour; there is no colour setting in a dialog.
- Existing Gantt features (milestones, progress, baseline, summary bars, today line, row order, arrows) are unchanged when the option is off.
- Keep CRLF line endings on every file.

## Calculation

All of it per facet cell, over the tasks that appear in at least one link (the **network**). A task is the span of its bars: earliest Start, latest End, matched by Task ID (item 15). Tasks outside the network are never highlighted, never hatched, and do not affect anything (my call: an unlinked task must not change the project finish or anyone's slack); they are drawn muted when the view is on, like any non-critical bar.

**Working days.** Monday to Friday. `addWorkingDays(date, n)` and `workingDaysBetween(a, b)` over dates; a weekend date counts as the next working day.

**Link slack.** For a link from predecessor P to successor S with a type and a lag (in working days, taken from the Lag field; a missing lag is 0, a non-numeric lag is 0), the date the successor's edge must reach is:

| Type | Successor edge | Allowed date (earliest) |
|---|---|---|
| FS | S start | the next working day after P's end, plus lag working days |
| SS | S start | P's start, plus lag working days |
| FF | S end | P's end, plus lag working days |
| SF | S end | the working day before P's start, plus lag working days |

A negative lag is a lead (T06 -> T09 is FS-1: T09 may start on the day T06 ends). The link's slack is the number of working days from the allowed date to the successor's actual edge, never less than 0 (a violated link counts as tight; open point 4). This is the convention of the author's sample data; other tools differ slightly on "lag 0", which is why it is written out here.

**Task slack (total float).** Working backwards from the project finish:
- The project finish is the latest End among the network's tasks.
- A task with no successor has slack = the working days from its End to the project finish (0 for the task that ends at the finish).
- Every task is also bounded by the project finish: its slack never exceeds the working days from its End to the project finish.
- Any task's slack is therefore the minimum of that bound and, over its outgoing links, the link's slack plus the successor's slack. (Without the project-finish bound, the SF link T11 -> T10 would give T11 a slack of 1 and nothing in the example would be critical: an SF link only bounds the successor's End from below, it does not hold the predecessor back.)
- Tasks are treated as moving as a whole with their duration fixed, which is what makes "link slack plus successor slack" right for all four link types, not only FS (builder verifies this on the SS, FF and SF cases of the fixture).

**Critical.** A task is critical when its slack is 0. A link is critical when its slack plus its successor's slack is 0. Several chains can be critical at once. If the links of a cell contain a cycle, no slack is computed for that cell: the view is not applied to it (the cell draws as it does with the option off).

Worked result on the 11-task example (the mockup table): critical tasks T01, T02, T04, T06, T07, T08, T11; critical links T01->T02, T02->T04, T04->T06, T06->T07, T04->T08, T07->T08, T07->T11, T08->T11; slack T03 1, T05 1, T09 3, T10 1 (T10 has no successor, so its slack is the distance from its End to the project finish; the SF link T11->T10 only bounds T10's End from below). T01->T03, T02->T05, T06->T09 and T11->T10 have zero link slack but lead to a task with slack, so they are not critical.

## Design

### The option

A boolean on the Gantt chart info, saved with the chart (XML), cloned and compared like the baseline style (`follow`, `color`) in `GanttVSChartInfo`, with a runtime twin only if the pattern needs one. Its checkbox sits with the Gantt link slots in the Gantt binding pane (modern charts only), labelled Show critical path, disabled unless Task ID and Predecessor are bound. It is not a viewer toggle in version 1 (open point 5).

### Where it is computed and how it is drawn

The computation runs once per facet cell, when the elements receive that cell's rows (in the link element's geometry creation, which already gets the per-cell `DataSet`), not after layout and not from pixels. The result is plain data (critical task ids, critical links, each non-critical task's slack in working days) that the bar and link elements draw from, so exports, tiles and every render path see the same result. It is cached per cell so layout passes and element clones do not recompute it (my call: this replaces the earlier idea of computing in the generator and splitting rows by facet there, which would have duplicated the facet logic; the builder may still prefer the generator if the bar element cannot see the link element's result):
- **Bars:** the bar element paints a critical task in the critical colours with the halo, a non-critical task in the muted colours (ignoring the colour frame, text colour unchanged), and the slack hatch after a non-critical bar of the network. A bar whose task id is in the sets is found the same way the link element finds its bars.
- **Arrows:** the link element draws a critical link bold in the critical colour with a matching arrowhead; other links are untouched.
- **Slack hatch:** a hatched, dashed-edged rounded rectangle from the bar's End edge for the slack's calendar span (the working days converted to calendar days, so a Friday-to-Monday slack spans the weekend), clipped to the plot, drawn behind the bar's neighbours, never counted in the axis range or the plot size, no label in the plot (the tooltip carries the number).
- **Halo:** a dashed red rounded outline a few pixels outside a critical bar with a faint red fill, drawn below the bar; it never changes the bar's bounds or hit area.
- **Order:** hatch and halo below the bars, critical arrows above ordinary arrows and below the bars (as arrows are today).
- **Brushed charts:** the all-data (context) pass is left as it is; the view applies to the normal pass.

### Tooltips and legend

- Bar tooltip: one added line, either "On the critical path" or "Slack: N working day(s)" (a task outside the network gets no line). Arrow tooltip: "On the critical path" for a critical link, otherwise "Slack: N working day(s)" for the link, where N is the link's total slack: its own slack plus its successor's slack, the working days the predecessor could slip along that link (so a non-critical arrow never says 0). Strings go through the catalog; singular and plural as for the arrow tooltip of item 15.
- While the view is on, the bar colour legend would describe colours that are no longer drawn: it is hidden, as the summary view does for its legend (my call; open point 1 asks about new legend entries for critical, other and slack as in the reference picture).

### Interaction with other features

- **Arrows (item 15):** unchanged except for the critical style. Bar hover still lights a task's arrows; hover dimming and the arrow tooltip still work, and the muted colours must stay distinguishable from the hover-dim state (live check).
- **Summary bars (item 14):** no critical path at a collapsed level.
- **Milestones, progress, baseline:** drawn as today (a milestone diamond keeps its colour; open point 2). A task's progress fill is shown in the muted or critical colour like the rest of the bar (builder decides how the done share is tinted so it stays visible).
- **Filters and brush:** a filter that removes a task changes the network, so slack and critical tasks are recomputed from the rows that are drawn; a link to a task that is not drawn is dropped before the calculation (the same rule as arrows).
- **Show Summary Data / Detail Data:** unchanged. No slack column in version 1.
- **Scripts:** the critical and muted colours are settable from a chart script on the elements that draw them; the generator sets them before a script runs.
- **Theme:** the default colours follow the dark flag the other Gantt colours use.

## Approaches

**Computation.**
1. *Once per build, per facet cell, from the data rows and the link list (chosen).* Pure, testable logic; exports and tiles need no extra work; each facet cell is its own project; the sets become part of the element state, so the chart cache and script-change detection must treat them as content (as the link element's colour already is).
2. *After layout, from the live bars.* The visuals would read dates back from bar positions: longer, and wrong for clipped or minimum-width bars. Rejected.
3. *The author supplies a Critical or Slack column.* No calculation and no calendar, but the author has to compute it elsewhere; the author chose the built-in Monday to Friday calculation instead. Rejected.

**Look.** The author chose the reference picture's style (red critical bars and arrows, muted rest, hatched slack) over two earlier drafts: an accent outline that left bar colours alone, and a neutral-ink ring. Within that style the author chose variant A (every other bar one muted blue-grey) over variant B (each bar's own colour faded); status colours are therefore replaced while the view is on, which is why it is an explicit opt-in.

## Delivery

One release in four stages, the riskiest first:
1. **Calculation.** A working-calendar helper and the critical-path computation as pure classes with unit tests: the 15-link table of the mockup is the reference fixture (every link's slack and every task's slack and criticality), plus cycles, a task with several outgoing links, a lone unlinked task, weekends, SS and FF and SF with positive and negative lag, and a chain longer than the recursion limit (the computation must not recurse deeply).
2. **Drawing.** Generator wiring and the bar, arrow, hatch and halo drawing with colours and script setters; unit and render tests on the mock data in light and dark; the option forced on by a test hook until stage 3.
3. **The option.** The saved property, XML, clone and equality, the checkbox in the binding pane with its enabling rule, persistence and undo.
4. **Tooltips, legend and live check.** Tooltip lines and catalog keys, the bar-colour legend rule, the live check on the saved example dashboard (`Examples/Gantt Dependencies`), and the open points.

## What is left to the builder

- Where exactly the per-cell result is computed and how the bar element sees it (see Design), and how it enters the elements' content comparison.
- The exact home of the saved option (the chart info versus the descriptor) and its checkbox, following the baseline-style precedent.
- How a muted or critical bar interacts with the progress fill tint, the colour frame, the label colours and the hover dim.
- The hatch geometry in a transposed and in a faceted chart, and its clipping at the plot edge.
- The working-day rules for datetime values and for a lag given in fractional days. Inline lags in the Predecessor token (`T04SS+2`) count exactly like the Lag field (my call, as the arrow already does); a fractional lag is rounded to whole working days, the same as the arrow tooltip shows it.
- Whether the muted fill also replaces the colour frame for tooltip and selection purposes: it does not; the colour frame still drives them, only the drawn fill changes (my call). Text and label colours stay as they are.
- The tooltip wording and its catalog keys, in the style of the item 15 arrow tooltip.
- Performance: one pass over tasks and links, an iterative (not recursive) float computation, and the cost per layout pass (the sets are computed at graph-build time, not per layout).

## Tests

- The mockup table: all 15 links' slack, the seven critical tasks, the eight critical links, task slack T03 1, T05 1, T09 3, T10 1. A regression case for the project-finish bound: T11 (with its SF link to T10) must come out critical, not slack 1.
- Types and lags: FS, SS, FF and SF with lag 0, positive and negative; a Friday-to-Monday FS link is tight; a Wednesday-to-Monday link has 2 working days of slack.
- A cycle in one facet cell leaves that cell as it is and does not affect another cell; a link to a task that is not drawn is ignored; an unlinked task is neither critical nor hatched and does not change the finish.
- Rendering: critical bars red with a halo, other bars muted, hatch after a non-critical bar, bold red critical arrows; light and dark; the hatch does not widen the plot or the axis; export (PNG and SVG) contains them.
- Option off, or Task ID or Predecessor unbound, or collapsed, or classic: byte-identical drawing to today (compare against the chart with no option).
- Persistence: XML round trip, an old file without the option loads, clone and equality, and the checkbox enabling rule.
- Tooltip lines and catalog keys; the colours settable from a script and reset by a fresh build.
- A live check on the saved example dashboard.

## Size

L (three to six weeks with tests, as the brief sized it): the calculation and its tests about a fifth, the drawing about half, the option with its UI and persistence about a fifth, the rest tooltips and the live check.

## Decisions

Settled with the author on 2026-12-11:
1. **Calendar:** a built-in Monday to Friday working week (not calendar days, not an author-supplied column). A holiday setting is a possible later addition.
2. **Style:** the reference picture's style: critical bars and arrows red, the rest muted, slack hatched, with a dashed halo on critical bars. Variant A: every other bar one muted blue-grey (status colours are replaced while the view is on).
3. **Colour:** red and muted blue-grey defaults, theme aware, reachable from a chart script, no dialog setting. A hue-free ink and an accent-outline design were considered and not chosen.
4. **Opt-in:** a saved "Show critical path" checkbox, off by default.
5. **Computation:** in the generator, once per chart build.

## Open points

1. **Legend.** Default: the bar colour legend is hidden while the view is on and no new entries are added. Alternative: add entries for critical task, critical link, other task and slack, as in the reference picture (a new kind of legend item: noticeably more work).
2. **Milestones.** Default: diamonds are not recoloured. Alternative: a diamond of a critical task is drawn red, as the reference picture's "critical milestone".
3. **Holidays and calendars.** Default: not in version 1. Alternative: a worksheet column or a chart option listing non-working dates.
4. **Violated links.** Default: clamped to slack 0, drawn like any link. Alternative: draw them differently (a dashed arrow or a warning mark).
5. **Viewer toggle.** Default: author-only option. Alternative: a toolbar or right-click action to switch the view on for the viewer without saving.
6. **Callout labels.** The reference picture's "CRITICAL PATH" and "0 FLOAT" callouts are not built (the tooltip and the legend carry that); add if wanted.
7. **Slack for a task without a successor.** Default: the working days from its End to the project finish (T10 gets 1). Alternative: show none.
