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

import inetsoft.uql.viewsheet.internal.richtitle.RichTitleLayout.Line;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleLayout.Seg;

import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

/**
 * Fits one drawn line to its width: labels give way label by label, value runs shrink
 * and then go compact, and symbols and badges drop whole.
 */
final class RichTitleFit {
   private RichTitleFit() {
   }

   /**
    * Fits a line wider than the room, working from its last value run back to its start;
    * a line still too wide clips at the cell edge.
    * @param avail the cell's inner width.
    */
   static void fit(Line line, int avail, TextMeasurer m) {
      if(line.width <= avail) {
         return;
      }

      // a shrunk or removed run never moves the baseline or the row height
      line.minHeight = line.height;
      line.minAscent = line.ascent;

      // zone k: the value that starts it (none for the first) and the runs up to the next
      List<Seg> values = new ArrayList<>();
      List<List<Seg>> zones = new ArrayList<>();
      values.add(null);
      zones.add(new ArrayList<>());

      for(Seg seg : line.runs) {
         if(seg.valueRun) {
            values.add(seg);
            zones.add(new ArrayList<>());
         }
         else {
            zones.get(zones.size() - 1).add(seg);
         }
      }

      for(int k = zones.size() - 1; k >= 0; k--) {
         if(fitZone(line, zones.get(k), values.get(k), avail, m)) {
            return;
         }
      }

      // still too wide: the cell clips; a value run is never cut
   }

   // true once the line fits
   private static boolean fitZone(Line line, List<Seg> zone, Seg value, int avail,
                                  TextMeasurer m)
   {
      for(int i = lastLabel(zone, zone.size()); i >= 0; i = lastLabel(zone, zone.size())) {
         Seg label = zone.get(i);

         if(cut(label, avail - (line.width - label.width), m)) {
            line.update();
            return true;
         }

         // a symbol or badge between two labels led the label that goes
         int prev = lastLabel(zone, i);
         int from = prev < 0 ? i : prev + 1;

         for(int j = i; j >= from; j--) {
            line.runs.remove(zone.remove(j));
         }

         line.update();

         if(line.width <= avail) {
            return true;
         }
      }

      if(value != null && (size(line, value, value.fullText, avail, m) ||
         value.compact != null && size(line, value, value.compact, avail, m)))
      {
         return true;
      }

      boolean dropped = false;

      // only symbols and badges are left in the zone
      while(!zone.isEmpty() && line.width > avail) {
         line.runs.remove(zone.remove(zone.size() - 1));
         line.update();
         dropped = true;
      }

      // the value takes back the room
      if(dropped && value != null && !size(line, value, value.fullText, avail, m) &&
         value.compact != null)
      {
         size(line, value, value.compact, avail, m);
      }

      return line.width <= avail;
   }

   // the index of the zone's last label before end, or -1
   private static int lastLabel(List<Seg> zone, int end) {
      for(int i = end - 1; i >= 0; i--) {
         if(zone.get(i).kind == RunKind.TEXT) {
            return i;
         }
      }

      return -1;
   }

   // the longest prefix with a visible character, then the ellipsis; false if none fits
   private static boolean cut(Seg label, int room, TextMeasurer m) {
      String text = null;
      int width = 0;
      int lo = 0;
      int hi = label.text.length() - 1;

      // width grows with the prefix
      while(lo <= hi) {
         int n = (lo + hi) >>> 1;
         String prefix = label.text.substring(0, n).stripTrailing();
         String candidate = prefix + RichTitleLayout.ELLIPSIS;
         int w = (int) Math.ceil(m.width(candidate, label.font));

         if(w <= room) {
            text = prefix.isEmpty() ? null : candidate;
            width = w;
            lo = n + 1;
         }
         else {
            hi = n - 1;
         }
      }

      if(text == null) {
         return false;
      }

      label.text = text;
      label.width = width;
      return true;
   }

   // the text at the value's largest size that fits; false leaves it at the smallest
   private static boolean size(Line line, Seg value, String text, int avail, TextMeasurer m) {
      value.text = text;
      float own = value.ownFont.getSize2D();

      if(fitsAt(line, value, value.ownFont, avail, m)) {
         return true;
      }

      // at or below its floor a value keeps its own size
      if(own <= value.floor) {
         return false;
      }

      for(int size = (int) Math.ceil(own) - 1; size > value.floor; size--) {
         if(fitsAt(line, value, value.ownFont.deriveFont((float) size), avail, m)) {
            return true;
         }
      }

      return fitsAt(line, value, value.ownFont.deriveFont(value.floor), avail, m);
   }

   private static boolean fitsAt(Line line, Seg value, Font font, int avail, TextMeasurer m) {
      value.font = font;
      value.measureText(m);
      line.update();
      return line.width <= avail;
   }
}
