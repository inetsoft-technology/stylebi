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

import java.awt.Color;
import java.awt.Font;
import java.util.*;
import java.util.List;

/**
 * Builds a title with its content and lays it out: 12 px texts, values of 24 px that may shrink
 * to 12, and icons and trends of a fixed size.
 */
final class IconTrendTitle {
   static final String VALUE = "$41,200";
   static final String COMPACT = "$41.2K";
   static final int FILL = 0;
   private static final Font SMALL = new Font("Dialog", Font.PLAIN, 12);
   private static final Font LARGE = new Font("Dialog", Font.PLAIN, 24);

   /**
    * @param columns F for a Fill column and A for an Auto one.
    */
   IconTrendTitle(String columns) {
      for(char column : columns.toCharArray()) {
         title.getColumns().add(new TitleColumn(
            column == 'F' ? TitleColumn.Width.FILL : TitleColumn.Width.AUTO,
            TitleColumn.Align.START));
      }
   }

   IconTrendTitle cell(int row, int col) {
      return cell(row, col, 1, 1);
   }

   IconTrendTitle cell(int row, int col, int rowSpan, int colSpan) {
      while(title.getRows().size() < row + rowSpan) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      cell = new TitleCell(row, col);
      cell.setRowSpan(rowSpan);
      cell.setColSpan(colSpan);
      title.getCells().add(cell);
      return this;
   }

   IconTrendTitle text(String text) {
      return add(new TextRun(nextId(), text), new RunContent(text, SMALL, Color.BLACK));
   }

   IconTrendTitle largeText(String text) {
      return add(new TextRun(nextId(), text), new RunContent(text, LARGE, Color.BLACK));
   }

   IconTrendTitle value() {
      return add(new TextRun(nextId(), "=v"),
                 RunContent.value(VALUE, COMPACT, LARGE, Color.BLACK, 12));
   }

   /**
    * A value of 12 px, which can neither shrink nor go compact.
    */
   IconTrendTitle smallValue() {
      return add(new TextRun(nextId(), "=v"),
                 RunContent.value(VALUE, null, SMALL, Color.BLACK, 12));
   }

   /**
    * @param width the fixed width, or FILL with a least width of 40.
    */
   IconTrendTitle trend(int width) {
      return trend(width, 32);
   }

   IconTrendTitle trend(int width, int height) {
      TrendPoints points = new TrendPoints(List.of(1d, 2d, 3d), null);
      return add(new TrendRun(nextId(), TrendRun.Type.LINE), RunContent.trend(
         SMALL, Color.BLUE, new TrendSpec(points, TrendRun.Type.LINE, true, width,
                                          width > 0 ? width : TrendRun.FILL_MIN_WIDTH, height, 1)));
   }

   // 16 px, or a circle of 26 px
   IconTrendTitle icon(boolean circle) {
      return icon(circle, SMALL);
   }

   IconTrendTitle icon(boolean circle, Font font) {
      return add(new IconRun(nextId(), "mail"), RunContent.icon(font, Color.BLUE, IconGlyph.of(
         IconShape.MAIL, 16, circle, Color.BLUE, false)));
   }

   IconTrendTitle symbol() {
      return add(new SymbolRun(nextId(), SymbolShape.UP),
                 RunContent.symbol(SymbolShape.UP, SMALL, Color.BLACK));
   }

   IconTrendTitle badge() {
      return add(new BadgeRun(nextId(), "On track"),
                 RunContent.badge("On track", SMALL, Color.BLACK, Color.GREEN, null));
   }

   IconTrendTitle bar(int width) {
      return add(new ProgressRun(nextId(), "1", "2"), RunContent.progress(
         SMALL, Color.BLUE, new ProgressBar(width, width > 0 ? width : 40, 8, Color.GRAY, 0.5)));
   }

   /**
    * Starts a new line with the run added last.
    */
   IconTrendTitle onNewLine() {
      cell.getRuns().get(cell.getRuns().size() - 1).setBreakBefore(true);
      return this;
   }

   IconTrendTitle wrap() {
      cell.setMaxLines(2);
      return this;
   }

   IconTrendTitle hideWhenNarrow() {
      cell.setHideWhenNarrow(true);
      return this;
   }

   IconTrendTitle align(TitleColumn.Align align, TitleCell.VAlign valign) {
      cell.setAlign(align);
      cell.setVAlign(valign);
      return this;
   }

   /**
    * @return the title as if it had no trends.
    */
   IconTrendTitle withoutTrends() {
      IconTrendTitle copy = new IconTrendTitle(title, content);
      copy.content.values().removeIf(run -> run.getKind() == RunKind.TREND);
      return copy;
   }

   ResolvedRichTitle layout(int width) {
      return layout(width, 0, 0, false);
   }

   /**
    * @param lead the width kept clear beside the first row.
    */
   ResolvedRichTitle layout(int width, int lead, int inset, boolean wholeValues) {
      return RichTitleLayout.layout(title, content, width, new FakeTextMeasurer(), false, lead,
                                    lead > 0 ? 1 : 0, inset, wholeValues);
   }

   static List<ResolvedRun> runs(ResolvedRichTitle resolved, String kind) {
      return resolved.getCells().stream().flatMap(cell -> cell.getLines().stream())
         .flatMap(line -> line.getRuns().stream())
         .filter(run -> kind.equals(run.getKind())).toList();
   }

   static List<Integer> trends(ResolvedRichTitle resolved) {
      return runs(resolved, "trend").stream().map(ResolvedRun::getWidth).toList();
   }

   static ResolvedCell at(ResolvedRichTitle resolved, int row, int col) {
      return resolved.getCells().stream()
         .filter(cell -> cell.getRow() == row && cell.getCol() == col).findFirst().orElse(null);
   }

   /**
    * @return the texts of the cell, a line break as a space.
    */
   static String text(ResolvedRichTitle resolved, int row, int col) {
      ResolvedCell cell = at(resolved, row, col);
      StringJoiner lines = new StringJoiner(" ");

      if(cell != null) {
         for(ResolvedLine line : cell.getLines()) {
            StringBuilder text = new StringBuilder();
            line.getRuns().forEach(run -> text.append(run.getText()));
            lines.add(text);
         }
      }

      return lines.toString();
   }

   private IconTrendTitle(RichTitle title, Map<String, RunContent> content) {
      this.title.getColumns().addAll(title.getColumns());
      this.title.getRows().addAll(title.getRows());
      this.title.getCells().addAll(title.getCells());
      this.content.putAll(content);
   }

   private IconTrendTitle add(TitleRun run, RunContent runContent) {
      cell.getRuns().add(run);
      content.put(run.getId(), runContent);
      return this;
   }

   private String nextId() {
      return "r" + (content.size() + 1);
   }

   final RichTitle title = new RichTitle();
   final Map<String, RunContent> content = new HashMap<>();
   private TitleCell cell;
}
