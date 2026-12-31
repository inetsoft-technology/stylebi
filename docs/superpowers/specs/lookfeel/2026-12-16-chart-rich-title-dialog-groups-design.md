# Chart rich title dialog: settings grouped by what they depend on

- Date: 2026-12-16
- Branch: community `feature-83691`, base `487dce702c` (local, not pushed)
- Feature: #83691, epic 74519
- Mock-up the owner chose from: `E:/Temp/feature-83691/work/dialog-clarity/index.html`
  (also the claude.ai artifact "Rich title dialog clarity"), Option B

## 1. Intent

When an author picks something in the rich title dialog, the settings it reveals should
read as belonging to that choice. Today they don't. For example, with a badge's Leading
symbol set to Auto, a field labelled "Driven by" appears at the same indent as every
other field and directly above a second field, "Driver". Nothing says that Driven by
belongs to the leading symbol, or which of the two numbers wins.

The fix reorganizes the dialog's right-hand panes. Settings sit in groups under small
headers with separator lines, like the chart's context menu. Each revealed setting is
nested under the choice that reveals it. Driver heads a group of the settings that read
it. Bands show which scope each setting applies to. Nothing changes about what any
setting does.

## 2. Goals, non-goals, anti-goals

Goals: fix the eight findings of the 12-16 review.

| # | Finding | Fixed by |
|---|---|---|
| F1 | Driven by doesn't say what it drives | 4.2 Leading symbol group, Follows nested under Shape |
| F2 | Driver can appear above the control that revealed it (Hide when empty, a new rule, Polarity) | 4.3 Data checks: Driver is always shown on symbols and badges, and is a fixed line on text runs |
| F3 | Driver has four users but looks like it belongs to one | 4.3 Used by line, consumers grouped after Driver |
| F4 | When empty and Hide when empty sit eight rows apart | 4.1 null text nested under Value; 4.3 Hide sits next to Driver with a label naming what it checks |
| F5 | Info symbol settings are split (footnote in the Title section) | 4.1 footnote moves under Shape: Info |
| F6 | Revealed settings look like the fields after them | 6 `.rich-title-kids` rail on every reveal |
| F7 | Four scopes in one list | 4.0 scope bands |
| F8 | Why a setting is off is shown only on hover | 4.5 and 4.6 inline reasons for Wrap and Shrink when narrow |

Non-goals:
- The left pane (Columns chips, column editor, Rows and runs tree, run buttons).
- The preview and its notes.
- The draft model, the saved XML format, resolution and drawing.
- The server, except the one storage rule in 4.10.
- How highlight rules are edited (the condition dialog, Rename, Up and Down).
- New settings, removed settings, or a change to any setting's effect.

Anti-goals (the work fails even if it otherwise works when):
- Any setting behaves differently, or an untouched OK changes a saved title. The only
  intended change to saved output is 4.10.
- A setting that a choice reveals appears anywhere except directly under that choice, in
  both visual order and tab order.
- An element id that specs or the live-check scripts use changes without a reason.
- A new string is missing from srinter or from the fr, ja or zh catalogs.
- The dialog gains a horizontal scrollbar at its default width.

## 3. Decisions

### 3.1 Owner (2026-12-16)

- Option B from the mock page: menu-style group headers with separators, revealed
  settings nested with an indent and a rail, Driver as the head of a Data checks group,
  scope bands, and reasons shown inline.
- A Driver is kept whenever it is set, except on info symbols (4.10).
  - The builder check found that the server saves a Driver only while something reads
    it, and the new layout shows the field in more cases.
  - The owner chose to apply the server's own rule ("kept while the dialog shows its
    field") to the new layout, rather than drop what the author typed or hide the field
    again.

### 3.2 Claude's calls (the owner may overrule)

1. On a text run with no Driver, Data checks shows one line, "Driver: the value", with a
   "Use a different number" button that reveals the field. This is how the mock-up shows
   it. The alternative, hiding the line until a rule or Hide needs it, is exactly what
   causes F2.
2. Group headers copy `.contextmenu-group-heading`: small capitals at 0.75em, weight 600,
   opacity 0.6. This is how the mock-up shows them, and it matches the menu the owner
   pointed to.
3. On a badge, the select in the Leading symbol group is labelled "Shape", not "Leading
   symbol", so the label doesn't repeat its group header. This also parallels the Symbol
   group.
4. Fallbacks are shown as placeholders where the field is an expression combo box
   (`promptString`): Follows shows "Empty: the Driver", and Driver on text and badges
   shows "Empty: the value". The notes "Empty means the badge's driver." and "Empty means
   the value." are dropped. A symbol's Driver keeps its note ("Empty hides the symbol." /
   "Empty means no change."), because what an empty Driver does there depends on Hide.
5. Shrink when narrow is turned off with an inline reason when the run's cell doesn't
   span a Fill column, and keeps its stored value, the same as Wrap does today.
   - Verified in `RichTitleLayout`: an Auto column is as wide as its content, so
     `RichTitleFit.fit` returns early (`line.width <= avail`) and a value run never
     shrinks there.
   - Since changed: an Auto cell now ends at the title's end (D5 in the phase 1 design),
     so the checkbox works in any column and has no reason line. This also replaces 4.6.
6. The selected highlight rule's Colour and Font nest under the rule list. They are
   settings of the selected rule.
7. Show state word moves into the Highlight pane, because its words are the rule names.
   It keeps its id, its tooltip and its STATE_WORD findings.
8. The Hide label follows `TitleRun.isHidden()`, series case included. A run coloured by a
   series hides when its series isn't in the chart, and checks the Driver only if one is
   set; it never checks the value.
   - The label drops "this run" and "this symbol", because the pane already names the
     run. That leaves four labels.
   - Found by the builder check.

## 4. Layout

The order below is the DOM order and the tab order. "Nested" means inside a
`.rich-title-kids` block placed directly after the trigger's form row (see 6). Ids not
mentioned keep their current values.

### 4.0 Scope bands

Each pane starts with a band in place of its current `.rich-title-section-label`. A band
shows a bold title and, optionally, a muted scope line.

| Pane | Band title | Scope line |
|---|---|---|
| run | This run | |
| highlight | Highlight | this run |
| cell | Cell | row r, column c · every run in this cell |
| row | Row r | every cell in this row |
| title | Whole title | |

### 4.1 Run pane

Type (`rich-title-type`), unchanged, first.

Text and badge runs, group **Content**:
1. Value (`rich-title-value`), with its findings, pointer note, traps and links, all unchanged.
   - Nested: "If the value is missing, show" (`rich-title-null-text`, relabelled from
     "When empty"), with placeholder "—", its tooltip, and NULL_TEXT findings.
2. Format (`rich-title-format-mode`).
   - Nested, when Format is chosen: the formatting pane.
3. Font (`rich-title-font-mode`).
   - Nested, when Custom font is chosen: the font pane.
   - The FONT findings go under the select when the pane is closed, and after the pane
     when it is open.

Symbol runs, group **Symbol**:
1. Shape (`rich-title-shape`).
   - Nested, when Auto: a note that reuses the existing string "Auto follows the Driver:
     up above zero, down below zero, flat at zero or with no number."
   - Nested, when Info:
     - Tooltip (`rich-title-tooltip`), with its expression button, TOOLTIP findings and
       traps.
     - "Export info text as footnote" (`rich-title-footnote`), moved from the title pane,
       with the same tooltip and the note "Applies to every info symbol in this title."
       It still sets `draft.infoFootnote`.
2. Size (`rich-title-size-mode`).
   - Nested, when Pixels: the pixel input (`rich-title-size`).

Badge runs, group **Leading symbol**, after Content:
1. Shape (`rich-title-leading`), relabelled from "Leading symbol" (call 3).
   - Nested, when Auto: Follows (`rich-title-leading-driver`, relabelled from "Driven
     by"), with placeholder "Empty: the Driver", its tooltip, LEADING_DRIVER findings,
     traps and links.

All runs except info symbols, group **Data checks** (4.3).

Group **Colour**:
- The colour field without its visible "Colour" label, which the header replaces. The
  field's `label` input still names its group for screen readers.
- "Add a dot before it" and its cap note follow, unchanged.

Group **Place in title**:
1. Column (`rich-title-column`).
2. Start a new line (`rich-title-break`).
3. Text runs only: Shrink when narrow, never cut off (`rich-title-value-run`), as in 4.6.

### 4.2 Why Leading symbol is its own group

Follows is a setting of the leading symbol only. Driver is the badge's own number, which
rules, Hide and Polarity also read. Keeping them in different groups, with Follows nested
under its Shape, is what fixes F1.

### 4.3 Data checks

1. Driver:
   - Symbols and badges: the field (`rich-title-driver`) is always shown.
     - Placeholder "Empty: the value" on badges (call 4).
     - A symbol keeps its current `driverNote`.
     - Its tooltip, DRIVER findings, traps and links are unchanged.
   - Text runs: the field is shown when `run.driver != null`, or after "Use a different
     number" was pressed for this run.
     - Placeholder "Empty: the value".
     - Otherwise a dashed line shows "Driver: the value" and a link button "Use a
       different number" (`rich-title-driver-open`).
     - Pressing the button shows the field and focuses it.
     - The reveal is pane state for the selected run. Clearing the field leaves it shown
       until another run is selected.
2. Used by line (`rich-title-driver-users`), a muted note:
   - "Used by: " followed by the current consumers, joined with ", ":
     - "Auto shape": a symbol whose shape is Auto.
     - "Leading symbol": a badge whose leading shape is Auto and whose `leadingDriver` is
       empty.
     - "Highlight rules (n)": n is the number of rules that have a condition, the same
       test as `hasRules`.
     - "Hide when missing": `hideWhenEmpty` is on and Hide reads the Driver or the value.
       That is, the colour doesn't follow a series, or it does and a Driver is set.
   - With no consumers, the line reads "Highlight rules, Hide when missing and Auto
     symbols read this number."
   - On a text run showing the one-line form, the line appears under that line.
3. Hide (`rich-title-hide-empty`). The label states what `TitleRun.isHidden()` checks,
   and the tooltip is unchanged (call 8):
   - Colour follows a series, with a Driver: "Hide when its series isn't in the chart or
     the Driver is missing".
   - Colour follows a series, without a Driver: "Hide when its series isn't in the chart".
   - Otherwise, with a Driver (always the case for a symbol that has one): "Hide when the
     Driver is missing".
   - Otherwise, without a Driver: "Hide when the value is missing". This applies to text
     and badges. A symbol has no value, so it reads "Hide when the Driver is missing".
4. Badges only: Polarity (`rich-title-polarity`), with the same select, tooltip and ask
   flow as today.
   - Nested, when `isUneditedPair(run)`: "Sets up the Better and Worse rules under
     Highlight."

`showsDriver` is replaced by a visibility rule matching item 1, and `tipsHost` uses the
new rule. `showsLeadingDriver` is unchanged.

### 4.4 Highlight pane (not shown for info symbols, as today)

1. Band (4.0), then Add and Edit conditions, unchanged.
2. The rule list, then Rename, Up, Down and Delete.
   - Nested, for the selected rule: its Colour, then its Font select. When Custom font is
     chosen, the font pane is nested under the select. The rule's findings follow.
3. The Driver now line and the colour-alone hint, unchanged.
4. Badges only: Show state word (`rich-title-state-word`), moved from the run pane, with
   its tooltip and STATE_WORD findings.

### 4.5 Cell pane

1. Band (4.0).
2. Box (`rich-title-box`).
   - Nested, when on: Background, Text colour, Radius, Padding, and Fill the cell.
3. Row span, Column span, and Hide when narrow, unchanged.
4. Wrap, up to 2 lines (`rich-title-wrap`). When it is turned off (`!canWrap`), the
   existing string "Only cells in a fill column wrap" shows as an inline muted line
   under it, as well as on hover.

### 4.6 Shrink when narrow

- When the run's cell doesn't span a Fill column (`!spansFillColumn(draft, cell)`), the
  checkbox is disabled and keeps its stored state.
- An inline line under it reads "Only works in a Fill column."
- Its tooltip is unchanged.
- Since changed: see the note at decision 5.

### 4.7 Row pane

1. Band (4.0).
2. Auto height (`rich-title-row-auto`).
   - Nested, when off: Height (`rich-title-row-height`).
3. Vertical alignment and Delete row, unchanged.

### 4.8 Title pane

Band (4.0), then Screen reader text and its error line. The footnote checkbox leaves this
pane (4.1).

### 4.9 Colour fields

- `rich-title-color-field`: the Custom colour editor and the Series block (the bound
  series and the series list) nest under the chips.
- `rich-title-badge-color-field`: the Custom block (Background and Text) nests under the
  chips.

### 4.10 Server: a Driver is kept whenever it is set

- Change `RichTitleDrafts.applyCommon` from
  `run.setDriver(auto || group != null || r.isHideWhenEmpty() ? r.getDriver() : null)` to
  keep `r.getDriver()` whenever it is set.
- Update the method's Javadoc, and drop its `auto` parameter if nothing else uses it.
- Info symbols still have their Driver cleared after `applyCommon`, which matches the
  dialog: they have no Data checks.
- The leading driver rule is unchanged. Follows is kept only under an Auto leading
  symbol, and it shows only there.
- Effects:
  - A Driver typed on a run that nothing reads now survives OK. Examples: an Up symbol
    with no rule, a text run opened with "Use a different number", or Auto changed to Up
    after a Driver was typed.
  - A Driver that nothing reads doesn't change the drawing.
  - The preview goes through the same conversion, so a broken expression in such a
    Driver now gets its DRIVER warning.
  - Existing titles are unaffected: their stored Driver is already null wherever the old
    rule dropped it, so an untouched OK writes the same XML.

## 5. Visibility rules (summary)

| Setting | Shown when |
|---|---|
| Format pane | Format is chosen |
| Font pane | Custom font is chosen (run and rule) |
| Tooltip, footnote | the symbol's Shape is Info |
| Auto note | the symbol's Shape is Auto |
| Pixel size | Size is Pixels |
| Follows | the badge's Shape is Auto |
| Data checks group | the run is not an info symbol |
| Driver field | symbol or badge; or a text run with a Driver or that was opened |
| Driver line | a text run without a Driver that wasn't opened |
| Polarity note | the badge's rules are the unedited Better/Worse pair |
| Show state word | badge (Highlight pane) |
| Box settings | Box is on |
| Height | Auto height is off |

Every row in this table is a nested block, except the Driver field, the Driver line,
Data checks and Show state word.

## 6. Styling

- New shared stylesheet `rich-title-groups.scss`, listed in `styleUrls` of the run,
  highlight, cell, row and title panes and of both colour fields:
  - `.rich-title-group` wraps a group: `role="group"` and `aria-labelledby` set to its
    heading's id.
  - `.rich-title-group-heading` copies `.contextmenu-group-heading`, plus a top hairline
    in `--inet-default-border-color` that runs the pane's full width, and spacing from
    `--inet-space-*`.
  - `.rich-title-kids`: a left rail 2px wide, an indent that lines the children up with
    the trigger's label text, and spacing from `--inet-space-*`.
  - `.rich-title-scope`: a band with a subtle background and top and bottom hairlines.
    The title is bold and the scope line muted. Both themes must be legible.
- Only tokens and Bootstrap variables already used in the portal. No fixed colours.
- `.rich-title-section-label` stays for the left pane.

## 7. Strings

New or changed visible strings, each added to `srinter.properties` and to the
`srinter_fr_FR`, `_ja_JP` and `_zh_CN` catalogs. Follow the branch's glossary:
- run: segment / 要素 / 片段.
- driver: valeur pilote / 判定値 / 判定值.
- Where an English word already has a key with the wrong sense, use a `richTitle.*` id.

This run · Content · Data checks · Place in title · this run (band scope) · every run in
this cell · every cell in this row · Whole title · Follows · If the value is missing,
show · Empty: the Driver · Empty: the value · Driver: the value · Use a different number
· Used by: · Auto shape · Highlight rules · Hide when missing · Highlight rules, Hide when
missing and Auto symbols read this number. · Hide when the Driver is missing · Hide when
the value is missing · Hide when its series isn't in the chart · Hide when its series
isn't in the chart or the Driver is missing · Sets up the Better and Worse rules under Highlight. · Applies to every info symbol in
this title. · Only works in a Fill column.

These are reused unchanged: Shape, Symbol, Leading symbol, Colour, Highlight, Cell, Row,
Export info text as footnote, Only cells in a fill column wrap, and the Auto shape
tooltip string.

## 8. Tests

Update the specs that pin today's layout:
- Driver visibility in `rich-title-run-pane.component.spec.ts`: around lines 316-369,
  644-663, 765-824 and 1131-1167.
- The field order list at line 353.
- The footnote cases in `rich-title-title-pane.component.spec.ts`, which move to the run
  pane spec.
- The state word cases, which move to the highlight pane spec.
- The TL run pane spec, wherever it relies on order or labels.

Add:
- A text run: the Driver line shows with no Driver; "Use a different number" reveals the
  field and focuses it; the field shows when a Driver is set.
- Symbols and badges (not info): Driver is always shown. Info symbols: no Data checks.
- The Used by text for each consumer and for none.
- The four Hide labels, series cases included, and the matching Used by entry. The
  Polarity note only for an unedited pair.
- The footnote under Info only, and not in the title pane.
- Follows' placeholder.
- Shrink when narrow and Wrap: disabled, with the inline reason, outside a Fill column.
- Every group has `role="group"` and a heading named by `aria-labelledby`.
- Structure: each nested block's previous sibling is its trigger's form row, for
  Follows, the null text, the Format and Font panes, the Tooltip, Pixels, the Box
  settings, Height and the rule detail.

Core (4.10):
- `RichTitleDraftsTest.driversFollowTheStorageRule` (line 327): every run with a Driver
  now keeps it, so its `false` cases become `true`. Add an info symbol case, which stays
  null.
- Look for other core tests that depend on a Driver being dropped, and run
  `RichTitleDraftsTest` on its own.

Run:
- The portal specs in the `rich-title` folder.
- The TL run pane spec, scoped with `--include` on `portal:test-tl`.
- eslint on the touched files.
- The catalog scan, which must find every new string in all four catalogs.

## 9. Verification

Live check on the branch's private server, in light and dark, against the six scenarios
of the mock page:
- a badge with an Auto leading symbol;
- a badge after picking a Polarity;
- a text run after ticking Hide;
- a symbol with Auto shape;
- an info symbol;
- a cell box with Wrap.

For each scenario, confirm that:
- every revealed setting appears directly under its trigger, in place and in tab order;
- no setting appears above the control that was changed;
- the saved title is byte-identical before and after an untouched OK.

## 10. Approaches considered

- **A, indent and rail.** Today's order, with revealed settings nested, and Driven by
  renamed. It is small, but adding a rule still makes Driver appear above, and the
  scopes still read as one list (F2 partly fixed, F5, F7 and F8 open).
- **B, menu-style sections (chosen).** Fixes F1 to F8 with template, stylesheet and
  component getter changes, plus the one server rule in 4.10.
- **C, cards with the choice in the header.** Also fixes F1 to F8, but needs a new
  component and costs a click per closed card. Power BI's card-style format pane drew
  complaints about extra clicks and unfamiliar categories.

Dropped:
- Sentence labels such as "Point up when [Driver] rises": a control inside a sentence
  can't be reordered for fr, ja or zh.
- Tabs per scope: they hide settings that affect each other.

## 11. Left to the builder

- Catalog keys, within the glossary rule in 7.
- Ids for new elements, other than those named here.
- Exact token choices and spacing in `rich-title-groups.scss`, within 6.
- Whether the band is plain markup in each pane or a tiny shared component.
- How the specs are regrouped after the moves.
