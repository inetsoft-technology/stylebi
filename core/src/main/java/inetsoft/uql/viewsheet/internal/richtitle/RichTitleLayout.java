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
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns resolved run content into cell, line and run geometry.
 */
public final class RichTitleLayout {
   public static final int COLUMN_GAP = 16;
   public static final int ROW_GAP = 4;
   public static final String ELLIPSIS = "\u2026";

   private static final Pattern SPACES = Pattern.compile("\\s+");

   private RichTitleLayout() {
   }

   /**
    * Lays out in the light look.
    */
   public static ResolvedRichTitle layout(RichTitle rt, Map<String, RunContent> content,
                                          int width, TextMeasurer m)
   {
      return layout(rt, content, width, m, false);
   }

   /**
    * @param content the run content by run id; a run without content is skipped.
    * @param dark true to take a box background tone's dark fill.
    */
   public static ResolvedRichTitle layout(RichTitle rt, Map<String, RunContent> content,
                                          int width, TextMeasurer m, boolean dark)
   {
      return layout(rt, content, width, m, dark, 0, 0);
   }

   /**
    * @param content the run content by run id; a run without content is skipped.
    * @param dark true to take a box background tone's dark fill.
    * @param lead the width kept clear at the right end of every row that starts above the
    *             reach, 0 for none. Those rows lay out and fit in the width less the lead; the
    *             rows below keep it all.
    * @param reach how far below the content's top the lead reaches.
    */
   public static ResolvedRichTitle layout(RichTitle rt, Map<String, RunContent> content,
                                          int width, TextMeasurer m, boolean dark, int lead,
                                          int reach)
   {
      return layout(rt, content, width, m, dark, lead, reach, 0, false);
   }

   /**
    * Lays out. A trend is drawn only where everything else comes out as it does without it, so it
    * goes before anything is cut for it.
    * @param inset how far past the width the lane still shows.
    * @param wholeValues true to never show part of a value in a Fill cell either, as in an Auto
    *                    cell that is cut.
    */
   static ResolvedRichTitle layout(RichTitle rt, Map<String, RunContent> content, int width,
                                   TextMeasurer m, boolean dark, int lead, int reach, int inset,
                                   boolean wholeValues)
   {
      List<TrendSlot> trends = trends(rt, content);
      Set<String> held = new HashSet<>();
      trends.forEach(trend -> held.add(trend.id()));
      Laid bare = fitted(rt, content, width, m, dark, lead, reach, inset, wholeValues, held);
      Laid laid = bare;
      List<TitleCell> refused = new ArrayList<>();
      int drawn = 0;

      for(TrendSlot trend : trends) {
         // never the room that something else in its rows gave up
         if(refused.stream().noneMatch(trend::sharesRow) &&
            bare.cut().stream().noneMatch(trend::sharesRow))
         {
            held.remove(trend.id());
            Laid with =
               fitted(rt, content, width, m, dark, lead, reach, inset, wholeValues, held);

            if(with.rest().equals(bare.rest()) && with.trends() == drawn + 1) {
               laid = with;
               drawn++;
               continue;
            }

            held.add(trend.id());
         }

         refused.add(trend.cell());
      }

      laid.title().setTrendRefused(!refused.isEmpty());
      return laid.title();
   }

   // the trends that have something to draw, in reading order
   private static List<TrendSlot> trends(RichTitle rt, Map<String, RunContent> content) {
      List<TrendSlot> trends = new ArrayList<>();

      for(TitleCell cell : rt.getCells()) {
         for(TitleRun run : cell.getRuns()) {
            RunContent rc = run.getId() == null ? null : content.get(run.getId());

            if(rc != null && rc.getKind() == RunKind.TREND && rt.isInGrid(cell)) {
               trends.add(new TrendSlot(run.getId(), cell));
            }
         }
      }

      trends.sort(Comparator.<TrendSlot>comparingInt(trend -> trend.cell().getRow())
                     .thenComparingInt(trend -> trend.cell().getCol()));
      return trends;
   }

   /**
    * Lays out whole; if a line reaches past the width and the inset, or past the lead, lays out
    * once more with every cell ended at the width, or at the lead beside it.
    * @param held the trends that keep their line's height and nothing else.
    */
   private static Laid fitted(RichTitle rt, Map<String, RunContent> content, int width,
                              TextMeasurer m, boolean dark, int lead, int reach, int inset,
                              boolean wholeValues, Set<String> held)
   {
      boolean[] leadRows = new boolean[rt.getRows().size()];
      Laid whole = arrange(rt, content, width, m, dark, lead, reach, leadRows, false,
                           wholeValues, held);

      if(!overruns(whole.title(), width + inset, width - lead, leadRows)) {
         return whole;
      }

      return arrange(rt, content, width, m, dark, lead, reach, new boolean[leadRows.length],
                     true, wholeValues, held);
   }

   // true if a line reaches past the end of its row
   private static boolean overruns(ResolvedRichTitle resolved, int end, int leadEnd,
                                   boolean[] leadRows)
   {
      for(ResolvedCell cell : resolved.getCells()) {
         int rowEnd = leadRows[cell.getRow()] ? leadEnd : end;

         for(ResolvedLine line : cell.getLines()) {
            if(!line.getRuns().isEmpty() &&
               cell.getX() + line.getX() + line.getWidth() > rowEnd)
            {
               return true;
            }
         }
      }

      return false;
   }

   /**
    * @param leadRows all false; set for the rows beside the lead.
    * @param cut true to end each cell at the width, or at the lead beside it.
    * @param held the trends that keep their line's height and nothing else.
    */
   private static Laid arrange(RichTitle rt, Map<String, RunContent> content, int width,
                               TextMeasurer m, boolean dark, int lead, int reach,
                               boolean[] leadRows, boolean cut, boolean wholeValues,
                               Set<String> held)
   {
      Pass pass = pass(rt, content, width, m, lead, leadRows, cut, wholeValues, held);

      // one row at a time from the top, since a row starts lower as the rows above it grow
      for(int r = lead > 0 ? pass.nextLeadRow(leadRows, reach) : -1; r >= 0;
          r = pass.nextLeadRow(leadRows, reach))
      {
         leadRows[r] = true;
         pass = pass(rt, content, width, m, lead, leadRows, cut, wholeValues, held);
      }

      List<ResolvedCell> cells = new ArrayList<>();
      boolean leads = false;

      for(Item item : pass.items) {
         TitleColumn.Align align = item.cell.getAlign() != null ? item.cell.getAlign() :
            rt.getColumns().get(item.col).getAlign();
         cells.add(resolve(item, align, dark, content));
         leads |= leadRows[item.row];
      }

      ResolvedRichTitle resolved = new ResolvedRichTitle(width, pass.colW, pass.rowH, cells);
      resolved.setShortened(pass.shortened);
      resolved.setLead(leads ? lead : 0);
      return new Laid(resolved, rest(pass.items), pass.cut, trendCount(pass.items));
   }

   /**
    * Lays out the cells once, the rows flagged in leadRows beside the lead.
    */
   private static Pass pass(RichTitle rt, Map<String, RunContent> content, int width,
                            TextMeasurer m, int lead, boolean[] leadRows, boolean cut,
                            boolean wholeValues, Set<String> held)
   {
      int nc = rt.getColumns().size();
      int nr = rt.getRows().size();
      List<Item> items = new ArrayList<>();

      for(TitleCell cell : rt.getCells()) {
         if(!rt.isInGrid(cell)) {
            continue;
         }

         Item item = measure(cell, content, nr, nc, m, held);

         // a cell with nothing to show draws nothing, its box included
         if(!item.lines.isEmpty()) {
            item.whole = shown(item, Integer.MAX_VALUE);
            items.add(item);
         }
      }

      // the cells that lose some of their content
      List<TitleCell> lost = new ArrayList<>();
      items.sort((a, b) -> a.row != b.row ? Integer.compare(a.row, b.row) :
         Integer.compare(a.col, b.col));

      int[] auto;
      boolean shortened = false;

      // each key counts for its stand-in width in every decision that can change the height
      while(true) {
         int[] fillNeed = new int[nc];
         // each lead row's own fill content, which must fit beside the lead
         int[][] fillNeedLead = new int[nr][nc];

         for(Item item : items) {
            if(item.colSpan == 1 &&
               rt.getColumns().get(item.col).getWidth() == TitleColumn.Width.FILL)
            {
               fillNeed[item.col] = Math.max(fillNeed[item.col], item.contentW);

               if(leadRows[item.row]) {
                  int[] row = fillNeedLead[item.row];
                  row[item.col] = Math.max(row[item.col], item.contentW);
               }
            }
         }

         auto = autoWidths(rt, items, nc);
         int count = 0;
         int need = 0;

         for(int c = 0; c < nc; c++) {
            need += auto[c] + fillNeed[c];

            if(rt.getColumns().get(c).getWidth() == TitleColumn.Width.FILL || auto[c] > 0) {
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

         // a lead row hides its own marked cells to fit beside the lead
         if(drop == null && lead > 0) {
            for(Item item : items) {
               if(item.hide && leadRows[item.row] &&
                  rowNeed(auto, fillNeedLead[item.row], count) > width - lead)
               {
                  drop = item;
               }
            }
         }

         if(drop == null) {
            break;
         }

         items.remove(drop);
         lost.add(drop.cell);
         shortened = true;
      }

      Grid grid = grid(rt, auto, width, lead);

      // before any cell wraps; wrapping never moves a baseline down
      for(Item item : items) {
         item.firstBase = item.baseline();
      }

      for(Item item : items) {
         place(item, grid, width, lead, leadRows, cut);

         // a legend-only wrapping cell takes its two lines from its keys, not the text wrap
         if(item.keyWrap) {
            fitKeyLines(rt, items, item, m);
            continue;
         }

         int avail = item.width - item.l - item.r;
         List<Line> unwrapped = wrap(rt, items, item, avail, m);

         // a wrapped line fitting would empty: the row never grows by a blank line
         if(unwrapped != null && empties(item.lines, unwrapped, avail, m)) {
            item.lines.clear();
            item.lines.addAll(unwrapped);
            shortened = true;
         }
      }

      if(widenKeys(items)) {
         grid = fitKeys(rt, items, width, lead, leadRows);

         for(Item item : items) {
            place(item, grid, width, lead, leadRows, cut);
         }
      }

      for(Item item : items) {
         item.room = room(item, width, lead, leadRows);
         shortened |= fitLines(item, inFill(rt, item) ? wholeValues : cut, m);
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

      for(Item item : items) {
         int last = item.row + item.rowSpan - 1;
         item.y = rowY[item.row];
         item.height = rowY[last] + rowH[last] - rowY[item.row];

         if(ownV(item)) {
            int h = 0;

            // down to the last spanned row that shows
            for(int r = item.row; r <= last; r++) {
               if(rowH[r] > 0) {
                  h = rowY[r] + rowH[r] - rowY[item.row];
               }
            }

            TitleCell.VAlign v = item.cell.getVAlign();
            item.shift = v == TitleCell.VAlign.CENTER ? (h - item.contentH) / 2 :
               v == TitleCell.VAlign.END ? h - item.contentH : 0;
            item.spare = h - item.contentH;
         }
      }

      for(Item item : items) {
         if(!item.whole.equals(shown(item))) {
            lost.add(item.cell);
         }
      }

      return new Pass(items, grid.colW, rowH, rowY, shortened, lost);
   }

   /**
    * @param cut true for a cell that never shows part of a value.
    * @return true if the cell no longer shows all of its text.
    */
   private static boolean fitLines(Item item, boolean cut, TextMeasurer m) {
      int avail = item.width - item.l - item.r;
      int sumH = 0;
      boolean shortened = false;
      boolean shows = false;

      for(Line line : item.lines) {
         shortened |= cut ? RichTitleFit.fitCut(line, avail, m) :
            RichTitleFit.fit(line, avail, m);
         shortened |= cutKeys(line, item.room);
         RichTitleFit.placeBars(line, Math.min(avail, item.room));
         sumH += line.height;
         shows |= !line.runs.isEmpty();
      }

      item.contentH = sumH + item.t + item.b;

      // no strip of a box whose content is gone
      if(cut && (avail <= 0 || !shows)) {
         item.width = 0;
      }

      return shortened;
   }

   // true when the cell places itself in its rows, apart from the row's alignment
   private static boolean ownV(Item item) {
      return item.cell.getVAlign() != null;
   }

   // each auto column's widest cell, widened for the spans that end in it
   private static int[] autoWidths(RichTitle rt, List<Item> items, int nc) {
      int[] auto = new int[nc];

      for(Item item : items) {
         if(item.colSpan == 1 &&
            rt.getColumns().get(item.col).getWidth() != TitleColumn.Width.FILL)
         {
            auto[item.col] = Math.max(auto[item.col], item.contentW);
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

      return auto;
   }

   private static Grid grid(RichTitle rt, int[] auto, int width, int lead) {
      int nc = auto.length;
      boolean[] visible = new boolean[nc];
      int visibleCount = 0;
      int fillCount = 0;
      int autoSum = 0;
      int lastFill = -1;

      for(int c = 0; c < nc; c++) {
         boolean fill = rt.getColumns().get(c).getWidth() == TitleColumn.Width.FILL;
         visible[c] = fill || auto[c] > 0;

         if(visible[c]) {
            visibleCount++;
         }

         if(fill) {
            fillCount++;
            lastFill = c;
         }
         else {
            autoSum += auto[c];
         }
      }

      int gaps = COLUMN_GAP * Math.max(0, visibleCount - 1);
      int[] colW = columnWidths(rt, auto, Math.max(0, width - autoSum - gaps), fillCount,
                                lastFill);
      int[] colX = columnStarts(colW, visible);
      // a lead row's columns end short of the lead
      int[] leadW = lead > 0 ? leadWidths(rt, colW, lead) : colW;
      int[] leadX = lead > 0 ? columnStarts(leadW, visible) : colX;
      return new Grid(visible, colW, colX, leadW, leadX);
   }

   // the cell over its visible columns
   private static void place(Item item, Grid grid, boolean[] leadRows) {
      int[] cw = leadRows[item.row] ? grid.leadW : grid.colW;
      int[] cx = leadRows[item.row] ? grid.leadX : grid.colX;
      int first = -1;
      int last = -1;

      for(int c = item.col; c < item.col + item.colSpan; c++) {
         if(grid.visible[c]) {
            first = first < 0 ? c : first;
            last = c;
         }
      }

      if(first < 0) {
         first = item.col;
         last = item.col + item.colSpan - 1;
      }

      item.x = cx[first];
      item.width = cx[last] + cw[last] - cx[first];
   }

   // cut: the cell also ends at the lane's end, or at the lead beside it
   private static void place(Item item, Grid grid, int width, int lead, boolean[] leadRows,
                             boolean cut)
   {
      place(item, grid, leadRows);

      if(cut) {
         int end = leadRows[item.row] ? width - lead : width;
         item.width = Math.max(0, Math.min(item.width, end - item.x));
      }
   }

   // true if fitting would empty a line the wrap made
   private static boolean empties(List<Line> lines, List<Line> unwrapped, int avail,
                                  TextMeasurer m)
   {
      for(Line line : lines) {
         if(!unwrapped.contains(line)) {
            Line copy = line.copy();
            RichTitleFit.fit(copy, avail, m);

            if(copy.runs.isEmpty()) {
               return true;
            }
         }
      }

      return false;
   }

   // each key takes its natural width; true if any did
   private static boolean widenKeys(List<Item> items) {
      boolean keyed = false;

      for(Item item : items) {
         boolean own = false;

         for(Line line : item.lines) {
            boolean keys = false;

            for(Seg seg : line.runs) {
               if(seg.key != null) {
                  seg.width = seg.key.width();
                  keys = true;
               }
            }

            if(keys) {
               line.update();
               own = true;
            }
         }

         if(own) {
            item.contentW = contentWidth(item);
            keyed = true;
         }
      }

      return keyed;
   }

   // keys give way, top row first, until every line fits
   private static Grid fitKeys(RichTitle rt, List<Item> items, int width, int lead,
                               boolean[] leadRows)
   {
      int nc = rt.getColumns().size();
      Grid grid = grid(rt, autoWidths(rt, items, nc), width, lead);
      place(items, grid, leadRows);
      int over = overflow(items, width, lead, leadRows);

      for(KeySlot slot : keySlots(items, rt.getRows().size())) {
         while(over > 0) {
            KeyLayout was = slot.seg.key;
            KeyLayout less = was.narrower();

            if(less == null) {
               break;
            }

            slot.set(less);
            Grid next = grid(rt, autoWidths(rt, items, nc), width, lead);
            place(items, next, leadRows);
            int now = overflow(items, width, lead, leadRows);

            if(now >= over) {
               slot.set(was);
               place(items, grid, leadRows);
               break;
            }

            grid = next;
            over = now;
         }

         if(over == 0) {
            break;
         }
      }

      return grid;
   }

   private static void place(List<Item> items, Grid grid, boolean[] leadRows) {
      for(Item item : items) {
         place(item, grid, leadRows);
      }
   }

   // the keys row by row from the top, in a row the one nearest its end first; a cell counts
   // in its first row
   private static List<KeySlot> keySlots(List<Item> items, int nr) {
      List<KeySlot> slots = new ArrayList<>();

      for(int r = 0; r < nr; r++) {
         List<Item> row = new ArrayList<>();

         for(Item item : items) {
            if(item.row == r) {
               row.add(item);
            }
         }

         row.sort(Comparator.<Item>comparingInt(item -> item.col + item.colSpan)
                     .thenComparingInt(item -> item.col).reversed());

         for(Item item : row) {
            for(int i = item.lines.size() - 1; i >= 0; i--) {
               Line line = item.lines.get(i);

               for(int j = line.runs.size() - 1; j >= 0; j--) {
                  if(line.runs.get(j).key != null) {
                     slots.add(new KeySlot(item, line, line.runs.get(j)));
                  }
               }
            }
         }
      }

      return slots;
   }

   // how far the lines reach past their rooms, in all
   private static int overflow(List<Item> items, int width, int lead, boolean[] leadRows) {
      int over = 0;

      for(Item item : items) {
         int room = room(item, width, lead, leadRows);

         for(Line line : item.lines) {
            over += Math.max(0, line.width - room);
         }
      }

      return over;
   }

   // the cell's inner width short of the lane's end, or of the lead in a lead row
   private static int room(Item item, int width, int lead, boolean[] leadRows) {
      int end = leadRows[item.row] ? width - lead : width;
      return Math.min(item.x + item.width, end) - item.x - item.l - item.r;
   }

   // a key at its floor cuts its first label to the room its line leaves; true if one did
   private static boolean cutKeys(Line line, int room) {
      boolean cut = false;

      for(int i = line.runs.size() - 1; i >= 0 && line.width > room; i--) {
         Seg seg = line.runs.get(i);

         if(seg.key != null) {
            int was = seg.width;
            seg.key.cut(room - (line.width - seg.width));
            seg.width = seg.key.width();
            line.update();
            cut |= seg.width < was;
         }
      }

      return cut;
   }

   private static int contentWidth(Item item) {
      int maxW = 0;

      for(Line line : item.lines) {
         maxW = Math.max(maxW, line.width);
      }

      return maxW + item.l + item.r;
   }

   // a lead row's need: the shared auto widths, its own fill content and the gaps
   private static int rowNeed(int[] auto, int[] fillNeed, int visibleCount) {
      int need = COLUMN_GAP * Math.max(0, visibleCount - 1);

      for(int c = 0; c < auto.length; c++) {
         need += auto[c] + fillNeed[c];
      }

      return need;
   }

   // the fill columns give up the lead, the last first; the auto columns keep their widths
   private static int[] leadWidths(RichTitle rt, int[] colW, int lead) {
      int[] leadW = colW.clone();
      int left = lead;

      for(int c = leadW.length - 1; c >= 0 && left > 0; c--) {
         if(rt.getColumns().get(c).getWidth() == TitleColumn.Width.FILL) {
            int give = Math.min(leadW[c], left);
            leadW[c] -= give;
            left -= give;
         }
      }

      return leadW;
   }

   // the fill columns share the room; an auto column keeps its width
   private static int[] columnWidths(RichTitle rt, int[] auto, int room, int fillCount,
                                     int lastFill)
   {
      int nc = auto.length;
      int[] colW = new int[nc];

      for(int c = 0; c < nc; c++) {
         if(rt.getColumns().get(c).getWidth() == TitleColumn.Width.FILL) {
            int each = room / fillCount;
            colW[c] = c == lastFill ? room - each * (fillCount - 1) : each;
         }
         else {
            colW[c] = auto[c];
         }
      }

      return colW;
   }

   private static int[] columnStarts(int[] colW, boolean[] visible) {
      int[] colX = new int[colW.length];
      int x = 0;

      for(int c = 0; c < colW.length; c++) {
         colX[c] = x;

         if(visible[c]) {
            x += colW[c] + COLUMN_GAP;
         }
      }

      return colX;
   }

   private static Item measure(TitleCell cell, Map<String, RunContent> content, int nr,
                               int nc, TextMeasurer m, Set<String> held)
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
      item.keyWrap = keyWrap(cell);
      Line line = null;
      boolean pendingBreak = false;

      for(TitleRun run : cell.getRuns()) {
         RunContent rc = run.getId() == null ? null : content.get(run.getId());
         pendingBreak |= run.isBreakBefore();

         if(rc == null || !hasContent(rc)) {
            continue;
         }

         if(line == null || pendingBreak) {
            line = new Line();
            item.lines.add(line);
         }

         pendingBreak = false;
         Seg seg = new Seg();
         seg.kind = rc.getKind();
         seg.text = rc.getText() == null ? "" : rc.getText();
         seg.font = rc.getFont();
         seg.color = rc.getColor();
         seg.valueRun = rc.isValueRun();
         seg.spaceBefore = RichTitleText.isPlainText(run) && ((TextRun) run).isSpaceBefore();
         seg.fullText = seg.text;
         seg.compact = rc.getCompactText();
         seg.shortTexts = rc.getShortTexts();
         seg.floor = rc.getFloor();
         seg.ownFont = seg.font;
         seg.tooltip = rc.getTooltip();
         seg.label = rc.getLabel();
         seg.measureText(m);

         if(seg.kind == RunKind.SYMBOL) {
            symbol(seg, rc, m);
         }
         else if(seg.kind == RunKind.BADGE) {
            badge(seg, rc, m);
         }
         else if(seg.kind == RunKind.KEY) {
            key(seg, rc, m, item.keyWrap ? 2 : 1);
         }
         else if(seg.kind == RunKind.PROGRESS) {
            progress(seg, rc, m);
         }
         else if(seg.kind == RunKind.ICON) {
            icon(seg, rc, m);
         }
         else if(seg.kind == RunKind.TREND) {
            trend(seg, rc, m);
            seg.held = held.contains(run.getId());
         }

         line.runs.add(seg);
      }

      int maxW = 0;
      int sumH = 0;

      for(Line ln : item.lines) {
         ln.update();
         ln.hold();
         maxW = Math.max(maxW, ln.width);
         sumH += ln.height;
      }

      // nothing but held trends
      if(item.lines.stream().allMatch(ln -> ln.runs.isEmpty())) {
         item.lines.clear();
      }

      item.contentW = maxW + item.l + item.r;
      item.contentH = sumH + item.t + item.b;
      return item;
   }

   // empty text and a badge with neither text nor symbol show nothing
   private static boolean hasContent(RunContent rc) {
      boolean empty = rc.getText() == null || rc.getText().isEmpty();

      if(rc.getKind() == RunKind.TEXT) {
         return !empty;
      }

      if(rc.getKind() == RunKind.BADGE) {
         return !empty || rc.getShape() != null;
      }

      return true;
   }

   // the symbol's box wide, a line of its font tall
   private static void symbol(Seg seg, RunContent rc, TextMeasurer m) {
      seg.metrics = new Metrics(seg.font, m);
      seg.shape = rc.getShape();
      seg.width = seg.metrics.size;
      seg.setOff = seg.metrics.symbolSetOff;
   }

   // a key counts for its stand-in width until its room is known
   private static void key(Seg seg, RunContent rc, TextMeasurer m, int lines) {
      seg.metrics = new Metrics(seg.font, m);
      seg.key = KeyLayout.of(rc, m, lines);
      seg.keyContent = rc;
      seg.width = seg.key.standIn();
      seg.setOff = seg.metrics.badgeSetOff;

      // as tall as its lines; the ascent stays line one's
      if(lines == 2) {
         seg.height = 2 * seg.key.lineHeight();
      }
   }

   // a bar counts for its fixed width, or its least width until its line is fitted; at least
   // a line of its font tall
   private static void progress(Seg seg, RunContent rc, TextMeasurer m) {
      seg.metrics = new Metrics(seg.font, m);
      seg.bar = rc.getProgress();
      seg.width = seg.bar.fixedWidth() > 0 ? seg.bar.fixedWidth() : seg.bar.minWidth();
      seg.height = Math.max(seg.height, seg.bar.height());
      seg.setOff = seg.metrics.badgeSetOff;
   }

   // the icon's box, centred halfway up the capitals
   private static void icon(Seg seg, RunContent rc, TextMeasurer m) {
      seg.icon = rc.getIcon();
      seg.width = seg.icon.box();
      seg.height = seg.icon.box();
      seg.ascent = Math.round((m.capHeight(seg.font) + seg.icon.box()) / 2);
      seg.setOff = Math.round(0.5f * seg.font.getSize2D());
   }

   // the trend's box, standing on the baseline; it counts for its fixed width, or its least
   // width until its line is fitted
   private static void trend(Seg seg, RunContent rc, TextMeasurer m) {
      seg.trend = rc.getTrend();
      seg.width = seg.trend.fixedWidth() > 0 ? seg.trend.fixedWidth() : seg.trend.minWidth();
      seg.height = seg.trend.height();
      seg.ascent = seg.trend.height();
      seg.setOff = new Metrics(seg.font, m).badgeSetOff;
   }

   // a wrapping cell whose saved runs are all keys
   private static boolean keyWrap(TitleCell cell) {
      if(cell.getMaxLines() < 2 || cell.getRuns().isEmpty()) {
         return false;
      }

      for(TitleRun run : cell.getRuns()) {
         if(!(run instanceof KeyRun)) {
            return false;
         }
      }

      return true;
   }

   // a fixed row too short for the keys' two lines keeps them on one
   private static void fitKeyLines(RichTitle rt, List<Item> items, Item item, TextMeasurer m) {
      int sumH = 0;

      for(Line line : item.lines) {
         sumH += line.height;
      }

      int shift = baselineShift(rt, items, item, item.lines.get(0));

      if(shift + item.t + item.b + sumH <= holds(rt, item)) {
         return;
      }

      sumH = 0;

      for(Line line : item.lines) {
         for(Seg seg : line.runs) {
            if(seg.key != null) {
               seg.key = KeyLayout.of(seg.keyContent, m, 1);
               seg.width = seg.key.standIn();
               seg.height = seg.key.lineHeight();
            }
         }

         line.update();
         sumH += line.height;
      }

      item.contentW = contentWidth(item);
      item.contentH = sumH + item.t + item.b;
   }

   // the pill around the measured text and any leading symbol
   private static void badge(Seg seg, RunContent rc, TextMeasurer m) {
      Metrics mt = new Metrics(seg.font, m);
      int tw = seg.width;
      int th = seg.height;
      int ta = seg.ascent;
      seg.metrics = mt;
      seg.shape = rc.getShape();
      seg.fill = rc.getFill();
      seg.textHeight = th;
      seg.textAscent = ta;
      seg.textX = mt.padH + (seg.shape == null ? 0 : mt.size + mt.symbolGap);
      seg.width = seg.textX + tw + mt.padH;
      seg.height = th + 2 * mt.padV;
      seg.ascent = mt.padV + ta;
      seg.setOff = mt.badgeSetOff;
   }

   /**
    * A wrapping cell in a fill column breaks each too-wide line in two, if its rows hold them.
    * @return the unwrapped lines if the cell wrapped, else null.
    */
   private static List<Line> wrap(RichTitle rt, List<Item> items, Item item, int avail,
                                  TextMeasurer m)
   {
      if(item.cell.getMaxLines() < 2 || !inFill(rt, item)) {
         return null;
      }

      List<Line> lines = new ArrayList<>();
      int sumH = 0;

      for(Line line : item.lines) {
         for(Line part : RichTitleFit.wrap(line, avail, m)) {
            lines.add(part);
            sumH += part.height;
         }
      }

      if(lines.size() == item.lines.size()) {
         return null;
      }

      int shift = baselineShift(rt, items, item, lines.get(0));

      // a fixed row never grows: too short, the cell keeps its lines
      if(shift + item.t + item.b + sumH > holds(rt, item)) {
         return null;
      }

      List<Line> unwrapped = new ArrayList<>(item.lines);
      item.lines.clear();
      item.lines.addAll(lines);
      return unwrapped;
   }

   // how far a baseline row pushes the cell down to the row's baseline, given its first line
   private static int baselineShift(RichTitle rt, List<Item> items, Item item, Line first) {
      if(item.rowSpan != 1 || ownV(item) ||
         rt.getRows().get(item.row).getVAlign() != TitleRow.VAlign.BASELINE)
      {
         return 0;
      }

      int base = item.t + first.ascent;
      int rowBase = base;

      // the other cells before they wrap: never above the row's real baseline
      for(Item other : items) {
         if(other != item && other.row == item.row && other.rowSpan == 1 && !ownV(other)) {
            rowBase = Math.max(rowBase, other.firstBase);
         }
      }

      return rowBase - base;
   }

   private static boolean inFill(RichTitle rt, Item item) {
      for(int c = item.col; c < item.col + item.colSpan; c++) {
         if(rt.getColumns().get(c).getWidth() == TitleColumn.Width.FILL) {
            return true;
         }
      }

      return false;
   }

   // the content height the cell's rows hold; unlimited when the last row is auto
   private static int holds(RichTitle rt, Item item) {
      int last = item.row + item.rowSpan - 1;

      if(rt.getRows().get(last).getHeight() <= 0) {
         return Integer.MAX_VALUE;
      }

      int sum = 0;
      int shown = 0;

      for(int r = item.row; r <= last; r++) {
         int h = rt.getRows().get(r).getHeight();

         if(h > 0) {
            sum += h;
            shown++;
         }
      }

      return sum + ROW_GAP * (shown - 1);
   }

   private static int[] layoutRows(RichTitle rt, List<Item> items, int nr) {
      int[] base = new int[nr];

      for(Item item : items) {
         if(item.rowSpan == 1 && !ownV(item) && rt.getRows().get(item.row).getVAlign() ==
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
            if(!ownV(item) &&
               rt.getRows().get(item.row).getVAlign() == TitleRow.VAlign.BASELINE)
            {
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

         if(item.rowSpan == 1 && !ownV(item)) {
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

   // what the fitted cells show apart from their trends
   private static String rest(List<Item> items) {
      StringBuilder all = new StringBuilder();

      for(Item item : items) {
         String shown = shown(item);

         if(!shown.isEmpty()) {
            all.append(item.row).append(',').append(item.col).append(shown).append('\n');
         }
      }

      return all.toString();
   }

   private static String shown(Item item) {
      return shown(item, Math.max(0, item.width - item.l - item.r));
   }

   // a cell's content apart from its trends, and how far it reaches past the room; where a text
   // breaks doesn't count. A kind of run left out here could lose content to a trend.
   private static String shown(Item item, int avail) {
      StringBuilder cell = new StringBuilder();
      float size = 0;

      for(Line line : item.lines) {
         for(Seg seg : line.runs) {
            if(seg.trend != null) {
               continue;
            }

            if(seg.kind != RunKind.TEXT || size != seg.font.getSize2D()) {
               size = seg.kind == RunKind.TEXT ? seg.font.getSize2D() : 0;
               cell.append('\n').append(seg.kind).append(size);
            }

            cell.append(SPACES.matcher(seg.text).replaceAll(""));

            // a bar may grow less beside a trend, but not under its least width
            if(seg.bar != null) {
               cell.append(Math.min(seg.width, seg.bar.minWidth()));
            }
            else if(seg.key != null) {
               cell.append(seg.key.width());
            }
         }

         if(!line.runs.isEmpty() && line.width > avail) {
            cell.append('\n').append(line.width - avail);
         }
      }

      return cell.toString();
   }

   private static int trendCount(List<Item> items) {
      return (int) items.stream().flatMap(item -> item.lines.stream())
         .flatMap(line -> line.runs.stream()).filter(seg -> seg.trend != null).count();
   }

   private static ResolvedCell resolve(Item item, TitleColumn.Align align, boolean dark,
                                       Map<String, RunContent> content)
   {
      ResolvedCell cell = new ResolvedCell(item.row, item.col, item.rowSpan, item.colSpan,
                                           item.x, item.y, item.width, item.height);
      CellBox box = item.cell.getBox();

      if(box != null) {
         RunContent matched = content.get(CellBox.contentKey(item.cell));

         if(matched != null && matched.getFill() != null) {
            cell.setBackgroundColor(matched.getFill());
         }
         else {
            cell.setBackgroundColor(box.getBackground() == null ? null :
                                       box.getBackground().resolve(RunColor.Role.FILL, dark));
         }

         cell.setRadius(box.getRadius());
      }

      int innerW = item.width - item.l - item.r;
      int top = item.t + item.shift;

      for(Line line : item.lines) {
         int lx = item.l;
         // a two-line key aligns inside the room it was fitted to, short of the lane's end
         int alignW = twoLineKey(line) ? Math.min(innerW, item.room) : innerW;

         if(line.width <= alignW) {
            if(align == TitleColumn.Align.CENTER) {
               lx = item.l + (alignW - line.width) / 2;
            }
            else if(align == TitleColumn.Align.END) {
               lx = item.l + alignW - line.width;
            }
         }

         List<ResolvedRun> runs = new ArrayList<>();
         int settle = settle(item, line);
         int rx = 0;

         for(Seg seg : line.runs) {
            rx += seg.gap;
            runs.add(seg.resolve(rx, line.ascent, align, settle));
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

            // hug only the lines that still show something
            for(ResolvedLine line : cell.getLines()) {
               if(line.getRuns().isEmpty()) {
                  continue;
               }

               minX = Math.min(minX, line.getX());
               minY = Math.min(minY, line.getTop());
               maxX = Math.max(maxX, line.getX() + line.getWidth());
               maxY = Math.max(maxY, line.getTop() + line.getHeight());
            }

            if(minX == Integer.MAX_VALUE) {
               // every line emptied by fitting: keep the space, paint nothing
               cell.setBackgroundColor(null);
            }
            else {
               Insets p = box.getPadding();
               cell.setBox(minX - p.left, minY - p.top, maxX - minX + p.left + p.right,
                           maxY - minY + p.top + p.bottom);
            }
         }
      }

      return cell;
   }

   // how far keys that use one of their two lines move down, to where the cell puts one line
   private static int settle(Item item, Line line) {
      TitleCell.VAlign v = item.cell.getVAlign();

      if(v != TitleCell.VAlign.CENTER && v != TitleCell.VAlign.END) {
         return 0;
      }

      int bottom = 0;

      for(Seg seg : line.runs) {
         if(seg.key == null || seg.key.lines() != 2 || seg.key.usesLineTwo()) {
            return 0;
         }

         bottom = Math.max(bottom, line.ascent - seg.ascent + seg.key.lineHeight());
      }

      int blank = line.height - bottom;
      return v == TitleCell.VAlign.END ? blank : (item.spare + blank) / 2 - item.spare / 2;
   }

   private static boolean twoLineKey(Line line) {
      return line.runs.stream().anyMatch(seg -> seg.key != null && seg.key.lines() == 2);
   }

   // symbol and badge sizes of one font
   static final class Metrics {
      Metrics(Font font, TextMeasurer m) {
         float em = font.getSize2D();
         size = Math.max(1, Math.round(0.75f * em));
         symbolSetOff = Math.round(0.25f * em);
         badgeSetOff = Math.round(0.75f * em);
         padV = Math.round(0.25f * em);
         padH = Math.round(0.6f * em);
         symbolGap = Math.round(0.3f * em);
         // box centred halfway up the capitals
         lift = Math.round(m.capHeight(font) / 2 + size / 2f);
         // a triangle's bottom row on the baseline, to the nearest pixel
         triangleLift = (SymbolShape.TRIANGLE_BOTTOM * size + 5) / 10;
      }

      // how far the box's top sits above the baseline
      int lift(SymbolShape shape) {
         return shape != null && shape.standsOnBaseline() ? triangleLift : lift;
      }

      final int size;
      final int symbolSetOff;
      final int badgeSetOff;
      final int padV;
      final int padH;
      final int symbolGap;
      private final int lift;
      private final int triangleLift;
   }

   static final class Seg implements Cloneable {
      Seg copy() {
         try {
            Seg seg = (Seg) super.clone();
            // each copy's key gives way on its own
            seg.key = key == null ? null : key.copy();
            return seg;
         }
         catch(CloneNotSupportedException e) {
            throw new IllegalStateException(e);
         }
      }

      // a piece of a plain text segment, in the same font and colour
      Seg part(String piece, TextMeasurer m) {
         Seg seg = copy();
         seg.text = piece;
         seg.fullText = piece;
         seg.shortTexts = shortTexts == null ? null : ShortTexts.whole(piece);
         seg.measureText(m);
         return seg;
      }

      // width, height and ascent of the text in the font, and a space's width when flagged
      void measureText(TextMeasurer m) {
         width = (int) Math.ceil(m.width(text, font));
         height = (int) Math.ceil(m.height(font));
         ascent = (int) Math.ceil(m.ascent(font));
         space = spaceBefore ? (int) Math.ceil(m.width(" ", font)) : 0;
      }

      // a key's lines align inside its box by the given align
      // settle: how far below its top a key's line one starts
      ResolvedRun resolve(int x, int lineAscent, TitleColumn.Align align, int settle) {
         if(kind == RunKind.SYMBOL) {
            if(shape == SymbolShape.INFO) {
               return ResolvedRun.info(shape, font, color, x, lineAscent - metrics.lift(shape),
                                       metrics.size, tooltip, label);
            }

            return ResolvedRun.symbol(shape, font, color, x, lineAscent - metrics.lift(shape),
                                      metrics.size);
         }

         if(kind == RunKind.BADGE) {
            ResolvedRun lead = shape == null ? null :
               ResolvedRun.symbol(shape, font, color, metrics.padH,
                                  metrics.padV + textAscent - metrics.lift(shape), metrics.size);
            ResolvedBadge badge = new ResolvedBadge(fill, (height + 1) / 2, textX, metrics.padV,
                                                    textHeight, lead);
            return ResolvedRun.badge(text, font, color, x, lineAscent - ascent, width, height,
                                     textAscent, badge);
         }

         if(kind == RunKind.KEY) {
            return ResolvedRun.key(font, color, x, lineAscent - ascent, width, height, ascent,
                                   key.entries(align, settle), key.moreText(), key.moreX(align),
                                   key.moreTop(), key.lines());
         }

         if(kind == RunKind.PROGRESS) {
            return ResolvedRun.progress(font, color, x, barTop, width, bar.height(), bar.track(),
                                        (int) Math.round(width * bar.fraction()));
         }

         if(kind == RunKind.ICON) {
            return ResolvedRun.icon(font, color, x, lineAscent - ascent, width,
                                    icon.shapes(color));
         }

         if(kind == RunKind.TREND) {
            return ResolvedRun.trend(font, color, x, lineAscent - ascent, width, height,
                                     TrendShapes.of(trend, width, color));
         }

         return new ResolvedRun(text, font, color, x, lineAscent - ascent, width, height,
                                ascent);
      }

      RunKind kind;
      String text;
      Font font;
      Color color;
      int width;
      int height;
      int ascent;
      // the space before this segment, set by its line
      int gap;
      int setOff;
      Metrics metrics;
      // a symbol's shape or a badge's leading symbol
      SymbolShape shape;
      // an info symbol's tooltip text and the text it is about
      String tooltip;
      String label;
      Color fill;
      // a key's entries, null for any other segment
      KeyLayout key;
      // a key's content, to lay it out again on one line
      RunContent keyContent;
      // a progress run's bar, null for any other segment
      ProgressBar bar;
      // an icon run's icon and a trend run's trend, null for any other segment
      IconGlyph icon;
      TrendSpec trend;
      // a trend without room keeps only its line's height
      boolean held;
      // the bar's top in its line, set once the line is fitted
      int barTop;
      int textX;
      int textHeight;
      int textAscent;
      // a value run may shrink toward its floor or take its compact text
      boolean valueRun;
      // set off by a space from a text segment before it on the line
      boolean spaceBefore;
      // the width of a space in the font
      int space;
      String fullText;
      // null for none
      String compact;
      // how a label gives way, null to be cut anywhere
      ShortTexts shortTexts;
      float floor;
      // the font before fitting
      Font ownFont;
   }

   static final class Line {
      // a line that owns copies of the segments
      Line copy() {
         Line line = new Line();

         for(Seg seg : runs) {
            line.runs.add(seg.copy());
         }

         line.minHeight = minHeight;
         line.minAscent = minAscent;
         line.update();
         return line;
      }

      void update() {
         width = 0;
         height = 0;
         ascent = 0;
         int descent = 0;
         mixed = false;
         Seg prev = null;

         for(Seg seg : runs) {
            seg.gap = prev == null ? 0 : Math.max(prev.setOff, seg.setOff);

            // a flagged join of two texts takes a space unless one is typed there; the written
            // text decides, so a cut never changes the gap
            if(prev != null && seg.spaceBefore && prev.kind == RunKind.TEXT &&
               seg.kind == RunKind.TEXT && !endsInSpace(prev.fullText) &&
               !startsInSpace(seg.fullText))
            {
               seg.gap = Math.max(seg.gap, seg.space);
            }

            prev = seg;

            width += seg.gap + seg.width;
            height = Math.max(height, seg.height);
            ascent = Math.max(ascent, seg.ascent);
            descent = Math.max(descent, seg.height - seg.ascent);
            mixed |= seg.kind != RunKind.TEXT;
         }

         // on the shared baseline, the tallest ascent over the deepest descent
         if(mixed) {
            height = Math.max(height, ascent + descent);
         }

         height = Math.max(height, minHeight);
         ascent = Math.max(ascent, minAscent);
      }

      // takes the held trends out and keeps the line's height and baseline
      void hold() {
         if(runs.stream().anyMatch(seg -> seg.held)) {
            minHeight = height;
            minAscent = ascent;
            runs.removeIf(seg -> seg.held);
            update();
         }
      }

      private static boolean endsInSpace(String text) {
         return !text.isEmpty() && Character.isWhitespace(text.charAt(text.length() - 1));
      }

      private static boolean startsInSpace(String text) {
         return !text.isEmpty() && Character.isWhitespace(text.charAt(0));
      }

      final List<Seg> runs = new ArrayList<>();
      int width;
      int height;
      int ascent;
      // true when the line holds a symbol or badge
      boolean mixed;
      // kept from before fitting, so fitting never moves the baseline
      int minHeight;
      int minAscent;
   }

   /**
    * One finished layout.
    * @param rest what it shows apart from its trends.
    * @param cut the cells that show less than with room for all.
    * @param trends the number of trends it draws.
    */
   private record Laid(ResolvedRichTitle title, String rest, List<TitleCell> cut, int trends) {
   }

   // a trend run and its cell
   private record TrendSlot(String id, TitleCell cell) {
      boolean sharesRow(TitleCell other) {
         return cell.getRow() < other.getRow() + Math.max(1, other.getRowSpan()) &&
            other.getRow() < cell.getRow() + Math.max(1, cell.getRowSpan());
      }
   }

   // the columns of one layout
   private static final class Grid {
      Grid(boolean[] visible, int[] colW, int[] colX, int[] leadW, int[] leadX) {
         this.visible = visible;
         this.colW = colW;
         this.colX = colX;
         this.leadW = leadW;
         this.leadX = leadX;
      }

      final boolean[] visible;
      final int[] colW;
      final int[] colX;
      // a lead row's columns
      final int[] leadW;
      final int[] leadX;
   }

   // a key segment with its line and cell
   private record KeySlot(Item item, Line line, Seg seg) {
      // the segment takes the key's width, and its line and cell follow
      void set(KeyLayout key) {
         seg.key = key;
         seg.width = key.width();
         line.update();
         item.contentW = contentWidth(item);
      }
   }

   // one layout of the cells
   private static final class Pass {
      Pass(List<Item> items, int[] colW, int[] rowH, int[] rowY, boolean shortened,
           List<TitleCell> cut)
      {
         this.items = items;
         this.colW = colW;
         this.rowH = rowH;
         this.rowY = rowY;
         this.shortened = shortened;
         this.cut = cut;
      }

      // the first row not yet beside the lead that draws a cell and starts above the reach,
      // or -1 when none does
      int nextLeadRow(boolean[] leadRows, int reach) {
         for(Item item : items) {
            if(!leadRows[item.row] && rowY[item.row] < reach) {
               return item.row;
            }
         }

         return -1;
      }

      // in row then column order
      final List<Item> items;
      final int[] colW;
      final int[] rowH;
      final int[] rowY;
      final boolean shortened;
      // the cells that show less than with room for all
      final List<TitleCell> cut;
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
      // wraps and holds only keys, so its keys set its lines, not the text wrap
      boolean keyWrap;
      final List<Line> lines = new ArrayList<>();
      int contentW;
      int contentH;
      // the baseline before any cell wraps
      int firstBase;
      int shift;
      // the height its rows leave, set when the cell places itself
      int spare;
      int x;
      int y;
      int width;
      int height;
      // the inner width short of the lane's end, which its keys were cut to
      int room;
      // what it shows with room for all
      String whole;
   }
}
