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
package inetsoft.uql.rest.datasource.twilio;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Usage Records declares, on its Start Date only, that Twilio also resolves a day offset from
 * today ({@code -3days}); the other date parameters of the catalogue do not.
 */
class TwilioEndpointsTest {
   @Test
   void usageRecordsStartDateDeclaresADayOffset() throws Exception {
      String suffix = suffix("Usage Records");

      assertTrue(suffix.contains("StartDate={Start Date?:YYYY-MM-DD|-Ndays}"), suffix);
      // no evidence that End Date takes an offset, so it stays a plain date
      assertTrue(suffix.contains("EndDate={End Date?:YYYY-MM-DD}"), suffix);
   }

   @Test
   void noOtherEndpointDeclaresADayOffset() throws Exception {
      for(JsonNode endpoint : endpoints()) {
         if(!"Usage Records".equals(endpoint.path("name").asText())) {
            assertFalse(endpoint.path("suffix").asText().contains("-Ndays"),
                        endpoint.path("name").asText());
         }
      }
   }

   private String suffix(String name) throws Exception {
      for(JsonNode endpoint : endpoints()) {
         if(name.equals(endpoint.path("name").asText())) {
            return endpoint.path("suffix").asText();
         }
      }

      throw new AssertionError("No endpoint named " + name);
   }

   private JsonNode endpoints() throws Exception {
      try(InputStream in = getClass().getResourceAsStream("endpoints.json")) {
         assertNotNull(in);
         JsonNode endpoints = new ObjectMapper().readTree(in).path("endpoints");
         assertTrue(endpoints.size() > 0);
         return endpoints;
      }
   }
}
