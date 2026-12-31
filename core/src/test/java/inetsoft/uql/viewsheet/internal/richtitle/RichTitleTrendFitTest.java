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

import java.util.*;

import static inetsoft.uql.viewsheet.internal.richtitle.IconTrendTitle.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A trend gives way first: it is drawn only where everything else is as it would be without it.
 */
@Tag("core")
class RichTitleTrendFitTest {
   private static final String LABEL = "New MRR";
   private static final String COMPARED = "vs previous month";

   // the rules at every width, against the same title without its trends
   @Test
   void aTrendNeverCostsAnythingElse() {
      titles().forEach((name, title) -> {
         // a step of 1 where nothing else varies
         sweep(name, title, 0, 0, true, 1);
         sweep(name, title, 0, 0, false, 3);
         sweep(name, title, 40, 0, true, 3);
         sweep(name, title, 0, 12, true, 5);
         sweep(name, title, 40, 12, false, 5);
      });
   }

   private static void sweep(String name, IconTrendTitle title, int lead, int inset,
                             boolean wholeValues, int step)
   {
      IconTrendTitle bare = title.withoutTrends();
      List<Integer> wider = null;
      boolean drawn = false;

      for(int width = 420; width > 0; width -= step) {
         String at = name + " at " + width + ", lead " + lead + ", inset " + inset;
         ResolvedRichTitle with = title.layout(width, lead, inset, wholeValues);
         ResolvedRichTitle without = bare.layout(width, lead, inset, wholeValues);
         List<Integer> trends = trends(with);
         drawn |= !trends.isEmpty();

         assertEquals(content(without, false), content(with, false), at);

         if(trends.isEmpty()) {
            assertEquals(content(without, true), content(with, true), at + ": places");
            assertEquals(without.isShortened(), with.isShortened(), at);
         }

         if(wider != null) {
            assertTrue(trends.size() <= wider.size(), at + ": a trend came back");

            if(trends.size() == 1 && wider.size() == 1) {
               assertTrue(trends.get(0) <= wider.get(0), at + ": a trend grew");
            }
         }

         wider = trends;
         assertEnds(at, with, width, lead, inset, wholeValues);
      }

      assertTrue(drawn, "premise: " + name + " has room for a trend");
   }

   private static void assertEnds(String at, ResolvedRichTitle title, int width, int lead,
                                  int inset, boolean wholeValues)
   {
      for(ResolvedCell cell : title.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               int end = line.getX() + run.getX() + run.getWidth();

               if("trend".equals(run.getKind())) {
                  int rowEnd = lead > 0 && cell.getRow() == 0 ? width - lead : width + inset;
                  assertTrue(end <= cell.getWidth(), at + ": a trend past its cell");
                  assertTrue(cell.getX() + end <= rowEnd, at + ": a trend past its row");
               }
               else if(wholeValues && run.getText().startsWith("$")) {
                  assertTrue(List.of(VALUE, COMPACT).contains(run.getText()),
                             at + ": " + run.getText());
                  assertTrue(end <= cell.getWidth(), at + ": a value past its cell");
               }
            }
         }
      }
   }

   // all but the trends; a text's line break and how far a bar grows only with the places
   private static String content(ResolvedRichTitle title, boolean places) {
      StringBuilder all = new StringBuilder();

      for(ResolvedCell cell : title.getCells()) {
         StringBuilder shown = new StringBuilder();
         int size = 0;

         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if("trend".equals(run.getKind())) {
                  continue;
               }

               int runSize = run.getAwtFont().getSize();

               if(run.getKind() != null || runSize != size) {
                  shown.append('|').append(run.getKind()).append(runSize).append(':');
                  size = run.getKind() == null ? runSize : 0;
               }

               shown.append(run.getText().replace(" ", ""));

               if("progress".equals(run.getKind())) {
                  shown.append(Math.min(40, run.getWidth()));
               }

               if(places) {
                  shown.append('@').append(cell.getX() + line.getX() + run.getX()).append(',')
                     .append(run.getWidth());
               }
            }
         }

         if(!shown.isEmpty()) {
            all.append(cell.getRow()).append(',').append(cell.getCol()).append(shown).append('\n');
         }
      }

      return all.toString();
   }

   private static Map<String, IconTrendTitle> titles() {
      Map<String, IconTrendTitle> titles = new LinkedHashMap<>();
      titles.put("one line", oneLine("F", FILL));
      titles.put("one line, fixed", oneLine("F", 80));
      titles.put("one line, Auto", oneLine("A", FILL));
      titles.put("one line, trend first",
                 new IconTrendTitle("F").cell(0, 0).trend(FILL).text(LABEL).value());
      titles.put("beside", card());
      titles.put("beside, two Auto columns", beside("AA", 80));
      titles.put("beside a Fill column", beside("FA", 80));
      titles.put("trend in the first column",
                 new IconTrendTitle("AA").cell(0, 0).trend(80).cell(0, 1).text(LABEL).value());
      titles.put("trend in a first Fill column",
                 new IconTrendTitle("FA").cell(0, 0).trend(FILL).cell(0, 1).text(LABEL).value());
      titles.put("own row", ownRow());
      titles.put("own row across a Fill column", below("AF", COMPARED, FILL));
      titles.put("own row across Auto columns", below("AA", COMPARED, FILL));
      titles.put("own row, fixed", below("AA", "vs prev", 80));
      titles.put("two in a column", twoRows("AA", 80, 80));
      titles.put("two in a column, one narrower", twoRows("FA", 80, 60));
      titles.put("two in a line",
                 new IconTrendTitle("F").cell(0, 0).value().trend(80).trend(40));
      titles.put("two in a line, both Fill",
                 new IconTrendTitle("F").cell(0, 0).value().trend(FILL).trend(FILL));
      titles.put("two columns", twoColumns());
      titles.put("one beside, one in its own row", new IconTrendTitle("AF").cell(0, 0).value()
         .cell(0, 1).trend(FILL).cell(1, 0, 1, 2).trend(FILL));
      titles.put("among marks", new IconTrendTitle("F").cell(0, 0).icon(true).text("MRR")
         .symbol().badge().bar(60).trend(FILL).value());
      titles.put("beside a Fill bar",
                 new IconTrendTitle("F").cell(0, 0).text("MRR").bar(FILL).trend(FILL));
      titles.put("beside a wrapping cell", new IconTrendTitle("FA").cell(0, 0)
         .text("Monthly recurring revenue of new customers").wrap().cell(0, 1).trend(80));
      titles.put("in a wrapping line", new IconTrendTitle("F").cell(0, 0)
         .text("Monthly recurring revenue").trend(80).wrap());
      titles.put("beside a hidden cell", new IconTrendTitle("FA").cell(0, 0).value().trend(60)
         .cell(0, 1).text("Updated 9:40").hideWhenNarrow());
      titles.put("in a hidden cell", new IconTrendTitle("FA").cell(0, 0).value()
         .cell(0, 1).trend(60).hideWhenNarrow());
      titles.put("beside a value that can't give way",
                 new IconTrendTitle("FA").cell(0, 0).smallValue().cell(0, 1).trend(80));
      titles.put("own line in a cell", new IconTrendTitle("F").cell(0, 0).text(LABEL).value()
         .onNewLine().trend(80).onNewLine());
      titles.put("after an icon and a badge",
                 new IconTrendTitle("A").cell(0, 0).icon(true).badge().trend(FILL));
      titles.put("after an arrow and a value",
                 new IconTrendTitle("A").cell(0, 0).symbol().value().trend(80));
      titles.put("after an icon and a bar",
                 new IconTrendTitle("A").cell(0, 0).icon(false).bar(60).trend(60));
      titles.put("after an icon and a Fill bar",
                 new IconTrendTitle("F").cell(0, 0).icon(false).bar(FILL).trend(FILL));
      titles.put("before an icon and a badge",
                 new IconTrendTitle("F").cell(0, 0).trend(FILL).icon(false).badge());
      titles.put("beside an icon and a badge", new IconTrendTitle("AA").cell(0, 0).icon(false)
         .badge().cell(0, 1).trend(80));
      return titles;
   }

   @Test
   void aFillTrendNarrowsToItsLeastWidthAndThenGoesWhole() {
      IconTrendTitle title = oneLine("F", FILL);

      // the texts take 228 and the trend's space 9
      for(int width = 277; width <= 420; width++) {
         assertEquals(List.of(width - 237), trends(title.layout(width)), "at " + width);
      }

      assertEquals(List.of(), trends(title.layout(276)));
      assertEquals(List.of(80), trends(oneLine("F", 80).layout(400)));
      assertEquals(List.of(80), trends(oneLine("F", 80).layout(317)));
      assertEquals(List.of(), trends(oneLine("F", 80).layout(316)), "a fixed one never narrows");
   }

   @Test
   void theTrendGoesThenTheComparisonThenTheValueShrinks() {
      for(IconTrendTitle title : List.of(oneLine("F", FILL), oneLine("A", FILL), card(),
                                         beside("FA", 80), beside("AA", 80)))
      {
         int trendGone = 0;
         int cut = 0;
         int shrunk = 0;

         for(int width = 420; width > 0; width--) {
            ResolvedRichTitle resolved = title.layout(width, 0, 0, true);
            trendGone = trendGone == 0 && trends(resolved).isEmpty() ? width : trendGone;
            cut = cut == 0 && resolved.isShortened() ? width : cut;
            shrunk = shrunk == 0 && valueSize(resolved) < 24 ? width : shrunk;
         }

         assertTrue(trendGone > cut, trendGone + " > " + cut);
         assertTrue(cut > shrunk, cut + " > " + shrunk);
         assertTrue(shrunk > 0);
      }
   }

   @Test
   void theWidthsOfTheGeneratedCard() {
      IconTrendTitle card = card();
      ResolvedRichTitle title = card.layout(194, 0, 0, true);
      assertEquals(List.of(40), trends(title));
      assertFalse(title.isShortened());

      title = card.layout(193, 0, 0, true);
      assertEquals(List.of(), trends(title));
      assertFalse(title.isShortened(), "all else is whole");
      assertFalse(card.layout(138, 0, 0, true).isShortened());
      assertEquals("6.2%vs previous mon" + RichTitleLayout.ELLIPSIS,
                   text(card.layout(137, 0, 0, true), 2, 0));
   }

   @Test
   void aDroppedTrendFreesItsColumnAndGap() {
      ResolvedRichTitle title = beside("AA", 80).layout(198);
      assertEquals(List.of(80), trends(title));
      assertEquals(118, at(title, 0, 1).getX());

      title = beside("AA", 80).layout(197);
      assertNull(at(title, 0, 1));
      assertArrayEquals(new int[] { 102, 0 }, title.getColumnWidths());
      assertEquals(COMPARED, text(title, 1, 0));

      // the text takes the place of a trend before it
      IconTrendTitle first =
         new IconTrendTitle("AA").cell(0, 0).trend(80).cell(0, 1).text(COMPARED);
      assertEquals(96, at(first.layout(198), 0, 1).getX());
      assertEquals(0, at(first.layout(197), 0, 1).getX());
      assertEquals(COMPARED, text(first.layout(102), 0, 1));
   }

   @Test
   void aTrendInItsOwnRowIsAsWideAsTheContent() {
      // 84 for the value, the gap and 102 for the comparison
      IconTrendTitle auto = below("AA", COMPARED, FILL);
      IconTrendTitle fill = below("AF", COMPARED, FILL);

      for(int width : new int[] { 420, 300, 202 }) {
         assertEquals(List.of(202), trends(auto.layout(width)));
         assertEquals(List.of(width), trends(fill.layout(width)));
         assertRow(auto, width);
         assertRow(fill, width);
      }

      // the row above is cut, which the trend can't help
      ResolvedRichTitle narrow = auto.layout(150);
      assertTrue(narrow.isShortened());
      assertEquals(List.of(150), trends(narrow));
      assertRow(auto, 150);
   }

   // the first row is where it is without the trend
   private static void assertRow(IconTrendTitle title, int width) {
      for(int col = 0; col < 2; col++) {
         ResolvedCell with = at(title.layout(width), 0, col);
         ResolvedCell without = at(title.withoutTrends().layout(width), 0, col);
         assertEquals(without.getX(), with.getX());
         assertEquals(without.getWidth(), with.getWidth());
         assertEquals(without.getHeight(), with.getHeight());
      }
   }

   @Test
   void aFixedTrendWiderThanItsRowGoes() {
      IconTrendTitle title = new IconTrendTitle("A").cell(0, 0).text(LABEL).cell(1, 0).trend(80);
      assertEquals(List.of(80), trends(title.layout(80)));
      ResolvedRichTitle narrow = title.layout(79);
      assertEquals(List.of(), trends(narrow));
      assertEquals(LABEL, text(narrow, 0, 0));
      assertFalse(narrow.isShortened());
   }

   @Test
   void aFillTrendInAnAutoColumnTakesTheColumnsWidth() {
      IconTrendTitle title = new IconTrendTitle("AA").cell(0, 0).value().cell(0, 1).trend(FILL);
      assertEquals(List.of(40), trends(title.layout(400)));
      title.cell(1, 1).text(COMPARED);
      assertEquals(List.of(102), trends(title.layout(400)));
   }

   @Test
   void theHeightAndTheBaselinesStayWhenATrendGoes() {
      // a trend taller than the texts, on their line and on a line of its own
      IconTrendTitle line = new IconTrendTitle("F").cell(0, 0).value().trend(80, 60)
         .cell(1, 0).text(COMPARED);
      IconTrendTitle lines = new IconTrendTitle("F").cell(0, 0).value().trend(80, 60).onNewLine()
         .cell(1, 0).text(COMPARED);

      for(IconTrendTitle title : List.of(line, lines)) {
         ResolvedRichTitle with = title.layout(400);
         ResolvedRichTitle without = title.layout(79);
         assertEquals(List.of(80), trends(with), "premise");
         assertEquals(List.of(), trends(without), "premise");
         assertEquals(with.getContentHeight(), without.getContentHeight());
         assertEquals(at(with, 1, 0).getY(), at(without, 1, 0).getY());
         assertEquals(at(with, 0, 0).getLines().get(0).getAscent(),
                      at(without, 0, 0).getLines().get(0).getAscent());
      }

      assertEquals(4 + 60, at(line.layout(79), 0, 0).getHeight());
      // a cell with nothing else goes with its row
      assertEquals(16, new IconTrendTitle("F").cell(0, 0).trend(80, 60).cell(1, 0).text("a")
         .layout(79).getContentHeight());
   }

   @Test
   void aTrendEndsBesideTheLead() {
      IconTrendTitle title = new IconTrendTitle("F").cell(0, 0).value().trend(FILL)
         .cell(1, 0).trend(FILL);
      ResolvedRichTitle resolved = title.layout(300, 40, 12, false);
      assertEquals(List.of(300 - 40 - 93, 300), trends(resolved));
      assertEquals(List.of(173), trends(title.layout(172 + 1, 41, 0, false)),
                   "without room beside the lead only the row below keeps its trend");
   }

   @Test
   void aTrendInAHiddenCellGoesWithIt() {
      IconTrendTitle title = new IconTrendTitle("FA").cell(0, 0).value()
         .cell(0, 1).text("Q3").trend(60).hideWhenNarrow();
      // 84, 16, 12, 9 and 60
      assertEquals(List.of(60), trends(title.layout(181)));
      assertEquals("Q3", text(title.layout(180), 0, 1));
      assertEquals("Q3", text(title.layout(112), 0, 1));
      assertNull(at(title.layout(111), 0, 1));
   }

   @Test
   void amongSeveralTrendsTheLaterGoFirst() {
      // two in a column of 80, which the second doesn't widen
      assertEquals(List.of(80, 80), trends(twoRows("AA", 80, 80).layout(198)));
      assertEquals(List.of(), trends(twoRows("AA", 80, 80).layout(197)));
      assertEquals(COMPARED, text(twoRows("AA", 80, 80).layout(197), 1, 0));
      assertEquals(List.of(80, 60), trends(twoRows("AA", 80, 60).layout(198)));

      IconTrendTitle line = new IconTrendTitle("F").cell(0, 0).value().trend(80).trend(40);
      assertEquals(List.of(80, 40), trends(line.layout(222)));
      assertEquals(List.of(80), trends(line.layout(221)));
      assertEquals(List.of(80), trends(line.layout(173)));
      assertEquals(List.of(), trends(line.layout(172)));

      // the narrow one never takes the place of the wide one
      assertEquals(List.of(200, 40), trends(twoColumns().layout(356)));
      assertEquals(List.of(200), trends(twoColumns().layout(355)));
      assertEquals(List.of(200), trends(twoColumns().layout(300)));
      assertEquals(List.of(), trends(twoColumns().layout(299)));

      // the one in a row of its own competes with nothing
      IconTrendTitle rows = new IconTrendTitle("AF").cell(0, 0).value().cell(0, 1).trend(FILL)
         .cell(1, 0, 1, 2).trend(FILL);
      assertEquals(List.of(40, 140), trends(rows.layout(140)));
      assertEquals(List.of(139), trends(rows.layout(139)));
      assertEquals(List.of(40), trends(rows.layout(40)));
   }

   @Test
   void ofTrendsInTwoRowsTheLowerGoesFirst() {
      // the cells are stored from the bottom up
      IconTrendTitle title = new IconTrendTitle("AAA").cell(1, 2).trend(100)
         .cell(0, 1).trend(90).cell(0, 0).value();
      assertEquals(List.of(90, 100), trends(title.layout(306)));
      assertEquals(List.of(90), trends(title.layout(305)));
      assertEquals(List.of(90), trends(title.layout(190)));
   }

   @Test
   void aTextMayWrapBesideATrendButIsNotCut() {
      IconTrendTitle title = titles().get("beside a wrapping cell");
      ResolvedRichTitle with = title.layout(300);
      assertEquals(List.of(80), trends(with));
      assertEquals(2, at(with, 0, 0).getLines().size());
      assertEquals(1, at(title.withoutTrends().layout(300), 0, 0).getLines().size());
      assertFalse(with.isShortened());
   }

   @Test
   void aTrendGoesWhenAValueWouldBeClippedForIt() {
      IconTrendTitle title = titles().get("beside a value that can't give way");
      assertEquals(List.of(80), trends(title.layout(138)));
      assertEquals(List.of(), trends(title.layout(137)));
      assertFalse(title.layout(137).isShortened());
   }

   @Test
   void aTrendOutsideTheGridCostsTheOthersNothing() {
      IconTrendTitle title = new IconTrendTitle("F").cell(0, 0).text(LABEL).trend(80);
      TitleCell above = new TitleCell(-1, 0);
      above.setRowSpan(3);
      above.getRuns().add(new TrendRun("above", TrendRun.Type.LINE));
      TitleCell beside = new TitleCell(0, 5);
      beside.getRuns().add(new TrendRun("beside", TrendRun.Type.LINE));
      title.title.getCells().addAll(0, List.of(above, beside));
      RunContent trend = title.content.values().stream()
         .filter(run -> run.getKind() == RunKind.TREND).findFirst().orElseThrow();
      title.content.put("above", trend);
      title.content.put("beside", trend);
      assertEquals(List.of(80), trends(title.layout(300)));
   }

   @Test
   void aTrendTakesNoRoomSomethingElseGaveUp() {
      // the bar goes at 178 and leaves 69
      IconTrendTitle bar = new IconTrendTitle("F").cell(0, 0).value().bar(60).trend(40);
      assertEquals(List.of(40), trends(bar.layout(202)));

      for(int width = 201; width > 0; width--) {
         assertEquals(List.of(), trends(bar.layout(width)), "at " + width);
      }

      IconTrendTitle hidden = titles().get("beside a hidden cell");
      assertNotNull(at(hidden.layout(172), 0, 1), "premise");
      assertNull(at(hidden.layout(171), 0, 1), "premise");
      assertEquals(List.of(), trends(hidden.layout(171)), "60 px would be free");
   }

   private static int valueSize(ResolvedRichTitle title) {
      return title.getCells().stream().flatMap(cell -> cell.getLines().stream())
         .flatMap(line -> line.getRuns().stream()).filter(run -> VALUE.equals(run.getText()))
         .mapToInt(run -> run.getAwtFont().getSize()).findFirst().orElse(0);
   }

   private static IconTrendTitle oneLine(String column, int width) {
      return new IconTrendTitle(column).cell(0, 0).text(LABEL).value().text(COMPARED)
         .trend(width);
   }

   // a generated card with the trend beside the value and the change
   private static IconTrendTitle card() {
      return new IconTrendTitle("AF").cell(0, 0, 1, 2).icon(true).text(LABEL)
         .cell(1, 0).value().text("h")
         .cell(2, 0).symbol().text("6.2%").text(COMPARED)
         .cell(1, 1, 2, 1).trend(FILL)
         .cell(3, 0, 1, 2).bar(FILL).text("82% of 50,000").onNewLine();
   }

   private static IconTrendTitle beside(String columns, int width) {
      return new IconTrendTitle(columns).cell(0, 0).value().cell(1, 0).text(COMPARED)
         .cell(0, 1, 2, 1).trend(width);
   }

   private static IconTrendTitle ownRow() {
      return new IconTrendTitle("F").cell(0, 0).text("Monthly recurring revenue of new customers")
         .cell(1, 0).value().cell(2, 0).trend(FILL);
   }

   private static IconTrendTitle below(String columns, String comparison, int width) {
      return new IconTrendTitle(columns).cell(0, 0).value().cell(0, 1).text(comparison)
         .cell(1, 0, 1, 2).trend(width);
   }

   private static IconTrendTitle twoRows(String columns, int first, int second) {
      return new IconTrendTitle(columns).cell(0, 0).value().cell(1, 0).text(COMPARED)
         .cell(0, 1).trend(first).cell(1, 1).trend(second);
   }

   private static IconTrendTitle twoColumns() {
      return new IconTrendTitle("AAA").cell(0, 0).value().cell(0, 1).trend(200)
         .cell(0, 2).trend(40);
   }
}
