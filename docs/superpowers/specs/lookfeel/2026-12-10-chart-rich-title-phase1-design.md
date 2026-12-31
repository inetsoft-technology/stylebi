# Chart rich title, Phase 1: design

Feature #83691 (Epic #74519, Look and Feel). Date 2026-12-10. Status: draft for the owner's approval.

This document is the plan input for Phase 1 of the chart rich title. It restates the engineering spec, as amended
by the owner on 2026-12-09, and adds the decisions of 2026-12-10. It is meant to stand on its own: a builder should not
need the design boards or the survey pages to plan from it.

Code references were checked against `epic-74519` at `f4c812106a`. Line numbers drift; the class and method names are
the anchor.

## 1. Intent

A chart title today is one dynamic string with one format. `TitleInfo` holds a `DynamicValue2` (literal, `=expr` or
`$(var)`), and the whole title takes the font, colour, alignment and border of the TITLE data path.

Authors want KPI-style chart headers:
- several lines in different sizes;
- green and red up/down deltas;
- left- and right-aligned parts on one line;
- coloured pills and status badges, some spanning two lines.

The product can't do this. So built dashboards hide the chart's own title and lay Text and Rectangle objects over the
chart. A survey of 18 AI-assisted dashboards on 2026-12-09 found this throughout, and the hidden titles held stale or
default text ("Chart").

The rich title is an optional, structured title for the chart assembly: a small grid of cells holding runs. Authors
build it in one editor dialog in the composer. The server evaluates it and lays it out, the browser draws what the
server sends, and one Java painter draws it in every export.

**Who authors it.** People, in the composer's editor dialog. The XML is internal storage, not an authoring surface.

## 2. Goals, non-goals, anti-goals

**Goals (Phase 1)**
- The four gallery patterns (§4.1) and the three Phase 1 additions (coloured words as legend, info symbol, badge
  polarity) can be built in the dialog and look the same in the viewer, the composer and every export.
- Titles are data-driven: run expressions, a driver per run, highlights, polarity, null and zero handling.
- Titles read well in dark mode and at every density.
- An existing chart is untouched until its author opts in.

**Non-goals (Phase 1)**
- Table, crosstab and selection titles; axis and legend titles. (Table and crosstab titles adopt the model in
  Phase 3.)
- A legend inside the title lane. That is a separate chart-legend option (§12).
- Controls in the header band, such as scenario buttons (the Submit component covers them).
- Captions over a chart's data-label or total columns (they belong to the data labels or a side table).
- KPI tiles whose only chart is a sparkline (the KPI card mode of the Text object, §12).
- Page and section components: section headers, source notes, filter bands, page-level keys.
- Images, per-run links, an icon run, a progress run, cell-box highlights, date-comparison presets, the script API,
  vector PDF/SVG painting, an HTML-native export grid, native PPT text boxes (Phases 2 and 3, §11).
- Any migration of existing dashboards (D7).

**Anti-goals: it fails if any of these happen, even if it works otherwise**
- A chart without a rich title changes in any byte: XML, client model JSON or export output.
- A classic (unmarked) chart changes in any way.
- The screen and an export show different text: a different line break, a different ellipsis point, a different
  shrunk size.
- A title reads badly in dark mode because a colour the feature picked was meant for light mode.
- An author's existing chart script that sets `title` silently stops working.
- Editing the title changes the chart's layout as a side effect (D19).
- Meaning rests on colour alone (D3, D4, D10).

## 3. Constraints

- **Modern mark only (N1).** Every piece is gated on the chart's own mark: `VizContext.of(info).modern` on the
  server, `model.vizModern` in the browser. Never the org gate (the `.viz-shell` body class or
  `viewsheet.modernVisualization`). `ChartAutoTitle.sync` is the precedent.
- **Opt-in and byte-identical (D7).** The rich title is an optional `<richTitle>` child of the title XML. When it
  is absent, XML, client model, rendering and export are byte-identical to today.
- **Server resolves, browser draws (D9, N7).** The browser evaluates nothing and measures nothing that decides
  content.
- **One painter (D9).** In Phase 1 every export format draws the title through `RichTitlePainter` as an image.
- **`TitleInfo` is shared.** It is used by eight assembly kinds (Calendar, Chart, CheckBox, CurrentSelection,
  RadioButton, SelectionBase, TableData, TimeSlider). The new field lives on `TitleInfo` (Phase 3 reuses it for
  tables and crosstabs), but in Phase 1 only the chart exposes it, resolves it and draws it. For every other host
  it stays null and their XML is unchanged.
- **Repository.** All of the code is community code (core and web) on `epic-74519`. PRs go to the community repo
  only.
- **Tests** follow the repo's rules (root `CLAUDE.md`): a Java test whose path reaches `ConfigurationContext` or a
  Spring bean sets up its own Spring context; frontend `*.spec.ts` by default, `*.tl.spec.ts` only for real HTTP
  interception or user-facing DOM assertions; every new or changed test class is also run on its own.

## 4. The design

### 4.1 Patterns it must express (design board 1)

- **A. Multi-line, mixed sizes, symbol.** Row 1: small label "Revenue" (start) and "Q3 2026" (end). Row 2: big value
  "$4.82M", a delta badge "▲ 12.4%" and a muted "vs Q2" (start), "Target $4.50M" (end). 2 columns, 2 rows.
- **B. Left and right segments on one line.** "Orders by Region" with "Updated 9:40 AM" at the end; a row of
  per-series figures with arrows ("North 12,480 ▲ 3.1%" …) and "Total 41,902" at the end. Columns fill / auto-end.
- **C. Coloured pill spanning two lines.** A filled box (rowSpan 2) holding "98.2%" over "SLA"; beside it "Service
  uptime" with an info symbol, "Last 30 days" at the end; row 2 "Target 99.0%", an auto symbol and "0.8 pts", and a
  status badge "Breach" at the end. 3 columns (auto, fill-start, auto-end).
- **D. Three lines, inline badges, right-hand figure.** "Pipeline Health" with "$12.6M" at the end; an italic
  subtitle with a "▲ 2.1% WoW" badge at the end; a row of status-count pills ("On track 18", "At risk 4",
  "Stalled 2") in one cell with colSpan 2.

### 4.2 Decisions carried from the engineering spec (amended 2026-12-09)

**D1. A structured model, not HTML.** Exports set the ceiling. A small closed vocabulary of grid, cell and run can be
laid out by the same rules in Java and in the browser.

**D2. A title is a small grid.** Columns: width auto or fill, alignment start, center or end. Rows: height auto or a
fixed number of pixels. Cells: placed by row and column, with row and column spans and an optional box.

**D3. Three run kinds.**
- *Text:* a `DynamicValue2` value (literal, `=expr`, `$(var)`), an optional number or date format, font, colour, and
  the text to show when the value is null.
- *Symbol:* up, down, auto, dot, flat or info. Its size follows the run's font size. Auto takes its direction from
  the sign of the run's driver (D4). Info carries tooltip text (D12). A symbol run has no polarity: a standalone
  symbol takes its colour from its own highlight, or inherits (N13).
- *Badge:* a text run with an optional leading symbol, inside a pill box. A delta badge has a polarity, higher is
  better (default) or higher is worse, which seeds its highlight so rising latency shows ▲ in red without the author
  writing the conditions backwards. It can show a visible state word ("Worse", "On track"): the name of its
  matching highlight.
- *Run colour:* inherited (D8), fixed, a tone (N3), or bound to a chart series: the run names a measure or dimension
  value, and the colour is looked up in the chart's colour frame at resolve time ("coloured words as legend"). A
  series-bound text run should sit next to a dot symbol of the same colour, so the link never rests on hue alone.
- No images and no per-run links in Phase 1. The existing title hyperlink still applies to the whole title. No key
  run and no swatch symbol.

**D4. Data-driven colour reuses highlights.** Each run can carry a `HighlightGroup` of `TextHighlight`s (foreground,
background, font), evaluated the way `OutputVSAssemblyInfo.updateHighlight` evaluates a Text's: replace variables,
set the query sandbox, then `findGroup(driver)`.
- Every run has a `driver` (`DynamicValue2`, on the base `TitleRun`), defaulting to "same as value". The highlight
  tests the driver, so a sentence run can turn red on a number it doesn't show. (Without a driver, "< X" against a
  sentence compares text and never matches.)
- The threshold X keeps the condition dialog's options: a constant, a `$(var)` (a parameter or an input's value), or
  a JavaScript expression in dashboard scope.
- *Badges:* a badge's own driver tests its box highlight; its leading symbol's driver defaults to the badge's.
- *Unset threshold:* a threshold variable with no value counts as no match, so nothing is coloured. (Today's plain
  Text highlight counts it as a match: `Condition` skips the condition and treats it as true.)
- *Runtime copy:* condition types are set on a runtime copy, never on the stored highlight. (Today's
  `updateHighlightCondition` changes the stored group.)
- *Prompt:* run highlight variables join the chart's open-time prompt.
- *Colour alone:* when a text run's colour comes from a driver its words don't show, the dialog suggests adding a
  symbol or a state word.
- *Missing and zero data:* a null value shows the run's null text (an em dash by default); a zero shows as zero; a
  negative shows its sign and an auto symbol follows it; a null driver gives a flat symbol and the default colour. A
  percent change whose prior value is missing or zero shows the null text and hides its comparison label. NaN and
  ±Infinity count as null everywhere, so a division by a zero prior shows the null text. The comparison label hides
  through "hide when empty" (N11): its driver is set to the percent change.

**D5. Fitting a row.** When a row is too wide:
- cells marked "hide when narrow" are dropped first;
- then the last text run in the fill column is cut off with an ellipsis;
- auto and end columns keep their widths, and their cells end at the title's end, or at the way back of an enlarged
  chart. The last column gives way first and can vanish. Text ends in an ellipsis. A value run shrinks, then goes
  compact. A value or badge that still has no room goes together with what follows it on the line. If nothing but
  symbols is left on the line, the first value or badge, else the first bar, stays instead: a value as "…", never part
  of its digits, a badge with its text cut, a bar drawn narrower. A title whose lines all show keeps its layout.
  (Before this, auto and end columns were never cut and ran past the title's end.)

Value runs are the exception: a text run marked "value run" is never cut off. Its font shrinks to fit, down to a
minimum (N5), then its number format switches to compact (4.82M). A label cell can opt in to "wrap, up to 2 lines":
it wraps at a word boundary, D6 grows the row, a third line's worth ellipsizes on line 2, and value runs still never
wrap. All of this is decided on the server with font metrics (N7).

**D6. Title height is automatic in rich mode.** The lane height is the sum of the row heights plus padding. An
explicit author height (`userTitleHeight`) wins; the density lane height (`VSDensityDefaults.titleHeight(ctx)`) is
the minimum; the chart body still starts below the lane. A wrapped label cell counts both lines. The server computes
the height, so the browser and exports agree before anything is drawn. Plain to rich clears `userTitleHeight`, and
rows taller than an author height clip at the lane's bottom (N14).

**D7. Opt-in, backward compatible, no migration.**
- Plain to rich creates one row with one fill cell holding one text run that carries the current title value
  (literal, expression or variable, unchanged). Its hidden ID is `title` (N9). It is lossless.
- Rich to plain flattens all runs into one string after a confirmation, because it loses information. My call: if
  the title is still a single text run, its value goes back unchanged; otherwise the plain title becomes the
  flattened text (N17) as a literal.
- No migration of existing dashboards. A test-only migration of Text objects positioned over a chart may come later.

**D8. Runs inherit the title format.** A run's font and colour default to the TITLE format, so the format pane, the
format painter and format.css TITLE rules keep working. The lane's border, background and padding stay on the TITLE
format.

**D9. Values resolve on the server; one Java painter draws every export.** The server evaluates expressions and
highlights and sends a resolved model. `RichTitlePainter implements Painter` lays out and paints the same resolved
model: text through `Common.paintText`, symbols as `Path2D` shapes, boxes as round rectangles. Tabular figures: N6.

**D10. One spoken sentence.** The resolver builds one accessible sentence from the runs in reading order, symbols
spoken by meaning ("Revenue, 4.82 million, up 12.4% vs Q2, target 4.50 million"). A badge with polarity also says
better or worse. The browser sets it as the title's `aria-label` and hides the individual runs from screen readers.
Authors can override it (`altText`). PDF writes it as alternative text where the exporter supports it. A text run
whose colour comes from a driver its words don't show adds nothing to the sentence.

**D11. Date-comparison presets: Phase 2.**

**D12. Info tooltips are screen-only.** An info symbol is a real focusable button; its tooltip opens on hover and
focus, closes on Escape and never traps focus. Exports skip the icon; an "Export info text as footnote" option on the
title appends the tooltip text in small type below the chart instead. Where the footnote goes: N16.

**D13. The title takes the full lane.** A rich title reserves no width for the toolbar strip; on hover the strip
overlays the top-right corner of row 1, drawn on the lane's background. See N2 for how this works on today's epic.

**D14. Localization is per literal run.** Each literal text run gets its own text ID, keyed by chart name plus run
ID, looked up the way `TitleInfo.getTitle` looks up the whole title today. Expression and variable runs are never
translated. An author-written spoken sentence gets its own text ID. Run IDs are part of the stored contract: assigned
at creation, hidden, never renumbered or reused, kept when runs are reordered or moved between cells. Where authors
assign the text IDs: N15.

**D15. Size caps in the dialog only.** At most 6 rows, 4 columns and 12 runs per cell. Loading XML and script are not
capped.

**D16. Warn about fonts and glyphs the server doesn't have.** The dialog warns on a run whose font the server's Java
runtime lacks, and on a text run containing a character the server font can't draw (in the survey, →, ▲, ▼ and ★
exported as empty boxes). A typed ▲ or ▼ is pointed to the up or down symbol.

**D17. Six symbols.** Up, down, auto, dot, flat, info. Other requests (star, warning, check, cross, flag, →) wait for
the Phase 3 icon run; until then a typed → or ★ gets the D16 glyph warning.

**D18. A missing series falls back to the inherited colour.** A series-bound run whose value isn't in the current
data uses the inherited title colour, or hides if set to "hide when empty" (N11; an absent series counts as empty).
Never a palette colour (it could point at the wrong series). The dialog notes that series binding is most reliable with a fixed colour mapping.

**D19. Suggest hiding the legend; never hide it automatically.** When every series in the current data is named by a
series-bound run, the dialog offers a one-click "Hide legend".

**D20. One editor dialog** (detail in §6).

**D21. Run expressions use the dashboard script scope.** A run's `=expr`, value or driver, is evaluated like today's
chart title: in the dashboard script scope with the chart as `this`. It can use the chart's own aggregated data
(`data['Sum(Revenue)']`, after top-N, conditions and selections), any other assembly (`Text3.value`, `Chart2.data`,
`Table1.table[r][c]`), any worksheet data block by name, even an unbound one, with a filter
(`count(Invoices['Status?field["Status"] == "open"'])`; it sees the dashboard's selections but not the chart's own
conditions or top-N), and `runQuery('ws:…')` (ignores selections, not refreshed by them). The dialog recommends a
Text bound to a single aggregate value (`TextN.value`): the aggregate runs in the query, can use the materialized
view, and honours its own conditions, selections and brushing. `Table['col?cond']` is for small tables only (every
detail row, about 30 ms per 4,000 rows, no MV). Two traps to document: `sum(table,'col','cond')` returns 0 in
dashboards, and `sumif` needs a numeric criteria range.

### 4.3 Decisions of 2026-12-10

**N1. Modern-marked charts only.**
- The gate is the chart's own mark (§3).
- On an unmarked chart, the "Rich title…" button, the context-menu item and the double-click entry don't exist.
- A chart that loses its mark keeps its rich title in the XML but doesn't draw it. The title shows the rich title
  flattened to one line (the D7 flattening, at runtime, nothing deleted), in the browser and in exports. Marking the
  chart again brings the rich title back. Not the stored plain title, which may be stale or "Chart".

**N2. The kebab is hover-only on rich-title charts.** On today's epic the kebab is resident in the title lane on
devices that can hover (`mini-toolbar.component.ts`, `kebabResident`), so D13's assumption doesn't hold yet. For a
chart with a rich title:
- in the viewer and preview, on a device that can hover, the kebab becomes the last action inside the hover-only
  strip (the existing non-resident path), so row 1 uses the full lane width;
- the strip also shows while anything in the chart has keyboard focus;
- touch devices are unchanged (no kebab in the lane; the page-level mobile toolbar serves them);
- the composer is unchanged (its toolbar floats over the assembly, not in the lane);
- exports never draw the strip;
- plain-title charts beside it keep their resident kebab;
- a hidden rich title means no lane, so today's corner kebab applies.

**N3. Tones for the colours the feature picks.** Colours the feature fills in follow light and dark; colours the
author picks stay as picked.
- Tones: `good`, `bad`, `warning`, `muted`, `neutral`.
- Each has a light and a dark value. Light values follow the boards (for example a good pill `#E7F5EC` with `#146C2E`
  text). Dark values are chosen so text reaches at least 4.5:1 against the dark card (`#252428`,
  `VSObjectChromeDefaults`) and pill text against its pill. Hues should stay in the family of the existing status
  colours (`VSObjectChromeDefaults` `TRAFFIC_LIGHT`).
- The feature uses tones for: the green and red that polarity seeds into a badge's highlight (which its leading
  symbol follows), a badge's default pill, the state word, and the muted colour for secondary text. A standalone
  symbol gets no tone of its own (N13).
- Storage holds the tone's name, never its hex value, for run colours, cell boxes and run highlights. The resolver
  picks the value from the chart's `VizContext.dark`. A tone picked in a run's highlight is stored with that
  highlight; picking a custom colour there clears it. (`TextHighlight` stores plain `Color`s today, so this needs a
  small extension; the form is left to the builder.)
- Colour pickers in the dialog show the tones first, then custom colours.
- Exports match the screen. Spreadsheet formats, which paint no page background, use the light values, the same way
  `AbstractVSExporter.applyDarkOptOutInPlace` restores the title's near-black.
- Series-bound colours follow the chart palette, unchanged.

**N4. Auto title carries over to literal runs.** Since #9070 and #9221, a modern chart's plain title follows its
binding while it still reads "Chart" or the text `ChartAutoTitle` made from the previous binding. The same text test
applies to every literal text run of a rich title: when the binding changes, a run that still reads "Chart" or the
previous auto text gets the new one. A run the author edited, or made an expression or a variable, no longer matches
and is left alone. Nothing new is stored. The plain title value updates as today. The wizard's temporary chart and
unmarked charts are skipped, as today.

**N5. The value-run floor.** A value run never shrinks below the TITLE format's font size, and never below 10 px; at
the floor it switches to the compact format. A headline number smaller than its own label reads wrong.

**N6. Tabular figures come from the font.** Java2D cannot request OpenType `tnum`, and
`docs/superpowers/specs/lookfeel/visualization-phase9c-item6-tabular-numerals.md` measured `font-variant-numeric:
tabular-nums` as a no-op on every font tested. The default font, Roboto, already has equal-width digits in the
browser and in the server image. So no run asks for tabular figures in the browser or in the painter; equal-width
digits come from the font, and the screen and the export stay identical.

**N7. The server decides the text; the browser draws exactly that.**
- The server decides every column width, row height, line break, ellipsis point, shrunk size and compact format,
  using Java font metrics, and sends the result.
- The browser places each cell, line and run at the position the server computed, with the lines already broken
  and already ellipsized. It never wraps or ellipsizes on its own (`white-space: pre`, no `text-overflow`). (Not a
  CSS grid: a grid puts its gap beside an emptied column, where the server's layout leaves none.)
- If the browser's web font draws wider than the server measured, the cell clips at its edge instead of re-wrapping.
  The D16 font warning is what alerts the author.

**N8. The dialog is the authoring surface.** The XML needs exact round-tripping but no outside-author reference. The
preview says when it is showing a data sample: the composer runs in live mode, so for a worksheet with design max
rows its totals can differ from the viewer.

**N9. A chart script that sets `title`.**
- Writing `title` from a chart script sets the runtime value of the run with ID `title` (the one plain-to-rich
  created). The rest of the rich title keeps working.
- If that run was deleted, the write is ignored, and the dialog shows a note whenever the chart's own script assigns
  `title`.
- Reading `title` returns the flattened text.

**N10. Script properties: Phase 2.** Phase 1 already makes titles data-driven without script (expressions, drivers,
highlights, the `title` write), it is already the largest phase, and script access needs a run handle best designed
with the finished dialog. Stable run IDs (D14) are all Phase 1 needs. The Phase 2 set is in §11.

### 4.4 Calls made after the design review (2026-12-10)

An independent read of this document as a builder raised eight questions. Each is settled below as my call; the owner
can overrule any of them.

**N11. "Hide when empty" replaces "hide when absent".** One run flag. A run hides when its driver (or its value, when
the driver is unset) resolves to null, NaN or ±Infinity; for a series-bound run, an absent series counts as empty
(D18). A comparison label such as "vs Q2" hides with its delta by setting its driver to the percent change and ticking
"hide when empty". It is in the Run pane.

**N12. The chart property dialog and the rich title.** The chart property dialog's OK writes the plain title today
(`ChartPropertyDialogService` sets `setTitleValue(titlePropPaneModel.getTitle())`).
- On a marked chart with a rich title, the Title field in `title-prop-pane` is read-only and shows the flattened text
  beside the "Rich title…" button, and the property dialog's OK no longer writes the plain title.
- Opened from the property dialog, the rich-title dialog hands its result back, and the property dialog applies it on
  its own OK, as one undoable change. Opened from the context menu or by double-click, it applies on its own OK.
- Plain to rich from inside the property dialog seeds from the field's current text, applied or not.
- On an unmarked chart with a stored rich title (N1), the Title field shows the flattened text. Changing it and
  pressing OK asks before replacing: yes removes the rich title and stores the new plain title; no keeps the rich
  title and drops the field change.

**N13. Standalone symbols have no polarity.** Colouring up as good and down as bad would bring back the
rising-latency problem polarity exists to solve. A standalone symbol (not a badge's leading symbol) takes its colour
from its own highlight, with tones offered in the picker, and inherits otherwise. The dialog seeds nothing for it.
Matches design board 2 (the auto symbol's red/green comes from its highlight).

**N14. Author height.** Many charts carry `userTitleHeight` without anyone having chosen it: files saved before the
flag existed derive it from a non-default height. Plain to rich clears it, so the automatic height (D6) applies.
Dragging the title's resize handle afterwards sets it again. When rows are taller than an author height, they clip at
the lane's bottom edge (as N7 clips cells), and the dialog's preview notes that the title is taller than its set
height.

**N15. Translation keys for runs.** Today authors assign text IDs in the dashboard's Localization pane, which lists
fixed parts per assembly (`VSAssemblyInfoHandler.getLocalizationComponents`; for a chart: Title, the axis titles and
legend titles).
- For a marked chart with a rich title, the pane also lists each literal text run and the author-written spoken
  sentence under the chart, labelled by the run's current text ("Title: Revenue"). The hidden run ID is used only in
  the key.
- The `title` run uses the existing whole-title key ("Title"), so a translation assigned before conversion keeps
  working.
- In rich mode `TitleInfo.getTitle`'s whole-title lookup applies to the `title` run only, never to the whole title.

**N16. The info footnote stays inside the chart's bounds.** It is drawn as a band at the bottom of the chart's own
area in exports, and the plot shrinks to make room. Dashboards are absolutely positioned, so drawing below the bounds
would overlap whatever sits there. The band takes at most a third of the chart's height; text beyond that ellipsizes.

**N17. The flattened text.** Used for an unmarked chart's title (N1), a script read of `title` (N9), rich to plain
(D7), and the client model's `title` (tooltips).
- Reading order: rows top to bottom, cells by column, runs in order.
- Text runs in a cell are joined as written, because authors type their own spaces ("=abs(delta)" then " pts", as
  on design board 2); symbols and badges are set off by a space. Cells and rows are joined by " · ", and an empty
  cell adds nothing.
- Up, down and flat symbols become words ("up", "down", "no change"), never ▲/▼ (they draw as boxes in some server
  fonts, D16); dot and info symbols are dropped.
- A badge gives its leading symbol's word, its text, and its state word when shown.
- Values are formatted, null text included; hide-when-narrow cells are included (flattening ignores width); runs
  hidden by N11 are left out; tooltip text is left out; literal runs are translated.

**N18. A run can start a new line in its cell.** Found while planning slice 1: pattern C's pill shows "98.2%" over
"SLA" inside one cell, and nothing in the model stacked runs (wrapping is for long labels, not this). A run gets
`breakBefore` ("start a new line" in the Run pane): it and the runs after it go on the next line of the same cell.
Lines stack; the cell's height is the sum of its lines; each line takes the cell's alignment; a row's baseline
alignment uses each cell's first line. The one-line text joins a cell's lines with a space.

**Bookmarks.** The rich title is design content, like the plain title's value, which the chart's bookmark state
doesn't store either. Restoring a bookmark keeps the current rich title and re-evaluates its runs against the
restored selections and parameters.

## 5. Model

```
// inetsoft.uql.viewsheet.internal.richtitle (new package; no dependency on chart types)
RichTitle
   List<TitleColumn> columns   // width AUTO | FILL; align START | CENTER | END
   List<TitleRow>    rows      // height AUTO | px; vAlign
   List<TitleCell>   cells     // row, col, rowSpan, colSpan, hideWhenNarrow,
                               // maxLines (1, or 2 for a wrapping label cell, D5)
   DynamicValue2 altText       // optional override of the spoken sentence (D10)
   boolean infoFootnote        // export info tooltips as a footnote (D12)
TitleCell
   CellBox box                 // optional: background, foreground (RunColor), radius, Insets padding
   List<TitleRun> runs
TitleRun (abstract)            // String id (hidden, stable; "title" for the run plain-to-rich made)
                               // StyleFont font?, RunColor fg?, HighlightGroup highlight?,
                               // DynamicValue2 driver? (null = same as value), boolean hideWhenEmpty (N11),
                               // boolean breakBefore (N18)
   TextRun                     // DynamicValue2 value, String format, String nullText,
                               // boolean valueRun (shrink to fit, never ellipsize)
   SymbolRun                   // SymbolShape shape; DynamicValue2 tooltip (INFO only)
   BadgeRun                    // TextRun text, SymbolRun leading?, CellBox box, Polarity polarity,
                               // boolean showStateWord
RunColor                       // FIXED(Color) | TONE(Tone) | SERIES(field, value?); null = inherited
Tone                           // GOOD | BAD | WARNING | MUTED | NEUTRAL
SymbolShape                    // UP | DOWN | AUTO | DOT | FLAT | INFO
Polarity                       // HIGHER_BETTER | HIGHER_WORSE
```

- XML is written under the existing title element as `<richTitle>` with `<column>`, `<row>`, `<cell>`, `<text>`,
  `<symbol>`, `<badge>` children and the existing `HighlightGroup` serialization; attribute names are the builder's.
- Every run's value, driver, tooltip and the title's `altText` are returned from `TitleInfo.getViewDynamicValues()`,
  so `ChartVSAssemblyInfo.getDynamicValues()` runs them exactly like the plain title, and they take part in
  `resetRuntimeValues`, `renameDepended`, clone and equals.
- The series-colour lookup sits behind an interface that only a host with a colour frame implements; the KPI card
  mode will share the package without it.

## 6. Editor dialog (D20, with N3, N8, N9)

One modal, opened from the title's context menu, from a "Rich title…" button in `title-prop-pane` (as hosted by the
chart's general pane), and by double-click on a rich title in the composer. Marked charts only (N1). Five regions,
top to bottom:
- **Preview.** The title over current data, with its width and computed height, drawn from the same resolver (D9).
  It notes when the data is a sample (N8).
- **Structure pane** (left). Column list (fill or auto, alignment) and a tree of rows with their runs. Buttons add a
  text, symbol or badge run, move a run up, and delete. Add buttons are disabled at the caps (D15), with a tooltip
  saying why.
- **Run pane** (right). Text / symbol / badge switch, then: value with a formula editor that recommends a scalar-bound
  Text and documents the two traps (D21); text when empty; number or date format; font (title font by default); "value
  run"; "hide when empty" (N11); "start a new line" (N18). A Driver input ("same as value" by default) appears when the run has a highlight or
  "hide when empty" is on. A badge adds its leading
  symbol and driver, polarity and "show state word". A symbol adds its shape; info adds tooltip text. A chart host
  also offers series-colour binding with the D18 note. Colour pickers show tones first (N3). Run IDs are never shown.
- **Highlight.** The run's conditions, each with a preview of its result. "Edit conditions…" opens the existing
  condition dialog, showing one field, "Driver", typed from what the driver evaluates to (a fallback type when it
  evaluates to nothing in the editor).
- **Cell.** The selected cell's box (background, text colour, radius), row span, column span, "wrap, up to 2 lines"
  for a label cell, "hide when narrow".

Notes and warnings in the dialog: the font and glyph warning on the run (D16), the colour-alone suggestion (D4), the
"Hide legend" suggestion (D19), the sampled-data note (N8), and the note when the chart's script assigns `title` and
the `title` run is gone (N9).

Footer: "Convert to plain title…" (D7), Cancel, OK. OK applies the whole edit as one undoable change through a new
`changeRichTitle` event beside `ComposerObjectService.changeTitle`; opened from the chart property dialog, it hands
its result to that dialog instead (N12). Cancel discards. Tab order follows the regions; Escape cancels. The preview
notes a title taller than its set height (N14).

## 7. Where it lands

| Layer | Change |
|---|---|
| Storage | `TitleInfo.richTitle` with XML write and parse, clone, equals, `getViewDynamicValues`, `resetRuntimeValues`, `renameDepended`. `ChartVSAssemblyInfo.getRichTitle()` / `setRichTitle()`. |
| Renames | `renameDepended` covers assembly names in values and drivers (as `TitleInfo.renameDepended` does today through `VSUtil`). Extend `AssetWSDependencyTransformer` (today `renameVSAndAssemblyScript` rewrites only `assemblyInfo/script` and `initScript`) so that renaming a worksheet table or column also rewrites rich-title run values and drivers. |
| Runtime | `RichTitleResolver`: `RichTitle` plus the sandbox gives a `ResolvedRichTitle`: evaluated values, highlights on runtime copies, tones for the chart's look, the layout (N7), the height (D6), the spoken sentence. |
| Auto title | `ChartAutoTitle.sync` also updates matching literal runs (N4). |
| Script | `ChartVSAScriptable`'s `title` property: write goes to the `title` run, read returns the flattened text (N9). |
| Client model | `VSChartModel.richTitle` (resolved), set only for a marked chart with a rich title. `title` then carries the flattened text for tooltips and accessibility. An unmarked chart with a stored rich title sends no `richTitle` and the flattened text as `title` (N1). |
| Browser | A `vs-rich-title` component (cells at the server's rectangles, N7) inside `vs-title`'s display div, so lane chrome, selection and the resize handle are unchanged. Symbols as inline SVG with `aria-hidden`; the title's `aria-label` is the spoken sentence; info symbols are buttons with tooltips. In rich mode double-click opens the dialog. Kebab residency off for rich-title charts (N2: `kebabResident`, `abstract-vs-actions`, `vs-object-container`). |
| Composer | `rich-title-dialog` (§6); entry points; `changeRichTitle` with undo on the existing undoable path. `title-prop-pane` and `ChartPropertyDialogService` follow N12. |
| Localization | `VSAssemblyInfoHandler.getLocalizationComponents` lists a rich chart's literal runs and spoken sentence; `TitleInfo.getTitle`'s whole-title key goes to the `title` run (N15). |
| Export | In `AbstractVSExporter`'s chart branch (today the title is drawn through a temporary `TextVSAssembly`), a rich title keeps that text box with empty text, so the lane's background, border and hyperlink draw exactly as today, then `writeRichTitle` paints `RichTitlePainter` into a transparent image over the lane's content box. Only SVG/PNG and PDF reach an image through `getHelper()`, so HTML, Excel and PPT override the image write with their own picture calls (Phase 1 is still images in every format). Spreadsheet formats use light tone values (N3). The info footnote is a band inside the chart's bounds, and the plot shrinks for it (N16). |
| Print layout | In `VsToReportConverter.addChart`, the title text box keeps empty text for the lane chrome, and a `PainterElementDef` holding a `RichTitlePainter` sits over its content box. |

## 8. Approaches considered

- **A. One slice at a time, end to end (chosen).** Slice 1 takes text runs through every layer, so the risky promise
  that screen and export match is proven on real code first; then the dialog's frame; then one feature per slice
  through every layer. Each PR can be tried by hand in the viewer and the composer. Cost: each PR touches Java,
  Angular and export, so reviews are broader.
- **B. Layer by layer** (model, server layout, browser, export, dialog). Each PR stays in one area, but nothing can be
  seen or authored until late, and a mismatch in the resolved model shows up only when the browser and the painter
  consume it.
- **C. A throwaway parity spike, then A.** Safest on the one risk, but slice 1 of A tests the same thing on real
  code, so the spike mostly repeats it.

The owner chose A on 2026-12-10.

## 9. Slices

Each slice is one PR into `epic-74519` (a slice may split further if review needs it). Each ends with its own
automated tests and a short hand check in the viewer and the composer, light and dark, at the three densities.

1. **Text runs end to end.** The model package, XML, `TitleInfo`/`ChartVSAssemblyInfo` storage and dynamic values;
   the N1 gate and the unmarked fallback with the N17 flattened text; the resolver and layout for text runs (columns,
   rows, spans, alignment, ellipsis in the fill column, hide when narrow, D6 height, N14 clipping);
   `VSChartModel.richTitle`; `vs-rich-title`;
   `RichTitlePainter` and `writeRichTitle` for every format; print layout. Titles come from XML fixtures. Checks:
   byte-identical output for charts without a rich title; browser cell edges and lines match the PNG and PDF exports
   within 1 px per cell edge.
2. **Dialog frame.** The dialog's preview, structure pane, text-run pane, cell pane (box, spans, hide when narrow),
   caps; `changeRichTitle` and undo; plain to rich (run `title`, clearing `userTitleHeight`, N14) and rich to plain;
   the three entry points, marked charts only; the chart property dialog interplay (N12); N2 kebab behaviour; the N8
   sample note.
3. **Symbols, badges and tones.** Symbol runs (up, down, auto, dot, flat) in the browser and the painter; badge runs
   (leading symbol, pill, polarity, state word); the N3 tones, storage by name, the dark values, spreadsheet light
   values; the run pane for symbols and badges; tone-first colour pickers.
4. **Highlights and drivers.** Run highlights with drivers, runtime copies, unset threshold = no match, prompt
   variables, badge box and leading-symbol drivers, polarity seeding with tones, null/zero/negative/NaN rules, "hide
   when empty" (N11); the highlight region and the "Driver" field; the colour-alone suggestion.
5. **Fit.** Value runs shrink to the N5 floor, then compact format; the 2-line wrap for label cells with row growth;
   checks that the browser and every export break at the same word and that a wider browser font clips (N7).
6. **Series colours, info and speech.** Series-bound colours behind the host interface, D18 fallback and hide when
   absent, the D19 "Hide legend" suggestion; the info symbol (button, tooltip, footnote band inside the chart's bounds,
   N16); the spoken sentence, `altText`, PDF alternative text where supported.
7. **Lifecycle.** Assembly renames and worksheet table and column renames in values and drivers; per-run localization
   in the Localization pane (D14, N15); auto title on literal runs (N4); the script `title` write and read and the
   dialog note (N9); bookmarks keep the rich title and undo restores it.
8. **Authoring aids.** The D16 font and glyph warnings, the typed ▲/▼ pointer to symbol runs, the D21 formula-editor
   recommendation and traps.

## 10. Verification

From the engineering spec:
- For each gallery pattern, the browser and the PDF, PNG, Excel and PPT exports match within 1 px per cell edge.
- The delta driver at +, −, 0 and null gives the right symbol, highlight and null text.
- At the minimum width, hide-when-narrow cells drop first, then the fill column ellipsizes, and auto and end columns
  are untouched.
- A chart without a rich title has byte-identical XML, model JSON and export output against the current build.
- Plain to rich round-trips the title value; rich to plain asks before flattening.
- The format painter and format.css TITLE rules restyle runs that have no font or colour of their own.
- Renaming an assembly, a worksheet table or a worksheet column used in a run's value or driver updates the run.
- Undo restores the rich title; restoring a bookmark keeps the current rich title and re-evaluates its runs.
- A series-bound run changes colour when the palette or colour mapping changes, in the browser and in export; a
  filtered-out series gives the inherited colour, or hides the run when set to.
- A higher-is-worse badge shows ▲ red for an increase and ▼ green for a decrease.
- A value run that is too wide shrinks to its floor, then switches to compact format, and is never cut off.
- A percent change with a missing or zero prior value shows the null text and hides its comparison label; a zero
  shows as zero.
- A screen reader announces the title as one sentence; the info button is reachable by Tab and opens its tooltip on
  focus.
- With "export info as footnote" on, PDF shows the tooltip text below the chart; with it off, no info icon appears in
  any export.
- A literal run with a translation shows the translated text; an expression run beside it is untouched; reordering
  runs keeps every run ID.
- A run using a font the server lacks, or a glyph its font can't draw, shows the dialog warning.
- "Hide legend" is offered only when every series in the data is named by a bound run, and the legend changes only
  when the author clicks it.
- A wrapping label cell breaks at the same word, and its row grows by the same height, in the browser and every
  export.
- A sentence run turns red when its driver is below X, and keeps the default colour when the threshold variable has
  no value.
- A badge's box highlight follows its driver; its leading symbol follows the same driver unless it sets its own.
- A run expression reads another assembly, an unbound worksheet table and a scalar-bound Text, and refreshes when the
  dashboard's selections change.

Added on 2026-12-10:
- **N1:** an unmarked chart shows no dialog entry; an unmarked chart with a stored rich title draws the flattened
  text, in the browser and in exports; marking it again restores the rich title.
- **N2:** in the viewer on a hover device, a rich-title chart's kebab appears only on hover or keyboard focus, and
  row 1's end column is fully visible otherwise; a plain-title chart beside it is unchanged; touch and the composer
  are unchanged.
- **N3:** on a dark chart, polarity colours, badge pills, state words and muted runs use the dark tone values and
  reach 4.5:1; author-picked colours are unchanged; Excel uses the light values; the XML stores tone names.
- **N4:** rebinding a chart updates a literal run that still reads "Chart" or the previous auto text, and leaves an
  edited run alone.
- **N5:** a value run never drops below the title font size or 10 px.
- **N7:** when the browser's font is wider than the server's, the cell clips; it never re-wraps or re-ellipsizes.
- **N8:** the preview says when it shows sampled data.
- **N9:** a chart script's `title = "x"` shows x in the `title` run; reading `title` gives the flattened text; with
  the `title` run deleted, the write is ignored and the dialog shows the note.
- **N11:** a "vs Q2" label whose driver is the percent change hides when the prior value is missing or zero; a
  division by zero shows the null text, never "Infinity" or "NaN".
- **N12:** with a rich title, the chart property dialog's OK leaves the rich title as the nested dialog left it;
  converting to plain inside it is not overwritten by the old field value; on an unmarked chart, editing the Title
  field asks before replacing the stored rich title.
- **N13:** a standalone auto symbol with no highlight takes the inherited colour.
- **N14:** converting a chart whose `userTitleHeight` was derived gives the automatic height; a dragged height smaller
  than the rows clips them and the preview says so.
- **N15:** a literal run's translation assigned in the Localization pane shows in the viewer; a translation assigned
  to the plain title before conversion still shows on the `title` run.
- **N16:** with the footnote on, the exported plot shrinks and the footnote never overlaps an object below the chart.
- **N17:** the flattened text of each gallery pattern matches the N17 rules, and contains no ▲ or ▼.

## 11. Later phases

**Phase 2:** vector painting in PDF and SVG; the HTML export grid; native PPT text boxes per cell; the progress run;
cell-box highlights (`HighlightGroup` on a cell box, tested on its own driver); the date-comparison presets (D11); and
the script API:
- each run gets an editable **Name** in the Run pane, unique within the title, separate from the hidden ID (renaming
  never breaks translations); defaults `text1`, `symbol1`, `badge1`; the run plain-to-rich made is named `title`;
- `Chart1.titleRun("name")`, `Chart1.titleCell(row, col)`, `Chart1.titleAltText`;
- every run: `value`, `driver`, `visible`, `color` (hex, tone name or series), `font`; text runs: `format`,
  `nullText`; symbol runs: `shape`, `tooltip`; badges: `polarity`, `showStateWord`; cells: `visible`, `background`,
  `foreground`, `maxLines`;
- no structural changes from script (no adding or removing rows, cells or runs);
- runtime-only values; a matching highlight still wins over a scripted colour; script-editor autocomplete entries.

**Phase 3:** the icon run (a closed icon set); table and crosstab titles on the same `TitleInfo.richTitle`; an
optional chart footer on the same model (source, notes, byline, "last updated").

**Later, unscheduled:** a test migration of Text objects positioned over a chart into its rich title.

## 12. Outside this feature

- **Chart-legend option.** Places the chart's own legend in the title lane. Its requirements come from the survey:
  positions (end column of the title or subtitle line, centred across both rows, or its own row, left-aligned or
  centred), legend order and aliases, line-style swatches, wrapping. It must decide how its row joins the D6 height
  and how an end-column legend shares the corner the hover strip overlays (N2, D13).
- **KPI card mode of the Text object.** Shares this model, resolver, painter, dialog, driver and unset-threshold
  rule; differs in scope (the binding's named fields), in format (the Text format, D8) and in height (rows only, no
  density seeding).

## 13. Left to the builder

- XML element and attribute names; the resolved model's JSON shape.
- The tone hex values, within N3's contrast rule and hue family.
- How a tone is stored with a run highlight (N3).
- The layout algorithm's internals, as long as it follows D5, D6 and N7.
- The dialog's component breakdown.
- The tooling for the 1 px parity checks.
- Further splitting of a slice into PRs.
