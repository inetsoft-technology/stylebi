# Chart rich title, slice 4: highlights and drivers, polarity and the state word

Feature #83691 (Epic #74519, Look and Feel). Date 2026-12-11. Status: approved by the owner on 2026-12-11.

This document adds slice 4 to the approved Phase 1 design,
`docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md` (the "Phase 1 design"), and builds on
the approved slice 2 and slice 3 designs (`…-s2-dialog-design.md`, `…-s3-symbols-badges-tones-design.md`, same
folder). Everything there still holds unless this document says otherwise. Read Phase 1 design §4.2 D3, D4, §4.3 N3,
N11, N13, N17, §5, §6 and slice 3 design §3 before this.

Code references were checked against `feature-83691` at `414d4c0ca9` (slice 3 plus the browser baseline fix);
`54845d78f9` (triangles stand on the baseline, `RichTitleLayout.Metrics.lift(shape)`) followed and is the plan's base.

## 1. Intent

After slice 3 a title can show arrows, pills and tones, but nothing in it reacts to the data except an auto symbol's
direction. Slice 4 makes colour follow the data: every run (text, symbol, badge) can carry highlight rules tested
against its driver, a badge can be told whether higher is better or worse so its rules are written for the author,
the matching rule's name can show as a state word, and a run can hide when its data is missing. Missing data and
blank text stop leaving empty bands in the title. The goal throughout is that good and bad never rest on colour
alone, and that the colours the feature picks follow light and dark.

## 2. Goals, non-goals, anti-goals

**Goals**
- Any run can carry named highlight rules; the first rule whose condition holds for the run's driver sets the run's
  colour (and font, where §3.1 Q3 allows) in the browser and in every export.
- Thresholds work with constants, `$(var)` and expressions; an unset threshold variable is no match; the run's
  variables are asked for when the dashboard opens.
- A badge's polarity writes its "Better" / "Worse" rules; its state word shows the matching rule's name.
- "Hide when empty" hides a run with missing data; a line, cell or row with nothing to show takes no space.
- The dialog edits rules in a compact Highlight region, with tones first, the current match shown, and a hint when
  colour alone carries meaning.

**Non-goals (slice 4)**
- Cell-box highlights, script access to runs (Phase 2).
- The spoken sentence and spoken "better/worse" (slice 6). Value runs, fitting, wrapping (slice 5).
- Translations of state words and rule names per locale, renames inside drivers and conditions (slice 7).
- Glyph warnings (slice 8). A background behind a highlighted text run (§3.1 Q3).

**Anti-goals: it fails if any of these happen**
- A chart without a rich title changes in any byte: XML, model JSON, export output. This includes its plain title
  and its own chart highlights.
- A plain Text (or any other) highlight changes behaviour in any way, including how it treats an unset threshold
  variable and the stored condition types it changes today.
- A rule's evaluation changes the stored rules (condition types, replaced variables).
- A threshold that is an expression or a variable shows a stale or missing match on any path (viewer, apply, preview,
  export), the way slice 2's apply once drew "—" for `=expr` runs.
- A tone in a rule draws the value of the wrong look in any output.
- Good and bad rest on colour alone without the dialog saying so (§3.1 Q5).

The slice 1-3 anti-goal "a text-only rich title from slices 1-3 stays byte-identical" is **dropped** (owner, 2026-12-11):
the feature is unreleased and no production title uses it. Rich-title layout and XML may change where this document
says so.

## 3. Decisions

### 3.1 Owner's answers (2026-12-11)

**Q1. Rules are edited in a compact Highlight region inside the rich-title dialog** (option a). It sits in the detail
column between the run pane and the cell pane (Phase 1 §6 order Run, Highlight, Cell). It lists the selected run's
rules, shows the selected rule's look with tone-first fields, and "Edit conditions…" opens the existing condition
dialog (`VSConditionDialog`) with one field, "Driver". Rejected: embedding the shared `highlight-pane` (about 400 px
tall in a 760 px dialog, shared by every highlight dialog, plain colour pickers) and opening the existing highlight
dialog on top (no tones, no result preview, a third stacked dialog).

**Q2. Polarity seeds a "Better" / "Worse" pair.**
- A badge's Polarity select offers None, Higher is better, Higher is worse. A new badge starts at None, so a status
  badge (`=sla`, 98.2) never turns green just for being above zero.
- Picking a direction on a badge with no rules seeds two rules on the badge's driver (its value when no driver):
  higher is better gives `Driver > 0` → good tone named "Better" and `Driver < 0` → bad tone named "Worse"; higher
  is worse gives the same conditions with the tones swapped (`> 0` → bad "Worse", `< 0` → good "Better"). Zero,
  null and NaN match neither: the pill stays neutral and a leading auto symbol is flat (or follows its own driver,
  Q7).
- Switching polarity re-seeds only while the pair is exactly as seeded. An edited pair, or other rules, are replaced
  only after the dialog asks.
- The names are the default state words: "Better" and "Worse" (owner). They are catalog strings in the dialog; the
  author can rename them like any rule.
- The state word is the matching rule's name, drawn inside the pill after the text ("▲ 8.3% Worse"), in the badge's
  font and ink. "Show state word" is off by default (board 3's "higher is worse" pills show no word); the hint (Q5)
  offers it. No match, no word.

**Q3. What a matching rule sets, per run kind.**

| Run kind | A matching rule sets | Fields for the selected rule |
|---|---|---|
| Text | text colour, font | Colour (tone-first), Font |
| Symbol | colour | Colour (tone-first) |
| Badge | pill fill and ink, font; the leading symbol follows the ink | Badge colour (one tone sets fill and ink; Custom opens Background and Text, as slice 3 Q6), Font |

- A rule changes only what it sets; a rule that sets only a font leaves the colour where the run's own chain puts it.
- What it sets beats the run's own colour and a badge's picked pill, as a Text highlight beats its format today.
- Rules are tested top to bottom; the first whose condition holds is the match.
- Text runs get no background: drawing one is a new primitive in the layout, painter and browser, and tinting a box
  on a threshold is Phase 2's cell-box highlight.

**Q4. One collapse rule: a line, cell or row with nothing to show takes no space**, whether its runs are hidden by
"hide when empty" or came out blank.
- A run with "hide when empty" (N11) hides when its driver, or its value when it has no driver, is null, NaN or
  ±Infinity. A symbol has no value, so a symbol with the flag and no driver is always empty.
- A hidden run takes no width, no height and no set-off.
- A text run whose text comes out blank (an expression returning "", or a null value whose null text is "") takes no
  width and no height. This changes slice 1's M1 (a blank run held its line's height).
- A run without the flag whose value is null shows its null text ("—" by default): it is visible, so nothing
  collapses (board 3).
- A line with nothing visible is dropped. A cell with nothing visible draws nothing, its box included (an empty pill
  looks broken, "Fill the cell" too), and an AUTO column that only such cells fill shrinks away with its gap, as for
  "hide when narrow". An AUTO-height row with nothing visible is dropped with its row gap.
- A row with a fixed pixel height keeps it; the lane never goes below the density height.
- The title height can therefore change with the data and move the plot; an author who wants a steady layout sets a
  title height.

**Q5. The colour-alone hint.** One line under the Highlight list, with one-click fixes. It is advice; it never blocks
OK.
- Shown on a text run when a rule sets a colour and the run has its own driver (its words don't show what was
  tested: "Revenue below plan" turns red on `actual − plan`).
- Shown on a badge when a rule sets a colour and "Show state word" is off (a fresh polarity badge included: ▲ in red
  under "higher is worse" says up, only colour says bad).
- Never on a symbol: its shape is already a non-colour cue.
- On a text run: **+ Up/down symbol** inserts an auto symbol before the run with the same driver and a copy of its
  rules (useful when the driver is a signed change); **+ State badge** inserts a badge after the run with no text,
  the same driver, a copy of the rules and "Show state word" on, so the pill reads "Worse" (works for any threshold).
  On a badge: **Show state word**.
- On a text run the hint goes away once its cell holds a symbol or badge with the same driver. Both inserts respect
  the 12-runs-per-cell cap and say so when blocked.
- A badge with no text, no shown state word and no leading symbol has nothing to show and takes no space (Q4), so a
  state badge whose driver matches nothing disappears instead of drawing an empty pill.

**Q6. How a rule tests the driver.**
- The condition dialog shows one field, "Driver". Its type comes from what the driver evaluates to on the current
  data when the dialog opens: a number, or text that parses as a number ("12.4"), is a number; a date is a date;
  anything else is text. When it evaluates to nothing in the editor, the field is a number. The type picks the
  dialog's operators and value editor; thresholds keep constant, `$(var)` and expression.
- **The rule's own type decides** (owner, after the builder check, 2026-12-11). When the author edits a rule, its
  condition takes the Driver field's type; seeded polarity rules are numbers. At run time the driver is read as that
  type on a working copy of the rules, never the stored ones. Text that parses as a number counts as a number
  (slice 3's direction rule), so "12.4" > 0 matches. A driver that can't be read as the rule's type matches nothing:
  "N/A", "12.4%" and "0.0%" against a number rule match nothing, the same stance as slice 3's flat arrow, so "zero
  matches neither" holds for formatted text too. A rule written while the driver was text stays a text rule; a number
  driver then compares as its text. (This replaces the brainstorm's "the type is worked out again from the runtime
  value on every evaluation", under which `Driver > 0` matched "N/A" and "0.0%" as text.)
- A null driver matches no rule, even an "is null" rule; NaN and ±Infinity count as null. The run shows its normal
  colours, as a Text highlight does today (`OutputVSAssemblyInfo.updateHighlight` returns on a null value). Missing
  data is handled by the null text and "hide when empty".
- An unset threshold variable is no match. The change lives in the rich title's own evaluation; the shared
  `Condition` and `TextHighlight` keep today's behaviour for every other highlight.
- Every `$(var)` in a run's rules joins the chart's open-time prompt.
- Thresholds take part in the normal refresh: see C1.

**Q7. A leading symbol's own driver.** Board 4's "driven by" field sits beside Leading symbol.
- Empty (default): the symbol follows the badge's driver, as today.
- Set: the symbol's arrow follows its own driver, so a pill coloured by "vs plan" can carry an arrow for "vs last
  quarter".
- The badge's own Driver still drives its rules, polarity and "hide when empty". The symbol keeps taking the badge's
  ink, so its colour comes from the matching rule, never from the driver it follows.

Where the driver fields show:

| Field | Shows when |
|---|---|
| Driver, text run | the run has a rule, or "hide when empty" is on |
| Driver, symbol | its shape is Auto, it has a rule, or "hide when empty" is on |
| Driver, badge | its leading symbol is Auto, it has a rule, or "hide when empty" is on |
| "driven by" | only while the leading symbol is Auto |

A driver is stored only while its field shows (slice 3 R14, extended). Text-run drivers are no longer stripped on OK.
The note under a symbol's Driver says what an empty one does: "Empty hides the symbol." while "hide when empty" is on
and no series is bound (Q4: a symbol has no value to fall back on), otherwise "Empty means no change."

**The anti-goal ruling** (2026-12-11): see §2. It also frees slice 3's R15 split (§3.2 C9).

### 3.2 Claude's calls (the owner may overrule)

**C1. Rules are tested where run values are worked out, and the match is kept (approach A, §10; owner approved the
approach).**
- One step tests every run's rules: on a working copy of each run's highlight group it reads the driver as each
  rule's type (Q6), replaces variables with the dashboard's variables, sets the condition query
  sandbox (the one `OutputVSAssemblyInfo.updateHighlight` gets: `box.getConditionAssetQuerySandbox(vs)`), treats an
  ignored (unset-variable) condition as no match, and finds the first matching rule. The run keeps the matched rule
  as runtime state, like a dynamic value's runtime value: reset with `resetRuntimeValues`, carried by clone, never
  written to XML.
- Expression thresholds are not dynamic values: the condition machinery evaluates them at match time through that
  query sandbox. So "taking part in the refresh" means the match step runs inside every refresh that works out the
  title's values, after them, with the sandbox's variables and query sandbox.
- The step runs wherever the title's values are worked out: the viewer refresh (`ViewsheetSandbox`, where the
  chart's view dynamic values execute), apply (`ComposerObjectService`, after `RichTitleEvaluation.execute`), the
  dialog preview (`RichTitleDialogService.preview`) and any export path that executes them. One shared helper
  executes the values and then matches, and every caller goes through it, so no path can do one without the other.
- Layout, the resolved model, the browser, the painter and every export read the kept match; none of them tests a
  rule. The resolver stays free of the sandbox.

**C2. Storage of rules.** Each run has an optional highlight group saved in the existing `<HighlightGroup>` XML form
inside the run element (Phase 1 §5). A small rich-title highlight type extends `TextHighlight` so a colour can be a
tone: it writes the tone name in its own attributes (for example `fgTone="bad"`), only when set, and a fixed colour in
the existing `foreground` / `background` attributes. The shared `HighlightGroup` gains only what is needed to create
that type when parsing a run's group (it hard-codes `new TextHighlight()` today) and to clone it; plain highlight XML
is unchanged byte for byte. A rule with no condition is not saved (`TextHighlight.writeXML` already skips it).

**C3. New run settings and their storage.** `TitleRun` gains the highlight group and `hideWhenEmpty`; `BadgeRun`
gains `polarity` (null = None), `showStateWord`, and the leading symbol's own driver (a `DynamicValue2`, null =
the badge's driver). Each is written only when set. The leading driver joins the run's dynamic values, reset, clone
and equals, like `driver`.

**C4. Colour resolution with a match.** The resolver takes the kept match into the slice 3 chains:
- text and symbol: colour = the rule's foreground (ink) if it sets one, else the slice 3 chain; text font = the
  rule's font if set, else the run's;
- badge: effective background = the rule's background if set, else the badge's; effective foreground = the rule's
  foreground if set, else the badge's; then slice 3's badge rules (neutral pill when both are empty; a tone fill's
  ink when only the background is set); font = the rule's if set;
- tones resolve for the output's look (slice 3 C8); a rule's font follows the layout font scale like an explicit run
  font (slice 2 C6).

**C5. The state word in layout and text.** When "Show state word" is on and a rule matches, the badge's drawn text is
its text, a space, and the rule's name (just the name when the text is empty). It is measured and cut like badge text.
The one-line text (N17) gives the badge's symbol word, its text and the state word when shown; runs hidden by
"hide when empty" are left out.

**C6. Line breaks around hidden runs.** A hidden or blank run's "start a new line" passes to the next visible run in
its cell, so the lines that remain keep their structure.

**C7. State word names.** The dialog seeds the names in the author's language (`_#(js:Better)`, `_#(js:Worse)`) and
the viewer shows the stored name. Showing a state word in each viewer's own language joins the run translations of
slice 7 (N15).

**C8. Polarity details.** Polarity is stored on the badge: it drives the select, tells the dialog whether the rules
are still the unedited pair, and is what slice 6's spoken "better/worse" reads. "Unedited" means the rules are
exactly the seeded pair for the current polarity (names, conditions, colours, no font, in order); nothing else is
stored for it. Picking None removes an unedited pair and keeps edited rules. Picking a direction when other rules
exist asks "Replace this badge's rules with the Better / Worse pair?"; no keeps the rules and still stores the
polarity.

**C9. One ellipsis rule.** With the anti-goal dropped, slice 3's R15 split goes: on every line the ellipsis cuts the
last non-empty text segment. With Q4, blank runs no longer exist in a laid-out line, so the rule is the same in both
readings.

**C10. Dialog details.**
- The Highlight region: header "Highlight" with **+ Add** and **Edit conditions…** (board 4); one row per rule with
  its name, its condition text (the existing `conditionToString` pipe; the field reads "Driver") and a chip showing the
  rule's look in the chart's look (a pill for a badge, coloured text otherwise), and a "now" marker on the rule that
  matches the current data; under the list, "Driver now: −3.2" or "Driver is empty", from the preview; the selected
  rule's fields per Q3; Rename, Up, Down, Delete.
- **+ Add** asks for a name (the existing `add-highlight-dialog`, which refuses duplicates), then opens the condition
  dialog. A rule left without a condition shows "(no condition)" and is not saved.
- A soft cap of 8 rules per run in the dialog (D15 style: Add disabled with a tooltip). Loading XML is not capped.
- The preview response gains, per run, the matched rule's name, the driver's type for the condition dialog, and the
  driver's current display text. Before the first preview the "Driver" field falls back to a number.
- The condition dialog is opened as `highlight-dialog` opens it (a stacked modal, a copy of the condition list),
  with the rich-title dialog's `variableValues`, no trap check.
- Run pane: "Hide when empty" (every kind), the Driver field per the Q7 table, and for a badge the Polarity select,
  "Show state word", and "driven by" beside Leading symbol.
- The hint's inserts: the new symbol takes over the run's "start a new line" so it stays on the run's line; a copied
  text-run rule with a tone colour becomes a badge rule with that tone as both fill and ink (the badge field's
  meaning); a custom colour copies as ink only.

**C11. Threshold expressions run where Text highlight thresholds run.** D4 says a threshold keeps the condition
dialog's options, "a JavaScript expression in dashboard scope". The condition machinery evaluates it at match time in
the dashboard scope (`AssetQueryScope` chained to `ViewsheetScope`, restricted): other assemblies (`Text1.value`) and
parameters are reachable; the chart's own `this` and `data` are not, unlike a run's value and driver (D21). Authors
compare against the chart's data by putting it in the Driver (`=data['Sum(Actual)'] - data['Sum(Plan)']`, threshold
0). The "Edit conditions…" tooltip says so in one line. A threshold whose expression fails or evaluates to null counts
as no match, like an unset variable (the condition machinery swallows the failure when a query sandbox is set, and
would otherwise compare against the expression's text).

**C12. The plain-highlight regression check pins today's results.** `TextHighlight.replaceVariables` clears every
condition's `ignored` flag after `ConditionList.replaceVariables` sets it, so today a Text highlight compares its value
against the unreplaced variable rather than skipping the condition. The anti-goal test records today's actual result
for each operator with an unset variable, before and after slice 4, instead of asserting "matches".

## 4. Model

```
// inetsoft.uql.viewsheet.internal.richtitle
TitleRun (abstract)        // + HighlightGroup highlight (null = none)                      [Q1, C2]
                           // + boolean hideWhenEmpty                                         [Q4]
                           // + runtime: the matched rule (not stored)                        [C1]
   TextRun                 // unchanged
   SymbolRun               // unchanged
   BadgeRun                // + Polarity polarity (null = None), boolean showStateWord        [Q2]
                           // + DynamicValue2 leadingDriver (null = the badge's driver)       [Q7]
Polarity                   // HIGHER_BETTER | HIGHER_WORSE
RunHighlight extends TextHighlight   // colours as RunColor (tone or fixed)                  [C2]
```

- XML: the group as `<HighlightGroup>` inside the run element; new attributes and children written only when set.
  Names are the builder's.
- Draft (`RichTitleDraft.Run`, TS `RichTitleRunDraft`): `highlights` (list of rules: name, condition list in the
  condition dialog's model form, foreground and background as opaque colour strings `#rrggbb` / `tone:<name>`, font),
  `hideWhenEmpty`, `polarity`, `showStateWord`, `leadingDriver`. Conversion both ways is lossless; drivers follow the Q7
  storage rule.
- The chart's variables (`ChartVSAssembly.getAllVariables()`, which already merges the chart's own highlight
  variables) also merge every run's rule variables when the chart has a rich title, so the open-time prompt asks for
  them.

## 5. Evaluation, layout and resolution

- Evaluation: C1. Driver type and coercion: Q6. A null, NaN or ±Infinity driver skips matching.
- `RichTitleLayout`: hidden and blank runs produce no segment (Q4, C6); empty lines, cells (and their boxes), AUTO
  columns and AUTO rows collapse (Q4); a badge with nothing to show takes no space (Q5); the state word joins the
  badge text (C5); one ellipsis rule (C9).
- `RichTitleResolver`: colours and fonts from the kept match (C4); a leading symbol's direction from its own driver
  when set, else as today (Q7).
- One-line text (`RichTitleText`): C5.
- Nothing new reaches the browser model beyond what the resolved runs already carry: the server decides every colour,
  word and position (N7).

## 6. Drawing

No new drawing primitive. The browser, the painter, exports and print draw the resolved model as in slice 3. Tones in
rules resolve for each output's look like every other tone (slice 3 C8, `AbstractVSExporter.richTitleDark`).

## 7. The dialog

- **Run pane:** "Hide when empty" checkbox on every kind; the Driver field per the Q7 table; badge: Leading symbol
  with "driven by", Driver, Polarity, "Show state word".
- **Highlight region** (new component, plugged into `.rich-title-detail` between the run and cell panes): C10, Q3.
- **Hint:** Q5.
- **Condition dialog:** Q6, C10.
- **Preview:** unchanged in form; the server applies matches and collapse, so the preview shows the real result;
  the response carries the per-run match, driver type and driver text (C10).
- **Draft ops (TS):** seed / re-seed / remove the polarity pair, the "unedited pair" test, rule add / rename / move /
  delete, the hint's two inserts, all pure and unit-tested.

## 8. Where it lands

| Layer | Change |
|---|---|
| Model + XML | `TitleRun` highlight group and `hideWhenEmpty`; `BadgeRun` polarity, `showStateWord`, leading driver; `Polarity`; `RunHighlight`; parse/write, clone, equals, reset, dynamic values; `HighlightGroup` creation hook |
| Evaluation | the shared match step (C1) and its callers: `ViewsheetSandbox`, `ComposerObjectService`, `RichTitleDialogService`, export paths; `RichTitleEvaluation` helper |
| Prompt | `ChartVSAssembly.getAllVariables()` merges run rule variables |
| Layout + resolver | `RichTitleLayout` collapse, state word, one ellipsis rule; `RichTitleResolver` colours and fonts from the match, leading driver |
| One-line text | `RichTitleText` state word, hidden runs |
| Draft + endpoints | `RichTitleDraft`, `RichTitleDrafts` (rules, settings, driver storage rule); condition list conversion; preview model per-run match, driver type and text |
| Dialog | run pane fields; new Highlight region component; hint; polarity ops; condition dialog wiring; TS draft and ops |

## 9. Verification

- A chart without a rich title: byte-identical XML, model JSON and export output; the slice 3 plan's Task 13 byte-check
  classes (`TitleInfoTest`, `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest`,
  `ChartAutoTitleTest`) still pass. A Text highlight with an unset threshold variable gives the same result per
  operator as before slice 4 (C12); its stored condition types still change as today.
- XML and draft round trips: rules with tones and fixed colours and fonts, polarity, state word, hide when empty,
  leading driver; a plain `HighlightGroup` writes the same XML as before.
- Evaluation, with the seeded pair (`> 0` Better, `< 0` Worse, number rules):

  | Driver | 5 | −5 | 0 | null | NaN | ±Infinity | `"12.4"` | `"-3"` | `"12.4%"` | `"0.0%"` | `"N/A"` |
  |---|---|---|---|---|---|---|---|---|---|---|---|
  | Match | Better | Worse | none | none | none | none | Better | Worse | none | none | none |

  Also: a date rule with a date driver and with an unparseable string (no match); a text rule with a string driver
  and with a number driver (compared as text); first match wins; an unset `$(var)` threshold is no match, a set one
  matches; an expression threshold reading another assembly matches, a failing or null one is no match; the stored
  group is unchanged after evaluation (types and variables).
- Runtime paths (sandbox-backed, the slice 2 C1 lesson): after apply, in the preview and in the viewer refresh, a run
  whose threshold is `$(var)` or an expression shows the matched colour without another refresh; the open-time prompt
  lists a run rule's variable.
- Polarity: both directions seed the right conditions, tones and names; re-seed on switch only while unedited; None
  removes an unedited pair; the state word shows the matched name, no word on no match.
- Colours (unit): Q3 per kind, C4 precedence, dark tones in rules, a font-only rule keeps the colour, the leading
  symbol takes the matched ink, a leading symbol with its own driver points its own way.
- Layout (`FakeTextMeasurer`): hidden runs take no space; blank text runs take no height; empty lines, cells (no
  box), AUTO columns and AUTO rows collapse with their gaps; fixed rows keep their height; the lane minimum holds; a
  break on a hidden run passes on; an empty badge takes no space; the ellipsis cuts the last non-empty text run on a
  text-only line.
- One-line text: state word when shown and matched; hidden runs left out.
- Dialog (TS): Highlight region add/rename/move/delete/cap, "(no condition)", the now marker and driver text from a
  preview answer, colour fields per kind, the hint's rules and its two inserts (cap respected), Driver field
  visibility per Q7, polarity seed/re-seed/confirm, the condition dialog gets one "Driver" field of the previewed type
  (number before any preview).
- Live hand check (composer and viewer, light and dark): pattern A's delta badge with "higher is worse" (▲ red,
  "Worse" on), a sentence run coloured by a driver with the hint and both inserts, a `$(var)` threshold with and
  without a value (prompt on open), a "vs Q2" label hiding with its delta and the row collapsing, a blank expression
  run collapsing its line; PDF, PNG, Excel and PowerPoint exports agree with the browser.

## 10. Approaches considered

- **A. Test rules where run values are worked out, keep the match (chosen by the owner).** One step on the existing
  refresh, apply and preview paths; every reader uses the kept result; the same shape as Text highlights today. Risk:
  a path that works out values without matching shows stale colour; guarded by the single helper and sandbox-backed
  tests of each path.
- **B. Test rules inside layout.** Always fresh and enforced by the compiler, but more than ten layout callers (model,
  height, each export, print, preview) would need the dashboard's variables and query sandbox, some of which don't have
  them (the title height inside the chart info), and rules would be re-tested on every layout.
- Editing UI (Q1): a compact region (chosen), the shared highlight pane embedded, or the existing highlight dialog
  stacked on top (§3.1 Q1).

## 11. Deferred

- Phase 2: cell-box highlights; script access to runs, highlights and polarity.
- Slice 5: value runs, fitting, wrapping; the ellipsis cascading to earlier runs.
- Slice 6: spoken "better/worse" for a badge with polarity; a text run coloured by a hidden driver adds nothing to the
  spoken sentence (D10).
- Slice 7: state words and rule names in each viewer's language; renames inside drivers, leading drivers and
  conditions (`VSUtil.renameHighlightDependeds`).
- Open owner notes carried from earlier slices: PDFPrinter image alpha (unfiled); print keeps dark inks on a light
  page; viewer lane width by density.

## 12. Left to the builder

- XML attribute and element names; the draft's JSON form of a condition list (watch slice 2's R2: Jackson needs type
  information for polymorphic models).
- How the shared `HighlightGroup` creates the rich-title highlight type when parsing and cloning (smallest change,
  plain XML unchanged).
- Where exactly the match step hooks into `ViewsheetSandbox` and the export paths, provided every path that works out
  the title's values also matches (C1) and a test covers each.
- How an unset variable is turned into no match on the working copy. `TextHighlight.replaceVariables` clears the
  `ignored` flag (C12), so a `RunHighlight` that inherits it cannot rely on `Condition.isIgnored()` afterwards.
- The stored name of the condition field (the dialog and the list must read "Driver").
- The component breakdown of the Highlight region and its fields.
