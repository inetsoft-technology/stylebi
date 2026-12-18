# Legend symbols in the legend run's pane Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Rich Title dialog's pane for a legend run gets the legend's own Symbol Size (now) and Shape (after #84612),
previewed at once and written to every legend the title's legend draws from on OK, in the same undo step.

**Architecture:** The chart engine names the legends the title's legend draws from (its key frames, identified as a drawn
legend is) and lets a key swatch paint from an overriding `LegendSpec`. The rich-title web layer reports those legends
and their stored values in the preview, takes the author's edits in the preview request and in both OK paths, and
writes them to the legend descriptors. The portal holds the edits beside the draft, exactly as it holds "Hide legend".

**Tech Stack:** Java 21 (core), JUnit 5 + Spring test context, Angular 21 + Vitest.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-18-chart-rich-title-p2-legend-symbols-design.md` (read it first; it
builds on `2026-12-17-chart-rich-title-p2-legend-key-design.md`).

## Global Constraints

- Worktree `E:/StyleBI/git-worktree/rt-f-84623`, branch `feature-84623`. Always `git -C <wt> ...`; never `git stash`;
  never push. Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; pass messages with
  `git commit -F <file>` (PowerShell strips double quotes).
- A chart without a rich title, or a rich title without a legend run, changes in no byte: XML, client model JSON, export.
- Nothing is written unless the author changed it: no edit, no descriptor change (design §3).
- Symbol Size range 6 to 50 (`LegendDescriptor.setSymbolSize` and `LegendSpec.setSymbolSize` clamp to it).
- `LegendItem` with no override paints exactly as today (no drawn change anywhere).
- Code comments: one short clause, no issue/design/ticket references. No comments in Angular `.html` templates.
- New catalog keys go into all five catalogs: `core/src/main/resources/inetsoft/util/srinter.properties` and
  `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties`, following commit `5fe51d40e5`.
- Core tests: `.\mvnw.cmd -o -q test -pl core "-Dtest=<A>,<B>"` from the worktree; classes joined with commas; check
  `Tests run:` > 0 and `BUILD SUCCESS`. Every new or changed test class also runs alone. Tests that reach
  `ConfigurationContext` use the Spring context of the class they extend (root `CLAUDE.md`).
- Portal tests from `<wt>/web` (run `npm ci` there once first): `$env:CI='true'; npx ng test portal --include="<glob>"`;
  strip ANSI and read `Test Files` / `Tests`. Never the full TL suite. `npx ng lint portal` must show 0 errors.
- Known local failures that are not ours: `LegendAlignmentTest.centreLeavesEqualGapsWhenTheRowCannotCentreOnThePlot`,
  2 in `GanttSummaryRenderTest`.
- **Locked assertions.** Never change, delete or weaken an assertion in a test this plan names (each task's test list
  and the Review Focus). If one looks wrong, stop and report it with evidence; the controller rules on it.
- **Files shared with sibling branches.** Before editing `ColorLegendItem.java` or `ChartKeyTableTest.java`
  (#84612), `RichTitleDialogService.java`, `RichTitlePreviewModel.java`, `RichTitleDialogServiceTest.java` or
  `rich-title-dialog.component.ts` (#84613), `rich-title-draft.ts` (#84611, #84613) or `srinter.properties` (all
  three), read the sibling's committed change:
  `git -C <wt> diff origin/epic-74519...feature-<id> -- <path>`. Don't add a second version of something it added.

## Review Focus

1. **OK without touching the group.** Opening the dialog on a chart with a legend run and pressing OK leaves every
   legend descriptor as it was (Task 4: `okWithoutLegendEditsWritesNoLegend`).
2. **The legend run removed, or the title converted to plain, after an edit.** The edit is not written (Task 4:
   `editsAreIgnoredWithoutALegendRun`, `toPlainIgnoresLegendEdits`).
3. **A typed size out of range, blank or a fraction.** `number-stepper` clamps on blur (3 -> 6, 99 -> 50) and reverts a
   blank; the pane rounds a fraction (12.5 -> 13); a held value outside 6..50 (a stored 60) shows Legend Properties'
   range warning; the server still clamps (Task 6: `aTypedSizeIsClampedRoundedAndSent`, `aStoredSizeOutOfRangeWarns`;
   Task 2: `applyClampsTheSize`).
4. **Opened from Chart Properties.** Reopening the Rich Title dialog in the same Chart Properties session shows the
   pending size; Chart Properties' Cancel writes nothing because nothing is applied before its OK (Task 5:
   `pendingLegendEditsReachTheLauncherAgain`).
5. **No plot** (a failing plot, or none built yet). The preview still answers, without `legendSymbols`, and the pane
   leaves the group out (Task 3: `aFailingPlotGivesNoLegendSymbols`).

---

### Task 1: A key swatch can paint from an overriding spec

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/guide/legend/LegendItem.java` (field init ~67; `createSymbolRect` ~405-414)
- Modify: `core/src/main/java/inetsoft/graph/guide/legend/ColorLegendItem.java:81`,
  `SizeLegendItem.java:71`, `TextureLegendItem.java:60`
- Modify: `core/src/main/java/inetsoft/report/composition/graph/ChartKeyTable.java`
- Test: `core/src/test/java/inetsoft/report/composition/graph/ChartKeyTableTest.java`

**Interfaces:**
- Produces: `LegendItem.setKeySymbolSpec(LegendSpec spec)` (null for the frame's spec; also sets the item's symbol size
  from the spec); `protected LegendSpec LegendItem.getSymbolSpec()` (the override, else `frame.getLegendSpec()`).
- Produces: `public static ChartKeyTable ChartKeyTable.of(EGraph graph, int entryGap, Map<VisualFrame, LegendSpec> symbolSpecs)`
  (an identity map; a key frame found in it gives each of its row items that spec before the swatch is made);
  `of(graph, entryGap)` delegates with `Map.of()`. `static boolean isKeyFrame(EGraph, VisualFrame)` becomes
  package-private.

- [ ] **Step 1: Write the failing tests** in `ChartKeyTableTest`, using its `barAtSymbolSize(int)` and `firstSwatch`
  helpers:

```java
@Test
void anOverridingSpecSizesTheSwatchAsThatSizeWould() {
   EGraph graph = barAtSymbolSize(12);
   KeySwatch at15 = firstSwatch(barAtSymbolSize(15));
   VisualFrame frame = graph.getKeyFrames()[0];
   LegendSpec spec = frame.getLegendSpec().clone();
   spec.setSymbolSize(15);
   KeySwatch swatch = ChartKeyTable.of(graph, 0, identity(frame, spec)).entries().get(0).swatch();
   assertEquals(at15.height(11), swatch.height(11));
   assertEquals(at15.svg(at15.height(11)), swatch.svg(swatch.height(11)));
   assertEquals(12, frame.getLegendSpec().getSymbolSize());   // the plot's frame is untouched
}

@Test
void anOverridingSpecRoundsTheSwatch() {
   // a square-cornered bar given a spec copy with round corners
   assertEquals(firstSwatch(roundedBar()).svg(8), overridden.svg(8));
   assertFalse(frame.getLegendSpec().isSymbolRoundCorners());
}

@Test
void withoutOverridesTheTableIsAsBefore() {
   EGraph graph = barAtSymbolSize(12);
   assertEquals(ChartKeyTable.of(graph, 4), ChartKeyTable.of(graph, 4, Map.of()));
}
```

  `identity(frame, spec)` is a test helper returning an `IdentityHashMap` with that one entry. In the rounded test,
  `frame` is the key frame of a modern bar whose colour legend descriptor has round corners off, `overridden` its first
  swatch from `of(graph, 0, identity(frame, specWithRoundCorners))`, and `roundedBar()` builds the same bar through
  `chart(...)`/`generate(...)` with `setSymbolRoundCorners(true)` on the colour legend descriptor.

- [ ] **Step 2: Run and see them fail.** `.\mvnw.cmd -o -q test -pl core "-Dtest=ChartKeyTableTest"`. Expected: compile
  failure (no 3-argument `of`).

- [ ] **Step 3: Implement the hook and the overload.** The four spec reads that decide the symbol (`LegendItem`
  `createSymbolRect`, `ColorLegendItem:81`, `SizeLegendItem:71`, `TextureLegendItem:60`) read `getSymbolSpec()`;
  the constructor's other spec reads (text spec, padding) stay on the frame. `ChartKeyTable.of` calls
  `item.setKeySymbolSpec(spec)` before `new LegendKeySwatch(item)` when the frame has an entry.

- [ ] **Step 4: Run.** Same command, then `"-Dtest=Legend*Test,ChartKeyTableTest,RichTitlePainterTest"`. Expected: all
  pass except the known `LegendAlignmentTest` failure.

- [ ] **Step 5: Commit** `Feature #84623, L&F: a key swatch can paint from an overriding legend spec`.

### Task 2: The legends a title's legend draws from, and writing them

**Files:**
- Create: `core/src/main/java/inetsoft/report/composition/graph/ChartKeyLegends.java`
- Modify: `core/src/main/java/inetsoft/report/composition/region/LegendArea.java:79` (`isDimensionFrame` becomes
  `public static`, body unchanged)
- Create: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleLegendRef.java`,
  `RichTitleLegendSymbolEdits.java`, `RichTitleLegendSymbolsModel.java`, `RichTitleLegendSymbols.java`
- Test: `core/src/test/java/inetsoft/report/composition/graph/ChartKeyLegendsTest.java` (`ChartKeyTableTest`'s context
  annotations; reuse its graph builders by making the ones needed package-private static, no copies),
  `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleLegendSymbolsTest.java` (Spring context as
  `ChartPropertyDialogRichTitleTest`)

**Interfaces:**
- Consumes: `ChartKeyTable.isKeyFrame` (Task 1).
- Produces (report layer): `ChartKeyLegends.Ref(String type, String field, List<String> targets, boolean node, boolean dimension)`
  record; `ChartKeyLegends.Source(VisualFrame frame, Ref ref)` record;
  `public static List<Source> ChartKeyLegends.of(EGraph graph)`: the frames `ChartKeyTable.of` reads, same selection and
  order, each with the ref a drawn legend of it would have (`GTool.getFrameType(frame.getClass())`, `frame.getField()`,
  `GraphUtil.getTargetFields(frame, graph)`, `GraphUtil.isNodeAestheticFrame(frame, legend.getGraphElement())`,
  `LegendArea.isDimensionFrame(frame)`); empty for a null graph.
- Produces (web layer, Jackson beans with no-arg constructors, getters/setters, `@JsonIgnoreProperties(ignoreUnknown = true)`):
  - `RichTitleLegendRef { String type; String field; List<String> targets; boolean node; boolean dimension; }` with
    `equals`/`hashCode` on all five, `static RichTitleLegendRef of(ChartKeyLegends.Ref ref)`.
  - `RichTitleLegendSymbolEdits { List<RichTitleLegendRef> legends; Integer symbolSize; }` and `boolean isEmpty()`
    (no value set).
  - `RichTitleLegendSymbolsModel { List<RichTitleLegendRef> legends; int symbolSize; }`.
- Produces (`RichTitleLegendSymbols`, a final class of statics):
  - `static List<LegendDescriptor> descriptors(VSChartInfo cinfo, LegendsDescriptor legends, List<RichTitleLegendRef> refs)`:
    `GraphUtil.getLegendDescriptor(cinfo, legends, ref.field, ref.targets, ref.type, ref.node)` per ref, nulls skipped,
    de-duplicated by identity, in ref order.
  - `static RichTitleLegendSymbolsModel model(ChartVSAssemblyInfo info, List<ChartKeyLegends.Source> sources)`: the
    distinct refs that resolve against the design (stored) descriptor, as Legend Properties reads it; null when none;
    the first resolved descriptor's `getSymbolSize()` (first in key order).
  - `static List<LegendDescriptor> targets(VSChartInfo cinfo, LegendsDescriptor legends, List<RichTitleLegendRef> refs)`:
    `descriptors(...)` followed by `GraphUtil.getLegendDescriptors(cinfo, legends, ChartArea.COLOR_LEGEND)` (owner Q3:
    the colour legends and a legend colour is merged into; this also covers a network's node and edge colour legends),
    de-duplicated by identity.
  - `static Map<VisualFrame, LegendSpec> previewSpecs(List<ChartKeyLegends.Source> sources, RichTitleLegendSymbolEdits edits)`:
    an `IdentityHashMap`; for each source whose ref is in `edits.legends`, a clone of its frame's spec with each edited
    value set; empty for null or empty edits.
  - `static void apply(ChartVSAssemblyInfo info, RichTitleLegendSymbolEdits edits)`: no-op for null or empty edits or a
    null `VSChartInfo`; otherwise each edited value to every descriptor from `targets(...)` of the design
    descriptor, then of the runtime descriptor when there is one. Nothing else on a descriptor changes.

- [ ] **Step 1: Write the failing tests.**
  `ChartKeyLegendsTest` (graphs built as in `ChartKeyTableTest`):
  - `aColourLegendIsNamedAsItsDrawnLegend`: one source, `ref.type() == "Color"`, `ref.field()` the colour field,
    `ref.dimension()` true, `ref.node()` false; and equal to the values a `LegendArea` of the same graph reports.
  - `aColourMergedIntoAShapeIsTheShapeLegend` and `...IntoALineIsTheLineLegend`: one source, type `"Shape"` / `"Line"`.
  - `aMultiStyleChartGivesEachMeasuresLegend`: one source per measure colour legend, targets = that measure.
  - `anAuthorHiddenColourLegendIsStillNamed`; `sizeAndGradientLegendsAreNot`; `aNullGraphHasNone`.
  - `theOrderIsTheKeysOrder`: `of(graph)` frames equal `graph.getKeyFrames()` filtered by `isKeyFrame`.

  `RichTitleLegendSymbolsTest`:
  - `theChartsColourLegendResolves`, `eachMeasuresColourLegendResolves` (multi-aesthetic: the measure's own
    descriptor), `aNetworksNodeColourLegendResolves`, `anUnknownRefIsSkipped`, `twoRefsOfOneDescriptorGiveItOnce`.
  - `theModelShowsTheFirstLegendsStoredSize`: descriptor size 15 → `model(...).getSymbolSize() == 15`; no resolving
    source → `null`.
  - `theFirstLegendIsTheKeysFirst`: multi-style, measure A's colour legend 10 and B's 20, A first in the key → 10.
  - `theModelReadsTheStoredValueNotTheRuntimeOne`: design 12, runtime descriptor 20 → 12.
  - `applyWritesTheColourLegendUnderAMergedShape`: colour and shape on one field, 15 → the shape descriptor and the
    colour descriptor both 15.
  - `applyWritesANetworksNodeAndEdgeColourLegends`: node and edge colour on one field → both 15.
  - `applyLeavesOtherLegends`: a size legend and a shape legend on another field keep their sizes.
  - `applyChangesOnlyTheSize`: a clone of the colour descriptor with `setSymbolSize(15)` `equals` the written one; the
    `LegendsDescriptor` `equals` its clone; `isVisible`, `isUserVisible`, `isMaxModeVisible` unchanged on a hidden
    legend.
  - `previewSpecsCopyOnlyEditedLegends`: the map holds clones (not the frame's spec) at the edited size, only for refs in
    the edits; the frames' specs keep their size.
  - `applyWritesTheSizeToEveryLegend`: two refs, `symbolSize = 20` → both descriptors 20, design and runtime.
  - `applyWithoutAValueWritesNothing`: `edits.symbolSize == null` → the chart's XML (`writeXML` to a string) is equal
    before and after; same for `null` edits.
  - `applyClampsTheSize`: 99 → 50.

- [ ] **Step 2: Run and see them fail.**
  `.\mvnw.cmd -o -q test -pl core "-Dtest=ChartKeyLegendsTest,RichTitleLegendSymbolsTest"`. Expected: compile failure.

- [ ] **Step 3: Implement** the classes and signatures above. `ChartKeyLegends.of` creates each frame's `Legend` with
  `Legend.createLegend(frame, graph)` only to read its graph element.

- [ ] **Step 4: Run** the same command, then each class alone, then `"-Dtest=ChartKeyTableTest,LegendFormatDialogModelTest"`.
  Expected: PASS.

- [ ] **Step 5: Commit** `Feature #84623, L&F: name the legends a title's legend draws from, and write their symbol size`.

### Task 3: The preview reports the legends and shows edits

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitlePreviewRequest.java` (add
  `RichTitleLegendSymbolEdits legendSymbols`, null for none)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitlePreviewModel.java` (add
  `RichTitleLegendSymbolsModel legendSymbols`, `@JsonInclude(NON_NULL)`)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDialogService.java` (`preview0` ~225-229,
  `keyTable` ~386)
- Test: `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleDialogServiceTest.java`

**Interfaces:**
- Consumes: `ChartKeyLegends.of`, `RichTitleLegendSymbols.model` / `previewSpecs`, `ChartKeyTable.of(graph, gap, specs)`.
- Produces: the preview JSON field `legendSymbols` (`{legends: [{type, field, targets, node, dimension}], symbolSize}`)
  only when the draft has a legend run and some legend resolves; the request field `legendSymbols`
  (`{legends, symbolSize?}`).

- [ ] **Step 1: Write the failing tests** next to `aKeyPreviewsTheFreshLegendEntries` (same fixture and `preview(...)`
  helper; add a request variant that sets `legendSymbols`):
  - `aKeyPreviewNamesItsLegendsAndTheirSize`: `model.getLegendSymbols().getLegends()` has the chart's colour legend
    ref; `getSymbolSize()` equals the colour descriptor's.
  - `anEditedSizePreviewsAtOnce`: with `symbolSize = 20`, the first key entry's `swatch().height(11)` equals
    `Math.round(11 * 20 / 12f)` (the swatch's own height; the layout clamps it later), and the colour descriptor and
    the plot's frame still hold the old size, and `box.getVGraphPair(...)` is the same instance before and after
    (`assertSame`).
  - `theOfferJudgesTheKeyAtThePendingSize`: with the colour legend shown and a width override where the key is whole at
    12 but gives way at 50, `getLegendOffer()` is true with no edit and false with `symbolSize = 50`.
  - `aTitleWithoutAKeyHasNoLegendSymbols`: `getLegendSymbols()` null and the JSON (`MAPPER.writeValueAsString`) has no
    `legendSymbols`.
  - `aFailingPlotGivesNoLegendSymbols`: reuse `aFailingPlotGivesNoSeriesButThePreviewAnswers`' setup with a key run:
    the preview answers, `getLegendSymbols()` null.
  - `theTitleHeightDoesNotFollowTheSize`: lane height equal at sizes 6, 12 and 50.

- [ ] **Step 2: Run and see them fail.** `"-Dtest=RichTitleDialogServiceTest"`. Expected: compile failure.

- [ ] **Step 3: Implement.** In `preview0`, when `rich.hasKey()`: sources = `ChartKeyLegends.of(graph)`; model =
  `RichTitleLegendSymbols.model(info, sources)`; keys built with `previewSpecs(sources, request.getLegendSymbols())`;
  `model.setLegendSymbols(...)`. `keyTable` takes the spec map; its catch stays.

- [ ] **Step 4: Run** `"-Dtest=RichTitleDialogServiceTest,RichTitleKeyFitTest,RichTitleResolverKeyTest"`. Expected: PASS.

- [ ] **Step 5: Commit** `Feature #84623, L&F: the rich title preview names the legend's legends and shows symbol edits`.

### Task 4: Both OK paths write the edits

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/vs/objects/event/ChangeRichTitleEvent.java` (add
  `RichTitleLegendSymbolEdits legendSymbols`)
- Modify: `core/src/main/java/inetsoft/web/composer/model/vs/TitlePropPaneModel.java` (add
  `RichTitleLegendSymbolEdits legendSymbols`, `@JsonInclude(NON_NULL)` on its getter)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/objects/controller/ComposerObjectService.java:759-761`
- Modify: `core/src/main/java/inetsoft/web/composer/vs/dialog/ChartPropertyDialogService.java:112-118`
- Test: `ChartRichTitleApplyTest`, `ChartPropertyDialogRichTitleTest`, `ChartRichTitleCheckpointTest`

**Interfaces:**
- Consumes: `RichTitleLegendSymbols.apply` (Task 2).
- Produces: the event and pane-model field `legendSymbols` the portal sends (Task 5).

- [ ] **Step 1: Write the failing tests.**
  `ChartRichTitleApplyTest` (extend its `apply(draft, toPlain, hideColorLegend)` helper with an edits argument; a key
  draft built like the existing ones with a `key` run):
  - `legendEditsReachTheColourLegend`: size 20 → `info().getChartDescriptor()` colour legend 20, and runtime descriptor
    20 when present.
  - `okWithoutLegendEditsWritesNoLegend`: the legends descriptor's XML is equal before and after an apply with no edits.
  - `editsAreIgnoredWithoutALegendRun`: a draft with no key run and size 20 → colour legend keeps its size.
  - `toPlainIgnoresLegendEdits`.
  - `theReplotDrawsTheNewSize`: after an apply whose only change is the legend edit, `box()` holds a new pair whose key
    swatch size is 20.
  - `aHiddenLegendStaysHidden`: after the edit, `isVisible()` false, `isUserVisible()` / `isMaxModeVisible()` unchanged,
    and `legendTypes(areas())` has no colour legend.
  - `anUnmarkedChartIgnoresLegendEdits`: `VizMark` unset → the colour legend keeps its size.
  `ChartPropertyDialogRichTitleTest`:
  - `pendingLegendEditsAreWrittenOnOk`: `applyRichTitle` with `m.setLegendSymbols(size 20)` writes 20.
  - `noPendingEditsLeaveTheLegendOnOk`.
  - `aPlainChartSendsNoLegendSymbols`: as `aPlainChartSendsNoRichFields`, the pane model JSON has no `legendSymbols`.
  - `aFullOkKeepsPerMeasureWrites`: only if a test in this package already drives `setChartPropertyModel`
    (e.g. `ChartPropertyDialogTooltipStyleTest`): a multi-style chart's per-measure colour legends hold 20 after the
    full OK. Otherwise skip it and say so in the task report.
  `ChartRichTitleCheckpointTest`:
  - `undoRestoresTheLegendSymbolSize`: checkpoint, apply with size 20, checkpoint, `rvs.undo(...)` → the old size;
    `rvs.redo(...)` → 20.

- [ ] **Step 2: Run and see them fail.**
  `"-Dtest=ChartRichTitleApplyTest,ChartPropertyDialogRichTitleTest,ChartRichTitleCheckpointTest"`.

- [ ] **Step 3: Implement.** In both paths, inside the branch that stores a draft, after `hideColorLegends`:
  `if(info.getRichTitle().hasKey()) RichTitleLegendSymbols.apply(info, <edits>);`.

- [ ] **Step 4: Run** the same three, each alone, then `"-Dtest=VSChartLegendsHideColorLegendsTest,ChartRichTitleKeyHeightTest"`.
  Expected: PASS.

- [ ] **Step 5: Commit** `Feature #84623, L&F: the rich title OK writes the legend's symbol edits`.

### Task 5: The portal holds the edits as it holds "Hide legend"

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts`
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-dialog.component.ts` (+ `.html` binding
  only)
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-launcher.ts`
- Modify: `web/projects/portal/src/app/vsobjects/event/change-rich-title-event.ts`
- Modify: `web/projects/portal/src/app/vsobjects/model/title-prop-pane-model.ts`
- Modify: `web/projects/portal/src/app/vsobjects/dialog/graph/chart-general-pane.component.ts`
- Test: `rich-title-dialog.component.spec.ts`, `rich-title-launcher.spec.ts`, `chart-general-pane.component.spec.ts`

**Interfaces:**
- Consumes: the JSON of Tasks 3 and 4.
- Produces (in `rich-title-draft.ts`):
  - `RichTitleLegendRef { type: string; field: string | null; targets: string[]; node: boolean; dimension: boolean }`
  - `RichTitleLegendSymbols { legends: RichTitleLegendRef[]; symbolSize: number }`
  - `RichTitleLegendSymbolEdits { legends: RichTitleLegendRef[]; symbolSize?: number }`
  - `RichTitlePreviewRequest.legendSymbols?: RichTitleLegendSymbolEdits`; `RichTitlePreviewModel.legendSymbols?: RichTitleLegendSymbols`;
    `RichTitlePreviewOverrides` also omits `"legendSymbols"`.
- Produces (dialog): `@Input() legendSymbols: RichTitleLegendSymbolEdits | null = null`;
  `setLegendSymbols(edits: RichTitleLegendSymbolEdits | null): void` (stores, then `edited()`); the preview request
  carries `legendSymbols` when non-null; `RichTitleDialogResult.legendSymbols?` set on OK when non-null and the draft
  has a key run (`hasKey`).
- Produces (dialog, owner PQ4 "Block OK"): `get okBlocked(): boolean`: the draft has a key run, `preview?.legendSymbols`
  exists, and the shown size (`legendSymbols?.symbolSize ?? preview.legendSymbols.symbolSize`) is outside 6..50. Both
  OK buttons in the footer get `[disabled]="okBlocked"`; `ok()` emits nothing while it is true, checked again inside the
  callback that waits for a pending preview. While it is true a `rich-title-preview-note` shows
  `_#(js:viewer.viewsheet.chart.legend.symbolSize.rangeWarning)`. Convert to plain is not blocked.
- Produces: `RichTitleLauncherArgs.legendSymbols?`; `ChangeRichTitleEvent` 5th constructor parameter
  `legendSymbols: RichTitleLegendSymbolEdits | null = null`; `TitlePropPaneModel.legendSymbols?`.

- [ ] **Step 1: Write the failing tests.**
  - Dialog: `previewRequestCarriesLegendEdits` (after `setLegendSymbols({legends: [ref], symbolSize: 20})` the next
    POST body has them); `okCarriesLegendEdits`; `okWithoutEditsHasNoLegendSymbols` (`"legendSymbols" in result` is
    false); `hostSeededEditsArePreviewed` (input set before `ngOnInit` → first request has them);
    `okWithoutAKeyRunHasNoLegendSymbols` (edit, delete the key run, OK → no `legendSymbols`); `cancelSendsNoLegendEdits`
    (`cancel()` emits `onCancel` only); `theHideLegendUndoKeepsTheLegendEdit` and `aLegendEditKeepsTheHideLegend`
    (the two pending settings are independent); `aStoredSizeOutOfRangeBlocksOk` (preview `legendSymbols.symbolSize`
    60: both OK buttons disabled, `ok()` emits nothing, the range note shows); `aValidEditUnblocksOk`
    (`setLegendSymbols` with 50 → enabled, OK emits); `okPressedBeforeThePreviewStaysBlocked` (OK before the first
    answer, the answer carries 60 → nothing emitted); `withoutAKeyRunNothingBlocks`; `convertToPlainIsNotBlocked`.
  - Launcher: `argsLegendSymbolsSeedTheDialog`; `sendRichTitleSendsLegendSymbols` (event JSON has them; `null` when
    the result has none).
  - Chart General pane: `aResultsLegendEditsArePending` (`tp.legendSymbols` set); `pendingLegendEditsReachTheLauncherAgain`
    (the next `openRichTitle` args carry them); `toPlainDropsPendingLegendEdits`; `reopenedOkKeepsThePendingEdit`
    (the second dialog's OK with no further edit hands the pending edit back unchanged).
- [ ] **Step 2: Run and see them fail.** From `<wt>/web`:
  `$env:CI='true'; npx ng test portal --include="**/vsobjects/dialog/rich-title/*.spec.ts" --include="**/vsobjects/dialog/graph/chart-general-pane.component.spec.ts"`.
- [ ] **Step 3: Implement** the interfaces above; the dialog's `.html` passes `[legendSymbols]="preview?.legendSymbols"`,
  `[symbolEdits]="legendSymbols"` and `(symbolEditsChange)="setLegendSymbols($event)"` to `rich-title-run-pane` (the
  pane's inputs come in Task 6; add them there first if the compiler needs them, as plain inputs/outputs).
- [ ] **Step 4: Run** the same command. Expected: all files pass.
- [ ] **Step 5: Commit** `Feature #84623, L&F: the rich title dialog carries legend symbol edits to both OK paths`.

### Task 6: The "Legend symbols" group in the legend run's pane

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-run-pane.component.ts`, `.html`
  (between the Content group's end ~246 and the Colour group ~355; legend run only), `.scss` if spacing needs it
- Modify: the five catalogs (two new keys)
- Test: `rich-title-run-pane.component.spec.ts`

**Interfaces:**
- Consumes: Task 5's types and bindings.
- Produces: `@Input() legendSymbols: RichTitleLegendSymbols | null = null`;
  `@Input() symbolEdits: RichTitleLegendSymbolEdits | null = null`;
  `@Output() symbolEditsChange = new EventEmitter<RichTitleLegendSymbolEdits>()`;
  `get showsLegendSymbols(): boolean` (`isKey && !keyEmpty && legendSymbols?.legends.length > 0`);
  `get shownSymbolSize(): number` (the edit, else the stored size); `setSymbolSize(value: number): void` (ignores a
  non-finite value, rounds to an integer, emits; a value equal to the stored size emits the edit without `symbolSize`,
  or `null` when nothing else is edited: owner PQ7, ending on the shown value is no edit); `get symbolSizeOutOfRange(): boolean` (`shownSymbolSize` outside
  6..50, which only a stored value can be, since the stepper clamps what is typed).

Exact copy: heading `_#(js:Legend symbols)`; stepper label `_#(js:Symbol Size)` (existing key); range warning
`_#(js:viewer.viewsheet.chart.legend.symbolSize.rangeWarning)` (existing); note
`_#(js:These are the chart legend's own settings, so they change the chart's legend too.)`. The group uses the pane's
`rich-title-group` / `rich-title-group-heading` markup with `role="group"` and `aria-labelledby`; the stepper is
`<number-stepper id="rich-title-symbol-size" [min]="6" [max]="50">` bound with `[ngModel]`/`(ngModelChange)` and
`[ngModelOptions]="{standalone: true}"` (import `FormsModule`, `NumberStepperComponent`); the note uses `rich-title-why small`.

- [ ] **Step 1: Write the failing tests.**
  - `theGroupShowsForALegendRunWithLegends` (heading, stepper at the stored 12, the note).
  - `theGroupIsLeftOutWithoutLegends` (`legendSymbols` null; and `keyEmpty` true) and `...ForOtherRuns` (text run).
  - `aSizeChangeEmitsTheEditWithItsLegends` (`setSymbolSize(20)` → `{legends: stored.legends, symbolSize: 20}`).
  - `theFieldShowsThePendingEdit` (`symbolEdits.symbolSize = 20` → `shownSymbolSize` 20; selecting another run and
    back keeps it, since the edits live in the dialog).
  - `aTypedSizeIsClampedRoundedAndSent` (type into the stepper's input and blur: "3" sends 6, "99" sends 50, "12.5"
    sends 13, "" sends nothing and the field keeps its value).
  - `aStoredSizeOutOfRangeWarns` (stored 60: the field shows 60 with the range warning, nothing is emitted; editing to
    a valid size removes the warning).
  - `anEditBackToTheStoredValueIsNoEdit` (stored 10: set 15, then 10 → the last emit is `null`; with a pending Shape
    edit too (Task 7), the emit keeps the Shape and has no `symbolSize`).
  - `theGroupSitsBetweenContentAndColour` (the pane's group headings in DOM order: Content, Legend symbols, Colour,
    Place in title).
  - `theFieldsHaveAccessibleNames` (the stepper's input is labelled "Symbol Size" through `<label for>`; the group has
    `role="group"` and `aria-labelledby` on its heading).
- [ ] **Step 2: Run and see them fail.**
  `$env:CI='true'; npx ng test portal --include="**/vsobjects/dialog/rich-title/rich-title-run-pane.component.spec.ts"`.
- [ ] **Step 3: Implement** the inputs, getters and template; add the two new keys to the five catalogs.
- [ ] **Step 4: Run** `--include="**/vsobjects/dialog/rich-title/*.spec.ts"` and `--include="**/vsobjects/objects/title/*.spec.ts"`,
  then `npx ng lint portal`. Expected: all pass; 0 lint errors.
- [ ] **Step 5: Commit** `Feature #84623, L&F: the legend run's pane sets the legend's Symbol Size`.

### Task 7 (after #84612 merges into epic-74519): Shape

Do this only when `rt-f-84612` reports its merge. First `git -C <wt> fetch origin epic-74519` and
`git -C <wt> rebase origin/epic-74519`; resolve conflicts keeping both sides' intent; rerun Tasks 1-6's test commands.

**Files:**
- Modify: wherever #84612 reads `getLegendSpec().isSymbolDot()` in `inetsoft.graph.guide.legend` (read through
  `getSymbolSpec()` instead, as Task 1 did for round corners)
- Modify: `RichTitleLegendSymbolEdits` (+ `Boolean symbolRoundCorners`, `Boolean symbolDot`; `isEmpty` counts them),
  `RichTitleLegendSymbolsModel` (+ `boolean symbolRoundCorners, symbolDot, shapeVisible, dotVisible`),
  `RichTitleLegendSymbols` (`model`, `previewSpecs`, `apply`)
- Modify: `rich-title-draft.ts` (same fields), `rich-title-run-pane.component.ts/.html`
- Test: `ChartKeyTableTest`, `RichTitleLegendSymbolsTest`, `RichTitleDialogServiceTest`, `ChartRichTitleApplyTest`,
  `rich-title-run-pane.component.spec.ts`

**Interfaces:**
- Consumes (#84612, final names): `LegendFormatDialogModel.isSymbolShapeVisible(String aestheticType, boolean dimension, VizContext ctx)`,
  `isSymbolDotVisible(...)`; `LegendDescriptor`/`LegendSpec` `isSymbolDot()`/`setSymbolDot(boolean)`; TS
  `graph/dialog/legend-symbol-shape.ts`: `LegendSymbolShape`, `getLegendSymbolShape(model)`,
  `setLegendSymbolShape(model, shape)`, `legendSymbolShapeOptions(dotVisible)` (they take any object with
  `symbolRoundCorners`, `symbolDot`, `symbolDotVisible`).
- Rules (design §4.5): a legend offers Shape / Dot by those helpers on its ref's `type` and `dimension` and the chart's
  `VizContext`; the model's `shapeVisible` / `dotVisible` are true when any legend offers them, and its shape values
  are the first offering legend's. Apply writes `symbolRoundCorners` (when set) only to legends offering Shape and
  `symbolDot` (when set) only to legends offering Dot. The select maps as #84612's: Square = both false; Rounded = round
  true, dot false; Dot = dot true, round left unset.

- [ ] **Step 1: Write the failing tests.**
  - `ChartKeyTableTest.anOverridingSpecDrawsADot` (the SVG equals a Dot legend's swatch);
    `dotLeavesLinesMarkersAndTheMilestoneDiamond` (with Dot on: a line swatch, a shape marker and a Gantt milestone
    swatch paint the same images as with it off).
  - `RichTitleLegendSymbolsTest`: `dotGoesOnlyToLegendsOfferingIt` (a colour and a texture legend: Dot → colour
    `symbolDot` true, texture unchanged); `roundedGoesToLegendsOfferingShape`; `theModelOffersShapeAndDot`;
    `aClassicChartOffersNoShape`.
  - `RichTitleDialogServiceTest.anEditedShapePreviewsAtOnce`; `ChartRichTitleApplyTest.legendShapeEditsAreWritten`;
    `ChartRichTitleCheckpointTest.undoRestoresTheLegendShape`.
  - Run pane: `theShapeSelectFollowsTheOffers` (none / Square-Rounded / with Dot); `aShapeChangeEmitsItsFields`
    (Dot → `{symbolDot: true}` without `symbolRoundCorners`); `theShapeShowsThePendingEdit`.
- [ ] **Step 2: Run and see them fail** (core: the five classes; portal: the run pane spec).
- [ ] **Step 3: Implement** the fields, offers, preview, apply and the select (label `_#(js:Shape)` as #84612's, placed
  after Symbol Size in the group, `id="rich-title-symbol-shape"`).
- [ ] **Step 4: Run** every class listed in Tasks 1-7 together and each new one alone; the two portal includes; lint.
- [ ] **Step 5: Commit** `Feature #84623, L&F: the legend run's pane sets the legend's Shape`.

### Task 8: Whole-branch check

- [ ] **Step 1:** Core: the legend run's classes (`ChartKeyTableTest, RichTitleKeyLayoutTest, RichTitleDialogServiceTest,
  RichTitleKeyDraftTest, LegendKeyFramesTest, RichTitlePainterTest, RichTitleKeyFitTest, RichTitleResolverKeyTest,
  ChartRichTitleKeyHeightTest, RichTitleLayoutTest`), plus `ChartKeyLegendsTest, RichTitleLegendSymbolsTest,
  ChartRichTitleApplyTest, ChartPropertyDialogRichTitleTest, ChartRichTitleCheckpointTest,
  VSChartLegendsHideColorLegendsTest, LegendFormatDialogModelTest` and `Legend*Test`. Expected: only the known failures.
- [ ] **Step 2:** Portal: the rich-title and title includes; `chart-general-pane` spec; then the full portal project
  (`npx ng test portal`, not TL); `npx ng lint portal`.
- [ ] **Step 3:** The plain-title byte checks the legend run used (its `ChartRichTitleCheckpointTest` / export byte
  tests) stay green; record the commands and counts in `E:/Temp/rich-title-p2-followups-2026-12-18/notes-84623.md`.

After the plan: the live check of design §6 on the private server (ports 18397/18398, cluster port 5741), then the PR
on the owner's go-ahead.
