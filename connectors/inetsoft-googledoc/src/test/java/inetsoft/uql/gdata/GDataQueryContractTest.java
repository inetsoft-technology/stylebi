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
package inetsoft.uql.gdata;

import inetsoft.uql.tabular.PropertyMeta;
import inetsoft.uql.tabular.TabularQuerySchema;
import inetsoft.uql.tabular.TabularSchemaExtractor;
import inetsoft.uql.tabular.TabularUtil;
import inetsoft.uql.util.Config;
import inetsoft.util.ConfigurationContext;
import inetsoft.web.wiz.service.TabularQueryContractSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.context.ApplicationContext;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Covers how {@code applyQueryContract} drives a {@link GDataQuery}: the worksheet is checked
 * against the spreadsheet the same request names, not the one the query already holds, and both
 * addressing properties are required.
 *
 * <p>Only the Google Sheets listing ({@code GDataRuntime.listWorksheets}) is replaced; the query,
 * the schema extractor and the contract routine are the real ones.
 */
class GDataQueryContractTest {
   /**
    * The schema extractor builds a layout that resolves labels through {@code Config}, a Spring
    * bean; a stub that answers no resource bundle makes it fall back to the raw property labels.
    */
   @BeforeAll
   static void installContext() {
      previous = ConfigurationContext.getContext();
      Config config = mock(Config.class);
      when(config.getResourceBundle(any())).thenReturn(null);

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

   private static final String SALES = "sales-id";
   private static final String INVENTORY = "inventory-id";

   /**
    * The picker getter refuses a query without a data source and refreshes an expired token;
    * a data source whose token is valid for an hour keeps it off the network.
    */
   private static GDataQuery newQuery() {
      GDataDataSource dataSource = mock(GDataDataSource.class);
      when(dataSource.getTokenExpiration()).thenReturn(System.currentTimeMillis() + 3_600_000L);
      GDataQuery query = new GDataQuery();
      query.setDataSource(dataSource);
      return query;
   }

   private static MockedStatic<GDataRuntime> twoSpreadsheets() {
      MockedStatic<GDataRuntime> runtime = Mockito.mockStatic(GDataRuntime.class);
      runtime.when(() -> GDataRuntime.listWorksheets(any(), eq(SALES))).thenReturn(
         new String[][] {{"Orders", "101"}, {"Returns", "102"}, {"Chart", "103"}});
      runtime.when(() -> GDataRuntime.listWorksheets(any(), eq(INVENTORY))).thenReturn(
         new String[][] {{"Stock", "201"}, {"Suppliers", "202"}});
      return runtime;
   }

   private static String apply(GDataQuery query, Map<String, Object> queryParams) throws Exception {
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());
      TabularQuerySchema schema = new TabularSchemaExtractor().extract(query, query.getType());
      return TabularQueryContractSupport.applyQueryContract(
         query, pmap, schema, queryParams, "GoogleSheets");
   }

   private static Map<String, Object> params(String spreadsheetId, String worksheetId,
                                             boolean worksheetFirst)
   {
      Map<String, Object> m = new LinkedHashMap<>();

      if(worksheetFirst) {
         m.put("worksheetId", worksheetId);
         m.put("spreadsheetId", spreadsheetId);
      }
      else {
         m.put("spreadsheetId", spreadsheetId);
         m.put("worksheetId", worksheetId);
      }

      m.put("firstRowAsHeader", true);
      return m;
   }

   @Test
   void editToAnotherSpreadsheetIsCheckedAgainstTheNewSpreadsheet() throws Exception {
      try(MockedStatic<GDataRuntime> ignored = twoSpreadsheets()) {
         GDataQuery query = newQuery();
         apply(query, params(SALES, "101", false));

         apply(query, params(INVENTORY, "201", false));

         assertEquals(INVENTORY, query.getSpreadsheetId());
         assertEquals("201", query.getWorksheetId());
      }
   }

   @Test
   void editIsAcceptedWhateverTheKeyOrder() throws Exception {
      try(MockedStatic<GDataRuntime> ignored = twoSpreadsheets()) {
         GDataQuery query = newQuery();
         apply(query, params(SALES, "101", true));

         apply(query, params(INVENTORY, "201", true));

         assertEquals(INVENTORY, query.getSpreadsheetId());
         assertEquals("201", query.getWorksheetId());
      }
   }

   @Test
   void editWithAWorksheetOfTheOldSpreadsheetIsRefusedWithTheNewChoices() throws Exception {
      try(MockedStatic<GDataRuntime> ignored = twoSpreadsheets()) {
         GDataQuery query = newQuery();
         apply(query, params(SALES, "101", false));

         IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
            () -> apply(query, params(INVENTORY, "102", false)));

         assertTrue(ex.getMessage().contains("Choices: 201, 202."), ex.getMessage());
         assertFalse(ex.getMessage().contains("101"), ex.getMessage());
      }
   }

   @Test
   void freshBuildChecksTheWorksheetAgainstTheNamedSpreadsheet() {
      try(MockedStatic<GDataRuntime> ignored = twoSpreadsheets()) {
         for(boolean worksheetFirst : new boolean[] {false, true}) {
            GDataQuery query = newQuery();

            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
               () -> apply(query, params(SALES, "999", worksheetFirst)));

            assertTrue(ex.getMessage().contains("'worksheetId' has no value '999'"),
                       ex.getMessage());
            assertTrue(ex.getMessage().contains("Choices: 101, 102, 103."), ex.getMessage());
         }
      }
   }

   @Test
   void freshBuildWithAKnownWorksheetIsAccepted() throws Exception {
      try(MockedStatic<GDataRuntime> ignored = twoSpreadsheets()) {
         GDataQuery query = newQuery();

         apply(query, params(INVENTORY, "202", true));

         assertEquals(INVENTORY, query.getSpreadsheetId());
         assertEquals("202", query.getWorksheetId());
      }
   }

   @Test
   void spreadsheetAndWorksheetAreRequired() {
      TabularQuerySchema schema =
         new TabularSchemaExtractor().extract(newQuery(), newQuery().getType());

      assertTrue(schema.getParam("spreadsheetId").isRequired());
      assertTrue(schema.getParam("worksheetId").isRequired());
      assertFalse(schema.getParam("firstRowAsHeader").isRequired());
   }

   @Test
   void omittingTheWorksheetIsRefused() {
      try(MockedStatic<GDataRuntime> ignored = twoSpreadsheets()) {
         GDataQuery query = newQuery();
         Map<String, Object> onlySpreadsheet = new LinkedHashMap<>();
         onlySpreadsheet.put("spreadsheetId", SALES);

         IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
            () -> apply(query, onlySpreadsheet));

         assertTrue(ex.getMessage().contains("worksheetId"), ex.getMessage());
      }
   }
}
