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
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Turns resolved run text and fonts into cell, line and run geometry.
 */
public final class RichTitleLayout {
   public static final int COLUMN_GAP = 16;
   public static final int ROW_GAP = 4;
   public static final String ELLIPSIS = "\u2026";

   private RichTitleLayout() {
   }

   /**
    * @param content the run content by run id; a run without content is skipped.
    */
   public static ResolvedRichTitle layout(RichTitle rt, Map<String, RunContent> content,
                                          int width, TextMeasurer m)
   {
      int nc = rt.getColumns().size();
      int nr = rt.getRows().size();
      List<Item> items = new ArrayList<>();

      for(TitleCell cell : rt.getCells()) {
         if(!rt.isInGrid(cell)) {
            continue;
         }

         items.add(measure(cell, content, nr, nc, m));
      }

      items.sort((a, b) -> a.row != b.row ? Integer.compare(a.row, b.row) :
         Integer.compare(a.col, b.col));

      int[] auto = new int[nc];
      boolean[] visible = new boolean[nc];

      while(true) {
         int[] fillNeed = new int[nc];
         auto = new int[nc];

         for(Item item : items) {
            if(item.colSpan == 1) {
               if(rt.getColumns().get(item.col).getWidth() == TitleColumn.Width.FILL) {
                  fillNeed[item.col] = Math.max(fillNeed[item.col], item.contentW);
               }
               else {
                  auto[item.col] = Math.max(auto[item.col], item.contentW);
               }
            }
         }

         List<Item> spans = new ArrayList<>();

         for(Item item : items) {
            if(item.colSpan > 1 && item.contentW > 0) {
               spans.add(item);
            }
         }

         spans.sort((a, b) -> Integer.compare(a.colSpan, b.colSpan));

         for(Item item : spans) {
            int end = item.col + item.colSpan - 1;
            boolean fill = false;
            int have = 0;
            int shown = 0;

            for(int c = item.col; c <= end; c++) {
               fill |= rt.getColumns().get(c).getWidth() == TitleColumn.Width.FILL;

               if(auto[c] > 0) {
                  have += auto[c];
                  shown++;
               }
            }

            if(fill) {
               continue;
            }

            have += COLUMN_GAP * Math.max(0, shown - 1);

            if(item.contentW > have) {
               if(auto[end] == 0) {
                  int gap = shown > 0 ? COLUMN_GAP : 0;
                  auto[end] = Math.max(1, item.contentW - have - gap);
               }
               else {
                  auto[end] += item.contentW - have;
               }
            }
         }

         int count = 0;
         int need = 0;

         for(int c = 0; c < nc; c++) {
            visible[c] = rt.getColumns().get(c).getWidth() == TitleColumn.Width.FILL ||
               auto[c] > 0;
            need += auto[c] + fillNeed[c];

            if(visible[c]) {
               count++;
            }
         }

         need += COLUMN_GAP * Math.max(0, count - 1);
         Item drop = null;

         if(need > width) {
            for(Item item : items) {
               if(item.hide) {
                  drop = item;
               }
            }
         }

         if(drop == null) {
            break;
         }

         items.remove(drop);
      }

      int visibleCount = 0;
      int fillCount = 0;
      int autoSum = 0;
      int lastFill = -1;

      for(int c = 0; c < nc; c++) {
         if(visible[c]) {
            visibleCount++;
         }

         if(rt.getColumns().get(c).getWidth() == TitleColumn.Width.FILL) {
            fillCount++;
            lastFill = c;
         }
         else {
            autoSum += auto[c];
         }
      }

      int[] colW = new int[nc];
      int room = Math.max(0, width - autoSum - COLUMN_GAP * Math.max(0, visibleCount - 1));

      for(int c = 0; c < nc; c++) {
         if(rt.getColumns().get(c).getWidth() == TitleColumn.Width.FILL) {
            int each = room / fillCount;
            colW[c] = c == lastFill ? room - each * (fillCount - 1) : each;
         }
         else {
            colW[c] = auto[c];
         }
      }

      int[] colX = new int[nc];
      int x = 0;

      for(int c = 0; c < nc; c++) {
         colX[c] = x;

         if(visible[c]) {
            x += colW[c] + COLUMN_GAP;
         }
      }

      for(Item item : items) {
         int first = -1;
         int last = -1;

         for(int c = item.col; c < item.col + item.colSpan; c++) {
            if(visible[c]) {
               first = first < 0 ? c : first;
               last = c;
            }
         }

         if(first < 0) {
            first = item.col;
            last = item.col + item.colSpan - 1;
         }

         item.x = colX[first];
         item.width = colX[last] + colW[last] - colX[first];
         ellipsize(item, m);
      }

      int[] rowH = layoutRows(rt, items, nr);
      int[] rowY = new int[nr];
      int y = 0;

      for(int r = 0; r < nr; r++) {
         rowY[r] = y;

         if(rowH[r] > 0) {
            y += rowH[r] + ROW_GAP;
         }
      }

      List<ResolvedCell> cells = new ArrayList<>();

      for(Item item : items) {
         int last = item.row + item.rowSpan - 1;
         item.y = rowY[item.row];
         item.height = rowY[last] + rowH[last] - rowY[item.row];
         TitleColumn.Align align = rt.getColumns().get(item.col).getAlign();
         cells.add(resolve(item, align));
      }

      return new ResolvedRichTitle(width, colW, rowH, cells);
   }

   private static Item measure(TitleCell cell, Map<String, RunContent> content, int nr,
                               int nc, TextMeasurer m)
   {
      Item item = new Item();
      item.cell = cell;
      item.row = cell.getRow();
      item.col = cell.getCol();
      item.rowSpan = Math.max(1, Math.min(cell.getRowSpan(), nr - item.row));
      item.colSpan = Math.max(1, Math.min(cell.getColSpan(), nc - item.col));
      item.hide = cell.isHideWhenNarrow();
      CellBox box = cell.getBox();
      Insets p = box == null ? new Insets(0, 0, 0, 0) : box.getPadding();
      item.t = p.top;
      item.l = p.left;
      item.b = p.bottom;
      item.r = p.right;
      Line line = null;

      for(TitleRun run : cell.getRuns()) {
         RunContent rc = run.getId() == null ? null : content.get(run.getId());

         if(rc == null) {
            continue;
         }

         if(line == null || run.isBreakBefore() && !line.runs.isEmpty()) {
            line = new Line();
            item.lines.add(line);
         }

         Seg seg = new Seg();
         seg.text = rc.getText() == null ? "" : rc.getText();
         seg.font = rc.getFont();
         seg.color = rc.getColor();
         seg.width = (int) Math.ceil(m.width(seg.text, seg.font));
         seg.height = (int) Math.ceil(m.height(seg.font));
         seg.ascent = (int) Math.ceil(m.ascent(seg.font));
         line.runs.add(seg);
      }

      int maxW = 0;
      int sumH = 0;

      for(Line ln : item.lines) {
         ln.update();
         maxW = Math.max(maxW, ln.width);
         sumH += ln.height;
      }

      item.contentW = maxW + item.l + item.r;
      item.contentH = sumH + item.t + item.b;
      return item;
   }

   private static void ellipsize(Item item, TextMeasurer m) {
      int avail = item.width - item.l - item.r;

      for(Line line : item.lines) {
         if(line.width <= avail) {
            continue;
         }

         Seg seg = line.runs.get(line.runs.size() - 1);
         int room = avail - (line.width - seg.width);
         String text = "";
         int lo = 0;
         int hi = seg.text.length() - 1;

         // the longest prefix that fits with the ellipsis; width grows with the prefix
         while(lo <= hi) {
            int n = (lo + hi) >>> 1;
            String candidate = seg.text.substring(0, n).stripTrailing() + ELLIPSIS;

            if(Math.ceil(m.width(candidate, seg.font)) <= room) {
               text = candidate;
               lo = n + 1;
            }
            else {
               hi = n - 1;
            }
         }

         seg.text = text;
         seg.width = text.isEmpty() ? 0 : (int) Math.ceil(m.width(text, seg.font));
         line.update();
      }
   }

   private static int[] layoutRows(RichTitle rt, List<Item> items, int nr) {
      int[] base = new int[nr];

      for(Item item : items) {
         if(item.rowSpan == 1 && rt.getRows().get(item.row).getVAlign() ==
            TitleRow.VAlign.BASELINE)
         {
            base[item.row] = Math.max(base[item.row], item.baseline());
         }
      }

      int[] rowH = new int[nr];

      for(int r = 0; r < nr; r++) {
         rowH[r] = Math.max(0, rt.getRows().get(r).getHeight());
      }

      for(Item item : items) {
         if(item.rowSpan == 1) {
            if(rt.getRows().get(item.row).getVAlign() == TitleRow.VAlign.BASELINE) {
               item.shift = base[item.row] - item.baseline();
            }

            if(rt.getRows().get(item.row).getHeight() <= 0) {
               rowH[item.row] = Math.max(rowH[item.row], item.shift + item.contentH);
            }
         }
      }

      for(Item item : items) {
         if(item.rowSpan > 1) {
            int last = item.row + item.rowSpan - 1;

            if(rt.getRows().get(last).getHeight() > 0) {
               continue;
            }

            int have = 0;
            int shown = 0;

            for(int r = item.row; r <= last; r++) {
               if(rowH[r] > 0) {
                  have += rowH[r];
                  shown++;
               }
            }

            have += ROW_GAP * Math.max(0, shown - 1);
            int need = item.contentH + (rowH[last] == 0 && shown > 0 ? ROW_GAP : 0);

            if(need > have) {
               rowH[last] += need - have;
            }
         }
      }

      for(Item item : items) {
         TitleRow.VAlign v = rt.getRows().get(item.row).getVAlign();

         if(item.rowSpan == 1) {
            int cellH = rowH[item.row];

            if(v == TitleRow.VAlign.CENTER) {
               item.shift = (cellH - item.contentH) / 2;
            }
            else if(v == TitleRow.VAlign.END) {
               item.shift = cellH - item.contentH;
            }
         }
      }

      return rowH;
   }

   private static ResolvedCell resolve(Item item, TitleColumn.Align align) {
      ResolvedCell cell = new ResolvedCell(item.row, item.col, item.rowSpan, item.colSpan,
                                           item.x, item.y, item.width, item.height);
      CellBox box = item.cell.getBox();

      if(box != null) {
         cell.setBackgroundColor(box.getBackground() == null ? null :
                                    box.getBackground().getColor());
         cell.setRadius(box.getRadius());
      }

      int innerW = item.width - item.l - item.r;
      int top = item.t + item.shift;

      for(Line line : item.lines) {
         int lx = item.l;

         if(line.width <= innerW) {
            if(align == TitleColumn.Align.CENTER) {
               lx = item.l + (innerW - line.width) / 2;
            }
            else if(align == TitleColumn.Align.END) {
               lx = item.l + innerW - line.width;
            }
         }

         List<ResolvedRun> runs = new ArrayList<>();
         int rx = 0;

         for(Seg seg : line.runs) {
            runs.add(new ResolvedRun(seg.text, seg.font, seg.color, rx, line.ascent - seg.ascent,
                                     seg.width, seg.height, seg.ascent));
            rx += seg.width;
         }

         cell.getLines().add(new ResolvedLine(lx, top, line.width, line.height, line.ascent,
                                              runs));
         top += line.height;
      }

      if(box != null) {
         if(box.isFill() || cell.getLines().isEmpty()) {
            cell.setBox(0, 0, item.width, item.height);
         }
         else {
            int minX = Integer.MAX_VALUE;
            int minY = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxY = Integer.MIN_VALUE;

            for(ResolvedLine line : cell.getLines()) {
               minX = Math.min(minX, line.getX());
               minY = Math.min(minY, line.getTop());
               maxX = Math.max(maxX, line.getX() + line.getWidth());
               maxY = Math.max(maxY, line.getTop() + line.getHeight());
            }

            Insets p = box.getPadding();
            cell.setBox(minX - p.left, minY - p.top, maxX - minX + p.left + p.right,
                        maxY - minY + p.top + p.bottom);
         }
      }

      return cell;
   }

   private static final class Seg {
      String text;
      Font font;
      Color color;
      int width;
      int height;
      int ascent;
   }

   private static final class Line {
      void update() {
         width = 0;
         height = 0;
         ascent = 0;

         for(Seg seg : runs) {
            width += seg.width;
            height = Math.max(height, seg.height);
            ascent = Math.max(ascent, seg.ascent);
         }
      }

      final List<Seg> runs = new ArrayList<>();
      int width;
      int height;
      int ascent;
   }

   private static final class Item {
      int baseline() {
         return t + (lines.isEmpty() ? 0 : lines.get(0).ascent);
      }

      TitleCell cell;
      int row;
      int col;
      int rowSpan;
      int colSpan;
      boolean hide;
      int t;
      int l;
      int b;
      int r;
      final List<Line> lines = new ArrayList<>();
      int contentW;
      int contentH;
      int shift;
      int x;
      int y;
      int width;
      int height;
   }
}
