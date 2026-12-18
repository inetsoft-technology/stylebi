# Chart legend: a "Dot" symbol shape for colour legends

- Date: 2026-12-18
- Feature: #84612, child of #84493 (Phase 2 of the chart rich title, #83691; epic 74519). A follow-up of the legend
  run, #84494 (PR stylebi#9879).
- Branch: community `feature-84612`, off `origin/epic-74519` (`c6392ad1b7`). One PR into `epic-74519`.
- Builds on: `2026-12-17-chart-rich-title-p2-legend-key-design.md` (§2 K2, K6; §3; §4.2 swatches), owner D3 b of
  2026-12-18 (option 1 of the limits review: a legend option, not a title swatch style) and the 12-09 ruling (glyph
  changes are chart-legend options).

## 1. Intent

Five survey cards (08 Ticket Volume, SLA, Calls, Resolution; 17 c6 Reaction Mix) draw their series key with round
dots. The chart's legend can't draw a dot: Round Symbol Corner tops out at a corner radius of 0.3 of the size. So the
title's legend run, which draws every swatch with the legend's own code (K6), can't draw one either. This item gives
the colour legend a Dot shape. The legend run follows it with no rich-title code.

## 2. Decisions (owner, 2026-12-18)

| # | Question | Owner's answer |
|---|---|---|
| Q1 | The control | A: a "Shape" select replaces the Round Symbol Corner check box: Square / Rounded / Dot on colour legends, Square / Rounded on size and texture legends |
| Q2 | Which legends offer Dot | colour legends only (by category or by measure) |
| Q3 | Swatches that are not a filled square | Dot changes only the filled colour square; lines, shape markers and the Gantt milestone diamond stay |

## 3. Goals, non-goals, anti-goals

**Goals**
- On a modern chart, an author sets a colour legend's Shape to Dot. The legend's colour swatches draw as circles, and
  so do the title's legend run swatches, in the browser and in every export.
- Square and Rounded are today's check box, renamed. They save what they save today.

**Non-goals**
- A line with a dot in the middle (K2), "Match the marks", or a swatch style on the run only (D3 options 2 and 3).
- Dot on size or texture legends (Q2); on merged shape or line legends, or the Gantt milestone entry (Q3).
- Changing any default glyph: no chart draws a dot unless its author picks Dot.
- Reaching a hidden legend's Shape without showing it. Legend Properties needs a shown legend, as it does for Symbol
  Size. #84623 adds the Shape select to the Rich Title legend-run pane, built on these fields after this item merges.
- Swatch size: unchanged (owner D1 b, 0.75 em × Symbol Size / 12 in the title).

**Anti-goals** (Phase 1 §2, binding)
- A chart without Dot changes in any byte: XML, client model JSON, legend pixels, export output.
- A classic chart changes in any way (no control; Dot never draws there).
- The title's swatch differs from the legend's swatch for the same series.
- The legend's or the title's layout or height changes: a dot sits in the square's box.

## 4. Design

### 4.1 Model and XML

- `LegendDescriptor.symbolDot` (boolean, default false), beside `symbolRoundCorners`. `equals` covers it, and `clone`
  copies it (shallow clone).
- XML: the attribute `symbolDot="true"` is written **only when true**. On parse an absent attribute reads false. So no
  saved chart without Dot gains a byte. (`symbolRoundCorners` stays as it is: written always.)
- The multi-legend wrapper in `LegendDescriptor` and `AllLegendDescriptor` broadcast it as they do round corners.

### 4.2 Graph spec and painting

- `LegendSpec.symbolDot` (default false), in `equals` and `hashCode`.
- `GraphGenerator.setLegendProperties` sets it through `VSChartChromeDefaults.resolveSymbolDot(value, ctx)`, which is
  `ctx.modern && value` (as `resolveSymbolRoundCorners`). The composite guide frame's spec copies it beside
  `symbolRoundCorners` (~2027).
- `ColorLegendItem.paintSymbol` is the only painter that reads it. With no milestone marker and Dot set, the swatch is an
  `Ellipse2D` in the same `size x size` box, drawn with antialiasing. The near-white border follows the circle.
  `createSymbolRect`, `SizeLegendItem`, `TextureLegendItem`, `ShapeLegendItem` and `LineLegendItem` are untouched.
- The circle fills the box (diameter = Symbol Size), as the rounded square fills it today. Item sizes, gaps and the
  legend's layout don't change.

### 4.3 The title's legend run follows with no change

`ChartKeyTable.of` builds the items with `Legend.createLegend`. A colour frame gives `ColorLegendItem`s that read the
same frame's `LegendSpec`. `LegendKeySwatch` paints them through `paintKeySymbol` → `paintSymbol`, for the Java
painter and for the SVG sent to the browser. No rich-title file changes. A test proves it (§5), and so does the live
check (§6).

### 4.4 Dialog (Legend Properties, Symbol group)

- `LegendFormatGeneralPaneModel` (Java and TS) keeps `symbolRoundCorners` and `symbolRoundCornersVisible`; the latter
  now means "the Shape select shows" (modern; colour by dimension, size, texture, as today). It adds `symbolDot` and
  `symbolDotVisible` (modern, colour, dimension).
- The pane's check box becomes a `custom-select` labelled "Shape" (existing key) beside Symbol Size, with Square and
  Rounded (new keys), plus Dot (existing key in all five catalogs) when `symbolDotVisible`.
  - Shown value: Dot if `symbolDotVisible && symbolDot`, else Rounded if `symbolRoundCorners`, else Square.
  - Picking Square or Rounded sets `symbolRoundCorners` and clears `symbolDot`. Picking Dot sets `symbolDot` and leaves
    `symbolRoundCorners` as it is.
- `updateLegendFormatDialogModel` writes `symbolDot` to the edited legend only, as it writes round corners.
- Shared helpers, so the Rich Title legend-run pane (#84623) can show the same select without copying the rules:
  - Java: `LegendFormatDialogModel.isSymbolShapeVisible(aestheticType, dimension, ctx)` and
    `isSymbolDotVisible(aestheticType, dimension, ctx)` (static, pure functions of their arguments with no
    `LegendArea` needed, since the run pane decides for legends that may not be drawn), used by the constructor;
  - TS: `graph/dialog/legend-symbol-shape.ts` exports the `LegendSymbolShape` type, `getLegendSymbolShape(model)`,
    `setLegendSymbolShape(model, shape)` and `legendSymbolShapeOptions(dotVisible)`. They work on any object with
    `symbolRoundCorners`, `symbolDot` and `symbolDotVisible`. The Legend Properties pane uses them.
- Two new catalog keys (`Square`, `Rounded`), in the five catalogs.

### 4.5 Script

`LegendScriptable` gets `symbolDot` (`isSymbolDot`/`setSymbolDot`), the twin of `symbolRoundCorners`, so a script
that sets one can set the other. It does nothing on a classic chart, like round corners.

### 4.6 Everything else stays

Legend hit regions and selection boxes (the box is unchanged), the "Hide legend" offer, `RichTitleLayout` and its
stand-in rule (H1), speech, the flattened text, and the Gantt milestone swatch. The wizard's chart sync
(`SyncChartHandler`) and the format painter copy no symbol settings today (no Symbol Size or round corners), and Dot
does the same. No browser code draws legend swatches, and no exporter builds a native chart legend.

## 5. Tests

- Painter: with Dot, a `ColorLegendItem` fills an ellipse in its box (shape captured, plus a pixel check of corners
  versus the centre). It draws today's square when the flag is off, and the milestone marker when there is one. Size
  and texture items ignore the flag.
- Title follows: a `ChartKeyTable` built from a graph whose colour frame's spec has Dot gives swatches whose SVG draws
  a circle (or ellipse) and no rectangle; without Dot, the SVG is unchanged.
- Descriptor: a round trip with Dot; without Dot, `writeXML` has no `symbolDot`, and its output equals today's;
  `equals` tells the two apart; the multi-legend and `AllLegendDescriptor` broadcast.
- Graph wiring: `resolveSymbolDot` is modern only. `setLegendProperties` and the composite guide spec carry the flag.
- Dialog model: `symbolDotVisible` only for a modern colour dimension legend; the update writes the edited legend only.
- Script: the `symbolDot` property routes to the descriptor and broadcasts across `AllLegendDescriptor`.
- Portal: the pane's select offers three options with Dot visible and two without, shows the right value for each
  combination of the two flags, and maps a pick back to the two flags.
- Regression: `Legend*Test` and the legend run's classes (handoff §6).

## 6. Verification (live, private server :18393)

- Copies of `Rich Title Demo/08 ...` and a 17 chart in a folder of my own; set Dot on their colour legends.
- The chart's legend and the title's legend both draw circles at Symbol Size 12, 15 and 50 (the title clamps), in the
  viewer and in PNG, PDF, Excel, PowerPoint and HTML exports.
- A classic chart's Legend Properties shows no Shape select; a size or texture legend shows Square and Rounded only.
- A chart without Dot keeps its saved XML bytes after a save.
