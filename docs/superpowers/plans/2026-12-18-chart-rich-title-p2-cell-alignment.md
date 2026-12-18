# Chart rich title: a cell's own alignment — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Each rich title cell gets an optional horizontal alignment (Start/Center/End) and vertical alignment
(Top/Center/Bottom), written only when set, laid out by the server and edited in the dialog's Cell pane.

**Architecture:** Two nullable fields on `TitleCell` (null = Auto = today's behaviour), two optional XML attributes,
and a few lines in `RichTitleLayout` (the cell's align wins over its column's; a cell with its own vAlign leaves the
row's baseline and is shifted in the height it spans). The browser and `RichTitlePainter` already draw at the server's
line positions, so they don't change. The dialog maps the fields through the server draft and shows two dropdowns.

**Tech Stack:** Java 21 (core, JUnit 5), Angular 21 + Vitest (portal).

**Spec:** `docs/superpowers/specs/lookfeel/2026-12-18-chart-rich-title-p2-cell-alignment-design.md`

## Global Constraints

- Worktree `E:/StyleBI/git-worktree/rt-f-84611`, branch `feature-84611`. Git only as `git -C <wt> ...`; never `git stash`.
  Commit messages from a file (`git commit -F`), first line `Feature #84611, L&F: <what>`, last line
  `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; no `>` blockquotes.
- A title whose cells set no alignment writes byte-identical XML and lays out exactly as today.
- No height decision reads alignment; alignment reads nothing from the plot (H1).
- Code comments: one short clause, no issue/design/ticket references. No comments in `.html` templates.
- Java style as the surrounding code: `if(` with no space, 3-space indent, existing license header on new files.
- New Java test classes run alone and must show `Tests run:` > 0. Core command, from the worktree (PowerShell):
  `.\mvnw.cmd -o test -pl core "-Dtest=<Classes>" *> $env:TEMP\rt84611-<name>.log; Select-String -Path $env:TEMP\rt84611-<name>.log -Pattern "Tests run:|BUILD|FAIL"`
  (classes comma-separated, never `+`). Don't pipe the build itself.
- Portal tests from `<wt>/web` (run `npm ci` first if `web/node_modules` is missing; never junction it):
  `$env:CI='true'; npx ng test portal --include="**/vsobjects/dialog/rich-title/*.spec.ts"`; strip ANSI and read
  `Test Files|Tests`. Never run the full TL suite.
- Catalog: new strings go into `core/src/main/resources/inetsoft/util/srinter.properties` and the four
  `community-examples/localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}.properties`; keys escape spaces as `\ `, non-ASCII as
  lower-case `\uXXXX`, in alphabetical position like their neighbours.
- **Named tests are fixed.** The checks this plan names come from the Review Focus and from the blind checklist
  `E:/Temp/rich-title-p2-followups-2026-12-18/verify-84611.md` (ids E*, C*, X*; it holds the exact grids and values).
  Never change, delete or weaken an assertion of a named test or of an existing test. If an expected value looks
  wrong, stop and report it with evidence (the computation, the code line); the controller rules and records it.
- Shared files with sibling branches (`RichTitleLayout.java`, `rich-title-cell-pane.component.ts`,
  `rich-title-draft.ts`, `srinter.properties`): before editing one, read
  `git -C <wt> diff origin/epic-74519...feature-84613 -- <path>` (and `feature-84623`, `feature-84612` for the draft and
  catalog); don't add a second version of a field or helper a sibling already added.

## Review Focus

1. A centred cell in a max-mode lead row: it centres within the shortened (lead) width — test in Task 2.
2. A spanning cell over an empty row (height 0, no gap): it centres on the visible height — test in Task 2.
3. A spanning cell whose content grows its last auto row: Center gives shift 0, not a negative or doubled shift —
   test in Task 2.
4. A draft JSON from an older dialog without `align`/`vAlign`: converts to Auto — test in Task 3.
5. The Cell pane on a cell whose column or row index is outside the draft's lists: the Auto labels fall back to
   Start / Baseline instead of throwing — test in Task 4.

---

### Task 1: Model and XML

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/TitleCell.java`
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitle.java` (`writeCell`, `parseCell`)
- Test: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleXmlTest.java`

**Interfaces:**
- Produces: `public enum TitleCell.VAlign { START, CENTER, END }`;
  `TitleColumn.Align TitleCell.getAlign()` / `void setAlign(TitleColumn.Align)` (null = Auto);
  `TitleCell.VAlign TitleCell.getVAlign()` / `void setVAlign(TitleCell.VAlign)` (null = Auto).
  XML on `<cell>`: ` align="start|center|end"` then ` vAlign="start|center|end"`, after `maxLines`, only when non-null.

- [ ] **Step 1: Write the failing tests** in `RichTitleXmlTest` (use its `write`, `parse`, `findCell`, `pattern`):
  - `cellAlignmentRoundTripsAndIsOmittedWhenUnset`: a cell with `setAlign(CENTER)` and `setVAlign(TitleCell.VAlign.END)`
    writes `<cell row="0" col="0" align="center" vAlign="end">`; `parse(write(t))` equals `t` and returns the same
    values; a cell with neither writes `<cell row="0" col="0">` exactly.
  - `cellAlignmentLoadsUnknownAndBaselineAsAuto`: `vAlign` of `"baseline"`, `"x"`, `""` → `getVAlign()` null;
    `align` of `"x"`, `""` → null; `"CENTER"` → `CENTER` for both.
  - `equalsAndHashCodeSeeCellAlignment`: `pattern("B")` with `findCell(t, 0, 1).setAlign(END)` is not equal to the
    base and has a different hash; same for `setVAlign(CENTER)`.
  - `cloneKeepsCellAlignment`: the clone of a cell with both set has both and equals the original.
  - `everyCellAlignmentCombinationRoundTrips` (E2): all 16 of {Auto, Start, Center, End} × {Auto, Start, Center, End}:
    `parse(write(t))` equals `t` and `write(parse(write(t)))` equals `write(t)`; also a cell outside the grid (row 5)
    with both set round-trips (X9).
  - `cellAlignmentParsesCaseInsensitivelyAndDropsUnknownValues` (E3, X6): `CENTER`, `Center`, `center` load equal;
    `left`, `middle`, `""` load as Auto and the rewritten XML has no `align`/`vAlign` on that cell.
  - `theTitleCacheResolvesAgainAfterAnAlignmentChange` (E5): `new ResolvedTitleCache().get(a, ...)` then `get(b, ...)`
    with `b` = a clone of `a` plus one cell's align CENTER: the supplier runs twice.
- [ ] **Step 2: Run** `RichTitleXmlTest` — expected: compile failure (no `setAlign` on `TitleCell`).
- [ ] **Step 3: Implement** the fields, accessors, `equals`/`hashCode` (add both to the existing lists), and in
  `RichTitle` write/parse with the existing `lower(...)` and `parseEnum(..., null)`; `parseEnum(TitleCell.VAlign.class,
  "baseline", null)` already yields null since `BASELINE` is not a constant. `clone` needs nothing (enums).
- [ ] **Step 4: Run** `RichTitleXmlTest,RichTitleKeyXmlTest` — expected: all pass, `Tests run` > 0.
- [ ] **Step 5: Commit** `TitleCell.java`, `RichTitle.java`, `RichTitleXmlTest.java` —
  `Feature #84611, L&F: a rich title cell keeps its own alignment in XML`.

### Task 2: Layout

**Files:**
- Modify: `core/src/main/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleLayout.java`
  (`layout` ~85, `pass` after the `item.y`/`item.height` loop ~236-240, `wrap` ~764-781, `layoutRows` ~827-899)
- Create: `core/src/test/java/inetsoft/uql/viewsheet/internal/richtitle/RichTitleCellAlignTest.java`
  (`@Tag("core")`, no Spring context, `FakeTextMeasurer`; copy the `col`/`row`/`cell`/`run`/`text`/`at` helpers of
  `RichTitleLayoutTest` and the `keys`/`squares`/`square` helpers of `RichTitleKeyLayoutTest`)

**Interfaces:**
- Consumes: Task 1's `TitleCell.getAlign()`, `TitleCell.getVAlign()`.
- Produces: nothing new outside the class.

Changes:
- `layout`: `align = item.cell.getAlign() != null ? item.cell.getAlign() : <column's align as today>`.
- A private `boolean ownV(Item item)` = `item.cell.getVAlign() != null`.
- `layoutRows`: skip `ownV` items when collecting `base[]`, when setting the Baseline shift, and in the final row
  Center/End loop. Row sizing is unchanged (an `ownV` item adds `0 + contentH`).
- `pass`, right after each item's `y`/`height` are set: for an `ownV` item, with `h` = the span's visible height
  (from `rowY[item.row]` to the bottom of the last spanned row whose height is above 0; equal to `item.height` unless
  the span ends in empty rows, X13), `shift` = 0 (START), `(h - item.contentH) / 2` (CENTER), `h - item.contentH`
  (END) — same integer arithmetic as the row rule, no clamp. `item.height` itself stays as today.
- `wrap`: for an `ownV` item the baseline `shift` is 0; the `other` loop also skips `ownV` cells.

Expected values below use `FakeTextMeasurer` (width = chars × size / 2, height = size + 4, ascent = size), fonts
F10/F20 = Dialog 10/20, `RichTitleLayout.layout(title, content, width, M)`.

- [ ] **Step 1: Write the failing tests** in `RichTitleCellAlignTest`:
  - `theCellAlignWinsOverItsColumn`: FILL START column, BASELINE row, "Revenue" F10, width 100: cell CENTER → line x 32,
    END → 65; column CENTER with cell START → 0.
  - `aSpanningCellUsesItsOwnAlign`: columns FILL START + AUTO END, rows ×2 BASELINE, (0,0) "Title" F10, (0,1) "Q3"
    F10, (1,0) colSpan 2 "AB" F10 CENTER, width 200 → (1,0) line x 95; unset → 0.
  - `eachLineAlignsOnItsOwn`: FILL START, width 100, cell END with "Revenue" then "Q3" (breakBefore) → lines x 65 and 90.
  - `aOneRowCellPlacesItselfInTheRow`: AUTO START ×2, one BASELINE row, (0,0) "Big" F20, (0,1) "s" F10: (0,1) top is
    10 when unset; START 0, CENTER 5, END 10; row height 24 in all four.
  - `anOwnVerticalCellLeavesTheBaseline`: same grid with (0,0) CENTER and (0,1) unset → (0,1) top 0, (0,0) top 0,
    row height 24.
  - `aSpanningCellCentresOverTheRowsItSpans`: columns FILL START + AUTO END, rows ×2 BASELINE, (0,0) "Title" F20,
    (1,0) "Sub" F10, (0,1) rowSpan 2 "AB" F10, width 200 → (0,1) line top 0 unset and START, 14 CENTER, 28 END; row
    heights `{24, 14}` in all four.
  - `aSpanningCellOverAnEmptyRowCentresOnWhatShows`: as above with three rows, row 1 empty, "Sub" at (2,0),
    (0,1) rowSpan 3 CENTER → top 14.
  - `aSpanningCellThatGrowsItsRowsIsNotShifted`: rows ×2 BASELINE, (0,0) "a", (1,0) "b" F10, (0,1) rowSpan 2 "AB"
    with a box padding (20, 0, 20, 0), CENTER → `getRowHeights()` equals the unset layout's and the line top equals
    the unset one (20).
  - `aFixedRowCentresLikeTheRowRule`: one fixed row of height 10, "s" F10: own CENTER in a BASELINE row gives the same
    line top as the row set to CENTER with the cell unset (−2).
  - `aCentredCellReCentresWhenANeighbourDrops`: columns FILL START + AUTO END, one row, (0,0) "Title" F10 CENTER,
    (0,1) hideWhenNarrow "Long badge text" F10, width 100 → (0,1) dropped, (0,0) width 100, line x 37.
  - `aCentredLegendCentresOnWhatItShowsAfterGivingWay`: FILL column, key cell CENTER with 6 entries in a width that
    forces "+N more" → the key run's `getMore()` is not null and the line x equals `(cell width − line width) / 2`.
  - `anOwnVerticalCellCanWrapInAFixedBaselineRow`: columns AUTO START + FILL START, one row fixed 30 BASELINE,
    (0,0) "Big" F20, (0,1) maxLines 2 "aaaa bbbb" F10, width 76 → unset: (0,1) has 1 line; CENTER: 2 lines, first top 1.
  - `aCentredCellInALeadRowCentresInTheShortenedWidth`: FILL START, one row, "Revenue" F10 CENTER,
    `layout(title, content, 100, M, false, 20, 100)` → line x 22.
  - `theTitleHeightIgnoresTheLegendEntriesWhenAligned`: (a) FILL START, rows ×2, (0,0) "Title" F20, (1,0) key CENTER;
    (b) FILL START + AUTO END, rows ×2, (0,0) "Title" F20, (1,0) "Sub" F10, (0,1) rowSpan 2 key with vAlign CENTER;
    for each, `getContentHeight()` is equal with 0, 2 and 30 entries at widths 200 and 300.
  - The blind checklist's layout checks, one test each (or a parameterized loop), with its grids and exact values:
    E8, E9, E10, E11, E12, E13, E14, E15, E16, E17, E18, E19, E20, E21, E22, E23, E24 (with C17), E25 (with C17), E26,
    E27, E28, E29, E30 (row heights, content height, every cell's y/height/line count and every line top equal across
    0/2/30 entries at 120/300/600/2000), X1, X2, X3, X4, X5, X10, X11, X12, X13 (own Center top 4, Bottom 8), X17,
    X19 with C15, C16, C5 (`ObjectMapper.valueToTree` field names equal with and without alignment), C12 (a fill box
    covers the whole cell under any own H/V), X22 (dark gives the same geometry). Grids it borrows from
    `RichTitleLayoutTest` (`kpiGrid`, `hugGrid`) are copied into the new class.
  - In `RichTitleWrapTest` (it owns `besideQ3`), new tests only: X14, X15, X16.
  - In `core/src/test/java/inetsoft/report/composition/graph/ChartRichTitleKeyHeightTest.java`, new test only: E31
    (`titleHeightIsEqualBeforeAndAfterTheRecord` repeated for a key cell with own H Center, and for a key cell with own
    V Center spanning two rows under a subtitle).
- [ ] **Step 2: Run** `RichTitleCellAlignTest` — expected: the aligned cases fail (column/row rule still applied).
- [ ] **Step 3: Implement** the changes listed above.
- [ ] **Step 4: Run** alone, then with the unchanged suites:
  `RichTitleCellAlignTest`, then `ChartRichTitleKeyHeightTest`, then
  `RichTitleCellAlignTest,RichTitleLayoutTest,RichTitleWrapTest,RichTitleFitTest,RichTitleLeadTest,RichTitleHideTest,RichTitleShortenedTest,RichTitleKeyLayoutTest,RichTitleKeyFitTest,RichTitlePainterTest,RichTitleFootnoteTest,ChartRichTitleKeyHeightTest`
  — expected: all pass.
- [ ] **Step 5: Commit** `RichTitleLayout.java`, `RichTitleCellAlignTest.java`, `RichTitleWrapTest.java`,
  `ChartRichTitleKeyHeightTest.java` —
  `Feature #84611, L&F: lay out a rich title cell by its own alignment`.

### Task 3: Server draft

**Files:**
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDraft.java` (`Cell`)
- Modify: `core/src/main/java/inetsoft/web/composer/vs/richtitle/RichTitleDrafts.java` (`fromCell`, `toCell`)
- Test: `core/src/test/java/inetsoft/web/composer/vs/richtitle/RichTitleDraftsTest.java`

**Interfaces:**
- Consumes: Task 1's accessors.
- Produces: JSON cell fields `"align"` and `"vAlign"`: enum names (`"START"|"CENTER"|"END"`) or `null` for Auto.
  `RichTitleDraft.Cell.getAlign()/setAlign(String)`, `getVAlign()/setVAlign(String)` with `@JsonProperty("vAlign")`
  on both, default null.

- [ ] **Step 1: Write the failing tests** in `RichTitleDraftsTest` (use its `MAPPER`):
  - `cellAlignmentRoundTripsThroughTheDraft`: a title with (0,0) align CENTER, vAlign END and (0,1) unset → JSON cell 0
    has `"align":"CENTER"`, `"vAlign":"END"`, cell 1 has both `null`; `toRichTitle(readValue(json))` equals the title.
  - `aDraftWithoutCellAlignmentConverts`: remove `align`/`vAlign` from every cell of a gallery pattern's JSON tree →
    converts, every cell's `getAlign()`/`getVAlign()` null, equal to the pattern.
  - `anUnknownCellAlignmentIsAuto`: `"align":"LEFT"`, `"vAlign":"BASELINE"` → both null.
  - `everyCellAlignmentCombinationRoundTripsThroughTheDraft` (E6): the 16 combinations; unset is null in the draft,
    never `"START"`/`"BASELINE"`.
  - `theCellJsonKeyIsVAlign` (E7): the JSON of a cell with vAlign CENTER has key `vAlign` and no key `valign`; reading
    `{"vAlign":"CENTER"}` gives CENTER.
- [ ] **Step 2: Run** `RichTitleDraftsTest` — expected: fail (fields missing).
- [ ] **Step 3: Implement**: `fromCell` writes `name()` or null; `toCell` uses `parseEnum(TitleColumn.Align.class,
  c.getAlign(), null)` and `parseEnum(TitleCell.VAlign.class, c.getVAlign(), null)`.
- [ ] **Step 4: Run** `RichTitleDraftsTest,RichTitleDialogServiceTest` — expected: all pass.
- [ ] **Step 5: Commit** the three files — `Feature #84611, L&F: the rich title draft carries a cell's alignment`.

### Task 4: Dialog Cell pane and catalogs

**Files:**
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-draft.ts` (`RichTitleCellDraft`)
- Modify: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-cell-pane.component.ts` and `.html`
- Test: `web/projects/portal/src/app/vsobjects/dialog/rich-title/rich-title-cell-pane.component.spec.ts`,
  `rich-title-draft-ops.spec.ts`
- Modify: the five catalogs (Global Constraints)

**Interfaces:**
- Consumes: Task 3's JSON names.
- Produces: `RichTitleCellDraft.align?: "START" | "CENTER" | "END" | null`,
  `RichTitleCellDraft.vAlign?: "START" | "CENTER" | "END" | null`; on `RichTitleCellPane`: `get autoAlign(): string`,
  `get autoVAlign(): string`, `setAlign(value: string): void`, `setVAlign(value: string): void` ("" = Auto → null),
  `readonly alignHint`, `readonly vAlignHint`.

Pane: after Column span, two `shell-form-row--field` + `form-floating` selects like the row pane's
(`(change)` + `[selected]`): `#rich-title-cell-align` labelled `_#(js:Horizontal alignment)` with options
`""` → `{{autoAlign}}`, `START` → `_#(js:richTitle.align.start)`, `CENTER` → `_#(js:Center)`, `END` →
`_#(js:richTitle.align.end)`; `#rich-title-cell-valign` labelled `_#(js:Vertical alignment)` with `""` →
`{{autoVAlign}}`, `START` → `_#(js:Top)`, `CENTER` → `_#(js:Center)`, `END` → `_#(js:Bottom)`. Each select and label
carries its hint as `title`. Labels:
- `autoAlign` = `` `_#(js:Auto) (${x})` `` with x the cell's column's align word (START `_#(js:richTitle.align.start)`,
  CENTER `_#(js:Center)`, END `_#(js:richTitle.align.end)`); a missing column → Start.
- `autoVAlign` = `` `_#(js:Auto) (${y})` `` with y = `_#(js:Top)` when the span clamped to the grid,
  `Math.min(cell.rowSpan, draft.rows.length - cell.row)`, is above 1 (X10), else the row's vAlign word
  (BASELINE `_#(js:Baseline)`, START `_#(js:Top)`, CENTER `_#(js:Center)`, END `_#(js:Bottom)`); a missing row →
  Baseline.
- `alignHint` = `"_#(js:Auto follows the column. A cell spanning columns follows its first column.)"`
- `vAlignHint` = `"_#(js:Auto follows the row; a cell spanning rows sits at the top. Top, Center and Bottom place the cell in the rows it spans, apart from the row's baseline.)"`

Catalog entries (`Vertical alignment` already exists in all five; add the rest):

| Key | en | fr | ja | zh |
|---|---|---|---|---|
| `Horizontal alignment` | Horizontal alignment | Alignement horizontal | 水平方向の配置 | 水平对齐 |
| the `alignHint` text | (same) | Auto suit la colonne. Une cellule sur plusieurs colonnes suit sa première colonne. | 自動は列に従います。複数の列にまたがるセルは最初の列に従います。 | 自动跟随列。跨多列的单元格跟随其第一列。 |
| the `vAlignHint` text | (same) | Auto suit la ligne ; une cellule sur plusieurs lignes se place en haut. Haut, Centre et Bas placent la cellule dans les lignes qu'elle couvre, hors de la ligne de base de la ligne. | 自動は行に従います。複数の行にまたがるセルは上端に配置されます。上、中央、下を選ぶと、セルは行のベースラインから外れ、またがる行の中に配置されます。 | 自动跟随行；跨多行的单元格位于顶部。顶部、居中和底部将单元格放在其跨越的行中，不再对齐行的基线。 |

- [ ] **Step 1: Write the failing tests** in `rich-title-cell-pane.component.spec.ts` (its `fixture()`: columns
  FILL START / AUTO END / AUTO END, rows BASELINE ×2, `pane.cell = draft.cells[0]`):
  - "shows the Auto choices with what they resolve to": the first option of `#rich-title-cell-align` reads
    `_#(js:Auto) (_#(js:richTitle.align.start))`, of `#rich-title-cell-valign` `_#(js:Auto) (_#(js:Baseline))`; both
    selects have `""` selected.
  - "the Auto labels follow the column, the row and the span": after `draft.columns[0].align = "CENTER"`,
    `draft.rows[0].vAlign = "END"` and `detectChanges` → `(_#(js:Center))` and `(_#(js:Bottom))`; after
    `cell.rowSpan = 2` → `(_#(js:Top))`.
  - "choosing a value writes it and Auto clears it": select `CENTER` / `END` on the two selects → `cell.align ===
    "CENTER"`, `cell.vAlign === "END"`, `changed` counted twice; select `""` → both `null`.
  - "falls back when the column or row is missing": `pane.cell = { ...cell(5, 7) }` (not in the lists) → labels end in
    `(_#(js:richTitle.align.start))` and `(_#(js:Baseline))`, no throw.
  - In `rich-title-draft-ops.spec.ts`, "a cell keeps its alignment through row and column deletes": a cell at (1,1)
    with `align: "END", vAlign: "CENTER"`; `deleteRow(draft, 0)` then `deleteColumn(draft, 0)` → the same object at
    (0,0) still has both.
  - The blind checklist's dialog checks: E33 (each label's `for` is its select's id; 4 options each), E34 (cell (0,2)
    → `Auto (_#(js:richTitle.align.end))`; rows START/CENTER/END → Top/Center/Bottom; a cell spanning columns 0-1 →
    column 0's word), E35 (row span 2 → Top, back to 1 → the row's word; `deleteRow` that drops the span → the row's
    word; a cell with its own value keeps it through all of these), X10 (a cell in the last row with `rowSpan` 3 →
    the row's word, not Top), X18 in `rich-title-draft-ops.spec.ts` (moving a centred cell's only run to an empty
    column leaves the new cell Auto; moving a run into an existing cell keeps that cell's values; `deleteColumn`
    shifting (0,2) with END to column 1 keeps END), X24 in `rich-title-dialog.component.spec.ts` (with the column editor
    and a run's Cell pane both shown, every select id in the dialog is unique), X7 (cells made by `draftFromPlain`, by
    `addText` into an empty grid position and by `addKey` have neither field, and the pane shows Auto for them).
- [ ] **Step 2: Run** the rich-title folder (Global Constraints) — expected: the new pane tests fail.
- [ ] **Step 3: Implement** the draft fields, pane getters/setters/hints, template, and the catalog lines.
- [ ] **Step 4: Run** the rich-title folder and `--include="**/vsobjects/objects/title/*.spec.ts"` — expected: all
  pass; then `npx ng lint portal` — 0 errors.
- [ ] **Step 5: Commit** the draft, pane, the three specs and five catalogs —
  `Feature #84611, L&F: Horizontal and Vertical alignment in the rich title Cell pane`.

## Review checks (task reviews and the final whole-branch review)

- C4: `git -C <wt> diff origin/epic-74519 -- core/src/test web/projects/portal/src/app/vsobjects` adds tests only; no
  existing `assert*`/`expect` line changed or removed. A changed expected value of a named test with no ruling in
  `notes-84611.md` is a finding.
- C6: `vs-rich-title.component.*` and `RichTitlePainter.java` are not in the diff.
- C8: no `inetsoft.graph.*` or `inetsoft.report.composition.graph.*` import added under `richtitle/`; `KeyEntries`,
  `ChartKeyTable`, `LegendsDescriptor`, `LegendGroup`, `VGraph` untouched.
- C14: `getAlign()`/`getVAlign()` of a `TitleCell` are read only in `RichTitleLayout`, `RichTitle` (XML) and
  `RichTitleDrafts`.
- E38: every new `_#(js:...)` literal in the changed `.ts`/`.html` is in all five catalogs.

## Live checks (private server :18391, handoff §6; the controller runs them after the final review)

From design §6 and the blind checklist (values there): E39 (15 c6 rebuilt: legend ink centre within 1 px of the title
content centre, viewer and PNG/PDF/Excel/PowerPoint/HTML, at 480 and 720 px), E40 (15 c8 rebuilt: legend line centre
within 1 px of rows 0-1's centre; content height equals Auto's), E32 (the legend doesn't move when the plot's left edge
moves), E36 (Auto after OK writes no attribute), E37 (a value survives reopen and Chart Properties > OK; the preview
updates before OK), X8 (Cancel, Esc, the close button, and Chart Properties Cancel save nothing), X23 (undo removes,
redo restores), X22 (composer and viewer rects equal), X11 (a too-short fixed row clips the same in viewer and PNG),
C19 (an info symbol in a centred cell: its button sits on the symbol, tooltip on hover and focus), C13 (the hover strip
unchanged), X5 (CJK, only if a CJK font is in `config/fonts`), C1 and C2 (a classic chart, a plain-title chart and the
`Rich Title Demo` folder: exported XML has no `richTitle` byte differences after open and save), C3 (5 demo dashboards
at two widths: `.rich-title-cell`/`.rich-title-line` rects and the model's `richTitle` JSON equal with the base core
jar and the branch's core jar, swapped in the private Maven repo between two runs).
