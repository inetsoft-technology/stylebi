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
package inetsoft.uql.rest.datasource.hubspot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HubSpot shut down the Marketing Calendar API (2023-08-31), the Ecommerce Bridge API
 * (2023-02-28) and the v1 Marketing Emails API (2025-11-01), so every call to those routes
 * answers 404. endpoints.json must not list them, and Bundle.properties must not keep labels
 * for the removed endpoints.
 */
class HubSpotEndpointsTest {
   private static final String[] RETIRED_ROUTES = {
      "/calendar/v1/events", "/extensions/ecomm/v2", "/marketing-emails/v1",
      "lifecyclestages"
   };

   private static final String[] REMOVED_NAMES = {
      "Calendar Events", "Calendar Social  Events", "Calendar Task Events",
      "Contacts Lifecycle Stage Metrics", "Ecommerce Settings", "Stores", "Store Details",
      "App Sync Errors", "Account Sync Errors", "App Account Sync Errors",
      "Object Sync Status", "Marketing Emails", "Marketing Email Revisions",
      "Marketing Email Statistics", "Marketing Emails Statistics",
      "If Email Has Buffered Changes"
   };

   @Test
   void doesNotListEndpointsOnRetiredRouteFamilies() throws Exception {
      JsonNode endpoints = loadEndpoints();
      assertTrue(endpoints.size() > 0);

      for(JsonNode endpoint : endpoints) {
         String name = endpoint.path("name").asText();
         String suffix = endpoint.path("suffix").asText();

         for(String route : RETIRED_ROUTES) {
            assertFalse(suffix.contains(route), name + " uses retired route " + route);
         }

         for(String removed : REMOVED_NAMES) {
            assertFalse(name.equals(removed), "removed endpoint is listed again: " + name);
         }
      }
   }

   @Test
   void noLookupTargetsARemovedEndpoint() throws Exception {
      List<String> names = new ArrayList<>();

      for(JsonNode endpoint : loadEndpoints()) {
         names.add(endpoint.path("name").asText());
      }

      for(JsonNode endpoint : loadEndpoints()) {
         for(JsonNode lookup : endpoint.path("lookups")) {
            String target = lookup.path("endpoint").asText(null);

            if(target != null) {
               assertTrue(names.contains(target), endpoint.path("name").asText() +
                  " has a lookup to a missing endpoint: " + target);
            }
         }
      }
   }

   /**
    * A lookup's jsonPath is evaluated against the whole response of its parent endpoint and
    * must select the parent's row objects, so it has to resolve against the parent's
    * responseSchema, and the lookup key has to be a field of those rows (names are
    * case-sensitive).
    */
   @Test
   void lookupPathsAndKeysResolveAgainstTheParentResponse() throws Exception {
      List<String> problems = new ArrayList<>();

      for(JsonNode endpoint : loadEndpoints()) {
         JsonNode schema = endpoint.path("responseSchema");
         String name = endpoint.path("name").asText();

         if(schema.isMissingNode() || schema.isNull()) {
            continue;
         }

         for(JsonNode lookup : endpoint.path("lookups")) {
            String path = lookup.path("jsonPath").asText("");
            String key = lookup.path("key").asText("");
            String label = name + " -> " + lookup.path("endpoint").asText();

            if(!path.startsWith("$.")) {
               continue;
            }

            JsonNode rows = schema;

            for(String step : path.substring(2).split("[.]")) {
               boolean array = step.endsWith("[*]");
               String property = array ? step.substring(0, step.length() - 3) : step;

               if(!property.isEmpty()) {
                  rows = rows.isObject() ? rows.path(property) : null;
               }

               if(array) {
                  rows = rows != null && rows.isArray() && rows.size() > 0 ? rows.get(0) : null;
               }

               if(rows == null || rows.isMissingNode()) {
                  break;
               }
            }

            if(rows == null || rows.isMissingNode() || !rows.isObject()) {
               problems.add(label + ": jsonPath " + path +
                  " does not select the rows of the parent's responseSchema");
            }
            else if(!rows.has(key)) {
               problems.add(label + ": key '" + key + "' is not a field of the rows at " + path);
            }
         }
      }

      assertTrue(problems.isEmpty(), String.join(System.lineSeparator(), problems));
   }

   @Test
   void bundleHasNoLabelsForRemovedEndpoints() throws Exception {
      Properties bundle = new Properties();

      try(InputStream in = getClass().getResourceAsStream("Bundle.properties")) {
         assertNotNull(in);
         bundle.load(in);
      }

      assertFalse(bundle.isEmpty());

      for(String removed : REMOVED_NAMES) {
         assertFalse(bundle.containsKey(removed), "orphan Bundle label: " + removed);
      }
   }

   private JsonNode loadEndpoints() throws Exception {
      try(InputStream in = getClass().getResourceAsStream("endpoints.json")) {
         assertNotNull(in);
         return new ObjectMapper().readTree(in).path("endpoints");
      }
   }
}
