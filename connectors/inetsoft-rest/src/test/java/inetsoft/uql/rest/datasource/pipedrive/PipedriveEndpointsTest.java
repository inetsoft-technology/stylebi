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
package inetsoft.uql.rest.datasource.pipedrive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.uql.tabular.RestParameter;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Pipedrive catalogue must not list operations Pipedrive's API no longer has, must not
 * name a lookup endpoint that does not exist, serves Goals under /api/v1, and describes the
 * Recent Changes timestamp in the format Pipedrive documents.
 */
class PipedriveEndpointsTest {
   @Test
   void doesNotListRemovedEndpoints() throws Exception {
      Set<String> removed = Set.of("Global Messages", "Sub-roles", "Blacklisted Email Addresses");

      for(JsonNode endpoint : endpoints()) {
         String name = endpoint.path("name").asText();
         String suffix = endpoint.path("suffix").asText();
         assertFalse(removed.contains(name), name);
         assertFalse(suffix.contains("/globalMessages"), name);
         assertFalse(suffix.endsWith("/roles/{Role ID}/roles"), name);
         assertFalse(suffix.contains("/blacklistedEmails"), name);
      }
   }

   @Test
   void everyLookupNamesAnExistingEndpoint() throws Exception {
      Set<String> names = new HashSet<>();

      for(JsonNode endpoint : endpoints()) {
         names.add(endpoint.path("name").asText());
      }

      for(JsonNode endpoint : endpoints()) {
         for(JsonNode lookup : endpoint.path("lookups")) {
            for(JsonNode target : lookup.path("endpoints")) {
               assertTrue(names.contains(target.asText()),
                          endpoint.path("name").asText() + " -> " + target.asText());
            }

            if(lookup.has("endpoint")) {
               assertTrue(names.contains(lookup.path("endpoint").asText()),
                          endpoint.path("name").asText() + " -> " + lookup.path("endpoint"));
            }
         }
      }
   }

   @Test
   void goalsEndpointsUseApiV1Prefix() throws Exception {
      assertTrue(suffix("Goals").startsWith("/api/v1/goals/find?"), suffix("Goals"));
      assertTrue(suffix("Goal Result").startsWith("/api/v1/goals/{Goal ID}/results?"),
                 suffix("Goal Result"));
   }

   @Test
   void recentChangesTimestampIsDescribedAsDateAndTime() throws Exception {
      Matcher m = Pattern.compile("since_timestamp=([{][^}]+[}])").matcher(suffix("Recent Changes"));
      assertTrue(m.find(), suffix("Recent Changes"));
      RestParameter param = RestParameter.fromToken(m.group(1));
      assertEquals("Since Timestamp", param.getName());
      assertEquals("YYYY-MM-DD HH:MM:SS", param.getPlaceholder());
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
