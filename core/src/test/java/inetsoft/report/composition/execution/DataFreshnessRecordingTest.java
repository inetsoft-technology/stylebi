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
package inetsoft.report.composition.execution;

import inetsoft.mv.RuntimeMV;
import inetsoft.report.TableLens;
import inetsoft.report.composition.execution.DataFreshnessTracker.Fetch;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.SQLBoundTableAssemblyInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.QueryManager;
import inetsoft.uql.util.XUtil;
import inetsoft.util.CoreTool;
import org.apache.derby.jdbc.EmbeddedDataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Method;
import java.sql.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83868 criteria 7, 8 and 17 on the real recording path: the viewer's data is read through
 * {@link AssetDataCache#getData} (a cache hit creates no query at all), a fresh query records
 * the time it ran, a hit from another session's box brings the time of the first fetch, and an
 * MV table counts its MV creation time. Real AssetQuerySandbox, AssetDataCache and
 * JDBC query on Derby, set up as in AliasedTableCancelTest (needs a Spring context for the
 * data source machinery).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  RowFetchFailureTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataFreshnessRecordingTest {
   private static final String DB = "memory:rowfetchfailure";

   @BeforeAll
   static void createTable() throws Exception {
      try(Connection conn = derby().getConnection(); Statement stmt = conn.createStatement()) {
         try {
            stmt.executeUpdate("drop table dfr");
         }
         catch(Exception ignore) {
            // first run
         }

         stmt.executeUpdate("create table dfr (id int)");
         stmt.executeUpdate("insert into dfr values (1)");
         stmt.executeUpdate("insert into dfr values (2)");
      }
   }

   @AfterEach
   void cleanup() {
      XUtil.VS_ASSEMBLY.set(null);
      CoreTool.clearUserMessage();
   }

   private static TableLens read(Worksheet ws, AssetQuerySandbox box, String name, String vsName)
      throws Exception
   {
      XUtil.VS_ASSEMBLY.set(vsName);
      TableAssembly table = (TableAssembly) ws.getAssembly(name).clone();
      box.setQueryManager(new QueryManager());
      TableLens lens = AssetDataCache.getCache().getData(null, table, box, new QueryManager());
      assertNotNull(lens, "the query failed, see the log");
      lens.moreRows(XTable.EOT);
      return lens;
   }

   // criterion 8: a fresh query records the time it ran, for the table and for the assembly
   @Test
   void freshQueryRecordsItsOwnQueryTime() throws Exception {
      Worksheet ws = new Worksheet();
      sqlTable(ws, "F1", "select dfr.id from dfr where dfr.id > -" + System.nanoTime());
      AssetQuerySandbox box = new AssetQuerySandbox(ws);

      long before = System.currentTimeMillis();
      read(ws, box, "F1", "Chart1");
      long after = System.currentTimeMillis();

      Fetch byTable = box.getFetchRecord("F1");
      Fetch byAssembly = box.getAssemblyFetchRecord("Chart1");
      assertNotNull(byTable);
      assertNotNull(byAssembly);
      assertTrue(byTable.time() >= before && byTable.time() <= after, "" + byTable.time());
      assertEquals(byTable, byAssembly);
      assertFalse(byTable.mv());
   }

   // criterion 7: a hit from another session's result shows the first fetch time, not the open time
   @Test
   void cacheHitFromAnotherBoxKeepsTheFirstFetchTime() throws Exception {
      Worksheet ws = new Worksheet();
      sqlTable(ws, "H1", "select dfr.id from dfr where dfr.id > -" + System.nanoTime());

      AssetQuerySandbox a = new AssetQuerySandbox(ws);
      read(ws, a, "H1", "Chart1");
      long fetched = a.getFetchRecord("H1").time();

      Thread.sleep(1200);

      AssetQuerySandbox b = new AssetQuerySandbox(ws);
      long open = System.currentTimeMillis();
      read(ws, b, "H1", "Table1");

      assertTrue(open - fetched >= 1200, "test needs the open to be later than the fetch");
      assertEquals(fetched, b.getFetchRecord("H1").time(),
                   "the stamp must show the fetch time of the shared result, not the open time");
      assertEquals(fetched, b.getAssemblyFetchRecord("Table1").time());
      assertFalse(b.getFetchRecord("H1").mv());
   }

   // criterion 17 (c) / 5: a table whose query is the chosen MV counts the MV creation time
   @Test
   void mvTableCountsTheMvCreationTime() {
      long mvTime = 1_000_000L;
      TableAssembly table = mock(TableAssembly.class);
      when(table.getName()).thenReturn("M1");
      when(table.getProperty("isDetail")).thenReturn(null);
      when(table.getRuntimeMV()).thenReturn(
         new RuntimeMV(null, null, "Chart1", "M1", "some.mv", false, mvTime, null));
      AssetQuerySandbox box = mock(AssetQuerySandbox.class);
      TableFilter2 data = mock(TableFilter2.class);
      when(data.getTimestamp()).thenReturn(9_000_000L);
      XUtil.VS_ASSEMBLY.set("Chart1");

      AssetDataCache.recordFetch(table, box, data, 0L);

      verify(box).recordFetch("M1", mvTime, true);
      verify(box).recordAssemblyFetch("Chart1", mvTime, true);
   }

   // a table that carries a RuntimeMV but whose MV is not enabled is not MV-backed
   @Test
   void mvThatIsNotChosenIsPlain() {
      TableAssembly table = mock(TableAssembly.class);
      when(table.getName()).thenReturn("M2");
      when(table.getRuntimeMV()).thenReturn(
         new RuntimeMV(null, null, "Chart1", "M2", "some.mv", false, 1_000_000L, null));
      ViewsheetSandbox vbox = mock(ViewsheetSandbox.class);
      when(vbox.isMVEnabled(false)).thenReturn(false);
      AssetQuerySandbox box = mock(AssetQuerySandbox.class);
      when(box.getViewsheetSandbox()).thenReturn(vbox);
      TableFilter2 data = mock(TableFilter2.class);
      when(data.getTimestamp()).thenReturn(9_000_000L);

      AssetDataCache.recordFetch(table, box, data, 0L);

      verify(box).recordFetch("M2", 9_000_000L, false);
   }

   // E1: embedded data has no fetch, a mirror of an embedded table neither
   @Test
   void embeddedAndMirrorOfEmbeddedAreNotRecorded() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly embedded = new EmbeddedTableAssembly(ws, "Data");
      ws.addAssembly(embedded);
      MirrorTableAssembly mirror = new MirrorTableAssembly(ws, "Mirror", embedded);
      ws.addAssembly(mirror);

      assertFalse(DataFreshnessTracker.hasQuery(embedded));
      assertFalse(DataFreshnessTracker.hasQuery(mirror));

      AssetQuerySandbox box = mock(AssetQuerySandbox.class);
      TableFilter2 data = mock(TableFilter2.class);
      when(data.getTimestamp()).thenReturn(System.currentTimeMillis());
      AssetDataCache.recordFetch(embedded, box, data, 0L);
      AssetDataCache.recordFetch(mirror, box, data, 0L);

      verify(box, never()).recordFetch(anyString(), anyLong(), anyBoolean());
      verify(box, never()).recordAssemblyFetch(any(), anyLong(), anyBoolean());
      // embedded only: nothing to tell the viewer
      assertNull(DataFreshnessTracker.compute(List.of()));
   }

   // E2: embedded + query table: only the query table counts
   @Test
   void embeddedPlusQueryOnlyTheQueryCounts() throws Exception {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly embedded = new EmbeddedTableAssembly(ws, "Data");
      ws.addAssembly(embedded);
      SQLBoundTableAssembly sql = sqlTable(ws, "Q1", "select dfr.id from dfr");
      assertTrue(DataFreshnessTracker.hasQuery(sql));

      AssetQuerySandbox box = new AssetQuerySandbox(ws);
      TableFilter2 data = mock(TableFilter2.class);
      when(data.getTimestamp()).thenReturn(5_000L);
      XUtil.VS_ASSEMBLY.set("Table1");
      AssetDataCache.recordFetch(embedded, box, data, 0L);
      XUtil.VS_ASSEMBLY.set("Table2");
      AssetDataCache.recordFetch(sql, box, data, 0L);

      assertNull(box.getFetchRecord("Data"));
      assertNull(box.getAssemblyFetchRecord("Table1"));
      assertEquals(5_000L, box.getAssemblyFetchRecord("Table2").time());
   }

   // an MV built on an embedded table is a real snapshot: it is recorded although the table
   // itself has no query (Construction Dashboard, Census)
   @Test
   void mvOnEmbeddedTableIsRecorded() {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly embedded = new EmbeddedTableAssembly(ws, "Data");
      ws.addAssembly(embedded);
      embedded.setRuntimeMV(
         new RuntimeMV(null, null, "Chart1", "Data", "some.mv", false, 2_000L, null));
      AssetQuerySandbox box = mock(AssetQuerySandbox.class);
      TableFilter2 data = mock(TableFilter2.class);
      when(data.getTimestamp()).thenReturn(9_000L);
      XUtil.VS_ASSEMBLY.set("Chart1");

      AssetDataCache.recordFetch(embedded, box, data, 0L);
      verify(box).recordFetch("Data", 2_000L, true);

      // a hit carrying the MV time of the result
      AssetQuerySandbox box2 = mock(AssetQuerySandbox.class);
      EmbeddedTableAssembly plain = new EmbeddedTableAssembly(ws, "Data2");
      when(data.getMVTime()).thenReturn(2_000L);
      AssetDataCache.recordFetch(plain, box2, data, 0L);
      verify(box2).recordFetch("Data2", 2_000L, true);
   }

   // B: the MV time travels with the cached result, so a hit knows it is an MV result
   @Test
   void mvTimeOfTheResultIsUsedOnAHit() throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly sql = sqlTable(ws, "V1", "select dfr.id from dfr");
      AssetQuerySandbox box = mock(AssetQuerySandbox.class);
      TableFilter2 data = mock(TableFilter2.class);
      when(data.getTimestamp()).thenReturn(9_000_000L);
      when(data.getMVTime()).thenReturn(3_000L);
      XUtil.VS_ASSEMBLY.set("Chart1");

      AssetDataCache.recordFetch(sql, box, data, 0L);

      verify(box).recordFetch("V1", 3_000L, true);
      verify(box).recordAssemblyFetch("Chart1", 3_000L, true);
   }

   // the tracker over a real sandbox's records: mixed MV and plain, oldest wins, not MV-backed
   @Test
   void collectedRecordsFeedTheTracker() {
      AssetQuerySandbox box = new AssetQuerySandbox(new Worksheet());
      box.recordAssemblyFetch("A", 3_000L, true);
      box.recordAssemblyFetch("B", 9_100L, false);

      List<Fetch> fetches = List.of(box.getAssemblyFetchRecord("A"),
                                    box.getAssemblyFetchRecord("B"));
      var command = DataFreshnessTracker.compute(fetches);

      assertEquals(3_000L, command.getOldestFetchTime());
      assertFalse(command.isMvBacked());
   }

   private static SQLBoundTableAssembly sqlTable(Worksheet ws, String name, String text)
      throws Exception
   {
      UniformSQL usql = new UniformSQL();
      Method parse = UniformSQL.class.getDeclaredMethod("parse", String.class, int.class,
                                                        long.class);
      parse.setAccessible(true);
      parse.invoke(usql, text, 0, 4000L);
      usql.setSQLString(text, false);
      assertEquals(UniformSQL.PARSE_SUCCESS, usql.getParseResult(), text);

      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("datafreshnessrecording");
      ds.setDriver("org.apache.derby.jdbc.EmbeddedDriver");
      ds.setURL("jdbc:derby:" + DB);
      ds.setRequireLogin(false);
      usql.setDataSource(ds);
      JDBCQuery query = new JDBCQuery();
      query.setName(name);
      query.setUserQuery(true);
      query.setDataSource(ds);
      query.setSQLDefinition(usql);

      SQLBoundTableAssembly table = new SQLBoundTableAssembly(ws, name);
      SQLBoundTableAssemblyInfo info = (SQLBoundTableAssemblyInfo) table.getTableInfo();
      info.setQuery(query);
      info.setSourceInfo(new SourceInfo(SourceInfo.DATASOURCE, ds.getName(), ds.getName()));
      table.setSQLEdited(true);

      ColumnSelection selection = new ColumnSelection();
      ColumnRef ref = new ColumnRef(new AttributeRef("id"));
      ref.setDataType(XSchema.INTEGER);
      selection.addAttribute(ref);
      table.setColumnSelection(selection, false);
      table.setColumnSelection((ColumnSelection) selection.clone(), true);
      table.setSQLMergeable(false);
      ws.addAssembly(table);
      return table;
   }

   private static EmbeddedDataSource derby() {
      EmbeddedDataSource ds = new EmbeddedDataSource();
      ds.setDatabaseName(DB);
      ds.setCreateDatabase("create");
      return ds;
   }
}
