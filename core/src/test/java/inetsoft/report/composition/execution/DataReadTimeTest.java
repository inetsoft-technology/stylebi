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
package inetsoft.report.composition.execution;

import inetsoft.mv.MVAssetQuery;
import inetsoft.mv.RuntimeMV;
import inetsoft.report.TableLens;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.DataTime;
import inetsoft.uql.viewsheet.internal.richtitle.FooterFixtures;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * How the reads of a query's parts are collected, also from other threads and from a cache.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataReadTimeTest {
   @AfterEach
   void nothingIsLeftOnTheThread() {
      assertNull(DataReadTime.current());
   }

   @Test
   void theOldestReadCountsAndATypedPartDoesNot() {
      DataReadTime.add(5);
      DataReadTime reads = DataReadTime.begin();
      assertEquals(DataReadTime.NONE, reads.get());
      DataReadTime.add(DataReadTime.NONE);
      DataReadTime.add(200);
      DataReadTime.add(100);
      DataReadTime.add(300);
      reads.end();

      assertEquals(100, reads.get());
      assertFalse(reads.isFailed());
   }

   @Test
   void aPartCountsForTheWholeUnlessItIsReadApart() {
      DataReadTime whole = DataReadTime.begin();
      DataReadTime.add(200);
      DataReadTime part = DataReadTime.begin();
      DataReadTime.add(100);
      assertEquals(200, whole.get(), "not before it ends");
      part.end();
      DataReadTime other = DataReadTime.begin();
      DataReadTime.add(50);
      DataReadTime.addFailure();
      other.endApart();
      whole.end();

      assertEquals(100, whole.get());
      assertFalse(whole.isFailed());
      assertTrue(other.isFailed());

      whole = DataReadTime.begin();
      part = DataReadTime.begin();
      DataReadTime.addFailure();
      part.end();
      whole.end();
      assertTrue(whole.isFailed());
   }

   @Test
   void anUnknownTimeStaysUnknown() {
      DataReadTime reads = DataReadTime.begin();
      DataReadTime.add(100);
      DataReadTime.add(DataReadTime.UNKNOWN);
      DataReadTime.add(50);
      DataReadTime.addFailure();
      reads.endApart();

      assertEquals(DataReadTime.UNKNOWN, reads.get());
      assertTrue(reads.isFailed());
   }

   @Test
   void partsReadOnOtherThreadsCount() throws Exception {
      for(int failing : new int[] { -1, 1 }) {
         DataReadTime reads = DataReadTime.begin();
         join(200, 100, failing).getPostBaseTableLens0(new VariableTable());
         reads.end();
         assertEquals(100, reads.get(), "join");
         assertEquals(failing >= 0, reads.isFailed());

         reads = DataReadTime.begin();
         union(100, 200, failing).getPostBaseTableLens(new VariableTable());
         reads.end();
         assertEquals(100, reads.get(), "union");
         assertEquals(failing >= 0, reads.isFailed());
      }
   }

   // two parts end at the same moment, the failed one and one that is fine
   @Test
   void aFailureIsNotLostToAPartThatEndsWithIt() throws Exception {
      DataReadTime fine = DataReadTime.begin();
      fine.endApart();
      DataReadTime failed = DataReadTime.begin();
      DataReadTime.addFailure();
      failed.endApart();
      DataReadTime[] wholes = new DataReadTime[ROUNDS];

      for(int i = 0; i < ROUNDS; i++) {
         wholes[i] = DataReadTime.begin();
         wholes[i].endApart();
      }

      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
      BooleanSupplier inTime = () -> System.nanoTime() - end < 0;
      AtomicInteger round = new AtomicInteger(-1);
      AtomicInteger ended = new AtomicInteger();
      Thread other = new Thread(() -> {
         for(int i = 0; i < ROUNDS; i++) {
            while(round.get() < i) {
               if(!inTime.getAsBoolean()) {
                  return;
               }

               Thread.yield();
            }

            wholes[i].addAll(fine);
            ended.incrementAndGet();
         }
      });
      other.setDaemon(true);
      other.start();
      int rounds = 0;
      int lost = 0;

      while(rounds < ROUNDS && inTime.getAsBoolean()) {
         round.set(rounds);
         wholes[rounds].addAll(failed);

         while(ended.get() <= rounds && inTime.getAsBoolean()) {
            Thread.yield();
         }

         if(ended.get() > rounds) {
            lost += wholes[rounds].isFailed() ? 0 : 1;
            rounds++;
         }
      }

      other.join(10_000);
      assertFalse(other.isAlive());
      assertTrue(rounds > 0, "premise: the parts ended together");
      assertEquals(0, lost, "of " + rounds);
   }

   @Test
   void onlyTablesThatReadASourceAreSources() {
      Worksheet ws = new Worksheet();
      TableAssembly query = new BoundTableAssembly(ws, "Query");
      TableAssembly typed = new EmbeddedTableAssembly(ws, "Typed");
      TableAssembly other = new DataTableAssembly(ws, "Other");
      ws.addAssembly(query);
      ws.addAssembly(typed);
      ws.addAssembly(other);

      assertTrue(DataReadTime.isSource(query));
      assertFalse(DataReadTime.isSource(typed));
      assertFalse(DataReadTime.isSource(other));
      assertTrue(DataReadTime.isSource(new MirrorTableAssembly(
         ws, "M1", new MirrorTableAssembly(ws, "M0", query))));
      assertFalse(DataReadTime.isSource(new MirrorTableAssembly(ws, "M2", typed)));
      assertFalse(DataReadTime.isSource(new MirrorTableAssembly(ws, "M3", other)));
   }

   // a view under a join or a mirror
   @Test
   void aViewCountsWithItsBuildTime() throws Exception {
      assertEquals(100, viewTime(100));
      assertEquals(DataReadTime.UNKNOWN, viewTime(0), "no build time");
   }

   private static long viewTime(long built) throws Exception {
      Worksheet ws = new Worksheet();
      TableAssembly table = new BoundTableAssembly(ws, "Query");
      table.setRuntimeMV(new RuntimeMV(null, null, "Chart1", "Query", "some.mv", false, built, null));
      // its rows come from the branch for design data, then it goes on as at runtime
      MVAssetQuery view = mock(MVAssetQuery.class, inv -> {
         switch(inv.getMethod().getName()) {
         case "getTableLens":
            return inv.callRealMethod();
         case "getDesignTableLens":
            ReflectionTestUtils.setField(inv.getMock(), "mode", AssetQuerySandbox.RUNTIME_MODE);
            return lens();
         case "getTable":
            return table;
         default:
            return RETURNS_DEFAULTS.answer(inv);
         }
      });
      ReflectionTestUtils.setField(view, "box", mock(AssetQuerySandbox.class));
      ReflectionTestUtils.setField(view, "mode", AssetQuerySandbox.DESIGN_MODE);
      ReflectionTestUtils.setField(view, "table", table);
      DataReadTime reads = DataReadTime.begin();

      try {
         DataReadTime.add(System.currentTimeMillis());
         view.getTableLens(new VariableTable());
      }
      finally {
         reads.end();
      }

      return reads.get();
   }

   @Test
   void theTimeTravelsWithTheResult() throws Exception {
      TableFilter2 result = new TableFilter2(lens());
      assertEquals(DataReadTime.NONE, result.getReadTime(), "until it is known");
      result.setReadTime(100);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(result);
      }

      try(ObjectInputStream in = new ObjectInputStream(
         new ByteArrayInputStream(bytes.toByteArray())))
      {
         assertEquals(100, ((TableFilter2) in.readObject()).getReadTime());
      }

      assertEquals(100, result.clone().getReadTime());
   }

   @Test
   void aChartIsToldTheTimeOfItsPlot() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setFooter(FooterFixtures.updated());
      VGraphPair pair = mock(VGraphPair.class);
      ChartDataTime.record(pair, info);
      ChartDataTime.record(null, info);
      ChartDataTime.record(pair, null);
      assertEquals(DataTime.PENDING, info.getDataTime(), "its data isn't there yet");

      when(pair.getDataTime()).thenReturn(DataTime.of(100));
      ChartDataTime.record(pair, info);
      assertEquals(DataTime.of(100), info.getDataTime());

      when(pair.getDataTime()).thenReturn(DataTime.of(200));
      when(pair.isCancelled()).thenReturn(true);
      ChartDataTime.record(pair, info);
      assertEquals(DataTime.of(100), info.getDataTime(), "a cancelled plot isn't shown");

      when(pair.isCancelled()).thenReturn(false);
      info.setFooter(FooterFixtures.texts("Source"));
      ChartDataTime.record(pair, info);
      info.setFooter(FooterFixtures.updated());
      info.setVizMark(null);
      ChartDataTime.record(pair, info);
      assertEquals(DataTime.of(100), info.getDataTime(), "no active footer asks for it");
   }

   private static TableLens lens() {
      return new DefaultTableLens(new Object[][] { { "col" }, { 1 } });
   }

   private static JoinQuery join(long first, long second, int failing) throws Exception {
      JoinQuery query = mock(JoinQuery.class, CALLS_REAL_METHODS);
      AbstractJoinTableAssembly table = mock(AbstractJoinTableAssembly.class);
      when(table.getOperator(anyString(), anyString()))
         .thenReturn(operator(TableAssemblyOperator.MERGE_JOIN));
      fill(query, table, first, second, failing);
      return query;
   }

   private static ConcatenatedQuery union(long first, long second, int failing) throws Exception {
      ConcatenatedQuery query = mock(ConcatenatedQuery.class, CALLS_REAL_METHODS);
      ConcatenatedTableAssembly table = mock(ConcatenatedTableAssembly.class);
      when(table.getOperator(anyString(), anyString()))
         .thenReturn(operator(TableAssemblyOperator.UNION));
      fill(query, table, first, second, failing);
      return query;
   }

   private static void fill(AssetQuery query, TableAssembly table, long first, long second,
                            int failing) throws Exception
   {
      TableAssembly[] tables = { mock(TableAssembly.class), mock(TableAssembly.class) };
      when(tables[0].getName()).thenReturn("T0");
      when(tables[1].getName()).thenReturn("T1");
      ReflectionTestUtils.setField(query, "table", table);
      ReflectionTestUtils.setField(query, "tables", tables);
      Thread caller = Thread.currentThread();
      long[] times = { first, second };
      AssetQuery[] queries = new AssetQuery[2];

      for(int i = 0; i < queries.length; i++) {
         int index = i;
         queries[i] = mock(AssetQuery.class);
         doAnswer(inv -> {
            assertNotSame(caller, Thread.currentThread(), "premise: another thread");
            DataReadTime.add(times[index]);

            if(index == failing) {
               DataReadTime.addFailure();
            }

            return lens();
         }).when(queries[i]).getTableLens(any());
      }

      ReflectionTestUtils.setField(query, "queries", queries);
   }

   private static final int ROUNDS = 100_000;

   private static TableAssemblyOperator operator(int operation) {
      TableAssemblyOperator top = new TableAssemblyOperator();
      TableAssemblyOperator.Operator op = new TableAssemblyOperator.Operator();
      op.setOperation(operation);
      top.addOperator(op);
      return top;
   }
}
