# Chart Rich Title, Slice 2 (Editor Dialog) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Authors build, preview and switch rich titles in a composer dialog, from three entry points and the chart property dialog, after the slice 1 layout fixes.

**Architecture:** Server first: the layout fixes (spans, box hug, ellipsis, font scale), a run ID high-water mark, and a JSON draft model that converts to and from `RichTitle`. A REST pair opens the draft and previews it on a copy of the chart; a STOMP event applies it as one undo step. The browser holds the draft in a standalone dialog (pure edit operations plus three panes), opened from the menu, a double-click and the property dialog. Last, rich-title charts drop the resident kebab in the viewer.

**Tech Stack:** Java 21 (core), JUnit 5 with Spring test context, Jackson; Angular 21 standalone components, RxJS, Vitest.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-s2-dialog-design.md` (the slice 2 design; section numbers below refer to it). It builds on `docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md`. Implementers read both.

## Global Constraints

- Work only in `E:/StyleBI/git-worktree/feature-83691` (community repo, branch `feature-83691`). No push, no PR, no Redmine or GitHub posts.
- Implementers never run `git add`, `git commit` or `git stash`. The controller commits each task after its review. Commit messages start with `Feature #83691, ` and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Use separate `git -C <path>` commands, never `&&`.
- The gate is the chart's own mark: on the server `VizContext.of(info).modern`; in the browser `model.vizModern`. Never the org gate, never the `.viz-shell` body class.
- A chart without a rich title changes in no byte: XML, model JSON, exports. The fill flag and the high-water mark are written only inside `<richTitle>`.
- New fields on shared models (`TitlePropPaneModel`) are `@JsonInclude(NON_NULL)`, so other hosts' JSON is unchanged.
- No comments in `.html` templates. Code comments are short clauses. No ticket, design-doc or mockup references in code comments.
- Every new Java test class has `@Tag("core")`. A class that reaches `Common`, `SreeEnv`, `VizContext` density or formats uses the Spring header of `ChartRichTitleInfoTest`. Run each new class on its own.
- Layout tests use `FakeTextMeasurer`: width = chars × size / 2, height = size + 4, ascent = size. `F10` is 5 px per char, height 14, ascent 10; `F20` is 10 px per char, height 24, ascent 20.
- Commands, from the worktree root:
  - Core: `./mvnw -o test -pl core -Dtest=<Class>`.
  - xml-formats needs this branch's core in the private repo: `./mvnw -o install -pl core -DskipTests -Dmaven.repo.local=E:/StyleBI/git-worktree/_scratch/83691/m2 -Dmaven.repo.local.tail=E:/StyleBI`, then `./mvnw -o test -pl utils/inetsoft-xml-formats -Dtest=<Class>` with the same two flags.
  - Web, from `web/`: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`. TL specs: `npx ng run portal:test-tl --include="**/<file>.tl.spec.ts"`.
  - Never `npx vitest` directly. Never run the full TL suite. Never install into `E:/StyleBI`. Never run two Maven builds in the worktree at once.
- New UI strings use `_#(js:<English text>)`. Specs compare against the macro text as written.
- The dialog caps (D15): 6 rows, 4 columns, 12 runs per cell. The preview waits 400 ms after the last edit.

## Review Focus

1. **Out-of-order preview responses** while the author types fast: only the newest request's response is drawn (Task 7 test `drawsOnlyTheNewestPreview`).
2. **A run expression that fails or evaluates to null** in the preview: the preview shows the run's "when empty" text, and the request never fails (Task 4 test `aFailingExpressionShowsItsNullText`).
3. **A malformed draft** from a stale or crafted client (null lists, negative spans, cells outside the grid, unknown run type): conversion never throws; unknown runs are dropped and spans are clamped (Task 3 test `aMalformedDraftConvertsWithoutError`).
4. **The chart is renamed, deleted or switched to classic** while the dialog is open: OK and preview do nothing harmful, with no exception and no change (Task 5 tests `aMissingChartIsIgnored` and `anUnmarkedChartIsRefused`; Task 4 test `aMissingChartHasNoPreview`).
5. **Cancelling the nested dialog** opened from the property dialog leaves the property dialog's draft untouched, because the dialog edits a deep copy (Task 10 test `cancellingTheNestedDialogKeepsTheDraft`).

---

## Order

Tasks 1 → 2 → 3 (model and layout) → 4 → 5 (server endpoints) → 6 → 7 → 8 (browser dialog) → 9 (entry points) → 10 (property dialog) → 11 (kebab) → 12 (verification).

### Task 1: Text-fit fixes (M2, C7, C6)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleLayout.java` (column sizing loop, `colX`/item width, `ellipsize`)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolver.java` (`content(...)`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleLayoutTest.java` (existing helpers `col`, `row`, `cell`, `run`, `text`, `layout`, `at`)
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolverScaleTest.java` (Spring header of `ChartRichTitleInfoTest`)

**Interfaces:**
- Consumes: slice 1 classes as they are.
- Produces: no new API. Behaviour per §6.1 and C6/C7:
  - Spanning cells are taken after single-column cells, in increasing `colSpan`.
  - A span that includes a FILL column needs nothing.
  - Otherwise the last AUTO column in the span grows by the shortfall, `content width − (spanned widths + gaps between visible spanned columns)`, and becomes visible.
  - The hide-when-narrow `need` includes the spanning growth.
  - A cell's `x` is the left edge of its first visible spanned column. Its width runs to the right edge of its last visible spanned column.
  - `ellipsize` trims trailing whitespace from the kept prefix before appending "…".
  - An explicit run font is scaled by `titleFormat.getRScaleFont()`, using `font.deriveFont(size × scale)`. Skip the scaling when the format is null or the scale is 1.

- [ ] **Step 1: Write the failing tests** in `RichTitleLayoutTest`:
  - `aSpanOverAutoColumnsGrowsTheLastOne`:
    - columns AUTO START, AUTO START, FILL START; two auto rows (`row(0, BASELINE)` twice);
    - `text(0, 0, "x".repeat(20), F10).setColSpan(2)`; `text(1, 0, "AB", F10)`; `text(1, 1, "CD", F10)`;
    - at `layout(400)`: `columnWidths` is `{10, 74, 284}`; `at(rt, 0, 0)` has x 0 and width 100; its run text is still 20 × "x" (not ellipsized).
  - `aSpanAloneMakesItsLastAutoColumnVisible`:
    - columns AUTO, AUTO, FILL; one row; `text(0, 0, "Revenue", F10).setColSpan(2)`;
    - at `layout(400)`: `columnWidths` is `{0, 35, 349}`; the cell has x 0 and width 35; its run text is `"Revenue"`.
  - `aSpanEndingOnAnEmptyColumnHasNoTrailingGap`:
    - columns FILL START, AUTO END; one row; `text(0, 0, "Revenue", F10).setColSpan(2)`;
    - at `layout(400)` the cell has x 0 and width 400. Today it is 416.
  - `hideWhenNarrowCountsSpanningCells`:
    - columns AUTO, AUTO, AUTO; two rows; `text(0, 0, "AAAA", F10)`; `text(0, 1, "BBBB", F10)`;
    - `text(1, 1, "C".repeat(16), F10)` with `setColSpan(2)` and `setHideWhenNarrow(true)`;
    - at `layout(60)`: `at(rt, 1, 1)` is null and `columnWidths` is `{20, 20, 0}`.
  - `theEllipsisNeverFollowsASpace`:
    - one FILL START column, one row, `text(0, 0, "West Region", F10)`;
    - at `layout(32)` the run text is `"West\u2026"`.
  - In `RichTitleResolverScaleTest`, `anExplicitRunFontScalesWithTheLayout`:
    - a one-cell rich title whose `TextRun` has font `new StyleFont("Dialog", Font.PLAIN, 20)`;
    - a `VSCompositeFormat` with `setRScaleFont(0.5f)`;
    - `RichTitleResolver.resolve(rt, fmt, null, 400, 0, 0, new FakeTextMeasurer())`;
    - the resolved run's height is 14 (size 10 + 4).
  - In the same class, `anUnscaledFormatKeepsTheRunFont`: the same setup with scale 1 gives height 24.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleLayoutTest,RichTitleResolverScaleTest"`. Expected: the five new layout tests and `anExplicitRunFontScalesWithTheLayout` fail.
- [ ] **Step 3: Implement** per Interfaces. AUTO columns never shrink (D5). Keep the single-column sizing as it is.
- [ ] **Step 4: Run, expect PASS.** Run the same two classes, then `RichTitlePainterTest`, `RichTitleTextTest`, `ChartRichTitleResolveTest`, `RichTitleExportTest` and `VsToReportConverterRichTitleTest`. All pass, including every existing layout test unchanged.
- [ ] **Step 5: Commit** (controller): `Feature #83691, size spanned auto columns, trim before the ellipsis, scale explicit run fonts`.

### Task 2: Cell boxes hug their text; "Fill the cell" (O6)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/CellBox.java` (fill flag: field, accessors, clone, equals, hashCode)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitle.java` (box XML write and parse)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/ResolvedCell.java` (box rectangle)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleLayout.java` (`resolve(item, align)`)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitlePainter.java` (`fillBox`)
- Modify: `core/src/test/resources/inetsoft/uql/viewsheet/internal/richtitle/gallery-s1.xml` (pattern C tile cell at line 25 gets `fill="true"`)
- Modify: `web/projects/portal/src/app/vsobjects/model/rich-title-model.ts`; `web/projects/portal/src/app/vsobjects/objects/title/vs-rich-title.component.html`, `.scss`, `.spec.ts`
- Test: `RichTitleLayoutTest`, `RichTitleXmlTest`, `RichTitlePainterTest`

**Interfaces:**
- Produces:
  - `CellBox.isFill(): boolean` and `setFill(boolean)`, default false. XML attribute `fill="true"` on `<box>`, written only when true.
  - `ResolvedCell.getBoxX()`, `getBoxY()`, `getBoxWidth()`, `getBoxHeight()` (int, relative to the cell's top-left) and `setBox(int x, int y, int w, int h)`. JSON names `boxX`, `boxY`, `boxWidth`, `boxHeight`. Set whenever the cell has a box.
  - Hug: the bounding rectangle of the cell's lines (line `x`, `top`, `width`, `height`), grown by the box padding (`left`, `top`, `right`, `bottom`). Fill: `(0, 0, cell width, cell height)`.
  - `RichTitlePainter.fillBox` fills the round rect at the box rectangle; arc = `min(2 × radius, min(boxWidth, boxHeight))`.
  - TS `RichTitleCellModel` gains `boxX`, `boxY`, `boxWidth`, `boxHeight` (number).
  - `vs-rich-title`: the cell div no longer paints `background` or `border-radius`. When `cell.background` is set, a `.rich-title-box` div sits first inside the cell, absolute at `boxX`, `boxY`, `boxWidth`, `boxHeight`, with the background and `border-radius`.
- [ ] **Step 1: Write the failing tests.**
  - `RichTitleLayoutTest.aBoxHugsItsText`:
    - columns AUTO START, AUTO END; two auto BASELINE rows;
    - `text(0, 0, "BIG", F20)`;
    - cell (0,1) holds `"OK"` at F10, with a box: padding `new Insets(2, 8, 2, 8)`, background `#fde8e8`;
    - `text(1, 1, "LONGER TEXT", F10)`.
    - At `layout(400)`, `at(rt, 0, 1)` has width 55 and height 26, and its box is `(29, 8, 26, 18)`.
    - These numbers follow from slice 1's baseline rule. If the existing rule gives another row height, stop and report. Do not change the rule.
  - `RichTitleLayoutTest.aFillBoxCoversTheCell`: the same with `box.setFill(true)` → box `(0, 0, 55, 26)`.
  - `RichTitleXmlTest.theFillFlagRoundTripsAndIsOmittedWhenOff`:
    - write a box with fill → the XML contains `fill="true"`, and it parses back with `isFill()` true;
    - without fill → no `fill=` in the XML.
  - `RichTitleXmlTest.patternCParsesItsPillCell`: extend it to assert that the tile cell (row 0, col 0) has `isFill()` true and the Breach cell (row 1, col 2) false.
  - `RichTitlePainterTest.fillsOnlyTheHugBox`:
    - build the `aBoxHugsItsText` title with the painter test's own helpers;
    - paint it with the `Recorder` (it draws no text) at (0, 0) into a 120 × 40 ARGB image;
    - cell (0,1) starts at x 46 (30 + 16), so `getRGB(46 + 29 + 13, 8 + 9)` (the box centre) is `0xfffde8e8`;
    - `getRGB(46 + 2, 2)`, inside the cell but outside the box, has alpha 0.
  - `vs-rich-title.component.spec.ts`:
    - replace `paints a cell box` with `paints the box at its rectangle`: a cell with `background "#0f766e"`, `radius 18`, box `(4, 2, 30, 20)` gives one `.rich-title-box` with left `"4px"`, top `"2px"`, width `"30px"`, height `"20px"`, a background containing `rgb(15, 118, 110)` and borderRadius `"18px"`; the `.rich-title-cell` has an empty `style.background`.
    - Add `draws no box without a background`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleLayoutTest,RichTitleXmlTest,RichTitlePainterTest"`. From `web/`: `npx ng test portal --include="**/vsobjects/objects/title/vs-rich-title.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces. Update the fixture. The existing `fillsACellBoxBehindItsRuns` keeps passing, because a single-cell hug box is the whole cell there.
- [ ] **Step 4: Run, expect PASS.**
  - Core: the three classes, plus `RichTitleExportTest`, `VsToReportConverterRichTitleTest` and `VSChartModelRichTitleTest`.
  - xml-formats: install core to the private repo (Global Constraints), then run `RichTitleOfficeExportTest`.
  - Web: run the spec again, plus `vs-title.component.spec.ts`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, cell boxes hug their text unless set to fill the cell`.

### Task 3: Run ID high-water mark (C5) and the draft model

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitle.java` (mark field, `nextRunId`, `repairRunIds`, XML, clone, equals, hashCode)
- Create: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDraft.java` (Jackson POJOs)
- Create: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDrafts.java` (conversion)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleText.java` (`plainValue`)
- Test: `RichTitleXmlTest`, `RichTitleTextTest`; create `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleDraftsTest.java` (Spring header; it parses the fixture with `RichTitleFixtures.pattern(name)`)

**Interfaces:**
- Produces, on `RichTitle`:
  - `int getRunIdMark()`, `void setRunIdMark(int)`. The highest `rN` number ever issued; 0 when none.
  - `String nextRunId()`:
    - `n = max(mark, highest rN) + 1`; sets the mark to n and returns `"r" + n`.
    - When `max(...)` is `Integer.MAX_VALUE`, it returns the lowest free `"rK"` (K from 1) and leaves the mark alone.
  - `void repairRunIds()`:
    - In reading order (`getRuns()`), it keeps the first run with each valid ID. A valid ID matches `[A-Za-z0-9_-]{1,64}`.
    - It gives every other run `nextRunId()`, then raises the mark to at least the highest `rN`.
    - `parseXML` calls it instead of its own repair.
  - XML: attribute `runIdMark="N"` on `<richTitle>`, written only when the mark is above the highest `rN` in the title.
  - `equals`, `hashCode` and `clone` use the effective mark `max(mark, highest rN)`. A title built in code (mark 0) then still equals the same title parsed back (mark = highest).
- Produces, `RichTitleDraft` (package `inetsoft.web.composer.vs.richtitle`), plain Jackson POJOs with default constructors, getters and setters. JSON names:
  - `RichTitleDraft { columns: Column[]; rows: Row[]; cells: Cell[]; runIdMark: int }`
  - `Column { width: "AUTO"|"FILL"; align: "START"|"CENTER"|"END" }`
  - `Row { height: int; vAlign: "BASELINE"|"START"|"CENTER"|"END" }`
  - `Cell { row; col; rowSpan; colSpan; hideWhenNarrow: boolean; box: Box|null; runs: Run[] }`
  - `Box { background: String|null; foreground: String|null; radius: int; padding: Padding; fill: boolean }`
  - `Padding { top; left; bottom; right }`
  - `Run { type: "text"; id; value: String; nullText: String|null; format: FormatInfoModel|null; font: FontInfo|null; foreground: String|null; breakBefore: boolean }`
  - Colours are `RunColor.toAttribute()` / `RunColor.parse`.
  - Fonts are `inetsoft.web.adhoc.model.FontInfo`: `new FontInfo(font)` and `toFont()`, the JSON the font pane edits. `toFont()` returns a `StyleFont`.
  - Formats are `inetsoft.web.adhoc.model.FormatInfoModel`.
  - The enum strings are the Java enum names (`TitleColumn.Width`, `TitleColumn.Align`, `TitleRow.VAlign`).
- Produces, `RichTitleDrafts`:
  - `static RichTitleDraft fromRichTitle(RichTitle)`. Formats via `m.setFormat`, `m.setFormatSpec`, `m.fixDateSpec(format, spec)`.
  - `static RichTitle toRichTitle(RichTitleDraft)`:
    - The format is `FormatInfoModel.getDurationFormat(m.getFormat(), m.isDurationPadZeros())`. Its spec is `m.getDateSpec()` when the format is `XConstants.DATE_FORMAT` and the date spec is set and not `"Custom"`, otherwise `m.getFormatSpec()`. An empty format gives `null`.
    - Unknown run types are skipped. Null lists are empty. Spans below 1 become 1.
    - Ends with `repairRunIds()`.
  - `static RichTitleDraft fromPlain(String titleValue)`:
    - one column FILL/START, one row height 0 BASELINE, one cell (0,0);
    - one text run with ID `"title"` and value `titleValue`, or `""` when null;
    - mark 0.
- Produces, `RichTitleText.plainValue(RichTitle rt, VSCompositeFormat fmt): String` (D7). When the title has exactly one run and it is a `TextRun`, it returns that run's design value unchanged (null → ""). Otherwise it returns `flatten(rt, fmt)`.
- [ ] **Step 1: Write the failing tests.**
  - `RichTitleXmlTest`:
    - `aDeletedHighestIdIsNotReused`: runs r1, r2, r3 → `repairRunIds()` → remove r3 → `nextRunId()` is `"r4"`.
    - `theMarkIsWrittenOnlyAboveTheHighestId`:
      - pattern A written → no `runIdMark`;
      - after `repairRunIds()` and removing its highest run → `runIdMark="<old highest>"`;
      - parsed back, `nextRunId()` is old highest + 1.
    - `anExhaustedMarkFallsBackToAFreeId`: a single run `"r2147483647"` → `nextRunId()` is `"r1"`.
    - `aMalformedIdIsReassigned`: parse a run with `id="a b"` next to `r1` → its ID becomes `"r2"`.
    - Keep `nextRunIdNeverReusesAnId` and `aRepeatedRunIdGetsAFreshId` passing.
  - `RichTitleDraftsTest`:
    - `everyGalleryPatternRoundTripsThroughTheDraft`: for each fixture pattern, `toRichTitle(mapper.readValue(mapper.writeValueAsString(fromRichTitle(p)), RichTitleDraft.class))` equals `p`.
    - `theDraftKeepsTheIdsItReceives`: runs `"r7"` and `"title"` keep their IDs.
    - `aDuplicateOrMissingIdIsRepairedAndTheMarkRaised`: IDs `r2`, `r2`, null with mark 0 → `r2`, `r3`, `r4`, mark 4.
    - `aPlainTitleBecomesOneTextRunCalledTitle`: `fromPlain("=sum(x)")` → the shape in Interfaces, value `"=sum(x)"`.
    - `aDatePresetSurvivesTheDraft`: run format `new XFormatInfo("DateFormat", "MEDIUM")` → draft `format.dateSpec` is `"MEDIUM"` → back to an equal `XFormatInfo`.
    - `aMalformedDraftConvertsWithoutError` (Review Focus 3): null `columns` and `rows`; a cell with `rowSpan -2`; a run of type `"symbol"`; a cell at row 9 → no exception; the symbol run is gone; `rowSpan` is 1.
  - `RichTitleTextTest`:
    - `aSingleRunGivesItsValueUnchanged`: value `"=revenue"` → `"=revenue"`.
    - `severalRunsGiveTheFlattenedText`: two literal cells "Revenue" and "Q3" → `RichTitleText.flatten(rt, null)`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleXmlTest,RichTitleDraftsTest,RichTitleTextTest"`.
- [ ] **Step 3: Implement** per Interfaces. If a gallery font does not survive `FontInfo`, report it before changing the representation.
- [ ] **Step 4: Run, expect PASS.** The same three classes, plus `RichTitleLayoutTest`, `TitleInfoRichTitleTest` and `ChartRichTitleInfoTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, run ID high-water mark and the rich title draft model`.

### Task 4: Open and preview endpoints, and the sample note check (O8)

**Files:**
- Create in `core/src/main/java/inetsoft/web/composer/vs/richtitle/`:
  - `RichTitleDialogController.java` (`@RestController`)
  - `RichTitleDialogService.java` (`@Service @ClusterProxy`; its `*Proxy` is generated)
  - `RichTitleDialogModel.java`
  - `RichTitlePreviewRequest.java`
  - `RichTitlePreviewModel.java`
  - `RichTitleSample.java`
- Test: create `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleDialogServiceTest.java`. Copy the header and the `RuntimeViewsheetExtension` setup of `RichTitleSandboxTest`: `GraphRenderTest.zip`, entry `"1^128^__NULL__^TEST_GraphRender"`, chart `"Chart1"`; tags core and integration.

**Interfaces:**
- Consumes: Task 3 `RichTitleDrafts`, `RichTitleText.plainValue`; `ChartVSAssemblyInfo.getRichTitleLaneWidth(int)`, `getRichTitleInsets()`, `resolveRichTitle()`.
- Produces, REST:
  - `GET /api/composer/vs/rich-title/model/{objectId}/**`. The remaining path is the runtime id, `Tool.byteDecode`d. It returns `RichTitleDialogModel { draft: RichTitleDraft; rich: boolean }`:
    - the stored title, after `repairRunIds()` on a clone, with `rich` true;
    - or `fromPlain(info.getTitleValue())` with `rich` false;
    - or `null` when the assembly is missing, not a chart, or not marked.
  - `POST /api/composer/vs/rich-title/preview/{objectId}/**` (same path rule). Body `RichTitlePreviewRequest { draft; width?: Integer; padding?: Padding; userTitleHeight?: Boolean; titleHeight?: Integer }`. It returns `RichTitlePreviewModel`:
    - `title: ResolvedRichTitle`;
    - `laneWidth`, `laneHeight`;
    - `background: String`, the TITLE format's background as `#rrggbb`, or null;
    - `tooTall: boolean`;
    - `setHeight: int`, the author height when `userTitleHeight` is set, else 0;
    - `sample: boolean`;
    - `plainValue: String`, the D7 value;
    - `flatText: String`, from `RichTitleText.flatten`.
    - It returns `null` when the chart is missing, not a chart, or not marked.
- Produces, service (each method `@ClusterProxyMethod(WorksheetEngine.CACHE_NAME)` with `@ClusterProxyKey String runtimeId` first):
  - `RichTitleDialogModel getModel(String runtimeId, String objectId, Principal principal)`.
  - `RichTitlePreviewModel preview(String runtimeId, String objectId, RichTitlePreviewRequest request, Principal principal)`. Steps:
    1. clone the chart info;
    2. `copy.setRichTitle(toRichTitle(draft))`;
    3. apply the overrides that are present: `setPixelSize(new Dimension(width, copy.getPixelSize().height))`, `setPadding`, `setUserTitleHeight`, `setTitleHeightValue`;
    4. `box.executeDynamicValues(objectId, draft.getDynamicValues())` inside a catch that logs at debug;
    5. `copy.resolveRichTitle()`;
    6. `tooTall` = `copy.isUserTitleHeight()` and content height + insets top + bottom > `copy.getTitleHeightValue()`.
    - It never touches the stored assembly.
- Produces, `RichTitleSample.isCut(ViewsheetSandbox box, String chartName): boolean`. True only when the chart's own data in the composer was cut at the design sample size. The detection follows `VSEventUtil.addWarningText`: `Util.getAppliedMaxRows` and `Util.getHintBasedMaxRow` on the chart data's table.
- [ ] **Step 1: The O8 check (time-boxed: one working session).**
  - Write `RichTitleDialogServiceTest.aChartCutAtTheSampleSizeIsSampled`:
    - open the dashboard and lower the design sample size below the chart table's row count (`WorksheetInfo.setDesignMaxRows`, or the `asset.sample.maxrows` property, whichever the composer path reads);
    - re-execute the chart, then assert `RichTitleSample.isCut(box, "Chart1")`.
  - Write `aChartUnderTheSampleSizeIsNot`: the default sample size → false.
  - Find which limit really applies to a chart in a composer-mode dashboard (`AssetQuery` around the `getDesignMaxRows()` uses, `PreAssetQuery`, `BoundQuery`) and whether the cut is visible on the chart data (`box.getData(chartName)` → `VSDataSet.getTable()`).
  - **If both tests can be made to pass**, keep them.
  - **If not**, delete both tests, make `isCut` return false with no detection code, delete `RichTitleSample` if nothing else needs it, and say so in the report. Per O8 the note then moves to slice 8, and the dialog never shows it (Task 7 hides the note when `sample` is false).
- [ ] **Step 2: Write the failing service tests** in `RichTitleDialogServiceTest` (the chart is marked in `@BeforeEach` with `setVizMark(VizMark.MODERN_LIGHT)`):
  - `aPlainChartOpensItsConvertedTitle`: `getModel` → `rich` false; one run with ID `"title"` holding `getTitleValue()`.
  - `aRichChartOpensItsStoredTitle`: after `setRichTitle(pattern A)` → `rich` true; the draft converts back equal to pattern A.
  - `thePreviewMatchesWhatTheChartDraws`:
    - for pattern A, `preview(draft of A).title` equals `info.resolveRichTitle()` after `info.setRichTitle(A)` and `executeDynamicValues`, compared as `new ObjectMapper().valueToTree(...)` trees;
    - the stored rich title is still null after the preview.
  - `theWidthOverrideIsUsed`: `width` 300 → `laneWidth` is `info.getRichTitleLaneWidth(300)`.
  - `aSetHeightBelowTheContentIsTooTall`: `userTitleHeight` true, `titleHeight` 10 → `tooTall` true; `userTitleHeight` false → false.
  - `aFailingExpressionShowsItsNullText` (Review Focus 2): a run `"=thisDoesNotExist()"` with `nullText "n/a"` → the resolved run text is `"n/a"` and no exception escapes.
  - `aMissingChartHasNoPreview` (Review Focus 4): `preview(…, "NoSuchChart", …)` returns null.
  - `anUnmarkedChartHasNoModel`: `setVizMark(null)` → `getModel` returns null.
  - `thePlainValueFollowsD7`: a single run `"=revenue"` → `plainValue` `"=revenue"`.
- [ ] **Step 3: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleDialogServiceTest`.
- [ ] **Step 4: Implement** the controller, the service and the models. The controller calls the generated `RichTitleDialogServiceProxy`, like `ChartPropertyDialogController`. A run's null text applies when its evaluated value is null; if the failing-expression test shows the run keeping its design text instead, report it.
- [ ] **Step 5: Run, expect PASS.** The class, then `RichTitleSandboxTest` and `ChartRichTitleResolveTest`.
- [ ] **Step 6: Commit** (controller): `Feature #83691, open and preview a rich title draft`. If Step 1 dropped the note, add `; sample note moved to slice 8` to the message.

### Task 5: Apply: `changeRichTitle` (one undo step)

**Files:**
- Create: `core/src/main/java/inetsoft/web/composer/vs/objects/event/ChangeRichTitleEvent.java`
- Modify: `core/src/main/java/inetsoft/web/composer/vs/objects/controller/ComposerObjectService.java` (beside `changeTitle`, ~641-699)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/objects/controller/ComposerObjectController.java` (beside `changeTitle`, ~272-278)
- Create: `web/projects/portal/src/app/vsobjects/event/change-rich-title-event.ts`
- Test: `core/src/test/java/inetsoft/web/composer/vs/objects/controller/ComposerObjectServiceTest.java` (existing mocks `engine`, `rvs`, `vs`, `coreLifecycleService`)

**Interfaces:**
- Consumes: Task 3 `RichTitleDrafts.toRichTitle`, `RichTitleText.plainValue`.
- Produces:
  - `ChangeRichTitleEvent extends VSObjectEvent`, with `RichTitleDraft getDraft()` and `boolean isToPlain()`.
  - TS `class ChangeRichTitleEvent extends VSObjectEvent { constructor(objectName: string, public draft: RichTitleDraft | null, public toPlain: boolean) }`.
  - `ComposerObjectService.changeRichTitle(@ClusterProxyKey String vsId, ChangeRichTitleEvent event, Principal principal, CommandDispatcher dispatcher)`, with `@ClusterProxyMethod(WorksheetEngine.CACHE_NAME) @ClusterWriteMethod`. It returns as `changeTitle` does.
  - Controller: `@Undoable @LoadingMask @MessageMapping("composer/viewsheet/objects/changeRichTitle")`. Client destination `"/events/composer/viewsheet/objects/changeRichTitle"`.
  - Behaviour:
    - Missing assembly, not a chart, or not marked → no change and no refresh.
    - `toPlain` with a stored rich title → `setTitleValue(RichTitleText.plainValue(stored, titleFormat))`, then `setRichTitle(null)`.
    - A draft → `wasRich = getRichTitle() != null`; `setRichTitle(toRichTitle(draft))`; if `!wasRich`, `setUserTitleHeight(false)` and `setTitleHeightValue(getLegacyTitleHeight())`.
    - Then `coreLifecycleService.refreshVSAssembly(rvs, assembly, dispatcher)`.
- [ ] **Step 1: Write the failing tests** in `ComposerObjectServiceTest`:
  - `aDraftIsStoredAndRefreshed`: a marked chart → its rich title equals the converted draft; `refreshVSAssembly` was called once.
  - `aFirstRichTitleClearsTheAuthorHeight`: `setUserTitleHeight(true)` and height 60 before → `isUserTitleHeight()` false afterwards.
  - `replacingARichTitleKeepsTheAuthorHeight`: a chart with a rich title and a user height → the height is unchanged.
  - `convertingToPlainStoresTheD7Value`:
    - a single-run rich title `"=revenue"` → `getTitleValue()` is `"=revenue"` and `getRichTitle()` is null;
    - two literal cells → `getTitleValue()` is `"Revenue · Q3"`.
  - `anUnmarkedChartIsRefused`: `setVizMark(null)` → nothing changes and no refresh.
  - `aMissingChartIsIgnored`: an unknown name → no exception and no refresh.
  - `theIdsSentAreKept`: a draft with run `"r9"` → the stored run's ID is `"r9"`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=ComposerObjectServiceTest`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.** The class on its own.
- [ ] **Step 5: Commit** (controller): `Feature #83691, apply a rich title or convert it to plain as one undo step`.

### Task 6: Browser draft model and edit operations

**Files:**
- Create in `web/projects/portal/src/app/vsobjects/dialog/rich-title/`:
  - `rich-title-draft.ts`
  - `rich-title-draft-ops.ts`
  - `rich-title-draft-ops.spec.ts`

**Interfaces:**
- Consumes: Task 3 JSON names.
- Produces, `rich-title-draft.ts`:
  - interfaces mirroring Task 3: `RichTitleDraft`, `RichTitleColumnDraft`, `RichTitleRowDraft`, `RichTitleCellDraft`, `RichTitleBoxDraft`, `RichTitlePaddingDraft`, `RichTitleRunDraft`, with the same field names and string unions;
  - `font: FontInfo | null` and `format: FormatInfoModel | null` from `common/data/format-info-model.ts`;
  - `RichTitleDialogModel { draft; rich: boolean }`;
  - `RichTitlePreviewRequest { draft; width?; padding?; userTitleHeight?; titleHeight? }`;
  - `RichTitlePreviewModel { title: RichTitleModel; laneWidth; laneHeight; background: string | null; tooTall: boolean; setHeight; sample: boolean; plainValue: string; flatText: string }`;
  - `RichTitlePreviewOverrides = Omit<RichTitlePreviewRequest, "draft">`.
- Produces, `rich-title-draft-ops.ts`. Pure functions that mutate the draft passed in, except where noted:
  - `RICH_TITLE_CAPS = { rows: 6, columns: 4, runsPerCell: 12 }`.
  - `draftFromPlain(value: string): RichTitleDraft`, the same shape as the server's `fromPlain`.
  - `newRunId(draft): string`: `"r" + (++draft.runIdMark)`.
  - `rowEntries(draft): RowEntry[]`, with `RowEntry { row: number; runs: { cell: RichTitleCellDraft; run: RichTitleRunDraft; label: string }[] }`. Runs in reading order: cells by column, then runs in order.
  - `runLabel(run, col): string`: `` `_#(js:Col) ${col + 1} · _#(js:Text) "${v}"` ``, where `v` is the value cut to 30 characters plus "…" when longer.
  - `coveringCell(draft, row, col): RichTitleCellDraft | null`: the cell whose span covers `(row, col)` without starting there. That can be the run's own cell.
  - `addColumn(draft)`: Auto, End, at the end. `addRow(draft)`: height 0, Baseline, at the end. Each returns false at its cap.
  - `addText(draft, after: {cell, run} | {row: number}): RichTitleRunDraft | null`:
    - the new run's value is `"Text"`, with `newRunId`;
    - after the given run in its cell; or, for a row, at the end of that row's first column not covered by a span, creating the cell;
    - null at a cap, or when no column is free.
  - `moveRun(draft, cell, run, dir: -1 | 1): boolean`:
    - within the cell;
    - at an edge, to the end (moving up) or the start (moving down) of the previous or next cell in reading order across rows;
    - a cell left empty is removed;
    - false when there is no such cell or the target is at the cap.
  - `canMoveRun(draft, cell, run, dir): boolean`, the same test without moving.
  - `moveRunToColumn(draft, cell, run, col): boolean`:
    - to the end of the cell at (`cell.row`, col), creating it;
    - false when col is covered by another cell's span, or the target is at the cap;
    - an emptied source cell is removed.
  - `deleteRun(draft, cell, run)`: a cell left empty is removed.
  - `deleteRow(draft, row)` and `deleteColumn(draft, col)`:
    - remove the cells that start there;
    - shorten spans that cross it;
    - shift later cells up or left by one.
  - `maxRowSpan(draft, cell): number` and `maxColSpan(draft, cell): number` (C10): the largest span that reaches neither a cell holding runs nor the grid's edge.
  - `capMessage(kind: "rows" | "columns" | "runs"): string`:
    - `"_#(js:A title can have at most 6 rows.)"`;
    - `"_#(js:A title can have at most 4 columns.)"`;
    - `"_#(js:A cell can have at most 12 text runs.)"`.
- [ ] **Step 1: Write the failing spec** `rich-title-draft-ops.spec.ts`. The fixture is pattern A of `gallery-s1.xml`, written as a draft literal with fonts and colours null:
  - columns FILL/START and AUTO/END;
  - 2 rows, height 0, BASELINE;
  - cell (0,0) with r1; cell (0,1) with r2; cell (1,0) with r3, r4 and r5; cell (1,1) with r6;
  - mark 6.
  - `lists runs by row in reading order with column labels`:
    - row 1 has 3 runs, labels starting `"_#(js:Col) 1 · _#(js:Text) \""`;
    - a 40-character value ends in `"…\""` with 30 characters kept.
  - `gives new runs ids from the mark and never reuses one`: `addText` gives `"r7"`; delete it; `addText` gives `"r8"`.
  - `moves a run across a cell edge and keeps its id`:
    - moving down the last run of cell (0,0) puts it first in cell (0,1) with the same ID;
    - moving up the first run of (1,0) puts it last in (0,1).
  - `removes a cell left empty`.
  - `disables moves past the last cell`: `canMoveRun` is false for the last run of the last cell, moving down.
  - `stops spans before a cell with runs and at the edge`:
    - `maxColSpan` of (0,0) is 1, because (0,1) has runs;
    - after deleting (0,1)'s runs it is 2;
    - `maxRowSpan` of (1,0) is 1 (the grid's edge).
  - `refuses a column covered by a span`: delete cell (1,1)'s run (which removes the cell), set (1,0).colSpan to 2; then `moveRunToColumn(draft, cell (1,0), its first run, 1)` returns false.
  - `enforces the caps but edits a title loaded over them`:
    - at 6 rows `addRow` is false;
    - a cell with 13 runs still allows `deleteRun` and `moveRun` within the cell;
    - `addText` into it is null.
  - `deleting a row shortens crossing spans and shifts later rows`.
  - `deleting a column removes the cells that start in it`.
  - `seeds a plain title as one run called title`: `draftFromPlain("=a")`.
- [ ] **Step 2: Run, expect FAIL.** From `web/`: `npx ng test portal --include="**/vsobjects/dialog/rich-title/rich-title-draft-ops.spec.ts" --watch=false`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** (controller): `Feature #83691, browser rich title draft model and edit operations`.

### Task 7: Rich title dialog: frame, preview, structure pane, footer

**Files:**
- Create in `web/projects/portal/src/app/vsobjects/dialog/rich-title/`:
  - `rich-title-dialog.component.ts`, `.html`, `.scss`, `.spec.ts`
- Modify: `web/projects/portal/src/scss/internal/_dialog.scss` (a `.rich-title-dialog-window` block beside `.property-dialog-window`)

**Interfaces:**
- Consumes: Task 6 types and ops; Task 4 URLs; `VSRichTitle` (`vs-rich-title`); `ModalHeaderComponent`; `ModelService.sendModel`; `ComponentTool.showConfirmDialog`.
- Produces, `RichTitleDialog` (selector `rich-title-dialog`, standalone, default change detection):
  - Inputs:
    - `draft: RichTitleDraft`, deep-cloned in `ngOnInit`; the input object is never mutated;
    - `rich: boolean`, which shows "Convert to plain title...";
    - `runtimeId: string`, `objectId: string`;
    - `overrides: RichTitlePreviewOverrides | null`;
    - `variableValues: string[]`, `scriptTreeModel: ScriptPaneTreeModel`.
  - Outputs: `onCommit: EventEmitter<RichTitleDialogResult>` and `onCancel: EventEmitter<void>`. `RichTitleDialogResult { draft: RichTitleDraft | null; toPlain: boolean; plainValue: string | null; flatText: string | null }` is exported from the component file.
  - Selection state: `selected: { cell: RichTitleCellDraft; run: RichTitleRunDraft } | { row: number } | null`. Task 8's panes read it.
  - `edited(): void` queues a preview. Every edit calls it, the panes' edits included.
- Behaviour:
  - Window: `.rich-title-dialog-window .modal-dialog`:
    - width `min(1000px, calc(100vw - 32px))`, `max-width: none`;
    - `.modal-content` height `min(760px, calc(100vh - 32px))`.
    - The preview region scrolls horizontally and is never scaled. The panes scroll.
  - Layout:
    - `modal-header` titled `"_#(js:Rich Title)"`, with `(onCancel)` → `cancel()`;
    - `.modal-body`: preview on top; structure pane left; right side empty until Task 8;
    - `.modal-footer`: "Convert to plain title..." (`btn btn-default`, only when `rich`) on the left; Cancel (`btn-default`) and OK (`btn-primary`) on the right.
    - Existing form classes only (`shell-form-row--field`, `form-floating`, `form-check`).
  - Preview:
    - a `Subject<void>` piped through `debounceTime(400)` and `switchMap` to `sendModel(PREVIEW_URI + Tool.encodeURIPath(objectId) + "/" + Tool.byteEncode(runtimeId), {draft, ...overrides})`;
    - `PREVIEW_URI = "../api/composer/vs/rich-title/preview/"`;
    - a preview is queued on init;
    - the header row reads `"_#(js:Preview · current data)"` and `"_#(js:Width) {laneWidth} px · _#(js:height) {laneHeight} px"`;
    - the preview draws `<vs-rich-title [model]="preview.title">` inside a box of `laneWidth` × `laneHeight` with `preview.background`;
    - a failed request keeps the last preview and shows the error text under it.
  - Notes:
    - `sample` → "_#(js:This chart's data is a sample in the composer; totals here, and in expressions reading other tables, can differ in the viewer.)";
    - `tooTall` → `"_#(js:The title is taller than its set height)" + " (" + setHeight + " px). " + "_#(js:Rows below it are cut off.)"`.
  - Structure pane (§4.2):
    - column chips `"{n} · Auto|Fill · Start|Center|End"`; clicking one opens an inline editor with Width, Alignment and Delete column;
    - "+ Column", "+ Row", the row headers ("Row n", "Row n (empty)") and the run entries from `rowEntries`;
    - "+ Text", "Move up", "Move down" and "Delete", disabled per `canMoveRun` and the caps, with `capMessage` as the `title` attribute;
    - deleting a row or column that holds runs asks first with `showConfirmDialog`;
    - selecting a run or row header sets `selected`;
    - "+ Text" selects the new run.
  - OK → `onCommit.emit({draft, toPlain: false, plainValue: null, flatText: lastPreview?.flatText ?? null})`. Cancel and Escape → `onCancel.emit()`, without asking (C8).
  - "Convert to plain title..." → `showConfirmDialog(modal, "_#(js:Convert to Plain Title)", "_#(js:The rich title's layout, fonts and colours will be lost.)")`. On `"ok"` → `onCommit.emit({draft: null, toPlain: true, plainValue: lastPreview?.plainValue ?? null, flatText: null})`.
- [ ] **Step 1: Write the failing spec** `rich-title-dialog.component.spec.ts`:
  - Set up TestBed with `HttpClientTestingModule` and mocked `NgbModal`. Use fake timers. The draft is the Task 6 pattern A literal.
  - `posts the draft 400 ms after the last edit`: two `edited()` calls 200 ms apart → no request at 399 ms after the second; exactly one at 400 ms, to `"../api/composer/vs/rich-title/preview/Chart1/<byteEncoded id>"`.
  - `drawsOnlyTheNewestPreview` (Review Focus 1): request A, then an edit and request B; B answers first and then A → the drawn `vs-rich-title` model is B's.
  - `keeps the last preview when a request fails`: after one good response, a 500 → the same model stays and the error text shows.
  - `shows the sample note only when the server says so`.
  - `shows the too-tall note only when the server says so`.
  - `does not mutate the input draft`: after `addText` through the "+ Text" button, the input object is unchanged.
  - `ok emits the edited draft`.
  - `cancel emits without asking`: `NgbModal.open` is never called.
  - `convert to plain asks first and emits the plain value`: confirm resolves `"ok"` → `toPlain` true, `plainValue` from the last preview.
  - `hides convert to plain on a plain title`: `rich` false → no such button.
  - `disables + Row at the cap with its reason`: 6 rows → the button is disabled and its `title` is the cap message.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/dialog/rich-title/rich-title-dialog.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.** Run it again, plus the Task 6 spec.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title dialog frame with live preview and structure pane`.

### Task 8: Run, cell and row panes

**Files:**
- Create in `web/projects/portal/src/app/vsobjects/dialog/rich-title/`:
  - `rich-title-run-pane.component.ts`, `.html`, `.spec.ts`
  - `rich-title-cell-pane.component.ts`, `.html`, `.spec.ts`
  - `rich-title-row-pane.component.ts`, `.html`
- Modify: `rich-title-dialog.component.html` and `.ts` (host the panes on the right)

**Interfaces:**
- Consumes: Task 6 ops; Task 7 `selected` and `edited()`; existing widgets:
  - `dynamic-combo-box` (`DynamicComboBox`): `[editable]="true"`, `[variables]`, `[vsId]`, `[columnTreeRoot]`, `[functionTreeRoot]`, `[operatorTreeRoot]`, `[scriptDefinitions]`, `[isCondition]="true"`, `[(value)]`, as in `title-prop-pane.component.html`;
  - `font-pane` (`FontPane`, `[fontModel]: FontInfo`, `(onFontChange)`);
  - `color-editor` (`ColorEditor`, `[color]`, `(colorChange)`);
  - `formatting-pane` (`FormattingPane`, `[formatModel]: FormatInfoModel`, `[vsId]`, `[variableValues]`, `(onApply)`);
  - `number-stepper` (`NumberStepperComponent`, `[min]`, `[max]`, `(valueChange)`).
- Produces:
  - `RichTitleRunPane` (selector `rich-title-run-pane`):
    - inputs `draft`, `cell`, `run`, `vsId`, `variableValues`, `scriptTreeModel`; output `changed: EventEmitter<void>`.
    - Fields: Value; When empty (an empty field stores null); Format (None = null, otherwise `formatting-pane` on a `FormatInfoModel`); Font (Title font = null, otherwise `font-pane`); Colour (Inherit = null, otherwise `color-editor`, `#rrggbb`); Column (a `select` over the row's columns); Start a new line (`breakBefore`).
    - A column covered by another cell's span is a disabled option labelled `"{n} (_#(js:Covered by the cell in row) {r}, _#(js:column) {c})"`. Changing the column calls `moveRunToColumn`.
    - Run IDs are never shown.
  - `RichTitleCellPane` (selector `rich-title-cell-pane`):
    - inputs `draft`, `cell`; output `changed`; header `"_#(js:Cell) (_#(js:row) {r}, _#(js:column) {c})"`.
    - Box checkbox: on creates `{background: null, foreground: null, radius: 0, padding: {top: 3, left: 8, bottom: 3, right: 8}, fill: false}`; off sets `box = null`.
    - Background and Text colour; Radius (min 0); Padding (four steppers, min 0); Fill the cell.
    - Row span and Column span steppers, min 1, max `maxRowSpan` / `maxColSpan`.
    - Hide when narrow.
  - `RichTitleRowPane` (selector `rich-title-row-pane`):
    - inputs `draft`, `row: number`; outputs `changed` and `deleteRow`.
    - Height: an Auto checkbox (height 0), otherwise a stepper with min 1. Vertical alignment: Baseline / Top / Center / Bottom, stored as `BASELINE` / `START` / `CENTER` / `END`. Delete row.
  - The dialog shows the run and cell panes for a selected run, the row pane for a selected row header, and each `changed` calls `edited()`.
  - When "+ Text" selects a new run, the run pane's Value field takes focus.
- [ ] **Step 1: Write the failing specs.**
  - `rich-title-run-pane.component.spec.ts`:
    - `writes null for an empty when-empty field`;
    - `title font means no font`: choosing "Title font" sets `run.font` null;
    - `disables a covered column with its reason`;
    - `moving to another column moves the run and emits changed`;
    - `start a new line toggles breakBefore`;
    - `never shows the run id`: `"r1"` does not appear in the text content.
  - `rich-title-cell-pane.component.spec.ts`:
    - `turning the box on uses the defaults`: padding 3/8/3/8, fill false, radius 0;
    - `the column span stops before a cell with runs`: the stepper's max is `maxColSpan`;
    - `fill the cell sets the flag`.
  - In the dialog spec, add `selecting a row header shows the row pane`.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/dialog/rich-title/*.spec.ts" --watch=false`.
- [ ] **Step 3: Implement.** Whether the font, format and colour widgets sit inline or in a dropdown is the implementer's call. Each must stay reachable by keyboard.
- [ ] **Step 4: Run, expect PASS.** Same command.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title run, cell and row panes`.

### Task 9: Composer entry points: menu and double-click

**Files:**
- Create: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-launcher.ts` and `.spec.ts`
- Modify: `web/projects/portal/src/app/vsobjects/action/chart-actions.ts` (after "chart title-hyperlink", ~180-186) and `chart-actions.spec.ts`
- Modify: `web/projects/portal/src/app/composer/gui/vs/action/chart-action-handler.directive.ts` (`handleEvent`, ~96-110)
- Modify: `web/projects/portal/src/app/vsobjects/objects/title/vs-title.component.ts`, `.spec.ts` (`startEditing`, new output)
- Modify: `web/projects/portal/src/app/vsobjects/objects/chart/vs-chart.component.ts`, `.html` (the `<vs-title>` at ~63-85)

**Interfaces:**
- Consumes: Task 5 `ChangeRichTitleEvent`; Task 7 `RichTitleDialog` and `RichTitleDialogResult`.
- Produces:
  - `openRichTitleDialog(deps: { modelService: ModelService; dialogService: DialogService }, args: { runtimeId: string; objectId: string; variableValues: string[]; seed?: RichTitleDialogModel; overrides?: RichTitlePreviewOverrides }, onResult: (r: RichTitleDialogResult) => void): void`:
    - Without a seed it GETs `"../api/composer/vs/rich-title/model/" + Tool.encodeURIPath(objectId) + "/" + Tool.byteEncode(runtimeId)`. A null body opens nothing.
    - It opens with `ComponentTool.showDialog(dialogService, RichTitleDialog, onResult, {windowClass: "rich-title-dialog-window", popup: true, objectId, limitResize: false})`.
    - It sets the inputs, then loads `"../api/vsscriptable/scriptTree"` with params `vsId` and `assemblyName` into `scriptTreeModel`, starting from `loadingScriptTreeModel`.
  - `sendRichTitle(viewsheetClient: ViewsheetClientService, objectName: string, r: RichTitleDialogResult): void`. It sends `new ChangeRichTitleEvent(objectName, r.draft, r.toPlain)` to `"/events/composer/viewsheet/objects/changeRichTitle"`.
  - Menu:
    - action `{ id: () => "chart rich-title", label: () => "_#(js:Rich Title)...", icon: () => "fa fa-font", enabled: () => true, visible: () => this.chartRichTitleVisible() }`;
    - `chartRichTitleVisible()` = `this.composer && !!this.model?.titleSelected && !!this.model?.vizModern`, and not the object wizard (the `ContextProvider` the `composer` getter reads: neither `vsWizard` nor `vsWizardPreview`);
    - `model.titleSelected` is the chart's own title. Do not use the `titleSelected` getter (axis titles).
    - The directive routes `"chart rich-title"` to `openRichTitleDialog`, with `VSUtil.getVariableList(this._viewsheet.vsObjects, this.model.absoluteName)` as the variable values; on a result it calls `sendRichTitle`.
  - Double-click:
    - `VSTitle` gets `@Output() editRichTitle = new EventEmitter<void>()`.
    - `startEditing()` with a `richTitle` emits it only when `!viewer && !preview && !binding && !vsWizard && !vsWizardPreview`, and returns in every case.
    - `vs-chart.component.html` binds `(editRichTitle)="openRichTitle()"`. `VSChart.openRichTitle()` returns unless `model.vizModern`, then calls the launcher with `this.variableValues(this.getAssemblyName())` and `sendRichTitle` on the result.
- [ ] **Step 1: Write the failing tests.**
  - `chart-actions.spec.ts`:
    - `shows rich title only for the selected title of a marked chart in the composer`. Find the action by id, not by index. It is visible with `titleSelected` and `vizModern` in the composer context. It is hidden without `vizModern`, without `titleSelected`, in the viewer context, and in a wizard context.
  - `vs-title.component.spec.ts`:
    - `double-click on a rich title asks for the dialog in the composer`: the `editRichTitle` spy is called once; no `input` appears.
    - `double-click on a rich title does nothing in the viewer and the binding editor`.
    - Keep `does not open the inline editor on a rich title` passing.
  - `rich-title-launcher.spec.ts`:
    - `opens nothing when the server returns no model`;
    - `opens the dialog on the fetched draft`: `showDialog` spy, inputs set from the body;
    - `sendRichTitle sends one changeRichTitle event`: the destination and payload `{name, draft, toPlain}`. `name` is `VSObjectEvent`'s field.
- [ ] **Step 2: Run, expect FAIL.** Run `chart-actions.spec.ts`, `vs-title.component.spec.ts` and `rich-title-launcher.spec.ts` with `--include`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.** The same three, plus `vs-chart` specs: `npx ng test portal --include="**/vsobjects/objects/chart/vs-chart*.spec.ts" --watch=false`. Also run the chart-action-handler directive spec if one exists.
- [ ] **Step 5: Commit** (controller): `Feature #83691, open the rich title dialog from the chart menu and a double-click`.

### Task 10: Chart property dialog (N12)

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/model/vs/TitlePropPaneModel.java`
- Modify: `core/src/main/java/inetsoft/web/composer/vs/dialog/ChartPropertyDialogService.java` (get side ~155-156; set side ~394-395)
- Test: create `core/src/test/java/inetsoft/web/composer/vs/dialog/ChartPropertyDialogRichTitleTest.java` (header of `ChartPropertyDialogTooltipStyleTest`)
- Modify, in `web/projects/portal/src/app/vsobjects/`:
  - `model/title-prop-pane-model.ts`
  - `dialog/title-prop-pane.component.ts`, `.html`
  - `dialog/graph/chart-general-pane.component.ts`, `.html`
  - `dialog/graph/chart-property-dialog.component.ts` (the OK path before `checkTrap`, ~137-141)
- Test: create `web/projects/portal/src/app/vsobjects/dialog/title-prop-pane.component.spec.ts` and `web/projects/portal/src/app/vsobjects/dialog/graph/chart-general-pane.component.spec.ts`; extend `chart-property-dialog.component.tl.spec.ts`.

**Interfaces:**
- Consumes: Task 3 `RichTitleDrafts`, `RichTitleText.flatten`; Task 9 `openRichTitleDialog`; Task 6 `draftFromPlain`.
- Produces, server:
  - `TitlePropPaneModel` gains `richTitle: RichTitleDraft`, `richTitleMarked: Boolean` and `flatTitle: String`, each getter `@JsonInclude(JsonInclude.Include.NON_NULL)`.
  - `static void fillRichTitle(ChartVSAssemblyInfo info, TitlePropPaneModel m)` (package-private, called after line ~156):
    - `m.setRichTitleMarked(VizContext.of(info).modern)`.
    - With a stored rich title: `m.setFlatTitle(RichTitleText.flatten(rt, titleFormat))`. When marked, also `m.setRichTitle(fromRichTitle(rt))`; when unmarked, also `m.setTitle(flatTitle)`.
  - `static void applyRichTitle(ChartVSAssemblyInfo info, TitlePropPaneModel m)` (package-private) replaces line ~395:
    - marked and draft set → `setRichTitle(toRichTitle(draft))`, with no `setTitleValue`;
    - marked, no draft, stored rich title → `setTitleValue(m.getTitle())` and `setRichTitle(null)`;
    - unmarked with a stored rich title → only when `m.getTitle()` differs from `m.getFlatTitle()`: `setTitleValue(m.getTitle())` and `setRichTitle(null)`;
    - otherwise `setTitleValue(m.getTitle())`, as today.
- Produces, client:
  - `TitlePropPaneModel` TS gains `richTitle?: RichTitleDraft | null; richTitleMarked?: boolean; flatTitle?: string | null`.
  - `TitlePropPane`:
    - `@Output() editRichTitle = new EventEmitter<void>()`;
    - when `model.richTitleMarked && model.richTitle`, the Title field is a read-only input showing `model.flatTitle`;
    - "_#(js:Rich Title)..." (`btn btn-default`) sits beside it whenever `model.richTitleMarked`;
    - other hosts never set these fields and render as today.
  - `ChartGeneralPane`:
    - handles `(editRichTitle)` with `openRichTitleDialog`;
    - the seed is `{draft: tp.richTitle ?? draftFromPlain(tp.title ?? ""), rich: !!tp.richTitle}`;
    - the overrides are:
      - `width: sizePositionPaneModel.width`;
      - `padding` from `paddingPaneModel` top, left, bottom and right;
      - `userTitleHeight: titleHeightFollowsDensity == null ? undefined : !titleHeightFollowsDensity`;
      - `titleHeight: sizePositionPaneModel.titleHeight`.
    - On a result:
      - `toPlain` → `tp.richTitle = null; tp.title = r.plainValue; tp.flatTitle = null`;
      - a draft → `wasPlain = !tp.richTitle; tp.richTitle = r.draft; tp.flatTitle = r.flatText`. If `wasPlain` and `titleHeightFollowsDensity != null`, call `titleHeightFollowChanged(true)` on the `SizePositionPane` `@ViewChild`.
  - `ChartPropertyDialog` OK and Apply:
    - when `tp.richTitleMarked === false && tp.flatTitle != null && tp.title !== tp.flatTitle`, first `showConfirmDialog(…, "_#(js:Replace the rich title with this plain title?)", {"yes": "_#(js:Yes)", "no": "_#(js:No)"})`;
    - `"no"` sets `tp.title = tp.flatTitle`; then the existing flow continues.
- [ ] **Step 1: Write the failing tests.**
  - `ChartPropertyDialogRichTitleTest`. The chart is `new ChartVSAssemblyInfo()` with `setVizMark(VizMark.MODERN_LIGHT)` and `initDefaultFormat()`, as in `ChartRichTitleInfoTest.marked()`.
    - `aMarkedRichChartSendsItsDraftAndFlatText`.
    - `anUnmarkedRichChartSendsOnlyItsFlatTextAsTheTitle`.
    - `aPlainChartSendsNoRichFields`: `richTitle` and `flatTitle` are null; JSON through `new ObjectMapper().valueToTree(m)` has no `richTitle` or `flatTitle` key.
    - `theDraftIsStoredAndTheOldPlainTitleIgnored`: `m.title` is `"stale"` → `getTitleValue()` is unchanged and the rich title equals the draft.
    - `plainHandedBackIsStoredAndTheRichTitleRemoved`.
    - `anUnchangedFieldOnAnUnmarkedChartWritesNothing`.
    - `aChangedFieldOnAnUnmarkedChartReplacesTheRichTitle`.
    - `applyingTwiceChangesNothing`: `applyRichTitle` twice with the same model → equal rich titles and the same IDs.
  - `title-prop-pane.component.spec.ts`:
    - `shows a read-only flat title and the button on a marked rich chart`;
    - `shows the button on a marked plain chart`;
    - `shows neither on other hosts`.
  - `chart-general-pane.component.spec.ts`:
    - `a converted draft switches the title height to follow density`;
    - `cancellingTheNestedDialogKeepsTheDraft` (Review Focus 5): the launcher stub calls nothing on cancel → `tp.richTitle` deep-equals its value before.
  - `chart-property-dialog.component.tl.spec.ts`:
    - `asks before replacing a rich title on an unmarked chart`: answering no restores the field and sends `title === flatTitle`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=ChartPropertyDialogRichTitleTest`; the two specs with `--include`; the TL spec with `npx ng run portal:test-tl --include="**/chart-property-dialog.component.tl.spec.ts"`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.** All of the above, plus `ChartPropertyDialogTooltipStyleTest`, `ChartPropertyDialogGanttBaselineRefsTest` and `size-position-pane.spec.ts`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich titles in the chart property dialog`.

### Task 11: Kebab on rich-title charts (N2)

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/objects/mini-toolbar/mini-toolbar.component.ts`, `.html` (host classes ~19-21), `.spec.ts`
- Modify: `web/projects/portal/src/app/vsobjects/objects/vs-object-container.component.ts`, `.html` (the `<mini-toolbar>` bindings ~357-385), `.spec.ts`
- Modify: `web/projects/portal/src/scss/internal/_moving-resize.scss` (beside the hover reveal at lines 24-27)

**Interfaces:**
- Produces:
  - `MiniToolbar.@Input() richTitleLane = false`.
  - `kebabResident` becomes `(anchorInTitleLane || cornerKebab) && !mobileDevice && !richTitleLane`.
  - Host class `[class.mini-toolbar--rich-lane]="richTitleLane && !mobileDevice"`.
  - `VSObjectContainer.hasRichTitleLane(object: VSObjectModel): boolean` = `this.isToolbarAnchored(object) && (object as VSChartModel).richTitle != null`. Bound as `[richTitleLane]="hasRichTitleLane(vsObject)"`.
  - `isKebabResident` and `isToolbarAnchored` are unchanged, so the strip still anchors in the lane's top-right corner. A rich lane below `ANCHORED_LANE_MIN` is not anchored, so the corner-kebab rule applies as today.
  - SCSS: a keyboard-focus twin of the hover reveal for rich lanes only:
    - `.vs-object-parent-container:not(.popup-showing):has(:focus-visible) + mini-toolbar > .mini-toolbar--rich-lane`;
    - `mini-toolbar:has(:focus-visible) > .mini-toolbar--rich-lane`;
    - with the same declarations as lines 24-27.
- [ ] **Step 1: Write the failing tests.**
  - `mini-toolbar.component.spec.ts`, in the "kebab split" describe:
    - `a rich title lane keeps the kebab in the strip`: `anchorInTitleLane` true and `richTitleLane` true → `kebabResident` false; `kebabAction` null; the last action of the last displayed group has id `"more actions"`.
    - `a rich title lane on a mobile device changes nothing`: `mobileDevice` true → no `mini-toolbar--rich-lane` class.
  - `vs-object-container.component.spec.ts`:
    - `marks the lane of an anchored chart with a rich title`;
    - `leaves a plain-title chart beside it unchanged`: same geometry, no `richTitle` → false;
    - `does not mark the composer`: `isToolbarAnchored` false → false.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/objects/mini-toolbar/mini-toolbar.component.spec.ts" --watch=false` and the same for `vs-object-container.component.spec.ts`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.**
  - The two specs.
  - `mini-toolbar.service.spec.ts` and `vs-object-container.component.bug78478.spec.ts`.
  - The TL specs `mini-toolbar.component.tl.spec.ts` and `vs-object-container.component.display.tl.spec.ts` via `portal:test-tl --include`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, keep the kebab in the hover strip on rich-title charts`.

### Task 12: Verification and hand check

**Files:** none changed unless a check fails; a failure goes back to its task's implementer.

- [ ] **Step 1: Core and exports.**
  - Run every rich title class: `./mvnw -o test -pl core -Dtest="RichTitle*Test,ChartRichTitle*Test,TitleInfoRichTitleTest,VSChartModelRichTitleTest,VsToReportConverterRichTitleTest,ComposerObjectServiceTest,ChartPropertyDialog*Test,RichTitleDialogServiceTest"`. Expected: `Tests run: N, Failures: 0, Errors: 0` with N > 0.
  - Then reinstall core to the private repo and run `RichTitleOfficeExportTest`.
- [ ] **Step 2: Byte check (anti-goal).** On a chart without a rich title, `TitleInfoTest`, `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest` and `ChartAutoTitleTest` pass unchanged.
- [ ] **Step 3: Web.**
  - From `web/`, `CI=true npx ng test portal`: all pass. Compare failures with a run on `34d6dcf3a9` before calling any of them pre-existing.
  - The TL specs touched in Tasks 10 and 11, via `--include`.
  - `npx eslint` on every changed `.ts` file.
- [ ] **Step 4: Hand check.**
  - Before building, run `netstat -ano | grep -E ":(8080|8081|5005|18380) .*LISTEN"`, `jcmd <pid> VM.command_line` and `ListAgents`. Use a free port and never stop a server this session did not start.
  - Delete `web/target/generated-resources/ng`, then `./mvnw -o package -pl core,web,server`.
  - Start `spring-boot:run` on the free port with `singleNode: false` and the private data copy `E:/StyleBI/git-worktree/_scratch/83691/home`. Import test dashboards only into a new folder `Rich Title S2/`.
  - Check in the composer and viewer, light and dark, at the three densities, with screenshots in `E:/Temp/rich-title-s2-2026-12-10/handcheck/`:
    - design §9 items: preview equals the drawn chart; one undo per OK from the menu, the double-click and the property dialog; N1 (no entry on an unmarked chart or the wizard chart); N2 (hover and keyboard focus, plain chart beside it unchanged); D15 tooltips; N8 and N14 notes;
    - the O6 "Breach" box hugs and the tile fills, browser against PNG/PDF within 1 px;
    - build pattern A from a plain chart in the dialog and compare it with the fixture.
  - Stop the server this session started, by its PID.
- [ ] **Step 5: Final whole-branch review** (controller, most capable model) over `34d6dcf3a9..HEAD`. Fix the issues it confirms through their tasks' implementers. The branch stays local.
