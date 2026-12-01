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
package inetsoft.uql.rest.datasource.copper;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.EndpointsTestConfig;
import inetsoft.test.ReplaySupport;
import inetsoft.test.ScriptedHttpHandler;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The body templates of the Copper search endpoints must only use attributes Copper knows: the
 * API answers 422 "Unrecognized attributes specified" for anything else (Bug #82652).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, EndpointsTestConfig.class,
               SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
class CopperBodyTemplateTest {
   @Test
   void opportunitiesTemplateUsesOnlyAttributesCopperKnows() throws Exception {
      Set<String> body = postedAttributes("Opportunities", "/v1/opportunities/search");

      assertTrue(body.contains("priorities"), body.toString());
      assertFalse(body.contains("priority_ids"), body.toString());
      assertTrue(body.contains("status_ids"), body.toString());
   }

   @Test
   void projectsTemplateUsesOnlyAttributesCopperKnows() throws Exception {
      Set<String> body = postedAttributes("Projects", "/v1/projects/search");

      assertTrue(body.contains("statuses"), body.toString());
      assertFalse(body.contains("status_ids"), body.toString());
   }

   private Set<String> postedAttributes(String endpoint, String path) throws Exception {
      ScriptedHttpHandler http = new ScriptedHttpHandler().on(path, "[{\"id\":1}]");
      CopperDataSource dataSource = new CopperDataSource();
      dataSource.setApiKey("key");
      dataSource.setUserEmail("user@example.com");
      CopperQuery query = ReplaySupport.query(dataSource, new CopperQuery(), endpoint, "$",
                                              Map.of());
      query.populateRequestBodyTemplate(null);
      ReplaySupport.runTable(query, http);

      assertFalse(http.bodies().isEmpty(), http.requests().toString());
      assertNotNull(http.bodies().get(0));
      Set<String> names = new LinkedHashSet<>();
      new ObjectMapper().readTree(http.bodies().get(0)).fieldNames().forEachRemaining(names::add);
      return names;
   }
}
