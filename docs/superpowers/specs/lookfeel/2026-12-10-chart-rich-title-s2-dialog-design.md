# Chart rich title, slice 2: the editor dialog

Feature #83691 (Epic #74519, Look and Feel). Date 2026-12-10. Status: draft for the owner's approval.

This document adds slice 2 to the approved Phase 1 design,
`docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md` (the "Phase 1 design" below). Everything
there still holds: D1-D21, N1-N18, §6 (the dialog) and §9 (the slices). This document settles what §6 and §9 left open
for slice 2, records the owner's answers of 2026-12-10, and lists the slice 1 fixes that come first. Read Phase 1 design
§3, §4.2 D7/D15/D20, §4.3 N1/N2/N8/N12/N14 and §6 before this.

Code references were checked against `feature-83691` at `34d6dcf3a9`. Line numbers drift; class and method names are
the anchor.

## 1. Intent

Slice 1 made rich titles render everywhere, but they can only come from hand-written XML. Slice 2 gives authors the
editor dialog, so a person can build a text-run rich title in the composer, see it as it will draw, and switch a chart
between plain and rich titles. It covers text runs only: symbols, badges, tones, highlights and fitting arrive in later
slices and their controls arrive with them.

## 2. Goals, non-goals, anti-goals

**Goals**
- An author can build the four gallery patterns of Phase 1 design §4.1, text-only (as in the slice 1 fixture
  `gallery-s1.xml`), in the dialog, without touching XML.
- The preview shows exactly what the chart will draw, at the chart's lane width, as the author types.
- One OK is one undo step, from every entry point.
- Plain to rich and rich to plain follow D7 and N14.
- The chart property dialog never overwrites a rich title with a stale plain title (N12).
- On rich-title charts in the viewer, row 1 uses the full lane width; the kebab appears on hover or keyboard focus
  (N2).

**Non-goals (slice 2)**
- Symbol and badge runs, tones and tone-first pickers (slice 3); highlights, the Driver field, "hide when empty"
  (slice 4); "value run", wrap, compact format (slice 5); series colour, info, the spoken sentence (slice 6); renames,
  localization, auto title, the script `title` note (slice 7); font and glyph warnings, formula-editor guidance
  (slice 8).
- Board 4's own visual styling (owner, 2026-12-10: deferred; see §11).
- Inserting a row or column in the middle, or reordering rows and columns. New rows and columns are added at the end;
  runs move between cells instead.

**Anti-goals: it fails if any of these happen**
- A chart without a rich title changes in any byte: XML, model JSON, exports (Phase 1 design anti-goal, unchanged).
- The preview shows something the chart doesn't draw (a different break, ellipsis or height).
- Pressing OK on the chart property dialog replaces a rich title with the old plain title (N12).
- A run ID is reused, while the chart keeps its rich title, after its run is deleted (D14; C5 covers a full
  conversion to plain).
- Any entry point appears on an unmarked chart (N1).

## 3. Decisions

### 3.1 Owner's answers (2026-12-10)

**O1. The dialog is the composer's standard dialog.** `modal-header`, `.modal-body`, `.modal-footer` with the
existing form classes (`shell-form-row--field`, `form-floating`, `form-check`) and existing widgets. It gets the modern
sizing, dark mode and density from the composer's body classes (`viz-shell`), and looks like its neighbours in a
classic composer too. It keeps board 4's regions in board 4's order: preview on top; structure pane on the left; run
and cell panes on the right; footer. Board 4's own styling (segmented switch, chip buttons, its font, the blue
selection bar) is deferred (§11).

**O2. Live preview, resolved on the server.** The preview updates about 400 ms after the author stops editing. Each
update posts the whole draft to a new request; the server resolves it against the open composer dashboard, on a copy,
and returns the same resolved model the chart draws. There is no Preview button. The preview carries two notes: the
sample-data note (N8; when it shows is O8 and §5.4) and the too-tall note (N14).

**O3. The run pane grows slice by slice.** Slice 2 shows only what slice 2 can draw (§4.3). Later controls arrive
with their slices, in board 4's positions; nothing is shown disabled for a later slice.

**O4. A spanning cell sizes the auto columns it spans.** See §6.1. When a spanning cell is wider than the columns it
spans, the last AUTO column in the span grows by the shortfall.

**O5. Runs are placed through board 4's run list.** The structure pane lists runs under their row, each labelled
with its column. A cell exists wherever a row and column hold runs and is reached through its runs. The run pane gets
a Column picker; "Move up" and "Move down" carry a run across a cell's edge into the neighbouring cell (§4.2).

**O6. A cell box hugs its text by default; "Fill the cell" makes it fill.** See §6.2.

**O7. The dialog holds the draft** (approach A, §10). The dialog edits its own JSON copy of the stored title; previews
post it; OK sends it once.

**O8. The sample-data note shows only when the chart's own data was cut** at the design sample size; if that can't
be detected, the note moves to slice 8 (§5.4).

### 3.2 Claude's calls (the owner may overrule)

- **C1. Entry points.** All three exist only on a modern-marked chart (`model.vizModern`; server `VizContext.of(info)
  .modern`), never on the object wizard's temporary chart:
  - "Rich Title..." in the chart's composer context menu, shown when the chart's own title is selected
    (`model.titleSelected`, like "chart title-hyperlink" in `chart-actions.ts`), routed in
    `chart-action-handler.directive.ts`. On a plain title it opens the dialog on the converted draft (C3).
  - A "Rich Title..." button beside the Title field in `title-prop-pane`, shown only when the host is a marked chart.
  - Double-click on a rich title on the composer canvas (`vs-title.startEditing()` returns early on a rich title
    today; slice 2 opens the dialog there instead). Double-click on a plain title still edits inline. The binding
    editor's chart and the viewer do nothing on a double-click of a rich title.
- **C2. The dialog's size.** A large modal (about 1000 × 760 px, never larger than the viewport; the panes scroll).
  A preview wider than the dialog scrolls horizontally; the preview is never scaled.
- **C3. Plain to rich.** Opening the dialog on a plain title shows the converted draft: one fill column (start), one
  auto row (baseline), one cell, one text run with ID `title` carrying the current title value unchanged (D7). Nothing
  is stored until OK. On OK the server stores it and clears `userTitleHeight` (N14). Opened from the property dialog,
  the seed is the Title field's current text, applied or not (N12).
- **C4. Rich to plain.** "Convert to plain title..." appears only when the chart already has a rich title. It asks
  first ("The rich title's layout, fonts and colours will be lost."). On yes the dialog closes and the conversion is
  applied as one undo step: the server stores the D7 plain value (the single text run's value unchanged, otherwise the
  N17 flattened text as a literal) and removes the rich title. Opened from the property dialog, it hands "plain" back
  instead, and the Title field becomes editable holding that D7 value; the property dialog's OK then writes it.
- **C5. Run IDs are never reused while the chart keeps its rich title.** Today `RichTitle.nextRunId()` returns the
  highest existing `rN` plus one, so deleting the highest run and adding a new one reuses its ID, against D14.
  - The rich title stores a high-water mark: an attribute on `<richTitle>`, so it is written only for rich titles. A
    file without it starts from the highest existing ID.
  - The mark travels in the draft. The dialog gives each new run its ID from the mark when the run is created, so
    resending the same draft (preview, OK, the property dialog's Apply) never renumbers anything. The server keeps the
    IDs it receives. It reassigns a missing, malformed or duplicate ID, as parsing does today, and raises the mark to
    at least the highest ID.
  - The deferred `r2147483647` overflow is fixed at the same time: a mark that cannot be incremented falls back to a
    fresh scan for a free ID.
  - **A full conversion to plain drops the mark with `<richTitle>`**, so a later rich title starts again from `r1`.
    Storing the mark outside `<richTitle>` would change a chart that no longer has a rich title. The only stored
    reference to a run ID outside the title is a translation (D14, slice 7). So slice 7 removes a chart's run
    translation entries when its rich title is removed, and no old translation can attach to a new run. Recorded here
    for slice 7's plan.
- **C6. M5, explicit run fonts and layout scaling.** A run with its own font gets the same scale the device and print
  layouts already apply to the TITLE format's font (`VSCompositeFormat.getRScaleFont()`, applied by
  `AbstractLayout.applyScaleFont`), so it shrinks with the rest of the layout.
- **C7. The ellipsis never follows whitespace.** The kept prefix is trimmed of trailing whitespace before "…" is
  appended (hand-check finding 2, "West …").
- **C8. Cancel and Escape discard the draft without asking**, as other composer property dialogs do.
- **C9. Box padding is editable.** The cell pane gets padding (top, right, bottom, left), because pattern C's tile
  needs more than the default `3,8,3,8`. (Phase 1 design §6 listed only background, text colour and radius.)
- **C10. Spans never overlap.** The span steppers stop before a cell that holds runs, and at the grid's edge.

## 4. The dialog

### 4.1 Regions

```
┌ Rich Title ─────────────────────────────────────────────────────────────── ✕ ┐
│ Preview · current data                              Width 640 px · height 58 px│
│ ┌──────────────────────────────────────────────────────────┐                  │
│ │ Revenue                                          Q3 2026 │                  │
│ │ $4.82M  +12.4%  vs Q2                      Target $4.50M │                  │
│ └──────────────────────────────────────────────────────────┘                  │
│ ⓘ This chart's data is a sample in the composer; totals can differ.          │
├──────────────────────────────┬──────────────────────────────────────────────┤
│ COLUMNS                       │ RUN                                          │
│ [1 · Fill · Start] [2 · Auto · End] [+ Column] │ Value       [ =revenue        ][fx]│
│ ROWS AND RUNS        [+ Row]  │ When empty  [ —      ]                       │
│ Row 1                         │ Format      [ None ▾ ]                       │
│   Col 1 · Text "Revenue"      │ Font        [ Title font ▾ ]                 │
│   Col 2 · Text "=quarter"     │ Colour      [ Inherit ▾ ]                    │
│ Row 2                         │ Column      [ 1 ▾ ]                          │
│ ▌ Col 1 · Text "=revenue"     │             [ ] Start a new line             │
│   Col 1 · Text "  vs Q2"      │ CELL (row 2, column 1)                       │
│   Col 2 · Text "Target…"      │ [ ] Box  Background [■] Text colour [■]      │
│ [+ Text] [Move up] [Move down] [Delete] │  Radius [8]  Padding [3 8 3 8]  [ ] Fill the cell │
│                               │ Row span [1]  Column span [1]  [ ] Hide when narrow │
├──────────────────────────────┴──────────────────────────────────────────────┤
│ Convert to plain title...                                      [Cancel] [OK] │
└──────────────────────────────────────────────────────────────────────────────┘
```

Tab order follows the regions top to bottom, left to right. Escape cancels (C8). With a row header selected, the right
side shows the row's settings instead of the run and cell panes (§4.2).

### 4.2 Structure pane

**Columns.** One chip per column, labelled `n · Fill|Auto · Start|Center|End`. Clicking a chip opens a small editor:
Width (Auto, Fill), Alignment (Start, Center, End), Delete column. "+ Column" adds an Auto, End-aligned column at the
end.

**Rows and runs.** A header per row ("Row n"; "Row n (empty)" when it holds no runs). Under it, the row's runs in
reading order (cells by column, runs in order), each labelled `Col c · Text "<value>"`, where `<value>` is the run's
design value (literal, `=expr` or `$(var)`), shortened with "…" past about 30 characters. Selecting a run shows the run
pane and its cell's pane. Selecting a row header shows the row pane: Height (Auto, or a number of pixels), Vertical
alignment (Baseline, Top, Center, Bottom — the model's `BASELINE`, `START`, `CENTER`, `END`), Delete row. "+ Row" adds
an Auto, Baseline row at the end.

**Buttons.**
- **+ Text** adds a text run with the value "Text": after the selected run, in the same cell; or, with a row header
  selected, at the end of that row's first column that no span covers (creating the cell). The new run is selected and
  the Value field focused.
- **Move up / Move down** reorder the selected run within its cell. At the cell's first (last) run, the run moves to
  the end (start) of the previous (next) cell in reading order, across rows too, and takes that cell's row and column.
  Disabled when there is no such cell. The run keeps its ID (D14).
- **Delete** removes the selected run. A cell left with no runs is removed with its box and spans.

**Column picker** (run pane). Lists the row's columns. A column covered by another cell's span is disabled, with the
reason ("Covered by the cell in row r, column c"). Changing it moves the run to the end of that row and column's cell,
creating the cell if needed; the source cell is removed if it is left empty.

**Deleting a row or column** that holds runs asks first. It removes the cells that start in it (with their runs),
shortens the spans that cross it, and moves later rows (columns) up (left) by one.

**Caps (D15).** At 6 rows "+ Row" is disabled, at 4 columns "+ Column", and at 12 runs in the target cell "+ Text";
each disabled button has a tooltip saying which cap was reached ("A title can have at most 6 rows."). Moving a run
into a cell that already has 12 runs is disabled the same way. A title loaded over the caps (from XML or a script)
loads and edits normally; only additions are blocked.

### 4.3 Run pane (slice 2)

| Field | Model | Notes |
|---|---|---|
| Value | `TextRun.value` | `dynamic-combo-box` with the fx formula editor (literal, variable, expression), the same inputs `title-prop-pane` passes it today |
| When empty | `TextRun.nullText` | empty field means the default "—" |
| Format | `TextRun.format` | "None" = the TITLE format's format; number and date formats through the existing format pane widget |
| Font | `TitleRun.font` | "Title font" = inherit (null); otherwise the existing font pane widget |
| Colour | `TitleRun.foreground` | "Inherit" (null) or a fixed colour through the existing colour editor |
| Column | the run's cell | §4.2 |
| Start a new line | `TitleRun.breakBefore` | N18 |

Run IDs are never shown.

### 4.4 Cell pane

The selected run's cell, headed "Cell (row r, column c)".

| Field | Model | Notes |
|---|---|---|
| Box | `TitleCell.box` (null = no box) | turning it on creates a box with the defaults (no background, inherit text colour, radius 0, padding `3,8,3,8`, hug) |
| Background, Text colour | `CellBox.background`, `CellBox.foreground` | fixed colour or none/inherit |
| Radius | `CellBox.radius` | 0 or more |
| Padding | `CellBox.padding` | C9 |
| Fill the cell | new `CellBox` flag | §6.2; off = hug |
| Row span, Column span | `TitleCell.rowSpan`, `colSpan` | steppers; C10 |
| Hide when narrow | `TitleCell.hideWhenNarrow` | D5 |

### 4.5 Notes

- **Sample data (N8):** §5.4.
- **Too tall (N14):** "The title is taller than its set height (h px); rows below it are cut off." when the
  resolved content plus insets is taller than `userTitleHeight`'s height.
- A failed preview request keeps the last good preview and shows the server's error under it.

## 5. Server

### 5.1 The draft model

A JSON form of the stored model, new in slice 2 (there is none today: the stored classes in
`inetsoft.uql.viewsheet.internal.richtitle` have no Jackson mapping, and the resolved model is output-only). It carries
columns (width, align), rows (height, vertical alignment), cells (row, col, spans, hide when narrow, box with fill),
runs (type `text`, ID, design value, null text, format, font, colour, break before) and the run ID high-water mark
(C5; the dialog assigns new runs' IDs from it). It converts both ways to `RichTitle` on the server; a round trip of every gallery pattern
through it is lossless (fonts by `StyleFont` string, formats by `XFormatInfo`, colours `#rrggbb`).

### 5.2 Preview request

A REST POST beside the chart property dialog's `checkTrap`
(`ChartPropertyDialogController`: `api/composer/vs/chart-property-dialog-model/checkTrap/{objectId}/**` with the
runtime id as the remaining path), going through a cluster-proxied service like the dialog services. Request: the
draft. The server:
1. converts the draft to a `RichTitle` (repairing IDs as in C5);
2. evaluates the draft's dynamic values in the chart's script scope (`ViewsheetSandbox.executeDynamicValues(chartName,
   draft.getDynamicValues())`), never touching the stored `RichTitle`;
3. resolves it with the chart's TITLE format, title insets, density height and author height, at the chart's own
   lane width (`getRichTitleLaneWidth(getPixelSize().width)`, as `resolveRichTitle()` uses). From the property
   dialog, the request also carries that dialog's unsaved width, chart padding and title height setting, and the
   server uses them in place of the stored ones (§5.5);
4. returns: the resolved title (the same JSON as `VSChartModel.richTitle`), the lane width and height, whether it is
   taller than the author height, the sample flag (§5.4), and the D7 plain value (C4) so "Convert to plain" needs no
   extra request.

The browser sends a new request about 400 ms after the last edit and ignores a response older than the latest request.
The preview draws the resolved title with the slice 1 `vs-rich-title` component, inside a box with the lane's
background colour and the computed width and height.

### 5.3 Applying: `changeRichTitle`

A STOMP event `composer/viewsheet/objects/changeRichTitle` on `ComposerObjectController`, with `@Undoable` and
`@LoadingMask` like `changeTitle`, delegating to `ComposerObjectService` (`@ClusterProxyMethod`,
`@ClusterWriteMethod`). The undo checkpoint comes from `EventAspect` → `VSLayoutService.makeUndoable`, so one event is
one undo step. Payload: the chart name and either a draft or "convert to plain". The service:
- refuses (does nothing) on an unmarked chart or a missing assembly;
- for a draft: converts it (repairing IDs as in C5) and stores it with `setRichTitle`; if the chart had no rich
  title, clears `userTitleHeight` (N14);
- for "convert to plain": stores the D7 plain value with `setTitleValue` and removes the rich title;
- refreshes the chart (its model carries the new resolved title and title height).

### 5.4 The sample-data note (N8)

**Owner, 2026-12-10 (O8), replacing the first rule.** The first rule ("when the dashboard's worksheet has a
design-mode sample size set") rested on a wrong premise. The default `asset.sample.maxrows` is 50000
(`defaults.properties`), and in live mode `PreAssetQuery` applies that cap to every worksheet query, so the note would
show on every preview.

The rule now:
- The note shows only when the chart's own data in the composer was cut at the sample size. This is detected the way
  `VSEventUtil.addWarningText` detects an applied row limit (`Util.getAppliedMaxRows` and the max-row hints on the
  chart's data table).
- Its text also says that expressions reading other tables can be sampled without the note showing: "This chart's
  data is a sample in the composer; totals here, and in expressions reading other tables, can differ in the viewer."
- The plan's first server task checks that this detection fires for a chart whose worksheet table is cut at the
  design sample size. **If it can't be made to work, the note leaves slice 2 and moves to slice 8.** It is never shown
  all the time.

### 5.5 The chart property dialog (N12)

`TitlePropPaneModel` (shared by many assemblies) gains optional fields that only the chart's service sets: the draft
rich title, whether the chart is marked, and the flattened text. On the chart's general pane:
- **Marked, rich title:** the Title field is read-only, shows the flattened text, and sits beside "Rich Title...". The
  nested dialog hands its draft (or "plain", C4) back to the pane. On the property dialog's OK,
  `ChartPropertyDialogService.setChartPropertyModel` stores the draft and skips `setTitleValue`; for "plain" it stores
  the D7 value and removes the rich title. All of it is the property dialog's one undoable event.
- **Marked, plain title:** the Title field works as today; "Rich Title..." opens the dialog seeded from the field's
  current text (C3). Its OK turns the pane into the rich case above, applied on the property dialog's OK.
- **Unmarked, stored rich title (N1):** no button; the Title field shows the flattened text. If the author changes it
  and presses OK, the dialog asks "Replace the rich title with this plain title?": yes removes the rich title and
  stores the field's text; no keeps the rich title and drops the field change. An unchanged field writes nothing.
- **Every other host and every chart without a rich title:** the property dialog behaves and writes exactly as today.

Three details of the property-dialog path (Claude's calls, from the builder check):
- **Title height (N14).** `setChartPropertyModel` applies the size pane's "title height follows density" setting
  after the title (`getTitleHeightFollowsDensity`: true clears `userTitleHeight`, false sets it). That setting loads
  as off for every marked chart with `userTitleHeight` set, which is exactly the chart N14 is about. So when the nested
  dialog returns a converted draft (plain to rich), the size pane's setting switches to "follows density", visibly. If
  the author then turns it off and types a height in the same session, their height wins. On this path, the
  "clear `userTitleHeight`" of §5.3 is done by that setting, not by the service.
- **Apply.** The property dialog's Apply commits and stays open with the same model. Because new runs already carry
  their IDs (C5) and the height is the size pane's setting, resending the same draft on a later Apply or OK changes
  nothing. Apply needs no special case.
- **Preview.** A preview opened from the property dialog sends that dialog's unsaved width, chart padding and title
  height setting with the draft (§5.2), so it matches what draws after OK.

## 6. Slice 1 fixes, done first

### 6.1 Spanning cells size auto columns (M2, O4)

Today `RichTitleLayout.layout` sizes AUTO columns from single-column cells only, so a cell spanning only AUTO columns
can be cut off, or show nothing when no other cell sizes those columns; and a span ending on an emptied column picks
up one trailing `COLUMN_GAP`.
- After single-column cells size the AUTO columns, spanning cells are taken in order of increasing column span. A
  spanning cell's room is the sum of its spanned columns' widths plus the gaps between its visible spanned columns. A
  span that includes a FILL column needs nothing (the fill column takes the leftover room and is cut off per D5).
  Otherwise, if its content is wider than its room, the last AUTO column in the span grows by the shortfall, and
  becomes visible if it was empty.
- The hide-when-narrow loop counts spanning cells' needs too.
- A cell's width runs from its first visible spanned column's left edge to its last visible spanned column's right
  edge, so an emptied column at either end adds no gap.
- AUTO columns still keep their widths. Their cells end at the title's end (the current D5 in the phase 1 design).

### 6.2 Cell boxes hug their text (O6)

Today a cell box fills the cell's whole rectangle; pattern C's "Breach" pill comes out 68 × 37 px because the two-row
tile beside it makes the row taller.
- **Hug (default):** the box is the bounding rectangle of the cell's lines plus the box padding. The lines keep their
  positions (column alignment horizontally, row vertical alignment vertically), so the box sits where they sit. The
  cell keeps its rectangle for layout; only the painted box changes.
- **Fill the cell:** the box is the cell's rectangle, as today.
- Stored as a `CellBox` flag, written only when on (attribute name is the builder's); the default is hug. The pattern
  C fixture's tile (`98.2%` / `SLA`) gets fill. Slice 1 XML without the flag now hugs; no slice 1 file exists outside
  this branch.
- The resolved cell carries the box rectangle; `RichTitlePainter` and `vs-rich-title` paint the background there.

### 6.3 Also first
- C5 run ID high-water mark; C6 run font layout scaling (M5); C7 no ellipsis after whitespace.
- Any further slice 1 defect in the hand check's final report
  (`E:/Temp/rich-title-s1-handcheck-2026-12-10/report.md`).

## 7. Kebab on rich-title charts (N2)

On today's epic the strip anchors into the title lane on hover devices with its kebab resident
(`mini-toolbar.component.ts` `kebabResident` = `(anchorInTitleLane || cornerKebab) && !mobileDevice`;
`vs-object-container` `isKebabResident` via `isAnchoredResident` in `mini-toolbar.service.ts`). For a chart whose
model carries a rich title (`richTitle` present):
- In the viewer and preview, on a device that can hover, the kebab is not split out: it becomes the strip's last
  action and the whole strip is hover-only (the existing non-resident path), still anchored in the lane's top-right
  corner, overlaying row 1 on the lane's background (D13).
- The strip also shows while anything in the chart has keyboard focus.
- Unchanged: touch devices, the composer, exports, plain-title charts beside it, and a hidden rich title (no lane, so
  the corner kebab applies as today).
- Whether the strip anchors still depends on the lane height (`anchoredLaneHeight` reads `titleFormat.height`), which
  for a rich title is the resolved lane height. A rich lane under `ANCHORED_LANE_MIN` follows today's corner-kebab
  rule.

## 8. Where it lands

| Layer | Change |
|---|---|
| Layout | `RichTitleLayout`: §6.1, §6.2 box rectangle, C7; `ResolvedCell` box rectangle |
| Model | `CellBox` fill flag; `RichTitle` run ID high-water mark (C5); XML for both |
| Resolver | `RichTitleResolver`: C6 font scale |
| Painter, browser | `RichTitlePainter`, `vs-rich-title`: paint the box rectangle |
| Draft | new JSON draft model + conversion to and from `RichTitle` (§5.1) |
| Preview | new REST endpoint + cluster-proxied service (§5.2), sample detection (§5.4) |
| Apply | `ComposerObjectController` / `ComposerObjectService` `changeRichTitle` (§5.3) |
| Property dialog | `TitlePropPaneModel` fields, `ChartPropertyDialogService` get and set (§5.5); `title-prop-pane` button and read-only mode; `chart-general-pane` wiring |
| Dialog | new standalone `rich-title-dialog` component and its panes (§4); location and breakdown are the builder's |
| Entry points | `chart-actions.ts` + `chart-action-handler.directive.ts` (menu); `vs-title` / `vs-chart` (double-click); `title-prop-pane` (button) |
| Kebab | `mini-toolbar`, `vs-object-container`, `abstract-vs-actions` (§7) |

## 9. Verification

- A chart without a rich title: byte-identical XML, model JSON and exports against slice 1 (the high-water mark and
  fill flag are written only inside `<richTitle>`).
- Every gallery pattern round-trips through the draft model unchanged; IDs survive moves; a deleted ID is never
  reassigned.
- M2: a cell spanning two AUTO columns with no other content sizes them and shows its text; a span ending on an emptied
  column has no trailing gap; the hide-when-narrow drop counts spanning cells.
- O6: pattern C's "Breach" box hugs its text (its width and height are the text plus padding); the tile with fill
  fills its two rows; browser and PNG/PDF agree within 1 px.
- C6: in a device layout with a font scale, a run with its own font shrinks by the same factor as the TITLE font.
- C7: no "…" follows a space.
- The preview equals what the chart draws after OK, for each gallery pattern (same cells, lines and height).
- Plain to rich keeps the value (literal, `=expr`, `$(var)`) in run `title` and clears a derived `userTitleHeight`;
  rich to plain asks first, gives the single run's value back unchanged, or the flattened text as a literal.
- One undo after OK restores the previous title, from the menu, the double-click and the property dialog.
- N12: with a rich title, the property dialog's OK leaves it as the nested dialog left it; converting to plain inside
  it is not overwritten by the old field value; on an unmarked chart, editing the Title field asks before replacing.
- N1: no menu item, button or double-click entry on an unmarked chart or the wizard's temporary chart.
- N2: in the viewer on a hover device, a rich-title chart's kebab shows only on hover or keyboard focus and row 1's end
  column is fully visible otherwise; a plain-title chart beside it is unchanged; touch and the composer are unchanged.
- D15: each cap disables its button with the tooltip; a title loaded over the caps still edits.
- N8 and N14 notes show under their conditions and not otherwise.
- Hand check in the composer and viewer, light and dark, at the three densities: build pattern A from a plain chart in
  the dialog and compare it with the fixture's.

## 10. Approaches considered

- **A. The dialog holds the draft (chosen by the owner, 2026-12-10).** The dialog edits a JSON copy; each preview
  posts it; OK sends it once through `changeRichTitle`; from the property dialog the draft rides in that dialog's
  model. Cancel throws the copy away; the server holds nothing between requests. Cost: a JSON form of the model and
  its conversion.
- **B. The server holds the draft.** Each edit is an event; the server keeps the draft on the runtime dashboard and
  pushes previews. No JSON model, but server state while a dialog is open, clean-up on cancel, closed tabs and
  dropped connections, same-node routing in a cluster, and an awkward fit with undo and the property dialog's OK.
- **C. The dialog edits the title's XML text.** Ruled out: the browser would need an XML writer kept in step with the
  Java parser.

Earlier in the brainstorm the owner also chose: the standard dialog over board 4's own look (O1); a live preview over
a Preview button or a browser-drawn approximation (O2, the latter breaks N7); growing the run pane over laying out
the full pane now with disabled controls (O3); the last spanned AUTO column over spreading the shortfall (O4); the run
list over a row/cell/run tree (O5); hug-plus-fill over always-hug or an automatic rule (O6); a sample note only when
the chart's own data was cut, over an always-on line or dropping it from slice 2 (O8).

## 11. Deferred

- **Board 4's own styling** (owner, 2026-12-10): a restyle of the dialog as drawn on board 4 — its font, the
  Text/Symbol/Badge segmented switch, chip buttons for columns, the blue selection bar in the run list, its own CSS for
  dark mode and densities. After Phase 1, or when the owner schedules it.
- Inserting rows and columns in the middle, and reordering them.
- From slice 1, still deferred to slice 5: M1 empty runs keep line height, M3 cascading ellipsis, T4 height caching,
  T9/R17 band height vs drawn width. M6 underline and strike in the browser, M7 colour alpha in the browser, M8 PNG
  smoothing: unscheduled minors.

## 12. Left to the builder

- The draft model's JSON shape and class names; the fill flag's and high-water mark's attribute names.
- The dialog's component breakdown and folder.
- How the run pane hosts the existing format, font and colour widgets (inline or in a dropdown).
- How the strip learns that a chart has a rich title (§7), as long as the gate is the chart's own model.
- The preview request's URL and payload names.
