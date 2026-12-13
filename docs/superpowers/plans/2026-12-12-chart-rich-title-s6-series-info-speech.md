# Chart Rich Title, Slice 6 (Series Colours, Info Symbol and Footnote, Spoken Sentence) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A rich title gains three things:
- coloured words that take the exact colour the chart's plot gives a series;
- an info symbol that is a real button with a tooltip, left out of exports or printed as a footnote band inside the chart;
- one spoken sentence for screen readers and export alternative text.

**Architecture:**
- **Model.** `RunColor` gains a series kind keyed by a new `SeriesKey`. `SymbolShape` gains `INFO`, `SymbolRun` a `tooltip`, `RichTitle` an `altText` and an `infoFootnote` flag.
- **Presence.** Hide-when-empty series runs ask the chart's data (sandbox) whether their series is there, before anything lays the title out.
- **Colours.** A new `ChartSeriesTable` (graph package) harvests the built graph's colour frames. The chart keeps it as a `SeriesColors` (an interface in the rich-title package), and the resolver looks colours up through it. The chart-areas reply carries the re-resolved title to the browser. Exports and print take the table of the plot they just built.
- **Info.** The resolver carries tooltip and label into the resolved run. The browser draws a button with the existing tooltip directive. Exports resolve with info symbols left out. A footnote painter draws the notes band, and the export plot shrinks for it.
- **Speech.** `RichTitleSpeech` builds the sentence. It goes to the browser model, HTML `alt`, tagged PDF `/Alt`, and Excel/PowerPoint picture descriptions.
- **Dialog.** Drafts, the preview model (series list, legend offer, sentence) and the apply event (hide the colour legend) carry the new fields; new dialog controls.

**Tech Stack:** Java 21 (core), JUnit 5 with Spring test context, Jackson, Java2D, Apache POI; Angular 21 standalone components, Vitest.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-12-chart-rich-title-s6-series-info-speech-design.md` (the slice 6 design; Q1-Q7, P1-P6 and C1-C17 below refer to it). It builds on the Phase 1 and slice 2-5 designs in the same folder. Implementers read the slice 6 design in full and the sections it names.

## Global Constraints

- **Workspace:** only `E:/StyleBI/git-worktree/feature-83691` (community repo, branch `feature-83691`, slice 6 base `4b4f7f56f8`). No push, no PR, no Redmine or GitHub posts.
- **Commits:** implementers never run `git add`, `git commit` or `git stash`. The controller commits each task after its review.
  - Messages start with `Feature #83691, ` and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
  - Use separate `git -C <path>` commands, never `&&`.
- **Gate:** the chart's own mark. On the server `VizContext.of(info).modern` (`isRichTitleActive()`); in the browser `model.vizModern`.
- **Anti-goals (design §2).** The slice fails if any of these happen:
  - A chart without a rich title changes in any byte: XML, model JSON, chart-areas reply JSON, title height, plot size, export or print output. It does no extra work either: no early query and no series table.
  - A bound word shows a colour the plot doesn't give its series, or a palette colour for an absent series.
  - A rich title's layout changes when the chart-areas reply arrives. Only colours may change.
  - The info button is unreachable by mouse (strip) or by keyboard (accessibility mode on or off).
  - An info icon appears in an export, or the footnote band overlaps the plot or leaves the chart's bounds.
  - The legend changes without the author clicking "Hide legend" and pressing OK.
  - A screen reader reads the runs one by one.
- **XML names** (each written only when set; a title without them writes slice 5's XML):
  - `<richTitle infoFootnote="true">`, after `runIdMark`.
  - `<altText><![CDATA[…]]></altText>`, the first child of `<richTitle>`.
  - `<symbol shape="info">` with `<tooltip><![CDATA[…]]></tooltip>` after `<driver>`.
  - A series colour in `fg`:
    - `series:m=<A>` for a measure;
    - `series:f=<F>;v=<V>` for a value;
    - `series:f=<F>;v=<V>;m=<A>` for a value of a multi-style chart.
    - Each part is `URLEncoder.encode(s, UTF_8)`. Parts are separated by `;` and keys are `m`, `f`, `v`.
    - Malformed text (missing `v` with `f`, neither `m` nor `f`, a bad escape) loads as no colour.
- **Values as text:** a series value is stored, compared and listed as `SeriesKey.text(Object)`, which is `Tool.getDataString(value)` (null for null). One helper everywhere.
- **Drafts:**
  - Java: `RichTitleDraft.altText` (`String`, null = none) and `infoFootnote` (`boolean`); `RichTitleDraft.Run.tooltip` (`String`). `Run.foreground` carries the series string as written in XML.
  - TS: `altText?: string | null` and `infoFootnote?: boolean` on `RichTitleDraft`; `tooltip?: string | null` on `RichTitleRunDraft`.
  - A slice 5 draft without these keys converts exactly as before.
- **JSON names** (every new field `@JsonInclude(NON_NULL)`, so plain charts and non-info runs write nothing new):
  - `ResolvedRun.tooltip` and `ResolvedRun.label`;
  - `VSChartModel.richTitleSpoken`;
  - `SetChartAreasCommand.richTitle`;
  - `RichTitlePreviewModel`: `series`, `colorLegendShown`, `legendOffer`, `spoken`, `footnoteNote`.
- **UI strings** (exact), as `_#(js:<text>)`. Non-ASCII stays outside macros.
  - `Info`, `About`, `Tooltip`, `Series`, `Measures`
  - `Add a dot before it`
  - `Series colours are most reliable with a fixed colour mapping.`
  - `Spoken sentence`, `Export info text as footnote`, `Exports add the info text as a footnote.`
  - `Every colour in the chart is named in the title.`, `Hide legend`
  - `The colour legend will be hidden when you press OK.`, `Undo`
- **Catalog words** (lower-case keys with no bundle entries, as slice 3's "up"/"down"): `thousand`, `million`, `billion`.
- **Style:**
  - No comments in `.html` templates. Code comments are short clauses. No ticket, design-doc or mockup references in code comments.
  - Tooltip text reaches `[wTooltip]` HTML-escaped, because the directive renders strings as `innerHTML`.
- **Java tests:**
  - Every new class has `@Tag("core")`.
  - A class reaching `Common`, `SreeEnv`, `VizContext`, `VSCompositeFormat`, `TableFormat`, `ExtendedDecimalFormat`, `Catalog` or `Tool` uses the Spring header of `RichTitleTextTest`, or that of `ChartRichTitleResolveTest` if it needs `LibManagerTestConfiguration`.
  - Sandbox-backed classes use the header and `RuntimeViewsheetExtension` setup of `ChartRichTitleApplyTest` (`TEST_GraphRender`, `Chart1`, `@Tag("integration")` too).
  - Run each new class on its own.
- **Layout tests** use `FakeTextMeasurer`. A run is `chars × size / 2` wide, `size + 4` tall, ascent `size`, cap `0.7 × size`. `F10`/`F20` as in `RichTitleLayoutTest`; at `F10` a symbol is 8 wide with set-off 3.
- **Commands,** from the worktree root:
  - Core: `./mvnw -o test -pl core -Dtest=<Class>`.
  - xml-formats: first `./mvnw -o install -pl core -DskipTests -Dmaven.repo.local=E:/StyleBI/git-worktree/_scratch/83691/m2 -Dmaven.repo.local.tail=E:/StyleBI`, then `./mvnw -o test -pl utils/inetsoft-xml-formats -Dtest=<Class>` with the same two flags.
  - Web, from `web/`: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`.
  - Never `npx vitest` directly. Never the full TL suite. Never install into `E:/StyleBI`. Never two Maven builds in the worktree at once.

## Review Focus

1. **A colour field or value with `;`, `=`, `%`, `+`, spaces or `ü` in it** ("Region=East;x", "a;b=c% ü"). It round-trips through XML, draft and preview, and still finds its colour (Task 1 test `oddCharactersRoundTrip`, Task 12 test `seriesForegroundRoundTrips`).
2. **The author already hid the colour legend** (or uses "Hide legend"). Words keep their colours and the dialog still lists the series: the legend's frames are invisible, so the table must not come from `EGraph.getVisualFrames()` (Task 3 test `aHiddenColourLegendStillGivesColours`).
3. **A brushed chart.** The words take the real series colours, never the dimmed brush colour (Task 3 test `brushingDoesNotDimTheTable`).
4. **Tooltip text with markup** (`<b>x</b> & <img src=x onerror=…>`), typed or produced by an expression over data. It shows as text, never as HTML (Task 7 test `aTooltipWithMarkupShowsAsText`).
5. **A spoken sentence or footnote with parentheses, a backslash or non-ASCII** ("($4.82M) Umsatz \ ü") in a tagged PDF. The file stays valid and the text reads back exactly (Task 9 test `altTextWithParenthesesAndUmlautsReadsBack`).

---

## Order

Task 1 (model, XML) → 2 (presence, hiding) → 3 (series table) → 4 (resolver, export layout) → 5 (spoken sentence) → 6 (viewer server wiring) → 7 (browser: info button, sentence, reply) → 8 (browser: strip, accessibility Tab) → 9 (exports: colours, closed-up titles, alt text) → 10 (footnote band) → 11 (apply, hide legend) → 12 (drafts, preview model) → 13 (dialog controls) → 14 (verification, hand check).

### Task 1: Series keys, the info shape, tooltip, altText and infoFootnote in the model and XML

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/SeriesKey.java`
- Modify in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `RunColor.java`, `SymbolShape.java`, `SymbolRun.java`, `RichTitle.java`
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/SeriesKeyTest.java` (Spring header of `RichTitleTextTest`, since `text` reaches `Tool`); `RichTitleXmlTest`, `SymbolShapeTest`

**Interfaces (produces):**
- `public final class SeriesKey implements Serializable`:
  - Factories: `static SeriesKey measure(String aggregate)`, `static SeriesKey value(String field, String value)` and `static SeriesKey value(String aggregate, String field, String value)`. Each returns null for a null or empty aggregate (measure) or field (value), or a null value.
  - Getters `getAggregate()`, `getField()`, `getValue()`; `boolean isMeasure()` is true when `field == null`.
  - `static String text(Object dataValue)`.
  - `String toAttribute()` gives the part after `series:`. `static SeriesKey parse(String)` reverses it, or returns null.
  - `equals` and `hashCode` over all three.
- `RunColor`:
  - `static RunColor series(SeriesKey key)` (null → null) and `SeriesKey getSeries()`.
  - `resolve(Role, boolean)` returns null for a series.
  - `toAttribute()` gives `"series:" + key.toAttribute()`. `parse` reads it, and returns null when the key is malformed.
  - `equals` and `hashCode` include the series.
- `SymbolShape.INFO`, appended after `FLAT`:
  - `outline()` is a `java.awt.geom.Area`: the ring `Ellipse2D.Float(0.4f, 0.4f, 9.2f, 9.2f)` minus `Ellipse2D.Float(1.2f, 1.2f, 7.6f, 7.6f)`, plus the stem `RoundRectangle2D.Float(4.55f, 4.25f, 0.9f, 3f, 0.9f, 0.9f)` and the dot `Ellipse2D.Float(4.45f, 2.35f, 1.1f, 1.1f)`. An `Area`'s path gives holes the opposite winding, so the default non-zero rule draws it hollow in Java and SVG.
  - `word()` returns `""`. `standsOnBaseline()` is false. `resolve(driver)` returns `INFO`.
  - `of("info", …)` returns `INFO`.
- `SymbolRun`:
  - `DynamicValue2 getTooltip()` (null when unset), `void setTooltipValue(String)` (null or empty clears it) and `String getTooltipValue()`.
  - `String getTooltipText()` is the runtime value as a string, or null.
  - The value is built the way `TextRun` builds its value (`DynamicValue2`, string type).
  - `getDynamicValues()` returns the parent's values, then the tooltip when set.
  - `resetRuntimeValues()` also clears the tooltip's runtime value.
  - XML child `<tooltip>` uses `Tool.cdataText`, like `writeDriver`.
  - `clone` deep-copies the tooltip. `equals` and `hashCode` use its design value.
- `RichTitle`:
  - `DynamicValue2 getAltText()`, `void setAltTextValue(String)` (null or empty clears it), `String getAltTextValue()`, and `String getAltTextText()` (runtime).
  - `boolean isInfoFootnote()` and `void setInfoFootnote(boolean)`.
  - `boolean hasInfo()`: some `SymbolRun` has shape `INFO`. `boolean hasSeries()`: some run's foreground is a series.
  - `getDynamicValues()` returns the runs' values, then `altText` when set. `resetRuntimeValues` clears it.
  - `clone`, `equals` and `hashCode` include both new fields.

- [ ] **Step 1: Write the failing tests:**
  - `SeriesKeyTest`:
    - `measureAndValueKeysRoundTrip`: `parse(measure("Sum(Sales)").toAttribute())` equals the original. The same holds for `value("Region","West")` and `value("Sum(Sales)","Region","West")`.
    - `oddCharactersRoundTrip` (Review Focus 1): aggregate `"Sum(Sales;1)"`, field `"Region=East;x"`, value `"a;b=c% + ü"`.
    - `malformedTextParsesToNull`: `""`, `"q=1"`, `"f=Region"` (no `v`), `"f=%ZZ;v=x"`, `null`.
    - `textUsesTheDataString`: `text(null)` is null and `text("West")` is `"West"`. `text(2024)` equals `Tool.getDataString(2024)`.
  - `RichTitleXmlTest`:
    - `aSeriesColourRoundTrips`: a `TextRun` with `RunColor.series(value("Region","West"))` writes `fg="series:f=Region;v=West"` and parses back equal. Do the same for a measure and for a multi-style value.
    - `anInfoSymbolWithATooltipRoundTrips`: it writes `<symbol id="r1" shape="info"><tooltip><![CDATA[Revenue this month]]></tooltip></symbol>` and parses back equal.
    - `altTextAndInfoFootnoteRoundTrip`: it writes `infoFootnote="true"` and `<altText><![CDATA[Revenue up]]></altText>` as the first child, and parses back equal.
    - `getDynamicValuesIncludesTooltipAndAltText`: the runs' values come first and `altText` last.
    - `resetClearsTooltipAndAltText`: both runtime values are null after a reset.
    - `equalsSeesTheNewFields`: changing the tooltip, `altText`, `infoFootnote` or the series key on a copy makes it unequal.
    - `cloneIsDeep`: the tooltip and `altText` `DynamicValue2` objects are not shared.
    - `defaultsWriteNoOptionalAttributes`: add `"infoFootnote"`, `"<altText"`, `"<tooltip"` and `"series:"` to its list.
  - `SymbolShapeTest`:
    - `infoIsAHollowRing`: `outline()` contains (9.2, 5), (5, 5.5) and (5, 2.9). It does not contain (2, 5) or (8.5, 5).
    - `infoSvgPathDrawsHollowUnderNonZero`: rebuild a `Path2D.Float(WIND_NON_ZERO)` from `svgPath()` with a test helper that reads `M L Q C Z`. The same five points give the same answers.
    - `infoSpeaksNoWordAndSitsLikeTheDot`: `word()` is `""` and `standsOnBaseline()` is false. `of("info", AUTO)` is `INFO`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="SeriesKeyTest,RichTitleXmlTest,SymbolShapeTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same three classes, plus `RichTitleDraftsTest`, `ChartRichTitleInfoTest`, `TitleInfoRichTitleTest` and `TitleInfoTest`. The gallery fixtures round-trip unchanged.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title series keys, info symbol, tooltip and spoken-sentence fields in the model`.

### Task 2: Presence of a series and what hides (C3, C7)

**Files:**
- Modify in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `TitleRun.java`, `SymbolRun.java`
- Create: `core/src/main/java/inetsoft/report/composition/execution/RichTitlePresence.java`
- Modify:
  - `core/src/main/java/inetsoft/report/composition/execution/ViewsheetSandbox.java` (`executeView` ~5603, `updateAssembly` ~6802, `doExecuteData` ~7073, beside `matchRichTitle` ~7175)
  - `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleEvaluation.java` (`evaluate` ~44)
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleHideTest.java` (no Spring) and `core/src/test/java/inetsoft/report/composition/execution/RichTitlePresenceTest.java` (no Spring if `DefaultDataSet` needs none); create the sandbox-backed `core/src/test/java/inetsoft/web/composer/vs/objects/controller/ChartRichTitleSeriesTest.java`

**Interfaces:**
- Consumes `SeriesKey`, `RunColor.getSeries()` and `SymbolRun.getTooltipText()` (Task 1).
- Produces, on `TitleRun`:
  - `SeriesKey getSeries()`: the foreground's series, or null.
  - A runtime `Boolean seriesPresent` with `getSeriesPresent()` and `setSeriesPresent(Boolean)`. It is cleared by `resetRuntimeValues`, copied by `clone`, and never in XML or `equals`.
  - `isHidden()` becomes:
    ```java
    if(!hideWhenEmpty) return false;
    if(getSeries() != null)
       return Boolean.FALSE.equals(seriesPresent) || hasDriver() && isEmptyValue(getDriverValue());
    return isEmptyValue(getDriverValue());
    ```
- Produces, on `SymbolRun`: `isHidden()` for `INFO` is true when `getTooltipText()` is null or blank, and ignores `hideWhenEmpty` and the driver. Other shapes use the parent rule.
- Produces `final class RichTitlePresence`:
  - `static boolean needsPresence(RichTitle rt)`: some run has a series and `isHideWhenEmpty()`.
  - `static Boolean present(SeriesKey key, VSChartInfo cinfo, DataSet data)`:
    - A measure is present when an aggregate the chart binds at runtime (`getRTXFields`, `getRTYFields` and the aesthetic aggregates; `getAggregateRefs()` is fine) has `getFullName()` equal to the key's aggregate.
    - A value is present when `data` has a column headed `key.getField()` and some row's `SeriesKey.text(cell)` equals `key.getValue()`.
    - No data or no such column gives `FALSE`.
- Produces `public void ViewsheetSandbox.updateRichTitlePresence(VSAssembly assembly, RichTitle rt)`:
  - It returns at once unless `needsPresence(rt)`.
  - Guard: a `ThreadLocal<Set<String>>` keyed by absolute name, like `matchingTitles`.
  - It reads the chart's data once, through `getData` with the name `RichTitleSample.isCut(box, objectId)` uses. It sets `setSeriesPresent(present(...))` on every series run with hide-when-empty. A failing read sets null (shown).
- Call sites:
  - right after `matchRichTitle` in `executeView`;
  - right after `matchRichTitle` in `updateAssembly`, unless the assembly's data is being fetched on this thread. `doExecuteData` adds the name to a new `ThreadLocal<Set<String>> fetchingData` around its `updateAssembly(assembly)` call (~7074) and removes it in `finally`;
  - in `RichTitleEvaluation.evaluate`, after `box.matchRichTitle`.

- [ ] **Step 1: Write the failing tests:**
  - `RichTitleHideTest`:
    - `aSeriesRunHidesOnlyWhenAbsent`: a `TextRun` with a series foreground and `hideWhenEmpty`. `setSeriesPresent(false)` hides it; true and null do not, even with a null value.
    - `aSeriesRunWithADriverAlsoHidesOnAnEmptyDriver`: driver `=null` with the series present → hidden.
    - `aSeriesDotWithNoDriverShowsWhilePresent`: a DOT `SymbolRun` with a series, `hideWhenEmpty` and no driver is shown while present and hidden when absent.
    - `aRunWithoutASeriesKeepsTodaysRule`: pins slice 4: a flagged symbol with no driver is hidden; a text run with a null value is hidden.
    - `anInfoSymbolHidesOnABlankTooltip`: null, `""` and `"  "` hide it; `"x"` shows it, also with `hideWhenEmpty` on.
    - `resetClearsPresence`.
  - `RichTitlePresenceTest`:
    - `aValueIsPresentWhenItsColumnHoldsIt`: a `DefaultDataSet` with headers `Region`, `Sales` and rows West and East. West is present and North absent. Field `Area` gives `FALSE`.
    - `aMeasureIsPresentWhenBound`: a `VSChartInfo` binding `Sum(Sales)` gives `TRUE`; `Sum(Profit)` gives `FALSE`.
    - `needsPresenceOnlyForSeriesRunsThatHide`.
  - `ChartRichTitleSeriesTest` (sandbox-backed):
    - First read `Chart1`'s binding in the fixture. If it has no colour field, set one in `@BeforeEach` on a dimension it already binds, through `getVSChartInfo().setColorField(...)`, and re-execute.
    - `anAbsentValueHidesItsRunAfterExecution`: the run is bound to `value(<field>, "NoSuchValue")` with `hideWhenEmpty`. After `box.executeView("Chart1", true)` the run is hidden and `getTitle()` (one-line text) leaves it out.
    - `aPresentValueShows`: the same with a value the data holds.
    - `aDataFetchDoesNotReenter`: `@Timeout(60)`. After `resetDataMap("Chart1")`, `box.getData("Chart1")` returns data and `updateRichTitlePresence` was not entered inside it. Use a package-private counter on `RichTitlePresence` read by the test.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleHideTest,RichTitlePresenceTest,ChartRichTitleSeriesTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same classes, plus `RichTitleTextTest`, `RichTitleResolverMatchTest`, `ChartRichTitleApplyTest`, `RichTitleInputSubmitTest` and `RichTitleSandboxTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title series presence decides hide-when-empty before layout`.

### Task 3: The series table from the built plot (C4)

**Files:**
- Create:
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/SeriesColors.java`
  - `core/src/main/java/inetsoft/report/composition/graph/ChartSeriesTable.java`
- Modify:
  - `core/src/main/java/inetsoft/report/composition/graph/VGraphPair.java` (after `plotAndLayout`, ~788-791, beside the diverging-fields precedent)
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java`
- Test: create `core/src/test/java/inetsoft/report/composition/graph/ChartSeriesTableTest.java` (Spring header of `RichTitleTextTest` if the frames reach `Tool`/`Catalog`); `ChartRichTitleSeriesTest`

**Interfaces:**
- Consumes `SeriesKey` (Task 1).
- Produces `public interface SeriesColors extends Serializable`:
  - `Color colorOf(SeriesKey key)`, which is null for an absent series;
  - `SeriesColors NONE = key -> null;`.
- Produces `public final class ChartSeriesTable implements SeriesColors`:
  - `public record Entry(SeriesKey key, String label, Color color, boolean fixed) implements Serializable`.
  - `static ChartSeriesTable of(EGraph graph, VSChartInfo info)` walks every element's colour frame and composite children, as `DivergingRamps.drawnFields` (~136-165) does. It never uses `EGraph.getVisualFrames()`, whose frames vanish once a legend is hidden.
    - `MultiMeasureColorFrame`: one entry per name in `getMeasures()`, `SeriesKey.measure(name)`, `getColor(name)`, fixed true.
    - Any other `CategoricalColorFrame`: one entry per `getValues()` value `v`, colour `getColor(v)`, `fixed = isStatic(v)`, field `getField()`.
      - The key is `SeriesKey.value(field, text(v))`.
      - On a multi-style chart (`info.isMultiStyles()`) it is `SeriesKey.value(GraphUtil.getOriginalCol(elem.getVar(0)), field, text(v))`.
    - Skipped: `HLColorFrame`, `CompanionBrushColorFrame` (brush dims), `StaticColorFrame`, `LinearColorFrame` and its subclasses, `ColorValueColorFrame`.
    - The label is the frame's legend text for the value (`getLegendSpec().getTextFrame()` when set), else `text(v)` or the measure name.
    - First key wins; order is kept.
  - `List<Entry> getEntries()`; `colorOf`.
  - `static void record(VGraphPair pair, ChartVSAssemblyInfo info)`:
    - It records only when the pair has a graph, `info.isRichTitleActive()`, and `info.getRichTitle().hasSeries()`.
    - It skips when the info already holds a table taken from this pair's `EGraph`, checked by identity: the table keeps a transient reference to its source graph.
- Produces on `ChartVSAssemblyInfo`:
  - `transient volatile SeriesColors seriesColors`, with `SeriesColors getSeriesColors()` (`NONE` when null) and `void setSeriesColors(SeriesColors)`.
  - `clone` keeps the reference. It is never in XML or `equals`.
- `VGraphPair.initGraph0` calls `ChartSeriesTable.record(this, <the chart info found at ~367>)` after plotting, in every mode.

- [ ] **Step 1: Write the failing tests:**
  - `ChartSeriesTableTest`. Build `EGraph`s by hand: `new EGraph()`, an `IntervalElement`, and frames `init` with a `DefaultDataSet` of Region West/East.
    - `aCategoricalFrameGivesEachValueItsColour`: `colorOf(value("Region","West"))` equals `frame.getColor("West")`; North gives null.
    - `aMultiMeasureFrameGivesEachMeasureItsColour`.
    - `aHiddenColourLegendStillGivesColours` (Review Focus 2): after `frame.getLegendSpec().setVisible(false)`, the colours are the same.
    - `brushingDoesNotDimTheTable` (Review Focus 3): a `CompositeColorFrame` of an `HLColorFrame` and the real frame gives the real colours.
    - `aGradientGivesNoEntries`: a `LinearColorFrame` on Sales.
    - `anExplicitMappingIsFixed`: after `setColor("West", Color.RED)`, West is fixed and red; East is not fixed.
    - `multiStyleValuesCarryTheirAggregate`: two elements on `Sum(Sales)` and `Sum(Profit)`, each with its own Region frame, and a mocked `VSChartInfo.isMultiStyles()` true. The keys carry the aggregate.
  - `ChartRichTitleSeriesTest`:
    - `thePlotRecordsTheTableOnTheChart`: bind a run to a value the data holds and build the pair with `box.getVGraphPair("Chart1", true, null)`. `info.getSeriesColors().colorOf(key)` equals `ChartSeriesTable.of(pair.getEGraph(), …).colorOf(key)` and is not null.
    - `aPlainChartRecordsNothing`: with no rich title, `getSeriesColors()` is `NONE` after a build.
    - `aPaletteChangeChangesTheColour`: change the colour field frame's colour for the value and rebuild. The recorded colour follows.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="ChartSeriesTableTest,ChartRichTitleSeriesTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same classes, plus `ChartRichTitleInfoTest`, `VisibleDesignValueRoundTripTest` and `TitleInfoTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, chart records its plot's series colours for the rich title`.

### Task 4: Series colours, info runs and the export layout in the resolver (C2, C4, C7, C9, C11)

**Files:**
- Modify in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `RunContent.java`, `ResolvedRun.java`, `RichTitleLayout.java` (`measure` ~306-335, `Seg` ~712-736, `Seg.resolve` ~692-700), `RichTitleResolver.java`, `RichTitleText.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java` (resolve and height overloads ~3343-3420)
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolverSeriesTest.java` (header of `RichTitleResolverScaleTest`); `ResolvedRunJsonTest`, `RichTitleLayoutTest`, `ChartRichTitleResolveTest`, `RichTitleTextTest`

**Interfaces:**
- Consumes `SeriesColors` and `getSeriesColors()` (Task 3), and `isHidden()` (Task 2).
- Produces:
  - `RunContent.info(Font font, Color ink, String tooltip, String label)`: a SYMBOL with shape `INFO`. Add `getTooltip()` and `getLabel()`, both included in `equals` and `hashCode`.
  - `ResolvedRun.info(...)`: the arguments of `symbol(...)` plus `String tooltip, String label`. `getTooltip()` and `getLabel()` are `@JsonInclude(NON_NULL)`, null on every other run.
  - `Seg` carries both from `RunContent` to `ResolvedRun.info` (also inside a badge? No: a badge's leading shape is never `INFO`).
  - `public static String RichTitleText.infoLabel(TitleCell cell, TitleRun info, VSCompositeFormat titleFormat)`: the one-line text (`cellText` rules) of the cell's runs before `info`, back to the previous `INFO` symbol or the cell start, trimmed. Null when blank (C9).
  - `public static Map<String, RunContent> RichTitleResolver.content(RichTitle rt, VSCompositeFormat titleFormat, boolean dark, SeriesColors series, boolean export)`. The existing three-argument form calls it with `SeriesColors.NONE, false`.
    - The ink order is unchanged except that a run foreground that is a series resolves as `series.colorOf(key)`, and null then falls back to the inherited colour. A badge treats a series foreground as no foreground.
    - An `INFO` symbol:
      - with `export` true, no entry;
      - otherwise `RunContent.info(font, ink, tooltipText, infoLabel(...))`;
      - its ink is the matched rule's fg, then the run fg (fixed, tone or series), then `Tone.MUTED.ink(dark)`, never the inherited colour.
- Produces on `ChartVSAssemblyInfo`:
  - `resolveRichTitle(int laneWidth, boolean dark, boolean export)`. The existing `(laneWidth, dark)` calls it with `export` false. It passes `getSeriesColors()`.
  - `resolveRichTitle(boolean dark, boolean export)` at the stored width.
  - `getTitleHeight(int objectWidth, boolean export)` and `getTitleHeightAtLane(int laneWidth, boolean export)`; the existing forms pass false.
  - `int getExportTitleHeight()` = `getTitleHeight(getPixelSize().width, true)` when the title is visible and active, else `getTitleHeight()`.
  - The cache needs no new key field, because export content lacks the `INFO` entries.

- [ ] **Step 1: Write the failing tests:**
  - `RichTitleResolverSeriesTest`:
    - `aSeriesRunTakesTheTableColour`: a fake `SeriesColors` maps West to `#1d4ed8`, and the text and DOT runs bound to West get it.
    - `anAbsentSeriesTakesTheInheritedColour`: the title format fg `#333333`, North unmapped → `#333333`.
    - `aRuleColourBeatsTheSeriesColour`.
    - `aBadgeIgnoresASeriesForeground`: it gets the neutral badge ink.
    - `anInfoSymbolCarriesItsTooltipAndLabel`: cell "Net revenue retention", INFO, " 112%" → tooltip as set, label `"Net revenue retention"`.
    - `aLabelStopsAtThePreviousInfo`: "A ⓘ B ⓘ" → labels `"A"` and `"B"`. An info at the cell start has a null label.
    - `anInfoSymbolDefaultsToTheMutedTone`: light gives `Tone.MUTED.ink(false)`, dark `Tone.MUTED.ink(true)`. A run fg `#ff0000` gives red.
    - `anExportLeavesInfoOutAndClosesUp`: `F10` content laid out with `export` true. The text after the info starts 8 + 3 px further left than with `export` false. An AUTO column holding only an `INFO` collapses.
    - `aBlankTooltipLeavesNoEntry`.
  - `ResolvedRunJsonTest`:
    - `anInfoRunWritesTooltipAndLabel`;
    - `otherRunsWriteNeither`: the text, symbol and badge JSON stays byte-identical to slice 5's.
  - `ChartRichTitleResolveTest`:
    - `theExportHeightComesFromTheClosedUpLayout`: a FILL wrap cell beside an AUTO column holding only an `INFO`, at a width where the screen layout wraps and the export layout does not. `getTitleHeight(w, true) < getTitleHeight(w, false)`.
    - `aSeriesColourChangeMissesTheCache`: after `setSeriesColors` with a new colour, `resolveRichTitle` returns another object with that colour.
    - `aPlainChartIgnoresTheExportFlag`: `getTitleHeight(w, true) == getTitleHeight(w)` without a rich title.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleResolverSeriesTest,ResolvedRunJsonTest,ChartRichTitleResolveTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `./mvnw -o test -pl core -Dtest="RichTitle*Test,ChartRichTitle*Test,TitleLaneHeightRowTest,VSChartModelTitleLaneTest"`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title resolves series colours and info runs, and an export layout without info symbols`.

### Task 5: The spoken sentence (Q6, C13)

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleSpeech.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java` (beside `getTitle()` ~3297)
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleSpeechTest.java` (header of `RichTitleTextTest`)

**Interfaces:**
- Consumes `isHidden()` (Task 2) and `RichTitleText.runText` / `runFormat`.
- Produces `public static String RichTitleSpeech.sentence(RichTitle rt, VSCompositeFormat titleFormat)`:
  - A non-blank `rt.getAltTextText()` is returned trimmed.
  - Otherwise: the cells in reading order and in the grid, each made into its spoken text. Empty texts are skipped; the rest are joined by `", "`. Null when nothing is left.
  - **Spoken cell text:** the `cellText` rules (lines joined by a space, runs as written, symbols and badges set off) with these changes:
    - An `INFO` symbol adds nothing and no set-off.
    - A badge says the lead word, its text, then `getMatchName()` once, when there is a match and (`isShowStateWord()` or a polarity is set).
    - Hidden runs are left out.
  - **Unit words:** when a text or badge run's `runFormat` is an `ExtendedDecimalFormat` with `getExtendedDataSymbol() != ' '`, the first `K`, `M` or `B` (either case) that directly follows a digit in the run's text becomes a space plus the catalog word (`thousand`, `million`, `billion`). Typed letters elsewhere stay.
  - Value runs speak their full text (never compact).
- Produces `public String ChartVSAssemblyInfo.getSpokenTitle()`: null unless `isRichTitleActive()`; otherwise `RichTitleSpeech.sentence(getRichTitle(), <the title format getTitle() uses>)`.

- [ ] **Step 1: Write the failing tests** (`RichTitleSpeechTest`):
  - `theD10Sentence`. Cells:
    - (0,0) "Revenue";
    - (0,1): a value run holding 4820000 with `ExtendedDecimalFormat("$#,##0.00M")`, then a badge "12.4%" with leading AUTO, driver 0.124, `HIGHER_BETTER`, `RichTitleRuleFixtures.pair`, a match set to "Better" and the word off, then the text " vs Q2";
    - (0,2): "target " followed by a run holding 4500000 with the same format.
    - The sentence is `"Revenue, $4.82 million, up 12.4% Better vs Q2, target $4.50 million"`.
  - `aDotIsSilentAndAnInfoSymbolIsLeftOut`: "Net revenue retention", INFO, " 112%" → `"Net revenue retention 112%"`.
  - `aShownStateWordIsSpokenOnce`: the word on and a match "Worse" → `"… 12.4% Worse …"`, with "Worse" once.
  - `noMatchSaysNothing`: with a polarity and no match, there is no word.
  - `aValueRunIsSpokenInFull`: 4823117 with `$#,##0` as a value run → `"$4,823,117"`.
  - `typedLettersStayAsWritten`: the literal text "4.82M" → `"4.82M"`.
  - `altTextReplacesTheSentence` and `aBlankAltTextKeepsTheGeneratedSentence`.
  - `hiddenRunsAreLeftOutAndAVisibleAbsentSeriesRunIsSpoken`.
  - `theOneLineTextIsUnchanged`: the slice 4 pin, `RichTitleText.flatten` gives `"$4.82M up 12.4% Worse vs Q2"`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleSpeechTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `RichTitleSpeechTest` and `RichTitleTextTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title spoken sentence`.

### Task 6: The viewer's model and chart-areas reply (C5, C14)

**Files:**
- Modify:
  - `core/src/main/java/inetsoft/web/viewsheet/model/chart/VSChartModel.java` (~72-74, ~809-815)
  - `core/src/main/java/inetsoft/web/viewsheet/command/SetChartAreasCommand.java`
  - `core/src/main/java/inetsoft/web/viewsheet/controller/chart/VSChartAreasService.java` (`refreshChartAreasModel0`, ~111-249)
- Test: `VSChartModelRichTitleTest`; `ChartRichTitleSeriesTest`; create `core/src/test/java/inetsoft/web/viewsheet/command/SetChartAreasCommandJsonTest.java` (no Spring)

**Interfaces:**
- Consumes `getSpokenTitle()` (Task 5), `ChartSeriesTable.record` (Task 3) and the resolve overloads (Task 4).
- Produces:
  - `VSChartModel.getRichTitleSpoken()`, `@JsonInclude(NON_NULL)`. It is set whenever `richTitle` is set (constructor and max mode), from `info.getSpokenTitle()`.
  - `SetChartAreasCommand`: `@Nullable @JsonInclude(JsonInclude.Include.NON_NULL) public abstract ResolvedRichTitle richTitle();`. The three existing builder sites need no change.
  - `VSChartAreasService`:
    - after the final pair (after the rebuild at ~133-140), it calls `ChartSeriesTable.record(pair, info)`;
    - when the pair was rebuilt, it creates the model again as at ~116;
    - when `info.isTitleVisible() && info.isRichTitleActive()`, it sets `.richTitle(model.getRichTitle())` on the command (~223).

- [ ] **Step 1: Write the failing tests:**
  - `VSChartModelRichTitleTest`:
    - `theModelCarriesTheSpokenSentence`;
    - `aPlainChartModelWritesNoSpokenSentence`: the model's JSON has no `richTitleSpoken` key.
  - `SetChartAreasCommandJsonTest`:
    - `aPlainReplyWritesNoRichTitle`: a minimal builder's JSON has no `"richTitle"` and otherwise the same keys as before the change. Copy the slice 5 key set into the test as its expected set.
    - `aRichReplyWritesIt`.
  - `ChartRichTitleSeriesTest`:
    - `theAreasReplyCarriesTheSeriesColours`: call the service's public `refreshChartAreasModel` with a mocked dispatcher and capture the `SetChartAreasCommand`. Its `richTitle` run colour for a bound value equals the table's.
    - `theReplyLayoutEqualsTheModelLayout`: the reply's cells and run positions equal those of the object model created before the reply, except for colours.
    - `afterApplyTheReplyCarriesColoursFromAReusedPlot`: apply a draft binding a run (`ComposerObjectService.changeRichTitle` as `ChartRichTitleApplyTest` does). Request areas without any binding change, so the pair is reused. The reply has the series colour.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="VSChartModelRichTitleTest,SetChartAreasCommandJsonTest,ChartRichTitleSeriesTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `VSChartModelTitleLaneTest` and `ChartAutoTitleTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, chart model and areas reply carry the rich title's colours and sentence`.

### Task 7: The info button, the sentence and the reply in the browser (C8, C14, info button behaviour)

**Files:**
- Modify in `web/projects/portal/src/app/`:
  - `vsobjects/model/rich-title-model.ts`, `vsobjects/model/vs-chart-model.ts`, `vsobjects/command/set-chart-areas-command.ts`
  - `vsobjects/objects/title/vs-rich-title.component.{ts,html,scss,spec.ts}`
  - `vsobjects/objects/title/vs-title.component.{ts,html,spec.ts}`
  - `vsobjects/objects/chart/vs-chart.component.{html,spec.ts}`
  - `widget/tooltip/tooltip.directive.ts` (+ its spec)

**Interfaces:**
- Consumes the JSON of Tasks 4 and 6.
- **TS models:**
  - `RichTitleRunModel.tooltip?: string; label?: string;`
  - `VSChartModel.richTitleSpoken?: string;`
  - `SetChartAreasCommand.richTitle?: RichTitleModel;`. `vs-chart` already `Object.assign`s the whole command, so no code is needed; the spec pins it.
- **`[wTooltip]`:** a new `@Input() tooltipOnClick = false`. When true, a click on the host toggles the tooltip at once, and a `pointerdown` outside the host and the tooltip closes it. With the default false, nothing changes.
- **`vs-rich-title`** gains `@Input() spoken: string` and `@Input() interactive = false`.
  - A visually hidden `<span class="rich-title-spoken">{{spoken}}</span>`, using the shared visually-hidden class if one exists, else a local one.
  - Every run span, badge and SVG is `aria-hidden="true"`.
  - A run with `kind === "symbol" && run.tooltip != null` is a `<button type="button" class="rich-title-info">` at the run's box. It holds the SVG and has:
    - `[attr.aria-label]="infoName(run)"`;
    - `[attr.aria-description]="run.tooltip"`;
    - `[attr.title]="''"`, which suppresses the lane's native title;
    - `[attr.tabindex]="interactive ? 0 : -1"`;
    - `[wTooltip]="infoTip(run)"`, `[tooltipOnFocus]="interactive"`, `[tooltipHoverable]="true"`, `[tooltipOnClick]="interactive"`;
    - `(mousedown)` and `(click)` that call `$event.stopPropagation()` when `interactive`.
  - The button's box is the run's box grown to at most 24 × 24 px, centred on the icon and kept inside its line. The SVG stays at the run's own size and place, so the layout does not change. Focus shows the theme's `:focus-visible` outline.
  - `infoName(run)` returns `run.label ? "_#(js:About) " + run.label : "_#(js:Info)"`.
  - `infoTip(run)` returns the tooltip HTML-escaped, with line breaks as `<br>`.
- **`vs-title`:** `@Input() richTitleSpoken: string`. It passes `[spoken]` and `[interactive]="(viewer || preview) && !binding"` to `vs-rich-title`.
- **`vs-chart.component.html`:** `[richTitleSpoken]="model.richTitleSpoken"`.

- [ ] **Step 1: Write the failing tests:**
  - `vs-rich-title.component.spec.ts`:
    - `an info run is a button named after its label`: the name is `"_#(js:About) Net revenue retention"`.
    - `an info run without a label is named Info`.
    - `the runs are hidden from screen readers and the sentence is read`: every run element is `aria-hidden`, and `.rich-title-spoken` text equals the input.
    - `a tooltip with markup shows as text` (Review Focus 4): tooltip `<b>x</b> & <img src=x onerror=alert(1)>`. The directive's content is the escaped string, and no `img` element is created after showing it.
    - `in the viewer the button is a tab stop and a mousedown does not reach the title`: a parent `mousedown` listener is not called.
    - `in the composer the button is not a tab stop and clicks pass through`.
    - `the button grows to 24 px around a small icon but stays inside its line`.
  - `vs-title.component.spec.ts`: `passes the sentence and interactive to the rich title`.
  - `vs-chart.component.spec.ts`: `a chart-areas reply replaces the rich title` (`processSetChartAreasCommand` with `richTitle` → `model.richTitle` is the reply's).
  - `tooltip.directive` spec:
    - `tooltipOnClick opens on click and closes on a tap elsewhere`;
    - `without tooltipOnClick a click does nothing new`.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/{vs-rich-title,vs-title,vs-chart}.component.spec.ts" --watch=false` and the directive's spec.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same. Run `npx eslint` on each changed `.ts` file.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title info button, spoken sentence and areas reply in the browser`.

### Task 8: The hover strip clears info buttons; accessibility-mode Tab reaches them (Q4, Q7, C10)

**Files:**
- Create: `web/projects/portal/src/app/vsobjects/objects/title/rich-title-info.ts` (+ `rich-title-info.spec.ts`)
- Modify in `web/projects/portal/src/app/vsobjects/`:
  - `objects/vs-object-container.component.{ts,html}` (`getAnchoredToolbarWidth` ~667-670; pass `keyNavigation` to `vs-chart` ~98-116)
  - `objects/mini-toolbar/mini-toolbar.component.{ts,html}` (emit the pill's width)
  - `util/vs-util.ts` (`isKeyNavEnabled` ~543)
  - `viewer-app.component.ts` (Tab ~1187-1250)
  - `objects/chart/vs-chart.component.ts` (keyNavigation consumer)
  - their specs

**Interfaces:**
- Consumes the info runs of Task 7.
- **`rich-title-info.ts`:**
  - `export interface InfoBox {left: number; top: number; width: number; height: number; row: number}`.
  - `export function infoButtonBoxes(title: RichTitleModel | null): InfoBox[]`. Positions are in the rich-title content box (cell + line + run offsets, plus `offsetY`); the order is row, then left; `row` is the cell's row.
  - `export function richLaneToolbarWidth(laneWidth: number, pillWidth: number, buttons: InfoBox[], insetLeft: number, gap = 4): number`:
    - Without a row-0 button whose `[insetLeft + left, insetLeft + left + width]` overlaps `[laneWidth - pillWidth, laneWidth]`, it returns `laneWidth`.
    - Otherwise it returns `insetLeft + leftmostOverlapping.left - gap`, at least `pillWidth`.
- **Strip:**
  - `mini-toolbar` emits `@Output() pillWidthChange: EventEmitter<number>` from the measured `.mini-toolbar-container` width on reveal.
  - `vs-object-container` keeps it per object, and on a rich lane returns `richLaneToolbarWidth(...)` from `getAnchoredToolbarWidth`.
- **Accessibility Tab:**
  - `VSUtil.isKeyNavEnabled(object)` is also true for a `VSChart` whose `richTitle` has at least one info box.
  - `viewer-app` Tab treats a focused chart like the selection container: it steps `innerIndex` through its info buttons.
    - Entering a chart by Tab sets `innerIndex = 0`; entering by Shift+Tab sets it to the last index.
    - Leaving past either end moves to the next or previous navigable object.
    - Other objects keep today's logic.
  - `VSChart` takes `@Input() keyNavigation: Observable<FocusObjectEventModel>`. On TAB or SHIFT_TAB with `focused.absoluteName === model.absoluteName`, it focuses its `index`-th `button.rich-title-info`.
  - `vs-object-container` passes `[keyNavigation]` to `vs-chart`.

- [ ] **Step 1: Write the failing tests:**
  - `rich-title-info.spec.ts`:
    - `infoButtonBoxes lists info runs in reading order with offsets`;
    - `no overlap keeps the full width`;
    - `an overlapping row-1 button moves the pill left of it`;
    - `a button on row 2 is ignored`;
    - `the width never goes below the pill`.
  - `vs-object-container` spec: `the anchored width on a rich lane clears an info button`.
  - `vs-util` spec: `a chart with info buttons is key-navigable, one without is not`.
  - `viewer-app` spec (accessible on):
    - `Tab walks a chart's info buttons then moves on`;
    - `Shift+Tab enters at the last button`;
    - `a chart without info buttons is skipped as today`.
  - `vs-chart` spec: `keyNavigation focuses the indexed info button`.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/{rich-title-info,vs-object-container.component,vs-util,viewer-app.component,vs-chart.component}.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `mini-toolbar.component.spec.ts`. Run `npx eslint` on the changed `.ts` files.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title info buttons clear the hover strip and join accessibility-mode Tab`.

### Task 9: Exports and print draw the built plot's colours, leave info out, and carry the sentence (C6, C11, C15)

**Files:**
- Modify:
  - `core/src/main/java/inetsoft/report/io/viewsheet/AbstractVSExporter.java` (chart branch ~1587-1708, `writeRichTitle` ~4192, `writeTitleImage` ~4214, `drawOpaquePdfImage` ~4237, `getTitleHeight(VSAssemblyInfo)` ~4042)
  - `core/src/main/java/inetsoft/report/io/viewsheet/pdf/PDFVSExporter.java` (~406)
  - `core/src/main/java/inetsoft/report/io/viewsheet/svg/SVGVSExporter.java` (~153)
  - `core/src/main/java/inetsoft/report/io/viewsheet/html/HTMLVSExporter.java` (~268-284), `HTMLCoordinateHelper.java` (`writeImage` ~134-187)
  - `core/src/main/java/inetsoft/report/PDFPrinter.java` (~5042)
  - `core/src/main/java/inetsoft/report/pdf/PDF8Generator.java` (~111-133)
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitlePainter.java`
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/VsToReportConverter.java` (`addChart`, `addChartTitle`, `getVGraph`)
  - in `utils/inetsoft-xml-formats/src/main/java/inetsoft/report/io/viewsheet/`: `excel/PoiExcelVSExporter.java` (~2050-2075, 2454), `ppt/PPTVSExporter.java` (~1057-1110)
- Test:
  - `RichTitleExportTest`, `VsToReportConverterRichTitleTest`, `RichTitleOfficeExportTest`;
  - create `core/src/test/java/inetsoft/report/PDFPrinterAltTextTest.java` (Spring header of `RichTitleTextTest`)

**Interfaces:**
- Consumes `ChartSeriesTable.record` (Task 3), `resolveRichTitle(dark, export)` / `getExportTitleHeight()` / `getTitleHeightAtLane(lane, true)` (Task 4) and `getSpokenTitle()` (Task 5).
- **Chart branch:**
  - `theight = info.getExportTitleHeight()`.
  - The text box gets `""` when `info.isRichTitleActive()`.
  - After the pair at ~1656: `ChartSeriesTable.record(pair, info)` on the clone, then `rich = info.resolveRichTitle(richTitleDark(info, name), true)`.
  - The empty-plot link (~1672), `getTitleHeight(VSAssemblyInfo)` for a chart (~4047), `PDFVSExporter` ~406 and `SVGVSExporter` ~153 use `getExportTitleHeight()`.
- **Image write signature:** `protected void writeTitleImage(ChartVSAssemblyInfo info, TextVSAssembly box, BufferedImage img, Insets insets, String alt, boolean footnote)` replaces the four-argument form in the base class and in the HTML, Excel and PPT overrides.
  - `writeRichTitle` passes `info.getSpokenTitle()` and `false`.
  - HTML id is `(footnote ? "richTitleFootnote_" : "richTitle_") + name`.
- **PDF:** `drawOpaquePdfImage(PDFPrinter, Image, Rectangle2D, String alt)` uses `startFigure(alt)` / `endFigure()` instead of the artifact pair when `printer.isAccessible() && alt != null`.
- **`PDFPrinter`:** the `/Alt` line becomes `"/Alt " + getTextString(node.id, 0, node.altText)`.
- **HTML:** `HTMLCoordinateHelper.writeImage(..., int zindex, String alt)`. The old signature delegates with null; when not null, it writes ` alt='<attribute-escaped>'` before ` src=`.
- **Excel:** `writePicture`'s `XSSFPicture` gets `getCTPicture().getNvPicPr().getCNvPr().setDescr(alt)`.
- **PPT:** `writePicture` returns the `XSLFPictureShape` (or a private overload does), and sets `descr` on its `CTPicture` `cNvPr`.
- **Print:**
  - `RichTitlePainter(ResolvedRichTitle rt, String altText)` with `getAltText()`; the one-argument form passes null.
  - `PDF8Generator` sends a `PainterPaintable` whose painter is a `RichTitlePainter` with alt text to `startFigure(alt)` / `endFigure()`.
  - `VsToReportConverter.addChart` builds the graph before `addChartTitle`; the lane height is still computed first, with `getTitleHeightAtLane(lane, true)`.
  - `getVGraph` records the table on the clone through `ChartSeriesTable.record`.
  - `addChartTitle` resolves with `export` true and passes `cinfo.getSpokenTitle()`.

- [ ] **Step 1: Write the failing tests:**
  - `RichTitleExportTest`:
    - `anExportDrawsTheColoursOfThePlotItBuilt`: set the sandbox chart's `setSeriesColors` to a fake mapping the bound value to `#123456` before exporting. The captured `rich` run colour equals the freshly built table's colour, not `#123456`.
    - `noInfoSymbolInAnyExport`: the captured `rich` has no run with a tooltip, and the next text starts further left.
    - `theExportLaneHeightComesFromTheClosedUpLayout`: the `titleBox` height equals `info.getExportTitleHeight()`.
    - `aTaggedPdfWritesTheSentenceAsAltText`: with `PaintingPdfExporter` and `accessibility.enabled=true` set and restored in `finally`, the page contains `/Figure` and an `/Alt` string that decodes to `getSpokenTitle()`.
    - `anUntaggedPdfHasNoFigure`.
    - Update the capture overrides to the new `writeTitleImage` signature.
  - `PDFPrinterAltTextTest`: `altTextWithParenthesesAndUmlautsReadsBack` (Review Focus 5). `startFigure("($4.82M) Umsatz \\ ü")` on an accessible printer writes an `/Alt` that a reader decodes to exactly that.
  - `VsToReportConverterRichTitleTest`:
    - `printDrawsThePlotColoursAndNoInfo`;
    - `printPainterCarriesTheSentence`.
  - `RichTitleOfficeExportTest`:
    - `htmlTitleImageCarriesTheSentenceAsAlt`;
    - `excelAndPptPicturesCarryTheSentenceAsDescription`: the drawing XML in the zip has `descr="<sentence>"`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleExportTest,PDFPrinterAltTextTest,VsToReportConverterRichTitleTest"`. Then install core privately and run `RichTitleOfficeExportTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `ExporterDarkOptOutTest`, `CardTintExportTest` and the byte-check classes.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title exports draw the built plot's colours, leave info out and carry the sentence`.

### Task 10: The footnote band (Q5, C12, N16)

**Files:**
- Create in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `RichTitleFootnote.java`, `ResolvedFootnote.java`, `RichTitleFootnotePainter.java`
- Modify:
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java`
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/VSUtil.java` (`getContentSize` ~581-619)
  - `core/src/main/java/inetsoft/report/composition/graph/VGraphPair.java` (`initSize` ~263-271)
  - `core/src/main/java/inetsoft/report/io/viewsheet/AbstractVSExporter.java` (chart branch)
  - `core/src/main/java/inetsoft/uql/viewsheet/internal/VsToReportConverter.java` (`addChart`)
- Test:
  - create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleFootnoteTest.java` (Spring header of `RichTitleTextTest`; measures with `FakeTextMeasurer`);
  - `ChartRichTitleResolveTest`, `RichTitleExportTest`, `VsToReportConverterRichTitleTest`, `RichTitleOfficeExportTest`

**Interfaces:**
- Consumes `RichTitleText.infoLabel` (Task 4), `isHidden()` (Task 2) and the Task 9 image write.
- **`RichTitleFootnote`:**
  - `public record Note(String label, String text)`.
  - `static List<Note> notes(RichTitle rt, VSCompositeFormat titleFormat)`: every `INFO` symbol in reading order (`rt.getRuns()`, grid cells only), hide-when-narrow cells included. A symbol that is hidden is skipped. The label comes from `infoLabel`.
  - `static ResolvedFootnote layout(List<Note> notes, Font titleFont, int width, int maxHeight, boolean dark, TextMeasurer m)`:
    - Font: the title family at `max(9, round(titleSize) - 2)`; the label `BOLD` plus `": "`, the text `PLAIN`. Ink: `Tone.MUTED.ink(dark)`.
    - Each note starts a new line. Text breaks greedily at spaces; a word wider than the line breaks between letters. Line breaks in the text are kept.
    - It keeps the lines whose bottom is at most `maxHeight`. If any are dropped, the last kept line ends in `"…"`, never after whitespace (slice 2 rule).
    - Empty notes or `maxHeight < 1` → null.
- **`ResolvedFootnote`:** `List<Line>` (each with its runs: text, font, colour, x), line height and `getHeight()`.
- **`RichTitleFootnotePainter implements Painter`:** constructor `(ResolvedFootnote fn, String altText)`; `static BufferedImage toImage(ResolvedFootnote, int w, int h, double scale)` (as `RichTitlePainter.toImage`).
- **`ChartVSAssemblyInfo`:**
  - `ResolvedFootnote getFootnote(int objectWidth, boolean dark)`. Null unless the title is visible, `isRichTitleActive()` and `isInfoFootnote()`, and there are notes. Width is the object width less padding and borders; `maxHeight = pixelHeight / 3 - 4`.
  - `int getFootnoteBand(int objectWidth)`: the footnote height plus 4, or 0.
- **`VSUtil.getContentSize(FloatableVSAssembly chart, Dimension maxsize, boolean export)`:** with `export` true it also subtracts `getFootnoteBand(drawnWidth)` and uses `getTitleHeight(drawnWidth, true)`. The two-argument form passes false. `VGraphPair.initSize` passes its `export` flag.
- **Exporter:**
  - After `writeChart`, when `getFootnote(pixelWidth, richTitleDark(...))` is not null, it writes the band image through `writeTitleImage(info, <temporary TextVSAssembly at the band's pixel bounds>, img, new Insets(0,0,0,0), <notes as text>, true)`.
  - The band's bounds: x = chart x + padding.left + border.left; width = the content width; y = chart bottom − padding.bottom − border.bottom − height.
  - The empty-plot link rectangle also loses the band.
- **Print:** `addChart` subtracts `getFootnoteBand(width)` from the chart element's layout size, then adds a `PainterElementDef(new RichTitleFootnotePainter(fn, text))` at the band's rectangle.

- [ ] **Step 1: Write the failing tests:**
  - `RichTitleFootnoteTest`:
    - `notesFollowReadingOrderWithLabels`;
    - `anInfoAtTheCellStartHasNoLabel`;
    - `hiddenInfoIsSkippedAndHideWhenNarrowIsIncluded`;
    - `theFontIsTwoSmallerButAtLeastNine`: 15 → 13, 10 → 9;
    - `theLabelIsBoldAndTheTextPlain`;
    - `theInkIsMutedForTheLook`;
    - `textWrapsToTheWidth`;
    - `aCappedBandEndsInAnEllipsisNotAfterASpace`;
    - `noNotesGiveNull`.
  - `ChartRichTitleResolveTest`:
    - `theBandIsAtMostAThirdOfTheChart`;
    - `noBandWhenOffNoInfoHiddenTitleOrUnmarked`;
    - `onlyTheExportContentSizeShrinks`: `getContentSize(chart, null, true).height == getContentSize(chart, null, false).height - band - (titleHeight(false) - titleHeight(true))`.
  - `RichTitleExportTest`:
    - `thePdfDrawsTheBandAtTheChartBottom`: the captured footnote image's bottom is the content bottom, and its height is `band - 4`.
    - `theExportPlotShrinksByTheBand`.
    - `offWritesNoFootnote`.
  - `VsToReportConverterRichTitleTest`: `printAddsTheFootnoteAndShrinksTheChart`.
  - `RichTitleOfficeExportTest`: `everyFormatWritesTheFootnoteImage`: HTML `<img id='richTitleFootnote_Chart1'`, and the xlsx and pptx media counts each grow by one.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleFootnoteTest,ChartRichTitleResolveTest,RichTitleExportTest,VsToReportConverterRichTitleTest"`, then the office test.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus the byte-check classes. A chart without the option exports exactly as before.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title info footnote band in exports and print`.

### Task 11: OK hides the colour legend with the title (Q2, C16)

**Files:**
- Modify:
  - `core/src/main/java/inetsoft/web/composer/vs/objects/event/ChangeRichTitleEvent.java`
  - `core/src/main/java/inetsoft/web/composer/vs/objects/controller/ComposerObjectService.java` (`changeRichTitle` ~706-760)
  - `core/src/main/java/inetsoft/web/viewsheet/controller/chart/VSChartLegendsVisibilityService.java` (a new public static helper beside `stampVisibility`)
  - `core/src/main/java/inetsoft/web/composer/model/vs/TitlePropPaneModel.java`
  - `core/src/main/java/inetsoft/web/composer/vs/dialog/ChartPropertyDialogService.java` (`applyRichTitle` ~99-117 and its OK call ~440)
  - in `web/projects/portal/src/app/vsobjects/`: `event/change-rich-title-event.ts`, `dialog/rich-title/rich-title-launcher.ts`, `dialog/rich-title/rich-title-dialog.component.ts` (`RichTitleDialogResult`), `dialog/graph/chart-general-pane.component.ts`
- Test: `ChartRichTitleApplyTest`, `ChartPropertyDialogRichTitleTest`, `rich-title-launcher.spec.ts`, the chart general pane spec if one exists, else the TL `chart-property-dialog.component.tl.spec.ts` (keep CRLF)

**Interfaces:**
- **Java:**
  - `ChangeRichTitleEvent`: `boolean isHideColorLegend()` and `setHideColorLegend(boolean)`.
  - `TitlePropPaneModel`: `Boolean getHideColorLegend()`, `@JsonInclude(NON_NULL)`.
  - `public static void VSChartLegendsVisibilityService.hideColorLegends(ChartVSAssemblyInfo info)`: for the design descriptor and, when present, the runtime descriptor, every `GraphUtil.getLegendDescriptors(info.getVSChartInfo(), desc.getLegendsDescriptor(), ChartArea.COLOR_LEGEND)` entry gets `stampVisibility(d, false, false)`. Shape and size legends are untouched.
  - `changeRichTitle`: when not `toPlain`, the draft is stored and `isHideColorLegend()` is set, it calls `hideColorLegends(info)` before the evaluate and refresh (one `@Undoable` event = one undo step).
  - `ChartPropertyDialogService`: on OK, for a marked chart with a draft and `TRUE` hide, it calls `hideColorLegends` after the dialog's own legend writes.
- **TS:**
  - `ChangeRichTitleEvent.hideColorLegend?: boolean` (constructor's last argument, default false).
  - `RichTitleDialogResult.hideColorLegend?: boolean`.
  - `sendRichTitle` passes it.
  - `applyRichTitleResult` sets `titlePropPaneModel.hideColorLegend`.

- [ ] **Step 1: Write the failing tests:**
  - `ChartRichTitleApplyTest`:
    - `hideColorLegendHidesOnlyTheColourLegend`: Chart1 with a colour field and a shape field. After apply with the flag, the colour legend descriptor is not visible (design and runtime) and the shape legend is unchanged.
    - `withoutTheFlagTheLegendIsUntouched`.
    - `toPlainNeverHidesTheLegend`.
  - `ChartPropertyDialogRichTitleTest`: `theHandedBackFlagHidesTheLegendOnOk`.
  - `rich-title-launcher.spec.ts`: `sendRichTitle sends hideColorLegend`.
  - The general pane spec: `applyRichTitleResult keeps hideColorLegend on the title pane model`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="ChartRichTitleApplyTest,ChartPropertyDialogRichTitleTest"` and the specs.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `ComposerObjectServiceTest`. Run eslint on the changed `.ts` files.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title OK can hide the colour legend in the same undo step`.

### Task 12: Drafts and the preview model (C17)

**Files:**
- Modify:
  - in `core/src/main/java/inetsoft/web/composer/vs/richtitle/`: `RichTitleDraft.java`, `RichTitleDrafts.java`, `RichTitlePreviewModel.java`, `RichTitleDialogService.java` (`preview0` ~95-145)
  - `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts`
- Create: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleSeriesModel.java`
- Test: `RichTitleDraftsTest`, `RichTitleDialogServiceTest`

**Interfaces:**
- Consumes Tasks 1-5.
- **Drafts:**
  - The draft fields of Global Constraints.
  - `fromRichTitle` sets `altText` (design value) and `infoFootnote`.
  - `fromSymbol` sets `tooltip` (design value).
  - `toRichTitle` sets them back. It stores a `tooltip` only when the shape is `INFO`, and drops a series `foreground` on a badge.
- **`RichTitleSeriesModel`** (plain POJO): `key` (the `toAttribute()` form, the part after `series:`), `label`, `color` (`#rrggbb`), `fixed`, `measure`, `field`.
- **`RichTitlePreviewModel`** gains:
  - `List<RichTitleSeriesModel> series` (empty when none);
  - `boolean colorLegendShown`: some colour legend descriptor of the chart is visible;
  - `boolean legendOffer`;
  - `String spoken`;
  - `boolean footnoteNote`.
- **`preview0`:**
  - `pair = box.getVGraphPair(objectId, true, null)`, building if needed;
  - `table = ChartSeriesTable.of(pair.getEGraph(), info.getVSChartInfo())`;
  - `copy.setSeriesColors(table)` before resolving;
  - `series` from `table.getEntries()`;
  - `legendOffer = colorLegendShown && !series.isEmpty() &&` every entry's key is the series of some visible (not hidden) text run in the draft;
  - `spoken = RichTitleSpeech.sentence(<rich with altText cleared>, titleFormat)`;
  - `footnoteNote = rich.isInfoFootnote() && rich.hasInfo()`.
- **TS** `rich-title-draft.ts`:
  - `RichTitleShape` adds `"INFO"`;
  - `RichTitleSeriesOption {key: string; label: string; color: string; fixed: boolean; measure: boolean; field: string | null}`;
  - `RichTitlePreviewModel` gains `series?`, `colorLegendShown?`, `legendOffer?`, `spoken?` and `footnoteNote?`.

- [ ] **Step 1: Write the failing tests:**
  - `RichTitleDraftsTest`:
    - `infoTooltipAltTextAndFootnoteRoundTrip`;
    - `seriesForegroundRoundTrips` (Review Focus 1 values);
    - `aSlice5DraftConvertsAsBefore`: JSON without the new keys equals the title it gave at `4b4f7f56f8`;
    - `aTooltipOnANonInfoSymbolIsDropped`;
    - `aSeriesForegroundOnABadgeIsDropped`.
  - `RichTitleDialogServiceTest` (Chart1 with a colour field set as in Task 2):
    - `thePreviewListsTheChartsColourSeries`;
    - `thePreviewDrawsSeriesColours`;
    - `theLegendOfferNeedsEverySeriesNamedByAVisibleTextRun`: all but one bound gives false; all bound gives true; a dot alone does not count;
    - `theOfferNeedsAShownColourLegend`;
    - `thePreviewCarriesTheGeneratedSentenceEvenWithAltText`;
    - `theFootnoteNoteShowsOnlyWithTheOptionAndAnInfoSymbol`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleDraftsTest,RichTitleDialogServiceTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `RichTitleEvaluationTest` and `ChartRichTitleApplyTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title drafts and preview carry series, info, sentence and the legend offer`.

### Task 13: Dialog controls (P2, P3, P5, P6, C17)

**Files:**
- Modify in `web/projects/portal/src/app/vsobjects/dialog/rich-title/`:
  - `rich-title-color-field.component.{ts,html,spec.ts}`
  - `rich-title-run-pane.component.{ts,html,spec.ts}`
  - `rich-title-draft-ops.ts` (+ spec)
  - `rich-title-dialog.component.{ts,html,spec.ts}`
- Create: `rich-title-title-pane.component.{ts,html,spec.ts}` in the same folder

**Interfaces:**
- Consumes Task 12's TS types and the Task 11 result flag.
- **Colour field:**
  - `@Input() series: RichTitleSeriesOption[] = null`. When not empty, it shows a `_#(js:Series)` choice. Its list has `_#(js:Measures)`, then one group per field, each option a swatch plus label. Picking one emits `"series:" + option.key`.
  - A bound value shows its label and swatch. When the bound option is not `fixed`, it adds `_#(js:Series colours are most reliable with a fixed colour mapping.)`.
  - A bound key missing from the list shows its stored value text.
- **Run pane:**
  - `[series]` is passed only for text runs and symbols (never badges).
  - `SHAPES` gains `{value: "INFO", label: "_#(js:Info)"}`.
  - For `INFO`: a `<textarea id="rich-title-tooltip">` labelled `_#(js:Tooltip)`, with the same expression support as Value, and no Driver or Hide-when-empty.
  - Under a text run with a series foreground and no matching dot directly before it: a link button `#rich-title-add-dot`, `_#(js:Add a dot before it)`.
- **Draft ops:**
  - `export function insertSeriesDot(draft: RichTitleDraft, cell: RichTitleCellDraft, run: RichTitleRunDraft): boolean`. It inserts before `run` a `{type: "symbol", shape: "DOT", foreground: run.foreground, hideWhenEmpty: run.hideWhenEmpty, ...}` with `newRunId`. It returns false at the 12-runs cap or when such a dot is already directly before.
  - `export function showsSeriesDot(cell, run): boolean`.
  - `convertRun` drops `tooltip` unless the shape stays `INFO`, and drops a series foreground when converting to a badge.
- **Title pane** (`rich-title-title-pane`):
  - Inputs `draft` and `spoken`; output `changed`.
  - `#rich-title-alt-text` input labelled `_#(js:Spoken sentence)`, with `[placeholder]="spoken"`. An empty value stores null.
  - `#rich-title-footnote` checkbox `_#(js:Export info text as footnote)`.
  - It sits below the cell pane.
- **Dialog:**
  - A `hideColorLegend` state; the Hide-legend controls appear only when `preview?.legendOffer` is true.
    - Offered and not pending: `_#(js:Every colour in the chart is named in the title.)` with the link `#rich-title-hide-legend`, `_#(js:Hide legend)`.
    - Pending: `_#(js:The colour legend will be hidden when you press OK.)` with `#rich-title-legend-undo`, `_#(js:Undo)`.
  - `preview?.footnoteNote` shows `_#(js:Exports add the info text as a footnote.)`.
  - Every note uses the existing `div.rich-title-preview-note`.
  - `ok()` adds `hideColorLegend`; Cancel drops it.
  - The preview's `vs-rich-title` gets `[interactive]="true"`.

- [ ] **Step 1: Write the failing tests:**
  - Colour field spec:
    - `the series choice lists measures then fields and emits series:key`;
    - `a non-fixed bound value shows the mapping note`;
    - `no series input shows no Series choice`.
  - Run pane spec:
    - `INFO shows Tooltip and hides Driver and Hide when empty`;
    - `a badge gets no series`;
    - `Add a dot inserts a bound dot before the run`.
  - Draft-ops spec:
    - `insertSeriesDot respects the cap and never doubles`;
    - `convertRun drops tooltip and a badge's series`.
  - Title pane spec:
    - `the sentence placeholder is the generated sentence`;
    - `clearing stores null`;
    - `the footnote box sets infoFootnote`.
  - Dialog spec:
    - `the Hide legend offer, its pending note and Undo`;
    - `OK sends hideColorLegend and Cancel drops it`;
    - `the footnote note shows from the preview`.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/rich-title-*.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same. Run eslint on the changed `.ts` files.
- [ ] **Step 5: Commit** (controller): `Feature #83691, rich title dialog: series colours, info tooltip, spoken sentence, footnote and hide legend`.

### Task 14: Verification and hand check

**Files:** none change unless a check fails. A failure goes back to its task's implementer.

- [ ] **Step 1: Core and exports.**
  - `./mvnw -o test -pl core -Dtest="RichTitle*Test,ChartRichTitle*Test,TitleInfoRichTitleTest,VSChartModelRichTitleTest,VsToReportConverterRichTitleTest,ComposerObjectServiceTest,ChartPropertyDialog*Test,ToneTest,SymbolShapeTest,SeriesKeyTest,ResolvedRunJsonTest,ExporterDarkOptOutTest,CardTintExportTest,RunHighlightTest,TextHighlightUnsetVariableTest,CompactNumberTest,ExtendedDecimalFormatTest,ChartSeriesTableTest,SetChartAreasCommandJsonTest,PDFPrinterAltTextTest,RichTitleInputSubmitTest"`.
  - Expected: `Tests run: N, Failures: 0, Errors: 0`, with N > 0.
  - Then reinstall core in the private repo and run `RichTitleOfficeExportTest`.
- [ ] **Step 2: Byte check (anti-goals).** `TitleInfoTest`, `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest` and `ChartAutoTitleTest` pass unchanged. Plain-chart export and print tests pass unchanged.
- [ ] **Step 3: Web.**
  - From `web/`, `CI=true npx ng test portal`: all pass. Compare any failure with a run on `4b4f7f56f8` before calling it pre-existing.
  - `npx eslint` on every changed `.ts` file.
- [ ] **Step 4: Hand check.**
  - Copy slice 5's `E:/Temp/rich-title-s5-2026-12-11/handcheck/handcheck-brief.md` into `E:/Temp/rich-title-s6-2026-12-11/handcheck/`, and keep the report there.
  - **Before building:**
    - check ports (`netstat` for 8080, 8081, 5005, 18380, 18381, 47683), `jcmd <pid> VM.command_line` and `ListAgents`;
    - use 18380 when it is free, and never stop a server this session did not start.
  - **Build and start:**
    - delete `web/target/generated-resources/ng`;
    - build `core,utils/inetsoft-xml-formats,web,server` with the private repo flags;
    - start `spring-boot:run` with `singleNode: false` and the private home;
    - import fixtures only into a new folder `Rich Title S6/`: a chart coloured by Region, a multi-measure chart, a multi-style chart, and an info-symbol title.
  - **Check** in the composer, the viewer and preview, light and dark:
    - Coloured words match the legend. They follow a palette change and a colour-mapping change.
    - A filtered-out value gives the inherited colour, or hides with hide-when-empty, and the layout does not jump when the plot arrives.
    - "Hide legend" offer, OK, then one undo restores both; Cancel changes nothing.
    - The info button:
      - by mouse, with the strip moving aside on row 1;
      - by Tab, with `accessibility.enabled` off and on;
      - Escape closes the tooltip;
      - in touch emulation, a tap opens and a tap elsewhere closes;
      - in the composer, click selects and double-click opens the dialog.
    - Screen reader view: a Playwright accessibility snapshot shows one sentence for the title and the named info button.
    - Exports with the footnote off: no info icon in PDF, PNG, SVG, Excel, PowerPoint, HTML or print. With it on: the band at the bottom, the plot shrunk, no overlap with an object below.
    - A tagged PDF (`accessibility.enabled=true`) has the sentence as `/Alt`.
    - A plain chart is unchanged.
  - Stop the server this session started, by its PID.
- [ ] **Step 5: Final whole-branch review** (controller, most capable model) over `4b4f7f56f8..HEAD`, in parallel with the hand check. Fix the issues it confirms through their tasks' implementers in one wave, then run a scoped re-review and a live re-check. The branch stays local. Archive the SDD workspace to `E:/Temp/rich-title-s6-2026-12-11/sdd-archive/`.
