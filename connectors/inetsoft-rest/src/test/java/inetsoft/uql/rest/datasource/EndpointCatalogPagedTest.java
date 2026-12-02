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

package inetsoft.uql.rest.datasource;

import inetsoft.test.EndpointsSpringContext;
import inetsoft.test.SreeHome;
import inetsoft.web.wiz.model.WizEndpointCatalog;
import inetsoft.web.wiz.model.WizEndpointCatalogEntry;
import inetsoft.web.wiz.service.EndpointCatalogReader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Method;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The wiz endpoint catalogue's {@code paged} must agree with what each real connector's query says
 * about the endpoint, which is what the add_table row-cap guard asks. The JSON {@code paged} key is
 * not that switch: Zendesk, HubSpot, SEOmonitor, YouTube Analytics and SendGrid page by a
 * {@code pageType}, and GoSquared pages every endpoint from its constructor.
 */
@EndpointsSpringContext
@SreeHome
class EndpointCatalogPagedTest {
   /**
    * Connectors whose paging does not depend on a datasource or a parameter: for them the catalogue
    * must equal the query's answer exactly. Every other connector may only add {@code true} over its
    * JSON flag (Asana pages some endpoints only once a parameter is set).
    */
   private static final Set<String> EXACT = Set.of(
      "zendesk", "hubspot", "seomonitor", "youtubeanalytics", "sendgrid", "gosquared", "jira",
      "linkedin");

   static Stream<Class<?>> queryTypes() {
      return EndpointDefinitionsTest.queryTypes().stream();
   }

   @ParameterizedTest
   @MethodSource("queryTypes")
   void catalogPagedFollowsTheQuery(Class<?> queryClass) throws Exception {
      String connector = queryClass.getPackageName().substring(PACKAGE.length());
      EndpointCatalogReader reader = new EndpointCatalogReader();
      WizEndpointCatalog catalog = reader.readWithConnectorPaging(queryClass);
      WizEndpointCatalog json = reader.read(queryClass);
      assertNotNull(catalog, connector);
      assertEquals(json.endpoints().size(), catalog.endpoints().size(), connector);
      Method setEndpoint = queryClass.getMethod("setEndpoint", String.class);
      Method isPaged = queryClass.getMethod("isPaged");

      for(int i = 0; i < catalog.endpoints().size(); i++) {
         WizEndpointCatalogEntry entry = catalog.endpoints().get(i);
         boolean jsonPaged = Boolean.TRUE.equals(json.endpoints().get(i).paged());
         boolean runtime;

         try {
            Object query = queryClass.getDeclaredConstructor().newInstance();
            setEndpoint.invoke(query, entry.name());
            runtime = (Boolean) isPaged.invoke(query);
         }
         catch(Exception ex) {
            // The reader falls back to the JSON flag for an entry the connector cannot answer on a
            // bare instance, so that is the only value the catalogue can hold here.
            assertFalse(EXACT.contains(connector), connector + "/" + entry.name() + ": " + ex);
            assertEquals(jsonPaged, Boolean.TRUE.equals(entry.paged()), connector);
            continue;
         }

         assertEquals(runtime || jsonPaged, Boolean.TRUE.equals(entry.paged()),
                      connector + "/" + entry.name());

         if(EXACT.contains(connector)) {
            assertEquals(runtime, Boolean.TRUE.equals(entry.paged()),
                         connector + "/" + entry.name());
         }
      }
   }

   @Test
   void zendeskUnpagedAndPagedExamples() throws Exception {
      Map<String, Boolean> paged = pagedByName("zendesk");

      assertEquals(Boolean.FALSE, paged.get("Support Ticket Metrics"));
      assertEquals(Boolean.FALSE, paged.get("Support Ticket Metrics for Ticket"));
      assertEquals(Boolean.FALSE, paged.get("Support Organization Related Information"));
      assertEquals(Boolean.TRUE, paged.get("Support Users"));
      assertEquals(Boolean.TRUE, paged.get("Support Tickets"));
      assertEquals(175, paged.values().stream().filter(Boolean.TRUE::equals).count());
   }

   @Test
   void goSquaredPagesEveryEndpointWithoutAnyJsonMarker() throws Exception {
      Map<String, Boolean> paged = pagedByName("gosquared");

      assertFalse(paged.isEmpty());
      assertTrue(paged.values().stream().allMatch(Boolean.TRUE::equals), paged.toString());
   }

   private static Map<String, Boolean> pagedByName(String connector) throws Exception {
      Class<?> queryClass = EndpointDefinitionsTest.queryTypes().stream()
         .filter(t -> t.getPackageName().equals(PACKAGE + connector))
         .findFirst().orElseThrow();
      WizEndpointCatalog catalog = new EndpointCatalogReader().readWithConnectorPaging(queryClass);
      Map<String, Boolean> paged = new LinkedHashMap<>();

      for(WizEndpointCatalogEntry entry : catalog.endpoints()) {
         paged.put(entry.name(), entry.paged());
      }

      return paged;
   }

   private static final String PACKAGE = "inetsoft.uql.rest.datasource.";
}
