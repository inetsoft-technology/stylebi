# Chart rich title, slice 8: authoring aids (font and glyph warnings, the ▲/▼ pointer, expression help)

Feature #83691 (Epic #74519, Look and Feel). Date 2026-12-14. Status: approved by the owner on 2026-12-14;
re-checked against slice 7's final commits (`75fdeca354..5d55f7cd74`) with no decision changed (§9).

This document adds slice 8 to the approved Phase 1 design,
`docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md` (the "Phase 1 design"), and builds on
the approved slice 2-7 designs (same folder). Everything there still holds unless this document says otherwise. Read
Phase 1 design D16, D17, D21, N7 and §6 (run pane, notes) before this.

Code references were read at `6235e66cab`…`b3478b2f2a` and re-checked at `5d55f7cd74` (slice 7 complete) for every
file slice 7 touched. Class and method names are the anchor; line numbers drift. Paths: RT =
`core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`, DR = `core/src/main/java/inetsoft/web/composer/vs/richtitle/`,
NG = `web/projects/portal/src/app/vsobjects/dialog/rich-title/`, CVAI =
`core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java`.

A builder check (2026-12-14) read the draft; its findings are folded in and marked "(builder check)". The owner's
decisions log and the brainstorm mockups are kept outside the repo, in `E:/Temp/rich-title-s8-2026-12-14/`
(`notes.md`, `.superpowers/brainstorm/1751-1797276721/content/`).

## 1. Intent

Slice 8 is the last slice of Phase 1 (master design §9 item 8). It gives authors in the rich-title dialog the warnings
and help that the survey of 2026-12-09 showed they need:

- **Font and glyph warnings (D16, D17, N7).** The browser fills a missing character from another font, so the
  composer and the viewer show ▲ while every Java2D export of the same title draws an empty box. The survey's exports
  showed →, ▲, ▼ and ★ as boxes. A font the server doesn't have silently becomes Java's `Dialog`, so exports draw in
  another font and the screen clips (N7). Today nothing tells the author.
- **The ▲/▼ pointer (D16).** A typed triangle is a text character: it can box in exports and a screen reader reads
  its character name. The Up/Down symbol run is a drawn shape: it draws in every output, takes tones and drivers, and
  is read as "up"/"down". The dialog points typed triangles to it and does the conversion in one click.
- **Expression advice and traps (D21).** The best source for a figure is a Text bound to one aggregate
  (`Text3.value`). Two traps: `sum(table,'col','cond')` returns 0 in dashboards, and `sumif` needs a numeric criteria
  range. The dialog offers the Text values in one click, documents the traps and catches them in what the author types.
- **Nearby gaps the owner pulled in:** a failing expression previews "—" with no reason; the formula editor opened from
  the dialog loses the chart's context; the font picker can offer names the server can't resolve (the file family of
  an EM-uploaded font) and never sees fonts registered after it was first read. Plus three items from the final sweep
  (§3.1 Q10).

## 2. Goals, non-goals, anti-goals

**Goals**
- The dialog warns, under the field concerned, when a run's font is missing on the server or a character it would
  draw can't be drawn by the server's font; a missing title font is one note under the preview.
- Typed up/down triangles are pointed to the Up/Down symbol with a one-click fix.
- The run pane offers outputs bound to one aggregate in one click, has expression tips, and flags the two traps and
  any failing expression in what the author typed.
- The font picker offers only names the server resolves, and sees fonts registered later.

**Non-goals**
- Checking the print-layout PDF (its own `FontManager` registry) or the browser's fonts (Q1).
- Checking translations into languages other than the author's (the preview shows only the author's language).
- Any change to EM font upload. EM labels already resolve on the server (`StyleFont.getFamily(Locale)` returns the
  label, and `registerFont` files the font under it; verified 2026-12-14 with a probe copying every `StyleFont` name
  override).
- Product-wide fixes of the function list that advertises `sum(tableLens, column[,condition])` in dashboards, `!doc`
  entries, external help pages (Q8: "leave it", no issue).
- Changing the formula editor widget (Q7 B rejected), the icon run (Phase 3, D17), vector PDF/SVG (Phase 2).
- The late font sync (`FontManager` copies the data-space `fonts` folder after Java2D registered fonts; the warning is
  then correct, exports really draw the fallback). Not slice 8.

**Anti-goals (fails if)**
- A chart **without** a rich title changes in any byte: XML, model JSON (chart-areas reply included), title height,
  plot, exports, print, bookmarks; or the plain Title field of the chart property dialog behaves differently. (Owner
  ruling 12-11; slice 8 changes no plain-title path.) The one product-wide change is the font picker's list (§5.7),
  which changes no stored or drawn byte.
- A rich title's stored XML gains anything: slice 8 adds no XML. The pointer's fix is an ordinary draft edit.
- A warning blocks OK, or a check makes the preview fail (a check that throws is dropped, the preview stands).
- A warning says the opposite of what the exports do (e.g. a glyph warning for a font the server lacks, where Java's
  fallback draws the character).
- The pointer's fix changes what a run says (other than replacing the triangle by the symbol) or loses its colour,
  rules or font.

## 3. Decisions

### 3.1 Owner (brainstorm 2026-12-14, binding; decisions log `notes.md`)

- **Q1 (a):** the glyph check stands for the server-drawn image only (Java2D: PNG, SVG, PDF canvas export and the
  viewer's Print, Excel, PPT, HTML). The warning names exports. The print-layout PDF is documented as not covered; no
  browser check.
- **Q2 (a):** a missing title font gives one note under the preview; per-run warnings only for a font a run or a
  highlight rule picks itself. Played back, not overruled: the missing rule, logical families never warn, the checked
  fonts, the wording, the synthesized-bold gap (§5.1).
- **Q3 (c):** the glyph check reads what the preview draws now plus text that can show at other data (§5.1.3).
- **Q4 (b):** the pointer covers every up/down triangle: ▲ ▼ △ ▽ ▴ ▾ ▵ ▿ ⏶ ⏷ 🔺 🔻 🔼 🔽. Arrows (↑ ↓ ⬆ ⬇ ⇧ ⇩ →), ★,
  ● and the rest get only the glyph warning where the font can't draw them.
- **Q5 (b):** a note under the Value field plus a one-click fix (§5.3).
- **Q6 (A):** warnings in the run pane under the field they concern, a "!" mark on each affected run in the structure
  pane, the missing title font as one note under the preview. Warnings never block OK; the server works them out with
  each preview. Mockup `.superpowers/brainstorm/1751-1797276721/content/q6-warning-placement.html`.
- **Q7 (A):** "Use a Text value ▾" and "Expression tips" under the Value and Driver fields of the run pane; the formula
  editor unchanged. Mockup `…/q7-formula-advice.html`.
- **Q8 (b), "leave it":** document both traps in the tips and detect them in what the author types; no separate
  Redmine issue for the product-wide function list.
- **Q9:** pull in (i) the per-run script error, (ii) the formula editor's chart context, (iii) the font picker quirks;
  accept (iv) the warning reflects the composer's server only.
- **Q9b, revised after the builder check (a):** the first Q9b answer (an EM upload check) rested on a wrong probe and
  is withdrawn: EM labels resolve on the server. The picker's Java family list leaves out every name the server
  resolves to its stand-in (e.g. the file family of an EM-uploaded font, which the JDK lists but `new Font` can't
  find), and refreshes after fonts are registered. EM upload unchanged. Told to the owner: every font picker in the
  product loses those dead names; nothing drawn changes.
- **Q10 "as recommended":** pull in s6 F1 (accessibility Shift+Tab), s1 M6 (underline/strike-through in the browser),
  NG0956 (`track owner`); draft one Redmine issue (PDFPrinter image alpha), not posted; slice 7 keeps the
  renameLocalID main bug and the multi-tenant text-ID wipe; everything else stays a known limit (§10); a whole-feature
  review before the push; PR shape recorded as one PR for the whole feature into `epic-74519`, community repo.
- **Approach (a):** the preview carries the server's findings (§4).

### 3.2 Claude's calls (played back where marked; the owner may overrule)

- C1 **Missing font rule** (played back, Q2): a font is missing when `font.getFamily()` is `Dialog` and the requested
  name (`font.getName()`, after `StyleFont`'s `Default` → `default.font.family`) is not `Dialog`, case-insensitive.
  Logical families (`Dialog`, `DialogInput`, `Serif`, `SansSerif`, `Monospaced`) never warn.
- C2 **Fonts checked** (played back, Q2): per text/badge run, its own font if set, and each highlight rule's own font if
  set; the inherited font (title format font, else `StyleFont("Default", BOLD, 11)`) only through the title-level note.
  Symbol runs (shapes) are not checked. The layout font scale doesn't matter (same family).
- C3 **Characters ignored by the glyph check:** whitespace and space characters (`isWhitespace`, `isSpaceChar`), ISO
  control characters (line breaks in tooltips), format characters (`Character.getType == FORMAT`, e.g. ZWJ) and
  variation selectors (U+FE00-U+FE0F, U+E0100-U+E01EF; U+FE0F is a non-spacing mark, not a format character,
  checked 2026-12-14). Checked per code point (`Font.canDisplay(int)`).
- C4 **One message per character:** a character that gets the pointer is not repeated in the glyph warning (played
  back, Q4). The server applies the browser's own tests (builder check): it leaves a pointer character out of a Value
  glyph finding only when the browser shows a pointer or expression note for it, i.e. the character is in the typed
  value of a value that doesn't start with `=` (literal, or with `$(`: both get a pointer note) or in a quoted string
  of a `=` value. A triangle that arrives from data (`=Text1.value`), inside a `$(…)` variable's value or from a
  translation gets no pointer, so it stays in the glyph warning.
- C5 **Pointer fix only on literal values:** a value with `=`, a whole `$(…)` or an embedded `$(` gets the note only
  (expression note for `=`), so a variable is never split. Same "literal" test as slice 7's
  `RichTitleLocalization.isLiteral` (Java only; the browser gets its own copy of the rule in `rich-title-checks.ts`,
  since no TS version exists, re-checked at `5d55f7cd74`).
- C6 **Where findings show** (Q6 detail): the run's own missing font under Font (Q6 ruling); Value-field glyph
  findings (value text, evaluated text, expression strings, translation) under Value; "When empty" text under When
  empty; state words under "Show state word"; an INFO's footnote text under its Tooltip; a rule's missing font, and
  glyphs its font can't draw, under that rule's font in the highlight pane; the script error under the field whose
  expression failed (Value, Driver, Driven by, Tooltip).
- C7 **Outputs listed** (played back, Q7): every `OutputVSAssembly` (Text, Gauge, Cylinder, SlidingScale, Thermometer,
  Image, Submit: all have `.value` through `OutputVSAScriptable`, grep) in the chart's own viewsheet, not those inside
  embedded viewsheets, whose `ScalarBindingInfo` has a table and a column and an aggregate other than None (design
  value; a `=`/`$(…)` aggregate counts) or an aggregate calc field; hidden ones (design visibility off) marked
  "(hidden)". Label `VSUtil.getBindingDescription` ("Text3 · Sum(Amount)"). Picking one replaces the field's whole value
  with `=Text3.value`; the run's own Format formats the number. The list comes from its own GET, fetched once when the
  dialog opens (pattern: `GET /api/composer/vs/rich-title/tones`), on both entry paths; so neither
  `RichTitleDialogModel` nor the chart property dialog's `TitlePropPaneModel` changes (no JSON change for plain
  charts' property dialog; builder check).
- C8 **Trap scan** (played back, Q8): browser-side, on commit of an expression field (Value/Driver/Driven by/Tooltip
  starting with `=`); string literals and comments are skipped when looking for calls; a call counts when the name is
  a whole identifier not preceded by `.` (so `Math.max(` and `CALC.sum(` don't).
- C9 **Dead picker names** (Q9b revised): a JDK family name is dead when `new Font(name, PLAIN, 12).getFamily()` is
  `Dialog` and the name isn't a logical family (C1's rule). Verified 2026-12-14: after an EM-style registration of
  `lato-regular-webfont.ttf` under "Brand Sans", the JDK list holds `Lato` (dead: `new Font("Lato")` → `Dialog`) and
  not "Brand Sans" (which resolves; EM labels reach the picker through `GuiTool.getAllFonts`'s own label list).
- C10 **Font list refresh:** the filtered list is rebuilt after `PropertiesEngine.initFonts` or
  `PortalThemesManager.initUserFonts` registers fonts (or not cached at all). Verified: the JDK's own list sees later
  registrations; only `Gop2D`'s `fonts` field is stale.
- C11 **Script error text** (builder check): `ViewsheetScope.execute` rethrows every failure as a `ScriptException`
  whose message starts "Script execution error in assembly: <name>" and whose cause is the original exception
  (~1042-1075). The dialog shows the cause's message (first line, about 200 characters), plus "To fix: …" when the
  engine gave a suggestion; with no message, "The expression failed." Highlight threshold errors are not reported
  (rules keep slice 4's "a failing threshold matches nothing").
- C12 **Mark accessibility:** the "!" in a structure-pane entry is `aria-hidden`; the entry button gets visually hidden
  text "has warnings" and a `title` listing the kinds.

## 4. Approaches

- **(a) The preview carries the findings — chosen.** The dialog already posts the whole draft about 400 ms after each
  edit (`RichTitleDialogComponent`, `RichTitleDialogService.preview`), and the server evaluates and resolves it there.
  The checks run in the same request; per-run findings ride on `RichTitleRunPreview`, the title-level finding on
  `RichTitlePreviewModel`. Browser-only checks (pointer, traps) are pure functions on the draft. The Text-value list
  arrives once when the dialog opens (owner: "the open model"; refined after the builder check to its own GET, C7, so
  no plain chart's property-dialog JSON changes).
- (b) A separate check endpoint called beside the preview: re-runs every expression a second time (evaluated text and
  script errors need it) and doubles the traffic per edit. Rejected.
- (c) Font checks in the browser (`document.fonts`): the browser falls back per character, so it reports "fine"
  exactly when exports box. Rejected in Q1.

## 5. The design

### 5.1 Server checks (font, glyph, script error)

#### 5.1.1 The font probe seam

A small interface in RT, in the pattern of `TextMeasurer`:

```java
interface FontProbe {
   boolean isMissing(Font font);          // C1
   int[] undrawable(Font font, String text); // code points the font can't draw, C3, in order, distinct
   static FontProbe java2d();            // Font.getFamily / Font.canDisplay(int)
}
```

Tests use a fake probe ("Lato is missing", "Roboto can't draw ▲ ★"), so no test depends on the machine's fonts (CI
runs on Linux with DejaVu; local Windows has Arial). One Java2D test uses a TTF loaded from a file in the repo (the
bundled `lato-regular-webfont.ttf` under `core/src/main/resources/inetsoft/web/resources/css/font/`; verified
2026-12-14 with `Font.canDisplay`: it lacks ▲ ▼ △ ▽ ▴ ▾ ⏶ ⏷ ↑ ↓ → ★ ● ✓ ⚠ and has • · – — … € ×) and the logical-family rule (`new Font("NoSuchFontXyz")`
→ `Dialog`, `SansSerif` stays `SansSerif`; verified on this machine, JDK 21).

#### 5.1.2 Fonts (D16, Q2)

For each text and badge run: its own font (`TitleRun.getFont()`), and each rule's font (`RunHighlight.getFont()` of
the run's rules). A missing one is a run finding `{kind: FONT, field: FONT (own) or RULE + rule name, family}`. The
inherited font (title format font, else `StyleFont("Default", BOLD, 11)`) is checked once; missing → title-level
finding `missingTitleFont: <family>`. Symbols are not checked.

Known gap (recorded, not detected): a family present without its bold file is synthesized bold by Java (this dev
server has no Roboto Bold file); widths differ from the browser's real bold (N7 clips).

#### 5.1.3 Glyphs (D16, D17, Q3)

For each text and badge run (hidden ones included: hide when empty / when narrow), the texts below are checked under
the run's effective font (rule font ignored) **and** under each rule font the run's rules set. A font that is missing
(5.1.2) is skipped: Java's fallback draws the characters and the font warning already covers the run (anti-goal).

| Field (C6) | Text |
|---|---|
| Value | the run's text as the preview resolves it now (literal, evaluated, translated as the preview shows it: `RichTitleText.runText(run, fmt, tr)`, which gives the translation while the run is literal and unwritten); for a value starting with `=`, every quoted string literal in its source (`'…'`, `"…"`, escapes honoured) |
| When empty | `RichTitleLocalization.nullText(run, tr)` (the default "—" draws in Roboto) |
| Show state word | for a badge with "Show state word" on (the only case a badge draws it, `BadgeRun.stateWord`; polarity alone only speaks it): every rule name as the badge draws it, `RichTitleLocalization.ruleWord(run, name, tr)` (seeded `Better`/`Worse` through the product catalog, others through `Rule.<id>.<name>`, else as written) |
| Tooltip (INFO run) | when "Export info text as footnote" is on: `RichTitleLocalization.tooltipText(symbol, tr)` (what `RichTitleFootnote.notes` draws), under the footnote font = the title format font, else `StyleFont("Default", BOLD, 11)` (CVAI `getFootnote`) |

`tr` is the chart copy's `getRunTranslator()`. `preview0` already builds it three times (slice 7 deferred FR-M9); slice 8
builds it once there and passes the same one to `flatten`, `sentence` and the checks.

Not checked: the compact text of value runs (digits and K/M/B with the full text's own prefix/suffix), the spoken
sentence and alt text, the one-line text (never drawn by the server), translations into other languages.

Characters that get the pointer (§5.3) are removed from a Value-field glyph finding by the rule of C4. A finding is
`{kind: GLYPH, field, family, chars}`; a glyph finding under a rule's font carries the rule name.

#### 5.1.4 Script errors (Q9 i)

`RichTitleEvaluation` already runs each dynamic value on its own and catches the exception (`execute`, ~60-77;
`ViewsheetSandbox.executeDynamicValue` rethrows a script failure, ~7437-7449). It gains a variant that reports which
values failed (identity map `DynamicValue → message`). The preview maps them back to run and field through the run's
own `DynamicValue2` objects (`TextRun.getValue()`, `TitleRun.getDriver()`, `BadgeRun.getLeadingDriver()`,
`SymbolRun.getTooltip()`): a finding `{kind: SCRIPT, field, message}`, message per C11 (the cause's message, not the
`ScriptException` wrapper's first line). `altText` failures are reported on the
title pane's Spoken sentence field the same way (`RichTitle.getAltText()`), title level. Viewer refresh and apply keep
today's behaviour (log and continue).

#### 5.1.5 Where it runs

A pure, sandbox-free RT class (working name `RichTitleChecks`) takes the evaluated `RichTitle`, the title format,
the translator, the footnote font and a `FontProbe`, and returns per-run findings plus the title-level finding.
`RichTitleDialogService.preview0` calls it after `RichTitleEvaluation.evaluate` and the resolve, with
`FontProbe.java2d()`, and adds the script errors from 5.1.4. A throwing check is logged and dropped; the preview
stands (anti-goal). Nothing runs outside the preview: viewer, apply, exports and plain charts don't call it.

### 5.2 Transport

- `RichTitleRunPreview` (DR, TS mirror in `rich-title-draft.ts`) gains `findings: RichTitleFinding[]` (NON_NULL,
  omitted when empty). `RichTitleFinding = {kind: "FONT" | "GLYPH" | "SCRIPT", field: "FONT" | "VALUE" |
  "NULL_TEXT" | "STATE_WORD" | "TOOLTIP" | "DRIVER" | "LEADING_DRIVER" | "RULE", rule?: string, family?: string,
  chars?: string, message?: string}` (`chars` as a string of the distinct characters, in order).
- `RichTitlePreviewModel` gains `missingTitleFont: string` (NON_NULL) and `altTextError: string` (NON_NULL).
- A new GET beside `/api/composer/vs/rich-title/tones`, keyed by the runtime viewsheet and the chart, returns
  `RichTitleTextValue[]` (`{name, label, hidden}`) per C7. The dialog fetches it once on open, on both entry paths
  (menu/double-click and the chart property dialog). `RichTitleDialogModel` and `TitlePropPaneModel` don't change.
- `runPreviews` today lists `rich.getRuns()` with id, match, driver; the findings join each entry by run id.

### 5.3 The ▲/▼ pointer (browser, Q4, Q5)

A pure TS module in NG (working name `rich-title-checks.ts`), run when the Value field commits (`valueChange`, i.e.
Enter or blur) and on dialog open; nothing per keystroke.

**Characters (Q4):** up = ▲ U+25B2, △ U+25B3, ▴ U+25B4, ▵ U+25B5, ⏶ U+23F6, 🔺 U+1F53A, 🔼 U+1F53C; down = ▼ U+25BC,
▽ U+25BD, ▾ U+25BE, ▿ U+25BF, ⏷ U+23F7, 🔻 U+1F53B, 🔽 U+1F53D (code-point iteration, so the emoji's surrogate pairs
count once; a following U+FE0F goes with it).

**Where it looks:** the typed value of text runs and badges. Not "When empty", not translations, not symbols.

**Cases and the fix:**

| Case | Note | Action |
|---|---|---|
| Literal text run that is only triangles and whitespace | pointer note | **Use the Up symbol** (or Down): `convertRun` to a symbol with shape UP/DOWN. Keeps id, colour (foreground), rules, driver, `breakBefore`; size = the run's font (kept, as symbol size reads `run.font`). "Hide when empty" is kept only when the run has its own driver; with none it is cleared, because a text run without a driver tests its own (never empty) literal while a symbol without one reads null and would always hide (builder check). More than one triangle → the first converts, each further triangle becomes a further symbol after it (same copies), within the cap |
| Literal text run with a triangle among text | pointer note | **Use the Up symbol**: split at each triangle. The head keeps the id and its settings; each triangle becomes a symbol (new id via `newRunId`; colour, rules with background and font cleared and driver as `insertDirectionSymbol` copies them; font copied as `insertSeriesDot` does, so it sizes with the word; "hide when empty" copied only when the run has its own driver, so the symbol hides with its words); the text after it becomes a new text run copying every setting of the original except id, value and `breakBefore` (false). Whitespace touching the triangle is dropped (symbols have their own set-off, about one space). Empty heads/tails are not created. If the cell would pass 12 runs, the button shows the cap note instead |
| Badge whose text starts with a triangle (after whitespace), and the badge has no leading symbol | pointer note | **Use as leading symbol**: the triangle (and the whitespace after it) is removed, Leading symbol = Up/Down |
| Badge with a triangle further in, or one that already has a leading symbol | pointer note | none ("A badge's leading symbol always comes first.") |
| Value starting with `=` whose quoted strings hold a triangle | expression note | **+ Auto symbol before it**: `insertDirectionSymbol` (an AUTO symbol before the run, the run's driver, rules), then focus that symbol's Driver field. The expression is never rewritten |
| Value with a whole or embedded `$(…)` (C5) | pointer note | none |

The fix uses a fixed UP/DOWN (the author typed a direction); the note adds "For a direction that follows the data, use
an Auto symbol." After the fix the dialog selects the first new symbol; the preview refreshes as for any edit.

Known edge (accepted): a rule on a run with no driver tests the run's literal text today (a constant); after the
conversion it tests null. Such a rule matched always or never, so the run's colour can change only in that degenerate
case.

Slice 7 side effect (accepted, documented): the head keeps its `Run.<id>` text ID; a translation written for the
pre-split text still shows in that viewer language, as after any edit of a literal run's text.

### 5.4 Trap and expression help (browser, Q7, Q8)

**Tips (Q7 A):** under the Value field (text and badge runs), the Driver field and the Driven by field, a link row:
"Use a Text value ▾" · "Expression tips". The menu lists `textValues` (C7) as "Text3 · Sum(Amount)" (+ " (hidden)");
picking one sets the field to `=Text3.value` through the field's normal `valueChange` path. With no outputs, the menu
shows "No output is bound to one aggregate value." "Expression tips" toggles a block (state per dialog, not stored):

- **Best for a figure:** a Text bound to one aggregate, used as `=Text3.value`. The aggregate runs in the query, can
  use the materialized view, and follows its own conditions, selections and brushing. The run's Format formats it.
- **Small tables only:** `count(Orders['Status?Status == "open"'])` reads every row (about 30 ms per 4,000
  rows, no materialized view).
- **Traps:** `sum(table, 'col', 'cond')` returns 0 in dashboards; `sumif` skips text in the criteria range.

The tips don't contradict slice 4's "Edit conditions…" tooltip (rule thresholds run in the condition scope, without
the chart's `this`/`data`): they speak only of Value, Driver and Driven by.

**Trap detection (Q8 b, C8):** on commit of an expression field:
- a call to one of `average count countDistinct first last max median min mode nthLargest nthMostFrequent nthSmallest
  product pthPercentile sum` (the "Aggregate (Global)" group, `jsFunctions.tree:185-200`) with a quoted string after
  its first argument → warning "In dashboards, this form ignores the column and condition (sum gives 0). Use
  sum(Orders['Amount?Status == "open"']), or a Text bound to Sum(Amount)." (the example names are fixed text);
- any `sumif(` call → information note "sumif only matches numbers in its criteria range; text criteria never match.
  For a sum by a text field use sum(Table['col?Field == "value"'])."

False positives accepted. `sumif` and `countif` are the only `…if` functions (grep `util/script`); `countif` handles
text.

### 5.5 The dialog (Q6)

- **Run pane** gains inputs for its run's preview entry (findings) and the client checks; under each field: the
  findings for it (§3.2 C6), the pointer/expression note with its button, the trap notes, the script error. Style: a
  small line with a warning glyph (amber, theme-aware), text in the body colour, buttons as `btn-link btn-sm` (the
  colour-alone hint's pattern); readable in light and dark and at the three densities. The cap note reuses the
  existing cap wording.
- **Run pane, Font field:** the run's own missing font shows under the Font select / font pane (Q6).
- **Highlight pane:** a rule-font finding (missing font, or glyphs that font can't draw) shows under that rule's font
  editor (rule selected).
- **Structure pane:** an entry whose run has any finding (server or client) shows "!" after its label (C12). Slice 7
  adds "· set by script" to `runLabel`; the mark sits after that.
- **Under the preview:** `missingTitleFont` → "This server doesn't have the title font {0}. Exports use a fallback font,
  so widths, ellipsis and height may differ from the screen." Same `rich-title-preview-note` style as the other notes.
- **Title pane:** `altTextError` under Spoken sentence.
- Warnings never block OK or Convert.
- Findings follow the last preview; client checks follow the draft. A stale preview (up to ~400 ms) is acceptable.

### 5.6 The formula editor's chart context (Q9 ii)

Pass the chart's name as `assemblyName` wherever the dialog opens the formula editor: the three `dynamic-combo-box`es
in the run pane (Value, Driven by, Driver; the combo forwards `assemblyName` to `FormulaEditorDialog`,
`dynamic-combo-box.component.ts:318`) and `editTooltip`. The name is the one the launcher already passes to
`GET /api/vsscriptable/scriptTree` (`rich-title-launcher.ts`). Effect (code read, confirmed in the hand check): the
editor's reloaded column tree gains the worksheet Tables node (`VSScriptableService`, added only with an assembly
name) and the script definitions gain the chart's members (`this`). `isCondition` stays true. The highlight pane's
condition dialog already binds `assemblyName` (unchanged).

### 5.7 The font picker's list (Q9 iii, Q9b revised)

How it works today (code read and probed 2026-12-14): `GET /api/format/fonts` (`FormatController.getFonts`) returns
`GuiTool.getAllFonts()` = `Default`, then the EM user-font labels, then `Common.getAllFonts()` →
`Gop2D.getAllFonts()` = the JDK's `getAvailableFontFamilyNames()`, cached once in the field `fonts`. An EM font is
registered by `PortalThemesManager.initUserFonts` through `GuiTool.getUserFont` (`new StyleFont(created, label)`);
`StyleFont.getFamily(Locale)` returns the label, so the JDK files the font under the label and `new Font(label)`
resolves. But the JDK's family list then holds the file's own family (e.g. `Lato`), which `new Font` resolves to
`Dialog` and the browser doesn't know (`font.css` declares the label).

- **Dead names leave the list (C9):** the Java part of the list keeps only names that resolve on the server, or are
  logical families. EM labels stay (they come from `getUserFonts`). Where the filter sits (`Gop2D.getAllFonts`,
  `Common.getAllFonts` or `GuiTool.getAllFonts`) is the builder's call; check every caller of the chosen method first
  so no non-picker caller changes behaviour.
- **Refresh (C10):** the list is rebuilt after `PropertiesEngine.initFonts` or `PortalThemesManager.initUserFonts`
  registers fonts (or not cached).
- The browser's `FontService` keeps its per-page cache (a reload picks up changes).
- Nothing drawn changes. Every font picker in the product (it is one shared endpoint) loses the dead names; an author's
  stored font that names one still draws as before (stand-in on the server), and in a rich title the D16 font warning
  names it. Exception (final review): the annotation editor (CKEditor with the font list, `supportAllValues: false`)
  drops a stored family that is no longer listed when the annotation is opened and saved (R18, §10).

### 5.8 Items pulled in from the final sweep (Q10)

- **Accessibility Shift+Tab (s6 F1):** in accessibility mode, Shift+Tab out of a chart's first info button to an object
  that takes no DOM focus (a selection list) blurs to `body`, outside the viewer's `(keydown)` hosts, so the next Tab is
  native and lands on the chart's second button. Fix: in `vs-chart.focusInfoButton`, when focus leaves the chart, move
  DOM focus to an element inside the viewer's key handling (the newly focused object's host, else the viewer's keydown
  host) instead of `blur()`. Done when: Shift+Tab out of the chart then Tab moves exactly one object, with no tooltip
  left open.
- **Underline and strike-through on screen (s1 M6):** exports already draw them (`Common.drawString` reads
  `StyleFont.getUnderlineStyle/getStrikelineStyle`). `ResolvedRun` gains a NON_NULL `decoration`
  (`"underline"`, `"line-through"`, both) from the run's resolved `StyleFont`; `vs-rich-title` binds
  `text-decoration` on text runs and badge text. Plain charts unaffected (rich-title model only; the field is omitted
  when there is none, so existing rich-title JSON without decoration is unchanged).
- **NG0956:** the one-item `@for (owner of [run]; track owner)` wrapper exists so the font pane is recreated when the
  selected item changes (s2 R12). Run pane (`rich-title-run-pane.component.html` ~107): `track owner.id`. Highlight pane
  (`rich-title-highlight-pane.component.html` ~101, `@for (owner of [rule]; …)`): rules have no id
  (`RichTitleRuleDraft` = name, conditions, colours, font), so the builder picks a key that silences NG0956 and still
  recreates the font pane when another rule is selected (builder check).
- **Redmine draft (not posted):** `E:/Temp/rich-title-s8-2026-12-14/redmine-draft-pdfprinter-alpha.md`, the PDFPrinter
  image-alpha defect (s3 hand check F1, R17; root cause noted in the s3 fix wave report).

## 6. UI strings (all `_#(js:…)` in the browser; no non-ASCII inside macros, s2 R22)

| Where | Text |
|---|---|
| Run font / rule font | This server doesn't have the font {0}. Exports use a fallback font, so widths, ellipsis and height may differ from the screen. |
| Title font (preview note) | This server doesn't have the title font {0}. Exports use a fallback font, so widths, ellipsis and height may differ from the screen. |
| Glyph (one / several) | {0} draws as an empty box in exports: the server's font {1} can't draw it. The screen may still show it. / {0} draw as empty boxes in exports: the server's font {1} can't draw them. The screen may still show them. |
| Pointer | {0} is a text character: some server fonts draw it as an empty box in exports, and screen readers read out its character name. The Up symbol draws everywhere, can take a tone, and is read as "up". (Down: "The Down symbol … "down".") |
| Pointer, second line | For a direction that follows the data, use an Auto symbol. |
| Pointer buttons | Use the Up symbol · Use the Down symbol · Use as leading symbol |
| Badge, triangle further in | A badge's leading symbol always comes first. |
| Expression note | This expression writes up/down triangles as text. An Auto symbol driven by the same value draws in every output and is read as "up" or "down". |
| Expression button | + Auto symbol before it |
| Links | Use a Text value · Expression tips · Hide tips |
| Menu header / empty | Outputs bound to one aggregate · No output is bound to one aggregate value. |
| Tips | §5.4 |
| Trap, aggregate form | §5.4 |
| Trap, sumif | §5.4 |
| Script error | This expression failed: {0} · The expression failed. |
| Structure mark (hidden text / title) | has warnings · Font, character or expression warnings: select the run. |

The `{0}` characters are inserted outside the macro (s2 R22). Final wording may be tightened in review; meaning stays.

## 7. Model and storage

No new rich-title XML, no new run fields, no change to `RichTitleDraft` storage semantics. New JSON only on the dialog
models (`RichTitleRunPreview.findings`, `RichTitlePreviewModel.missingTitleFont`/`altTextError`), the new
text-values GET and `ResolvedRun.decoration` (NON_NULL). The font list endpoint returns fewer names (dead ones). No
viewsheet, bookmark, EM or export format changes.

## 8. Where it lands

| Layer | Files |
|---|---|
| RT | new `FontProbe`, new `RichTitleChecks` (+ finding types); `RichTitleResolver` exposes the effective font of a run under a given rule (today private `font(run, fmt, useRule)`); `ResolvedRun.decoration` |
| DR | `RichTitleDialogService` (`preview0` findings, text values), `RichTitleDialogController` (text-values GET), `RichTitleEvaluation` (failures variant), `RichTitleRunPreview`, `RichTitlePreviewModel`, new `RichTitleFinding`, new `RichTitleTextValue` |
| Fonts | `Gop2D.getAllFonts` / `Common.getAllFonts` / `GuiTool.getAllFonts` (dead-name filter, refresh), `PropertiesEngine.initFonts`, `PortalThemesManager.initUserFonts` (refresh trigger) |
| NG | new `rich-title-checks.ts` (pointer, split/convert ops, trap scan), `rich-title-draft-ops.ts` (split op), `rich-title-run-pane.component.*`, `rich-title-highlight-pane.component.*`, `rich-title-dialog.component.*` (mark, title-font note, pass findings, fetch text values), `rich-title-title-pane.component.*`, `rich-title-draft.ts` (types) |
| Viewer | `vsobjects/objects/title/vs-rich-title.component.*` (decoration), `vsobjects/objects/chart/vs-chart.component.ts` (focus) |

## 9. Slice 7 overlap (re-checked 2026-12-14 at `5d55f7cd74`: no decision changed)

Slice 7 (`75fdeca354..5d55f7cd74`, 19 commits, worktree clean) was re-checked file by file against this design (record
in `notes.md`):

- **Text helpers (§5.1.3):** confirmed and named in the table: `RichTitleText.runText(run, fmt, tr)`,
  `RichTitleLocalization.nullText/stateWord/ruleWord/tooltipText(…, tr)`, `copy.getRunTranslator()`. Since slice 7's
  FR-I1, the translator reads the whole text ID; the checks see what the preview shows.
- **Rule names:** stored as `Better`/`Worse` for seeded rules; the highlight pane shows `ruleDisplayName(name)`. A
  rule finding carries the stored name; the pane matches it to `rule.name` and shows the display name.
- **Dialog:** `scriptSetsTitle` input, `scriptNote` (a preview note placed before `footnoteNote`; the title-font note
  joins the same list), `rowEntries(draft, scriptSetsTitle)` appends " · set by script" to the label (the "!" mark
  goes after it), launcher sets `dialog.scriptSetsTitle`. `RichTitleDialogModel(draft, rich, scriptSetsTitle)` and
  `TitlePropPaneModel.scriptSetsTitle` (slice 7 FR-M7) exist; slice 8 adds nothing to either.
- **Untouched by slice 7:** `RichTitleEvaluation`, `RichTitleRunPreview`, `RichTitlePreviewModel`,
  `RichTitleDialogController`, the title pane, the run pane's html/ts, `vs-rich-title`, `vs-chart`, the font-list
  classes. `track owner` is still at run-pane html ~107 and highlight-pane html ~101.
- **Interaction:** converting a run whose id is `title` to a symbol while a chart script sets the title makes slice
  7's script note appear (as for any such edit); a split keeps the head's id `title`, so the script still writes it.
  Assembly renames (slice 7) rewrite a `=Text3.value` the "Use a Text value" menu wrote.
- **Reuse:** `RichTitleScriptScan` (DR) has a private JS tokenizer; the RT string-literal extraction may reuse or
  share it (builder's call), not required.

## 10. Known limits (final sweep, recorded)

Stay as they are (owner, Q10): PDF `/Title` `/Author` encoding; worksheet renames of plain-title expressions;
Refresh-off inputs in embedded viewsheets and the plot-highlight lag; the composer strip over a selected chart's title;
text IDs on copy/paste, `Text1`/`Text10`, the translated `<title>` element; strip step-aside (FW-R1) and strip over
the END value (FW-R3) kept as built; info icons not data-coloured (T12-R1); lane width by density; print keeps dark
inks; convert-to-plain reading `=`/`$(` text as expression; no timeout on OK/Convert; the sample note with SQL
aggregation; slice 7's accepted costs; colour alpha on screen (run colours never store alpha); fractional sizes
(browser never gets one); fit edge cases (AUTO-only columns, compact clip at 126 px, no take-back); PNG roughness;
the dialog, series, accessibility, export/print and test minors of slices 2-6 (§7.G of the handoff). Slice 7 keeps
the renameLocalID main bug and the multi-tenant text-ID wipe. Plus slice 8's own: the print-layout PDF isn't checked;
translations into other languages aren't checked; synthesized bold isn't detected; the cluster warning reflects the
composer's server; a stored font naming a dead family still draws in the stand-in (only rich titles warn). Added by
the slice 8 final review and hand check (2026-12-14):
- an annotation that used a family the list no longer offers loses it when opened and saved (R18);
- a failing run value or spoken-sentence expression empties the whole chart in the viewer and exports, as a failing
  plain title does, and the dialog's note doesn't say so (R21);
- after an EM font upload on a running server the warning clears at once, but font sizes already used keep the fallback
  in exports until a restart (R22);
- the picker lists a name twice when an EM label equals its file's family, as it already lists Roboto twice (R23);
- a chart opened on a server without the default family stores the resolved family (e.g. Dialog) in its title's
  default format (`VSAssemblyInfo.updateTitleDefaultFontSize`), so on a server with the family the title-font note
  stays silent while exports draw that stored family. This is not changed, because changing it would change stored
  bytes;
- the filter examples use the bare field name (`Orders['Amount?Status == "open"']`), because `field[...]` is undefined
  in dashboards and counts every row (R20).

## 11. Verification

**Core (JUnit, `@Tag("core")`, run each new class alone):** `RichTitleChecks` with a fake `FontProbe` (each field of
5.1.3; rule fonts; hidden runs; missing font skips glyphs; pointer characters excluded; control/format characters
ignored; title font once); `FontProbe.java2d()` with a repo TTF and logical families; `RichTitleEvaluation` failure
reporting; `RichTitleDialogService` preview findings and script errors (cause message, not the wrapper); the text-values list
(C7 incl. hidden, None aggregate excluded, embedded excluded); `ResolvedRun.decoration` JSON (absent when none); the
font list (dead name from a registered labelled TTF left out, label kept, logical names kept, a later registration
seen). Plain-title byte checks unchanged: `TitleInfoTest`,
`VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest`, `ChartAutoTitleTest`,
`ExporterDarkOptOutTest`, `CardTintExportTest`, plus slice 7's verify set (its Task 15 Step 1 list: slice 6's set, the
byte checks and the guards, plus slice 7's 11 new classes and `BookmarkChromeResolutionTest`; the slow
`RuntimeViewsheetDefaultBookmarkTest` with `-Dsurefire.groups=slow`). A clean `-pl core` test-compile comes first
(slice 7 found stale classes hiding a compile error). xml-formats `RichTitleOfficeExportTest` via the private m2.

**Web:** `rich-title-checks` spec (characters incl. emoji and U+FE0F, each case of §5.3, split ids/settings/cap,
whitespace, expression scan, trap scan incl. `Math.max(`/strings/comments); run pane, highlight pane, dialog (mark,
title-font note), title pane specs (incl. the text-values fetch on both entry paths); `vs-rich-title` decoration; `vs-chart` focus.
Full portal `CI=true npx ng test portal`, eslint on changed files, scoped TL only where real HTTP matters.

**Hand check on :18380** (private home, new folder `Rich Title S8/`; template slice 7's brief if it exists, else slice
6's): a run in a font the server lacks (and the same font present via the private home's `fonts/`, restored after);
the title font missing (private home without Roboto at JVM start, restored); runs with ▲ ▼ → ★ typed and produced by
an expression; each pointer action (only-triangle run, split, badge leading, expression + Auto) and the cap; the "Use
a Text value" menu (hidden output listed) and tips; both traps typed; a failing expression; the formula editor's
Tables node and `this` members before/after; every export (PNG, SVG, PDF, Excel, PPT, HTML, print) for a glyph the
warning names, plus the print layout's behaviour for that glyph (recorded, Q1); underline/strike on screen vs export;
the Shift+Tab fix; the font picker with an EM font uploaded under a label that differs from its file family (label
listed and working in a run with no warning, file family not listed; EM change on the private home only, removed
after); light and dark, the three densities; a plain-title chart beside each (0 px, byte-equal JSON). Watch item
from slice 7: its hand check saw one fixture's plots empty in its PDF export (uninvestigated); record whether any S8
fixture's PDF export shows an empty plot.

## 12. Left to the builder

Names of new classes and fields; the exact quoted-string and call scanner (TS) and Java string-literal extraction; how
`RichTitleChecks` gets the evaluated text of hidden runs; the Java2D test font; finding order in the run pane when a
field has several; the text-values GET's path; where the dead-name filter sits and whether the list invalidates or
stops caching (§5.7); the highlight pane's NG0956 key (§5.8); the element that takes focus in §5.8's Shift+Tab fix;
task split and order (slice 7's files first).
