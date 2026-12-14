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
import inetsoft.mv.MVManager;
import inetsoft.report.TableLens;
import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.DistributedTableCacheStore;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.*;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.Config;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.Plugins;
import inetsoft.util.credential.CredentialService;
import inetsoft.web.composer.ws.LayoutGraphService;
import inetsoft.web.composer.ws.joins.InnerJoinService;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.wiz.model.DeleteWorksheetTablesRequest;
import inetsoft.web.wiz.model.DeleteWorksheetTablesResponse;
import inetsoft.web.wiz.model.WorksheetTableRequest;
import inetsoft.web.wiz.model.WorksheetTablesResponse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Constructor;
import java.security.Principal;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83939: a /ws/table write replaces the stored worksheet, but a viewsheet runtime opened
 * on it keeps its own copy of the worksheet and the sandbox caches built from that copy, so a
 * chart opened before the write kept computing over the old worksheet. The write now refreshes
 * the caller's open runtimes on that worksheet.
 *
 * <p>The fixture worksheet holds an embedded table T (25 rows, 3 of them YEAR=2025) and a mirror
 * M of it. Version 1 of M filters YEAR=2025 (3 rows); version 2 drops the filter (25 rows),
 * which is what validate_worksheet does when it removes a filter.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               WorksheetTableServiceRuntimeRefresh83939Test.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WorksheetTableServiceRuntimeRefresh83939Test {
   @Configuration
   static class TestConfig {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }

      @Bean
      public Plugins plugins(BlobStorageManager blobStorageManager, Cluster cluster,
                             ApplicationEventPublisher eventPublisher)
      {
         return new Plugins(blobStorageManager.getStorage("plugins", true), cluster,
                            eventPublisher);
      }

      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      @Bean
      public Config config(Plugins plugins) {
         return new Config(plugins);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }
   }

   private static final Principal USER = user("admin");
   private static final Principal OTHER_USER = user("someoneElse");
   private static final String WS = "ws83939";

   @Test
   void createTablesRefreshesAnOpenRuntimeOnTheWorksheet() throws Exception {
      Fixture f = new Fixture(USER, WS);
      assertEquals(3, f.sandboxRows());
      assertEquals(3, f.chartRows());

      f.storeVersion2();
      WorksheetTablesResponse response = f.service().createTables(f.createRequest(), USER);

      assertEquals(25, f.sandboxRows(), "the runtime's worksheet sandbox still reads version 1");
      assertEquals(25, f.chartRows(), "the chart's cached data still reads version 1");
      assertEquals(List.of(f.rvs.getID()), response.getRefreshedViewsheets());
      assertTrue(response.getStaleViewsheets().isEmpty());
   }

   @Test
   void createTablesLeavesARuntimeOnAnotherWorksheetAlone() throws Exception {
      Fixture f = new Fixture(USER, "someOtherWorksheet");

      f.storeVersion2(WS);
      WorksheetTablesResponse response = f.service().createTables(f.createRequest(), USER);

      assertEquals(3, f.sandboxRows());
      assertEquals(3, f.chartRows());
      assertTrue(response.getRefreshedViewsheets().isEmpty());
   }

   @Test
   void createTablesLeavesAnotherUsersRuntimeAlone() throws Exception {
      Fixture f = new Fixture(OTHER_USER, WS);

      f.storeVersion2();
      WorksheetTablesResponse response = f.service().createTables(f.createRequest(), USER);

      assertEquals(3, f.sandboxRows());
      assertEquals(3, f.chartRows());
      assertTrue(response.getRefreshedViewsheets().isEmpty());
   }

   @Test
   void deleteTablesRefreshesAnOpenRuntimeOnTheWorksheet() throws Exception {
      Fixture f = new Fixture(USER, WS);
      assertEquals(3, f.sandboxRows());
      assertEquals(3, f.chartRows());

      f.storeVersion2();
      DeleteWorksheetTablesRequest request = new DeleteWorksheetTablesRequest();
      request.setWorksheetId(f.worksheetEntry(WS).toIdentifier());
      request.setTableNames(List.of("Extra"));
      DeleteWorksheetTablesResponse response = f.service().deleteTables(request, USER);

      assertEquals(List.of("Extra"), response.getDeleted());
      assertEquals(25, f.sandboxRows());
      assertEquals(25, f.chartRows());
      assertEquals(List.of(f.rvs.getID()), response.getRefreshedViewsheets());
   }

   @Test
   void aRuntimeThatFailsToRefreshIsReportedAndDoesNotFailTheWrite() throws Exception {
      Fixture f = new Fixture(USER, WS);
      f.storeVersion2();

      RuntimeViewsheet broken = mock(RuntimeViewsheet.class);
      Viewsheet brokenVs = new Viewsheet(f.worksheetEntry(WS));
      when(broken.getViewsheet()).thenReturn(brokenVs);
      when(broken.getUser()).thenReturn(USER);
      when(broken.getID()).thenReturn("broken-runtime");
      doThrow(new IllegalStateException("boom")).when(broken).resetRuntime();
      f.runtimes = new RuntimeSheet[] { broken, f.rvs };

      WorksheetTablesResponse response = f.service().createTables(f.createRequest(), USER);

      assertEquals(List.of("broken-runtime"), response.getStaleViewsheets());
      assertEquals(List.of(f.rvs.getID()), response.getRefreshedViewsheets());
      assertEquals(25, f.chartRows(), "one failing runtime stopped the others being refreshed");
   }

   private static Principal user(String name) {
      return new XPrincipal(new inetsoft.sree.security.IdentityID(name, "host-org"));
   }

   private static Worksheet build(boolean filtered, boolean withExtra) {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = new EmbeddedTableAssembly(ws, "T");
      Object[][] data = new Object[26][];
      data[0] = new Object[] { "YEAR", "PRICE" };

      for(int i = 1; i <= 25; i++) {
         data[i] = new Object[] { i <= 3 ? 2025 : 2024, i };
      }

      t.setEmbeddedData(new XEmbeddedTable(new String[] { XSchema.INTEGER, XSchema.INTEGER }, data));
      ws.addAssembly(t);
      MirrorTableAssembly m = new MirrorTableAssembly(ws, "M", t);
      ws.addAssembly(m);
      m.update();

      if(filtered) {
         DataRef year = m.getColumnSelection(false).getAttribute("YEAR");
         AssetCondition cond = new AssetCondition(XSchema.INTEGER);
         cond.setOperation(XCondition.EQUAL_TO);
         cond.addValue(2025);
         ConditionList list = new ConditionList();
         list.append(new ConditionItem(year, cond, 0));
         m.setPreConditionList(list);
      }

      if(withExtra) {
         MirrorTableAssembly extra = new MirrorTableAssembly(ws, "Extra", t);
         ws.addAssembly(extra);
         extra.update();
      }

      ws.setPrimaryAssembly("M");
      return ws;
   }

   private static final class Fixture {
      final AtomicReference<Worksheet> stored = new AtomicReference<>(build(true, true));
      final AssetRepository repository = mock(AssetRepository.class);
      final ViewsheetService viewsheetService = mock(ViewsheetService.class);
      final RuntimeViewsheet rvs;
      RuntimeSheet[] runtimes;

      Fixture(Principal owner, String runtimeWorksheet) throws Exception {
         when(repository.getSheet(any(), any(), anyBoolean(), any()))
            .thenAnswer(inv -> stored.get().clone());
         when(repository.getSheet(any(), any(), anyBoolean(), any(), anyBoolean()))
            .thenAnswer(inv -> stored.get().clone());
         doAnswer(inv -> {
            stored.set((Worksheet) ((Worksheet) inv.getArgument(1)).clone());
            return null;
         }).when(repository).setSheet(any(), any(), any(), anyBoolean());
         when(viewsheetService.getAssetRepository()).thenReturn(repository);

         Viewsheet vs = new Viewsheet(worksheetEntry(runtimeWorksheet));
         vs.update(repository, null, owner);
         TableVSAssembly table = new TableVSAssembly(vs, "TableV");
         table.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "M"));
         ColumnSelection cols = new ColumnSelection();
         cols.addAttribute(new ColumnRef(new AttributeRef(null, "YEAR")));
         cols.addAttribute(new ColumnRef(new AttributeRef(null, "PRICE")));
         table.setColumnSelection(cols);
         vs.addAssembly(table);

         AssetEntry vsEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                             AssetEntry.Type.VIEWSHEET, "vs83939", null);
         // the sandbox only computes real rows in runtime mode (a design-mode sheet reads
         // metadata); the refresh itself does not depend on the mode
         vsEntry.setProperty("viewer", "true");
         rvs = new RuntimeViewsheet(vsEntry, vs, owner, repository, viewsheetService,
                                    new HashMap<>(), true);
         rvs.setID("runtime83939");
         runtimes = new RuntimeSheet[] { rvs };
         when(viewsheetService.getRuntimeSheets(any())).thenAnswer(inv -> runtimes);
      }

      AssetEntry worksheetEntry(String name) {
         return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, name,
                               null);
      }

      /** What validate_worksheet's update does: replaces the stored worksheet only. */
      void storeVersion2() {
         storeVersion2(WS);
      }

      void storeVersion2(String name) {
         stored.set(build(false, true));
      }

      WorksheetTableService service() throws Exception {
         SecurityEngine securityEngine = mock(SecurityEngine.class);
         when(securityEngine.checkPermission(any(Principal.class), any(ResourceType.class),
                                             anyString(), any(ResourceAction.class)))
            .thenReturn(true);

         return new WorksheetTableService(
            viewsheetService, mock(MetadataApiService.class),
            new InnerJoinService(viewsheetService, mock(DataSourceRegistry.class)),
            mock(LayoutGraphService.class), mock(QueryManagerService.class),
            mock(XRepository.class), new ObjectMapper(), mock(DataSourceService.class),
            securityEngine);
      }

      WorksheetTableRequest createRequest() throws Exception {
         return new ObjectMapper().readValue(
            "{ \"worksheetId\": \"" + worksheetEntry(WS).toIdentifier() + "\", \"tables\": [] }",
            WorksheetTableRequest.class);
      }

      int sandboxRows() throws Exception {
         AssetQuerySandbox sandbox = rvs.getViewsheetSandbox().orElseThrow()
            .getAssetQuerySandbox();
         TableLens lens = sandbox.getTableLens("M", AssetQuerySandbox.RUNTIME_MODE);
         assertNotNull(lens);
         return rows(lens, 1);
      }

      int chartRows() throws Exception {
         ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
         Object data = box.getData("TableV");
         assertInstanceOf(TableLens.class, data);
         TableLens lens = (TableLens) data;
         lens.moreRows(0);
         return rows(lens, lens.getHeaderRowCount());
      }

      private static int rows(TableLens lens, int first) {
         int n = 0;

         for(int r = first; lens.moreRows(r); r++) {
            n++;
         }

         return n;
      }
   }
}
