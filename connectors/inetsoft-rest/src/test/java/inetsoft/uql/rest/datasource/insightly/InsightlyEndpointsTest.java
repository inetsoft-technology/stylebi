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
package inetsoft.uql.rest.datasource.insightly;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Offline checks that the Insightly v3.0 endpoint suffixes only use routes the API serves.
 */
class InsightlyEndpointsTest {
   @Test
   void recordTypeTagsRequiresRecordType() throws IOException {
      String suffix = suffixOf("Record Type Tags");
      assertTrue(suffix.contains("record_type={Record Type}"), suffix);
      assertFalse(suffix.contains("{Record Type?}"), suffix);
   }

   @Test
   void customFieldUsesSearchRouteNotObjectRoute() throws IOException {
      String suffix = suffixOf("Custom Field");
      assertEquals("/v3.0/CustomFields/Search?field_name={Field Name}", suffix);
   }

   private String suffixOf(String name) throws IOException {
      try(InputStream in = getClass().getResourceAsStream(
         "/inetsoft/uql/rest/datasource/insightly/endpoints.json"))
      {
         assertNotNull(in);
         JsonNode root = new ObjectMapper().readTree(in);
         JsonNode list = root.isArray() ? root : root.get("endpoints");

         for(JsonNode node : list) {
            if(name.equals(node.get("name").asText())) {
               return node.get("suffix").asText();
            }
         }
      }

      fail("Endpoint not found: " + name);
      return null;
   }
}
