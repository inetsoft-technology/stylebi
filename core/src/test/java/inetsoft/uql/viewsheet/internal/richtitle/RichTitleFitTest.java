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
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class RichTitleFitTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Font F20 = new Font("Dialog", Font.PLAIN, 20);
   private static final Font F30 = new Font("Dialog", Font.PLAIN, 30);
   private static final TextMeasurer M = new FakeTextMeasurer();
   private static final Color PILL = new Color(0xe0f5f3);

   private final RichTitle title = new RichTitle();
   private final Map<String, RunContent> content = new HashMap<>();
   private int nextId = 1;

   private TitleCell fillCell() {
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      title.getCells().add(cell);
      return cell;
   }

   private void run(TitleCell cell, String text, Font font) {
      String id = "r" + nextId++;
      cell.getRuns().add(new TextRun(id, text));
      content.put(id, new RunContent(text, font, Color.BLACK));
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

   private ResolvedLine line(int width) {
      return firstLine(layout(width));
   }

   private static ResolvedLine firstLine(ResolvedRichTitle rt) {
      return rt.getCells().get(0).getLines().get(0);
   }

   private static List<String> texts(ResolvedLine line) {
      return line.getRuns().stream().map(ResolvedRun::getText).collect(Collectors.toList());
   }

   private static float size(ResolvedRun run) {
      return run.getAwtFont().getSize2D();
   }

   private static long ellipses(ResolvedLine line) {
      return line.getRuns().stream()
         .filter(r -> r.getText() != null && r.getText().endsWith(RichTitleLayout.ELLIPSIS))
         .count();
   }

   // a KPI headline: value, badge, then context
   private void kpiCell() {
      TitleCell cell = fillCell();
      value(cell, "$4.82M", null, F30, 10);
      badge(cell, "12.4%", F10);
      run(cell, "vs Q2", F10);
   }

   @Test
   void aLabelGoesBeforeTheValueShrinks() {
      kpiCell();
      assertEquals(168, line(400).getWidth());
      ResolvedLine line = line(140);
      assertEquals(List.of("$4.82M", "12.4%"), texts(line));
      assertEquals(30f, size(line.getRuns().get(0)));
      assertEquals(135, line.getWidth());
   }

   @Test
   void theValueShrinksBeforeTheBadgeDrops() {
      kpiCell();
      ResolvedLine line = line(120);
      assertEquals(List.of("$4.82M", "12.4%"), texts(line));
      assertEquals(25f, size(line.getRuns().get(0)));
      assertEquals(120, line.getWidth());
   }

   @Test
   void fittingKeepsTheLinesHeightAndBaseline() {
      kpiCell();
      ResolvedLine wide = line(400);
      assertEquals(37, wide.getHeight());
      assertEquals(30, wide.getAscent());
      ResolvedRichTitle rt = layout(120);
      ResolvedLine line = firstLine(rt);
      assertEquals(37, line.getHeight());
      assertEquals(30, line.getAscent());
      assertEquals(5, line.getRuns().get(0).getTop());
      assertEquals(37, rt.getRowHeights()[0]);
   }

   @Test
   void aDroppedBadgeGivesItsRoomBackToTheValue() {
      kpiCell();
      ResolvedLine line = line(60);
      assertEquals(List.of("$4.82M"), texts(line));
      assertEquals(20f, size(line.getRuns().get(0)));
      assertEquals(60, line.getWidth());
   }

   @Test
   void theCutStopsAtTheValue() {
      TitleCell cell = fillCell();
      run(cell, "Revenue reached ", F10);
      value(cell, "$4.82M", null, F20, 10);
      run(cell, " this quarter", F10);
      ResolvedLine line = line(120);
      assertEquals(List.of("Revenue reached ", "$4.82M"), texts(line));
      assertEquals(13f, size(line.getRuns().get(1)));
      assertEquals(0, ellipses(line));
      assertEquals(119, line.getWidth());
   }

   @Test
   void eachValueIsAStopInTurn() {
      TitleCell cell = fillCell();
      run(cell, "Sales ", F10);
      value(cell, "$4.82M", null, F20, 10);
      run(cell, " / ", F10);
      value(cell, "$1.10M", null, F20, 10);
      run(cell, " net", F10);
      ResolvedLine line = line(120);
      assertEquals(List.of("Sales ", "$4.82M", "$1.10M"), texts(line));
      assertEquals(20f, size(line.getRuns().get(1)));
      assertEquals(10f, size(line.getRuns().get(2)));
      assertEquals(120, line.getWidth());
   }

   @Test
   void atItsFloorAValueGoesCompactAtTheLargestSizeThatFits() {
      value(fillCell(), "$4,823,117", "$4.82M", F30, 10);
      ResolvedLine line = line(45);
      ResolvedRun run = line.getRuns().get(0);
      assertEquals("$4.82M", run.getText());
      assertEquals(15f, size(run));
      assertEquals(45, run.getWidth());
      assertEquals(45, line.getWidth());
   }

   @Test
   void aValueWithoutACompactFormClipsAndIsNeverCut() {
      value(fillCell(), "$4,823,117", null, F30, 10);
      ResolvedLine line = line(45);
      ResolvedRun run = line.getRuns().get(0);
      assertEquals("$4,823,117", run.getText());
      assertEquals(10f, size(run));
      assertEquals(50, run.getWidth());
      assertEquals(50, line.getWidth());
      assertEquals(0, ellipses(line));
   }

   @Test
   void aValueAtOrBelowItsFloorNeverChangesSize() {
      value(fillCell(), "$4,823,117", "$4.82M", F10, 11);
      ResolvedRun narrow = line(45).getRuns().get(0);
      assertEquals("$4.82M", narrow.getText());
      assertEquals(10f, size(narrow));
      ResolvedRun wide = line(400).getRuns().get(0);
      assertEquals("$4,823,117", wide.getText());
      assertEquals(10f, size(wide));
   }

   @Test
   void patternBCutsBackToWestAndDropsTheFlatSymbol() {
      TitleCell cell = fillCell();
      run(cell, "North 12,480", F10);
      symbol(cell, SymbolShape.UP, F10);
      run(cell, "3.1%   South 9,115", F10);
      symbol(cell, SymbolShape.DOWN, F10);
      run(cell, "1.2%   West 20,307", F10);
      symbol(cell, SymbolShape.FLAT, F10);
      run(cell, "0.0%", F10);
      assertEquals(302, line(400).getWidth());
      ResolvedLine line = line(260);
      assertEquals(5, line.getRuns().size());
      assertEquals("1.2%   West 20,…", line.getRuns().get(4).getText());
      assertEquals(1, ellipses(line));
      assertEquals(258, line.getWidth());
   }

   @Test
   void aLineWithoutLabelsDropsSymbolsAndBadgesFromTheEnd() {
      TitleCell cell = fillCell();
      symbol(cell, SymbolShape.UP, F10);
      badge(cell, "OK", F10);
      symbol(cell, SymbolShape.DOWN, F10);
      assertEquals(54, line(400).getWidth());
      ResolvedLine line = line(20);
      assertEquals(1, line.getRuns().size());
      assertEquals("symbol", line.getRuns().get(0).getKind());
      assertEquals(SymbolShape.UP, line.getRuns().get(0).getShape());
   }

   @Test
   void aLabelThatCannotKeepACharacterGoes() {
      TitleCell cell = fillCell();
      run(cell, "ABC", F10);
      run(cell, " xyz", F10);
      assertEquals(List.of("ABC"), texts(line(17)));
   }

   @Test
   void aBareEllipsisThatFitsStillLetsTheLabelGo() {
      TitleCell cell = fillCell();
      run(cell, "ABC", F10);
      run(cell, " xyz", F10);
      assertEquals(List.of("ABC"), texts(line(22)));
   }

   @Test
   void aDroppedBadgeGivesTheValueItsFullTextBackWhenItFits() {
      TitleCell cell = fillCell();
      value(cell, "$4,823,117", "$4.82M", F30, 10);
      badge(cell, "12.4%", F10);
      ResolvedLine line = line(60);
      assertEquals(List.of("$4,823,117"), texts(line));
      assertEquals(12f, size(line.getRuns().get(0)));
      assertEquals(60, line.getWidth());
   }

   @Test
   void aDroppedBadgeLeavesTheValueCompactWhenTheFullTextCannotFit() {
      TitleCell cell = fillCell();
      value(cell, "$4,823,117", "$4.82M", F30, 10);
      badge(cell, "12.4%", F10);
      ResolvedLine line = line(45);
      assertEquals(List.of("$4.82M"), texts(line));
      assertEquals(15f, size(line.getRuns().get(0)));
      assertEquals(45, line.getWidth());
   }

   @Test
   void aFractionalSizeStepsDownToWholePixels() {
      value(fillCell(), "$4.82M", null, F10.deriveFont(22.4f), 10);
      assertEquals(20f, size(line(60).getRuns().get(0)));
   }

   private static int end(ResolvedLine line, int index) {
      ResolvedRun run = line.getRuns().get(index);
      return run.getX() + run.getWidth();
   }

   private static List<String> parts(ResolvedLine line) {
      return line.getRuns().stream()
         .map(r -> (r.getKind() == null ? "text" : r.getKind()) + ":" + r.getText())
         .collect(Collectors.toList());
   }

   private static boolean hasKind(ResolvedLine line, String kind) {
      return line.getRuns().stream().anyMatch(r -> kind.equals(r.getKind()));
   }

   @Test
   void aBadgeBeforeALabelThatGoesStaysWhenItFits() {
      TitleCell cell = fillCell();
      run(cell, "$4.82M", F30);
      badge(cell, "12.4%", F10);
      run(cell, "vs Q2", F10);
      ResolvedLine wide = line(400);
      ResolvedLine kept = line(end(wide, 1));
      assertEquals(List.of("$4.82M", "12.4%"), texts(kept));
      assertEquals(0, ellipses(kept));

      // one less and the badge no longer fits; the text before it is whole
      ResolvedLine dropped = line(end(wide, 1) - 1);
      assertEquals(List.of("$4.82M"), texts(dropped));
      assertEquals(0, ellipses(dropped));
   }

   @Test
   void aSymbolBeforeALabelThatGoesStillGoes() {
      TitleCell cell = fillCell();
      value(cell, "$4.82M", null, F30, 10);
      symbol(cell, SymbolShape.UP, F10);
      run(cell, "12.4%", F10);
      run(cell, "vs Q2", F10);
      ResolvedLine wide = line(400);
      assertEquals(List.of("$4.82M", "12.4%", "vs Q2"), texts(wide).stream()
         .filter(t -> !t.isEmpty()).collect(Collectors.toList()));
      ResolvedLine line = line(end(wide, 1));
      assertEquals(List.of("$4.82M"), texts(line).stream().filter(t -> !t.isEmpty())
         .collect(Collectors.toList()));
      assertFalse(hasKind(line, "symbol"));
   }

   @Test
   void anInfoSymbolStaysWithTheTextBeforeIt() {
      TitleCell cell = fillCell();
      run(cell, "Revenue", F10);
      symbol(cell, SymbolShape.INFO, F10);
      run(cell, "net of returns", F10);
      ResolvedLine wide = line(400);
      ResolvedLine line = line(end(wide, 1));
      assertEquals(2, line.getRuns().size());
      assertEquals("Revenue", line.getRuns().get(0).getText());
      assertEquals(SymbolShape.INFO, line.getRuns().get(1).getShape());
      assertEquals(0, ellipses(line));
   }

   @Test
   void aDroppedBadgeTakesTheSymbolBeforeIt() {
      TitleCell cell = fillCell();
      run(cell, "Sales ", F10);
      symbol(cell, SymbolShape.UP, F10);
      badge(cell, "OK", F10);
      run(cell, " vs Q2", F10);
      ResolvedLine wide = line(400);
      ResolvedLine kept = line(end(wide, 2));
      assertEquals(List.of("text:Sales ", "symbol:", "badge:OK"), parts(kept));
      ResolvedLine line = line(end(wide, 2) - 1);
      assertEquals(List.of("text:Sales "), parts(line));
   }

   @Test
   void anArrowAfterAShrinkingValueGoesWithItsLabel() {
      TitleCell cell = fillCell();
      value(cell, "$4.82M", null, F30, 13);
      symbol(cell, SymbolShape.UP, F10);
      run(cell, "12.4%", F10);
      run(cell, "vs Q2", F10);
      ResolvedLine wide = line(400);
      ResolvedLine line = line(end(wide, 1));
      assertEquals(1, line.getRuns().size());
      assertEquals("$4.82M", line.getRuns().get(0).getText());
      assertTrue(size(line.getRuns().get(0)) > 13f);
   }

   @Test
   void aWrappedLineKeepsItsBadgeWhileItFits() {
      TitleCell cell = fillCell();
      cell.setMaxLines(2);
      run(cell, "Quarterly recurring revenue ", F10);
      run(cell, "$4.82M up ", F20);
      badge(cell, "12.4%", F10);
      run(cell, " vs Q2 plan", F10);
      boolean keptAlone = false;

      for(int w = 40; w <= 300; w++) {
         ResolvedCell rc = layout(w).getCells().get(0);

         if(rc.getLines().size() != 2) {
            continue;
         }

         ResolvedLine second = rc.getLines().get(1);

         if(hasKind(second, "badge")) {
            assertTrue(second.getWidth() <= w, "width " + w);
            keptAlone |= parts(second).equals(List.of("text:$4.82M up ", "badge:12.4%"));
         }
      }

      assertTrue(keptAlone);
   }

   private void spaced(TitleCell cell, String text, Font font) {
      String id = "r" + nextId++;
      TextRun run = new TextRun(id, text);
      run.setSpaceBefore(true);
      cell.getRuns().add(run);
      content.put(id, new RunContent(text, font, Color.BLACK));
   }

   @Test
   void aFlaggedJoinIsAWrapBreak() {
      TitleCell cell = fillCell();
      cell.setMaxLines(2);
      run(cell, "Weekly", F10);
      spaced(cell, "Text", F10);
      List<ResolvedLine> lines = layout(45).getCells().get(0).getLines();
      assertEquals(2, lines.size());
      assertEquals(List.of("text:Weekly"), parts(lines.get(0)));
      assertEquals(List.of("text:Text"), parts(lines.get(1)));
      assertEquals(0, lines.get(1).getRuns().get(0).getX());
      assertEquals(20, lines.get(1).getWidth());
   }

   @Test
   void aFlaggedJoinKeepsItsSpaceWhenTheLineBreaksEarlier() {
      TitleCell cell = fillCell();
      cell.setMaxLines(2);
      run(cell, "Weekly Active Base", F10);
      spaced(cell, "Text", F10);
      List<ResolvedLine> lines = layout(95).getCells().get(0).getLines();
      assertEquals(2, lines.size());
      assertEquals(List.of("text:Weekly Active"), parts(lines.get(0)));
      assertEquals(List.of("text:Base", "text:Text"), parts(lines.get(1)));
      assertEquals(0, lines.get(1).getRuns().get(0).getX());
      assertEquals(20 + 5, lines.get(1).getRuns().get(1).getX());
   }

   @Test
   void cuttingALabelNeverWidensAFlaggedJoin() {
      TitleCell cell = fillCell();
      run(cell, "Revenue ", F10);
      value(cell, "$4.82M", null, F10, 10);
      ((TextRun) cell.getRuns().get(1)).setSpaceBefore(true);
      ResolvedLine line = line(60);
      ResolvedRun value = line.getRuns().get(1);
      assertTrue(line.getWidth() <= 60, "width " + line.getWidth());
      assertEquals("Reven" + RichTitleLayout.ELLIPSIS, line.getRuns().get(0).getText());
      assertEquals("$4.82M", value.getText());
      assertEquals(10f, size(value));
      assertEquals(30, value.getX());
   }

   private void sweepMarks(String name) {
      for(int w = 20; w <= 400; w++) {
         ResolvedLine line = line(w);
         boolean marks = false;
         boolean cut = false;

         for(ResolvedRun r : line.getRuns()) {
            boolean mark = "badge".equals(r.getKind()) ||
               "symbol".equals(r.getKind()) && r.getShape() != SymbolShape.INFO;
            marks |= r.getKind() != null;
            assertFalse(mark && cut, name + " mark after a cut label at width " + w);
            cut |= r.getKind() == null && r.getText() != null &&
               r.getText().endsWith(RichTitleLayout.ELLIPSIS);
         }

         if(marks) {
            assertTrue(line.getWidth() <= w, name + " overflows at width " + w);
         }
      }
   }

   @Test
   void keptBadgesNeverOverflowOrFollowACutLabel() {
      TitleCell cell = fillCell();
      run(cell, "Revenue ", F10);
      badge(cell, "12.4%", F10);
      run(cell, " vs Q2", F10);
      sweepMarks("badge cell");
   }

   @Test
   void keptArrowsNeverOverflowOrFollowACutLabel() {
      TitleCell cell = fillCell();
      run(cell, "Sales ", F10);
      symbol(cell, SymbolShape.UP, F10);
      badge(cell, "OK", F10);
      run(cell, " vs Q2", F10);
      sweepMarks("arrow cell");
   }

   @Test
   void keptInfoSymbolsNeverOverflowOrFollowACutLabel() {
      TitleCell cell = fillCell();
      run(cell, "Revenue", F10);
      symbol(cell, SymbolShape.INFO, F10);
      symbol(cell, SymbolShape.UP, F10);
      run(cell, "3% net", F10);
      sweepMarks("info cell");
   }
}
