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

import static org.junit.jupiter.api.Assertions.*;

/**
 * An icon's or a trend's content is part of the key of a kept title, so a changed one is drawn.
 */
@Tag("core")
class ResolvedTitleCacheIconTrendTest {
   private static final Font F12 = new Font("Dialog", Font.PLAIN, 12);
   private static final Color INK = new Color(0x0490FF);

   @Test
   void aRunCarriesOnlyItsOwnContent() {
      RunContent icon = icon(IconShape.MAIL, 16, 26, INK);
      assertEquals(RunKind.ICON, icon.getKind());
      assertEquals(INK, icon.getColor());
      assertEquals(F12, icon.getFont());
      assertSame(IconShape.MAIL, icon.getIcon().shape());
      assertNull(icon.getTrend());
      assertNull(icon.getText());

      RunContent trend = trend(spec(1, 2));
      assertEquals(RunKind.TREND, trend.getKind());
      assertEquals(INK, trend.getColor());
      assertEquals(F12, trend.getFont());
      assertEquals(spec(1, 2), trend.getTrend());
      assertNull(trend.getIcon());
      assertNull(trend.getProgress());

      RunContent text = new RunContent("Revenue", F12, INK);
      assertNull(text.getIcon());
      assertNull(text.getTrend());
   }

   @Test
   void aChangedIconMissesTheCache() {
      assertEveryChangeCounts(icon(IconShape.MAIL, 16, 26, INK),
                              icon(IconShape.MAIL, 16, 26, INK), List.of(
         icon(IconShape.BELL, 16, 26, INK), icon(IconShape.MAIL, 18, 26, INK),
         icon(IconShape.MAIL, 16, 16, INK), icon(IconShape.MAIL, 16, 26, null),
         icon(IconShape.MAIL, 16, 26, Color.RED),
         RunContent.icon(F12, Color.RED, new IconGlyph(IconShape.MAIL, 16, 26, INK)),
         RunContent.icon(F12, INK, null)));
   }

   @Test
   void aChangedTrendMissesTheCache() {
      TrendPoints points = points(1, 2);
      TrendRun.Type line = TrendRun.Type.LINE;

      assertEveryChangeCounts(trend(spec(1, 2)), trend(spec(1, 2)), List.of(
         trend(spec(2, 1)), trend(spec(1, 2, 3)),
         trend(new TrendSpec(points, TrendRun.Type.AREA, true, 0, 40, 32, 1)),
         trend(new TrendSpec(points, line, false, 0, 40, 32, 1)),
         trend(new TrendSpec(points, line, true, 96, 40, 32, 1)),
         trend(new TrendSpec(points, line, true, 0, 80, 32, 1)),
         trend(new TrendSpec(points, line, true, 0, 40, 64, 1)),
         trend(new TrendSpec(points, line, true, 0, 40, 32, 2)),
         RunContent.trend(F12, Color.RED, spec(1, 2)), trend(null)));
   }

   @Test
   void barsHaveNoEndDot() {
      assertFalse(new TrendSpec(points(1, 2), TrendRun.Type.BARS, true, 0, 40, 32, 1).endDot());
      assertTrue(new TrendSpec(points(1, 2), TrendRun.Type.AREA, true, 0, 40, 32, 1).endDot());
   }

   private static void assertEveryChangeCounts(RunContent base, RunContent same,
                                               List<RunContent> changes)
   {
      assertEquals(base, same);
      assertEquals(base.hashCode(), same.hashCode());
      assertEquals(1, layouts(base, same), "an equal content hits");

      for(int i = 0; i < changes.size(); i++) {
         RunContent change = changes.get(i);
         assertNotEquals(base, change, "change " + i);
         assertNotEquals(change, base, "change " + i);
         assertNotEquals(base.hashCode(), change.hashCode(), "change " + i);
         assertEquals(2, layouts(base, change), "change " + i);
      }
   }

   // how often two contents, one after the other, are laid out
   private static int layouts(RunContent first, RunContent second) {
      ResolvedTitleCache cache = new ResolvedTitleCache();
      RichTitle title = new RichTitle();
      int[] count = { 0 };

      for(RunContent content : List.of(first, second)) {
         cache.get(title, Map.of("r1", content), null, 300, 0, 0, false, 0, () -> {
            count[0]++;
            return new ResolvedRichTitle(60, new int[] { 60 }, new int[] { 14 }, List.of());
         });
      }

      return count[0];
   }

   private static RunContent icon(IconShape shape, int size, int box, Color tint) {
      return RunContent.icon(F12, INK, new IconGlyph(shape, size, box, tint));
   }

   private static RunContent trend(TrendSpec spec) {
      return RunContent.trend(F12, INK, spec);
   }

   private static TrendSpec spec(double... values) {
      return new TrendSpec(points(values), TrendRun.Type.LINE, true, 0, 40, 32, 1);
   }

   private static TrendPoints points(double... values) {
      return new TrendPoints(Arrays.stream(values).boxed().toList(), null);
   }
}
