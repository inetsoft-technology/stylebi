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
package inetsoft.uql.rest.datasource.xero;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.uql.rest.json.SuffixTemplate;
import inetsoft.uql.tabular.RestParameter;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83203: the Assets status hint offered "Draft|Registered|Disposed", which users typed
 * verbatim; Xero only accepts upper case and answers 403 otherwise. The Accounting Employees
 * endpoint was retired by Xero. Reads endpoints.json directly, so no Spring context.
 */
class XeroEndpointCatalogueTest {
   @Test
   void assetsStatusHintsAreUpperCaseAndBuildTheAcceptedRequest() throws Exception {
      String raw = suffix("Assets");
      assertNotNull(raw);
      Matcher m = Pattern.compile("[{]Status[^}]*[}]").matcher(raw);
      assertTrue(m.find());
      RestParameter param = RestParameter.fromToken(m.group());
      Set<String> hints = new LinkedHashSet<>(
         Arrays.asList(param.getPlaceholder().split("[|]")));
      assertEquals(new LinkedHashSet<>(List.of("DRAFT", "REGISTERED", "DISPOSED")), hints);

      for(String hint : hints) {
         SuffixTemplate template = new SuffixTemplate(raw);
         template.setVariable("Status", hint);
         String built = template.build();
         assertTrue(built.contains("status=" + hint), built);
         assertFalse(built.contains("status=Draft"), built);
      }
   }

   @Test
   void retiredAccountingEmployeesEndpointIsNotOffered() throws Exception {
      assertNull(suffix("Employees"));
      assertNotNull(suffix("Assets"));
   }

   private static String suffix(String endpoint) throws Exception {
      try(InputStream in = XeroEndpointCatalogueTest.class.getResourceAsStream(
         "/inetsoft/uql/rest/datasource/xero/endpoints.json"))
      {
         JsonNode root = new ObjectMapper().readTree(in);
         JsonNode list = root.isArray() ? root : root.get("endpoints");

         for(JsonNode node : list) {
            if(endpoint.equals(node.path("name").asText())) {
               return node.get("suffix").asText();
            }
         }
      }

      return null;
   }
}
