# Gantt task dependencies example

A small project plan (11 tasks, 15 links) that shows dependency arrows on a modern Gantt chart.
The arrows go from a task's bar to the bar of each task that depends on it.

Files:

- `tasks.csv`: one row per task: `id,name,start,end`.
- `links.csv`: one row per link: `predecessor_id,successor_id,type,lag`.

## Build the data

1. Create a new Data Worksheet. Use **Add > Upload File** to import `tasks.csv`, then do the same for
   `links.csv`. Each file becomes an embedded table. Keep **Detect Data Type** checked so that `start`
   and `end` are dates and `lag` is a number.
2. Join the two tables. Select both, choose **Join > Inner/Outer Join**, drag `tasks.id` onto
   `links.successor_id`, then click the join and pick the outer join that keeps **every row of
   `tasks`**. Tasks with no predecessor, such as T01, must stay in the result.
3. Keep the columns `id, name, start, end, predecessor_id, type, lag`. You can hide `successor_id`.
   The result has 16 rows: one per link, plus T01 with an empty predecessor.
4. Save the worksheet and create a dashboard on it.

## Bind the chart

Add a chart, set its type to **Gantt**, and turn on **Modern Visualization** in the dashboard
options. Then bind:

| Slot | Column |
|---|---|
| Y | `name` |
| Start | `start` |
| End | `end` |
| Task ID | `id` |
| Predecessor | `predecessor_id` |
| Link Type | `type` |
| Lag | `lag` |

Task ID, Predecessor, Link Type and Lag are listed after Baseline End in the binding pane.

## Packed predecessor lists

If your data has no links table, one Predecessor value can hold several links, separated by commas or
semicolons: `T02,T03,T04SS+2` means links from T02 and T03 (finish-to-start) and a start-to-start link
from T04 with a lag of 2 days. Each token is `id`, `idTYPE` or `idTYPE+n` / `idTYPE-n`. A type or lag
written in a token takes priority over the Link Type and Lag columns.

## Rules

- The arrows are opt-in: they are drawn only when both **Task ID** and **Predecessor** are bound.
  Link Type and Lag are optional.
- Link types are `FS` (finish-to-start, the default), `SS`, `FF` and `SF`, in any letter case. The
  type sets where an arrow leaves the predecessor and where it enters the successor.
- Lag is shown only in the arrow's tooltip. It never moves an arrow.
- An arrow is drawn only when both of its bars are drawn. A filter that removes a task also removes
  its arrows, and links between different facet cells (for example across an outer Y group) are not
  drawn.
- When the chart's Y levels are collapsed into summary bars, no arrows are drawn.
- Links do not change the bars: a task with several link rows is still one bar.
- Hover over an arrow to see the predecessor and successor names, the link type and the lag. Hover
  over a bar to highlight its arrows. Clicking an arrow does not select anything.
- **Show Summary Data** lists one row per bar, with each task's links packed into the Predecessor
  cell (for example `T02,T03`).

## Critical path

Check **Show Critical Path** in the binding pane, below Baseline, to turn the chart into a
critical-path view. The checkbox is enabled only when **Task ID** and **Predecessor** are bound.

- Tasks with no slack are drawn in red with a dashed red halo, and the links between them are drawn
  bold in red. In this example the critical tasks are T01, T02, T04, T06, T07, T08 and T11.
- Every other bar is drawn in one muted blue-grey. A task with slack gets a hatched extension after
  its bar, as long as the working days it could slip (T03, T05 and T10 one day, T09 three days).
- The names of the critical tasks on the axis are drawn in red.
- The tooltip of a bar or an arrow adds `Critical path: Yes` or `Slack: N working days`. The
  tooltip of a grey arrow shows the total slack, the link's own slack plus the successor's slack.
- Slack is counted in working days, Monday to Friday. Holidays are not taken into account.
- The calculation reads the dates in the data. It never moves a bar.
- While the view is on, the bar colours, including any status colours from the Color field, are
  replaced, and the colour legend is hidden. Turn the option off to get them back.
- Only the tasks that have links take part. Each facet cell is calculated on its own, and nothing
  is highlighted if the links contain a cycle or when the Y levels are collapsed into summary bars.
- A task whose Start or End is not a date value (a plain number or text) is left out of the
  calculation.
- The view is not applied while the chart is brushed.
- The lag in an arrow's tooltip is shown as written, but the calculation rounds it to whole
  working days (1.5 counts as 2).
