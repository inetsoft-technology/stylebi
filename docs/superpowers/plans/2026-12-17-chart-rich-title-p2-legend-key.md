# Chart rich title: the legend key in the title, implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A key run in a chart's rich title that shows the chart's colour legend (its entries, labels, order and
swatches) on one line with "+N more", in the browser and in every export, without ever changing the title's height
from the data.

**Architecture:** The shared `richtitle` package gets a fourth run kind (`KeyRun`), a host seam (`KeyEntries`,
`KeyEntry`, `KeySwatch`), a key segment in the layout that every height decision treats as a fixed stand-in, a key
fit that gives way before the title is cut, a Java painter branch and a speech branch. The chart builds the entries
once per plot build from an off-screen legend (`Legend.createLegend` over the colour legend's frames, ignoring only the
author's hide) and records them, transient, on `ChartVSAssemblyInfo` at the sites where series colours are recorded
today. The browser draws each swatch as an `<img>` of the legend's own SVG.

**Tech Stack:** Java 21 (core, `inetsoft.graph`, `inetsoft.uql.viewsheet.internal.richtitle`), Batik through
`SVGSupport`, Angular 21 (portal `vs-rich-title`, rich title dialog), JUnit 5, Vitest.

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-17-chart-rich-title-p2-legend-key-design.md` (read it first; section
numbers below are its sections). Decisions log: `E:/Temp/rich-title-p2-legend-2026-12-17/notes.md`.

## Global Constraints

- Worktree `E:/StyleBI/git-worktree/rt-p2-legend`, branch `feature-84494` (community repo), base `origin/epic-74519`.
- A chart without a rich title, a classic chart, and a rich title without a key change in no byte: XML, client model
  JSON, export output. No new attribute, no new work (no legend built) unless the active rich title has a key.
- The title-height path (`RichTitleResolver.content`, `RichTitleLayout`, `getTitleHeight`) never builds a legend; it
  only reads the recorded entries (F5 rule).
- A key is one line tall whatever its entries; every height decision uses its stand-in width: swatch box + 0.3 em gap
  + `m.width("00000000", font)` (H1).
- At most 30 entries are recorded with labels and swatches (`MAX_ENTRIES = 30`); `total()` counts all.
- No drawn change to any chart legend from the engine flag.
- Code comments: one short clause, no issue/PR/design/ruling/mockup references. No comments in `.html` templates.
- Copy (exact English, catalog keys are the English text): `+ Key`, `This title already has a key.`, `+{0} more`,
  `and {0} more`, `This chart has no colour legend, so the key is empty.`; the spoken label uses the existing key
  `Legend`. New keys go into `core/src/main/resources/inetsoft/util/srinter.properties` and
  `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties` (translated in fr/ja/zh, escaped as
  the neighbouring keys are).
- Core tests: `./mvnw -o test -pl core -Dtest=<Class>` from the worktree root; each new or changed class also alone.
  New classes `@Tag("core")`. Classes reaching `Common`, `SreeEnv`, `VizContext`, `Catalog` or a graph generator use
  the Spring header of `ChartSeriesTableTest` (`SpringExtension`, `BaseTestConfiguration`,
  `ConfigurationContextInitializer`, `@SreeHome`). Layout tests use `FakeTextMeasurer` (width = chars × size / 2,
  height = size + 4, ascent = size, cap height = 0.7 × size), never machine fonts.
- xml-formats tests: `./mvnw -o test -pl core,utils/inetsoft-xml-formats -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false`.
- Web: from `web/`: `npx ng test portal --include="**/<file>.spec.ts" --watch=false`; TL
  `npx ng run portal:test-tl --include="**/<file>.tl.spec.ts"`; never `npx vitest`, never the full TL suite.
- Subagents never `git add`/`git commit`; the controller commits after review with `git -C <worktree>`, message
  `Feature #84494: <task title>` ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. A filter empties the chart (no data, not plotted): the key must drop its old entries and keep its empty line, not
   show stale names. Test: Task 8 `noDataClearsTheKeyEntries`.
2. Entry labels with markup characters (`<b>&amp;"`) and a first label far wider than the cell: shown as text
   everywhere, cut with "…" in Java and the same text in the browser. Tests: Task 3 `aLongFirstLabelIsCut`, Task 9
   `labelsAreTextNotMarkup`.
3. Two key runs in one title (load or script; only the dialog caps at one): each shows the whole key, both give way,
   speech reads each. Tests: Task 4 `twoKeysBothGiveWay`, Task 6 `twoKeysReadTwice`.
4. Dark charts: labels take the dark muted ink, swatches keep the legend's colours. Test: Task 2
   `keyLabelTakesTheDarkMutedInk`.
5. A shape legend with image shapes or a triangle marker: the Java swatch is the legend's (not flipped), the SVG is
   made without error. Tests: Task 8 `aTriangleSwatchPointsUp`, `anImageShapeSwatchPaints`.

---

### Task 1: Key run model and XML

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RunKind.java`
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/KeyRun.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/TitleRun.java` (`parse`)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitle.java` (`hasKey`, next to `hasSeries`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleKeyXmlTest.java`

**Interfaces:**
- Produces: `RunKind.KEY`; `public class KeyRun extends TitleRun` with `public KeyRun(String id)`; XML element `key`;
  `public boolean RichTitle.hasKey()`.

- [ ] **Step 1: Write the failing tests** in `RichTitleKeyXmlTest` (copy the round-trip helpers of `RichTitleXmlTest`):
  - `keyRoundTripsWithCommonAttributesOnly`: a `KeyRun("k1")` with a font, a fixed foreground and `breakBefore`
    true writes `<key id="k1" .../>` with exactly the attributes `id`, `font`, `fg`, `breakBefore` (assert the
    element's attribute names set), no child elements; parsing it gives an equal run.
  - `keyRunEqualsAndClones`: equal ids/fonts/fg are equal and hash equal; `clone()` is equal and not the same object;
    a `KeyRun` never equals a `TextRun` with the same id.
  - `hasKeyFindsAKey`: `hasKey()` is false for the Phase 1 fixture patterns (`RichTitleFixtures.pattern(...)`, every
    pattern), true once a `KeyRun` is added to any cell.
  - `titleWithoutKeyWritesTheSameXml`: for every `RichTitleFixtures` pattern, the written XML equals the XML written
    before this change (compare against parse-then-write of the stored pattern: identical strings).
- [ ] **Step 2: Run** `./mvnw -o test -pl core -Dtest=RichTitleKeyXmlTest`; expected: compile failure (`KeyRun` missing).
- [ ] **Step 3: Implement.** `RunKind { TEXT, SYMBOL, BADGE, KEY }`. `KeyRun` follows `SymbolRun`'s shape: `writeXML`
  prints `<key`, `writeCommonAttributes`, then `/>`; `parseXML` reads the common attributes. A key has no driver,
  hide-when-empty or highlight group: `KeyRun` overrides `setDriver`, `setHideWhenEmpty` and `setHighlightGroup` to
  leave them unset, so `writeCommonAttributes` writes only `id`, `font`, `fg`, `breakBefore` and nothing else is
  written. `TitleRun.parse` gains `case "key"`. `RichTitle.hasKey()` mirrors `hasSeries()`.
  Any `switch` over `RunKind` that no longer compiles gets a `KEY` branch that does what it does for an unknown kind
  today.
- [ ] **Step 4: Run** the test class, then `-Dtest='RichTitleXmlTest,RichTitleKeyXmlTest'`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: key run model and XML`.

### Task 2: Host seam and key content

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/KeySwatch.java`, `KeyEntry.java`, `KeyEntries.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RunContent.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolver.java` (`content`)
- Modify: the five catalogs (`+{0} more`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleResolverKeyTest.java`

**Interfaces:**
- Consumes: `KeyRun`, `RunKind.KEY` (Task 1).
- Produces:
  - `public interface KeySwatch { int width(int height); void paint(Graphics2D g, int x, int y, int height); String svg(); }`
    — `width` is the swatch's width when drawn `height` px tall; `paint` draws it in a box whose top left is (x, y);
    `svg()` is the swatch as an SVG document with a `viewBox`, or null when none could be made.
  - `public record KeyEntry(String label, KeySwatch swatch)`.
  - `public interface KeyEntries { List<KeyEntry> entries(); int total(); int entryGap(); KeyEntries NONE = ...; }`
    — `NONE` has no entries, total 0, gap 0. Implementations define `equals` (entries, total, gap).
  - `static RunContent RunContent.key(Font font, Color color, KeyEntries keys, String more)` with getters
    `KeyEntries getKeys()` and `String getMore()` (the translated `+{0} more` pattern); `getKind()` is `KEY`;
    `equals`/`hashCode` include keys and more.
  - `public static Map<String, RunContent> RichTitleResolver.content(RichTitle rt, VSCompositeFormat titleFormat,
    boolean dark, SeriesColors series, KeyEntries keys, boolean export, RunTranslator tr)`; the existing overloads
    delegate with `KeyEntries.NONE`.

- [ ] **Step 1: Write the failing tests** in `RichTitleResolverKeyTest` (Spring header; `Catalog` is reached):
  - `keyContentCarriesTheEntries`: a title with `KeyRun("k")` and a fake `KeyEntries` (2 entries, total 2, gap 12)
    gives `content.get("k")` with kind `KEY`, the same `KeyEntries`, more `"+{0} more"`.
  - `keyLabelTakesTheMutedInk`: foreground null → `getColor()` equals `Tone.MUTED.ink(false)`; a fixed foreground →
    that colour; a series foreground → the muted ink (a key never takes a series colour).
  - `keyLabelTakesTheDarkMutedInk`: `dark` true, foreground null → `Tone.MUTED.ink(true)`.
  - `keyFontFollowsTheRunFont`: run font Roboto 10 → content font Roboto 10; null font → the title format's font.
  - `keyWithoutEntriesStillHasContent`: `KeyEntries.NONE` → content present (kind `KEY`, empty entries).
  - `contentEqualityFollowsTheEntries`: two `KeyEntries` with equal entries give equal `RunContent`; a changed label
    or total gives unequal.
  - `titleWithoutKeyIgnoresKeys`: for every `RichTitleFixtures` pattern, `content(..., someKeys, ...)` equals
    `content(...)` without keys.
- [ ] **Step 2: Run** the class; expected: compile failure.
- [ ] **Step 3: Implement** the three seam types (java.awt only, no chart imports), `RunContent.key`, and the resolver
  branch: `else if(run instanceof KeyRun)` → `RunContent.key(font(run, titleFormat, false), ink(run,
  Tone.MUTED.ink(dark), dark, SeriesColors.NONE), keys, Catalog.getCatalog().getString("+{0} more"))`. Add the catalog
  key `+{0} more` (fr `+{0} de plus`, ja `他 {0} 件`, zh `另外 {0} 项`, escaped as their neighbours).
- [ ] **Step 4: Run** the class and `-Dtest='RichTitleResolver*Test'`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: key entries seam and key content`.

### Task 3: Key segment in one cell, resolved key run

**Files:**
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/KeyLayout.java` (package-private)
- Create: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/ResolvedKeyEntry.java`
- Modify: `RichTitleLayout.java` (`measure`, `hasContent`, `Seg`, `Seg.resolve`), `ResolvedRun.java`
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleKeyLayoutTest.java`,
  `ResolvedRunJsonTest.java` (add cases)

**Interfaces:**
- Consumes: `RunContent.key`, `KeyEntries`, `KeySwatch` (Task 2).
- Produces:
  - `final class KeyLayout` (package-private):
    `static KeyLayout of(RunContent key, TextMeasurer m)` (all recorded entries shown; "+N more" when
    `total() > entries().size()`); `int standIn()`; `int width()`; `int floorWidth()` (first entry + "+N more", or the
    natural width when it has at most one entry); `boolean giveWay()` (hides the last shown entry, false at the floor);
    `void cut(int room)` (below the floor: cuts the first label to fit `room`, at least one character plus "…");
    `int shown()`; `String moreText()` (null when nothing is hidden); `KeyLayout copy()`;
    `List<ResolvedKeyEntry> entries()`; `int moreX()`.
  - `Seg.key` (a `KeyLayout`, null unless the seg is a key); a key seg's `width` is its stand-in until Task 4 widens it.
  - `public final class ResolvedKeyEntry implements Serializable`: getters `getLabel()`, `getTextX()`, `getSwatchX()`,
    `getSwatchTop()`, `getSwatchWidth()`, `getSwatchHeight()`, `getSwatch()` (the SVG, JSON `swatch`, NON_NULL),
    `@JsonIgnore KeySwatch getKeySwatch()` (transient). X positions are relative to the run's x; tops to the run's top.
  - `static ResolvedRun ResolvedRun.key(Font font, Color color, int x, int top, int width, int height, int ascent,
    List<ResolvedKeyEntry> entries, String more, int moreX)`; `getKind()` returns `"key"`; `getEntries()` and
    `getMore()`/`getMoreX()` are NON_NULL (null for other kinds, so other runs' JSON is unchanged).

Geometry (spec §4.5), with `Metrics` of the run's font: swatch height = `size` (0.75 em), swatch width =
`swatch.width(size)`, swatch top = run ascent − `lift` (centred on the cap height like a dot symbol), label at
swatch width + `symbolGap` (0.3 em), next entry after the label + `entryGap()`, "+N more" one `entryGap()` after the
last shown label, in the label font. Seg height/ascent = the font's line height/ascent; `setOff` = `badgeSetOff`;
`spaceBefore` false; `hasContent` is true for a key even with no entries (H1).

- [ ] **Step 1: Write the failing tests** in `RichTitleKeyLayoutTest` (`FakeTextMeasurer`, font size 12 → `size` 9,
  `symbolGap` 4, `lift` 9, char width 6; a fake square swatch `width(h) = h` and a fake line swatch
  `width(h) = Math.round(h * 30f / 12)`; entry gap 12):
  - `entriesLayOutLeftToRight`: entries A, B, C (square) in one cell, lane 400 → one resolved run of kind `"key"`,
    width 81; entries swatchX 0/31/62, textX 13/44/75, swatchTop 3, swatchWidth 9, swatchHeight 9; `more` null.
  - `lineSwatchKeepsItsRatio`: one line-swatch entry "Net" → swatchWidth 23, textX 27, width 45.
  - `moreCountsUnrecordedEntries`: 3 recorded entries, total 33 → `more` `"+30 more"`, moreX 93 (81 + 12).
  - `keyGivesWayToMore` (on `KeyLayout` directly): entries Alpha, Beta, Gamma, Delta → `width()` 202; `giveWay()`
    until `width() <= 150` → `shown()` 2, `moreText()` `"+2 more"`, width 146; two more `giveWay()` calls → the first
    true (floor, width 97 = `floorWidth()`), the second false; then `cut(96)` → first label `"Alp…"` (the s5 cut
    helper in `RichTitleFit`; if it trims differently, follow the helper and say so).
  - `aLongFirstLabelIsCut` (on `KeyLayout`): one entry with a 40-character label, `cut(60)` → the label ends with "…",
    keeps at least one character, `width() <= 60`.
  - `standInIsSwatchGapAndEightZeros`: `KeyLayout.of(...).standIn()` = 9 + 4 + 48 = 61 for 0, 2 and 30 entries.
  - `emptyKeyKeepsItsLine`: `KeyEntries.NONE` → the cell's line height is 16 (size 12 + 4), run width 0, no entries.
  - `keyHeightNeverDependsOnEntries`: content height equal for 0, 1, 30 entries.
  - In `ResolvedRunJsonTest`: `keyRunSerializesItsEntries` (kind `"key"`, `entries[0].label`, `swatch` present,
    `more`); `otherRunsSerializeAsBefore` (a text, symbol and badge run's JSON has no `entries`/`more`/`moreX`).
- [ ] **Step 2: Run** `-Dtest='RichTitleKeyLayoutTest,ResolvedRunJsonTest'`; expected: FAIL.
- [ ] **Step 3: Implement** `KeyLayout`, the key branch in `measure` (`Seg.key = KeyLayout.of(rc, m)`, `width =
  key.standIn()`), and `Seg.resolve` for a key → `ResolvedRun.key(...)` from `key.entries()`. In `pass`, after the
  hide-when-narrow and lead decisions and the wraps, each key seg takes `key.width()` (its natural width) and its
  line is updated. Giving way to the room is Task 4.
- [ ] **Step 4: Run** the two classes plus `-Dtest='RichTitleLayoutTest,RichTitleFitTest,RichTitleWrapTest'`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: key segment and resolved key run`.

### Task 4: Key fit in the row (stand-in decisions, K3 order)

**Files:**
- Modify: `RichTitleLayout.java` (`pass`), `RichTitleFit.java` (`breaks`, `fitZone`, `fit`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleKeyFitTest.java`

**Interfaces:**
- Consumes: `KeyLayout` (`standIn`, `width`, `giveWay`, `cut`, `copy`), `Seg.key` (Task 3).
- Produces: no new API; the layout behaviour below.

Algorithm (spec §4.4, §4.5; the order is fixed, the code is the builder's):
1. Every decision that can change the height runs with each key seg at `standIn()`: the hide-when-narrow drops and
   the max-mode lead drops in `pass`, and each wrapping cell's `wrap`. Nothing below may change which cells are
   hidden, which lines a cell has, or a row's height.
2. After those decisions, each key seg takes its natural width (`KeyLayout.of` state). Column widths are computed as
   today. While any line in a row that holds a key is wider than its room, the key nearest the row's end (last line,
   last seg) gives way one entry and the widths are recomputed; a give-way that does not reduce the row's total
   overflow is undone and that key stops. A key in an auto or end column shrinks here (the one exception to "auto and
   end columns never shrink").
3. Then `RichTitleFit.fit` runs as today on every line. A key seg is never removed by `fitZone`'s mark-drop loop and is
   not a label. If a line holding a key is still too wide after today's fit, the key (already at its floor) is `cut`
   to the room left.
4. `breaks()` treats a key like a badge: a break may fall before or after it, never inside it.

- [ ] **Step 1: Write the failing tests** in `RichTitleKeyFitTest` (`FakeTextMeasurer`, size 12, fake swatches as in
  Task 3, entry gap 12):
  - `loneKeyGivesWayToItsCell`: entries Alpha..Delta alone in a 150 px lane → 2 entries + `"+2 more"`; 96 px →
    the floor with `"Alp…"`.
  - `keyGivesWayBeforeTheTitleIsCut`: row 1 = fill cell "Quarterly revenue by region" (27 chars, 162 px) + auto cell
    with key Alpha..Delta. At lane 162 + 16 + 146 = 324: text uncut, key shows 2 + `"+2 more"`. At lane 162 + 16 + 96:
    key at its floor, text cut with "…".
  - `keyGivesWayBeforeAValueShrinks`: one cell [text "Revenue", value run "$1,234,567" with a compact form, key
    Alpha..Delta] in a lane where everything at full width does not fit but text + full value + key floor does: the
    value text is still `"$1,234,567"` and the key shows fewer entries.
  - `badgeGapToNeighbours`: [text "Sales", key A] → key x = 30 + 9.
  - `keyNeverSplits`: a fill cell with max lines 2 holding [text "Revenue Mix by Region", key A, B, C] at widths
    100..400 step 10: every resolved key run appears whole on one line (one `"key"` run, all entries on it).
  - `wrapIgnoresEntries`: same cell beside nothing; for each width 100..400 step 10, the line count and content height
    are equal for 0, 2 and 30 entries.
  - `hideWhenNarrowIgnoresEntries`: row 1 = fill text + a "Hide when narrow" cell holding a badge (the row's tallest)
    + end-column key; for widths 150..450 step 10, the badge cell's presence and the content height are equal for 0, 2
    and 30 entries; repeat with a max-mode lead (`layout(..., lead 40, reach 20)`).
  - `twoKeysBothGiveWay`: two key cells in one row, too narrow for both: both end at or above their floors before any
    text is cut; the right one gives way first.
  - `keptKeyNeverFollowsACutLabel`: for widths 20..400, no line holds a text ending in "…" while a key in a later
    column shows more than its floor.
- [ ] **Step 2: Run** the class; expected: FAIL.
- [ ] **Step 3: Implement** steps 1-4 of the algorithm.
- [ ] **Step 4: Run** the class and `-Dtest='RichTitleLayoutTest,RichTitleFitTest,RichTitleWrapTest,RichTitleHideTest,RichTitleLeadTest,RichTitleShortenedTest,RichTitleKeyLayoutTest'`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: key gives way before the title`.

### Task 5: Java painter draws the key

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitlePainter.java`
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitlePainterTest.java` (add cases)

**Interfaces:**
- Consumes: `ResolvedRun.key`, `ResolvedKeyEntry.getKeySwatch()` (Task 3).

- [ ] **Step 1: Write the failing tests** (a recording fake `KeySwatch` that logs `paint(x, y, height)`):
  - `keySwatchesPaintAtTheirBoxes`: a resolved key at lane offset (10, 20) → each swatch painted at
    (cell x + line x + run x + swatchX, top + swatchTop) with height swatchHeight.
  - `keyLabelsAndMoreAreDrawn`: painting into a `BufferedImage` with a black label colour leaves dark pixels inside each
    label's box and the more text's box (use the existing painter test's pixel helpers).
  - `keyWithoutSwatchStillDrawsLabels`: `getKeySwatch()` null → no exception, labels drawn.
- [ ] **Step 2: Run** `-Dtest=RichTitlePainterTest`; expected: FAIL.
- [ ] **Step 3: Implement** a `"key"` branch: per entry `KeySwatch.paint` then the label with `Common.drawString` at
  the run's baseline in the run's font and colour; then the more text.
- [ ] **Step 4: Run** `-Dtest=RichTitlePainterTest`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: painter draws the key`.

### Task 6: Speech and flattened text

**Files:**
- Modify: `RichTitleSpeech.java` (`sentence`), `RichTitleText.java` (`cellText`, `cellTexts`)
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/ChartVSAssemblyInfo.java` (`getSpokenTitle`)
- Modify: the five catalogs (`and {0} more`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleSpeechTest.java`, `RichTitleTextTest.java` (add cases)

**Interfaces:**
- Consumes: `KeyRun`, `KeyEntries` (Tasks 1-2); `ChartVSAssemblyInfo.getKeyEntries()` (Task 8 adds it; in this task
  add the transient field with getter/setter so Task 8 only fills it).
- Produces: `public static String RichTitleSpeech.sentence(RichTitle rt, VSCompositeFormat titleFormat,
  RunTranslator tr, KeyEntries keys)`; the existing overloads pass `KeyEntries.NONE`.
  `public KeyEntries ChartVSAssemblyInfo.getKeyEntries()` (never null; `KeyEntries.NONE` before a record) and
  `public void setKeyEntries(KeyEntries keys)`, field `private transient volatile KeyEntries keyEntries`.

- [ ] **Step 1: Write the failing tests:**
  - `keyReadsAsLegend`: cell 1 [text "Revenue Mix"], cell 2 [key] with entries A, B, C → sentence
    `"Revenue Mix, Legend: A, B, C"`.
  - `keyPastTheCapSaysHowManyMore`: 30 recorded entries, total 34 → ends with `", and 4 more"`.
  - `emptyKeyIsSilent`: `KeyEntries.NONE` → the sentence has no "Legend".
  - `altTextWins`: alt text set → the alt text, no legend words.
  - `twoKeysReadTwice`: two key runs → "Legend: A, B" appears twice.
  - `flattenLeavesTheKeyOut` (`RichTitleTextTest`): `flatten`, `plainValue` and `infoLabel` of a title with a key equal
    those of the same title without it.
- [ ] **Step 2: Run** `-Dtest='RichTitleSpeechTest,RichTitleTextTest'`; expected: FAIL.
- [ ] **Step 3: Implement.** `cellText(..., spoken, tr, keys)`: a `KeyRun` reads, when spoken and `keys` has entries,
  `Legend: ` + labels joined by `", "` + (total > shown entries ? `", " + "and {0} more"` : ""), set off like a mark;
  when not spoken it is skipped. Catalog key `and {0} more` (fr `et {0} de plus`, ja `ほか {0} 件`, zh `以及另外 {0} 项`).
  `getSpokenTitle` passes `getKeyEntries()`.
- [ ] **Step 4: Run** both classes plus `-Dtest='RichTitleLocalizationTest,ChartRichTitle*Test'`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: key speech, flattened text leaves it out`.

### Task 7: Chart engine: the author's colour-legend hide, side-effect-free frames, one-row order

**Files:**
- Modify: `core/src/main/java/inetsoft/graph/LegendSpec.java` (`authorHidden`)
- Modify: `core/src/main/java/inetsoft/report/composition/graph/GraphGenerator.java` (`processColorLegend`)
- Modify: `core/src/main/java/inetsoft/graph/aesthetic/VisualFrame.java`, `StaticColorFrame.java`,
  `StackedMeasuresFrame.java`, `StackedMeasuresColorFrame.java` (`isKeyVisible`)
- Modify: `core/src/main/java/inetsoft/graph/EGraph.java` (`getKeyFrames`)
- Modify: `core/src/main/java/inetsoft/graph/guide/legend/Legend.java` (`getRowItems`),
  `LegendItem.java` (public key bridges)
- Test: `core/src/test/java/inetsoft/report/composition/graph/LegendKeyFramesTest.java`

**Interfaces:**
- Produces:
  - `LegendSpec.isAuthorHidden()`/`setAuthorHidden(boolean)`: true when only the author's descriptor hides this colour
    legend. `setVisible(boolean)` clears it, so a later engine hide always wins. Not part of `equals`/`hashCode`.
  - `GraphGenerator.processColorLegend`: after `legend.setVisible(...)`, `legend.setAuthorHidden(engineShows &&
    !authorShows)` where `engineShows = !isSparkline() && !donutTotal && !criticalBars` and `authorShows` is the
    descriptor's (max mode or normal) visibility; the same value goes to a composite frame's guide frame spec.
  - `public boolean VisualFrame.isKeyVisible()`: `isVisible()`, or the spec is author-hidden and the frame would show
    with its legend visible. `StaticColorFrame` returns false; `StackedMeasuresFrame` gets a default and
    `StackedMeasuresColorFrame` delegates to it.
  - `public VisualFrame[] EGraph.getKeyFrames()`: the frames `getVisualFrames()` would return with `isKeyVisible` in
    place of `isVisible`, same merging and order, and no change to any frame (no `setLegendFrame`). `getVisualFrames()`
    behaves exactly as before.
  - `public List<LegendItem> Legend.getRowItems()`: the items in the order one top-legend row shows them:
    ```java
    List<LegendItem> order = new ArrayList<>(items);
    if(order.size() > 1 && isReversed(order.size(), false) && graph.isLegendInMarkOrder()) {
       Collections.reverse(order);
    }
    return order;
    ```
    (`isReversed` takes the vertical flag as a parameter; existing callers pass `verticalLayout`.)
  - `public void LegendItem.paintKeySymbol(Graphics2D g, double x, double y)` (calls `paintSymbol`) and
    `public double LegendItem.getKeySymbolWidth()` (30 for a line frame, else the symbol size) and
    `public int LegendItem.getKeySymbolSize()`.

- [ ] **Step 1: Write the failing tests** in `LegendKeyFramesTest` (Spring header; build graphs with
  `GraphGenerator.getGenerator(...).createEGraph()` as `GeneratedLegendOrderTest` does):
  - `authorHiddenColorLegendIsKeyVisible`: a bar chart with a colour field and its colour `LegendDescriptor` hidden →
    the colour frame's `isVisible()` false, `isKeyVisible()` true, `getKeyFrames()` holds it, `getVisualFrames()` does
    not.
  - `engineHidesStay`: a sparkline-style chart (or donut total) with the descriptor shown → `isKeyVisible()` false; a
    line chart with show points → the duplicate point colour frame not in `getKeyFrames()`.
  - `laterSetVisibleClearsTheAuthorHide`: `spec.setAuthorHidden(true); spec.setVisible(false)` →
    `isAuthorHidden()` false.
  - `keyFramesChangeNoFrame`: after `getVisualFrames()`, record every frame's `getLegendFrame()`; call
    `getKeyFrames()`; every `getLegendFrame()` is the same object as before.
  - `visualFramesUnchanged`: for the charts above with the legend shown, `getVisualFrames()` returns the same frames in
    the same order as on the base commit (assert the field names in order).
  - `mergedShapeLegendIsTheKeySource`: a point chart with colour and shape on one field → `getKeyFrames()` has one
    frame, a `ShapeFrame`.
  - `rowItemsReadLikeATopRow`: a stacked bar with the colour field in mark order → `getRowItems()` labels equal the
    top-legend row order that `GeneratedLegendOrderTest.aRealStackListsTheTopSegmentFirst` asserts.
- [ ] **Step 2: Run** the class; expected: FAIL.
- [ ] **Step 3: Implement** the interfaces above.
- [ ] **Step 4: Run** the class plus `-Dtest='GeneratedLegend*Test,LegendEntryCountTest,Modern*LegendTest,VSChartLegendsHideColorLegendsTest,ComparisonLegendDefaultsTest,VGraphPairLegendLayoutTest'`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: engine tells the author's colour-legend hide apart`.

### Task 8: Chart records the key entries

**Files:**
- Create: `core/src/main/java/inetsoft/report/composition/graph/ChartKeyTable.java`
- Create: `core/src/main/java/inetsoft/report/composition/graph/LegendKeySwatch.java`
- Modify: `ChartSeriesTable.java` (`record`), `ChartVSAssemblyInfo.java` (`resolveRichTitle` passes the entries)
- Test: `core/src/test/java/inetsoft/report/composition/graph/ChartKeyTableTest.java`,
  `ChartRichTitleKeyHeightTest.java`;
  `utils/inetsoft-xml-formats/src/test/java/inetsoft/util/graphics/LegendKeySwatchSvgTest.java`

**Interfaces:**
- Consumes: `getKeyFrames`, `getRowItems`, `LegendItem` bridges (Task 7); `KeyEntries`/`KeyEntry`/`KeySwatch`
  (Task 2); `ChartVSAssemblyInfo.getKeyEntries/setKeyEntries` (Task 6).
- Produces:
  - `public final class ChartKeyTable implements KeyEntries`: `public static ChartKeyTable of(EGraph graph, int entryGap)`;
    `public boolean isFrom(EGraph graph)` (weak reference); `static final int MAX_ENTRIES = 30`; entries = for each
    `graph.getKeyFrames()` frame that is a `CategoricalFrame` or `StackedMeasuresFrame` with a field (no size frames,
    no `LinearColorFrame`, and a shape, line or texture frame only when some element's `getSharedColorFrame(frame)` is
    non-null, i.e. the colour legend is merged into it), `Legend.createLegend(frame, graph).getRowItems()` in frame order, label `item.getLabel()`, swatch
    `new LegendKeySwatch(item)`; the first 30 kept, `total()` counts all.
  - `final class LegendKeySwatch implements KeySwatch`: `width(h) = Math.round(h * item.getKeySymbolWidth() /
    item.getKeySymbolSize())`; `paint` scales by `height / symbolSize` and flips y (the legend paints y-up), so a marker
    keeps its legend orientation; `svg()` made once in the constructor through `SVGSupport` with
    `viewBox="0 0 <symbolWidth> <symbolSize>"`, null (logged at debug) when SVG support is missing; `equals` on the
    symbol width, size and SVG text (two null-SVG swatches equal only when identical).
  - `ChartSeriesTable.record(pair, info)`: gate `hasSeries() || hasKey()`; builds the series table only for
    `hasSeries()` (unchanged), the key table only for `hasKey()` (`isFrom` identity check, entry gap
    `VSChartChromeDefaults.legendItemGap(VizContext.of(info))`); a pair that is not cancelled but has no graph sets the
    key entries to null, and a graph with no elements (an empty chart, not plotted) records an empty table; a failure
    logs a warning and sets them to null.
  - `ChartVSAssemblyInfo.resolveRichTitle` calls the new `content(...)` overload with `getKeyEntries()`.

- [ ] **Step 1: Write the failing tests:**
  - `ChartKeyTableTest` (Spring header, generated graphs as in Task 7):
    - `entriesFollowTheLegendItems`: colour field with values East, North, South, West, an alias West → "Westward" and
      South hidden one by one → labels East, North, Westward in legend order.
    - `multiMeasureColoursGiveMeasureNames`: two measures as series → their legend labels in order.
    - `mergedLineAndShapeGiveTheirSwatches`: colour + line on one field → swatch width at height 12 is 30; colour +
      shape → 12.
    - `multiStyleGivesOneRow`: a multi-style chart's two colour legends → entries of both, in `getKeyFrames()` order.
    - `authorHiddenLegendStillGivesEntries`: the colour legend hidden → same entries as shown.
    - `noKeyForSizeGradientOrOtherFieldLegends`: a size frame, a `LinearColorFrame`, a shape on another field → no
      entries from them.
    - `moreThanThirtyValuesAreCapped`: 34 values → 30 entries, total 34.
    - `aTriangleSwatchPointsUp`: a shape legend with a triangle → painting the swatch at height 24 into a
      `BufferedImage` leaves the top row's painted width smaller than the bottom row's.
    - `anImageShapeSwatchPaints`: an image shape frame → `paint` throws nothing, `width(12)` = 12.
  - `ChartRichTitleKeyHeightTest` (Spring header; a `ChartVSAssemblyInfo` with an active rich title holding a key):
    - `titleHeightIsEqualBeforeAndAfterTheRecord`: `getTitleHeight()` (or the resolved content height) equal with
      `KeyEntries.NONE`, 2 entries and 30 entries.
    - `recordSkipsTitlesWithoutKeyOrSeries`: no record (`getKeyEntries()` stays `NONE`, no legend built — assert with a
      graph whose `getKeyFrames` is spied) for a plain rich title.
    - `recordOncePerGraph`: two `record` calls with the same pair keep the same `ChartKeyTable` instance.
    - `noDataClearsTheKeyEntries`: a recorded table, then a pair with no graph and not cancelled → `NONE`.
  - `LegendKeySwatchSvgTest` (xml-formats): a colour item's `svg()` is non-null, contains `viewBox="0 0 12 12"` and
    one filled shape; a line item's has `viewBox="0 0 30 12"`.
- [ ] **Step 2: Run** the three classes; expected: FAIL.
- [ ] **Step 3: Implement** the interfaces above. `getVGraphPair` must not rebuild after the first record: covered by
  the height test (the content size the sandbox compares is the title height).
- [ ] **Step 4: Run** the three classes plus `-Dtest='ChartSeriesTableTest,ChartRichTitle*Test,RichTitleResolverSeriesTest,VSChartModelTitleLaneTest'`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: chart records the key entries from its legend`.

### Task 9: Browser draws the key

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/model/rich-title-model.ts`
- Modify: `web/projects/portal/src/app/vsobjects/objects/title/vs-rich-title.component.{ts,html,scss}`
- Test: `web/projects/portal/src/app/vsobjects/objects/title/vs-rich-title.component.spec.ts`

**Interfaces:**
- Consumes: the resolved key JSON (Task 3): run `kind: "key"`, `entries: {label, textX, swatchX, swatchTop,
  swatchWidth, swatchHeight, swatch?}[]`, `more?`, `moreX?`.
- Produces: `RichTitleRunModel.kind?: "symbol" | "badge" | "key"`, `entries?: RichTitleKeyEntryModel[]`, `more?:
  string`, `moreX?: number`; `export interface RichTitleKeyEntryModel`; component method
  `swatchUrl(svg: string): SafeUrl` (memoized per string, `DomSanitizer.bypassSecurityTrustUrl` on
  `"data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg)`; Angular's URL sanitizer rejects SVG data URLs, and an
  `<img>` never runs script).

- [ ] **Step 1: Write the failing tests:**
  - `keyDrawsAnImagePerEntry`: a model with a key of 2 entries → 2 `img.rich-title-key-swatch` whose `src` starts with
    `data:image/svg+xml`, at `left = run.x + swatchX`, `top = run.top + swatchTop`, `width = swatchWidth`.
  - `keyLabelsSitAtTheServerX`: label spans at `run.x + textX` with the run's font, colour and ascent variables.
  - `moreTextShows`: `more: "+3 more"` → a span with that text at `run.x + moreX`.
  - `keyIsAriaHidden`: the key's elements are inside an `aria-hidden="true"` element.
  - `labelsAreTextNotMarkup`: label `<b>&amp;"` renders as that literal text (no `b` element).
  - `entryWithoutSwatchDrawsLabelOnly`: no `swatch` → no `img`, label present.
- [ ] **Step 2: Run** `npx ng test portal --include="**/vs-rich-title.component.spec.ts" --watch=false`; expected: FAIL.
- [ ] **Step 3: Implement** `@case ("key")`: an `aria-hidden` wrapper at the run's box, one `img` per entry with a
  swatch, one label span per entry (same font variables as `rich-title-run`), then the more span.
- [ ] **Step 4: Run** the spec plus `--include="**/rich-title*.spec.ts"`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: browser draws the key`.

### Task 10: Dialog: + Key, run pane, preview, offer

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts`, `rich-title-draft-ops.ts`,
  `rich-title-dialog.component.{ts,html}`, `rich-title-run-pane.component.{ts,html}`
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDrafts.java`, `RichTitleDialogService.java`,
  `RichTitlePreviewModel.java`
- Modify: the five catalogs (`+ Key`, `This title already has a key.`, `This chart has no colour legend, so the key is empty.`)
- Test: `rich-title-draft-ops.spec.ts`, `rich-title-dialog.component.spec.ts`, `rich-title-run-pane.component.spec.ts`;
  `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleKeyDraftTest.java`

**Interfaces:**
- Consumes: `KeyRun` (Task 1), `ChartKeyTable.of` (Task 8), speech overload (Task 6).
- Produces:
  - `RichTitleRunType = "text" | "symbol" | "badge" | "key"`; draft run `type: "key"` carries `id`, `font`,
    `foreground`, `breakBefore` only.
  - `export function addKey(draft: RichTitleDraft, after: {cell, run} | {row: number} | null): RichTitleRunDraft | null`:
    null `after` → a new bottom row (if under the row cap) with one cell at column 0 spanning every column; `{row}` →
    `rowTargetColumn` as `addRun`; `{cell, run}` → after that run. Returns null when the title has a key, the target
    cell is at 12 runs, or no row can be added.
  - `export function hasKey(draft: RichTitleDraft): boolean`.
  - Dialog: `canAddKey` (no key yet and `addKey` would succeed), `addKey()`, tooltip `This title already has a key.`
    when disabled by the one-key cap.
  - `RichTitlePreviewModel.keyEmpty` (boolean, JSON `keyEmpty`): the title has a key and the fresh entries are empty.
  - `RichTitleDialogService.preview0`: builds `ChartKeyTable.of(graph, gap)` from the same pair as the series table when
    the draft has a key, sets it on the copy before `resolveRichTitle`, passes it to the spoken sentence; the legend
    offer (`isLegendOffer`) is also true when the title has a key and the colour legend is shown.

- [ ] **Step 1: Write the failing tests:**
  - draft ops: `addKeyWithNothingSelectedAddsASpanningBottomRow` (3 columns → new last row, cell col 0 colSpan 3, one
    key run); `addKeyInARowTakesTheFirstEmptyColumn`; `addKeyAfterARun`; `oneKeyPerTitle` (second `addKey` → null);
    `keyCountsTowardTheCellCap` (cell with 11 runs takes a key, then is full). Convert to plain needs no change: the
    plain value leaves the key out (Task 6).
  - dialog: `keyButtonDisabledWithTooltipWhenTitleHasKey`; `keyButtonEnabledWithNothingSelected`.
  - run pane: `keyShowsFontColourAndPlacementOnly` (no value, format, driver, highlight, Hide when missing, Shrink when
    narrow, Space before fields; colour field offers no series); `keyEmptyNoteShows` (preview `keyEmpty` true → the
    note text).
  - `RichTitleKeyDraftTest`: `keyRoundTripsThroughTheDraft` (`toRichTitle(fromRichTitle(t))` keeps the key's id, font,
    fg, breakBefore); `seriesForegroundIsDropped`; `legendOfferWithKey` (`isLegendOffer` true for a key title with the
    colour legend shown, false when it is hidden).
- [ ] **Step 2: Run** the specs (`--include` each) and `-Dtest=RichTitleKeyDraftTest`; expected: FAIL.
- [ ] **Step 3: Implement** the interfaces above and the catalog keys (fr `+ Légende` / `Ce titre a déjà une légende.` /
  `Ce graphique n'a pas de légende de couleur, la légende est donc vide.`; ja `+ 凡例` / `このタイトルには既に凡例があります。` /
  `このグラフには色の凡例がないため、凡例は空です。`; zh `+ 图例` / `此标题已有图例。` / `此图表没有颜色图例，因此图例为空。`).
- [ ] **Step 4: Run** the specs, `npx ng run portal:test-tl --include="**/rich-title-run-pane.component.tl.spec.ts"`,
  and `-Dtest='RichTitleKeyDraftTest,RichTitleDialog*Test,RichTitleDrafts*Test'`; expected: PASS.
- [ ] **Step 5: Commit** `Feature #84494: dialog adds and edits the key`.

### Task 11: Regression sweep

**Files:** none changed unless a test fails (then fix in the owning task's files and say so).

- [ ] **Step 1: Run the plain-title byte checks and rich-title sets:** `./mvnw -o test -pl core
  -Dtest='TitleInfoTest,VisibleDesignValueRoundTripTest,TitleLaneHeightRowTest,VSChartModelTitleLaneTest,ChartAutoTitleTest,ExporterDarkOptOutTest,CardTintExportTest,RichTitle*Test,ChartRichTitle*Test,ChartSeriesTableTest,ChartKeyTableTest,LegendKeyFramesTest,GeneratedLegend*Test,LegendEntryCountTest,VSChartLegendsHideColorLegendsTest,ComposerObjectServiceTest'`;
  expected: 0 failures.
- [ ] **Step 2: Run** `./mvnw -o test -pl core,utils/inetsoft-xml-formats -Dtest='RichTitleOfficeExportTest,LegendKeySwatchSvgTest' -Dsurefire.failIfNoSpecifiedTests=false`; expected: PASS.
- [ ] **Step 3: Run** the full portal suite `CI=true npx ng test portal` (expected: only the known Windows-only
  `file-format-pane.component.source.spec.ts` CRLF failure) and `npx eslint` on the changed TS files (clean).
- [ ] **Step 4: Commit** only if a fix was needed: `Feature #84494: regression fixes`.
