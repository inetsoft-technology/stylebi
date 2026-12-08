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

import inetsoft.test.*;
import inetsoft.uql.rest.AbstractRestDataSource;
import inetsoft.uql.rest.datasource.xero.XeroQuery;
import inetsoft.uql.rest.json.EndpointJsonQuery;
import inetsoft.uql.rest.json.RestQuotaManager;
import inetsoft.uql.rest.pagination.PaginationType;
import inetsoft.uql.tabular.RestParameter;
import inetsoft.uql.tabular.RestParameters;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83275: reading one Xero record through the optional trailing path id must not be paged,
 * because the single-resource response never reaches the empty page that ends paging. Listing
 * reads (id empty) and endpoints whose required path variable is the only one set stay paged.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, EndpointsTestConfig.class,
               SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class XeroSingleRecordPaginationTest {
   @BeforeEach
   void disableRateLimit() {
      previousRateLimit = System.getProperty(RestQuotaManager.DISABLE_RATE_LIMIT_PROPERTY);
      System.setProperty(RestQuotaManager.DISABLE_RATE_LIMIT_PROPERTY, "true");
   }

   @AfterEach
   void restoreRateLimit() {
      if(previousRateLimit == null) {
         System.clearProperty(RestQuotaManager.DISABLE_RATE_LIMIT_PROPERTY);
      }
      else {
         System.setProperty(RestQuotaManager.DISABLE_RATE_LIMIT_PROPERTY, previousRateLimit);
      }
   }

   private String previousRateLimit;

   private static String inv(String n) {
      return "{\"InvoiceID\":\"guid-" + n + "\",\"InvoiceNumber\":\"" + n +
         "\",\"Total\":10,\"LineItems\":[{\"Description\":\"a\"},{\"Description\":\"b\"}]}";
   }

   private static String invoices(String... numbers) {
      final StringBuilder sb = new StringBuilder("{\"Invoices\":[");

      for(int i = 0; i < numbers.length; i++) {
         sb.append(i == 0 ? "" : ",").append(inv(numbers[i]));
      }

      return sb.append("]}").toString();
   }

   private static String contacts(String... ids) {
      final StringBuilder sb = new StringBuilder("{\"Contacts\":[");

      for(int i = 0; i < ids.length; i++) {
         sb.append(i == 0 ? "" : ",")
            .append("{\"ContactID\":\"").append(ids[i]).append("\",\"Name\":\"n").append(i)
            .append("\"}");
      }

      return sb.append("]}").toString();
   }

   private static EndpointJsonQuery<?> query(String endpoint, String jsonPath, String... values)
      throws Exception
   {
      final EndpointJsonQuery<?> query = EndpointDefinitionsTest.newQuery(XeroQuery.class);
      DataSourceFiller.fillUrl(query.getDataSource());
      DataSourceFiller.fill(query.getDataSource(), Set.of());
      query.setDataSource((AbstractRestDataSource<?>) query.getDataSource());
      query.setEndpoint(endpoint);
      query.setJsonPath(jsonPath);
      query.setExpanded(false);
      final RestParameters parameters = query.getParameters();

      for(int i = 0; i < values.length; i += 2) {
         for(RestParameter parameter : parameters.getParameters()) {
            if(parameter.getName().equals(values[i])) {
               parameter.setValue(values[i + 1]);
            }
         }
      }

      query.setParameters(parameters);
      return query;
   }

   private static final String INVOICE_ID = "Invoice ID/InvoiceNumber";

   @Test
   void invoiceWithIdIsReadWithOneRequestAndNoPageParameter() throws Exception {
      final EndpointJsonQuery<?> query = query("Invoices", "$.Invoices[*]", INVOICE_ID, "INV-1");
      // a server that ignores "page" and always answers with the same single invoice
      final ScriptedHttpHandler http = new ScriptedHttpHandler();
      http.on(u -> u.contains("/Invoices/INV-1"), invoices("INV-1"));

      assertEquals(PaginationType.NONE, query.getPaginationType());
      assertFalse(query.isPaged());
      assertEquals(PaginationType.NONE, query.getPaginationSpec().getType());

      final int rows = ReplaySupport.run(query, http).size();

      assertEquals(1, rows);
      final List<String> requests = http.requests();
      assertEquals(1, requests.size(), requests.toString());
      assertTrue(requests.get(0).contains("/Invoices/INV-1"), requests.get(0));
      assertFalse(requests.get(0).contains("page="), requests.get(0));
      http.assertNoFailures();
   }

   @Test
   void invoiceWithoutIdStaysPaged() throws Exception {
      final EndpointJsonQuery<?> query = query("Invoices", "$.Invoices[*]");
      final ScriptedHttpHandler http = new ScriptedHttpHandler();
      http.on(u -> u.contains("/Invoices"), invoices("1", "2", "3"), invoices("4", "5"),
              invoices());

      assertEquals(PaginationType.PAGE, query.getPaginationType());
      assertTrue(query.isPaged());
      assertEquals(PaginationType.PAGE, query.getPaginationSpec().getType());

      assertEquals(5, ReplaySupport.run(query, http).size());
      assertEquals(3, http.requests().size(), http.requests().toString());
      assertTrue(http.requests().get(0).contains("page=1"), http.requests().get(0));
   }

   @Test
   void idThatResolvesEmptyStaysPaged() throws Exception {
      // a variable that resolves to an empty or blank string leaves the id unset
      for(String empty : new String[] { "", "   " }) {
         final EndpointJsonQuery<?> query =
            query("Invoices", "$.Invoices[*]", INVOICE_ID, empty);
         final ScriptedHttpHandler http = new ScriptedHttpHandler();
         http.on(u -> u.contains("/Invoices"), invoices("1", "2"), invoices());

         assertEquals(PaginationType.PAGE, query.getPaginationType());
         assertEquals(2, ReplaySupport.run(query, http).size());
         assertEquals(2, http.requests().size(), http.requests().toString());
      }
   }

   @Test
   void contactWithIdIsReadWithOneRequest() throws Exception {
      final EndpointJsonQuery<?> query = query("Contacts", "$.Contacts[*]", "Contact ID", "c-1");
      final ScriptedHttpHandler http = new ScriptedHttpHandler();
      http.on(u -> u.contains("/Contacts/c-1"), contacts("c-1"));

      assertEquals(PaginationType.NONE, query.getPaginationType());
      assertEquals(1, ReplaySupport.run(query, http).size());
      assertEquals(1, http.requests().size(), http.requests().toString());
      assertFalse(http.requests().get(0).contains("page="), http.requests().get(0));
   }

   @Test
   void queryStringFilterStaysPaged() throws Exception {
      final EndpointJsonQuery<?> query =
         query("Invoices", "$.Invoices[*]", "Filter", "InvoiceNumber==\"INV-1\"");

      assertEquals(PaginationType.PAGE, query.getPaginationType());
   }

   @Test
   void requiredPathVariableDoesNotTurnPagingOff() throws Exception {
      // Projects Tasks has a required Project ID in the path and an optional Task ID: setting
      // only the required one is still a list read
      final EndpointJsonQuery<?> query = query("Tasks", "$.items[*]", "Project ID", "p-1");

      assertEquals(PaginationType.PAGE, query.getPaginationType());
      assertTrue(query.isPaged());
   }

   @Test
   void persistedSpecIsNotChanged() throws Exception {
      final EndpointJsonQuery<?> query = query("Invoices", "$.Invoices[*]", INVOICE_ID, "INV-1");
      final String xml = writeXml(query);

      assertTrue(xml.contains("PAGE"), xml);
   }

   private static String writeXml(EndpointJsonQuery<?> query) {
      final java.io.StringWriter out = new java.io.StringWriter();
      final java.io.PrintWriter writer = new java.io.PrintWriter(out);
      query.writeXML(writer);
      writer.flush();
      return out.toString();
   }
}
