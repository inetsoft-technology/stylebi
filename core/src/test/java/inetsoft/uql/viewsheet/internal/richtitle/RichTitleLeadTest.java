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

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.Font;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The top row of a rich title keeps a lead clear at its right end (an enlarged chart's way back
 * to the dashboard); the rows below keep the whole width.
 */
@Tag("core")
class RichTitleLeadTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Font F20 = new Font("Dialog", Font.PLAIN, 20);
   private static final TextMeasurer M = new FakeTextMeasurer();

   private final RichTitle title = new RichTitle();
   private final Map<String, RunContent> content = new HashMap<>();
   private int nextId = 1;

   private void col(TitleColumn.Width w, TitleColumn.Align a) {
      title.getColumns().add(new TitleColumn(w, a));
   }

   private void row() {
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
   }

   private TitleCell cell(int r, int c) {
      TitleCell cell = new TitleCell(r, c);
      title.getCells().add(cell);
      return cell;
   }

   private void run(TitleCell cell, String text, Font font) {
      String id = "r" + nextId++;
      cell.getRuns().add(new TextRun(id, text));
      content.put(id, new RunContent(text, font, Color.BLACK));
   }

   private TitleCell text(int r, int c, String text, Font font) {
      TitleCell cell = cell(r, c);
      run(cell, text, font);
      return cell;
   }

   private ResolvedRichTitle layout(int width, int lead) {
      return RichTitleLayout.layout(title, content, width, M, false, lead);
   }

   private static ResolvedCell at(ResolvedRichTitle rt, int r, int c) {
      return rt.getCells().stream().filter(x -> x.getRow() == r && x.getCol() == c)
         .findFirst().orElse(null);
   }

   // the right edge of the cell's widest drawn line, in the content box
   private static int right(ResolvedCell cell) {
      int right = 0;

      for(ResolvedLine line : cell.getLines()) {
         if(!line.getRuns().isEmpty()) {
            right = Math.max(right, cell.getX() + line.getX() + line.getWidth());
         }
      }

      return right;
   }

   private static String json(Object value) throws Exception {
      return new ObjectMapper().writeValueAsString(value);
   }

   // Revenue | Q3 2026 over $4.82M | Target $4.50M, the second column end-aligned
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

   @Test
   void theTopRowEndsBeforeTheLead() {
      kpiGrid();
      ResolvedRichTitle rt = layout(400, 60);

      // the auto column keeps its 65 px, the fill column gives up the lead
      ResolvedCell end = at(rt, 0, 1);
      assertEquals(400 - 60 - 65, end.getX());
      assertEquals(65, end.getWidth());
      assertEquals(400 - 60, right(end), "Q3 2026 ends where the lead starts");
      assertEquals(400 - 60 - 65 - 16, at(rt, 0, 0).getWidth());
      assertEquals(60, rt.getLead());
   }

   @Test
   void theRowsBelowKeepTheWholeWidth() throws Exception {
      kpiGrid();
      ResolvedRichTitle plain = layout(400, 0);
      ResolvedRichTitle lead = layout(400, 60);

      assertEquals(json(at(plain, 1, 0)), json(at(lead, 1, 0)));
      assertEquals(json(at(plain, 1, 1)), json(at(lead, 1, 1)));
      assertEquals(400, right(at(lead, 1, 1)), "Target $4.50M still ends at the lane's end");
      assertArrayEquals(plain.getColumnWidths(), lead.getColumnWidths());
      assertArrayEquals(plain.getRowHeights(), lead.getRowHeights());
      assertEquals(plain.getContentHeight(), lead.getContentHeight());
   }

   @Test
   void noLeadLaysOutAsBeforeAndWritesNoLead() throws Exception {
      kpiGrid();
      ResolvedRichTitle before = RichTitleLayout.layout(title, content, 400, M, false);
      ResolvedRichTitle none = layout(400, 0);

      assertEquals(json(before), json(none));
      assertEquals(0, none.getLead());
      assertFalse(new ObjectMapper().valueToTree(none).has("lead"));
      assertEquals(60, new ObjectMapper().valueToTree(layout(400, 60)).get("lead").asInt());
   }

   @Test
   void theTopRowFitsItsTextBesideTheLead() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      TitleCell first = cell(0, 0);
      run(first, "Revenue ", F10);
      run(first, "(all regions)", F10);
      text(0, 1, "Q3 2026", F10);
      text(1, 0, "Revenue (all regions)", F10);

      ResolvedRichTitle plain = layout(160, 0);
      ResolvedRichTitle lead = layout(160, 40);

      assertEquals("(all regions)",
                   at(plain, 0, 0).getLines().get(0).getRuns().get(1).getText(), "premise");
      assertEquals("(all\u2026", at(lead, 0, 0).getLines().get(0).getRuns().get(1).getText());
      assertTrue(lead.isShortened());
      assertEquals("Revenue (all regions)",
                   at(lead, 1, 0).getLines().get(0).getRuns().get(0).getText(),
                   "the row below keeps its whole text");
   }

   @Test
   void theTopRowWrapsBesideTheLead() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      row();
      text(0, 0, "Revenue by region and quarter", F10).setMaxLines(2);
      text(1, 0, "Revenue by region and quarter", F10).setMaxLines(2);

      ResolvedRichTitle plain = layout(160, 0);
      ResolvedRichTitle lead = layout(160, 40);

      assertEquals(1, at(plain, 0, 0).getLines().size(), "premise: one line at the whole width");
      assertEquals(2, at(lead, 0, 0).getLines().size());
      assertTrue(lead.getRowHeights()[0] > plain.getRowHeights()[0], "the top row grows");
      assertEquals(1, at(lead, 1, 0).getLines().size(), "the row below does not wrap");
      assertEquals(lead.getRowHeights()[0] - plain.getRowHeights()[0],
                   lead.getContentHeight() - plain.getContentHeight());

      for(ResolvedLine line : at(lead, 0, 0).getLines()) {
         assertTrue(line.getX() + line.getWidth() <= 160 - 40);
      }
   }

   @Test
   void theTopRowHidesItsMarkedCellsByItsOwnContent() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Title", F10);
      text(0, 1, "Updated 9:40", F10).setHideWhenNarrow(true);
      // wider than the top row's room beside a 60 px lead, but in the row below
      text(1, 0, "Revenue by region", F10);

      // Title 25 + gap 16 + Updated 9:40 60 fit in 200 - 60
      ResolvedRichTitle fits = layout(200, 60);
      assertNotNull(at(fits, 0, 1), "the row below does not hide the top row's cell");
      assertFalse(fits.isShortened());
      assertEquals(200 - 60, right(at(fits, 0, 1)));

      // but not in 200 - 120
      ResolvedRichTitle narrow = layout(200, 120);
      assertNull(at(narrow, 0, 1));
      assertTrue(narrow.isShortened());
      assertEquals("Revenue by region",
                   at(narrow, 1, 0).getLines().get(0).getRuns().get(0).getText());
      assertNotNull(at(layout(200, 0), 0, 1), "premise: shown without the lead");
   }

   @Test
   void theLeadNeverHidesACellBelowTheTopRow() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Title", F10);
      text(0, 1, "Updated 9:40", F10);
      text(1, 0, "Sales", F10);
      text(1, 1, "Total 41,902", F10).setHideWhenNarrow(true);

      ResolvedRichTitle rt = layout(200, 150);

      assertNotNull(at(rt, 1, 1));
      assertEquals(200, right(at(rt, 1, 1)));
   }

   @Test
   void theFirstRowThatDrawsTakesTheLead() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      col(TitleColumn.Width.AUTO, TitleColumn.Align.END);
      row();
      row();
      // nothing to draw in row 0
      text(0, 1, "", F10);
      text(1, 0, "Revenue", F10);
      text(1, 1, "Q3 2026", F10);

      ResolvedRichTitle rt = layout(400, 60);

      assertEquals(0, rt.getRowHeights()[0], "premise: row 0 draws nothing");
      assertEquals(400 - 60, right(at(rt, 1, 1)));
      assertEquals(60, rt.getLead());
   }

   @Test
   void aCellSpanningTheTopRowEndsBeforeTheLead() {
      col(TitleColumn.Width.AUTO, TitleColumn.Align.START);
      col(TitleColumn.Width.FILL, TitleColumn.Align.END);
      row();
      row();
      text(0, 0, "Revenue by region", F10).setColSpan(2);
      text(1, 0, "A", F10);
      text(1, 1, "B", F10);

      ResolvedRichTitle rt = layout(300, 50);
      ResolvedCell span = at(rt, 0, 0);

      assertEquals(0, span.getX());
      assertEquals(300 - 50, span.getWidth());
      assertEquals(300, right(at(rt, 1, 1)));
   }

   @Test
   void anEmptyTitleTakesNoLead() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      text(0, 0, "", F10);

      ResolvedRichTitle rt = layout(300, 50);

      assertTrue(rt.getCells().isEmpty());
      assertEquals(0, rt.getLead());
   }

   @Test
   void theResolverSizesTheLaneAroundTheWrappedTopRow() {
      col(TitleColumn.Width.FILL, TitleColumn.Align.START);
      row();
      text(0, 0, "Revenue by region and quarter", F10).setMaxLines(2);

      ResolvedRichTitle plain = RichTitleResolver.resolve(
         title, content, null, 160, 0, 0, false, 0, M);
      ResolvedRichTitle lead = RichTitleResolver.resolve(
         title, content, null, 160, 0, 0, false, 40, M);
      List<ResolvedLine> lines = at(lead, 0, 0).getLines();

      assertEquals(2, lines.size());
      assertEquals(plain.getLaneHeight() + lines.get(1).getHeight(), lead.getLaneHeight());
      assertEquals(40, lead.getLead());
   }
}
