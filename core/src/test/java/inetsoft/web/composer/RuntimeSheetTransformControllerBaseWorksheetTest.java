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
package inetsoft.web.composer;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.storage.KeyValueStorageManager;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.asset.sync.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.uql.util.Drivers;
import inetsoft.util.DefaultDebouncer;
import inetsoft.util.MessageException;
import inetsoft.util.ThreadContext;
import inetsoft.util.credential.CredentialService;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.lang.reflect.Constructor;
import java.security.Principal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug #85783: an open viewsheet keeps its own copy of its base worksheet, so after the data source
 * of that worksheet was renamed or moved it queried the old data source. The stored worksheet is
 * rewritten by the real rename transform, whose finished event reaches the controller through the
 * cluster, and the open viewsheet is a real runtime sheet over a Derby table.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
               RuntimeSheetTransformControllerBaseWorksheetTest.Config.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class RuntimeSheetTransformControllerBaseWorksheetTest {
   @Configuration
   static class Config {
      // loads the embedded Derby driver of the test sources
      @Bean
      @Primary
      Drivers testDrivers() throws Exception {
         Drivers drivers = mock(Drivers.class);
         when(drivers.getDriverClass(anyString()))
            .thenAnswer(inv -> Class.forName(inv.<String>getArgument(0)));
         return drivers;
      }

      @Bean
      DependencyStorageService dependencyStorageService(KeyValueStorageManager manager) {
         return DependencyStorageServiceTestAccess.create(manager);
      }

      @Bean
      CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }
   }

   private static final String DB = "memory:bug85783";
   private static final List<String> CITIES = List.of("Boston", "Denver");
   private static final AtomicInteger IDS = new AtomicInteger();

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         stmt.executeUpdate("create table orders (city varchar(20))");

         for(String city : CITIES) {
            stmt.executeUpdate("insert into orders values ('" + city + "')");
         }
      }
   }

   @BeforeEach
   void setUp() throws Exception {
      oldPrincipal = ThreadContext.getContextPrincipal();
      user = SUtil.getPrincipal(new IdentityID(
         XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()), null, false);
      ThreadContext.setContextPrincipal(user);
      javax.sql.DataSource pool = derby();
      when(connectionPools.getConnectionPool(any(), any())).thenReturn(pool);
      AssetDataCache.getCache().clearCache();

      id = "b85783_" + IDS.incrementAndGet();
      sourceName = id + "_ds";
      runHandlerResetsWithTheirChange();
      registry.init();
      registry.setDataSource(dataSource(sourceName), false);
      controller = new RuntimeSheetTransformController(
         viewsheetService, mock(SimpMessagingTemplate.class),
         mock(RuntimeSheetTransformServiceProxy.class), cluster);
      controller.addListener();
   }

   /**
    * XEngine resets every JDBC handler 500ms after a data source is removed, on a timer thread, and
    * a reset makes a query that is running on the handler fail. Left delayed, the reset caused by
    * the rename of one test runs during a query of a later test.
    */
   private void runHandlerResetsWithTheirChange() {
      DefaultDebouncer<Object> debouncer = mock(DefaultDebouncer.class);
      doAnswer(invocation -> {
         invocation.<Runnable>getArgument(3).run();
         return null;
      }).when(debouncer).debounce(any(), anyLong(), any(), any(Runnable.class));
      ReflectionTestUtils.setField(dataService, "changeDebouncer", debouncer);
   }

   @AfterEach
   void tearDown() throws Exception {
      try {
         controller.removeListener();

         for(String rid : opened) {
            viewsheetService.closeViewsheet(rid, user);
         }
      }
      finally {
         opened.clear();
         ThreadContext.setContextPrincipal(oldPrincipal);
      }
   }

   @Test
   void openViewsheetQueriesTheRenamedDataSource() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      RuntimeViewsheet rvs = open(saveViewsheet("vs", ws, null));
      assertEquals(CITIES, rows(box(rvs), "Table1"));

      // a render between the rewrite and the event caches the failed result
      cluster.removeMessageListener(controller);
      String renamed = renameSource(sourceName + "2");
      transform(ws, renamed, RenameInfo.DATA_SOURCE);
      AssetDataCache.getCache().clearCache();
      box(rvs).resetDataMap("Table1");
      assertNotEquals(CITIES, rows(box(rvs), "Table1"));

      controller.addListener();
      deliver(ws, renamed, RenameInfo.DATA_SOURCE);

      assertEquals(renamed, sourceOf(rvs.getViewsheet().getBaseWorksheet()));
      assertEquals(CITIES, rows(box(rvs), "Table1"));
   }

   @Test
   void openViewsheetFollowsADataSourceFolderRename() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      RuntimeViewsheet rvs = open(saveViewsheet("vs", ws, null));
      assertEquals(CITIES, rows(box(rvs), "Table1"));

      String renamed = renameSource(sourceName + "2");
      transform(ws, renamed, RenameInfo.DATA_SOURCE_FOLDER);

      assertEquals(renamed, sourceOf(rvs.getViewsheet().getBaseWorksheet()));
      assertEquals(CITIES, rows(box(rvs), "Table1"));
   }

   @Test
   void chartIsRedrawnFromTheRenamedDataSource() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      RuntimeViewsheet rvs = open(saveViewsheet("vs", ws, null));
      ViewsheetSandbox box = box(rvs);

      cluster.removeMessageListener(controller);
      String renamed = renameSource(sourceName + "2");
      transform(ws, renamed, RenameInfo.DATA_SOURCE);
      AssetDataCache.getCache().clearCache();
      box.resetDataMap("Chart1");
      box.clearGraph("Chart1");
      Object failed = box.getVGraphPair("Chart1", true, new Dimension(400, 300));
      controller.addListener();
      deliver(ws, renamed, RenameInfo.DATA_SOURCE);

      assertNotSame(failed, box.getVGraphPair("Chart1", true, new Dimension(400, 300)));
      assertEquals(CITIES, rows(box, "Chart1"));
   }

   @Test
   void embeddedViewsheetIsReloadedAndUndoHistoryIsKept() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      AssetEntry child = saveViewsheet("child", ws, null);
      RuntimeViewsheet rvs = open(saveViewsheet("outer", ws, child));
      ViewsheetSandbox box = box(rvs);
      assertEquals(CITIES, rows(box, "EVS.Table1"));

      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      rvs.getViewsheet().getAssembly("Table1").setPixelOffset(new Point(300, 40));
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
      int current = rvs.getCurrent();
      int savePoint = rvs.getSavePoint();

      String renamed = renameSource(sourceName + "2");
      transform(ws, renamed, RenameInfo.DATA_SOURCE);

      assertEquals(current, rvs.getCurrent());
      assertEquals(savePoint, rvs.getSavePoint());
      assertEquals(new Point(300, 40),
                   rvs.getViewsheet().getAssembly("Table1").getPixelOffset());
      assertEquals(CITIES, rows(box, "EVS.Table1"));
      assertEquals(CITIES, rows(box, "Table1"));

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertEquals(CITIES, rows(box, "Table1"));
   }

   @Test
   void homeAfterABookmarkQueriesTheRenamedDataSource() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      AssetEntry child = saveViewsheet("child", ws, null);
      AssetEntry entry = saveViewsheet("outer", ws, child);
      String rid = viewsheetService.openViewsheet(entry, user, true);
      opened.add(rid);
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(rid, user);
      reset(rvs);
      IdentityID owner = ((XPrincipal) user).getIdentityID();
      rvs.addBookmark("b1", VSBookmarkInfo.PRIVATE, owner, false);
      assertTrue(rvs.gotoBookmark("b1", owner, user));

      transform(ws, renameSource(sourceName + "2"), RenameInfo.DATA_SOURCE);
      assertTrue(rvs.gotoBookmark(VSBookmark.HOME_BOOKMARK, owner, user));
      AssetDataCache.getCache().clearCache();
      reset(rvs);

      assertEquals(CITIES, rows(box(rvs), "Table1"));
      assertEquals(CITIES, rows(box(rvs), "EVS.Table1"));
   }

   @Test
   void onlyTheEmbeddedViewsheetOnTheRenamedWorksheetIsReloaded() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      AssetEntry other = saveWorksheet("other");
      AssetEntry child = saveViewsheet("child", ws, null);
      RuntimeViewsheet rvs = open(saveViewsheet("outer", other, child));
      assertEquals(CITIES, rows(box(rvs), "EVS.Table1"));
      Worksheet base = rvs.getViewsheet().getBaseWorksheet();

      transform(ws, renameSource(sourceName + "2"), RenameInfo.DATA_SOURCE);

      assertSame(base, rvs.getViewsheet().getBaseWorksheet());
      assertEquals(CITIES, rows(box(rvs), "EVS.Table1"));
   }

   @Test
   void unsavedDataOfATableThatAFormWritesIsKept() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      AssetEntry entry = saveViewsheet("vs", ws, null);
      Viewsheet saved = (Viewsheet) repository().getSheet(entry, user, false, AssetContent.ALL);
      TableVSAssembly form = new TableVSAssembly(saved, "Form1");
      TableVSAssemblyInfo info = (TableVSAssemblyInfo) form.getInfo();
      info.setForm(true);
      info.setWriteBack(true);
      form.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "E1"));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(new ColumnRef(new AttributeRef("num")));
      form.setColumnSelection(columns);
      saved.addAssembly(form);
      repository().setSheet(entry, saved, user, true);
      RuntimeViewsheet rvs = open(entry);
      Viewsheet vs = rvs.getViewsheet();
      // the viewsheet reads the table through a mirror of the embedded table E1_O
      String data = "E1" + Viewsheet.OUTER_TABLE_SUFFIX;
      assertInstanceOf(MirrorTableAssembly.class, vs.getBaseWorksheet().getAssembly("E1"));
      ((EmbeddedTableAssembly) vs.getBaseWorksheet().getAssembly(data))
         .getEmbeddedData().setObject(1, 0, 99);

      transform(ws, renameSource(sourceName + "2"), RenameInfo.DATA_SOURCE);

      EmbeddedTableAssembly table =
         (EmbeddedTableAssembly) vs.getBaseWorksheet().getAssembly(data);
      assertEquals(99, table.getEmbeddedData().getObject(1, 0));
      assertEquals(1, table.getOriginalEmbeddedData().getObject(1, 0));
   }

   @Test
   void unsavedEmbeddedDataIsKeptAndStillResetsToTheStoredData() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      RuntimeViewsheet rvs = open(saveViewsheet("vs", ws, null));
      Viewsheet vs = rvs.getViewsheet();
      // as an input bound to a cell, and as a script write back that was not saved yet
      embedded(vs.getBaseWorksheet()).getEmbeddedData().setObject(1, 0, 99);
      embedded(vs.getOriginalWorksheet()).getEmbeddedData().setObject(2, 0, 88);

      String renamed = renameSource(sourceName + "2");
      transform(ws, renamed, RenameInfo.DATA_SOURCE);

      assertEquals(renamed, sourceOf(vs.getOriginalWorksheet()));
      EmbeddedTableAssembly base = embedded(vs.getBaseWorksheet());
      assertEquals(99, base.getEmbeddedData().getObject(1, 0));
      assertEquals(1, base.getOriginalEmbeddedData().getObject(1, 0));
      assertEquals(88, embedded(vs.getOriginalWorksheet()).getEmbeddedData().getObject(2, 0));
   }

   @Test
   void inputValueChangedByTheUserIsNotReplacedByThePassedParameter() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      RuntimeViewsheet rvs = open(saveViewsheet("vs", ws, null));
      ViewsheetSandbox box = box(rvs);
      TextInputVSAssembly input = (TextInputVSAssembly) rvs.getViewsheet().getAssembly("Input1");
      box.getVariableTable().put("Input1", "passed");
      box.resetRuntime();
      reset(rvs);
      assertEquals("passed", input.getSelectedObject());
      input.setSelectedObject("chosen");

      transform(ws, renameSource(sourceName + "2"), RenameInfo.DATA_SOURCE);
      reset(rvs);

      assertEquals("chosen", input.getSelectedObject());
   }

   @Test
   void staleWriteBackDoesNotRestoreTheOldDataSourceName() throws Exception {
      assertStaleWriteBackRefused();
   }

   @Test
   void staleWriteBackDoesNotRestoreTheOldDataSourceNameOfASqlQuery() throws Exception {
      sqlBound = true;
      assertStaleWriteBackRefused();
   }

   private void assertStaleWriteBackRefused() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      RuntimeViewsheet rvs = open(saveViewsheet("vs", ws, null));
      ViewsheetSandbox box = box(rvs);
      Viewsheet vs = rvs.getViewsheet();
      AssetRepository rep = rvs.getAssetRepository();
      box.saveWsData(rep, vs);
      box.saveWsData(rep, vs);

      // the event did not reach this viewsheet yet
      cluster.removeMessageListener(controller);
      String renamed = renameSource(sourceName + "2");
      transform(ws, renamed, RenameInfo.DATA_SOURCE);

      assertThrows(MessageException.class, () -> box.saveWsData(rep, vs));
      assertEquals(renamed, sourceOf(stored(ws)));

      controller.addListener();
      deliver(ws, renamed, RenameInfo.DATA_SOURCE);
      box.saveWsData(rep, vs);

      assertEquals(renamed, sourceOf(stored(ws)));
   }

   @Test
   void viewsheetOnAnOuterMirrorOfTheRenamedWorksheetIsReloaded() throws Exception {
      AssetEntry inner = saveWorksheet("inner");
      AssetEntry outer = entry(AssetEntry.Type.WORKSHEET, "outer");
      Worksheet ws = new Worksheet();
      WSAssembly[] copies = AssetUtil.copyOuterAssemblies(repository(), inner, null, ws, null);
      WSAssembly root = Arrays.stream(copies)
         .filter(a -> a instanceof BoundTableAssembly).findFirst().orElseThrow();
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "T1", inner, true, root);
      mirror.setAutoUpdate(true);
      ws.addAssembly(mirror);
      ws.setPrimaryAssembly("T1");
      addEmbedded(ws);
      repository().setSheet(outer, ws, user, true);
      RuntimeViewsheet rvs = open(saveViewsheet("vs", outer, null));
      ViewsheetSandbox box = box(rvs);
      assertEquals(CITIES, rows(box, "Table1"));
      box.saveWsData(rvs.getAssetRepository(), rvs.getViewsheet());

      String renamed = renameSource(sourceName + "2");
      // the outer worksheet's event comes before the inner worksheet was rewritten
      transform(outer, renamed, RenameInfo.DATA_SOURCE);
      transform(inner, renamed, RenameInfo.DATA_SOURCE);
      AssetDataCache.getCache().clearCache();
      box.resetDataMap("Table1");

      assertEquals(CITIES, rows(box, "Table1"));
   }

   @Test
   void otherRenamesAndOtherWorksheetsAreLeftAlone() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      AssetEntry other = saveWorksheet("other");
      RuntimeViewsheet rvs = open(saveViewsheet("vs", ws, null));
      Worksheet base = rvs.getViewsheet().getBaseWorksheet();

      deliver(other, sourceName + "2", RenameInfo.DATA_SOURCE);
      deliver(ws, sourceName + "2", RenameInfo.COLUMN);

      assertSame(base, rvs.getViewsheet().getBaseWorksheet());
   }

   @Test
   void selectionStillFiltersAfterTheReload() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      RuntimeViewsheet rvs = open(addSelectionList(saveViewsheet("vs", ws, null), null));
      ViewsheetSandbox box = box(rvs);
      selectBoston(rvs, "Sel1");
      assertEquals(List.of("Boston"), rows(box, "Table1"));
      assertEquals(List.of("Boston"), rows(box, "Chart1"));

      transform(ws, renameSource(sourceName + "2"), RenameInfo.DATA_SOURCE);

      assertEquals(List.of("Boston"), rows(box, "Table1"));
      assertEquals(List.of("Boston"), rows(box, "Chart1"));
   }

   @Test
   void selectionInAnEmbeddedViewsheetStillFiltersAfterTheReload() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      AssetEntry other = saveWorksheet("other");
      AssetEntry child = addSelectionList(saveViewsheet("child", ws, null), null);
      RuntimeViewsheet rvs = open(saveViewsheet("outer", other, child));
      ViewsheetSandbox box = box(rvs);
      selectBoston(rvs, "EVS.Sel1");
      assertEquals(List.of("Boston"), rows(box, "EVS.Table1"));

      transform(ws, renameSource(sourceName + "2"), RenameInfo.DATA_SOURCE);

      assertEquals(List.of("Boston"), rows(box, "EVS.Table1"));
   }

   @Test
   void sharedFilterStillFiltersTheEmbeddedViewsheetAfterTheReload() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      AssetEntry child = addSelectionList(saveViewsheet("child", ws, null), "city");
      RuntimeViewsheet rvs = open(addSelectionList(saveViewsheet("outer", ws, child), "city"));
      ViewsheetSandbox box = box(rvs);
      selectBoston(rvs, "Sel1");
      assertEquals(List.of("Boston"), rows(box, "Table1"));
      assertEquals(List.of("Boston"), rows(box, "EVS.Table1"));

      transform(ws, renameSource(sourceName + "2"), RenameInfo.DATA_SOURCE);

      assertEquals(List.of("Boston"), rows(box, "Table1"));
      assertEquals(List.of("Boston"), rows(box, "EVS.Table1"));
   }

   @Test
   void viewsheetClosedBeforeTheReloadIsLeftAlone() throws Exception {
      AssetEntry ws = saveWorksheet("ws");
      RuntimeViewsheet rvs = open(saveViewsheet("vs", ws, null));
      ViewsheetSandbox box = box(rvs);
      Viewsheet vs = rvs.getViewsheet();
      Worksheet base = vs.getBaseWorksheet();
      box.dispose();

      box.reloadBaseWorksheets(rvs.getAssetRepository(), sheet -> true, null);

      assertSame(base, vs.getBaseWorksheet());
   }

   /** Replace the data source by one with another name, as a rename or a move does. */
   private String renameSource(String name) {
      registry.setDataSource(dataSource(name), false);
      registry.removeDataSource(sourceName);
      return name;
   }

   /**
    * Rewrite the stored worksheet with the rename transform, which sends the finished event.
    */
   private void transform(AssetEntry ws, String renamed, int scope) throws Exception {
      assertTrue(DependencyTransformer.renameDep(renameInfo(ws, renamed, scope)));
      flush();
   }

   private void deliver(AssetEntry ws, String renamed, int scope) throws Exception {
      cluster.sendMessage(new RenameTransformFinishedEvent(ws, renameInfo(ws, renamed, scope)));
      flush();
   }

   private RenameDependencyInfo renameInfo(AssetEntry ws, String renamed, int scope) {
      RenameDependencyInfo dinfo = new RenameDependencyInfo();
      int table = sqlBound ?
         RenameInfo.SQL_TABLE | RenameInfo.PHYSICAL_TABLE : RenameInfo.PHYSICAL_TABLE;
      RenameInfo info = new RenameInfo(sourceName, renamed, table | scope);

      if(!sqlBound) {
         info.setSource("ORDERS");
      }

      dinfo.addRenameInfo(ws, info);
      return dinfo;
   }

   private void flush() throws Exception {
      controller.reloadExecutor.submit(() -> {}).get(1, TimeUnit.MINUTES);
   }

   private AssetRepository repository() {
      return viewsheetService.getAssetRepository();
   }

   private AssetEntry entry(AssetEntry.Type type, String name) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, id + "_" + name, null,
                            OrganizationManager.getInstance().getCurrentOrgID());
   }

   private Worksheet stored(AssetEntry entry) throws Exception {
      return (Worksheet) repository().getSheet(entry, null, false, AssetContent.ALL, false);
   }

   /** A worksheet with a table T1 on the data source and an embedded table E1. */
   private AssetEntry saveWorksheet(String name) throws Exception {
      Worksheet ws = new Worksheet();
      BoundTableAssembly table = sqlBound ? sqlTable(ws) : new PhysicalBoundTableAssembly(ws, "T1");

      if(!sqlBound) {
         table.setSourceInfo(new SourceInfo(SourceInfo.PHYSICAL_TABLE, sourceName, "ORDERS"));
      }

      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(city());
      table.setColumnSelection(columns, false);
      table.setColumnSelection((ColumnSelection) columns.clone(), true);
      ws.addAssembly(table);
      ws.setPrimaryAssembly("T1");
      addEmbedded(ws);

      AssetEntry entry = entry(AssetEntry.Type.WORKSHEET, name);
      repository().setSheet(entry, ws, user, true);
      return entry;
   }

   private SQLBoundTableAssembly sqlTable(Worksheet ws) throws Exception {
      JDBCDataSource ds = dataSource(sourceName);
      UniformSQL sql = new UniformSQL();
      sql.setSQLString("select ORDERS.CITY from ORDERS", false);
      sql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName("T1");
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(sql);

      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, "T1");
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, sourceName, sourceName));
      table.setSQLEdited(true);
      return table;
   }

   private static ColumnRef city() {
      ColumnRef column = new ColumnRef(new AttributeRef("CITY"));
      column.setDataType(XSchema.STRING);
      return column;
   }

   private static void addEmbedded(Worksheet ws) {
      EmbeddedTableAssembly embedded = new EmbeddedTableAssembly(ws, "E1");
      embedded.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.INTEGER }, new Object[][] { { "num" }, { 1 }, { 2 } }));
      ws.addAssembly(embedded);
   }

   private static EmbeddedTableAssembly embedded(Worksheet ws) {
      return (EmbeddedTableAssembly) ws.getAssembly("E1");
   }

   private static String sourceOf(Worksheet ws) {
      // the viewsheet's base worksheet may read the table through a mirror
      return Arrays.stream(ws.getAssemblies())
         .filter(a -> a instanceof BoundTableAssembly)
         .map(a -> ((BoundTableAssembly) a).getSourceInfo().getPrefix())
         .findFirst().orElseThrow();
   }

   /**
    * A viewsheet with a table and a chart on T1 and a text input, and optionally the embedded
    * viewsheet {@code child}.
    */
   private AssetEntry saveViewsheet(String name, AssetEntry ws, AssetEntry child)
      throws Exception
   {
      Viewsheet vs = new Viewsheet(ws);
      AssetEntry entry = entry(AssetEntry.Type.VIEWSHEET, name);
      vs.update(repository(), entry, user);

      TableVSAssembly table = new TableVSAssembly(vs, "Table1");
      table.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "T1"));
      ColumnSelection columns = new ColumnSelection();
      columns.addAttribute(city());
      table.setColumnSelection(columns);
      vs.addAssembly(table);

      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "T1"));
      inetsoft.uql.viewsheet.graph.VSChartDimensionRef dimension =
         new inetsoft.uql.viewsheet.graph.VSChartDimensionRef();
      dimension.setGroupColumnValue("CITY");
      dimension.setDataType(XSchema.STRING);
      chart.getVSChartInfo().addXField(dimension);
      vs.addAssembly(chart);

      vs.addAssembly(new TextInputVSAssembly(vs, "Input1"));

      if(child != null) {
         Viewsheet embedded =
            (Viewsheet) repository().getSheet(child, user, false, AssetContent.ALL);
         embedded = embedded.clone();
         embedded.getInfo().setName("EVS");
         embedded.setEntry(child);
         vs.addAssembly(embedded);
      }

      repository().setSheet(entry, vs, user, true);
      return entry;
   }

   /** Add a selection list on the CITY column of T1, optionally with a shared filter id. */
   private AssetEntry addSelectionList(AssetEntry entry, String filterId) throws Exception {
      Viewsheet vs = (Viewsheet) repository().getSheet(entry, user, false, AssetContent.ALL);
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "Sel1");
      list.setTableName("T1");
      list.setDataRef(city());
      vs.addAssembly(list);

      if(filterId != null) {
         vs.getViewsheetInfo().setFilterID("Sel1", filterId);
      }

      repository().setSheet(entry, vs, user, true);
      return entry;
   }

   private static void selectBoston(RuntimeViewsheet rvs, String name) throws Exception {
      SelectionValue value = new SelectionValue("Boston", "Boston");
      value.setSelected(true);
      SelectionList selected = new SelectionList();
      selected.addSelectionValue(value);
      ((SelectionListVSAssembly) rvs.getViewsheet().getAssembly(name))
         .setStateSelectionList(selected);
      box(rvs).processChange(name, VSAssembly.OUTPUT_DATA_CHANGED, new ChangedAssemblyList());
   }

   private RuntimeViewsheet open(AssetEntry entry) throws Exception {
      String rid = viewsheetService.openViewsheet(entry, user, false);
      opened.add(rid);
      RuntimeViewsheet rvs = viewsheetService.getViewsheet(rid, user);
      reset(rvs);
      return rvs;
   }

   private static ViewsheetSandbox box(RuntimeViewsheet rvs) {
      return rvs.getViewsheetSandbox().orElseThrow();
   }

   private static void reset(RuntimeViewsheet rvs) {
      box(rvs).reset(null, rvs.getViewsheet().getAssemblies(), new ChangedAssemblyList(),
                     true, true, null);
   }

   /** The values of the first column of a table or chart, empty if the query failed. */
   private static List<String> rows(ViewsheetSandbox box, String name) {
      List<String> rows = new ArrayList<>();

      try {
         Object data = box.getData(name);

         if(data instanceof XTable table) {
            for(int r = table.getHeaderRowCount(); table.moreRows(r); r++) {
               rows.add(String.valueOf(table.getObject(r, 0)));
            }
         }
         else if(data instanceof inetsoft.graph.data.DataSet set) {
            for(int r = 0; r < set.getRowCount(); r++) {
               rows.add(String.valueOf(set.getData(0, r)));
            }
         }
      }
      catch(Exception ex) {
         rows.add(ex.toString());
      }

      Collections.sort(rows);
      return rows;
   }

   private static JDBCDataSource dataSource(String name) {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName(name);
      ds.setCustom(true);
      ds.setCustomEditMode(true);
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setCustomUrl("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      return ds;
   }

   private static javax.sql.DataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }

   @Autowired
   private XRepository dataService;
   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private DataSourceRegistry registry;
   @Autowired
   private ConnectionPoolFactory connectionPools;
   @Autowired
   private Cluster cluster;
   private final List<String> opened = new ArrayList<>();
   private RuntimeSheetTransformController controller;
   private Principal user;
   private Principal oldPrincipal;
   private String id;
   private String sourceName;
   private boolean sqlBound;
}
