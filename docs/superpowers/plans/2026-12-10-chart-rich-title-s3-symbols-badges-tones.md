# Chart Rich Title, Slice 3 (Symbols, Badges and Tones) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rich titles gain symbol runs (up, down, auto, dot, flat), badge runs (a pill around a value, with an optional leading symbol) and five tones that resolve per look. The browser, the painter and every export draw them alike, and the dialog builds them.

**Architecture:** The model first: `Tone`, a tone kind on `RunColor`, `SymbolShape` (each shape defined once as a Java `Shape`, its SVG path generated from it), a `driver` on every run, and `SymbolRun` and `BadgeRun` with XML. Next, the layout places symbol boxes and pills with automatic set-offs and cuts only text. The resolver colours every kind by role and look, and the one-line text gains words. The painter draws from the resolved model; exports pass the look the title's text ends up in. The browser draws the server's positions and paths. Last, the draft model, a tone table endpoint, and the dialog (Type select, symbol and badge fields, tone-first colour fields).

**Tech Stack:** Java 21 (core), JUnit 5 with Spring test context, Jackson, Java2D; Angular 21 standalone components, Vitest.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-10-chart-rich-title-s3-symbols-badges-tones-design.md` (the slice 3 design; Q1-Q6 and C1-C13 below refer to it). It builds on the Phase 1 design and the slice 2 design in the same folder. Implementers read the slice 3 design in full and the sections it names.

## Global Constraints

- Work only in `E:/StyleBI/git-worktree/feature-83691` (community repo, branch `feature-83691`, slice 3 base `b6b82e10ca`). No push, no PR, no Redmine or GitHub posts.
- Implementers never run `git add`, `git commit` or `git stash`. The controller commits each task after its review. Commit messages start with `Feature #83691, ` and end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Use separate `git -C <path>` commands, never `&&`.
- The gate is the chart's own mark: on the server `VizContext.of(info).modern`; in the browser `model.vizModern`.
- Anti-goals. A chart without a rich title changes in no byte (XML, model JSON, exports). A text-only rich title writes the same XML, resolves to the same JSON and draws the same pixels as at `b6b82e10ca`. New XML (a driver, a symbol, a badge, a tone) is written only when present. New JSON fields on resolved runs are `@JsonInclude(NON_NULL)` and null on text runs.
- XML names: `<symbol shape="up|down|auto|dot|flat">`; `<badge leading="up|down|auto|dot|flat" bg="…">` (no `leading` = none); a `<driver><![CDATA[…]]></driver>` child on any run, written only when set; tone colours `tone:<name>` with the names `good`, `bad`, `warning`, `neutral`, `muted`, in every colour attribute (`fg`, `bg`). Custom colours stay `#rrggbb`.
- Tone values live only in `Tone` (Task 1). TypeScript holds none; the dialog loads them from the server (Task 9).
- Each symbol shape is defined once, in Java (`SymbolShape`). The browser draws the server's path and positions and measures nothing (N7).
- No comments in `.html` templates. Code comments are short clauses. No ticket, design-doc or mockup references in code comments. Non-ASCII characters (`·`, `…`) stay outside `_#(js:…)` macros.
- Every new Java test class has `@Tag("core")`. A class that reaches `Common`, `SreeEnv`, `VizContext`, `VSCompositeFormat`, `Catalog` or `VSObjectChromeDefaults` uses the Spring header of `RichTitleTextTest`, or `ChartRichTitleInfoTest`'s if it needs `LibManagerTestConfiguration`. Run each new class on its own.
- Layout tests use `FakeTextMeasurer`: width = chars × size / 2, height = size + 4, ascent = size, and (new) cap height = size × 0.7. `F10` is 5 px per char, height 14, ascent 10, cap height 7; `F20` is 10 px per char, height 24, ascent 20, cap height 14.
- Commands, from the worktree root:
  - Core: `./mvnw -o test -pl core -Dtest=<Class>`.
  - xml-formats needs this branch's core in the private repo: `./mvnw -o install -pl core -DskipTests -Dmaven.repo.local=E:/StyleBI/git-worktree/_scratch/83691/m2 -Dmaven.repo.local.tail=E:/StyleBI`, then `./mvnw -o test -pl utils/inetsoft-xml-formats -Dtest=<Class>` with the same two flags.
  - Web, from `web/`: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`. TL specs: `npx ng run portal:test-tl --include="**/<file>.tl.spec.ts"`.
  - Never `npx vitest` directly. Never run the full TL suite. Never install into `E:/StyleBI`. Never run two Maven builds in the worktree at once.
- New UI strings use `_#(js:<English text>)`. Specs compare against the macro text as written.
- The dialog caps (D15) are unchanged: 6 rows, 4 columns, 12 runs per cell, now counting every kind of run.

## Review Focus

1. **A browser left open from slice 2 sends a draft without `shape`, `driver` or `background`.** It converts exactly as before (Task 9 test `aSlice2DraftConvertsAsBefore`).
2. **A badge whose value evaluates to null.** The pill shows its "when empty" text, never an empty pill, and an auto leading symbol with no driver is flat (Task 4 test `aNullBadgeValueShowsItsNullText`).
3. **Hand-edited XML with an unknown shape or tone** (`shape="sideways"`, `fg="tone:pink"`). It loads without error: a symbol becomes auto, a badge has no leading symbol, the colour is none (Task 2 test `anUnknownShapeOrToneLoadsAsTheDefault`).
4. **Undo, copy and paste of a chart with symbols and badges** clone its runs. A clone's driver and colours are independent of the original's (Task 2 test `aCloneKeepsItsOwnDriver`).
5. **The tone table request fails or is slow** when the dialog opens. The dialog still opens and edits; the colour fields show the tone names without swatch colours, and picking a tone still stores its name (Task 12 test `aFailedToneRequestStillEdits`).

---

## Order

Tasks 1 → 2 (model) → 3 (layout) → 4 (resolver) → 5 (one-line text) → 6 (painter) → 7 (exports) → 8 (browser drawing) → 9 (draft and endpoints) → 10 (browser draft ops) → 11 (colour fields) → 12 (dialog) → 13 (verification).

### Task 1: Tones and tone colours

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/Tone.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RunColor.java`
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/ToneTest.java` (Spring header of `RichTitleTextTest`); `RichTitleXmlTest`

**Interfaces:**
- Produces `enum Tone { GOOD, BAD, WARNING, NEUTRAL, MUTED }` with:
  - `String getName()`: the lower-case name.
  - `static Tone of(String name)`: null for an unknown name.
  - `Color ink(boolean dark)`, `Color fill(boolean dark)`, with these values (Q3):

    | Tone | light ink | light fill | dark ink | dark fill |
    |---|---|---|---|---|
    | GOOD | `#19766D` | `#E0F5F3` | `#3FBFB2` | `#2A4344` |
    | BAD | `#9D5817` | `#FBEEE2` | `#E8954A` | `#463A31` |
    | WARNING | `#7D6200` | `#FBF1CC` | `#E8C547` | `#46412F` |
    | NEUTRAL | `#555555` | `#DEDCD8` | `#CAC4D0` | `#47454C` |
    | MUTED | `#646464` | `#E4E3E0` | `#A8A5AD` | `#3D3B41` |

- Produces, on `RunColor`:
  - `static RunColor tone(Tone)` (null for null); `Tone getTone()` (null for a fixed colour).
  - `Color getColor()` returns the fixed colour, or null for a tone.
  - `enum Role { INK, FILL }` nested in `RunColor`; `Color resolve(Role role, boolean dark)`. A fixed colour ignores both arguments. A tone returns its ink or fill for the look.
  - `toAttribute()`: `tone:<name>` for a tone, `#rrggbb` as today for a fixed colour.
  - `parse(String)` also reads `tone:<name>`. An unknown name gives null (C12).
  - `equals`/`hashCode` cover the tone.

- [ ] **Step 1: Write the failing tests.**
  - `ToneTest.theTableHoldsTheApprovedValues`: all 20 values in the table, compared as `0xRRGGBB`.
  - `ToneTest.everyInkReadsOnBothCardsAndItsFill`:
    - for each tone and each look (`VizContext.of(VizMark.MODERN_LIGHT)`, `VizContext.of(VizMark.MODERN_DARK)`), the WCAG 2 contrast ratio is ≥ 4.5 for ink against `VSObjectChromeDefaults.cardBackground(ctx)`, against `cardComposite(ctx)` and against the tone's own fill;
    - the contrast helper lives in the test: relative luminance with the sRGB linearisation, `(L1 + 0.05) / (L2 + 0.05)`.
  - `ToneTest.greyFillsStandApartFromBothCards`: in both looks, the fills of NEUTRAL and MUTED have a contrast ≥ 1.07 against both cards.
  - `RichTitleXmlTest.aToneColourRoundTripsByName`:
    - `RunColor.parse("tone:good")` has `getTone() == GOOD` and `toAttribute()` `"tone:good"`;
    - `parse("tone:pink")` is null;
    - `parse("#19766d")` keeps `getColor()` `#19766d` and `getTone()` null;
    - `tone(GOOD).resolve(INK, true)` is `#3fbfb2`, and `resolve(FILL, false)` is `#e0f5f3`;
    - `fixed(Color.RED).resolve(FILL, true)` is red.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="ToneTest,RichTitleXmlTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same classes, plus `RichTitleLayoutTest`, `RichTitleTextTest` and `RichTitlePainterTest` unchanged.
- [ ] **Step 5: Commit** (controller): `Feature #83691, five rich title tones with light and dark ink and fill`.

### Task 2: Symbol and badge runs, the driver, XML

**Files:**
- Create in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `SymbolShape.java`, `SymbolRun.java`, `BadgeRun.java`
- Modify: `TitleRun.java` (driver, `parse`), `TextRun.java` (driver in dynamic values; tag and attribute hooks for `BadgeRun`)
- Create: `core/src/test/resources/inetsoft/uql/viewsheet/internal/richtitle/gallery-s3.xml` (content below)
- Modify: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleFixtures.java` (add `pattern(String file, String name)`; `pattern(name)` keeps reading `gallery-s1.xml`)
- Test: create `SymbolShapeTest.java` (Spring header; it reads the catalog); `RichTitleXmlTest`; `core/src/test/java/inetsoft/uql/viewsheet/internal/TitleInfoRichTitleTest.java`

**Interfaces:**
- `enum SymbolShape { UP, DOWN, AUTO, DOT, FLAT }`:
  - `Shape outline()`: the shape on a 10 × 10 grid. UP is the polygon (5,1) (9.5,9) (0.5,9); DOWN is (5,9) (9.5,1) (0.5,1); FLAT is `new RoundRectangle2D.Float(1, 4, 8, 2, 2, 2)`; DOT is `new Ellipse2D.Float(1, 1, 8, 8)`. AUTO returns null.
  - `String svgPath()`: generated from `outline()`'s `PathIterator` (M, L, C, Q, Z, no spaces before a command letter, coordinates with at most 3 decimals and no trailing zeros, `Locale.ROOT`). AUTO returns null. Never parse a path string.
  - `static SymbolShape direction(Object driver)`:
    - a `Number`, or a `String` that `Double.parseDouble` reads after `trim()`, gives UP above 0 and DOWN below 0;
    - anything else gives FLAT: 0, null, NaN, ±Infinity, a string that doesn't parse, a non-number.
  - `SymbolShape resolve(Object driver)`: `direction(driver)` for AUTO, itself otherwise.
  - `String word()`: `Catalog.getCatalog().getString(…)` of `"up"`, `"down"` and `"no change"` for UP, DOWN and FLAT; `""` for DOT; null for AUTO.
  - `static SymbolShape of(String name, SymbolShape def)`: case-insensitive; an unknown name gives `def`.
- `TitleRun`:
  - `DynamicValue2 getDriver()` (null = same as value) and `void setDriver(String value)`. Null or empty clears it; otherwise it is `new DynamicValue2(value, XSchema.STRING)`.
  - Every run's `getDynamicValues()` ends with its driver when set. `resetRuntimeValues()` clears the driver's runtime value. `clone()` copies it deeply. `equals`/`hashCode` include its design value.
  - XML: a `<driver>` child (CDATA), written after the other children and only when set; parsed by every run.
  - `parse(Element)` reads `text`, `symbol` and `badge`; any other tag gives null, as today.
- `SymbolRun extends TitleRun`:
  - `SymbolRun(String id, SymbolShape shape)`; `getShape()`, `setShape(SymbolShape)`. A null shape becomes AUTO.
  - `getDynamicValues()` holds only the driver.
  - `SymbolShape direction()`: `shape.resolve(driver == null ? null : driver.getRuntimeValue(true))`.
  - XML `<symbol id … shape="auto" [font] [fg] [breakBefore]>`. A missing or unknown shape parses as AUTO.
- `BadgeRun extends TextRun` (value, null text, format as text):
  - `BadgeRun(String id, String value)`.
  - `getLeading()` and `setLeading(SymbolShape)`: null = none.
  - `RunColor getBackground()` and `setBackground(RunColor)`. `getForeground()` (inherited) is the pill text (C3).
  - `SymbolShape leadingDirection()`: null without a leading symbol. Otherwise `leading.resolve(v)`, where `v` is the driver's runtime value, or the value's `getRuntimeValue(true)` when there is no driver.
  - XML `<badge id … [leading] [bg] [fg] [font] [nullText] [breakBefore]><value/>[XFormatInfo][driver]</badge>`. An unknown `leading` parses as none.
  - `clone`, `equals` and `hashCode` include `leading` and `background`.
- `RichTitleFixtures.pattern("gallery-s3.xml", name)` reads the new fixture.
- `gallery-s3.xml`: patterns A to D with their symbols and badges (Phase 1 design §4.1). Write it exactly as follows:

```xml
<gallery>
  <pattern name="A"><richTitle>
    <column width="fill" align="start"/><column width="auto" align="end"/>
    <row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/>
    <cell row="0" col="0"><text id="r1" font="Roboto-BOLD-13" fg="tone:neutral"><value><![CDATA[Revenue]]></value></text></cell>
    <cell row="0" col="1"><text id="r2" font="Roboto-PLAIN-12" fg="tone:muted"><value><![CDATA[Q3 2026]]></value></text></cell>
    <cell row="1" col="0">
      <text id="r3" font="Roboto-BOLD-30"><value><![CDATA[=formatNumber(4.82, '$0.00') + 'M']]></value></text>
      <badge id="r4" font="Roboto-BOLD-13" leading="auto" bg="tone:good" fg="tone:good"><value><![CDATA[12.4%]]></value><driver><![CDATA[0.124]]></driver></badge>
      <text id="r5" font="Roboto-PLAIN-12" fg="tone:muted"><value><![CDATA[vs Q2]]></value></text>
    </cell>
    <cell row="1" col="1"><text id="r6" font="Roboto-PLAIN-12" fg="tone:muted"><value><![CDATA[Target $4.50M]]></value></text></cell>
  </richTitle></pattern>
  <pattern name="B"><richTitle>
    <column width="fill" align="start"/><column width="auto" align="end"/>
    <row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/>
    <cell row="0" col="0"><text id="r1" font="Roboto-BOLD-14"><value><![CDATA[Orders by Region]]></value></text></cell>
    <cell row="0" col="1" hideWhenNarrow="true"><text id="r2" font="Roboto-PLAIN-12" fg="tone:muted"><value><![CDATA[Updated 9:40 AM]]></value></text></cell>
    <cell row="1" col="0">
      <text id="r3" font="Roboto-PLAIN-12"><value><![CDATA[North 12,480]]></value></text>
      <symbol id="r4" shape="auto" font="Roboto-PLAIN-12" fg="tone:good"><driver><![CDATA[0.031]]></driver></symbol>
      <text id="r5" font="Roboto-PLAIN-12"><value><![CDATA[3.1%   South 9,115]]></value></text>
      <symbol id="r6" shape="auto" font="Roboto-PLAIN-12" fg="tone:bad"><driver><![CDATA[-0.012]]></driver></symbol>
      <text id="r7" font="Roboto-PLAIN-12"><value><![CDATA[1.2%   West 20,307]]></value></text>
      <symbol id="r8" shape="flat" font="Roboto-PLAIN-12" fg="tone:muted"/>
      <text id="r9" font="Roboto-PLAIN-12"><value><![CDATA[0.0%]]></value></text>
    </cell>
    <cell row="1" col="1"><text id="r10" font="Roboto-BOLD-12"><value><![CDATA[Total 41,902]]></value></text></cell>
  </richTitle></pattern>
  <pattern name="C"><richTitle>
    <column width="auto" align="center"/><column width="fill" align="start"/><column width="auto" align="end"/>
    <row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/>
    <cell row="0" col="0" rowSpan="2"><box bg="#0f766e" fg="#ffffff" radius="18" padding="6,12,6,12" fill="true"/>
      <text id="r1" font="Roboto-BOLD-28"><value><![CDATA[98.2%]]></value></text>
      <text id="r2" font="Roboto-BOLD-12" breakBefore="true"><value><![CDATA[SLA]]></value></text>
    </cell>
    <cell row="0" col="1"><text id="r3" font="Roboto-BOLD-16"><value><![CDATA[Service uptime]]></value></text></cell>
    <cell row="0" col="2"><text id="r4" font="Roboto-PLAIN-12" fg="tone:muted"><value><![CDATA[Last 30 days]]></value></text></cell>
    <cell row="1" col="1">
      <text id="r5" font="Roboto-PLAIN-12"><value><![CDATA[Target 99.0%]]></value></text>
      <symbol id="r6" shape="auto" font="Roboto-PLAIN-12" fg="tone:good"><driver><![CDATA[0.8]]></driver></symbol>
      <text id="r7" font="Roboto-PLAIN-12"><value><![CDATA[0.8 pts]]></value></text>
    </cell>
    <cell row="1" col="2"><badge id="r8" font="Roboto-BOLD-12" bg="tone:bad" fg="tone:bad"><value><![CDATA[Breach]]></value></badge></cell>
  </richTitle></pattern>
  <pattern name="D"><richTitle>
    <column width="fill" align="start"/><column width="auto" align="end"/>
    <row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/><row height="0" vAlign="baseline"/>
    <cell row="0" col="0"><text id="r1" font="Roboto-BOLD-16"><value><![CDATA[Pipeline Health]]></value></text></cell>
    <cell row="0" col="1"><text id="r2" font="Roboto-BOLD-22"><value><![CDATA[$12.6M]]></value></text></cell>
    <cell row="1" col="0"><text id="r3" font="Roboto-ITALIC-12" fg="tone:muted"><value><![CDATA[Open deals by stage · FY27]]></value></text></cell>
    <cell row="1" col="1"><badge id="r4" font="Roboto-BOLD-12" leading="auto" bg="tone:good" fg="tone:good"><value><![CDATA[2.1% WoW]]></value><driver><![CDATA[0.021]]></driver></badge></cell>
    <cell row="2" col="0" colSpan="2">
      <badge id="r5" font="Roboto-BOLD-12" bg="tone:good" fg="tone:good"><value><![CDATA[On track 18]]></value></badge>
      <badge id="r6" font="Roboto-BOLD-12" bg="tone:warning" fg="tone:warning"><value><![CDATA[At risk 4]]></value></badge>
      <badge id="r7" font="Roboto-BOLD-12"><value><![CDATA[Stalled 2]]></value></badge>
    </cell>
  </richTitle></pattern>
</gallery>
```

- [ ] **Step 1: Write the tests.**
  - `SymbolShapeTest`:
    - `eachShapeHasOnePath`:
      - `UP.svgPath()` is `"M5 1L9.5 9L0.5 9Z"` and `DOWN.svgPath()` is `"M5 9L9.5 1L0.5 1Z"`;
      - the bounds of FLAT's outline are (1, 4, 8, 2) and DOT's (1, 1, 8, 8);
      - FLAT and DOT paths start with `M` and end with `Z`;
      - AUTO's outline and path are null.
    - `directionReadsTheDriver`: 5 → UP; −3 → DOWN; 0, null, `Double.NaN`, `±Infinity` → FLAT; `"12.4"` → UP; `" -2 "` → DOWN; `"12.4%"` → FLAT; `Boolean.TRUE` → FLAT.
    - `resolveKeepsAFixedShape`: `UP.resolve(-1)` is UP and `AUTO.resolve(-1)` is DOWN.
    - `wordsComeFromTheCatalog`: `"up"`, `"down"`, `"no change"`, `""` for UP, DOWN, FLAT, DOT.
  - `RichTitleXmlTest`:
    - `aTextOnlyTitleWritesWhatItWroteBefore`: a characterisation test. Write gallery-s1 pattern A and C with `writeXML` and compare each with an expected string. Write the test first and run it before any change, to capture the current output. It must pass at the base and after the change.
    - `aSymbolRoundTrips`: `<symbol id="r1" shape="auto" fg="tone:good"><driver><![CDATA[=delta]]></driver></symbol>` parses to a `SymbolRun` with AUTO, GOOD and driver `"=delta"`. Written and parsed again, it is equal.
    - `aBadgeRoundTrips`:
      - `<badge id="r2" leading="up" bg="tone:warning" fg="#123456" font="Roboto-BOLD-12" nullText="n/a">` with value `Stalled` and an `XFormatInfo`;
      - every field survives a write and parse;
      - the written element contains no `driver`.
    - `anUnknownShapeOrToneLoadsAsTheDefault` (Review Focus 3):
      - `<symbol id="r1" shape="sideways" fg="tone:pink"/>` gives AUTO and a null foreground;
      - `<badge id="r2" leading="sideways">` gives a null leading symbol.
    - `theS3GalleryRoundTrips`: every pattern of `gallery-s3.xml`, written and parsed, equals the original. Pattern D's row 2 cell holds three `BadgeRun`s, the last with null colours.
    - `aCloneKeepsItsOwnDriver` (Review Focus 4): clone a title holding a symbol with driver `"1"`, then set the clone's driver to `"2"` and its foreground to `tone:bad`. The original keeps `"1"` and its colour.
  - `TitleInfoRichTitleTest.aDriverJoinsTheViewDynamicValues`:
    - a rich title with a text run, a symbol with driver `"=1"` and a badge with no driver;
    - `getViewDynamicValues()` holds the plain title, the text value, the symbol's driver and the badge's value, in that order;
    - after setting the driver's runtime value to 5, `resetRuntimeValues()` clears it.
- [ ] **Step 2: Run, expect FAIL** (all but the characterisation test). `./mvnw -o test -pl core -Dtest="SymbolShapeTest,RichTitleXmlTest,TitleInfoRichTitleTest"`.
- [ ] **Step 3: Implement** per Interfaces. `TextRun.writeXML` gets protected hooks (tag name, extra attributes) that `BadgeRun` overrides; a text run's output is unchanged.
- [ ] **Step 4: Run, expect PASS.** The same classes, plus `RichTitleDraftsTest`, `RichTitleTextTest`, `ChartRichTitleInfoTest`. If `RichTitleDraftsTest.aMalformedDraftConvertsWithoutError` still drops its `"symbol"` run, that is expected until Task 9.
- [ ] **Step 5: Commit** (controller): `Feature #83691, symbol and badge runs with a driver, in the rich title XML`.

### Task 3: Layout of symbols and badges

**Files:**
- Modify in `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/`: `TextMeasurer.java`, `RunContent.java`, `ResolvedRun.java`, `RichTitleLayout.java`
- Create: `RunKind.java`, `ResolvedBadge.java`
- Modify: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/FakeTextMeasurer.java`
- Test: `RichTitleLayoutTest`; create `ResolvedRunJsonTest.java` (plain `@Tag("core")`)

**Interfaces:**
- `TextMeasurer.capHeight(Font): float`.
  - In `common()`: the height of the visual bounds of `font.createGlyphVector(new FontRenderContext(null, true, true), "H")`, or `0.7 × size` when that is 0 or less.
  - `FakeTextMeasurer`: `font.getSize() * 0.7f`.
- `enum RunKind { TEXT, SYMBOL, BADGE }`.
- `RunContent`:
  - The existing 3-argument constructor is TEXT.
  - `static RunContent symbol(SymbolShape shape, Font font, Color ink)`: the shape is already resolved, never AUTO.
  - `static RunContent badge(String text, Font font, Color ink, Color fill, SymbolShape leading)`: `leading` is resolved, or null.
  - Getters `getKind()`, `getShape()`, `getFill()`.
- `ResolvedRun`:
  - The existing constructor is a text run.
  - `static ResolvedRun symbol(SymbolShape shape, Font font, Color ink, int x, int top, int size)`: `text` is `""`, width = height = size, ascent 0.
  - `static ResolvedRun badge(String text, Font font, Color ink, int x, int top, int width, int height, int ascent, ResolvedBadge badge)`: the box is the pill, and `ascent` is the text's ascent.
  - JSON, all `@JsonInclude(NON_NULL)`: `kind` (`"symbol"` or `"badge"`, null for text), `path` (`shape.svgPath()`, symbols only), `badge`. `@JsonIgnore SymbolShape getShape()`.
- `ResolvedBadge(Color fill, int radius, int textX, int textTop, int textHeight, ResolvedRun symbol)`:
  - JSON `background` (`#rrggbb`), `radius`, `textX`, `textTop`, `textHeight`, `symbol` (`NON_NULL`; position relative to the pill);
  - `@JsonIgnore Color getAwtFill()`.
- `RichTitleLayout.layout(RichTitle, Map<String, RunContent>, int width, TextMeasurer, boolean dark)`.
  - `dark` picks a box background's tone fill: `box.getBackground().resolve(FILL, dark)`.
  - The 4-argument form calls it with false.
- Geometry (Q4). `em` is `font.getSize2D()` of the run's content font; `round` is `Math.round(float)`.

  | Value | Rule |
  |---|---|
  | symbol box `s` | `max(1, round(0.75 em))` |
  | symbol set-off | `round(0.25 em)` |
  | badge set-off | `round(0.75 em)` |
  | text set-off | 0 |
  | badge padding | `padV = round(0.25 em)`, `padH = round(0.6 em)` |
  | badge leading symbol | box `s` as above, then `g = round(0.3 em)` before the text |
  | symbol box top in its line | `line.ascent − round(capH / 2 + s / 2f)`, where `capH` is `m.capHeight(font)` |

  - Symbol segment: width `s`; height and ascent are `ceil(m.height)` and `ceil(m.ascent)` of its font (C7).
  - Badge segment, with text width `tw`, height `th` and ascent `ta`:
    - width `padH + (s + g if leading) + tw + padH`;
    - height `th + 2 padV`; ascent `padV + ta`;
    - `radius = (height + 1) / 2`;
    - `textX = padH + (s + g if leading)`, `textTop = padV`, `textHeight = th`;
    - leading symbol relative to the pill: x `padH`, top `padV + ta − round(capH / 2 + s / 2f)`.
  - Gaps: between two neighbouring visible segments, the larger of their set-offs. A text segment whose text is empty is not visible: it takes no gap and its width is 0. No gap at a line's start or end.
  - A line's width is the segment widths plus the gaps.
    - A text-only line keeps today's height and ascent.
    - A line with any symbol or badge: ascent = max ascent; height = max(max height, max ascent + max (height − ascent)).
  - A run's `top` in its line is `line.ascent − segment ascent`; a symbol's top is the box top above.
  - Ellipsis (C6): on a line too wide, only the line's last TEXT segment is cut, with today's prefix search, its room counting the gaps. Without a text segment nothing is cut and the cell clips.
  - Hug boxes use the line widths, so they include pills.

- [ ] **Step 1: Write the failing tests.** Add a helper `symbol(TitleCell, SymbolShape, Font, boolean breakBefore)` and a helper `badge(TitleCell, String, Font, Color fill, SymbolShape leading)` that put `RunContent.symbol` and `RunContent.badge` in `content`. All in one AUTO START column, one BASELINE auto row, `layout(400)` unless stated otherwise.
  - `aSymbolIsSetOffByAQuarterEm`: text "AB" F10, symbol UP F10, text "CD" F10.
    - Line width 34, height 14, ascent 10.
    - The symbol run has kind "symbol", x 13, top 2, width 8, height 8, and path `UP.svgPath()`.
    - "CD" has x 24, top 0.
  - `aBadgeIsSetOffByThreeQuartersEmAndSitsOnTheBaseline`: text "AB" F10, badge "OK" F10 (no leading), text "vs" F10.
    - Line width 58, height 20, ascent 13.
    - "AB" has x 0 and top 3.
    - The badge has x 18, top 0, width 22, height 20 and ascent 10; its badge has radius 10, textX 6, textTop 3, textHeight 14 and no symbol.
    - "vs" has x 48 and top 3.
  - `aBadgeWithALeadingSymbol`: badge "OK" F10 with leading UP. Width 33, textX 17; its symbol has x 6, top 5 and size 8.
  - `theLargerSetOffWinsAndNoneAtTheEnds`: symbol UP F10, then symbol DOWN F20. x 0 and x 13; line width 28.
  - `aNewLineStartsWithoutASetOff`: text "AB", then a symbol with `breakBefore`. The second line's symbol has x 0 and the line width 8.
  - `anEmptyTextRunTakesNoSetOff`: text "" then symbol UP F10. The symbol has x 0 and the line width is 8.
  - `aSymbolAloneIsOneLineOfItsFontTall`: line height 14, ascent 10 (C7).
  - `theEllipsisCutsTheLastTextRunNeverABadge`: one FILL START column at `layout(60)`, text "ABCDEFGHIJ" F10 then badge "OK" F10. The text is `"ABCDE…"`, the badge text `"OK"` with width 22, and the line width 60.
  - `aLineOfOnlyBadgesIsNeverCut`: FILL column at `layout(20)` with badge "OK" F10. Text `"OK"`, width 22.
  - `aHuggingBoxIncludesThePills`: the cell of `aBadgeIsSetOff…` without "vs", with a box of padding `Insets(2, 8, 2, 8)` and background `#e0f5f3`. Box (0, 0, 56, 24).
  - `aToneBoxBackgroundUsesItsFill`: box background `RunColor.tone(Tone.WARNING)`. With `layout(…, true)` the cell background is `#46412F`; with false it is `#FBF1CC`.
  - All existing layout tests pass unchanged.
  - `ResolvedRunJsonTest.aTextRunsJsonGainsNoFields`: a Jackson `ObjectMapper` tree of `new ResolvedRun("A", F10, Color.BLACK, 0, 0, 5, 14, 10)` has exactly the fields `text, x, top, width, height, ascent, cssFont, color`.
  - `ResolvedRunJsonTest.symbolAndBadgeCarryTheirParts`:
    - a symbol has `kind` "symbol" and its `path`;
    - a badge has `kind` "badge" and `badge.background`, `radius`, `textX`, `textTop`, `textHeight`; `badge.symbol` appears only with a leading symbol.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleLayoutTest,ResolvedRunJsonTest"`.
- [ ] **Step 3: Implement** per Interfaces. The segment gains kind, shape, fill and set-off. `ellipsize` picks the last text segment. Keep the text-only path byte for byte.
- [ ] **Step 4: Run, expect PASS.** The same classes, plus `RichTitlePainterTest`, `ChartRichTitleResolveTest` and `VSChartModelRichTitleTest`, all unchanged.
- [ ] **Step 5: Commit** (controller): `Feature #83691, lay out symbol boxes and badge pills with automatic set-offs`.

### Task 4: Resolve every run kind, by role and look

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolver.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java` (`resolveRichTitle`)
- Test: create `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolverToneTest.java` (header of `RichTitleResolverScaleTest`); `ChartRichTitleResolveTest`

**Interfaces:**
- `RichTitleResolver.resolve(RichTitle, VSCompositeFormat, Insets, int laneWidth, int minLaneHeight, int authorHeight, boolean dark, TextMeasurer)`.
  - The existing 7-argument form calls it with `dark` false.
  - It passes `dark` on to `RichTitleLayout.layout`.
- Content per kind (C3, C4, Q5). The font rule is today's for every kind: explicit run font scaled by `getRScaleFont()`, else the TITLE font, else the default.
  - `inherited` = box foreground `resolve(INK, dark)`, else the TITLE format foreground, else black.
  - Text: run foreground `resolve(INK, dark)`, else `inherited`.
  - Symbol: `RunContent.symbol(run.direction(), font, ink)`, with the ink as for text.
  - Badge:
    - `fill` = background `resolve(FILL, dark)`, or `Tone.NEUTRAL.fill(dark)` when the background is null.
    - `ink` is the first that applies:
      1. the foreground `resolve(INK, dark)`;
      2. `Tone.NEUTRAL.ink(dark)` when the background is null;
      3. the background tone's `ink(dark)`;
      4. `inherited`, for a fixed background.
    - The text is `RichTitleText.runText(run, fmt)`; the leading symbol is `run.leadingDirection()`, drawn in the badge ink.
  - Check `BadgeRun` before `TextRun`.
- `ChartVSAssemblyInfo.resolveRichTitle(int laneWidth, boolean dark)`: new, public. `resolveRichTitle(int)` calls it with `VizContext.of(this).dark`; `resolveRichTitle()` is unchanged.

- [ ] **Step 1: Write the failing tests** in `RichTitleResolverToneTest`. Use a one-cell title, `new FakeTextMeasurer()`, and a `VSCompositeFormat` whose foreground is `#222222`. Read colours from the resolved runs.
  - `aToneResolvesToItsInkInEachLook`: a text run with fg `tone:good` is `#19766D` when light and `#3FBFB2` when dark.
  - `aBoxToneTextColourIsInherited`: a box fg of `tone:muted` and a run with no colour give `#A8A5AD` when dark.
  - `aBadgeWithNoColourIsTheNeutralPill` (Q5):
    - light: fill `#DEDCD8`, ink `#555555`;
    - dark: fill `#47454C`, ink `#CAC4D0`;
    - with leading UP, the symbol's colour equals the ink.
  - `aBadgeToneSetsFillAndInk`: bg = fg = `tone:bad`, dark: fill `#463A31`, ink `#E8954A`.
  - `aToneBackgroundAloneTakesTheTonesInk`: bg `tone:good`, fg null, light: ink `#19766D`.
  - `aFixedBackgroundAloneTakesTheInheritedInk`: bg `#123456`, fg null gives ink `#222222`.
  - `aCustomColourIsTheSameInBothLooks`: fg `#123456` gives `#123456` in both looks.
  - `anAutoSymbolPointsTheWayItsDriverGoes`:
    - the driver's runtime value (set with `getDriver().setRValue(…)`) of 5, −3, 0, null, `Double.NaN`, `Double.POSITIVE_INFINITY`, `"12.4"`, `"12.4%"` gives the paths of UP, DOWN, FLAT, FLAT, FLAT, FLAT, UP, FLAT;
    - an auto symbol with no driver is FLAT.
  - `aBadgesLeadingSymbolFollowsItsValueByDefault`:
    - a badge with leading AUTO, no driver and value runtime value 0.124 leads with UP;
    - given a driver with runtime value −1, it leads with DOWN.
  - `aNullBadgeValueShowsItsNullText` (Review Focus 2): value runtime value null and leading AUTO. The badge text is `"—"` (`TextRun.DEFAULT_NULL_TEXT`) and its symbol path is FLAT's.
  - `ChartRichTitleResolveTest.theLookComesFromTheChartUnlessGiven`: a `MODERN_DARK` chart whose run has fg `tone:good`. `resolveRichTitle(600)` gives `#3FBFB2`; `resolveRichTitle(600, false)` gives `#19766D`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleResolverToneTest,ChartRichTitleResolveTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same classes, plus `RichTitleResolverScaleTest`, `RichTitleSandboxTest`, `VSChartModelRichTitleTest` and `RichTitleDialogServiceTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, resolve symbols, badges and tones for the chart's look`.

### Task 5: One-line text with symbol words (C9, D7)

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleText.java` (`cellText`, `plainValue`)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleEvaluation.java` (`plainValue`)
- Test: `RichTitleTextTest`; create `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleEvaluationTest.java` (plain `@Tag("core")`, Mockito)

**Interfaces:**
- `cellText` takes every run kind:
  - A text run appends its text as today.
  - A symbol contributes `direction().word()`; a badge contributes its leading direction's word (if any), a space, then its `runText`. A dot contributes no word.
  - Each symbol and badge is set off by a single space: before it unless the line is empty or already ends in whitespace; after it unless the next text starts with whitespace or the line ends. A dot still sets off, so "A", dot, "B" reads `"A B"`.
  - Breaks and the cell separator behave as today.
- `plainValue`: only a title of exactly one plain `TextRun` (not a `BadgeRun`) returns its design value; anything else is flattened.
- `RichTitleEvaluation.plainValue`: it skips evaluation only for one plain `TextRun`. A single badge or symbol is evaluated, then flattened.

- [ ] **Step 1: Write the failing tests.**
  - `RichTitleTextTest`:
    - `symbolsReadAsWordsSetOffBySpaces`: text "North 12,480", an auto symbol with driver runtime value 0.031, then text "3.1%" give `"North 12,480 up 3.1%"`.
    - `noDoubledSpaces`: text "North 12,480 ", symbol UP and text " 3.1%" give `"North 12,480 up 3.1%"`.
    - `aBadgeGivesItsWordThenItsText`: text "$4.82M", a badge with value "12.4%", leading AUTO and driver runtime value 0.124, then text "vs Q2" give `"$4.82M up 12.4% vs Q2"`.
    - `aFlatSymbolSaysNoChange` and `aDotSaysNothingButSetsOff`: `"A no change B"` and `"A B"`.
    - `theFlattenedGalleryHasNoTriangles`: for every `gallery-s3.xml` pattern, `flatten` contains neither `▲` nor `▼`. The `cellText` of pattern B's cell (1, 0) is `"North 12,480 up 3.1%   South 9,115 down 1.2%   West 20,307 no change 0.0%"`. Literal drivers need no evaluation.
    - `aSingleBadgeIsFlattened`: one badge with value "OK" and leading UP: `plainValue` is `"up OK"`, not `"OK"`.
  - `RichTitleEvaluationTest`:
    - `aSingleTextRunIsNotEvaluated`: with a mocked `ViewsheetSandbox`, `plainValue` on one text run never calls `executeDynamicValues`.
    - `aSingleBadgeIsEvaluated`: the same with one badge calls it at least once.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleTextTest,RichTitleEvaluationTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `RichTitleDialogServiceTest` and `ChartRichTitleApplyTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, symbol and badge words in a rich title's one-line text`.

### Task 6: Painter

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitlePainter.java`
- Test: `RichTitlePainterTest`

**Interfaces:**
- `paint` handles each kind:
  - A symbol fills `shape.outline()` scaled by `size / 10` and translated to its box, antialiased, in its colour. It never calls `drawRun`.
  - A badge:
    - fills a `RoundRectangle2D` at the pill with arc `min(2 × radius, min(width, height))`, in its fill;
    - then its leading symbol, relative to the pill;
    - then `drawRun(g, run, x + textX, top + textTop + ascent)`.
  - A text run is drawn as today.
- `public ResolvedRichTitle getTitle()`: for the print-layout test in Task 7.

- [ ] **Step 1: Write the failing test** `drawsSymbolsAndBadgesFromTheirParts`:
  - one AUTO START column, one row; text "AB" F10, symbol UP F10 with ink `#19766D`, and badge "OK" F10 with ink `#19766D` and fill `#E0F5F3`, no leading symbol;
  - paint with the `Recorder` into a 60 × 24 ARGB image at (0, 0);
  - `getRGB(17, 9)` is `0xff19766d` (inside the triangle; the box is x 13..21, y 5..13);
  - `getRGB(32, 10)` is `0xffe0f5f3` (the pill's left end, the pill at x 29..51, y 0..20);
  - `getRGB(29, 0)` has alpha 0;
  - the Recorder's `drawn` keys are exactly `{"AB", "OK"}`, with `"AB"` at `{0, 13}` and `"OK"` at `{35, 13}` (one baseline).
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest=RichTitlePainterTest`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `RichTitlePainterTest`, `RichTitleExportTest`, `VsToReportConverterRichTitleTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, paint rich title symbols and badges`.

### Task 7: Each output resolves tones in the look its title text ends up in (C8)

**Files:**
- Modify: `core/src/main/java/inetsoft/report/io/viewsheet/AbstractVSExporter.java` (`prepareAssembly` around 2074-2084; chart case around 1603)
- Test: `core/src/test/java/inetsoft/report/io/viewsheet/RichTitleExportTest.java`; `core/src/test/java/inetsoft/uql/viewsheet/internal/VsToReportConverterRichTitleTest.java`

**Interfaces:**
- `AbstractVSExporter`:
  - A private `Set<String>` of absolute assembly names whose title ink `prepareAssembly` put back to the legacy near-black. Add the name where `applyDarkOptOutInPlace(title)` runs for a `TitledVSAssemblyInfo`.
  - `protected boolean richTitleDark(ChartVSAssemblyInfo info, String name)`: `VizContext.of(info).dark` and the name not in that set.
  - The chart case resolves with `info.resolveRichTitle(info.getRichTitleLaneWidth(info.getPixelSize().width), richTitleDark(info, name))`. `prepareAssembly(chart)` runs before it (line 1505), so the set is already filled.
- `VsToReportConverter` is unchanged: the print layout keeps the chart's look, as its plain title keeps the dark-seeded ink (`addTextBoxElement0` does no substitution).

- [ ] **Step 1: Write the failing tests.**
  - In `RichTitleExportTest`, let the capturing exporter keep the `rich` it receives in `writeRichTitle` (call super). Add a subclass that copies a spreadsheet:
    - `paintsPageBackground()` false;
    - `substitutesCardTint()` true;
    - `cardTintSubstitute(info)` returns `VSObjectChromeDefaults.excelCardFill(info)`.
  - Each test uses a `MODERN_DARK` chart whose title is one text run with fg `tone:good`:
    - `aPdfKeepsADarkChartsTones`: the captured first run colour is `#3FBFB2`.
    - `aSpreadsheetKeepsDarkTonesOnTheDefaultCard`: on the default card the spreadsheet exporter also gives `#3FBFB2`.
    - `aSpreadsheetThatResetsTheTitleInkUsesLightTones`: give the chart's object format a user background, so the card is not the default tint. The colour is `#19766D`.
  - `VsToReportConverterRichTitleTest.thePrintLayoutKeepsTheChartsLook`: the same dark chart; the `RichTitlePainter`'s `getTitle()` first run colour is `#3FBFB2`.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleExportTest,VsToReportConverterRichTitleTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.**
  - Core: the same classes, plus `ExporterDarkOptOutTest` and `CardTintExportTest`, which cover `prepareAssembly`.
  - xml-formats: install core in the private repo, then `RichTitleOfficeExportTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, exports resolve rich title tones in the title text's look`.

### Task 8: Browser drawing

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/model/rich-title-model.ts`
- Modify: `web/projects/portal/src/app/vsobjects/objects/title/vs-rich-title.component.html`, `.scss`, `.spec.ts`

**Interfaces:**
- TS `RichTitleRunModel` gains `kind?: "symbol" | "badge"`, `path?: string` and `badge?: RichTitleBadgeModel`.
- New `RichTitleBadgeModel { background: string; radius: number; textX: number; textTop: number; textHeight: number; symbol?: RichTitleRunModel }`.
- Template, per run:
  - **Symbol:** `<svg class="rich-title-symbol" viewBox="0 0 10 10" aria-hidden="true">`, absolute at `x`, `top`, `width`, `height`, holding one `<path>` with `d` = `path` and `fill` = `color`.
  - **Badge:** a `.rich-title-badge` span, absolute at `x`, `top`, `width`, `height`, with `background` and `border-radius` = `radius` px. Inside it:
    - the leading symbol, if any, drawn like a symbol relative to the pill;
    - a `.rich-title-badge-text` span at `textX`, `textTop`, with height = line-height = `textHeight`, the run's `safeFont` and `color`, `white-space: pre`.
  - **Text:** unchanged.
  - Symbol and badge classes join the `position: absolute` rule.

- [ ] **Step 1: Write the failing specs** in `vs-rich-title.component.spec.ts`:
  - `drawsASymbolAsTheServersPath`: a run `{kind: "symbol", path: "M5 1L9.5 9L0.5 9Z", x: 13, top: 2, width: 8, height: 8, color: "#19766d"}`.
    - One `svg.rich-title-symbol` with viewBox `"0 0 10 10"` and `aria-hidden` `"true"`;
    - left `"13px"`, top `"2px"`, width and height 8;
    - a path with that `d` and fill `"#19766d"`.
  - `drawsABadgeAsAPillWithItsText`: x 18, top 0, 22 × 20, background `#e0f5f3`, radius 10, text "OK", textX 6, textTop 3, textHeight 14.
    - One `.rich-title-badge` with those styles;
    - its `.rich-title-badge-text` has left `"6px"`, top `"3px"`, lineHeight `"14px"` and text `"OK"`.
  - `aBadgeDrawsItsLeadingSymbol`: an svg inside the badge.
  - `aTextRunDrawsAsBefore`: no svg and no badge for a text run.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/objects/title/vs-rich-title.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The spec, plus `vs-title.component.spec.ts`; `npx eslint` on the changed `.ts` files.
- [ ] **Step 5: Commit** (controller): `Feature #83691, draw rich title symbols and badges in the browser`.

### Task 9: Draft model, tone table and preview look (server)

**Files:**
- Modify in `core/src/main/java/inetsoft/web/composer/vs/richtitle/`: `RichTitleDraft.java` (`Run`), `RichTitleDrafts.java`, `RichTitleDialogController.java`, `RichTitlePreviewModel.java`, `RichTitleDialogService.java`
- Create: `RichTitleToneModel.java` (same package)
- Test: `RichTitleDraftsTest`, `RichTitleDialogServiceTest`; create `RichTitleToneModelTest.java` (plain `@Tag("core")`)

**Interfaces:**
- `RichTitleDraft.Run` gains `shape: String` (a symbol's shape, or a badge's leading symbol; null = none), `driver: String` and `background: String`. `type` is `"text" | "symbol" | "badge"`. Colours stay `RunColor.toAttribute()` strings, so tones travel as `tone:<name>`.
- `RichTitleDrafts`:
  - `fromRichTitle` writes every kind:
    - a symbol: type, id, shape name, driver design value, font, foreground, break, and value `""`;
    - a badge: the text fields plus shape (leading), background and driver;
    - a text run: as today plus its driver.
  - `toRichTitle` builds `SymbolRun` (shape `SymbolShape.of(shape, AUTO)`) and `BadgeRun` (leading `SymbolShape.of(shape, null)`). An empty driver is no driver. Unknown types are still skipped. Order: badge, then symbol, then text.
- `RichTitleToneModel { name, lightInk, lightFill, darkInk, darkFill }`:
  - lower-case `#rrggbb` strings;
  - `static List<RichTitleToneModel> all()` in `Tone` order.
- `@GetMapping("/api/composer/vs/rich-title/tones")` on `RichTitleDialogController` returns `RichTitleToneModel.all()`, with no proxy and no runtime viewsheet.
- `RichTitlePreviewModel.dark: boolean`, set by `preview` to `VizContext.of(copy).dark`.

- [ ] **Step 1: Write the failing tests.**
  - `RichTitleDraftsTest`:
    - `everyS3PatternRoundTripsThroughTheDraft`: the same JSON round trip as the s1 test, over the four `gallery-s3.xml` patterns.
    - `toneColoursTravelAsNames`: pattern A's badge draft has foreground and background `"tone:good"`, shape `"AUTO"` and driver `"0.124"`.
    - `aSlice2DraftConvertsAsBefore` (Review Focus 1): JSON of s1 pattern A with the `shape`, `driver` and `background` keys removed from every run converts to a title equal to s1 pattern A.
    - `anEmptyDriverIsNoDriver`: a symbol draft with driver `""` gives `getDriver()` null.
    - `aMalformedDraftConvertsWithoutError`: change its unknown run type from `"symbol"` to `"sticker"`; the rest is unchanged.
  - `RichTitleToneModelTest.theTableFollowsTheTones`: five entries named `good, bad, warning, neutral, muted`; `good.lightInk` is `"#19766d"` and `muted.darkFill` is `"#3d3b41"`.
  - `RichTitleDialogServiceTest.thePreviewSaysWhichLookTheChartHas`: a `MODERN_DARK` chart gives `isDark()` true; the default gives false.
- [ ] **Step 2: Run, expect FAIL.** `./mvnw -o test -pl core -Dtest="RichTitleDraftsTest,RichTitleToneModelTest,RichTitleDialogServiceTest"`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** The same, plus `ChartPropertyDialogRichTitleTest`, `ChartRichTitleApplyTest` and `ComposerObjectServiceTest`.
- [ ] **Step 5: Commit** (controller): `Feature #83691, symbols, badges and tones in the rich title draft; tone table endpoint`.

### Task 10: Browser draft operations

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts`, `rich-title-draft-ops.ts`, `rich-title-draft-ops.spec.ts`
- Modify any spec that asserts the old run cap message

**Interfaces:**
- Types in `rich-title-draft.ts`:
  - `RichTitleRunType = "text" | "symbol" | "badge"`;
  - `RichTitleShape = "UP" | "DOWN" | "AUTO" | "DOT" | "FLAT"`;
  - `RichTitleRunDraft.type: RichTitleRunType`, plus optional `shape?: RichTitleShape | null`, `driver?: string | null`, `background?: string | null`;
  - `RichTitleTone { name: string; lightInk: string; lightFill: string; darkInk: string; darkFill: string }`;
  - `RichTitlePreviewModel.dark: boolean`.
- Ops:
  - `addRun(draft, after, type: RichTitleRunType): RichTitleRunDraft | null`. Placement and caps are `addText`'s; `addText(draft, after)` becomes `addRun(draft, after, "text")`.
    - A new symbol: `shape "AUTO"`, `value ""`, driver null.
    - A new badge: `value "Badge"`, shape, foreground and background null.
  - `convertRun(run, type): void`. In place, keeping `id`, `font`, `breakBefore` and the text fields (value, nullText, format) so that switching back restores them.
    - Into a badge: foreground and background become null (C13).
    - Out of a badge: background becomes null; foreground stays.
    - Into a symbol: shape becomes `"AUTO"` when null. A symbol's shape becomes the badge's leading symbol and back.
    - The same type does nothing.
  - `runLabel`:
    - a symbol is `` `_#(js:Col) ${col + 1} · _#(js:Symbol) ${shapeLabel(shape)}` ``;
    - a badge is `` `_#(js:Col) ${col + 1} · _#(js:Badge) "${v}"` ``;
    - `shapeLabel` maps to `_#(js:Auto)`, `_#(js:Up)`, `_#(js:Down)`, `_#(js:Flat)`, `_#(js:Dot)`.
  - `capMessage("runs")` is `"_#(js:A cell can have at most 12 runs.)"`.

- [ ] **Step 1: Write the failing specs** in `rich-title-draft-ops.spec.ts`:
  - `addRunAddsAnAutoSymbol` and `addRunAddsANeutralBadge`: the shapes above, with a fresh `rN` ID.
  - `theCapCountsEveryKind`: a cell holding 6 text runs, 3 symbols and 3 badges refuses a 13th of any kind.
  - `convertingIntoABadgeClearsItsColours`: a text run with fg `tone:good` → badge has foreground and background null.
  - `convertingOutOfABadgeKeepsItsTextColour`: a badge with fg `#123456` and bg `tone:bad` → text has foreground `#123456` and background null.
  - `textAndSymbolKeepTheirColour`.
  - `switchingBackRestoresTheTextFields`: text "Revenue" with nullText "n/a" and a format → symbol → text gives all three back, and the ID is unchanged.
  - `aSymbolsShapeBecomesTheBadgesLeadingSymbol`.
  - `runLabelNamesTheKind`: `_#(js:Col) 1 · _#(js:Symbol) _#(js:Auto)` and `_#(js:Col) 2 · _#(js:Badge) "12.4%"`.
  - Update the cap message expectation wherever a spec asserts it.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/dialog/rich-title/rich-title-draft-ops.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `--include="**/vsobjects/dialog/rich-title/*.spec.ts"`; eslint on the changed files.
- [ ] **Step 5: Commit** (controller): `Feature #83691, add and convert symbol and badge runs in the draft`.

### Task 11: Tone-first colour fields (Q6)

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-color-field.component.ts`, `.html`, `.spec.ts`
- Create: `rich-title-badge-color-field.component.ts`, `.html`, `.spec.ts` (same folder)

**Interfaces:**
- `rich-title-color-field` keeps `color`, `nullLabel`, `label` and `colorChange`. It adds `@Input() role: "text" | "background" = "text"` and `@Input() tones: RichTitleTone[] = []`.
  - The choices are buttons in one wrapping row, each with `aria-pressed`:
    1. `nullLabel`;
    2. one per tone, in table order: the label from a name → macro map (`_#(js:Good)`, `_#(js:Bad)`, `_#(js:Warning)`, `_#(js:Neutral)`, `_#(js:Muted)`; an unknown name shows itself), with a split swatch;
    3. `_#(js:Custom colour)…`.
  - The swatch is two halves, light then dark: inks for the text role, fills for the background role. Its `title` is `` `${label}: _#(js:Light) ${light} · _#(js:Dark) ${dark}` ``.
  - A tone emits `"tone:<name>"`; the null choice emits null; Custom emits `"#000000"` when the colour is not already a hex.
  - When the colour is a hex, the existing `color-editor` shows with the note `_#(js:Stays the same in dark mode.)`.
  - Without tones, the tone buttons still show their labels, with no swatch colour.
- `rich-title-badge-color-field`:
  - Inputs `background: string | null`, `foreground: string | null`, `tones: RichTitleTone[]`, `dark: boolean`. Output `colorsChange: EventEmitter<{ background: string | null, foreground: string | null }>`.
  - Shown state: Neutral when both are null; a tone when both are the same `tone:<name>`; otherwise Custom.
  - Choices: `_#(js:Neutral)` (emits both null), Good, Bad, Warning, Muted (each emits its tone in both), and `_#(js:Custom colour)…`.
  - Custom seeds both values as hex from the current state in the chart's look. From Neutral, the `neutral` entry's fill and ink; from a tone, that tone's fill and ink. Use the dark values when `dark`.
  - Custom shows two `rich-title-color-field`s:
    - `_#(js:Background)`: role background, nullLabel `_#(js:Neutral)`;
    - `_#(js:Text)`: role text, nullLabel `_#(js:Automatic)`.
    - Each edits its own value and emits the pair.

- [ ] **Step 1: Write the failing specs.**
  - Colour field:
    - `listsTheNullChoiceFiveTonesThenCustom`: button texts in order.
    - `aToneStoresItsName`: clicking Good emits `"tone:good"`.
    - `swatchesShowInksForTextAndFillsForBackgrounds`: halves of `rgb(25, 118, 109)` and `rgb(63, 191, 178)`, then `rgb(224, 245, 243)` and `rgb(42, 67, 68)` with role background.
    - `hoverShowsBothValues`: the title contains `#19766d` and `#3fbfb2`.
    - `aHexIsCustomWithTheNote`.
    - `theNullChoiceStoresNothing`.
    - `withoutTonesTheNamesStillShow`.
  - Badge colour field:
    - `noColourShowsNeutral`.
    - `aToneWritesBothColours`.
    - `neutralStoresNothing`.
    - `aMixedPairShowsCustomWithTwoFields`: `tone:good` with `#123456`.
    - `customSeedsFromTheToneInTheChartsLook`: `tone:bad` with dark true emits `{background: "#463a31", foreground: "#e8954a"}`.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/dialog/rich-title/rich-title-*color-field.component.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces.
- [ ] **Step 4: Run, expect PASS.** `--include="**/vsobjects/dialog/rich-title/*.spec.ts"`; eslint.
- [ ] **Step 5: Commit** (controller): `Feature #83691, tone-first colour fields and the badge colour field`.

### Task 12: Dialog: add buttons, Type select, symbol and badge fields

**Files:**
- Modify in `web/projects/portal/src/app/vsobjects/dialog/rich-title/`:
  - `rich-title-dialog.component.ts`, `.html`, `.spec.ts`;
  - `rich-title-run-pane.component.ts`, `.html`, `.spec.ts`;
  - `rich-title-cell-pane.component.ts`, `.html`, `.spec.ts`

**Interfaces:**
- Dialog:
  - On init it GETs `../api/composer/vs/rich-title/tones` into `tones: RichTitleTone[]`; a failure leaves `[]` with no error shown.
  - `get dark(): boolean` returns `preview?.dark ?? false`.
  - `addSymbol()` and `addBadge()` use `addRun`. `+ Symbol` and `+ Badge` sit beside `+ Text`, each in its own cap span, with the same `canAddText` and `textCapMessage` rules.
  - After adding, the new run is selected and the pane focuses its first field: the Driver for a symbol, the Value otherwise.
  - The run pane and the cell pane get `[tones]` and `[dark]`.
- Run pane:
  - It adds `@Input() tones` and `@Input() dark`.
  - A Type select (`id="rich-title-type"`, Text, Symbol, Badge) heads the pane and calls `convertRun`.
  - `focusValue()` focuses the Driver box for a symbol, the Value box otherwise (template refs `#valueBox`, `#driverBox`).
  - Fields by type:

    | Type | Fields, in order |
    |---|---|
    | Text | as today; Colour gets `[tones]` and role text |
    | Symbol | Shape (`id="rich-title-shape"`: Auto, Up, Down, Flat, Dot); Driver (`id="rich-title-driver"`, a `dynamic-combo-box` like Value, only for Auto, hint `_#(js:Empty means no change.)`); Size (`id="rich-title-size-mode"`: `_#(js:Title size)` or `_#(js:Pixels)`, then a number input `id="rich-title-size"`, min 1, editing `run.font.fontSize`; Pixels creates the font as Custom font does today); Colour; Column; Start a new line |
    | Badge | Value; When empty; Format; Font; Leading symbol (`id="rich-title-leading"`: None, Auto, Up, Down, Flat, Dot); Driver (only for an Auto leading symbol, hint `_#(js:Empty means the value.)`); Colour (`rich-title-badge-color-field`); Column; Start a new line |

  - An empty Driver stores null.
- Cell pane: its two colour fields get `[tones]`, role background for Background and role text for Text colour.

- [ ] **Step 1: Write the failing specs.**
  - Dialog:
    - `addsASymbolAndFocusesItsDriver`.
    - `addsABadge`.
    - `symbolAndBadgeButtonsFollowTheCaps`: disabled with the cap title on a full cell.
    - `loadsTheToneTable`: HTTP GET mock; the run pane gets the tones.
    - `aFailedToneRequestStillEdits` (Review Focus 5): the GET errors; adding a text run and picking Good in its colour field stores `"tone:good"`.
    - `darkComesFromThePreview`.
  - Run pane:
    - `theTypeSelectConvertsInPlaceAndKeepsTheId`.
    - `aSymbolShowsItsFieldsInOrder` (by label text).
    - `theSymbolDriverShowsOnlyForAuto`.
    - `aBadgeShowsItsFieldsInOrder`.
    - `theBadgeDriverShowsOnlyForAnAutoLeadingSymbol`.
    - `pixelsWriteTheRunFontSize`: 16 gives `run.font.fontSize` `"16"`.
    - `anEmptyDriverStoresNull`.
    - `focusValueFocusesTheDriverOfASymbol`.
  - Cell pane: `boxColoursOfferTonesByRole`.
- [ ] **Step 2: Run, expect FAIL.** `npx ng test portal --include="**/vsobjects/dialog/rich-title/*.spec.ts" --watch=false`.
- [ ] **Step 3: Implement** per Interfaces. Keep R12's per-run recreation of the font pane, R20's cap spans, and the R22 macro rule.
- [ ] **Step 4: Run, expect PASS.**
  - The rich-title folder, plus `chart-general-pane.component.spec.ts`.
  - TL `chart-property-dialog.component.tl.spec.ts` via `npx ng run portal:test-tl --include=…`.
  - eslint on the changed `.ts` files.
- [ ] **Step 5: Commit** (controller): `Feature #83691, build symbols and badges in the rich title dialog`.

### Task 13: Verification and hand check

**Files:** none change unless a check fails. A failure goes back to its task's implementer.

- [ ] **Step 1: Core and exports.**
  - `./mvnw -o test -pl core -Dtest="RichTitle*Test,ChartRichTitle*Test,TitleInfoRichTitleTest,VSChartModelRichTitleTest,VsToReportConverterRichTitleTest,ComposerObjectServiceTest,ChartPropertyDialog*Test,ToneTest,SymbolShapeTest,ResolvedRunJsonTest,ExporterDarkOptOutTest,CardTintExportTest"`. Expected: `Tests run: N, Failures: 0, Errors: 0`, with N > 0.
  - Then reinstall core in the private repo and run `RichTitleOfficeExportTest`.
- [ ] **Step 2: Byte check (anti-goals).**
  - `TitleInfoTest`, `VisibleDesignValueRoundTripTest`, `TitleLaneHeightRowTest`, `VSChartModelTitleLaneTest` and `ChartAutoTitleTest` pass unchanged.
  - Every slice 1 and slice 2 rich title test passes unchanged, apart from the ones the tasks name.
- [ ] **Step 3: Web.**
  - From `web/`, `CI=true npx ng test portal`: all pass. Compare any failure with a run on `b6b82e10ca` before calling it pre-existing.
  - The TL specs touched in Task 12, via `--include`.
  - `npx eslint` on every changed `.ts` file.
- [ ] **Step 4: Hand check.** Follow the slice 1 template `E:/Temp/rich-title-s1-handcheck-2026-12-10/handoff.md` and slice 2's `E:/Temp/rich-title-s2-2026-12-10/handcheck/report.md`.
  - Before building, run `netstat -ano | grep -E ":(8080|8081|5005|18380) .*LISTEN"`, `jcmd <pid> VM.command_line` and `ListAgents`. Use a free port and never stop a server this session did not start.
  - Delete `web/target/generated-resources/ng`, then `./mvnw -o package -pl core,web,server`.
  - Start `spring-boot:run` on the free port with `singleNode: false` and the private data copy `E:/StyleBI/git-worktree/_scratch/83691/home`. Import test dashboards only into a new folder `Rich Title S3/`.
  - Check in the composer and viewer, light and dark, at the three densities. Save screenshots in `E:/Temp/rich-title-s3-2026-12-10/handcheck/`.
    - Patterns A to D of `gallery-s3.xml`:
      - every symbol box, pill edge and text run in the browser matches the PNG and PDF exports within 1 px;
      - the badge text and the line's text share a baseline;
      - the triangles sit on the baseline.
    - Tones:
      - a dark chart on the default card draws dark values in the browser, PDF, PNG, PowerPoint and Excel;
      - a dark chart whose card is not the default draws light values in Excel;
      - a custom colour is the same in both looks.
    - Dialog:
      - build pattern A's badge and pattern B's arrows from a plain chart, and compare them with the fixture;
      - `+ Symbol` and `+ Badge` follow the caps;
      - the Type select keeps the ID and switching back restores the text;
      - the tone swatches show the server's values on hover;
      - the badge Colour field: Neutral, a tone, and Custom with two fields.
    - The one-line text (unmarked chart, N1) reads the words with no ▲ or ▼.
  - Stop the server this session started, by its PID.
- [ ] **Step 5: Final whole-branch review** (controller, most capable model) over `b6b82e10ca..HEAD`. Fix the issues it confirms through their tasks' implementers. The branch stays local.
