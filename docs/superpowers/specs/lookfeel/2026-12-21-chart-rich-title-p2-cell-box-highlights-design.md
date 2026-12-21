# Chart rich title, Phase 2 item 2: cell-box highlights

- Date: 2026-12-21
- Feature: #84495, child of #84493 (Phase 2 of the chart rich title, #83691; epic 74519).
- Branch: community `feature-84495`, off a fresh `origin/epic-74519` (designed at `a9d8afd988`; the branch base
  `4afe24e4d2` changes no rich-title file). One PR into `epic-74519` (owner, P2).
- Decisions log: `E:/Temp/rich-title-p2-cellbox-2026-12-21/notes.md` (owner's words first). Mockups:
  `E:/Temp/rich-title-p2-cellbox-2026-12-21/.superpowers/brainstorm/1625-1797870203/content/` (`tint-look.html`,
  `cell-pane-v2.html`).
- Builds on: the Phase 1 master design `docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md`
  (D4 data-driven colour, N3 tones), s4 highlights and drivers, s5 fit (the hugging box), s6 speech, s7 lifecycle
  (renames, text IDs), and the dialog-groups design (`2026-12-16-chart-rich-title-dialog-groups-design.md`).

## 1. Intent

The design artifact's D4 ends: "Phase 2 adds the same HighlightGroup to a cell box, so a pill or the whole header
cell can tint on a warning or critical threshold, as KPI cards commonly do." Its prior-art table cites Tableau and
FineBI for threshold colour.

The 2026-12-09 survey found no chart card in the 15 mockups with a tinted header box: patterns A, C and D appear only
on text-only KPI tiles, and those tiles show state with red or green delta text, which run highlights already do.
So this item is mostly groundwork for the KPI card's tinted tiles, built in the shared layer, with a lean chart UI.
On a chart it lets a pill around a value and its caption, or a whole header cell, tint when its value crosses a
threshold. A badge already tints by rule; a box adds the case where the tint wraps several runs or the whole cell.

## 2. Decisions (owner, 2026-12-21)

| # | Question | Owner's answer |
|---|---|---|
| S1 | Scope of #84495 | "A": cell-box highlights only, lean, in the shared layer, with a small Highlight section in the Cell pane. Series colour on badges, rules and boxes, and the info footnote on screen, are parked until a real dashboard needs them; on-screen text under a chart belongs to the Phase 3 chart footer. |
| S2 | How a matched box looks (mockup `tint-look.html`) | "A": the tone's pale fill; runs that take the box's text colour take the tone's ink; runs with their own colour keep it; badges keep their pills. Rejected: B solid fill, C coloured edge. |
| P | The behaviour played back (mockup `cell-pane-v2.html`) | Not overruled; recorded in §4 as Claude's calls. |
| S3 | What the box tests | "go with your pick": the box's Driver follows a run in the same cell by default, picked from a list, with "Use a different number" for its own expression. A deleted run leaves no driver (no match) and the dialog says so. |
| — | Approach | Handed to Claude ("go with your pick"); §5. |

## 3. Goals, non-goals, anti-goals

**Goals**
- A cell box can carry highlight rules tested against its own driver. The first rule that matches sets the box's
  background and the text colour of the runs in the box that have no colour of their own.
- The driver follows a run in the cell by default; an author can give the box its own expression instead.
- A Highlight section under Box in the dialog's Cell pane, built from the run Highlight pane's parts.
- The tint is the same in the viewer, the composer, the dialog preview, every export and print.
- The state does not rest on colour alone: the dialog says so and offers a state badge in one click, and screen
  readers hear the matched rule's name.
- Everything lives in the host-neutral layer, so a Text card in KPI card mode gets it without new chart code.

**Non-goals**
- Series colours on badges, rule colours or boxes; the info footnote in the browser or the preview (S1, parked).
- A box edge or outline, a solid "strong" fill, rule colours overriding runs that set their own colour (S2).
- Polarity (Higher is better / worse) on boxes: thresholds such as "below 99.5" aren't about direction, so box rules
  start from "+ Add".
- A rule changing the box's font, radius, padding or fill-the-cell.
- A box following a run in another cell; a box following another box.
- Box rules from script. Item 4 (script API) may expose them; its rule "a matching highlight still wins over a
  scripted colour" will apply.
- KPI card mode itself.

**Anti-goals: it fails if any of these happen**
- A chart without a rich title, or a rich title whose boxes have no rules, changes in any byte: XML, client model JSON,
  title height, export output.
- A classic (unmarked) chart changes in any way.
- The screen and an export show a different tint for the same data.
- A rule matching or no longer matching changes the title's layout or height. A match changes colours only.
- A stale tint: a box keeps a rule colour after its driver or threshold changed (for example through the resolved
  title cache, §4.3).
- A box shows a rule colour with no driver, an empty driver, or an unset threshold variable.
- The meaning rests on colour alone and the dialog doesn't say so.
- Old rich-title XML fails to load.
- A shared piece is built so that it only works on a chart (Phase 2 §5).

## 4. Design

### 4.1 Model and XML (host-neutral, `inetsoft.uql.viewsheet.internal.richtitle`)

`CellBox` gains:
- `String id`: a hidden, stable ID from the title's run ID sequence (`rN`, `RichTitle.runIdMark`), set when the box
  gets its first rule. It keys the box's translation rows (§4.6) so they survive moving the cell. `highestRunId` /
  `getEffectiveRunIdMark` count box IDs too, so a run and a box never share an ID.
- `String follow`: the ID of the run in the same cell the box follows, or null.
- `DynamicValue2 driver`: the box's own expression (literal, `=expr`, `$(var)`), or null.
- `RunHighlightGroup highlightGroup`: the rules, the same class runs use (`RunHighlight`: `fgTone`/`bgTone` or fixed
  colours; the rule's font is ignored for a box).
- Runtime only (not in XML, `equals` or `hashCode`; reset by `resetRuntimeValues`, copied by `clone`): `matchName`.

The box's driver value (a new method taking its cell):
- the own driver's runtime value when `driver` is set; it wins if a hand-edited XML has both;
- else the followed run's `getDriverValue()` when `follow` names a run in the cell. That one call covers every kind:
  a text run or a badge returns its Driver if set, else its value (`TextRun.getDriverValue`); a symbol returns its
  Driver;
- else null, which never matches (D4).

Which runs a box can follow (C1): a text run or a badge whose value is not a literal
(`RichTitleLocalization.isLiteral` false: an `=expr` or `$(var)`) or that has a Driver, and a symbol with a Driver.
Never a caption (a literal text run or badge without a Driver: its "driver" is its own fixed text, read as a string, so
a numeric rule could never match), a key run or an info symbol.

XML: today `<box .../>` is self-closing. A box with at least one rule that has a condition (the s4 rule R18: a rule
counts once it has a condition) writes `id` and `follow` as attributes and `<driver>` (CDATA) and
`<HighlightGroup>` (as runs write them) as children, in an open `<box ...>...</box>` element. A box without such a
rule writes exactly today's bytes; its id, follow and driver are not written. Old XML (no children, no new
attributes) loads as a box without rules. `equals`, `hashCode` and `clone` include the new design fields (rules
compared as `TitleRun` compares them: only when one has a condition).

`RichTitle` aggregates that walk only runs today must also take boxes:
- `getDynamicValues()`: the box's own driver, so `ChartVSAssemblyInfo.getTitleDynamicValues` executes it with the
  title's other values. A followed run's value is already there.
- `hasRules()`: true when a box has a rule with a condition. `ViewsheetSandbox.matchRichTitle` returns early on
  false, so without this box rules never run.
- `getAllVariables()`: the box rules' variables (prompting, `$(var)` thresholds).
- `renameDepended(...)`: the box's driver and its rules (`VSUtil.renameHighlightDependeds`).
- `resetRuntimeValues()`: the box's `matchName`.

### 4.2 Matching

`RichTitleMatch.match(rt, vars, querySandbox)` tests each box after all runs, with the same `firstMatch` (first rule,
top to bottom; empty driver no match; a rule's own type decides; an unreadable driver is no match; an unset threshold
variable is no match), and keeps the result as the box's `matchName`. Its callers do not change:
`ViewsheetSandbox.matchRichTitle` (with its per-thread guard), `VGraphPair` and `RichTitleEvaluation`.

`ChartVSAssembly.getRichTitleDependeds` adds the assemblies the box rules' thresholds read, so a box rule follows a
Refresh-off input the way run rules do since slice 4.

### 4.3 Resolving colours

In `RichTitleResolver.content`, a cell whose box matched a rule:
- the colour inherited by its runs is the rule's text colour (`Role.INK` for the look) when the rule sets one, else
  the box's own text colour, else the title ink, exactly the order used today without a match;
- runs with their own colour and runs whose own rule matched keep theirs, as today. Badges keep their own fill and
  their own text colour; a badge whose text colour is automatic takes the cell's inherited colour today (a custom
  fill with no text colour, `RichTitleResolver.badge`), so it takes the matched one too (C3). Tone fills and the
  neutral default keep their tone inks, as today.

The box fill is the rule's background (`Role.FILL` for the look) when the rule sets one, else the box's own
background. Today `RichTitleLayout.resolve` reads the fill straight from `CellBox`. **The matched fill must reach the
layout through the content the resolved-title cache is keyed on:** `ResolvedTitleCache.Key` holds the `RichTitle`
(whose `equals` ignores runtime match names) and the per-run content map. Two resolves that differ only in a box's
match must not share a cache entry; resolves of titles without box rules must key and behave as today. The builder
picks the carrier (a per-cell fill in the content step, or the box match names in the key).

Unchanged rules that apply to a tinted box:
- the matched fill paints exactly where the box's own background paints today, with no new rule (C4): a fill box
  paints the cell; a hugging box hugs the lines that still show; a hugging box whose lines fitting emptied paints
  nothing (s5 ruling 12-11); a box with no lines at all covers the cell (`RichTitleLayout.resolve`, unchanged; such a
  cell usually takes no space, s4 Q4);
- a match changes colours only, never geometry: padding, radius and the hugging rectangle are the same, so the
  title height and every position are identical whether a rule matches or not;
- F5 (fix wave): nothing derived from the plot enters the title-height `content()` path. Box matches are set by the
  sandbox before resolving, like run matches.

### 4.4 Drawing

The browser (`vs-rich-title`), the Java painter (`RichTitlePainter`), every export and print already draw the
resolved cell's background and each run's resolved colour. No change is expected there; the hand check proves it.

### 4.5 Speech

`RichTitleSpeech`: when a cell's box matched a rule, the rule's name (translated, §4.6) is said once, after that cell's
spoken text and a comma pause: "99.3% SLA, Warning, Service uptime, Last 30 days, Target 99.5%, down 0.2 pts". A cell
with nothing to say adds nothing. When a badge in the same cell already says the same word (its spoken rule word,
`RichTitleSpeech.badgeText`, equals the box's translated rule name), the box's name is not said again (C2): "+ State
badge" copies the box's rules, so without this the cell would say "Warning, Warning". A different word, such as a
delta badge's "Worse" beside the box's "Warning", is still said. The one-line text (N17) and the overflow tooltip do not show the rule name (it isn't
visible). `altText`, when set, still replaces the whole sentence.

### 4.6 Localization (s7)

Every box rule name gets a row in the Localization pane, "Title rule: <name>", child `Rule.<boxId>.<name>` (the
existing `ruleChild` form, with the box ID where a run ID goes), because box rule names are always spoken (badges list
theirs only when a state word or polarity uses them). `RichTitleLocalization.rows`, `children` and `prune` cover box
rows; the speech reads the name through the translator.

### 4.7 Renames and lifecycle (s7)

- Assembly rename: `RichTitle.renameDepended` (§4.1).
- Worksheet rename: `AssetWSDependencyTransformer` rewrites `./cell/*/driver`, which already matches
  `./cell/box/driver`; the plan confirms it with a test. `AssetDependencyTransformer.isInRichTitle` already keeps any
  rule under `richTitle` from being read as a column.
- A followed run is deleted in the dialog, or leaves the cell: the draft clears `follow`; the box has no driver until
  the author picks another run or uses a different number, and the section says why (§4.8). On the server a `follow`
  naming no run in the cell is no driver plus a `RichTitleChecks` finding on the box's Driver.
- Undo, bookmarks, copy and paste: the box rules are part of `RichTitle`, so `TitleInfo` clone, equals and XML carry
  them. Nothing special.
- `RichTitleScriptScan`: no change (script cannot set boxes yet).

### 4.8 The dialog

Cell pane (`rich-title-cell-pane`), nested under Box after "Fill the cell", a group with the band "Highlight · this
box" (mockup `cell-pane-v2.html`):
1. **Driver.** A select "Follows: <the run's one-line text>" listing the cell's runs that can be followed, in order,
   and a link "Use a different number" that swaps it for the run pane's Driver field (`dynamic-combo-box` with the
   formula editor, `$(var)`, the Data checks traps and findings). A link "Follow a run" swaps back. When the box gets
   its first rule, the select starts on the first run that can be followed (§4.1; captions are never in the list, so
   the "Open tickets" cell starts on "412"); with none, the own-expression field shows. After the followed run is
   deleted, or turns into a caption: "The run this box followed was deleted. Pick a run or use a different number."
   (a caption gets "… can no longer be followed …").
2. **+ Add**, **Edit conditions…** (the existing condition dialog, one field "Driver", typed by
   `RichTitleMatch.driverType` of the box's current driver), the rule list with the "now" mark, Rename, Up, Down,
   Delete. Same rule caps as a run.
3. **Colour** of the selected rule: the badge colour field (`rich-title-badge-color-field`): tone chips set background
   and text colour together; Custom gives Background and Text; "Unchanged" keeps the box's own. No font.
4. **Driver now: X** / **Driver is empty**.
5. **The colour-alone hint**, "Only colour shows the state.", with **+ State badge**, when a rule sets a colour and no
   badge in the cell already shows a state word for the same driver. "+ State badge" adds a badge at the end of the
   cell (the cell's run cap applies, as for runs): its Driver is the box's effective driver as an expression (the own
   expression; or the followed run's Driver; or the followed run's value expression), its rules are copies of the
   box's (a tone becomes the badge fill, as `insertStateBadge` does), Show state word on, no value.

Turning Box off drops the box with its rules, as it drops its other settings today.

Behind it:
- Drafts: `RichTitleDraft.Box` (Java) and the TS draft gain `id`, `follow`, `driver` and `highlights` (the run rule
  shape); `RichTitleDrafts` converts both ways (Spring-free condition conversion, as runs); `RichTitleEvaluation`
  (preview and apply) needs nothing beyond §4.1-4.2.
- Preview: `RichTitlePreviewModel` gains box previews (cell, match, driver type, driver text), as `runPreviews` does
  for runs, for the "now" mark, Driver now and the condition dialog's field type.
- Whether the run Highlight pane component is generalized to a rule owner or a box variant is made is the builder's
  call; the strings and behaviour above are fixed.

### 4.9 The host seam (KPI card)

The model, XML, matching, resolving, layout, speech and localization changes all sit in
`inetsoft.uql.viewsheet.internal.richtitle`, which imports no chart classes; the dialog parts are the shared
rich-title components. A Text card in KPI card mode supplies nothing new for this item: the scope that evaluates the
box's own driver and thresholds, and the call to `RichTitleMatch.match` after its values execute, are what it must
supply for run drivers and run rules anyway. The chart-side touch points (`ViewsheetSandbox.matchRichTitle`,
`ChartVSAssembly.getRichTitleDependeds`, `ChartVSAssemblyInfo.getTitleDynamicValues`) gain no box-specific code
beyond what `RichTitle` aggregates.

### 4.10 Everything else stays

Run highlights, badges, symbols, the key run, series colours, fit, the title height, the lane and the hover strip are
unchanged. A box without rules behaves and writes exactly as today.

## 5. Approaches considered

- **Chosen: rules on the box, matched in the runs' pass.** `CellBox` carries a driver (a link to a run or its own
  expression) and a `RunHighlightGroup`; `RichTitleMatch` tests boxes after runs, so a followed run's value is
  ready; the resolver turns a match into the box fill and the inherited ink; the outputs draw what they already draw.
- **A hidden "box run" holding the rules.** Ruled out: it gets the run plumbing for free, but every list of runs
  (layout, one-line text, speech, the script API to come, renames, the dialog) would have to skip it.
- **The box takes a followed run's matched colour, with no rules of its own.** Ruled out: it can't express thresholds
  the runs don't have, such as Warning and Critical on the value while the badge rates the change.
- **Work out the tint in the browser.** Ruled out: it breaks N7 and D9 (the server decides, every output draws the
  same).

## 6. Tests

Core (new classes `@Tag("core")`, run alone too; Spring context per the root `CLAUDE.md` where they reach `Common`,
`SreeEnv` or `Catalog`; layout tests use `FakeTextMeasurer`):
- Model and XML: round trip of a box with follow, own driver, id and rules; a box without rules writes today's bytes;
  old XML loads; equals, hashCode, clone (match name excluded); `getDynamicValues`, `hasRules`, `getAllVariables`,
  `resetRuntimeValues`, `getEffectiveRunIdMark` with box IDs.
- Matching: follow a text run (its value), a badge (its Driver), a symbol (its Driver); own driver wins; a missing
  run, an empty driver and an unset threshold variable never match; first match wins; a Refresh-off input threshold
  reaches a box rule. Followable: a literal caption is not, an `=expr` or `$(var)` value is, a Driver makes any text
  run or badge followable.
- Resolving: matched fill and ink per tone in light and dark; custom colours; "Unchanged" keeps the box's own;
  inheriting runs take the rule's ink, runs with their own colour and matched runs keep theirs; a badge with a custom
  fill and automatic text takes the matched ink, tone and neutral badges keep their tone inks; the matched fill paints
  where the box's own background paints (fill box, hugging box, fit-emptied hugging box paints nothing); geometry
  identical matched and unmatched; the cache never serves a resolve whose box match differs.
- Speech: the rule name once after the cell's text, translated; nothing without a match; not repeated when a badge in
  the cell already says the same word, still said beside a different badge word; `altText` still wins.
- Localization: rows, children and prune for box rules.
- Renames: assembly rename in the box driver and a rule threshold; worksheet rename of `./cell/box/driver`.
- The plain-title byte checks of handoff §8: `TitleInfoTest`, `VisibleDesignValueRoundTripTest`,
  `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest`, `ChartAutoTitleTest`, `ExporterDarkOptOutTest`,
  `CardTintExportTest`, plus the `RichTitle*Test` / `ChartRichTitle*Test` sets.

Web (`ng test portal --include`, TL with `portal:test-tl --include`, never the full TL suite):
- The Highlight group shows only with Box on; the follow list holds only runs that can be followed; Use a different
  number and Follow a run swap; Add, Edit conditions, Rename, Up, Down, Delete; the colour field; Driver now; the
  hint's conditions and the "+ State badge" result; the deleted-run note; draft round trip.

## 7. Verification (live hand check, private server)

As in Phase 1 §7 step 6, on a private server (never :8080 or the shared mapdb): the two mockup headers (an SLA pill
with Warning below 99.5 and Critical below 99.0; an "Open tickets" fill cell with Critical above 300), a threshold read
from a Refresh-off input, a box following each run kind, a box with its own expression; light and dark, three
densities; viewer, composer, dialog preview; every export format and print; a plain-title chart and a rich title
without box rules beside them, proven unchanged; the screen reader sentence in the accessibility tree.

## 8. Builder check and Claude's calls

A builder check (an independent read as the implementer, against `origin/epic-74519`) raised four questions. Each was
checked in the code and settled by Claude without changing an owner decision; the owner can overrule any of them.

| # | Question | Claude's call |
|---|---|---|
| C1 | Should the follow list and its default skip captions? A literal text run's driver is its own text, read as a string, so in the "Open tickets" cell the default would follow the caption and "above 300" could never match. | Yes. Only runs whose value is an expression or variable, or that have a Driver, can be followed (§4.1); the default is the first of those (§4.8). |
| C2 | Should the box's rule name be spoken when a state badge in the cell already says it? "+ State badge" copies the box's rules, so the cell would say "Warning, Warning". | Not when a badge in the cell says the same word; a different word is still said (§4.5). |
| C3 | Does a badge with a custom fill and automatic text take the rule's text colour? Today that badge takes the cell's inherited colour. | Yes: the matched ink is simply the colour the cell passes down; badges keep only what they set themselves (§4.3). |
| C4 | When a hugging box has no lines, does a matched tint paint the whole cell? Today a box with no lines covers the cell, and one whose lines fitting emptied paints nothing. | The matched fill paints exactly where the box's own background paints today; no new rule, so boxes without rules stay byte-identical (§4.3). |

Calls made while writing, played back to the owner on 2026-12-21 and not overruled (§2 P): the rules belong to the
box and show only while Box is on; a rule sets background and text colour, never font, radius or edge; first match
wins, empty driver or unset threshold is no match; the colour-alone hint with "+ State badge"; the spoken rule name;
the same tint in every output; no polarity on boxes; the host seam; renames, bookmarks and undo as for run rules.
Also Claude's, not played back: a box writes its id, follow, driver and rules only when it has a rule with a
condition (§4.1, so a draft box whose rules have no condition saves as today's box, as run rules do); box IDs come
from the run ID sequence (§4.1); every box rule name gets a Localization row (§4.6); turning Box off drops its rules
(§4.8).

## 9. Left to the builder

- Field, attribute, string-key and draft names.
- The carrier of the matched box colours into the layout and the cache key (§4.3), within its stated requirement.
- Generalizing the Highlight pane component or making a box variant (§4.8).
- Where the box's driver value method lives (on `CellBox` taking its cell, or on `TitleCell`).
