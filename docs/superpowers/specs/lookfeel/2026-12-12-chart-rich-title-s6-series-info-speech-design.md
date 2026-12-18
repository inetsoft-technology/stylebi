# Chart rich title, slice 6: series colours, the info symbol and its footnote, the spoken sentence

Feature #83691 (Epic #74519, Look and Feel). Date 2026-12-12. Status: approved by the owner on 2026-12-12.

This document adds slice 6 to the approved Phase 1 design,
`docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md` (the "Phase 1 design"), and builds on
the approved slice 2-5 designs (`…-s2-dialog-design.md`, `…-s3-symbols-badges-tones-design.md`,
`2026-12-11-chart-rich-title-s4-highlights-drivers-design.md`, `2026-12-11-chart-rich-title-s5-fit-design.md`, same
folder). Everything there still holds unless this document says otherwise. Read Phase 1 design §4.2 D2, D3, D10,
D12, D13, D17, D18, D19, §4.3 N2, N7, N11, N13, N16, N17, §5, §6, §7, slice 4 design §3.1 Q2, §3.2 C1, C4, C8, and
slice 5 design §3.2 C1, C10, C11, C12 before this.

Code references were checked against `feature-83691` at `4b4f7f56f8` (slice 5 complete, hugging-box follow-up).

## 1. Intent

Three things a chart title on the design boards does that a rich title cannot yet do:

- **Coloured words as legend.** "● West pulled ahead of ● East in Q3": the words take the colours the plot gives
  their series, follow palette and colour-mapping changes, and let the author hide the legend. A dot beside each word
  keeps the link when colour can't be seen.
- **A definition behind an icon.** "Net revenue retention ⓘ 112%": the icon is a real button whose tooltip explains
  the metric on hover and keyboard focus. Exports can't hover, so they leave the icon out, or print the definitions as
  a footnote inside the chart when the title asks for it.
- **One spoken sentence.** A screen reader today reads a rich title run by run ("Revenue", "$4.82M", an unlabelled
  graphic, "12.4%"...). Slice 6 gives the whole title one sentence, symbols spoken by meaning, which the author can
  replace, and which PDF, HTML, Excel and PowerPoint carry as alternative text.

## 2. Goals, non-goals, anti-goals

**Goals**
- A text run or symbol can take the colour of a chart series (a measure, or a value of the colour field). The colour
  is always the one the built plot and its legend use, in the browser and in every export, and it follows palette and
  mapping changes.
- An absent series gives the inherited colour, or hides the run when "hide when empty" is on (D18, N11); a hidden run
  takes no space, exactly like slice 4's collapse, decided before the plot so the layout never jumps.
- The dialog offers "Hide legend" when every colour series in the data is named by a bound word (D19), applied with the
  title as one undo step.
- An info symbol (D17) is a focusable button with a tooltip in the viewer and preview; exports leave it out; with
  "Export info text as footnote" on, every export and print add a footnote band inside the chart's bounds and the plot
  shrinks for it (N16).
- The title has one spoken sentence (D10), overridable by the author (`altText`), used by screen readers in the
  browser and written as alternative text where the export format supports it.

**Non-goals (slice 6)**
- Series colour on badges, highlight-rule colours or cell boxes (§3.1 P1).
- A legend placed in the title area or row: a separate feature, to be added to the legend properties (owner, 12-12).
- Renames of a series field or value, translation of tooltip text and of the author's sentence (slice 7); glyph
  warnings (slice 8); Phase 3 icons.
- Footnote text in the browser; a footnote band in the dialog preview.
- Changing how the plot or the legend chooses colours.

**Anti-goals: it fails if any of these happen**
- A chart without a rich title changes in any byte: XML, model JSON (including the chart-areas reply), title height,
  plot size, export output, print output. It does no extra work either (no extra query, no series bookkeeping).
- A bound word shows a colour the plot doesn't give its series, or a palette colour for a series that isn't there
  (D18: it could point at the wrong series).
- A rich title's layout changes when the plot arrives (colour may change then; position and size never).
- The info button is unreachable: by mouse because the hover strip covers it (§3.1 Q4), or by keyboard in the viewer,
  with accessibility mode on or off (§3.1 Q7).
- An info icon appears in any export, or the footnote band overlaps the plot or anything outside the chart's bounds.
- The legend changes without the author clicking "Hide legend" and pressing OK.
- A screen reader reads the title's runs one by one in the viewer.

## 3. Decisions

### 3.1 Owner's answers (2026-12-12)

**Q1. A bound word's colour comes from the built plot** (option a). The fully worked-out series colours (palette,
colour mapping, shared colours, duplicate-colour fixes, multi-style frames) exist only in the built graph's colour
frames. The title takes its colours from there, so a word always matches the legend and the plot.
- Viewer: the title's layout arrives with the chart object as today; the word colours arrive with the plot reply.
  Between the two, the title keeps the colours of the chart's previous plot, so a refresh doesn't flicker; on first
  open a bound word starts in the inherited colour.
- Exports and print: build the plot first, then resolve and draw the title.
- Presence (which decides "hide when empty", and so the layout) is read from the chart's data before the plot (C3).
- Rejected: (b) recompute the colours at match time, a second copy of the colour logic that can disagree with the
  legend; (c) fixed colours only, which would not cover palette-mapped values.

**Q1b. A run binds to a measure or to a value of the colour field** (both).
- A measure, when several measures share the chart with no colour field ("Sales vs Profit"): bound by its aggregate
  full name (`Sum(Sales)`); its colour is the measure's own fixed colour in the plot.
- A value of the colour field ("West" when Region is on Colour): the run stores the field and the value; on a chart
  where each measure has its own colour field (multi-style), a value is looked up in the colour field it was picked
  from (C2).
- A measure on Colour (a gradient) has no named series and can't be bound.
- If the chart is later rebound and the measure or field is gone, the series counts as absent (D18).
- The dialog lists only what the chart's colour legend currently shows.

**Q2. "Hide legend" applies on the dialog's OK, as part of the same change as the title** (option i). The click marks
it in the dialog: the note reads "The colour legend will be hidden when you press OK" with an "Undo" link; Cancel
drops it with every other edit; one undo after OK restores both the title and the legend. Played back, not overruled:
- Only the colour legend; shape and size legends stay. A colour legend merged with a shape legend on the same field
  goes as a whole (it is the colour legend).
- Offered whenever the dialog is open, every colour series in the chart's current data is named by a bound text run,
  and the colour legend is showing. Shown again later, the offer comes back whenever the condition holds.
- A multi-style chart can show several colour legends (one per measure with its own colour field). Claude's call: the
  offer appears only when every series of every visible colour legend is named, and the click hides all of them.
  "Named" counts text runs only (a dot alone names nothing).

**Q3 (note).** A legend placed in the title area or row is a separate feature, added to the legend properties; slice
6 only offers to hide the colour legend.

**Info button behaviour** (played back, not overruled):
- Viewer and composer preview: a real button and a Tab stop. Hover or keyboard focus opens its tooltip (the existing
  `[wTooltip]` with `tooltipOnFocus` and `tooltipHoverable`: it stays open while the pointer is on it and closes on
  Escape, never trapping focus). A click opens the tooltip and nothing else: no title selection, no title hyperlink.
  Accessible name: "About" + the label before it (§3.2 C9), "Info" when there is none. Touch: a tap opens the tooltip, a
  tap elsewhere closes it.
- Composer design view: the tooltip shows on hover; a click still selects the title, a double-click opens the dialog;
  not a Tab stop.

**Q7. Charts with an info button join the viewer's accessibility-mode Tab order** (option a, after the builder
check). With `accessibility.enabled=true` the viewer takes over Tab (`viewer-app.component.ts` ~1187-1249) and moves
focus only between the object types in `KEY_NAV_ENABLED` (`vs-util.ts` ~69-84), which has no chart, so the info button
would be unreachable by keyboard for exactly the users D12 serves. A chart whose resolved rich title has at least one
info button joins that order; each info button is an inner stop, the way the selection container steps through its
children (`innerIndex`); Shift+Tab walks back; leaving the last (or first) button moves to the next (previous)
object. Every other chart and object navigates exactly as today. With the property off (the default) the buttons are
ordinary Tab stops in DOM order.

**Q4. The hover strip moves left to clear an info button** (option A). On a rich-title chart the toolbar strip
overlays the right end of row 1 on hover (D13, N2). When an info button in row 1 lies under the strip, the strip
shifts left just enough to clear it, so the button can always be reached by mouse.

**Q5. Every footnote note starts with its label** (option B, always, also with one info symbol): "Net revenue
retention: Revenue this month from customers who were active 12 months ago, divided by their revenue then. Excludes
new customers." Played back, not overruled: the title's font family, the TITLE size minus 2 px (never below 9 px),
muted ink, start-aligned, wrapped to the chart width, a 4 px gap above, no rule; at most a third of the chart's height,
the last line that fits ending in "…"; in every export format and print, never in the browser. Mockup:
`E:/Temp/rich-title-s6-2026-12-11/.superpowers/brainstorm/2032-1797115277/content/footnote-style.html`.

**Spoken sentence** (played back, not overruled):
- Reading order of the one-line text (N17); cells and rows joined by ", " (a pause) instead of " · "; runs in a cell
  joined as written.
- Symbols by meaning: "up", "down", "no change"; a dot is silent; info symbols are left out (the button has its own
  name and its tooltip as its description).
- Hidden runs are left out (including a run hidden because its series is absent); a coloured word says only its
  words (D10). A bound run that stays visible while its series is absent (no "hide when empty") still shows its words
  in the inherited colour, so it is spoken (clarified after the builder check: the sentence follows what is shown).
- A badge with a polarity says the name of the rule it matches ("Better"/"Worse" by default, the author's own words if
  renamed) even when the state word is not shown, once; nothing when no rule matches.
- Example: on screen `Revenue   $4.82M   ▲ 12.4%  vs Q2       target $4.50M`; spoken "Revenue, $4.82 million, up
  12.4% Better vs Q2, target $4.50 million".

**Q6. The sentence always uses the full value, the same at every width** (option i): never slice 5's compact form;
K, M or B written by the run's own number format are said as words ("$4.82M" → "$4.82 million"). It never changes on
resize, and PDF alternative text matches the browser.

**Remaining proposals ("looks correct")**
- P1 Series colour on text runs and symbols only; badges keep tones or custom colours. A matched highlight rule still
  beats the series colour (slice 4 C4). Series colours stay as the legend shows them on dark charts (D2).
- P2 Binding a text run to a series offers "Add a dot before it": it inserts a dot symbol bound to the same series,
  with the same "hide when empty". When the bound value's colour is not a fixed mapping, the dialog shows the D18 note
  ("Series colours are most reliable with a fixed colour mapping").
- P3 `altText`: a "Screen reader text" field in a new title-level section of the dialog; literal, `=expr` or `$(var)`,
  worked out with the title's other values; empty = the generated sentence, which the field shows as its placeholder.
  Translation is slice 7.
- P4 Beyond the browser: HTML export writes the sentence as the title image's `alt`; PDF writes it as alternative
  text only when tagged PDF is on (`accessibility.enabled=true`), nothing changes with it off; Excel and PowerPoint
  write it as the title picture's description; PNG and SVG nothing; print as PDF.
- P5 "Export info text as footnote" sits in the same title-level section, off by default. The preview draws no band;
  it shows the note "Exports add the info text as a footnote." when the option is on and the title has an info
  symbol. An info symbol gets a multi-line "Tooltip" field in the run pane.
- P6 "Hide legend" sits in the notes area under the preview, beside the sample-data and too-tall notes.

### 3.2 Claude's calls (the owner may overrule)

**C1. Approach: the server decides, the browser draws** (as slices 1-5, N7). Presented to the owner as the one
sensible way; the owner said "write it". §12 lists what was ruled out.

**C2. What a binding stores.** `RunColor` gains a series kind, `SERIES(measure?, field?, value?)`:
- a measure: the aggregate full name;
- a value: the colour field's name and the value's text (the data value's string form, as selection lists store
  values), plus the aggregate full name on a multi-style chart (the colour field it was picked from, Q1b).
Only a text run's or a symbol's own colour can be a series; rule colours, badge colours and cell-box colours never
are (P1). A series colour has no light/dark values (D2). On a host that can't look up series (no colour frame: the
future KPI card), a series colour resolves as inherited.

**C3. Presence is read from the chart's data, before the plot, and only where it changes layout.**
- A series-bound run with "hide when empty" needs to know whether its series is in the chart's current data: a
  measure is present when the chart binds an aggregate of that name (no query); a value is present when it occurs in
  the colour field's column of the chart's data. The answer is kept as runtime state on the run (like `matchName`:
  reset, cloned, never in XML).
- When: presence is brought up to date before anything sizes or resolves such a title: the browser model
  (`VSChartModel`), the plot's size (`VGraphPair.initSize` → `VSUtil.getContentSize` runs before the graph's own data
  fetch, `ViewsheetSandbox` ~7906), the chart-areas reply, exports, print, and the dialog's preview and apply. It reads
  the chart's data through the sandbox's shared data fetch (`getData(name)`), so the query the plot needs anyway runs
  once, only earlier.
- Never from inside the chart's own data fetch: `doExecuteData` calls `updateAssembly` (~7074) before it creates the
  chart's query, and `updateAssembly` matches rules (~6803); reading the chart's data there would re-enter the fetch.
  The presence step is a separate call from `matchRichTitle` (which returns early for titles without rules, ~7176),
  with its own per-thread guard, like `matchingTitles`.
- Only these runs read the chart's data early. Every other chart, and every rich title without such a run, does
  exactly what it does today. The cost: on such a chart the data query runs before the title is sent (the owner was
  told).
- `TitleRun.isHidden()` gains the rule: a series-bound run with "hide when empty" hides when its series is absent, or
  when its driver is set and empty. A series-bound symbol with no driver hides only when its series is absent (today a
  flagged symbol with no driver is always hidden, `TitleRun.isHidden()` + `SymbolRun` has no value fallback). Both
  `RichTitleResolver.content` and `RichTitleText.cellText` read `isHidden()`, so the layout, the one-line text and the
  sentence agree.

**C4. The chart keeps a series table from its last built plot.**
- When a plot finishes building for a chart whose active rich title has a series-bound run, the chart records the
  plot's colour series: for each colour-legend series, its key (C2) and colour, taken from the built graph's colour
  frames (the legend's frames, not brushing's dimmed colours). The frames exist whether or not a legend is shown, so
  a hidden legend still supplies the dialog's series list and the words' colours. The table is runtime-only
  (transient, never in XML or `equals`), replaced as a whole when a newer plot completes, kept across refreshes until
  then.
- The plot is built on the sandbox's own chart (`VGraphPair.initGraph0` finds it with `vs.getAssembly(cname)`, ~367),
  so the table is recorded there. Exports and print work on a clone made BEFORE the plot is built
  (`AbstractVSExporter` ~1599 vs ~1656; `VsToReportConverter.addChart` ~1767 vs ~1840): the title they resolve must take
  the table of the plot they just built (read from the sandbox's chart or the pair after the build), never a table the
  clone carried from an earlier plot.
- Between a refresh and its plot the title keeps the previous plot's colours. The browser keeps showing the previous
  plot (a snapshot of the old chart area while the new tiles load, `vs-chart` Bug #74260), so the words still match the
  plot on screen; both change together when the reply arrives.
- The resolver looks colours up through a small interface in the rich-title package (pattern: `TextMeasurer`),
  implemented over this table by the chart. A key not in the table = absent: inherited colour (D18), never a palette
  colour.
- A colour found becomes the run's colour in `RunContent` below a matched rule's colour and above nothing else (a
  bound run has no other own colour). Because `ResolvedTitleCache` keys on the content map, a palette change misses
  the cache as it should.

**C5. How the colours reach the browser.** `VSChartAreasService` builds the plot synchronously (~115) and creates a
fresh `VSChartModel` (~116); when that first plot is not complete it clears and rebuilds it (~133-139), after the
model was made. The chart-areas reply (`SetChartAreasCommand`) gains the resolved rich title, resolved after the
FINAL plot the reply's chart areas come from (re-resolved after a rebuild), sent only when the chart has an active rich
title and absent otherwise, so a plain chart's reply is byte-identical. The browser takes it in place of the model's
(`vs-chart` merges the command into the model with `Object.assign`, ~246 and ~1425; the builder confirms every path,
including the paired `freshChartAreas` case). The layout in it equals the object model's (presence was decided before
the plot), so only colours change.

**C6. Exports and print build the plot first.** `AbstractVSExporter`'s chart branch resolves the title (~1605) before
it builds the pair (~1656): it moves the resolution after the pair, so the title uses the colours of the plot it
draws with (taking that plot's table, C4, not the clone's). `VsToReportConverter.addChart` sizes the lane, then builds the graph (`getVGraph` ~1791), then adds the
title painter with the graph's colours (the lane height is still worked out before the graph, as today).

**C7. The info shape.** `SymbolShape.INFO`: a circle outline with an "i" (dot and stem) on the 10-unit grid, centred
on half the cap height like the dot, sized as every symbol (0.75 em). It draws hollow in Java and in the browser
(today `svgPath()` writes no fill rule and both sides default to non-zero winding: the builder makes the ring's inner
contour wind the other way, or carries an even-odd rule to both). An info symbol:
- has a `tooltip` (`DynamicValue2`: literal, `=expr`, `$(var)`), returned from `RichTitle.getDynamicValues()` with the
  run's other values; line breaks in the tooltip text are kept in the tooltip and the footnote;
- with no colour set draws in the muted tone (light/dark per look), not the inherited title ink: a definition icon
  should recede (N3: colours the feature picks are tones); an author colour or a matched rule still applies; the dialog's
  colour row shows Muted, the default, selected when the symbol has no colour of its own, and offers no Inherit chip;
- has no driver and no "hide when empty": it hides (no space, slice 4 collapse) when its tooltip text is empty or
  null, since a button with nothing to say is noise. The run pane shows neither field for it;
- is a symbol for fitting (slice 5 Q3: never cut, drops whole);
- is dropped from the one-line text (N17) and from the sentence.

**C8. The info button in the browser.** `vs-rich-title` draws an info symbol as a `<button type="button">` at the
symbol's server position, the SVG inside it `aria-hidden`; hit area as large as fits within its cell around the icon
(cells clip, N7), never changing the layout. Focus ring: the theme's focus-visible outline. Events stop at the button
in the viewer and preview (mousedown and click never reach `vs-title`'s `selectTitle` / the title hyperlink); in the
composer design view they pass through (the info button behaviour in §3.1). Its tooltip text arrives in the resolved
model. The lane's native `title` tooltip (the one-line text) is suppressed while the pointer is on the button, so two
tooltips never show at once.

**C9. The label of an info symbol** (its accessible name "About <label>" and its footnote label): the one-line text
(N17 rules: hidden runs out, symbol words in) of the runs before it in its cell, back to the previous info symbol or
the cell's start, trimmed. No label: the accessible name is "Info" and the note has no label.

**C10. The strip shift (Q4).** On a rich lane, the strip's right edge is placed left of the leftmost info button in row
1 whose box overlaps the strip's span, with a 4 px gap, never past the lane's start. Worked out in the browser from the
resolved model's positions and the strip's measured width (`vs-object-container` already centres the strip on row 1,
slice 2 R24).

**C11. Exports leave the icon out and close up.** An export or print resolves the title with info symbols treated as
hidden (slice 4 collapse: no space, the break passes on). The lane height that output draws and sizes the plot with
comes from the same layout (slice 5's rule: one height at one width), so the resolve and height lookups used by
exports and print carry an "export" flag, part of the cache key.

**C12. The footnote band.**
- Content: one note per info symbol, in reading order, unless the symbol is hidden by its own rules (empty tooltip,
  C7) or its run is hidden (slice 4): label (bold) + ": " + the tooltip text (plain); no label when C9 finds none.
  Width plays no part: a symbol in a hide-when-narrow cell or one dropped by fitting still gets its note (as the
  one-line text and C9 ignore width), so the band can be worked out before the plot without the export layout.
- The band is drawn only when the rich title is active (a marked chart, N1) and the title is visible.
- Type and place: Q5. Muted ink is the muted tone for the output's look (`richTitleDark`). Width: the chart's content
  width (inside padding and borders). Height: the wrapped notes, capped at a third of the chart's pixel height; the
  last line that fits ends in "…" (never after whitespace, slice 2 rule).
- The plot shrinks by the band plus its 4 px gap in exports and print only: the export plot is sized from the chart's
  content size minus the title lane minus the band. The viewer's and composer's plot never change.
- Drawn by a new painter through the same image path as the title image (`writeTitleImage` and its HTML, Excel and
  PowerPoint overrides; PDF through `drawOpaquePdfImage`), at the bottom of the chart's content box; in print as a
  `PainterElementDef` below the chart element, the chart's layout size reduced by the band.
- Charts with the option off, or with no info symbol, change in no byte.

**C13. The spoken sentence.**
- Built by a new builder beside `RichTitleText` (never by changing `flatten`, whose output the one-line text and
  slice 4's pins rely on), width-free like the one-line text (slice 5 C12): full values, whole wrapped runs, fitted
  and hide-when-narrow runs included, hidden runs out.
- Unit words: a value whose run format is a number format with a K, M or B unit (`ExtendedDecimalFormat`) is said
  with the unit as a word ("thousand", "million", "billion", catalog keys); letters an author typed in literal text
  are left as written.
- `altText` (runtime value) replaces it when not empty.
- Exposed by a chart method beside `getTitle()` (e.g. `getSpokenTitle()`), used by the browser model and the exports.
  It is NOT stored inside the cached `ResolvedRichTitle` unless the cache key covers every input (altText, rule names,
  polarity, values); the slice 5 lesson (a runtime-only change missed the cache) applies.

**C14. The sentence in the browser.** The model carries the sentence (only for a rich title). The screen reader reads
it as the title's text and nothing else of the drawn runs: the drawn runs are `aria-hidden`; the sentence is exposed
either as an `aria-label` on an element whose role allows naming or as visually hidden text (the builder picks what
the accessibility tree confirms); info buttons stay in the tree with their names and their tooltip as description.
The lane's native `title` tooltip stays the one-line text (N17), shown only while the drawn title leaves
some of it out (`ResolvedRichTitle.shortened`: a dropped cell or run, a cut label, a compact value, a clipped line).

**C15. The sentence beyond the browser (P4).**
- HTML: the title image gets `alt` (the HTML helper's image write gains an alt).
- PDF: when the printer is accessible, the title image is drawn as a figure (`startFigure(alt)` / `endFigure`)
  instead of an artifact; with tagging off, unchanged. `PDFPrinter` writes `/Alt (` + text + `)` unescaped today
  (~5042): it is escaped as a PDF string (`\`, `(`, `)`), and non-ASCII text written as a UTF-16BE string, so a
  sentence such as "($4.82M)" or "Umsatz" with "ü" can't break the file. This touches the shared printer: report
  charts' and images' alt text get the same escaping (a fix for them too).
- Excel and PowerPoint: the title picture's description (`CNvPr.setDescr`).
- The footnote image, when written, gets its own text as alternative text the same ways.

**C16. "Hide legend" is not part of the rich title.** It travels with the dialog's result: the apply event
(`changeRichTitle`) gains a "hide the colour legend" flag, applied in the same undo checkpoint (stamping the colour
legend's descriptor, design and runtime, as `VSChartLegendsVisibilityService.hideDescriptorLegends` does for one
legend, including a merged colour legend); opened from the chart property dialog (N12), the flag is handed back with
the draft and applied on that dialog's OK, after its own legend settings. Hiding sets the visibility the way the
legend's own Hide does, so "Show legend" brings it back.

**C17. The dialog.**
- Run pane colour field (text runs and symbols, chart host only): a "Series" choice opens a list of the chart's colour
  series from the preview (each with its colour and the legend's label, measures and values grouped by field). A bound
  run shows the series' name and its current colour swatch; the D18 note shows when the value's colour isn't a fixed
  mapping entry (measures always are).
- "Add a dot before it" (P2): a one-click action shown under a series-bound text run that has no dot bound to the same
  series directly before it; it obeys the 12-runs cap.
- Info symbol: Shape "Info" in the shape list; a multi-line "Tooltip" field (expression-capable like Value); no Driver,
  no Hide when empty (C7).
- Title-level section (below the cell pane): "Screen reader text" with a tooltip (placeholder = the generated sentence from the
  preview), "Export info text as footnote" (checkbox).
- Notes area: "Hide legend" offer / "The colour legend will be hidden when you press OK. Undo" (Q2), the footnote note
  (P5).
- Preview model gains: the series list, whether the colour legend shows, whether the offer applies, the generated
  sentence. The preview takes the series from the chart's built plot (building it if needed), not from the chart copy.
- The preview's info buttons behave as in the viewer (tooltip on hover and focus).

## 4. Model

```
// inetsoft.uql.viewsheet.internal.richtitle
RichTitle                  // + DynamicValue2 altText (optional); + boolean infoFootnote          [P3, P5]
SymbolRun                  // + DynamicValue2 tooltip (INFO only)                                  [C7]
SymbolShape                // + INFO                                                               [C7]
RunColor                   // + SERIES(measure?, field?, value?); never on rules, badges, boxes    [C2]
TitleRun                   // + runtime series presence (reset, cloned, never XML)                 [C3]
<new> series lookup interface; chart implements it over its series table                           [C4]
<new> spoken-sentence builder beside RichTitleText                                                 [C13]
<new> footnote painter (+ footnote text/layout helper)                                             [C12]
```

- XML (names are the builder's): `altText` as a CDATA child of `<richTitle>` written only when set; `infoFootnote`
  attribute written only when true; `shape="info"`; the tooltip as a CDATA child of `<symbol>`; a series colour as an
  attribute string in `fg` (e.g. `series:` + escaped parts), parsed back by `RunColor.parse`. A title without any of
  them writes exactly today's XML.
- Clone, `equals`, `hashCode` include the stored fields (dynamic values by design value). `getDynamicValues()` returns
  `altText` and every info tooltip; `resetRuntimeValues` clears them and the presence state.
- Draft (`RichTitleDraft` / `.Run`, TS `rich-title-draft.ts`): `altText`, `infoFootnote` at the title level; `tooltip`
  on runs; the series form of `foreground`. `RichTitleDrafts` converts both ways; draft ops drop a tooltip when the
  shape is not INFO and a series colour when a run becomes a badge (as slice 3 R14 drops unused settings).
- Resolved model: an info symbol run carries its tooltip text and label (for the button's name); the chart model
  carries the sentence (C13, C14); the chart-areas reply carries the resolved rich title (C5).

## 5. Where it lands

| Layer | Change |
|---|---|
| Model + XML | `RunColor` series kind; `SymbolShape.INFO` + outline/path; `SymbolRun.tooltip`; `RichTitle.altText`, `infoFootnote`; presence state on `TitleRun`; dynamic values |
| Presence | `ViewsheetSandbox.matchRichTitle`, `RichTitleEvaluation.evaluate`, `VSInputService.updateRichTitleChart` paths ask presence for series-bound hide-when-empty runs (C3) |
| Series table | recorded where a chart's plot completes (C4); lookup interface in RT; `ChartVSAssemblyInfo` implements it, transient table, copied on clone |
| Resolver + layout | `RichTitleResolver.content` takes the lookup (null = none); series colour below the rule colour; INFO default muted; export flag hides INFO (C11) and is part of the cache key |
| Text + speech | `RichTitleText` drops INFO (`SymbolShape.word()` gives "" for INFO, as for DOT); new sentence builder (C13); `getSpokenTitle()` |
| Browser | `vs-rich-title` info button + tooltip + aria (C8, C14); `vs-title` event pass/stop; strip shift (C10) in `vs-object-container` / `mini-toolbar`; `vs-chart` takes the areas reply's rich title (C5); `SetChartAreasCommand` + TS |
| Accessibility-mode keys | `viewer-app.component.ts` Tab handling and `VSUtil.isKeyNavEnabled` admit a chart with info buttons; `vs-chart` takes `keyNavigation` and focuses its info buttons by inner index (Q7) |
| Viewer service | `VSChartAreasService` puts the resolved rich title on the reply (C5) |
| Export | `AbstractVSExporter`: resolve after the pair (C6), INFO out (C11), footnote band + plot shrink (C12), alt text (C15); `HTMLVSExporter` / `HTMLCoordinateHelper` alt; `PoiExcelVSExporter`, `PPTVSExporter` descriptions + footnote image; `PDFPrinter` `/Alt` escaping |
| Plot size | export plot minus the band (C12): `VGraphPair.initSize` / `VSUtil.getContentSize` export path or a `maxsize` from the exporter |
| Print | `VsToReportConverter.addChart` / `addChartTitle`: graph before the title painter (C6), footnote painter + layout cut (C12) |
| Apply | `ChangeRichTitleEvent` hide-legend flag + `ComposerObjectService` (C16); property-dialog path (N12) |
| Draft + dialog | drafts (§4); colour field "Series"; dot action; INFO fields; title-level section; notes; preview model additions (C17) |

## 6. Verification

- **Anti-goal byte checks:** a chart without a rich title writes the same XML, model JSON and chart-areas reply, gets
  the same title height and plot size, and exports and prints the same output (the byte-check classes
  `TitleInfoTest`, `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest`,
  `ChartAutoTitleTest`, and the export/print checks for charts without a rich title). A rich title with no series,
  info or altText writes slice 5's XML.
- **XML and draft round trips:** series colours (measure, value, multi-style value, odd characters in names and
  values), INFO with a tooltip, `altText`, `infoFootnote`; unknown series text loads as no colour.
- **Series colours (sandbox-backed, like `ChartRichTitleApplyTest`):** a bound measure and a bound value get exactly
  the colour the built graph's legend frame gives; changing the palette or the colour mapping changes the word; a
  filtered-out value gives the inherited colour, or hides the run with hide-when-empty (and the layout, the one-line
  text and the sentence agree); a bound symbol with hide-when-empty and no driver shows while present; a multi-style
  value uses its own aggregate's frame; a gradient colour field offers nothing; a rule colour beats the series colour.
- **Timing:** the object model's layout equals the chart-areas reply's layout; the areas reply carries the colours; a
  refresh before the next plot keeps the previous colours; an export draws the colours of the plot it built.
- **Info symbol:** shape geometry (hollow ring in Java and SVG); tooltip dynamic values execute (apply, preview,
  viewer); empty tooltip hides it; default muted ink; dropped from the one-line text and the sentence; never drawn in
  any export, and the title closes up; the export lane height equals the drawn layout.
- **Footnote:** notes and labels (C9, C12); type, gap, a third-of-height cap with "…"; the plot shrinks by the band in
  PDF, PNG, SVG, HTML, Excel, PowerPoint and print and never in the viewer; no overlap with an object below the chart;
  off = no byte change.
- **Sentence:** the D10 example; cells joined by ", "; symbol words; dot and info silent; polarity badge says its rule
  name with the word off; no match = nothing; full values at a width where the screen shows compact text; unit words
  from a K/M/B format; `altText` replaces it; `/Alt` escaping for parentheses, backslashes and non-ASCII.
- **Browser (TS, TL where HTTP matters):** the button's name, tooltip on hover and focus, Escape closes, no focus
  trap, click doesn't select the title or fire its hyperlink in the viewer, composer passes clicks through; runs
  `aria-hidden`; the sentence in the accessibility tree; strip shift (C10).
- **Accessibility-mode Tab (Q7):** with `accessible` on, Tab reaches a chart's info buttons in order, opens each
  tooltip on focus, Shift+Tab walks back, leaving the last button moves to the next object; charts without info
  buttons and every other object keep today's order (the existing viewer navigation specs still pass).
- **Dialog (TS):** series list and binding; D18 note; dot action (cap respected); INFO fields; title-level section;
  Hide legend offer only when every colour series is named, applies only on OK, Cancel drops it, one undo restores
  both; convert to badge drops a series colour.
- **Live hand check** (composer, viewer, preview; light and dark; fixtures in a new `Rich Title S6/` folder): coloured
  words matching the legend; palette change; filtered-out series; Hide legend + undo; info button by mouse, keyboard
  (Tab, with `accessibility.enabled` off and on) and touch emulation, the strip moving aside; screen reader view (Playwright accessibility snapshot: one
  sentence, the info button named); every export format and print with the footnote on and off; tagged PDF alt text
  (`accessibility.enabled=true`).

## 7. Process notes for the plan

- Slice 4's pins on the one-line text (`theStateWordIsSpokenAfterTheBadgeText`, "$4.82M up 12.4% Worse vs Q2") stay:
  the sentence is a separate product.
- The export reorder (C6) and the band (C12) touch the shared chart branch; keep each step reviewable on its own and
  re-run the plain-chart export checks after each.
- A new `@ClusterProxy` method or controller change needs `-pl server` rebuilt before the live server sees it.
- Fixtures need a chart with a colour field, a multi-measure chart and a multi-style chart (the s5 fixtures are
  single-measure).

## 8. Approaches considered

- **A. Server decides, browser draws (chosen).** Colours from the built plot through a lookup interface, presence
  from the chart's data before the plot, the sentence and the footnote built on the server; the browser draws and
  wires the button. Keeps one source for every output (N7) and the rich-title package free of chart types.
- **B. The browser reads series colours from the legend.** Ruled out: "Hide legend" removes the legend it would read,
  exports would need their own path, and N7 has the server decide.
- **C. A separate request for title colours after the plot.** Ruled out: an extra round trip when the browser already
  waits for the chart-areas reply.
- **D. Presence from the built plot.** Ruled out: the plot's size depends on the title's height, which presence
  changes through hide-when-empty (a cycle), and the layout would jump when the plot arrives.
- **E. Recompute colours at match time (Q1 b) / fixed colours only (Q1 c).** Rejected by the owner (Q1).

## 9. Deferred

- Series colour on badges, rules, cell boxes; a "legend in the title" option (separate feature, legend properties).
- Renames of series fields/values, translations (slice 7); glyph warnings (slice 8).
- Footnote in the browser or the preview.
- Open owner notes carried from earlier slices: PDFPrinter image alpha (unfiled); print keeps dark inks on a light
  page; viewer lane width by density.

## 10. Left to the builder

- XML and draft names; the series attribute encoding and escaping.
- Where the series table is recorded (the pair's completion, the graph generator, or `VSChartAreasService` plus the
  export and print paths), provided every path that builds a plot for a bound chart updates it and plain charts do no
  extra work; how frames map to keys (legend frames, multi-style frames per aggregate).
- How presence finds the colour field's column in the chart's data (full names, date groups) and compares values (the
  stored string form).
- The ring's winding or an even-odd rule (C7); the button's hit area within its cell.
- How the export band reaches the plot size (an export flag on the content-size path or a `maxsize`), provided the
  viewer's plot never changes.
- The form of the export flag on resolve and height lookups (C11) and of the sentence's transport (C13, C14).
- The exact dialog layout of the title-level section and the series list.
