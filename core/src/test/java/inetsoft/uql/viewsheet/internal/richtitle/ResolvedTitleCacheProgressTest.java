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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class ResolvedTitleCacheProgressTest {
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final Color FILL = new Color(0x0490FF);
   private static final Color TRACK = new Color(0xE4E3E0);
   private static final ProgressBar BAR = new ProgressBar(0, 40, 8, TRACK, 0.72);

   @Test
   void progressContentCarriesItsBar() {
      RunContent content = RunContent.progress(F12, FILL, BAR);
      assertEquals(RunKind.PROGRESS, content.getKind());
      assertEquals(FILL, content.getColor());
      assertEquals(F12, content.getFont());
      assertSame(BAR, content.getProgress());
      assertNull(content.getText());
      assertNull(content.getFill());
      assertNull(content.getShape());
      assertFalse(content.isValueRun());

      assertNull(new RunContent("Revenue", F12, Color.BLACK).getProgress());
      assertNull(RunContent.symbol(SymbolShape.UP, F12, Color.BLACK).getProgress());
      assertNull(RunContent.badge("OK", F12, Color.BLACK, Color.WHITE, null).getProgress());
      assertNull(RunContent.value("72%", null, F12, Color.BLACK, 9).getProgress());
      assertNull(RunContent.info(F12, Color.BLACK, "tip", null).getProgress());
      assertNull(RunContent.key(F12, Color.BLACK, KeyEntries.NONE, "+{0} more").getProgress());
   }

   @Test
   void theBarIsPartOfTheContentsEquality() {
      RunContent a = RunContent.progress(F12, FILL, BAR);
      RunContent b = RunContent.progress(F12, FILL, new ProgressBar(0, 40, 8, TRACK, 0.72));
      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());

      for(RunContent other : variants()) {
         assertNotEquals(a, other, describe(other));
      }

      assertNotEquals(a, new RunContent(null, F12, FILL));
   }

   @Test
   void aChangedBarMissesTheCache() {
      ResolvedTitleCache cache = new ResolvedTitleCache();
      RichTitle rt = new RichTitle();
      int[] runs = { 0 };
      Map<String, RunContent> base = Map.of("r1", RunContent.progress(F12, FILL, BAR));

      get(cache, rt, base, runs);
      get(cache, rt, Map.of("r1", RunContent.progress(F12, FILL,
                                                      new ProgressBar(0, 40, 8, TRACK, 0.72))),
          runs);
      assertEquals(1, runs[0], "an equal bar hits");

      for(RunContent other : variants()) {
         int before = runs[0];
         get(cache, rt, Map.of("r1", other), runs);
         assertEquals(before + 1, runs[0], describe(other));
         // the base is evicted by the cache's capacity, so compare with a fresh cache
         ResolvedTitleCache fresh = new ResolvedTitleCache();
         int[] count = { 0 };
         get(fresh, rt, base, count);
         get(fresh, rt, Map.of("r1", other), count);
         assertEquals(2, count[0], describe(other));
      }
   }

   @Test
   void theFractionStaysWithinZeroAndOne() {
      assertEquals(1, new ProgressBar(0, 40, 8, TRACK, 1.5).fraction());
      assertEquals(0, new ProgressBar(0, 40, 8, TRACK, -0.2).fraction());
      assertEquals(0, new ProgressBar(0, 40, 8, TRACK, Double.NaN).fraction());
      assertEquals(0, new ProgressBar(0, 40, 8, TRACK, Double.POSITIVE_INFINITY).fraction());
      assertEquals(0, new ProgressBar(0, 40, 8, TRACK, Double.NEGATIVE_INFINITY).fraction());
      assertEquals(0.5, new ProgressBar(0, 40, 8, TRACK, 0.5).fraction());
      assertEquals(new ProgressBar(96, 96, 8, TRACK, 1),
                   new ProgressBar(96, 96, 8, TRACK, 1.2), "both draw a full bar");
   }

   // contents that differ from the base in one part of the bar each
   private static List<RunContent> variants() {
      return List.of(
         RunContent.progress(F12, FILL, new ProgressBar(0, 40, 8, TRACK, 0.73)),
         RunContent.progress(F12, FILL, new ProgressBar(0, 40, 8, TRACK, 0)),
         RunContent.progress(F12, new Color(0xFFB000), BAR),
         RunContent.progress(F12, FILL, new ProgressBar(0, 40, 8, new Color(0x3D3B41), 0.72)),
         RunContent.progress(F12, FILL, new ProgressBar(0, 40, 12, TRACK, 0.72)),
         RunContent.progress(F12, FILL, new ProgressBar(96, 96, 8, TRACK, 0.72)),
         RunContent.progress(F12, FILL, new ProgressBar(0, 32, 8, TRACK, 0.72)),
         RunContent.progress(new Font("Dialog", Font.PLAIN, 16), FILL, BAR));
   }

   private static String describe(RunContent content) {
      return content.getColor() + " " + content.getFont().getSize() + " " + content.getProgress();
   }

   private static void get(ResolvedTitleCache cache, RichTitle rt,
                           Map<String, RunContent> content, int[] runs)
   {
      cache.get(rt, content, null, 300, 0, 0, false, 0, () -> {
         runs[0]++;
         return new ResolvedRichTitle(60, new int[] { 60 }, new int[] { 14 }, List.of());
      });
   }
}
