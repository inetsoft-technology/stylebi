# Chart rich title, slice 3: symbols, badges and tones

Feature #83691 (Epic #74519, Look and Feel). Date 2026-12-10. Status: approved by the owner on 2026-12-10.

This document adds slice 3 to the approved Phase 1 design,
`docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md` (the "Phase 1 design"), and builds on
the approved slice 2 design, `docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-s2-dialog-design.md` (the
"slice 2 design"). Everything there still holds unless this document says otherwise. Read Phase 1 design §4.2 D3, D4,
D9, D17, §4.3 N3, N13, N17, §5 and slice 2 design §4 before this.

Code references were checked against `feature-83691` at `b6b82e10ca` (slice 2 complete). The dialog components
named here exist there (`web/projects/portal/src/app/vsobjects/dialog/rich-title/`: `rich-title-run-pane`,
`rich-title-cell-pane`, `rich-title-color-field` with `color`/`nullLabel`/`label` in and `colorChange` out,
`rich-title-draft-ops.ts`), as do `ChartVSAssemblyInfo.getTitleDynamicValues()` and
`inetsoft.web.composer.vs.richtitle.RichTitleEvaluation` (slice 2 rulings R15, R17).

Two companion pages, outside the repository in `E:/Temp/rich-title-s3-2026-12-10/`, show the approved values:
`tone-swatches.html` (the tones) and `symbol-geometry.html` (sizes and spacing). Every value they show is in this
document.

## 1. Intent

Slice 1 draws text runs; slice 2 lets authors build them. Slice 3 adds the two run kinds that make a title read
as a KPI header — symbols (▲ ▼ ● and a flat bar) and badges (a pill around a delta or a status) — and the five tones,
so the colours the feature offers read well in light and dark. After slice 3 an author can build patterns A to D of
the Phase 1 design with their arrows, pills and muted secondary text, except what needs highlights (slice 4: colours
that follow the data, polarity, state words), the info symbol (slice 6) and fitting (slice 5).

## 2. Goals, non-goals, anti-goals

**Goals**
- Symbol runs (up, down, auto, dot, flat) and badge runs draw the same in the browser and in every export, within
  1 px per edge.
- An auto symbol points the way its driver goes, with no highlight set up.
- The five tones look right in light and dark, everywhere a colour can be set, and the stored XML holds the tone's
  name.
- The dialog builds symbols and badges and offers tones first in every colour field.

**Non-goals (slice 3)**
- Polarity, the state word, highlights, a leading symbol's own driver, "hide when empty" (slice 4; owner, Q1).
- The info symbol and its tooltip and footnote (slice 6), the spoken sentence and spoken symbol words (slice 6).
- Value runs, compact format, wrapping (slice 5). Translations of badge text (slice 7). The D16 glyph warning and the
  typed ▲/▼ pointer (slice 8).
- Tones that follow an organisation's override of the modern direction colours in `format.css` (Q3).
- Board 4's own styling, including its Text/Symbol/Badge segmented switch (slice 2 design §11).

**Anti-goals: it fails if any of these happen**
- A chart without a rich title changes in any byte (XML, model JSON, exports).
- A text-only rich title from slices 1 and 2 changes: same XML, same resolved JSON, same pixels.
- A tone draws the value of the wrong look in any output (a light value on a dark card, or the reverse).
- The browser and an export disagree on a symbol's shape, size, position or a badge's pill.
- A run's meaning rests on colour alone: every direction is also a shape (▲ ▼ flat), and a status badge carries its
  word.

## 3. Decisions

### 3.1 Owner's answers (2026-12-10)

**Q1. Polarity and the state word move to slice 4**, with the highlights they depend on. In slice 3 a badge's pill
colour is the author's pick (a tone or a custom pair); it does not change with the data until slice 4.

**Q2. The driver arrives in slice 3, as the number an auto symbol reads.** `TitleRun.driver` (`DynamicValue2`, null =
"same as value", Phase 1 §5) is stored and evaluated now; no highlight tests it until slice 4.
- A standalone auto symbol has a Driver field (it has no value of its own, so an empty driver means flat).
- A badge has a Driver field defaulting to "same as value"; its leading symbol always follows the badge's driver. A
  leading symbol's own driver is slice 4.
- Direction: a driver above zero points up, below zero points down. Zero, null, NaN, ±Infinity and anything that is
  not a number give the flat bar. A string is read as a number when it parses as one (`"12.4"`, `"-3"`); a formatted
  string such as `"12.4%"` does not parse and gives flat, so the author points the driver at the number.

**Q3. Tone values (`tone-swatches.html`, proposal 2, approved 2026-12-10).** Good and bad take the hues of the modern direction colours
(`VSChartPaletteDefaults.directionUp/Down`, `Modern-tokens` up `#1C857B` / `#3FBFB2`, down `#AD6119` / `#E8954A`),
so a rising candle and a good badge share a colour. Muted is the modern neutral direction colour. Warning has no
direction colour; the product's amber (Warning highlight preset `#7A4E10`, hue 35°) sits beside the down orange
(29°), so warning is yellow-gold (47°). Each tone has an **ink** (text, symbols, a box's or badge's text) and a
**fill** (a box's or badge's background):

| Tone | Light ink | Light fill | Dark ink | Dark fill |
|---|---|---|---|---|
| good | `#19766D` | `#E0F5F3` | `#3FBFB2` | `#2A4344` |
| bad | `#9D5817` | `#FBEEE2` | `#E8954A` | `#463A31` |
| warning | `#7D6200` | `#FBF1CC` | `#E8C547` | `#46412F` |
| neutral | `#555555` | `#DEDCD8` | `#CAC4D0` | `#47454C` |
| muted | `#646464` | `#E4E3E0` | `#A8A5AD` | `#3D3B41` |

The rule, in both looks:
- every ink reaches at least 4.5:1 on both cards a modern chart can have and on its own fill. The two cards are the
  opaque card (`VSObjectChromeDefaults.cardBackground`: `#FFFFFF`, `#252428`) and the default tinted card (the 15% card
  tint over the page, `VSObjectChromeDefaults.cardComposite`: `#ECEBE9`, `#313034`);
- a grey fill (neutral, muted) is visibly darker or lighter than both cards.

The light inks are the source hues darkened only as far as the rule requires (`#1C857B` is 4.48:1 on white and 4.2:1
on the tinted card); the dark inks of good, bad and muted are the candle colours unchanged.

The owner approved proposal 1 on 2026-12-10; the builder check found that it was measured on white only. On the
default tinted card the light inks of good, bad and muted fell to 4.28-4.42:1, and the neutral fill `#EEEEEE` almost
matched the card (1.03:1), so the default badge pill (Q5) would vanish. Proposal 2 changes only those values; the owner
approved it on 2026-12-10.

The tones are fixed values: an organisation that overrides the direction colours in `format.css` does not move them
(Claude's call, not overruled).

**Q4. Size and spacing (approved on `symbol-geometry.html`), with automatic gaps.** "em" is the run's own font size.
- Symbol box: a square, 0.75 em, rounded to whole pixels (10 px at 13 px).
- Shapes, on a 10-unit grid inside the box (the design boards' paths): up `M5 1 L9.5 9 L0.5 9 Z`; down
  `M5 9 L9.5 1 L0.5 1 Z`; flat a bar from (1,4) to (9,6) with rounded ends; dot a circle at (5,5), radius 4.
- Vertical place: both triangles stand on the baseline: the box sits so that grid row 9, the up triangle's base and
  the down triangle's tip, is on the baseline to the nearest pixel. The flat bar and the dot keep the box centred
  halfway up the font's capital height, so the bar sits mid-digit like a minus. (Owner ruling, 2026-12-11. The
  first rule centred every box on the capitals; that left a triangle's base about 0.06 em above the baseline, 1 px
  at 13 px, in every output.) A triangle's tip reaches 0.6 em, a little below the top of the digits.
- Set-off: a symbol gets 0.25 em on each side, a badge 0.75 em. Where two runs meet, the larger of their two set-offs
  is the gap (gaps never add up). Nothing is added at the start or end of a line (a line also starts after a "start a
  new line" break). Text runs keep abutting; authors type their own spaces.
- Badge: padding 0.25 em top and bottom and 0.6 em left and right; fully rounded (radius = half the pill's height); a
  leading symbol (0.75 em box, placed as above against the badge text) and 0.3 em before the text. The badge text uses
  the run's font (the TITLE font unless set); its baseline is the line's baseline; the pill counts in the line's
  height.

**Q5. A badge with no colour is the neutral pill**: neutral fill and neutral ink, in both looks. Nothing is stored for
it. A leading symbol takes the badge's ink.

**Q6. Tones come first in every colour field** (run colour, cell box background and text colour, badge colour):
- the field lists Inherit (None for a background), then the five tones as split swatches (half light, half dark,
  named; hovering shows both hex values), then "Custom colour…", noted as staying the same in dark;
- a tone stores its name; a custom colour stores `#rrggbb` as today;
- a tone picked as a background draws its fill; picked as a text colour, its ink;
- the badge has one Colour field: a tone sets the pill's fill and text together; "Custom…" opens two fields,
  Background and Text.

### 3.2 Claude's calls (the owner may overrule)

- **C1. How symbols and badges reach the renderers (approach A, §10).** Each shape is defined once, in Java. A resolved
  symbol carries its kind, its box, its colour and its SVG path on the 10-unit grid; the browser draws that path as
  given (`<svg viewBox="0 0 10 10">`), and `RichTitlePainter` fills a `Path2D` built from the same definition. A
  resolved badge carries its pill rectangle, radius, fill, ink, the text position, and its leading symbol as a resolved
  symbol.
- **C2. A badge has everything a text run has** (value, null text, format, font, colour, break before, driver) plus a
  leading symbol (none by default) and a pill colour. The pill's geometry is the Q4 rule, so a badge stores no radius
  or padding (Phase 1 §5's `CellBox` on `BadgeRun` becomes two colours). Polarity and the state word join it in slice 4.
- **C3. Badge colour storage and resolution.** The badge stores a background and a foreground colour (`RunColor`,
  either may be a tone). The badge's `TitleRun.foreground` is its pill text (no separate "run colour" on a badge).
  - The dialog's tone choice writes the same tone to both. Picking Neutral stores nothing (Q5).
  - "Custom…" shows two standard colour fields, Background and Text, seeded from the current fill and ink of the
    chart's look. They are the same tone-first fields as everywhere else, so any pair can be stored.
  - The badge Colour field shows Neutral when both are null, the tone when both hold the same tone, and Custom with
    the two fields for anything else, including mixed pairs from hand-edited XML.
  - Resolution: background null → neutral fill. Foreground null → the ink of the background's tone, or neutral ink
    when the background is null, or the run's inherited colour (run → cell box text → TITLE) when the background is
    a fixed colour.
- **C4. A standalone symbol's colour** follows the run colour chain of slice 1 (run → cell box text → TITLE), with
  tones offered; nothing is seeded (N13).
- **C5. A symbol's size is its font size.** The run pane shows "Size" (Title size, or a number of pixels), stored as the
  run's font at that size; the family and style don't matter. A symbol's font gets the device and print layout scale
  of slice 2's C6 like any run font.
- **C6. Fitting (D5) only ever cuts text.** On a line that is too wide, the last text run on the line is cut with the
  ellipsis (slice 1 cut the last run, whatever it was). Symbols and badges are never cut; a badge's text is never
  shortened. If the line still doesn't fit, the cell clips at its edge (N7). Cascading to earlier runs stays deferred
  (M3, slice 5). A hugging cell box (slice 2 O6) includes the pills.
- **C7. Line height.** A line's height and ascent come from its tallest run: a badge counts its pill; a symbol counts
  as text of its font (its box is smaller than the line). A line holding only a symbol is as tall as one line of its
  font.
- **C8. Tones resolve in the look the title's text ends up in, in each output.** The resolver takes the look
  explicitly. It is the chart's look (`VizContext.of(info).dark`) unless that output turns the title's dark-mode ink
  back to near-black, in which case it is light. Today:
  - the browser, PDF, PNG, SVG, HTML and PowerPoint keep the chart's look;
  - Excel keeps it for a chart on the default card. `ExcelVSExporter.substitutesCardTint` writes the opaque card
    (`VSObjectChromeDefaults.excelCardFill`, `#252428` for a dark chart), and `AbstractVSExporter.prepareAssembly` then
    skips `applyDarkOptOutInPlace` for a title without its own fill, which a chart title never has. Where the opt-out
    does run (a chart whose card is not the default tint), Excel uses the light values.
  - The print layout follows whichever look its plain title text uses (the plan checks which).
  This replaces N3's "spreadsheet formats use the light values", which assumed unfilled white cells; it keeps N3's
  intent (exports match the screen, the same way the plain title's ink is handled).
- **C9. The one-line text (N17).** Symbols and badges are set off by single spaces (no doubled space where a
  neighbouring text run already has one). Up → "up", down → "down", flat → "no change", auto → the word for the way
  its driver points, dot → nothing. A badge gives its leading symbol's word, then its text. The words come from the
  catalog, so they translate. "Convert to plain" (D7) flattens through the same text (`RichTitleText.flatten`), so a
  converted title keeps the words.
- **C10. The run with ID `title` (N9) as a badge or symbol: a rule for slice 7.** The script `title` write is slice
  7's work and doesn't exist yet (`ChartVSAScriptable` still writes the plain title). When slice 7 builds it: a write
  sets a badge's value, and on a symbol it is ignored, as for a deleted run. Slice 3 builds nothing for it.
- **C11. The tone table has one source**: a `Tone` enum in the rich title package holds the four values per tone. The
  dialog gets the table from the server so the colour field's swatches show the real values; TypeScript holds none.
  How it reaches a dialog the property dialog opens from a seed (which skips the open request) is the builder's call.
  A unit test checks the Q3 rule for every tone in both looks, against both cards.
- **C13. Changing a run's type and its colour.** Converting into a badge clears its colours, so it starts as the
  neutral pill. Converting out of a badge keeps the badge's text colour as the run's colour. Text and symbol keep
  their colour between them.
- **C12. A tone name the code doesn't know** (only hand-edited XML can hold one) loads as no colour, as an unreadable
  `#rrggbb` does today.

## 4. Model

```
// inetsoft.uql.viewsheet.internal.richtitle
TitleRun (abstract)        // + DynamicValue2 driver (null = same as value)            [Q2]
   TextRun                 // unchanged
   SymbolRun               // SymbolShape shape                                        [new]
   BadgeRun                // value, null text, format (as TextRun), SymbolShape leading (null = none),
                           // RunColor background, foreground (null = neutral, C3)    [new]
RunColor                   // FIXED(Color) | TONE(Tone)    ("#rrggbb" | "tone:<name>")
Tone                       // GOOD | BAD | WARNING | NEUTRAL | MUTED, each with light/dark ink and fill
SymbolShape                // UP | DOWN | AUTO | DOT | FLAT   (INFO arrives in slice 6)
```

- XML: new run elements for symbols and badges beside `<text>`; the driver as a child or attribute of any run; tone
  colours written `tone:<name>` wherever a colour attribute is written today (run, cell box, badge). Names are the
  builder's. A text-only title writes exactly the XML it writes today.
- The driver joins the run's dynamic values (`TitleRun.getDynamicValues()`, which feeds `RichTitle.getDynamicValues()`,
  `TitleInfo.getViewDynamicValues()`, `ChartVSAssemblyInfo.getTitleDynamicValues()` and `RichTitleEvaluation`), so it
  evaluates like a value on every path, the dialog preview and the apply included; it resets with
  `resetRuntimeValues`, and is cloned and compared. Renames of names inside a driver are slice 7, with values.
- `RunColor` keeps `fixed(Color)`, `parse`, `toAttribute`; it gains the tone kind and a resolution by role (ink or
  fill) and look. `getColor()` callers that assume a fixed colour are found and moved to the resolution.
- Whether `BadgeRun` extends `TextRun` is the builder's call. Code that checks `instanceof TextRun` must not treat a
  badge as plain text by accident: the resolver's content, `RichTitleText.cellText` and `plainValue`,
  `RichTitleEvaluation.plainValue` (a title of one text run converts to its value unevaluated; a title of one badge
  must not), and the draft conversion in `RichTitleDrafts`.

## 5. Layout and resolution

- `RichTitleResolver` builds content for every run kind: text as today; a symbol's direction (AUTO from the driver,
  Q2), size font and ink; a badge's text (formatted value or null text, as `RichTitleText.runText`), font, fill, ink,
  leading symbol and direction. Colours resolve by role and look (C3, C4, C8).
- `TextMeasurer` gains the capital height of a font (Java: from the glyph outline of a capital or the font's
  metrics; the builder's call). `FakeTextMeasurer` gets a fixed ratio.
- `RichTitleLayout` places runs with the Q4 set-offs and metrics, keeps baseline alignment across mixed runs, computes
  each badge's pill and each symbol's box, cuts only text (C6), and sizes lines by C7. A text-only line lays out
  exactly as today.
- The resolved model (`ResolvedRun`, or a sibling per kind) carries the kind and, per C1, the symbol box and path, the
  badge pill and its parts. JSON names are the builder's; a text run's JSON gains no fields, so a text-only title's
  model JSON is unchanged.

## 6. Drawing

- **Browser** (`vs-rich-title`): a symbol is an absolutely positioned `<svg viewBox="0 0 10 10">` with the server's
  path, size and colour, `aria-hidden="true"`; a badge is a positioned pill (background, radius) with its leading
  symbol and its text, all at server positions. No measuring, no CSS layout of runs (N7).
- **Painter** (`RichTitlePainter`): a symbol fills the shared `Path2D` scaled into its box, antialiased; a badge fills
  a `RoundRectangle2D`, then its symbol, then its text through `Common.paintText`.
- **Exports and print** reach the painter as in slice 1; only the look passed to the resolver changes (C8).

## 7. The dialog (extends slice 2 §4)

**Structure pane.** "+ Symbol" and "+ Badge" sit beside "+ Text" and follow its placement and cap rules (D15). The run
list labels a symbol `Col c · Symbol <Shape>` and a badge `Col c · Badge "<value>"` (through slice 2's `runLabel`).

**Run pane.** A **Type** select (Text, Symbol, Badge) heads the pane, in board 4's position, as a standard select
(O1). Changing the type converts the run in place: it keeps its ID (D14), column, line break and font, and its colour
as C13 says; text and badge keep the value, null text and format between them. While the dialog is open the draft keeps a run's text fields
across type changes, so switching back restores them; OK stores only what the type uses.

| Kind | Fields, in order |
|---|---|
| Text | as slice 2; the Colour field gains tones |
| Symbol | Shape (Auto, Up, Down, Flat, Dot; a new symbol is Auto with the Driver field focused); Driver (shown for Auto; formula editor like Value; empty = flat); Size (Title size or px, C5); Colour (tone-first); Column; Start a new line |
| Badge | Value; When empty; Format; Font; Leading symbol (None, Auto, Up, Down, Flat, Dot; default None); Driver (shown when the leading symbol is Auto; "same as value" by default); Colour (badge field, Q6; default Neutral); Column; Start a new line |

**Colour field.** Slice 2's shared `rich-title-color-field` (rt-s2 ruling R7) becomes tone-first (Q6). It knows its
role (text or background) to show inks or fills on the swatches, and takes the tone table from the dialog model
(C11). The badge's Colour field is a variant that writes both colours (C3).

**Cell pane.** Background and Text colour use the colour field; nothing else changes.

**Preview.** Unchanged: the server resolves the draft, so symbols, badges and tones appear as they will draw.

**Draft model.** `RichTitleDraft.Run` gains the symbol and badge fields and the driver; `type` takes `symbol` and
`badge`; colours stay opaque strings (`#rrggbb` or `tone:<name>`). Conversion both ways is lossless for every new
pattern.

## 8. Where it lands

| Layer | Change |
|---|---|
| Model + XML | `TitleRun.driver`; `SymbolRun`, `BadgeRun`, `SymbolShape`, `Tone`; `RunColor` tone kind and role/look resolution; `TitleRun.parse` and `RichTitle` parsing of the new runs |
| Storage | driver and badge values in `TitleRun.getDynamicValues()` (reaching `getTitleDynamicValues()` and `RichTitleEvaluation`); clone, equals, reset |
| Resolver + layout | `RichTitleResolver` (all kinds, tones by look), `RichTitleLayout` (set-offs, symbol boxes, pills, C6, C7), `TextMeasurer` capital height, resolved model per C1 |
| One-line text | `RichTitleText` (C9), catalog words; `RichTitleEvaluation.plainValue` (one badge is not one text run) |
| Painter | `RichTitlePainter` symbols and badges from the shared shape definition |
| Browser | `vs-rich-title` symbols and badges; the client model type for the new resolved fields |
| Export | the look passed to the resolver (C8): `AbstractVSExporter` (light only where the dark opt-out runs), `VsToReportConverter` |
| Dialog | `RichTitleDraft`/`RichTitleDrafts` and the TS draft ops; structure pane buttons and labels; run pane Type and the symbol and badge fields; tone-first colour field; tone table in the dialog model |

## 9. Verification

- A chart without a rich title, and every slice 1 and slice 2 text-only fixture: byte-identical XML, model JSON and
  export output against slice 2's tip.
- Every gallery pattern, now with its symbols and badges (an extended fixture beside `gallery-s1.xml`): XML and draft
  round trips are lossless; the browser and the PNG/PDF exports agree within 1 px per symbol box, pill edge and text
  run.
- Auto symbol: driver +, −, 0, null, NaN, ±Infinity, `"12.4"`, `"12.4%"` give up, down, flat, flat, flat, flat, up,
  flat; a badge's leading auto symbol follows the badge's driver, which defaults to its value.
- Layout: set-offs of 0.25 em and 0.75 em, the larger where two meet, none at line start or end or after a break;
  text runs still abut; a badge's text baseline sits on the line's baseline; a line too wide cuts the last text run,
  never a symbol or badge; a hugging box includes the pills.
- Tones: every tone's ink ≥ 4.5:1 on both cards and on its fill, and the grey fills stand apart from both cards, in
  both looks (unit test); a dark chart on the default card draws dark values in the browser, PDF, PNG, PowerPoint and
  Excel, and light values only where an output turns the title's ink back to near-black; the XML stores
  `tone:<name>`; a custom colour draws the same in both looks.
- Badge colour field: Neutral stores nothing; a tone writes both colours; a mixed pair shows as Custom; converting a
  text run into a badge gives the neutral pill.
- A badge with no colour draws the neutral pill; its leading symbol takes the badge's ink.
- One-line text: symbol words, no ▲ or ▼, no doubled spaces, a badge's word and text; an unmarked chart (N1) shows it.
- Dialog: "+ Symbol" and "+ Badge" respect the caps; the Type select converts in place and keeps the ID; switching
  back within the dialog restores the text fields; the colour field stores tone names and custom hex values; the
  badge Colour writes both colours; swatches show the server's tone table.
- Hand check in the composer and viewer, light and dark, at the three densities: build pattern A's badge and pattern
  B's arrows in the dialog and compare with the fixture; export to PDF, PNG, Excel and PowerPoint.

## 10. Approaches considered

- **A. Each shape defined once, in Java (chosen; Claude's call after the owner handed over the build choices).** The
  resolved model carries each symbol's SVG path; the browser draws it as given and the painter builds the same shape.
  No second definition to drift. Cost: a few bytes per symbol in the model.
- **B. Shape names only.** Java and TypeScript each keep the four shapes, held equal by a shared fixture test. Less
  data, two definitions.
- **C. Unicode glyphs (▲ ▼ ●) in the text.** Ruled out: some server fonts draw them as empty boxes (D16), and their
  size and position change with the font.

Earlier in the brainstorm the owner also chose: polarity and the state word in slice 4 over storing them inert or
pulling highlights forward (Q1); the driver in slice 3 over auto symbols in slice 4 (Q2); tones built from the modern
direction colours over the design boards' Tailwind-style green and red (Q3; the boards' values would make a chart's
candles and its title disagree on what "up" looks like); automatic gaps over typed spaces only (Q4; an expression run
can't end in a space, so a badge would touch "$4.82M").

## 11. Deferred

- Slice 4: polarity seeding good and bad tones into a badge's highlight, the state word, highlights on every run, a
  leading symbol's own driver, the Driver field on text runs, "hide when empty".
- Slice 6: the info symbol (tooltip, footnote), spoken words for symbols and badges.
- Slice 7: translations of literal badge text, renames inside drivers.
- Slice 8: the D16 glyph warning and the typed ▲/▼ pointer to symbol runs.
- Not scheduled: tones that follow an organisation's `Modern-tokens` override; more symbols (Phase 3 icon run).

## 12. Left to the builder

- XML element and attribute names; the resolved model's JSON shape; whether `BadgeRun` extends `TextRun`.
- How `TextMeasurer` finds the capital height.
- How the look reaches the resolver from each output.
- The component breakdown of the symbol and badge fields and the badge colour variant.
