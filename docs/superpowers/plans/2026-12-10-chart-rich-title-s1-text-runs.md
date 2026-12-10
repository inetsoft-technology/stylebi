# Chart Rich Title, Slice 1 (Text Runs End to End) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A modern-marked chart can carry a rich title made of text runs in a small grid; the server evaluates and lays it out, the browser draws exactly that, and every export and the print layout draw the same thing.

**Architecture:** A new package `inetsoft.uql.viewsheet.internal.richtitle` holds the model (stored as an optional `<richTitle>` child of the chart's `<titleInfo>`), a pure layout engine that turns resolved run text into cell, line and run geometry, and `RichTitlePainter`. `ChartVSAssemblyInfo` resolves the title (runtime values, TITLE-format inheritance, lane height) and exposes it to `VSChartModel`, the exporters and `VsToReportConverter`. The browser's `vs-rich-title` places every cell, line and run at the server's coordinates.

**Tech Stack:** Java 21, JUnit 5 with Spring test context (`core/src/test/java`), Jackson; Angular 21 standalone components with Vitest (`web/projects/portal`); Apache POI exporters (`utils/inetsoft-xml-formats`).

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-phase1-design.md` (approved 2026-12-10). This plan is slice 1 of §9. Read §3, §4.2 (D1, D2, D5, D6, D7, D8, D9), §4.3 (N1, N7, N14, N17, N18), §5 and §7 first. Slices 2-8 get their own plans.

## Global Constraints

- **Modern-marked only (N1).** Server gate: `ChartVSAssemblyInfo.isRichTitleActive()` = rich title present and `VizContext.of(this).modern`. Browser gate: `model.richTitle` is present (the server sends it only when active). Never the org gate (`.viz-shell`, `viewsheet.modernVisualization`).
- **Nothing changes without a rich title.** `<richTitle>` is written only when set; the `richTitle` JSON key is omitted when null (`@JsonInclude(NON_NULL)`); export and print paths for a chart without one run exactly as today.
- **An unmarked chart with a stored rich title** draws its one-line text (N17) as a plain title, in the browser and in every export, through `ChartVSAssemblyInfo.getTitle()`.
- **The server decides all text (N7).** The browser never wraps, ellipsizes or re-measures: runs use `white-space: pre`, cells use `overflow: hidden`, positions come from the server.
- **Layout constants**, in `RichTitleLayout` only: column gap 16 px, row gap 4 px, text runs abut (no gap), ellipsis `"…"` (U+2026). Default null text `"—"` (U+2014). Default cell box padding `Insets(3, 8, 3, 8)`. One-line text separator `" · "` (space, U+00B7, space).
- **Indices are 0-based** in the model and in the XML.
- **Java tests**: every new class carries `@Tag("core")`. A class whose code reaches `Common`, `SreeEnv`, `VizContext` density, formats or `ConfigurationContext` uses the Spring header of `core/src/test/java/inetsoft/uql/viewsheet/internal/TitleInfoTest.java`. Layout tests use `FakeTextMeasurer` (Task 3), never real fonts: CI fonts differ from Windows fonts. Run each new class on its own.
- **Commands** (worktree root `E:/StyleBI/git-worktree/feature-83691`):
  - core: `./mvnw -o test -pl core -Dtest=<Class>`
  - xml-formats (needs this core): `./mvnw -o install -pl core -DskipTests -Dmaven.repo.local=E:/StyleBI/git-worktree/_scratch/83691/m2 -Dmaven.repo.local.tail=E:/StyleBI`, then `./mvnw -o test -pl utils/inetsoft-xml-formats -Dtest=<Class> -Dmaven.repo.local=E:/StyleBI/git-worktree/_scratch/83691/m2 -Dmaven.repo.local.tail=E:/StyleBI`
  - web: `cd web && npx ng test portal --include="**/<file>.spec.ts" --watch=false` (after the one-time `npm ci` in Task 6; never junction `node_modules`).
- Repo files are CRLF; edit with the Edit tool. New Java files carry the repo's AGPL header (copy it from `TitleInfo.java`). No comments in `.html` templates; code comments are a short clause.
- Commits are made by the controller after each task's review (subagents cannot commit). Messages start `Feature #83691, ` and end with the `Co-Authored-By` line.

## Review Focus

Each line has its test in the task named.

- A cell outside the grid, or a span past its edge, in an imported or hand-edited file: the cell is skipped, the span clamped, nothing thrown (Task 3, `cellsOutsideTheGridAreSkippedAndSpansClamped`).
- A chart narrower than its auto columns: no negative size, the fill column is 0 wide with empty text, nothing thrown (Task 3, `autoColumnsNeverShrinkWhenTheLaneIsTooNarrow`).
- A rich title with no cells, or whose runs are all empty: content height 0, lane at the density height, `getTitle()` null so the plain fallback shows nothing (Tasks 2 and 3, `anEmptyTitleFlattensToNull`, `anEmptyTitleHasNoContent`).
- A hidden title on a marked chart with a rich title: no `richTitle` in the model and no title drawn in export (Task 5 `aHiddenTitleSendsNoRichTitle`, Task 8 `aHiddenRichTitleDrawsNothing`).
- A run whose runtime value is not a string (an array, a number without a run format): the first element, formatted with the TITLE format's format, never `[Ljava.lang.Object;@…` (Task 2, `nonStringValuesAreFormatted`).

## Order

Tasks 1 → 2 → 3 → 4 → 5, then 6 (needs 5) and 7 (needs 3), then 8 (needs 4 and 7), 9 (needs 7), 10 last.

---

### Task 1: Model and XML

**Files:**
- Create in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `RichTitle.java`, `TitleColumn.java`, `TitleRow.java`, `TitleCell.java`, `CellBox.java`, `TitleRun.java`, `TextRun.java`, `RunColor.java`
- Create: `core/src/test/resources/inetsoft/uql/viewsheet/internal/richtitle/gallery-s1.xml`
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleXmlTest.java` (Spring header)

**Interfaces:**
- Produces:
  - `RichTitle implements XMLSerializable, Cloneable, Serializable`: `List<TitleColumn> getColumns()`, `List<TitleRow> getRows()`, `List<TitleCell> getCells()` (live lists); `List<TitleRun> getRuns()` (reading order: cells by row, then col; runs in order); `List<DynamicValue> getDynamicValues()`; `void resetRuntimeValues()`; `String nextRunId()`; `void writeXML(PrintWriter)`; `void parseXML(Element richTitleElement)`; `RichTitle clone()` (deep); `equals`/`hashCode`.
  - `TitleColumn(Width, Align)`, enums `TitleColumn.Width {AUTO, FILL}`, `TitleColumn.Align {START, CENTER, END}`, getters and setters.
  - `TitleRow(int height, VAlign)`; `height` 0 = auto; enum `TitleRow.VAlign {BASELINE, START, CENTER, END}`.
  - `TitleCell(int row, int col)`: `getRowSpan()/setRowSpan(int)` and `getColSpan()/setColSpan(int)` (default 1), `isHideWhenNarrow()/setHideWhenNarrow(boolean)`, `CellBox getBox()/setBox(CellBox)` (null = no box), `List<TitleRun> getRuns()`.
  - `CellBox`: `RunColor getBackground()/setBackground`, `RunColor getForeground()/setForeground`, `int getRadius()/setRadius` (default 0), `Insets getPadding()/setPadding` (default `new Insets(3, 8, 3, 8)`).
  - `abstract TitleRun implements Cloneable, Serializable`: `String getId()/setId`, `Font getFont()/setFont` (null = inherit), `RunColor getForeground()/setForeground` (null = inherit), `boolean isBreakBefore()/setBreakBefore`, `abstract List<DynamicValue> getDynamicValues()`, `abstract void resetRuntimeValues()`, `abstract void writeXML(PrintWriter)`, `static TitleRun parse(Element)` (null for an unknown tag), `TitleRun clone()`.
  - `TextRun extends TitleRun`: `TextRun(String id, String value)`, `DynamicValue2 getValue()` (type `XSchema.STRING`), `void setValue(String)` (sets the design value), `XFormatInfo getFormat()/setFormat` (null = the TITLE format's), `String getNullText()` (`DEFAULT_NULL_TEXT = "—"` when unset), `void setNullText(String)`.
  - `RunColor` (immutable): `static RunColor fixed(Color)`, `Color getColor()`, `String toAttribute()` (`#rrggbb`, lower case), `static RunColor parse(String)` (null for null, empty or unrecognised), `equals`/`hashCode`.
  - XML, attributes written only when not default, enum values lower case:
    ```
    <richTitle>
      <column width="auto|fill" align="start|center|end"/>
      <row height="0" vAlign="baseline|start|center|end"/>
      <cell row="0" col="0" [rowSpan="2"] [colSpan="2"] [hideWhenNarrow="true"]>
        [<box [bg="#rrggbb"] [fg="#rrggbb"] [radius="18"] [padding="3,8,3,8"]/>]
        <text id="r1" [font="Roboto-BOLD-13"] [fg="#rrggbb"] [breakBefore="true"] [nullText="n/a"]>
          <value><![CDATA[...]]></value>
          [<XFormatInfo>...</XFormatInfo>]
        </text>
      </cell>
    </richTitle>
    ```
    Fonts via `StyleFont.toString` / `StyleFont.decode`; formats via `XFormatInfo.writeXML` / `parseXML`; the value is the `DynamicValue2` design value.

- [ ] **Step 1: Write the fixture** `gallery-s1.xml`: the four gallery patterns (spec §4.1), text-only, for these tests and for the Task 10 hand check.

```xml
<gallery>
  <pattern name="A"><richTitle>
    <column width="fill" align="start"/><column width="auto" align="end"/>
    <row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/>
    <cell row="0" col="0"><text id="r1" font="Roboto-BOLD-13" fg="#4b5563"><value><![CDATA[Revenue]]></value></text></cell>
    <cell row="0" col="1"><text id="r2" font="Roboto-PLAIN-12" fg="#6b7280"><value><![CDATA[Q3 2026]]></value></text></cell>
    <cell row="1" col="0">
      <text id="r3" font="Roboto-BOLD-30"><value><![CDATA[=formatNumber(4.82, '$0.00') + 'M']]></value></text>
      <text id="r4" font="Roboto-BOLD-13" fg="#146c2e"><value><![CDATA[  +12.4%]]></value></text>
      <text id="r5" font="Roboto-PLAIN-12" fg="#6b7280"><value><![CDATA[  vs Q2]]></value></text>
    </cell>
    <cell row="1" col="1"><text id="r6" font="Roboto-PLAIN-12" fg="#6b7280"><value><![CDATA[Target $4.50M]]></value></text></cell>
  </richTitle></pattern>
  <pattern name="B"><richTitle>
    <column width="fill" align="start"/><column width="auto" align="end"/>
    <row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/>
    <cell row="0" col="0"><text id="r1" font="Roboto-BOLD-14"><value><![CDATA[Orders by Region]]></value></text></cell>
    <cell row="0" col="1" hideWhenNarrow="true"><text id="r2" font="Roboto-PLAIN-12" fg="#6b7280"><value><![CDATA[Updated 9:40 AM]]></value></text></cell>
    <cell row="1" col="0"><text id="r3" font="Roboto-PLAIN-12"><value><![CDATA[North 12,480   South 9,115   West 20,307]]></value></text></cell>
    <cell row="1" col="1"><text id="r4" font="Roboto-BOLD-12"><value><![CDATA[Total 41,902]]></value></text></cell>
  </richTitle></pattern>
  <pattern name="C"><richTitle>
    <column width="auto" align="center"/><column width="fill" align="start"/><column width="auto" align="end"/>
    <row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/>
    <cell row="0" col="0" rowSpan="2"><box bg="#0f766e" fg="#ffffff" radius="18" padding="6,12,6,12"/>
      <text id="r1" font="Roboto-BOLD-28"><value><![CDATA[98.2%]]></value></text>
      <text id="r2" font="Roboto-BOLD-12" breakBefore="true"><value><![CDATA[SLA]]></value></text>
    </cell>
    <cell row="0" col="1"><text id="r3" font="Roboto-BOLD-16"><value><![CDATA[Service uptime]]></value></text></cell>
    <cell row="0" col="2"><text id="r4" font="Roboto-PLAIN-12" fg="#6b7280"><value><![CDATA[Last 30 days]]></value></text></cell>
    <cell row="1" col="1"><text id="r5" font="Roboto-PLAIN-12"><value><![CDATA[Target 99.0%   +0.8 pts]]></value></text></cell>
    <cell row="1" col="2"><box bg="#fde8e8" fg="#b42318" radius="999" padding="2,8,2,8"/>
      <text id="r6" font="Roboto-BOLD-12"><value><![CDATA[Breach]]></value></text>
    </cell>
  </richTitle></pattern>
  <pattern name="D"><richTitle>
    <column width="fill" align="start"/><column width="auto" align="end"/>
    <row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/>
    <cell row="0" col="0"><text id="r1" font="Roboto-BOLD-16"><value><![CDATA[Pipeline Health]]></value></text></cell>
    <cell row="0" col="1"><text id="r2" font="Roboto-BOLD-22"><value><![CDATA[$12.6M]]></value></text></cell>
    <cell row="1" col="0"><text id="r3" font="Roboto-ITALIC-12" fg="#6b7280"><value><![CDATA[Open deals by stage · FY27]]></value></text></cell>
    <cell row="1" col="1"><box bg="#e7f5ec" fg="#146c2e" radius="999"/><text id="r4" font="Roboto-BOLD-12"><value><![CDATA[+2.1% WoW]]></value></text></cell>
    <cell row="2" col="0" colSpan="2"><text id="r5" font="Roboto-PLAIN-12"><value><![CDATA[On track 18   At risk 4   Stalled 2]]></value></text></cell>
  </richTitle></pattern>
</gallery>
```

- [ ] **Step 2: Write the failing tests** in `RichTitleXmlTest` (a `pattern(String name)` helper parses that pattern's `<richTitle>` from the fixture):
  - `everyGalleryPatternRoundTrips`: for A-D, `parse(write(rt))` equals `rt`, and writing it again gives the same string.
  - `patternCParsesItsPillCell`: cell (0,0) has rowSpan 2, box `bg` `#0f766e`, radius 18, padding `(6,12,6,12)`; run `r2` is a `TextRun` with `isBreakBefore()`.
  - `defaultsWriteNoOptionalAttributes`: a `TitleCell(0,0)` holding `new TextRun("r1", "x")` writes no `rowSpan`, `colSpan`, `hideWhenNarrow`, `font`, `fg`, `breakBefore` or `nullText`, and no `<box>`.
  - `cloneIsDeep`: changing the clone's run value, column width, cell span and box radius leaves the original equal to a fresh parse.
  - `equalsSeesEveryField`: changing any one of column align, row vAlign, cell hideWhenNarrow, run font, run fg, nullText or format makes `equals` false.
  - `aMissingRunIdIsAssigned`: `<text>` without `id` parses with a non-empty id unique in the title.
  - `nextRunIdNeverReusesAnId`: runs `r1`, `r3`, `title` → `"r4"`; no runs → `"r1"`.
  - `anUnknownRunElementIsSkipped`: a `<symbol .../>` inside a cell parses without error and the cell keeps its text runs only.
  - `dynamicValuesAreTheRunValuesInReadingOrder`: pattern A → six values, the third's design value is `=formatNumber(4.82, '$0.00') + 'M'`.
  - `resetClearsRuntimeValues`: after `setRValue("x")` on every run value, `resetRuntimeValues()` leaves every `getRValue()` null.
  - `runColorParsesOnlyHexColours`: `parse("#0F766E").getColor()` is `new Color(0x0f766e)` and `toAttribute()` is `"#0f766e"`; `parse(null)`, `parse("")` and `parse("tone:good")` are null.

- [ ] **Step 3: Run, expect FAIL** (classes missing). `./mvnw -o test -pl core -Dtest=RichTitleXmlTest`
- [ ] **Step 4: Implement** the eight classes to the Interfaces above. `parseXML` keeps document order for columns, rows, cells and runs; it assigns `nextRunId()` to a run without an id after all runs are read.
- [ ] **Step 5: Run, expect PASS.** Same command.
- [ ] **Step 6: Commit** (controller): `Feature #83691, rich title model and XML`.

### Task 2: Title storage and the one-line text

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/TitleInfo.java` (field; `writeContents(PrintWriter, VSCompositeFormat, Viewsheet, String)`; `parseContents(Element)`; `clone`; `equals`; `getViewDynamicValues`; `resetRuntimeValues`)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java` (`getTitle()` at ~3288 plus new methods)
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleText.java`
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/TitleInfoRichTitleTest.java`, `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleTextTest.java`, `core/src/test/java/inetsoft/uql/viewsheet/internal/ChartRichTitleInfoTest.java` (all with the Spring header; the last copies `marked(...)` and the density reset from `TitleLaneHeightRowTest`)

**Interfaces:**
- Consumes: Task 1 model.
- Produces:
  - `TitleInfo.getRichTitle(): RichTitle`, `setRichTitle(RichTitle)`.
  - `ChartVSAssemblyInfo.getRichTitle()`, `setRichTitle(RichTitle)`, `boolean isRichTitleActive()`.
  - `ChartVSAssemblyInfo.getTitle()`: with a rich title, `RichTitleText.flatten(rich, getFormatInfo().getFormat(TITLEPATH, false))`; without, as today.
  - `RichTitleText` (static): `String runText(TextRun run, VSCompositeFormat titleFormat)`, `String cellText(TitleCell cell, VSCompositeFormat titleFormat)`, `String flatten(RichTitle rt, VSCompositeFormat titleFormat)` (null when the result is empty), `String CELL_SEPARATOR = " · "`.
  - Rules: `runText` takes `getValue().getRuntimeValue(true)`; null gives `getNullText()`; otherwise formats with the run's `XFormatInfo` when set (`TableFormat.getFormat(format, spec)`), else with the TITLE format's format (`TableFormat.getFormat(fmt.getFormat(), fmt.getFormatExtent())`), through `XUtil.format`. `cellText` joins a line's text runs as written and the cell's lines with one space. `flatten` joins non-blank trimmed cell texts in reading order with `CELL_SEPARATOR`; hide-when-narrow cells are included.

- [ ] **Step 1: Write the failing tests.**
  - `TitleInfoRichTitleTest`:
    - `withoutARichTitleNothingIsWritten`: `new TitleInfo("a title")` written with the helper of `TitleInfoTest` contains no `richTitle`.
    - `aRichTitleRoundTripsInsideTitleInfo`: pattern A survives write and parse; `equals` holds.
    - `cloneCopiesTheRichTitleDeeply`, `equalsComparesTheRichTitle`.
    - `viewDynamicValuesIncludeEveryRunValue`: the plain title value first, then the six run values of pattern A.
    - `resetClearsRunRuntimeValues`.
  - `RichTitleTextTest`:
    - `textRunsJoinAsWrittenAndCellsWithASeparator`: pattern A with runtime values set (r3 `"$4.82M"`) → `"Revenue · Q3 2026 · $4.82M  +12.4%  vs Q2 · Target $4.50M"`.
    - `linesInACellJoinWithASpace`: pattern C → begins `"98.2% SLA · Service uptime"`.
    - `nullShowsTheNullText`: unset runtime value → `"—"`; with `setNullText("n/a")` → `"n/a"`.
    - `aRunFormatWins`: runtime `4820.46` with `new XFormatInfo(XConstants.DECIMAL_FORMAT, "#,##0.0")` → `"4,820.5"`.
    - `theTitleFormatsFormatIsTheDefault`: no run format, TITLE format with `DecimalFormat` `"0.00"`, runtime `3` → `"3.00"`.
    - `nonStringValuesAreFormatted` (Review Focus): runtime `new Object[] {3, 4}` → `"3"`; runtime `Integer.valueOf(7)` with no format → `"7"`.
    - `hiddenWhenNarrowCellsAreIncluded`: pattern B contains `"Updated 9:40 AM"`.
    - `anEmptyTitleFlattensToNull` (Review Focus): `new RichTitle()` → null; a cell whose only run is `""` adds nothing.
  - `ChartRichTitleInfoTest`:
    - `activeOnlyWhenMarked`: a rich title on a marked chart → `isRichTitleActive()`; on an unmarked chart → false; a marked chart without one → false.
    - `getTitleIsTheOneLineTextMarkedOrNot`: both charts return the flattened pattern B text; `getTitleValue()` is still `"Chart"`.
    - `aChartWithoutARichTitleWritesTheSameXml`: a marked chart's `writeXML` output is identical before and after `setRichTitle(null)` on a fresh chart, and contains no `richTitle`.
    - `aChartsRichTitleRoundTrips`: pattern C on a marked chart survives `writeXML` and `parseXML`.
- [ ] **Step 2: Run the three classes, expect FAIL.** `./mvnw -o test -pl core -Dtest="TitleInfoRichTitleTest,RichTitleTextTest,ChartRichTitleInfoTest"`
- [ ] **Step 3: Implement.** `TitleInfo` writes `richTitle.writeXML(writer)` at the end of the four-argument `writeContents` and reads it in `parseContents` from the `richTitle` child (absent → null). `getViewDynamicValues` returns `title` followed by the run values. `ChartVSAssemblyInfo.isRichTitleActive()` is `getRichTitle() != null && VizContext.of(this).modern`.
- [ ] **Step 4: Run the three classes plus `TitleInfoTest`, `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`; expect PASS.**
- [ ] **Step 5: Commit** (controller): `Feature #83691, store the rich title on the chart title and flatten it to one line`.

### Task 3: Layout engine

**Files:**
- Create in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `TextMeasurer.java`, `RunContent.java`, `RichTitleLayout.java`, `ResolvedRichTitle.java`, `ResolvedCell.java`, `ResolvedLine.java`, `ResolvedRun.java`
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/FakeTextMeasurer.java` (helper), `RichTitleLayoutTest.java` (no Spring needed: it never touches `Common`)

**Interfaces:**
- Consumes: Task 1 model.
- Produces:
  - `interface TextMeasurer { float width(String text, Font font); float height(Font font); float ascent(Font font); static TextMeasurer common(); }`. `common()` uses `Common.stringWidth(text, font)`, `Common.getHeight(font)`, `Common.getAscent(font)`.
  - `final class RunContent`: `RunContent(String text, Font font, Color color)`, getters.
  - `final class RichTitleLayout`: `static final int COLUMN_GAP = 16, ROW_GAP = 4`; `static final String ELLIPSIS = "…"`; `static ResolvedRichTitle layout(RichTitle rt, Map<String, RunContent> content, int width, TextMeasurer m)`. Content is keyed by run id; a run without content is skipped. A cell box's foreground does not matter here (the resolver bakes it into `RunContent`); its background and radius are copied to the cell.
  - `ResolvedRichTitle implements Serializable`: `ResolvedRichTitle(int width, int[] columnWidths, int[] rowHeights, List<ResolvedCell> cells)`; `getWidth()`, `getColumnWidths()`, `getRowHeights()`, `getColumnGap()` (16), `getRowGap()` (4), `getCells()` (in reading order: by row, then col), `getContentHeight()`, `getLaneHeight()/setLaneHeight(int)`, `getOffsetY()/setOffsetY(int)`.
  - `ResolvedCell implements Serializable`: `ResolvedCell(int row, int col, int rowSpan, int colSpan, int x, int y, int width, int height)`, getters, `List<ResolvedLine> getLines()`, `String getBackground()` (`#rrggbb` or null), `@JsonIgnore Color getBackgroundColor()`, `setBackgroundColor(Color)`, `int getRadius()/setRadius(int)`. Coordinates are relative to the grid origin.
  - `ResolvedLine implements Serializable`: `ResolvedLine(int x, int top, int width, int height, int ascent, List<ResolvedRun> runs)`, getters; `x`/`top` relative to the cell.
  - `ResolvedRun implements Serializable`: `ResolvedRun(String text, Font font, Color color, int x, int top, int width, int height, int ascent)`; `getText()`, `getX()`, `getTop()` (relative to the line), `getWidth()`, `getHeight()`, `getAscent()`, `@JsonIgnore Font getAwtFont()`, `@JsonIgnore Color getAwtColor()`, `String getCssFont()` (`VSCSSUtil.getFont(font)`), `String getColor()` (`#rrggbb`).
- Algorithm (the tests below pin it; widths, heights and ascents are `ceil`ed per run, divisions are integer):

```
cells:   skip a cell whose row or col is outside the grid; clamp spans to the grid
measure: split each cell's runs into lines at breakBefore; runs abut
         line.width = Σ run widths, line.height = max run height, line.ascent = max run ascent,
         run.top = line.ascent − run ascent
         cell contentW = max line width + box l + r, contentH = Σ line heights + box t + b
columns: repeat
           auto[c] = max contentW of colSpan-1 cells in AUTO column c (0 if none)
           fillNeed[c] = same max for FILL columns
           visible(c) = FILL or auto[c] > 0
           need = Σ auto + Σ fillNeed + COLUMN_GAP × (visible count − 1)
           stop when need ≤ width or no hideWhenNarrow cell is left
           drop the last hideWhenNarrow cell in reading order (highest row, then highest col)
         each FILL width = max(0, width − Σ auto − COLUMN_GAP × (visible − 1)) / fill count,
           remainder to the last FILL column
         colX: x = 0; for each c: colX[c] = x; if visible(c): x += colW[c] + COLUMN_GAP
         cell x = colX[first], width = colX[last] + colW[last] − colX[first]
ellipsis: every line wider than its cell's room (width − box l − r) shortens its own last run to the longest
         prefix p with width(p + "…") ≤ room − the line's other runs, or "" if "…" alone does not fit; lines that
         fit are untouched (ruling R12)
rows:    BASELINE row: base = max over its rowSpan-1 cells of (box t + first line ascent);
           a cell's shift = base − (box t + first line ascent)
         START/CENTER/END: shift = 0 / (cellH − contentH) / 2 / cellH − contentH, cellH = the row height
         AUTO row height = max over rowSpan-1 cells of (shift + contentH); fixed rows keep their height
         a rowSpan cell (aligned as START) taller than its spanned rows + gaps grows its last spanned row
         rowY: y = 0; for each r: rowY[r] = y; if height[r] > 0: y += height[r] + ROW_GAP
         contentHeight = y − ROW_GAP when any row has height, else 0
lines:   line.top = box t + shift + Σ heights of the lines above it
         line.x = START: box l | CENTER: box l + (innerW − line.width) / 2 | END: box l + innerW − line.width,
           innerW = cell width − box l − r; box l when the line is wider than innerW
```

- [ ] **Step 1: Write `FakeTextMeasurer`**: `width = text.length() × font.getSize() / 2f`, `height = font.getSize() + 4`, `ascent = font.getSize()`. Fonts in the tests are `new Font("Dialog", Font.PLAIN, n)`, written `f10`, `f20` below (f10: 5 px per char, height 14, ascent 10).
- [ ] **Step 2: Write the failing tests** in `RichTitleLayoutTest` (exact values from the fake measurer):
  - `autoColumnTakesItsWidestCellAndFillTakesTheRest`: width 400, columns [FILL start, AUTO end], two BASELINE auto rows; (0,0) "Revenue" f10, (0,1) "Q3 2026" f10, (1,0) "$4.82M" f20, (1,1) "Target $4.50M" f10 → `columnWidths` `[319, 65]`, `rowHeights` `[14, 24]`, `contentHeight` 42; cell (1,1) at x 335, y 18, 65 × 24.
  - `endAlignmentPlacesTheLineAtTheRight`: same layout, cell (0,1) line x 30. `centerAlignmentCentresTheLine`: one FILL center column, width 100, "Revenue" f10 → line x 32.
  - `baselineAlignsRunsAcrossCellsInARow`: same layout, row 1: cell (1,0) line top 0, cell (1,1) line top 10.
  - `textRunsAbutInALine`: runs "Target " and "$4.50M" (f10) → run x 0 and 35, line width 65.
  - `aBreakStartsANewLineInTheCell`: one AUTO center column; runs "98.2%" f20 and "SLA" f10 with `breakBefore` → column 50; lines at top 0 (height 24) and top 24 (height 14); second line x 17.
  - `aSpanningCellCoversItsColumnsAndTheGap`: width 300, columns [AUTO, FILL], (0,0) "A" f10, (1,0) colSpan 2 "Total" f10 → cell (1,0) x 0, width 300.
  - `aRowSpanGrowsItsLastRow`: columns [AUTO, AUTO], (0,0) rowSpan 2 "X" `new Font("Dialog", Font.PLAIN, 30)`, (0,1) and (1,1) "a" f10 → `rowHeights` `[14, 16]`.
  - `hideWhenNarrowDropsTheLastMarkedCellFirst`: columns [FILL, AUTO, AUTO], one row: "Title", "Updated 9:40" (hide), "Total 41,902" (hide), all f10. Width 177 → 3 cells; 176 → cells (0,0), (0,1); 100 → (0,0) only.
  - `theFillColumnEllipsizesItsLastTextRun`: width 120, [FILL, AUTO]; (0,0) runs "Revenue " and "(all regions)", (0,1) "Q3 2026" → fill 69, last run text `"(all…"`, column 1 still 35.
  - `autoColumnsNeverShrinkWhenTheLaneIsTooNarrow` (Review Focus): width 30, [FILL, AUTO], "Revenue" and "Q3 2026" → `columnWidths` `[0, 35]`, cell (0,1) x 16, cell (0,0) run text `""`, no negative value anywhere.
  - `aFixedRowKeepsItsHeight`: row height 40, one cell "a" f10: BASELINE and START → line top 0, CENTER → 13, END → 26; `rowHeights` `[40]`.
  - `aCellBoxAddsItsPaddingAndCarriesItsBackground`: AUTO column, box padding (3,8,3,8), bg `#0f766e`, radius 18, "98.2%" f20 → column 66, row 30, line x 8, top 3, cell background `"#0f766e"`, radius 18.
  - `cellsOutsideTheGridAreSkippedAndSpansClamped` (Review Focus): 2 × 2 grid, a cell at row 5 → absent; cell (1,1) with colSpan 3 → `getColSpan()` 1.
  - `anEmptyTitleHasNoContent` (Review Focus): `new RichTitle()` → no cells, empty width and height arrays, `contentHeight` 0.
  - `aRunWithoutContentIsSkipped`.
- [ ] **Step 3: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleLayoutTest`
- [ ] **Step 4: Implement** the classes and `RichTitleLayout.layout` per the algorithm.
- [ ] **Step 5: Run, expect PASS.**
- [ ] **Step 6: Commit** (controller): `Feature #83691, rich title layout`.

### Task 4: Resolver and lane height

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolver.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java` (`getTitleHeight()` at ~3353; new `resolveRichTitle` methods)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/ChartRichTitleResolveTest.java` (copy the header, `marked(...)` and density reset of `TitleLaneHeightRowTest`); `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleSandboxTest.java` (copy the header and `RuntimeViewsheetExtension` setup of `core/src/test/java/inetsoft/report/io/viewsheet/AbstractVSExporterExpandChartTest.java`: `GraphRenderTest.zip`, entry `1^128^__NULL__^TEST_GraphRender`, chart `Chart1`)

**Interfaces:**
- Consumes: Tasks 1-3.
- Produces:
  - `RichTitleResolver.resolve(RichTitle rt, VSCompositeFormat titleFormat, Insets titlePadding, int laneWidth, int minLaneHeight, int authorHeight, TextMeasurer m): ResolvedRichTitle`; `authorHeight` ≤ 0 means automatic. Chart-free, so the KPI card can reuse it.
    - Content per run: text `RichTitleText.runText`; font = run font, else `titleFormat.getFont()`, else `new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, Font.BOLD, 11)`; colour = run fg, else the cell box fg, else `titleFormat.getForeground()`, else `Color.BLACK`.
    - `inner = laneHeight − titlePadding.top − titlePadding.bottom`.
    - Automatic: `laneHeight = max(contentHeight + padding top + bottom, minLaneHeight)`, `offsetY = (inner − contentHeight) / 2`.
    - Author height: `laneHeight = authorHeight`, `offsetY = 0` (rows clip at the bottom, N14).
  - `ChartVSAssemblyInfo.resolveRichTitle(): ResolvedRichTitle`: null unless `isRichTitleActive()`. Lane width = `getPixelSize().width − getPadding().left − getPadding().right − titlePadding.left − titlePadding.right` (null paddings count as 0). Min = `VSDensityDefaults.titleHeight(VizContext.of(this))`. Author height = `getTitleHeightValue()` when `isUserTitleHeight()`, else 0. Measurer `TextMeasurer.common()`.
  - `ChartVSAssemblyInfo.resolveRichTitle(int laneWidth)`, the same with a given width (print layout).
  - `getTitleHeight()`: when `isRichTitleActive() && !isUserTitleHeight()`, the resolved `getLaneHeight()`; otherwise unchanged.
- [ ] **Step 1: Write the failing tests.**
  - `ChartRichTitleResolveTest` (real fonts, so relations, not pixels):
    - `runsInheritTheTitleFontAndColour`: a run without font or fg resolves to `getFormat(TITLEPATH, false).getFont()` and `.getForeground()`.
    - `aRunsOwnFontAndColourWin`.
    - `aBoxForegroundColoursItsRuns`: pattern C's "98.2%" is white.
    - `theLaneIsTheContentPlusTitlePaddingAtLeastTheDensityHeight`: compact density (26). Pattern A → lane = content + padding > 26. One f10 run → lane 26, `offsetY` = (26 − padding − content) / 2.
    - `anAuthorHeightWinsAndClips`: `setUserTitleHeight(true)`, `setTitleHeightValue(18)`, pattern A → lane 18, `offsetY` 0, `getTitleHeight()` 18.
    - `getTitleHeightIsTheRichLaneHeight`: no author height → equals `resolveRichTitle().getLaneHeight()`.
    - `anUnmarkedChartDoesNotResolve`: null; `getTitleHeight()` is the value without a rich title.
    - `laneWidthIsTheChartLessBothPaddings`: pixel size 400 × 300, chart padding (0,10,0,10), title padding (4,8,4,8) → width 364.
  - `RichTitleSandboxTest`:
    - `anExpressionRunIsEvaluatedByTheSandbox`: mark `Chart1`, set a one-run title `=1+2`, `box.executeDynamicValues("Chart1", info.getDynamicValues())` → the resolved run text is `"3"`.
    - `aVariableRunReadsTheParameter`: run `$(region)` with the variable `region` = `"West"` set in the sandbox's variable table → `"West"`.
- [ ] **Step 2: Run both, expect FAIL.** `./mvnw -o test -pl core -Dtest="ChartRichTitleResolveTest,RichTitleSandboxTest"`
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run both plus `TitleLaneHeightRowTest`, `ChartRichTitleInfoTest`, `ChartAutoTitleTest`; expect PASS.**
- [ ] **Step 5: Commit** (controller): `Feature #83691, resolve the rich title and size its lane`.

### Task 5: Chart client model

**Files:**
- Modify: `core/src/main/java/inetsoft/web/viewsheet/model/chart/VSChartModel.java` (constructor ~52-98; field and accessors near the title fields at ~442-462)
- Test: `core/src/test/java/inetsoft/web/viewsheet/model/chart/VSChartModelRichTitleTest.java` (copy the header and the `assembly(VizMark, boolean)` helper of `VSChartModelTitleLaneTest`; build models with `new VSChartModel(assembly, mock(RuntimeViewsheet.class))`)

**Interfaces:**
- Consumes: Task 4 `resolveRichTitle()`.
- Produces: `VSChartModel.getRichTitle(): ResolvedRichTitle` annotated `@JsonInclude(JsonInclude.Include.NON_NULL)`, and `setRichTitle(ResolvedRichTitle)`. The constructor sets it to `info.isTitleVisible() ? info.resolveRichTitle() : null`. JSON names are the getter names of Task 3 (`columnWidths`, `rowHeights`, `columnGap`, `rowGap`, `contentHeight`, `laneHeight`, `offsetY`, `cells[].lines[].runs[].text/x/top/width/height/ascent/cssFont/color`, `cells[].background/radius`).
- [ ] **Step 1: Write the failing tests** (JSON through `new ObjectMapper().valueToTree(model)`):
  - `noRichTitleMeansNoKey`: a marked chart without one → no `richTitle` field.
  - `aMarkedChartSendsItsResolvedTitle`: pattern A, run values set → `richTitle.cells[0].lines[0].runs[0].text` is `"Revenue"`, `cssFont` is non-empty, `color` matches `#[0-9a-f]{6}`, and no `awtFont`/`awtColor` key.
  - `anUnmarkedChartSendsOnlyItsOneLineText`: no `richTitle`; `getTitle()` is the flattened text.
  - `aHiddenTitleSendsNoRichTitle` (Review Focus).
  - `theTitleFormatHeightIsTheLaneHeight`: `getTitleFormat().getHeight()` equals `info.resolveRichTitle().getLaneHeight()`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=VSChartModelRichTitleTest`
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it plus `VSChartModelTitleLaneTest`, `VSChartModelOriginalSizeTest`; expect PASS.**
- [ ] **Step 5: Commit** (controller): `Feature #83691, send the resolved rich title on the chart model`.

### Task 6: Browser drawing

**Files:**
- Create: `web/projects/portal/src/app/vsobjects/model/rich-title-model.ts`
- Modify: `web/projects/portal/src/app/vsobjects/model/vs-chart-model.ts` (add `richTitle?: RichTitleModel`)
- Create: `web/projects/portal/src/app/vsobjects/objects/title/vs-rich-title.component.ts`, `.html`, `.scss`, `.spec.ts`
- Modify: `web/projects/portal/src/app/vsobjects/objects/title/vs-title.component.ts`, `.html`, `.spec.ts`
- Modify: `web/projects/portal/src/app/vsobjects/objects/chart/vs-chart.component.html` (the `<vs-title>` element at ~62-85)

**Interfaces:**
- Consumes: Task 5 JSON.
- Produces:
  - `rich-title-model.ts` exports four interfaces mirroring the JSON: `RichTitleModel { width; columnWidths: number[]; rowHeights: number[]; columnGap; rowGap; contentHeight; laneHeight; offsetY; cells: RichTitleCellModel[] }`, `RichTitleCellModel { row; col; rowSpan; colSpan; x; y; width; height; background?: string; radius; lines: RichTitleLineModel[] }`, `RichTitleLineModel { x; top; width; height; ascent; runs: RichTitleRunModel[] }`, `RichTitleRunModel { text: string; x; top; width; height; ascent; cssFont: string; color: string }` (unlisted types `number`).
  - `VSRichTitle`: selector `vs-rich-title`, standalone, OnPush, `imports: [SafeFontDirective]`, `@Input() model: RichTitleModel`.
  - `VSTitle`: `@Input() richTitle: RichTitleModel`.
- Rendering:
  - Host: `display: block; position: relative; align-self: flex-start; width: 100%`.
  - `.rich-title-content`: `position: relative`, height `contentHeight`, `margin-top: offsetY`.
  - Each cell is a `.rich-title-cell` div: absolute at `x`, `y`, `width`, `height`, with its `background` and `border-radius`, and an inline `overflow: hidden`.
  - Each line is a `.rich-title-line` div: absolute at `x`, `top`, `width`, `height`.
  - Each run is a `.rich-title-run` span: absolute at `x`, `top`; `height` and `line-height` = run height; an inline `white-space: pre`; `[safeFont]="run.cssFont"`; `color`.
  - `overflow` and `white-space` are inline (not in the SCSS), because they carry N7 and the spec checks them on the element.
  - Loops use `@for … track $index`.
- [ ] **Step 1: Install web dependencies once** in the worktree: `cd web && npm ci`. Expected: exit 0 and `web/node_modules` present.
- [ ] **Step 2: Write the failing tests.**
  - `vs-rich-title.component.spec.ts` (TestBed like `vs-title.component.spec.ts`, host template `<vs-rich-title [model]="model">`; the model is the Task 3 `autoColumnTakesItsWidestCellAndFillTakesTheRest` result written out as a literal, plus `offsetY: 5`):
    - `places the content at the server offset`: `.rich-title-content` has `style.marginTop` `"5px"` and `style.height` `"42px"`.
    - `places every cell at its rectangle`: the fourth `.rich-title-cell` has left `"335px"`, top `"18px"`, width `"65px"`, height `"24px"`.
    - `draws each run at its position with its colour`: the first run's text is `"Revenue"`, left `"0px"`, `style.color` `"rgb(75, 85, 99)"` for `#4b5563`.
    - `keeps the spaces the author typed`: a run `"Target "` keeps its trailing space in `textContent`.
    - `paints a cell box`: a cell with background `"#0f766e"` and radius 18 → `style.background` contains `rgb(15, 118, 110)`, `borderRadius` `"18px"`.
    - `clips instead of wrapping`: every cell's `style.overflow` is `hidden` and every run's `style.whiteSpace` is `pre`.
  - `vs-title.component.spec.ts`:
    - `draws vs-rich-title instead of the HTML text when it has a rich title`: no `.title-text`.
    - `does not open the inline editor on a rich title`: a dblclick on `.title-content` leaves no `input`.
- [ ] **Step 3: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/objects/title/*.spec.ts" --watch=false`
- [ ] **Step 4: Implement.**
  - `vs-title.component.html`: inside `.title-content`, render `<vs-rich-title [model]="richTitle">` when `richTitle` is set, else the existing `.title-text`.
  - `vs-title.component.ts`: a `startEditing()` method that returns early when `richTitle` is set; every place in the template that sets `editingTitle = true` calls it instead.
  - `vs-chart.component.html`: `[richTitle]="model.richTitle"`.
- [ ] **Step 5: Run, expect PASS**, then also `--include="**/vsobjects/objects/chart/*.spec.ts"`.
- [ ] **Step 6: Commit** (controller): `Feature #83691, draw the rich title in the browser`.

### Task 7: Painter

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitlePainter.java`
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitlePainterTest.java` (Spring header)

**Interfaces:**
- Consumes: Task 3 `ResolvedRichTitle`.
- Produces: `RichTitlePainter implements Painter`:
  - `RichTitlePainter(ResolvedRichTitle rt)`.
  - `paint(Graphics g, int x, int y, int w, int h)`: (x, y) is the lane's content box; content starts at `y + rt.getOffsetY()`.
  - Per cell: on a `g.create()` copy clipped to the cell rectangle, fill the box background (antialiased `fillRoundRect`, arc = `min(2 × radius, min(width, height))`). Then call `drawRun(g2, run, cellX + line.x + run.x, cellY + line.top + run.top + run.ascent)` for each run.
  - `protected void drawRun(Graphics g, ResolvedRun run, float x, float baseline)`: sets the run's font and colour, then `Common.drawString(g, run.getText(), x, baseline)`.
  - `getPreferredSize()` = `(rt.getWidth(), rt.getOffsetY() + rt.getContentHeight())`; `isScalable()` = true.
  - `static BufferedImage toImage(ResolvedRichTitle rt, int width, int height, double scale)`: transparent `TYPE_INT_ARGB` of `ceil(width × scale) × ceil(height × scale)`, `scale`d graphics, `paint(g, 0, 0, width, height)`.
- [ ] **Step 1: Write the failing tests** (layouts built with `RichTitleLayout` and `FakeTextMeasurer` from Task 3; a subclass overrides `drawRun` to record text, x and baseline):
  - `drawsEachRunAtItsCellLineAndRunOffsets`: the Task 3 two-row layout with `offsetY` 0, painted at (10, 20) → `"Revenue"` at (10, 30); `"Target $4.50M"` at (345, 58).
  - `theOffsetMovesEveryRunDown`: `setOffsetY(5)` → `"Revenue"` baseline 35.
  - `fillsACellBoxBehindItsRuns`: the Task 3 box layout painted by the recording subclass (so no glyph is drawn) on a 100 × 40 ARGB image → pixel (33, 15) is `0xff0f766e`; pixel (99, 39) has alpha 0.
  - `preferredSizeIsTheContent`.
  - `toImageIsTransparentAndScaled`: `toImage(rt, 100, 30, 2.0)` → 200 × 60; pixel (0, 0) alpha 0.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitlePainterTest`
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run, expect PASS.**
- [ ] **Step 5: Commit** (controller): `Feature #83691, paint the rich title`.

### Task 8: Export

**Files:**
- Modify: `core/src/main/java/inetsoft/report/io/viewsheet/AbstractVSExporter.java` (chart branch ~1583-1695; new methods)
- Modify: `core/src/main/java/inetsoft/report/io/viewsheet/html/HTMLVSExporter.java`
- Modify: `utils/inetsoft-xml-formats/src/main/java/inetsoft/report/io/viewsheet/excel/PoiExcelVSExporter.java`
- Modify: `utils/inetsoft-xml-formats/src/main/java/inetsoft/report/io/viewsheet/ppt/PPTVSExporter.java`
- Test: `core/src/test/java/inetsoft/report/io/viewsheet/RichTitleExportTest.java` (copy the header, extension setup and `PDFVSExporter` capture subclass of `AbstractVSExporterExpandChartTest`)
- Test: `utils/inetsoft-xml-formats/src/test/java/inetsoft/report/io/viewsheet/RichTitleOfficeExportTest.java` (copy the header, setup and `export(int type)` helper of `TextShadowExportTest`; resource `/inetsoft/graph/GraphRenderTest.zip` from the core test jar, entry `1^128^__NULL__^TEST_GraphRender`)

**Interfaces:**
- Consumes: Task 4 `resolveRichTitle()`, Task 7 `RichTitlePainter.toImage`.
- Produces:
  - `AbstractVSExporter.RICH_TITLE_IMAGE_SCALE = 2`.
  - In the chart branch: `ResolvedRichTitle rich = info.resolveRichTitle()` (only inside the existing `isTitleVisible()` block). When non-null, the title `TextVSAssembly` gets text `""`, so the lane's background, border and hyperlink draw as today. After `writeText(titleObj)`, call `writeRichTitle(titleObj, info, rich)`.
  - `protected void writeRichTitle(TextVSAssembly titleObj, ChartVSAssemblyInfo info, ResolvedRichTitle rich)`:
    - content rectangle = the title box's pixel offset plus `(titlePadding.left, titlePadding.top)`, size `(rich.getWidth(), rich.getLaneHeight() − titlePadding.top − titlePadding.bottom)`;
    - image = `RichTitlePainter.toImage(rich, w, h, RICH_TITLE_IMAGE_SCALE)`;
    - then `writeTitleImage(info, titleObj, image, rect)`.
  - `protected void writeTitleImage(ChartVSAssemblyInfo info, TextVSAssembly titleObj, BufferedImage img, Rectangle pixelBounds)`: the base calls `getHelper()`, and if non-null `helper.drawImage(img, helper.getBounds(pixelBounds.getLocation(), pixelBounds.getSize()))`. This covers SVG, PNG and PDF; CSV draws nothing.
  - Overrides:
    - `HTMLVSExporter`: `helper.drawImage` plus `helper.writeImage(img, writer, "richTitle_" + info.getAbsoluteName(), bounds, null, null, false, null, info.getZIndex() + 1)`.
    - `PoiExcelVSExporter`: `writePicture(img, getAnchorFromPixelRect(pixelBounds))`.
    - `PPTVSExporter`: `writePicture(img, coordinator.getBounds(pixelBounds.getLocation(), pixelBounds.getSize()))`.
    - Each catches and logs an exception, as the neighbouring picture writes do.
- [ ] **Step 1: Write the failing tests.**
  - `RichTitleExportTest`: before export, mark `Chart1` (`MODERN_LIGHT`) and set pattern A. The capture subclass records `writeText(VSAssembly, String)` for `TextVSAssembly` and `writeTitleImage(...)`.
    - `aMarkedRichTitleDrawsItsChromeWithEmptyTextThenItsImage`: the title text is `""`; one image whose rectangle equals the computed content rectangle and whose width is 2 × that rectangle's width.
    - `anUnmarkedRichTitleExportsItsOneLineText`: no mark → title text = `info.getTitle()` (flattened); no image.
    - `aChartWithoutARichTitleExportsAsBefore`: title text `"Chart"`; no image.
    - `aHiddenRichTitleDrawsNothing` (Review Focus): `setTitleVisibleValue(false)` → no title text, no image.
    - `theBaseImageWriteGoesThroughTheHelper`: a `PDFVSExporter` subclass whose `getHelper()` returns a Mockito `CoordinateHelper`; calling `writeTitleImage` verifies `drawImage(img, helper.getBounds(location, size))`.
    - `htmlWritesTheTitleImageWithItsId`: an HTML export (`AbstractVSExporter.getVSExporter(FileFormatInfo.EXPORT_TYPE_HTML, …)` as in `TextShadowExportTest`) contains `richTitle_Chart1`.
    - `aSpreadsheetOptOutReachesInheritedRuns`: a `MODERN_DARK` chart after `applyDarkOptOutInPlace(info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH))` resolves inherited runs to the colour of `VSObjectChromeDefaults.legacyCellForegroundValue()`.
  - `RichTitleOfficeExportTest`:
    - `excelAddsOnePictureForTheRichTitle`: the count of `xl/media/` entries is one more with pattern A set than without.
    - `pptAddsOnePictureForTheRichTitle`: the same for `ppt/media/`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitleExportTest`; xml-formats with the private-repo commands from Global Constraints and `-Dtest=RichTitleOfficeExportTest`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run both, plus `AbstractVSExporterExpandChartTest`, `AbstractVSExporterChartInitFailureTest`, `SelectionTitleIndentExportTest` (core) and `TextShadowExportTest` (xml-formats); expect PASS.**
- [ ] **Step 5: Commit** (controller): `Feature #83691, export the rich title in every format`.

### Task 9: Print layout

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/VsToReportConverter.java` (`addChart`, title block ~1723-1752)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/VsToReportConverterRichTitleTest.java` (build the converter as `core/src/test/java/inetsoft/report/io/viewsheet/pdf/PDFVSExporterPrintLayoutOvalTest.java` lines 84-130 do)

**Interfaces:**
- Consumes: Task 4 `resolveRichTitle(int)`, Task 7 `RichTitlePainter`.
- Produces:
  - First move the existing title lines out of `addChart` into `void addChartTitle(ChartVSAssemblyInfo cinfo, Rectangle tbounds, String sectionName)` (package-private), with no change in behaviour.
  - Then, when `cinfo.resolveRichTitle(tbounds.width − titlePadding.left − titlePadding.right)` is non-null:
    - the text box gets `""`;
    - `addElement0(content, new PainterElementDef(report, new RichTitlePainter(rich)), sectionName)` follows it, where `content` is `tbounds` inset by the title padding, and the painter element's z-index is the text box's + 1.
- [ ] **Step 1: Write the failing tests:**
  - `aMarkedRichTitleAddsAPainterOverAnEmptyTextBox`: one `PainterElementDef` whose painter is a `RichTitlePainter` at the content bounds; the title text box text is `""`.
  - `anUnmarkedRichTitlePrintsItsOneLineText`: no painter; the text box has the flattened text.
  - `aPlainTitlePrintsAsBefore`: no painter; the text box text is `"Chart"`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=VsToReportConverterRichTitleTest`
- [ ] **Step 3: Implement** (the move first, then the branch).
- [ ] **Step 4: Run it plus `PDFVSExporterPrintLayoutOvalTest`; expect PASS.**
- [ ] **Step 5: Commit** (controller): `Feature #83691, print the rich title`.

### Task 10: Verification

**Files:** none changed, except fixes for what this task finds (each fix goes back through its task's tests).

- [ ] **Step 1: Run every new and neighbouring core class in one JVM:** `./mvnw -o test -pl core -Dtest="RichTitle*Test,TitleInfo*Test,ChartRichTitle*Test,VSChartModelRichTitleTest,VSChartModelTitleLaneTest,TitleLaneHeightRowTest,VisibleDesignValueRoundTripTest,ChartAutoTitleTest,AbstractVSExporter*Test,SelectionTitleIndentExportTest,VsToReportConverterRichTitleTest,PDFVSExporterPrintLayoutOvalTest" -Dsurefire.forkCount=1`. Expected: `BUILD SUCCESS`, and a non-zero `Tests run` for each class.
- [ ] **Step 2: Run the full portal suite:** `cd web && CI=true npx ng test portal`. Expected: no failures.
- [ ] **Step 3: Hand check on a dev server built from this worktree.**
  - Use a private port; never take over :8080 (check it first).
  - Export a modern dashboard with four charts through EM, paste patterns A-D from `gallery-s1.xml` into each chart's `<titleInfo>` (one each, `userTitleHeight="false"`), and import it into a new folder.
  - Check in the viewer:
    - every row, alignment and pill matches the boards;
    - pattern A's value reads `$4.82M`;
    - narrowing a chart drops "Updated 9:40 AM" (B) before any ellipsis, then ellipsizes the fill column;
    - the browser never wraps.
  - Compare PNG and PDF exports with the viewer at 100 %: the same text on the same lines, the same ellipsis points, and cell edges within 1 px. Then open the Excel, PPT and HTML exports: the title is the same image over the lane.
  - Repeat with one chart reset to classic: it shows the one-line text. Repeat with one chart dark, and at each of the three densities.
  - In the composer: double-click on a rich title opens nothing, and a chart without a rich title behaves as before.
  - Record findings in the PR description.
- [ ] **Step 4: Commit** (controller) any fixes from Steps 1-3, each as `Feature #83691, <what was fixed>`.
