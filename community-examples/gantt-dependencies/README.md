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
