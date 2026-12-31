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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Where a progress bar sits: a fixed bar is its width, a Fill bar takes the rest of its line,
 * and every bar is centred on its line.
 */
@Tag("core")
class RichTitleProgressLayoutTest {
   private static final Font F8 = new Font("Dialog", Font.PLAIN, 8);
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final Font F20 = new Font("Dialog", Font.PLAIN, 20);
   private static final Font F22 = new Font("Dialog", Font.BOLD, 22);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final Color FILL = new Color(0x0490FF);
   private static final Color TRACK = new Color(0xE4E3E0);
   // a bar's fixed width when it takes the rest of its line
   private static final int REST = 0;

   @Test
   void aFillBarTakesTheRestOfItsLine() {
      Doc d = Doc.fill(TitleColumn.Align.START);
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "72%", F12);
      d.bar(cell, REST, 8, 0.72);

      ResolvedRichTitle rt = d.layout(300);
      ResolvedLine line = line(rt, 0);
      ResolvedRun bar = onlyBar(rt);

      assertEquals("progress", bar.getKind());
      assertEquals(27, bar.getX(), "after the text and the bar's set-off");
      assertEquals(273, bar.getWidth());
      assertEquals(4, bar.getTop());
      assertEquals(8, bar.getHeight());
      assertEquals(197, bar.getFillWidth(), "0.72 of the drawn width");
      assertEquals(FILL, bar.getAwtColor());
      assertEquals(TRACK, bar.getAwtTrack());
      assertEquals(300, line.getWidth());
      assertEquals(16, line.getHeight());
      assertEquals(12, line.getAscent());
   }

   @Test
   void theBoardLineSharesItsWidthWithTheText() {
      Doc d = board(REST);
      ResolvedRichTitle rt = d.layout(400);
      List<ResolvedRun> runs = line(rt, 0).getRuns();

      assertEquals(3, runs.size());
      assertEquals(0, runs.get(0).getX());
      assertEquals(18, runs.get(0).getWidth());
      assertEquals(27, runs.get(1).getX());
      assertEquals(400 - 18 - 72 - 2 * 9, runs.get(1).getWidth());
      assertEquals(328, runs.get(2).getX());
      assertEquals(400, runs.get(2).getX() + runs.get(2).getWidth(), "the text ends at the edge");
      assertEquals("72%", runs.get(0).getText());
      assertEquals("Target $3.2M", runs.get(2).getText());
   }

   @Test
   void aFillBarLaysOutAsAFixedBarOfItsWidth() {
      int width = onlyBar(board(REST).layout(400)).getWidth();

      assertEquals(boxes(board(width).layout(400)), boxes(board(REST).layout(400)));
   }

   @Test
   void aFixedBarIsItsWidth() {
      Doc d = Doc.fill(TitleColumn.Align.START);
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "72%", F12);
      d.bar(cell, 96, 8, 0.72);
      ResolvedRichTitle rt = d.layout(300);

      assertEquals(27, onlyBar(rt).getX());
      assertEquals(96, onlyBar(rt).getWidth());
      assertEquals(123, line(rt, 0).getWidth(), "a fixed bar never grows");

      for(int fixed : new int[] { 40, 96, 120, 200 }) {
         Doc alone = Doc.fill(TitleColumn.Align.START);
         alone.bar(alone.cell(0, 0), fixed, 8, 0.5);
         ResolvedRun bar = onlyBar(alone.layout(400));
         assertEquals(fixed, bar.getWidth(), "fixed " + fixed);
         assertEquals(8, bar.getHeight(), "fixed " + fixed);
      }

      Doc tall = Doc.fill(TitleColumn.Align.START);
      tall.bar(tall.cell(0, 0), 120, 16, 0.5);
      ResolvedRun bar = onlyBar(tall.layout(400));
      assertEquals(120, bar.getWidth());
      assertEquals(16, bar.getHeight());
   }

   @Test
   void theBarIsItsHeightCentredOnItsLine() {
      for(int h : new int[] { 2, 5, 8, 16 }) {
         Doc d = Doc.fill(TitleColumn.Align.START);
         d.bar(d.cell(0, 0), 96, h, 0.5);
         ResolvedRichTitle rt = d.layout(400);
         ResolvedRun bar = onlyBar(rt);

         assertEquals(h, bar.getHeight(), "height " + h);
         assertEquals((16 - h) / 2, bar.getTop(), "height " + h);
         assertEquals(16, line(rt, 0).getHeight(), "one text line tall, height " + h);
      }
   }

   @Test
   void aFillBarAloneSpansItsCell() {
      Doc d = Doc.fill(TitleColumn.Align.START);
      d.bar(d.cell(0, 0), REST, 8, 0.5);
      ResolvedRichTitle rt = d.layout(400);

      assertEquals(0, line(rt, 0).getX());
      assertEquals(0, onlyBar(rt).getX());
      assertEquals(400, onlyBar(rt).getWidth());
      assertEquals(200, onlyBar(rt).getFillWidth());

      Doc padded = Doc.fill(TitleColumn.Align.START);
      TitleCell cell = padded.cell(0, 0);
      CellBox box = new CellBox();
      box.setPadding(new Insets(2, 8, 2, 8));
      cell.setBox(box);
      padded.bar(cell, REST, 8, 0.5);
      ResolvedRichTitle inner = padded.layout(400);

      assertEquals(8, line(inner, 0).getX());
      assertEquals(384, onlyBar(inner).getWidth(), "the cell's inner width");
   }

   @Test
   void anAutoColumnKeepsAFillBarAtItsMinimum() {
      Doc d = new Doc().col(TitleColumn.Width.AUTO, TitleColumn.Align.START)
         .col(TitleColumn.Width.FILL, TitleColumn.Align.START).row().row();
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "72%", F12);
      d.bar(cell, REST, 8, 0.72);
      d.text(d.cell(0, 1), "Revenue", F12);
      ResolvedRichTitle rt = d.layout(400);

      assertEquals(40, onlyBar(rt).getWidth(), "as wide as its content");
      assertEquals(29, onlyBar(rt).getFillWidth());

      // another cell widens the column
      d.text(d.cell(1, 0), "Quota attainment so far", F12);
      ResolvedRichTitle wide = d.layout(400);

      assertEquals(138, wide.getColumnWidths()[0]);
      assertEquals(138 - 27, onlyBar(wide).getWidth());
   }

   @Test
   void twoFillBarsShareTheRest() {
      Doc d = twoBars();
      List<ResolvedRun> runs = line(d.layout(300), 0).getRuns();

      assertEquals(135, runs.get(0).getWidth());
      assertEquals(0, runs.get(0).getX());
      assertEquals(144, runs.get(1).getX());
      assertEquals(165, runs.get(2).getX());
      assertEquals(135, runs.get(2).getWidth());

      List<ResolvedRun> odd = line(twoBars().layout(301), 0).getRuns();
      assertEquals(135, odd.get(0).getWidth());
      assertEquals(136, odd.get(2).getWidth(), "the last takes the remainder");
      assertEquals(301, odd.get(2).getX() + odd.get(2).getWidth());
   }

   @Test
   void onlyAFillBarGrowsBesideAFixedOne() {
      Doc d = Doc.fill(TitleColumn.Align.START);
      TitleCell cell = d.cell(0, 0);
      d.bar(cell, 96, 8, 0.5);
      d.bar(cell, REST, 8, 0.5);
      List<ResolvedRun> runs = line(d.layout(300), 0).getRuns();

      assertEquals(96, runs.get(0).getWidth());
      assertEquals(105, runs.get(1).getX());
      assertEquals(195, runs.get(1).getWidth());
   }

   @Test
   void growthStopsAtTheLaneEnd() {
      Doc d = overflowing(200);
      ResolvedRichTitle rt = d.layout(300);
      ResolvedCell cell = cell(rt, 0, 1);
      ResolvedRun bar = onlyBar(rt);

      assertEquals(216, cell.getX());
      assertEquals(120, rt.getColumnWidths()[1], "premise: the column reaches past the lane");
      assertEquals(84, cell.getWidth());
      assertEquals(84, bar.getWidth());
      assertEquals(300, cell.getX() + cell.getLines().get(0).getX() + bar.getX() + bar.getWidth());
   }

   @Test
   void growthStopsShortOfTheLead() {
      Doc d = Doc.fill(TitleColumn.Align.START).row();
      TitleCell top = d.cell(0, 0);
      d.text(top, "72%", F12);
      d.bar(top, REST, 8, 0.5);
      TitleCell below = d.cell(1, 0);
      d.text(below, "72%", F12);
      d.bar(below, REST, 8, 0.5);
      // the lead reaches the first row only
      ResolvedRichTitle rt = d.layout(300, 50, 20);

      assertEquals(250, right(rt, 0), "short of the lead");
      assertEquals(300, right(rt, 1), "below the lead, the lane's end");

      // an auto column that reaches past the lead stops its bar there
      ResolvedRichTitle auto = overflowing(150).layout(300, 30, 20);
      assertEquals(270, right(auto, 1));
      assertEquals(286, right(overflowing(150).layout(300, 0, 0), 1), "premise: without the lead");
   }

   @Test
   void theBarIsCentredOnTheTallestTextOfItsLine() {
      Doc d = Doc.fill(TitleColumn.Align.START);
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "72%", F22);
      d.bar(cell, REST, 8, 0.72);
      d.text(cell, "Target", F12);
      ResolvedRichTitle rt = d.layout(400);
      ResolvedLine line = line(rt, 0);
      ResolvedRun bar = onlyBar(rt);

      assertEquals(26, line.getHeight());
      assertEquals(9, bar.getTop());
      assertEquals(line.getHeight() / 2.0, bar.getTop() + bar.getHeight() / 2.0, 0.5);
   }

   @Test
   void aTallBarGrowsTheLineAndMovesTheRowsBelow() {
      Doc alone = Doc.fill(TitleColumn.Align.START);
      alone.bar(alone.cell(0, 0), REST, 40, 16, 0.5, F8, FILL);
      ResolvedRichTitle rt = alone.layout(400);
      assertEquals(16, line(rt, 0).getHeight(), "taller than an 8 px font's 12 px line");
      assertEquals(0, onlyBar(rt).getTop());

      ResolvedRichTitle with = tallBarOverARow(true).layout(400);
      ResolvedRichTitle without = tallBarOverARow(false).layout(400);

      assertEquals(14, without.getRowHeights()[0], "premise: a 10 px text line");
      assertEquals(16, with.getRowHeights()[0]);
      assertEquals(0, onlyBar(with).getTop());
      assertEquals(line(without, 0).getRuns().get(0).getTop(),
                   line(with, 0).getRuns().get(0).getTop(), "the text keeps its baseline");
      assertEquals(cell(without, 1, 0).getY() + 2, cell(with, 1, 0).getY());
   }

   @Test
   void aBarAloneIsOneTextLineTall() {
      Doc text = Doc.fill(TitleColumn.Align.START);
      text.text(text.cell(0, 0), "x", F12);
      int lineH = text.layout(400).getRowHeights()[0];

      for(int fixed : new int[] { REST, 96 }) {
         Doc d = Doc.fill(TitleColumn.Align.START);
         d.bar(d.cell(0, 0), fixed, 8, 0.5);
         assertEquals(lineH, d.layout(400).getRowHeights()[0], "fixed " + fixed);
      }
   }

   @Test
   void aFixedBarMovesWithTheCellAlignmentAsATextOfItsWidth() {
      int[] expected = { 0, 152, 304 };
      TitleColumn.Align[] aligns = {
         TitleColumn.Align.START, TitleColumn.Align.CENTER, TitleColumn.Align.END };

      for(int i = 0; i < aligns.length; i++) {
         Doc bar = Doc.fill(aligns[i]);
         bar.bar(bar.cell(0, 0), 96, 8, 0.5);
         Doc text = Doc.fill(aligns[i]);
         text.text(text.cell(0, 0), "abcdefghijklmnop", F12);
         ResolvedLine barLine = line(bar.layout(400), 0);
         ResolvedLine textLine = line(text.layout(400), 0);

         assertEquals(expected[i], barLine.getX(), aligns[i].name());
         assertEquals(textLine.getX(), barLine.getX(), aligns[i].name());
         assertEquals(textLine.getWidth(), barLine.getWidth(), aligns[i].name());
      }
   }

   @Test
   void aBarIsSetOffByItsFontsBadgeGap() {
      Doc d = Doc.fill(TitleColumn.Align.START);
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "A", F12);
      d.bar(cell, 96, 40, 8, 0.5, F20, FILL);
      TextRun after = d.text(cell, "B", F12);
      after.setSpaceBefore(true);
      List<ResolvedRun> runs = line(d.layout(400), 0).getRuns();

      assertEquals(6 + 15, runs.get(1).getX(), "0.75 em of the bar's 20 px font");
      assertEquals(6 + 15 + 96 + 15, runs.get(2).getX(), "a Space before adds nothing");
   }

   @Test
   void theFillIsItsShareOfTheDrawnWidth() {
      assertEquals(197, fillAlone(REST, 273, 0.72));
      assertEquals(69, fillAlone(96, 400, 0.72));
      assertEquals(0, fillAlone(96, 400, 0));
      assertEquals(96, fillAlone(96, 400, 1));
      assertEquals(21, fillAlone(REST, 41, 0.5), "a half pixel rounds up");
      assertEquals(41, fillAlone(REST, 41, 1));
   }

   @Test
   void aBarWithoutContentTakesNoSpace() {
      Doc hidden = board(REST);
      hidden.content.remove(hidden.barId);
      Doc deleted = new Doc().col(TitleColumn.Width.FILL, TitleColumn.Align.START).row();
      TitleCell cell = deleted.cell(0, 0);
      deleted.text(cell, "72%", F12);
      deleted.text(cell, "Target $3.2M", F12);

      for(int width : new int[] { 400, 100, 60 }) {
         assertEquals(boxes(deleted.layout(width)), boxes(hidden.layout(width)), "width " + width);
      }
   }

   @Test
   void scaledSizesAreUsedAsGiven() {
      Doc d = new Doc().col(TitleColumn.Width.AUTO, TitleColumn.Align.START).row();
      d.bar(d.cell(0, 0), REST, 20, 24, 0.5, F12, FILL);
      ResolvedRichTitle rt = d.layout(400);

      assertEquals(20, onlyBar(rt).getWidth(), "a half-scale minimum");
      assertEquals(24, onlyBar(rt).getHeight(), "a double-scale height");
      assertEquals(24, line(rt, 0).getHeight());
      assertEquals(0, onlyBar(rt).getTop());
   }

   // the fill width of a bar alone in a Fill column
   private static int fillAlone(int fixed, int width, double fraction) {
      Doc d = Doc.fill(TitleColumn.Align.START);
      d.bar(d.cell(0, 0), fixed, 8, fraction);
      return onlyBar(d.layout(width)).getFillWidth();
   }

   // "72%", a bar and "Target $3.2M" on one line of a Fill column
   private static Doc board(int fixed) {
      Doc d = Doc.fill(TitleColumn.Align.START);
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "72%", F12);
      d.barId = d.bar(cell, fixed, 8, 0.72).getId();
      d.text(cell, "Target $3.2M", F12);
      return d;
   }

   // two Fill bars either side of "vs"
   private static Doc twoBars() {
      Doc d = Doc.fill(TitleColumn.Align.START);
      TitleCell cell = d.cell(0, 0);
      d.bar(cell, REST, 8, 0.5);
      d.text(cell, "vs", F12);
      d.bar(cell, REST, 8, 0.5);
      return d;
   }

   // an auto column of the given width, then one made 120 wide by the row below the bar's
   private static Doc overflowing(int first) {
      Doc d = new Doc().col(TitleColumn.Width.AUTO, TitleColumn.Align.START)
         .col(TitleColumn.Width.AUTO, TitleColumn.Align.START).row().row();
      d.text(d.cell(0, 0), "x".repeat(first / 5), F10);
      d.bar(d.cell(0, 1), REST, 8, 0.5);
      d.text(d.cell(1, 1), "y".repeat(20), F12);
      return d;
   }

   // a 10 px text with or without a 16 px bar, over a second row
   private static Doc tallBarOverARow(boolean bar) {
      Doc d = Doc.fill(TitleColumn.Align.START).row();
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "Quota", F10);

      if(bar) {
         d.bar(cell, REST, 40, 16, 0.5, F10, FILL);
      }

      d.text(d.cell(1, 0), "Next", F10);
      return d;
   }

   private static ResolvedLine line(ResolvedRichTitle rt, int cellIndex) {
      return rt.getCells().get(cellIndex).getLines().get(0);
   }

   private static ResolvedCell cell(ResolvedRichTitle rt, int r, int c) {
      return rt.getCells().stream().filter(x -> x.getRow() == r && x.getCol() == c)
         .findFirst().orElseThrow();
   }

   private static List<ResolvedRun> bars(ResolvedRichTitle rt) {
      List<ResolvedRun> bars = new ArrayList<>();

      for(ResolvedCell cell : rt.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("progress".equals(run.getKind())) {
                  bars.add(run);
               }
            }
         }
      }

      return bars;
   }

   private static ResolvedRun onlyBar(ResolvedRichTitle rt) {
      List<ResolvedRun> bars = bars(rt);
      assertEquals(1, bars.size(), "one bar");
      return bars.get(0);
   }

   // the right edge of the bar in the cell at the given index, in the content box
   private static int right(ResolvedRichTitle rt, int cellIndex) {
      ResolvedCell cell = rt.getCells().get(cellIndex);
      ResolvedLine line = cell.getLines().get(0);

      for(ResolvedRun run : line.getRuns()) {
         if("progress".equals(run.getKind())) {
            return cell.getX() + line.getX() + run.getX() + run.getWidth();
         }
      }

      return fail("no bar");
   }

   // every cell, line and run box, in order
   static List<String> boxes(ResolvedRichTitle rt) {
      List<String> list = new ArrayList<>();
      list.add("rows " + Arrays.toString(rt.getRowHeights()) + " cols " +
               Arrays.toString(rt.getColumnWidths()) + " shortened " + rt.isShortened());

      for(ResolvedCell cell : rt.getCells()) {
         list.add("cell " + cell.getRow() + "," + cell.getCol() + " " + cell.getX() + "," +
                  cell.getY() + " " + cell.getWidth() + "x" + cell.getHeight());

         for(ResolvedLine line : cell.getLines()) {
            list.add(" line " + line.getX() + "," + line.getTop() + " " + line.getWidth() + "x" +
                     line.getHeight() + " a" + line.getAscent());

            for(ResolvedRun run : line.getRuns()) {
               list.add("  " + run.getKind() + " '" + run.getText() + "' " + run.getX() + "," +
                        run.getTop() + " " + run.getWidth() + "x" + run.getHeight() + " " +
                        run.getAwtFont().getSize2D() + " fill " + run.getFillWidth());
            }
         }
      }

      return list;
   }

   // one title and its content, built run by run
   private static final class Doc {
      // a title of one Fill column and one row
      static Doc fill(TitleColumn.Align align) {
         return new Doc().col(TitleColumn.Width.FILL, align).row();
      }

      Doc col(TitleColumn.Width w, TitleColumn.Align a) {
         title.getColumns().add(new TitleColumn(w, a));
         return this;
      }

      Doc row() {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         return this;
      }

      TitleCell cell(int r, int c) {
         TitleCell cell = new TitleCell(r, c);
         title.getCells().add(cell);
         return cell;
      }

      TextRun text(TitleCell cell, String text, Font font) {
         String id = "r" + nextId++;
         TextRun run = new TextRun(id, text);
         cell.getRuns().add(run);
         content.put(id, new RunContent(text, font, Color.BLACK));
         return run;
      }

      ProgressRun bar(TitleCell cell, int fixed, int height, double fraction) {
         return bar(cell, fixed, ProgressRun.FILL_MIN_WIDTH, height, fraction, F12, FILL);
      }

      // a fixed bar's least width is its width
      ProgressRun bar(TitleCell cell, int fixed, int min, int height, double fraction, Font font,
                      Color fill)
      {
         String id = "r" + nextId++;
         ProgressRun run = new ProgressRun(id, "72", "100");
         cell.getRuns().add(run);
         content.put(id, RunContent.progress(font, fill, new ProgressBar(
            fixed, fixed > 0 ? fixed : min, height, TRACK, fraction)));
         return run;
      }

      ResolvedRichTitle layout(int width) {
         return RichTitleLayout.layout(title, content, width, M);
      }

      ResolvedRichTitle layout(int width, int lead, int reach) {
         return RichTitleLayout.layout(title, content, width, M, false, lead, reach);
      }

      final RichTitle title = new RichTitle();
      final Map<String, RunContent> content = new HashMap<>();
      String barId;
      private int nextId = 1;
   }
}
