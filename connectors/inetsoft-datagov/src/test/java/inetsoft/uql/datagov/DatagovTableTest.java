/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.uql.datagov;

import org.junit.jupiter.api.Test;

import javax.json.*;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatagovTableTest {
   @Test
   void calendarDateKeepsSeconds() throws Exception {
      JsonObject json = Json.createObjectBuilder()
         .add("meta", Json.createObjectBuilder().add("view", Json.createObjectBuilder()
            .add("columns", Json.createArrayBuilder().add(Json.createObjectBuilder()
               .add("name", "created").add("dataTypeName", "calendar_date")))))
         .add("data", Json.createArrayBuilder()
            .add(Json.createArrayBuilder().add("2025-08-03T04:27:57"))
            .add(Json.createArrayBuilder().add("2025-08-03T13:45:30"))
            .add(Json.createArrayBuilder().add("2025-08-03T08:05:59")))
         .build();

      DatagovTable table = new DatagovTable(json, 0, new DatagovQuery());
      String[] expected = { "04:27:57", "13:45:30", "08:05:59" };
      SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss");

      for(String exp : expected) {
         assertTrue(table.next());
         Object val = table.getObject(0);
         assertTrue(val instanceof Date, "parsed as date: " + val);
         assertEquals(exp, fmt.format((Date) val));
      }
   }

   private static JsonObject epochJson(String type, String name, JsonArrayBuilder rows) {
      return Json.createObjectBuilder()
         .add("meta", Json.createObjectBuilder().add("view", Json.createObjectBuilder()
            .add("columns", Json.createArrayBuilder().add(Json.createObjectBuilder()
               .add("name", name).add("dataTypeName", type)))))
         .add("data", rows).build();
   }

   @Test
   void epochSecondsDateBecomesUtcDateAndNullStaysNull() throws Exception {
      JsonObject json = epochJson("date", "date", Json.createArrayBuilder()
         .add(Json.createArrayBuilder().add(1609459200))
         .add(Json.createArrayBuilder().add(JsonValue.NULL))
         .add(Json.createArrayBuilder().add(1640995200L)));

      DatagovTable table = new DatagovTable(json, 0, new DatagovQuery());
      assertTrue(table.next());
      assertEquals(Date.from(Instant.parse("2021-01-01T00:00:00Z")), table.getObject(0));
      assertEquals(Date.class, table.getType(0));
      assertTrue(table.next());
      assertNull(table.getObject(0));
      assertTrue(table.next());
      assertEquals(Date.from(Instant.parse("2022-01-01T00:00:00Z")), table.getObject(0));
   }

   @Test
   void epochSecondsSystemColumnsBecomeDates() throws Exception {
      for(String name : new String[] { "created_at", "updated_at" }) {
         JsonObject json = epochJson("meta_data", name,
            Json.createArrayBuilder().add(Json.createArrayBuilder().add(1609459200)));
         DatagovTable table = new DatagovTable(json, 0, new DatagovQuery());
         assertTrue(table.next());
         assertEquals(Date.from(Instant.parse("2021-01-01T00:00:00Z")), table.getObject(0), name);
      }

      // position is a plain number, not epoch seconds
      JsonObject json = epochJson("meta_data", "position",
         Json.createArrayBuilder().add(Json.createArrayBuilder().add(7)));
      DatagovTable table = new DatagovTable(json, 0, new DatagovQuery());
      assertTrue(table.next());
      assertEquals(new java.math.BigDecimal(7), table.getObject(0));
   }

   /** Bug #82648: the 2021 monthly totals of sj3k-gzyx, summed from converted dates. */
   @Test
   void fixtureRowsSumByUtcMonthToTheReportedTotals() throws Exception {
      JsonArray pairs;

      try(java.io.InputStream in = getClass().getResourceAsStream("socrata-epoch-date-2021.json");
          JsonReader reader = Json.createReader(in))
      {
         pairs = reader.readArray();
      }

      JsonArrayBuilder rows = Json.createArrayBuilder();

      for(JsonValue v : pairs) {
         rows.add(Json.createArrayBuilder().add(v.asJsonArray().get(0))
                     .add(v.asJsonArray().get(1)));
      }

      JsonObject json = Json.createObjectBuilder()
         .add("meta", Json.createObjectBuilder().add("view", Json.createObjectBuilder()
            .add("columns", Json.createArrayBuilder()
               .add(Json.createObjectBuilder().add("name", "date").add("dataTypeName", "date"))
               .add(Json.createObjectBuilder().add("name", "ili_pne_admit")
                       .add("dataTypeName", "number")))))
         .add("data", rows).build();

      DatagovTable table = new DatagovTable(json, 0, new DatagovQuery());
      Map<Integer, Double> sums = new TreeMap<>();

      while(table.next()) {
         Date d = (Date) table.getObject(0);
         int month = d.toInstant().atZone(ZoneOffset.UTC).getMonthValue();
         sums.merge(month, ((Number) table.getObject(1)).doubleValue(), Double::sum);
      }

      assertEquals(Map.of(1, 7975.0, 2, 7392.0, 3, 6570.0, 4, 4670.0, 5, 2695.0, 6, 899.0), sums);
   }
}
