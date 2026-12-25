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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.*;
import inetsoft.uql.XNode;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.Config;
import inetsoft.web.composer.ws.LayoutGraphService;
import inetsoft.web.composer.ws.joins.InnerJoinService;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.wiz.model.WorksheetTableRequest;
import inetsoft.web.wiz.model.WorksheetTableResponse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bug #83813: a table built on a table that failed to create in the same batch was answered with
 * "Depends on table X which failed to create or does not exist." and no cause, so the cause sat
 * on the inner entry only while the plan executor and the plugin act on the dependent one. The
 * dependent's message now carries the inner table's cause, through any depth of dependents.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, WorksheetTableServiceDependentCause83813Test.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WorksheetTableServiceDependentCause83813Test {
   @Configuration
   static class TestConfig {
      @Bean
      public Config config() {
         Config config = mock(Config.class);
         when(config.getResourceBundle(ArgumentMatchers.any())).thenReturn(null);
         return config;
      }
   }

   private static final Principal USER = mock(Principal.class);

   private static final String FAILING_INNER = """
      { "tableName": "m1_b", "tableType": "physical table",
        "physicalSource": { "datasourcePath": "ds83813", "tableName": "ORDERS" },
        "preAggregateCondition": [ { "field": "NO_SUCH_COLUMN", "operation": "=", "value": "1" } ] }
      """;

   private static String mirror(String name, String base) {
      return """
         { "tableName": "%s", "tableType": "mirror table", "baseTables": [ "%s" ] }
         """.formatted(name, base);
   }

   @Test
   void theDependentOfAFailedTableCarriesTheInnerCause() throws Exception {
      List<WorksheetTableResponse> results =
         create(FAILING_INNER + ", " + mirror("m_b", "m1_b"));

      assertEquals(2, results.size());
      WorksheetTableResponse inner = results.get(0);
      WorksheetTableResponse outer = results.get(1);

      assertFalse(inner.isSuccess());
      assertFalse(outer.isSuccess());
      assertTrue(outer.getErrorMessage().startsWith("Depends on table \"m1_b\" which failed to create"),
                 outer.getErrorMessage());
      assertTrue(outer.getErrorMessage().contains(inner.getErrorMessage()),
                 "the dependent must say why the inner table failed: " + outer.getErrorMessage());
   }

   @Test
   void aDependentOfADependentStillNamesTheOriginalCauseOnce() throws Exception {
      List<WorksheetTableResponse> results =
         create(FAILING_INNER + ", " + mirror("m2_b", "m1_b") + ", " + mirror("m_b", "m2_b"));

      assertEquals(3, results.size());
      String cause = results.get(0).getErrorMessage();
      String last = results.get(2).getErrorMessage();

      assertTrue(last.startsWith("Depends on table \"m2_b\" which failed to create"), last);
      assertTrue(last.contains(cause), last);
      assertEquals(last.indexOf(cause), last.lastIndexOf(cause), "the cause is repeated: " + last);
   }

   @Test
   void aDependentOfAMissingTableStillSaysItDoesNotExist() throws Exception {
      List<WorksheetTableResponse> results = create(mirror("m_b", "never_created"));

      assertEquals(1, results.size());
      assertEquals("Depends on table \"never_created\" which failed to create or does not exist.",
                   results.get(0).getErrorMessage());
   }

   private List<WorksheetTableResponse> create(String tablesJson) throws Exception {
      Worksheet ws = new Worksheet();
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      AssetRepository repository = mock(AssetRepository.class);
      when(viewsheetService.getAssetRepository()).thenReturn(repository);
      when(repository.getSheet(any(), any(), anyBoolean(), any())).thenReturn(ws);

      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(eq(USER), any(ResourceType.class), anyString(),
                                          any(ResourceAction.class))).thenReturn(true);
      DataSourceService dataSourceService = mock(DataSourceService.class);
      when(dataSourceService.checkPermission(anyString(), eq(ResourceAction.READ), eq(USER)))
         .thenReturn(true);

      JDBCDataSource ds = mock(JDBCDataSource.class);
      when(ds.getName()).thenReturn("ds83813");
      when(ds.getDatabaseTypeString()).thenReturn("h2");
      MetadataApiService metadataApiService = mock(MetadataApiService.class);
      when(metadataApiService.getJDBCDatasource("ds83813")).thenReturn(ds);
      XNode ordersMeta = new XNode("ORDERS");
      ordersMeta.setAttribute("type", "TABLE");
      when(metadataApiService.getTableMetaData(eq(ds), any(), any(), eq("ORDERS")))
         .thenReturn(ordersMeta);

      WorksheetTableService service = new WorksheetTableService(
         viewsheetService, metadataApiService,
         new InnerJoinService(viewsheetService, mock(DataSourceRegistry.class)),
         mock(LayoutGraphService.class), mock(QueryManagerService.class),
         mock(XRepository.class), new ObjectMapper(), dataSourceService, securityEngine);

      String worksheetId = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.WORKSHEET, "ws83813", null).toIdentifier();
      WorksheetTableRequest request = new ObjectMapper().readValue(
         "{ \"worksheetId\": \"" + worksheetId + "\", \"tables\": [ " + tablesJson + " ] }",
         WorksheetTableRequest.class);

      return service.createTables(request, USER).getTables();
   }
}
