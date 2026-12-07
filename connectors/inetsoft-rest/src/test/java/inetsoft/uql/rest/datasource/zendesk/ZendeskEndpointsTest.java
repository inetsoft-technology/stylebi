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
package inetsoft.uql.rest.datasource.zendesk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.uql.rest.pagination.PaginationParamType;
import inetsoft.uql.rest.pagination.PaginationSpec;
import inetsoft.uql.rest.pagination.PaginationType;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Zendesk catalogue must use the paths, page types and parameters Zendesk's API actually
 * serves, must not list the two operations that are gone (End User, App Location), and must not
 * name a lookup endpoint that does not exist.
 */
class ZendeskEndpointsTest {
   @Test
   void correctedSuffixesAndPageTypes() throws Exception {
      assertEquals("/api/v2/group_memberships/{Membership ID}.json",
                   endpoint("Support Group Membership").path("suffix").asText());
      assertEquals("/api/v2/user_fields/{Field ID}/options/{Option ID}.json",
                   endpoint("Support User Field Option").path("suffix").asText());
      assertEquals("/api/v2/apps/installations/job_statuses/{Job ID}.json",
                   endpoint("Support App Installation Status").path("suffix").asText());
      assertEquals("/api/v2/oauth/global_clients.json",
                   endpoint("Support Authorized Global Clients").path("suffix").asText());
      assertEquals("/api/v2/routing/requirements/fulfilled.json?ticket_ids={Ticket IDs}",
                   endpoint("Support Tickets Fulfilled by Current User").path("suffix").asText());
      assertTrue(endpoint("Help Desk Post Search").path("suffix").asText()
                    .startsWith("/api/v2/help_center/community_posts/search.json?query="));
      assertEquals("/api/v2/help_center/sections/{Section ID}/translations.json",
                   endpoint("Help Desk Translations for Section").path("suffix").asText());
      assertEquals("/api/v2/help_center/sections/{Section ID}/translations/missing.json",
                   endpoint("Help Desk Missing Translations for Section").path("suffix").asText());
      assertEquals("link", endpoint("Support Ticket Metrics").path("pageType").asText());
      assertEquals("link", endpoint("Talk Agents Activity Statistics").path("pageType").asText());
      assertEquals("cursor-before", endpoint("Support Trigger Revisions").path("pageType").asText());
   }

   @Test
   void doesNotListRemovedEndpoints() throws Exception {
      Set<String> removed = Set.of("Support End User", "Support App Location");

      for(JsonNode endpoint : endpoints()) {
         String name = endpoint.path("name").asText();
         String suffix = endpoint.path("suffix").asText();
         assertFalse(removed.contains(name), name);
         assertFalse(suffix.contains("/end_users/"), name);
         assertFalse(suffix.startsWith("/api/v2/apps/locations/{"), name);

         for(JsonNode lookup : endpoint.path("lookups")) {
            for(JsonNode target : lookup.path("endpoints")) {
               assertFalse(removed.contains(target.asText()), name + " -> " + target.asText());
            }
         }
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
   void cursorBeforeFollowsBeforeUrl() {
      ZendeskQuery query = new ZendeskQuery();
      ZendeskEndpoint endpoint = new ZendeskEndpoint();
      endpoint.setPageType("cursor-before");
      query.updatePagination(endpoint);
      PaginationSpec spec = query.getPaginationSpec();
      assertEquals(PaginationType.LINK_ITERATION, spec.getType());
      assertEquals(PaginationParamType.JSON_PATH, spec.getLinkParam().getType());
      assertEquals("$.before_url", spec.getLinkParam().getValue());
   }

   private JsonNode endpoint(String name) throws Exception {
      for(JsonNode endpoint : endpoints()) {
         if(name.equals(endpoint.path("name").asText())) {
            return endpoint;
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
