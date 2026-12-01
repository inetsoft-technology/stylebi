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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.uql.rest.IHttpHandler;
import inetsoft.uql.rest.HttpResponse;
import inetsoft.uql.rest.RestRequest;
import inetsoft.uql.rest.URLCreator;
import inetsoft.uql.rest.pagination.HttpHeader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Copper activity timelines (Person Activity, Company Activities, Lead Activites) are POST
 * endpoints that take page_number and page_size in the JSON body and report the total in the
 * X-PW-TOTAL header. Without pagination only the first 20 rows were returned (Bug #82650).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, EndpointsTestConfig.class,
               SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
class CopperTimelinePaginationTest {
   @Test
   void personActivityReturnsAllRows() throws Exception {
      assertAllRows("Person Activity", "Person ID", "/v1/people/7/activities", 210);
   }

   @Test
   void companyActivitiesReturnsAllRows() throws Exception {
      assertAllRows("Company Activities", "Company ID", "/v1/companies/7/activities", 210);
   }

   @Test
   void leadActivitiesReturnsAllRows() throws Exception {
      assertAllRows("Lead Activites", "Lead ID", "/v1/leads/7/activities", 210);
   }

   @Test
   void exactMultipleOfPageSizeIsNotOverFetched() throws Exception {
      CopperServer server = assertAllRows("Person Activity", "Person ID",
                                          "/v1/people/7/activities", 400);
      assertEquals(2, server.requests.size());
   }

   @Test
   void emptyBodyStillPaginates() throws Exception {
      CopperServer server = new CopperServer(210);
      CopperQuery query = query("Person Activity", "Person ID");
      query.setRequestBody("");
      XTableNode table = new ScriptedHttpHandler.Runtime(server)
         .runQuery(query, new VariableTable());
      assertEquals(210, ReplaySupport.rows(table).size());
   }

   private CopperServer assertAllRows(String endpoint, String idParam, String path, int total)
      throws Exception
   {
      CopperServer server = new CopperServer(total);
      CopperQuery query = query(endpoint, idParam);
      XTableNode table = new ScriptedHttpHandler.Runtime(server)
         .runQuery(query, new VariableTable());
      assertNotNull(table);
      List<Map<String, Object>> rows = ReplaySupport.rows(table);
      assertEquals(total, rows.size());
      assertEquals(total, new HashSet<>(ReplaySupport.column(rows, "id")).size(),
                   "rows must not repeat across pages");
      assertTrue(server.paths.stream().allMatch(("/developer_api" + path)::equals), server.paths.toString());
      return server;
   }

   private CopperQuery query(String endpoint, String idParam) {
      CopperDataSource dataSource = new CopperDataSource();
      dataSource.setApiKey("key");
      dataSource.setUserEmail("user@example.com");
      CopperQuery query = ReplaySupport.query(dataSource, new CopperQuery(), endpoint, "$",
                                              Map.of(idParam, "7"));
      query.populateRequestBodyTemplate(null);
      return query;
   }

   /** Mimics Copper: 20 rows by default, page_size and page_number read from the JSON body. */
   private static final class CopperServer implements IHttpHandler {
      CopperServer(int total) {
         this.total = total;
      }

      @Override
      public HttpResponse executeRequest(RestRequest request) throws java.io.IOException,
         java.net.URISyntaxException
      {
         paths.add(URLCreator.fromRestRequest(request).getPath());
         String body = request.query().getRequestBody();
         requests.add(body);
         int pageSize = 20;
         int pageNumber = 1;

         if(body != null && !body.isBlank()) {
            JsonNode node = new ObjectMapper().readTree(body);
            pageSize = Math.min(200, node.path("page_size").asInt(20));
            pageNumber = node.path("page_number").asInt(1);
         }

         StringBuilder json = new StringBuilder("[");
         int first = (pageNumber - 1) * pageSize;

         for(int i = first; i < Math.min(total, first + pageSize); i++) {
            json.append(i == first ? "" : ",").append("{\"id\":").append(i + 1).append('}');
         }

         json.append(']');
         return new TestHttpResponse(json.toString(),
                                     List.of(new HttpHeader("X-PW-TOTAL", "" + total)));
      }

      @Override
      public void close() {
      }

      private final int total;
      private final List<String> requests = new ArrayList<>();
      private final List<String> paths = new ArrayList<>();
   }
}
