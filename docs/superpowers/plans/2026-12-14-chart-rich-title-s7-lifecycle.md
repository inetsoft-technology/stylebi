# Chart Rich Title, Slice 7 (Lifecycle: Renames, Translation, Auto Title, Script `title`, Bookmarks, Undo) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A rich title keeps working through what happens to a chart after it is written: assembly, worksheet table and column renames, viewers in other languages, rebinding, chart scripts that write `title`, bookmarks and undo.

**Architecture:**
- **Translation.** A new RT interface `RunTranslator` (pattern of `SeriesColors`) is passed into the text, speech, resolver and footnote builders. The chart builds it from its text IDs (`VSUtil.getLocalMap`) and the admin's bundle (`Tool.localizeTextID`). Builders without one keep the author's text, so storing paths never see a translation. A new RT helper `RichTitleLocalization` owns the text-ID children, the Localization pane rows, the rule words and the pruning of stale keys.
- **Pane.** `VSAssemblyInfoHandler` adds the rich title's rows to a chart's children, with labels and text-ID seeds. `ViewsheetPropertyDialogService` and the pane carry them.
- **Undo.** `ViewsheetInfo.clone` copies the Localization map, so each checkpoint owns its text IDs; `renameLocalID` stops crashing.
- **Renames.** `RichTitle.renameDepended` follows assembly renames. `AssetWSDependencyTransformer` rewrites rich-title expressions on worksheet renames and series keys on column renames. A binding-change step and two `colorOf` fallbacks keep colour-bound words on their series.
- **Auto title.** `ChartAutoTitle.sync` also moves the auto text into literal plain text runs.
- **Script.** `ChartVSAssemblyInfo.setTitle` writes the `title` run; a new getter serves the script read; the sandbox matches a written badge again. The dialog learns from a script scan whether the chart's script sets `title`.
- **Bookmarks.** The `titleVisible` state is also written for a rich chart.

**Tech Stack:** Java 21 (core), JUnit 5 with Spring test context, Mockito; Angular 21 standalone components, Vitest, Testing Library (one TL spec).

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-14-chart-rich-title-s7-lifecycle-design.md` (the slice 7 design; Q1-Q5 and C1-C16 below refer to it). It builds on the Phase 1 and slice 2-6 designs in the same folder. Implementers read the slice 7 design in full and the sections it names.

## Global Constraints

- **Workspace:** only `E:/StyleBI/git-worktree/feature-83691` (community repo, branch `feature-83691`, slice 7 base `75fdeca354`). No push, no PR, no Redmine or GitHub posts.
- **Commits:** implementers never run `git add`, `git commit` or `git stash`. The controller commits each task after its review.
  - Messages start with `Feature #83691, ` and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
  - Use separate `git -C <path>` commands, never `&&`.
- **Gate:** the chart's own mark. On the server `VizContext.of(info).modern` (`isRichTitleActive()`); in the browser `model.vizModern`.
- **Anti-goals (design §2).** The slice fails if any of these happen:
  - A chart without a rich title changes in any byte: XML, model JSON (chart-areas reply included), title height, plot size, exports, print, bookmark XML, rename results, its script `title` read and write, its Localization pane rows, its translation ("translation first"). Only two changes reach plain dashboards: undo restores text IDs, and an assembly rename with text IDs no longer crashes. Neither changes XML.
  - A translation is stored anywhere: convert to plain, the dialog draft, `<richTitle>` and `<titleValue>` always hold the author's text.
  - A stale text ID attaches to a different run.
  - A chart script that sets `title` stops working without the dialog saying so.
  - A colour-bound word shows a colour the plot doesn't give its series, after any rename.
- **Text-ID children** (C1), each the second part of a key `<chart>^_^<child>`:
  - `Title` for the run with ID `title` (text or badge), the existing whole-title child.
  - `Run.<runId>` for any other literal text or badge run.
  - `NullText.<runId>`, `Rule.<runId>.<ruleName>`, `Info.<runId>`, `SpokenSentence`.
  - A rule name containing `^_^` gets no child. The eight fixed chart children (`Title`, `X Axis Title`, … `Size Legend Axis Title`) are never pruned.
- **Literal** (C2) = a design value that is not `=…` (`VSUtil.isScriptValue`), not a whole `$(…)` (`VSUtil.isVariableValue`) and contains no `$(` (`VSUtil.containsVariableFormula`).
- **Seeded rule names** (C4): the stored product words `Better` and `Worse`, exactly.
- **Server UI strings** (catalog keys, through `Catalog.getCatalog().getString`): `Title`, `Title rule`, `Title info`, `Title no-data text`, `Title spoken sentence`, `Info`, `Better`, `Worse`.
- **Browser UI strings** (exact, as `_#(js:<text>)`):
  - `This chart's script sets the title, but the title run is gone or is a symbol, so the script's text isn't shown.`
  - `set by script`
  - `Better`, `Worse` (display only; the stored names have no macro).
- **Style:**
  - No comments in `.html` templates. Code comments are short clauses. No ticket, design-doc or mockup references in code comments.
  - New JSON fields are `@JsonInclude(NON_NULL)` and left null for plain charts and every assembly that is not a rich chart.
- **Java tests:**
  - Every new class has `@Tag("core")`.
  - A class reaching `Common`, `SreeEnv`, `VizContext`, `VSCompositeFormat`, `TableFormat`, `Catalog` or `Tool` uses the Spring header of `RichTitleTextTest`.
  - Sandbox-backed classes use the header and `RuntimeViewsheetExtension` setup of `ChartRichTitleApplyTest` (`TEST_GraphRender`, `Chart1`, `@Tag("integration")` too).
  - Transformer classes follow `AssetDependencyTransformerRankingSortRenameTest` (real `writeXML`, `DependencyTransformer.transformAsset`, `Tool.parseXML`; its `transform` helper at 190-213).
  - **Test bundle** (no `SreeBundle` exists on the test classpath): `core/src/test/resources/inetsoft/uql/viewsheet/internal/richtitle/RichTitleTestBundle.properties`. A test installs a getter with `Catalog.setCatalogGetter(...)`: for `Catalog.REPORT` it returns `Catalog.getResCatalog("inetsoft/uql/viewsheet/internal/richtitle/RichTitleTestBundle", Locale.ENGLISH)`, and for anything else it delegates to the getter that was there before. In `@AfterEach` it restores `ConfigurationContext.getContext()` key `Catalog.class.getName() + ".catalogGetter"`: the old value, or `remove` when there was none.
  - **Thread principal:** a test that calls a method which sets `ThreadContext`'s principal saves and restores it (CLAUDE.md).
  - Run each new class on its own.
- **Commands,** from the worktree root:
  - Core: `./mvnw -o test -pl core -Dtest=<Class>`.
  - Web, from `web/`: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`. The one TL spec: `npx ng run portal:test-tl --include="**/localization-pane.component.tl.spec.ts"`.
  - Never `npx vitest` directly. Never the full TL suite. Never install into `E:/StyleBI`. Never two Maven builds in the worktree at once.

## Pre-check findings (2026-12-14, read-only; they settle design §7's checks)

- **Catalog in tests:** `Tool.localizeTextID` reads `Catalog.getCatalog(principal, REPORT)`. The default getter loads `sree.bundle` (default `SreeBundle`) with `ResourceBundle.getBundle`, from the classpath only. No such bundle exists in the worktree, so tests need the getter above. Catalogs are cached forever per resource and locale, so the test bundle has its own resource name.
- **Writers of `localMap`:** `Viewsheet.renameAssembly` → `renameLocalID`; `VSAssemblyInfoHandler.updateLocalMap` (tables); `ViewsheetPropertyDialogService.setViewsheetInfo`; `CoreLifecycleService` :1918 and `VSWizardObjectService` :337 (`removeLocalID(name, true)`). All write the live viewsheet. Today every clone shares one map (`clone0` :1617, `prepareCheckpoint` 4796, undo `restoreCheckpoint0` → `setViewsheet(vs.clone())`, preview `ViewsheetEngine` 211). After C7, a write on a clone stays on that clone; the binding editor's clone is copied back with `setViewsheet` (`VSBindingService` 1948/1971), so its writes still land. Nothing compares `ViewsheetInfo`s or their maps by identity.
- **Highlight thresholds under worksheet renames:** no transformer reads condition values or expressions (`uql/asset/sync` has no highlight code). So run rules stay as they are on worksheet renames, as the plot's do. `renameDataRefs` (`.//dataRef` under each assembly) can reach a rule condition's `<dataRef>` named `Driver` (Task 9, Review Focus 5).
- **Other rename paths:** logical-model, physical-table, SQL-table and tabular transformers rewrite no scripts or `=expr` values, and query renames reach no transformer. So the rich-title step goes only into `AssetWSDependencyTransformer`.
- **Call shapes:** `renameVSTable(doc, info)` gets the **whole document** for a worksheet table rename (`AssetDependencyTransformer` :357). `renameVSColumns(assembly, …)` gets **one assembly element** at a time (:720, from `ASSET_DEPEND_ELEMENTS`, bookmark assemblies, `./allaggr`). `DependencyTool.isSameVSSource(Element, RenameInfo, boolean)` (public, :241) checks a chart's source the same way the base class's private copy does.

## Review Focus

1. **A text ID whose translation is missing, or an empty text ID.** The author's text shows, never the text ID and never a blank (Task 4 test `aTextIdWithoutATranslationShowsTheAuthorsText`).
2. **Rule names with dots, spaces or the key separator** ("On track. Q3", "a^_^b"). The first keeps its own key and row, and the second gets none and shows its own name (Task 2 test `ruleNamesWithDotsAndSeparators`).
3. **Odd script writes:** `title = null`, `title = 42`, `title = "<the run's own design text>"`. They show the null text, "42", and the translation (a write equal to the design text counts as unwritten) (Task 12 test `oddScriptWrites`).
4. **Two charts whose names share a prefix** (`Chart1`, `Chart10`). Pruning or translating one never touches or reads the other's keys (Task 2 test `pruneTouchesOnlyItsOwnChart`, Task 4 test `chart10KeysNeverReachChart1`).
5. **A worksheet column named `Driver` is renamed** on the chart's own source. Run rules still test their driver: their condition field `Driver` is not renamed (Task 9 test `aColumnNamedDriverLeavesRunRulesAlone`). If `renameDataRefs` reaches it, skip `<dataRef>`s inside `assemblyInfo/titleInfo/richTitle` there.

---

## Order

Task 1 (Localization map: undo copy, rename crash) → 2 (RT localization core) → 3 (translator through the RT builders) → 4 (chart and preview wiring, test bundle) → 5 (browser: seeded rule names) → 6 (Localization pane) → 7 (prune on apply, rich undo) → 8 (assembly rename) → 9 (worksheet transformer) → 10 (series keys follow the plot) → 11 (auto title in runs) → 12 (script write, read, re-match) → 13 (dialog note) → 14 (bookmarks) → 15 (verification, hand check) → 16 (investigation: text IDs saved by a multi-tenant org admin; its code trace may run any time, in the background).

### Task 1: The Localization map: each checkpoint owns a copy, and a rename no longer crashes (C7, C8, C16 for plain charts)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/ViewsheetInfo.java` (`localMap` field 1230, `clone` 1174-1193, `renameLocalID` 375-394)
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/ViewsheetInfoLocalMapTest.java` (Spring header of `RichTitleTextTest`). Create `core/src/test/java/inetsoft/report/composition/ViewsheetCheckpointLocalMapTest.java` (header and extension of `ChartRichTitleApplyTest`; a composer sheet).

**Interfaces:**
- Produces: `ViewsheetInfo.clone()` returns an info whose `localMap` is a new `HashMap` with the same entries; `renameLocalID` has the same results without `ConcurrentModificationException`.

- [ ] **Step 1: Write the failing tests**

`ViewsheetInfoLocalMapTest`:
- `cloneOwnsItsLocalMap`: set `Chart1^_^Title` → `t1`, clone, set `Chart1^_^Title` → `t2` on the clone, remove it on the original. Assert the clone reads `t2` and the original reads null.
- `renameLocalIdWithSeveralKeys`: keys `Chart1^_^Title`, `Chart1^_^X Axis Title`, `Chart1^_^Run.r3`, `Text1`, `Table1^_^Title`. Rename `Chart1` → `Revenue`. Assert all three `Revenue^_^…` keys hold their old IDs, no `Chart1^_^…` key is left, and `Text1` and `Table1^_^Title` are untouched. Repeat with the keys inserted in reverse order, and with 40 extra `Other<i>^_^Title` keys so that the renamed keys sit mid-iteration.
- `renameOfATwoPartKeyMovesOnlyThatKey`: the existing `else if` branch (`oname` = `Chart1^_^Title`) keeps its result.

`ViewsheetCheckpointLocalMapTest` (plain `Chart1`, no rich title): add each checkpoint with `rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint())`; undo and redo with `rvs.undo(new ChangedAssemblyList())` / `redo`.
- `undoRestoresATextId`: checkpoint, set `Chart1^_^Title` → `t1`, checkpoint, undo. Assert no key; redo; assert `t1`.
- `undoOfAnAssemblyRenameRestoresItsKeys`: key set, checkpoint, `vs.renameAssembly("Chart1", "Chart2")`, checkpoint, undo. Assert `Chart1^_^Title` → `t1` and no `Chart2^_^Title`.
- `undoOfAnAssemblyDeleteRestoresItsKeys`: key set, checkpoint, `vs.removeAssembly("Chart1")` plus `vinfo.removeLocalID("Chart1", true)` (as `CoreLifecycleService` :1918 does), checkpoint, undo. Assert the key is back.

- [ ] **Step 2: Run them to verify they fail**

Run: `./mvnw -o test -pl core -Dtest=ViewsheetInfoLocalMapTest`, then `-Dtest=ViewsheetCheckpointLocalMapTest`.
Expected: FAIL. The clone shares the map, so `cloneOwnsItsLocalMap` and the undo tests fail; `renameLocalIdWithSeveralKeys` throws `ConcurrentModificationException` in at least one order.

- [ ] **Step 3: Implement**

In `ViewsheetInfo`:
- drop `final` from `localMap`;
- `clone()` sets `info.localMap = new HashMap<>(localMap)`;
- `renameLocalID` iterates `new ArrayList<>(localMap.keySet())`, with the same branches and `break`.

- [ ] **Step 4: Run them to verify they pass**, plus the guards `-Dtest="ViewsheetInfoModernCopyTest,ViewsheetInfoVizDensityTest,TimeSliderCheckpointTest,RuntimeSheetSwapFailureUndoTest,VSBookmarkTest"`.
Expected: PASS.

- [ ] **Step 5: Commit** (controller): `Feature #83691, undo keeps each step's text IDs; renaming an assembly with text IDs no longer fails`

### Task 2: `RunTranslator`, `RichTitleLocalization` and `RichTitle.getRun` (C1, C2, C4 server word, C6 helper)

**Files:**
- Create in RT: `RunTranslator.java`, `RichTitleLocalization.java`
- Modify: RT `RichTitle.java` (add `getRun`)
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleLocalizationTest.java` (Spring header of `RichTitleTextTest`)

**Interfaces (produces):**
- `@FunctionalInterface public interface RunTranslator { String translate(String child); RunTranslator NONE = child -> null; }`. `translate` returns the translation or null.
- `RichTitle.getRun(String id)` returns the first run with that ID, or null.
- `public final class RichTitleLocalization` (static only):
  - Constants: `TITLE_RUN_ID = "title"`, `TITLE = "Title"`, `SPOKEN_SENTENCE = "SpokenSentence"`.
  - `static String runChild(TitleRun run)` returns `TITLE` for the run with ID `title`, else `"Run." + id`. `static String nullTextChild(TitleRun run)` returns `"NullText." + id`. `static String infoChild(TitleRun run)` returns `"Info." + id`. `static String ruleChild(TitleRun run, String ruleName)` returns `"Rule." + id + "." + ruleName`, or null when the name is null or contains `^_^`.
  - `static boolean isRunChild(String child)` is true when the child starts with `Run.`, `NullText.`, `Rule.` or `Info.`, or equals `SpokenSentence`. `Title` is never a run child.
  - `static boolean isLiteral(String designValue)`: the Global Constraints definition; null is false.
  - `static boolean isSeededRuleName(String name)`: `Better` or `Worse`, exactly.
  - `static String translatedText(TextRun run, RunTranslator tr)`: the translation of `runChild(run)` when the run's design value is literal and its runtime value (`getValue().getRuntimeValue(true)`) is a `String` equal to that design value; else null.
  - `static String nullText(TextRun run, RunTranslator tr)`: the translation of `nullTextChild`, else `run.getNullText()`.
  - `static String tooltipText(SymbolRun run, RunTranslator tr)`: when the tooltip's design value is literal and its runtime value equals it, the translation of `infoChild`; else `run.getTooltipText()`.
  - `static String altText(RichTitle rt, RunTranslator tr)`: the same rule for `altText` with `SPOKEN_SENTENCE`; else `rt.getAltTextText()`.
  - `static String ruleWord(TitleRun run, String name, RunTranslator tr)`. A null or empty name returns the name. A seeded name returns `Catalog.getCatalog().getString(name)`. Otherwise it returns the translation of `ruleChild(run, name)`, else the name.
  - `static String stateWord(BadgeRun badge, RunTranslator tr)`: `badge.stateWord()` through `ruleWord`, or null.
  - `public record Row(String child, String label, String seed) implements Serializable`.
  - `static List<Row> rows(RichTitle rt)`: the C2 rows in reading order. Take cells by row, then column, as `RichTitleText.cellTexts` does: in the grid only. Within a cell, take runs in order. For each run:
    1. **Run row,** for a text or badge run that is not the `title` run and whose design text is literal and non-blank. Label `Title: <text>`; seed the text.
    2. **No-data row,** for a text or badge run whose null text is not blank and is not `TextRun.DEFAULT_NULL_TEXT`. Label `Title no-data text: <text>`; seed the null text.
    3. **Rule rows,** for a badge with `isShowStateWord() || getPolarity() != null`. One row for each rule of its highlight group in group order whose name is not seeded and whose `ruleChild` is not null. Label `Title rule: <name>`; seed the name.
    4. **Info row,** for an INFO symbol whose tooltip design value is literal and non-blank. Label `Title info: <label>`, where label is the design texts of the cell's text and badge runs before it (back to the previous INFO), else the catalog's `Info`. Seed the tooltip.

    Then one more row, `Title spoken sentence` (seed the sentence), when `altText`'s design value is literal and non-blank. Every text is one line: whitespace runs become one space, trimmed. The label prefixes are the Global Constraints catalog keys plus `": "`. The `title` run gets no run row (the fixed `Title` row stands for it), but it gets its no-data and rule rows.
  - `static Set<String> children(RichTitle rt)`: the children of `rows(rt)`; empty for null.
  - `static void prune(Viewsheet vs, String chartName, RichTitle rt)`: for each key of `vs.getViewsheetInfo().getLocalComponents()` split by `^_^` into exactly two parts whose first equals `chartName` (whole-name match) and whose second `isRunChild` and is not in `children(rt)`, it calls `setLocalID(key, null)`. A null `vs` does nothing.
  - `static RunTranslator translator(Viewsheet vs, String name)` returns `NONE` for a null `vs` or name, or when `VSUtil.getLocalMap(vs, name)` is empty. Otherwise it returns `child -> Tool.localizeTextID(ids.get(child))`.

- [ ] **Step 1: Write the failing tests** (titles built with `new TextRun`, `new BadgeRun`, `new SymbolRun` as in `RichTitleSpeechTest`)
- `childrenOfEachKind`: run `r3` → `Run.r3`; run `title` → `Title`; `NullText.r3`; `Info.i1`; `Rule.g.Behind plan`; `ruleChild(run, "a^_^b")` is null.
- `literalness`: `"Revenue"` is literal. `"=a"`, `"$(v)"`, `"Revenue in $(Year)"`, null are not.
- `translatedTextOnlyWhileUnwritten`: literal `Revenue` with translator `{"Run.r3": "Umsatz"}` gives `Umsatz`. After `getValue().setRValue("Other")` it gives null. An `=` run gives null, even when its runtime value is the string equal to its design. With `NONE` it gives null.
- `nullTooltipAndSentence`: `nullText` gives the translation of `NullText.r3`, else the run's null text. `tooltipText` and `altText` give the translation of a literal, and never for `=…`.
- `ruleWords`: `Better` → `Catalog.getCatalog().getString("Better")` (test: equal to that call, whatever the bundle). A renamed `Behind plan` → the translation of `Rule.g.Behind plan`, else `Behind plan`.
- `rowsOfEachKind`: one title holding each C2 kind plus every skipped kind:
  - shown: a literal text run; a literal badge with state word on and rules `Better`, `Behind plan`; an INFO with a literal tooltip after `Net revenue`; null text `n/a`; `altText` `Sales overview`; the `title` run with null text `none`.
  - skipped: an `=` run; a `$(v)` run; `Revenue in $(Year)`; a blank run; a badge with state word off and no polarity; an INFO with an `=` tooltip; a cell outside the grid.

  Assert the exact ordered list of `(child, label, seed)`:
  `Run.a`/`Title: vs Q2`/`vs Q2`, `Rule.g.Behind plan`/`Title rule: Behind plan`/`Behind plan`, `Info.i`/`Title info: Net revenue`/`<tooltip>`, `NullText.b`/`Title no-data text: n/a`/`n/a`, `NullText.title`/`Title no-data text: none`/`none`, `SpokenSentence`/`Title spoken sentence`/`Sales overview`. The skipped kinds are absent. The expected order is the fixture's reading order: cells by row, then column; runs in order; the sentence last.
- `ruleNamesWithDotsAndSeparators` (Review Focus 2): rules `On track. Q3` and `a^_^b`. The first has row and key `Rule.g.On track. Q3`; the second has no row, and `ruleWord` gives `a^_^b`.
- `pruneTouchesOnlyItsOwnChart` (Review Focus 4): keys `Chart1^_^Run.old`, `Chart1^_^Title`, `Chart1^_^X Axis Title`, `Chart10^_^Run.old`, `Chart1^_^Run.a` (still listed). After `prune(vs, "Chart1", rt)` only `Chart1^_^Run.old` is gone. With `rt == null`, every `Chart1` run child is gone and `Chart1^_^Title` and `Chart1^_^X Axis Title` stay. `Chart10` is untouched both times. (A `Viewsheet` with a fresh `ViewsheetInfo` is enough.)
- `getRunFindsById`: a title holding runs `a` and `title`: `getRun("title")` is that run; `getRun("zz")` is null.

- [ ] **Step 2: Run to verify they fail.** `./mvnw -o test -pl core -Dtest=RichTitleLocalizationTest`. Expected: compilation failure (types missing).

- [ ] **Step 3: Implement** the interfaces above. RT may depend on `ViewsheetInfo`, `Viewsheet`, `VSUtil`, `Tool` and `Catalog`; it does not depend on `ChartVSAssemblyInfo`.

- [ ] **Step 4: Run to verify they pass.** Same command; plus `-Dtest="RichTitleXmlTest,RichTitleTextTest"`.

- [ ] **Step 5: Commit:** `Feature #83691, rich title text-ID children, pane rows, rule words and key pruning`

### Task 3: The translator through the text, speech, resolver and footnote builders (C3)

**Files:**
- Modify in RT: `RichTitleText.java`, `RichTitleSpeech.java`, `RichTitleResolver.java`, `RichTitleFootnote.java`
- Test: `RichTitleTextTest`, `RichTitleSpeechTest`, `RichTitleFootnoteTest`, `RichTitleResolverSeriesTest` (or a new `RichTitleResolverTranslationTest`, Spring header of `RichTitleTextTest`)

**Interfaces:**
- Consumes: Task 2 (`RunTranslator`, `RichTitleLocalization.translatedText`, `nullText`, `tooltipText`, `altText`, `stateWord`, `ruleWord`).
- Produces. Each new overload takes a trailing `RunTranslator tr`; a null `tr` means `NONE`. Each existing signature delegates to it with `RunTranslator.NONE`, so its results are unchanged.
  - `RichTitleText.runText(TextRun, VSCompositeFormat, RunTranslator)`. A null value gives `nullText(run, tr)`. Otherwise it gives `translatedText(run, tr)` when non-null; else the formatted text as today.
  - `RichTitleText.infoLabel(TitleCell, TitleRun, VSCompositeFormat, RunTranslator)` and `RichTitleText.flatten(RichTitle, VSCompositeFormat, RunTranslator)`.
  - Package-private `cellText(List<TitleRun>, VSCompositeFormat, boolean spoken, RunTranslator)` and `cellTexts(RichTitle, VSCompositeFormat, boolean spoken, RunTranslator)` replace the translator-free package-private forms. A badge's word in `cellText` is `RichTitleLocalization.stateWord(badge, tr)`.
  - `RichTitleText.plainValue` keeps calling `flatten(rt, fmt)` (author's text).
  - `RichTitleSpeech.sentence(RichTitle, VSCompositeFormat, RunTranslator)`: `RichTitleLocalization.altText(rt, tr)` when non-blank, else the cells' spoken texts.
    - `badgeText(BadgeRun, fmt, RunTranslator)` says the match word as `ruleWord(badge, match, tr)`.
    - `spokenText(TextRun, fmt, RunTranslator)` returns a translation as it is, with no unit words.
  - `RichTitleResolver.content(RichTitle, VSCompositeFormat, boolean dark, SeriesColors, boolean export, RunTranslator)`:
    - a text run uses `runText(…, tr)`;
    - a badge uses `runText(…, tr)` and `stateWord(…, tr)`;
    - an INFO symbol's tooltip is `tooltipText(symbol, tr)` and its label `infoLabel(cell, run, fmt, tr)`.
  - `RichTitleFootnote.notes(RichTitle, VSCompositeFormat, RunTranslator)`: label and tooltip as the resolver's.

- [ ] **Step 1: Write the failing tests** (translator `Map.of(...)::get`)
- `RichTitleTextTest.flattenTranslatesLiteralRunsOnly`: runs `title` "Revenue", `r2` "=1+1" (runtime `2`), `r3` " vs Q2", with translator `{Title: "Umsatz", Run.r2: "X", Run.r3: " ggü. Q2"}`. `flatten` gives `Umsatz2 ggü. Q2`; with `NONE` it gives `Revenue2 vs Q2`. `plainValue` of a one-run title "Revenue" with a translation still gives `Revenue`.
- `RichTitleTextTest.aWrittenRunShowsTheWrite`: `title` run with `setRValue("Mine")` and translator `{Title: "Umsatz"}` gives `Mine`.
- `RichTitleTextTest.nullRunsAndStateWords`: a null-valued run with `NullText.r` → `k. A.` shows `k. A.`. A badge with state word on, matched to `Behind plan` with `Rule.g.Behind plan` → `Hinten`, shows `… Hinten`. Matched to `Better`, it shows `Catalog.getCatalog().getString("Better")`.
- `RichTitleSpeechTest.sentenceTranslates`: the literal `altText` with `SpokenSentence` → `Satz` gives `Satz`; `=…` `altText` is never translated. The generated sentence reads translated runs and the translated polarity word. A translated value run keeps the translation and gets no unit word.
- `RichTitleFootnoteTest.notesTranslate`: label from translated runs, tooltip from `Info.i`.
- Resolver: `contentTranslates`: the text run, badge text and state word, info tooltip and label carry the translations into `RunContent`. `contentWithoutATranslatorIsUnchanged`: the 5-argument `content` equals the 6-argument one with `NONE` for the slice 6 fixtures (`RichTitleFixtures.pattern("A")` and others).

- [ ] **Step 2: Run to verify they fail:** `./mvnw -o test -pl core -Dtest="RichTitleTextTest,RichTitleSpeechTest,RichTitleFootnoteTest,RichTitleResolverSeriesTest"`. Expected: compilation failure.

- [ ] **Step 3: Implement** the overloads above.

- [ ] **Step 4: Run to verify they pass**, plus `-Dtest="RichTitle*Test,TitleInfoRichTitleTest"`. Expected: PASS, with every pre-existing assertion unchanged.

- [ ] **Step 5: Commit:** `Feature #83691, rich title builders read translations through a run translator`

### Task 4: The chart and the dialog preview pass their translator (C3)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java` (`getTitle` 3303, `getSpokenTitle` 3318, `resolveRichTitle` 3431-3454, `getFootnote` 3488); `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDialogService.java` (159, 170)
- Create: `core/src/test/resources/inetsoft/uql/viewsheet/internal/richtitle/RichTitleTestBundle.properties` with:
  - `rt.title=Umsatz`
  - `rt.run=ggü. Q2`
  - `rt.null=keine Daten`
  - `rt.info=Hinweis`
  - `rt.sentence=Satz`
  - `rt.rule=Hinten`
  - `rt.other=Anders`

  Unicode escapes for `ü`, since Java 8 properties are read as ISO-8859-1.
- Test: create `core/src/test/java/inetsoft/web/composer/vs/objects/controller/ChartRichTitleTranslationTest.java` (header and extension of `ChartRichTitleApplyTest`; the test getter from Global Constraints); `RichTitleDialogServiceTest` for the preview.

**Interfaces:**
- Consumes: Task 3 overloads; Task 2 `translator`.
- Produces: `public RunTranslator getRunTranslator()` on CVAI, which is `RichTitleLocalization.translator(getViewsheet(), getName())`. The plain title reads the same pair (`TitleInfo.getTitle`).
  - `getTitle()` with a rich title stored: `flatten(rich, fmt, getRunTranslator())`. A plain chart is unchanged.
  - `getSpokenTitle()`, `resolveRichTitle(int, boolean, boolean)` and `getFootnote(int, int, boolean)` pass `getRunTranslator()`.
  - `RichTitleDialogService.preview0`: `setFlatText(RichTitleText.flatten(rich, titleFormat, copy.getRunTranslator()))` and `setSpoken(RichTitleSpeech.sentence(generated, titleFormat, copy.getRunTranslator()))`. `setPlainValue` is unchanged.

- [ ] **Step 1: Write the failing tests.** `Chart1` is marked modern, with a rich title of runs `title` "Revenue", `r2` " vs Q2", INFO `i` (tooltip "Note"), `altText` "Sales". Text IDs are set on `rvs.getViewsheet().getViewsheetInfo()`.
- `drawnOneLineSpokenFootnoteAndExportTranslate`: keys `Chart1^_^Title` → `rt.title`, `Chart1^_^Run.r2` → `rt.run`, `Chart1^_^Info.i` → `rt.info`. Assert:
  - the refreshed `VSChartModel`'s runs `title` and `r2` read `Umsatz` and `ggü. Q2` (through `apply` as in `ChartRichTitleApplyTest`);
  - `info.getTitle()` contains `Umsatz` and `ggü. Q2` and neither `Revenue` nor `vs Q2`;
  - `getFootnote(...)` holds the tooltip `Hinweis`, with a label containing `Umsatz`;
  - `resolveRichTitle(w, false, true)` (export) holds `Umsatz`;
  - `getSpokenTitle()` is `Sales`, and `Satz` once `Chart1^_^SpokenSentence` → `rt.sentence` is set.
- `aTitleIdSetBeforeConversionStillShows`: a plain chart with `Chart1^_^Title` → `rt.title`, converted with `RichTitleDrafts.fromPlain`, draws `Umsatz`.
- `convertToPlainStoresTheAuthorsText`: with the translations present, `apply(null, true)` stores the `titleValue` that `RichTitleText.plainValue(title, fmt)` gives with no translator; it contains no `Umsatz`.
- `aKeyChangeMissesTheCache`: resolve, then change `Chart1^_^Run.r2` to `rt.other`. The next resolve shows `Anders`.
- `aTextIdWithoutATranslationShowsTheAuthorsText` (Review Focus 1): `Chart1^_^Run.r2` → `rt.missing`, then `""`. Both show ` vs Q2`.
- `chart10KeysNeverReachChart1` (Review Focus 4): `Chart10^_^Run.r2` → `rt.run` leaves Chart1 showing ` vs Q2`. Use `getLocalMap` semantics; no Chart10 assembly is needed.
- `aPlainChartTranslatesAsToday`: no rich title, `Chart1^_^Title` → `rt.title`; `getTitle()` is `Umsatz` (translation first, unchanged).
- `RichTitleDialogServiceTest.previewTranslatesItsTitleLineAndSentence`: with the test getter and keys set, the preview's resolved title, `flatText` and `spoken` read the translations, and `plainValue` the author's text.

- [ ] **Step 2: Run to verify they fail:** `./mvnw -o test -pl core -Dtest=ChartRichTitleTranslationTest`, then `-Dtest=RichTitleDialogServiceTest`. Expected: FAIL (the author's text).

- [ ] **Step 3: Implement** the CVAI and dialog-service changes.

- [ ] **Step 4: Run to verify they pass**, plus the byte checks `-Dtest="TitleInfoTest,TitleInfoRichTitleTest,VisibleDesignValueRoundTripTest,TitleLaneHeightRowTest,VSChartModelTitleLaneTest,VSChartModelRichTitleTest,ChartRichTitle*Test,ExporterDarkOptOutTest,CardTintExportTest"`.

- [ ] **Step 5: Commit:** `Feature #83691, rich titles read their text IDs in the viewer, exports and preview`

### Task 5: Seeded rule names are stored as product words (C4, browser)

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-rule-ops.ts` (`seedPair` 50-57); `rich-title-highlight-pane.component.{ts,html}` (chip at html :40, `ruleNames` at ts :154, rename at :187)
- Test: `rich-title-rule-ops.spec.ts`, `rich-title-highlight-pane.component.spec.ts`, `rich-title-run-pane.component.spec.ts` (expectations at 562 and 610)

**Interfaces (produces):**
- `seedPair` stores the names `"Better"` and `"Worse"`.
- `export function ruleDisplayName(name: string): string` returns `"_#(js:Better)"` for `"Better"`, `"_#(js:Worse)"` for `"Worse"`, else the name.
- The highlight pane shows `ruleDisplayName(rule.name)` in the chip, the rule list and the rename field's start. A rename whose typed text equals the displayed name of a seeded rule changes nothing.

- [ ] **Step 1: Update and add the specs**
- `rich-title-rule-ops.spec.ts`: the seeded names are `"Better"`/`"Worse"`, both orders. `isUneditedPair` is true right after `seedPair`, and false after renaming `Better` to `Great`. `ruleDisplayName("Better")` is `"_#(js:Better)"`; `ruleDisplayName("Behind")` is `"Behind"`.
- Highlight pane: the chip of a seeded rule reads `_#(js:Better)`. Renaming it with the unchanged displayed text keeps the stored `Better`; renaming it to `Ahead` stores `Ahead`.
- Run pane: update the two expectations to the stored words.

- [ ] **Step 2: Run to verify they fail:** from `web/`, `npx ng test portal --include="**/rich-title-rule-ops.spec.ts" --watch=false` and the two pane specs. Expected: FAIL.

- [ ] **Step 3: Implement.**

- [ ] **Step 4: Run to verify they pass**, plus `--include="**/rich-title-*.spec.ts"`. Eslint the changed `.ts` files (0 problems).

- [ ] **Step 5: Commit:** `Feature #83691, seeded rule names stored as product words, shown translated`

### Task 6: The Localization pane lists the rich title's custom words (C2, C5)

**Files:**
- Modify: `core/src/main/java/inetsoft/web/binding/handler/VSAssemblyInfoHandler.java` (`getLocalizationComponents` 1339-1348); `core/src/main/java/inetsoft/web/composer/vs/dialog/ViewsheetPropertyDialogService.java` (`getTree` 1382-1415, localized list 277-285); `core/src/main/java/inetsoft/web/composer/model/vs/LocalizationComponent.java`; `web/projects/portal/src/app/composer/data/vs/localization-component.ts`; `web/projects/portal/src/app/composer/dialog/vs/localization-pane.component.{ts,html}`
- Test: create `core/src/test/java/inetsoft/web/binding/handler/VSAssemblyInfoHandlerRichTitleLocalizationTest.java` (Spring header of `RichTitleTextTest`; a `Viewsheet` with real `ChartVSAssembly`s; the handler built as other `VSAssemblyInfoHandler` tests do, or with mocks for its unused collaborators); `localization-pane.component.tl.spec.ts`

**Interfaces:**
- Consumes: Task 2 `rows`, `Row`.
- Produces:
  - `public Map<String, RichTitleLocalization.Row> getLocalizationRows(Assembly assembly)` on the handler: the rows of a chart whose `isRichTitleActive()`, keyed by child in reading order (`LinkedHashMap`); empty for anything else.
  - `getLocalizationComponents` returns, for a chart, the eight fixed children and then the `getLocalizationRows` keys. Every other type is unchanged.
  - `getTree`: a child found in the rows gets `label(row.label())` and `dataLabel(row.seed())`; every other child is unchanged.
  - The localized list sets `LocalizationComponent.label` to `<chart>.<row label>` for a key whose chart lists that child now; it stays null otherwise.
  - `LocalizationComponent`: `String label` with getter and setter, `@JsonInclude(JsonInclude.Include.NON_NULL)`. TS: `label?: string`.
  - Pane `add()`: `textId: node.dataLabel ?? node.label`, and `label: node.dataLabel != null ? <chart> + "." + node.label : undefined`, where `<chart>` is the part of `node.data` before `^_^`.
  - The Localized table shows `component.label ?? getDisplayName(component.name)`.

- [ ] **Step 1: Write the failing tests**
- `aMarkedRichChartListsItsRows`: the children are the eight fixed ones, then the C2 children of the fixture.
- `unmarkedRichAndPlainChartsListTheEightFixedChildren`: exactly today's array, for an unmarked chart with a rich title and for a plain marked chart.
- `aRunWithAnEmbeddedVariableHasNoRow`: `Revenue in $(Year)` is absent.
- Tree and list, through the service's public `getViewsheetInfo(runtimeId, …)` (:124, which builds the pane at ~270 for a site admin, with security off, or without multi-tenancy). Assert:
  - the rich node's `label` and `dataLabel`;
  - a fixed node's `dataLabel` is null;
  - a stored `Chart1^_^Run.a` entry gets label `Chart1.Title: vs Q2`;
  - a stored `Chart1^_^Title` entry's label is null.
- TL spec `addSeedsTheTextIdAndLabel`: a node with `dataLabel` `vs Q2` adds `{ name: "Chart1^_^Run.a", textId: "vs Q2", label: "Chart1.Title: vs Q2" }`, and the row shows that label. A fixed node adds `textId` `Title`, and the row shows `Chart1.Title`.

- [ ] **Step 2: Run to verify they fail:** `./mvnw -o test -pl core -Dtest=VSAssemblyInfoHandlerRichTitleLocalizationTest`; TL as in Global Constraints. Expected: FAIL.

- [ ] **Step 3: Implement.**

- [ ] **Step 4: Run to verify they pass**, plus the existing `localization-pane` TL spec cases and `-Dtest=FormattingPaneDatePresetLocalizeTest`.

- [ ] **Step 5: Commit:** `Feature #83691, Localization pane lists a rich title's custom words with labels`

### Task 7: Stale keys are pruned when a title is applied, and undo brings them back with the title (C6, C16)

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/vs/objects/controller/ComposerObjectService.java` (`changeRichTitle`: after `setRichTitle(null)` ~742 and after `setRichTitle(...)` ~748); `core/src/main/java/inetsoft/web/composer/vs/dialog/ChartPropertyDialogService.java` (`applyRichTitle`: after ~106 and ~119)
- Test: `ChartRichTitleApplyTest` (new cases); `ChartPropertyDialogRichTitleTest` (or the class that covers `applyRichTitle`); create `core/src/test/java/inetsoft/report/composition/ChartRichTitleCheckpointTest.java` (header and extension of `ChartRichTitleApplyTest`)

**Interfaces:**
- Consumes: Task 2 `prune`; Task 1 checkpoint copy.
- Produces: after each of the four writes, `RichTitleLocalization.prune(info.getViewsheet(), info.getName(), info.getRichTitle())`. The title is null after a conversion or removal.

- [ ] **Step 1: Write the failing tests**
- `applyPrunesExactlyTheGoneKeys`: keys `Chart1^_^Run.a`, `Chart1^_^Run.b`, `Chart1^_^Title`. Apply a draft without run `b`. `Run.b` is gone, and `Run.a` and `Title` stay.
- `convertToPlainRemovesRunKeysAndKeepsTitle`.
- The property-dialog path: store and remove, same two assertions.
- `ChartRichTitleCheckpointTest.undoRestoresTitleSeriesLegendAndKeys`:
  1. Apply a draft with run `a` whose `foreground` is `"series:" + SeriesKey.measure(<the fixture's first aggregate full name>).toAttribute()`, with `hideColorLegend` true and key `Chart1^_^Run.a` set. Add a checkpoint.
  2. Apply a draft without run `a` and without the series. Add a checkpoint.
  3. Undo. Assert the rich title equals the first draft's, the run's foreground is the series key, the colour legend is hidden, and `Chart1^_^Run.a` is back.
  4. Redo. Assert the second state.
- `undoAfterRenameAndApplyRestoresEachStep`: key, rename `Chart1` → `Chart2`, apply (prunes `Chart2` keys), two undos. Assert the original key under `Chart1`.

- [ ] **Step 2: Run to verify they fail.** Expected: keys survive the apply.

- [ ] **Step 3: Implement.**

- [ ] **Step 4: Run to verify they pass**, plus `-Dtest="ChartRichTitleApplyTest,ComposerObjectServiceTest,ChartPropertyDialog*Test"`.

- [ ] **Step 5: Commit:** `Feature #83691, applying a rich title removes text IDs of what it no longer holds`

### Task 8: Assembly renames reach every expression and rule of the rich title (C9)

**Files:**
- Modify: RT `RichTitle.java` (add `renameDepended`); `core/src/main/java/inetsoft/uql/viewsheet/internal/TitleInfo.java` (`renameDepended` 227-229)
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleRenameTest.java` (Spring header of `RichTitleTextTest`); a sandbox case in `ChartRichTitleApplyTest` or a new class with its header

**Interfaces (produces):**
- `public void renameDepended(String oname, String nname, Viewsheet vs)` on `RichTitle`. For each run it calls `VSUtil.renameDynamicValueDepended(oname, nname, dv, vs)` on:
  - the `TextRun` value;
  - the driver (`TitleRun.getDriver()`) when set;
  - the `BadgeRun` leading driver when set;
  - the `SymbolRun` tooltip when set.

  It then calls `VSUtil.renameHighlightDependeds(oname, nname, run.getHighlightGroup())`, and finally renames `altText` when set.
- `TitleInfo.renameDepended` also calls it when a rich title is stored. The plain `title` rename is unchanged.

- [ ] **Step 1: Write the failing tests**
- `renameReachesEveryField`: value `=Text1.value + 1`, driver `=Text1.value`, leading driver `=Text1.value - 2`, tooltip `='About ' + Text1.value`, `altText` `=Text1.value`, a rule threshold expression `Text1.value`, and a `$(Text1)` value. After `renameDepended("Text1", "Revenue", vs)` every one names `Revenue`. Literals are unchanged.
- `aPlainTitleRenamesAsBefore`: the existing `TitleInfoTest` rename assertions hold, and a `TitleInfo` without a rich title is unchanged.
- Sandbox: rename `Text1` → `Revenue` through `Viewsheet.renameAssembly` on a sheet holding both. The chart's runs evaluate against the renamed assembly, and its text-ID keys moved through `renameLocalID`.

- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**, plus `-Dtest="TitleInfoTest,TitleInfoRichTitleTest,RichTitleXmlTest"`.
- [ ] **Step 5: Commit:** `Feature #83691, assembly renames reach a rich title's expressions and rules`

### Task 9: Worksheet table and column renames rewrite rich-title expressions and series keys (C10, C11 worksheet part)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/asset/sync/AssetWSDependencyTransformer.java` (`renameVSTable` 127-135, `renameVSColumns` 181-186; reuse `renameRunQueryFunctionScript` 362-404); RT `SeriesKey.java` (add `renameColumn`)
- Test: create `core/src/test/java/inetsoft/uql/asset/sync/AssetWSDependencyTransformerRichTitleTest.java` (pattern of `AssetDependencyTransformerRankingSortRenameTest`); `SeriesKeyTest`

**Interfaces (produces):**
- `SeriesKey renameColumn(String oldName, String newName)` on `SeriesKey`. It returns a key whose aggregate and field have the column swapped: by `VSUtil.matchRefName`/`getMatchRefName` for a wrapped name (`Sum(Sales)`, `Year(OrderDate)`), or by exact match for a bare name. The value is never changed. It returns `this` when nothing changed.
- `private void renameRichTitle(Element richTitle, RenameInfo info, boolean series)`. The nodes `./cell/*/value`, `./cell/*/driver`, `./cell/*/leadingDriver`, `./cell/*/tooltip` and `./altText` whose text starts with `=` get their script rewritten as `renameScript` does (`Util.renameScriptRefDepended`, then `renameRunQueryFunctionScript`), and the `=` is put back. With `series` true, each `fg` attribute under the element that parses as `series:` (`RunColor.parse`) is rewritten through `SeriesKey.renameColumn` and `toAttribute`.
- `renameVSTable(doc, info)`: for each node of `getChildNodes(doc, ".//assemblyInfo/titleInfo/richTitle")`, call `renameRichTitle(node, info, false)` once.
- `renameVSColumns(assembly, …)`: for `getChildNodes(assembly, "./assemblyInfo/titleInfo/richTitle")`, call `renameRichTitle(node, info, info.isColumn() && DependencyTool.isSameVSSource(assembly, info, isAllAggs))`.
- Both run only when `info.isTable() || info.isColumn()`. `renameVSAndAssemblyScript` is unchanged.

- [ ] **Step 1: Write the failing tests** (a chart bound to worksheet table `T`, written with real `writeXML`)
- `aTableRenameRewritesExpressionsOnce`: `=runQuery('ws:global:WS1/T', …)`-style and `=T['Sales']`-style values in value, driver, leading driver, tooltip and `altText`; rename `T` → `T2`, a new name that contains the old. Each node names `T2` exactly once; literals, `$(…)` and `titleValue` are unchanged.
- `aColumnRenameRewritesExpressionsOfEveryChart`: a second chart bound to another table gets its `=` nodes rewritten too (not gated), and its series keys are not rewritten.
- `aColumnRenameMovesSeriesKeysOfItsOwnSource`: `series:m=Sum(Sales)`, `series:f=Region;v=East;m=Sum(Sales)`, `series:f=Year(OrderDate);v=2024`. Rename `Sales` → `Revenue`, then `OrderDate` → `ShipDate`. Assert the keys `m=Sum(Revenue)` and `f=Year(ShipDate)`; `v` unchanged.
- `aColumnNamedDriverLeavesRunRulesAlone` (Review Focus 5): a run rule on field `Driver`; rename column `Driver` → `Driver2` on the chart's source. The rule's condition field is still `Driver`, and the parsed chart still matches the rule.
- `SeriesKeyTest.renameColumn`: the cases above, plus a measure without parentheses and an untouched key returning the same instance.

- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.** If `aColumnNamedDriverLeavesRunRulesAlone` fails, make `renameDataRefs` skip `<dataRef>`s inside `assemblyInfo/titleInfo/richTitle`, and say so in the task report.
- [ ] **Step 4: Run to verify they pass**, plus `-Dtest="AssetDependencyTransformerRankingSortRenameTest,AssetLMDependencyTransformer*Test,AssetSQLTableDependencyTransformer*Test,AssetTabular*Test,DashboardAssetDependencyTransformerControlCharTest,TaskAssetDependencyTransformerTest,SeriesKeyTest"`.
- [ ] **Step 5: Commit:** `Feature #83691, worksheet renames rewrite rich-title expressions and series keys`

### Task 10: Colour-bound words follow their series through binding edits (C11)

**Files:**
- Create: `core/src/main/java/inetsoft/web/binding/handler/RichTitleSeriesSync.java`
- Modify:
  - call sites: `ChangeChartDataService` :104, `ChangeChartRefService` :106, `VSChartDataHandler` :412 (one line after each `ChartAutoTitle.sync`);
  - `core/src/main/java/inetsoft/uql/viewsheet/ChartVSAssembly.java` (`renameBindingCol` 916);
  - `core/src/main/java/inetsoft/report/composition/graph/ChartSeriesTable.java` (`of`, `colorOf` 128).
- Test: create `core/src/test/java/inetsoft/web/binding/handler/RichTitleSeriesSyncTest.java` (Spring header of `RichTitleTextTest`); `ChartSeriesTableTest`; a `renameBindingCol` case in a new `ChartVSAssemblyRichTitleRenameTest`

**Interfaces:**
- Consumes: `SeriesKey.renameColumn` (Task 9).
- Produces:
  - `public static void sync(ChartVSAssemblyInfo oldInfo, ChartVSAssemblyInfo newInfo)`. It returns unless `newInfo` holds a rich title with `hasSeries()`. It takes the full names (`getFullName()`) of the old and new `getAggregateRefs()` and keeps the old names missing from the new and the new names missing from the old. It groups both by `VSAggregateRef.getColumnValue()`; each column with exactly one gone and one new name pairs them. It then rewrites the `m=` of every run's series key (measure and value keys) from old to new. Nothing else changes.
  - `ChartVSAssembly.renameBindingCol` also rewrites every rich-title run's series key with `renameColumn(oname, nname)`.
  - `ChartSeriesTable.colorOf(SeriesKey)` keeps the exact hit. When it misses:
    - a value key takes the first entry in legend order with the same field and value, whatever its aggregate;
    - a measure key takes the first entry whose aggregate's design name equals the key's aggregate. `of` records that name for each entry whose runtime aggregate carries the calculator `ChartDcProcessor` sets (~522): the ref's full name with that calculator cleared.

- [ ] **Step 1: Write the failing tests**
- `aFormulaChangeMovesTheKey`: `Sum(Sales)` → `Avg(Sales)`. Both a measure key and a value key's `m=` follow.
- `aCalculationChangeMovesTheKey`: a calculator set on `Sum(Sales)` changes its full name, and the key follows.
- `onlyOneToOnePairsMove`: `Sum(Sales)` and `Max(Sales)` → `Avg(Sales)` and `Min(Sales)`: nothing moves.
- `aPlainOrSeriesFreeTitleIsUntouched`: no rich title, or no series: `newInfo` is unchanged (`verifyNoMoreInteractions` on a mock, or equality).
- `renameBindingColRewritesKeys`: a viewsheet calculated field `Calc1` → `Calc2`, in `m=` inner name and `f=`.
- `ChartSeriesTableTest.aMultiStyleSwitchStillFindsTheValue` and `aDateComparisonMeasureFindsItsColour`, with real graphs as the existing cases build them. A missing series still gives null.

- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**, plus `-Dtest="ChartSeriesTableTest,ChartRichTitleSeriesTest,RichTitleResolverSeriesTest,ChartAutoTitleTest"`.
- [ ] **Step 5: Commit:** `Feature #83691, colour-bound words follow formula, calculation and calculated-field changes`

### Task 11: The auto title moves into literal runs (C12, N4)

**Files:**
- Modify: `core/src/main/java/inetsoft/web/binding/handler/ChartAutoTitle.java` (`sync` 51-79)
- Test: `core/src/test/java/inetsoft/web/binding/handler/ChartAutoTitleTest.java`. Its `info(...)` mock gains a stubbed `getRichTitle()` returning a real `RichTitle`.

**Interfaces (produces):** in `sync`, after the gate (wizard, unmarked) and before the plain title's early return, `previous` and the new auto text (`DEFAULT_TITLE` when nothing is bound) are worked out once. Every run of `newInfo.getRichTitle()` with `RichTitleText.isPlainText(run)` and a design value equal to `DEFAULT_TITLE` or to a non-null `previous` gets `setValue(<auto text>)`. The plain title's logic and calls are unchanged.

- [ ] **Step 1: Write the failing tests**
- `aRunReadingChartTakesTheAutoText` and `aRunReadingThePreviousAutoTextFollows`.
- `editedExpressionVariableAndBadgeRunsStay`: `Revenue`, `=a`, `$(v)`, and a badge reading `Chart` are unchanged.
- `unmarkedAndWizardChartsAreSkipped`.
- `thePlainTitleIsUnchangedByRuns`: the existing plain assertions with a rich title present, and an edited plain title with a matching run. The plain title stays and the run moves.

- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass** (the whole `ChartAutoTitleTest`).
- [ ] **Step 5: Commit:** `Feature #83691, rebinding moves the auto title into rich title runs`

### Task 12: Script `title`: the write shows in the `title` run, the read gives its text, a written badge is matched again (C13)

**Files:**
- Modify: CVAI (`setTitle` 3622; add `getScriptTitle`, `takeTitleWritten`, and a `transient boolean titleWritten`); `core/src/main/java/inetsoft/report/script/viewsheet/ChartVSAScriptable.java` (:391); `core/src/main/java/inetsoft/report/composition/execution/ViewsheetSandbox.java` (after `executeScript(assembly)` at 5724); `core/src/main/java/inetsoft/report/composition/graph/VGraphPair.java` (after the chart script block from ~473)
- Test: create `core/src/test/java/inetsoft/web/composer/vs/objects/controller/ChartRichTitleScriptTest.java` (header and extension of `ChartRichTitleApplyTest`, with a viewer event if `executeView` needs runtime mode); `ChartVSAScriptableTest`

**Interfaces (produces):**
- `setTitle(String value)` with no rich title stored is exactly today's `titleInfo.setTitle(value)`. With a rich title stored and `getRun("title")` a `TextRun` (badges included), it calls `run.getValue().setRValue(value)` and sets `titleWritten`. Any other case ignores the write, and the plain title's runtime value is not written.
- `public boolean takeTitleWritten()` returns the mark and clears it.
- `public String getScriptTitle()`. With a rich title stored and a `TextRun` with ID `title`, it returns null when the run's runtime value is null, else `RichTitleText.runText(run, fmt, getRunTranslator())`. Otherwise it returns `getTitle()`.
- `ChartVSAScriptable` :391: `addProperty("title", "getScriptTitle", "setTitle", String.class, cinfo.getClass(), cinfo)`.
- Sandbox: right after `executeScript(assembly)`, a `ChartVSAssembly` whose info `takeTitleWritten()` gets `matchRichTitle(chart, info.getRichTitle())`. `VGraphPair` does the same after the chart script it runs, through its sandbox.

- [ ] **Step 1: Write the failing tests** (chart script set with `VSAssemblyInfo.setScript(String)` and `setScriptEnabled(true)`, then the chart executed as the viewer does)
- `aWriteShowsInTheTitleTextRun`: `title = "Mine"`, and the model's first run reads `Mine`.
- `aWrittenBadgeIsMatchedAgain`: a badge `title` without a driver, so its rules test its value (`TextRun.getDriverValue`), with rule `Hot` (`Driver > 0`, red, state word on). The design value is `-1` and the script writes `5`. The drawn colour is red and the state word is `Hot`.
- `symbolOrMissingTitleRunIgnoresTheWrite`: the title is unchanged, and the plain `TitleInfo` runtime value is not written.
- `anExpressionTitleRunShowsTheWrite`: until the next data update, as the plain title does.
- `theReadGivesTheTitleRunsText`: with `Chart1^_^Title` → `rt.title` (test getter), `getScriptTitle()` is `Umsatz` while unwritten, and the script's own `title` after a write.
- `withoutATitleRunTheReadIsTheOneLineText`.
- `aPlainChartReadsAndWritesAsToday`: `getScriptTitle()` equals `getTitle()`.
- `appendScriptParity`: `title = title + " (YTD)"` on a rich chart whose `title` run is "Revenue" and on a plain chart titled "Revenue". After one execution both read `Revenue (YTD)`. After a second refresh, the rich run reads exactly what the plain title reads.
- `oddScriptWrites` (Review Focus 3): `null` shows the run's null text; `42` shows `42`; a write of the design text `Revenue` with `Chart1^_^Title` set shows `Umsatz`.
- `ChartVSAScriptableTest`: the existing `title` cases pass unchanged.

- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**, plus `-Dtest="ChartVSAScriptableTest,RichTitleInputSubmitTest,ChartRichTitle*Test"`.
- [ ] **Step 5: Commit:** `Feature #83691, chart scripts read and write the rich title's title run`

### Task 13: The dialog says when the chart's script sets `title` (C14)

**Files:**
- Create: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleScriptScan.java`
- Modify:
  - server: DR `RichTitleDialogModel.java` and `RichTitleDialogService.getModel0` (91, 94); `core/src/main/java/inetsoft/web/composer/model/vs/TitlePropPaneModel.java`; `ChartPropertyDialogService.fillRichTitle` (80-98);
  - browser: `web/projects/portal/src/app/vsobjects/model/title-prop-pane-model.ts`; `vsobjects/dialog/rich-title/rich-title-draft.ts` (`RichTitleDialogModel`), `rich-title-launcher.ts` (`open` 75-81), `rich-title-dialog.component.{ts,html}` (notes area after :59), `rich-title-draft-ops.ts` (`rowEntries`, `runLabel`); `vsobjects/dialog/graph/chart-general-pane.component.ts` (seed at :83).
- Test: create `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleScriptScanTest.java`; `RichTitleDialogServiceTest`; `ChartPropertyDialogRichTitleTest`; `rich-title-dialog.component.spec.ts`, `rich-title-draft-ops.spec.ts`, `rich-title-launcher.spec.ts` (if present; else the dialog spec covers the launcher arguments)

**Interfaces (produces):**
- `public static boolean setsTitle(String script, String chartName)`: a token scan with `ScriptIterator` (strings and comments skipped). It is true when `title`, `this.title` or `<chartName>.title` is followed by `=` (not `==`/`===`), is not declared with `var`/`let`/`const`, and is not part of a longer property path. `public static boolean setsTitle(ChartVSAssemblyInfo info)` also requires `info.isScriptEnabled()` and a non-blank `getScript()`.
- `RichTitleDialogModel(RichTitleDraft draft, boolean rich, boolean scriptSetsTitle)` with `isScriptSetsTitle()`. `getModel0` passes `setsTitle(info)`.
- `TitlePropPaneModel.scriptSetsTitle` (`Boolean`, `@JsonInclude(NON_NULL)`): `fillRichTitle` sets `TRUE` only when the chart is marked and `setsTitle(info)`; otherwise it stays null.
- TS:
  - `scriptSetsTitle?: boolean` on both models;
  - `RichTitleLauncherArgs.seed` carries it from `chart-general-pane` (`scriptSetsTitle: !!tp.scriptSetsTitle`);
  - `open` sets `dialog.scriptSetsTitle = !!model.scriptSetsTitle`.
- Dialog: `get scriptNote(): boolean` is true when `scriptSetsTitle` is set and the draft has no text or badge run with ID `title`. The note is the Global Constraints string in a `rich-title-preview-note` div.
- `rowEntries(draft, scriptSetsTitle = false)`: the `title` text or badge run's label gains `` ` · _#(js:set by script)` `` when the flag is set.

- [ ] **Step 1: Write the failing tests**
- `RichTitleScriptScanTest` (`Chart1`):
  - true: `title = "x"`, `title="x"`, `this.title = 'x'`, `Chart1.title = "x"`, `if(a) { title = title + " (YTD)"; }`.
  - false: `title == "x"`, `title === "x"`, `var title = 1`, `let title = 1`, `const title = 1`, `xAxis.title = "x"`, `Chart2.title = "x"`, `// title = "x"`, `/* title = "x" */`, `"title = x"`, `subtitle = "x"`, `title.text = 1`, null, blank.
  - `setsTitle(info)` is false with the script disabled.
- `RichTitleDialogServiceTest.modelCarriesScriptSetsTitle`. The `ChartPropertyDialogRichTitleTest` cases: a plain unmarked chart with a title script has a null flag; a marked chart has `TRUE`.
- Dialog spec: the note shows with the flag and no `title` run, or with a symbol `title` run. It is hidden without the flag, or with a text `title` run, which carries `set by script` in its structure label.
- `rich-title-draft-ops.spec.ts`: `rowEntries` labels with and without the flag.

- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**, plus `--include="**/rich-title-*.spec.ts"` and `--include="**/chart-general-pane.component.spec.ts"` if present. Eslint the changed files.
- [ ] **Step 5: Commit:** `Feature #83691, rich title dialog notes a chart script that sets the title`

### Task 14: Bookmarks keep `titleVisible` for a rich chart, and restore re-evaluates the title (C15)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/ChartVSAssembly.java` (`writeStateContent` 442 and 505)
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/ChartVSAssemblyRichTitleStateTest.java` (Spring header of `RichTitleTextTest` for the XML cases); a sandbox restore case with the `ChartRichTitleApplyTest` header (same class if one header serves both, else two classes)

**Interfaces (produces):** both conditions read `chartInfo != null && (chartInfo.getTitle() != null || chartInfo.getRichTitle() != null)`.

- [ ] **Step 1: Write the failing tests**
- `anEmptyRichTitleStillWritesTitleVisible`: a rich title of one DOT symbol, whose one-line text is null, with the title hidden. The state XML holds `<titleVisible>false</titleVisible>`.
- `aPlainChartWritesAsBefore`: no title (`getTitle()` null) writes no `titleVisible`; a titled one does. Compare the state XML before and after for a plain chart.
- `restoreKeepsTheRichTitleAndMatchesAgain`: save the state of a chart whose badge matches `Hot`. Restore it into a fresh open of the sheet, as `VSBookmarkTest` restores, and refresh. The rich title equals the stored one, and the badge's match is `Hot` again (a match is not part of the state).

- [ ] **Step 2: Run to verify they fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run to verify they pass**, plus `-Dtest="VSBookmarkTest,RuntimeViewsheetBookmarkOverwriteTest,RuntimeViewsheetDefaultBookmarkTest,BookmarkChromeResolutionTest"`.
- [ ] **Step 5: Commit:** `Feature #83691, bookmarks keep a rich chart's title visibility`

### Task 15: Verification and the live hand check

**Files:** none changed unless a check fails (then a fix wave per the SDD protocol).

- [ ] **Step 1: Core verify set.** `./mvnw -o test -pl core` with:
  - the slice 6 set (handoff §11: `RichTitle*Test,ChartRichTitle*Test,TitleInfoRichTitleTest,VSChartModelRichTitleTest,VsToReportConverterRichTitleTest,ComposerObjectServiceTest,ChartPropertyDialog*Test,ToneTest,SymbolShapeTest,SeriesKeyTest,ResolvedRunJsonTest,ExporterDarkOptOutTest,CardTintExportTest,RunHighlightTest,TextHighlightUnsetVariableTest,CompactNumberTest,ExtendedDecimalFormatTest,ChartSeriesTableTest,SetChartAreasCommandJsonTest,PDFPrinterAltTextTest,RichTitleInputSubmitTest,RichTitleHideTest,RichTitlePresenceTest,RichTitlePresenceSandboxTest,RichTitleResolverSeriesTest,VSChartLegendsHideColorLegendsTest`);
  - the byte checks `TitleInfoTest,VisibleDesignValueRoundTripTest,TitleLaneHeightRowTest,VSChartModelTitleLaneTest,ChartAutoTitleTest`;
  - the guards `ChartVSAScriptableTest,VSBookmarkTest,RuntimeViewsheetBookmarkOverwriteTest,RuntimeViewsheetDefaultBookmarkTest,TimeSliderCheckpointTest,RuntimeSheetSwapFailureUndoTest,ViewsheetInfoModernCopyTest,ViewsheetInfoVizDensityTest,AssetDependencyTransformerRankingSortRenameTest,AssetLMDependencyTransformer*Test,AssetSQLTableDependencyTransformer*Test,AssetTabular*Test,TaskAssetDependencyTransformerTest,FormattingPaneDatePresetLocalizeTest`;
  - this slice's new classes.

  Expected: 0 failures. Record the counts. A failure in `GeneratedScriptDefinitionsTest`/`EditorNamesMatchRuntimeTest` from a stale tern-annotations jar is not slice related; say so with evidence.
- [ ] **Step 2: xml-formats.** Install core into the private repo, then run `RichTitleOfficeExportTest` (handoff §11). Expected: 9/0.
- [ ] **Step 3: Web.** Full portal `CI=true npx ng test portal` (expected: slice 6's 3552 plus this slice's new specs, 0 failed). Run the one TL spec scoped. Eslint every changed `.ts` file.
- [ ] **Step 4: Hand check on :18380**, in parallel with the final whole-branch review. Follow the handoff §11 server procedure: check ports and `ListAgents`, build, private yaml, verify the classpath with `jcmd`, stop only your PIDs. Use the brief template `E:/Temp/rich-title-s6-2026-12-11/handcheck/handcheck-brief.md` and fixtures in a new `Rich Title S7/` folder. Each check has a plain-title chart beside it, and the plain chart must not change:
  - assembly rename; worksheet table and column rename, only on a worksheet copied into `Rich Title S7/` and dashboards bound to the copy;
  - the `renameLocalID` crash reproduced on the base commit and gone on the branch. Follow the steps in `E:/Temp/rich-title-s7-2026-12-14/redmine-draft-renameLocalID.md` and record exactly what the composer shows on the base commit: message, the object's name afterwards, the Localization tab, the server log. The owner files that Redmine bug for `main` only after this check, with the observed reaction added to the steps;
  - a viewer in another locale with a bundle on the private home (record the before state, restore it);
  - Localization pane rows, labels and Add seeding;
  - bookmark save and restore;
  - composer undo/redo of apply, convert, rename and delete (text IDs included);
  - script write and read, the dialog note and the "set by script" mark;
  - a rebinding that moves the auto text; a formula change keeping a bound word's colour.
- [ ] **Step 5:** One fix wave if needed, a scoped re-review and a live re-check. Archive the SDD workspace to `E:/Temp/rich-title-s7-2026-12-14/sdd-archive/`.

### Task 16: Investigation: does saving the dashboard property dialog as a multi-tenant org admin wipe every text ID?

Owner request, 2026-12-14. Pre-existing, and not part of the slice: no product code changes in this task.

**Files:** report `E:/Temp/rich-title-s7-2026-12-14/investigation-localization-wipe.md`; no worktree changes.

- [ ] **Step 1: Code trace (read-only; may run any time, in the background).**
  - In `ViewsheetPropertyDialogService`, `getViewsheetInfo` (:124) builds the Localization pane only for a site admin, with security off, or without multi-tenancy (~270). `setViewsheetInfo` (~526-536) removes every key, then re-adds the pane's list only when the pane model is present. Confirm both on this branch and on `origin/main`.
  - In the browser dialog, find what the save request carries for `localizationPane` when the open model had none: omitted, null, or the opened model's.
  - Find whether any other path writes the keys back, or keeps them, on that save.
  - Answer: which users, which settings, and whether the wipe follows.
- [ ] **Step 2: Live check (after Task 15's hand check, same :18380 server and private home).**
  - First record the private home's multi-tenancy and security settings. Turn on only what the check needs, and restore everything afterwards.
  - Give a dashboard copy in `Rich Title S7/` (or an org-owned copy, as multi-tenancy needs) two text IDs.
  - As an organization admin who is not a site admin, open Viewsheet Properties, change only the description, and press OK.
  - Reopen as a user who sees the Localization pane, and record whether the text IDs remain. Repeat the same steps as a site admin, as the control.
- [ ] **Step 3: Report.** Confirmed or not, with:
  - the code path and line references (branch and `origin/main`);
  - the live evidence;
  - the affected branches;
  - a recommended fix, for example leaving the keys untouched when the save carries no pane.

  The controller gives the report to the owner and asks whether to file a Redmine bug. Nothing is filed without the owner's go-ahead.
