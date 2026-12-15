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

import java.awt.*;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A resolved title is shortened when it draws less than its whole text: a dropped cell or
 * run, a cut label, a compact value, or a line its cell or lane clips. A value that only
 * shrinks still shows all of it.
 */
@Tag("core")
class RichTitleShortenedTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Font F30 = new Font("Dialog", Font.PLAIN, 30);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final Color PILL = new Color(0xe0f5f3);

   private final RichTitle title = new RichTitle();
   private final Map<String, RunContent> content = new HashMap<>();
   private int nextId = 1;

   private TitleCell cell(TitleColumn.Width width) {
      int col = title.getColumns().size();
      title.getColumns().add(new TitleColumn(width, TitleColumn.Align.START));

      if(title.getRows().isEmpty()) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      TitleCell cell = new TitleCell(0, col);
      title.getCells().add(cell);
      return cell;
   }

   private TitleCell fillCell() {
      return cell(TitleColumn.Width.FILL);
   }

   private void run(TitleCell cell, String text) {
      String id = "r" + nextId++;
      cell.getRuns().add(new TextRun(id, text));
      content.put(id, new RunContent(text, F10, Color.BLACK));
   }

   private void value(TitleCell cell, String text, String compact) {
      String id = "r" + nextId++;
      TextRun run = new TextRun(id, text);
      run.setValueRun(true);
      cell.getRuns().add(run);
      content.put(id, RunContent.value(text, compact, F30, Color.BLACK, 10));
   }

   private void badge(TitleCell cell, String text) {
      String id = "r" + nextId++;
      cell.getRuns().add(new BadgeRun(id, text));
      content.put(id, RunContent.badge(text, F10, Color.BLACK, PILL, null));
   }

   private boolean shortened(int width) {
      return RichTitleLayout.layout(title, content, width, M).isShortened();
   }

   private boolean shortened(Insets insets, int laneWidth, int authorHeight) {
      return RichTitleResolver.resolve(title, content, insets, laneWidth, 0, authorHeight,
                                       false, M).isShortened();
   }

   @Test
   void aTitleThatFitsIsWhole() {
      TitleCell cell = fillCell();
      value(cell, "$4.82M", null);
      badge(cell, "12.4%");
      run(cell, "vs Q2");
      assertFalse(shortened(400));
      assertFalse(shortened(null, 400, 0));
   }

   @Test
   void aValueThatOnlyShrinksIsWhole() {
      value(fillCell(), "$4.82M", null);
      assertFalse(shortened(60));
   }

   @Test
   void aCompactValueIsShortened() {
      value(fillCell(), "$4,823,117", "$4.82M");
      assertTrue(shortened(45));
   }

   @Test
   void aValueThatStillClipsIsShortened() {
      value(fillCell(), "$4,823,117", null);
      assertTrue(shortened(45));
   }

   @Test
   void aCutLabelIsShortened() {
      run(fillCell(), "Revenue by region");
      assertFalse(shortened(85));
      assertTrue(shortened(84));
   }

   @Test
   void aDroppedBadgeIsShortened() {
      TitleCell cell = fillCell();
      value(cell, "$4.82M", null);
      badge(cell, "12.4%");
      assertTrue(shortened(60));
   }

   @Test
   void aHiddenNarrowCellIsShortened() {
      run(cell(TitleColumn.Width.AUTO), "Sales");
      TitleCell extra = cell(TitleColumn.Width.AUTO);
      extra.setHideWhenNarrow(true);
      run(extra, "Updated 9:40");
      assertFalse(shortened(200));
      assertTrue(shortened(60));
   }

   @Test
   void aLineWrappedInTwoIsWhole() {
      TitleCell cell = fillCell();
      cell.setMaxLines(2);
      run(cell, "Open deals by stage");
      assertFalse(shortened(null, 60, 0));
   }

   @Test
   void autoColumnsWiderThanTheLaneAreShortenedUnlessTheRightInsetHoldsThem() {
      run(cell(TitleColumn.Width.AUTO), "Pipeline Health");
      run(cell(TitleColumn.Width.AUTO), "$12.6M");
      // 75 + 16 + 30 = 121
      assertTrue(shortened(null, 100, 0));
      assertTrue(shortened(new Insets(0, 0, 0, 20), 100, 0));
      assertFalse(shortened(new Insets(0, 0, 0, 21), 100, 0));
   }

   @Test
   void aLaneThatCutsABaselineIsShortened() {
      run(fillCell(), "Sales");
      // ascent 10, height 14: only the descent goes at 10
      assertFalse(shortened(null, 200, 10));
      assertTrue(shortened(null, 200, 9));
      assertTrue(shortened(new Insets(4, 0, 0, 0), 200, 13));
      assertFalse(shortened(new Insets(4, 0, 0, 0), 200, 14));
   }

   @Test
   void aFixedRowThatCutsABaselineIsShortened() {
      run(fillCell(), "Sales");
      title.getRows().get(0).setHeight(9);
      assertTrue(shortened(null, 200, 0));
      title.getRows().get(0).setHeight(10);
      assertFalse(shortened(null, 200, 0));
   }

   @Test
   void aFixedRowCutsItsOwnCellInATallerLane() {
      run(fillCell(), "Sales");
      title.getRows().get(0).setHeight(9);
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell total = new TitleCell(1, 0);
      title.getCells().add(total);
      run(total, "Total");
      assertTrue(shortened(null, 200, 0));
      title.getRows().get(0).setHeight(10);
      assertFalse(shortened(null, 200, 0));
   }
}
