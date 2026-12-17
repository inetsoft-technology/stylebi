# Chart rich title Phase 2 fix wave Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix the verified Phase 1 leftovers F1-F4, F6 and F7 of the chart rich title on `epic-74519` (F5 is closed).

**Architecture:** Small, independent changes: the host-neutral rich-title model, layout and fit in
`core/.../uql/viewsheet/internal/richtitle/` (F2, F4); the chart's title evaluation in `ViewsheetSandbox`, `TitleInfo` and
`ComposerObjectService` (F1); the Rich Title dialog in `web/projects/portal/src/app/vsobjects/dialog/rich-title/` (F1
note, F2, F6); the shared mini toolbar (F3); catalogs and tests (F7).

**Tech Stack:** Java 21, JUnit 5 (`@Tag("core")`), Angular 21 + Vitest (`*.spec.ts`, `*.tl.spec.ts`), SCSS.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-17-chart-rich-title-p2-fix-wave-design.md`. The verification reports
it cites (`E:/Temp/rich-title-p2-fixwave-2026-12-17/verify/F<n>/report.md`) hold the reproductions, measurements and
the probe/CSS sources referenced below.

## Global Constraints

- Worktree `E:/StyleBI/git-worktree/rich-title-p2`, branch `rich-title-p2-fixwave` (renamed `bug-<id>` by the controller).
  Implementers never run `git add`, `commit`, `stash`, `reset`, `checkout`; the controller commits after each review.
- A chart without a rich title changes in no byte (XML, client model JSON, export output); a classic chart changes in no
  way; the screen and every export show the same text; a chart script that sets `title` keeps working.
- New catalog keys go into all five catalogs: `core/src/main/resources/inetsoft/util/srinter.properties` and
  `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties` (with fr/ja/zh translations).
- Comments: a short clause, no references to issues, slices, designs, rulings or mockups; no comments in `.html`
  templates.
- Core tests: `@Tag("core")`; layout/fit tests use `FakeTextMeasurer` (width = length × size / 2); a class reaching
  `ConfigurationContext`/`SreeEnv` sets up its own Spring context (root `CLAUDE.md`). Run each new or changed class alone.
- Core test command, from the worktree root (the controller stops the :18380 server before the first build):
  `./mvnw -o test -pl core -Dtest=<Class> -Dmaven.repo.local=E:/StyleBI/git-worktree/_scratch/rt-p2/m2 -Dmaven.repo.local.tail=E:/StyleBI`
  ("Tests run: 0" is a failure to select, not a pass).
- Web test commands, from `web/`: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`; TL:
  `npx ng run portal:test-tl --include="**/<file>.tl.spec.ts"`. Never `npx vitest`, never the full TL suite.

## Review Focus

- A hidden run (Hide when missing, empty value) between a text run and a flagged text run: one space, never two, on
  screen and in the flattened text (Task 3 test `aHiddenRunBetweenKeepsOneSpace`).
- A flagged value run (Shrink when narrow) that shrinks or goes compact: the gap stays one space in its current font
  (Task 3 test `theSpaceFollowsAShrunkValueFont`).
- A failing Screen reader text expression: after the clearing, the spoken sentence falls back to the visible text, not
  a stale sentence (Task 5 test `failingAltTextIsClearedNotStale`).
- A modern assembly on the composer canvas narrower than the strip's pill: the pill stays inside the card from its left
  edge, never shifted off the card's left (Task 7 TL test "narrow card keeps the pill from the left edge").
- A badge kept by the new fit rule on line 2 of a wrapped cell: kept only while line 2 fits, texts unchanged (Task 2 test
  `aWrappedLineKeepsItsBadgeWhileItFits`).

---

### Task 1: F7 housekeeping

**Files:**
- Modify: the five catalogs (11 keys each), the test files and plan listed in the F7 report §2.3-2.4.

**Interfaces:** none.

- [ ] **Step 1: Remove the 11 unused keys.** Run `node E:/Temp/rich-title-p2-fixwave-2026-12-17/verify/F7/tooling/drop-unused-keys.js E:/StyleBI/git-worktree/rich-title-p2`. Expected: it reports 11 lines removed from each of the five catalogs and nothing else changed (`git diff --stat` shows 5 files, 55 deletions).
- [ ] **Step 2: Fix the comments and test names** listed in the F7 report §2.3: the 7 comments (replacement text is in the report) and rename `aSlice<N>DraftConvertsAsBefore` ×4 to names that say what they check (for example `aTextRunDraftConvertsAsBefore`); keep each test body unchanged.
- [ ] **Step 3: Fix the whitespace** (F7 §2.4): the 3 extra end-of-file blank lines in `TextHighlightUnsetVariableTest.java`, `AssetWSDependencyTransformerRichTitleTest.java`, `ChartVSAssemblyRichTitleStateTest.java`, and the 2 whitespace-only lines in `docs/superpowers/plans/2026-12-11-chart-rich-title-s4-highlights-drivers.md`. Check: `git diff --check acc999cf4d~1 HEAD -- <those files>` after the edit prints nothing for them.
- [ ] **Step 4: Verify.** Run the renamed test classes alone (core command) and `rich-title-run-pane.component.spec.ts`, `rich-title-dialog.component.spec.ts` (web). Expected: all pass; `git grep -nF "Driven by" -- '*.properties'` prints nothing.
- [ ] **Step 5: Controller commits** ("Rich title: drop unused catalog keys, internal references in tests, whitespace").

### Task 2: F4 keep a badge or info symbol that fits

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleFit.java` (`fitZone`, new `leads`)
- Modify: `docs/superpowers/specs/lookfeel/2026-12-11-chart-rich-title-s5-fit-design.md` (C1 step 1, the Q3 note)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleFitTest.java`

**Interfaces:**
- Produces: `private static boolean leads(Seg seg)` = `seg.kind == RunKind.SYMBOL && seg.shape != SymbolShape.INFO`.

- [ ] **Step 1: Write the failing tests** in `RichTitleFitTest` with the existing helpers (`fillCell`, `run`, `value`, `symbol`, `badge`, F10/F20/F30). Names and assertions (texts of the resolved line, in order):
  - `aBadgeBeforeALabelThatGoesStaysWhenItFits`: headline "$4.82M" F30, badge "12.4%" F10, label "vs Q2" F10; at the width where today only "$4.82M" is left but "$4.82M"+badge fits → `["$4.82M", "12.4%"]`, no "…"; at a width where the badge does not fit → `["$4.82M"]`. Derive both widths from `FakeTextMeasurer` and the badge padding (compute them in the test from a layout at a large width, not as literals).
  - `aSymbolBeforeALabelThatGoesStillGoes`: "$4.82M" F30, `SymbolShape.UP` F10, "12.4%" F10, "vs Q2" F10; at the width where "12.4%" is removed → no "▲" segment left.
  - `anInfoSymbolStaysWithTheTextBeforeIt`: "Revenue" F10, `SymbolShape.INFO`, "net of returns" F10; at a width that fits "Revenue"+info but not the label → Revenue and the info symbol.
  - `aDroppedBadgeTakesTheSymbolBeforeIt`: label, `UP` symbol, badge, label; when the badge drops, the symbol right before it drops too.
  - `anArrowAfterAShrinkingValueGoesWithItsLabel` (rule E): value "$4.82M" F30 (floor 13), `UP`, "12.4%", "vs Q2"; at the width where "12.4%" goes → the "▲" goes with it and the value is larger than its floor.
  - `keptMarksNeverChangeTheText`: for the first and third lines above, at every width from 20 to 400, the texts of the plain text segments equal those of a reference layout with every symbol and badge removed from the result (no text or ellipsis position differs).
  - `aWrappedLineKeepsItsBadgeWhileItFits`: a 2-line wrap cell ("Quarterly recurring revenue $4.82M [12.4%] vs Q2 plan"), the badge stays on line 2 only while line 2 fits.
- [ ] **Step 2: Run** `-Dtest=RichTitleFitTest`. Expected: the new tests except `aSymbolBeforeALabelThatGoesStillGoes` fail; all existing tests pass.
- [ ] **Step 3: Implement rule C + E in `fitZone`.** Replace the block after a failed `cut` (today it removes `[from, i]`) with the probe's rule E path (`E:/Temp/rich-title-p2-fixwave-2026-12-17/verify/F4/probe/src/inetsoft/uql/viewsheet/internal/richtitle/RichTitleFit.java`, `fitZone`, branch for rule "E"), without the rule switch:

  ```java
  int prev = lastLabel(zone, i);
  line.runs.remove(zone.remove(i));
  int from = prev + 1;
  int at = i;

  // a direction or dot symbol led the label that goes
  while(at > from && leads(zone.get(at - 1))) {
     line.runs.remove(zone.remove(--at));
  }

  line.update();

  // kept marks drop from the end before an earlier label is cut
  if(prev >= 0) {
     while(at > from && line.width > avail) {
        line.runs.remove(zone.remove(--at));

        while(at > from && leads(zone.get(at - 1))) {
           line.runs.remove(zone.remove(--at));
        }

        line.update();
     }
  }
  ```
- [ ] **Step 4: Run** `-Dtest=RichTitleFitTest`, then `-Dtest='RichTitleLayoutTest,RichTitleTextTest,RichTitleSpeechTest,RichTitleXmlTest'`. Expected: all pass, no existing test changed.
- [ ] **Step 5: Update the s5 design**: one sentence in C1 step 1 ("a badge or info symbol before it stays while it fits; a direction or dot symbol goes with the label it leads, also when no label precedes it; see the 2026-12-17 fix-wave design") and one in the Q3 note.
- [ ] **Step 6: Controller commits.**

### Task 3: F2 "Space before" in the model, layout, fit and flattened text

**Files:**
- Modify: `core/.../internal/richtitle/TextRun.java`, `RichTitleLayout.java` (`measure`, `Seg`, `Line.update`), `RichTitleFit.java` (`breaks`), `RichTitleText.java` (`cellText`)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDraft.java` (`Run`), `RichTitleDrafts.java` (to-draft ~275, `fillText` ~416)
- Test: `RichTitleLayoutTest`, `RichTitleFitTest`, `RichTitleTextTest`, `RichTitleSpeechTest`, `RichTitleXmlTest`, and the drafts round-trip test (find with `git grep -l "RichTitleDrafts" -- core/src/test`)

**Interfaces:**
- Produces: `TextRun.isSpaceBefore(): boolean`, `TextRun.setSpaceBefore(boolean)`; XML attribute `spaceBefore="true"` on the text run element, written only when true; `RichTitleDraft.Run.isSpaceBefore()/setSpaceBefore(boolean)` (JSON `spaceBefore`); `RichTitleLayout.Seg.spaceBefore: boolean`, `Seg.space: int` (width of `" "` in `font`, set in `measureText`).

- [ ] **Step 1: Write the failing tests:**
  - `RichTitleXmlTest.spaceBeforeIsWrittenOnlyWhenSet`: a text run without the flag writes no `spaceBefore` attribute (the XML string equals today's); with the flag, `spaceBefore="true"` survives parse; `equals`/`hashCode` differ by the flag; `clone` keeps it.
  - `RichTitleLayoutTest`: `aFlaggedTextRunGetsOneSpace` ("Revenue" F10 then flagged "Q3" F10: the second run's x = first's x + 35 + 5); `anUnflaggedTextRunStillAbuts` (gap 0, as `textRunsAbutInALine`); `noSpaceAtALineStartOrAfterABreak` (flagged first run of a cell, flagged run with `breakBefore`); `noDoubleSpaceWithATypedSpace` (first text ends with " ", or the flagged text starts with " " → gap 0); `aHiddenRunBetweenKeepsOneSpace` (text, hidden text, flagged text → one space); `theSpaceFollowsAShrunkValueFont` (a flagged value run that shrinks keeps a gap equal to a space in its shrunk font).
  - `RichTitleFitTest.aFlaggedJoinIsAWrapBreak`: a wrap cell "Weekly Active Base" + flagged "Text" at a width that fits only the first → line 2 is "Text" starting at x 0.
  - `RichTitleTextTest.aFlaggedJoinInsertsOneSpace` (flattened "Weekly Active Base Text"; with a typed space no double space; a hidden middle run still one space); `RichTitleSpeechTest.theSentenceHasTheSpace`.
  - Drafts round trip: `spaceBefore` survives `toDraft` → `toRichTitle`.
- [ ] **Step 2: Run** those classes. Expected: the new tests fail (compile errors count as failing).
- [ ] **Step 3: Implement.**
  - `TextRun`: field `private boolean spaceBefore;`, getter/setter; `writeKindAttributes` adds `spaceBefore="true"` when set; `parseXML` reads it; `equals`, `hashCode` include it (clone is field-copied by `super.clone()`). `BadgeRun` never sets it.
  - `RichTitleLayout.measure`: `seg.spaceBefore = RichTitleText.isPlainText(run) && ((TextRun) run).isSpaceBefore();` `Seg.measureText` also sets `space = (int) Math.ceil(m.width(" ", font))`.
  - `Line.update`: after today's gap, if `prev != null && seg.spaceBefore && prev.kind == RunKind.TEXT && seg.kind == RunKind.TEXT` and neither `prev.text` ends nor `seg.text` starts with whitespace, `seg.gap = Math.max(seg.gap, seg.space)`.
  - `RichTitleFit.breaks`: also add `{ i, -1, -1 }` when `seg.spaceBefore && prev.kind == RunKind.TEXT && seg.kind == RunKind.TEXT` (a whole-seg break; line 2's first seg has no gap).
  - `RichTitleText.cellText`: a `TextRun` that `isSpaceBefore()` (and is plain text) gets the same leading " " a marker gets (`line.length() > 0`, not `endsInSpace`, word not starting with whitespace); after a `breakBefore` the line is empty, so none.
  - Drafts: `RichTitleDraft.Run` gets `spaceBefore`; `RichTitleDrafts` copies it both ways for text runs.
- [ ] **Step 4: Run** the five rich-title classes, the drafts test, then the plain-title byte checks: `-Dtest='TitleInfoTest,VisibleDesignValueRoundTripTest,TitleLaneHeightRowTest,VSChartModelTitleLaneTest,ChartAutoTitleTest'`. Expected: all pass, `textRunsAbutInALine` and `textRunsJoinAsWrittenAndCellsWithASeparator` unchanged.
- [ ] **Step 5: Controller commits.**

### Task 4: F2 in the dialog

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts` (`RichTitleRunDraft.spaceBefore?: boolean`), `rich-title-draft-ops.ts` (`addRun`, new `rowTargetColumn`), `rich-title-dialog.component.ts` (`textTargetFull`, `addAndSelect`), `rich-title-run-pane.component.ts` / `.html` (checkbox, `focusValue`)
- Modify: the five catalogs (key `Space before` and its hover text)
- Test: `rich-title-draft-ops.spec.ts`, `rich-title-run-pane.component.spec.ts`, `rich-title-dialog.component.spec.ts`

**Interfaces:**
- Consumes: JSON `spaceBefore` from Task 3.
- Produces: `export function rowTargetColumn(draft: RichTitleDraft, row: number): number` (first column with no runs and not covered by another cell's span; else the first uncovered column; -1 if none); `focusValue(select = false): void`.

- [ ] **Step 1: Write the failing tests:**
  - draft-ops: `rowTargetColumn` picks an empty column 2 over a filled column 1; with every column filled it returns the first uncovered column; `addRun` with a row selected puts the run there; `+ Text` after a text run (run selected, and row selected falling back to a filled column) sets `spaceBefore: true`; after a symbol or badge, or in an empty column, it does not; `+ Symbol`/`+ Badge` never set it; the per-cell cap still refuses.
  - run-pane: the "Space before" checkbox (`#rich-title-space-before`) shows for a text run only, reflects `run.spaceBefore`, and its change sets it and emits `changed`; `focusValue(true)` selects the value input's text (`selectionStart === 0`, `selectionEnd === value.length`).
  - dialog: `textTargetFull` agrees with `addRun` for a row whose empty column 2 has room while column 1 is full.
- [ ] **Step 2: Run** the three specs. Expected: new tests fail.
- [ ] **Step 3: Implement.** `addRun`'s row branch uses `rowTargetColumn`; a new text run whose predecessor in its cell (`cell.runs[index - 1]`) is `type === "text"` gets `spaceBefore = true`. `textTargetFull` uses `rowTargetColumn`. The checkbox sits beside "Start a new line" in the "Place in title" group, same markup pattern, label `_#(js:Space before)`, `title` `_#(js:Puts one space between this run and the text run before it on the same line.)`. `focusValue(select)` calls `select()` on an `HTMLInputElement` when `select` is true; `addAndSelect` passes `true`.
- [ ] **Step 4: Run** the three specs, then `rich-title-run-pane.component.tl.spec.ts` (TL). Expected: all pass.
- [ ] **Step 5: Controller commits.**

### Task 5: F1 server: hidden plain title, no stale run value, OK redraws, export test

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/TitleInfo.java` (`getViewDynamicValues`, ~458) or `ChartVSAssemblyInfo.java` (`getTitleDynamicValues`/`getDynamicValues`, ~2805-2822)
- Modify: `core/src/main/java/inetsoft/report/composition/execution/ViewsheetSandbox.java` (`executeDynamicValues(String, List, Supplier)` ~7534; the title loop in `updateAssembly` ~6960-6974)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/objects/controller/ComposerObjectService.java` (`changeRichTitle`, ~709-768)
- Test: new `core/src/test/java/inetsoft/report/composition/execution/ChartRichTitleFailureTest.java` (Spring context, header copied from `AbstractVSExporterDynamicValueFailureTest`); `AbstractVSExporterDynamicValueFailureTest`; `ChartRichTitleApplyTest`

**Interfaces:** none new public.

- [ ] **Step 1: Read check (before code).** Prove whether anything reads the plain title's runtime value while a rich title is set: `git grep -n "getTitleValue\|getTitleInfo().getTitle\b\|titleInfo.getTitle()"` across core and follow N9's `title` read/write, the auto title carry-over, bookmarks, the Recommender and the flattened-text fallback. Record the call sites in the task report. If none reads it: leave `title` out of the chart's title values when `richTitle != null` (in `TitleInfo.getViewDynamicValues` — only chart titles hold a rich title — or in `ChartVSAssemblyInfo`). If one does: keep it and tolerate its failure in the title loop (log at debug, never rethrow) when a rich title is set.
- [ ] **Step 2: Write the failing tests** in `ChartRichTitleFailureTest` (a viewsheet with a chart holding a rich title, built like `AbstractVSExporterDynamicValueFailureTest` builds its chart):
  - `aFailingRunStillFailsThePlotOutsideExport`: run value `=noSuchThing.value` → `getData` (or the title evaluation path the existing test uses) throws `ScriptException`.
  - `aFailingRunIsClearedNotStale`: evaluate with a working value (`="in NORTH"`), then switch the run to a failing one and evaluate again → after the failure the run's `getRValue()` is null.
  - `aWorkingRunAfterAFailingOneIsEvaluated` (`updateAssembly` path): runs r1 failing, r2 `="ok"` → r2's runtime value is "ok" and the failure still propagates.
  - `failingAltTextIsClearedNotStale`: the rich title's alt text expression fails after a good evaluation → its runtime value is null and `RichTitleSpeech` falls back to the visible text.
  - `aFailingHiddenPlainTitleDoesNotFailARichTitleChart`: rich title set, plain `title` = `=noSuchThing.value` → no exception (skipped or tolerated per Step 1).
  - `AbstractVSExporterDynamicValueFailureTest.failingRichTitleRunIsSkippedInExport`: inside the export skip scope the chart is built, the warning is recorded and the run is "—"; `failingChartTitleStillFailsOutsideExport` unchanged.
  - `ChartRichTitleApplyTest.applyClearsTheCachedGraph`: `changeRichTitle` with a draft clears the chart's graph (verify `box.clearGraph(<absolute name>)`).
- [ ] **Step 3: Run** them. Expected: all new tests fail except `aFailingRunStillFailsThePlotOutsideExport`.
- [ ] **Step 4: Implement.**
  - Clearing, in one place: in `executeDynamicValues(String, List, Supplier)`, when `executeDynamicValue` throws, look up the named assembly (only then, so the success path costs nothing); if it is a `ChartVSAssembly` whose `getChartInfo().getRichTitle()` holds the failing value (identity match in `rt.getDynamicValues()`), call `setRValue(null)` on it; rethrow in every case. This covers `executeView` and `updateAssembly` without changing what either runs or skips.
  - `updateAssembly`'s title loop: evaluate every title value, remember the first `ScriptException` that `skipExportDynamicValueError` does not skip, rethrow it after the loop.
  - `changeRichTitle`: call `box.clearGraph(assembly.getAbsoluteName())` (when `box != null`) for every applied draft, not only the hide-legend case (keep that branch's call or fold it in).
  - Hidden plain title per Step 1.
- [ ] **Step 5: Run** the new class alone, `AbstractVSExporterDynamicValueFailureTest`, `ChartRichTitleApplyTest`, `ChartRichTitleCheckpointTest`, then `-Dtest='ChartRichTitle*Test,RichTitle*Test,TitleInfoTest,ChartAutoTitleTest,VSChartModelTitleLaneTest'`. Expected: all pass.
- [ ] **Step 6: Controller commits.**

### Task 6: F1 dialog note

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-checks.ts` (~308), the five catalogs
- Test: `rich-title-checks.spec.ts` (~209), `rich-title-title-pane.component.spec.ts` (~99)

**Interfaces:** none.

- [ ] **Step 1: Update the two specs**: the failing-expression note now ends with the new sentence, for example `expect(text).toBe("_#(js:This expression failed:) boom _#(js:Until it's fixed, the chart shows \"Failed to generate graph\" in the viewer and the composer. Exports skip it.)")` (match how `join` builds the note), and the same for the Title pane's Screen reader text note and for the message-less `_#(js:The expression failed.)` form.
- [ ] **Step 2: Run** both specs. Expected: fail.
- [ ] **Step 3: Implement** the second sentence in `rich-title-checks.ts` for both forms; add the key to the five catalogs (fr/ja/zh translated; keep "Failed to generate graph" as the product's existing translation of that message: find it with `git grep -n "Failed to generate graph" -- '*.properties'`).
- [ ] **Step 4: Run** both specs and `rich-title-run-pane.component.spec.ts`. Expected: pass.
- [ ] **Step 5: Controller commits.**

### Task 7: F3 right-align the composer strip for modern assemblies

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/objects/mini-toolbar/mini-toolbar.component.ts` (new input), `.html` (~28), `.scss`
- Modify: `web/projects/portal/src/app/composer/gui/vs/editor/editable-object-container.component.html` (~380)
- Test: `mini-toolbar.component.tl.spec.ts`, `mini-toolbar.component.spec.ts` (topY cases unchanged)

**Interfaces:**
- Produces: `@Input() alignEnd: boolean = false` on `MiniToolbar`; host class `mini-toolbar--align-end` when `alignEnd && toolbarModern && !anchorInTitleLane && !cornerKebab`.

- [ ] **Step 1: Write the failing TL tests**: "modern floating strip with alignEnd spans the bound width and its pill's right edge equals the host's"; "narrow card keeps the pill from the left edge" (bound width 120 < pill: pill left = host left); "classic strip with alignEnd is unchanged" (no host width, container min-width binding as today); "anchored and corner strips ignore alignEnd".
- [ ] **Step 2: Run** `mini-toolbar.component.tl.spec.ts`. Expected: new tests fail.
- [ ] **Step 3: Implement.** Host `[style.width.px]` also binds `width` when the align-end class applies; one scss rule under `:host-context(.viz-modern)` for `.mini-toolbar--align-end .mini-toolbar-container { margin-left: auto; }`; a card running past the visible canvas keeps today's clamp (`MiniToolbarService.getToolbarWidth`). `editable-object-container.component.html` passes `[alignEnd]="true"`. No other mount changes.
- [ ] **Step 4: Run** the TL spec, `mini-toolbar.component.spec.ts`, `mini-toolbar.component.source.spec.ts`. Expected: pass, `topY` cases unchanged.
- [ ] **Step 5: Controller commits.**

### Task 8: F6 dialog CSS

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-dialog.component.scss` (~76-78), `rich-title-cell-pane.component.scss`, `rich-title-groups.scss`
- Test: `rich-title-dialog.component.source.spec.ts`, `rich-title-groups.source.spec.ts`

**Interfaces:** none.

- [ ] **Step 1: Write the failing source guards** (the existing `*.source.spec.ts` pattern), one per rule: font-pane row `flex-wrap: wrap` with `> .col { width: auto; }`; padding grid one column under `@media (max-width: 799.98px)`; `.form-check-label { white-space: normal; }` in the groups; the formatting-pane popup `max-width: 100%`; classic-shell band spacing `:where(body:not(.viz-shell)) .rich-title-scope + .shell-form-row--field:has(> .form-floating) { margin-top: var(--inet-space-4); }`; `.rich-title-cell-pane { margin-top: 0.75rem; }`; modern plain labels above their box (`body.viz-shell` … `label.form-label { display: block; margin: 0 0 4px; font-size: 12px; font-weight: 500; line-height: 1.4; color: var(--inet-text-muted-color); }`).
- [ ] **Step 2: Run** the two source specs. Expected: fail.
- [ ] **Step 3: Implement** the rules, taken from `E:/Temp/rich-title-p2-fixwave-2026-12-17/verify/F6/tooling/css/` (`p1.css`, `p2c.css`, `p3.css`, `pn.css`), placed in the files above with Angular's encapsulation in mind (`::ng-deep` only where the F6 report uses it).
- [ ] **Step 4: Run** the two source specs and `rich-title-dialog.component.spec.ts`, `rich-title-cell-pane.component.spec.ts`. Expected: pass. (The live re-measure at six widths is in Task 9.)
- [ ] **Step 5: Controller commits.**

### Task 9: Whole-branch verification and live hand check (controller)

- [ ] **Step 1:** Core: the rich-title and plain-title sets from the spec §5, each changed class alone once; `ExporterDarkOptOutTest`, `CardTintExportTest`. Web: full portal `CI=true npx ng test portal --watch=false` (one known Windows CRLF failure in `file-format-pane.component.source.spec.ts`); TL: mini-toolbar, run pane, dialog TL specs by `--include`; `npx eslint` on the changed TS files.
- [ ] **Step 2:** Rebuild (`./mvnw -o install -pl core,utils/inetsoft-xml-formats,web,server -DskipTests` with the private repo flags, after deleting `web/target/generated-resources/ng`), restart :18380, confirm the classpath with `jcmd`.
- [ ] **Step 3:** Hand check per spec §5 (F1 fixtures `Rich Title P2/F1/`, F2 demo case and placement, F3 sweep, F4 RTB Fonts Chart3 at 376 and RT6 Close, F6 six widths), each beside a plain-title chart; then a final whole-branch review on the most capable model.
