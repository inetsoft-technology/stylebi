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

import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Freshdesk company autocomplete endpoint takes no per_page parameter, and Freshdesk answers
 * a request that carries one with 400. Company Search must therefore be sent without paging,
 * while an endpoint that is really paged keeps per_page (Bug #83428).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, EndpointsTestConfig.class,
               SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FreshdeskCompanySearchPaginationTest {
   @Test
   void companySearchIsSentWithoutPerPage() {
      ScriptedHttpHandler http = new ScriptedHttpHandler()
         .on("/v2/companies/autocomplete", "{\"companies\":[{\"id\":1,\"name\":\"Acme\"}]}");
      FreshdeskQuery query = ReplaySupport.query(
         dataSource(), new FreshdeskQuery(), "Company Search", "$.companies",
         Map.of("Name", "Acme"));

      List<Map<String, Object>> rows = ReplaySupport.run(query, http);

      assertEquals(1, rows.size());
      assertEquals(1, http.requests().size(), http.requests().toString());
      assertTrue(http.requests().get(0).contains("/v2/companies/autocomplete?name=Acme"),
                 http.requests().toString());
      assertFalse(http.requests().get(0).contains("per_page"), http.requests().toString());
   }

   @Test
   void pagedEndpointStillSendsPerPage() {
      ScriptedHttpHandler http = new ScriptedHttpHandler()
         .on("/v2/company_fields", "[{\"id\":1,\"name\":\"f\"}]");
      FreshdeskQuery query = ReplaySupport.query(
         dataSource(), new FreshdeskQuery(), "Company Fields", "$", Map.of());

      ReplaySupport.run(query, http);

      assertFalse(http.requests().isEmpty());
      assertTrue(http.requests().get(0).contains("per_page=100"), http.requests().toString());
   }

   private static FreshdeskDataSource dataSource() {
      FreshdeskDataSource dataSource = new FreshdeskDataSource();
      dataSource.setDomain("example");
      dataSource.setApiKey("key");
      return dataSource;
   }
}
