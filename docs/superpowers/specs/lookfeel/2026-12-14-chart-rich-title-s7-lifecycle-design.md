# Chart rich title, slice 7: lifecycle (renames, translation, auto title, script `title`, bookmarks and undo)

Feature #83691 (Epic #74519, Look and Feel). Date 2026-12-14. Status: approved by the owner on 2026-12-14.

This document adds slice 7 to the approved Phase 1 design,
`docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md` (the "Phase 1 design"), and builds on
the approved slice 2-6 designs (`…-s2-dialog-design.md`, `…-s3-symbols-badges-tones-design.md`,
`2026-12-11-chart-rich-title-s4-highlights-drivers-design.md`, `2026-12-11-chart-rich-title-s5-fit-design.md`,
`2026-12-12-chart-rich-title-s6-series-info-speech-design.md`, same folder). Everything there still holds unless this
document says otherwise. Read Phase 1 design §2 (anti-goal on `title` scripts), §4.2 D14, D18, D21, §4.3 N4, N9, N10,
N15, N17, the "Bookmarks" paragraph, §7 (Storage, Renames, Auto title, Script, Localization rows), slice 2 design C5
(run IDs and their mark), slice 3 design C10 (the `title` run as a badge or symbol), slice 4 design C7 (rule names)
and slice 6 design §2 and P3 before this.

Code references were checked against `feature-83691` at `75fdeca354` (slice 6 complete). Paths: RT =
`core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`, DR = `core/src/main/java/inetsoft/web/composer/vs/richtitle/`,
CVAI = `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java`, web =
`web/projects/portal/src/app/`.

## 1. Intent

A rich title has to keep working after it is written, through the things that happen to a chart later:

- **Names change.** An assembly is renamed, a worksheet table or column is renamed, a measure's formula changes. Today
  none of this reaches the rich title: a run's `=Text1.value` breaks when `Text1` becomes `Revenue`, and a word bound
  to the `Sum(Sales)` series loses its colour when the column becomes `Revenue`, although the plot keeps it.
- **Viewers read other languages.** Today a rich title shows only the author's words, and even the product's own words
  (Better, Worse) are stored in the author's language.
- **The binding changes.** A modern chart's plain title follows its binding while it still reads "Chart" or the last
  auto text (N4); a rich title's runs don't.
- **Scripts write `title`.** Today a chart script's `title = "x"` on a rich chart has no visible effect.
- **Bookmarks and undo** must keep and restore the title.

## 2. Goals, non-goals, anti-goals

**Goals**
- An assembly rename reaches every expression in the rich title and every rule threshold of its runs.
- A worksheet table or column rename rewrites the rich title's expressions.
- A colour-bound word follows its series wherever the plot's colour follows it (worksheet column rename, formula or
  calculation change on the same column, multi-style switch).
- Product words read in each viewer's language. Custom words read in the viewer's language where the author assigned a
  text ID in the Localization pane and the admin supplied the translation; the pane lists every custom word a viewer
  sees or hears.
- Text IDs of things no longer in the title are removed when the title is applied; undo brings them back with the
  title.
- Rebinding a chart moves the auto text into literal runs that still read "Chart" or the previous auto text.
- A chart script's `title` write shows in the `title` run and a read gives that run's text, so read-and-append
  scripts keep working; when the write can't show, the dialog says so.
- Restoring a bookmark keeps the rich title and re-evaluates it; undo restores it with its colour bindings, the hidden
  legend and its text IDs.
- Renaming an assembly with text IDs no longer crashes.

**Non-goals (slice 7)**
- Script properties for runs (N10, Phase 2).
- Translating the new product words into the language packs: they get translations the way product strings normally
  do. (The example packs `community/community-examples/localize/srinter_*.properties` have none of up, down, no change,
  thousand, million, billion, Better, Worse.)
- Worksheet renames rewriting the plain title's expression, or any other assembly's `=expr` property. No transformer
  rewrites any of them today (only assembly scripts and the viewsheet init script); that is a general product gap.
- Following a series through a replaced colour field, a removed measure or a renamed data value: the plot loses that
  colour too, so the word goes absent (D18).
- Slice 8 (font and glyph warnings, the typed ▲/▼ pointer, D21 formula aids).
- Text IDs travelling with copy and paste of a chart (the plain title's don't either).
- The `Text1`/`Text10` quirk of `Util.renameScriptDepended` (a rename also changes longer names that contain the old
  one), as for every expression today.

**Anti-goals: it fails if any of these happen**
- A chart without a rich title changes in any byte: XML, model JSON (including the chart-areas reply), title height,
  plot size, exports, print, bookmark XML, the results of renames, its script `title` read and write, its Localization
  pane rows, and its translation (the plain title keeps "translation first"). The only changes plain dashboards see are
  the two fixes the owner chose for every dashboard (§3.1 Q2, Q3): undo restores text IDs, and a rename no longer
  crashes. Neither changes any XML.
- A translation is ever stored in the rich title: convert to plain, the dialog draft, `<richTitle>` and `<titleValue>`
  always hold the author's own text. (`TitleInfo.writeContents` already writes a translated `<title>` element, ~358-367,
  for every chart; that is pre-existing and not read back as design text.)
- A stale text ID attaches to a different run.
- A chart script that sets `title` stops working without the dialog saying so (Phase 1 anti-goal).
- A colour-bound word shows a colour the plot doesn't give its series (slice 6 anti-goal), after any rename.

## 3. Decisions

### 3.1 Owner's answers (2026-12-14)

- **Q1 What gets translated.** "Only words that we've added/are part of the product by default get translated.
  Author/server admin's job to add translations for custom text they've added." So: product words translate per
  viewer from the product catalog: symbol words (up, down, no change), spoken unit words (thousand, million, billion),
  the info button's name (About …/Info, already a browser macro), and the seeded rule names Better and Worse. Custom
  words translate only through text IDs the author assigns in the Localization pane (N15) with translations in the
  admin's bundle. Played back and approved with it: the seeded rule names are stored as the product word and shown
  translated (dialog in the author's language, viewer in the viewer's); a renamed rule is custom text; the pane offers
  every custom word a viewer sees or hears (literal text and badge text, the spoken sentence, renamed rules, literal
  info tooltips, a null text changed from "—"); expression and variable values never get a row; slice 7 doesn't edit
  the language packs.
- **Q2 (A) Text IDs over time.** When the rich title is applied, text IDs of things no longer in it (deleted runs,
  renamed rules, runs turned into expressions) are removed, as tables already prune theirs. Convert to plain removes all
  run text IDs; the plain "Title" one stays. Every undo checkpoint keeps its own copy of the Localization map, so one
  undo restores the title and its text IDs together (and undo of an assembly delete or rename stops losing
  translations, for every assembly type).
- **Q3 (a) The rename crash.** Fix `ViewsheetInfo.renameLocalID` in slice 7 with a test; ask the owner separately
  whether to file a Redmine bug for `main`; confirm the live symptom before claiming user impact.
- **Q4 (a) Renames.** Played back and not objected: assembly renames reach every rich-title expression and each run's
  rule thresholds; worksheet table and column renames rewrite the rich title's expressions, the plain title stays as is;
  the plan checks the logical-model and query rename paths and follows them where they rewrite scripts. Colour-bound
  words follow wherever the plot follows (worksheet column rename, formula or calculation change on the same column,
  multi-style switch); a replaced colour field, removed measure or renamed data value stays absent.
- **Q5 (a) Script `title`.** On a literal `title` run a script write beats a translation (plain mode keeps translation
  first). Played back and not objected: a written badge is matched again after the script; a read gives the one-line
  text in the viewer's language; an expression `title` run behaves as the plain title (the write shows until the next
  data update recomputes it); the dialog note scans only the chart's own script (also `Chart1.title =` inside it), a
  rare false alarm accepted; the structure pane marks the `title` run "set by script".
- **Proposals 6-9 ("looks correct").** Bookmarks: the design's rule; `titleVisible` saved whenever a rich title is
  stored; an older bookmark bringing a hidden legend back is accepted; a restore test. Undo: a checkpoint test. Auto
  title: every literal text run reading "Chart" or the previous auto text, independent of the plain title; badges,
  expression and variable runs and edited runs untouched; unmarked charts and the wizard's temporary chart skipped; same
  three callers; a run's text ID keeps pointing at the old translation (as the plain title). Pane rows as sketched in
  §3.2 C2; the Localized list shows labels; Add seeds the item's current text as text ID; no text-ID marker in the
  dialog.
- **Approach (A) for translations:** looked up on read, through a translator the chart hands in (§8).
- **Script read (b), after the builder check.** A chart script's read of `title` returns the `title` run's own text
  when that run holds text (a text run or a badge), else the one-line text; so `title = title + " (YTD)"` gives
  "Revenue (YTD) $4.82M ▲ 12%" as it did on the plain title. Revises Phase 1 N9's "Reading `title` returns the
  flattened text" (and Q5's played-back read). Cost accepted: another assembly's script reading `Chart1.title` gets
  only that run's text.

### 3.2 Claude's calls (the owner may overrule)

**C1 Text ID keys.** Keys stay two-part, `<chart>^_^<child>` (`VSUtil.getLocalMap` and `renameLocalID` drop a third
part). Children:

| Item | Child |
|---|---|
| the run with ID `title` (text or badge) | `Title` (the existing whole-title key, N15) |
| any other literal text or badge run | `Run.<runId>` |
| a null text other than the default "—" (any text or badge run) | `NullText.<runId>` |
| a renamed rule of a badge | `Rule.<runId>.<ruleName>` |
| a literal info tooltip | `Info.<runId>` |
| the author's spoken sentence | `SpokenSentence` |

Run IDs match `[A-Za-z0-9_-]{1,64}` (`RichTitle` id pattern), so they can't hold `^_^`; a rule whose name contains
`^_^` gets no row. No prefix collides with the fixed chart children. Renaming a rule or deleting a run leaves a key that
the next apply removes (C6); run IDs are never reused (s2 C5), and convert to plain removes every run key, so a key can
never attach to a different item.

**C2 Pane rows.** Listed only for a chart whose rich title is active (marked, N1 and N15), after the eight fixed
children, in reading order (rows, cells by column, runs in order):

```
Chart1
  Title                        the existing row (plain title; in rich mode the `title` run)
  X Axis Title … Size Legend Axis Title
  Title: vs Q2                 literal text run (non-blank design text)
  Title: On track              literal badge text
  Title rule: Behind plan      a badge rule whose name is shown or spoken (state word on, or a polarity) and is not
                               a seeded product word
  Title info: Net revenue      INFO symbol with a literal non-blank tooltip, named by its info label, else "Info"
  Title no-data text: n/a      a text or badge run (literal or not) whose null text isn't "—"
  Title screen reader text     literal non-blank `altText`
```

"Literal" = design value neither `=…` nor a whole `$(…)` (`VSUtil.isScriptValue`, `isVariableValue`) and with no
embedded `$(…)` (`VSUtil.containsVariableFormula`): text like "Revenue in $(Year)" is filled in at runtime, so its
runtime value never equals its design text and a translation could never show (C3); it gets no row, like a variable
run. Labels use the design text (one line, trimmed). Equal labels are allowed; order tells them apart. Rules on text runs and symbols get
no row: their names are never shown or spoken.

**C3 The translator.** A small interface in RT, `RunTranslator` (pattern of `SeriesColors` / `TextMeasurer`):
`String translate(String child)` returns the translation or null; `NONE` returns null. The chart builds it from
`VSUtil.getLocalMap(getViewsheet(), getName())` and `Tool.localizeTextID` (the viewer's locale through the request's
principal, as `TitleInfo.getTitle`). It is passed into `RichTitleText` (flatten, cell texts, info label),
`RichTitleSpeech` (sentence, badge text), `RichTitleResolver.content` and `RichTitleFootnote.notes`. CVAI's
`getTitle()`, `getSpokenTitle()`, `resolveRichTitle(…)` and `getFootnote(…)` pass the chart's translator; the existing
overloads without one mean "the author's text" and stay for `RichTitleText.plainValue` (convert to plain, D7), the
drafts and anything else that stores text. Rules:
- A literal text or badge run shows the translation of its child (C1) **only while its runtime value equals its
  design text**; so a script write always shows (Q5). (`DynamicValue.getRValue` returns the design value of a literal
  while no runtime value is set and caches it, 393-416, so "runtime value set" can't mean "written". A script write
  to a literal stays until the next runtime reset, as on the plain title: only script and variable values are cleared
  before a scripted assembly's script runs, `ViewsheetSandbox` 5593-5598; tests must not assume a reset per refresh.)
  Expression and variable runs: never.
- A null run shows the translation of `NullText.<id>`, else its null text.
- An INFO tooltip: literal → `Info.<id>`; expression → never. The info label is built from translated run texts.
- `altText`: literal → `SpokenSentence`; expression → never.
- A state word and the spoken polarity word: a seeded product word (C4) → the product catalog
  (`Catalog.getCatalog().getString`, viewer's locale through `ThreadContext.getLocale()`); any other name → the
  translation of `Rule.<id>.<name>`, else the name.
- Symbol words and unit words: the product catalog, unchanged.
- A translation replaces the run's formatted text as it is (no format applied).
- The one-line text (N17 "literal runs are translated"), the spoken sentence, the drawn and exported title, the
  footnote and alternative texts all read translated text. Translations sit in `RunContent` text, which
  `ResolvedTitleCache` keys on, so a pane edit or another viewer's locale misses the cache correctly.
- In rich mode the whole-title lookup applies to the `title` run only (N15): `getTitle()` no longer consults
  `TitleInfo.getTitle`'s lookup for the whole text. An expression `title` run is not translated even with a "Title"
  key (D14), where a plain expression title is.
- The composer translates as it does for the plain title today (the canvas shows the author's locale). The dialog
  preview matches the canvas: its resolved title, one-line text and generated-sentence placeholder all go through
  the chart's translator (today `RichTitleDialogService` ~158-170 call the translator-free overloads for the last two;
  they change). The preview's `plainValue` (convert to plain) stays translator-free. An author typing new text into a
  run that has a text ID with a translation in their locale sees the translation in the preview, as on the canvas.

**C4 Seeded rule names.** The dialog seeds the pair with the product words "Better" and "Worse" (no macro in the stored
value), shows a seeded name translated in the author's UI language (rule list, chip, rename field start, through
`_#(js:Better)`/`_#(js:Worse)`), and `isUneditedPair` / re-seed compare the stored product words. A rename stores the
typed text (custom). On the server one helper decides "seeded product word" (`Better`/`Worse` exactly) for the state
word, the spoken word and the pane (no row). Titles saved by slices 4-6 in another language's words read as custom
(unreleased; no migration).

**C5 The pane.** `VSAssemblyInfoHandler.getLocalizationComponents` keeps its result for every other assembly; for a
chart it returns the eight fixed children plus the C2 children, and the labels and text-ID seeds travel with them (a
companion method or a small record; builder). `ViewsheetPropertyDialogService.getTree`: node `label` = row label,
`data` = key, the seed in an existing spare field (`dataLabel` or `tooltip`; builder). Pane `add()` seeds the text ID
with the seed when present, else the label (fixed rows unchanged: "Title", "X Axis Title"…). `LocalizationComponent`
(Java + TS) gains an optional `label`; the dialog service fills it for keys the chart lists now; the Localized table
shows `label`, else `getDisplayName(name)`. A plain chart's tree and list are exactly as today.

**C6 Cleanup on apply (Q2).** One helper (`RichTitleLocalization.prune(ViewsheetInfo, chartName, RichTitle)`, name
free): removes the chart's keys whose child starts with `Run.`, `NullText.`, `Rule.`, `Info.` or equals
`SpokenSentence` and is not in the C2 list of the given title; a null title removes all of them; fixed children,
`Title` included, are never touched. Called on the four store paths: `ComposerObjectService.changeRichTitle`
(store ~748, convert ~742) and `ChartPropertyDialogService` (store ~106, remove ~119). C2's list is computed as if the
title were active (these paths require a marked chart, except the unmarked "yes, replace" path, which removes the
title).

**C7 Undo restores text IDs (Q2).** `ViewsheetInfo.clone` copies `localMap` (field no longer `final`; a new `HashMap`).
Every checkpoint then owns its map, so undo and redo of a rich-title apply, a property-dialog apply, an assembly rename
or delete and the viewsheet property dialog's save restore that step's text IDs. The plan lists every writer of
`localMap` (`setLocalID`, `removeLocalID`, `renameLocalID`, XML parse) and checks none writes through a clone while
expecting the original to change.

**C8 The rename crash (Q3).** `renameLocalID` iterates a copy of the keys; results otherwise unchanged. Test: two or
more keys, one of the renamed assembly, in both iteration orders.

**C9 Assembly renames.** `TitleInfo.renameDepended` also renames inside the rich title (`RichTitle.renameDepended(oname,
nname, vs)`): each run's value, driver, badge leading driver and INFO tooltip, and `altText`, through
`VSUtil.renameDynamicValueDepended`; each run's highlight group through `VSUtil.renameHighlightDependeds`. The chart's
own text IDs move with it through `renameLocalID` (two-part keys). The rich title stores no assembly name of its own.

**C10 Worksheet renames.** `AssetWSDependencyTransformer` gets a rich-title step in `renameVSTable` and
`renameVSColumns` (beside `renameVSAndAssemblyScript`). Both are called once per assembly element
(`AssetDependencyTransformer` 712-720), so the step uses paths relative to that assembly element, never the
document-wide `//assemblies/…` form `renameVSAndAssemblyScript` uses (which rewrites every assembly's script on each
call; a rich title rewritten N times breaks when the new name contains the old one). The nodes
`assemblyInfo/titleInfo/richTitle/cell/*/value`, `…/driver`, `…/leadingDriver`, `…/tooltip` and
`assemblyInfo/titleInfo/richTitle/altText` whose text starts with `=` get the script part rewritten as `renameScript`
does (`Util.renameScriptRefDepended`, then the `runQuery` table rename), and the `=` put back; literals and `$(…)` are
left alone. Not gated on the chart's own source: an expression can name any worksheet table (D21), as assembly scripts
can. (If `renameVSTable` turns out to be called with the document rather than an assembly, the step walks each
assembly once.) Rule thresholds: the plan checks whether the transformer rewrites the plot's highlight threshold expressions; run
rules follow the same code where it does, and stay as they are where it doesn't. The plan reads the logical-model and
query transformers' column paths; where they rewrite scripts, these nodes join. The plain `titleValue` is untouched.

**C11 Colour bindings follow the plot (Q4).**
- *Worksheet column rename* (XML, in `renameVSColumns`): only for a chart whose binding source is the renamed table
  (`DependencyTool.isSameVSSource`; the base class's copy is private): each run's `fg="series:…"` is parsed
  (`SeriesKey.parse`); the column inside `m=` and inside `f=` takes the new name, by the inner-name swap of `F(col)`
  that `VSUtil.matchRefName` does (`f=` is the colour frame's field, the ref's full name, so a date level stores
  `Year(OrderDate)`, `VSFrameVisitor` ~402/~432); the key is re-encoded (`toAttribute`); `v=` (a data value) is never
  changed.
- *Composer binding edits*: beside `ChartAutoTitle.sync` at its three call sites (`ChangeChartDataService` ~104,
  `ChangeChartRefService` ~106, `VSChartDataHandler.changeChartData` ~412), one step pairs each old aggregate with the
  new aggregate on the same column when the pairing is one to one and the old full name is gone, and rewrites `m=`
  (also the `m=` part of value keys) old to new. Formula and calculation edits reach these sites (the aggregate model
  sets the calculator in `BAggregateRefModel`). A viewsheet calculated-field rename (`ChartVSAssembly.renameBindingCol`)
  rewrites keys naming that field (`m=` inner column, `f=`).
- *Multi-style switch* (also flipped by date comparison): no stored change; `ChartSeriesTable.colorOf` falls back, when
  the exact key misses, to the first entry in legend order with the same field and value (aggregate ignored). Presence
  already ignores the aggregate.
- *Date comparison on a measure*: it sets a calculator on the runtime aggregates (`ChartDcProcessor` ~522), so the
  plot's measure name gains the calculator prefix and its colour follows the ref. No stored change; when a measure key
  misses, `colorOf` falls back to the entry whose aggregate, without the date-comparison calculator, has the stored
  name. Presence already checks the design aggregates (`RichTitlePresence` ~67).
- Everything else stays absent (D18).

**C12 Auto title (N4).** In `ChartAutoTitle.sync`, before the plain title's early return (:65), every plain text run
(`RichTitleText.isPlainText`: a text run, not a badge) of `newInfo`'s rich title whose design value equals "Chart" or
`previous` gets the new auto text ("Chart" when nothing is bound). Expression and variable runs can't match (their
design text starts with `=` or is `$(…)`). The plain title's logic is unchanged. A run's text ID stays.

**C13 Script `title` (N9, Q5).** `CVAI.setTitle(value)`: with a rich title stored, the run with ID `title` (a new
`RichTitle.getRun(String id)`): a text run or badge takes `getValue().setRValue(value)`; a symbol or no such run: the
write is ignored. The plain title's runtime value is not written then. Without a rich title: as today. After the
chart's script has run in `ViewsheetSandbox.executeView` (~5724) and wrote the `title` run, the chart's rules are matched
again (`matchRichTitle`), so a badge's colour and state word follow the written value; a transient "written" mark set by
`setTitle` tells the sandbox (mechanism: builder). The chart script also runs inside graph generation
(`VGraphPair` ~473); a write there is drawn by the areas reply, which resolves after the final plot (s6 C5), and the
same re-match applies if the mark is set.
Read (§3.1 "Script read"): the `title` script property reads a new CVAI getter (`ChartVSAScriptable` :391 names it
instead of `getTitle`): with a rich title stored and a text or badge run with ID `title`, that run's text as shown (C3:
formatted, translated while unwritten; null when its value is null, as the plain read); otherwise `getTitle()` (the
translated one-line text with a rich title and no such run; exactly today's value for a plain chart). `getTitle()`
itself and its other callers (model `title`, tooltips, the bookmark gate, N1) are unchanged.

**C14 The dialog note (N9).** `RichTitleDialogModel` gains `scriptSetsTitle`: the chart's own script (enabled,
non-blank) assigns `title`. Opened from the chart property dialog, the rich-title dialog never calls the model
endpoint (`rich-title-launcher.ts` ~52-55, `chart-general-pane.component.ts` ~83), so the flag also travels in
`TitlePropPaneModel` and reaches the dialog through the launcher arguments. The flag reads the stored script; a
script edit not yet applied in the same property dialog shows in the note after the dialog is reopened. Detection by token scan (`JSTokenizer` or `ScriptIterator`): `title`, `this.title` or
`<chartName>.title` followed by `=` (not `==`/`===`), not a `var`/`let`/`const` declaration and not a longer property
path (`xAxis.title`); a rare false alarm is accepted. In the dialog:
- `scriptSetsTitle` and the draft has no text or badge run with ID `title`: a note in the notes area, "This chart's
  script sets the title, but the title run is gone or is a symbol, so the script's text isn't shown." (wording:
  builder, `_#(js:…)` macro).
- `scriptSetsTitle` and the run exists: its structure-pane entry carries "set by script".

**C15 Bookmarks.** `ChartVSAssembly.writeStateContent` writes `titleVisible` when `getTitle() != null ||
getRichTitle() != null` (both places, ~442 and ~505). A plain chart's condition is unchanged. Restore keeps the rich
title (not in the state) and the reset refresh re-runs match and presence (test).

**C16 Undo.** No code change beyond C7; a checkpoint-level test.

## 4. Model and storage

- No new rich-title XML. New seeds store the rule names "Better"/"Worse" as product words.
- New `<localMap>` keys use the existing XML (`<localize><column>Chart1^_^Run.r3</column><textId>…</textId>`).
- Bookmark state: `titleVisible` is now also written for a rich chart whose one-line text is empty.
- Runtime only: the "written by script" mark (C13).
- New RT type `RunTranslator`; new `RichTitle.getRun(String)`, `RichTitle.renameDepended(…)`.

## 5. Where it lands

| Area | Where |
|---|---|
| Translator | RT `RunTranslator` (new); `RichTitleText`, `RichTitleSpeech`, `RichTitleResolver`, `RichTitleFootnote`, `BadgeRun.stateWord()` (or a helper beside it); CVAI `getTitle`, `getSpokenTitle`, `resolveRichTitle`, `getFootnote` |
| Seeded names | web `vsobjects/dialog/rich-title/rich-title-rule-ops.ts` (seed, `isUneditedPair`), highlight pane display; DR `RichTitleDrafts` if it seeds |
| Pane | `web/binding/handler/VSAssemblyInfoHandler.getLocalizationComponents`; `web/composer/vs/dialog/ViewsheetPropertyDialogService` (`getTree` ~1382, localized list ~277); `LocalizationComponent` (Java + TS); web `composer/dialog/vs/localization-pane.component.{ts,html}` |
| Cleanup | new helper (RT or DR); `ComposerObjectService.changeRichTitle` ~742/~748; `ChartPropertyDialogService` ~106/~119 |
| Undo, crash | `uql/viewsheet/ViewsheetInfo` (`clone` 1174, `renameLocalID` 375, `localMap` 1230) |
| Assembly rename | `TitleInfo.renameDepended` (227); RT `RichTitle.renameDepended` |
| Worksheet rename | `uql/asset/sync/AssetWSDependencyTransformer` (`renameVSTable` 127, `renameVSColumns` 181); other transformers per the plan's check |
| Series keys | RT `SeriesKey` (re-encode); `ChartSeriesTable.colorOf` (128); a sync step at the three `ChartAutoTitle.sync` call sites; `ChartVSAssembly.renameBindingCol` |
| Auto title | `web/binding/handler/ChartAutoTitle.sync` (51-79) |
| Script | CVAI `setTitle` (3622); `ViewsheetSandbox.executeView` (~5724) re-match; `VGraphPair` (~473) if needed |
| Dialog note | DR `RichTitleDialogModel`, `RichTitleDialogService.getModel` (~68); web `rich-title-dialog.component`, structure pane label |
| Bookmarks | `uql/viewsheet/ChartVSAssembly.writeStateContent` (~442, ~505) |

## 6. Verification

Tests (core unless noted; new classes `@Tag("core")`, run alone):
- Translation: a literal run's text ID shows its translation in drawn, one-line, spoken, footnote, export and alt
  text; an expression run never; the `title` run reads the "Title" key (a translation assigned before conversion
  still shows); a script-written `title` run shows the write; null text, tooltip, sentence and renamed-rule keys; seeded
  Better/Worse through the product catalog; convert to plain stores the author's text with a translation present; the
  cache misses after a key change. A test bundle on the test `sree.home` (pattern from existing localization tests, if
  any; else a `CatalogGetter` stub).
- Pane: rows and labels for a marked rich chart (each C2 kind, skipped kinds), unmarked rich chart and plain chart
  unchanged; Localized labels; TS spec for `add()` seeding and label display.
- Cleanup and undo: apply prunes exactly the gone keys; convert removes all run keys and keeps "Title"; checkpoint
  undo/redo restores title, series binding, hidden legend and keys; undo of an assembly delete and rename restores keys
  (plain chart too).
- Crash: `renameLocalID` with two or more keys.
- Renames: assembly rename in value, driver, leading driver, tooltip, altText, thresholds (plain title unchanged);
  worksheet table and column rename on a temp viewsheet XML (pattern
  `AssetDependencyTransformerRankingSortRenameTest` 191-208): `=` nodes rewritten, literals and `$(…)` not, plain
  `titleValue` not; series key rewritten only for the chart's own source; logical-model/query per the plan's finding.
- Series following: formula change, calculation change, one-to-one pairing only, calculated-field rename,
  multi-style switch lookup, date comparison on a measure, a date-level colour field (`Year(OrderDate)`) on a column
  rename; a rich title rewritten exactly once when the new name contains the old one.
- Preview: resolved title, one-line text and generated sentence translated alike; `plainValue` not. Pane: a run with an
  embedded `$(…)` gets no row.
- Auto title: N4 cases (match "Chart", match previous, edited, `=`, `$()`, badge, unmarked, wizard), plain title
  unchanged.
- Script: write to text, badge (re-matched colour and state word), symbol (ignored), missing (ignored), expression
  `title` run; read gives the `title` run's text (translated while unwritten), the one-line text without such a run,
  today's value on a plain chart; `title = title + " (YTD)"` gives "<run text> (YTD)" once; detection cases for `scriptSetsTitle`; dialog note and "set by script" (web specs).
- Bookmarks: `titleVisible` for an empty rich title; restore keeps the rich title and re-matches.
- Byte checks for plain charts: `TitleInfoTest`, `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`,
  `VSChartModelTitleLaneTest`, `ChartAutoTitleTest`, `ExporterDarkOptOutTest`, `CardTintExportTest`, plus the existing
  rename, localization, script and bookmark tests the plan finds for plain charts; the slice 6 verify set.

Live hand check on :18380 (private home, new folder `Rich Title S7/`), each with a plain-title chart beside it:
- assembly rename, worksheet table and column rename, on copies made inside `Rich Title S7/` only (a copied worksheet
  and dashboards bound to it);
- the rename crash reproduced on the base and gone on the branch;
- a viewer in another locale with a bundle on the private home (record the before state, restore it);
- bookmark save and restore; composer undo/redo of apply, convert, rename, delete;
- script write and read, the dialog note and mark; a rebinding that moves the auto text; a formula change keeping a
  bound word's colour.

## 7. Process notes for the plan

- Plain-chart byte checks in every task that touches a shared path (`ChartVSAssemblyInfo`, `TitleInfo`,
  `ViewsheetInfo`, transformers, `ChartAutoTitle`, `ChartVSAssembly`).
- Check before writing tasks: how `Catalog.REPORT` finds `sree.bundle` on a test home; existing localization tests;
  the logical-model and query transformers' column paths; whether plot highlight threshold expressions are rewritten
  by any transformer; the writers of `localMap` (C7).
- Subagent-driven, controller commits, final review in parallel with the hand check, one fix wave (as slices 2-6).

## 8. Approaches considered

- **Translations.** (A, picked) look up on read through a translator the chart hands in: matches the plain title, a
  pane change shows at the next draw, and storing paths get the author's text by passing none. (B) work translations
  out with the title's values and keep them as runtime state: one place, but every reader must refresh it first, and a
  read before evaluation shows or stores the wrong text. (C) in the browser: ruled out by N7.
- **Colour bindings.** (picked) rewrite keys where names change (XML transformer, binding-change sites) plus a lookup
  fallback for the multi-style switch. (rejected) a lookup that tolerates any formula: ambiguous with two aggregates on
  one column. (rejected, Q4 b/c) rewrite only on worksheet renames, or never.
- **Stale text IDs.** (picked, Q2 A) prune on apply, undo restores. (rejected, Q2 B) keep and mark orphans: convert to
  plain must still remove keys, and undo would lose them.

## 9. Deferred and observations

- A Redmine bug for `main` for the rename crash (ask the owner; C8).
- Observation, unverified: `ViewsheetPropertyDialogService.setViewsheetInfo` (~526-536) removes every key, then
  re-adds the pane's list only when the pane model is present; the pane is built only for a site admin, without
  security or without multi-tenancy (~270). If a multi-tenant org admin's save sends no pane, every text ID is wiped.
  Pre-existing; for the owner.
- The new product words lack language-pack entries (non-goal).
- A run's text ID keeps the old translation after the auto text changes it (as the plain title).

## 10. Left to the builder

Names of new types and helpers; how labels and seeds travel to the pane; the mechanism of the "written by script" mark;
the note's exact wording; the tokenizer used for the scan; the order of rewrites inside the transformer step; how the
test bundle is provided; task split.
