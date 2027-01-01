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
import java.util.Collections;
import java.util.List;

/**
 * Wraps a too-wide line in two, and fits one drawn line to its width: progress bars drop
 * first, then labels give way label by label, value runs shrink and then go compact, and
 * symbols, icons and badges drop whole. A key never drops. In an Auto cell cut at the lane's
 * end, the last value, badge or bar left on a line narrows instead.
 */
final class RichTitleFit {
   private RichTitleFit() {
   }

   /**
    * Breaks a line wider than the room into two, as even as both fit; else line 1 takes
    * as much as fits and line 2 is left to fitting.
    * @param avail the cell's inner width.
    * @return the line alone, or two unfitted lines.
    */
   static List<Line> wrap(Line line, int avail, TextMeasurer m) {
      if(line.width <= avail || line.runs.isEmpty()) {
         return Collections.singletonList(line);
      }

      List<Line[]> splits = new ArrayList<>();

      for(int[] at : breaks(line)) {
         Line[] two = split(line, at, m);
         boolean stepped = at[1] >= 0 && line.runs.get(at[0]).shortTexts != null;

         // a label with steps breaks only if nothing of it is lost
         if(two != null && (!stepped || two[0].width <= avail && two[1].width <= avail)) {
            splits.add(two);
         }
      }

      Line[] even = null;
      Line[] latest = null;

      for(Line[] two : splits) {
         int w1 = two[0].width;
         int w2 = two[1].width;

         // on a tie the later break
         if(w1 <= avail && w2 <= avail &&
            (even == null || Math.max(w1, w2) <= Math.max(even[0].width, even[1].width)))
         {
            even = two;
         }

         if(w1 <= avail) {
            latest = two;
         }
      }

      Line[] pick = even != null ? even : latest;

      if(pick == null) {
         pick = splitWord(line, avail, m);
      }

      // line 1 holds one unbreakable piece
      if(pick == null && !splits.isEmpty()) {
         pick = splits.get(0);
      }

      return pick == null ? Collections.singletonList(line) : List.of(pick[0], pick[1]);
   }

   // breaks in line order as {seg, start, end}: the seg's spaces in [start, end) go, or
   // start -1 puts the whole seg on line 2
   private static List<int[]> breaks(Line line) {
      List<int[]> list = new ArrayList<>();

      for(int i = 0; i < line.runs.size(); i++) {
         Seg seg = line.runs.get(i);

         if(i > 0) {
            Seg prev = line.runs.get(i - 1);
            // a key or bar breaks like a badge, before or after it and never inside
            boolean mark = seg.kind != RunKind.TEXT;
            boolean whole = prev.kind == RunKind.BADGE || prev.kind == RunKind.KEY ||
               prev.kind == RunKind.PROGRESS || prev.kind == RunKind.TREND;
            // a flagged join of two texts may break; line 2 starts with no gap
            boolean spaced = seg.spaceBefore && prev.kind == RunKind.TEXT &&
               seg.kind == RunKind.TEXT;

            if((mark && !isSymbol(prev)) || whole || spaced) {
               list.add(new int[] { i, -1, -1 });
            }
         }

         if(plain(seg)) {
            String text = seg.text;
            int s = text.indexOf(' ');

            while(s >= 0) {
               int e = s;

               while(e < text.length() && text.charAt(e) == ' ') {
                  e++;
               }

               if(seg.shortTexts == null || seg.shortTexts.breaks().contains(s)) {
                  list.add(new int[] { i, s, e });
               }

               s = text.indexOf(' ', e);
            }
         }
      }

      return list;
   }

   private static Line[] split(Line line, int[] at, TextMeasurer m) {
      int i = at[0];
      Seg seg = line.runs.get(i);
      Line one = new Line();
      Line two = new Line();
      copy(line.runs.subList(0, i), one.runs);

      if(at[1] < 0) {
         two.runs.add(seg.copy());
      }
      else {
         one.runs.add(seg.part(seg.text.substring(0, at[1]), m));
         two.runs.add(seg.part(seg.text.substring(at[2]), m));
      }

      copy(line.runs.subList(i + 1, line.runs.size()), two.runs);
      return pair(one, two, m);
   }

   // a word wider than the line breaks between letters, line 1 as full as fits
   private static Line[] splitWord(Line line, int avail, TextMeasurer m) {
      Seg first = line.runs.get(0);

      if(!plain(first) || first.shortTexts != null) {
         return null;
      }

      String text = first.text;
      int start = 0;

      while(start < text.length() && text.charAt(start) == ' ') {
         start++;
      }

      int space = text.indexOf(' ', start);
      String word = text.substring(start, space < 0 ? text.length() : space);

      if(word.isEmpty() || (int) Math.ceil(m.width(word, first.font)) <= avail) {
         return null;
      }

      int k = prefix(word, first.font, avail, m);

      if(k < 0) {
         return null;
      }

      // the spaces before the word are not drawn
      Line one = new Line();
      Line two = new Line();
      one.runs.add(first.part(word.substring(0, k), m));
      two.runs.add(first.part(text.substring(start + k), m));
      copy(line.runs.subList(1, line.runs.size()), two.runs);
      return pair(one, two, m);
   }

   // the longest prefix of a word that fits, or -1 if its first letter does not
   private static int prefix(String word, Font font, int avail, TextMeasurer m) {
      int one = Character.charCount(word.codePointAt(0));

      if((int) Math.ceil(m.width(word.substring(0, one), font)) > avail) {
         return -1;
      }

      int k = one;
      int lo = one + 1;
      int hi = word.length() - 1;

      while(lo <= hi) {
         int n = (lo + hi) >>> 1;

         if((int) Math.ceil(m.width(word.substring(0, n), font)) <= avail) {
            k = n;
            lo = n + 1;
         }
         else {
            hi = n - 1;
         }
      }

      // never between the halves of a surrogate pair
      if(k > one && Character.isHighSurrogate(word.charAt(k - 1))) {
         k--;
      }

      return k;
   }

   // the spaces at the break go; null if a line is empty or line 1 ends on a symbol
   private static Line[] pair(Line one, Line two, TextMeasurer m) {
      trim(one.runs, true, m);
      trim(two.runs, false, m);

      if(one.runs.isEmpty() || two.runs.isEmpty() ||
         isSymbol(one.runs.get(one.runs.size() - 1)))
      {
         return null;
      }

      one.update();
      two.update();
      return new Line[] { one, two };
   }

   // strips spaces from the end (or start) of a line's plain text at its break edge
   private static void trim(List<Seg> runs, boolean end, TextMeasurer m) {
      while(!runs.isEmpty()) {
         int i = end ? runs.size() - 1 : 0;
         Seg seg = runs.get(i);

         if(!plain(seg)) {
            return;
         }

         String text = seg.text;
         int a = 0;
         int b = text.length();

         if(end) {
            while(b > 0 && text.charAt(b - 1) == ' ') {
               b--;
            }
         }
         else {
            while(a < b && text.charAt(a) == ' ') {
               a++;
            }
         }

         if(a < b) {
            if(b - a < text.length()) {
               runs.set(i, seg.part(text.substring(a, b), m));
            }

            return;
         }

         runs.remove(i);
      }
   }

   private static boolean plain(Seg seg) {
      return seg.kind == RunKind.TEXT && !seg.valueRun;
   }

   // each line owns its segments, so fitting one never touches another
   private static void copy(List<Seg> from, List<Seg> to) {
      for(Seg seg : from) {
         to.add(seg.copy());
      }
   }

   /**
    * Fits a line wider than the room, working from its last value run back to its start;
    * a line still too wide clips at the cell edge.
    * @param avail the cell's inner width.
    * @return true if the line no longer shows all of its text.
    */
   static boolean fit(Line line, int avail, TextMeasurer m) {
      if(line.width <= avail) {
         return false;
      }

      // a dropped bar hides no text
      int count = unbarred(line);
      fitRuns(line, avail, m);
      boolean cut = unbarred(line) < count || line.width > avail;

      for(Seg seg : line.runs) {
         cut |= !seg.text.equals(seg.fullText);
      }

      return cut;
   }

   /**
    * Fits a line of an Auto cell that ends at the lane's end, as fit does. A value or badge that
    * still has no room goes together with what follows it, and what comes before it gets the
    * room. If only symbols are left, the first value or badge, else the first bar, takes their
    * place, narrowed if it doesn't fit alone.
    * @return true if the line no longer shows all of its text.
    */
   static boolean fitCut(Line line, int avail, TextMeasurer m) {
      List<Seg> rest = line.copy().runs;
      Seg keep = null;
      boolean cut = fit(line, avail, m);

      for(int i = rest.size() - 1; i >= 0 && (bare(line) || line.width > avail); i--) {
         Seg seg = rest.get(i);

         if(seg.valueRun || seg.kind == RunKind.BADGE) {
            keep = seg;

            while(i > 0 && leads(rest.get(i - 1))) {
               i--;
            }

            // a key stays
            rest.subList(i, rest.size()).removeIf(run -> run.key == null);
            line.runs.clear();
            copy(rest, line.runs);
            line.update();
            fit(line, avail, m);
            cut = true;
         }
         else if(seg.bar != null && (keep == null || keep.bar != null)) {
            keep = seg;
         }
      }

      if(bare(line) && keep != null && fitAlone(keep, avail, m)) {
         cut |= !line.runs.isEmpty();
         line.runs.clear();
         line.runs.add(keep);
         line.update();
      }

      return cut;
   }

   // true if nothing is left, or symbols alone
   private static boolean bare(Line line) {
      return line.runs.stream().allMatch(RichTitleFit::isSymbol);
   }

   // fits the run on a line of its own; what doesn't fit so narrows: a bar is drawn narrower, a
   // badge's text is cut, a value leaves an ellipsis; false without the room
   private static boolean fitAlone(Seg seg, int avail, TextMeasurer m) {
      Line alone = new Line();
      alone.runs.add(seg);
      alone.update();
      fit(alone, avail, m);

      if(!alone.runs.isEmpty() && alone.width <= avail) {
         return true;
      }

      if(seg.bar != null) {
         // a shorter one is a dot
         if(avail < 2 * seg.bar.height()) {
            return false;
         }

         seg.width = avail;
         return true;
      }

      if(seg.valueRun) {
         // the first digits alone would read as another number
         seg.text = RichTitleLayout.ELLIPSIS;

         if(seg.font.getSize2D() > seg.floor) {
            seg.font = seg.font.deriveFont(seg.floor);
         }

         seg.measureText(m);
         return seg.width <= avail;
      }

      // the pill keeps its padding and symbol
      int around = seg.width - (int) Math.ceil(m.width(seg.text, seg.font));

      if(!cut(seg, avail - around, m)) {
         return false;
      }

      seg.width += around;
      return true;
   }

   private static void fitRuns(Line line, int avail, TextMeasurer m) {
      // a shrunk or removed run never moves the baseline or the row height
      line.minHeight = line.height;
      line.minAscent = line.ascent;

      // bars go first, the last first, before any run gives way
      for(int i = line.runs.size() - 1; i >= 0 && line.width > avail; i--) {
         if(line.runs.get(i).bar != null) {
            line.runs.remove(i);
            line.update();
         }
      }

      if(line.width <= avail) {
         return;
      }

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

         if(shorten(label, avail - (line.width - label.width), m)) {
            line.update();
            return true;
         }

         int prev = lastLabel(zone, i);
         line.runs.remove(zone.remove(i));
         int from = prev + 1;
         int at = i;

         // a direction or dot symbol led the label that goes
         while(at > from && leads(zone.get(at - 1))) {
            line.runs.remove(zone.remove(--at));
         }

         line.update();

         // kept marks drop from the end before an earlier label is cut; a key stays
         if(prev >= 0) {
            for(int j = lastMark(zone, from, at); j >= 0 && line.width > avail;
                j = lastMark(zone, from, at))
            {
               line.runs.remove(zone.remove(j));
               at--;

               while(j > from && leads(zone.get(j - 1))) {
                  line.runs.remove(zone.remove(--j));
                  at--;
               }

               line.update();
            }
         }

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

      // only symbols, badges and keys are left in the zone; a key stays
      for(int j = lastMark(zone, 0, zone.size()); j >= 0 && line.width > avail;
          j = lastMark(zone, 0, zone.size()))
      {
         line.runs.remove(zone.remove(j));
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

   // the line's runs that are not bars
   private static int unbarred(Line line) {
      int n = 0;

      for(Seg seg : line.runs) {
         if(seg.bar == null) {
            n++;
         }
      }

      return n;
   }

   /**
    * Gives the room a fitted line leaves to its Fill bars and trends, shared, the last taking
    * the remainder, and centres every bar on the line.
    * @param room the width the line may take, short of the lane's end or the lead.
    */
   static void placeBars(Line line, int room) {
      List<Seg> fills = new ArrayList<>();
      boolean bars = false;

      for(Seg seg : line.runs) {
         if(seg.bar != null) {
            bars = true;

            if(seg.bar.fixedWidth() <= 0) {
               fills.add(seg);
            }
         }
         else if(seg.trend != null && seg.trend.fixedWidth() <= 0) {
            fills.add(seg);
         }
      }

      if(!bars && fills.isEmpty()) {
         return;
      }

      int rest = room - line.width;

      if(rest > 0 && !fills.isEmpty()) {
         int each = rest / fills.size();

         for(int i = 0; i < fills.size(); i++) {
            fills.get(i).width += i == fills.size() - 1 ? rest - each * (fills.size() - 1) : each;
         }
      }

      line.update();

      // on the line's final height
      for(Seg seg : line.runs) {
         if(seg.bar != null) {
            seg.barTop = (line.height - seg.bar.height()) / 2;
         }
      }
   }

   // a direction or dot symbol belongs to the label after it; an info symbol to the one before
   private static boolean leads(Seg seg) {
      return isSymbol(seg) && seg.shape != SymbolShape.INFO;
   }

   // an icon fits and breaks as a symbol does
   private static boolean isSymbol(Seg seg) {
      return seg.kind == RunKind.SYMBOL || seg.kind == RunKind.ICON;
   }

   // the index of the zone's last run in [from, end) that may drop, or -1
   private static int lastMark(List<Seg> zone, int from, int end) {
      for(int i = end - 1; i >= from; i--) {
         if(zone.get(i).key == null) {
            return i;
         }
      }

      return -1;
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

   // the first of the label's steps that fits, else a cut one; false if none fits
   private static boolean shorten(Seg label, int room, TextMeasurer m) {
      ShortTexts texts = label.shortTexts;

      if(texts == null) {
         return cut(label, room, m);
      }

      for(String step : texts.steps()) {
         label.text = step;
         label.width = (int) Math.ceil(m.width(step, label.font));

         if(label.width <= room) {
            return true;
         }
      }

      return texts.cut() && cut(label, room, m);
   }

   // the longest prefix with a visible character, then the ellipsis; false if none fits
   private static boolean cut(Seg label, int room, TextMeasurer m) {
      String text = cutText(label.text, label.font, room, m);

      if(text == null) {
         return false;
      }

      label.text = text;
      label.width = (int) Math.ceil(m.width(text, label.font));
      return true;
   }

   /**
    * @return the longest prefix of the text with a visible character, then the ellipsis, that
    *         fits the room, or null if none does.
    */
   static String cutText(String full, Font font, int room, TextMeasurer m) {
      String text = null;
      int lo = 0;
      int hi = full.length() - 1;

      // width grows with the prefix
      while(lo <= hi) {
         int n = (lo + hi) >>> 1;
         String prefix = full.substring(0, n).stripTrailing();
         String candidate = prefix + RichTitleLayout.ELLIPSIS;
         int w = (int) Math.ceil(m.width(candidate, font));

         if(w <= room) {
            text = prefix.isEmpty() ? null : candidate;
            lo = n + 1;
         }
         else {
            hi = n - 1;
         }
      }

      return text;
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
