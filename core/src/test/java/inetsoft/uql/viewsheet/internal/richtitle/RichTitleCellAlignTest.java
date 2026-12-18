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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A cell's own horizontal and vertical alignment, applied in the room the layout gave the cell.
 */
@Tag("core")
class RichTitleCellAlignTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Font F11 = new Font("Dialog", Font.PLAIN, 11);
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final Font F20 = new Font("Dialog", Font.PLAIN, 20);
   private static final Font F30 = new Font("Dialog", Font.PLAIN, 30);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final Color PILL = new Color(0xe0f5f3);
   private static final String MORE = "+{0} more";
   private static final ObjectMapper JSON = new ObjectMapper();
   // Auto, then each own value
   private static final TitleColumn.Align[] ALIGNS = {
      null, TitleColumn.Align.START, TitleColumn.Align.CENTER, TitleColumn.Align.END };
   private static final TitleCell.VAlign[] VALIGNS = TitleCell.VAlign.values();

   private final RichTitle title = new RichTitle();
   private final Map<String, RunContent> content = new HashMap<>();
   private int nextId = 1;

   private void col(TitleColumn.Width w, TitleColumn.Align a) {
      title.getColumns().add(new TitleColumn(w, a));
   }

   private void row(int h, TitleRow.VAlign v) {
      title.getRows().add(new TitleRow(h, v));
   }

   private void row() {
      row(0, TitleRow.VAlign.BASELINE);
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

   private void badge(TitleCell cell, String text, Font font) {
      String id = "r" + nextId++;
      cell.getRuns().add(new BadgeRun(id, text));
      content.put(id, RunContent.badge(text, font, Color.BLACK, PILL, null));
   }

   private void key(TitleCell cell, KeyEntries keys) {
      String id = "r" + nextId++;
      cell.getRuns().add(new KeyRun(id));
      content.put(id, RunContent.key(F12, Color.BLACK, keys, MORE));
   }

   private TitleCell keyCell(int r, int c, KeyEntries keys) {
      TitleCell cell = cell(r, c);
      key(cell, keys);
      return cell;
   }

   // the cell already in the title at (r, c)
   private TitleCell cellOf(int r, int c) {
      return title.getCells().stream().filter(x -> x.getRow() == r && x.getCol() == c)
         .findFirst().orElseThrow();
   }

   private void reset() {
      title.getColumns().clear();
      title.getRows().clear();
      title.getCells().clear();
      content.clear();
   }

   private ResolvedRichTitle layout(int width) {
      return RichTitleLayout.layout(title, content, width, M);
   }

   private static ResolvedCell at(ResolvedRichTitle rt, int r, int c) {
      return rt.getCells().stream().filter(x -> x.getRow() == r && x.getCol() == c)
         .findFirst().orElse(null);
   }

   private static ResolvedLine line(ResolvedRichTitle rt, int r, int c) {
      return at(rt, r, c).getLines().get(0);
   }

   private static String json(Object value) throws Exception {
      return JSON.writeValueAsString(value);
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
      KeyEntry[] entries = Arrays.stream(labels).map(RichTitleCellAlignTest::entry)
         .toArray(KeyEntry[]::new);
      return keys(entries.length, entries);
   }

   private static KeyEntries many(int n) {
      String[] labels = new String[n];

      for(int i = 0; i < n; i++) {
         labels[i] = String.format("Region %02d", i + 1);
      }

      return squares(labels);
   }

   // A, B and C: 81 wide, a 61 stand-in, 16 tall
   private static KeyEntries abc() {
      return squares("A", "B", "C");
   }

   private void kpiGrid() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Revenue", F10);
      text(0, 1, "Q3 2026", F10);
      text(1, 0, "$4.82M", F20);
      text(1, 1, "Target $4.50M", F10);
   }

   private void hugGrid(boolean fill) {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "BIG", F20);
      TitleCell cell = text(0, 1, "OK", F10);
      CellBox box = new CellBox();
      box.setPadding(new Insets(2, 8, 2, 8));
      box.setBackground(RunColor.parse("#fde8e8"));
      box.setFill(fill);
      cell.setBox(box);
      text(1, 1, "LONGER TEXT", F10);
   }

   // Revenue over a key in a row of its own, in one fill column
   private TitleCell keyRowGrid(KeyEntries keys) {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      row();
      text(0, 0, "Revenue", F20);
      return keyCell(1, 0, keys);
   }

   // Revenue over Last 12 months, the key in an end column spanning both rows
   private TitleCell keyBesideGrid(KeyEntries keys) {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Revenue", F20);
      text(1, 0, "Last 12 months", F10);
      TitleCell key = keyCell(0, 1, keys);
      key.setRowSpan(2);
      return key;
   }

   // the key's row of its own centred, or the key beside both rows centred over them
   private void alignedKeyGrid(boolean beside, KeyEntries keys) {
      reset();

      if(beside) {
         keyBesideGrid(keys).setVAlign(TitleCell.VAlign.CENTER);
      }
      else {
         keyRowGrid(keys).setAlign(TitleColumn.Align.CENTER);
      }
   }

   @Test
   void theCellAlignWinsOverItsColumn() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell cell = text(0, 0, "Revenue", F10);

      cell.setAlign(TitleColumn.Align.CENTER);
      assertEquals(32, line(layout(100), 0, 0).getX());
      cell.setAlign(TitleColumn.Align.END);
      assertEquals(65, line(layout(100), 0, 0).getX());

      title.getColumns().get(0).setAlign(TitleColumn.Align.CENTER);
      cell.setAlign(TitleColumn.Align.START);
      assertEquals(0, line(layout(100), 0, 0).getX());
   }

   @Test
   void aSpanningCellUsesItsOwnAlign() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Title", F10);
      text(0, 1, "Q3", F10);
      TitleCell span = text(1, 0, "AB", F10);
      span.setColSpan(2);
      span.setAlign(TitleColumn.Align.CENTER);

      ResolvedRichTitle rt = layout(200);
      assertEquals(200, at(rt, 1, 0).getWidth(), "premise: the span covers the lane");
      assertEquals(95, line(rt, 1, 0).getX());

      span.setAlign(null);
      assertEquals(0, line(layout(200), 1, 0).getX());
   }

   @Test
   void eachLineAlignsOnItsOwn() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell cell = cell(0, 0);
      run(cell, "Revenue", F10, false);
      run(cell, "Q3", F10, true);
      cell.setAlign(TitleColumn.Align.END);

      List<ResolvedLine> lines = at(layout(100), 0, 0).getLines();
      assertEquals(2, lines.size());
      assertEquals(65, lines.get(0).getX());
      assertEquals(90, lines.get(1).getX());
   }

   // Big beside a small s in one baseline row
   private TitleCell[] bigAndSmall() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      return new TitleCell[] { text(0, 0, "Big", F20), text(0, 1, "s", F10) };
   }

   @Test
   void aOneRowCellPlacesItselfInTheRow() {
      TitleCell small = bigAndSmall()[1];
      ResolvedRichTitle auto = layout(400);
      assertEquals(10, line(auto, 0, 1).getTop());
      assertArrayEquals(new int[] { 24 }, auto.getRowHeights());
      int[] tops = { 0, 5, 10 };

      for(int i = 0; i < VALIGNS.length; i++) {
         small.setVAlign(VALIGNS[i]);
         ResolvedRichTitle rt = layout(400);
         assertEquals(tops[i], line(rt, 0, 1).getTop(), VALIGNS[i].name());
         assertArrayEquals(new int[] { 24 }, rt.getRowHeights(), VALIGNS[i].name());
      }
   }

   @Test
   void anOwnVerticalCellLeavesTheBaseline() {
      bigAndSmall()[0].setVAlign(TitleCell.VAlign.CENTER);
      ResolvedRichTitle rt = layout(400);
      assertEquals(0, line(rt, 0, 1).getTop());
      assertEquals(0, line(rt, 0, 0).getTop());
      assertArrayEquals(new int[] { 24 }, rt.getRowHeights());
   }

   @Test
   void aSpanningCellCentresOverTheRowsItSpans() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Title", F20);
      text(1, 0, "Sub", F10);
      TitleCell span = text(0, 1, "AB", F10);
      span.setRowSpan(2);

      ResolvedRichTitle auto = layout(200);
      assertEquals(0, line(auto, 0, 1).getTop());
      assertArrayEquals(new int[] { 24, 14 }, auto.getRowHeights());
      int[] tops = { 0, 14, 28 };

      for(int i = 0; i < VALIGNS.length; i++) {
         span.setVAlign(VALIGNS[i]);
         ResolvedRichTitle rt = layout(200);
         assertEquals(tops[i], line(rt, 0, 1).getTop(), VALIGNS[i].name());
         assertArrayEquals(new int[] { 24, 14 }, rt.getRowHeights(), VALIGNS[i].name());
      }
   }

   @Test
   void aSpanningCellOverAnEmptyRowCentresOnWhatShows() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      row();
      text(0, 0, "Title", F20);
      text(2, 0, "Sub", F10);
      TitleCell span = text(0, 1, "AB", F10);
      span.setRowSpan(3);
      span.setVAlign(TitleCell.VAlign.CENTER);

      ResolvedRichTitle rt = layout(200);
      assertArrayEquals(new int[] { 24, 0, 14 }, rt.getRowHeights(), "premise: row 1 is empty");
      assertEquals(14, line(rt, 0, 1).getTop());
   }

   @Test
   void aSpanningCellThatGrowsItsRowsIsNotShifted() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "a", F10);
      text(1, 0, "b", F10);
      TitleCell span = text(0, 1, "AB", F10);
      span.setRowSpan(2);
      CellBox box = new CellBox();
      box.setPadding(new Insets(20, 0, 20, 0));
      span.setBox(box);

      ResolvedRichTitle auto = layout(200);
      span.setVAlign(TitleCell.VAlign.CENTER);
      ResolvedRichTitle centred = layout(200);

      assertArrayEquals(auto.getRowHeights(), centred.getRowHeights());
      assertEquals(20, line(auto, 0, 1).getTop());
      assertEquals(line(auto, 0, 1).getTop(), line(centred, 0, 1).getTop());
   }

   @Test
   void aFixedRowCentresLikeTheRowRule() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row(10, TitleRow.VAlign.BASELINE);
      TitleCell cell = text(0, 0, "s", F10);

      cell.setVAlign(TitleCell.VAlign.CENTER);
      int own = line(layout(400), 0, 0).getTop();
      cell.setVAlign(null);
      title.getRows().get(0).setVAlign(TitleRow.VAlign.CENTER);
      int rowRule = line(layout(400), 0, 0).getTop();

      assertEquals(-2, rowRule);
      assertEquals(rowRule, own);
   }

   @Test
   void aCentredCellReCentresWhenANeighbourDrops() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      text(0, 0, "Title", F10).setAlign(TitleColumn.Align.CENTER);
      text(0, 1, "Long badge text", F10).setHideWhenNarrow(true);

      ResolvedRichTitle rt = layout(100);
      assertNull(at(rt, 0, 1));
      assertEquals(100, at(rt, 0, 0).getWidth());
      assertEquals(37, line(rt, 0, 0).getX());
   }

   @Test
   void aCentredLegendCentresOnWhatItShowsAfterGivingWay() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      keyCell(0, 0, squares("Alpha", "Beta", "Gamma", "Delta", "Eta", "Zeta"))
         .setAlign(TitleColumn.Align.CENTER);

      ResolvedCell c = at(layout(200), 0, 0);
      ResolvedLine line = c.getLines().get(0);
      assertNotNull(line.getRuns().get(0).getMore());
      assertTrue(line.getWidth() < c.getWidth(), "premise: the line fits its cell");
      assertEquals((c.getWidth() - line.getWidth()) / 2, line.getX());
   }

   @Test
   void anOwnVerticalCellCanWrapInAFixedBaselineRow() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row(30, TitleRow.VAlign.BASELINE);
      text(0, 0, "Big", F20);
      TitleCell cell = text(0, 1, "aaaa bbbb", F10);
      cell.setMaxLines(2);

      assertEquals(1, at(layout(76), 0, 1).getLines().size());

      cell.setVAlign(TitleCell.VAlign.CENTER);
      List<ResolvedLine> lines = at(layout(76), 0, 1).getLines();
      assertEquals(2, lines.size());
      assertEquals(1, lines.get(0).getTop());
   }

   @Test
   void aCentredCellInALeadRowCentresInTheShortenedWidth() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      text(0, 0, "Revenue", F10).setAlign(TitleColumn.Align.CENTER);

      ResolvedRichTitle rt = RichTitleLayout.layout(title, content, 100, M, false, 20, 100);
      assertEquals(80, at(rt, 0, 0).getWidth(), "premise: the row is beside the lead");
      assertEquals(22, line(rt, 0, 0).getX());
   }

   @Test
   void theTitleHeightIgnoresTheLegendEntriesWhenAligned() {
      for(boolean beside : new boolean[] { false, true }) {
         for(int width : new int[] { 200, 300 }) {
            int expected = -1;

            for(KeyEntries keys : List.of(KeyEntries.NONE, squares("A", "B"), many(30))) {
               reset();
               col(TitleColumn.Width.FILL, TitleColumn.Align.START);

               if(beside) {
                  col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
               }

               row();
               row();
               text(0, 0, "Title", F20);

               if(beside) {
                  text(1, 0, "Sub", F10);
                  TitleCell key = keyCell(0, 1, keys);
                  key.setRowSpan(2);
                  key.setVAlign(TitleCell.VAlign.CENTER);
               }
               else {
                  keyCell(1, 0, keys).setAlign(TitleColumn.Align.CENTER);
               }

               int height = layout(width).getContentHeight();
               String at = (beside ? "beside" : "row") + " at " + width + ", " +
                  keys.entries().size() + " entries";

               if(expected < 0) {
                  expected = height;
               }

               assertEquals(expected, height, at);
            }
         }
      }
   }

   @Test
   void anOwnAlignWinsInTheKpiGrid() {
      kpiGrid();
      ResolvedRichTitle plain = layout(400);
      assertEquals(30, line(plain, 0, 1).getX(), "premise: Q3 2026 at its column's end");

      assertOwnAlignAt(plain, 0, TitleColumn.Align.CENTER, 142);
      assertOwnAlignAt(plain, 0, TitleColumn.Align.END, 284);
      assertOwnAlignAt(plain, 1, TitleColumn.Align.START, 0);
      assertOwnAlignAt(plain, 1, TitleColumn.Align.CENTER, 15);
   }

   // the kpi grid's top cell in the column aligns to x, the other cells stay
   private void assertOwnAlignAt(ResolvedRichTitle plain, int c, TitleColumn.Align align,
                                 int x)
   {
      TitleCell cell = cellOf(0, c);
      cell.setAlign(align);
      ResolvedRichTitle rt = layout(400);
      String at = "(0," + c + ") " + align;
      assertEquals(x, line(rt, 0, c).getX(), at);

      for(ResolvedCell other : rt.getCells()) {
         if(other.getRow() != 0 || other.getCol() != c) {
            assertEquals(line(plain, other.getRow(), other.getCol()).getX(),
                         other.getLines().get(0).getX(), at);
         }
      }

      cell.setAlign(null);
   }

   @Test
   void anOwnAlignLaysOutAsTheSameColumnAlign() throws Exception {
      for(TitleColumn.Align align : TitleColumn.Align.values()) {
         reset();
         kpiGrid();
         cellOf(0, 0).setAlign(align);
         cellOf(1, 0).setAlign(align);
         String own = json(layout(400));

         reset();
         kpiGrid();
         title.getColumns().get(0).setAlign(align);
         assertEquals(json(layout(400)), own, align.name());
      }
   }

   @Test
   void aSpanningCellsOwnAlignOverridesItsFirstColumn() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      row();
      text(0, 0, "A", F10);
      TitleCell total = text(1, 0, "Total", F10);
      total.setColSpan(2);

      assertEquals(0, line(layout(300), 1, 0).getX());
      total.setAlign(TitleColumn.Align.CENTER);
      assertEquals(137, line(layout(300), 1, 0).getX());
      total.setAlign(TitleColumn.Align.END);
      assertEquals(275, line(layout(300), 1, 0).getX());
   }

   @Test
   void eachLineOfABrokenOrWrappedCellAlignsOnItsOwn() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      TitleCell cell = cell(0, 0);
      run(cell, "98.2%", F20, false);
      run(cell, "SLA", F10, true);
      TitleColumn.Align[] aligns = { null, TitleColumn.Align.CENTER, TitleColumn.Align.END };
      int[][] xs = { { 0, 0 }, { 0, 17 }, { 0, 35 } };

      for(int i = 0; i < aligns.length; i++) {
         cell.setAlign(aligns[i]);
         ResolvedRichTitle rt = layout(400);
         assertEquals(50, rt.getColumnWidths()[0], "premise");
         List<ResolvedLine> lines = at(rt, 0, 0).getLines();
         assertEquals(xs[i][0], lines.get(0).getX(), String.valueOf(aligns[i]));
         assertEquals(xs[i][1], lines.get(1).getX(), String.valueOf(aligns[i]));
      }

      // a wrapped cell: "abc de" 30 and "fgh" 15 in 45
      reset();
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell wrapped = text(0, 0, "abc de fgh", F10);
      wrapped.setMaxLines(2);
      wrapped.setAlign(TitleColumn.Align.CENTER);
      List<ResolvedLine> lines = at(layout(45), 0, 0).getLines();
      assertEquals(2, lines.size());
      assertEquals(List.of(30, 15), List.of(lines.get(0).getWidth(), lines.get(1).getWidth()));
      assertEquals((45 - 30) / 2, lines.get(0).getX());
      assertEquals((45 - 15) / 2, lines.get(1).getX());

      wrapped.setAlign(TitleColumn.Align.END);
      lines = at(layout(45), 0, 0).getLines();
      assertEquals(15, lines.get(0).getX());
      assertEquals(30, lines.get(1).getX());
   }

   @Test
   void chipsAndAHuggingBoxCentreInTheirCell() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell chips = cell(0, 0);
      badge(chips, "A", F10);
      badge(chips, "B", F10);
      chips.setAlign(TitleColumn.Align.CENTER);

      ResolvedLine chipLine = line(layout(200), 0, 0);
      assertEquals(42, chipLine.getWidth());
      assertEquals(79, chipLine.getX());
      assertEquals(25, chipLine.getRuns().get(1).getX());

      reset();
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell ok = text(0, 0, "OK", F10);
      CellBox box = new CellBox();
      box.setPadding(new Insets(2, 8, 2, 8));
      box.setBackground(RunColor.parse("#fde8e8"));
      box.setFill(false);
      ok.setBox(box);
      ok.setAlign(TitleColumn.Align.CENTER);

      ResolvedCell c = at(layout(200), 0, 0);
      assertEquals(95, c.getLines().get(0).getX());
      assertEquals(87, c.getBoxX());
      assertEquals(26, c.getBoxWidth());
      assertEquals(100, c.getBoxX() + c.getBoxWidth() / 2, "the box centres on the cell");
   }

   @Test
   void anOwnVerticalCellPlacesItselfInAFixedRowWhateverTheRowsAlign() {
      int[] tops = { 0, 13, 26 };

      for(TitleRow.VAlign rowV : TitleRow.VAlign.values()) {
         for(int i = 0; i < VALIGNS.length; i++) {
            reset();
            col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
            row(40, rowV);
            text(0, 0, "a", F10).setVAlign(VALIGNS[i]);
            ResolvedRichTitle rt = layout(400);
            String at = rowV + " row, own " + VALIGNS[i];
            assertEquals(tops[i], line(rt, 0, 0).getTop(), at);
            assertArrayEquals(new int[] { 40 }, rt.getRowHeights(), at);
            assertEquals(40, rt.getContentHeight(), at);
         }
      }
   }

   @Test
   void anOwnVerticalCellLeavesTheKpiRowsBaseline() {
      kpiGrid();
      assertEquals(10, line(layout(400), 1, 1).getTop(), "premise: on the row's baseline");
      int[] tops = { 0, 5, 10 };

      for(int i = 0; i < VALIGNS.length; i++) {
         cellOf(1, 1).setVAlign(VALIGNS[i]);
         ResolvedRichTitle rt = layout(400);
         String at = VALIGNS[i].name();
         assertEquals(tops[i], line(rt, 1, 1).getTop(), at);
         assertEquals(0, line(rt, 1, 0).getTop(), at);
         assertArrayEquals(new int[] { 14, 24 }, rt.getRowHeights(), at);
         assertEquals(42, rt.getContentHeight(), at);
      }
   }

   @Test
   void theAutoCellsKeepTheBaselineOfTheAutoCellsOnly() {
      kpiGrid();

      for(TitleCell.VAlign v : VALIGNS) {
         cellOf(1, 0).setVAlign(v);
         ResolvedRichTitle rt = layout(400);
         assertEquals(0, line(rt, 1, 1).getTop(), v.name());
         assertArrayEquals(new int[] { 14, 24 }, rt.getRowHeights(), v.name());
         assertEquals(42, rt.getContentHeight(), v.name());
      }
   }

   @Test
   void aBoxedCellWithItsOwnVerticalAlignCountsItsPlainHeight() {
      hugGrid(false);
      int[] tops = { 2, 5, 8 };
      int[] boxYs = { 0, 3, 6 };

      for(int i = 0; i < VALIGNS.length; i++) {
         cellOf(0, 1).setVAlign(VALIGNS[i]);
         ResolvedRichTitle rt = layout(400);
         ResolvedCell c = at(rt, 0, 1);
         String at = VALIGNS[i].name();
         assertEquals(24, rt.getRowHeights()[0], at);
         assertEquals(24, c.getHeight(), at);
         assertEquals(tops[i], c.getLines().get(0).getTop(), at);
         assertEquals(boxYs[i], c.getBoxY(), at);
         assertEquals(29, c.getBoxX(), at);
         assertEquals(28, at(rt, 1, 1).getY(), at);
         assertEquals(42, rt.getContentHeight(), at);
      }
   }

   @Test
   void anOwnVerticalAlignMatchingTheRowsLaysOutAsAuto() throws Exception {
      TitleRow.VAlign[] rows = { TitleRow.VAlign.START, TitleRow.VAlign.CENTER,
                                 TitleRow.VAlign.END };

      for(int height : new int[] { 0, 40 }) {
         for(int i = 0; i < rows.length; i++) {
            reset();
            col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
            col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
            row(height, rows[i]);
            TitleCell big = text(0, 0, "Big", F20);
            TitleCell small = text(0, 1, "s", F10);
            String auto = json(layout(400));

            big.setVAlign(VALIGNS[i]);
            small.setVAlign(VALIGNS[i]);
            assertEquals(auto, json(layout(400)), rows[i] + " row " + height);
         }
      }
   }

   @Test
   void aSpanningCellPlacesItselfInTheFullHeightItSpans() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      row();
      TitleCell x = text(0, 0, "X", F10);
      x.setRowSpan(2);
      text(0, 1, "a", F20);
      text(1, 1, "a", F20);

      ResolvedRichTitle auto = layout(400);
      assertEquals(0, line(auto, 0, 0).getTop());
      assertArrayEquals(new int[] { 24, 24 }, auto.getRowHeights());
      assertEquals(52, at(auto, 0, 0).getHeight());
      int[] tops = { 0, 19, 38 };

      for(int i = 0; i < VALIGNS.length; i++) {
         x.setVAlign(VALIGNS[i]);
         ResolvedRichTitle rt = layout(400);
         assertEquals(tops[i], line(rt, 0, 0).getTop(), VALIGNS[i].name());
         assertArrayEquals(new int[] { 24, 24 }, rt.getRowHeights(), VALIGNS[i].name());
         assertEquals(auto.getContentHeight(), rt.getContentHeight(), VALIGNS[i].name());
      }
   }

   @Test
   void aSpanThatGrowsItsRowsHasNoSlack() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      row();
      TitleCell x = text(0, 0, "X", F30);
      x.setRowSpan(2);
      text(0, 1, "a", F10);
      text(1, 1, "a", F10);
      int content = layout(400).getContentHeight();

      for(TitleCell.VAlign v : VALIGNS) {
         x.setVAlign(v);
         ResolvedRichTitle rt = layout(400);
         assertEquals(0, line(rt, 0, 0).getTop(), v.name());
         assertArrayEquals(new int[] { 14, 16 }, rt.getRowHeights(), v.name());
         assertEquals(content, rt.getContentHeight(), v.name());
      }
   }

   @Test
   void aLegendCentresUnderALeftAlignedTitle() {
      keyRowGrid(abc()).setAlign(TitleColumn.Align.CENTER);
      ResolvedRichTitle rt = layout(400);
      assertEquals(81, line(rt, 1, 0).getWidth(), "premise: the key's natural width");
      assertEquals(159, line(rt, 1, 0).getX());
      assertEquals(0, line(rt, 0, 0).getX());
      assertArrayEquals(new int[] { 24, 16 }, rt.getRowHeights());
   }

   @Test
   void aCentredLegendLandsWhereTheThreeColumnWorkAroundPutsIt() {
      int[] widths = { 400, 120, 300, 401, 2000 };
      int[] expected = { 159, 19, 109, 160, 959 };

      for(int i = 0; i < widths.length; i++) {
         reset();
         keyRowGrid(abc()).setAlign(TitleColumn.Align.CENTER);
         ResolvedRichTitle own = layout(widths[i]);
         int ownX = at(own, 1, 0).getX() + line(own, 1, 0).getX();

         reset();
         col(TitleColumn.Width.FILL, TitleColumn.Align.START);
         col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
         col(TitleColumn.Width.FILL, TitleColumn.Align.START);
         row();
         row();
         text(0, 0, "Revenue", F20).setColSpan(3);
         keyCell(1, 1, abc());
         ResolvedRichTitle workAround = layout(widths[i]);
         int workAroundX = at(workAround, 1, 1).getX() + line(workAround, 1, 1).getX();

         assertEquals(expected[i], ownX, "own at " + widths[i]);
         assertEquals(expected[i], workAroundX, "work-around at " + widths[i]);
      }
   }

   @Test
   void aLegendSpanningEveryColumnCentresOverTheLane() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Revenue", F20);
      text(0, 1, "Q3 2026", F10);
      TitleCell key = keyCell(1, 0, abc());
      key.setColSpan(2);

      ResolvedRichTitle auto = layout(400);
      assertEquals(400, at(auto, 1, 0).getWidth(), "premise: the key spans the lane");
      assertEquals(0, line(auto, 1, 0).getX());

      key.setAlign(TitleColumn.Align.CENTER);
      assertEquals(159, line(layout(400), 1, 0).getX());
   }

   @Test
   void anEndColumnLegendCentresAcrossTitleAndSubtitle() {
      TitleCell key = keyBesideGrid(abc());
      TitleCell.VAlign[] aligns = { null, TitleCell.VAlign.START, TitleCell.VAlign.CENTER,
                                    TitleCell.VAlign.END };
      int[] tops = { 0, 0, 13, 26 };

      for(int i = 0; i < aligns.length; i++) {
         key.setVAlign(aligns[i]);
         ResolvedRichTitle rt = layout(400);
         ResolvedCell c = at(rt, 0, 1);
         String at = String.valueOf(aligns[i]);
         assertArrayEquals(new int[] { 24, 14 }, rt.getRowHeights(), at);
         assertEquals(42, rt.getContentHeight(), at);
         assertEquals(0, c.getY(), at);
         assertEquals(42, c.getHeight(), at);
         assertEquals(319, c.getX(), at);
         assertEquals(81, c.getWidth(), at);
         assertEquals(0, c.getLines().get(0).getX(), at);
         assertEquals(tops[i], c.getLines().get(0).getTop(), at);
      }

      key.setVAlign(TitleCell.VAlign.CENTER);
      ResolvedLine centred = line(layout(400), 0, 1);
      assertEquals(42 / 2, centred.getTop() + centred.getHeight() / 2, "centred on both rows");
   }

   // the cells a layout draws
   private static Set<String> drawn(ResolvedRichTitle rt) {
      Set<String> cells = new TreeSet<>();

      for(ResolvedCell c : rt.getCells()) {
         cells.add(c.getRow() + "," + c.getCol());
      }

      return cells;
   }

   @Test
   void aCellCentresInTheRoomADroppedNeighbourLeaves() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      TitleCell revenue = text(0, 0, "Revenue", F10);
      text(0, 1, "Updated 9:40", F10).setHideWhenNarrow(true);
      ResolvedRichTitle[] auto = { layout(200), layout(100) };

      revenue.setAlign(TitleColumn.Align.CENTER);
      ResolvedRichTitle wide = layout(200);
      assertNotNull(at(wide, 0, 1));
      assertEquals(124, at(wide, 0, 0).getWidth(), "premise");
      assertEquals(44, line(wide, 0, 0).getX());

      ResolvedRichTitle narrow = layout(100);
      assertNull(at(narrow, 0, 1));
      assertEquals(32, line(narrow, 0, 0).getX());
      assertTrue(narrow.isShortened());

      // the drop never depends on the alignment
      int[] widths = { 200, 100 };

      for(TitleColumn.Align align : ALIGNS) {
         revenue.setAlign(align);

         for(int i = 0; i < widths.length; i++) {
            ResolvedRichTitle rt = layout(widths[i]);
            String at = align + " at " + widths[i];
            assertEquals(drawn(auto[i]), drawn(rt), at);
            assertEquals(auto[i].isShortened(), rt.isShortened(), at);
         }
      }
   }

   @Test
   void aCentredLegendCentresOnWhatItKeepsAfterGivingWay() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell key = keyCell(0, 0, abc());
      ResolvedRichTitle[] auto = { layout(200), layout(80) };

      key.setAlign(TitleColumn.Align.CENTER);
      ResolvedLine wide = line(layout(200), 0, 0);
      assertEquals(81, wide.getWidth());
      assertEquals(59, wide.getX());

      ResolvedLine narrow = line(layout(80), 0, 0);
      assertEquals("+2 more", narrow.getRuns().get(0).getMore());
      assertEquals(73, narrow.getWidth());
      assertEquals(3, narrow.getX());

      // giving way never depends on the alignment
      int[] widths = { 200, 80 };

      for(TitleColumn.Align align : ALIGNS) {
         key.setAlign(align);

         for(int i = 0; i < widths.length; i++) {
            ResolvedRichTitle rt = layout(widths[i]);
            ResolvedRun run = line(rt, 0, 0).getRuns().get(0);
            ResolvedRun autoRun = line(auto[i], 0, 0).getRuns().get(0);
            String at = align + " at " + widths[i];
            assertEquals(drawn(auto[i]), drawn(rt), at);
            assertEquals(autoRun.getEntries().size(), run.getEntries().size(), at);
            assertEquals(autoRun.getMore(), run.getMore(), at);
            assertEquals(auto[i].isShortened(), rt.isShortened(), at);
         }
      }
   }

   @Test
   void aShrunkValueRecentres() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell cell = cell(0, 0);
      run(cell, "Revenue", F10, false);
      String id = "r" + nextId++;
      TextRun value = new TextRun(id, "$4.82M");
      value.setValueRun(true);
      value.setSpaceBefore(true);
      cell.getRuns().add(value);
      content.put(id, RunContent.value("$4.82M", null, F30, Color.BLACK, 10));
      cell.setAlign(TitleColumn.Align.CENTER);

      ResolvedLine wide = line(layout(400), 0, 0);
      assertEquals(140, wide.getWidth());
      assertEquals(130, wide.getX());

      ResolvedLine shrunk = line(layout(100), 0, 0);
      assertEquals(18f, shrunk.getRuns().get(1).getAwtFont().getSize2D(), "premise");
      assertEquals(98, shrunk.getWidth());
      assertEquals(1, shrunk.getX());
   }

   @Test
   void aCutLegendLabelCentres() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      keyCell(0, 0, squares("Revenue")).setAlign(TitleColumn.Align.CENTER);

      ResolvedLine line = line(layout(40), 0, 0);
      String label = line.getRuns().get(0).getEntries().get(0).getLabel();
      int w = line.getWidth();
      assertTrue(label.endsWith(RichTitleLayout.ELLIPSIS), label);
      assertTrue(w <= 40, "width " + w);
      assertEquals((40 - w) / 2, line.getX());
      assertEquals("Rev" + RichTitleLayout.ELLIPSIS, label);
      assertEquals(37, w);
      assertEquals(1, line.getX());
   }

   @Test
   void aLineWiderThanItsCellStaysAtTheStart() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell key = keyCell(0, 0, abc());

      for(TitleColumn.Align align : new TitleColumn.Align[] { TitleColumn.Align.CENTER,
                                                              TitleColumn.Align.END })
      {
         key.setAlign(align);
         ResolvedLine line = line(layout(60), 0, 0);
         assertTrue(line.getWidth() > 60, "premise: wider than the cell at its floor");
         assertEquals(0, line.getX(), align.name());
      }
   }

   @Test
   void aLeadRowCellAlignsInItsShortenedWidth() {
      kpiGrid();
      cellOf(0, 0).setAlign(TitleColumn.Align.END);
      cellOf(1, 0).setAlign(TitleColumn.Align.END);

      ResolvedRichTitle rt = RichTitleLayout.layout(title, content, 400, M, false, 60, 18);
      assertEquals(259, at(rt, 0, 0).getWidth(), "premise: the top row is beside the lead");
      assertEquals(224, line(rt, 0, 0).getX());
      assertEquals(319, at(rt, 1, 0).getWidth(), "the row below keeps the whole width");
      assertEquals(259, line(rt, 1, 0).getX());

      cellOf(0, 0).setAlign(TitleColumn.Align.CENTER);
      rt = RichTitleLayout.layout(title, content, 400, M, false, 60, 18);
      assertEquals(112, line(rt, 0, 0).getX());
   }

   // the heights and tops two layouts of the same title share
   private static void assertSameHeights(ResolvedRichTitle expected, ResolvedRichTitle actual,
                                         String at)
   {
      assertArrayEquals(expected.getRowHeights(), actual.getRowHeights(), at);
      assertEquals(expected.getContentHeight(), actual.getContentHeight(), at);
      assertEquals(expected.getCells().size(), actual.getCells().size(), at);

      for(int i = 0; i < expected.getCells().size(); i++) {
         ResolvedCell e = expected.getCells().get(i);
         ResolvedCell a = actual.getCells().get(i);
         String cell = at + ", cell (" + e.getRow() + "," + e.getCol() + ")";
         assertEquals(e.getRow(), a.getRow(), cell);
         assertEquals(e.getCol(), a.getCol(), cell);
         assertEquals(e.getY(), a.getY(), cell);
         assertEquals(e.getHeight(), a.getHeight(), cell);
         assertEquals(e.getLines().size(), a.getLines().size(), cell);

         for(int j = 0; j < e.getLines().size(); j++) {
            assertEquals(e.getLines().get(j).getTop(), a.getLines().get(j).getTop(),
                         cell + ", line " + j);
         }
      }
   }

   @Test
   void noHeightOrTopDependsOnTheLegendEntries() {
      for(boolean beside : new boolean[] { false, true }) {
         for(int width : new int[] { 120, 300, 600, 2000 }) {
            alignedKeyGrid(beside, KeyEntries.NONE);
            ResolvedRichTitle none = layout(width);

            for(KeyEntries keys : List.of(squares("A", "B"), many(30))) {
               alignedKeyGrid(beside, keys);
               assertSameHeights(none, layout(width), (beside ? "beside" : "row") + " at " +
                  width + ", " + keys.entries().size() + " entries");
            }
         }
      }
   }

   @Test
   void aCellThatDrawsNothingChangesNothing() throws Exception {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Revenue", F10);
      text(0, 1, "Q3 2026", F10);
      text(1, 0, "$4.82M", F20);
      String plain = json(layout(400));
      String[] variants = { "no runs", "an empty run", "a run without content" };

      for(int variant = 0; variant < variants.length; variant++) {
         TitleCell empty = cell(1, 1);
         empty.setAlign(TitleColumn.Align.CENTER);
         empty.setVAlign(TitleCell.VAlign.END);

         if(variant == 1) {
            run(empty, "", F10, false);
         }
         else if(variant == 2) {
            empty.getRuns().add(new TextRun("r" + nextId++, "gone"));
         }

         ResolvedRichTitle rt = assertDoesNotThrow(() -> layout(400));
         assertNull(at(rt, 1, 1), variants[variant]);
         assertEquals(plain, json(rt), variants[variant]);
         title.getCells().remove(empty);
      }
   }

   @Test
   void anEmptyLegendKeepsItsLineWhenAligned() {
      for(boolean beside : new boolean[] { false, true }) {
         reset();
         TitleCell key = beside ? keyBesideGrid(abc()) : keyRowGrid(abc());
         key.setAlign(TitleColumn.Align.CENTER);
         key.setVAlign(TitleCell.VAlign.CENTER);
         int r = key.getRow();
         int c = key.getCol();
         int threeTop = line(layout(400), r, c).getTop();

         reset();
         key = beside ? keyBesideGrid(KeyEntries.NONE) : keyRowGrid(KeyEntries.NONE);
         key.setAlign(TitleColumn.Align.CENTER);
         key.setVAlign(TitleCell.VAlign.CENTER);
         ResolvedRichTitle rt = assertDoesNotThrow(() -> layout(400));
         ResolvedCell cell = at(rt, r, c);
         ResolvedLine line = cell.getLines().get(0);
         String at = beside ? "beside" : "row";
         assertEquals(0, line.getWidth(), at);
         assertEquals(threeTop, line.getTop(), at);
         assertEquals(cell.getWidth() / 2, line.getX(), at);

         if(!beside) {
            assertEquals(200, line.getX(), "the lane's centre");
         }
      }
   }

   @Test
   void aOneEntryLegendAligns() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell key = keyCell(0, 0, squares("A"));

      key.setAlign(TitleColumn.Align.CENTER);
      ResolvedLine line = line(layout(400), 0, 0);
      assertEquals(19, line.getWidth(), "premise");
      assertEquals(190, line.getX());

      key.setAlign(TitleColumn.Align.END);
      assertEquals(381, line(layout(400), 0, 0).getX());
   }

   @Test
   void aCutTitleEndsAtTheCellsEnd() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      text(0, 0, "x".repeat(40), F10).setAlign(TitleColumn.Align.END);

      ResolvedLine line = line(layout(100), 0, 0);
      assertTrue(line.getRuns().get(0).getText().endsWith(RichTitleLayout.ELLIPSIS));
      assertTrue(line.getWidth() <= 100);
      assertEquals(100 - line.getWidth(), line.getX());

      // a cut line that is narrower than the cell leaves a gap the own End closes
      ResolvedLine wide = line(layout(102), 0, 0);
      assertTrue(wide.getRuns().get(0).getText().endsWith(RichTitleLayout.ELLIPSIS));
      assertEquals(100, wide.getWidth());
      assertEquals(2, wide.getX());
   }

   @Test
   void aRunWhoseWidthChangesIsCentredAgainThroughTheCache() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell cell = text(0, 0, "Total", F10);
      cell.setAlign(TitleColumn.Align.CENTER);
      String id = cell.getRuns().get(0).getId();
      ResolvedTitleCache cache = new ResolvedTitleCache();
      int[] runs = { 0 };
      int[] widths = new int[2];
      int[] xs = new int[2];
      Font[] fonts = { F10, F20 };

      for(int i = 0; i < 2; i++) {
         content.put(id, new RunContent("Total", fonts[i], Color.BLACK));
         ResolvedRichTitle rt = cache.get(title, content, null, 200, 0, 0, false, 0, () -> {
            runs[0]++;
            return layout(200);
         });
         ResolvedLine line = line(rt, 0, 0);
         widths[i] = line.getWidth();
         xs[i] = line.getX();
      }

      assertEquals(2, runs[0]);
      assertNotEquals(widths[0], widths[1], "premise");

      for(int i = 0; i < 2; i++) {
         assertEquals((200 - widths[i]) / 2, xs[i], "font " + i);
      }
   }

   @Test
   void cjkTextAlignsByItsWidth() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      text(0, 0, "\u6536\u5165\u5408\u8ba1\u989d", F10).setAlign(TitleColumn.Align.CENTER);
      assertEquals(37, line(layout(100), 0, 0).getX());

      // breaks between letters: 50 and 20 wide in 50
      reset();
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      TitleCell cell = text(0, 0, "\u6536\u5165\u5408\u8ba1\u989d".repeat(2) +
         "\u6536\u5165\u5408\u8ba1", F10);
      cell.setMaxLines(2);
      cell.setAlign(TitleColumn.Align.CENTER);
      List<ResolvedLine> lines = at(layout(50), 0, 0).getLines();
      assertEquals(2, lines.size());
      assertNotEquals(lines.get(0).getWidth(), lines.get(1).getWidth(), "premise");

      for(ResolvedLine line : lines) {
         assertEquals((50 - line.getWidth()) / 2, line.getX());
      }

      assertNotEquals(lines.get(0).getX(), lines.get(1).getX());
   }

   @Test
   void aClampedSpanAlignsAsItsClampedSpan() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      row();
      text(1, 0, "BIG", F20);
      TitleCell a = text(1, 1, "a", F10);
      a.setRowSpan(3);

      ResolvedRichTitle auto = layout(400);
      assertEquals(1, at(auto, 1, 1).getRowSpan(), "premise: clamped to one row");
      assertEquals(10, line(auto, 1, 1).getTop());
      int[] tops = { 0, 5, 10 };

      for(int i = 0; i < VALIGNS.length; i++) {
         a.setVAlign(VALIGNS[i]);
         assertEquals(tops[i], line(layout(400), 1, 1).getTop(), VALIGNS[i].name());
      }

      // a column span clamped to one column centres in that column
      reset();
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      text(0, 0, "BIG", F20);
      TitleCell b = text(0, 1, "a", F10);
      b.setColSpan(3);
      b.setAlign(TitleColumn.Align.CENTER);
      ResolvedRichTitle rt = layout(200);
      ResolvedCell c = at(rt, 0, 1);
      assertEquals(1, c.getColSpan(), "premise: clamped to one column");
      assertEquals(154, c.getWidth());
      assertEquals((154 - 5) / 2, c.getLines().get(0).getX());
   }

   @Test
   void aFixedRowTooShortMovesTheCellAsTheRowRuleDoes() {
      TitleRow.VAlign[] rows = { TitleRow.VAlign.START, TitleRow.VAlign.CENTER,
                                 TitleRow.VAlign.END };
      int[][] expected = { { 0, -2, -4 }, { 0, -2, -5 } };
      Font[] fonts = { F10, F11 };

      for(int f = 0; f < fonts.length; f++) {
         for(int i = 0; i < rows.length; i++) {
            reset();
            col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
            row(10, rows[i]);
            text(0, 0, "a", fonts[f]);
            int rowRule = line(layout(400), 0, 0).getTop();

            reset();
            col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
            row(10, TitleRow.VAlign.BASELINE);
            text(0, 0, "a", fonts[f]).setVAlign(VALIGNS[i]);
            int own = line(layout(400), 0, 0).getTop();

            String at = fonts[f].getSize() + " pt, " + VALIGNS[i];
            assertEquals(expected[f][i], rowRule, at);
            assertEquals(rowRule, own, at);
         }
      }
   }

   @Test
   void anEmptyRowInsideASpanAddsNothing() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      row();
      text(0, 0, "Revenue", F20);
      text(2, 0, "Last 12 months", F10);
      TitleCell key = keyCell(0, 1, abc());
      key.setRowSpan(3);
      key.setVAlign(TitleCell.VAlign.CENTER);

      ResolvedRichTitle rt = layout(400);
      assertArrayEquals(new int[] { 24, 0, 14 }, rt.getRowHeights());
      assertEquals(42, at(rt, 0, 1).getHeight());
      assertEquals(13, line(rt, 0, 1).getTop());
   }

   @Test
   void aSpanEndingInEmptyRowsAlignsOverTheRowsThatShow() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Revenue", F20);
      TitleCell key = keyCell(0, 1, abc());
      key.setRowSpan(2);

      ResolvedRichTitle auto = layout(400);
      assertArrayEquals(new int[] { 24, 0 }, auto.getRowHeights(), "premise: row 1 is empty");
      assertEquals(28, at(auto, 0, 1).getHeight(), "premise: the cell counts the gap");
      assertEquals(24, auto.getContentHeight());

      key.setVAlign(TitleCell.VAlign.CENTER);
      ResolvedRichTitle centred = layout(400);
      assertEquals(4, line(centred, 0, 1).getTop());
      assertEquals(28, at(centred, 0, 1).getHeight(), "the cell's height stays");

      key.setVAlign(TitleCell.VAlign.END);
      ResolvedRichTitle bottom = layout(400);
      ResolvedLine line = line(bottom, 0, 1);
      assertEquals(8, line.getTop());
      assertEquals(bottom.getContentHeight(), line.getTop() + line.getHeight(),
                   "a bottom key ends at the content's bottom");
      assertArrayEquals(auto.getRowHeights(), bottom.getRowHeights());
   }

   @Test
   void aSpanThatGrowsAnEmptyLastRowKeepsItsLineInside() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      row();
      row();
      TitleCell x = text(0, 0, "X", F30);
      x.setRowSpan(2);
      text(0, 1, "a", F10);
      assertEquals(42, layout(400).getContentHeight(), "premise");
      int[] tops = { 4, 8 };
      TitleCell.VAlign[] aligns = { TitleCell.VAlign.CENTER, TitleCell.VAlign.END };

      for(int i = 0; i < aligns.length; i++) {
         x.setVAlign(aligns[i]);
         ResolvedRichTitle rt = layout(400);
         ResolvedCell c = at(rt, 0, 0);
         int top = c.getLines().get(0).getTop();
         String at = aligns[i].name();
         assertEquals(42, rt.getContentHeight(), at);
         assertTrue(top >= 0, at);
         assertTrue(top + 34 <= c.getHeight(), at);
         assertEquals(tops[i], top, at);
      }
   }

   @Test
   void anExplicitAlignIsKeptWhenTheColumnChanges() throws Exception {
      kpiGrid();
      String plain = json(layout(400));
      cellOf(0, 0).setAlign(TitleColumn.Align.START);
      assertEquals(plain, json(layout(400)), "the same value as the column lays out as Auto");

      title.getColumns().get(0).setAlign(TitleColumn.Align.END);
      ResolvedRichTitle rt = layout(400);
      assertEquals(0, line(rt, 0, 0).getX());
      assertEquals(259, line(rt, 1, 0).getX());

      reset();
      kpiGrid();
      cellOf(0, 0).setAlign(TitleColumn.Align.CENTER);
      title.getColumns().get(0).setAlign(TitleColumn.Align.END);
      rt = layout(400);
      assertEquals(142, line(rt, 0, 0).getX());
      assertEquals(259, line(rt, 1, 0).getX());
   }

   @Test
   void theRowsVAlignNeverMovesACellWithItsOwn() {
      kpiGrid();
      title.getRows().get(1).setVAlign(TitleRow.VAlign.END);
      assertEquals(10, line(layout(400), 1, 1).getTop(), "premise: at the row's bottom");

      cellOf(1, 1).setVAlign(TitleCell.VAlign.START);
      ResolvedRichTitle rt = layout(400);
      assertEquals(0, line(rt, 1, 1).getTop());
      assertEquals(0, line(rt, 1, 0).getTop());
   }

   // every field name in the tree, by its path
   private static Set<String> fields(JsonNode node, String path, Set<String> into) {
      if(node.isObject()) {
         Iterator<String> names = node.fieldNames();

         while(names.hasNext()) {
            String name = names.next();
            into.add(path + "." + name);
            fields(node.get(name), path + "." + name, into);
         }
      }
      else if(node.isArray()) {
         for(JsonNode child : node) {
            fields(child, path + "[]", into);
         }
      }

      return into;
   }

   @Test
   void alignmentAddsNoFieldToTheModel() {
      kpiGrid();
      Set<String> plain = fields(JSON.valueToTree(layout(400)), "", new TreeSet<>());

      for(int i = 0; i < title.getCells().size(); i++) {
         TitleCell cell = title.getCells().get(i);
         cell.setAlign(ALIGNS[(i + 1) % ALIGNS.length]);
         cell.setVAlign(VALIGNS[i % VALIGNS.length]);
      }

      assertEquals(plain, fields(JSON.valueToTree(layout(400)), "", new TreeSet<>()));
   }

   @Test
   void aFillBoxCoversTheWholeCellUnderAnyAlignment() {
      hugGrid(true);
      TitleCell ok = cellOf(0, 1);
      TitleCell.VAlign[] vs = { null, TitleCell.VAlign.START, TitleCell.VAlign.CENTER,
                                TitleCell.VAlign.END };

      for(TitleColumn.Align h : ALIGNS) {
         for(TitleCell.VAlign v : vs) {
            ok.setAlign(h);
            ok.setVAlign(v);
            ResolvedCell c = at(layout(400), 0, 1);
            String at = h + ", " + v;
            assertEquals(0, c.getBoxX(), at);
            assertEquals(0, c.getBoxY(), at);
            assertEquals(c.getWidth(), c.getBoxWidth(), at);
            assertEquals(c.getHeight(), c.getBoxHeight(), at);
            assertEquals(55, c.getBoxWidth(), at);
         }
      }
   }

   // the layout's model without its colours
   private static JsonNode geometry(ResolvedRichTitle rt) {
      JsonNode tree = JSON.valueToTree(rt);
      strip(tree);
      return tree;
   }

   private static void strip(JsonNode node) {
      if(node instanceof ObjectNode obj) {
         obj.remove("background");
      }

      for(JsonNode child : node) {
         strip(child);
      }
   }

   @Test
   void theDarkLookGivesTheSameGeometry() {
      for(boolean beside : new boolean[] { false, true }) {
         alignedKeyGrid(beside, abc());
         CellBox box = new CellBox();
         box.setBackground(RunColor.tone(Tone.WARNING));
         cellOf(beside ? 0 : 1, beside ? 1 : 0).setBox(box);

         for(int width : new int[] { 120, 400 }) {
            ResolvedRichTitle light = RichTitleLayout.layout(title, content, width, M, false);
            ResolvedRichTitle dark = RichTitleLayout.layout(title, content, width, M, true);
            String at = (beside ? "beside" : "row") + " at " + width;
            assertNotEquals(JSON.valueToTree(light), JSON.valueToTree(dark),
                            "premise: the colours differ " + at);
            assertEquals(geometry(light), geometry(dark), at);
         }
      }
   }
}
