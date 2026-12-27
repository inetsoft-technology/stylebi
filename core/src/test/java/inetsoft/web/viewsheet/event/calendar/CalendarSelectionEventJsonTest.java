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
package inetsoft.web.viewsheet.event.calendar;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Deserializes the JSON the portal client sends for the Date field commit, the way the
 * message controller does (Bug #85437). The Date field has no month position, so it sends
 * currentDate1 and currentDate2 as null.
 */
@Tag("core")
class CalendarSelectionEventJsonTest {
   private final ObjectMapper mapper = new ObjectMapper();

   @Test
   void dateFieldQuickRangeWithNullPositions() throws Exception {
      String json = "{\"dates\":[\"2024-8-1\",\"2024-8-7\"],\"currentDate1\":null," +
         "\"currentDate2\":null,\"quickRange\":\"last7days\"}";
      CalendarSelectionEvent event = mapper.readValue(json, CalendarSelectionEvent.class);

      assertNull(event.getCurrentDate1());
      assertNull(event.getCurrentDate2());
      assertEquals("last7days", event.getQuickRange());
      assertArrayEquals(new String[] {"2024-8-1", "2024-8-7"}, event.getDates());
   }

   @Test
   void dateFieldSingleDateWithoutPositionKeys() throws Exception {
      CalendarSelectionEvent event =
         mapper.readValue("{\"dates\":[\"2024-8-1\"]}", CalendarSelectionEvent.class);

      assertNull(event.getCurrentDate1());
      assertNull(event.getQuickRange());
   }

   @Test
   void classicEventKeepsItsPositions() throws Exception {
      String json = "{\"dates\":[\"2024-8-1\"],\"currentDate1\":\"2024-8\"," +
         "\"currentDate2\":\"2024-9\",\"eventSource\":\"x\"}";
      CalendarSelectionEvent event = mapper.readValue(json, CalendarSelectionEvent.class);

      assertEquals("2024-8", event.getCurrentDate1());
      assertEquals("2024-9", event.getCurrentDate2());
   }
}
