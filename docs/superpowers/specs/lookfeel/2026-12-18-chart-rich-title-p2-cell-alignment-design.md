# Chart rich title, Phase 2: a cell's own alignment

- Date: 2026-12-18
- Feature: #84611, child of #84493 (Phase 2 of the chart rich title, #83691; epic 74519). A follow-up of the legend
  run (#84494, PR stylebi#9879), which left cell alignment out (H2) and named it "a later small item".
- Branch: community `feature-84611`, off `origin/epic-74519` (`c6392ad1b7`). One PR into `epic-74519`.
- Builds on: the Phase 1 grid (`2026-12-10-chart-rich-title-phase1-design.md` D2, N18), the fit design
  (`2026-12-11-chart-rich-title-s5-fit-design.md` C6), the dialog groups (`2026-12-16-chart-rich-title-dialog-groups-design.md`
  §4.5) and the legend run (`2026-12-17-chart-rich-title-p2-legend-key-design.md` §3, §4.4 H1).

## 1. Intent

A rich title cell takes its horizontal alignment from its column and its vertical alignment from its row, and a cell
that spans rows always sits at the top. So survey 15's legends centred under a left-aligned title (3 cards) and its
end-column legend centred across the title and subtitle rows (1 card, c8) can't be built without work-arounds (three
Fill | Auto | Fill columns; about 11 px of top padding that breaks when a row wraps). This item gives each cell its own
horizontal and vertical alignment, written only when set.

## 2. Decisions

From #84494's round: **D2 b**, build cell alignment (option O1 of the limits review); a legend aligned to the plot's
left edge stays a non-goal (no plot input), and a legend placement in the lane stays out (L1).

Owner, 2026-12-18:

| # | Question | Owner's answer |
|---|---|---|
| A1 | The control | Two dropdowns whose first choice is Auto, showing the value it resolves to |
| A2 | Vertical Auto, and a Baseline row | Auto is today's rule; a cell with its own vertical alignment leaves the row's baseline |
| A3 | What horizontal alignment moves | Each line separately, as column alignment does |
| A4 | Narrow widths | Alignment is applied after the fit |

## 3. Goals, non-goals, anti-goals

**Goals**
- Any cell, any run kind: a cell's own horizontal alignment (Start, Center, End) replaces its column's for that cell; a
  cell's own vertical alignment (Top, Center, Bottom) places it in the full height of the rows it spans.
- Survey 15: the legend centred under a left-aligned title (a row of its own whose cell spans every column, Center);
  c8's legend centred across both rows (an end-column cell spanning 2 rows, vertical Center).
- The screen and every export place cells the same way (the browser and the painter draw at the server's positions).

**Non-goals**
- A legend aligned to the plot's left edge (survey 11, 04); a legend placement in the lane.
- Baseline as a cell's own choice; aligning the lines of a cell as one block (A3).
- Survey 02's chips: ruled a control, not title content, on 2026-12-09 (the survey's question 2). The cell alignment
  would centre them if they were built in a title.
- A script API for cell alignment (Phase 2's script item).

**Anti-goals** (Phase 1 §2 and the legend design §3, binding)
- A chart without a rich title, a classic chart, or a rich title whose cells set no alignment changes in any byte (XML,
  client model JSON, export output).
- The title height depends on the data or the plot (H1). Alignment reads nothing from the plot and no height decision
  reads alignment.
- The screen and an export place a cell differently.

## 4. Design

### 4.1 Model and XML (`inetsoft.uql.viewsheet.internal.richtitle`)

- `TitleCell` gains `align` (`TitleColumn.Align`, null = Auto) and `vAlign` (a new `TitleCell.VAlign` with `START`,
  `CENTER`, `END`; null = Auto). Getters and setters; both in `equals`, `hashCode` (so `ResolvedTitleCache`'s key sees
  them) and `clone` (enums, nothing to copy).
- XML on `<cell>`: `align="start|center|end"` and `vAlign="start|center|end"`, the enum names in lower case as the
  column's `align` and the row's `vAlign` are written, and only when set. Parsing: missing, unknown or `baseline` means
  Auto. A title without them writes exactly what it writes today.
- A server without this change ignores the attributes on load, so the cell goes back to Auto and loses them on
  re-save; accepted while the epic is unreleased (as the legend's `key` element, P3).

### 4.2 Layout (`RichTitleLayout`)

Horizontal (A3, A4):
- `layout` takes the cell's own `align` when set, else its first column's (today's `:85`). `resolve` is unchanged: it
  aligns each line on its own, on the fitted line widths, and a line wider than the cell stays at the start. So a
  legend that gives way to "+N more", a cut or shrunk text, and a cell widened by a dropped Hide-when-narrow neighbour
  are all aligned on what is left.

Vertical (A2):
- **Auto = today:** a one-row cell follows its row (Baseline, Top, Center, Bottom); a spanning cell sits at the top.
- **A cell with its own vertical alignment** takes no part in the row's baseline: `layoutRows` skips it when it finds
  the row's baseline and when it shifts the baseline cells, and the row-level Center/Bottom shift skips it. It still
  sizes the rows as today (a one-row cell grows an auto row to its content; a spanning cell grows its last auto row).
- Once the rows are placed (`pass` sets `item.y` and `item.height`), its shift is 0 for Top, `(h − contentH) / 2` for
  Center and `h − contentH` for Bottom, with the row rule's integer arithmetic. `h` is the height that shows: from the
  cell's first row down to the last row it spans that is taller than 0, gaps between included. It equals
  `item.height` except when the span ends in empty rows, where `item.height` also counts a gap below the last row that
  shows (kept as today, so titles without alignment don't change). Content taller than a fixed-height row moves past the cell's edges as with a row's Center or Bottom today;
  the cell clips it.
- `wrap` (C6, fixed rows never grow): for a cell with its own vertical alignment the baseline push it adds before
  testing whether the rows hold two lines is 0, and the other cells' baselines it reads skip cells with their own
  vertical alignment.

Heights: Top, Center and Bottom never change a row's height; leaving the baseline can only lower a Baseline row's
height (the cell is no longer pushed down to the row's baseline), and only when the author sets it. The H1 stand-in
rule is untouched: alignment reads no entries and no plot.

### 4.3 Drawing

Nothing changes. `vs-rich-title` and `RichTitlePainter` (every export and print) draw each line at the server's
`line.x` and `line.top`, and a hugging box (`resolve`) is drawn around the placed lines.

### 4.4 Dialog (A1)

- **Server draft** (`RichTitleDraft.CellDraft`, `RichTitleDrafts`): `align` and `vAlign` as enum names, null for Auto
  (`@JsonProperty("vAlign")` as on the row draft); unknown values read as Auto.
- **Client draft** (`RichTitleCellDraft`): `align?` and `vAlign?`, null or absent for Auto. A new cell has neither;
  a cell keeps them through column, row and run moves (the draft ops copy cells whole).
- **Cell pane**, after Column span (dialog groups §4.5 item 3): two form-floating dropdowns as the column and row
  editors have:
  - "Horizontal alignment": `Auto (<value>)`, Start, Center, End. `<value>` is the cell's first column's alignment
    (Start / Center / End).
  - "Vertical alignment": `Auto (<value>)`, Top, Center, Bottom. `<value>` is the row's (Baseline / Top / Center /
    Bottom) for a one-row cell, and Top for a cell spanning more than one row once its span is clamped to the grid.
  - The Auto label follows the column, row and span as they change. Choosing Auto writes null.
  - Tooltips: "Auto follows the column. A cell spanning columns follows its first column." and "Auto follows the row;
    a cell spanning rows sits at the top. Top, Center and Bottom place the cell in the rows it spans, apart from the
    row's baseline."
- The labels reuse the dialog's words (`richTitle.align.start`, `Center`, `richTitle.align.end`, `Top`, `Bottom`,
  `Baseline`, `Auto`). New strings ("Horizontal alignment", "Vertical alignment" and the two tooltips) go into the
  five catalogs (`srinter.properties` and the four under `community-examples/localize/`).

### 4.5 Everything else stays

Text and speech (alignment is not text), the flattened text, renames, text IDs, max mode and the lead rows (a lead
row's cell aligns within its shortened width, as a column-aligned cell does today), the hover strip (K4), "+ Legend"
placement (its new cell still starts at Auto, so the legend is left-aligned unless the author centres it), the
"Hide legend" offer.

## 5. Tests

Core (`./mvnw -o -q test -pl core -Dtest=<Classes>`, each changed class alone too; layout tests with
`FakeTextMeasurer`):
- XML (`RichTitleXmlTest`): round trip of each value; nothing written when unset (a title without them is
  byte-identical); `baseline`, unknown and empty values read as Auto. `equals`, `hashCode`, `clone`.
- Drafts (`RichTitleDraftsTest`): round trip; null stays null; unknown reads as Auto.
- Layout (a new `RichTitleCellAlignTest`):
  - horizontal: the cell's align wins over its column's (Start, Center, End) in a Fill column, an Auto column and a
    cell spanning columns; each line of a two-line cell placed on its own; a too-wide line stays at the start;
  - vertical: a one-row cell's Top, Center, Bottom in a taller row; in a Baseline row it leaves the baseline (the
    others keep the baseline they had without it); a spanning cell's Center and Bottom over two rows with the gap;
    a spanning cell's Top equals today's; fixed-height rows; the row heights equal Auto's for Top/Center/Bottom on a
    spanning cell;
  - after the fit: a centred legend that gives way to "+N more" is centred on its new width; a cell centred again
    after a Hide-when-narrow neighbour drops; a wrapping cell with its own vertical alignment in a Baseline fixed row;
  - H1: a centred legend cell (own row and two-row span) gives the same title height with 0, 2 and 30 entries;
  - unset: the existing `RichTitleLayoutTest`, `RichTitleKeyLayoutTest`, `RichTitleKeyFitTest`, fit and lead tests
    stay green unchanged.
- The legend run's classes (handoff §6) and `RichTitlePainterTest` stay green.

Web (`CI=true npx ng test portal --include=...`):
- Cell pane: the two dropdowns; the Auto labels follow the column, the row and the row span; choosing Auto writes null;
  choosing a value writes it.
- Draft ops: a cell keeps its alignment through add/delete column and row, span changes and moving runs.
- The rich-title dialog folder and the title folder stay green; `npx ng lint portal` has 0 errors.

## 6. Live check (private server, port 18391)

- Rebuild 15 c6 (a legend row spanning every column, Center) and 15 c8 (an end-column legend spanning both rows,
  vertical Center) with the new attributes, in a folder of their own; check the viewer and PNG, PDF, Excel,
  PowerPoint and HTML exports at two widths: the legend's centre against the lane's centre and against rows 0-1's
  centre, and the title height before and after.
- A demo dashboard exported before and after the change: its charts' `richTitle` XML is byte-identical.

## 7. Claude's calls (for the owner to check while reading)

- The vertical choices are named Top / Center / Bottom, as the row pane names them; XML values reuse
  `start|center|end`.
- The dropdowns sit after Column span, because the vertical Auto depends on the row span.
- Content taller than a fixed-height span moves past the edges as a row's Center does today, rather than being kept
  at the top.
- "+ Legend" keeps adding an Auto cell (left-aligned), the survey's most common placement.

## 8. Overlap

#84613 (the legend on two lines) changes `RichTitleLayout` and the cell pane too. A two-line legend cell with its own
alignment centres each of its two lines on its own (A3) and its block in the rows (A2). Whichever PR merges second
rebases and adds a test for that case.
