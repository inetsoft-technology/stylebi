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
