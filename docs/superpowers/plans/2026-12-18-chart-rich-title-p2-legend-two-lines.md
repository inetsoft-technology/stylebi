# Rich title legend run on two lines: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** "Wrap, up to 2 lines" on a rich-title cell whose runs are all legends gives each legend two fixed lines,
fill-first, with "+N more" ending line 2, while the title height never depends on the entries.

**Architecture:** The two lines live inside the legend's one segment (`KeyLayout` gets a line count). Layout gives a
two-line legend twice the line height at its unchanged stand-in width, so every height decision stays data-free.
Resolved entries carry a label top, the painter and the browser draw per line, and the dialog offers Wrap on
legend-only cells, explains the stand-in in the Hide when narrow tooltip, and names the needed height in the
too-tall note.

**Tech Stack:** Java 21 (core, JUnit 5), Angular 21 + Vitest (portal).

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-18-chart-rich-title-p2-legend-two-lines-design.md` (read it whole;
it amends `2026-12-17-chart-rich-title-p2-legend-key-design.md`).

## Global Constraints

- Worktree `E:/StyleBI/git-worktree/rt-f-84613`, branch `feature-84613`. Always `git -C <wt>`; never `git stash`;
  never push. Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Package `inetsoft.uql.viewsheet.internal.richtitle` takes no chart classes.
- A title without Wrap on a legend-only cell keeps its XML, model JSON, export output and layout byte for byte.
- No new XML: Wrap is `TitleCell.getMaxLines() == 2`.
- Code comments: one short clause, no issue, design or ticket references. No comments in Angular `.html` files.
- Core tests: `./mvnw -o -q test -pl core -Dtest=<Class1>,<Class2>` from the worktree (comma, never `+`); run each
  changed test class alone too. `Tests run: 0` is a failure.
- Portal tests from `<wt>/web`: `CI=true npx ng test portal --include="<glob>"`; strip ANSI and read
  `Test Files|Tests`. Never run the TL suite.
- Fake measurer numbers used below (`FakeTextMeasurer`, `Dialog` 12 pt, `F12`): a character is 6 px wide, a line
  16 px tall, ascent 12, cap height 8.4; a square swatch is 9 x 9, its label gap 4, the entry gap 12. So an
  entry is 13 + 6 x label length: "Alpha" 43, "Beta" 37, "Gamma" 43, "Delta" 43, "+N more" 42.
- Never change, delete or weaken an assertion in a test this plan names, or in an existing test. If one looks wrong,
  stop and report it with evidence; the controller rules and records the ruling.
- Shared files with sibling branches (`feature-84611`, `feature-84623`): before editing `RichTitleLayout.java`,
  `rich-title-cell-pane.component.ts`, `RichTitleDialogService.java`, `RichTitlePreviewModel.java`,
  `RichTitleDialogServiceTest.java`, `rich-title-dialog.component.ts`, `rich-title-draft.ts` or `srinter.properties`,
  read `git -C <wt> diff origin/epic-74519...feature-<id> -- <path>` and don't add a second version of anything there.
- Strings with quote marks in TypeScript follow `rich-title-checks.ts:292`: a double-quoted `"_#(js:...)"` with `\"`
  inside; the catalog key and value hold plain `"`.
- Exact user-facing strings (copy verbatim):
  - S1, Wrap tooltip on a legend-only cell: `The legend takes two lines: entries that don't fit line 1 go to line 2, and "+N more" ends line 2. The row is always two lines tall. A fixed-height row too short for two lines keeps one.`
  - S2, Wrap disabled reason (replaces `Only cells in a Fill column wrap.`): `Only a cell in a Fill column, or one that holds only a legend, wraps.`
  - S3, Hide when narrow tooltip when the title has a legend run: `Drops this cell when the title is too narrow for all its columns. The last such cell goes first. A legend counts as about eight characters wide in this check, so it shows "+N more" before any cell drops.`
  - S4, catalog key `richTitle.tooTallLegend`: `The title is taller than its set height ({0} px): with its legend on two lines it needs {1} px. Rows below it are cut off.`

## Review Focus

- A two-line legend whose first entry alone is wider than its room: line 1 is the first entry cut with "…", line 2
  "+N more" alone (it may clip); nothing throws and the height stays two lines (Task 1, `floorCutsTheFirstLabel`).
- The entries change under a fixed layout (filter to 1, to 0, 30 recorded of 40): the row height is equal in each
  case, an empty legend still two lines tall (Task 2, `twoLinesTallWhateverTheEntries`).
- A centre- or end-aligned column where line 2 is wider than line 1 ("+N more" longer than the line-1 entries):
  line 1 moves inside the legend's box, not line 2 alone (Task 1, `linesAlignInsideTheBox`).
- A legend-only Wrap cell with a box and padding in a fixed-height row: the fit check counts the padding; the
  hugging box covers both lines (Task 2, `fixedRowCountsThePadding`, `huggingBoxCoversBothLines`).
- A legend-only cell with two legend runs (load or script only): both take two lines side by side, no exception
  (Task 2, `twoLegendsInOneCellBothTakeTwoLines`).

---

### Task 1: `KeyLayout` on two lines, and the resolved entry and run fields

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/KeyLayout.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/ResolvedKeyEntry.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/ResolvedRun.java`
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleKeyLayoutTest.java`,
  `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/ResolvedRunJsonTest.java`

**Interfaces:**
- Produces (KeyLayout, package-private):
  - `static KeyLayout of(RunContent key, TextMeasurer m, int lines)`; `of(key, m)` = `of(key, m, 1)`. A two-line
    layout starts in its natural state: every entry on line 1, line 2 blank, or only "+N more" past the 30 cap.
  - `int lines()`; `int lineHeight()` (the existing `lineH`).
  - `KeyLayout narrower()`: a copy that is strictly narrower, or null. One line: today's `RichTitleLayout.narrower`
    logic moved here (give way until narrower). Two lines: `fill(width() - 1)` on a copy, null if not narrower.
  - `void fill(int room)`: two lines only, fill-first (algorithm below).
  - `List<ResolvedKeyEntry> entries(TitleColumn.Align align)`, `int moreX(TitleColumn.Align align)`,
    `int moreTop()` (0, or `lineHeight()` when two lines). The no-argument `entries()` and `moreX()` stay as
    `START` for one line.
  - `width()`, `moreText()`, `cut(int room)`, `standIn()`, `shown()`, `copy()` keep their meaning; on two lines
    `width()` is the wider line, `cut` cuts line 1's first label at the floor.
- Produces (ResolvedKeyEntry, public): a 8-argument constructor
  `ResolvedKeyEntry(String label, int textX, int swatchX, int swatchTop, int swatchWidth, int swatchHeight, int top, KeySwatch swatch)`;
  the existing 7-argument one passes `top` 0. `int getTop()` with `@JsonInclude(JsonInclude.Include.NON_DEFAULT)`.
  `swatchTop` includes the line's offset.
- Produces (ResolvedRun, public): `key(Font, Color, int x, int top, int width, int height, int ascent, List<ResolvedKeyEntry>, String more, int moreX, int moreTop, int lines)`;
  the existing `key(...)` passes 0 and 1. `Integer getMoreTop()` `@JsonInclude(NON_NULL)`, null unless there is a
  more text and `moreTop > 0`. `@JsonIgnore int getKeyLines()` (1 for non-key runs).

Fill-first (`fill(room)`, two lines; `n` recorded entries, `total` all):
```
a = n == 0 ? 0 : 1; while a < n and end(0, a + 1) <= room: a++          // line 1, at least one entry
if a == n and total == n: line 2 blank; shown = n; split = n; return
b = n                                                                    // line 2: entries a..b-1, then "+N more"
while b > a and lineTwo(a, b) > room: b--                                // lineTwo adds gap + more when total > b
split = a; shown = b                                                     // b == a: "+N more" alone, may overflow
```
`end(i, j)` is the width of entries i..j-1 with gaps between them; `lineTwo(a, b)` is `end(a, b)` plus, when
`total > b`, the gap (when `b > a`) and the "+N more" width. The floor (line 1 the first entry, line 2 "+N more")
is what `fill` gives for any room below it; `narrower()` returns null there.

Alignment: with width W = `width()`, each line starts at 0 (START), `(W - lineWidth) / 2` (CENTER) or
`W - lineWidth` (END). Line 2 entries have `top = lineHeight()` and `swatchTop = lineHeight() + ` the one-line
swatch top. "+N more" sits on line 2 after its last entry plus the gap, or at the line's start when alone.

- [ ] **Step 1: Write the failing tests** in `RichTitleKeyLayoutTest` (helper `layout2(KeyEntries)` =
  `KeyLayout.of(RunContent.key(F12, Color.BLACK, keys, MORE), M, 2)`; `GREEK4 = squares("Alpha", "Beta", "Gamma", "Delta")`):

```java
@Test void twoLinesStartWithEveryEntryOnLineOne() {
   KeyLayout k = layout2(GREEK4);
   assertEquals(2, k.lines());
   assertEquals(202, k.width());
   assertNull(k.moreText());
   assertTrue(k.entries(TitleColumn.Align.START).stream().allMatch(e -> e.getTop() == 0));
}
@Test void fillBreaksLikeTheLegend() {               // line 1 [Alpha, Beta] 92, line 2 [Gamma, Delta] 98
   KeyLayout k = layout2(GREEK4); k.fill(130);
   List<ResolvedKeyEntry> e = k.entries(TitleColumn.Align.START);
   assertEquals(List.of(0, 0, 16, 16), e.stream().map(ResolvedKeyEntry::getTop).toList());
   assertEquals(0, e.get(2).getSwatchX()); assertEquals(55, e.get(3).getSwatchX());
   assertEquals(19, e.get(2).getSwatchTop());
   assertEquals(98, k.width()); assertNull(k.moreText());
}
@Test void moreEndsLineTwo() {                       // room 97: line 2 [Gamma] + "+1 more" = 97
   KeyLayout k = layout2(GREEK4); k.fill(97);
   assertEquals("+1 more", k.moreText()); assertEquals(55, k.moreX(TitleColumn.Align.START));
   assertEquals(16, k.moreTop()); assertEquals(97, k.width());
}
@Test void lineTwoTakesWhatFitsAfterLineOneIsFull() { // room 91: [Alpha] / [Beta] + "+2 more"
   KeyLayout k = layout2(GREEK4); k.fill(91);
   List<ResolvedKeyEntry> e = k.entries(TitleColumn.Align.START);
   assertEquals(2, e.size()); assertEquals(16, e.get(1).getTop());
   assertEquals("+2 more", k.moreText()); assertEquals(49, k.moreX(TitleColumn.Align.START));
   assertEquals(91, k.width());
}
@Test void narrowerWalksFillFirst() {                // 202 -> 147 -> 98 -> 97 -> 92 -> 91 -> 43 -> null
   KeyLayout k = layout2(GREEK4); List<Integer> w = new ArrayList<>();
   for(KeyLayout n = k.narrower(); n != null; n = n.narrower()) { w.add(n.width()); k = n; }
   assertEquals(List.of(147, 98, 97, 92, 91, 43), w);
}
@Test void moreAloneOnLineTwoPastTheCap() {          // 2 recorded of 33, both fit line 1
   KeyLayout k = layout2(keys(33, entry("A"), entry("B")));
   assertEquals("+31 more", k.moreText()); assertEquals(0, k.moreX(TitleColumn.Align.START));
   assertEquals(16, k.moreTop());
}
@Test void floorCutsTheFirstLabel() {
   KeyLayout k = layout2(GREEK4); k.fill(10);
   assertEquals(43, k.width()); assertEquals("+3 more", k.moreText());
   k.cut(30);
   assertEquals("A\u2026", k.entries(TitleColumn.Align.START).get(0).getLabel());
   assertEquals(42, k.width());                       // "+3 more" is now the wider line
}
@Test void linesAlignInsideTheBox() {                // room 130: line 1 92, line 2 98, box 98
   KeyLayout k = layout2(GREEK4); k.fill(130);
   assertEquals(6, k.entries(TitleColumn.Align.END).get(0).getSwatchX());
   assertEquals(3, k.entries(TitleColumn.Align.CENTER).get(0).getSwatchX());
   assertEquals(0, k.entries(TitleColumn.Align.END).get(2).getSwatchX());
}
@Test void entriesGiveWayOnLineTwoOnly() {           // GREEK4 + Epsilon (55) + Zeta (37), fill(150)
   // line 1 [Alpha, Beta, Gamma] 147; line 2 Delta, "+2 more" at x 55 (Delta, Epsilon, "+1 more" = 164 > 150)
}
@Test void pastTheCapFillsBothLines() {              // 35 total, 30 recorded one-char labels (19 px each), fill(600)
   // line 1: 19 entries (577); line 2: 11 entries (329), then "+5 more"
}
@Test void oneLineIsUnchanged() {                    // today's numbers, lines() 1, every top 0
   KeyLayout k = layout(GREEK4);
   assertEquals(1, k.lines()); assertEquals(0, k.moreTop());
   assertEquals(146, k.narrower().narrower().width());
}
```

  In `ResolvedRunJsonTest`:

```java
@Test void oneLineKeyJsonHasNoTops() {   // entries without "top", run without "moreTop"
   JsonNode run = mapper.valueToTree(ResolvedRun.key(F10, Color.BLACK, 0, 0, 60, 14, 10,
      List.of(new ResolvedKeyEntry("Net", 13, 0, 3, 9, 9, swatch)), "+1 more", 30));
   assertFalse(run.has("moreTop")); assertFalse(run.get("entries").get(0).has("top"));
}
@Test void twoLineKeyJsonCarriesLineTwoTops() {
   ResolvedKeyEntry two = new ResolvedKeyEntry("B", 13, 0, 19, 9, 9, 16, swatch);
   JsonNode run = mapper.valueToTree(ResolvedRun.key(F10, Color.BLACK, 0, 0, 60, 32, 10,
      List.of(two), "+1 more", 55, 16, 2));
   assertEquals(16, run.get("moreTop").asInt());
   assertEquals(16, run.get("entries").get(0).get("top").asInt());
}
```

- [ ] **Step 2: Run them to see them fail**
  `./mvnw -o -q test -pl core -Dtest=RichTitleKeyLayoutTest,ResolvedRunJsonTest` → compile errors for `of(..., 2)`,
  `lines()`, `fill`, `narrower`, the 8-argument constructor, `key(..., 2)`.

- [ ] **Step 3: Implement** the interfaces above. Add `lines` and `split` fields (copied by `copy()`); one-line
  behaviour unchanged. `RichTitleLayout.narrower(KeyLayout)` becomes `key.narrower()` (its loop moves into
  `KeyLayout`).

- [ ] **Step 4: Run** `./mvnw -o -q test -pl core -Dtest=RichTitleKeyLayoutTest,ResolvedRunJsonTest,RichTitleKeyFitTest,RichTitleLayoutTest`
  → all pass (the last two prove one line unchanged).

- [ ] **Step 5: Commit** `Feature #84613, the legend run's layout on two lines (fill-first, "+N more" ends line 2)`.

### Task 2: `RichTitleLayout` gives a legend-only Wrap cell two lines

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleLayout.java`
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleKeyFitTest.java` (new cases; the
  layout helpers live there)

**Interfaces:**
- Consumes: Task 1's `KeyLayout.of(rc, m, lines)`, `lines()`, `lineHeight()`, `narrower()`,
  `entries(align)`, `moreX(align)`, `moreTop()`, `ResolvedRun.key(..., moreTop, lines)`.
- Produces: `ResolvedRun.getKeyLines() == 2` for a legend drawn on two lines (Task 4 reads it).

Rules (spec §4.1-4.5):
- Two lines when `cell.getMaxLines() >= 2` and the cell has runs and every run is a `KeyRun` (the saved runs, not the
  content map), in any column. `measure` makes each such key with `KeyLayout.of(rc, m, 2)`, `seg.width = standIn()`,
  `seg.height = 2 * lineHeight()`; its ascent stays one line's.
- A legend-only Wrap cell skips `wrap(...)`. In its place, at the same point of `pass`, if
  `shift + item.t + item.b + content height > holds(rt, item)` (the baseline shift as `wrap` computes it; extract that
  computation into one helper both use), every key of the cell goes back to one line (`KeyLayout.of(rc, m, 1)`
  state, one line height) and the line and item update.
- `widenKeys` is unchanged (a two-line key's natural width is its all-on-line-1 width); `fitKeys` uses
  `key.narrower()`.
- `Seg.resolve(int x, int lineAscent, TitleColumn.Align align)`; `resolve(item, align, dark)` passes its align. A key
  resolves with `key.entries(align)`, `key.moreX(align)`, `key.moreTop()`, `key.lines()`.

- [ ] **Step 1: Write the failing tests** (a title builder `wrapLegend(Align, int rowHeight, KeyEntries...)`: one FILL
  or AUTO column as the test says, one BASELINE row of the given height (0 = auto), one cell with `maxLines` 2 and
  one `KeyRun` per entries argument, `F12`, `MORE`):

```java
@Test void legendOnlyWrapCellIsTwoLinesTall()        // FILL START, lane 150: line 1 [Alpha, Beta, Gamma] swatch x 0/55/104,
                                                     //   line 2 [Delta] swatch x 0, label top 16; no more; run height 32.
                                                     //   maxLines 1: Alpha, Beta, "+2 more" (146), height 16
@Test void fillFirstAtLane100()                      // line 1 [Alpha, Beta] (92), line 2 [Gamma, Delta] (98)
@Test void twoLinesTallWhateverTheEntries()          // lanes 60..600 step 10 x entries NONE, 1, 2, 4, 30-of-40:
                                                     //   content height 32 every time = the maxLines-1 title's + 16
@Test void wrapOffKeepsOneLine()                     // maxLines 1: height 16, today's give-way ("+N more" on one line)
@Test void mixedWrapCellKeepsTheLegendOnOneLine()    // text + key, symbol + key, badge + key, Fill, lanes 60..400:
                                                     //   every key run getKeyLines() 1, all its entries on one line
@Test void wrapsInAnAutoColumnToo()                  // AUTO END and AUTO START, lane 150: the lane-150 split, column width 147
@Test void baselineRowAlignsLineOne()                // lane 400, FILL text "Revenue" in F20 + AUTO legend-only Wrap F12,
                                                     //   BASELINE row: legend line-1 baseline = text baseline (shift 8);
                                                     //   row height 40 (shift + 32)
@Test void endColumnBreaksBeforeTheTitleIsCut()      // FILL START "Revenue" + AUTO END legend-only Wrap, lane 250:
                                                     //   [Alpha, Beta, Gamma] / [Delta] with Delta at x 104 in the 147 column,
                                                     //   "Revenue" uncut, no more; maxLines 1: Alpha, Beta, "+2 more"
@Test void theTitleIsCutOnlyAtTheLegendsFloor()      // same title, lanes 40..260: whenever "Revenue" is cut or dropped,
                                                     //   the key shows its floor: one entry on line 1, only "+3 more" on
                                                     //   line 2; premise: some lane below 101 cuts it, none at 101+
@Test void firstLabelTooLongForLineOne()             // ["North America", "EU", "UK", "JP"], lane 90 (owner P1):
                                                     //   line 1 "North Ameri…" (85), line 2 "EU" then "+2 more"
@Test void aLaterEntryWiderThanALineGivesWay()       // ["EU", "North America", "UK"], lane 90: line 1 "EU", line 2 "+2 more"
@Test void lineTwosFloorClips()                      // GREEK4, lane 40: line 1 "Alp…", line 2 "+3 more"; height 32
@Test void pastTheCapAtLane600()                     // 35 total, 30 recorded: 19 / 11 + "+5 more"
@Test void fixedRowTooShortKeepsOneLine()            // row height 20: one line, run height 16; 32: two lines; a span over
                                                     //   fixed rows 14 + 14 (+ the 4 gap): two lines
@Test void fixedRowCountsThePadding()                // box padding 3/8/3/8, row height 32: one line; row height 38: two lines
@Test void paddingKeepsTheSplit()                    // padding 3/8/3/8, lane 166: the lane-150 split; content 38 for NONE, 4, 30
@Test void huggingBoxCoversBothLines()               // box padding 3/8/3/8, fill false, entries fit line 1: box height 38
@Test void hideWhenNarrowDropsAtTheSameWidth()       // A: a lone legend-only Wrap + Hide when narrow cell in FILL: shown at
                                                     //   lane 61, dropped at 60, as with maxLines 1. B: the file's hideRow-style
                                                     //   title with the key cell at maxLines 2: for lanes 150..450, lead 0 and 40,
                                                     //   the drops equal maxLines 1's; the height equal for NONE, 2, 30
@Test void lineTwoFollowsTheColumnAlign()            // FILL, lane 150, first swatch x in the cell (line x + run x + swatch x):
                                                     //   START 0/0, CENTER 1/53, END 3/107
@Test void twoLegendsInOneCellBothTakeTwoLines()     // two KeyRuns in the cell: both runs height 32
@Test void aLeadRowKeepsTwoLines()                   // RichTitleLayout.layout(t, c, w, M, false, 40, 20), legend in row 0,
                                                     //   lanes 150..450: getContentHeight() and getLead() equal for NONE,
                                                     //   2 and 30 entries
```

  Each assertion reads the `ResolvedRichTitle` (row heights, `ResolvedRun.getHeight()`, `getKeyLines()`, entry tops
  and x, `getMore()`, cell count, `getBoxHeight()`).

- [ ] **Step 2: Run** `./mvnw -o -q test -pl core -Dtest=RichTitleKeyFitTest` → the new cases fail.

- [ ] **Step 3: Implement** the rules above in `RichTitleLayout`.

- [ ] **Step 4: Run** `./mvnw -o -q test -pl core -Dtest=RichTitleKeyFitTest,RichTitleLayoutTest,RichTitleKeyLayoutTest,RichTitleLeadTest,ResolvedRunJsonTest,RichTitleWrapTest,RichTitleFitTest,RichTitleHideTest,RichTitleShortenedTest`
  → all pass with no existing assertion edited; then `RichTitleKeyFitTest` alone.

- [ ] **Step 5: Commit** `Feature #84613, a legend-only Wrap cell gives its legend two fixed lines`.

### Task 3: The painter draws each line on its own baseline

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitlePainter.java` (`drawKey`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitlePainterTest.java`

**Interfaces:** Consumes `ResolvedKeyEntry.getTop()`, `ResolvedRun.getMoreTop()` (null = 0).

- [ ] **Step 1: Write the failing test** `twoLineKeyDrawsLineTwoBelowLineOne`: a legend-only Wrap cell whose entries
  break onto line 2 with "+N more" (use the file's `keyTitle` style with `maxLines` 2 and a width that forces the
  break). For each entry assert ink in an 8 px box at `(run.x + textX, offsetY + line top + run top + entry top)`,
  one line tall; ink at the "+N more" x on line 2's band; no ink on line 1's band at the "+N more" x.
  `keySwatchesPaintAtTheirBoxes`' logged y for a line-2 swatch equals the box's `swatchTop` (already line-offset).
- [ ] **Step 2: Run** `./mvnw -o -q test -pl core -Dtest=RichTitlePainterTest` → the new test fails (line 2 drawn on
  line 1's baseline).
- [ ] **Step 3: Implement**: each label's baseline is `top + entry.getTop() + run.getAscent()`; "+N more"'s is
  `top + (moreTop == null ? 0 : moreTop) + run.getAscent()`.
- [ ] **Step 4: Run** `RichTitlePainterTest` → pass.
- [ ] **Step 5: Commit** `Feature #84613, exports draw the legend's second line`.

### Task 4: Height check and the dialog's needed height (server)

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDialogService.java` (`preview0`, new
  `keyTwoLines`)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitlePreviewModel.java`
- Test: `core/src/test/java/inetsoft/report/composition/graph/ChartRichTitleKeyHeightTest.java`,
  `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleDialogServiceTest.java`

**Interfaces:**
- Consumes: `ResolvedRun.getKeyLines()`.
- Produces: `RichTitlePreviewModel.getNeedHeight()/setNeedHeight(int)`: 0 unless the preview is too tall and holds a
  two-line legend, then content height + insets top + bottom. `static boolean keyTwoLines(ResolvedRichTitle)` in
  `RichTitleDialogService` (true if any key run has `getKeyLines() == 2`). Task 6 reads `needHeight` as JSON.
  `static boolean keyCut(ResolvedRichTitle resolved, int room)` (owner P2): true if any key run's last line that
  shows an entry or "+N more" ends below `room` (the line's bottom = cell y + line top + run top + one key line
  height x the shown line count; a two-line key whose line 2 is blank counts one line). `preview0` passes
  `room = titleHeightValue - insets.top - insets.bottom` and sets the offer only when
  `!(userHeight && keyCut(resolved, room))`, in addition to today's rule.

- [ ] **Step 1: Write the failing tests**
  - `ChartRichTitleKeyHeightTest.twoLineTitleHeightIsEqualBeforeAndAfterTheRecord`: the existing test's flow with
    the key's cell at `maxLines` 2; heights equal before the record and after records of 2 and 30 entries, at
    120/300/600/2000; the height is greater than the same title's with `maxLines` 1.
  - `RichTitleDialogServiceTest.aTwoLineLegendNamesTheNeededHeight`: a draft with a legend-only cell, `wrap` true,
    set height 10 → `isTooTall()`, and `getNeedHeight()` equals `model.getTitle().getContentHeight()` plus the
    chart's `getRichTitleInsets()` top and bottom, and is greater than the same preview's content height with
    `wrap` false.
    `aOneLineLegendKeepsTheOldNote`: same with `wrap` false → too tall, `getNeedHeight()` 0.
    `keyTwoLinesReadsTheResolvedRuns`: `keyTwoLines` true for a two-line key run, false for a one-line one, for
    none, and for a two-line legend cell dropped by Hide when narrow.
    `keyWholeOnTwoLines`: `keyWhole` true for a two-line legend showing every entry, false with "+N more" on line 2.
    `keyCutFollowsTheShownLines` (layouts with `FakeTextMeasurer`, F12, a text row 16 + gap 4 above the legend row):
    a two-line legend with entries on both lines is cut at room 51 and not at 52; with line 2 blank it is not cut at
    room 36; a one-line legend is cut at room 35 and not at 36.
    `aCutLegendMakesNoOffer`: a preview whose colour legend is shown and whose title is a text row plus a legend-only
    Wrap row with every entry: `legendOffer` true without a set height and false with a set height of 10.
    `anExportLaysOutTheSameTwoLines` (`ChartRichTitleKeyHeightTest`): with 4 recorded entries,
    `resolveRichTitle(300, false, true)` and `resolveRichTitle(300, false, false)` give the same key entries, x, tops,
    more text and more x.
  - `ChartRichTitleKeyHeightTest.twoLineTitleHeightIsEqualBeforeAndAfterTheRecord` also checks
    `getMaxModeTitleHeight()` (with a max size set) before and after the records, and that each height equals the
    `maxLines` 1 title's plus one legend line.
- [ ] **Step 2: Run** `./mvnw -o -q test -pl core -Dtest=ChartRichTitleKeyHeightTest,RichTitleDialogServiceTest` →
  fail.
- [ ] **Step 3: Implement**: in `preview0`, `int need = resolved.getContentHeight() + insets.top + insets.bottom`;
  `setTooTall(userHeight && need > titleHeight)`; `setNeedHeight(tooTall && keyTwoLines(resolved) ? need : 0)`;
  the offer also needs `!(userHeight && keyCut(resolved, titleHeight - insets.top - insets.bottom))`.
- [ ] **Step 4: Run** both classes, then each alone → pass.
- [ ] **Step 5: Commit** `Feature #84613, the preview names the height a two-line legend needs`.

### Task 5: The browser draws the legend's second line

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/model/rich-title-model.ts` (`RichTitleKeyEntryModel.top?: number`,
  `RichTitleRunModel.moreTop?: number`)
- Modify: `web/projects/portal/src/app/vsobjects/objects/title/vs-rich-title.component.html` (`@case ("key")`)
- Test: `web/projects/portal/src/app/vsobjects/objects/title/vs-rich-title.component.spec.ts` (`VSRichTitle key`)

- [ ] **Step 1: Write the failing tests** in `describe("VSRichTitle key")`:
  - `lineTwoLabelsSitAtTheirTop`: entries `entry("North", 14, 0)` and `{ ...entry("South", 14, 0), top: 16, swatchTop: 19 }`
    → the South label's `style.top` is `"18px"` (run top 2 + 16), its swatch's `"21px"`; North's label `"2px"`.
  - `moreSitsOnLineTwo`: `{ more: "+3 more", moreX: 40, moreTop: 16 }` → `.rich-title-key-more` top `"18px"`.
  - The existing `keyLabelsSitAtTheServerX` and `moreTextShows` stay unchanged (no `top`, no `moreTop` → `"2px"`).
- [ ] **Step 2: Run** `CI=true npx ng test portal --include="**/vsobjects/objects/title/*.spec.ts"` → the two new
  cases fail.
- [ ] **Step 3: Implement**: label top `run.top + (entry.top ?? 0)`; more top `run.top + (run.moreTop ?? 0)`;
  swatch top unchanged (`run.top + entry.swatchTop`, already line-offset). The spans keep
  `[style.height.px]="run.height"`: the baseline comes from the ascent and the span draws no box.
- [ ] **Step 4: Run** the same command → 3 files pass.
- [ ] **Step 5: Commit** `Feature #84613, the viewer draws the legend's second line`.

### Task 6: The dialog: Wrap on a legend-only cell, the two tooltips, the too-tall note, catalogs

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-cell-pane.component.ts` and `.html`
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-dialog.component.ts` (`tooTallNote`)
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts`
  (`RichTitlePreviewModel.needHeight?: number`)
- Modify: `core/src/main/resources/inetsoft/util/srinter.properties` and
  `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties`
- Test: `rich-title-cell-pane.component.spec.ts`, `rich-title-dialog.component.spec.ts`

**Interfaces:**
- Consumes: Task 4's `needHeight` (absent or 0 = today's note).
- Produces (cell pane): `get legendOnly(): boolean` (runs non-empty, every `type === "key"`), `get canWrap()` =
  `spansFillColumn(...) || legendOnly`, `get wrapHintText(): string` (S1 when `legendOnly`, else today's
  `wrapHint`), `wrapTitle` = S2, `get hideHint(): string` (S3 when any run in `draft.cells` has `type === "key"`,
  else today's text).

- [ ] **Step 1: Write the failing tests**
  - cell pane: `wrapIsOfferedOnALegendOnlyCellOutsideFill` (AUTO column, one key run → checkbox enabled, title S1);
    `aMixedCellOutsideFillStillCannotWrap` (key + text, AUTO → disabled, reason S2);
    `aTextCellInFillKeepsTodaysHint`; `hideHintNamesTheLegendWhenTheTitleHasOne` (S3 on a text cell's checkbox and
    label when another cell holds a key; the rendered `title` ends with `before any cell drops.`);
    `hideHintIsUnchangedWithoutALegend`; `hideHintFollowsTheDraft` (push a key run into another cell, detect
    changes → S3; remove it → today's text); `aLegendOnlyCellTurnedMixedDisablesWrapAndKeepsIt` (AUTO column,
    `wrap` true, push a text run → disabled with S2, `cell.wrap` still true; remove it → enabled again). Update the three existing
    expectations of `Only cells in a Fill column wrap.` (spec lines 261, 262, 284) to S2.
  - dialog: `aTwoLineLegendNoteNamesTheNeededHeight`: `previewModel(1, { tooTall: true, needHeight: 73 })` →
    `Tool.formatCatalogString` called with `("_#(js:richTitle.tooTallLegend)", [60, 73])`;
    `withoutNeedHeightTheNoteIsUnchanged` (today's call with `[60]`).
- [ ] **Step 2: Run** `CI=true npx ng test portal --include="**/vsobjects/dialog/rich-title/*.spec.ts"` → new cases
  fail.
- [ ] **Step 3: Implement** the getters; in the cell pane html bind `[attr.title]="hideHint"` on the Hide when narrow
  input and label and `wrapHintText` in place of `wrapHint`; `tooTallNote` uses `richTitle.tooTallLegend` with
  `[setHeight, needHeight]` when `needHeight > 0`. Catalogs: add S1, S3 and `richTitle.tooTallLegend` (S4) to all
  five, replace the `Only\ cells\ in\ a\ Fill\ column\ wrap.` entry with S2 in all five (key and value; the old
  string has no other user, check with grep first). Keys of literal strings escape spaces as `\ `, as the
  neighbours do; translations in fr_FR, ja_JP, zh_CN as `\uXXXX` escapes; en_US the English text.
- [ ] **Step 4: Run** the rich-title include, then `--include="**/vsobjects/objects/title/*.spec.ts"` → pass. Grep
  each catalog for the four keys.
- [ ] **Step 5: Commit** `Feature #84613, the dialog offers Wrap on a legend-only cell and says how a legend counts`.

### Task 7: Whole-suite check

- [ ] Run the legend run's classes plus the changed ones:
  `./mvnw -o -q test -pl core -Dtest=ChartKeyTableTest,RichTitleKeyLayoutTest,RichTitleDialogServiceTest,RichTitleKeyDraftTest,LegendKeyFramesTest,RichTitlePainterTest,RichTitleKeyFitTest,RichTitleResolverKeyTest,ChartRichTitleKeyHeightTest,RichTitleLayoutTest,ResolvedRunJsonTest,RichTitleLeadTest`
  → all pass. Then `-Dtest='RichTitle*Test'` → only failures that also fail on `c6392ad1b7`.
- [ ] Portal: both includes above → pass.
- [ ] The test diff against `origin/epic-74519` changes no existing assertion (or each change has a recorded ruling).

### After the build: live checks (controller, private server 18395)

The list in the spec's §7, which includes the checks kept from the blind plan check (round notes, "Reconcile").
