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

import java.awt.Font;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * The geometry of a key's entries in one line, which gives way to a "+N more" and then cuts
 * its first label as the room shrinks.
 */
final class KeyLayout {
   private KeyLayout() {
   }

   /**
    * Lays out every recorded entry, with "+N more" when the legend has more.
    */
   static KeyLayout of(RunContent key, TextMeasurer m) {
      return of(key, m, 1);
   }

   /**
    * Lays out the key on one or two lines; two lines start with every entry on line one.
    */
   static KeyLayout of(RunContent key, TextMeasurer m, int lines) {
      KeyLayout layout = new KeyLayout();
      layout.lines = lines == 2 ? 2 : 1;
      KeyEntries keys = key.getKeys();
      layout.m = m;
      layout.font = key.getFont();
      layout.metrics = new RichTitleLayout.Metrics(layout.font, m);
      layout.entries = keys.entries();
      layout.total = Math.max(keys.total(), layout.entries.size());
      layout.gap = keys.entryGap();
      layout.pattern = key.getMore();
      int n = layout.entries.size();
      layout.swatchW = new int[n];
      layout.swatchH = new int[n];
      layout.labelGap = new int[n];
      layout.lineH = (int) Math.ceil(m.height(layout.font));
      layout.labelW = new int[n];

      for(int i = 0; i < n; i++) {
         KeyEntry entry = layout.entries.get(i);
         KeySwatch swatch = entry.swatch();

         if(swatch == null) {
            layout.labelGap[i] = layout.metrics.symbolGap;
         }
         else {
            // never taller than the line
            layout.swatchH[i] = Math.min(Math.max(1, swatch.height(layout.metrics.size)),
                                         layout.lineH);
            layout.swatchW[i] = swatch.width(layout.swatchH[i]);
            layout.labelGap[i] = swatch.labelGap(layout.metrics.symbolGap);
         }

         layout.labelW[i] = (int) Math.ceil(m.width(entry.label(), layout.font));
      }

      layout.shown = n;
      layout.split = n;
      layout.firstLabel = n > 0 ? layout.entries.get(0).label() : null;
      return layout;
   }

   KeyLayout copy() {
      KeyLayout copy = new KeyLayout();
      copy.m = m;
      copy.font = font;
      copy.metrics = metrics;
      copy.entries = entries;
      copy.total = total;
      copy.gap = gap;
      copy.pattern = pattern;
      copy.swatchW = swatchW;
      copy.swatchH = swatchH;
      copy.labelGap = labelGap;
      copy.lineH = lineH;
      copy.labelW = labelW.clone();
      copy.shown = shown;
      copy.split = split;
      copy.lines = lines;
      copy.firstLabel = firstLabel;
      return copy;
   }

   /**
    * @return the width the key counts for before it knows its room: a swatch box, its gap and
    *         eight zeros.
    */
   int standIn() {
      return metrics.size + metrics.symbolGap + (int) Math.ceil(m.width("00000000", font));
   }

   int lines() {
      return lines;
   }

   int lineHeight() {
      return lineH;
   }

   int width() {
      return lines == 1 ? widthAt(shown) : Math.max(lineOneWidth(), lineTwoWidth());
   }

   /**
    * @return a copy that is strictly narrower, or null when it cannot narrow.
    */
   KeyLayout narrower() {
      KeyLayout less = copy();

      if(lines == 2) {
         less.fill(width() - 1);
         return less.width() < width() ? less : null;
      }

      while(less.giveWay()) {
         if(less.width() < width()) {
            return less;
         }
      }

      return null;
   }

   /**
    * Fills line one first, then line two, which ends with "+N more" when entries are left.
    * Two lines only.
    */
   void fill(int room) {
      int n = entries.size();
      int a = n == 0 ? 0 : 1;

      while(a < n && rangeEnd(0, a + 1) <= room) {
         a++;
      }

      if(a == n && total == n) {
         split = n;
         shown = n;
         return;
      }

      int b = n;

      while(b > a && lineTwo(a, b) > room) {
         b--;
      }

      split = a;
      shown = b;
   }

   /**
    * @return the width of the first entry and "+N more", or the natural width when the key
    *         has at most one entry.
    */
   int floorWidth() {
      return widthAt(Math.min(1, entries.size()));
   }

   /**
    * Hides the last shown entry.
    * @return false at the floor, where nothing is hidden.
    */
   boolean giveWay() {
      if(lines == 2 || shown <= Math.min(1, entries.size())) {
         return false;
      }

      shown--;
      return true;
   }

   /**
    * Cuts the first label to fit the room, keeping at least one character before the ellipsis.
    * Only a key at its floor cuts, and a cut never widens it. On two lines, line two first
    * takes again the entries that fit the room.
    */
   void cut(int room) {
      if(lines == 2) {
         int b = entries.size();

         while(b > split && lineTwo(split, b) > room) {
            b--;
         }

         shown = b;
      }

      int own = lines == 1 ? width() : lineOneWidth();

      if((lines == 1 ? shown : split) != 1 || own <= room) {
         return;
      }

      String full = entries.get(0).label();
      int rest = own - labelW[0];
      String text = RichTitleFit.cutText(full, font, room - rest, m);

      if(text == null && !full.isEmpty()) {
         text = full.substring(0, Character.charCount(full.codePointAt(0))) +
            RichTitleLayout.ELLIPSIS;
      }

      int w = text == null ? 0 : (int) Math.ceil(m.width(text, font));

      if(text != null && w < labelW[0]) {
         firstLabel = text;
         labelW[0] = w;
      }
   }

   int shown() {
      return shown;
   }

   /**
    * @return the "+N more" text, or null when nothing is hidden.
    */
   String moreText() {
      int hidden = total - shown;
      return hidden > 0 && pattern != null ? MessageFormat.format(pattern, hidden) : null;
   }

   /**
    * @return where the "+N more" starts, relative to the key's x.
    */
   int moreX() {
      return moreX(TitleColumn.Align.START);
   }

   int moreX(TitleColumn.Align align) {
      if(lines == 1) {
         return shown == 0 ? 0 : entriesEnd(shown) + gap;
      }

      return lineOffset(lineTwoWidth(), align) +
         (shown > split ? rangeEnd(split, shown) + gap : 0);
   }

   /**
    * @return the top of the "+N more" below the key's top.
    */
   int moreTop() {
      return lines == 2 ? lineH : 0;
   }

   /**
    * @return the shown entries positioned relative to the key's x and top.
    */
   List<ResolvedKeyEntry> entries() {
      return entries(TitleColumn.Align.START);
   }

   List<ResolvedKeyEntry> entries(TitleColumn.Align align) {
      return entries(align, null);
   }

   /**
    * @param vAlign the cell's own vertical alignment, null when it has none. Two lines of room
    *               that need only one place it by this.
    */
   List<ResolvedKeyEntry> entries(TitleColumn.Align align, TitleCell.VAlign vAlign) {
      List<ResolvedKeyEntry> list = new ArrayList<>();
      int ascent = (int) Math.ceil(m.ascent(font));
      int lineTop = 0;

      if(lines == 2 && shown == split && moreText() == null) {
         lineTop = vAlign == TitleCell.VAlign.CENTER ? lineH / 2 :
            vAlign == TitleCell.VAlign.END ? lineH : 0;
      }

      int x = lines == 1 ? 0 : lineOffset(lineOneWidth(), align);

      for(int i = 0; i < shown; i++) {
         if(lines == 2 && i == split) {
            lineTop = lineH;
            x = lineOffset(lineTwoWidth(), align);
         }

         KeyEntry entry = entries.get(i);
         String label = i == 0 ? firstLabel : entry.label();
         int textX = x + swatchW[i] + labelGap[i];
         int swatchX = x;
         int w = swatchW[i];
         int h = swatchH[i] == 0 ? metrics.size : swatchH[i];

         // lines that both hold entries keep their swatches apart; only the drawing shrinks,
         // in the same box, so the line breaks don't move
         if(shown > split && entry.swatch() != null && h > lineH - SWATCH_GAP) {
            h = Math.max(1, lineH - SWATCH_GAP);
            w = entry.swatch().width(h);
            swatchX += (swatchW[i] - w) / 2;
         }

         int top = Math.max(0, Math.min(ascent - Math.round(m.capHeight(font) / 2 + h / 2f),
                                        lineH - h));
         list.add(new ResolvedKeyEntry(label, textX, swatchX, lineTop + top, w, h, lineTop,
                                       entry.swatch()));
         x = textX + labelW[i] + gap;
      }

      return list;
   }

   private int lineOffset(int lineWidth, TitleColumn.Align align) {
      int space = width() - lineWidth;
      return align == TitleColumn.Align.END ? space :
         align == TitleColumn.Align.CENTER ? space / 2 : 0;
   }

   private int lineOneWidth() {
      return rangeEnd(0, split);
   }

   private int lineTwoWidth() {
      return lineTwo(split, shown);
   }

   // line two holding entries a to b-1, then "+N more" for those not shown
   private int lineTwo(int a, int b) {
      int w = rangeEnd(a, b);
      int hidden = total - b;

      if(hidden > 0 && pattern != null) {
         String more = MessageFormat.format(pattern, hidden);
         w += (b > a ? gap : 0) + (int) Math.ceil(m.width(more, font));
      }

      return w;
   }

   // the width of entries i to j-1 with the gaps between them
   private int rangeEnd(int i, int j) {
      int x = 0;

      for(int k = i; k < j; k++) {
         x += swatchW[k] + labelGap[k] + labelW[k] + (k < j - 1 ? gap : 0);
      }

      return x;
   }

   // where the last of the first n entries ends
   private int entriesEnd(int n) {
      return rangeEnd(0, n);
   }

   private int widthAt(int n) {
      int x = entriesEnd(n);
      int hidden = total - n;

      if(hidden > 0 && pattern != null) {
         String more = MessageFormat.format(pattern, hidden);
         x += (n > 0 ? gap : 0) + (int) Math.ceil(m.width(more, font));
      }

      return x;
   }

   // the least space between the swatches of two lines
   private static final int SWATCH_GAP = 2;

   private TextMeasurer m;
   private Font font;
   private RichTitleLayout.Metrics metrics;
   private List<KeyEntry> entries;
   private int total;
   private int gap;
   private String pattern;
   private int[] swatchW;
   private int[] swatchH;
   private int[] labelGap;
   private int lineH;
   private int[] labelW;
   private int shown;
   private int lines;
   private int split;
   private String firstLabel;
}
