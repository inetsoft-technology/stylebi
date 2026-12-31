/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
import java.awt.Insets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An Auto column that reaches past the title's end or the lead: its cells end there, and their
 * content is fitted to the room left.
 */
@Tag("core")
class RichTitleAutoCutTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Font F24 = new Font("Dialog", Font.BOLD, 24);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final Color PILL = new Color(0xe0f5f3);
   private static final Color BLUE = new Color(0x2f6fed);
   private static final String ELLIPSIS = RichTitleLayout.ELLIPSIS;
   // 195 pixels
   private static final String LONG = "Quarterly revenue by region, in dollars";
   // 60 pixels
   private static final String UPDATED = "Updated 9:40";
   private static final TitleColumn.Width AUTO = TitleColumn.Width.AUTO;
   private static final TitleColumn.Width FILL = TitleColumn.Width.FILL;

   @Test
   void theTextEndsInAnEllipsisAtTheTitlesEnd() {
      Title t = new Title(1, AUTO);
      t.text(t.cell(0, 0), LONG);

      ResolvedRichTitle rt = t.layout(195);
      assertEquals(195, at(rt, 0, 0).getWidth());
      assertEquals(LONG, text(rt, 0, 0));
      assertFalse(rt.isShortened());

      rt = t.layout(100);
      assertEquals(100, at(rt, 0, 0).getWidth());
      assertEquals("Quarterly revenue b" + ELLIPSIS, text(rt, 0, 0));
      assertTrue(rt.isShortened());
   }

   @Test
   void theLastColumnGivesWayFirst() {
      Title t = new Title(1, AUTO, AUTO);
      t.text(t.cell(0, 0), LONG);
      t.text(t.cell(0, 1), UPDATED);

      ResolvedRichTitle rt = t.layout(251);
      assertEquals(LONG, text(rt, 0, 0));
      assertEquals("Updated" + ELLIPSIS, text(rt, 0, 1));

      // no room for the second, so the first takes its gap too
      rt = t.layout(200);
      assertEquals(LONG, text(rt, 0, 0));
      assertEquals("", text(rt, 0, 1));
      assertTrue(rt.isShortened());

      rt = t.layout(130);
      assertEquals("Quarterly revenue by regi" + ELLIPSIS, text(rt, 0, 0));
      assertEquals(130, at(rt, 0, 0).getWidth());
      assertEquals("", text(rt, 0, 1));
   }

   @Test
   void aLegendInAnotherRowKeepsTheCut() {
      Title t = new Title(2, AUTO, AUTO);
      t.text(t.cell(0, 0), "Quarterly revenue by region");
      t.text(t.cell(0, 1), UPDATED);
      t.key(t.cell(1, 0), "East", "West");

      ResolvedRichTitle rt = t.layout(105);
      assertEquals("Quarterly revenue by" + ELLIPSIS, text(rt, 0, 0));
      assertEquals(105, at(rt, 0, 0).getWidth());
      assertEquals("", text(rt, 0, 1));
   }

   @Test
   void theRowBesideTheLeadEndsAtTheLead() {
      Title t = new Title(2, AUTO);
      t.text(t.cell(0, 0), LONG);
      t.text(t.cell(1, 0), LONG);

      ResolvedRichTitle rt = t.layout(195, 40);
      assertEquals(155, at(rt, 0, 0).getWidth());
      assertEquals("Quarterly revenue by region, i" + ELLIPSIS, text(rt, 0, 0));
      assertTrue(rt.isShortened());
      // the row below the lead keeps the whole width
      assertEquals(195, at(rt, 1, 0).getWidth());
      assertEquals(LONG, text(rt, 1, 0));
   }

   @Test
   void theCellsOfAColumnEndTogether() {
      Title t = new Title(2, AUTO, AUTO);
      t.text(t.cell(0, 0), UPDATED);
      t.text(t.cell(0, 1), LONG);
      t.text(t.cell(1, 0), "Q3");
      t.text(t.cell(1, 1), "Up").setAlign(TitleColumn.Align.END);

      ResolvedRichTitle rt = t.layout(150);
      assertEquals(76, at(rt, 0, 1).getX());
      assertEquals(74, at(rt, 0, 1).getWidth());
      assertEquals(76, at(rt, 1, 1).getX());
      assertEquals(74, at(rt, 1, 1).getWidth());
      assertEquals(64, at(rt, 1, 1).getLines().get(0).getX());
   }

   @Test
   void aValueShrinksThenGoesCompactThenLeavesAnEllipsis() {
      Title t = new Title(1, AUTO, AUTO);
      t.text(t.cell(0, 0), "Quarterly revenue");
      t.value(t.cell(0, 1), "$4,823,117", "$4.82M");

      // 99 pixels
      ResolvedRichTitle rt = t.layout(200);
      assertEquals("$4,823,117", text(rt, 0, 1));
      assertEquals(19f, run(rt, 0, 1).getAwtFont().getSize2D());

      // 40 pixels
      rt = t.layout(141);
      assertEquals("$4.82M", text(rt, 0, 1));
      assertEquals(13f, run(rt, 0, 1).getAwtFont().getSize2D());

      // 9 pixels: "$4" would read as another number
      rt = t.layout(110);
      assertEquals("Quarterly revenue", text(rt, 0, 0));
      assertEquals(ELLIPSIS, text(rt, 0, 1));
      assertEquals(10f, run(rt, 0, 1).getAwtFont().getSize2D());
      assertTrue(rt.isShortened());

      // 4 pixels
      assertEquals("", text(t.layout(105), 0, 1));
   }

   @Test
   void aLoneValueNeverShowsPartOfItsDigits() {
      Title t = new Title(1, AUTO);
      t.value(t.cell(0, 0), "$482,117", null);

      assertEquals("$482,117", text(t.layout(40), 0, 0));
      assertEquals(ELLIPSIS, text(t.layout(39), 0, 0));
      assertTrue(t.layout(39).isShortened());
      assertEquals(ELLIPSIS, text(t.layout(5), 0, 0));
      assertEquals("", text(t.layout(4), 0, 0));
      assertTrue(t.layout(4).isShortened());
   }

   @Test
   void aValueIsWholeCompactOrAnEllipsisAtEveryWidth() {
      String[] full = { "$4,823,117", "$4.82M", ELLIPSIS };
      Title alone = new Title(1, AUTO);
      alone.value(alone.cell(0, 0), full[0], full[1]);
      Title labelled = new Title(1, AUTO);
      TitleCell cell = labelled.cell(0, 0);
      labelled.text(cell, "Net ");
      labelled.value(cell, full[0], full[1]);
      labelled.text(cell, " vs Q2");
      labelled.badge(cell, "12.4%");
      Title second = new Title(2, AUTO, AUTO);
      second.text(second.cell(0, 0), "Revenue");
      second.value(second.cell(0, 1), full[0], full[1]);
      second.value(second.cell(1, 0), full[0], full[1]);
      Title afterFill = new Title(1, FILL, AUTO);
      afterFill.text(afterFill.cell(0, 0), "Revenue");
      afterFill.value(afterFill.cell(0, 1), full[0], full[1]);

      for(Title t : List.of(alone, labelled, second, afterFill)) {
         for(int lead : new int[] { 0, 30 }) {
            for(int width = lead + 1; width <= 320; width++) {
               for(ResolvedCell c : t.layout(width, lead).getCells()) {
                  int room = (c.getRow() == 0 ? width - lead : width) - c.getX();

                  for(ResolvedLine line : c.getLines()) {
                     for(ResolvedRun run : line.getRuns()) {
                        if(!run.getAwtFont().isBold()) {
                           continue;
                        }

                        int end = line.getX() + run.getX() + run.getWidth();
                        assertTrue(Arrays.asList(full).contains(run.getText()), run.getText());
                        assertTrue(end <= Math.min(c.getWidth(), room),
                                   run.getText() + " cut at " + width);
                     }
                  }
               }
            }
         }
      }
   }

   @Test
   void theLastValueGoesFirst() {
      Title t = new Title(1, AUTO);
      TitleCell cell = t.cell(0, 0);
      t.value(cell, "$4,823,117", "$4.82M");
      t.value(cell, "$14,823,117", "$14.82M");
      assertEquals("$4.82M", text(t.layout(45), 0, 0));
   }

   @Test
   void aLabelStaysWhenItsValueGoes() {
      Title t = new Title(1, AUTO);
      TitleCell cell = t.cell(0, 0);
      t.text(cell, "Net ");
      t.value(cell, "$482,117,332", null);
      assertEquals("Net ", text(t.layout(40), 0, 0));
   }

   @Test
   void whatFollowsAValueWithoutRoomGoesWithIt() {
      Title t = new Title(1, AUTO);
      TitleCell cell = t.cell(0, 0);
      t.value(cell, "$482,117", null);
      t.text(cell, " vs last year");
      assertEquals("$482,117", text(t.layout(40), 0, 0));
      assertEquals(ELLIPSIS, text(t.layout(39), 0, 0));

      t = new Title(1, AUTO);
      cell = t.cell(0, 0);
      t.value(cell, "$482,117", null);
      t.text(cell, " of ");
      t.value(cell, "$991,000", null);
      assertEquals(ELLIPSIS, text(t.layout(39), 0, 0));

      t = new Title(1, AUTO);
      cell = t.cell(0, 0);
      t.text(cell, "Net ");
      t.value(cell, "$482,117,332", null);
      t.text(cell, " vs last year");
      assertEquals("Net ", text(t.layout(50), 0, 0));
   }

   @Test
   void anArrowGoesWithItsValue() {
      Title t = new Title(1, AUTO);
      TitleCell cell = t.cell(0, 0);
      t.arrow(cell);
      t.value(cell, "$482,117", null);

      ResolvedLine line = at(t.layout(39), 0, 0).getLines().get(0);
      assertEquals(1, line.getRuns().size());
      assertEquals(ELLIPSIS, line.getRuns().get(0).getText());
   }

   @Test
   void theTextBeforeABadgeWithoutRoomStays() {
      Title t = new Title(1, AUTO);
      TitleCell cell = t.cell(0, 0);
      t.text(cell, "Quarterly revenue");
      t.badge(cell, "On track against plan");

      // the badge alone is 117 pixels
      assertEquals("Quarterly revenue", text(t.layout(116), 0, 0));
      assertEquals("Quar" + ELLIPSIS, text(t.layout(29), 0, 0));
      assertTrue(t.layout(116).isShortened());
   }

   @Test
   void symbolsAloneCountAsNothingLeft() {
      // the text comes back, with the info symbol that follows it but not the badge's arrow
      for(int width : new int[] { 130, 116, 100 }) {
         Title t = new Title(1, AUTO);
         TitleCell cell = t.cell(0, 0);
         t.text(cell, "Quarterly revenue");
         t.info(cell);
         t.badge(cell, "On track against plan");
         assertEquals(List.of("text", "symbol"), kinds(t.layout(width)));
         assertEquals("Quarterly revenue", run(t.layout(width), 0, 0).getText());

         t = new Title(1, AUTO);
         cell = t.cell(0, 0);
         t.text(cell, "Quarterly revenue");
         t.arrow(cell);
         t.badge(cell, "On track against plan");
         assertEquals(List.of("text"), kinds(t.layout(width)));
         assertEquals("Quarterly revenue", run(t.layout(width), 0, 0).getText());
      }

      Title t = new Title(1, AUTO);
      TitleCell cell = t.cell(0, 0);
      t.arrow(cell);
      t.badge(cell, "On track");

      for(int width = 39; width <= 51; width++) {
         assertEquals(List.of("badge"), kinds(t.layout(width)));
      }

      assertEquals("On t" + ELLIPSIS, text(t.layout(39), 0, 0));

      t = new Title(1, AUTO);
      cell = t.cell(0, 0);
      t.info(cell);
      t.value(cell, "$482,117", null);
      assertEquals(List.of("text"), kinds(t.layout(39)));
      assertEquals(ELLIPSIS, text(t.layout(39), 0, 0));
   }

   @Test
   void aRunAfterASymbolStaysWholeWhileItFitsAlone() {
      Map<String, BiConsumer<Title, TitleCell>> symbols = Map.of(
         "arrow", Title::arrow, "info", Title::info);
      Map<String, BiConsumer<Title, TitleCell>> runs = Map.of(
         "badge", (t, cell) -> t.badge(cell, "On track"),
         "value", (t, cell) -> t.value(cell, "$482,117", null),
         "compact value", (t, cell) -> t.value(cell, "$4,823,117", "$4.82M"),
         "bar", (t, cell) -> t.bar(cell, 120, 0.5));

      symbols.forEach((symbol, addSymbol) -> runs.forEach((kind, addRun) -> {
         Title alone = new Title(1, AUTO);
         addRun.accept(alone, alone.cell(0, 0));
         Title led = new Title(1, AUTO);
         TitleCell cell = led.cell(0, 0);
         addSymbol.accept(led, cell);
         addRun.accept(led, cell);
         int shown = 0;

         for(int width = 1; width <= 200; width++) {
            String at = kind + " after " + symbol + " at " + width;
            List<ResolvedRun> own = at(alone.layout(width), 0, 0).getLines().get(0).getRuns();
            List<ResolvedRun> all = at(led.layout(width), 0, 0).getLines().get(0).getRuns();
            List<ResolvedRun> left = all.stream().filter(run -> run.getShape() == null)
               .collect(Collectors.toList());

            // the run goes only where it would go without the symbol
            assertEquals(own.size(), left.size(), at);

            if(left.isEmpty()) {
               assertEquals(0, shown, at);
               continue;
            }

            ResolvedRun run = left.get(0);

            if(kind.equals("bar")) {
               assertTrue(run.getWidth() <= 120, at);
            }

            if(all.size() == 1) {
               assertEquals(own.get(0).getText(), run.getText(), at);

               // a value stays at the size it had beside the symbol
               if(!kind.endsWith("value")) {
                  assertEquals(own.get(0).getWidth(), run.getWidth(), at);
               }
            }

            // no less than at a smaller width
            int shows = kind.equals("bar") ? run.getWidth() : run.getText().length();
            assertTrue(shows >= shown, at);
            shown = shows;
         }
      }));
   }

   @Test
   void aRunTakesThePlaceOfTextWithoutRoomWhole() {
      Title t = new Title(1, AUTO);
      TitleCell cell = t.cell(0, 0);
      t.bigText(cell, "Revenue");
      t.arrow(cell);
      t.badge(cell, "A");
      // 17 pixels for the badge, 24 for a letter of the text and its ellipsis
      assertEquals("A", text(t.layout(17), 0, 0));

      t = new Title(1, AUTO);
      cell = t.cell(0, 0);
      t.bigText(cell, "Revenue");
      t.arrow(cell);
      t.bar(cell, 20, 0.5);
      assertEquals(20, run(t.layout(23), 0, 0).getWidth());
   }

   @Test
   void theFirstOfSeveralNarrows() {
      Title t = new Title(1, AUTO);
      TitleCell cell = t.cell(0, 0);
      t.badge(cell, "On track");
      t.value(cell, "$482,117", null);
      assertEquals("On t" + ELLIPSIS, text(t.layout(39), 0, 0));

      t = new Title(1, AUTO);
      cell = t.cell(0, 0);
      t.bar(cell, 100, 0.25);
      t.bar(cell, 100, 0.75);
      ResolvedLine line = at(t.layout(60), 0, 0).getLines().get(0);
      assertEquals(1, line.getRuns().size());
      assertEquals(60, line.getRuns().get(0).getWidth());
      assertEquals(15, line.getRuns().get(0).getFillWidth());
   }

   @Test
   void aRowKeepsItsValueOrBadgeOnePixelTooNarrow() {
      Title t = new Title(2, AUTO);
      t.text(t.cell(0, 0), "Revenue");
      t.value(t.cell(1, 0), "$482,117", null);
      ResolvedRichTitle rt = t.layout(39);
      assertEquals("Revenue", text(rt, 0, 0));
      assertEquals(ELLIPSIS, text(rt, 1, 0));

      t = new Title(2, AUTO);
      t.text(t.cell(0, 0), "Revenue");
      t.badge(t.cell(1, 0), "On track");
      assertEquals("On track", text(t.layout(52), 1, 0));
      rt = t.layout(51);
      assertEquals("Revenue", text(rt, 0, 0));
      assertEquals("On tra" + ELLIPSIS, text(rt, 1, 0));
   }

   @Test
   void aLoneBadgeEndsInAnEllipsis() {
      Title t = new Title(1, AUTO);
      t.badge(t.cell(0, 0), "On track against plan");
      assertFalse(t.layout(117).isShortened());

      ResolvedRichTitle rt = t.layout(90);
      ResolvedRun badge = run(rt, 0, 0);
      assertEquals("On track again" + ELLIPSIS, badge.getText());
      // the text and the pill's padding
      assertEquals(75 + 12, badge.getWidth());
      assertTrue(rt.isShortened());

      // the padding alone
      assertEquals("", text(t.layout(14), 0, 0));
   }

   @Test
   void aLoneBarKeepsItsShare() {
      Title t = new Title(1, AUTO);
      t.bar(t.cell(0, 0), 120, 0.5);
      assertEquals(120, run(t.layout(120), 0, 0).getWidth());

      ResolvedRun bar = run(t.layout(60), 0, 0);
      assertEquals(60, bar.getWidth());
      assertEquals(30, bar.getFillWidth());

      // shorter than twice its height it would be a dot
      assertEquals(16, run(t.layout(16), 0, 0).getWidth());
      assertTrue(at(t.layout(15), 0, 0).getLines().get(0).getRuns().isEmpty());
   }

   @Test
   void aBoxWithoutItsContentPaintsNoStrip() {
      Title t = new Title(1, AUTO, AUTO);
      t.text(t.cell(0, 0), LONG);
      t.text(t.cell(0, 1), UPDATED).setBox(box(true));
      // 20 pixels, 4 of them for the text
      ResolvedCell cell = at(t.layout(231), 0, 1);
      assertEquals(0, cell.getWidth());
      assertEquals(0, cell.getBoxWidth());

      // a legend never goes, but has no room inside the padding
      t = new Title(1, AUTO, AUTO);
      t.text(t.cell(0, 0), LONG);
      TitleCell legend = t.cell(0, 1);
      t.key(legend, "East", "West");
      legend.setBox(box(true));
      cell = at(t.layout(225), 0, 1);
      assertEquals(0, cell.getWidth());
      assertEquals(0, cell.getBoxWidth());
   }

   @Test
   void aTitleThatShowsItsTextKeepsItsLayout() {
      // the column that shows nothing leaves its gap to the text
      Title t = new Title(1, AUTO, FILL);
      t.text(t.cell(0, 0), "Quarterly revenue");

      for(int width = 85; width <= 101; width++) {
         assertEquals("Quarterly revenue", text(t.layout(width), 0, 0));
         assertFalse(t.layout(width).isShortened());
      }

      // only the box's right padding reaches past the end
      for(boolean fill : new boolean[] { true, false }) {
         t = new Title(1, AUTO);
         t.text(t.cell(0, 0), "Sales").setBox(box(fill));
         ResolvedRichTitle rt = t.layout(39);
         assertEquals("Sales", text(rt, 0, 0));
         assertEquals(41, at(rt, 0, 0).getWidth());
         assertEquals(41, at(rt, 0, 0).getBoxWidth());
         assertFalse(rt.isShortened());
      }
   }

   @Test
   void theRightInsetHoldsTheText() {
      Title t = new Title(1, AUTO);
      t.text(t.cell(0, 0), "Quarterly revenue");

      ResolvedRichTitle rt = t.resolve(80, new Insets(0, 0, 0, 5));
      assertEquals("Quarterly revenue", text(rt, 0, 0));
      assertEquals(85, at(rt, 0, 0).getWidth());
      assertFalse(rt.isShortened());

      rt = t.resolve(80, new Insets(0, 0, 0, 4));
      assertEquals("Quarterly reven" + ELLIPSIS, text(rt, 0, 0));
      assertTrue(rt.isShortened());
   }

   private static CellBox box(boolean fill) {
      CellBox box = new CellBox();
      box.setPadding(new Insets(2, 8, 2, 8));
      box.setBackground(RunColor.parse("#e0f5f3"));
      box.setFill(fill);
      return box;
   }

   private static ResolvedCell at(ResolvedRichTitle rt, int r, int c) {
      return rt.getCells().stream().filter(x -> x.getRow() == r && x.getCol() == c)
         .findFirst().orElseThrow();
   }

   private static ResolvedRun run(ResolvedRichTitle rt, int r, int c) {
      return at(rt, r, c).getLines().get(0).getRuns().get(0);
   }

   private static List<String> kinds(ResolvedRichTitle rt) {
      return at(rt, 0, 0).getLines().get(0).getRuns().stream()
         .map(run -> run.getKind() == null ? "text" : run.getKind()).collect(Collectors.toList());
   }

   // the texts of the cell's first line
   private static String text(ResolvedRichTitle rt, int r, int c) {
      return at(rt, r, c).getLines().get(0).getRuns().stream().map(ResolvedRun::getText)
         .collect(Collectors.joining());
   }

   // start-aligned columns and baseline rows
   private static final class Title {
      Title(int rows, TitleColumn.Width... columns) {
         for(TitleColumn.Width width : columns) {
            title.getColumns().add(new TitleColumn(width, TitleColumn.Align.START));
         }

         for(int i = 0; i < rows; i++) {
            title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         }
      }

      TitleCell cell(int r, int c) {
         TitleCell cell = new TitleCell(r, c);
         title.getCells().add(cell);
         return cell;
      }

      TitleCell text(TitleCell cell, String text) {
         return add(cell, new TextRun(id(), text), new RunContent(text, F10, Color.BLACK));
      }

      // bold, and no smaller than 10 pixels
      void value(TitleCell cell, String text, String compact) {
         TextRun run = new TextRun(id(), text);
         run.setValueRun(true);
         add(cell, run, RunContent.value(text, compact, F24, Color.BLACK, 10));
      }

      void arrow(TitleCell cell) {
         add(cell, new SymbolRun(id(), SymbolShape.UP),
             RunContent.symbol(SymbolShape.UP, F10, Color.BLACK));
      }

      void info(TitleCell cell) {
         add(cell, new SymbolRun(id(), SymbolShape.INFO),
             RunContent.info(F10, Color.BLACK, "Tip", "Revenue"));
      }

      void bigText(TitleCell cell, String text) {
         add(cell, new TextRun(id(), text),
             new RunContent(text, F24.deriveFont(Font.PLAIN), Color.BLACK));
      }

      void badge(TitleCell cell, String text) {
         add(cell, new BadgeRun(id(), text),
             RunContent.badge(text, F10, Color.BLACK, PILL, null));
      }

      void bar(TitleCell cell, int width, double fraction) {
         add(cell, new ProgressRun(id(), "50", "100"), RunContent.progress(
            F10, BLUE, new ProgressBar(width, width, 8, Color.LIGHT_GRAY, fraction)));
      }

      void key(TitleCell cell, String... labels) {
         add(cell, new KeyRun(id()), RunContent.key(F10, Color.BLACK, keys(labels),
                                                    "+{0} more"));
      }

      ResolvedRichTitle layout(int width) {
         return layout(width, 0);
      }

      // the lead reaches the first row only
      ResolvedRichTitle layout(int width, int lead) {
         return RichTitleLayout.layout(title, content, width, M, false, lead, 10);
      }

      ResolvedRichTitle resolve(int width, Insets insets) {
         return RichTitleResolver.resolve(title, content, insets, width, 0, 0, false, M);
      }

      private TitleCell add(TitleCell cell, TitleRun run, RunContent rc) {
         cell.getRuns().add(run);
         content.put(run.getId(), rc);
         return cell;
      }

      private String id() {
         return "r" + nextId++;
      }

      private final RichTitle title = new RichTitle();
      private final Map<String, RunContent> content = new HashMap<>();
      private int nextId = 1;
   }

   private static KeyEntries keys(String... labels) {
      List<KeyEntry> entries = Arrays.stream(labels).map(label -> new KeyEntry(label, SWATCH))
         .collect(Collectors.toList());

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

   private static final KeySwatch SWATCH = new KeySwatch() {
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
   };
}
