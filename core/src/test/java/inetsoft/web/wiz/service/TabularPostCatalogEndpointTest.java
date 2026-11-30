/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.web.wiz.service;

import inetsoft.uql.tabular.PropertyMeta;
import inetsoft.uql.tabular.TabularQuery;
import inetsoft.uql.tabular.TabularQuerySchema;
import inetsoft.uql.tabular.TabularSchemaExtractor;
import inetsoft.uql.tabular.TabularUtil;
import inetsoft.uql.util.Config;
import inetsoft.util.ConfigurationContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A catalogue connector's POST endpoint (Copper search, Clockify reports, Google Search Console
 * and InfluxDB queries) built through both table-creation forms: the endpoint form
 * ({@link TabularEndpointBindingSupport#applyEndpointContract}, composer add_table/edit_table) and
 * the queryParams form ({@link TabularQueryContractSupport#applyQueryContract}, add_table
 * queryParams and wiz-services /ws/table). The body is the caller's, else the catalogue template;
 * an endpoint with neither is refused by name instead of being sent with an empty body.
 */
@Tag("core")
class TabularPostCatalogEndpointTest {
   /** See {@code TabularQueryContractSupportTest.installContext}: the schema extractor needs it. */
   @BeforeAll
   static void installContext() {
      previous = ConfigurationContext.getContext();
      Config config = mock(Config.class);
      when(config.getResourceBundle(org.mockito.ArgumentMatchers.any())).thenReturn(null);

      ApplicationContext context = mock(ApplicationContext.class);
      when(context.getBean(Config.class)).thenReturn(config);
      ConfigurationContext.getContext().setApplicationContext(context);
   }

   @AfterAll
   static void clearContext() {
      if(previous != null) {
         previous.setApplicationContext(null);
      }
   }

   private static ConfigurationContext previous;

   private static String bindEndpoint(FakePostCatalogQuery query, String endpoint,
                                      Map<String, Object> extraProperties) throws Exception
   {
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());
      return TabularEndpointBindingSupport.applyEndpointContract(
         query, pmap, endpoint, null, null, null, null, extraProperties, "myds");
   }

   private static String applyQueryParams(TabularQuery query, Map<String, Object> queryParams)
      throws Exception
   {
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());
      TabularQuerySchema schema = new TabularSchemaExtractor().extract(query, query.getType());
      return TabularQueryContractSupport.applyQueryContract(
         query, pmap, schema, queryParams, "myds");
   }

   private static Map<String, Object> map(Object... kv) {
      Map<String, Object> m = new LinkedHashMap<>();

      for(int i = 0; i < kv.length; i += 2) {
         m.put((String) kv[i], kv[i + 1]);
      }

      return m;
   }

   // ─── endpoint form ────────────────────────────────────────────────────────

   @Test
   void postEndpointWithoutBodyTakesTheCatalogueTemplate() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      String suffix = bindEndpoint(query, "Search", Map.of());

      assertEquals("/search", suffix);
      assertEquals("POST", query.getRequestType());
      assertEquals(FakePostCatalogQuery.SEARCH_TEMPLATE, query.getRequestBody());
   }

   @Test
   void postEndpointTakesTheSuppliedBody() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      bindEndpoint(query, "Search", Map.of("requestBody", "{\"page_size\":5}"));

      assertEquals("{\"page_size\":5}", query.getRequestBody());
   }

   @Test
   void suppliedJsonObjectBodyIsSerialized() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("query", "from(bucket:\"b\")");
      body.put("type", "flux");

      bindEndpoint(query, "Query", Map.of("requestBody", body));

      assertEquals("{\"query\":\"from(bucket:\\\"b\\\")\",\"type\":\"flux\"}",
                   query.getRequestBody());
   }

   @Test
   void postEndpointWithNoTemplateAndNoBodyIsRefusedByName() {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> bindEndpoint(query, "Query", Map.of()));
      assertTrue(ex.getMessage().contains("Endpoint 'Query'"), ex.getMessage());
      assertTrue(ex.getMessage().contains("extraProperties.requestBody"), ex.getMessage());
   }

   @Test
   void blankSuppliedBodyIsRefusedRatherThanSent() {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> bindEndpoint(query, "Query", Map.of("requestBody", "  ")));
      assertTrue(ex.getMessage().contains("requestBody"), ex.getMessage());
   }

   @Test
   void nonTextBodyIsRefusedByName() {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> bindEndpoint(query, "Query", Map.of("requestBody", 42)));
      assertTrue(ex.getMessage().contains("requestBody"), ex.getMessage());
      assertTrue(ex.getMessage().contains("Integer"), ex.getMessage());
   }

   @Test
   void editWithoutExtraPropertiesKeepsTheSavedBody() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();
      bindEndpoint(query, "Search", Map.of("requestBody", "{\"page_size\":5}"));

      // An edit that does not manage extraProperties passes null: the saved body stays.
      bindEndpoint(query, "Search", null);

      assertEquals("{\"page_size\":5}", query.getRequestBody());
   }

   @Test
   void editRestatingExtraPropertiesWithoutBodyGoesBackToTheTemplate() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();
      bindEndpoint(query, "Search", Map.of("requestBody", "{\"page_size\":5}"));

      bindEndpoint(query, "Search", Map.of("jsonPath", "$"));

      assertEquals(FakePostCatalogQuery.SEARCH_TEMPLATE, query.getRequestBody());
   }

   @Test
   void getEndpointIsUntouchedByTheBodyRules() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      bindEndpoint(query, "List", Map.of());

      assertEquals("GET", query.getRequestType());
      assertNull(query.getRequestBody());
   }

   @Test
   void postEndpointOnAConnectorWithoutARequestBodyPropertyIsStillRefused() {
      FakeLegacyEndpointQuery query = new FakeLegacyEndpointQuery();
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> TabularEndpointBindingSupport.applyEndpointContract(
            query, pmap, "PostEndpoint", null, null, null, null, Map.of(), "myds"));
      assertTrue(ex.getMessage().contains("POST endpoint"), ex.getMessage());
      assertTrue(ex.getMessage().contains("requestBody"), ex.getMessage());
   }

   @Test
   void withoutEndpointSettingsLeavesTheBodyToTheEndpointForm() {
      Map<String, Object> extras = new HashMap<>(
         Map.of("requestBody", "{}", "jsonPath", "$.data", "customEndpt", "/x"));

      Map<String, Object> rest = TabularEndpointBindingSupport.withoutEndpointSettings(extras);

      assertEquals(Map.of("jsonPath", "$.data"), rest);
   }

   @Test
   void remainingExtraPropertiesDoNotRefuseTheBoundPostEndpoint() throws Exception {
      // add_table's endpoint form: applyEndpointContract sets the body, then the remaining
      // extraProperties go through applyQueryContract with the endpoint re-supplied.
      FakePostCatalogQuery query = new FakePostCatalogQuery();
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());
      bindEndpoint(query, "Query", Map.of("requestBody", "{\"q\":1}", "jsonPath", "$.rows"));

      applyQueryParams(query, TabularEndpointBindingSupport.withBoundRequestBody(
         query, pmap, map("endpoint", "Query", "jsonPath", "$.rows")));

      assertEquals("{\"q\":1}", query.getRequestBody());
      assertEquals("$.rows", query.getJsonPath());
   }

   @Test
   void withBoundRequestBodyAddsNothingForAGetEndpoint() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());
      bindEndpoint(query, "List", Map.of());

      Map<String, Object> params = map("endpoint", "List");

      assertSame(params, TabularEndpointBindingSupport.withBoundRequestBody(query, pmap, params));
   }

   // ─── review: an edit never inherits another endpoint's body ───────────────

   @Test
   void editSwitchingToAnotherPostEndpointTakesItsTemplateNotTheOldBody() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();
      bindEndpoint(query, "Search", Map.of("requestBody", "{\"page_size\":5}"));

      // edit_table with endpoint + parameters but no extraProperties passes null.
      bindEndpoint(query, "Report", null);

      assertEquals(FakePostCatalogQuery.REPORT_TEMPLATE, query.getRequestBody());
   }

   @Test
   void editSwitchingToAPostEndpointWithoutTemplateIsRefusedNotSentWithTheOldBody() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();
      bindEndpoint(query, "Search", Map.of("requestBody", "{\"page_size\":5}"));

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> bindEndpoint(query, "Query", null));
      assertTrue(ex.getMessage().contains("requestBody"), ex.getMessage());
   }

   @Test
   void requestBodyOnAGetEndpointIsRefusedNotDropped() {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> bindEndpoint(query, "List", Map.of("requestBody", "{}")));
      assertTrue(ex.getMessage().contains("GET endpoint"), ex.getMessage());
      assertTrue(ex.getMessage().contains("extraProperties.requestBody"), ex.getMessage());
   }

   @Test
   void queryParamsRestatingWithoutBodyDoesNotKeepAnEarlierBody() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();
      applyQueryParams(query, map("endpoint", "Query", "requestBody", "{\"q\":2}"));

      // The setter ignores null, so only an explicit reset can clear the earlier body.
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> applyQueryParams(query, map("endpoint", "Query")));
      assertTrue(ex.getMessage().contains("queryParams.requestBody"), ex.getMessage());
   }

   @Test
   void queryParamsSwitchingPostEndpointsTakesTheNewTemplate() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();
      applyQueryParams(query, map("endpoint", "Search", "requestBody", "{\"page_size\":5}"));

      applyQueryParams(query, map("endpoint", "Report"));

      assertEquals(FakePostCatalogQuery.REPORT_TEMPLATE, query.getRequestBody());
   }

   // ─── queryParams form ─────────────────────────────────────────────────────

   @Test
   void queryParamsPostEndpointWithoutBodyTakesTheCatalogueTemplate() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      applyQueryParams(query, map("endpoint", "Search"));

      assertEquals("POST", query.getRequestType());
      assertEquals(FakePostCatalogQuery.SEARCH_TEMPLATE, query.getRequestBody());
   }

   @Test
   void queryParamsPostEndpointTakesTheSuppliedBody() throws Exception {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      applyQueryParams(query, map("endpoint", "Query", "requestBody", "{\"q\":2}"));

      assertEquals("{\"q\":2}", query.getRequestBody());
   }

   @Test
   void queryParamsPostEndpointWithNeitherIsRefusedByName() {
      FakePostCatalogQuery query = new FakePostCatalogQuery();

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> applyQueryParams(query, map("endpoint", "Query")));
      assertTrue(ex.getMessage().contains("Endpoint 'Query' of 'myds'"), ex.getMessage());
      assertTrue(ex.getMessage().contains("queryParams.requestBody"), ex.getMessage());
   }
}
