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
package inetsoft.uql.rest.datasource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bug #83622, the Zoho CRM Type hints must list values that the Zoho API accepts. Reads
 * endpoints.json directly, so no Spring context.
 */
class ZohoCrmEndpointChoicesTest {
   @Test
   void deletedRecordsTypeChoicesAreLowercase() throws Exception {
      assertEquals(List.of("all", "recycle", "permanent"), typeChoices("Deleted Records"));
   }

   @Test
   void usersTypeChoicesAreTheRealZohoTypes() throws Exception {
      List<String> choices = typeChoices("Users");
      assertFalse(choices.contains("..."), "literal ellipsis in " + choices);
      assertEquals(
         List.of("AllUsers", "ActiveUsers", "DeactiveUsers", "ConfirmedUsers",
                 "NotConfirmedUsers", "DeletedUsers", "ActiveConfirmedUsers", "AdminUsers",
                 "ActiveConfirmedAdmins", "CurrentUser"),
         choices);
   }

   @Test
   void noZohoSuffixHasAnEllipsisChoice() throws Exception {
      try(InputStream in = open()) {
         JsonNode root = new ObjectMapper().readTree(in);
         JsonNode list = root.isArray() ? root : root.get("endpoints");

         for(JsonNode endpoint : list) {
            assertFalse(endpoint.path("suffix").asText().contains("|..."),
                        endpoint.path("name").asText());
         }
      }
   }

   private static List<String> typeChoices(String endpoint) throws Exception {
      try(InputStream in = open()) {
         JsonNode root = new ObjectMapper().readTree(in);
         JsonNode list = root.isArray() ? root : root.get("endpoints");

         for(JsonNode node : list) {
            if(endpoint.equals(node.path("name").asText())) {
               Matcher m = Pattern.compile("[{]Type[?]:([^}]*)[}]")
                  .matcher(node.path("suffix").asText());
               assertTrue(m.find(),"no Type choices in " + endpoint);
               return Arrays.asList(m.group(1).split("[|]"));
            }
         }
      }

      throw new AssertionError("endpoint not found: " + endpoint);
   }

   private static InputStream open() {
      InputStream in = ZohoCrmEndpointChoicesTest.class.getResourceAsStream(
         "/inetsoft/uql/rest/datasource/zohocrm/endpoints.json");
      assertNotNull(in);
      return in;
   }
}
