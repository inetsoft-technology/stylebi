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
import java.awt.Insets;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How a key fits its row: its entries give way before a label is cut or a value shrinks, and
 * no height decision depends on them.
 */
@Tag("core")
class RichTitleKeyFitTest {
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final Font F20 = new Font("Dialog", Font.PLAIN, 20);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final String MORE = "+{0} more";
   private static final Color PILL = new Color(0xe0f5f3);
   private static final String ELLIPSIS = RichTitleLayout.ELLIPSIS;
   // 202 wide, 146 with two shown, 97 at the floor
   private static final String[] GREEK = { "Alpha", "Beta", "Gamma", "Delta" };
   // 27 characters, 162 wide
   private static final String QUARTERLY = "Quarterly revenue by region";
   // Auto, then a cell's own settings
   private static final TitleCell.VAlign[] V_ALIGNS = {
      null, TitleCell.VAlign.START, TitleCell.VAlign.CENTER, TitleCell.VAlign.END
   };

   @Test
   void loneKeyGivesWayToItsCell() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.row();
      t.key(t.cell(0, 0), squares(GREEK));

      ResolvedRun key = keyRun(t.layout(150));
      assertEquals(List.of("Alpha", "Beta"), labels(key));
      assertEquals("+2 more", key.getMore());
      assertEquals(146, key.getWidth());

      key = keyRun(t.layout(96));
      assertEquals(List.of("Alp" + ELLIPSIS), labels(key));
      assertEquals("+3 more", key.getMore());
      assertTrue(key.getWidth() <= 96);
   }

   @Test
   void loneKeyInAnAutoColumnGivesWayToTheLane() {
      Title t = new Title();
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.key(t.cell(0, 0), squares(GREEK));

      ResolvedRichTitle rt = t.layout(150);
      ResolvedRun key = keyRun(rt);
      assertEquals(List.of("Alpha", "Beta"), labels(key));
      assertEquals(146, rt.getColumnWidths()[0]);

      key = keyRun(t.layout(96));
      assertEquals(List.of("Alp" + ELLIPSIS), labels(key));
      assertTrue(key.getWidth() <= 96);
   }

   @Test
   void moreNoteWiderThanTheLastEntryStillGivesWay() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.row();
      // 196 wide; three shown and "+1 more" is 201
      t.key(t.cell(0, 0), squares("North", "South", "East", "West"));

      ResolvedRun key = keyRun(t.layout(160));
      assertEquals(List.of("North", "South"), labels(key));
      assertEquals("+2 more", key.getMore());
      assertEquals(152, key.getWidth());
   }

   @Test
   void keyGivesWayBeforeTheTitleIsCut() {
      Title t = quarterlyAndKey();

      ResolvedRichTitle rt = t.layout(162 + 16 + 146);
      assertEquals(QUARTERLY, textAt(rt, 0, 0));
      ResolvedRun key = keyRun(rt);
      assertEquals(2, key.getEntries().size());
      assertEquals("+2 more", key.getMore());

      rt = t.layout(162 + 16 + 96);
      key = keyRun(rt);
      assertEquals(List.of("Alpha"), labels(key));
      assertEquals("+3 more", key.getMore());
      assertTrue(textAt(rt, 0, 0).endsWith(ELLIPSIS));
   }

   @Test
   void keyGivesWayBeforeAValueShrinks() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.row();
      TitleCell cell = t.cell(0, 0);
      t.text(cell, "Revenue");
      t.value(cell, "$1,234,567", "$1.2M", 8);
      t.key(cell, squares(GREEK));
      // 42 + 60 + 9 + 202 = 313 at full width; 42 + 60 + 9 + 97 = 208 with the key at its floor
      ResolvedLine line = t.layout(250).getCells().get(0).getLines().get(0);
      ResolvedRun value = line.getRuns().get(1);
      assertEquals("$1,234,567", value.getText());
      assertEquals(12f, value.getAwtFont().getSize2D());
      ResolvedRun key = line.getRuns().get(2);
      assertEquals("key", key.getKind());
      assertTrue(key.getEntries().size() < GREEK.length);
      assertTrue(line.getWidth() <= 250);
   }

   @Test
   void badgeGapToNeighbours() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.row();
      TitleCell cell = t.cell(0, 0);
      t.text(cell, "Sales");
      t.key(cell, squares("A"));
      t.text(cell, "Total");
      List<ResolvedRun> runs = t.layout(400).getCells().get(0).getLines().get(0).getRuns();
      assertEquals(30 + 9, runs.get(1).getX());
      assertEquals(19, runs.get(1).getWidth());
      assertEquals(30 + 9 + 19 + 9, runs.get(2).getX());
   }

   @Test
   void keyNeverSplits() {
      for(int w = 100; w <= 400; w += 10) {
         List<ResolvedRun> keys = keyRuns(revenueMix(squares("A", "B", "C")).layout(w));
         assertEquals(1, keys.size(), "width " + w);
         ResolvedRun key = keys.get(0);
         assertEquals(3, key.getEntries().size() + hidden(key), "width " + w);
      }
   }

   @Test
   void aWrapBreaksBeforeAndAfterAKey() {
      // 42 + 9 + 61 at the stand-in width, wider than 100
      Title before = new Title();
      before.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      before.row();
      TitleCell cell = before.cell(0, 0);
      cell.setMaxLines(2);
      before.text(cell, "Revenue");
      before.key(cell, squares("A", "B", "C"));
      List<ResolvedLine> lines = before.layout(100).getCells().get(0).getLines();
      assertEquals(2, lines.size());
      assertEquals(List.of("Revenue"), texts(lines.get(0)));
      assertEquals(1, lines.get(1).getRuns().size());
      assertEquals(3, lines.get(1).getRuns().get(0).getEntries().size());

      Title after = new Title();
      after.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      after.row();
      cell = after.cell(0, 0);
      cell.setMaxLines(2);
      after.key(cell, squares("A", "B", "C"));
      after.text(cell, "Revenue");
      lines = after.layout(100).getCells().get(0).getLines();
      assertEquals(2, lines.size());
      assertEquals("key", lines.get(0).getRuns().get(0).getKind());
      assertEquals(1, lines.get(0).getRuns().size());
      assertEquals(List.of("Revenue"), texts(lines.get(1)));
   }

   @Test
   void wrapIgnoresEntries() {
      for(int w = 100; w <= 400; w += 10) {
         ResolvedRichTitle none = revenueMix(KeyEntries.NONE).layout(w);

         for(KeyEntries keys : List.of(squares("A", "B"), many(30))) {
            ResolvedRichTitle rt = revenueMix(keys).layout(w);
            assertEquals(lineCount(none), lineCount(rt), "width " + w);
            assertEquals(none.getContentHeight(), rt.getContentHeight(), "width " + w);
         }
      }
   }

   @Test
   void hideWhenNarrowIgnoresEntries() {
      for(int lead : new int[] { 0, 40 }) {
         boolean shown = false;
         boolean hidden = false;

         for(int w = 150; w <= 450; w += 10) {
            ResolvedRichTitle none = hideRow(KeyEntries.NONE).layout(w, lead, 20);
            boolean badge = at(none, 0, 1) != null;
            shown |= badge;
            hidden |= !badge;

            for(KeyEntries keys : List.of(squares("A", "B"), many(30))) {
               ResolvedRichTitle rt = hideRow(keys).layout(w, lead, 20);
               String at = "lead " + lead + ", width " + w;
               assertEquals(badge, at(rt, 0, 1) != null, at);
               assertEquals(none.getContentHeight(), rt.getContentHeight(), at);
            }
         }

         assertTrue(shown && hidden, "lead " + lead);
      }
   }

   @Test
   void twoKeysBothGiveWay() {
      boolean rightAlone = false;

      // 592 at full width, 388 with both keys at their floors
      for(int w = 300; w <= 620; w++) {
         ResolvedRichTitle rt = twoKeys().layout(w);
         ResolvedRun left = keyAt(rt, 0, 1);
         ResolvedRun right = keyAt(rt, 0, 2);
         String text = textAt(rt, 0, 0);
         String at = "width " + w;

         if(text == null || text.endsWith(ELLIPSIS)) {
            assertTrue(left.getEntries().size() <= 1, at);
            assertTrue(right.getEntries().size() <= 1, at);
         }

         if(left.getEntries().size() < 4) {
            assertTrue(right.getEntries().size() <= 1, at);
         }

         rightAlone |= left.getEntries().size() == 4 && right.getEntries().size() < 4;
      }

      assertTrue(rightAlone);

      ResolvedRichTitle rt = twoKeys().layout(388);
      assertEquals(QUARTERLY, textAt(rt, 0, 0));
      assertEquals(1, keyAt(rt, 0, 1).getEntries().size());
      assertEquals(1, keyAt(rt, 0, 2).getEntries().size());
   }

   @Test
   void keptKeyNeverFollowsACutLabel() {
      Title t = quarterlyAndKey();
      boolean cut = false;

      for(int w = 20; w <= 400; w++) {
         ResolvedRichTitle rt = t.layout(w);
         // the key always shows
         keyAt(rt, 0, 1);

         for(ResolvedCell cell : rt.getCells()) {
            if(!endsInEllipsis(cell)) {
               continue;
            }

            cut = true;

            for(ResolvedCell other : rt.getCells()) {
               if(other.getRow() == cell.getRow() && other.getCol() > cell.getCol()) {
                  for(ResolvedRun key : keyRuns(other)) {
                     assertTrue(key.getEntries().size() <= 1, "width " + w);
                  }
               }
            }
         }
      }

      assertTrue(cut);
   }

   @Test
   void keyGivesWayForAnotherRowsTitle() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.row();
      t.text(t.cell(0, 0), QUARTERLY);
      t.text(t.cell(1, 0), "Sales");
      t.key(t.cell(1, 1), squares(GREEK));

      ResolvedRichTitle rt = t.layout(162 + 16 + 202);
      assertEquals(QUARTERLY, textAt(rt, 0, 0));
      assertEquals(4, keyAt(rt, 1, 1).getEntries().size());

      // the key at its natural width leaves the title 122
      rt = t.layout(340);
      assertEquals(QUARTERLY, textAt(rt, 0, 0));
      ResolvedRun key = keyAt(rt, 1, 1);
      assertEquals(List.of("Alpha", "Beta"), labels(key));
      assertEquals("+2 more", key.getMore());
   }

   @Test
   void keyKeepsItsEntriesForOverflowItCannotHelp() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.row();
      // across both columns, so its room is the lane whatever the key does; 288 wide
      TitleCell title = t.cell(0, 0);
      title.setColSpan(2);
      t.text(title, "Quarterly revenue by region, channel and product");
      t.text(t.cell(1, 0), "Sales");
      t.key(t.cell(1, 1), squares(GREEK));

      // the second row fits with the key at its natural width
      ResolvedRichTitle rt = t.layout(260);
      assertTrue(textAt(rt, 0, 0).endsWith(ELLIPSIS));
      assertEquals("Sales", textAt(rt, 1, 0));
      ResolvedRun key = keyAt(rt, 1, 1);
      assertEquals(4, key.getEntries().size());
      assertNull(key.getMore());
   }

   @Test
   void cutOnlyAtTheFloorAndNeverWidens() {
      KeyLayout full = KeyLayout.of(RunContent.key(F12, Color.BLACK, squares(GREEK), MORE), M);
      full.cut(50);
      assertEquals(202, full.width());
      assertEquals("Alpha", full.entries().get(0).getLabel());

      // 19 wide; "x" and the ellipsis would be wider
      KeyLayout one = KeyLayout.of(RunContent.key(F12, Color.BLACK, squares("x"), MORE), M);
      one.cut(5);
      assertEquals(19, one.width());
      assertEquals("x", one.entries().get(0).getLabel());
   }

   @Test
   void legendOnlyWrapCellIsTwoLinesTall() {
      Title t = wrapLegend(TitleColumn.Align.START, 0, squares(GREEK));
      ResolvedRun key = keyRun(t.layout(150));
      assertEquals(2, key.getKeyLines());
      assertEquals(List.of("Alpha", "Beta", "Gamma"), labelsOn(key, 0));
      assertEquals(List.of(0, 55, 104), swatchXsOn(key, 0));
      assertEquals(List.of("Delta"), labelsOn(key, 16));
      assertEquals(List.of(0), swatchXsOn(key, 16));
      assertNull(key.getMore());
      assertEquals(32, key.getHeight());

      t.cellAt(0, 0).setMaxLines(1);
      key = keyRun(t.layout(150));
      assertEquals(1, key.getKeyLines());
      assertEquals(List.of("Alpha", "Beta"), labels(key));
      assertEquals("+2 more", key.getMore());
      assertEquals(146, key.getWidth());
      assertEquals(16, key.getHeight());
   }

   @Test
   void fillFirstAtLane100() {
      ResolvedRun key = keyRun(wrapLegend(TitleColumn.Align.START, 0, squares(GREEK)).layout(100));
      assertEquals(List.of("Alpha", "Beta"), labelsOn(key, 0));
      assertEquals(92, lineEnd(key, 0));
      assertEquals(List.of("Gamma", "Delta"), labelsOn(key, 16));
      assertEquals(98, lineEnd(key, 16));
      assertNull(key.getMore());
      assertEquals(98, key.getWidth());
   }

   @Test
   void twoLinesTallWhateverTheEntries() {
      List<KeyEntries> all = List.of(KeyEntries.NONE, squares("Alpha"), squares("Alpha", "Beta"),
                                     squares(GREEK), ofTotal(40, many(30)));

      for(int w = 60; w <= 600; w += 10) {
         for(KeyEntries keys : all) {
            String at = "width " + w + ", " + keys.entries().size() + " entries";
            Title t = wrapLegend(TitleColumn.Align.START, 0, keys);
            ResolvedRichTitle two = t.layout(w);
            t.cellAt(0, 0).setMaxLines(1);
            ResolvedRichTitle one = t.layout(w);
            assertEquals(32, two.getContentHeight(), at);
            assertEquals(one.getContentHeight() + 16, two.getContentHeight(), at);
            assertEquals(2, keyRun(two).getKeyLines(), at);
         }
      }
   }

   @Test
   void wrapOffKeepsOneLine() {
      Title t = wrapLegend(TitleColumn.Align.START, 0, squares(GREEK));
      t.cellAt(0, 0).setMaxLines(1);
      ResolvedRichTitle rt = t.layout(150);
      ResolvedRun key = keyRun(rt);
      assertEquals(16, rt.getContentHeight());
      assertEquals(16, key.getHeight());
      assertEquals(1, key.getKeyLines());
      assertEquals(List.of("Alpha", "Beta"), labelsOn(key, 0));
      assertEquals(2, key.getEntries().size());
      assertEquals("+2 more", key.getMore());
      assertEquals(104, key.getMoreX());
      assertNull(key.getMoreTop());
      assertEquals(146, key.getWidth());
   }

   @Test
   void mixedWrapCellKeepsTheLegendOnOneLine() {
      for(String lead : List.of("text", "symbol", "badge")) {
         for(int w = 60; w <= 400; w += 10) {
            Title t = new Title();
            t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
            t.row();
            TitleCell cell = t.cell(0, 0);
            cell.setMaxLines(2);

            if("text".equals(lead)) {
               t.text(cell, "Revenue");
            }
            else if("symbol".equals(lead)) {
               t.symbol(cell, SymbolShape.UP);
            }
            else {
               t.badge(cell, "12.4%");
            }

            t.key(cell, squares(GREEK));
            String at = lead + ", width " + w;
            ResolvedRun key = keyRun(t.layout(w));
            assertEquals(1, key.getKeyLines(), at);
            assertEquals(16, key.getHeight(), at);
            assertTrue(key.getEntries().stream().allMatch(e -> e.getTop() == 0), at);
            assertNull(key.getMoreTop(), at);
         }
      }
   }

   @Test
   void wrapsInAnAutoColumnToo() {
      for(TitleColumn.Align align : List.of(TitleColumn.Align.END, TitleColumn.Align.START)) {
         ResolvedRichTitle rt =
            wrapLegend(TitleColumn.Width.AUTO, align, 0, squares(GREEK)).layout(150);
         ResolvedRun key = keyRun(rt);
         String at = align.toString();
         assertEquals(147, rt.getColumnWidths()[0], at);
         assertEquals(List.of("Alpha", "Beta", "Gamma"), labelsOn(key, 0), at);
         assertEquals(List.of("Delta"), labelsOn(key, 16), at);
         assertEquals(List.of(align == TitleColumn.Align.END ? 104 : 0), swatchXsOn(key, 16), at);
         assertEquals(32, key.getHeight(), at);
      }
   }

   @Test
   void baselineRowAlignsLineOne() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.text(t.cell(0, 0), "Revenue", F20);
      TitleCell legend = t.cell(0, 1);
      legend.setMaxLines(2);
      t.key(legend, squares(GREEK));

      ResolvedRichTitle rt = t.layout(400);
      ResolvedLine textLine = at(rt, 0, 0).getLines().get(0);
      ResolvedRun text = textLine.getRuns().get(0);
      ResolvedLine keyLine = at(rt, 0, 1).getLines().get(0);
      ResolvedRun key = keyLine.getRuns().get(0);
      assertEquals(2, key.getKeyLines());
      assertEquals(8, keyLine.getTop());
      assertTrue(key.getEntries().stream().allMatch(e -> e.getTop() == 0));
      assertEquals(textLine.getTop() + text.getTop() + text.getAscent(),
                   keyLine.getTop() + key.getTop() + key.getAscent());
      assertEquals(40, rt.getRowHeights()[0]);
   }

   @Test
   void endColumnBreaksBeforeTheTitleIsCut() {
      Title t = revenueAndLegend();
      ResolvedRichTitle rt = t.layout(250);
      ResolvedRun key = keyAt(rt, 0, 1);
      assertEquals("Revenue", textAt(rt, 0, 0));
      assertEquals(List.of("Alpha", "Beta", "Gamma"), labelsOn(key, 0));
      assertEquals(List.of("Delta"), labelsOn(key, 16));
      assertEquals(List.of(104), swatchXsOn(key, 16));
      assertEquals(147, rt.getColumnWidths()[1]);
      assertNull(key.getMore());

      t.cellAt(0, 1).setMaxLines(1);
      rt = t.layout(250);
      key = keyAt(rt, 0, 1);
      assertEquals("Revenue", textAt(rt, 0, 0));
      assertEquals(List.of("Alpha", "Beta"), labels(key));
      assertEquals("+2 more", key.getMore());
   }

   @Test
   void theTitleIsCutOnlyAtTheLegendsFloor() {
      Title t = revenueAndLegend();
      boolean cut = false;

      for(int w = 40; w <= 260; w++) {
         ResolvedRichTitle rt = t.layout(w);
         ResolvedRun key = keyAt(rt, 0, 1);
         String at = "width " + w;

         if("Revenue".equals(textAt(rt, 0, 0))) {
            continue;
         }

         // 42 for the title, 16 for the gap and 43 for the legend's floor
         assertTrue(w < 101, at);
         cut = true;
         assertEquals(1, key.getEntries().size(), at);
         assertEquals(0, key.getEntries().get(0).getTop(), at);
         assertEquals("+3 more", key.getMore(), at);
         assertEquals(16, key.getMoreTop(), at);
      }

      assertTrue(cut);
   }

   @Test
   void firstLabelTooLongForLineOne() {
      ResolvedRun key = keyRun(wrapLegend(TitleColumn.Align.START, 0,
                                          squares("North America", "EU", "UK", "JP")).layout(90));
      assertEquals(List.of("North Ameri" + ELLIPSIS), labelsOn(key, 0));
      assertEquals(85, lineEnd(key, 0));
      assertEquals(List.of("EU"), labelsOn(key, 16));
      assertEquals("+2 more", key.getMore());
      assertEquals(16, key.getMoreTop());
      assertEquals(37, key.getMoreX());
      assertEquals(85, key.getWidth());
   }

   @Test
   void p1LineTwoFitsAtEveryNarrowLane() {
      // 91 + 79 and 85 + 81 at the floor; "+3 more" alone is 42
      List<String[]> all = List.of(new String[] { "North America", "EU", "UK", "JP" },
                                   new String[] { "Northeastern", "B", "C", "D" });

      for(String[] labels : all) {
         boolean entries = false;
         boolean moreAlone = false;

         for(int w = 30; w <= 90; w++) {
            ResolvedRichTitle rt = wrapLegend(TitleColumn.Align.START, 0, squares(labels))
               .layout(w);
            ResolvedRun key = keyRun(rt);
            String at = labels[0] + ", lane " + w;
            assertEquals(2, key.getKeyLines(), at);

            if(entriesOn(key, 16).isEmpty()) {
               moreAlone |= key.getMore() != null;
               continue;
            }

            entries = true;
            int end = lineRight(rt, 0, 0, 16);
            assertTrue(end <= w, at + ", line two ends at " + end);
         }

         assertTrue(entries && moreAlone, labels[0]);
      }

      ResolvedRun key = keyRun(wrapLegend(TitleColumn.Align.START, 0,
                                          squares("North America", "EU", "UK", "JP")).layout(60));
      assertEquals(List.of("North" + ELLIPSIS), labelsOn(key, 0));
      assertEquals(List.of(), labelsOn(key, 16));
      assertEquals("+3 more", key.getMore());
      assertEquals(16, key.getMoreTop());
      assertEquals(0, key.getMoreX());
   }

   @Test
   void p1EndColumnLinesStayInTheLane() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.text(t.cell(0, 0), "Revenue");
      TitleCell legend = t.cell(0, 1);
      legend.setMaxLines(2);
      t.key(legend, squares("North America", "EU", "UK", "JP"));

      for(int w = 60; w <= 105; w++) {
         ResolvedRichTitle rt = t.layout(w);
         ResolvedRun key = keyAt(rt, 0, 1);
         String at = "lane " + w;
         assertEquals(2, key.getKeyLines(), at);
         String first = entriesOn(key, 0).get(0).getLabel();

         // a first label at its one-character floor may still pass the lane
         if(!(first.length() == 2 && first.endsWith(ELLIPSIS))) {
            int end = lineRight(rt, 0, 1, 0);
            assertTrue(end <= w, at + ", line one ends at " + end);
         }

         if(!entriesOn(key, 16).isEmpty()) {
            int end = lineRight(rt, 0, 1, 16);
            assertTrue(end <= w, at + ", line two ends at " + end);
         }
      }
   }

   @Test
   void aLaterEntryWiderThanALineGivesWay() {
      ResolvedRun key = keyRun(wrapLegend(TitleColumn.Align.START, 0,
                                          squares("EU", "North America", "UK")).layout(90));
      assertEquals(List.of("EU"), labelsOn(key, 0));
      assertEquals(1, key.getEntries().size());
      assertEquals("+2 more", key.getMore());
      assertEquals(16, key.getMoreTop());
      assertEquals(0, key.getMoreX());
   }

   @Test
   void lineTwosFloorClips() {
      ResolvedRun key = keyRun(wrapLegend(TitleColumn.Align.START, 0, squares(GREEK)).layout(40));
      assertEquals(List.of("Alp" + ELLIPSIS), labelsOn(key, 0));
      assertEquals(1, key.getEntries().size());
      assertEquals("+3 more", key.getMore());
      assertEquals(16, key.getMoreTop());
      assertEquals(32, key.getHeight());
   }

   @Test
   void pastTheCapAtLane600() {
      KeyEntries keys = ofTotal(35, squares(Collections.nCopies(30, "A").toArray(new String[0])));
      ResolvedRun key = keyRun(wrapLegend(TitleColumn.Align.START, 0, keys).layout(600));
      assertEquals(19, entriesOn(key, 0).size());
      assertEquals(11, entriesOn(key, 16).size());
      assertEquals("+5 more", key.getMore());
      assertEquals(16, key.getMoreTop());
      assertEquals(341, key.getMoreX());
      assertEquals(577, key.getWidth());
   }

   @Test
   void fixedRowTooShortKeepsOneLine() {
      ResolvedRun key = keyRun(wrapLegend(TitleColumn.Align.START, 20, squares(GREEK)).layout(400));
      assertEquals(1, key.getKeyLines());
      assertEquals(16, key.getHeight());
      assertTrue(key.getEntries().stream().allMatch(e -> e.getTop() == 0));

      key = keyRun(wrapLegend(TitleColumn.Align.START, 32, squares(GREEK)).layout(400));
      assertEquals(2, key.getKeyLines());
      assertEquals(32, key.getHeight());

      // 14 + 4 + 14 holds two lines, 14 + 4 + 13 doesn't
      key = keyRun(spanLegend(14, 14).layout(400));
      assertEquals(2, key.getKeyLines());
      assertEquals(32, key.getHeight());

      key = keyRun(spanLegend(14, 13).layout(400));
      assertEquals(1, key.getKeyLines());
      assertEquals(16, key.getHeight());
   }

   @Test
   void fixedRowCountsThePadding() {
      Title t = wrapLegend(TitleColumn.Align.START, 32, squares(GREEK));
      t.cellAt(0, 0).setBox(padded());
      ResolvedRun key = keyRun(t.layout(400));
      assertEquals(1, key.getKeyLines());
      assertEquals(16, key.getHeight());

      t = wrapLegend(TitleColumn.Align.START, 38, squares(GREEK));
      t.cellAt(0, 0).setBox(padded());
      key = keyRun(t.layout(400));
      assertEquals(2, key.getKeyLines());
      assertEquals(32, key.getHeight());
   }

   @Test
   void paddingKeepsTheSplit() {
      for(KeyEntries keys : List.of(KeyEntries.NONE, squares(GREEK), many(30))) {
         Title t = wrapLegend(TitleColumn.Align.START, 0, keys);
         t.cellAt(0, 0).setBox(padded());
         ResolvedRichTitle rt = t.layout(166);
         assertEquals(38, rt.getContentHeight(), keys.entries().size() + " entries");
      }

      Title t = wrapLegend(TitleColumn.Align.START, 0, squares(GREEK));
      t.cellAt(0, 0).setBox(padded());
      ResolvedRun key = keyRun(t.layout(166));
      assertEquals(List.of("Alpha", "Beta", "Gamma"), labelsOn(key, 0));
      assertEquals(List.of("Delta"), labelsOn(key, 16));
      assertNull(key.getMore());
   }

   @Test
   void huggingBoxCoversBothLines() {
      Title t = wrapLegend(TitleColumn.Align.START, 0, squares(GREEK));
      CellBox box = padded();
      box.setFill(false);
      t.cellAt(0, 0).setBox(box);
      ResolvedRichTitle rt = t.layout(400);
      ResolvedRun key = keyRun(rt);
      assertEquals(2, key.getKeyLines());
      assertTrue(key.getEntries().stream().allMatch(e -> e.getTop() == 0));
      assertNull(key.getMore());
      assertEquals(38, at(rt, 0, 0).getBoxHeight());
   }

   @Test
   void hideWhenNarrowDropsAtTheSameWidth() {
      for(int lines : new int[] { 1, 2 }) {
         Title t = wrapLegend(TitleColumn.Align.START, 0, squares(GREEK));
         TitleCell cell = t.cellAt(0, 0);
         cell.setMaxLines(lines);
         cell.setHideWhenNarrow(true);
         assertEquals(1, t.layout(61).getCells().size(), "lines " + lines);
         assertEquals(0, t.layout(60).getCells().size(), "lines " + lines);
      }

      for(int lead : new int[] { 0, 40 }) {
         boolean shown = false;
         boolean hidden = false;

         for(int w = 150; w <= 450; w += 10) {
            ResolvedRichTitle none = hideRow(KeyEntries.NONE, 2).layout(w, lead, 20);
            boolean badge = at(none, 0, 1) != null;
            shown |= badge;
            hidden |= !badge;

            for(KeyEntries keys : List.of(KeyEntries.NONE, squares("A", "B"), many(30))) {
               ResolvedRichTitle one = hideRow(keys).layout(w, lead, 20);
               ResolvedRichTitle two = hideRow(keys, 2).layout(w, lead, 20);
               String at = "lead " + lead + ", width " + w + ", " + keys.entries().size();
               assertEquals(at(one, 0, 1) != null, at(two, 0, 1) != null, at);
               assertEquals(badge, at(two, 0, 1) != null, at);
               assertEquals(none.getContentHeight(), two.getContentHeight(), at);
               assertEquals(2, keyAt(two, 0, 2).getKeyLines(), at);
            }
         }

         assertTrue(shown && hidden, "lead " + lead);
      }
   }

   @Test
   void lineTwoFollowsTheColumnAlign() {
      Map<TitleColumn.Align, List<Integer>> expected = Map.of(
         TitleColumn.Align.START, List.of(0, 0),
         TitleColumn.Align.CENTER, List.of(1, 53),
         TitleColumn.Align.END, List.of(3, 107));

      for(Map.Entry<TitleColumn.Align, List<Integer>> e : expected.entrySet()) {
         ResolvedRichTitle rt = wrapLegend(e.getKey(), 0, squares(GREEK)).layout(150);
         ResolvedLine line = at(rt, 0, 0).getLines().get(0);
         ResolvedRun key = line.getRuns().get(0);
         int x = line.getX() + key.getX();
         assertEquals(e.getValue(), List.of(x + entriesOn(key, 0).get(0).getSwatchX(),
                                            x + entriesOn(key, 16).get(0).getSwatchX()),
                      e.getKey().toString());
      }
   }

   @Test
   void twoLegendsInOneCellBothTakeTwoLines() {
      Title t = wrapLegend(TitleColumn.Align.START, 0, squares(GREEK),
                           squares("North", "South", "East", "West"));

      for(int w = 40; w <= 500; w += 20) {
         ResolvedRichTitle rt = t.layout(w);
         String at = "width " + w;
         assertEquals(1, at(rt, 0, 0).getLines().size(), at);
         List<ResolvedRun> keys = keyRuns(rt);
         assertEquals(2, keys.size(), at);

         for(ResolvedRun key : keys) {
            assertEquals(32, key.getHeight(), at);
            assertEquals(2, key.getKeyLines(), at);
         }

         assertEquals(32, rt.getContentHeight(), at);
      }
   }

   @Test
   void aLeadRowKeepsTwoLines() {
      for(int w = 150; w <= 450; w += 10) {
         ResolvedRichTitle none = leadLegend(KeyEntries.NONE).layout(w, 40, 20);
         assertEquals(2, keyRun(none).getKeyLines(), "width " + w);
         assertEquals(40, none.getLead(), "width " + w);

         for(KeyEntries keys : List.of(squares("A", "B"), many(30))) {
            ResolvedRichTitle rt = leadLegend(keys).layout(w, 40, 20);
            String at = "width " + w + ", " + keys.entries().size() + " entries";
            assertEquals(none.getContentHeight(), rt.getContentHeight(), at);
            assertEquals(none.getLead(), rt.getLead(), at);
            assertEquals(2, keyRun(rt).getKeyLines(), at);
         }
      }
   }

   @Test
   void twoLineLegendWithItsOwnAlignAndVAlign() {
      // two 24 tall text rows and a 4 gap hold 52; the legend's 32 leaves 20 of slack
      ResolvedRichTitle rt = ownLegend(squares(GREEK)).layout(260);
      ResolvedCell cell = at(rt, 0, 1);
      ResolvedLine line = cell.getLines().get(0);
      ResolvedRun key = line.getRuns().get(0);
      assertEquals(2, key.getKeyLines());
      assertEquals(32, key.getHeight());
      assertEquals(147, rt.getColumnWidths()[1]);
      assertEquals(List.of("Alpha", "Beta", "Gamma"), labelsOn(key, 0));
      assertEquals(List.of("Delta"), labelsOn(key, 16));
      assertEquals(16, entriesOn(key, 16).get(0).getTop());
      assertNull(key.getMore());

      // (52 - 32) / 2
      assertEquals(10, line.getTop());
      assertEquals(10 + 16, line.getTop() + entriesOn(key, 16).get(0).getTop());
      assertEquals(52, cell.getHeight());

      // line one is 147 wide and line two 43, centred in 147 though the column is end aligned
      int x = line.getX() + key.getX();
      assertEquals(0, x + entriesOn(key, 0).get(0).getSwatchX());
      assertEquals((147 - 43) / 2, x + entriesOn(key, 16).get(0).getSwatchX());

      int height = rt.getContentHeight();
      assertEquals(52, height);

      for(KeyEntries keys : List.of(KeyEntries.NONE, squares("Alpha", "Beta"))) {
         ResolvedRichTitle other = ownLegend(keys).layout(260);
         assertEquals(height, other.getContentHeight(), keys.entries().size() + " entries");
         assertEquals(10, at(other, 0, 1).getLines().get(0).getTop(),
                      keys.entries().size() + " entries");
      }
   }

   @Test
   void aLegendWithItsOwnVAlignIgnoresTheRowBaselineInAFixedRow() {
      // on the baseline the legend sits 8 px down, and 8 + 32 > 32
      for(boolean own : new boolean[] { true, false }) {
         Title t = new Title();
         t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
         t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
         t.row(32);
         t.text(t.cell(0, 0), "Revenue", F20);
         TitleCell legend = t.cell(0, 1);
         legend.setMaxLines(2);
         t.key(legend, squares(GREEK));

         if(own) {
            legend.setVAlign(TitleCell.VAlign.START);
         }

         ResolvedRun key = keyRun(t.layout(600));
         assertEquals(own ? 2 : 1, key.getKeyLines(), "own vAlign " + own);
         assertEquals(own ? 32 : 16, key.getHeight(), "own vAlign " + own);
      }
   }

   @Test
   void oneLineInUseSitsWhereTheCellPutsIt() {
      // slack under auto and set rows; two 24 tall rows and a gap; an odd slack
      Map<Integer, int[]> rows = new LinkedHashMap<>();
      rows.put(0, new int[] { 0, 0, 8, 16 });
      rows.put(32, new int[] { 0, 0, 8, 16 });
      rows.put(33, new int[] { 0, 0, 8, 17 });
      rows.put(40, new int[] { 0, 0, 12, 24 });

      for(TitleColumn.Align align : TitleColumn.Align.values()) {
         for(int row : rows.keySet()) {
            for(int i = 0; i < V_ALIGNS.length; i++) {
               String at = align + ", row " + row + ", " + V_ALIGNS[i];
               Title t = wrapLegend(align, row, squares("Alpha", "Beta"));
               t.cellAt(0, 0).setVAlign(V_ALIGNS[i]);
               ResolvedRichTitle rt = t.layout(150);
               assertEquals(2, keyRun(rt).getKeyLines(), at);
               assertEquals(rows.get(row)[i], lineTop(rt, 0, 0), at);
               assertEquals(row == 0 ? 32 : row, rt.getContentHeight(), at);
            }
         }
      }

      int[] tops = { 0, 0, 18, 36 };

      for(int i = 0; i < V_ALIGNS.length; i++) {
         Title t = ownLegend(squares("Alpha", "Beta"));
         t.cellAt(0, 1).setVAlign(V_ALIGNS[i]);
         ResolvedRichTitle rt = t.layout(260);
         assertEquals(tops[i], lineTop(rt, 0, 1), "two rows, " + V_ALIGNS[i]);
         assertEquals(52, rt.getContentHeight());
         assertArrayEquals(new int[] { 24, 24 }, rt.getRowHeights());
      }
   }

   @Test
   void twoLinesInUseStayWhereTheyWere() {
      Map<Integer, int[]> rows = new LinkedHashMap<>();
      rows.put(0, new int[] { 0, 0, 0, 0 });
      rows.put(32, new int[] { 0, 0, 0, 0 });
      rows.put(40, new int[] { 0, 0, 4, 8 });

      // an entry on line two, the "+N more" after one, and the "+N more" alone
      List<KeyEntries> used = List.of(squares(GREEK), many(30),
                                      ofTotal(33, squares("Alpha", "Beta")));

      for(int row : rows.keySet()) {
         for(int i = 0; i < V_ALIGNS.length; i++) {
            for(KeyEntries keys : used) {
               String at = "row " + row + ", " + V_ALIGNS[i] + ", " + keys.total();
               Title t = wrapLegend(TitleColumn.Align.START, row, keys);
               t.cellAt(0, 0).setVAlign(V_ALIGNS[i]);
               ResolvedRichTitle rt = t.layout(150);
               assertEquals(rows.get(row)[i], lineTop(rt, 0, 0), at);
               assertEquals(0, keyRun(rt).getEntries().get(0).getTop(), at);
            }
         }
      }
   }

   @Test
   void oneLineInUseSitsAsWithoutWrap() {
      for(Font font : new Font[] { new Font("Dialog", Font.PLAIN, 11), F12 }) {
         for(int row = 32; row <= 60; row++) {
            for(TitleCell.VAlign v : V_ALIGNS) {
               for(CellBox box : new CellBox[] { null, padded() }) {
                  ResolvedRichTitle[] rt = new ResolvedRichTitle[2];

                  for(int lines = 1; lines <= 2; lines++) {
                     Title t = new Title();
                     t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
                     t.row(row);
                     TitleCell cell = t.cell(0, 0);
                     cell.setMaxLines(lines);
                     cell.setVAlign(v);
                     cell.setBox(box);
                     t.key(cell, squares("Alpha", "Beta"), font);
                     rt[lines - 1] = t.layout(166);
                  }

                  String at = font.getSize() + " px, row " + row + ", " + v + ", " + box;
                  assertEquals(lineTop(rt[0], 0, 0), lineTop(rt[1], 0, 0), at);
                  assertEquals(swatchTop(rt[0]), swatchTop(rt[1]), at);
                  assertEquals(rt[0].getContentHeight(), rt[1].getContentHeight(), at);
               }
            }
         }
      }
   }

   @Test
   void theTitleHeightNeverFollowsTheLinesInUse() {
      List<KeyEntries> data = List.of(KeyEntries.NONE, squares("Alpha"), squares("Alpha", "Beta"),
                                      squares(GREEK), many(30), squares("Alpha"));

      for(TitleCell.VAlign v : V_ALIGNS) {
         Set<Integer> heights = new HashSet<>();
         Set<List<Integer>> boxes = new HashSet<>();
         List<Integer> tops = new ArrayList<>();

         for(KeyEntries keys : data) {
            Title t = wrapLegend(TitleColumn.Align.START, 0, keys);
            CellBox box = padded();
            box.setFill(false);
            t.cellAt(0, 0).setBox(box);
            t.cellAt(0, 0).setVAlign(v);
            ResolvedRichTitle rt = t.layout(166);
            heights.add(rt.getContentHeight());
            boxes.add(List.of(at(rt, 0, 0).getBoxY(), at(rt, 0, 0).getBoxHeight()));

            if(!keys.entries().isEmpty()) {
               tops.add(lineTop(rt, 0, 0));
            }
         }

         assertEquals(Set.of(38), heights, "" + v);
         assertEquals(Set.of(List.of(0, 38)), boxes, "" + v);
         int one = v == TitleCell.VAlign.CENTER ? 11 : v == TitleCell.VAlign.END ? 19 : 3;
         assertEquals(List.of(one, one, 3, 3, one), tops, "" + v);
      }
   }

   @Test
   void anAutoCellStaysAtTheTopOfItsRoomInACenteredRow() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.title.getRows().add(new TitleRow(40, TitleRow.VAlign.CENTER));
      TitleCell cell = t.cell(0, 0);
      cell.setMaxLines(2);
      t.key(cell, squares("Alpha", "Beta"));
      assertEquals(4, lineTop(t.layout(150), 0, 0));

      // the same setting on the cell itself moves the line
      cell.setVAlign(TitleCell.VAlign.CENTER);
      assertEquals(12, lineTop(t.layout(150), 0, 0));
   }

   @Test
   void legendsOnOneLineSettleOnlyTogether() {
      KeyEntries one = squares("A");
      Title t = wrapLegend(TitleColumn.Align.START, 0, one, one);
      t.cellAt(0, 0).setVAlign(TitleCell.VAlign.END);
      List<ResolvedRun> keys = keyRuns(t.layout(400));
      assertEquals(List.of(16, 16), keys.stream().map(k -> k.getEntries().get(0).getTop())
         .collect(Collectors.toList()));

      t = wrapLegend(TitleColumn.Align.START, 0, one, ofTotal(33, one));
      t.cellAt(0, 0).setVAlign(TitleCell.VAlign.END);
      keys = keyRuns(t.layout(400));
      assertEquals(16, keys.get(1).getMoreTop());
      assertEquals(List.of(0, 0), keys.stream().map(k -> k.getEntries().get(0).getTop())
         .collect(Collectors.toList()));
   }

   @Test
   void aRowTooShortForTwoLinesPlacesTheOneLineAsBefore() {
      int[] tops = { 0, 0, 2, 4 };

      for(int i = 0; i < V_ALIGNS.length; i++) {
         Title t = wrapLegend(TitleColumn.Align.START, 20, squares("Alpha", "Beta"));
         t.cellAt(0, 0).setVAlign(V_ALIGNS[i]);
         ResolvedRichTitle rt = t.layout(150);
         assertEquals(1, keyRun(rt).getKeyLines());
         assertEquals(tops[i], lineTop(rt, 0, 0), "" + V_ALIGNS[i]);
         assertEquals(0, keyRun(rt).getEntries().get(0).getTop());
      }
   }

   // two fill start text rows with an end column legend of up to two lines across both
   private static Title ownLegend(KeyEntries keys) {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.row();
      t.text(t.cell(0, 0), "Revenue", F20);
      t.text(t.cell(1, 0), "Sales", F20);
      TitleCell legend = t.cell(0, 1);
      legend.setRowSpan(2);
      legend.setMaxLines(2);
      legend.setAlign(TitleColumn.Align.CENTER);
      legend.setVAlign(TitleCell.VAlign.CENTER);
      t.key(legend, keys);
      return t;
   }

   // one column and one baseline row (0 for auto) with a cell of up to two lines, a key for
   // each entries argument
   private static Title wrapLegend(TitleColumn.Width width, TitleColumn.Align align,
                                   int rowHeight, KeyEntries... keys)
   {
      Title t = new Title();
      t.col(width, align);
      t.row(rowHeight);
      TitleCell cell = t.cell(0, 0);
      cell.setMaxLines(2);

      for(KeyEntries k : keys) {
         t.key(cell, k);
      }

      return t;
   }

   private static Title wrapLegend(TitleColumn.Align align, int rowHeight, KeyEntries... keys) {
      return wrapLegend(TitleColumn.Width.FILL, align, rowHeight, keys);
   }

   // a fill text and an end column legend of up to two lines
   private static Title revenueAndLegend() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.text(t.cell(0, 0), "Revenue");
      TitleCell legend = t.cell(0, 1);
      legend.setMaxLines(2);
      t.key(legend, squares(GREEK));
      return t;
   }

   // a legend of up to two lines over two fixed rows
   private static Title spanLegend(int first, int second) {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.row(first);
      t.row(second);
      TitleCell cell = t.cell(0, 0);
      cell.setRowSpan(2);
      cell.setMaxLines(2);
      t.key(cell, squares(GREEK));
      return t;
   }

   // a legend of up to two lines over a text row
   private static Title leadLegend(KeyEntries keys) {
      Title t = wrapLegend(TitleColumn.Align.START, 0, keys);
      t.row();
      t.text(t.cell(1, 0), "Revenue");
      return t;
   }

   // the hideRow title with its key cell's line count
   private static Title hideRow(KeyEntries keys, int keyLines) {
      Title t = hideRow(keys);
      t.cellAt(0, 2).setMaxLines(keyLines);
      return t;
   }

   private static CellBox padded() {
      CellBox box = new CellBox();
      box.setPadding(new Insets(3, 8, 3, 8));
      return box;
   }

   // a fill text and an end column key in one row
   private static Title quarterlyAndKey() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.text(t.cell(0, 0), QUARTERLY);
      t.key(t.cell(0, 1), squares(GREEK));
      return t;
   }

   // a fill cell of up to two lines: 126 of text, then the key
   private static Title revenueMix(KeyEntries keys) {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.row();
      TitleCell cell = t.cell(0, 0);
      cell.setMaxLines(2);
      t.text(cell, "Revenue Mix by Region");
      t.key(cell, keys);
      return t;
   }

   // a fill text, a badge cell that hides when narrow, then an end column key
   private static Title hideRow(KeyEntries keys) {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.text(t.cell(0, 0), "Revenue by region");
      TitleCell hide = t.cell(0, 1);
      hide.setHideWhenNarrow(true);
      t.badge(hide, "12.4%");
      t.key(t.cell(0, 2), keys);
      return t;
   }

   // a fill text and two keys, each 97 wide at its floor
   private static Title twoKeys() {
      Title t = new Title();
      t.col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      t.col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      t.row();
      t.text(t.cell(0, 0), QUARTERLY);
      t.key(t.cell(0, 1), squares(GREEK));
      t.key(t.cell(0, 2), squares("North", "South", "East", "West"));
      return t;
   }

   private static boolean endsInEllipsis(ResolvedCell cell) {
      for(ResolvedLine line : cell.getLines()) {
         for(ResolvedRun run : line.getRuns()) {
            if(run.getKind() == null && run.getText().endsWith(ELLIPSIS)) {
               return true;
            }
         }
      }

      return false;
   }

   private static ResolvedCell at(ResolvedRichTitle rt, int r, int c) {
      return rt.getCells().stream().filter(x -> x.getRow() == r && x.getCol() == c)
         .findFirst().orElse(null);
   }

   // the cell's first text run, or null when it shows none
   private static String textAt(ResolvedRichTitle rt, int r, int c) {
      ResolvedCell cell = at(rt, r, c);

      if(cell == null) {
         return null;
      }

      for(ResolvedLine line : cell.getLines()) {
         for(ResolvedRun run : line.getRuns()) {
            if(run.getKind() == null) {
               return run.getText();
            }
         }
      }

      return null;
   }

   private static ResolvedRun keyAt(ResolvedRichTitle rt, int r, int c) {
      List<ResolvedRun> keys = keyRuns(at(rt, r, c));
      assertEquals(1, keys.size());
      return keys.get(0);
   }

   private static ResolvedRun keyRun(ResolvedRichTitle rt) {
      List<ResolvedRun> keys = keyRuns(rt);
      assertEquals(1, keys.size());
      return keys.get(0);
   }

   private static List<ResolvedRun> keyRuns(ResolvedRichTitle rt) {
      List<ResolvedRun> keys = new ArrayList<>();

      for(ResolvedCell cell : rt.getCells()) {
         keys.addAll(keyRuns(cell));
      }

      return keys;
   }

   private static List<ResolvedRun> keyRuns(ResolvedCell cell) {
      return cell.getLines().stream().flatMap(line -> line.getRuns().stream())
         .filter(run -> "key".equals(run.getKind())).collect(Collectors.toList());
   }

   private static List<String> labels(ResolvedRun key) {
      return key.getEntries().stream().map(ResolvedKeyEntry::getLabel)
         .collect(Collectors.toList());
   }

   // the key's entries on the line whose top is given
   private static List<ResolvedKeyEntry> entriesOn(ResolvedRun key, int top) {
      return key.getEntries().stream().filter(e -> e.getTop() == top)
         .collect(Collectors.toList());
   }

   private static List<String> labelsOn(ResolvedRun key, int top) {
      return entriesOn(key, top).stream().map(ResolvedKeyEntry::getLabel)
         .collect(Collectors.toList());
   }

   private static List<Integer> swatchXsOn(ResolvedRun key, int top) {
      return entriesOn(key, top).stream().map(ResolvedKeyEntry::getSwatchX)
         .collect(Collectors.toList());
   }

   // where the cell's first key line is drawn, below the cell's top
   private static int lineTop(ResolvedRichTitle rt, int r, int c) {
      ResolvedLine line = at(rt, r, c).getLines().get(0);
      ResolvedRun key = line.getRuns().get(0);
      return line.getTop() + key.getTop() + key.getEntries().get(0).getTop();
   }

   private static int swatchTop(ResolvedRichTitle rt) {
      ResolvedLine line = at(rt, 0, 0).getLines().get(0);
      ResolvedRun key = line.getRuns().get(0);
      return line.getTop() + key.getTop() + key.getEntries().get(0).getSwatchTop();
   }

   // where the last label on the line ends
   private static int lineEnd(ResolvedRun key, int top) {
      return entriesOn(key, top).stream()
         .mapToInt(e -> e.getTextX() + (int) Math.ceil(M.width(e.getLabel(), F12)))
         .max().orElse(0);
   }

   // where the cell's key line whose top is given ends in the lane, its "+N more" included
   private static int lineRight(ResolvedRichTitle rt, int r, int c, int top) {
      ResolvedCell cell = at(rt, r, c);
      ResolvedLine line = cell.getLines().get(0);
      ResolvedRun key = line.getRuns().get(0);
      int end = lineEnd(key, top);
      int moreTop = key.getMoreTop() == null ? 0 : key.getMoreTop();

      if(key.getMore() != null && moreTop == top) {
         end = Math.max(end, key.getMoreX() + (int) Math.ceil(M.width(key.getMore(), F12)));
      }

      return cell.getX() + line.getX() + key.getX() + end;
   }

   private static List<String> texts(ResolvedLine line) {
      return line.getRuns().stream().map(ResolvedRun::getText).collect(Collectors.toList());
   }

   // the entries the "+N more" counts
   private static int hidden(ResolvedRun key) {
      return key.getMore() == null ? 0 : Integer.parseInt(key.getMore().replaceAll("\\D", ""));
   }

   private static int lineCount(ResolvedRichTitle rt) {
      return rt.getCells().stream().mapToInt(cell -> cell.getLines().size()).sum();
   }

   private static KeySwatch square() {
      return new KeySwatch() {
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

   private static KeyEntries squares(String... labels) {
      List<KeyEntry> entries = Arrays.stream(labels).map(label -> new KeyEntry(label, square()))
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

   private static KeyEntries many(int n) {
      String[] labels = new String[n];

      for(int i = 0; i < n; i++) {
         labels[i] = String.format("Region %02d", i + 1);
      }

      return squares(labels);
   }

   // the recorded entries of a legend with total entries
   private static KeyEntries ofTotal(int total, KeyEntries recorded) {
      return new KeyEntries() {
         @Override
         public List<KeyEntry> entries() {
            return recorded.entries();
         }

         @Override
         public int total() {
            return total;
         }

         @Override
         public int entryGap() {
            return recorded.entryGap();
         }
      };
   }

   // a title built cell by cell, its runs in F12
   private static final class Title {
      void col(TitleColumn.Width w, TitleColumn.Align a) {
         title.getColumns().add(new TitleColumn(w, a));
      }

      void row() {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      // a baseline row of the given height, 0 for auto
      void row(int height) {
         title.getRows().add(new TitleRow(height, TitleRow.VAlign.BASELINE));
      }

      TitleCell cell(int r, int c) {
         TitleCell cell = new TitleCell(r, c);
         title.getCells().add(cell);
         return cell;
      }

      TitleCell cellAt(int r, int c) {
         return title.getCells().stream().filter(x -> x.getRow() == r && x.getCol() == c)
            .findFirst().orElseThrow();
      }

      void text(TitleCell cell, String text) {
         text(cell, text, F12);
      }

      void text(TitleCell cell, String text, Font font) {
         String id = id();
         cell.getRuns().add(new TextRun(id, text));
         content.put(id, new RunContent(text, font, Color.BLACK));
      }

      void symbol(TitleCell cell, SymbolShape shape) {
         String id = id();
         cell.getRuns().add(new SymbolRun(id, shape));
         content.put(id, RunContent.symbol(shape, F12, Color.BLACK));
      }

      void value(TitleCell cell, String text, String compact, float floor) {
         String id = id();
         TextRun run = new TextRun(id, text);
         run.setValueRun(true);
         cell.getRuns().add(run);
         content.put(id, RunContent.value(text, compact, F12, Color.BLACK, floor));
      }

      void badge(TitleCell cell, String text) {
         String id = id();
         cell.getRuns().add(new BadgeRun(id, text));
         content.put(id, RunContent.badge(text, F12, Color.BLACK, PILL, null));
      }

      void key(TitleCell cell, KeyEntries keys) {
         key(cell, keys, F12);
      }

      void key(TitleCell cell, KeyEntries keys, Font font) {
         String id = id();
         cell.getRuns().add(new KeyRun(id));
         content.put(id, RunContent.key(font, Color.BLACK, keys, MORE));
      }

      ResolvedRichTitle layout(int width) {
         return RichTitleLayout.layout(title, content, width, M);
      }

      ResolvedRichTitle layout(int width, int lead, int reach) {
         return RichTitleLayout.layout(title, content, width, M, false, lead, reach);
      }

      private String id() {
         return "r" + nextId++;
      }

      private final RichTitle title = new RichTitle();
      private final Map<String, RunContent> content = new HashMap<>();
      private int nextId = 1;
   }
}
