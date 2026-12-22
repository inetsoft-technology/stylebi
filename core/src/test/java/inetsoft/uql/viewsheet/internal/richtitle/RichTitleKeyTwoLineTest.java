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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A wrapping legend's two lines of room: swatches of two lines stay apart at every Symbol Size,
 * and entries that need one line follow the cell's own vertical alignment.
 */
@Tag("core")
class RichTitleKeyTwoLineTest {
   private static final Font F11 = new Font("Dialog", Font.PLAIN, 11);
   private static final TextMeasurer M = new FakeTextMeasurer();
   // 15 px, so a line is odd and half of it rounds down
   private static final int LINE = (int) Math.ceil(M.height(F11));
   // wide enough for all six entries on one line
   private static final int ONE_LINE = 600;
   // wraps to two lines at every Symbol Size
   private static final int TWO_LINES = 170;

   // a Top, Center, Bottom or Auto cell; the last column is where one line of entries goes
   @ParameterizedTest
   @CsvSource({ "6,START,0", "6,CENTER,7", "6,END,15", "6,,0",
                "15,START,0", "15,CENTER,7", "15,END,15", "15,,0",
                "50,START,0", "50,CENTER,7", "50,END,15", "50,,0" })
   void oneLineOfEntriesFollowsTheCell(int symbolSize, TitleCell.VAlign vAlign, int offset) {
      Laid laid = lay(symbolSize, vAlign, 2, ONE_LINE, 0, 6);
      Laid top = lay(symbolSize, TitleCell.VAlign.START, 2, ONE_LINE, 0, 6);

      assertEquals(2 * LINE, laid.cell.getHeight());
      assertEquals(6, laid.entries.size());

      for(int i = 0; i < 6; i++) {
         ResolvedKeyEntry e = laid.entries.get(i);
         ResolvedKeyEntry t = top.entries.get(i);
         assertEquals(offset, e.getTop());
         assertEquals(t.getSwatchTop() + offset, e.getSwatchTop());
         // one line keeps the swatch the Symbol Size asks for, up to the line
         assertEquals(Math.min(LINE, swatchHeight(symbolSize)), e.getSwatchHeight());
      }
   }

   @ParameterizedTest
   @CsvSource({ "6,START", "6,CENTER", "6,END", "6,",
                "15,START", "15,CENTER", "15,END", "15,",
                "50,START", "50,CENTER", "50,END", "50," })
   void swatchesOfTwoLinesStayApart(int symbolSize, TitleCell.VAlign vAlign) {
      Laid laid = lay(symbolSize, vAlign, 2, TWO_LINES, 0, 6);
      ResolvedKeyEntry one = laid.entries.get(0);
      ResolvedKeyEntry two = laid.entries.get(laid.entries.size() - 1);

      assertEquals(2 * LINE, laid.cell.getHeight());
      assertEquals(0, one.getTop());
      assertEquals(LINE, two.getTop());
      assertTrue(two.getSwatchTop() - (one.getSwatchTop() + one.getSwatchHeight()) >= 2);

      for(ResolvedKeyEntry e : laid.entries) {
         assertEquals(Math.min(LINE - 2, swatchHeight(symbolSize)), e.getSwatchHeight());
      }
   }

   // the smaller drawing sits in the slot the line breaks were measured with
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aCappedSwatchKeepsItsSlot(boolean wide) {
      Laid laid = lay(50, null, 2, TWO_LINES, 0, 6, wide);
      ResolvedKeyEntry e = laid.entries.get(0);
      int slot = wide ? Math.round(LINE * 30f / 12) : LINE;
      int drawn = wide ? Math.round((LINE - 2) * 30f / 12) : LINE - 2;

      assertEquals(drawn, e.getSwatchWidth());
      assertEquals((slot - drawn) / 2, e.getSwatchX());
      assertEquals(slot + Math.round(0.3f * 11), e.getTextX());
   }

   // line two holding only "+N more" has no swatch to touch, and the entries aren't moved
   @ParameterizedTest
   @CsvSource({ "START", "CENTER", "END" })
   void aMoreOnLineTwoLeavesLineOneAlone(TitleCell.VAlign vAlign) {
      Laid laid = lay(50, vAlign, 2, ONE_LINE, 0, 33);

      assertEquals(LINE, laid.run.getMoreTop());

      for(ResolvedKeyEntry e : laid.entries) {
         assertEquals(0, e.getTop());
         assertEquals(LINE, e.getSwatchHeight());
      }
   }

   @ParameterizedTest
   @CsvSource({ "START,0,0", "CENTER,10,7", "END,20,15", ",0,0" })
   void aTallFixedRowPlacesTheOneLine(TitleCell.VAlign vAlign, int lineTop, int offset) {
      Laid laid = lay(15, vAlign, 2, ONE_LINE, 50, 6);

      assertEquals(lineTop, laid.cell.getLines().get(0).getTop());
      assertEquals(offset, laid.entries.get(0).getTop());
   }

   @ParameterizedTest
   @CsvSource({ "START", "CENTER", "END" })
   void aLegendWithoutWrapIsUnchanged(TitleCell.VAlign vAlign) {
      Laid laid = lay(50, vAlign, 1, ONE_LINE, 0, 6);

      assertEquals(LINE, laid.cell.getHeight());
      assertEquals(0, laid.entries.get(0).getTop());
      assertEquals(0, laid.entries.get(0).getSwatchTop());
      assertEquals(LINE, laid.entries.get(0).getSwatchHeight());
   }

   private record Laid(ResolvedCell cell, ResolvedRun run, List<ResolvedKeyEntry> entries) {
   }

   private static Laid lay(int symbolSize, TitleCell.VAlign vAlign, int maxLines, int width,
                           int rowHeight, int total)
   {
      return lay(symbolSize, vAlign, maxLines, width, rowHeight, total, false);
   }

   private static Laid lay(int symbolSize, TitleCell.VAlign vAlign, int maxLines, int width,
                           int rowHeight, int total, boolean wide)
   {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(rowHeight, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(maxLines);
      cell.setVAlign(vAlign);
      cell.getRuns().add(new KeyRun("k"));
      title.getCells().add(cell);
      Map<String, RunContent> content = new HashMap<>();
      content.put("k", RunContent.key(F11, Color.BLACK, keys(symbolSize, total, wide),
                                      "+{0} more"));
      ResolvedCell resolved = RichTitleLayout.layout(title, content, width, M).getCells().get(0);
      ResolvedRun run = resolved.getLines().get(0).getRuns().get(0);
      return new Laid(resolved, run, run.getEntries());
   }

   // the height a legend of the Symbol Size asks for, before the line caps it
   private static int swatchHeight(int symbolSize) {
      return Math.round(Math.round(0.75f * 11) * symbolSize / 12f);
   }

   // up to six recorded entries of a legend with the total
   private static KeyEntries keys(int symbolSize, int total, boolean wide) {
      KeySwatch swatch = new KeySwatch() {
         @Override
         public int width(int height) {
            return wide ? Math.round(height * 30f / 12) : height;
         }

         @Override
         public int height(int base) {
            return Math.round(base * symbolSize / 12f);
         }

         @Override
         public void paint(Graphics2D g, int x, int y, int height) {
         }

         @Override
         public String svg(int height) {
            return "<svg/>";
         }
      };

      return new KeyEntries() {
         @Override
         public List<KeyEntry> entries() {
            return Collections.nCopies(6, new KeyEntry("AAAA", swatch));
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
}
