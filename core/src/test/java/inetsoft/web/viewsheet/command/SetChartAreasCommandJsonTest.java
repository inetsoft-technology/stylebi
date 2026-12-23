/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.web.viewsheet.command;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.uql.viewsheet.internal.richtitle.ResolvedRichTitle;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The chart-areas reply carries a rich title only for a chart that draws one.
 */
@Tag("core")
class SetChartAreasCommandJsonTest {
   @Test
   void aPlainReplyWritesNoRichTitle() {
      JsonNode json = MAPPER.valueToTree(minimal().build());

      assertFalse(json.has("richTitle"));
      assertEquals(PLAIN_KEYS, keys(json));
   }

   @Test
   void aRichReplyWritesIt() {
      ResolvedRichTitle title = new ResolvedRichTitle(240, new int[] { 240 }, new int[] { 20 },
                                                      List.of());
      title.setLaneHeight(28);

      JsonNode json = MAPPER.valueToTree(
         minimal().richTitle(title).richTitleSpoken("Sales Legend: East").build());

      assertEquals("Sales Legend: East", json.get("richTitleSpoken").asText());
      assertEquals(240, json.get("richTitle").get("width").asInt());
      assertEquals(28, json.get("richTitle").get("laneHeight").asInt());
      assertFalse(json.get("richTitle").get("shortened").asBoolean());
      title.setShortened(true);
      assertTrue(MAPPER.valueToTree(minimal().richTitle(title).build()).get("richTitle")
                    .get("shortened").asBoolean());
      Set<String> expected = new TreeSet<>(PLAIN_KEYS);
      expected.add("richTitle");
      expected.add("richTitleSpoken");
      assertEquals(expected, keys(json));
   }

   @Test
   void aReplyWithAFooterWritesIt() {
      ResolvedRichTitle footer = new ResolvedRichTitle(240, new int[] { 240 }, new int[] { 12 },
                                                       List.of());
      footer.setLaneHeight(12);

      JsonNode json = MAPPER.valueToTree(
         minimal().footer(footer).footerSpoken("Source: Billing").footerBand(16).build());

      assertEquals(12, json.get("footer").get("laneHeight").asInt());
      assertEquals("Source: Billing", json.get("footerSpoken").asText());
      assertEquals(16, json.get("footerBand").asInt());
      Set<String> expected = new TreeSet<>(PLAIN_KEYS);
      expected.addAll(List.of("footer", "footerSpoken", "footerBand"));
      assertEquals(expected, keys(json));
   }

   // the fields every reply sets, as the fallback replies do
   private static SetChartAreasCommand.Builder minimal() {
      SetChartAreasCommand.Builder builder = SetChartAreasCommand.builder();
      builder
         .invalid(false)
         .verticallyResizable(false)
         .horizontallyResizable(false)
         .maxHorizontalResize(1)
         .maxVerticalResize(1)
         .legendOption(0)
         .initialWidthRatio(1)
         .initialHeightRatio(1)
         .widthRatio(1)
         .heightRatio(1)
         .resized(false)
         .changedByScript(false)
         .completed(true)
         .noData(false);
      return builder;
   }

   private static Set<String> keys(JsonNode json) {
      Set<String> keys = new TreeSet<>();
      json.fieldNames().forEachRemaining(keys::add);
      return keys;
   }

   // the keys a reply wrote before it carried a rich title
   private static final Set<String> PLAIN_KEYS = new TreeSet<>(List.of(
      "invalid", "verticallyResizable", "horizontallyResizable", "maxHorizontalResize",
      "maxVerticalResize", "plot", "titles", "axes", "legends", "facets", "stringDictionary",
      "regionMetaDictionary", "legendsBounds", "contentBounds", "titleLane", "titleLaneHeight",
      "legendOption", "initialWidthRatio", "initialHeightRatio", "widthRatio", "heightRatio",
      "resized", "changedByScript", "completed", "noData"));
   private static final ObjectMapper MAPPER = new ObjectMapper();
}
