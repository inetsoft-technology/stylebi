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
package inetsoft.report.filter;

import inetsoft.report.TableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.script.formula.NamedCellRange;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.util.script.JavaScriptEngine;
import inetsoft.util.script.LendableReentrantLock;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.Date;
import java.util.*;
import java.util.concurrent.*;

import static inetsoft.util.stall.StallTestSupport.awaitTrue;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A reader and the worker of a summary filter both build its header: the header is the first
 * row and is there once, and the groups are right, whichever of them is slow or fails, and
 * neither waits for the other forever.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
@Timeout(value = 60, unit = TimeUnit.SECONDS)
public class SummaryFilterHeaderRaceTest {
   @Test
   public void rangeFindsColumnsWhileAnotherThreadReadsHeader() throws Exception {
      SlowHeaderTable base = new SlowHeaderTable();
      assertRangeDuringHeaderRead(base, summary(base));
   }

   @Test
   public void rangeFindsColumnsWhileAnotherThreadReadsHeaderAfterInvalidate() throws Exception {
      SlowHeaderTable base = new SlowHeaderTable();
      SummaryFilter summary = summary(base);
      assertEquals(SUMMARY, drain(summary));
      summary.invalidate();
      assertRangeDuringHeaderRead(base, summary);
   }

   @Test
   public void headerReadDuringGroupingKeepsDateGroups() throws Exception {
      SlowColumnsTable base = new SlowColumnsTable();
      SummaryFilter summary = summary(base);
      SortOrder order = new SortOrder(XConstants.SORT_ASC);
      order.setInterval(1, XConstants.YEAR_DATE_GROUP);
      summary.setGroupOrder(0, order);

      FutureTask<Boolean> header = base.startHeaderRead(summary);
      List<List<Object>> rows = drain(summary);
      assertTrue(header.get(WAIT_SECONDS, TimeUnit.SECONDS));

      assertEquals(3, rows.size());
      assertEquals(List.of("day", "value"), rows.get(0));
      assertEquals(15.0, rows.get(1).get(1));
      assertEquals(2.5, rows.get(2).get(1));
   }

   @Test
   public void failedHeaderReadOfWorkerFailsHeaderReadsUntilBaseRecovers() {
      FailingHeaderTable base = new FailingHeaderTable();
      SummaryFilter summary = summary(base);
      // the worker fails on the header
      assertFalse(summary.moreRows(TableLens.EOT));

      assertThrows(IllegalStateException.class, () -> summary.getObject(0, 0));
      assertThrows(IllegalStateException.class, () -> summary.moreRows(0));

      base.failing = false;
      assertEquals("name", summary.getObject(0, 0));
      assertEquals("value", summary.getObject(0, 1));
   }

   @Test
   public void lockHolderReadsHeaderThatWorkerNeedsItsLockFor() throws Exception {
      LockedHeaderTable base = new LockedHeaderTable();
      SummaryFilter summary = summary(base);

      assertEquals("name", readHeaderHoldingLock(base, summary, () -> { }));
      assertEquals(SUMMARY, drain(summary));
   }

   @Test
   public void lockHolderDoesNotWaitForWorkerOfCancelledTable() throws Exception {
      LockedHeaderTable base = new LockedHeaderTable();
      SummaryFilter summary = summary(base);

      // the value doesn't matter, the table is cut short
      readHeaderHoldingLock(base, summary, summary::cancel);
   }

   /**
    * Read the first header cell on a thread that holds the lock the worker waits for inside
    * its own read of the base header.
    */
   private static Object readHeaderHoldingLock(LockedHeaderTable base, SummaryFilter summary,
                                               Runnable beforeRead)
      throws Exception
   {
      CountDownLatch locked = new CountDownLatch(1);
      FutureTask<Object> read = new FutureTask<>(() -> {
         base.lock.lock();
         JavaScriptEngine.pushHeldScriptLock(base.lock);

         try {
            locked.countDown();
            await(base.workerInside);
            beforeRead.run();
            assertTrue(summary.moreRows(0));
            return summary.getObject(0, 0);
         }
         finally {
            JavaScriptEngine.popHeldScriptLock();
            base.lock.unlock();
         }
      });
      Thread reader = new Thread(read, "lock-holder");
      reader.setDaemon(true);
      reader.start();

      try {
         await(locked);
         // starts the worker
         summary.getRowCount();
         return read.get(3, TimeUnit.SECONDS);
      }
      finally {
         // ends the worker's wait if the reader is stuck
         base.abandoned = true;
         reader.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
         assertFalse(reader.isAlive());
         awaitTrue(() -> summary.getRowCount() >= 0, WAIT_SECONDS, "the worker never ended");
      }
   }

   private static void assertRangeDuringHeaderRead(SlowHeaderTable base, SummaryFilter summary)
      throws Exception
   {
      FutureTask<Boolean> header = base.startHeaderRead(summary);

      try {
         NamedCellRange range = new NamedCellRange("value?name == 'b'");
         range.setStrictMissing(true);
         assertEquals(List.of(10.0), new ArrayList<>(range.getCells(summary, false)));
      }
      finally {
         base.release.countDown();
         header.get(WAIT_SECONDS, TimeUnit.SECONDS);
      }

      assertEquals(SUMMARY, drain(summary));
   }

   private static SummaryFilter summary(TableLens base) {
      return new SummaryFilter(base, new int[] { 0 }, new int[] { 1 }, new SumFormula(), null);
   }

   private static List<List<Object>> drain(TableLens table) {
      List<List<Object>> rows = new ArrayList<>();
      assertFalse(table.moreRows(TableLens.EOT));

      for(int r = 0; r < table.getRowCount(); r++) {
         rows.add(Arrays.asList(table.getObject(r, 0), table.getObject(r, 1)));
      }

      return rows;
   }

   private static void await(CountDownLatch latch) {
      try {
         assertTrue(latch.await(WAIT_SECONDS, TimeUnit.SECONDS), "the other thread never came");
      }
      catch(InterruptedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   /**
    * A table that stops one header reader once.
    */
   private abstract static class SlowReaderTable extends DefaultTableLens {
      SlowReaderTable(Object[][] data) {
         super(data);
      }

      /**
       * Read the header on another thread, and return once that read is stopped.
       */
      FutureTask<Boolean> startHeaderRead(SummaryFilter summary) {
         FutureTask<Boolean> read = new FutureTask<>(() -> summary.moreRows(0));
         Thread thread = new Thread(() -> {
            read.run();
            done.countDown();
         }, "header-reader");
         thread.setDaemon(true);
         reader = thread;
         thread.start();
         await(stopped);
         return read;
      }

      boolean isReader() {
         return Thread.currentThread() == reader;
      }

      void stopReader(CountDownLatch until) {
         if(isReader() && stopped.getCount() > 0) {
            stopped.countDown();
            await(until);
         }
      }

      final CountDownLatch done = new CountDownLatch(1);
      volatile Thread reader;
      private final CountDownLatch stopped = new CountDownLatch(1);
   }

   /**
    * The header reader stops at the first header cell until it is released.
    */
   private static final class SlowHeaderTable extends SlowReaderTable {
      SlowHeaderTable() {
         super(DATA);
      }

      @Override
      public Object getObject(int r, int c) {
         if(r == 0) {
            stopReader(release);
         }

         return super.getObject(r, c);
      }

      final CountDownLatch release = new CountDownLatch(1);
   }

   /**
    * The header reader stops at the column count until the worker reads a data row, and the
    * worker goes on with that row once the header reader is done.
    */
   private static final class SlowColumnsTable extends SlowReaderTable {
      SlowColumnsTable() {
         super(new Object[][] {
            { "day", "value" },
            { Date.valueOf("2025-03-04"), 5.0 },
            { Date.valueOf("2025-07-08"), 10.0 },
            { Date.valueOf("2026-02-02"), 2.5 }
         });
      }

      @Override
      public int getColCount() {
         stopReader(grouping);
         return super.getColCount();
      }

      @Override
      public Object getObject(int r, int c) {
         if(r == 1 && c == 0 && reader != null && !isReader()) {
            grouping.countDown();
            await(done);
         }

         return super.getObject(r, c);
      }

      private final CountDownLatch grouping = new CountDownLatch(1);
   }

   /**
    * A table that takes a script lock inside its own monitor to read the header.
    */
   private static final class LockedHeaderTable extends DefaultTableLens {
      LockedHeaderTable() {
         super(DATA);
      }

      @Override
      public Object getObject(int r, int c) {
         if(r > 0) {
            return super.getObject(r, c);
         }

         synchronized(this) {
            workerInside.countDown();

            try {
               while(!lock.tryLock(20, TimeUnit.MILLISECONDS)) {
                  if(abandoned) {
                     throw new IllegalStateException("the lock was never lent");
                  }
               }
            }
            catch(InterruptedException ex) {
               throw new IllegalStateException(ex);
            }

            try {
               return super.getObject(r, c);
            }
            finally {
               lock.unlock();
            }
         }
      }

      final LendableReentrantLock lock = new LendableReentrantLock();
      final CountDownLatch workerInside = new CountDownLatch(1);
      volatile boolean abandoned;
   }

   private static final class FailingHeaderTable extends DefaultTableLens {
      FailingHeaderTable() {
         super(DATA);
      }

      @Override
      public Object getObject(int r, int c) {
         if(r == 0 && failing) {
            throw new IllegalStateException("header failed");
         }

         return super.getObject(r, c);
      }

      volatile boolean failing = true;
   }

   private static final Object[][] DATA = {
      { "name", "value" }, { "a", 5.0 }, { "b", 10.0 }, { "c", 2.5 }
   };
   private static final List<List<Object>> SUMMARY = List.of(
      List.of("name", "value"), List.of("a", 5.0), List.of("b", 10.0), List.of("c", 2.5));
   private static final long WAIT_SECONDS = 10;
}
