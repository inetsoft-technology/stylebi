# Chart rich title, Phase 2: the legend run on two lines set by the author

- Date: 2026-12-18
- Feature: #84613, child of #84493 (Phase 2 of the chart rich title, #83691; epic 74519); a follow-up of the legend
  run #84494 (PR stylebi#9879).
- Branch: community `feature-84613`, off `origin/epic-74519` (`c6392ad1b7`). One PR into `epic-74519`.
- Builds on: `2026-12-17-chart-rich-title-p2-legend-key-design.md` (the legend design: K1, K3, H1, §4.4, §4.5, §4.8).
  This document amends that one where it says "one line"; everything else there still holds.

## 1. Intent

A legend run that doesn't fit its cell gives way to "+N more" on one line (K1). The demo had 7 of 72 legend cards end
in "+N more": 3 wrap to a second line in the mockup (07 Chart4, 07 Chart12, 13 C13), and 4 have more series in the
data than the mockup showed. This item lets the author give a legend two fixed lines with the cell's existing
"Wrap, up to 2 lines". It also makes the dialog say how Wrap and Hide when narrow treat a legend.

## 2. Decisions (owner, 2026-12-18)

| # | Question | Owner's answer |
|---|---|---|
| D4 | A legend that doesn't fit one line (#84494 follow-up) | "b": two fixed lines set by the author; a wrap that follows the entries stays out |
| E1 | Wrap on a cell with text and a legend | "A: legend-only": two legend lines only when every run in the cell is a legend; a mixed cell wraps as today |
| E2 | How entries split | "A: fill-first", as the chart legend breaks its rows |
| E3 | The warning when two lines don't fit the set height | "B: say the needed height" in the existing preview note |
| E4 | The Hide when narrow tooltip | "A: when the title has a legend", one added sentence |
| E5 | The drop width of a two-line legend | "A: same stand-in": the one-line stand-in width, two lines tall |
| P1 | A first label too long for line 1 (from the blind plan check) | "A: line 2 keeps what fits": line 1 the first entry cut with "…", line 2 the entries that fit and "+N more" |
| P2 | The "Hide legend" offer while a set title height cuts off a legend line | "A: withhold when names are cut", one line or two; a blank line 2 doesn't count |

This reopens K1 ("one line") and H1 ("a key keeps its one line") in part, and the legend design's §3 non-goal
"Wrapping the key to a second line". H1 itself still binds, extended: a two-line legend is two stand-in lines tall at
its stand-in width in every height decision.

## 3. Goals, non-goals, anti-goals

**Goals**
- "Wrap, up to 2 lines" on a cell whose runs are all legends gives each legend two fixed lines, in any column.
- Entries break the way the chart legend breaks its rows (`Legend.breakRows`); "+N more" ends line 2; line 2 is blank
  when every entry fits line 1.
- The title height stays the author's choice: it never depends on the entries, so the chart still lays out once.
- The screen and every export show the same two lines, the same entries and the same "+N more" (as today, a title
  with an info symbol lays out without it in exports, so its rooms can differ there; that is not new).
- The dialog stops promising what doesn't happen: Wrap is offered on a legend-only cell because it now works there;
  the Hide when narrow tooltip says how a legend counts; the too-tall note says what height fits.

**Non-goals**
- Two lines for a legend that shares its cell with text (E1); a wrap that follows the entries (option 3 of lm-4); a
  line count taken from the room the author gave the cell; more than two lines.
- Cell alignment (#84611), a Dot swatch (#84612), Symbol Size while the legend is hidden (#84623).

**Anti-goals** (the legend design's, plus)
- A title without Wrap on a legend-only cell changes in any byte (XML, model JSON, export) or in its layout.
- The title height, or a row's line count, changes when the data or the plot changes.
- The screen and an export break the entries differently.

## 4. Design

### 4.1 Model and XML

Nothing new. Wrap is the cell's `maxLines="2"` (`TitleCell.maxLines`, written only when 2). A cell gives its legends
two lines when `maxLines` is 2 and every run in the saved cell is a `KeyRun` (E1). The check reads the saved runs, never
the resolved content, so a text run that resolves empty can't change the height.

Saved data: only the owner's "ex legend" (and its copies in `Rich Title Demo/key-followups-check/`) has Wrap on a
legend-only cell; the demo's Wrap cells are text cells. "ex legend" will show its legend on two lines and, at its 40 px
set height, the new too-tall note (73 px).

### 4.2 Height (H1, extended)

- `RichTitleLayout.measure` gives a legend in a two-line cell its stand-in width (unchanged, E5) and a height of two
  key lines: 2 × the run's line height, no gap between them (the title's wrapped lines and the legend's rows have
  none). Its ascent stays line 1's, so a baseline row lines its text up with the legend's line 1.
- A fixed-height row too short for two lines keeps one line, as Wrap does today (`holds`, and the Wrap hint already
  says "A fixed-height row too short for two lines keeps one."). The check uses the rows' set heights, the cell's
  padding and the row's baseline shift, all of which are known before the plot.
- The "Hide when narrow" drops and the text wrap of other cells see the legend at its stand-in width, as today.
- A legend-only cell doesn't run the text wrap (`RichTitleLayout.wrap`); its two lines come from the legend.

### 4.3 Entries on two lines (`KeyLayout`)

- A `KeyLayout` gets a line count, 1 or 2. With 1 nothing changes.
- With 2 and a room R, entries break fill-first (E2): line 1 takes the entries that fit R, at least one; line 2 takes
  the next entries that fit R with "+N more" after them when any entry is left; "+N more" always ends line 2. When
  every entry fits line 1, line 2 is blank. More than 30 recorded entries still count toward "+N more", which then
  ends line 2.
- The legend's width is the wider of its two lines.
- `widenKeys` gives a two-line legend every entry on line 1 (line 2 blank, or only "+N more" past the 30 cap).
- `fitKeys` narrows it with the same loop as today: the next layout is fill-first at one pixel less than the current
  width. So a legend in a Fill cell ends at fill-first at its room (the same break as `Legend.breakRows` at that
  width), and a legend in an auto or end column moves entries to line 2 until the title beside it fits, then line 2
  gives way to "+N more", and only then is a label cut (K3).
- Floor: line 1 the first entry, line 2 "+N more" alone. Below it the first label is cut with "…" (as today), then the
  browser clips.
- A first entry too wide for line 1 (P1): line 1 holds it alone, cut with "…"; line 2 still takes the entries that fit
  and "+N more", since hiding them gains no room. The one-line rule "an entry is never cut while a later entry shows"
  is about one line. A later entry wider than a whole line gives way (line 2 can't skip it), so only the first label
  is ever cut.

### 4.4 Alignment

Both lines align inside the legend's box by the cell's alignment: today the column's (`TitleColumn.Align`: start,
centre, end), after #84611 the cell's own when it has one. In an end column line 2 is right-aligned under line 1, as
in 07 Chart4's mockup; in a start column both lines start at the left.

### 4.5 Resolved model, painter, browser

- `ResolvedKeyEntry` gains `top`, its label's top relative to the run's top (0 on line 1, one line height on line 2);
  its `swatchTop` includes the line's offset. `ResolvedRun` gains `moreTop` for "+N more". Both are left out of the
  JSON when 0, so a one-line legend serializes exactly as today.
- `RichTitlePainter.drawKey` draws each label and "+N more" on its own line's baseline.
- `vs-rich-title`'s `@case("key")` places labels at `run.top + entry.top` and "+N more" at `run.top + run.moreTop`;
  each label and "+N more" span ends at the legend's bottom.
- A hugging cell box covers both lines, also when line 2 is blank, so the box doesn't change size with the data.

### 4.6 Text, speech, the "Hide legend" offer

The screen reader reads every entry once ("Legend: A, B, C"), unchanged. The offer still needs the previewed legend to
show every entry, now on either line. New (P2): with a set title height, the offer is withheld when the set height
cuts off any legend line that shows an entry or "+N more", for a one-line or a two-line legend. A line is cut when its
bottom, plus the title's top and bottom insets, is below the set height (the sum the too-tall note compares). A blank
line 2 being cut doesn't count.

### 4.7 The dialog

- **Wrap** (cell pane): enabled for a Fill-column cell (as today) or a cell whose runs are all legends, in any column.
  - Tooltip on a legend-only cell: "The legend takes two lines: entries that don't fit line 1 go to line 2, and "+N
    more" ends line 2. The row is always two lines tall. A fixed-height row too short for two lines keeps one."
  - Other cells keep today's hint.
  - The disabled reason becomes "Only a cell in a Fill column, or one that holds only a legend, wraps." (today "Only
    cells in a Fill column wrap.").
- **Hide when narrow** tooltip (E4): when the title has a legend run, every cell's tooltip is today's text plus "A
  legend counts as about eight characters wide in this check, so it shows "+N more" before any cell drops." Other
  titles keep today's tooltip.
- **Too-tall note** (E3): when the title holds a legend on two lines and is taller than its set height, the note under
  the preview reads "The title is taller than its set height ({0} px): with its legend on two lines it needs {1} px.
  Rows below it are cut off.", where {1} is the content height plus the title's insets, the smallest set height that
  shows it all. Other titles keep `richTitle.tooTall` word for word. The preview model carries the needed height only
  when this note applies.
- New catalog strings go into the five catalogs (`srinter.properties` and `localize/srinter_{en_US,fr_FR,ja_JP,zh_CN}`).

### 4.8 Everything else stays

Mixed cells (a legend moves to line 2 whole, never splits), the K3 order, max mode and its lead rows, the strip over
an end-column legend on row 1 (K4), renames, script, classic charts, plain titles.

## 5. Approaches considered

- **Two lines inside the legend's segment (picked).** The legend stays one segment whose height is two lines; the
  cell keeps one line. The fit loop, the alignment of the cell's line and the K3 order work unchanged.
- Two `Line`s in the cell, one per legend line. The cell's lines are made before the room is known, so the break would
  have to move entries between lines after the grid is laid out; more change for the same result.

## 6. Tests

Core (`./mvnw -o -q test -pl core -Dtest=<Class>`, each changed class alone too):
- `KeyLayout`: fill-first break at a room equals a `Legend.breakRows`-style break; "+N more" ends line 2; blank line
  2 when all fit; the 30 cap with all fitting line 1; the floor; the first-label cut; the narrowing sequence ends at
  fill-first at the room.
- `RichTitleLayout`: a legend-only Wrap cell is two lines tall with 0, 2 and 30 entries (H1), in a Fill column and in
  an end column; a mixed Wrap cell is unchanged; Wrap off is unchanged; a fixed row too short keeps one line; an end
  column narrows by line 2 before the title is cut (K3); Hide when narrow drops at the same width with Wrap on and
  off (E5); line 2 aligned start, centre and end; the hugging box covers both lines; a max-mode lead row.
- Resolved model JSON: a one-line legend's JSON is unchanged (no `top`, no `moreTop`).
- Painter: labels and "+N more" on their lines' baselines; swatches at their boxes.
- Height: `getTitleHeight` equal before and after the record with a two-line legend; no second plot build.
- Dialog service: the needed height only with a two-line legend and too tall; the offer with two lines.
- Plain-title and no-key byte checks stay green; the legend run's 219 tests stay green.

Web (`CI=true npx ng test portal --include=...`): the cell pane (Wrap enabled on a legend-only cell outside Fill, its
tooltip, the disabled reason, the Hide when narrow sentence with and without a legend), the dialog's too-tall note in
both forms, `vs-rich-title` (labels and "+N more" at their line tops; a one-line legend as today).

## 7. Verification (live, private server on 18395)

Copies in a folder of my own of 07 Chart4, 07 Chart12 and 13 C13 with Wrap on their legend cells, plus "ex legend":
the break and "+N more" on line 2; a blank line 2 when the entries fit; the too-tall note; both tooltips; the title
height unchanged when a selection removes series; viewer and PNG, PDF, Excel, PowerPoint and HTML exports match; a
title without Wrap on its legend cell keeps its XML and layout. Added from the blind plan check: no second plot
build on first open; a set height cutting line 2 alike in the viewer and exports, and no offer then (P2); line-2
tops in the viewer DOM one line below line 1, not clipped; 09 x3 and 10 ChStuck copies on two lines; CJK aliases;
"ex legend" (unedited save byte-identical, note 40/73, drop at lane 118/117); a grep of the stored assets for
`maxLines="2"` on legend-only cells; Cancel and one undo step; a no-Wrap legend chart's PNG unchanged.
