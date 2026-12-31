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

import inetsoft.mv.MVExecutionException;
import inetsoft.sree.SreeEnv;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.*;
import inetsoft.uql.util.QueryManager;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.kpicard.DateSpan;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Period;
import inetsoft.util.*;
import inetsoft.util.stall.LockStallException;
import inetsoft.util.swap.SwapFileReadException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The table reads of a KPI card on a materialized view, and reads that fail or are cancelled.
 */
@SreeHome
@Tag("core")
class KpiTableQueryFailureTest extends KpiCardFixture {
   // ------------------------------------------------------------------ materialized view

   @Test
   void aViewAnswers() throws Exception {
      Object[][] cases = { { "Amount", "Sum", 53248, 1856 }, { "Amount", "Average", 17749, 464 },
                           { "Customer", "DistinctCount", 2, 3 } };

      for(Object[] test : cases) {
         sheet();
         text("Text1", "orders", (String) test[0], (String) test[1]);
         CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
         SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
         open();
         materialize();
         reset();
         click(region, v -> v.equals("East") || v.equals("North"));
         pickDates(calendar, "m2024-5");
         KpiCardFilters filters = filters();

         for(boolean base : new boolean[] { false, true }) {
            KpiTableQuery both = query(filters).during(date(filters), JUNE_2024, MAY_2024)
               .groupBy(date(filters), Period.MONTH).onBaseTable(base);
            assertReads(both, base ? 0 : 1, base ? 1 : 0);
            assertEquals(test[2], num(both.getValue(JUNE_2024)), test[1] + " " + base);
            assertEquals(test[3], num(both.getValue(MAY_2024)), test[1] + " " + base);
            assertEquals(base, both.isBaseTable());

            KpiTableQuery may = query(filters).during(date(filters), MAY_2024).onBaseTable(base);
            assertReads(may, base ? 0 : 1, base ? 1 : 0);
            assertEquals(test[3], num(may.getValue()));
         }

         // named ranges find no distinct count in the view, so they read the table
         KpiTableQuery ranges = query(filters)
            .during(date(filters), JUNE_2024, days("2024-04-01", "2024-04-30")).groupByPeriods();
         assertReads(ranges, 0, 1);
         assertEquals(test[2], num(ranges.getValue(JUNE_2024)));
         tearDown();
         dropMV();
         clearMV();
         setUp();
      }
   }

   @Test
   void conditionsInAView() throws Exception {
      sheet();
      ((TableAssembly) ws.getAssembly("orders")).setPreConditionList(
         between(col("Odate"), "2024-05-10", null));
      text("Text1", "orders").setPreConditionList(is(col("Region"), "East", "West"));
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      materialize();
      reset();
      KpiCardFilters filters = filters();
      KpiTableQuery may = query(filters).during(date(filters), MAY_2024);
      assertReads(may, 1, 0);
      // H, J, L
      assertEquals(2688, num(may.getValue()));
   }

   @Test
   void theTableAnswersForAViewWithoutTheDate() throws Exception {
      sheet();
      text("Text1", "orders");
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      dropDate = true;
      materialize();
      reset();
      click(region, "East"::equals);
      KpiCardFilters filters = filters();
      KpiTableQuery may = query(filters).during(date(filters), MAY_2024);
      assertReads(may, 1, 1);
      assertEquals(576, num(may.getValue()));
      // the later reads of the card ask the table at once
      assertTrue(may.isBaseTable());
      KpiTableQuery next = query(filters).onBaseTable(may.isBaseTable())
         .during(date(filters), days("2024-04-01", "2024-04-30"));
      assertReads(next, 0, 1);
      assertEquals(16, num(next.getValue()));
      // the view still answers the text
      box.resetDataMap("Text1");
      AssetDataCache.getCache().clearCache();
      int h = hits.get();
      assertNotNull(box.getData("Text1"));
      assertEquals(h + 1, hits.get());
   }

   @Test
   void aViewThatLosesItsDataIsNotReplaced() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      materialize();
      reset();
      KpiCardFilters filters = filters();
      Map<Class<? extends Exception>, RuntimeException> failures = new LinkedHashMap<>();
      failures.put(LockStallException.class, new LockStallException("a", "b", 1, null));
      failures.put(SwapFileReadException.class,
                   new SwapFileReadException(new File("a"), new java.io.IOException()));
      failures.put(TableLoadException.class, new TableLoadException("a", new Exception()));
      failures.put(CancelledException.class, new CancelledException("a"));

      for(Map.Entry<Class<? extends Exception>, RuntimeException> entry : failures.entrySet()) {
         viewFailure = entry.getValue();
         AssetDataCache.getCache().clearCache();
         int from = SQL.size();
         KpiTableQuery query = query(filters).during(date(filters), MAY_2024);
         Exception ex = assertThrows(Exception.class, query::read);
         assertTrue(entry.getKey().isInstance(ex), entry.getKey() + ": " + ex);
         assertEquals(from, SQL.size());
      }

      // any other failure of the view
      viewFailure = new IllegalStateException("a");
      KpiTableQuery query = query(filters).during(date(filters), MAY_2024);
      assertReads(query, 1, 1);
      assertEquals(4032, num(query.getValue()));
   }

   // ------------------------------------------------------------------ failures

   @Test
   void transientFailuresAreRethrown() throws Exception {
      Throwable[] failures = {
         new ConfirmException("a"), new LockRestoreException("a"), new CancelledException("a"),
         new ChangeCancelledException(new CancelledException("a")), new InterruptedException("a"),
         new LockStallException("a", "b", 1, null),
         new SwapFileReadException(new File("a"), new java.io.IOException()),
         new TableLoadException("a", new Exception()) };

      for(Throwable failure : failures) {
         Exception plain = (Exception) failure;
         assertSame(failure, assertThrows(
            Exception.class, () -> KpiTableQuery.rethrowTransient(plain)));
         Exception wrapped = new MVExecutionException(new RuntimeException(failure));
         Exception thrown = assertThrows(
            Exception.class, () -> KpiTableQuery.rethrowTransient(wrapped));
         assertTrue(thrown == failure || failure instanceof InterruptedException && thrown == wrapped);
      }

      KpiTableQuery.rethrowTransient(new IllegalStateException("a"));
      KpiTableQuery.rethrowTransient(new MVExecutionException("a"));
   }

   @Test
   void aFailedQueryIsNoMissingValue() throws Exception {
      try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
         createTable(s, "dropped", ORDERS);
      }

      sheet("dropped");
      text("Text1", "dropped");
      open();
      KpiCardFilters filters = new KpiCardFilters(box, "dropped", "Odate");
      KpiTableQuery query = query(filters).during(date(filters), MAY_2024);
      assertReads(query, 0, 1);
      assertEquals(4032, num(query.getValue()));

      try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
         s.executeUpdate("drop table dropped");
      }

      AssetDataCache.getCache().clearCache();
      assertThrows(Exception.class, query::read);
      // nothing of the read before
      assertNull(query.getTable());
      assertNull(query.getValue());
   }

   @Test
   void aCancelledReadIsNoMissingValue() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      KpiCardFilters filters = filters();
      QueryManager manager = box.getQueryManager("Text1");

      for(Runnable cancel : new Runnable[] { manager::cancel, manager::cancelForChange,
                                             manager::cancelForQuery })
      {
         AssetDataCache.getCache().clearCache();
         onStatement = cancel;
         KpiTableQuery query = query(filters).during(date(filters), MAY_2024);
         assertThrows(CancelledException.class, query::read);
         assertNull(query.getTable());

         // the same query again
         onStatement = null;
         assertReads(query, 0, 1);
         assertEquals(4032, num(query.getValue()));
      }
   }

   @Test
   void aCancelThatEndsInAnErrorIsACancel() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      KpiCardFilters filters = filters();
      QueryManager manager = box.getQueryManager("Text1");
      IllegalStateException error = new IllegalStateException("a");
      onStatement = () -> {
         throw error;
      };
      KpiTableQuery query = query(filters).during(date(filters), MAY_2024);
      AssetDataCache.getCache().clearCache();
      Exception ex = assertThrows(Exception.class, query::read);
      assertFalse(ex instanceof CancelledException, ex.toString());

      onStatement = () -> {
         manager.cancel();
         throw error;
      };
      AssetDataCache.getCache().clearCache();
      assertThrows(CancelledException.class, query::read);
   }

   @Test
   void aCancelledViewIsNotReplaced() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      materialize();
      reset();
      KpiTableQuery query = query(filters()).during(date(filters()), MAY_2024);
      QueryManager manager = box.getQueryManager("Text1");
      AssetDataCache.getCache().clearCache();
      int from = SQL.size();
      onStatement = () -> {
         manager.cancel();
         throw new IllegalStateException("a");
      };
      assertThrows(CancelledException.class, query::read);
      assertEquals(from, SQL.size());
   }

   @Test
   void onlyTheFirstReadCancelsTheRunningOnes() throws Exception {
      sheet();
      text("Text1", "orders");
      open();
      KpiCardFilters filters = filters();
      QueryManager manager = box.getQueryManager("Text1");
      long count = manager.getCancelCount();
      query(filters).read();
      assertEquals(count, manager.getCancelCount());
      assertNull(VSAQuery.Q_CANCEL.get());
      query(filters).cancelRunning().read();
      assertEquals(count + 1, manager.getCancelCount());

      // the caller's setting is back afterwards, also when the read fails
      VSAQuery.Q_CANCEL.set(Boolean.TRUE);

      try {
         AssetDataCache.getCache().clearCache();
         onStatement = manager::cancel;
         assertThrows(CancelledException.class, () -> query(filters).read());
         assertEquals(Boolean.TRUE, VSAQuery.Q_CANCEL.get());
      }
      finally {
         VSAQuery.Q_CANCEL.remove();
      }
   }

   @Test
   void aRowLimitIsTold() throws Exception {
      sheet();
      text("Text1", "orders", "Amount", "Average");
      open();
      KpiCardFilters filters = filters();
      KpiTableQuery whole = query(filters).read();
      assertFalse(whole.isCut());
      assertFalse(whole.isLimited());

      // the table's own limit, below a total without groups
      TableAssembly table = (TableAssembly) ws.getAssembly("orders");
      table.setMaxRows(5);
      AssetDataCache.getCache().clearCache();
      assertTrue(query(filters).read().isCut());
      table.setMaxRows(0);
      SreeEnv.setProperty("query.runtime.maxrow", "5");

      try {
         AssetDataCache.getCache().clearCache();
         assertTrue(query(filters).read().isCut());
         KpiTableQuery groups = query(filters).groupBy(date(filters), Period.MONTH);
         AssetDataCache.getCache().clearCache();
         assertTrue(groups.read().isCut());

         // the limit is below the condition, the result can't tell what it left out
         SreeEnv.setProperty("query.runtime.maxrow", "7");
         AssetDataCache.getCache().clearCache();
         KpiTableQuery may = query(filters).during(date(filters), MAY_2024).read();
         assertFalse(may.isCut());
         assertTrue(may.isLimited());
      }
      finally {
         SreeEnv.remove("query.runtime.maxrow");
      }
   }

   /** A join in memory hides the limits of its tables, but not the cut. */
   @Test
   void aCutIsAlsoALimit() throws Exception {
      createTable("segments", new Object[][] { { null, "S1", "C1", 1 }, { null, "S2", "C2", 1 } });
      sheet();
      SQLBoundTableAssembly orders = (SQLBoundTableAssembly) ws.getAssembly("orders");
      SQLBoundTableAssembly segments = sql(ws, "segments");
      orders.setSQLMergeable(false);
      segments.setSQLMergeable(false);
      ws.addAssembly(new RelationalJoinTableAssembly(
         ws, "J", new TableAssembly[] { orders, segments },
         new TableAssemblyOperator[] { new TableAssemblyOperator(
            "orders", col("Customer"), "segments", col("Customer"),
            TableAssemblyOperator.INNER_JOIN) }));
      text("Text1", "J");
      open();
      KpiCardFilters filters = new KpiCardFilters(box, "J", "Odate");
      SreeEnv.setProperty("query.runtime.maxrow", "7");

      try {
         KpiTableQuery query = query(filters).during(date(filters), MAY_2024).read();
         assertTrue(query.isCut());
         assertTrue(query.isLimited());
      }
      finally {
         SreeEnv.remove("query.runtime.maxrow");
      }
   }

   // ------------------------------------------------------------------

   private void assertReads(KpiTableQuery query, int view, int sql) throws Exception {
      AssetDataCache.getCache().clearCache();
      int from = SQL.size();
      int h = hits.get();
      query.read();
      assertEquals(view + "/" + sql, (hits.get() - h) + "/" + (SQL.size() - from));
   }

   private KpiCardFilters filters() throws Exception {
      return new KpiCardFilters(box, "orders", "Odate");
   }

   private static ColumnRef date(KpiCardFilters filters) {
      return filters.getDateColumn();
   }

   private KpiTableQuery query(KpiCardFilters filters) {
      return new KpiTableQuery(box, (OutputVSAssembly) vs.getAssembly("Text1"), filters.getWide());
   }

   private static DateSpan days(String first, String last) {
      return DateSpan.ofDays(LocalDate.parse(first), LocalDate.parse(last));
   }

   private static final DateSpan MAY_2024 = days("2024-05-01", "2024-05-31");
   private static final DateSpan JUNE_2024 = days("2024-06-01", "2024-06-30");
}
