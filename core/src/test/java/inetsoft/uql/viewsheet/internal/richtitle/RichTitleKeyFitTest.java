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
 * How a key fits its row: its entries give way before a label is cut or a value shrinks, and
 * no height decision depends on them.
 */
@Tag("core")
class RichTitleKeyFitTest {
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final String MORE = "+{0} more";
   private static final Color PILL = new Color(0xe0f5f3);
   private static final String ELLIPSIS = RichTitleLayout.ELLIPSIS;
   // 202 wide, 146 with two shown, 97 at the floor
   private static final String[] GREEK = { "Alpha", "Beta", "Gamma", "Delta" };
   // 27 characters, 162 wide
   private static final String QUARTERLY = "Quarterly revenue by region";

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

   // a title built cell by cell, its runs in F12
   private static final class Title {
      void col(TitleColumn.Width w, TitleColumn.Align a) {
         title.getColumns().add(new TitleColumn(w, a));
      }

      void row() {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      TitleCell cell(int r, int c) {
         TitleCell cell = new TitleCell(r, c);
         title.getCells().add(cell);
         return cell;
      }

      void text(TitleCell cell, String text) {
         String id = id();
         cell.getRuns().add(new TextRun(id, text));
         content.put(id, new RunContent(text, F12, Color.BLACK));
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
         String id = id();
         cell.getRuns().add(new KeyRun(id));
         content.put(id, RunContent.key(F12, Color.BLACK, keys, MORE));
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
