# Chart rich title, Phase 2 item 1: the legend key in the title

- Date: 2026-12-17
- Feature: #84494, child of #84493 (Phase 2 of the chart rich title, #83691; epic 74519).
- Branch: community `feature-84494`, off a fresh `origin/epic-74519` (the fix wave, PR stylebi#9832, merged as
  `ebed3d1230`). One PR into `epic-74519` (owner, P2).
- Decisions log: `E:/Temp/rich-title-p2-legend-2026-12-17/notes.md` (owner's words first).
- Builds on: the Phase 1 master design `docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md`
  (D1-D21, N1-N18), the slice designs (s3 symbols and badges, s5 fit, s6 series colours, info symbols and speech), and
  the fix wave `2026-12-17-chart-rich-title-p2-fix-wave-design.md` (Space before, rules C and E, the composer strip).

## 1. Intent

About 58 chart cards in 10 of the 15 survey mockups (2026-12-09) put the chart's series key in the header: one swatch
in the series colour plus the series name in muted text per entry, 2-6 entries, about 12-30 px apart. Every build
dropped it from the header: the chart legend went to the top (a row under the lane, aligned with the plot, not the
title), to the right, or into hand-placed fixed-colour Texts that don't follow the palette or the data.

This item adds a **key run** to the rich title: one run that shows the chart's colour legend as the built plot has it,
in the title's grid, so an author can put the key at the end of the title line, at the end of the subtitle line or on
its own row, and then hide the chart's own legend.

## 2. Decisions (owner, 2026-12-17)

| # | Question | Owner's answer |
|---|---|---|
| L0 | Does the KPI-card note cover the legend itself? | "legend in title is chart only" |
| L1 | (A) a legend placement in the lane, (B) a key run, or a hybrid | "hybrid": a key run whose entries come from the chart's legend |
| K1 | A key that doesn't fit its cell | "1": one line; entries that don't fit give way to "+N more"; the title height never waits for the plot |
| K2 | Swatches in v1 | "3": everything the legend draws: squares, line styles (solid, dashed), marker shapes |
| K3 | An end-column key and the title don't both fit | "a": the key gives way first, down to its first entry + "+N more"; only then is the title cut |
| K4 | The hover strip over a key at the end of row 1 | "a": leave it, as ruled for values on 12-14 (D13) |
| K5 | Claude's played-back calls (§4.10) | "looks correct" |
| K6 | How entries and swatches are built | "1": the legend built off-screen from the plot's frames; swatches drawn by the legend's own code |
| H1 | A key with nothing to show, and the height decisions beside a key (builder check) | "1, a": a key always keeps its one line, empty when there is nothing to show; every height decision treats a key as a fixed stand-in (§4.4) |
| H2 | Cell alignment for survey 15's centred keys (builder check) | "leave cell alignment": out of this item |

Earlier rulings this item reopens: on 2026-12-09 (survey Q1) and 2026-12-12 (s6 Q2/Q3) the owner ruled a legend in
the title "a chart-legend option, outside this feature"; Phase 1 D3 says "No key run and no swatch symbol". Both are
superseded for this item by L1. The legend itself gets no new position.

## 3. Goals, non-goals, anti-goals

**Goals**
- A key run in a rich title: one run = the whole key. Any cell, so the grid gives the survey's main placements: its
  own row, left-aligned (about 42 of 58 cards), and the end column of the title line (about 10) or the subtitle line
  (2).
- Entries follow the chart's colour legend exactly: its order, labels (aliases, translation, number format), items it
  hides one by one, the max count. They follow the data, filters, palette and colour-mapping changes. They come also
  when the chart's own legend is hidden.
- Swatches look exactly like the legend's: rounded or square colour swatches, solid or dashed lines, marker shapes
  (including image shapes), in the browser and in every export.
- The screen and every export show the same key, the same entries and the same "+N more" (N7).
- The key never changes the title's height from the data: the chart is laid out once (K1).

**Non-goals**
- Clicking an entry (brush, filter, highlight, exclude). Display only in v1; forwarding clicks to the legend can come
  later.
- A new legend position (shape A), the legend in plain titles, the key on classic charts (N1).
- Wrapping the key to a second line; a tooltip on "+N more".
- Shape, line or size legends on a field other than the colour field; colour gradients (they have no entries); a line
  with a marker in the middle (the chart's legend doesn't draw it: survey 15 C1 and "Net growth" get a line or a
  square).
- Counts in labels ("Risers (17)") beyond what a legend alias already says; a key aligned to the plot's left edge
  (survey 11).
- Cell alignment (H2): a cell's own vertical or horizontal alignment. So survey 15's own-row keys centred under a
  left-aligned title (3 cards) and its end-column key centred across both rows (1 card) are not reachable: a cell
  spanning two rows sits at the top (`RichTitleLayout.layoutRows` shifts only single-row cells) and a spanning cell
  takes its first column's alignment (`RichTitleLayout.layout`). A later small item, with the survey's other
  cell-alignment gap (02's chips).
- KPI card mode (L0: chart only); the Phase 2 items 2-6.

**Anti-goals** (Phase 1 §2, binding)
- A chart without a rich title changes in any byte (XML, client model JSON, export output); a classic chart changes in
  any way. A rich title without a key changes in any byte either (it gets no new attribute and no new work).
- The screen and an export show different entries, a different "+N more" or a different cut.
- A key swatch differs from the legend's swatch for the same series.
- The title height changes when the data or the plot changes (a second plot build).
- Editing the title changes the chart's layout as a side effect (D19: the legend is hidden only by the author).
- Meaning rests on colour alone (each entry has its name; the dash or marker tells same-colour series apart).
- A shared piece is built so that it only works on a chart when nothing chart-specific required that (Phase 2 §5).

## 4. Design

### 4.1 Model and XML (host-neutral, `inetsoft.uql.viewsheet.internal.richtitle`)

- **`KeyRun extends TitleRun`**, a fourth run kind. `RunKind.KEY`.
- Fields it uses from `TitleRun`: `id`, `font`, `foreground` (the label colour), `breakBefore`. It has no value,
  format, missing text, driver, highlight group, polarity, Hide when missing or Shrink when narrow; `foreground` cannot
  be a series colour (the dialog offers a tone or a fixed colour; Muted, the default, is shown selected when the run has no colour of its own). Default foreground: the `muted` tone (N3).
- XML: element `key` with the common attributes only (`id`, `font`, `fg`, `breakBefore`); nothing else is written.
  `TitleRun.parse` gains `case "key"`. A server without this change drops the element on load (unknown tag) and so on
  re-save; accepted while the epic is unreleased (P3). Titles without a key write exactly what they write today.
- `equals`/`hashCode`/`clone` as the other kinds.
- `RichTitle.hasKey()` (any key run), next to `hasSeries()`.
- At most one key run per title is a dialog cap (§4.8); load and script are not capped (D15 style). With two key runs
  each shows the whole key.

### 4.2 Entries: the legend built off-screen (chart side)

When the plot is built, at the points where `ChartSeriesTable.record` runs today (`VGraphPair` after `plotAndLayout`,
`VSChartAreasService.createModel`, `AbstractVSExporter` before `resolveRichTitle`, `VsToReportConverter.getVGraph`),
the chart also records the key's entries, when the active rich title has a key. The gate widens from
`title.hasSeries()` to `hasSeries() || hasKey()`; the identity check on the `EGraph` stays (one record per plot build).

How the entries are made:
- **Which frames.** The frames the chart's colour legend shows, chosen the way `EGraph.getVisualFrames()` and
  `LegendGroup` choose them, but as if the author had not hidden a legend: a legend hidden by the author (D19's "Hide
  legend", the chart menu's Hide Legend, `LegendDescriptor` visibility in normal and max mode, `NO_LEGEND`) still
  supplies its entries. This covers a shape, line or texture legend the colours are merged into (owner, 2026-12-30):
  hiding it keeps the key's lines, markers or patterns. So a chart whose merged shape or line legend alone is hidden
  draws a plain colour legend while the key keeps the lines the plot draws (Claude's call, 2026-12-30). Every hide the
  engine makes itself stays (Claude's call, from the builder check): sparkline, donut-total and Gantt critical-path
  colours, the line/point "show points" and contour duplicates, scatter-matrix measure colours, date-comparison change
  measures (`GraphGenerator` ~1998 and ~2040, `SeparateGraphGenerator` ~669, `ChartDcProcessor` ~1002). Today both kinds
  of hide end as one `LegendSpec`/frame visibility flag, so the chart engine must keep the author's hide apart from its
  own (an additive flag set where `GraphGenerator.processColorLegend` and `processShapeLegend` apply the descriptor); no
  drawn output may change. Where a colour frame is merged into a shape or line legend on the same field
  (`getVisualFrames` drops the colour frame when a categorical shape, line or texture frame shares its id), that merged
  legend is the key's source and its swatch is that legend's (a coloured marker, a coloured line). Size legends, colour
  gradients (`LinearColorFrame`) and shape or line legends on other fields are not part of the key. A multi-style
  chart's several colour legends give one row, in the legends' order (`EGraph.createComparator`). `LegendEntryCount` is
  the precedent for "the legends' frames, de-duplicated as `LegendGroup` does".
- **Items.** For each source frame, `Legend.createLegend(frame, graph)` builds the legend's items with its own code:
  labels with aliases (`LegendSpec` text frame), `Tool.localize`, the number step format, `graph.legend.maxcount`,
  per-item visibility, the item's symbol colour and alpha. Each entry takes `LegendItem.getLabel()` (the label the
  legend prints) and the item itself as its swatch painter.
- **Order.** The order a one-row modern legend shows them: `Legend` reverses stacked categorical items in some layouts
  (`isReversed`, `getNaturalRows` with `isLegendInMarkOrder`). The key reads left to right like a single top-legend
  row of the same chart.
- **Swatches.** Each entry records a `KeySwatch`: its width and height at a given size, a Java painter
  (`paint(Graphics2D, x, y, size)`, which scales the graphics and calls the item's `paintSymbol`) and an SVG string
  made once at record time by painting the same item into `SVGSupport.createSVGGraphics()` (as legend tiles reach the
  browser today, `VGraphPair.getLegendGraphic`). A colour swatch is square (the item's symbol size, scaled); a line
  swatch keeps the legend's 30:12 line-to-symbol ratio (`LINESYMBOL_WIDTH` 30 at symbol size 12). The swatch's
  height is the key's base size (0.75 em) scaled by the drawing legend's Symbol Size over the default 12, clamped to
  the key's line (owner D1, 2026-12-18). A colour swatch scales with the Symbol Size of the legend that draws it (a
  merged shape, line or texture legend's own); a line swatch keeps its default size at any Symbol Size, as the
  legend's line does.
- **Cap.** At most 30 entries get labels and swatches; any more count toward "+N more" and are named in the speech as
  "and N more" (a key can't show 30 entries on one line; the legend's own cap is 500).
- The record is runtime-only and transient on `ChartVSAssemblyInfo`, like `seriesColors`. It can live in
  `ChartSeriesTable` or beside it (builder). It never holds the `EGraph` strongly.
- If building it fails, the key shows no entries and the chart still draws (log, as `record` does for colours).

The dialog preview builds the entries fresh from its own plot, as `RichTitleDialogService.preview0` builds a fresh
`ChartSeriesTable` today.

### 4.3 The host seam (L0, Phase 2 §5)

In `richtitle`, next to `SeriesColors`: an interface the host supplies, for example
`KeyEntries { List<KeyEntry> entries(); int total(); int entryGap(); }` with `KeyEntry(String label, KeySwatch
swatch)`, and `KeyEntries.NONE`. `KeySwatch` is an interface in the same package (java.awt only). The model, layout,
fit, painter, text and speech use only these; the chart implements them from the legend (§4.2) and supplies its
modern legend item gap for the chart's density (`VSChartChromeDefaults.legendItemGap`). A Text card would supply
`NONE` (L0: the product offers the key on charts only; nothing chart-side is pulled into the shared package).

### 4.4 Height: the key never waits for the plot (K1, F5 rule)

- The F5 rule holds: `RichTitleResolver.content()` (the title-height path, called many times per layout and before
  the plot is built) only reads the recorded entries; it never builds a legend.
- A key is one line tall: the larger of its label font's line height and its swatch height, both from the run's font.
  That height never depends on the entries.
- **The stand-in rule (H1).** Every layout decision that can change the title's height treats a key as a fixed
  stand-in: one line tall and as wide as its swatch plus eight "0" characters in its font, whether it has 0 or 30
  entries. Today those decisions are the "Hide when narrow" drops (`RichTitleLayout.pass`, `need > width`, including
  the max-mode lead rows) and the 2-line wrap; any later one follows the same rule. The real entries only fill the room
  the decided layout leaves (§4.5).
- **A key with nothing to show keeps its line (H1)**, empty: before the first plot, after a filter empties it, on a
  chart with no colour legend. This replaces the earlier call "a chart with no colour legend: the key takes no space"
  (the owner chose this over collapsing like the legend, which costs a second plot build whenever a chart switches
  between entries and none, and over guessing from the binding, which script-made graphs such as 12/14/18 defeat). The
  dialog says why the title's legend is empty (§4.8). For contrast, the chart's own legend collapses for free because it is sized
  inside the plot's layout (`VGraph.layout0`), at the same moment as the plot.
- Before the first record (first open, after a restart or failover), the key lays out with no entries but at its full
  line height, so the height computed before the plot equals the height after it, and `ViewsheetSandbox.getVGraphPair`
  does not rebuild the pair (it rebuilds when `VSUtil.getContentSize` changes, ~8507-8513).
- The browser gets the entries on the first open from the chart-areas reply: `VSChartAreasService.createModel`
  records, then rebuilds `VSChartModel`, whose `richTitle` and `richTitleSpoken` then carry the key. Exports record
  before resolving the title. So nothing draws an empty key that has entries.

### 4.5 Layout and fit (`RichTitleLayout`, `RichTitleFit`)

- **One segment per key.** Entries are laid out left to right: swatch, the legend's own gap after its symbol (5 px,
  owner D1, 2026-12-18; an entry without a swatch keeps 0.3 em), label, then the host's entry gap before the next
  entry. The swatch is vertically centred on the label's cap height unless clamped to the line (a swatch taller than
  the key's line stays centred and the line height is unchanged),
  like a dot symbol. Labels use the run's font and colour; swatches keep the series' own colours (s6 D2: series colours
  stay as the legend shows them on dark charts).
- **Gaps to neighbours.** A key takes the badge's automatic gap (`badgeSetOff`, 0.75 em) on either side; Space before
  does not apply.
- **"+N more"** (one new catalog key, five catalogs): drawn in the label's font and colour, one entry gap after the last
  shown entry; N counts the entries not shown (including those beyond the 30 cap).
- **Fit inside the key** (K1): when the key is wider than the room it gets, its last entries give way to "+N more" one
  at a time. Floor: the first entry + "+N more". Below the floor the first entry's label is cut with "…" (the s5 cut,
  at least one character), then the browser clips (N7). An entry is never cut while a later entry shows.
- **Fit with neighbours** (K3, changes D5 for a key only). When a row is too wide:
  1. "Hide when narrow" cells drop, as today, but decided with every key at its stand-in width (H1). So a key wider
     than its stand-in gives way to "+N more" before such a cell drops, and a key narrower than its stand-in can push
     out a cell that would have fitted beside it (both accepted with H1);
  2. then every key in the row gives way, entry by entry, down to its floor; a key in an auto or end column is the one
     exception to D5's "auto and end columns never shrink" (since changed: an auto or end cell now ends at the title's
     end, see D5 in the phase 1 design);
  3. then today's order resumes unchanged (the fill column's last label is cut; rules C and E; value runs shrink, go
     compact; marks drop).
  Inside a cell's line, a key sharing the line with text runs gives way in step 2, before any label is cut or any value
  run shrinks.
- **No wrap inside a key.** A key never splits across lines; a cell's wrap break may fall before a key (the key moves
  to line 2 whole), never inside it.
- **Wrap decisions next to a key** (K5, H1): a cell with "wrap, up to 2 lines" decides whether to wrap with every key
  in its row (and in its own line) at its stand-in width. So the row's line count, and the title's height, never
  depend on the entries. 07 "Revenue Mix" still wraps beside its key.
- **Height and boxes**: a hugging cell box covers the key's line like any line (s5).

### 4.6 Drawing

- **Java** (`RichTitlePainter`, every export and print): per entry, `KeySwatch.paint` at the laid-out box, then the
  label through `Common.drawString`; then "+N more". The PDF title stays an opaque image (`drawOpaquePdfImage`, #84149
  workaround) and the swatch's own alpha is painted onto that image.
- **Browser** (`vs-rich-title`): a new `@case ("key")`. Each entry is an `<img>` with the swatch SVG as a
  `data:image/svg+xml` URL, at the server's box, plus a label span at the server's x; then the "+N more" span. No
  markup from the server is inserted as HTML. The key's entries are `aria-hidden` (the title's `aria-label` speaks the
  whole title, D10).
- **Resolved model**: `ResolvedRun` for a key carries kind `"key"`, its entries (label, text x, swatch box, swatch SVG)
  and the more text and x. Exact JSON is the builder's. Titles without a key serialize exactly as today.

### 4.7 Text and speech

- **Screen reader text** (`RichTitleSpeech`, D10): the key reads once as "Legend: A, B, C" ("Legend" is the existing
  catalog key `Legend`), every recorded entry, also those the fit hid; past the 30 cap "and N more". The sentence
  functions gain the host's entries as an input (`getSpokenTitle` passes them). An author's alt text still overrides
  the sentence.
- **Flattened text** (`RichTitleText.flatten`: convert to plain, a script's read of `title`, `plainValue`, the hover
  text, `infoLabel`): the key is left out; it is the chart's series, not title words (K5).

### 4.8 The dialog

- **"+ Legend"** beside + Text, + Symbol and + Badge, disabled when the title has a key (its tooltip says why).
  - Nothing selected: a new row at the bottom with one cell at column 1 spanning every column, so the key has the full
    lane and starts at the left (about 42 of 58 survey cards).
  - A row selected: that row's first empty column (the F2 rule); if none, today's fallback.
  - A run or cell selected: as + Badge places a run.
- **Run pane for a key**: Font, Colour (a tone or a fixed colour, Muted selected by default; no series), Place in title (column, Start a new line).
  No value, format, driver, highlight, Hide when missing, Shrink when narrow or Space before. A note under it when the
  chart's plot has no colour legend: "This chart has no colour legend, so the title's legend is empty." (one catalog key).
- **Preview** shows the key with the current data (fresh entries, §4.2).
- **Caps** (D15): the key counts as one run toward a cell's 12; one key per title.
- **"Hide legend" offer** (D19, s6 Q2, C16): the offer also applies when the title has a key and the colour legend is
  shown and the previewed key shows every entry; a key that gives way to "+N more" makes no offer by itself, as its
  note would be false (owner D4, 2026-12-18). Applying it is unchanged (only colour legends, on OK, same undo step,
  never automatic).
- **Convert to plain** drops the key (the confirmation already says information is lost).
- New catalog keys go into the five catalogs (`srinter.properties` + fr/ja/zh/... as the fix wave did).

### 4.9 Everything else stays

- Renames (s7): a key holds no expression and no series key, so the rename transformers and `RichTitleSeriesSync`
  have nothing to rewrite; text IDs (D14): a key has no literal text and gets no text ID.
- Script (N9): writes to `title` go to the `title` run, never to a key. The script API (item 4) adds key properties
  later.
- Max mode (`resolveMaxModeRichTitle`, `maxModeLead`), the strip (N2, D13, K4), info symbols and the footnote: as
  today. An end-column key on row 1 sits under the strip while hovered or selected (K4).
- Classic charts: a rich title draws its flattened text, so no key (N1).

### 4.10 Claude's calls the owner accepted (K5)

Which legend (§4.2), one key per title, + Legend placement, the look (title format, muted, swatch follows the font, line
swatch about two characters wide), entries stay whole, no tooltip on "+N more", the wrap rule beside a key, a chart
with no colour legend (replaced by H1: the key keeps its line, empty), the "Hide legend" offer, the new XML element on old servers, display only in v1,
"Legend: A, B, C" spoken, the key out of the flattened text.

## 5. Approaches considered

**Shape (L1).**
- (A) A legend placement in the title lane: the legend stays interactive and plain titles could use it, but the legend
  is painted in the plot's space (`VGraph`, `IN_PLACE` is clamped to the graph) and the title separately (DOM in the
  browser, its own image in every export), so it needs new placement code in the chart engine, the browser's chart
  area and every exporter, plus a lane cell sized from the legend. Not picked.
- (B) A key run with its own entry rules: rides the title's painter and exports, but rebuilds the legend's rules.
- **Hybrid (picked):** (B)'s run, entries from the chart's legend.

**Entries and swatches (K6).**
- **(1) Off-screen legend (picked):** the legend's own code makes labels, order and swatches; the Java painter calls it,
  the browser shows its SVG. Exact match with the legend, all shapes and dashes, no second drawing code.
- (2) Swatch as data in today's colour record (`ChartSeriesTable`), drawn in Java and again in TypeScript: every marker
  shape and dash written twice, image shapes need their own route, and the colour record skips some legend rules
  (translation, step format, max count, reversed stacks), so the key could disagree with the legend.

**Overflow (K1).** One line with "+N more" (picked); wrap to two lines (the chart would lay out twice whenever the
key's line count changes, or the legend's labels would be rebuilt from the data); drop silently.

## 6. Tests

Core (`./mvnw -o test -pl core -Dtest=<Class>`, each new or changed class alone too; layout tests with
`FakeTextMeasurer`; Spring context where `Common`/`SreeEnv`/`VizContext`/`Catalog` are reached, root `CLAUDE.md`):
- Model: `key` XML round trip (only common attributes written; absent run kinds unchanged); `hasKey`; equals/clone.
- Entries: an `EGraph` built in a test with a categorical colour frame, a multi-measure frame, colour + line and colour
  + shape on one field, a multi-style chart, a hidden colour legend, an alias, a per-item hidden value, a stacked
  chart whose legend reverses, more than 30 values: the entries' labels and order equal a one-row legend's items; the
  swatch kind follows the merged legend; nothing for size/gradient/other-field legends.
- Record gate: no record and no work for a rich title without a key or series; one record per `EGraph`.
- Layout and fit (`RichTitleLayoutTest`/`RichTitleFitTest` style): entries and gaps; "+N more" counts; floor; the first
  label cut below the floor; K3 order across columns (hide when narrow, then the key, then the label cut) and inside a
  line (before a value run shrinks); the badge gap to neighbours; a key never splits; the stand-in rule (H1): the row's
  line count and the title's height are equal with 0, 2 and 30 entries, for a wrapping cell beside a key and for a
  "Hide when narrow" cell (the row's tallest) beside an end-column key, also in a max-mode lead row; an empty key keeps
  its line.
- Height: `getTitleHeight` equal before and after the record; `getVGraphPair` does not rebuild after the first record.
- Painter: swatch boxes and label positions equal the layout; a `KeySwatch` fake.
- Text and speech: "Legend: A, B, C"; "and N more"; flatten leaves the key out; alt text wins.
- Plain-title byte checks (Phase 2 handoff §8) plus a rich title without a key: identical XML, model JSON and export
  bytes. `VSChartLegendsHideColorLegendsTest`, the s6 series and D19 tests stay green.
Web (`npx ng test portal --include=...`; TL with `portal:test-tl --include`, never the full TL suite):
draft ops (+ Legend placement, one-key cap, cell cap counting), the run pane for a key (fields shown and hidden, the note),
`vs-rich-title` (img per entry with a data URL, labels at server x, more text, aria-hidden), the D19 offer with a key.
Then the full portal suite.

## 7. Verification (live hand check, private server)

Fixtures on the private home: survey 07 (stacked bars + line measure, 3-6 entries, end column and own row), 09
(measures as series, crowded keys), 12/14/18 Performance Trend (script-made colour + line frames: the dashed entry, on
the subtitle line), 15 C1 (line measures, end column on the title line), plus a point chart with colour + shape on one
field, a chart with image shapes, a title with a "Hide when narrow" badge beside an end-column key, and a chart with a
key but no colour legend (the empty line and the dialog note). Light and dark, three densities, viewer and composer, every export (PNG, PDF, Excel, PPT, HTML, and SVG
if reachable). Checks: entries equal the chart legend's (names, order, swatches) with the legend shown and hidden;
"+N more" and cuts equal between screen and exports at several widths; the title height is equal before and after the
data changes (filter to 1 entry and to 7); no second plot build on first open (server log or a probe); the strip over an
end-column key on hover; screen reader text; a plain-title chart and a rich title without a key beside each, unchanged.

## 8. Builder check and Claude's calls

The builder check (a fresh reader planning from this document) raised four points: O1 and the "Hide when narrow"
height hole (owner: H1, §4.4), cell alignment (owner: H2, out), and which legend hides the key ignores (Claude's call,
§4.2). Claude's calls in this document, for the owner to check while reading:
- Only the author's hide of the colour legend is ignored; the engine's own hides stay; the chart engine gets an
  additive flag to tell them apart, with no drawn change (§4.2).
- At most 30 entries are recorded with labels and swatches; more count toward "+N more" and "and N more" (§4.2, §4.7).
- The stand-in is the swatch plus eight "0" characters (§4.4).
- A key takes the badge's automatic gap to its neighbours; entries use the legend's swatch-to-label gap (5 px; the
  build's first 0.3 em was replaced by owner D1 on 2026-12-18) and the chart's modern legend item gap between
  entries, supplied by the host (§4.3, §4.5).
- A key gives way before a value run shrinks, not only before a label is cut (§4.5).
- "+ Legend" with nothing selected adds a new bottom row whose cell spans every column (§4.8).
- The swatch SVG is shown as an image (`data:` URL), never inserted as markup (§4.6).

## 9. Left to the builder

Class and method names (`KeyRun`, `KeyEntries`, `KeySwatch` are suggestions); where the entry record lives
(`ChartSeriesTable` or beside it); copying the record on clone and clearing it when a plot fails or has no data (an
empty chart is not plotted: `VGraphPair` ~772); building the one-row order without changing the shared `EGraph`; the JSON shape of a resolved key; exact strings within the meaning above; the
swatch's exact size in em within "follows the font like a symbol"; how `getVisualFrames`' merge is reused without its
visibility filter; test names; commit order.
