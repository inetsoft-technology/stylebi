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
import org.junit.jupiter.api.Timeout;

import java.awt.Color;
import java.awt.Font;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class RichTitleWrapTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Font F20 = new Font("Dialog", Font.PLAIN, 20);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final Color PILL = new Color(0xe0f5f3);
   private static final Color INK = new Color(0x336699);

   private final RichTitle title = new RichTitle();
   private final Map<String, RunContent> content = new HashMap<>();
   private int nextId = 1;

   private TitleCell wrapCell() {
      return wrapCell(new TitleRow(0, TitleRow.VAlign.BASELINE));
   }

   private TitleCell wrapCell(TitleRow row) {
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(row);
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      title.getCells().add(cell);
      return cell;
   }

   private TextRun run(TitleCell cell, String text, Font font) {
      return run(cell, text, font, Color.BLACK);
   }

   private TextRun run(TitleCell cell, String text, Font font, Color color) {
      String id = "r" + nextId++;
      TextRun run = new TextRun(id, text);
      cell.getRuns().add(run);
      content.put(id, new RunContent(text, font, color));
      return run;
   }

   private void value(TitleCell cell, String text, String compact, Font font, float floor) {
      String id = "r" + nextId++;
      TextRun run = new TextRun(id, text);
      run.setValueRun(true);
      cell.getRuns().add(run);
      content.put(id, RunContent.value(text, compact, font, Color.BLACK, floor));
   }

   private void symbol(TitleCell cell, SymbolShape shape, Font font) {
      String id = "r" + nextId++;
      cell.getRuns().add(new SymbolRun(id, shape));
      content.put(id, RunContent.symbol(shape, font, Color.BLACK));
   }

   private void badge(TitleCell cell, String text, Font font) {
      String id = "r" + nextId++;
      cell.getRuns().add(new BadgeRun(id, text));
      content.put(id, RunContent.badge(text, font, Color.BLACK, PILL, null));
   }

   private ResolvedRichTitle layout(int width) {
      return RichTitleLayout.layout(title, content, width, M);
   }

   private List<ResolvedLine> lines(int width) {
      return layout(width).getCells().get(0).getLines();
   }

   private static List<String> texts(ResolvedLine line) {
      return line.getRuns().stream().map(ResolvedRun::getText).collect(Collectors.toList());
   }

   // each line's runs joined
   private static List<String> lineTexts(List<ResolvedLine> lines) {
      return lines.stream().map(l -> String.join("", texts(l))).collect(Collectors.toList());
   }

   private static float size(ResolvedRun run) {
      return run.getAwtFont().getSize2D();
   }

   @Test
   void evenLinesBalanceTheBreak() {
      run(wrapCell(), "Open deals by stage and owner, fiscal year 2027 to date", F10);
      ResolvedRichTitle rt = layout(200);
      List<ResolvedLine> lines = rt.getCells().get(0).getLines();
      assertEquals(List.of("Open deals by stage and owner,", "fiscal year 2027 to date"),
                   lineTexts(lines));
      assertEquals(150, lines.get(0).getWidth());
      assertEquals(120, lines.get(1).getWidth());
      assertEquals(28, rt.getRowHeights()[0]);
   }

   @Test
   void aTieTakesTheLaterBreak() {
      run(wrapCell(), "abc de fgh", F10);
      assertEquals(List.of("abc de", "fgh"), lineTexts(lines(45)));
   }

   @Test
   void aThirdLinesWorthFillsLineOneAndCutsLineTwo() {
      run(wrapCell(), "alpha beta gamma delta epsilon", F10);
      assertEquals(List.of("alpha beta", "gamma delta" + RichTitleLayout.ELLIPSIS),
                   lineTexts(lines(60)));
   }

   @Test
   void aValueRunMovesToLineTwoWhole() {
      TitleCell cell = wrapCell();
      run(cell, "Revenue reached ", F10);
      value(cell, "$4.82M", null, F20, 10);
      List<ResolvedLine> lines = lines(100);
      assertEquals(2, lines.size());
      assertEquals(List.of("Revenue reached"), texts(lines.get(0)));
      assertEquals(75, lines.get(0).getWidth());
      assertEquals(List.of("$4.82M"), texts(lines.get(1)));
      assertEquals(20f, size(lines.get(1).getRuns().get(0)));
   }

   @Test
   void noBreakBetweenTouchingTextRuns() {
      TitleCell cell = wrapCell();
      run(cell, "abc", F10);
      run(cell, "def", F10);
      assertEquals(1, lines(20).size());
   }

   @Test
   void noBreakRightAfterASymbol() {
      TitleCell cell = wrapCell();
      run(cell, "Revenue", F10);
      symbol(cell, SymbolShape.UP, F10);
      run(cell, "3.1%", F10);
      List<ResolvedLine> lines = lines(40);
      assertEquals(2, lines.size());
      assertEquals(List.of("Revenue"), texts(lines.get(0)));
      List<ResolvedRun> two = lines.get(1).getRuns();
      assertEquals(2, two.size());
      assertEquals("symbol", two.get(0).getKind());
      assertEquals(SymbolShape.UP, two.get(0).getShape());
      assertEquals("3.1%", two.get(1).getText());
   }

   @Test
   void aBreakAfterABadgeIsOffered() {
      TitleCell cell = wrapCell();
      run(cell, "Net", F10);
      badge(cell, "12.4%", F10);
      run(cell, "vs Q2 2026", F10);
      List<ResolvedLine> lines = lines(70);
      assertEquals(2, lines.size());
      assertEquals(List.of("Net", "12.4%"), texts(lines.get(0)));
      assertEquals("badge", lines.get(0).getRuns().get(1).getKind());
      assertEquals(60, lines.get(0).getWidth());
      assertEquals(List.of("vs Q2 2026"), texts(lines.get(1)));
      assertEquals(50, lines.get(1).getWidth());
   }

   @Test
   void aLongWordBreaksBetweenLettersOnLineOne() {
      run(wrapCell(), "Supercalifragilistic is long", F10);
      assertEquals(List.of("Supercalif", "ragilisti" + RichTitleLayout.ELLIPSIS),
                   lineTexts(lines(50)));
   }

   @Test
   void eachAuthoredLineWrapsOnItsOwn() {
      TitleCell cell = wrapCell();
      run(cell, "abc de fgh", F10);
      run(cell, "abc de fgh", F10).setBreakBefore(true);
      assertEquals(List.of("abc de", "fgh", "abc de", "fgh"), lineTexts(lines(45)));
   }

   @Test
   void onlyACellInAFillColumnWraps() {
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell autoCell = new TitleCell(0, 0);
      autoCell.setMaxLines(2);
      title.getCells().add(autoCell);
      run(autoCell, "abc de fgh", F10);
      TitleCell other = new TitleCell(0, 1);
      title.getCells().add(other);
      run(other, "x", F10);
      assertEquals(1, cellAt(layout(40), 0, 0).getLines().size());

      title.getCells().clear();
      TitleCell span = new TitleCell(0, 0);
      span.setColSpan(2);
      span.setMaxLines(2);
      title.getCells().add(span);
      run(span, "abc de fgh", F10);
      assertEquals(2, cellAt(layout(45), 0, 0).getLines().size());
   }

   // (0,0) wraps in a fill column beside a taller "Q3" that sets the row's baseline
   private void besideQ3(TitleRow row) {
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      title.getRows().add(row);
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      title.getCells().add(cell);
      run(cell, "abc de fgh", F10);
      TitleCell q3 = new TitleCell(0, 1);
      title.getCells().add(q3);
      run(q3, "Q3", F20);
   }

   @Test
   void theRowGrowsByLineTwoAndKeepsLineOnesBaseline() {
      besideQ3(new TitleRow(0, TitleRow.VAlign.BASELINE));
      ResolvedRichTitle rt = layout(81);
      assertEquals(38, rt.getRowHeights()[0]);
      List<ResolvedLine> lines = cellAt(rt, 0, 0).getLines();
      assertEquals(2, lines.size());
      assertEquals(10, lines.get(0).getTop());
      assertEquals(24, lines.get(1).getTop());
   }

   @Test
   void aFixedBaselineRowCountsTheShiftBeforeWrapping() {
      // shift 20 - 10 = 10, plus two 14 px lines = 38 > 28
      besideQ3(new TitleRow(28, TitleRow.VAlign.BASELINE));
      ResolvedRichTitle rt = layout(81);
      assertEquals(28, rt.getRowHeights()[0]);
      List<ResolvedLine> lines = cellAt(rt, 0, 0).getLines();
      assertEquals(List.of("abc de f" + RichTitleLayout.ELLIPSIS), lineTexts(lines));
      assertEquals(10, lines.get(0).getTop());
   }

   @Test
   void aFixedBaselineRowTallEnoughForTheShiftWraps() {
      besideQ3(new TitleRow(38, TitleRow.VAlign.BASELINE));
      ResolvedRichTitle rt = layout(81);
      assertEquals(38, rt.getRowHeights()[0]);
      List<ResolvedLine> lines = cellAt(rt, 0, 0).getLines();
      assertEquals(List.of("abc de", "fgh"), lineTexts(lines));
      assertEquals(24, lines.get(1).getTop());
   }

   @Test
   void aCellWithItsOwnVerticalAlignWrapsWithoutTheBaselinePush() {
      // no shift, so two 14 px lines fit 28
      besideQ3(new TitleRow(28, TitleRow.VAlign.BASELINE));
      TitleCell cell = title.getCells().get(0);

      for(TitleCell.VAlign v : TitleCell.VAlign.values()) {
         cell.setVAlign(v);
         ResolvedRichTitle rt = layout(81);
         List<ResolvedLine> lines = cellAt(rt, 0, 0).getLines();
         assertEquals(List.of("abc de", "fgh"), lineTexts(lines), v.name());
         assertEquals(0, lines.get(0).getTop(), v.name());
         assertEquals(14, lines.get(1).getTop(), v.name());
         assertEquals(28, rt.getRowHeights()[0], v.name());
      }
   }

   @Test
   void aNeighbourWithItsOwnVerticalAlignLeavesTheWrapTest() {
      // the row's baseline comes from (0,0) alone
      besideQ3(new TitleRow(28, TitleRow.VAlign.BASELINE));
      title.getCells().get(1).setVAlign(TitleCell.VAlign.START);
      ResolvedRichTitle rt = layout(81);
      List<ResolvedLine> lines = cellAt(rt, 0, 0).getLines();
      assertEquals(List.of("abc de", "fgh"), lineTexts(lines));
      assertEquals(0, lines.get(0).getTop());
      assertEquals(14, lines.get(1).getTop());
      assertEquals(0, cellAt(rt, 0, 1).getLines().get(0).getTop());
   }

   @Test
   void anAutoRowHoldsAnOwnAlignedCellsLinesWithoutTheShift() {
      besideQ3(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().get(0).setVAlign(TitleCell.VAlign.START);
      ResolvedRichTitle rt = layout(81);
      assertEquals(28, rt.getRowHeights()[0]);
      List<ResolvedLine> lines = cellAt(rt, 0, 0).getLines();
      assertEquals(2, lines.size());
      assertEquals(0, lines.get(0).getTop());
      assertEquals(14, lines.get(1).getTop());
      assertEquals(0, cellAt(rt, 0, 1).getLines().get(0).getTop());
   }

   @Test
   void aCellsOwnTallRunMovingToLineTwoFreesItsFixedRow() {
      // wrapped: line 1 ascent 10 sets the base, shift 0, 14 + 24 = 38
      TitleCell cell = wrapCell(new TitleRow(38, TitleRow.VAlign.BASELINE));
      run(cell, "Revenue reached ", F10);
      value(cell, "$4.82M", null, F20, 10);
      ResolvedRichTitle rt = layout(100);
      List<ResolvedLine> lines = rt.getCells().get(0).getLines();
      assertEquals(List.of("Revenue reached", "$4.82M"), lineTexts(lines));
      assertEquals(20f, size(lines.get(1).getRuns().get(0)));
      assertEquals(38, rt.getRowHeights()[0]);
   }

   @Test
   void aFirstLetterTooWideForTheLaneTakesTheFirstBreak() {
      // "a" is 5 > 3: the space break gives [ab, $4.82M] / [$7.1M], fitted to the floor
      TitleCell cell = wrapCell();
      run(cell, "ab", F10);
      value(cell, "$4.82M", "$4.8M", F20, 10);
      run(cell, " ", F10);
      value(cell, "$7.1M", null, F20, 10);
      ResolvedRichTitle rt = layout(3);
      List<ResolvedLine> lines = rt.getCells().get(0).getLines();
      assertEquals(List.of("$4.8M", "$7.1M"), lineTexts(lines));
      assertEquals(10f, size(lines.get(0).getRuns().get(0)));
      assertEquals(10f, size(lines.get(1).getRuns().get(0)));
      assertEquals(48, rt.getRowHeights()[0]);
   }

   @Test
   void aWrapThatFitsNothingNeverGrowsTheRow() {
      TitleCell cell = wrapCell();
      run(cell, "abc de fgh", F10);
      int wrapped = layout(0).getRowHeights()[0];
      cell.setMaxLines(1);
      int single = layout(0).getRowHeights()[0];
      assertEquals(14, single);
      assertEquals(single, wrapped);
   }

   @Test
   void aLongWordAfterALeadingSpaceBreaksBetweenLetters() {
      run(wrapCell(), " Supercalifragilistic is long", F10);
      assertEquals(List.of("Supercalif", "ragilisti" + RichTitleLayout.ELLIPSIS),
                   lineTexts(lines(50)));
   }

   @Test
   void theBreakBeforeABadgeCanBeTheEvenOne() {
      // before the badge: 45 / 37; at the space: 15 / 25 + 8 + 37 = 70
      TitleCell cell = wrapCell();
      run(cell, "Net sales", F10);
      badge(cell, "12.4%", F10);
      List<ResolvedLine> lines = lines(75);
      assertEquals(2, lines.size());
      assertEquals(List.of("Net sales"), texts(lines.get(0)));
      assertEquals(45, lines.get(0).getWidth());
      assertEquals("badge", lines.get(1).getRuns().get(0).getKind());
      assertEquals(List.of("12.4%"), texts(lines.get(1)));
      assertEquals(37, lines.get(1).getWidth());
   }

   @Test
   void noBreakAtASpaceRightAfterASymbol() {
      TitleCell cell = wrapCell();
      run(cell, "Revenue", F10);
      symbol(cell, SymbolShape.UP, F10);
      run(cell, " 3.1%", F10);
      List<ResolvedLine> lines = lines(40);
      assertEquals(2, lines.size());
      assertEquals(List.of("Revenue"), texts(lines.get(0)));
      assertEquals("symbol", lines.get(1).getRuns().get(0).getKind());
      assertEquals(" 3.1%", lines.get(1).getRuns().get(1).getText());
      assertEquals(36, lines.get(1).getWidth());
   }

   @Test
   void theLatestBreakSkipsTheSpaceRightAfterASymbol() {
      // after the symbol line 1 would be 46, the latest that fits 50
      TitleCell cell = wrapCell();
      run(cell, "Revenue", F10);
      symbol(cell, SymbolShape.UP, F10);
      run(cell, " 3.1% vs last quarter", F10);
      List<ResolvedLine> lines = lines(50);
      assertEquals(2, lines.size());
      assertEquals(List.of("Revenue"), texts(lines.get(0)));
      assertEquals(35, lines.get(0).getWidth());
      assertEquals("symbol", lines.get(1).getRuns().get(0).getKind());
      assertEquals(" 3.1%" + RichTitleLayout.ELLIPSIS, lines.get(1).getRuns().get(1).getText());
      assertEquals(41, lines.get(1).getWidth());
   }

   @Test
   void aFixedRowTooShortForTwoLinesKeepsOneLine() {
      run(wrapCell(new TitleRow(20, TitleRow.VAlign.BASELINE)), "abc de fgh", F10);
      ResolvedRichTitle rt = layout(45);
      List<ResolvedLine> lines = rt.getCells().get(0).getLines();
      assertEquals(List.of("abc de f" + RichTitleLayout.ELLIPSIS), lineTexts(lines));
      assertEquals(20, rt.getRowHeights()[0]);
   }

   @Test
   void aTallEnoughFixedRowWraps() {
      run(wrapCell(new TitleRow(28, TitleRow.VAlign.BASELINE)), "abc de fgh", F10);
      assertEquals(2, lines(45).size());
   }

   @Test
   void aSpanEndingInAFixedRowHoldsItsRowsAndGaps() {
      // 14 + 0 + 10 + one gap = 28: two 14 px lines fit
      spanTitle(14, 0, 10);
      assertEquals(2, lines(45).size());

      // 14 + 9 + one gap = 27
      spanTitle(14, 9);
      assertEquals(1, lines(45).size());
   }

   private void spanTitle(int... heights) {
      title.getColumns().clear();
      title.getRows().clear();
      title.getCells().clear();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));

      for(int h : heights) {
         title.getRows().add(new TitleRow(h, TitleRow.VAlign.BASELINE));
      }

      TitleCell cell = new TitleCell(0, 0);
      cell.setRowSpan(heights.length);
      cell.setMaxLines(2);
      title.getCells().add(cell);
      run(cell, "abc de fgh", F10);
   }

   @Test
   void aWrappedRunIsOneDrawnRunPerLine() {
      run(wrapCell(), "abc de fgh", F10, INK);
      List<ResolvedLine> lines = lines(45);
      assertEquals(2, lines.size());

      for(ResolvedLine line : lines) {
         assertEquals(1, line.getRuns().size());
         ResolvedRun run = line.getRuns().get(0);
         assertEquals(F10, run.getAwtFont());
         assertEquals(INK, run.getAwtColor());
      }
   }

   @Test
   @Timeout(10)
   void aZeroWidthLaneTerminates() {
      TitleCell cell = wrapCell();
      run(cell, "Revenue reached ", F10);
      value(cell, "$4.82M", "$4.8M", F20, 10);
      badge(cell, "12.4%", F10);
      run(cell, " this quarter", F10);

      for(int width : new int[] { 0, 1 }) {
         ResolvedRichTitle rt = layout(width);
         int values = 0;

         for(ResolvedCell c : rt.getCells()) {
            for(ResolvedLine line : c.getLines()) {
               for(ResolvedRun run : line.getRuns()) {
                  assertTrue(run.getWidth() >= 0, "width at " + width);

                  // only the value run holds "$"; it is full or compact, never cut
                  if(run.getText() != null && run.getText().contains("$")) {
                     assertTrue(Set.of("$4.82M", "$4.8M").contains(run.getText()),
                                run.getText() + " at " + width);
                     values++;
                  }
               }
            }
         }

         assertEquals(1, values, "value runs at " + width);
      }
   }

   private static ResolvedCell cellAt(ResolvedRichTitle rt, int row, int col) {
      return rt.getCells().stream()
         .filter(c -> c.getRow() == row && c.getCol() == col)
         .findFirst().orElseThrow();
   }
}
