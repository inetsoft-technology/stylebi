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
package inetsoft.uql.onedrive;

import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.tabular.*;
import inetsoft.util.credential.CredentialService;
import inetsoft.util.credential.CredentialType;
import inetsoft.util.credential.LocalPasswordCredential;
import inetsoft.web.wiz.service.TabularQueryContractSupport;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.InputStream;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The query-params build path (add_table / edit_table / the worksheet-table probe) writes a
 * OneDrive query through {@code TabularQueryContractSupport.applyQueryContract} and then loads its
 * output columns. A multi-sheet workbook with no sheet named (absent, empty or blank) must be
 * refused by {@code applyQueryContract}, naming the sheets and the {@code excelSheetName} key,
 * instead of silently binding to the first sheet.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               OneDriveMultiSheetBuildTest.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class OneDriveMultiSheetBuildTest {
   private static final String MULTI = "TestExcel.xlsx";
   private static final String SINGLE = "TestExcelSingleSheet.xlsx";

   private static OneDriveQuery query(String fixture) {
      OneDriveDataSource ds = new OneDriveDataSource();
      ds.setName("OneDrive Test");
      ds.setAccessToken("AnyAccessToken");
      OneDriveQuery query = spy(new OneDriveQuery());
      query.setDataSource(ds);
      doAnswer(invocation -> {
         InputStream input = OneDriveMultiSheetBuildTest.class.getResourceAsStream(fixture);
         assertNotNull(input, "fixture not found: " + fixture);
         return input;
      }).when(query).getFile();
      return query;
   }

   /** The add_table sequence: fill the query from queryParams, then load its output columns. */
   private static List<String> build(OneDriveQuery query, Map<String, Object> queryParams)
      throws Exception
   {
      TabularQuerySchema schema = new TabularSchemaExtractor().extract(query, query.getType());
      TabularQueryContractSupport.applyQueryContract(
         query, TabularUtil.getPropertyMap(query.getClass()), schema, queryParams, "OneDrive");
      query.loadOutputColumns(new VariableTable());
      return Arrays.stream(query.getOutputColumns()).map(XTypeNode::getName).toList();
   }

   @Test
   void multiSheetWorkbookWithoutASheetIsRefusedNamingTheSheetsAndTheKey() {
      Exception ex = assertThrows(Exception.class,
         () -> build(query(MULTI), Map.of("path", "Test/" + MULTI)));

      assertTrue(ex.getMessage().contains("Sheet1"), ex.getMessage());
      assertTrue(ex.getMessage().contains("Sheet2"), ex.getMessage());
      assertTrue(ex.getMessage().contains("excelSheetName"), ex.getMessage());
      assertFalse(ex.getMessage().contains("\n"), "must stay single-line");
   }

   @Test
   void multiSheetWorkbookWithASheetNamedBuildsThatSheet() throws Exception {
      List<String> sheet1 = build(query(MULTI),
         Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet1"));
      List<String> sheet2 = build(query(MULTI),
         Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet2"));

      assertFalse(sheet1.isEmpty());
      assertFalse(sheet2.isEmpty());
      assertNotEquals(sheet1, sheet2, "each sheet has its own headers");
   }

   @Test
   void aBlankSheetNameIsNoSheetNameInEitherParameterOrder() {
      for(String blank : new String[] { "", " " }) {
         Map<String, Object> pathFirst = new LinkedHashMap<>();
         pathFirst.put("path", "Test/" + MULTI);
         pathFirst.put("excelSheetName", blank);
         Map<String, Object> sheetFirst = new LinkedHashMap<>();
         sheetFirst.put("excelSheetName", blank);
         sheetFirst.put("path", "Test/" + MULTI);

         for(Map<String, Object> queryParams : List.of(pathFirst, sheetFirst)) {
            Exception ex = assertThrows(Exception.class,
               () -> build(query(MULTI), queryParams), "'" + blank + "' " + queryParams.keySet());
            assertTrue(ex.getMessage().contains("excelSheetName"), ex.getMessage());
         }
      }
   }

   /** What edit_table does: omitted params go back to their defaults, then the request is applied. */
   @Test
   void restatingAPathOnlyEditOfANamedSheetIsRefused() throws Exception {
      OneDriveQuery query = query(MULTI);
      build(query, Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet2"));

      Map<String, Object> restated = Map.of("path", "Test/" + MULTI);
      TabularQuerySchema schema = new TabularSchemaExtractor().extract(query, query.getType());
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());
      TabularQueryContractSupport.resetOmittedToDefaults(query, pmap, schema, restated);

      Exception ex = assertThrows(Exception.class, () ->
         TabularQueryContractSupport.applyQueryContract(query, pmap, schema, restated, "OneDrive"));
      assertTrue(ex.getMessage().contains("excelSheetName"), ex.getMessage());
   }

   /** The exact edit_table sequence (WorksheetAgentController.editTabularTable) on a query. */
   private static List<String> edit(OneDriveQuery query, Map<String, Object> queryParams)
      throws Exception
   {
      TabularQuerySchema schema = new TabularSchemaExtractor().extract(query, query.getType());
      Map<String, PropertyMeta> pmap = TabularUtil.getPropertyMap(query.getClass());
      TabularQueryContractSupport.resetOmittedToDefaults(query, pmap, schema, queryParams);
      TabularQueryContractSupport.applyQueryContract(query, pmap, schema, queryParams, "OneDrive");
      TabularQueryContractSupport.resetOmittedDerivedDefaults(query, pmap, schema, queryParams);
      // the controller drops the live query's cached columns before reloading
      query.setColumns(null);
      query.setOutputColumns(null);
      query.loadOutputColumns(new VariableTable());
      return Arrays.stream(query.getOutputColumns()).map(XTypeNode::getName).toList();
   }

   @Test
   void editNamingASheetBuildsThatSheet() throws Exception {
      List<String> sheet1 = build(query(MULTI),
         Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet1"));
      List<String> sheet2 = build(query(MULTI),
         Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet2"));
      assertEquals(List.of("First", "Second", "Third"), sheet2);

      // a fresh query, and a live one that holds the other sheet, then the same sheet again
      assertEquals(sheet2, edit(query(MULTI),
         Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet2")));

      OneDriveQuery live = query(MULTI);
      build(live, Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet1"));
      assertEquals(sheet2, edit(live, Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet2")));
      assertEquals(sheet1, edit(live, Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet1")));
      assertEquals(sheet1, edit(live, Map.of("path", "Test/" + MULTI, "excelSheetName", "Sheet1")));
   }

   @Test
   void editWithoutASheetIsStillRefused() {
      assertThrows(Exception.class, () -> edit(query(MULTI), Map.of("path", "Test/" + MULTI)));
   }

   @Test
   void singleSheetWorkbookBuildsWithoutASheet() throws Exception {
      assertEquals(List.of("Name", "Amount"), build(query(SINGLE), Map.of("path", "Test/" + SINGLE)));
   }

   @Configuration
   static class TestConfig {
      @Bean
      public inetsoft.uql.util.Config config() {
         inetsoft.uql.util.Config config = mock(inetsoft.uql.util.Config.class);
         when(config.getResourceBundle(any())).thenReturn(null);
         return config;
      }

      @Bean
      public CredentialService credentialService() {
         CredentialService credentialService = mock(CredentialService.class);
         when(credentialService.createCredential(CredentialType.CLIENT))
            .thenReturn(mock(inetsoft.util.credential.ClientCredentials.class));
         when(credentialService.createCredential(CredentialType.CLIENT, false))
            .thenReturn(mock(inetsoft.util.credential.ClientCredentials.class));
         when(credentialService.createCredential(CredentialType.PASSWORD))
            .thenReturn(mock(LocalPasswordCredential.class));
         when(credentialService.createCredential(CredentialType.PASSWORD, false))
            .thenReturn(mock(LocalPasswordCredential.class));
         return credentialService;
      }
   }
}
