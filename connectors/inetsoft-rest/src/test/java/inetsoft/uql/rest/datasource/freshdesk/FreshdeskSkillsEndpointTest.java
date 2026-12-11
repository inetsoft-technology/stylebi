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
package inetsoft.uql.rest.datasource.freshdesk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Freshdesk serves skills under {@code /api/v2/admin/skills}; {@code /api/v2/skills} answers
 * 404.
 */
@Tag("core")
class FreshdeskSkillsEndpointTest {
   @Test
   void skillsListUsesAdminPath() throws Exception {
      assertEquals("/v2/admin/skills", suffixOf("Skills"));
   }

   @Test
   void singleSkillUsesAdminPath() throws Exception {
      assertEquals("/v2/admin/skills/{Skill ID}", suffixOf("Skill"));
   }

   private String suffixOf(String name) throws Exception {
      try(InputStream input = FreshdeskEndpoints.class.getResourceAsStream("endpoints.json")) {
         assertNotNull(input);
         JsonNode root = new ObjectMapper().readTree(input);

         for(JsonNode endpoint : root.get("endpoints")) {
            if(name.equals(endpoint.get("name").asText())) {
               return endpoint.get("suffix").asText();
            }
         }
      }

      throw new AssertionError("No Freshdesk endpoint named " + name);
   }
}
