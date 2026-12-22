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
package inetsoft.uql.rest.datasource.harvest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Harvest reports {@code weekly_capacity} in seconds, not hours. The only text a chat or plugin
 * reads for an endpoint is its description, so every endpoint that exposes the field must say the
 * unit, or 144000 is reported as 144000 hours.
 */
class HarvestCapacityUnitTest {
   // "capacity" and "seconds" in one sentence (no period between them)
   private static final Pattern CAPACITY_IN_SECONDS = Pattern.compile(
      "\\bcapacity\\b[^.]*\\bseconds?\\b|\\bseconds?\\b[^.]*\\bcapacity\\b",
      Pattern.CASE_INSENSITIVE);

   @Test
   void descriptionsStateThatWeeklyCapacityIsInSeconds() throws Exception {
      JsonNode root;

      try(InputStream input = HarvestCapacityUnitTest.class.getResourceAsStream(
         "/inetsoft/uql/rest/datasource/harvest/endpoints.json")) {
         assertNotNull(input);
         root = new ObjectMapper().readTree(input);
      }

      int checked = 0;

      for(JsonNode endpoint : root.get("endpoints")) {
         String name = endpoint.get("name").asText();

         if(!endpoint.toString().contains("weekly_capacity")) {
            continue;
         }

         checked++;
         String description = endpoint.get("description").asText();
         assertTrue(CAPACITY_IN_SECONDS.matcher(description).find(),
                    name + " exposes weekly_capacity but its description does not say it is in " +
                       "seconds: " + description);
         assertTrue(description.contains("3600"),
                    name + " description should say to divide by 3600 for hours: " + description);
      }

      assertEquals(3, checked, "Company, Users and User expose weekly_capacity");
   }
}
