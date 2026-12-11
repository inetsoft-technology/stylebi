# Chart Rich Title, Slice 5 (Fit) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** When a rich title runs short of room, it gives way in this order:
- labels give way first;
- a value run shrinks to its floor, then switches to a compact number;
- symbols and badges drop whole.

A cell can wrap to two even lines, and its row grows. Every output sizes the title band and the plot from one height, worked out at the width it draws.

**Architecture:**
- **Model.** It gains `TitleCell.maxLines` and `TextRun.valueRun`.
- **Resolver.** It prepares each value run's compact text (a new `CompactNumber` beside `RichTitleText`) and its floor, in `RunContent`.
- **Layout.** A new package-private `RichTitleFit` wraps and fits each item's lines where `RichTitleLayout.ellipsize` runs today, so `layoutRows` grows the rows of wrapped cells.
- **Height.** `ChartVSAssemblyInfo` gains a title height at a width and a small runtime cache of resolved titles. Every consumer that sizes the band or the plot passes the width it draws at.
- **Last:** the drafts (Java and TS) and two dialog checkboxes.

**Tech Stack:** Java 21 (core), JUnit 5 with Spring test context, Jackson, Java2D; Angular 21 standalone components, Vitest.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-11-chart-rich-title-s5-fit-design.md` (the slice 5 design; Q1-Q5 and C1-C14 below refer to it). It builds on the Phase 1, slice 2, slice 3 and slice 4 designs in the same folder. Implementers read the slice 5 design in full and the sections it names.

## Global Constraints

- **Workspace:** only `E:/StyleBI/git-worktree/feature-83691` (community repo, branch `feature-83691`, slice 5 base `e1702f7ae5`). No push, no PR, no Redmine or GitHub posts.
- **Commits:** implementers never run `git add`, `git commit` or `git stash`. The controller commits each task after its review.
  - Messages start with `Feature #83691, ` and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
  - Use separate `git -C <path>` commands, never `&&`.
- **Gate:** the chart's own mark. On the server `VizContext.of(info).modern`; in the browser `model.vizModern`.
- **Anti-goals (design §2).** The slice fails if any of these happen:
  - A chart without a rich title changes in any byte: XML, model JSON, title height, plot size, export output.
  - A value run is ever cut with an ellipsis or drawn smaller than its floor.
  - A symbol or badge is drawn partly where the fit order could have dropped it.
  - The browser and an export break a wrapped cell at different words, or give its row different heights.
  - The band drawn and the height the plot was sized with disagree, in any view or output.
  - Title height lookups get slower on a chart without a rich title.
- **XML names.**
  - On `<cell>`: `maxLines="2"`, after `hideWhenNarrow`, written only when 2. On load, `"1"`, a missing value or a bad value gives 1; 2 or more gives 2.
  - On `<text>`: `valueRun="true"`, right after `id` (a kind attribute), written only when true.
  - A `<badge>` never writes `valueRun` and ignores it on load.
- **Drafts.**
  - Java: cell `boolean wrap` (`isWrap` / `setWrap`) and run `boolean valueRun` (`isValueRun` / `setValueRun`).
  - TS: `wrap?: boolean` on `RichTitleCellDraft` and `valueRun?: boolean` on `RichTitleRunDraft`.
  - A draft without the keys converts as before.
- **Style.** No comments in `.html` templates. Code comments are short clauses. No ticket, design-doc or mockup references in code comments. Non-ASCII characters (`…`) stay outside `_#(js:…)` macros.
- **Java tests.**
  - Every new Java test class has `@Tag("core")`.
  - A class that reaches `Common`, `SreeEnv`, `VizContext`, `VSCompositeFormat`, `TableFormat`, `ExtendedDecimalFormat` or `Catalog` uses the Spring header of `RichTitleTextTest`, or the header of `ChartRichTitleResolveTest` if it needs `LibManagerTestConfiguration`.
  - Run each new class on its own.
- **Layout tests** use `FakeTextMeasurer`. A run is `chars × size / 2` wide (`font.getSize()`), `size + 4` tall, with ascent `size`.
  - `F10` and `F20` as in `RichTitleLayoutTest`; add `F30 = new Font("Dialog", Font.PLAIN, 30)` (15 px per char, height 34, ascent 30).
  - At `F10`, a symbol is 8 wide with set-off 3. A badge has `padH` 6, `padV` 3 and set-off 8, so the badge `"12.4%"` is 37 × 20 (ascent 13) and `"OK"` is 22 wide.
- **Commands,** from the worktree root:
  - Core: `./mvnw -o test -pl core -Dtest=<Class>`.
  - xml-formats needs this branch's core in the private repo: `./mvnw -o install -pl core -DskipTests -Dmaven.repo.local=E:/StyleBI/git-worktree/_scratch/83691/m2 -Dmaven.repo.local.tail=E:/StyleBI`, then `./mvnw -o test -pl utils/inetsoft-xml-formats -Dtest=<Class>` with the same two flags.
  - Web, from `web/`: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`.
  - Never `npx vitest` directly. Never run the full TL suite. Never install into `E:/StyleBI`. Never run two Maven builds in the worktree at once.
- **UI strings** use `_#(js:<English text>)`. Specs compare against the macro text as written.

## Review Focus

1. **A browser left open from slice 4 sends a draft without `wrap` and `valueRun`.** It converts exactly as before (Task 8 test `aSlice4DraftConvertsAsBefore`).
2. **A value run fed by a variable gets a numeric string** (`$(revenue)` → `"4823117"`). With a number format it goes compact like a number; `"n/a"` has no compact form (Task 2 tests `aNumericStringGoesCompact`, `noCompactForm`).
3. **Undo, copy and paste clone the chart, and a refresh changes a value after a lookup.** A clone starts with an empty cache of its own, and the next lookup sees the new value (Task 6 tests `aCloneStartsWithAnEmptyCache`, `aChangedValueOrLookMisses`).
4. **An author lane height on a title that wraps.** The lane keeps the author height at every width, so the plot never moves (Task 6 test `anAuthorHeightIgnoresTheWidth`).
5. **A chart resized to almost nothing** (lane 0 or 1 px) holding a wrap cell with a value run, a badge and labels. Layout ends, no width is negative, and the value is never cut (Task 5 test `aZeroWidthLaneTerminates`).

---

## Order

Task 1 (model, XML) → 2 (compact text) → 3 (value-run content) → 4 (fit order) → 5 (wrap) → 6 (height at a width, cache) → 7 (every output at its own width) → 8 (drafts) → 9 (dialog controls) → 10 (verification and hand check).

### Task 1: Value run and wrap in the model and XML

**Files:**
- Modify in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `TitleCell.java`, `TextRun.java`, `BadgeRun.java`, `RichTitle.java` (`writeCell`, `parseCell`)
- Test: `RichTitleXmlTest`

**Interfaces (produces):**
- `TitleCell`:
  - `int getMaxLines()` and `void setMaxLines(int)`. A value below 2 stores 1; 2 or more stores 2.
  - `equals` and `hashCode` include it.
- `TextRun`:
  - `boolean isValueRun()` and `void setValueRun(boolean)`.
  - It overrides `writeKindAttributes` to write ` valueRun="true"` when set. `parseXML` reads it through `setValueRun`.
  - `equals` and `hashCode` include `isValueRun()`.
- `BadgeRun`: `isValueRun()` always returns false and `setValueRun` does nothing (a badge drops whole). Its `writeKindAttributes` already skips the parent's.

- [ ] **Step 1: Write the failing tests** in `RichTitleXmlTest`:
  - `aValueRunAndAWrapCellRoundTrip`:
    - cell (0,0) has `setMaxLines(2)` and holds `TextRun("r1", "x")` with `setValueRun(true)`;
    - the written XML contains `maxLines="2"` and `<text id="r1" valueRun="true"`;
    - parsing it back gives a title equal to the original, with `getMaxLines() == 2` and `isValueRun()` true.
  - `aBadgeNeverCarriesValueRun`:
    - `<badge id="b1" valueRun="true">` parses to `isValueRun()` false, and writing it back has no `valueRun`;
    - `setValueRun(true)` on a `BadgeRun` leaves it false.
  - `maxLinesLoadsAsOneOrTwo`: `maxLines="3"` gives 2; `"0"` and `"x"` give 1.
  - `equalsSeesMaxLinesAndValueRun`: changing either on a copy makes it unequal to the original.
  - `defaultsWriteNoOptionalAttributes`: add `"maxLines"` and `"valueRun"` to its list.
  - `cloneIsDeep`: the clone keeps both values.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleXmlTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `./mvnw -o test -pl core -Dtest="RichTitleXmlTest,RichTitleDraftsTest,ChartRichTitleInfoTest"`. The gallery fixtures round-trip unchanged.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title value runs and wrapping cells in the model and XML`.

### Task 2: The compact form (Q2, C14)

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/CompactNumber.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleText.java`
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/CompactNumberTest.java` (Spring header of `RichTitleTextTest`); `RichTitleTextTest`

**Interfaces:**
- Consumes `TextRun.isValueRun()` (Task 1).
- Produces:
  - `final class CompactNumber`, `static String format(Object value, java.text.Format format)`. It returns the compact text, or null for no compact form.
  - `RichTitleText.runFormat(TextRun run, VSCompositeFormat titleFormat)`, returning `java.text.Format`: the format `runText` picks today, extracted. `runText` calls it.
  - `RichTitleText.compactText(TextRun run, VSCompositeFormat titleFormat)`, returning `String`: null unless `run.isValueRun()`; otherwise `CompactNumber.format(run.getValue().getRuntimeValue(true), runFormat(run, titleFormat))`.
- **Which values get a compact form** (C14):
  - The format must be null, or a `java.text.DecimalFormat` with `getMultiplier() == 1`. An `ExtendedDecimalFormat` must also have `getExtendedDataSymbol() == ' '` and an empty user symbol (`getExtendedSymbols()[1]`).
  - Any other format has none: a date, a message, a percent, a per-mille, K/M/B, or a user unit.
  - The value must be a `Number`. A `String` also counts when the format is not null and `Double.valueOf(s.trim())` parses it, as `XUtil.format` does.
  - The value must be finite, with |value| ≥ 1,000.
- **Digits:**
  - Take the signed value over the largest unit at or below |value|: K 10³, M 10⁶, B 10⁹. Round it with `new MathContext(3, mode)`.
  - If the rounded |result| is 1,000 or more and the unit is below B, redo it with the next unit (999,999 → `1M`).
  - Strip trailing zeros. Never use an exponent.
  - `mode` is the `ExtendedDecimalFormat`'s `getRounding()` when set, else `HALF_UP`.
  - Show the digits with the format's `DecimalFormatSymbols`, grouping when `isGroupingUsed()` or when there is no format, with at most 2 fraction digits. Then add the letter `K`, `M` or `B`.
- **Wrapping:**
  - A positive value is `getPositivePrefix() + digits + getPositiveSuffix()`. A negative one takes the negative prefix and suffix.
  - With no format, the prefix is `""` for a positive value and `"-"` for a negative one.

- [ ] **Step 1: Write the failing tests.** Formats come from `TableFormat.getFormat(XConstants.DECIMAL_FORMAT, pattern)` unless named otherwise.
  - `theQ2Table`:
    - 4823117 with `$#,##0` → `"$4.82M"`;
    - 12550000 with `#,##0` → `"12.6M"`;
    - 412345 with `#,##0.00` → `"412K"`;
    - −4823117 with `$#,##0;($#,##0)` → `"($4.82M)"`;
    - 1234000000000 with `#,##0` → `"1,230B"`.
  - `trailingZerosAreDropped`: 4800000 → `"4.8M"` and 12000000 → `"12M"` (`#,##0`).
  - `roundingUpMovesToTheNextUnit`: 999999 → `"1M"` and 999499 → `"999K"`.
  - `theRoundingOptionIsHonoured`, with an `ExtendedDecimalFormat("$#,##0")`:
    - 4826000 → `"$4.83M"` by default;
    - `"$4.82M"` after `setRounding(RoundingMode.DOWN)`;
    - −4826000 with `RoundingMode.FLOOR` → `"-$4.83M"`.
  - `noFormatShowsPlainDigits` (format null): 4823117 → `"4.82M"`; −4823117 → `"-4.82M"`; 1234000000000 → `"1,230B"`.
  - `theDigitsFollowTheFormatsSymbols`: `new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY))` gives 4823117 → `"4,82M"` and 1234000000000 → `"1.230B"`.
  - `noCompactForm`, each null:
    - 999; null; `Double.NaN`; `Double.POSITIVE_INFINITY`;
    - a `Date` with a date format;
    - 1234567 with `TableFormat.getFormat(XConstants.PERCENT_FORMAT, null)`, with `#,##0‰` and with `#,##0.0M`;
    - `"n/a"` with `#,##0`.
  - `aNumericStringGoesCompact` (Review Focus 2): `"4823117"` with `$#,##0` → `"$4.82M"`; with format null → null.
  - In `RichTitleTextTest`:
    - `compactTextOnlyForAValueRun`. A `TextRun` with runtime value 4823117 and format `XFormatInfo(DECIMAL_FORMAT, "$#,##0")`:
      - `compactText` is null;
      - after `setValueRun(true)` it is `"$4.82M"`.
    - `theOneLineTextReadsAValueRunInFull` (C12): the same value run's `cellText` is `"$4,823,117"`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="CompactNumberTest,RichTitleTextTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same classes, plus `ExtendedDecimalFormatTest` unchanged.
- [ ] **Step 5: Commit** (controller): `Feature #83691, compact form of a rich title value run`.

### Task 3: Value-run content in the resolver (C2, C14)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RunContent.java`, `RichTitleResolver.java`
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolverValueRunTest.java` (header of `RichTitleResolverScaleTest`)

**Interfaces:**
- Consumes `RichTitleText.compactText` (Task 2).
- Produces, on `RunContent`:
  - `static RunContent value(String text, String compact, Font font, Color color, float floor)`: TEXT kind with `isValueRun()` true.
  - `boolean isValueRun()`; `String getCompactText()` (null for none); `float getFloor()` (0 when not a value run).
  - `equals` and `hashCode` over every field (Task 6's cache compares contents).
- Produces, on `RichTitleResolver`:
  - `public static Map<String, RunContent> content(RichTitle rt, VSCompositeFormat titleFormat, boolean dark)`: today's content map, plus value runs. A `TextRun` that is not a `BadgeRun` and has `isValueRun()` gets `RunContent.value(runText, compactText, font(run, titleFormat, true), ink(run, inherited, dark), floor(titleFormat))`.
  - `public static ResolvedRichTitle resolve(RichTitle rt, Map<String, RunContent> content, Insets insets, int laneWidth, int minLaneHeight, int authorHeight, boolean dark, TextMeasurer m)`: today's layout and lane sizing. The existing `resolve` overloads call `content`, then this.
  - `static float floor(VSCompositeFormat titleFormat)`: the larger of `titleFormat.getFont().getSize2D()` and `10 × titleFormat.getRScaleFont()` (`getFont()` is already scaled). With no title format or font, 11.

- [ ] **Step 1: Write the failing tests:**
  - `aValueRunCarriesItsTextCompactTextAndFloor`: title font size 12; a value run with runtime value 4823117 and format `$#,##0`. Its content has `isValueRun()` true, text `"$4,823,117"`, compact `"$4.82M"` and floor 12.
  - `theFloorIsAtLeastTenPixels`: title font size 8 gives floor 10.
  - `theFloorFollowsTheFontScale`: title font 11 at scale 0.8 (set as `RichTitleResolverScaleTest` does) gives floor 8.8.
  - `aBadgeIsNeverAValueRun`: a `BadgeRun` gives `isValueRun()` false.
  - `anUnmarkedRunHasNoCompactTextOrFloor`: `isValueRun()` false, compact null, floor 0.
  - `contentsWithTheSameFieldsAreEqual`: two `RunContent.value(...)` built alike are equal with equal hash codes. Changing the compact text or the floor makes them unequal.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleResolverValueRunTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `./mvnw -o test -pl core -Dtest="RichTitleResolver*Test,ChartRichTitle*Test"`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title value runs carry their compact text and floor`.

### Task 4: The fit order (C1-C4, Q1, Q1b, Q3)

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleFit.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleLayout.java`
- Test:
  - create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleFitTest.java` (no Spring). Copy the helpers it needs from `RichTitleLayoutTest`, and add `value(cell, text, compact, font, floor)`, which puts a `RunContent.value(...)` in the content map;
  - `RichTitleLayoutTest`.

**Interfaces:**
- Consumes `RunContent.isValueRun()`, `getCompactText()` and `getFloor()` (Task 3).
- **Package-private nested classes.** `RichTitleLayout.Seg` and `RichTitleLayout.Line` become package-private static nested classes.
- **`Seg` gains:**
  - `boolean valueRun`, `String fullText`, `String compact`, `float floor`, `Font ownFont` (set in `measure`);
  - `void measureText(TextMeasurer m)`: width, height and ascent from its text and font, as `measure` does for text.
- **`Line` gains** `int minHeight` and `int minAscent`. `update()` takes the larger of each.
- **Fitting.** `static void fit(RichTitleLayout.Line line, int avail, TextMeasurer m)` in `RichTitleFit` applies C1 to one drawn line.
  - It replaces `ellipsize`: `layout` calls it for each line of an item, with `avail = item.width - item.l - item.r`.
  - At its start, a line wider than `avail` keeps its height and ascent as `minHeight` and `minAscent`, so fitting never moves the baseline or changes a row's height.
- **The cut** keeps the longest prefix with at least one visible character, then `…`. The prefix has trailing whitespace stripped, and the longest one is found by binary search, as today. A label whose best prefix keeps no visible character is removed.
- **Sizes** for a value run, largest first:
  - its own size;
  - each whole pixel below it that is still above the floor;
  - the floor.

  A run whose own size is at or below the floor has only its own size. Fonts come from `ownFont.deriveFont(size)`.
- **Order** (code, because the order is the point):

```
fit(line, avail):
  if line.width <= avail: return
  zones = line.runs split at value segs; zone k = (its value v_k, null for k = 0; the segs after v_k up to the next value)
  for k = last .. 0:
    while zone k has a label (a TEXT seg that is not a value run):
      L = its last label
      if cut(L, avail - (line.width - L.width)) fits: return
      remove L; if zone k still has a label P before L, remove every SYMBOL and BADGE seg between P and L
      if line.width <= avail: return
    if v_k != null:
      if size(v_k, fullText) fits: return            // largest fitting size, else the last (smallest) size
      if v_k.compact != null and size(v_k, compact) fits: return
    dropped = false
    while zone k has a SYMBOL or BADGE seg and line.width > avail: remove the last one; dropped = true
    if dropped and v_k != null:                      // the value takes back the room
      if not size(v_k, fullText) fits and v_k.compact != null: size(v_k, compact)
    if line.width <= avail: return
  // still too wide: the cell clips; a value run is never cut
```

- [ ] **Step 1: Write the failing tests** in `RichTitleFitTest`. Each uses one FILL column, one BASELINE row and one cell.
  - `aLabelGoesBeforeTheValueShrinks` (Q1): the cell holds value `"$4.82M"` F30 floor 10, badge `"12.4%"` F10 and text `"vs Q2"` F10, natural width 168. At width 140 the runs are `["$4.82M", "12.4%"]`, the value at size 30, and the line is 135 wide.
  - `theValueShrinksBeforeTheBadgeDrops` (Q3): the same at 120. The value is at size 25, the badge is kept, and the line is 120 wide.
  - `fittingKeepsTheLinesHeightAndBaseline` (C1): the same at 120.
    - The line's height is 37 and its ascent 30, as at 400.
    - The value run's top is 5.
    - `getRowHeights()[0] == 37`.
  - `aDroppedBadgeGivesItsRoomBackToTheValue`: the same at 60. The runs are `["$4.82M"]` at size 20, and the line is 60 wide.
  - `theCutStopsAtTheValue` (Q1b): `"Revenue reached "` F10, value `"$4.82M"` F20 floor 10, and `" this quarter"` F10, at 120.
    - The runs are `["Revenue reached ", "$4.82M"]`, the value at size 13.
    - No run ends in `…`, and the line is 119 wide.
  - `eachValueIsAStopInTurn`: `"Sales "` F10, value `"$4.82M"` F20 floor 10, `" / "` F10, value `"$1.10M"` F20 floor 10 and `" net"` F10, at 120.
    - The texts are `["Sales ", "$4.82M", "$1.10M"]`, at sizes 20 and 10.
    - The line is 120 wide.
  - `atItsFloorAValueGoesCompactAtTheLargestSizeThatFits` (C4): value `"$4,823,117"` F30 floor 10, compact `"$4.82M"`, alone, at 45. The text is `"$4.82M"` at size 15, 45 wide.
  - `aValueWithoutACompactFormClipsAndIsNeverCut`: the same with compact null. The text is `"$4,823,117"` at size 10, 50 wide, with no `…`.
  - `aValueAtOrBelowItsFloorNeverChangesSize`: value `"$4,823,117"` F10 floor 11, compact `"$4.82M"`.
    - At 45: `"$4.82M"` at size 10.
    - At 400: `"$4,823,117"` at size 10.
  - `patternBCutsBackToWestAndDropsTheFlatSymbol` (Q3). The cell holds, all F10:
    - the runs of `gallery-s3.xml` pattern B, row 1: `"North 12,480"`, symbol `UP`, `"3.1%   South 9,115"`, symbol `DOWN`, `"1.2%   West 20,307"`, symbol `FLAT` and `"0.0%"`;
    - natural width 302.

    At 260 there are 5 runs; the last is `"1.2%   West 20,…"`; exactly one run ends in `…`; and the line is 258 wide.
  - `aLineWithoutLabelsDropsSymbolsAndBadgesFromTheEnd`: symbol `UP`, badge `"OK"` and symbol `DOWN`, all F10, natural 54. At 20 only the `UP` symbol is left.
  - `aLabelThatCannotKeepACharacterGoes`: `"ABC"` F10 then `" xyz"` F10, at 17. The runs are `["ABC"]`.
  - `aFractionalSizeStepsDownToWholePixels` (C3): a value whose font is `F10.deriveFont(22.4f)`, text `"$4.82M"`, floor 10, alone, at 60. Its font's `getSize2D()` is `20f`.
  - In `RichTitleLayoutTest`, `aBadgeTooWideForItsLineIsDropped` replaces `aLineOfOnlyBadgesIsNeverCut`:
    - a badge `"OK"` F10 in a fill cell at 20 leaves a line with no runs, 20 tall;
    - the cell is still in `getCells()`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleFitTest,RichTitleLayoutTest"`.
- [ ] **Step 3: Implement** per Interfaces. `measure` fills the new `Seg` fields from the content. `layout` calls `RichTitleFit.fit` where it called `ellipsize`, and `ellipsize` goes.
- [ ] **Step 4: Run, expect PASS.** `./mvnw -o test -pl core -Dtest="RichTitle*Test,ChartRichTitle*Test,TitleInfoRichTitleTest,VSChartModelRichTitleTest"`.
  - Every other existing ellipsis test keeps its assertions (`theEllipsisCutsTheLastTextRunNeverABadge`, `aLongRunEllipsizesWithFewMeasurements` under 40 calls, and so on).
  - A failure is a bug unless the test asserts the old single-run cut. List each such test in the report.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title lines give way label by label, value runs shrink and go compact, symbols drop whole`.

### Task 5: Wrap, up to 2 lines (Q4, C5-C9)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleLayout.java`, `RichTitleFit.java`
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleWrapTest.java` (no Spring; helpers as in `RichTitleFitTest`)

**Interfaces:**
- Consumes `TitleCell.getMaxLines()` (Task 1) and `RichTitleFit.fit` (Task 4).
- Produces `static List<RichTitleLayout.Line> wrap(RichTitleLayout.Line line, int avail, TextMeasurer m)` in `RichTitleFit`. It returns one or two unfitted lines; a split text run becomes one segment per line, with the same font and colour (C9).
- **In `layout`, per item, in order** (hide-when-narrow has already run):
  1. **Wrap.** An item wraps when all of these hold:
     - `cell.getMaxLines() == 2`;
     - its columns include a FILL column (C8);
     - an authored line is wider than `avail`.

     Each authored line wraps on its own (C7).
  2. **Fixed-row rule (C6).** If the row cannot hold the wrapped content (`t + b + sum of line heights`), the item keeps its unwrapped lines.
     - A single row with height > 0 holds up to its height.
     - A spanning cell whose last row is fixed holds the sum of the spanned rows' heights (AUTO rows count 0), plus `ROW_GAP` for each gap between two rows of height > 0.
     - An AUTO row, or a span ending in one, holds anything.
  3. **Fit.** Every line is fitted (Task 4), and `item.contentH` is recomputed from the lines.
- **Break candidates (C5):**
  - a run of spaces inside a TEXT seg that is not a value run; the spaces are drawn on neither line;
  - between seg i−1 and seg i, when seg i is a SYMBOL or BADGE and seg i−1 is not a SYMBOL;
  - between seg i−1 and seg i, when seg i−1 is a BADGE.

  Never inside a value run, between two TEXT segs that touch with no space at the join, or right after a SYMBOL.
- **Choosing** (code, because the choice is the point):

```
wrap(line, avail):
  if line.width <= avail: return [line]
  for each candidate: w1, w2 = widths of the two lines it makes (Line.update())
  if some candidate has w1 <= avail and w2 <= avail:
    take the one with the smallest max(w1, w2); on a tie the later one          // even lines
  else if some candidate has w1 <= avail: take the latest one                    // line 2 is fitted
  else if the first seg is a plain TEXT seg whose first word alone is wider than avail:
    line 1 = the longest prefix of that word that fits (at least one letter); line 2 = the rest
  else if there is a candidate: take the first (line 1 holds one unbreakable piece and is fitted)
  else: return [line]
```

- [ ] **Step 1: Write the failing tests.** Unless a test says otherwise: one FILL column, one AUTO BASELINE row, a cell with `setMaxLines(2)`, all text F10.
  - `evenLinesBalanceTheBreak` (Q4): `"Open deals by stage and owner, fiscal year 2027 to date"` at 200.
    - The lines are `"Open deals by stage and owner,"` (150) and `"fiscal year 2027 to date"` (120).
    - `getRowHeights()[0] == 28`.
  - `aTieTakesTheLaterBreak`: `"abc de fgh"` at 45 gives `"abc de"` and `"fgh"`.
  - `aThirdLinesWorthFillsLineOneAndCutsLineTwo`: `"alpha beta gamma delta epsilon"` at 60 gives `"alpha beta"` and `"gamma delta…"`.
  - `aValueRunMovesToLineTwoWhole`: `"Revenue reached "` then value `"$4.82M"` F20 floor 10, at 100. Line 1 is `"Revenue reached"` (75); line 2 is `"$4.82M"` at size 20.
  - `noBreakBetweenTouchingTextRuns`: `"abc"` and `"def"` as two runs at 20. One line.
  - `noBreakRightAfterASymbol`: `"Revenue"`, symbol `UP`, then `"3.1%"`, at 40. Line 1 is `["Revenue"]`; line 2 is `[symbol, "3.1%"]`.
  - `aBreakAfterABadgeIsOffered`: `"Net"`, badge `"12.4%"`, then `"vs Q2 2026"`, at 70. Line 1 is `["Net", "12.4%"]` (60); line 2 is `["vs Q2 2026"]` (50).
  - `aLongWordBreaksBetweenLettersOnLineOne`: `"Supercalifragilistic is long"` at 50 gives `"Supercalif"` and `"ragilisti…"`.
  - `eachAuthoredLineWrapsOnItsOwn` (C7): `"abc de fgh"`, then the same text with `breakBefore`, at 45. The lines are `"abc de"`, `"fgh"`, `"abc de"` and `"fgh"`.
  - `onlyACellInAFillColumnWraps` (C8):
    - columns AUTO and FILL; cell (0,0) in the AUTO column holds `"abc de fgh"` with `setMaxLines(2)`, and (0,1) holds `"x"`. At width 40, (0,0) has 1 line;
    - a cell (0,0) with `colSpan` 2 over the same columns holding `"abc de fgh"`, at 45, has 2 lines.
  - `theRowGrowsByLineTwoAndKeepsLineOnesBaseline`: columns FILL and AUTO; (0,0) holds `"abc de fgh"` with maxLines 2, and (0,1) holds `"Q3"` F20, at 81.
    - `getRowHeights()[0] == 38`.
    - In (0,0), line 0's top is 10 and line 1's top is 24.
  - `aFixedRowTooShortForTwoLinesKeepsOneLine` (C6): `row(20, BASELINE)`, `"abc de fgh"` at 45. One line, `"abc de f…"`, and the row is 20.
  - `aTallEnoughFixedRowWraps`: `row(28, BASELINE)`, the same. Two lines.
  - `aWrappedRunIsOneDrawnRunPerLine` (C9): `"abc de fgh"` at 45. Each line holds one run with the source run's font and colour.
  - `aZeroWidthLaneTerminates` (Review Focus 5): the cell holds `"Revenue reached "`, value `"$4.82M"` F20 floor 10 compact `"$4.8M"`, badge `"12.4%"` and `" this quarter"`.
    - `layout(0)` and `layout(1)` return.
    - Every run's width is ≥ 0, and no value-run text contains `…`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleWrapTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `./mvnw -o test -pl core -Dtest="RichTitle*Test,ChartRichTitle*Test,TitleInfoRichTitleTest,VSChartModelRichTitleTest"`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title cells wrap to two even lines and their rows grow`.

### Task 6: Height at a width and the kept fitted title (C10, C11)

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/ResolvedTitleCache.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java`
- Test: `ChartRichTitleResolveTest`

**Interfaces:**
- Consumes `RichTitleResolver.content` and the content-taking `resolve` (Task 3), and `RunContent.equals` (Task 3).
- Produces `public final class ResolvedTitleCache`:
  - `ResolvedRichTitle get(RichTitle rt, Map<String, RunContent> content, Insets insets, int laneWidth, int minLaneHeight, int authorHeight, boolean dark, Supplier<ResolvedRichTitle> resolve)`.
  - It returns the kept result for an equal key. Otherwise it calls `resolve` and keeps the result under a key that holds `rt.clone()`, a copy of the map and a copy of the insets, then returns it.
  - It keeps the 4 most recently used entries and is synchronized.
- Produces on `ChartVSAssemblyInfo`:
  - `public int getTitleHeight(int objectWidth)`: for an active rich title without an author height, `resolveRichTitle(getRichTitleLaneWidth(objectWidth)).getLaneHeight()`; otherwise exactly `getTitleHeight()`.
  - `public int getTitleHeightAtLane(int laneWidth)`: the same, taking a lane width.
  - `resolveRichTitle(int laneWidth, boolean dark)` builds the content each call and lays out through a `transient ResolvedTitleCache`. The cache is created lazily, and `clone(boolean)` sets the copy's to null.
  - `getTitleHeight()` keeps its meaning: the stored pixel width.
  - A resolved title is read-only for consumers. Only `RichTitleResolver` calls `setLaneHeight` or `setOffsetY`.

- [ ] **Step 1: Write the failing tests** in `ChartRichTitleResolveTest`. Use a marked chart whose rich title is one FILL column holding one cell with `setMaxLines(2)` and a run of about 60 characters.
  - `theHeightFollowsTheWidthOnceTheTitleWraps`: `getTitleHeight(200) > getTitleHeight(2000)`, and `getTitleHeight(getPixelSize().width) == getTitleHeight()`.
  - `aPlainChartIgnoresTheWidth`: with no rich title, `getTitleHeight(w) == getTitleHeight()` for w = 100, 400 and 2000.
  - `anAuthorHeightIgnoresTheWidth` (Review Focus 4): with `setUserTitleHeight` and height 40, `getTitleHeight(100) == getTitleHeight(2000) == getTitleHeight()`.
  - `theSameKeyReturnsTheSameObject`: `assertSame(resolveRichTitle(300), resolveRichTitle(300))`.
  - `aChangedValueOrLookMisses` (Review Focus 3). Each is a different object from the first lookup:
    - a lookup at another width;
    - one after the run's value changes in place, which shows the new text;
    - one with the other `dark`;
    - one after the cell's `setMaxLines(1)` in place.
  - `aCloneStartsWithAnEmptyCache` (Review Focus 3):
    - after a lookup at 300 on the original, the clone's lookup at 300 is a different object with equal geometry;
    - changing the clone's run value leaves the original's next lookup unchanged.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=ChartRichTitleResolveTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `./mvnw -o test -pl core -Dtest="ChartRichTitle*Test,RichTitle*Test,VSChartModelRichTitleTest,TitleInfoRichTitleTest"`.
  - Grep `setLaneHeight\|setOffsetY` under `core/src/main/java`. Only `RichTitleResolver` should match; report the result.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title height at a given width, with the fitted title kept`.

### Task 7: Every view and output at the width it draws (C10)

**Files:**
- Modify:
  - `core/src/main/java/inetsoft/web/viewsheet/model/chart/VSChartModel.java` (~62, ~801-811)
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/VSUtil.java` (`getContentSize`, ~581-616)
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/AnnotationVSUtil.java` (~1214)
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/VsToReportConverter.java` (`addChart`, ~1766-1776)
- Test: `VSChartModelRichTitleTest`, `VsToReportConverterRichTitleTest`, `RichTitleExportTest`

**Interfaces:**
- Consumes `getTitleHeight(int objectWidth)` and `getTitleHeightAtLane(int laneWidth)` (Task 6).
- **The width each site draws at,** confirmed at `e1702f7ae5`. The rule: the band and the plot come from one height at one width.

| Site | Width it draws at | Change |
|---|---|---|
| `VSChartModel` ~62, titleFormat height | `(int) getObjectFormat().getWidth()` (layout size, else pixel size) | `info.getTitleHeight((int) getObjectFormat().getWidth())` |
| `VSChartModel` max mode (~807-810) | `maxSize.width` | inside `if(model.richTitle != null)`, also give `model.titleFormat` the height `info.getTitleHeight(maxSize.width)`, keeping its width |
| `VSUtil.getContentSize` ~612, the plot for the browser and the viewer | `maxsize.width`, else `size.width`, taken before the borders come off | `getTitleHeight(<that width>)` |
| `AnnotationVSUtil` ~1214 | as `getContentSize` with no maxsize: `getLayoutSize()` when it is not zero, else `getPixelSize()` | `getTitleHeight(<that width>)` |
| `VsToReportConverter.addChart` 1770, print | the lane `addChartTitle` draws: `cbounds.width - padding.right - insets.left - insets.right`, with `insets = cinfo.getRichTitleInsets()` | `theight = cinfo.getTitleHeightAtLane(<that lane>)` when the rich title is active; `addChartTitle` resolves at the same lane, so both get one cached object |
| `AbstractVSExporter` 1603-1606, 1672, 2395 and 2744 (through `getTitleHeight(info)` at 4047); `PDFVSExporter` 406; `SVGVSExporter` 153; `VGraphPair.getImage` 2861 | the stored pixel width: the band is drawn at `info.getPixelSize().width` (1594, 1614), and the plot pair at 1656 uses `getContentSize(chart, null)` | none: these already agree, because `getTitleHeight()` is at the stored width |
| `RichTitleDialogService` 125 | the copy's pixel width | none |

- **Untouched.** Non-chart calls stay as they are: `AbstractVSExporter` 1130 and 2992, `PDFVSExporter` 843 and 854, `SVGVSExporter` 420, and `VsToReportConverter` 1106 and 1534.

- [ ] **Step 1: Write the failing tests:**
  - In `VSChartModelRichTitleTest`, use a wrapping title as in Task 6. Set the layout size narrower than the pixel size, as `theTitleIsLaidOutAtTheLayoutSizesLane` does.
    - `theBandIsTheLaneHeightAtTheDrawnWidth`:
      - the model's title format height equals its rich title's lane height (read them as `theTitleFormatHeightIsTheLaneHeight` does);
      - it differs from `info.getTitleHeight()`.
    - `thePlotIsSizedWithTheSameBand`: `VSUtil.getContentSize(chart, null).height` equals the layout height, less the borders, less the model's title format height.
    - `maxModeResizesTheBand`: with a max size wider than the pixel size, the title format height equals the max-mode rich title's lane height. It is smaller than at the pixel size, because the title no longer wraps.
  - In `VsToReportConverterRichTitleTest`, `aWrappingTitleSizesThePlotWithTheBandItDraws`. The chart's print box is narrower than its pixel width, so the title wraps only in print.
    - The `RichTitlePainter`'s title has lane height `theight`.
    - The chart's layout size height is the box height less that same `theight`.
  - In `RichTitleExportTest`, `anExportDrawsTheBandItOffsetsThePlotBy`: for a title that wraps at the chart's pixel width, read the drawn title through the hook the existing tests use. Its lane height equals `info.getTitleHeight()` and is taller than one line.
- [ ] **Step 2: Run, expect FAIL** (the export test may already pass; say so). `./mvnw -o test -pl core -Dtest="VSChartModelRichTitleTest,VsToReportConverterRichTitleTest,RichTitleExportTest"`.
- [ ] **Step 3: Implement** per the table.
- [ ] **Step 4: Run, expect PASS.** The same three classes, plus the byte-check classes unchanged: `./mvnw -o test -pl core -Dtest="TitleInfoTest,VisibleDesignValueRoundTripTest,TitleLaneHeightRowTest,VSChartModelTitleLaneTest,ChartAutoTitleTest,ChartRichTitle*Test,RichTitle*Test"`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title band and plot sized at the width each view and print draws`.

### Task 8: Drafts carry wrap and value run

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDraft.java`, `RichTitleDrafts.java`
- Modify in `web/projects/portal/src/app/vsobjects/dialog/rich-title/`: `rich-title-draft.ts`, `rich-title-draft-ops.ts`
- Test: `RichTitleDraftsTest`, `rich-title-draft-ops.spec.ts`

**Interfaces:**
- Consumes Task 1's model.
- **Java:**
  - `RichTitleDraft.Cell` gains `isWrap()` and `setWrap(boolean)`; `RichTitleDraft.Run` gains `isValueRun()` and `setValueRun(boolean)`.
  - `fromCell` sets `wrap` to `maxLines == 2`; `toCell` sets `maxLines` to `wrap ? 2 : 1`.
  - `fromRun` sets `valueRun` to `run.isValueRun()`. `fillText` calls `run.setValueRun(r.isValueRun())`, which a badge ignores. Symbols never get it.
- **TS:**
  - `RichTitleCellDraft.wrap?: boolean` and `RichTitleRunDraft.valueRun?: boolean`.
  - `convertRun(run, type)` sets `valueRun = false` when the new type is not `"text"`.
  - New `export function spansFillColumn(draft: RichTitleDraft, cell: RichTitleCellDraft): boolean`: true when any column from `cell.col` to `cell.col + cell.colSpan - 1` has width `"FILL"`.

- [ ] **Step 1: Write the failing tests:**
  - In `RichTitleDraftsTest`:
    - `wrapAndValueRunRoundTrip`: a title with a wrap cell and a value run. The draft's JSON has `"wrap":true` and `"valueRun":true`, and `toRichTitle` gives a title equal to the original.
    - `aSlice4DraftConvertsAsBefore` (Review Focus 1): a draft JSON without either key gives cells with `getMaxLines() == 1` and runs with `isValueRun()` false. It equals the title the same JSON gave at `e1702f7ae5`.
    - `aBadgeDraftWithValueRunStoresNone`: the badge's `isValueRun()` is false, and its XML has no `valueRun`.
  - In `rich-title-draft-ops.spec.ts`:
    - `convertRun clears valueRun when a text run becomes a badge or a symbol`. Converting text to text keeps it.
    - `spansFillColumn`: false for a cell in an AUTO column, true in a FILL column, and true for a span from AUTO into FILL.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleDraftsTest` and `npx ng test portal --include="**/rich-title-draft-ops.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `RichTitleDialogServiceTest` and `ChartRichTitleApplyTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title drafts carry wrap and value run`.

### Task 9: Dialog controls (C13)

**Files:**
- Modify in `web/projects/portal/src/app/vsobjects/dialog/rich-title/`: `rich-title-run-pane.component.html`, `.ts`, `.spec.ts`; `rich-title-cell-pane.component.html`, `.ts`, `.spec.ts`

**Interfaces:**
- Consumes `valueRun`, `wrap` and `spansFillColumn` (Task 8).
- **Run pane.** Only when `run.type === 'text'`, add a checkbox before "Hide when empty":
  - id `rich-title-value-run`, label `_#(js:Value run: shrink to fit, never cut off)`;
  - `[checked]="!!run.valueRun"`;
  - `setValueRun(on: boolean)` sets it and emits `changed`, like `setHideWhenEmpty`.
- **Cell pane.** After "Hide when narrow", add a checkbox:
  - id `rich-title-wrap`, label `_#(js:Wrap, up to 2 lines)`;
  - `[checked]="!!cell.wrap"` and `[disabled]="!canWrap"`;
  - wrap it in a `<span [attr.title]="canWrap ? null : wrapTitle">`, and give the input the same `[attr.title]`, as the Highlight region's cap button does;
  - `get canWrap(): boolean` is `spansFillColumn(this.draft, this.cell)`;
  - `wrapTitle = "_#(js:Only cells in a fill column wrap)"`;
  - `setWrap(on: boolean)` sets it and emits `changed`;
  - when the box is disabled, the stored value is kept.

- [ ] **Step 1: Write the failing tests:**
  - In `rich-title-run-pane.component.spec.ts`:
    - `the Value run box shows only for a text run`: it is absent for a badge and a symbol;
    - `checking Value run sets it and emits changed`.
  - In `rich-title-cell-pane.component.spec.ts`:
    - `Wrap is enabled in a fill column`;
    - `Wrap is disabled with the tooltip outside a fill column and keeps a stored true`: the span's `title` is `"_#(js:Only cells in a fill column wrap)"`;
    - `Wrap is enabled for a span reaching a fill column`;
    - `checking Wrap sets it and emits changed`.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/rich-title-*-pane.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `rich-title-dialog.component.spec.ts`. Run `npx eslint` on each changed `.ts` file.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title dialog: value run and wrap up to 2 lines`.

### Task 10: Verification and hand check

**Files:** none change unless a check fails. A failure goes back to its task's implementer.

- [ ] **Step 1: Core and exports.**
  - `./mvnw -o test -pl core -Dtest="RichTitle*Test,ChartRichTitle*Test,TitleInfoRichTitleTest,VSChartModelRichTitleTest,VsToReportConverterRichTitleTest,ComposerObjectServiceTest,ChartPropertyDialog*Test,ToneTest,SymbolShapeTest,ResolvedRunJsonTest,ExporterDarkOptOutTest,CardTintExportTest,RunHighlightTest,TextHighlightUnsetVariableTest,CompactNumberTest,ExtendedDecimalFormatTest"`. Expected: `Tests run: N, Failures: 0, Errors: 0`, with N > 0.
  - Then reinstall core in the private repo and run `RichTitleOfficeExportTest`.
- [ ] **Step 2: Byte check (anti-goals).** `TitleInfoTest`, `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest` and `ChartAutoTitleTest` pass unchanged.
- [ ] **Step 3: Web.**
  - From `web/`, `CI=true npx ng test portal`: all pass. Compare any failure with a run on `e1702f7ae5` before calling it pre-existing.
  - `npx eslint` on every changed `.ts` file.
- [ ] **Step 4: Hand check.** Follow slice 4's `E:/Temp/rich-title-s4-2026-12-11/handcheck/` brief. Write this slice's brief and report in `E:/Temp/rich-title-s5-2026-12-11/handcheck/`.
  - **Before building:**
    - run `netstat -ano | grep -E ":(8080|8081|5005|18380|18381|47683) .*LISTEN"`, `jcmd <pid> VM.command_line` and `ListAgents`;
    - use a free port (18380 by default), and never stop a server this session did not start.
  - **Build and start:**
    - delete `web/target/generated-resources/ng`, then `./mvnw -o package -pl core,web,server`;
    - start `spring-boot:run` with `singleNode: false` and the private home `E:/StyleBI/git-worktree/_scratch/83691/home`;
    - import test dashboards only into a new folder `Rich Title S5/`.
  - **Check** in the composer and the viewer, light and dark, and save screenshots in the handcheck folder. Pixel checks use the lane each view draws: viewer lanes differ from the composer's by density.
    - **Pattern A** with its headline as a numeric value run (`$#,##0`), narrowed in steps:
      - "vs Q2" goes first;
      - the value shrinks while the badge stays;
      - the value goes compact (`$4.82M`) and grows back;
      - the badge drops.
    - **Pattern B at a 376 px lane** ends in "West 20,…" with no half symbol.
    - **The subtitle** "Open deals by stage and owner, fiscal year 2027 to date" with Wrap:
      - it breaks into even lines and the row grows;
      - the plot moves down with no overlap and no gap.
    - **The same breaks and heights** in PDF, PNG, Excel, PowerPoint, HTML and print.
    - **A wrapping title** in a device layout, in scale to screen and in max mode: no overlap or gap above the plot.
    - **A wider browser font** clips at the cell edge and does not re-wrap.
    - **The dialog:**
      - "Value run" shows only on text runs;
      - "Wrap, up to 2 lines" is disabled with its tooltip outside a fill column.
    - **A plain chart** is unchanged.
  - Stop the server this session started, by its PID.
- [ ] **Step 5: Final whole-branch review** (controller, most capable model) over `e1702f7ae5..HEAD`. Fix the issues it confirms through their tasks' implementers. The branch stays local.
