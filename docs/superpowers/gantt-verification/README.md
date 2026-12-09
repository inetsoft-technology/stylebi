# Gantt changes: build, test and live verification (2026-12-01)

> Screenshots and the probe log referenced below (`scenarios/`, `tasks/`, `findings/`, `newhead-live/`) were not committed; the paths name where they were produced. The ColorLegendItemShapeTest failure mentioned below was a stale local file and does not apply to the rebased branch (all Gantt suites pass on epic-74519 07a1f7b788).

## Build and tests
- core installed with `-DskipTests` (main + test sources compile); web built with `npm run build`; server via
  `mvnw spring-boot:run -pl server -o` (home: server/target/server/config), http://localhost:8080/sree/.
- Java: 137 targeted tests, 136 pass. The failing one, `ColorLegendItemShapeTest`, is a stale untracked file from the
  legend PR (`ColorLegendItem.getSymbolShape()` does not exist), not part of this work.
- Web specs: `vs-chart-editor.service.spec.ts` 13/13 (9 new), `axis-line-pane-gantt.spec.ts` 6/6.

## IMPORTANT: how to compare builds on this server
`spring-boot:run -pl server` puts `core/target/classes`, `web/target/generated-resources/*` and `server/target/classes`
AHEAD of the jars in Q:/m on the classpath. Swapping `inetsoft-core-*.jar` in Q:/m changes nothing. To run the original
code, swap the `core/target/classes` directory (done in `scenarios/before`; the Task 3 probe proves which code served).

## Data and dashboards (My Dashboards unless noted)
- `data/gv_*.csv` -> worksheet `gv_data` (repository).
- `zz_gv_dups`, `zz_gv_zero_b`, `zz_gv_labels`, `zz_gv_parent`: one Gantt chart each; `zz_m_four`: all four on one
  dashboard; `zz_gantt_verify_light` and `zz_gantt_verify_*`: modernized copies of existing dashboards.

## Verified live: original code (`scenarios/before/`) vs new (`scenarios/after/`), viewer, modern look
| Scenario | Original | New |
|---|---|---|
| zz_gv_dups (3 identical rows for Gamma) | overlapping stacked bars, every label drawn twice, extra "Start Date" legend entry | one bar, one label per diamond, single "Milestone Date" legend entry |
| zz_gv_zero_b (Start = End) | Checkpoint and Freeze draw nothing | thin ticks; Release (milestone-only) is a diamond |
| zz_gv_labels (milestones 1 to 3 days apart) | three stacked bars, labels overprinted | one bar, labels above, staggered, colliding ones hidden |
| zz_gv_parent (milestone row under a parent) | bars thin and off the diamonds' line | diamonds centered on the bars |
| zz_gantt_verify_light (Color = Task) | text on the bars, "Measures" legend block | no bar text, single milestone legend entry |
`scenarios/probe-results.txt`: dropping the date dimension `Start Date` on the Start slot: original = ignored (no notice,
slot stays empty); new = "Start Date was converted to a date measure for Gantt." and the slot binds (Task 3).

## Other live checks
- Task 7 (`tasks/t7-*`): By Value (Asc) on Start Date orders earliest Start first, Desc reverses it, None keeps data order.
- Task 6 (`tasks/t6-*`): Gantt time axis, Line tab: Minimum/Maximum date pickers and Major Increment; Alias, ignore-null
  and truncate hidden; an author Maximum on the last milestone date keeps the diamond whole.
- Front-end gap found and fixed during testing: the portal refused any dimension on the Gantt Start/End/Milestone slots, so
  Task 3's server conversion was unreachable from the UI (`vs-chart-editor.service.ts`).

## Open items
- Faceted Gantt (`Month(Date Range)` on X) loses the last rows' bars; identical on the original code (pre-existing).
- An earlier 4-chart Save As corruption was my unverified automation, not a product bug (a verified rebuild saves intact).
- `scenarios/*-FAILED/*editor*` and the early `composer/` images are working screenshots from the automation.

## Re-verification on latest epic-74519 (07a1f7b788) + faceted fix

- Core Gantt/facet/coord/legend/binding suites, 7 tagged Gantt dialog tests and 19 Angular specs pass in the worktree.
- Live (worktree server): `scenarios/newhead/` (all six dashboards), `findings/faceted-newhead.png` (all 7 rows draw), `newhead-live/tasks/` (axis min/max, sort by Start, string-dimension drop).
- Milestone diamonds are now orange-red instead of blue: upstream fad28e12e6 (second palette colour) and ee571a4c81 (opaque swatches), not this branch.
- Not re-run live: date-dimension drop (t3-2).

## Progress (item 12), 2026-12-07

Built: an optional Progress slot on the modern Gantt. When a numeric Progress field is bound, each task bar is drawn with a filled portion proportional to the value (clamped to 0..1), with the Progress value available in the bar tooltip. A Gantt without Progress is unchanged.

Units (user decision 2026-12-07): Progress is always read as a fraction 0 to 1 (0.4 = 40%), clamped; a field stored as 0 to 100 needs a worksheet column that divides by 100. The first draft's percent-format rule was removed because no UI sets the format.

Live check (worktree server), all passed under the EARLIER percent-format rule; the new always-0..1 reading was covered by unit tests (51 core, 3 web) and NOT re-run live: the slot and fills for 0, 40, 100, 150, blank and -5 (taken under the earlier rule), the milestone case, the axis minimum at the true-date boundary, tooltips, hover/dim/fade, PNG export, classic has no slot, selection list filtering.

Commands run (from `Q:/src/stylebi-wt-progress`, branch gantt-progress-spec):

- Java: `./mvnw -o test -pl core -Dtest='Gantt*,ModernGantt*,ModernMark*,ChartDndHandler*,VSChartBindingHandler*,ChangeChart*,ClassicChart*,PlotArea*,ChartToolTip*,FunnelStageStepRenderTest,ColorLegend*' -Dmaven.repo.local=Q:/m` : Tests run: 407, Failures: 0, Errors: 0, Skipped: 0, BUILD SUCCESS.
- Web (from `web/`): `npx ng test portal --include='**/binding/**/*.spec.ts' --watch=false` : 47 test files passed, 348 tests passed, 0 failed. (An `AssertionError: expected '' to deeply equal '3'` is printed to stderr from calc-group-option.component.spec.ts but the run reports all tests passing.)

New tests and specs:

- GanttProgressBindingTest, GanttProgressElementTest, GanttProgressRenderTest, GanttProgressTooltipTest
- new cases in ChartDndHandlerGanttDropTest
- vs-chart-editor.service.spec.ts, chart-high-low-pane-gantt.spec.ts, change-chart-ref-event.spec.ts

Not run:

- Live check, not run: chart-to-chart brushing, milestone labels with Progress, a visual PDF check, SVG export, faceted Gantt, dark theme.
- The Gallery e2e suite (ProjectManagement must still match base).
- Brushed charts with Progress.
- fr/ja/zh translations (English placeholders only).

## Baseline vs actual (item 13), 2026-12-08

Built: optional Baseline Start and Baseline End slots (date measures, modern Gantt only) plus a Baseline color control (Fixed, default gray #999999, or "Same as bar, muted"). Each task draws a thin strip under its bar, in the free space below it; a baseline-only row draws just the strip. Design: `docs/superpowers/specs/2026-12-08-gantt-baseline-design.md`.

Live check (worktree server on 8080, Chromium via Playwright), data `data/gv_base.csv` -> worksheet `gv_base` (Design, Build with a baseline and Progress; Test with a blank baseline; Plan only = baseline-only row; Ship = Start = End milestone with a zero-length baseline). Dashboards zz_baseline_a (Fixed), zz_baseline_b (Color = Task, "Same as bar, muted"), zz_baseline_c (default small size).

| Scenario | Result |
|---|---|
| Binding: Baseline Start/End slots and mode select in the editor, date dimension dropped on a slot | slots bind, "Baseline End was converted to a date measure for Gantt." shown |
| Reference layout, Fixed | strips under Design (Jan 5 to 12) and Build (Jan 12 to 30), none for Test, strip-only row for Plan only, 2 px tick for the zero-length baseline on Ship, Progress fill kept on the bars |
| "Same as bar, muted" with Color = Task | strips take the bar's muted tint; Plan only and the Ship tick stay Fixed gray, as specified |
| Hover | tooltip "Baseline: 2026-01-05 to 2026-01-12" appended after Progress on a bar or its strip; strip-only row and the tick show a Task + Baseline tooltip; the other rows dim |
| PNG export | strips present, both color modes |
| PDF export | strip fills present in the content stream (muted tints); not looked at in a PDF viewer |
| Small chart (240 px high, 5 lanes) | strips hidden because they do not fit, bars unchanged; hovering where a strip would be shows no tooltip |

Tuning: constants left as designed (30% of the bar, 3 to 8 px, 2 px gap, gray #999999); the muted tint on a light bar is faint but visible.

Not run live: dark theme, faceted and brushed charts, SVG export, a size frame that fills the lane, selection outline on a strip, a Gantt with no baseline against the previous build (covered by the unit suites). The Gallery e2e suite is left to the user.
