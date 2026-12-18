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
      KeyLayout layout = new KeyLayout();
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
      layout.labelW = new int[n];

      for(int i = 0; i < n; i++) {
         KeyEntry entry = layout.entries.get(i);
         layout.swatchW[i] = entry.swatch() == null ? 0 : entry.swatch().width(layout.metrics.size);
         layout.labelW[i] = (int) Math.ceil(m.width(entry.label(), layout.font));
      }

      layout.shown = n;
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
      copy.labelW = labelW.clone();
      copy.shown = shown;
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

   int width() {
      return widthAt(shown);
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
      if(shown <= Math.min(1, entries.size())) {
         return false;
      }

      shown--;
      return true;
   }

   /**
    * Cuts the first label to fit the room, keeping at least one character before the ellipsis.
    * Only a key at its floor cuts, and a cut never widens it.
    */
   void cut(int room) {
      if(shown != 1 || width() <= room) {
         return;
      }

      String full = entries.get(0).label();
      int rest = width() - labelW[0];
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
      return shown == 0 ? 0 : entriesEnd(shown) + gap;
   }

   /**
    * @return the shown entries positioned relative to the key's x and top.
    */
   List<ResolvedKeyEntry> entries() {
      List<ResolvedKeyEntry> list = new ArrayList<>();
      int top = (int) Math.ceil(m.ascent(font)) - metrics.lift(null);
      int x = 0;

      for(int i = 0; i < shown; i++) {
         KeyEntry entry = entries.get(i);
         String label = i == 0 ? firstLabel : entry.label();
         int textX = x + swatchW[i] + metrics.symbolGap;
         list.add(new ResolvedKeyEntry(label, textX, x, top, swatchW[i], metrics.size,
                                       entry.swatch()));
         x = textX + labelW[i] + gap;
      }

      return list;
   }

   // where the last of the first n entries ends
   private int entriesEnd(int n) {
      int x = 0;

      for(int i = 0; i < n; i++) {
         x += swatchW[i] + metrics.symbolGap + labelW[i] + (i < n - 1 ? gap : 0);
      }

      return x;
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

   private TextMeasurer m;
   private Font font;
   private RichTitleLayout.Metrics metrics;
   private List<KeyEntry> entries;
   private int total;
   private int gap;
   private String pattern;
   private int[] swatchW;
   private int[] labelW;
   private int shown;
   private String firstLabel;
}
