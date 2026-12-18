# Chart rich title, slice 5: fit (value runs, the ellipsis cascade, 2-line wrap, height at the drawn width)

Feature #83691 (Epic #74519, Look and Feel). Date 2026-12-11. Status: approved by the owner on 2026-12-11.

This document adds slice 5 to the approved Phase 1 design,
`docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md` (the "Phase 1 design"), and builds on
the approved slice 2, 3 and 4 designs (`…-s2-dialog-design.md`, `…-s3-symbols-badges-tones-design.md`,
`2026-12-11-chart-rich-title-s4-highlights-drivers-design.md`, same folder). Everything there still holds unless this
document says otherwise. Read Phase 1 design §4.2 D5, D6, §4.3 N5, N7, N14, N17, N18, §5, §6 and slice 4 design §3.1
Q4 and §3.2 C5, C6, C9 before this.

Code references were checked against `feature-83691` at `e1702f7ae5` (slice 4 complete): `RichTitleLayout` with
slice 4's collapse and one ellipsis rule, `RichTitleResolver` with colours and fonts from the match, `RichTitleText`
with state words and hidden runs.

## 1. Intent

A rich title is laid out on the server at one width and drawn as given (N7). Today, when a line is too wide, only its
last text run is cut with an ellipsis; when that run is used up, the rest clips at the cell edge, often through the
middle of a symbol (pattern B at 376 px). A headline number is cut like any label, and a long subtitle can only be cut,
never wrapped. Slice 5 makes a title degrade the way an author would choose: labels give way first, a headline number
shrinks instead of being cut and finally switches to a compact form, symbols and badges are never half drawn, and a
cell can wrap to a second line, with the row growing to hold it. The title's height then depends on the width, so
every output works out the height at the width it actually draws, and the plot is sized from the same number.

## 2. Goals, non-goals, anti-goals

**Goals**
- A text run marked "value run" is never cut off: it shrinks to its floor (N5), then switches to a compact number
  (4.82M), in the browser and every export.
- When a line is too wide, the cut works back through earlier labels (the cascade, M3), never draws half a symbol or
  badge, and follows the order of §3.1.
- A cell can wrap to two lines with even line lengths; its row grows; the browser and every export break at the same
  word.
- The title's height, the band the browser and exports draw, and the plot's size all come from the same width.
- Working out the height stops re-running the whole layout on every call (T4).

**Non-goals (slice 5)**
- Wrapping beyond two lines; hyphenation; a width slider in the dialog preview.
- Compact forms other than K/M/B (no T, no locale-specific forms such as "Mio.").
- Value runs on badges or symbols (§3.1 Q5).
- The spoken sentence (slice 6), translations (slice 7), glyph warnings (slice 8).

**Anti-goals: it fails if any of these happen**
- A chart without a rich title changes in any byte: XML, model JSON, title height, plot size, export output.
- A value run is ever cut with an ellipsis or drawn smaller than its floor.
- A symbol or badge is drawn partly (clipped through) where the fit order could have dropped it.
- The browser and an export break a wrapped cell at different words, or give its row different heights.
- The band the browser draws and the height the plot was sized with disagree (title overlapping the plot, or a gap),
  in the viewer, the composer, scale-to-screen, a device layout, max mode, export or print.
- Title height lookups get slower than today on a chart without a rich title.

## 3. Decisions

### 3.1 Owner's answers (2026-12-11)

**Q1. In a too-wide line, labels give way before a value run shrinks** (option b). A "label" is any text run that is
not a value run. Pattern A at a 260 px lane, its bottom-left fill cell about 52 px short:

```
Revenue                       Q3 2026
$4.82M ▲12.4%           Target $4.50M      "vs Q2" gone, $4.82M at ~26 px (rather than ~14 px with all labels kept)
```

Reason: the headline's size is what makes this pattern read as a KPI (N5's own reason). A value run already at its
floor (a number at title size inside a sentence) cannot shrink, so for it the order makes no difference.

**Q3. Symbols and badges are dropped whole, never half drawn** (option a).
- When the cut empties a label and moves on to an earlier label, a direction or dot symbol before it goes with it: it
  led the text that was cut. A badge or info symbol there stays while it fits and drops from the end before the
  earlier label is cut (see the 2026-12-17 fix-wave design).
- After the value runs it protects have shrunk (Q1, Q1b), the remaining symbols and badges drop from the end.
- The last resort is clipping at the cell edge.

Pattern B, second line, at today's 376 px lane (about 43 px short):

```
today:   North 12,480 ▲3.1%   South 9,115 ▼1.2%   West 20,307 ─|
slice 5: North 12,480 ▲3.1%   South 9,115 ▼1.2%   West 20,…
```

**Q1b. The cut stops at a value run until that value is at its floor** ("stop at the value"). Text after a value is
context ("vs Q2", "this quarter"); text before it usually names it. A sentence title "Revenue reached " + **$4.82M**
(value, 22 px) + " this quarter" at about 150 px:

```
Revenue reached $4.82M          number shrunk to ~15 px; "this quarter" gone
not: Revenue re… $4.82M         (the cut crossing the value while it is still 22 px)
```

**Q2. The compact form: three significant digits with K, M or B, no T.**

| Value | Run's format | Full | Compact |
|---|---|---|---|
| 4,823,117 | `$#,##0` | $4,823,117 | $4.82M |
| 12,550,000 | `#,##0` | 12,550,000 | 12.6M |
| 412,345 | `#,##0.00` | 412,345.00 | 412K |
| −4,823,117 | `$#,##0;($#,##0)` | ($4,823,117) | ($4.82M) |
| 0.124 | `0.0%` | 12.4% | none |
| 1,234,000,000,000 | `#,##0` | 1,234,000,000,000 | 1,230B |

- The letters are the chart axes' (`ExtendedDecimalFormat`), the same in every locale.
- The run's format keeps its currency sign and the text around the number, its negative form and its rounding option.
- No compact form: values under 1,000, percent (and per-mille) formats, dates, and text. Pattern A's headline is text
  (`=formatNumber(4.82, '$0.00') + 'M'`), so it can only shrink. A run with no compact form stays at its floor and, if
  still too wide, clips at the cell edge (a value run is never cut).
- Rejected: the format's own decimal places (a whole-dollar format would show "$5M"); stepping down from three digits
  to two and one until it fits.

**Q4. "Wrap, up to 2 lines" uses even lines** ("even lines"). When the text fits in two lines, the break is placed so
the two lines are as close in length as possible:

```
not:   Open deals by stage and owner, fiscal          even:   Open deals by stage and owner,
       year 2027 to date                                      fiscal year 2027 to date
```

The example's break is at the layout tests' measurer widths. With a real font the same rule (the wider line as short as
possible) can place the break a word earlier, e.g. Roboto italic 12 at a 274 px cell gives "Open deals by stage and" /
"owner, fiscal year 2027 to date".

When it would need a third line, line 1 takes as much as fits and line 2 is fitted by §3.1's order (cut with "…").

**Q5. "Value run" is offered on text runs only** ("text runs only"). Badges keep the Q3 rule: they stay until the
headline has shrunk, then drop whole. (`BadgeRun extends TextRun`, so the flag is never stored or honoured on a badge.)

**Calls played back to the owner and not overruled** (2026-12-11): the wrap rules C5-C8 below; the height at the
drawn width (C10); the cache (C11); the width-independent one-line text (C12); whole-pixel shrink steps (C3); the two
dialog controls and the wrap control's enabling (C13); no width slider in the preview.

### 3.2 Claude's calls (the owner may overrule)

**C1. The fit order for one line.** Each drawn line is fitted on its own, after the cell's width is known. The line is
split at its value runs into zones: the text after the last value, then each stretch between two values, then the
stretch before the first value. Working from the last zone to the first, while the line is too wide:

1. **Cut the zone's labels from the end.** The zone's last label gets "…" after the longest prefix that fits (never
   after whitespace, as today). A label that cannot keep at least one character before "…" is removed and the cut
   moves to the zone's previous label; a badge or info symbol before it stays while it fits, and a direction or dot
   symbol goes with the label it leads, also when no label precedes it (Q3; see the 2026-12-17 fix-wave design).
   One "…" per line: it sits on the label being cut.
2. **Shrink the value run that starts the zone** (the value to its left), in whole pixels from its own size down to
   its floor (C2, C3), the largest size that fits winning.
3. **Switch that value to compact** if it has a compact form (Q2), and take the largest size from its own size down
   to the floor at which the compact text fits (C4).
4. **Drop the zone's remaining symbols and badges** from the end. If any dropped, the zone's value then takes back
   the largest size that now fits, full text before compact (C4's reason: the headline stays as large as the room
   allows).
5. Move to the zone before that value (step 1 again, then that zone's own value, and so on).

The zone before the first value has no value: steps 1 and 4 only. A line without value runs is one such zone: labels
are cut back to front (dropping what they pass), then the remaining symbols and badges drop from the end. If the line
is still too wide after the first zone, the cell clips at its edge; a value run is never cut.

Hide-when-narrow (D5) still runs first, at the row level, and auto and end columns still keep their full width, so in
practice only lines in a fill column are fitted.

Slice 4's one ellipsis rule (C9: cut the last non-empty text segment) becomes step 1 of the last zone. Slice 4's
collapse rule (Q4) is unchanged: blank and hidden runs never reach a line, and a cell with nothing to show takes no
space. A line emptied by fitting (when even one character and "…" do not fit, or when its only runs are symbols and
badges that drop) keeps its height, and its cell keeps its space: fitting changes a row's height only through wrapping,
and nothing collapses for width. So a line keeps the height and baseline it had before fitting, even when its value run
shrinks. A hugging box is drawn around only the lines that still show something, and not at all when every line was
emptied (no empty pill); a box that fills its cell still paints (owner's ruling, 2026-12-11).

**C2. The floor.** N5: the larger of the title format's font size (what a run with no font of its own gets) and 10 px,
both after the layout's font scale (slice 2 C6), so a print layout scaled to 0.8 floors at 8 px. The floor is rounded up to a whole pixel, so the browser, which draws integer pixel sizes, draws exactly the measured floor (an 11 px title font at 0.8 is 8.8, so 9). A value run whose own
size is at or below the floor never shrinks (and never grows); it can still switch to compact.

**C3. Shrink steps.** Whole pixels: the run's own size (which may be fractional after the font scale), then each whole
pixel size below it down to the floor. The chosen size is the one the browser (`cssFont`), the painter and every export
draw. The font keeps its family and style (and `StyleFont` decorations).

**C4. Compact switches back up in size.** At the floor the compact text replaces the full text and takes the largest
size, from the run's own size down to the floor, at which it fits. So as a chart narrows, a value can jump from
"$4,823,117" at the floor to "$4.82M" at a larger size: the headline stays as large as the room allows, which is the
reason behind Q1. (The literal reading of N5, compact at the floor size, would leave room unused.)

**C5. Where a line may break (wrap).** At a space inside a text run, before a symbol or badge, and after a badge (a
badge is a whole unit, and authors don't type spaces beside it: "$4.82M ▲12.4%" / "vs Q2"). Never inside a value run
(it moves to line 2 whole), never between two text runs that touch with no space between them, never right after a
symbol (it stays with what follows). The space at a break is not drawn on either line. A word wider than a
whole line breaks between letters, on line 1 only; on line 2 the fit order cuts it.

**C6. When and how a cell wraps.** A cell with "wrap, up to 2 lines" wraps a line only when the line is wider than the
cell's inner width (cell width minus box padding). Order in a too-wide row: hide-when-narrow cells drop (D5), then
opted-in cells wrap, then each drawn line is fitted (C1); line 1 is fitted too when one unbreakable piece is wider than
the whole line.
- Even lines (Q4): among the breaks at which both lines fit unfitted, take the one that makes the wider line narrowest;
  on a tie, the later break (line 1 the longer).
- No such break: line 1 takes the longest run of pieces that fits; line 2 takes the rest and is fitted.
- Each line keeps the column's alignment and the cell's baseline rule: the row's baseline comes from line 1, and line 2
  adds its height to the cell, so the row grows (D6, as for N18 lines today).
- **A fixed-height row never grows** (slice 4 Q4). A cell wraps only if its row height can hold both lines: an AUTO
  row always can; a fixed row (for a spanning cell, the spanned rows with their gaps, when the last is fixed) only when
  its height is at least the cell's content with line 2. Otherwise the line stays one line and is fitted (C1), so the
  author sees a "…" rather than a second line clipped out of sight. The control stays enabled (C13); the author
  height of the whole lane still clips (N14).

**C7. Each authored line wraps on its own.** A cell whose runs already form several lines ("start a new line", N18)
wraps each of them to at most two drawn lines.

**C8. Only cells in a fill column wrap.** Auto and end columns get their full width (D5), so a cell there never runs
short. A cell spanning columns wraps when its span includes a fill column. The stored flag on any other cell is kept
and ignored.

**C9. A wrapped text run becomes one drawn run per line.** The layout emits one segment per line with the same font
and colour; the resolved model, the browser and the painter draw them as they draw any run. Nothing new reaches the
browser: the server sends lines already broken, sizes already chosen, compact text already formatted (N7). A browser
font that draws wider than the server measured clips at the cell edge; it never re-wraps.

**C10. The height at the drawn width (T9, R17).** The rich title's height depends on width once it wraps. Today every
height lookup resolves at the chart's stored pixel width (`ChartVSAssemblyInfo.getTitleHeight()` →
`resolveRichTitle()` → `getRichTitleLaneWidth(getPixelSize().width)`), while the browser model, print and max mode lay
the title out at other widths. Slice 5 adds a height lookup at a given chart width, and each place that sizes the band
or the plot passes the width it draws at:

| Consumer | Lays out at | Height today | Slice 5 |
|---|---|---|---|
| Browser model `VSChartModel` (~62, ~72) | the drawn width (`getObjectFormat().getWidth()`) | `getTitleHeight()` (stored width) | the drawn width |
| Max mode (`VSChartModel` ~809) | `maxSize.width` | stored width | `maxSize.width` |
| Plot size `VSUtil` (~590-613) | `getLayoutSize()` or `vs.getPixelSize(cinfo)` | stored width | the same width it sizes the plot with |
| Chart image `VGraphPair.getImage` (~2861) | the image's chart | stored width | the width the plot was sized with |
| Exports `AbstractVSExporter` (1603-1606, 1672, 4047), `PDFVSExporter` (843, 854), `SVGVSExporter` (153, 420), `AnnotationVSUtil` (1214) | the chart's pixel width | stored width | the width each draws at (the builder confirms each) |
| Print `VsToReportConverter.addChart` (1770) / `addChartTitle` (1701) | the print box (`cbounds.width − padding.right − insets`) | stored width | the print box width |
| Dialog preview `RichTitleDialogService` (122) | the chart copy's width | the copy's width | unchanged |

The rule: the band an output draws and the plot it sizes come from one height worked out at one width. A chart
without a rich title returns exactly today's height on every path (the width is ignored).

**C11. The fitted title is cached (T4).** The chart keeps its last few resolved titles, keyed by everything the layout
reads: the lane width, light/dark, the run contents (texts, fonts, colours, kinds, value flags, compact texts, floors),
the rich title's structure, the insets, the minimum lane height and the author height. A lookup with the same key
returns the kept result. The cache is runtime-only: never written to XML, not part of `equals`, empty on a clone, and
safe for concurrent readers. Run contents are still worked out on each lookup (cheap); measuring and fitting are not
repeated.

**C12. The one-line text ignores width** (N17). Tooltips, rich to plain (D7) and script reads of `title` (N9) get the
full formatted value, never the compact form, and a wrapped run's whole text. Runs removed by fitting are included
(fitting is about width, like hide-when-narrow cells, which N17 includes).

**C13. Dialog controls.**
- Run pane, text runs only: checkbox "Shrink when narrow, never cut off" (first "Value run: shrink to fit, never cut
  off", the editor board's wording), with a tooltip on the fit order. Shown for any text run wherever it sits; it
  has an effect only in a fill column.
- Cell pane, next to "Hide when narrow": checkbox "Wrap, up to 2 lines". Enabled only when the cell is in, or spans, a
  fill column; otherwise disabled with the tooltip "Only cells in a fill column wrap" (wrapped in a span, slice 2 R20),
  keeping any stored value.
- Converting a text run to a badge or symbol drops the value-run flag (as slice 3 R14 drops unused settings).
- The preview fits at the chart's own width, as today; the existing "taller than its set height" note (N14) covers a
  wrapped title under an author height. No new note.

**C14. Compact formatting.** The compact text is worked out where run text is worked out (beside
`RichTitleText.runText`), from the run's raw value and the same format `runText` uses:
- Only for a value run whose value is a number (not null, NaN or ±Infinity) with |value| ≥ 1,000, and whose format is
  a decimal format (or none) that is not percent or per-mille and does not already show a K/M/B or user unit. Any
  other value has no compact form.
- Unit: the largest of K (10³), M (10⁶), B (10⁹) not above |value|. Digits: three significant (two decimals under 10,
  one under 100, none under 1,000 of the unit; at B and above 1,000 B, rounded to three significant digits:
  1,230B). Trailing zeros after the decimal point are dropped ("4.8M", "12M"), as the axes' `#.#` patterns do.
- Rounding uses the format's rounding option (HALF_UP by default); a value that rounds up to 1,000 of a unit moves to
  the next unit (999,999 → "1M").
- The format's positive and negative prefixes and suffixes wrap the number ("$4.82M", "($4.82M)", "-$4.82M").

## 4. Model

```
// inetsoft.uql.viewsheet.internal.richtitle
TitleCell                  // + int maxLines (1 default; 2 = "wrap, up to 2 lines")        [Q4, C8]
TextRun                    // + boolean valueRun (never written for a BadgeRun)             [Q5]
RunContent                 // + valueRun flag, compact text (null = none), floor size       [C1-C4, C14]
```

- XML: `maxLines` on `<cell>` and `valueRun` on `<text>`, written only when set (names are the builder's; Phase 1 §5
  uses these). A badge never writes `valueRun` and ignores it on load.
- Draft (`RichTitleDraft.Cell` / `.Run`, TS `rich-title-draft.ts`): `maxLines` (or a `wrap` boolean) on cells,
  `valueRun` on runs; `RichTitleDrafts` converts both ways; draft ops clear `valueRun` on a type change away from text.
- Clone, `equals`, `hashCode` include both fields. Neither is a dynamic value.

## 5. Layout and resolution

- `RichTitleResolver` builds each value run's content with its compact text (C14) and floor (C2); everything else as
  slice 4 leaves it. It stays free of the sandbox.
- `RichTitleLayout`: column sizing and hide-when-narrow are unchanged (single-line widths). Where it calls
  `ellipsize(item, m)` today (after each item's x and width are set, before `layoutRows`), it calls the wrap and fit
  steps (C1, C5-C8), which update the item's lines and `contentH`, so `layoutRows` grows the row. The wrap and fit
  steps live in a new class beside the layout (approach A, §10), pure and testable with `FakeTextMeasurer`.
- `ResolvedRichTitle` / `ResolvedRun` are unchanged in form: a shrunk run carries its chosen font, a compact run its
  compact text, a wrapped run one run per line (C9).
- `ChartVSAssemblyInfo`: a height lookup at a chart width (C10) and the cache (C11); `getTitleHeight()` keeps its
  meaning (the stored width) for callers that have no other width.

## 6. Drawing

No new drawing code. The browser (`vs-rich-title`), `RichTitlePainter`, every export and print draw the resolved
model as today; extra lines are already supported (N18). The only new browser coverage is specs and the hand check:
the same break and row height as the painter, and clipping when the browser's font is wider.

## 7. Where it lands

| Layer | Change |
|---|---|
| Model + XML | `TitleCell.maxLines`, `TextRun.valueRun`; parse/write, clone, equals; badge ignores `valueRun` |
| Text | compact text beside `RichTitleText.runText` (C14); one-line text unchanged (C12) |
| Resolver | value-run content: flag, compact text, floor (C2, C14) |
| Layout | new wrap + fit class (C1, C3-C9) called where `ellipsize` is today; `RunContent` fields |
| Height | `ChartVSAssemblyInfo` height at a width + cache (C10, C11); callers in `VSChartModel`, `VSUtil`, `VGraphPair`, `AbstractVSExporter`, `PDFVSExporter`, `SVGVSExporter`, `AnnotationVSUtil`, `VsToReportConverter` |
| Draft | `RichTitleDraft(s)` + TS draft: `maxLines`, `valueRun`; ops clear `valueRun` on type change |
| Dialog | run pane "Shrink when narrow, never cut off" (text runs); cell pane "Wrap, up to 2 lines" with fill-column enabling (C13) |

## 8. Verification

- **Anti-goal byte checks:** a chart without a rich title writes the same XML and model JSON and gets the same title
  height and plot size on every path (the slice 4 byte-check classes `TitleInfoTest`, `VisibleDesignValueRoundTripTest`,
  `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest`, `ChartAutoTitleTest` still pass).
- **XML and draft round trips:** `maxLines`, `valueRun`; a badge with `valueRun` in its XML loads without it.
- **Fit order (layout, `FakeTextMeasurer`):** pattern A at a narrow lane drops "vs Q2" before the value shrinks; the
  badge stays until the value is at its floor; pattern B at 376 px ends "West 20,…" with the flat symbol dropped; the
  sentence case keeps "Revenue reached" and shrinks the value; two value runs on a line are stops in turn; a value at
  its floor goes compact at the largest size that fits (C4); a value with no compact form clips and is never cut; one
  "…" per line; a line with no value runs cuts back to front then drops symbols and badges; a line emptied by fitting
  keeps its height; whole-pixel sizes only; a run below the floor never grows.
- **Compact (real formats):** every row of the Q2 table; 4,800,000 → "4.8M"; 999,999 → "1M"; the rounding option;
  percent, date, text, null, NaN, under 1,000 and an already-K/M/B format give no compact form.
- **Wrap (layout):** even lines on the subtitle example; ties take the later break; a third line's worth fills line 1
  and cuts line 2; breaks never inside a value run, between touching text runs, or after a symbol; a long word breaks
  between letters on line 1; a break after a badge is offered; each N18 line wraps on its own; a cell outside a fill
  column never wraps; the row grows by line 2 and the baseline stays on line 1; a fixed row too short for two lines
  keeps one line with "…", a tall enough fixed row wraps; an author lane height clips (N14).
- **Height at the drawn width (C10):** for a wrapping title, the band the browser model draws equals the height the
  plot was sized with in the composer, viewer, scale-to-screen, a device layout and max mode; export and print agree
  with their own widths; the cache returns the same object for the same key and a different one when width, values
  or look change; a plain chart's lookups never touch the rich-title path.
- **One-line text:** full value and whole wrapped text (C12).
- **Dialog (TS):** "Value run" only on text runs, cleared on type change; "Wrap, up to 2 lines" enabled only in a fill
  column, tooltip when disabled, stored value kept.
- **Live hand check** (composer and viewer, light and dark, fixtures in a new `Rich Title S5/` folder): pattern A
  narrowed in steps (labels go, value shrinks, compact, badge drops); pattern B at 376 px; the subtitle wrapping with
  even lines and the row growing; the same breaks and heights in PDF, PNG, Excel, PowerPoint, HTML and print; a
  wrapping title in a device layout and max mode with no overlap or gap above the plot; a wider browser font clipping
  (N7).

## 9. Process notes for the plan

- Slice 4's ellipsis tests that assume a single cut run (a line of only a badge is never cut) change: under Q3 a badge
  too wide for its line is dropped.
- Pixel checks must use the lane each view actually draws (viewer lanes differ by density from the composer's,
  368/384 vs 376: owner note from slice 2).

## 10. Approaches considered

- **A. One pass in the layout, alternatives prepared in advance (chosen by the owner).** The resolver prepares each
  value run's full text, compact text and floor; a new wrap + fit class does everything per line once the cell's width
  is known; a height lookup at a width with a cache. One set of fitting rules in one place, which N7 needs; pure and
  testable like slices 1-4.
- **B. Shrink by re-running the whole layout.** An outer loop lowers a value run's size a pixel at a time and lays the
  title out again. Smaller layout change, but the cut and drop rules still live in the layout, so fitting is split in
  two places, and it costs one full layout per pixel tried on every height lookup.
- **C. Fit in the browser** (CSS wrapping and ellipsis). Ruled out by N7: exports would differ and the server could
  not know the height.

## 11. Deferred

- More than two lines; hyphenation; a width slider in the preview.
- T and locale-specific compact forms; value runs on badges.
- Slice 6 (spoken sentence), slice 7 (translations), slice 8 (glyph warnings).
- Open owner notes carried from earlier slices: PDFPrinter image alpha (unfiled); print keeps dark inks on a light
  page; viewer lane width by density.

## 12. Left to the builder

- XML attribute and draft field names (`maxLines` vs a `wrap` boolean in the draft).
- The class breakdown of the wrap + fit step and the form of the cache (C11's rules hold).
- How the width reaches each consumer in C10 (an overload, a helper taking the chart's size), provided the band and the
  plot always come from one width; confirm each export's width.
- Deriving a smaller font that keeps `StyleFont` decorations.
- How text is split into words for breaks (spaces only; no locale line-break rules in this slice).
- Whether a value that is a numeric string counts as a number for compact: the rule is "a value the run's format
  formats as a number"; grouping in the compact text when the run has no format (only the 1,000 B case shows one).
- Treating the cached resolved title as read-only for every consumer that shares it (C11).
