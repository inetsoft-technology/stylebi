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

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class RichTitleKeyLayoutTest {
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final String MORE = "+{0} more";

   private static KeySwatch square() {
      return swatch(h -> h);
   }

   private static KeySwatch line() {
      return swatch(h -> Math.round(h * 30f / 12));
   }

   private static KeySwatch swatch(java.util.function.IntUnaryOperator width) {
      return new KeySwatch() {
         @Override
         public int width(int height) {
            return width.applyAsInt(height);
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

   private static KeyEntries keys(int total, KeyEntry... entries) {
      return new KeyEntries() {
         @Override
         public List<KeyEntry> entries() {
            return List.of(entries);
         }

         @Override
         public int total() {
            return total;
         }

         @Override
         public int entryGap() {
            return 12;
         }
      };
   }

   private static KeyEntry entry(String label) {
      return new KeyEntry(label, square());
   }

   private static KeyEntries squares(String... labels) {
      KeyEntry[] entries = Arrays.stream(labels).map(RichTitleKeyLayoutTest::entry)
         .toArray(KeyEntry[]::new);
      return keys(entries.length, entries);
   }

   private static KeyLayout layout(KeyEntries keys) {
      return KeyLayout.of(RunContent.key(F12, Color.BLACK, keys, MORE), M);
   }

   private static ResolvedRun lay(KeyEntries keys) {
      return lay(keys, 400);
   }

   private static ResolvedRun lay(KeyEntries keys, int width) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new KeyRun("k"));
      title.getCells().add(cell);
      Map<String, RunContent> content = new HashMap<>();
      content.put("k", RunContent.key(F12, Color.BLACK, keys, MORE));
      ResolvedRichTitle rt = RichTitleLayout.layout(title, content, width, M);
      return rt.getCells().get(0).getLines().get(0).getRuns().get(0);
   }

   private static KeySwatch scaled(java.util.function.IntUnaryOperator height, int gap) {
      return new KeySwatch() {
         @Override
         public int width(int h) {
            return h;
         }

         @Override
         public int height(int base) {
            return height.applyAsInt(base);
         }

         @Override
         public int labelGap(int base) {
            return gap;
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

   private static KeyEntries one(KeySwatch swatch) {
      return keys(1, new KeyEntry("A", swatch));
   }

   private static final Font F11 = new Font("Dialog", Font.PLAIN, 11);

   private static ResolvedRun lay11(KeyEntries keys) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new KeyRun("k"));
      title.getCells().add(cell);
      Map<String, RunContent> content = new HashMap<>();
      content.put("k", RunContent.key(F11, Color.BLACK, keys, MORE));
      return RichTitleLayout.layout(title, content, 400, M).getCells().get(0).getLines().get(0)
         .getRuns().get(0);
   }

   @Test
   void scaledSwatchKeepsLineAndCentre() {
      ResolvedKeyEntry e = lay11(one(scaled(b -> Math.round(b * 15f / 12), 5))).getEntries().get(0);
      assertEquals(10, e.getSwatchHeight());
      assertEquals(10, e.getSwatchWidth());
      assertEquals(e.getSwatchX() + 10 + 5, e.getTextX());
      assertEquals((int) Math.ceil(M.ascent(F11)) -
                      Math.round(M.capHeight(F11) / 2 + 10 / 2f), e.getSwatchTop());
   }

   @Test
   void hugeSwatchIsClampedToTheLine() {
      ResolvedRun run = lay11(one(scaled(b -> Math.round(b * 50f / 12), 5)));
      ResolvedKeyEntry e = run.getEntries().get(0);
      int line = (int) Math.ceil(M.height(F11));
      assertEquals(line, e.getSwatchHeight());
      assertTrue(e.getSwatchTop() >= 0);
      assertTrue(e.getSwatchTop() + e.getSwatchHeight() <= line);
      assertEquals(lay11(one(square())).getHeight(), run.getHeight());
   }

   @Test
   void defaultSwatchUnchanged() {
      ResolvedKeyEntry e = lay11(one(square())).getEntries().get(0);
      assertEquals(8, e.getSwatchHeight());
      assertEquals(e.getSwatchX() + 8 + Math.round(0.3f * 11), e.getTextX());
      assertEquals((int) Math.ceil(M.ascent(F11)) -
                      Math.round(M.capHeight(F11) / 2 + 8 / 2f), e.getSwatchTop());
   }

   @Test
   void noSwatchKeepsTheFontGap() {
      ResolvedKeyEntry e = lay11(one(null)).getEntries().get(0);
      assertEquals(e.getSwatchX() + Math.round(0.3f * 11), e.getTextX());
   }

   @Test
   void standInIgnoresTheSwatch() {
      KeyLayout a = layout(one(scaled(b -> Math.round(b * 50f / 12), 5)));
      KeyLayout b = layout(one(square()));
      assertEquals(b.standIn(), a.standIn());
   }

   @Test
   void entriesLayOutLeftToRight() {
      ResolvedRun run = lay(squares("A", "B", "C"));
      assertEquals("key", run.getKind());
      assertEquals(81, run.getWidth());
      int[] swatchX = { 0, 31, 62 };
      int[] textX = { 13, 44, 75 };

      for(int i = 0; i < 3; i++) {
         ResolvedKeyEntry e = run.getEntries().get(i);
         assertEquals(swatchX[i], e.getSwatchX());
         assertEquals(textX[i], e.getTextX());
         assertEquals(3, e.getSwatchTop());
         assertEquals(9, e.getSwatchWidth());
         assertEquals(9, e.getSwatchHeight());
      }

      assertNull(run.getMore());
   }

   @Test
   void lineSwatchKeepsItsRatio() {
      ResolvedRun run = lay(keys(1, new KeyEntry("Net", line())));
      ResolvedKeyEntry e = run.getEntries().get(0);
      assertEquals(23, e.getSwatchWidth());
      assertEquals(27, e.getTextX());
      assertEquals(45, run.getWidth());
   }

   @Test
   void moreCountsUnrecordedEntries() {
      ResolvedRun run = lay(keys(33, entry("A"), entry("B"), entry("C")));
      assertEquals("+30 more", run.getMore());
      assertEquals(93, run.getMoreX());
   }

   @Test
   void keyGivesWayToMore() {
      KeyLayout key = layout(squares("Alpha", "Beta", "Gamma", "Delta"));
      assertEquals(202, key.width());
      assertEquals(97, key.floorWidth());

      while(key.width() > 150) {
         assertTrue(key.giveWay());
      }

      assertEquals(2, key.shown());
      assertEquals("+2 more", key.moreText());
      assertEquals(146, key.width());
      assertTrue(key.giveWay());
      assertEquals(97, key.width());
      assertFalse(key.giveWay());
      key.cut(96);
      assertEquals("Alp\u2026", key.entries().get(0).getLabel());
      assertTrue(key.width() <= 96);
   }

   @Test
   void aLongFirstLabelIsCut() {
      KeyLayout key = layout(squares("x".repeat(40)));
      key.cut(60);
      String label = key.entries().get(0).getLabel();
      assertTrue(label.endsWith("\u2026"));
      assertTrue(label.length() >= 2);
      assertTrue(key.width() <= 60);
   }

   @Test
   void copyIsIndependent() {
      KeyLayout key = layout(squares("Alpha", "Beta"));
      KeyLayout copy = key.copy();
      copy.giveWay();
      copy.cut(40);
      assertEquals(2, key.shown());
      assertEquals("Alpha", key.entries().get(0).getLabel());
   }

   @Test
   void standInIsSwatchGapAndEightZeros() {
      assertEquals(61, layout(KeyEntries.NONE).standIn());
      assertEquals(61, layout(squares("A", "B")).standIn());
      assertEquals(61, layout(keys(30, entry("A"))).standIn());
   }

   @Test
   void emptyKeyKeepsItsLine() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new KeyRun("k"));
      title.getCells().add(cell);
      Map<String, RunContent> content = new HashMap<>();
      content.put("k", RunContent.key(F12, Color.BLACK, KeyEntries.NONE, MORE));
      ResolvedRichTitle rt = RichTitleLayout.layout(title, content, 400, M);
      ResolvedLine line = rt.getCells().get(0).getLines().get(0);
      assertEquals(16, line.getHeight());
      ResolvedRun run = line.getRuns().get(0);
      assertEquals(0, run.getWidth());
      assertTrue(run.getEntries().isEmpty());
   }

   @Test
   void keyHeightNeverDependsOnEntries() {
      int h0 = height(KeyEntries.NONE);
      assertEquals(h0, height(squares("A")));
      assertEquals(h0, height(keys(30, Collections.nCopies(30, entry("Entry")).toArray(
         new KeyEntry[0]))));
   }

   private static int height(KeyEntries keys) {
      return lay(keys, 4000).getHeight();
   }
}
