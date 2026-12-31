/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.uql.viewsheet.internal.richtitle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class RichTitleLayoutTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Font F20 = new Font("Dialog", Font.PLAIN, 20);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final Color PILL = new Color(0xe0f5f3);

   private final RichTitle title = new RichTitle();
   private final Map<String, RunContent> content = new HashMap<>();
   private int nextId = 1;

   private void col(TitleColumn.Width w, TitleColumn.Align a) {
      title.getColumns().add(new TitleColumn(w, a));
   }

   private void row(int h, TitleRow.VAlign v) {
      title.getRows().add(new TitleRow(h, v));
   }

   private TitleCell cell(int r, int c) {
      TitleCell cell = new TitleCell(r, c);
      title.getCells().add(cell);
      return cell;
   }

   private TitleRun run(TitleCell cell, String text, Font font, boolean breakBefore) {
      String id = "r" + nextId++;
      TextRun run = new TextRun(id, text);
      run.setBreakBefore(breakBefore);
      cell.getRuns().add(run);
      content.put(id, new RunContent(text, font, Color.BLACK));
      return run;
   }

   private TitleCell text(int r, int c, String text, Font font) {
      TitleCell cell = cell(r, c);
      run(cell, text, font, false);
      return cell;
   }

   private TitleRun symbol(TitleCell cell, SymbolShape shape, Font font, boolean breakBefore) {
      String id = "r" + nextId++;
      SymbolRun run = new SymbolRun(id, shape);
      run.setBreakBefore(breakBefore);
      cell.getRuns().add(run);
      content.put(id, RunContent.symbol(shape, font, Color.BLACK));
      return run;
   }

   private TitleRun badge(TitleCell cell, String text, Font font, Color fill,
                          SymbolShape leading)
   {
      String id = "r" + nextId++;
      BadgeRun run = new BadgeRun(id, text);
      run.setLeading(leading);
      cell.getRuns().add(run);
      content.put(id, RunContent.badge(text, font, Color.BLACK, fill, leading));
      return run;
   }

   private ResolvedRichTitle layout(int width) {
      return RichTitleLayout.layout(title, content, width, M);
   }

   private ResolvedRichTitle layout(int width, boolean dark) {
      return RichTitleLayout.layout(title, content, width, M, dark);
   }

   private TitleCell autoCell() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      return cell(0, 0);
   }

   private TitleCell fillCell() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      return cell(0, 0);
   }

   private static ResolvedLine firstLine(ResolvedRichTitle rt) {
      return at(rt, 0, 0).getLines().get(0);
   }

   private static ResolvedCell at(ResolvedRichTitle rt, int r, int c) {
      return rt.getCells().stream().filter(x -> x.getRow() == r && x.getCol() == c)
         .findFirst().orElse(null);
   }

   private void kpiGrid() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "Revenue", F10);
      text(0, 1, "Q3 2026", F10);
      text(1, 0, "$4.82M", F20);
      text(1, 1, "Target $4.50M", F10);
   }

   @Test
   void autoColumnTakesItsWidestCellAndFillTakesTheRest() {
      kpiGrid();
      ResolvedRichTitle rt = layout(400);
      assertArrayEquals(new int[] { 319, 65 }, rt.getColumnWidths());
      assertArrayEquals(new int[] { 14, 24 }, rt.getRowHeights());
      assertEquals(42, rt.getContentHeight());
      ResolvedCell c = at(rt, 1, 1);
      assertEquals(335, c.getX());
      assertEquals(18, c.getY());
      assertEquals(65, c.getWidth());
      assertEquals(24, c.getHeight());
   }

   @Test
   void endAlignmentPlacesTheLineAtTheRight() {
      kpiGrid();
      assertEquals(30, at(layout(400), 0, 1).getLines().get(0).getX());
   }

   @Test
   void centerAlignmentCentresTheLine() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.CENTER);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "Revenue", F10);
      assertEquals(32, at(layout(100), 0, 0).getLines().get(0).getX());
   }

   @Test
   void baselineAlignsRunsAcrossCellsInARow() {
      kpiGrid();
      ResolvedRichTitle rt = layout(400);
      assertEquals(0, at(rt, 1, 0).getLines().get(0).getTop());
      assertEquals(10, at(rt, 1, 1).getLines().get(0).getTop());
   }

   @Test
   void textRunsAbutInALine() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      TitleCell cell = cell(0, 0);
      run(cell, "Target ", F10, false);
      run(cell, "$4.50M", F10, false);
      ResolvedLine line = at(layout(400), 0, 0).getLines().get(0);
      assertEquals(0, line.getRuns().get(0).getX());
      assertEquals(35, line.getRuns().get(1).getX());
      assertEquals(65, line.getWidth());
   }

   private TextRun spaced(TitleCell cell, String text, Font font) {
      TextRun run = (TextRun) run(cell, text, font, false);
      run.setSpaceBefore(true);
      return run;
   }

   // a run in the cell without content, as a hidden run is
   private TextRun hidden(TitleCell cell) {
      TextRun run = new TextRun("r" + nextId++, "gone");
      cell.getRuns().add(run);
      return run;
   }

   @Test
   void aFlaggedTextRunGetsOneSpace() {
      TitleCell cell = autoCell();
      run(cell, "Revenue", F10, false);
      spaced(cell, "Q3", F10);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(0, line.getRuns().get(0).getX());
      assertEquals(35 + 5, line.getRuns().get(1).getX());
      assertEquals(50, line.getWidth());
   }

   @Test
   void anUnflaggedTextRunStillAbuts() {
      TitleCell cell = autoCell();
      run(cell, "Revenue", F10, false);
      run(cell, "Q3", F10, false);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(35, line.getRuns().get(1).getX());
      assertEquals(45, line.getWidth());
   }

   @Test
   void noSpaceAtALineStartOrAfterABreak() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      TitleCell cell = cell(0, 0);
      spaced(cell, "Revenue", F10);
      spaced(cell, "Q3", F10).setBreakBefore(true);
      TitleCell below = cell(1, 0);
      run(below, "A", F10, false);
      hidden(below).setBreakBefore(true);
      spaced(below, "Q3", F10);
      ResolvedRichTitle rt = layout(400);

      List<ResolvedLine> lines = at(rt, 0, 0).getLines();
      assertEquals(2, lines.size());
      assertEquals(0, lines.get(0).getRuns().get(0).getX());
      assertEquals(35, lines.get(0).getWidth());
      assertEquals(0, lines.get(1).getRuns().get(0).getX());
      assertEquals(10, lines.get(1).getWidth());

      List<ResolvedLine> after = at(rt, 1, 0).getLines();
      assertEquals(2, after.size());
      assertEquals(0, after.get(1).getRuns().get(0).getX());
      assertEquals(10, after.get(1).getWidth());
   }

   @Test
   void noDoubleSpaceWithATypedSpace() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      TitleCell ends = cell(0, 0);
      run(ends, "Revenue ", F10, false);
      spaced(ends, "Q3", F10);
      TitleCell starts = cell(1, 0);
      run(starts, "Revenue", F10, false);
      spaced(starts, " Q3", F10);
      ResolvedRichTitle rt = layout(400);

      ResolvedLine typedBefore = at(rt, 0, 0).getLines().get(0);
      assertEquals(40, typedBefore.getRuns().get(1).getX());
      assertEquals(50, typedBefore.getWidth());
      ResolvedLine typedAfter = at(rt, 1, 0).getLines().get(0);
      assertEquals(35, typedAfter.getRuns().get(1).getX());
      assertEquals(50, typedAfter.getWidth());
   }

   @Test
   void aHiddenRunBetweenKeepsOneSpace() {
      TitleCell cell = autoCell();
      run(cell, "Revenue", F10, false);
      hidden(cell).setSpaceBefore(true);
      spaced(cell, "Q3", F10);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(2, line.getRuns().size());
      assertEquals(35 + 5, line.getRuns().get(1).getX());
      assertEquals(50, line.getWidth());
   }

   @Test
   void theSpaceFollowsAShrunkValueFont() {
      TitleCell cell = fillCell();
      run(cell, "Revenue", F10, false);
      String id = "r" + nextId++;
      TextRun value = new TextRun(id, "$4.82M");
      value.setValueRun(true);
      value.setSpaceBefore(true);
      cell.getRuns().add(value);
      content.put(id, RunContent.value("$4.82M", null, new Font("Dialog", Font.PLAIN, 30),
                                       Color.BLACK, 10));

      ResolvedLine wide = firstLine(layout(400));
      assertEquals(35 + 15, wide.getRuns().get(1).getX());

      ResolvedLine line = firstLine(layout(100));
      ResolvedRun shrunk = line.getRuns().get(1);
      assertEquals(18f, shrunk.getAwtFont().getSize2D());
      assertEquals((int) Math.ceil(M.width(" ", shrunk.getAwtFont())), shrunk.getX() - 35);
      assertEquals(9, shrunk.getX() - 35);
      assertEquals(98, line.getWidth());
   }

   @Test
   void aBreakStartsANewLineInTheCell() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.CENTER);
      row(0, TitleRow.VAlign.BASELINE);
      TitleCell cell = cell(0, 0);
      run(cell, "98.2%", F20, false);
      run(cell, "SLA", F10, true);
      ResolvedRichTitle rt = layout(400);
      assertEquals(50, rt.getColumnWidths()[0]);
      List<ResolvedLine> lines = at(rt, 0, 0).getLines();
      assertEquals(2, lines.size());
      assertEquals(0, lines.get(0).getTop());
      assertEquals(24, lines.get(0).getHeight());
      assertEquals(24, lines.get(1).getTop());
      assertEquals(14, lines.get(1).getHeight());
      assertEquals(17, lines.get(1).getX());
   }

   @Test
   void aSpanningCellCoversItsColumnsAndTheGap() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "A", F10);
      text(1, 0, "Total", F10).setColSpan(2);
      ResolvedCell c = at(layout(300), 1, 0);
      assertEquals(0, c.getX());
      assertEquals(300, c.getWidth());
   }

   @Test
   void aRowSpanGrowsItsLastRow() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "X", new Font("Dialog", Font.PLAIN, 30)).setRowSpan(2);
      text(0, 1, "a", F10);
      text(1, 1, "a", F10);
      assertArrayEquals(new int[] { 14, 16 }, layout(400).getRowHeights());
   }

   @Test
   void hideWhenNarrowDropsTheLastMarkedCellFirst() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "Title", F10);
      text(0, 1, "Updated 9:40", F10).setHideWhenNarrow(true);
      text(0, 2, "Total 41,902", F10).setHideWhenNarrow(true);
      assertEquals(3, layout(177).getCells().size());
      ResolvedRichTitle rt = layout(176);
      assertEquals(2, rt.getCells().size());
      assertNotNull(at(rt, 0, 0));
      assertNotNull(at(rt, 0, 1));
      rt = layout(100);
      assertEquals(1, rt.getCells().size());
      assertNotNull(at(rt, 0, 0));
   }

   @Test
   void theFillColumnEllipsizesItsLastTextRun() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      TitleCell cell = cell(0, 0);
      run(cell, "Revenue ", F10, false);
      run(cell, "(all regions)", F10, false);
      text(0, 1, "Q3 2026", F10);
      ResolvedRichTitle rt = layout(120);
      assertEquals(69, rt.getColumnWidths()[0]);
      assertEquals(35, rt.getColumnWidths()[1]);
      List<ResolvedRun> runs = at(rt, 0, 0).getLines().get(0).getRuns();
      assertEquals("(all\u2026", runs.get(1).getText());
   }

   @Test
   void onlyTheOverflowingLineOfAMultiLineCellEllipsizes() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      TitleCell cell = cell(0, 0);
      run(cell, "Revenue by region", F10, false);
      run(cell, "SLA", F10, true);
      List<ResolvedLine> lines = at(layout(50), 0, 0).getLines();
      assertEquals("Revenue b\u2026", lines.get(0).getRuns().get(0).getText());
      assertEquals("SLA", lines.get(1).getRuns().get(0).getText());
      assertEquals(15, lines.get(1).getWidth());
   }

   @Test
   void anUnflaggedTitleNeverMeasuresASpace() {
      TitleCell cell = autoCell();
      run(cell, "Revenue", F10, false);
      run(cell, "Q3", F10, false);
      int[] spaces = { 0 };
      TextMeasurer counting = new FakeTextMeasurer() {
         @Override
         public float width(String text, Font font) {
            if(" ".equals(text)) {
               spaces[0]++;
            }

            return super.width(text, font);
         }
      };

      RichTitleLayout.layout(title, content, 400, counting);
      assertEquals(0, spaces[0]);

      spaced(cell, "Q4", F10);
      RichTitleLayout.layout(title, content, 400, counting);
      assertTrue(spaces[0] > 0);
   }

   @Test
   void aLongRunEllipsizesWithFewMeasurements() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      run(cell(0, 0), "x".repeat(2000), F10, false);
      int[] calls = { 0 };
      TextMeasurer counting = new FakeTextMeasurer() {
         @Override
         public float width(String text, Font font) {
            calls[0]++;
            return super.width(text, font);
         }
      };

      ResolvedRichTitle rt = RichTitleLayout.layout(title, content, 100, counting);

      assertEquals("x".repeat(19) + "…",
                   at(rt, 0, 0).getLines().get(0).getRuns().get(0).getText());
      assertTrue(calls[0] < 40, "width measured " + calls[0] + " times");
   }

   @Test
   void anAutoCellEndsAtTheLanesEnd() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "Revenue", F10);
      text(0, 1, "Q3 2026", F10);
      ResolvedRichTitle rt = layout(30);
      // the column keeps its width, its cell ends with the lane
      assertArrayEquals(new int[] { 0, 35 }, rt.getColumnWidths());
      assertEquals(16, at(rt, 0, 1).getX());
      assertEquals(14, at(rt, 0, 1).getWidth());
      assertEquals("Q" + RichTitleLayout.ELLIPSIS,
                   at(rt, 0, 1).getLines().get(0).getRuns().get(0).getText());
      assertTrue(rt.isShortened());
      assertTrue(at(rt, 0, 0).getLines().get(0).getRuns().isEmpty());

      for(ResolvedCell c : rt.getCells()) {
         assertTrue(c.getX() >= 0 && c.getWidth() >= 0 && c.getY() >= 0);
      }
   }

   @Test
   void aFixedRowKeepsItsHeight() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      int[] expected = { 0, 0, 13, 26 };
      TitleRow.VAlign[] aligns = TitleRow.VAlign.values();

      for(int i = 0; i < aligns.length; i++) {
         RichTitle rt = new RichTitle();
         rt.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
         rt.getRows().add(new TitleRow(40, aligns[i]));
         TitleCell cell = new TitleCell(0, 0);
         cell.getRuns().add(new TextRun("r1", "a"));
         rt.getCells().add(cell);
         Map<String, RunContent> map = Map.of("r1", new RunContent("a", F10, Color.BLACK));
         ResolvedRichTitle result = RichTitleLayout.layout(rt, map, 400, M);
         assertArrayEquals(new int[] { 40 }, result.getRowHeights());
         assertEquals(expected[i], result.getCells().get(0).getLines().get(0).getTop(),
                      aligns[i].name());
      }
   }

   @Test
   void aCellBoxAddsItsPaddingAndCarriesItsBackground() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      TitleCell cell = text(0, 0, "98.2%", F20);
      CellBox box = new CellBox();
      box.setPadding(new Insets(3, 8, 3, 8));
      box.setBackground(RunColor.parse("#0f766e"));
      box.setRadius(18);
      cell.setBox(box);
      ResolvedRichTitle rt = layout(400);
      assertEquals(66, rt.getColumnWidths()[0]);
      assertEquals(30, rt.getRowHeights()[0]);
      ResolvedCell c = at(rt, 0, 0);
      assertEquals(8, c.getLines().get(0).getX());
      assertEquals(3, c.getLines().get(0).getTop());
      assertEquals("#0f766e", c.getBackground());
      assertEquals(18, c.getRadius());
   }

   private void hugGrid(boolean fill) {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "BIG", F20);
      TitleCell cell = text(0, 1, "OK", F10);
      CellBox box = new CellBox();
      box.setPadding(new Insets(2, 8, 2, 8));
      box.setBackground(RunColor.parse("#fde8e8"));
      box.setFill(fill);
      cell.setBox(box);
      text(1, 1, "LONGER TEXT", F10);
   }

   @Test
   void aBoxHugsItsText() {
      hugGrid(false);
      ResolvedCell c = at(layout(400), 0, 1);
      assertEquals(55, c.getWidth());
      assertEquals(26, c.getHeight());
      assertEquals(29, c.getBoxX());
      assertEquals(8, c.getBoxY());
      assertEquals(26, c.getBoxWidth());
      assertEquals(18, c.getBoxHeight());
   }

   @Test
   void aFillBoxCoversTheCell() {
      hugGrid(true);
      ResolvedCell c = at(layout(400), 0, 1);
      assertEquals(0, c.getBoxX());
      assertEquals(0, c.getBoxY());
      assertEquals(55, c.getBoxWidth());
      assertEquals(26, c.getBoxHeight());
   }

   @Test
   void aBoxOnACellWithoutContentEntriesDrawsNothing() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.END);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "BIG", F20);
      cell(0, 1).setBox(new CellBox());
      assertNull(at(layout(400), 0, 1));
   }

   @Test
   void cellsOutsideTheGridAreSkippedAndSpansClamped() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      text(5, 0, "gone", F10);
      text(1, 1, "kept", F10).setColSpan(3);
      ResolvedRichTitle rt = layout(400);
      assertEquals(1, rt.getCells().size());
      assertEquals(1, at(rt, 1, 1).getColSpan());
   }

   @Test
   void anEmptyTitleHasNoContent() {
      ResolvedRichTitle rt = layout(400);
      assertTrue(rt.getCells().isEmpty());
      assertEquals(0, rt.getColumnWidths().length);
      assertEquals(0, rt.getRowHeights().length);
      assertEquals(0, rt.getContentHeight());
   }

   @Test
   void aRunWithoutContentIsSkipped() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      TitleCell cell = cell(0, 0);
      run(cell, "a", F10, false);
      cell.getRuns().add(new TextRun("missing", "zzz"));
      List<ResolvedRun> runs = at(layout(400), 0, 0).getLines().get(0).getRuns();
      assertEquals(1, runs.size());
   }

   @Test
   void aSpanOverAutoColumnsGrowsTheLastOne() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "x".repeat(20), F10).setColSpan(2);
      text(1, 0, "AB", F10);
      text(1, 1, "CD", F10);
      ResolvedRichTitle rt = layout(400);
      assertArrayEquals(new int[] { 10, 74, 284 }, rt.getColumnWidths());
      ResolvedCell c = at(rt, 0, 0);
      assertEquals(0, c.getX());
      assertEquals(100, c.getWidth());
      assertEquals("x".repeat(20), c.getLines().get(0).getRuns().get(0).getText());
   }

   @Test
   void aSpanAloneMakesItsLastAutoColumnVisible() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "Revenue", F10).setColSpan(2);
      ResolvedRichTitle rt = layout(400);
      assertArrayEquals(new int[] { 0, 35, 349 }, rt.getColumnWidths());
      ResolvedCell c = at(rt, 0, 0);
      assertEquals(0, c.getX());
      assertEquals(35, c.getWidth());
      assertEquals("Revenue", c.getLines().get(0).getRuns().get(0).getText());
   }

   @Test
   void aSpanEndingOnAnEmptyColumnHasNoTrailingGap() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "Revenue", F10).setColSpan(2);
      ResolvedCell c = at(layout(400), 0, 0);
      assertEquals(0, c.getX());
      assertEquals(400, c.getWidth());
   }

   @Test
   void hideWhenNarrowCountsSpanningCells() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "AAAA", F10);
      text(0, 1, "BBBB", F10);
      TitleCell span = text(1, 1, "C".repeat(16), F10);
      span.setColSpan(2);
      span.setHideWhenNarrow(true);
      ResolvedRichTitle rt = layout(60);
      assertNull(at(rt, 1, 1));
      assertArrayEquals(new int[] { 20, 20, 0 }, rt.getColumnWidths());
   }

   @Test
   void theEllipsisNeverFollowsASpace() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "West Region", F10);
      ResolvedCell c = at(layout(32), 0, 0);
      assertEquals("West\u2026", c.getLines().get(0).getRuns().get(0).getText());
   }

   @Test
   void aSpanGrowsItsHiddenEndColumnWhenTheShortfallIsBelowTheGap() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "x".repeat(22), F10).setColSpan(2);
      text(1, 0, "y".repeat(20), F10);
      ResolvedRichTitle rt = layout(400);
      assertArrayEquals(new int[] { 100, 1, 267 }, rt.getColumnWidths());
      ResolvedCell c = at(rt, 0, 0);
      assertEquals(117, c.getWidth());
      assertEquals("x".repeat(22), c.getLines().get(0).getRuns().get(0).getText());
   }

   @Test
   void aSymbolIsSetOffByAQuarterEm() {
      TitleCell cell = autoCell();
      run(cell, "AB", F10, false);
      symbol(cell, SymbolShape.UP, F10, false);
      run(cell, "CD", F10, false);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(34, line.getWidth());
      assertEquals(14, line.getHeight());
      assertEquals(10, line.getAscent());
      ResolvedRun symbol = line.getRuns().get(1);
      assertEquals("symbol", symbol.getKind());
      assertEquals(13, symbol.getX());
      assertEquals(3, symbol.getTop());
      assertEquals(8, symbol.getWidth());
      assertEquals(8, symbol.getHeight());
      assertEquals(0, symbol.getAscent());
      assertEquals(SymbolShape.UP.svgPath(), symbol.getPath());
      ResolvedRun cd = line.getRuns().get(2);
      assertEquals(24, cd.getX());
      assertEquals(0, cd.getTop());
   }

   @Test
   void aBadgeIsSetOffByThreeQuartersEmAndSitsOnTheBaseline() {
      TitleCell cell = autoCell();
      run(cell, "AB", F10, false);
      badge(cell, "OK", F10, PILL, null);
      run(cell, "vs", F10, false);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(58, line.getWidth());
      assertEquals(20, line.getHeight());
      assertEquals(13, line.getAscent());
      ResolvedRun ab = line.getRuns().get(0);
      assertEquals(0, ab.getX());
      assertEquals(3, ab.getTop());
      ResolvedRun pill = line.getRuns().get(1);
      assertEquals("badge", pill.getKind());
      assertEquals("OK", pill.getText());
      assertEquals(18, pill.getX());
      assertEquals(0, pill.getTop());
      assertEquals(22, pill.getWidth());
      assertEquals(20, pill.getHeight());
      assertEquals(10, pill.getAscent());
      ResolvedBadge badge = pill.getBadge();
      assertEquals(PILL, badge.getAwtFill());
      assertEquals(10, badge.getRadius());
      assertEquals(6, badge.getTextX());
      assertEquals(3, badge.getTextTop());
      assertEquals(14, badge.getTextHeight());
      assertNull(badge.getSymbol());
      ResolvedRun vs = line.getRuns().get(2);
      assertEquals(48, vs.getX());
      assertEquals(3, vs.getTop());
   }

   @Test
   void aBadgeWithALeadingSymbol() {
      badge(autoCell(), "OK", F10, PILL, SymbolShape.UP);
      ResolvedRun pill = firstLine(layout(400)).getRuns().get(0);
      assertEquals(33, pill.getWidth());
      assertEquals(17, pill.getBadge().getTextX());
      ResolvedRun symbol = pill.getBadge().getSymbol();
      assertEquals("symbol", symbol.getKind());
      assertEquals(SymbolShape.UP.svgPath(), symbol.getPath());
      assertEquals(6, symbol.getX());
      assertEquals(6, symbol.getTop());
      assertEquals(8, symbol.getWidth());
      assertEquals(8, symbol.getHeight());
   }

   @Test
   void theLargerSetOffWinsAndNoneAtTheEnds() {
      TitleCell cell = autoCell();
      symbol(cell, SymbolShape.UP, F10, false);
      symbol(cell, SymbolShape.DOWN, F20, false);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(0, line.getRuns().get(0).getX());
      assertEquals(13, line.getRuns().get(1).getX());
      assertEquals(28, line.getWidth());
   }

   @Test
   void aNewLineStartsWithoutASetOff() {
      TitleCell cell = autoCell();
      run(cell, "AB", F10, false);
      symbol(cell, SymbolShape.UP, F10, true);
      List<ResolvedLine> lines = at(layout(400), 0, 0).getLines();
      assertEquals(2, lines.size());
      assertEquals(0, lines.get(1).getRuns().get(0).getX());
      assertEquals(8, lines.get(1).getWidth());
   }

   @Test
   void anEmptyTextRunTakesNoSetOff() {
      TitleCell cell = autoCell();
      run(cell, "", F10, false);
      symbol(cell, SymbolShape.UP, F10, false);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(0, line.getRuns().get(0).getX());
      assertEquals(8, line.getWidth());
   }

   @Test
   void anEmptyTextBetweenTwoSymbolsTakesNoGap() {
      TitleCell cell = autoCell();
      symbol(cell, SymbolShape.UP, F10, false);
      run(cell, "", F10, false);
      symbol(cell, SymbolShape.DOWN, F10, false);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(11, line.getRuns().get(1).getX());
      assertEquals(19, line.getWidth());
   }

   @Test
   void mixedLineHeightTakesTheDeepestDescent() {
      TitleCell cell = autoCell();
      run(cell, "AB", F20, false);
      badge(cell, "OK", F10, PILL, null);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(20, line.getAscent());
      assertEquals(27, line.getHeight());
      assertEquals(0, line.getRuns().get(0).getTop());
      assertEquals(7, line.getRuns().get(1).getTop());
   }

   @Test
   void aSymbolBesideLargerTextSitsOnItsBaseline() {
      TitleCell cell = autoCell();
      run(cell, "AB", F20, false);
      symbol(cell, SymbolShape.UP, F10, false);
      assertEquals(13, firstLine(layout(400)).getRuns().get(1).getTop());
   }

   @Test
   void aSymbolAloneIsOneLineOfItsFontTall() {
      symbol(autoCell(), SymbolShape.UP, F10, false);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(14, line.getHeight());
      assertEquals(10, line.getAscent());
   }

   @Test
   void everyTriangleStandsOnTheBaseline() {
      symbolsAtEverySize(SymbolShape.UP, SymbolShape.DOWN);
      ResolvedRichTitle rt = layout(4000);

      for(int size = MIN_SIZE; size <= MAX_SIZE; size++) {
         forEachSymbol(rt, size, (baseline, symbol) -> {
            // grid row 9 of 10 is the bottom of both triangles
            double bottom = symbol.getTop() + symbol.getHeight() * 0.9;
            assertEquals(baseline, bottom, 0.5, symbol.getPath() + " " + symbol.getHeight());
         });
      }
   }

   @Test
   void aFlatBarAndADotCentreHalfwayUpTheCapitals() {
      symbolsAtEverySize(SymbolShape.FLAT, SymbolShape.DOT);
      ResolvedRichTitle rt = layout(4000);

      for(int size = MIN_SIZE; size <= MAX_SIZE; size++) {
         double capHeight = M.capHeight(new Font("Dialog", Font.PLAIN, size));

         forEachSymbol(rt, size, (baseline, symbol) -> {
            double centre = symbol.getTop() + symbol.getHeight() / 2.0;
            assertEquals(baseline - capHeight / 2, centre, 0.5 + 1e-6,
                         symbol.getPath() + " " + symbol.getHeight());
         });
      }
   }

   private static final int MIN_SIZE = 6;
   private static final int MAX_SIZE = 72;

   // one row a size: each shape as a symbol run, then as a badge's leading symbol
   private void symbolsAtEverySize(SymbolShape... shapes) {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);

      for(int size = MIN_SIZE; size <= MAX_SIZE; size++) {
         Font font = new Font("Dialog", Font.PLAIN, size);
         row(0, TitleRow.VAlign.BASELINE);
         TitleCell cell = cell(size - MIN_SIZE, 0);

         for(SymbolShape shape : shapes) {
            symbol(cell, shape, font, false);
         }

         for(SymbolShape shape : shapes) {
            badge(cell, "OK", font, PILL, shape);
         }
      }
   }

   // each symbol of the size's row with the baseline it stands on, in its own coordinates
   private static void forEachSymbol(ResolvedRichTitle rt, int size,
                                     java.util.function.BiConsumer<Integer, ResolvedRun> check)
   {
      ResolvedLine line = at(rt, size - MIN_SIZE, 0).getLines().get(0);
      int checked = 0;

      for(ResolvedRun run : line.getRuns()) {
         if(run.getBadge() == null) {
            check.accept(line.getAscent(), run);
         }
         else {
            check.accept(run.getBadge().getTextTop() + run.getAscent(), run.getBadge().getSymbol());
         }

         checked++;
      }

      assertEquals(4, checked);
   }

   @Test
   void theEllipsisCutsTheLastTextRunNeverABadge() {
      TitleCell cell = fillCell();
      run(cell, "ABCDEFGHIJ", F10, false);
      badge(cell, "OK", F10, PILL, null);
      ResolvedLine line = firstLine(layout(60));
      assertEquals("ABCDE\u2026", line.getRuns().get(0).getText());
      assertEquals("OK", line.getRuns().get(1).getText());
      assertEquals(22, line.getRuns().get(1).getWidth());
      assertEquals(60, line.getWidth());
   }

   @Test
   void theEllipsisSkipsATrailingEmptyTextRun() {
      TitleCell cell = fillCell();
      run(cell, "ABCDEFGHIJ", F10, false);
      badge(cell, "OK", F10, PILL, null);
      run(cell, "", F10, false);
      ResolvedLine line = firstLine(layout(60));
      assertEquals("ABCDE\u2026", line.getRuns().get(0).getText());
      assertEquals("OK", line.getRuns().get(1).getText());
      assertEquals(22, line.getRuns().get(1).getWidth());
      assertEquals(60, line.getWidth());
   }

   @Test
   void aTextOnlyLineCutsItsLastNonEmptyRun() {
      TitleCell cell = fillCell();
      run(cell, "ABCDEFGHIJ", F10, false);
      run(cell, "", F10, false);
      ResolvedLine line = firstLine(layout(30));
      assertEquals(1, line.getRuns().size());
      assertEquals("ABCDE…", line.getRuns().get(0).getText());
      assertEquals(30, line.getWidth());
   }

   @Test
   void aRunWithoutContentPassesItsBreakOn() {
      TitleCell cell = autoCell();
      run(cell, "a", F10, false);
      cell.getRuns().add(brk(new TextRun("missing", "zzz")));
      run(cell, "b", F10, false);
      assertLines(at(layout(400), 0, 0), "a", "b");
   }

   @Test
   void aBlankRunPassesItsBreakOn() {
      TitleCell cell = autoCell();
      run(cell, "a", F10, false);
      run(cell, "", F10, true);
      run(cell, "b", F10, false);
      assertLines(at(layout(400), 0, 0), "a", "b");
   }

   private static TitleRun brk(TitleRun run) {
      run.setBreakBefore(true);
      return run;
   }

   private static void assertLines(ResolvedCell cell, String... texts) {
      assertEquals(texts.length, cell.getLines().size());

      for(int i = 0; i < texts.length; i++) {
         assertEquals(texts[i], cell.getLines().get(i).getRuns().get(0).getText());
      }
   }

   @Test
   void aBlankTextRunTakesNoHeight() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "", F10);
      text(1, 0, "AB", F10);
      ResolvedRichTitle rt = layout(400);
      assertEquals(0, rt.getRowHeights()[0]);
      assertEquals(0, at(rt, 1, 0).getY());
      assertEquals(14, rt.getContentHeight());
   }

   @Test
   void aLineOfOnlyBlankRunsIsDropped() {
      TitleCell cell = autoCell();
      run(cell, "AB", F10, false);
      run(cell, "", F10, true);
      ResolvedRichTitle rt = layout(400);
      assertEquals(1, at(rt, 0, 0).getLines().size());
      assertEquals(14, rt.getRowHeights()[0]);
   }

   @Test
   void aCellWithNothingToShowDrawsNothingNotEvenItsBox() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.END);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "BIG", F20);
      TitleCell empty = text(0, 1, "", F10);
      empty.setBox(new CellBox());
      assertNull(at(layout(400), 0, 1));
   }

   @Test
   void anAutoColumnOfEmptyCellsShrinksAwayWithItsGap() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(0, TitleRow.VAlign.BASELINE);
      text(0, 0, "AB", F10);
      text(0, 1, "x", F10);
      TitleCell boxed = text(0, 2, "", F10);
      boxed.setBox(new CellBox());
      ResolvedRichTitle rt = layout(400);
      assertEquals(0, rt.getColumnWidths()[2]);
      assertEquals(400 - 10 - RichTitleLayout.COLUMN_GAP, rt.getColumnWidths()[1]);
   }

   @Test
   void aFixedRowKeepsItsHeightWhenEmpty() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(30, TitleRow.VAlign.BASELINE);
      text(0, 0, "", F10);
      assertEquals(30, layout(400).getRowHeights()[0]);
   }

   @Test
   void aBadgeWithNothingToShowTakesNoSpace() {
      TitleCell cell = autoCell();
      run(cell, "AB", F10, false);
      badge(cell, "", F10, PILL, null);
      ResolvedLine line = firstLine(layout(400));
      assertEquals(1, line.getRuns().size());
      assertEquals(10, line.getWidth());
   }

   @Test
   void aBadgeWithOnlyALeadingSymbolStays() {
      TitleCell cell = autoCell();
      badge(cell, "", F10, PILL, SymbolShape.FLAT);
      assertEquals(1, firstLine(layout(400)).getRuns().size());
   }

   @Test
   void aBadgeTooWideForItsLineIsDropped() {
      badge(fillCell(), "OK", F10, PILL, null);
      ResolvedRichTitle rt = layout(20);
      assertNotNull(at(rt, 0, 0));
      ResolvedLine line = firstLine(rt);
      assertTrue(line.getRuns().isEmpty());
      assertEquals(20, line.getHeight());
   }

   @Test
   void aHuggingBoxIncludesThePills() {
      TitleCell cell = autoCell();
      run(cell, "AB", F10, false);
      badge(cell, "OK", F10, PILL, null);
      CellBox box = new CellBox();
      box.setPadding(new Insets(2, 8, 2, 8));
      box.setBackground(RunColor.parse("#e0f5f3"));
      cell.setBox(box);
      ResolvedCell c = at(layout(400), 0, 0);
      assertEquals(0, c.getBoxX());
      assertEquals(0, c.getBoxY());
      assertEquals(56, c.getBoxWidth());
      assertEquals(24, c.getBoxHeight());
   }

   private static CellBox pillBox(boolean fill) {
      CellBox box = new CellBox();
      box.setPadding(new Insets(2, 8, 2, 8));
      box.setBackground(RunColor.parse("#e0f5f3"));
      box.setFill(fill);
      return box;
   }

   @Test
   void aHuggingBoxWhoseBadgesAllDroppedKeepsItsSpaceButPaintsNothing() {
      TitleCell cell = fillCell();
      badge(cell, "OK", F10, PILL, null);
      cell.setBox(pillBox(false));
      ResolvedRichTitle wide = layout(400);
      ResolvedCell shown = at(wide, 0, 0);
      assertEquals("#e0f5f3", shown.getBackground());
      assertTrue(shown.getBoxWidth() > 16);

      ResolvedRichTitle narrow = layout(20);
      ResolvedCell c = at(narrow, 0, 0);
      assertNotNull(c);
      assertTrue(c.getLines().get(0).getRuns().isEmpty());
      assertEquals(wide.getRowHeights()[0], narrow.getRowHeights()[0]);
      assertEquals(shown.getHeight(), c.getHeight());
      assertNull(c.getBackground());
      assertNull(c.getBackgroundColor());
      assertEquals(0, c.getBoxWidth());
      assertEquals(0, c.getBoxHeight());
   }

   @Test
   void aMatchedHuggingBoxWhoseBadgesAllDroppedPaintsNothing() {
      TitleCell cell = fillCell();
      badge(cell, "OK", F10, PILL, null);
      CellBox box = pillBox(false);
      box.setId("r9");
      cell.setBox(box);
      content.put(CellBox.contentKey(cell), RunContent.boxFill(new Color(0xfff3cd)));
      ResolvedRichTitle wide = layout(400);
      ResolvedCell shown = at(wide, 0, 0);
      assertEquals("#fff3cd", shown.getBackground());
      assertTrue(shown.getBoxWidth() > 16);

      ResolvedCell c = at(layout(20), 0, 0);
      assertTrue(c.getLines().get(0).getRuns().isEmpty());
      assertNull(c.getBackground());
      assertNull(c.getBackgroundColor());
      assertEquals(0, c.getBoxWidth());
      assertEquals(0, c.getBoxHeight());
   }

   @Test
   void aFillBoxStillPaintsItsCellWhenItsBadgesDrop() {
      TitleCell cell = fillCell();
      badge(cell, "OK", F10, PILL, null);
      cell.setBox(pillBox(true));
      ResolvedCell c = at(layout(20), 0, 0);
      assertTrue(c.getLines().get(0).getRuns().isEmpty());
      assertEquals("#e0f5f3", c.getBackground());
      assertEquals(0, c.getBoxX());
      assertEquals(0, c.getBoxY());
      assertEquals(20, c.getBoxWidth());
      assertEquals(c.getHeight(), c.getBoxHeight());
   }

   @Test
   void aHuggingBoxCoversOnlyTheLinesThatStillShow() {
      TitleCell cell = fillCell();
      run(cell, "AB", F10, false);
      badge(cell, "OK", F10, PILL, null).setBreakBefore(true);
      cell.setBox(pillBox(false));
      ResolvedCell c = at(layout(28), 0, 0);
      assertEquals(2, c.getLines().size());
      ResolvedLine shown = c.getLines().get(0);
      ResolvedLine emptied = c.getLines().get(1);
      assertEquals(1, shown.getRuns().size());
      assertTrue(emptied.getRuns().isEmpty());
      assertEquals(2 + shown.getHeight() + emptied.getHeight() + 2, c.getHeight());
      assertEquals(shown.getX() - 8, c.getBoxX());
      assertEquals(0, c.getBoxY());
      assertEquals(10 + 16, c.getBoxWidth());
      assertEquals(14 + 4, c.getBoxHeight());
   }

   @Test
   void aToneBoxBackgroundUsesItsFill() {
      TitleCell cell = autoCell();
      run(cell, "OK", F10, false);
      CellBox box = new CellBox();
      box.setBackground(RunColor.tone(Tone.WARNING));
      cell.setBox(box);
      assertEquals(new Color(0x46412F), at(layout(400, true), 0, 0).getBackgroundColor());
      assertEquals(new Color(0xFBF1CC), at(layout(400, false), 0, 0).getBackgroundColor());
      assertEquals(new Color(0xFBF1CC), at(layout(400), 0, 0).getBackgroundColor());
   }

   @Test
   void anInfoRunCarriesItsTooltipAndLabelToTheResolvedRun() throws Exception {
      TitleCell cell = fillCell();
      run(cell, "Net revenue retention", F10, false);
      String id = "r" + nextId++;
      cell.getRuns().add(new SymbolRun(id, SymbolShape.INFO));
      content.put(id, RunContent.info(F10, Color.GRAY, "Trailing twelve months",
                                      "Net revenue retention"));
      run(cell, " 112%", F10, false);
      ResolvedRun found = null;

      for(ResolvedRun r : firstLine(layout(400)).getRuns()) {
         if("symbol".equals(r.getKind())) {
            found = r;
         }
      }

      assertNotNull(found);
      assertEquals(SymbolShape.INFO.svgPath(), found.getPath());
      assertEquals("Trailing twelve months", found.getTooltip());
      assertEquals("Net revenue retention", found.getLabel());
      JsonNode json = new ObjectMapper().valueToTree(layout(400));
      boolean seen = false;

      for(JsonNode r : json.get("cells").get(0).get("lines").get(0).get("runs")) {
         if(r.has("kind") && "symbol".equals(r.get("kind").asText())) {
            assertEquals("Trailing twelve months", r.get("tooltip").asText());
            assertEquals("Net revenue retention", r.get("label").asText());
            seen = true;
         }
      }

      assertTrue(seen);
   }
}
