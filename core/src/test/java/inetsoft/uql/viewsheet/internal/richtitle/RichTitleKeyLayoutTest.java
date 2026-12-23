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
   private static final Font F11 = new Font("Dialog", Font.PLAIN, 11);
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

   private static final KeyEntries GREEK4 = squares("Alpha", "Beta", "Gamma", "Delta");

   private static KeyLayout layout2(KeyEntries keys) {
      return KeyLayout.of(RunContent.key(F12, Color.BLACK, keys, MORE), M, 2);
   }

   @Test
   void twoLinesStartWithEveryEntryOnLineOne() {
      KeyLayout k = layout2(GREEK4);
      assertEquals(2, k.lines());
      assertEquals(202, k.width());
      assertNull(k.moreText());
      assertTrue(k.entries(TitleColumn.Align.START).stream().allMatch(e -> e.getTop() == 0));
   }

   @Test
   void fillBreaksLikeTheLegend() {
      KeyLayout k = layout2(GREEK4);
      k.fill(130);
      List<ResolvedKeyEntry> e = k.entries(TitleColumn.Align.START);
      assertEquals(List.of(0, 0, 16, 16), e.stream().map(ResolvedKeyEntry::getTop).toList());
      assertEquals(0, e.get(2).getSwatchX());
      assertEquals(55, e.get(3).getSwatchX());
      assertEquals(19, e.get(2).getSwatchTop());
      assertEquals(98, k.width());
      assertNull(k.moreText());
   }

   @Test
   void moreEndsLineTwo() {
      KeyLayout k = layout2(GREEK4);
      k.fill(97);
      assertEquals("+1 more", k.moreText());
      assertEquals(55, k.moreX(TitleColumn.Align.START));
      assertEquals(16, k.moreTop());
      assertEquals(97, k.width());
   }

   @Test
   void lineTwoTakesWhatFitsAfterLineOneIsFull() {
      KeyLayout k = layout2(GREEK4);
      k.fill(91);
      List<ResolvedKeyEntry> e = k.entries(TitleColumn.Align.START);
      assertEquals(2, e.size());
      assertEquals(16, e.get(1).getTop());
      assertEquals("+2 more", k.moreText());
      assertEquals(49, k.moreX(TitleColumn.Align.START));
      assertEquals(91, k.width());
   }

   @Test
   void narrowerWalksFillFirst() {
      KeyLayout k = layout2(GREEK4);
      List<Integer> w = new ArrayList<>();

      for(KeyLayout n = k.narrower(); n != null; n = n.narrower()) {
         w.add(n.width());
         k = n;
      }

      assertEquals(List.of(147, 98, 97, 92, 91, 43), w);
   }

   @Test
   void moreAloneOnLineTwoPastTheCap() {
      KeyLayout k = layout2(keys(33, entry("A"), entry("B")));
      assertEquals("+31 more", k.moreText());
      assertEquals(0, k.moreX(TitleColumn.Align.START));
      assertEquals(16, k.moreTop());
   }

   @Test
   void floorCutsTheFirstLabel() {
      KeyLayout k = layout2(GREEK4);
      k.fill(10);
      assertEquals(43, k.width());
      assertEquals("+3 more", k.moreText());
      k.cut(30);
      assertEquals("A\u2026", k.entries(TitleColumn.Align.START).get(0).getLabel());
      assertEquals(42, k.width());
   }

   @Test
   void firstLabelCutKeepsLineTwo() {
      KeyLayout k = layout2(squares("North America", "EU", "UK", "JP"));
      k.fill(90);
      List<ResolvedKeyEntry> before = k.entries(TitleColumn.Align.START);
      assertEquals(2, before.size());
      assertEquals("EU", before.get(1).getLabel());
      assertEquals(16, before.get(1).getTop());
      k.cut(90);
      List<ResolvedKeyEntry> e = k.entries(TitleColumn.Align.START);
      assertEquals("North Ameri\u2026", e.get(0).getLabel());
      assertEquals("EU", e.get(1).getLabel());
      assertEquals(16, e.get(1).getTop());
      assertEquals("+2 more", k.moreText());
      assertEquals(85, k.width());
   }

   @Test
   void linesAlignInsideTheBox() {
      KeyLayout k = layout2(GREEK4);
      k.fill(130);
      assertEquals(6, k.entries(TitleColumn.Align.END).get(0).getSwatchX());
      assertEquals(3, k.entries(TitleColumn.Align.CENTER).get(0).getSwatchX());
      assertEquals(0, k.entries(TitleColumn.Align.END).get(2).getSwatchX());
   }

   @Test
   void entriesGiveWayOnLineTwoOnly() {
      KeyLayout k = layout2(squares("Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta"));
      k.fill(150);
      List<ResolvedKeyEntry> e = k.entries(TitleColumn.Align.START);
      assertEquals(4, e.size());
      assertEquals(List.of(0, 0, 0, 16), e.stream().map(ResolvedKeyEntry::getTop).toList());
      assertEquals("+2 more", k.moreText());
      assertEquals(55, k.moreX(TitleColumn.Align.START));
      assertEquals(16, k.moreTop());
      assertEquals(147, k.width());
   }

   @Test
   void pastTheCapFillsBothLines() {
      KeyLayout k = layout2(keys(35, Collections.nCopies(30, entry("A")).toArray(new KeyEntry[0])));
      k.fill(600);
      List<ResolvedKeyEntry> e = k.entries(TitleColumn.Align.START);
      assertEquals(30, e.size());
      assertEquals(19, e.stream().filter(x -> x.getTop() == 0).count());
      assertEquals(11, e.stream().filter(x -> x.getTop() == 16).count());
      assertEquals("+5 more", k.moreText());
      assertEquals(341, k.moreX(TitleColumn.Align.START));
      assertEquals(16, k.moreTop());
      assertEquals(577, k.width());
   }

   @Test
   void twoLinesOfSwatchesKeepAGapAtEverySize() {
      for(Font font : new Font[] { F11, F12 }) {
         int line = (int) Math.ceil(M.height(font));
         int tallest = 0;

         for(int size = 6; size <= 50; size++) {
            for(KeySwatch swatch : new KeySwatch[] { sized(size), sizedLine(size) }) {
               String at = font.getSize() + " px, size " + size;
               KeyLayout k = twoAndTwo(font, swatch, swatch);
               assertTrue(swatchGap(k) >= 2, at + ", gap " + swatchGap(k));

               for(ResolvedKeyEntry e : k.entries()) {
                  int top = e.getSwatchTop() - e.getTop();
                  assertTrue(top >= 0 && top + e.getSwatchHeight() <= line, at);
                  assertTrue(e.getSwatchHeight() >= tallest, at);
                  tallest = e.getSwatchHeight();
                  assertEquals(swatch.width(e.getSwatchHeight()), e.getSwatchWidth(), at);
               }
            }
         }

         assertEquals(line - 2, tallest);
      }
   }

   @Test
   void onlyASwatchNearTheLineHeightIsShortened() {
      int[][] expected = { { 6, 5, 11 }, { 15, 11, 5 }, { 18, 14, 2 }, { 50, 14, 2 } };

      for(int[] e : expected) {
         KeyLayout k = twoAndTwo(F12, sized(e[0]), sized(e[0]));
         assertEquals(e[1], k.entries().get(0).getSwatchHeight(), "size " + e[0]);
         assertEquals(e[2], swatchGap(k), "size " + e[0]);
      }
   }

   @Test
   void unequalSwatchesKeepTheGap() {
      for(int[] sizes : new int[][] { { 50, 6 }, { 6, 50 }, { 50, 15 }, { 15, 50 } }) {
         String at = sizes[0] + " over " + sizes[1];
         assertTrue(swatchGap(twoAndTwo(F12, sized(sizes[0]), sizedLine(sizes[1]))) >= 2, at);
         assertTrue(swatchGap(twoAndTwo(F12, sizedLine(sizes[0]), sized(sizes[1]))) >= 2, at);
      }
   }

   @Test
   void aShortenedSwatchMovesNoLabel() {
      // recorded with the swatch as tall as the line
      KeyLayout k = twoAndTwo(F12, sized(50), sized(50));
      List<ResolvedKeyEntry> e = k.entries();
      assertEquals(List.of(20, 82, 20, 82), e.stream().map(ResolvedKeyEntry::getTextX).toList());
      assertEquals(List.of(0, 62, 0, 62), e.stream().map(ResolvedKeyEntry::getSwatchX).toList());
      assertEquals(112, k.width());
      assertEquals(14, e.get(0).getSwatchWidth());

      k = twoAndTwo(F12, sizedLine(50), sizedLine(50));
      e = k.entries();
      assertEquals(List.of(44, 130, 44, 130), e.stream().map(ResolvedKeyEntry::getTextX).toList());
      assertEquals(160, k.width());
      assertEquals(35, e.get(0).getSwatchWidth());
   }

   @Test
   void aCopyKeepsTheRoomOfItsSwatches() {
      KeyLayout k = twoAndTwo(F12, sized(50), sized(50));
      assertEquals(k.width(), k.copy().width());
      assertEquals(k.moreX(), k.copy().moreX());
   }

   @Test
   void aLegendLaidOutOnOneLineKeepsItsFullSwatch() {
      KeyLayout k = KeyLayout.of(RunContent.key(F12, Color.BLACK, four(sized(50), sized(50)), MORE),
                                 M, 1);
      assertTrue(k.entries().stream().allMatch(e -> e.getSwatchHeight() == 16));
      assertTrue(k.entries().stream().allMatch(e -> e.getSwatchWidth() == 16));
   }

   @Test
   void aTinyLineStillHasASwatch() {
      TextMeasurer tiny = new FakeTextMeasurer() {
         @Override
         public float height(Font font) {
            return 2;
         }
      };
      KeyLayout k = KeyLayout.of(RunContent.key(F12, Color.BLACK, four(sized(50), sized(50)), MORE),
                                 tiny, 2);
      assertTrue(k.entries().stream().allMatch(e -> e.getSwatchHeight() == 1));
   }

   @Test
   void lineTwoIsUsedByAnEntryOrTheMoreText() {
      KeyLayout k = layout2(GREEK4);
      assertFalse(k.usesLineTwo());
      k.fill(130);
      assertTrue(k.usesLineTwo());
      assertTrue(layout2(keys(33, entry("A"), entry("B"))).usesLineTwo());
      assertFalse(layout2(KeyEntries.NONE).usesLineTwo());
      assertFalse(layout(keys(33, entry("A"))).usesLineTwo());
   }

   @Test
   void aSettledLineMovesWithItsSwatch() {
      KeyLayout k = layout2(squares("Alpha", "Beta"));
      List<ResolvedKeyEntry> at = k.entries(TitleColumn.Align.START, 0);
      List<ResolvedKeyEntry> moved = k.entries(TitleColumn.Align.START, 8);

      for(int i = 0; i < 2; i++) {
         assertEquals(0, at.get(i).getTop());
         assertEquals(8, moved.get(i).getTop());
         assertEquals(at.get(i).getSwatchTop() + 8, moved.get(i).getSwatchTop());
         assertEquals(at.get(i).getTextX(), moved.get(i).getTextX());
      }
   }

   // a swatch at a legend's Symbol Size
   private static KeySwatch sized(int size) {
      return scaled(b -> Math.round(b * size / 12f), 4);
   }

   private static KeySwatch sizedLine(int size) {
      KeySwatch square = sized(size);

      return new KeySwatch() {
         @Override
         public int width(int h) {
            return Math.round(h * 30f / 12);
         }

         @Override
         public int height(int base) {
            return square.height(base);
         }

         @Override
         public int labelGap(int base) {
            return square.labelGap(base);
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

   // two entries of one swatch, then two of another
   private static KeyEntries four(KeySwatch one, KeySwatch two) {
      return keys(4, new KeyEntry("Alpha", one), new KeyEntry("Betas", one),
                  new KeyEntry("Gamma", two), new KeyEntry("Delta", two));
   }

   // laid out with the first swatch on line one and the second on line two
   private static KeyLayout twoAndTwo(Font font, KeySwatch one, KeySwatch two) {
      KeyLayout k = KeyLayout.of(RunContent.key(font, Color.BLACK, four(one, two), MORE), M, 2);
      int line = (int) Math.ceil(M.height(font));

      for(int room = 1; room < 1000; room++) {
         KeyLayout copy = k.copy();
         copy.fill(room);
         List<ResolvedKeyEntry> e = copy.entries();

         if(e.size() == 4 && e.get(1).getTop() == 0 && e.get(2).getTop() == line) {
            return copy;
         }
      }

      return fail("no room holds two entries on each line");
   }

   // from the lowest swatch on line one to the highest on line two
   private static int swatchGap(KeyLayout k) {
      int bottom = k.entries().stream().filter(e -> e.getTop() == 0)
         .mapToInt(e -> e.getSwatchTop() + e.getSwatchHeight()).max().orElseThrow();
      int top = k.entries().stream().filter(e -> e.getTop() > 0)
         .mapToInt(ResolvedKeyEntry::getSwatchTop).min().orElseThrow();
      return top - bottom;
   }

   @Test
   void oneLineIsUnchanged() {
      KeyLayout k = layout(GREEK4);
      assertEquals(1, k.lines());
      assertEquals(0, k.moreTop());
      assertEquals(146, k.narrower().narrower().width());
   }
}
