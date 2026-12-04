# Gantt color legend shows the milestone symbol (short design)

## Intent
In a Gantt chart the status field is bound to Color and the milestone is drawn as a diamond.
The color legend shows a rectangle per status. It should show the milestone's shape so the
legend matches the marks.

## Goals
- Gantt color legend entries draw the milestone shape (e.g. diamond) in the status color.
- Symbol size (`LegendSpec.getSymbolSize()`) still applies.

## Non-goals / anti-goals
- No change to color legends of any other chart type (scatter/point, bar, ...).
- No change to shape legends, size legends, texture legends, or the `LegendItem` base class.
- Color and Shape bound to the same field, or to different fields: unchanged (user said leave as is).
- Must not change a Gantt chart with no milestone: it keeps the rectangle.

## Constraints
- A Gantt is two elements: `IntervalElement` (bars) and a `PointElement` tagged with
  `PointElement.HINT_GANTT_MILESTONE` (`GraphGenerator.java:~3926`). The color legend's owner element
  is the bar element, so the legend must look at the milestone element via the graph.
- Rounded-corners option does not apply to a non-rectangular shape.

## Approaches considered
- A: color legend looks up any fixed shape on an element sharing its color frame. General, but changes
  every default point/scatter color legend from squares to circles.
- B: shape support in the `LegendItem` base class (all item types). Most invasive, unclear value.
- **C (chosen by user): Gantt only**, keyed off the existing milestone hint. Least invasive.

## Design
1. `ColorLegend.createLegendItem`: find the element in the graph carrying
   `HINT_GANTT_MILESTONE = "true"` and sharing this legend's color frame (the milestone point uses
   the same status color). If its shape frame is a `StaticShapeFrame` with no field and a non-null
   shape, pass that `GShape` to the item.
2. `ColorLegendItem`: new optional `GShape symbolShape` (constructor overload; existing constructor
   unchanged). In `paintSymbol`, if set, paint it with `symbolShape.paint(g2, x + 2, y + 1,
   size - 2, size - 2)` using the item color (same geometry as `ShapeLegendItem`); else existing
   rectangle path.
3. Milestone with a field-bound / categorical shape frame: fall back to the rectangle (no single
   shape per status).

## Left to the builder
- Exact way to detect "shares this color frame" (reuse `elem.getSharedColorFrame` / share id as in
  `Legend.getElementColor`).
- Image shapes: reuse the `ImageShape` branch from `ShapeLegendItem` if trivial; otherwise out of scope.
- No tests/builds run per user preference; user builds at the end. Nothing is committed.
