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

import inetsoft.report.TableLens;
import inetsoft.report.XSessionManager;
import inetsoft.report.composition.execution.*;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.internal.table.XTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.TabularTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.tabular.*;
import inetsoft.uql.tabular.impl.TabularHandler;
import inetsoft.uql.util.*;
import inetsoft.util.*;
import inetsoft.util.credential.CredentialType;
import inetsoft.web.composer.model.BrowseDataModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85001. When a column's query fails, AssetQuery substitutes a design-time table whose
 * single row is a sample value ("XX" for a two-character string column), and browsing listed
 * it as the column's value. Each case runs the real BrowseDataController / AssetQuerySandbox /
 * XSessionManager / TabularHandler path; only the connector, which fails as the connectors do
 * (handleError with a null fallback), is stood in for.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  BrowseDataControllerFailedQueryTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class BrowseDataControllerFailedQueryTest {
   private static final String CAUSE = "select secret from t (jdbc:hive2://db.invalid:10000)";
   private static volatile Mode mode;
   // when set, only the query of this data source fails
   private static volatile String failingSource;
   private static int seq;

   private enum Mode { ROWS, NO_ROWS, FAIL }

   @Configuration
   static class TestConfig {
      @Bean
      Drivers drivers() {
         return mock(Drivers.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }

      @Bean
      inetsoft.mv.MVManager mvManager() {
         return mock(inetsoft.mv.MVManager.class);
      }

      @Bean
      XRepository testDataService() {
         return mock(XRepository.class);
      }

      @Bean
      XSessionManager xSessionManager(XRepository testDataService, XSessionService ss)
         throws Exception
      {
         XSessionManager manager =
            new XSessionManager(testDataService, ss, mock(DataSourceRegistry.class));
         manager.setCacheData(false);
         return manager;
      }
   }

   @Autowired
   private XDataService dataService;

   @BeforeEach
   @SuppressWarnings("unchecked")
   void setUp() throws Exception {
      TabularHandler handler = new TabularHandler();
      Field runtimes = TabularHandler.class.getDeclaredField("runtimes");
      runtimes.setAccessible(true);
      ((Map<String, TabularRuntime>) runtimes.get(handler)).put("Test85001", new TestRuntime());
      reset(dataService);
      when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
         .thenAnswer(inv -> handler.execute(inv.getArgument(1), inv.getArgument(2),
                                            inv.getArgument(3),
                                            (DataCacheVisitor) inv.getArgument(5)));
      mode = Mode.FAIL;
      failingSource = null;
      Tool.clearUserMessage();
      // the data cache outlives a test and would answer with its result
      AssetDataCache.getCache().clear();
   }

   @AfterEach
   void tearDown() {
      AssetQuery.THROW_EXECUTE_EXCEPTION.remove();
      Tool.clearUserMessage();
   }

   @Test
   void failedQueryIsRefusedWithoutItsCause() {
      AssetQuerySandbox box = new AssetQuerySandbox(worksheet(false));

      BrowseQueryFailedException ex =
         assertThrows(BrowseQueryFailedException.class, () -> browse(box, "T1", true));

      assertEquals("The column's values could not be read from the data source.",
                   ex.getMessage());
      assertNull(ex.getCause());
      assertNull(Tool.getUserMessage(), "no message may stay pending for the next request");
   }

   @Test
   void failedQueryOfTableBuiltOnTheSourceIsRefused() {
      AssetQuerySandbox box = new AssetQuerySandbox(worksheet(true));

      assertThrows(BrowseQueryFailedException.class, () -> browse(box, "M1", true));
      assertNull(Tool.getUserMessage());
   }

   @Test
   void failedQueryOfUnionOverTheSourceIsRefused() {
      Worksheet ws = worksheet(false);
      TableAssembly first = (TableAssembly) ws.getAssembly("T1");
      TableAssembly second = (TableAssembly) first.clone();
      second.getInfo().setName("T2");
      ws.addAssembly(second);
      TableAssemblyOperator operator = new TableAssemblyOperator();
      TableAssemblyOperator.Operator union = new TableAssemblyOperator.Operator();
      union.setOperation(TableAssemblyOperator.UNION);
      union.setLeftTable("T1");
      union.setRightTable("T2");
      operator.addOperator(union);
      ConcatenatedTableAssembly table = new ConcatenatedTableAssembly(
         ws, "U1", new TableAssembly[] { first, second },
         new TableAssemblyOperator[] { operator });
      ws.addAssembly(table);

      assertThrows(BrowseQueryFailedException.class,
                   () -> browse(new AssetQuerySandbox(ws), "U1", true));
      assertNull(Tool.getUserMessage());
   }

   // a union keeps its third and later members outside its left and right tables
   @ParameterizedTest
   @ValueSource(ints = { 1, 2, 3, 4 })
   void failedMemberOfUnionIsRefusedUntilItsSourceRecovers(int member) throws Exception {
      Worksheet ws = new Worksheet();
      TableAssembly[] members = new TableAssembly[4];
      TableAssemblyOperator[] operators = new TableAssemblyOperator[3];

      for(int i = 0; i < members.length; i++) {
         members[i] = addTabularTable(ws, "T" + (i + 1), "c1");
         // members defined alike would share one cached result
         members[i].setMaxRows(100 + i);

         if(i > 0) {
            TableAssemblyOperator.Operator union = new TableAssemblyOperator.Operator();
            union.setOperation(TableAssemblyOperator.UNION);
            union.setLeftTable("T" + i);
            union.setRightTable("T" + (i + 1));
            operators[i - 1] = new TableAssemblyOperator();
            operators[i - 1].addOperator(union);
         }
      }

      ConcatenatedTableAssembly table =
         new ConcatenatedTableAssembly(ws, "U1", members, operators);
      ws.addAssembly(table);
      ws.addAssembly(new MirrorTableAssembly(ws, "M1", table));
      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      failingSource = "ds85001-" + (seq - members.length + member);

      assertThrows(BrowseQueryFailedException.class, () -> browse(box, "U1", true));
      assertThrows(BrowseQueryFailedException.class, () -> browse(box, "M1", true));
      assertNull(Tool.getUserMessage());

      mode = Mode.ROWS;

      assertEquals(List.of("a", "b"), Arrays.asList(browse(box, "U1", true).values()));
      assertEquals(List.of("a", "b"), Arrays.asList(browse(box, "M1", true).values()));
   }

   // unpivoting copies the rows into a new table, which must keep the failed-query mark
   @Test
   void failedQueryOfUnpivotOverTheSourceIsRefused() {
      AssetQuerySandbox box = new AssetQuerySandbox(unpivotWorksheet(true));

      assertThrows(BrowseQueryFailedException.class, () -> browse(box, "P1", "c1", true));
      assertThrows(BrowseQueryFailedException.class, () -> browse(box, "P1", "Dimension", true));
      assertThrows(BrowseQueryFailedException.class, () -> browse(box, "M1", "c1", true));
      assertNull(Tool.getUserMessage());
   }

   @Test
   void unpivotListsValuesOnceTheSourceRecovers() throws Exception {
      AssetQuerySandbox box = new AssetQuerySandbox(unpivotWorksheet(true));
      assertThrows(BrowseQueryFailedException.class, () -> browse(box, "P1", "c1", true));
      mode = Mode.ROWS;

      assertEquals(List.of("a", "b"),
                   Arrays.asList(browse(box, "P1", "c1", true).values()));
      assertEquals(List.of("a", "b"),
                   Arrays.asList(browse(box, "M1", "c1", true).values()));
   }

   @Test
   void unpivotSampleIsNotCachedWithTheFlagOff() throws Exception {
      AssetQuerySandbox box = new AssetQuerySandbox(unpivotWorksheet(true));
      browse(box, "P1", "c1", false);
      mode = Mode.ROWS;

      assertEquals(List.of("a", "b"),
                   Arrays.asList(browse(box, "P1", "c1", false).values()));
   }

   // the column isn't found, so no browse query runs, but the failure's message is pending
   @Test
   void unpivotWithoutColumnsDoesNotLeakTheCause() {
      AssetQuerySandbox box = new AssetQuerySandbox(unpivotWorksheet(false));

      BrowseQueryFailedException ex = assertThrows(
         BrowseQueryFailedException.class, () -> browse(box, "P1", "c1", true));
      assertFalse(ex.getMessage().contains(CAUSE));
      assertNull(Tool.getUserMessage());
   }

   // the design table AssetQuery returns when no column remains carries no failed-query mark
   @Test
   void resultWithoutColumnsIsRefused() {
      BrowseDataController controller = new BrowseDataController();
      controller.setName("T1");
      controller.setColumn(stringColumn("c1"));
      TableLens empty = new XTableLens(new XEmbeddedTable(new String[0], new Object[0][0]));

      assertThrows(BrowseQueryFailedException.class,
                   () -> controller.checkFailedBrowse(empty, empty));
   }

   @Test
   void flagOffStillListsTheDesignSample() throws Exception {
      BrowseDataModel model = browse(new AssetQuerySandbox(worksheet(false)), "T1", false);

      assertEquals(List.of("XX"), Arrays.asList(model.values()));
   }

   @Test
   void failureIsNotCached() throws Exception {
      AssetQuerySandbox box = new AssetQuerySandbox(worksheet(false));
      assertThrows(BrowseQueryFailedException.class, () -> browse(box, "T1", true));
      mode = Mode.ROWS;

      assertEquals(List.of("a", "b"), Arrays.asList(browse(box, "T1", true).values()));
   }

   @Test
   void workingQueryListsValues() throws Exception {
      mode = Mode.ROWS;
      AssetQuerySandbox box = new AssetQuerySandbox(worksheet(false));

      assertEquals(List.of("a", "b"), Arrays.asList(browse(box, "T1", true).values()));
   }

   @Test
   void workingQueryWithoutRowsIsNotAFailure() throws Exception {
      mode = Mode.NO_ROWS;
      AssetQuerySandbox box = new AssetQuerySandbox(worksheet(false));

      assertEquals(0, browse(box, "T1", true).values().length);
   }

   @Test
   void columnSelectionIsResetAfterRefusal() {
      AssetQuerySandbox box = spy(new AssetQuerySandbox(worksheet(false)));

      assertThrows(BrowseQueryFailedException.class, () -> browse(box, "T1", true));

      // once before the browse query, once after it
      verify(box, times(2)).resetDefaultColumnSelection("T1");
   }

   @Test
   void columnSelectionIsResetWhenTheQueryThrows() throws Exception {
      AssetQuerySandbox box = spy(new AssetQuerySandbox(worksheet(false)));
      reset(dataService);
      when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
         .thenThrow(new MessageException("boom"));
      AssetQuery.THROW_EXECUTE_EXCEPTION.set(true);

      assertThrows(Exception.class, () -> browse(box, "T1", true));
      verify(box, times(2)).resetDefaultColumnSelection("T1");
   }

   private static BrowseDataModel browse(AssetQuerySandbox box, String table,
                                         boolean failOnFailedQuery) throws Exception
   {
      return browse(box, table, "c1", failOnFailedQuery);
   }

   private static BrowseDataModel browse(AssetQuerySandbox box, String table, String column,
                                         boolean failOnFailedQuery) throws Exception
   {
      BrowseDataController controller = new BrowseDataController();
      controller.setName(table);
      controller.setColumn(stringColumn(column));
      controller.setFailOnFailedQuery(failOnFailedQuery);
      return controller.process(box);
   }

   private static ColumnRef stringColumn(String name) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(XSchema.STRING);
      return ref;
   }

   // the tabular table T1 (column c1) and, if asked for, the mirror M1 over it
   private static Worksheet worksheet(boolean mirror) {
      return worksheet(mirror, "c1");
   }

   // T1 (columns c1, c2), the unpivot table P1 over it (header column c1) and the mirror M1 of P1
   private static Worksheet unpivotWorksheet(boolean populated) {
      Worksheet ws = worksheet(false, "c1", "c2");
      UnpivotTableAssembly table =
         new UnpivotTableAssembly(ws, "P1", (TableAssembly) ws.getAssembly("T1"));
      table.setHeaderColumns(1);

      if(populated) {
         ColumnSelection cols = new ColumnSelection();

         for(String name : new String[] { "c1", "Dimension", "Measure" }) {
            cols.addAttribute(stringColumn(name));
         }

         table.setColumnSelection(cols, false);
         table.setColumnSelection(cols.clone(), true);
      }

      ws.addAssembly(table);
      ws.addAssembly(new MirrorTableAssembly(ws, "M1", table));
      return ws;
   }

   private static Worksheet worksheet(boolean mirror, String... columns) {
      Worksheet ws = new Worksheet();
      TabularTableAssembly table = addTabularTable(ws, "T1", columns);

      if(mirror) {
         ws.addAssembly(new MirrorTableAssembly(ws, "M1", table));
      }

      return ws;
   }

   // a tabular table with a data source of its own
   private static TabularTableAssembly addTabularTable(Worksheet ws, String tableName,
                                                       String... columns)
   {
      TabularTableAssembly table = new TabularTableAssembly(ws, tableName);
      TestQuery query = new TestQuery();
      TestDataSource ds = new TestDataSource();
      ds.setName("ds85001-" + (++seq));
      query.setDataSource(ds);
      query.setOutputColumns(Arrays.stream(columns)
         .map(name -> XSchema.createPrimitiveType(name, String.class))
         .toArray(XTypeNode[]::new));
      ((TabularTableAssemblyInfo) table.getTableInfo()).setQuery(query);
      ColumnSelection cols = new ColumnSelection();

      for(String name : columns) {
         cols.addAttribute(stringColumn(name));
      }

      table.setColumnSelection(cols, false);
      table.setColumnSelection(cols.clone(), true);
      ws.addAssembly(table);
      return table;
   }

   public static class TestRuntime extends TabularRuntime {
      @Override
      public XTableNode runQuery(TabularQuery query, VariableTable params) {
         try {
            if(mode == Mode.FAIL && (failingSource == null ||
               failingSource.equals(query.getDataSource().getFullName())))
            {
               Tool.addUserMessage("Failed to execute query: " + CAUSE);
               throw new IOException(CAUSE);
            }
         }
         catch(Exception ex) {
            handleError(params, ex, () -> null);
         }

         boolean wide = query.getOutputColumns().length > 1;
         Object[][] data = wide ?
            new Object[][] { { "c1", "c2" }, { "a", "x" }, { "b", "y" } } :
            new Object[][] { { "c1" }, { "a" }, { "b" } };

         if(mode == Mode.NO_ROWS) {
            data = Arrays.copyOf(data, 1);
         }

         return new XTableTableNode(new DefaultTableLens(data));
      }

      @Override
      public void testDataSource(TabularDataSource<?> ds, VariableTable params) {
      }
   }

   static final class TestDataSource extends TabularDataSource<TestDataSource> {
      TestDataSource() {
         super("Test85001", TestDataSource.class);
      }

      @Override
      protected CredentialType getCredentialType() {
         return null;
      }
   }

   static final class TestQuery extends TabularQuery {
      TestQuery() {
         super("Test85001");
      }
   }
}
