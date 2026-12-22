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
import java.awt.Graphics2D;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A too-narrow line gives way: a Fill bar is at its minimum while the line fits, then the bar
 * goes before any text is cut, any value shrinks, or any symbol or badge drops.
 */
@Tag("core")
class RichTitleProgressFitTest {
   private static final Font F8 = new Font("Dialog", Font.PLAIN, 8);
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final Font F30 = new Font("Dialog", Font.PLAIN, 30);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final Color FILL = new Color(0x0490FF);
   private static final Color TRACK = new Color(0xE4E3E0);
   private static final Color PILL = new Color(0xE0F5F3);
   private static final String MORE = "+{0} more";
   private static final int REST = 0;

   @Test
   void aFillBarNarrowsToItsMinimumBeforeAnythingElseGives() {
      int[][] cases = { { 308, 200 }, { 149, 41 }, { 148, 40 } };

      for(int[] c : cases) {
         ResolvedRichTitle rt = board(REST).layout(c[0]);
         ResolvedLine line = firstLine(rt);

         assertEquals(c[1], onlyBar(rt).getWidth(), "width " + c[0]);
         assertEquals(List.of("72%", "Target $3.2M"), texts(line), "width " + c[0]);
         assertEquals(List.of(12f, 12f), sizes(line), "width " + c[0]);
         assertFalse(rt.isShortened(), "width " + c[0]);
      }
   }

   @Test
   void belowItsMinimumTheBarGoesAndTheTextIsUncut() {
      ResolvedRichTitle rt = board(REST).layout(147);

      assertTrue(bars(rt).isEmpty());
      assertEquals(List.of("72%", "Target $3.2M"), texts(firstLine(rt)));
      assertEquals(boxes(deletedBoard().layout(147)), boxes(rt), "as if the bar were deleted");
   }

   @Test
   void textThatStillDoesNotFitFitsAsIfTheBarWereDeleted() {
      for(int width : new int[] { 89, 60, 30 }) {
         ResolvedRichTitle rt = board(REST).layout(width);

         assertTrue(bars(rt).isEmpty(), "width " + width);
         assertTrue(rt.isShortened(), "width " + width);
         assertEquals(boxes(deletedBoard().layout(width)), boxes(rt), "width " + width);
      }

      assertEquals(List.of("72%", "Target\u2026"), texts(firstLine(board(REST).layout(60))));
   }

   @Test
   void aFixedBarStaysWhileItFitsAndIsNeverNarrowed() {
      ResolvedRichTitle fits = board(96).layout(204);
      assertEquals(96, onlyBar(fits).getWidth());
      assertEquals(List.of("72%", "Target $3.2M"), texts(firstLine(fits)));

      ResolvedRichTitle over = board(96).layout(203);
      assertTrue(bars(over).isEmpty());
      assertEquals(List.of("72%", "Target $3.2M"), texts(firstLine(over)));
      assertFalse(over.isShortened());
   }

   @Test
   void noTextIsCutWhileABarIsDrawn() {
      for(int fixed : new int[] { REST, 96 }) {
         for(int width = 20; width <= 420; width++) {
            ResolvedRichTitle rt = board(fixed).layout(width);
            ResolvedLine line = firstLine(rt);
            boolean cut = !texts(line).equals(List.of("72%", "Target $3.2M")) ||
               !sizes(line).equals(List.of(12f, 12f));

            for(ResolvedRun bar : bars(rt)) {
               assertFalse(cut, "fixed " + fixed + " width " + width);

               if(fixed > 0) {
                  assertEquals(fixed, bar.getWidth(), "width " + width);
               }
               else {
                  assertTrue(bar.getWidth() >= 40, "width " + width);
               }
            }
         }
      }
   }

   @Test
   void theWorkedWidthsDropTheBarAndKeepTheText() {
      Doc short60 = Doc.fill();
      TitleCell cell = short60.cell(0, 0);
      short60.text(cell, "72%", F12);
      short60.bar(cell, REST, 8);
      ResolvedRichTitle rt = short60.layout(60);
      assertTrue(bars(rt).isEmpty());
      assertEquals(List.of("72%"), texts(firstLine(rt)));
      assertEquals(16, firstLine(rt).getHeight());

      Doc label = Doc.fill();
      TitleCell lc = label.cell(0, 0);
      label.text(lc, "Quota attainment", F12);
      label.bar(lc, REST, 8);
      ResolvedRichTitle lrt = label.layout(100);
      assertTrue(bars(lrt).isEmpty());
      assertEquals(List.of("Quota attainment"), texts(firstLine(lrt)));

      Doc fixed = Doc.fill();
      TitleCell fc = fixed.cell(0, 0);
      fixed.text(fc, "72%", F12);
      fixed.bar(fc, 96, 8);
      assertEquals(96, onlyBar(fixed.layout(123)).getWidth());
      assertTrue(bars(fixed.layout(120)).isEmpty());
   }

   @Test
   void theBarGoesBeforeAValueShrinks() {
      Doc withBar = Doc.fill();
      TitleCell cell = withBar.cell(0, 0);
      withBar.value(cell, "$4.82M", "$5M", F30, 10);
      withBar.bar(cell, REST, 8);
      ResolvedLine line = firstLine(withBar.layout(100));

      assertEquals(List.of("$4.82M"), texts(line));
      assertEquals(30f, sizes(line).get(0), "the value keeps its size");

      // a badge in the bar's place stays while the value shrinks
      Doc withBadge = Doc.fill();
      TitleCell bc = withBadge.cell(0, 0);
      withBadge.value(bc, "$4.82M", "$5M", F30, 10);
      withBadge.badge(bc, "OK");
      ResolvedLine badged = firstLine(withBadge.layout(100));

      assertEquals(Arrays.asList(null, "badge"), kinds(badged));
      assertEquals(21f, sizes(badged).get(0));
   }

   @Test
   void theBarGoesBeforeAnySymbolOrBadge() {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      d.symbol(cell, SymbolShape.UP);
      d.text(cell, "Sales", F12);
      d.badge(cell, "OK");
      d.bar(cell, REST, 8);
      assertEquals(40, onlyBar(d.layout(126)).getWidth(), "premise: all four fit at 126");
      assertTrue(bars(d.layout(125)).isEmpty());
      ResolvedLine line = firstLine(d.layout(100));

      assertEquals(Arrays.asList("symbol", null, "badge"), kinds(line));
      assertEquals("Sales", line.getRuns().get(1).getText());

      // a bar before the badge still goes first
      Doc before = Doc.fill();
      TitleCell bc = before.cell(0, 0);
      before.bar(bc, REST, 8);
      before.badge(bc, "OK");
      assertEquals(Collections.singletonList("badge"), kinds(firstLine(before.layout(60))));

      // and before an info symbol
      Doc info = Doc.fill();
      TitleCell ic = info.cell(0, 0);
      info.text(ic, "Revenue", F12);
      info.info(ic, "About revenue");
      info.bar(ic, REST, 8);
      ResolvedLine il = firstLine(info.layout(70));
      assertEquals(Arrays.asList(null, "symbol"), kinds(il));
      assertEquals("Revenue", il.getRuns().get(0).getText());
   }

   @Test
   void theLastBarGoesFirst() {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      d.bar(cell, REST, 8);
      d.text(cell, "vs", F12);
      d.bar(cell, REST, 8);
      ResolvedLine line = firstLine(d.layout(100));

      assertEquals(Arrays.asList("progress", null), kinds(line));
      assertEquals(0, line.getRuns().get(0).getX());
      assertEquals(79, line.getRuns().get(0).getWidth(), "the kept bar takes the rest");
      assertEquals(88, line.getRuns().get(1).getX());
   }

   @Test
   void aKeyGivesWayInItsOwnStepBeforeTheBarIsTested() {
      int natural = firstLine(keyAndBar().layout(1000)).getRuns().get(0).getWidth();
      ResolvedRichTitle rt = keyAndBar().layout(natural + 9 + 40 - 1);
      ResolvedLine line = firstLine(rt);
      ResolvedRun key = line.getRuns().get(0);

      assertEquals("key", key.getKind());
      assertNotNull(key.getMore(), "the key narrowed");
      assertTrue(key.getWidth() < natural);
      assertEquals(1, bars(rt).size(), "the bar stays");
      assertTrue(onlyBar(rt).getWidth() >= 40);
   }

   @Test
   void droppingABarKeepsTheLinesHeightAndBaseline() {
      ResolvedRichTitle wide = tallBar().layout(400);
      ResolvedRichTitle narrow = tallBar().layout(50);
      ResolvedLine was = firstLine(wide);
      ResolvedLine is = firstLine(narrow);

      assertEquals(1, bars(wide).size(), "premise: drawn when wide");
      assertTrue(bars(narrow).isEmpty());
      assertEquals(16, was.getHeight());
      assertEquals(16, is.getHeight());
      assertEquals(was.getAscent(), is.getAscent());
      assertEquals(was.getRuns().get(0).getTop(), is.getRuns().get(0).getTop());
      assertEquals(16, narrow.getRowHeights()[0]);

      ResolvedLine board = firstLine(board(REST).layout(147));
      assertEquals(16, board.getHeight());
      assertEquals(12, board.getAscent());
   }

   @Test
   void onlyADroppedBarIsNotShortened() {
      assertFalse(board(REST).layout(147).isShortened());
      assertFalse(board(96).layout(150).isShortened());
      assertTrue(board(REST).layout(60).isShortened(), "a cut text is");

      Doc alone = Doc.fill();
      alone.bar(alone.cell(0, 0), 96, 8);
      ResolvedRichTitle rt = alone.layout(30);
      assertTrue(bars(rt).isEmpty());
      assertFalse(rt.isShortened());
   }

   @Test
   void aWrapBreaksBeforeABar() {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      cell.setMaxLines(2);
      d.text(cell, "Quota attainment", F12);
      d.bar(cell, REST, 8);
      ResolvedCell rc = d.layout(120).getCells().get(0);

      assertEquals(2, rc.getLines().size());
      assertEquals(List.of("Quota attainment"), texts(rc.getLines().get(0)));
      assertEquals(Collections.singletonList("progress"), kinds(rc.getLines().get(1)));
      assertEquals(120, rc.getLines().get(1).getRuns().get(0).getWidth(),
                   "the bar takes the line it lands on");
   }

   @Test
   void aWrapBreaksAfterABar() {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      cell.setMaxLines(2);
      d.bar(cell, REST, 8);
      d.text(cell, "Attainment", F12);
      ResolvedCell rc = d.layout(100).getCells().get(0);

      assertEquals(2, rc.getLines().size());
      assertEquals(Collections.singletonList("progress"), kinds(rc.getLines().get(0)));
      assertEquals(100, rc.getLines().get(0).getRuns().get(0).getWidth());
      assertEquals(List.of("Attainment"), texts(rc.getLines().get(1)));
   }

   @Test
   void aBarTakesTheRestOfTheLineItWrapsOnto() {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      cell.setMaxLines(2);
      d.text(cell, "Quota attainment so far", F12);
      d.bar(cell, REST, 8);
      ResolvedRichTitle rt = d.layout(120);
      ResolvedCell rc = rt.getCells().get(0);

      assertEquals(2, rc.getLines().size());
      assertEquals(List.of("Quota attainment"), texts(rc.getLines().get(0)));
      ResolvedLine two = rc.getLines().get(1);
      assertEquals(Arrays.asList(null, "progress"), kinds(two));
      assertEquals("so far", two.getRuns().get(0).getText());
      assertEquals(45, two.getRuns().get(1).getX());
      assertEquals(75, two.getRuns().get(1).getWidth());
      assertEquals(1, bars(rt).size(), "never split");
   }

   @Test
   void wrapDecidesWithTheBarsMeasuredWidth() {
      for(int fixed : new int[] { REST, 40 }) {
         Doc d = Doc.fill();
         TitleCell cell = d.cell(0, 0);
         cell.setMaxLines(2);
         d.text(cell, "Quota attainment", F12);
         d.bar(cell, fixed, 8);

         assertEquals(1, d.layout(145).getCells().get(0).getLines().size(), "fixed " + fixed);
         assertEquals(2, d.layout(144).getCells().get(0).getLines().size(), "fixed " + fixed);
      }
   }

   @Test
   void hideWhenNarrowDecidesWithTheBarsMeasuredWidth() {
      for(int fixed : new int[] { REST, 40 }) {
         Doc d = new Doc().col(TitleColumn.Width.FILL, TitleColumn.Align.START)
            .col(TitleColumn.Width.AUTO, TitleColumn.Align.END).row();
         d.text(d.cell(0, 0), "Quota", F12);
         TitleCell marked = d.cell(0, 1);
         marked.setHideWhenNarrow(true);
         d.text(marked, "72%", F12);
         d.bar(marked, fixed, 8);

         assertEquals(2, d.layout(113).getCells().size(), "fixed " + fixed);
         assertEquals(40, onlyBar(d.layout(113)).getWidth(), "fixed " + fixed);
         assertEquals(1, d.layout(112).getCells().size(), "fixed " + fixed);
      }
   }

   // "72%", a bar and "Target $3.2M" on one line of a Fill column
   private static Doc board(int fixed) {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "72%", F12);
      d.bar(cell, fixed, 8);
      d.text(cell, "Target $3.2M", F12);
      return d;
   }

   private static Doc deletedBoard() {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "72%", F12);
      d.text(cell, "Target $3.2M", F12);
      return d;
   }

   // an 8 px text and a 16 px Fill bar in its font
   private static Doc tallBar() {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      d.text(cell, "Quota", F8);
      d.bar(cell, REST, ProgressRun.FILL_MIN_WIDTH, 16, F8);
      return d;
   }

   private static Doc keyAndBar() {
      Doc d = Doc.fill();
      TitleCell cell = d.cell(0, 0);
      String id = "k" + d.nextId++;
      cell.getRuns().add(new KeyRun(id));
      d.content.put(id, RunContent.key(F12, Color.BLACK, squares("Alpha", "Beta", "Gamma"),
                                       MORE));
      d.bar(cell, REST, 8);
      return d;
   }

   private static KeyEntries squares(String... labels) {
      List<KeyEntry> entries = new ArrayList<>();

      for(String label : labels) {
         entries.add(new KeyEntry(label, new KeySwatch() {
            @Override
            public int width(int height) {
               return height;
            }

            @Override
            public void paint(Graphics2D g, int x, int y, int height) {
            }

            @Override
            public String svg(int height) {
               return "<svg/>";
            }
         }));
      }

      return new KeyEntries() {
         @Override
         public List<KeyEntry> entries() {
            return entries;
         }

         @Override
         public int total() {
            return entries.size();
         }

         @Override
         public int entryGap() {
            return 12;
         }
      };
   }

   private static ResolvedLine firstLine(ResolvedRichTitle rt) {
      return rt.getCells().get(0).getLines().get(0);
   }

   // the text of every text run
   private static List<String> texts(ResolvedLine line) {
      return line.getRuns().stream().filter(r -> r.getKind() == null)
         .map(ResolvedRun::getText).collect(Collectors.toList());
   }

   private static List<Float> sizes(ResolvedLine line) {
      return line.getRuns().stream().filter(r -> r.getKind() == null)
         .map(r -> r.getAwtFont().getSize2D()).collect(Collectors.toList());
   }

   private static List<String> kinds(ResolvedLine line) {
      return line.getRuns().stream().map(ResolvedRun::getKind).collect(Collectors.toList());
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

   // every cell, line and run box, in order
   private static List<String> boxes(ResolvedRichTitle rt) {
      List<String> list = new ArrayList<>();
      list.add("rows " + Arrays.toString(rt.getRowHeights()) + " shortened " + rt.isShortened());

      for(ResolvedCell cell : rt.getCells()) {
         list.add("cell " + cell.getX() + "," + cell.getY() + " " + cell.getWidth() + "x" +
                  cell.getHeight());

         for(ResolvedLine line : cell.getLines()) {
            list.add(" line " + line.getX() + "," + line.getTop() + " " + line.getWidth() + "x" +
                     line.getHeight() + " a" + line.getAscent());

            for(ResolvedRun run : line.getRuns()) {
               list.add("  " + run.getKind() + " '" + run.getText() + "' " + run.getX() + "," +
                        run.getTop() + " " + run.getWidth() + "x" + run.getHeight() + " " +
                        run.getAwtFont().getSize2D());
            }
         }
      }

      return list;
   }

   // one title and its content, built run by run
   private static final class Doc {
      // a title of one Fill column and one row
      static Doc fill() {
         return new Doc().col(TitleColumn.Width.FILL, TitleColumn.Align.START).row();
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

      void text(TitleCell cell, String text, Font font) {
         String id = "r" + nextId++;
         cell.getRuns().add(new TextRun(id, text));
         content.put(id, new RunContent(text, font, Color.BLACK));
      }

      void value(TitleCell cell, String text, String compact, Font font, float floor) {
         String id = "r" + nextId++;
         TextRun run = new TextRun(id, text);
         run.setValueRun(true);
         cell.getRuns().add(run);
         content.put(id, RunContent.value(text, compact, font, Color.BLACK, floor));
      }

      void symbol(TitleCell cell, SymbolShape shape) {
         String id = "r" + nextId++;
         cell.getRuns().add(new SymbolRun(id, shape));
         content.put(id, RunContent.symbol(shape, F12, Color.BLACK));
      }

      void info(TitleCell cell, String tooltip) {
         String id = "r" + nextId++;
         cell.getRuns().add(new SymbolRun(id, SymbolShape.INFO));
         content.put(id, RunContent.info(F12, Color.BLACK, tooltip, null));
      }

      void badge(TitleCell cell, String text) {
         String id = "r" + nextId++;
         cell.getRuns().add(new BadgeRun(id, text));
         content.put(id, RunContent.badge(text, F12, Color.BLACK, PILL, null));
      }

      void bar(TitleCell cell, int fixed, int height) {
         bar(cell, fixed, ProgressRun.FILL_MIN_WIDTH, height, F12);
      }

      // a fixed bar's least width is its width
      void bar(TitleCell cell, int fixed, int min, int height, Font font) {
         String id = "r" + nextId++;
         cell.getRuns().add(new ProgressRun(id, "72", "100"));
         content.put(id, RunContent.progress(font, FILL, new ProgressBar(
            fixed, fixed > 0 ? fixed : min, height, TRACK, 0.72)));
      }

      ResolvedRichTitle layout(int width) {
         return RichTitleLayout.layout(title, content, width, M);
      }

      final RichTitle title = new RichTitle();
      final Map<String, RunContent> content = new HashMap<>();
      int nextId = 1;
   }
}
