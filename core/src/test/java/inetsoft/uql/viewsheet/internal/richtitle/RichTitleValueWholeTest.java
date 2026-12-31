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

import java.util.*;

import static inetsoft.uql.viewsheet.internal.richtitle.IconTrendTitle.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A value in a Fill column of a host that never shows part of it: whole, smaller, compact, an
 * ellipsis or nothing. Other hosts let the column's edge cut it.
 */
@Tag("core")
class RichTitleValueWholeTest {
   private static final String ELLIPSIS = RichTitleLayout.ELLIPSIS;

   @Test
   void aValueIsNeverCutInAFillColumn() {
      titles().forEach((name, title) -> {
         for(int lead : new int[] { 0, 40 }) {
            Set<String> seen = new HashSet<>();

            for(int width = 300; width > 0; width--) {
               String at = name + " at " + width + ", lead " + lead;

               for(Shown value : values(title.layout(width, lead, 0, true))) {
                  assertTrue(List.of(VALUE, COMPACT, ELLIPSIS).contains(value.text()),
                             at + ": " + value.text());
                  assertTrue(value.end() <= value.room(), at + ": past its cell");
                  seen.add(value.text());
               }
            }

            assertEquals(Set.of(VALUE, COMPACT, ELLIPSIS), seen, name + ", lead " + lead);
         }
      });
   }

   private static Map<String, IconTrendTitle> titles() {
      Map<String, IconTrendTitle> titles = new LinkedHashMap<>();
      titles.put("alone", new IconTrendTitle("F").cell(0, 0).value());
      titles.put("with a unit", new IconTrendTitle("F").cell(0, 0).value().text(" h"));
      titles.put("with a badge", new IconTrendTitle("F").cell(0, 0).value().badge());
      titles.put("with an icon", new IconTrendTitle("F").cell(0, 0).icon(true).value());
      titles.put("wrapping",
                 new IconTrendTitle("F").cell(0, 0).text("Revenue of").value().wrap());
      titles.put("beside an Auto column",
                 new IconTrendTitle("FA").cell(0, 0).value().cell(0, 1).text("Q3"));
      titles.put("across both columns", new IconTrendTitle("AF").cell(0, 0, 1, 2).value()
         .cell(1, 0).text("a").cell(1, 1).text("b"));
      return titles;
   }

   @Test
   void theFormsAValueTakes() {
      IconTrendTitle title = titles().get("alone");
      assertEquals(VALUE, text(title.layout(42, 0, 0, true), 0, 0));
      assertEquals(COMPACT, text(title.layout(41, 0, 0, true), 0, 0));
      assertEquals(COMPACT, text(title.layout(36, 0, 0, true), 0, 0));
      assertEquals(ELLIPSIS, text(title.layout(35, 0, 0, true), 0, 0));
      assertEquals(ELLIPSIS, text(title.layout(6, 0, 0, true), 0, 0));
      assertEquals("", text(title.layout(5, 0, 0, true), 0, 0));
   }

   @Test
   void theHeightStaysWhileTheValueGivesWay() {
      IconTrendTitle title = titles().get("with a unit");
      int height = title.layout(300, 0, 0, true).getContentHeight();

      for(int width = 299; width > 0; width--) {
         assertEquals(height, title.layout(width, 0, 0, true).getContentHeight());
      }
   }

   @Test
   void anotherHostsValueIsCutByTheColumn() {
      IconTrendTitle title = titles().get("alone");

      for(int width = 1; width < 36; width++) {
         ResolvedRichTitle resolved = title.layout(width);
         assertEquals(COMPACT, text(resolved, 0, 0));
         assertTrue(resolved.isShortened());
         assertEquals(COMPACT, text(RichTitleLayout.layout(
            title.title, title.content, width, new FakeTextMeasurer()), 0, 0));
      }
   }

   @Test
   void anAutoColumnIsTheSameForBothHosts() {
      IconTrendTitle title =
         new IconTrendTitle("AA").cell(0, 0).text("Revenue").cell(0, 1).value().badge();

      for(int width = 1; width < 300; width++) {
         assertEquals(values(title.layout(width)), values(title.layout(width, 0, 0, true)));
      }
   }

   private record Shown(String text, int end, int room) {
   }

   private static List<Shown> values(ResolvedRichTitle title) {
      List<Shown> values = new ArrayList<>();

      for(ResolvedCell cell : title.getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               if(run.getText().startsWith("$") || ELLIPSIS.equals(run.getText())) {
                  values.add(new Shown(run.getText(), line.getX() + run.getX() + run.getWidth(),
                                       cell.getWidth()));
               }
            }
         }
      }

      return values;
   }
}
