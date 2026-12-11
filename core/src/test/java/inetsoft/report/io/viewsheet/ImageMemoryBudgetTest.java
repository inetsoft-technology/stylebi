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
package inetsoft.report.io.viewsheet;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Exports take the heap of a large chart image from a JVM-wide budget (Bug #81607): the
 * actions of a scheduled task run concurrently, and several chart images of up to 16 million
 * pixels at once ran out of heap. Requests beyond the budget wait, the bytes are returned on
 * every path, and a waiting export can be cancelled.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
@Timeout(60)
class ImageMemoryBudgetTest {
   @Test
   void requestBeyondRemainingBudgetWaitsUntilReleased() throws Exception {
      ImageMemoryBudget budget = new ImageMemoryBudget(100 * KB);
      ImageMemoryBudget.Permit first = budget.acquire(60 * KB);
      CountDownLatch acquired = new CountDownLatch(1);
      Thread second = start(() -> {
         try(ImageMemoryBudget.Permit ignored = budget.acquire(60 * KB)) {
            acquired.countDown();
         }

         return null;
      });

      awaitWaiting(second);
      assertEquals(1, acquired.getCount(), "second request ran beyond the budget");
      assertEquals(40, budget.getAvailableKb());

      first.close();
      acquired.await();
      second.join();
      assertEquals(100, budget.getAvailableKb());
   }

   @Test
   void requestsWithinBudgetDoNotWait() throws Exception {
      ImageMemoryBudget budget = new ImageMemoryBudget(100 * KB);
      ImageMemoryBudget.Permit first = budget.acquire(40 * KB);
      CyclicBarrier bothHeld = new CyclicBarrier(2);
      Thread second = start(() -> {
         try(ImageMemoryBudget.Permit ignored = budget.acquire(40 * KB)) {
            bothHeld.await();
         }

         return null;
      });

      bothHeld.await();
      second.join();
      first.close();
      assertEquals(100, budget.getAvailableKb());
   }

   @Test
   void requestLargerThanBudgetRunsAlone() throws Exception {
      ImageMemoryBudget budget = new ImageMemoryBudget(100 * KB);
      ImageMemoryBudget.Permit huge = budget.acquire(10_000 * KB);

      assertEquals(0, budget.getAvailableKb());

      CountDownLatch acquired = new CountDownLatch(1);
      Thread small = start(() -> {
         try(ImageMemoryBudget.Permit ignored = budget.acquire(1)) {
            acquired.countDown();
         }

         return null;
      });

      awaitWaiting(small);
      assertEquals(1, acquired.getCount(), "a request ran alongside the over-budget one");

      huge.close();
      acquired.await();
      small.join();
      assertEquals(100, budget.getAvailableKb());
   }

   @Test
   void interruptedWaiterGivesUp() throws Exception {
      ImageMemoryBudget budget = new ImageMemoryBudget(100 * KB);
      ImageMemoryBudget.Permit all = budget.acquire(100 * KB);
      AtomicReference<Throwable> failure = new AtomicReference<>();
      Thread waiter = new Thread(() -> {
         try {
            budget.acquire(KB).close();
         }
         catch(Throwable ex) {
            failure.set(ex);
         }
      });

      waiter.start();
      awaitWaiting(waiter);
      waiter.interrupt();
      waiter.join();
      all.close();

      assertInstanceOf(InterruptedException.class, failure.get());
      assertEquals(100, budget.getAvailableKb());
   }

   @Test
   void nestedAcquireOnSameThreadDoesNotWait() throws Exception {
      ImageMemoryBudget budget = new ImageMemoryBudget(100 * KB);

      try(ImageMemoryBudget.Permit outer = budget.acquire(100 * KB)) {
         try(ImageMemoryBudget.Permit inner = budget.acquire(50 * KB)) {
            assertEquals(0, budget.getAvailableKb());
         }

         assertEquals(0, budget.getAvailableKb());
      }

      assertEquals(100, budget.getAvailableKb());
   }

   @Test
   void estimateCoversRaster() {
      assertTrue(ImageMemoryBudget.estimateImageBytes(1520, 10522) >= 4L * 1520 * 10522);
      assertTrue(ImageMemoryBudget.estimateImageBytes(0, 0) > 0);
   }

   @Test
   void chartImageBytesReturnedAfterWrite() throws Exception {
      AbstractVSExporter exporter = exporter();
      ImageMemoryBudget shared = ImageMemoryBudget.getInstance();
      int available = shared.getAvailableKb();
      int[] heldWhileWriting = new int[1];

      exporter.writeChartImage(chart(), null, image -> {
         heldWhileWriting[0] = available - shared.getAvailableKb();
      });

      assertTrue(heldWhileWriting[0] >= 400 * 300 * 4 / 1024,
                 "held " + heldWhileWriting[0] + " KB while writing");
      assertEquals(available, shared.getAvailableKb());
   }

   @Test
   void chartImageBytesReturnedWhenWriterFails() {
      AbstractVSExporter exporter = exporter();
      ImageMemoryBudget shared = ImageMemoryBudget.getInstance();
      int available = shared.getAvailableKb();

      assertThrows(IllegalStateException.class, () -> exporter.writeChartImage(
         chart(), null, image -> { throw new IllegalStateException("write failed"); }));
      assertEquals(available, shared.getAvailableKb());
   }

   @Test
   void chartImageBytesReturnedWhenDrawingFails() {
      AbstractVSExporter exporter = exporter();
      doThrow(new OutOfMemoryError("draw failed")).when(exporter).getChartImage(any(), any());
      ImageMemoryBudget shared = ImageMemoryBudget.getInstance();
      int available = shared.getAvailableKb();

      assertThrows(OutOfMemoryError.class,
                   () -> exporter.writeChartImage(chart(), null, image -> { }));
      assertEquals(available, shared.getAvailableKb());
   }

   @Test
   void interruptedChartExportFailsWithInterruptFlagSet() throws Exception {
      AbstractVSExporter exporter = exporter();
      ImageMemoryBudget shared = ImageMemoryBudget.getInstance();
      int available = shared.getAvailableKb();
      AtomicReference<Throwable> failure = new AtomicReference<>();
      AtomicReference<Boolean> interruptFlag = new AtomicReference<>();
      CountDownLatch wrote = new CountDownLatch(1);
      Thread export;

      try(ImageMemoryBudget.Permit all = shared.acquire(Long.MAX_VALUE)) {
         export = new Thread(() -> {
            try {
               exporter.writeChartImage(chart(), null, image -> wrote.countDown());
            }
            catch(Throwable ex) {
               failure.set(ex);
            }

            interruptFlag.set(Thread.currentThread().isInterrupted());
         });

         export.start();
         awaitWaiting(export);
         export.interrupt();
         export.join();
      }

      assertInstanceOf(CancellationException.class, failure.get());
      assertTrue(interruptFlag.get(), "interrupt flag not restored");
      assertEquals(1, wrote.getCount(), "chart written after the export was cancelled");
      assertEquals(available, shared.getAvailableKb());
   }

   private static AbstractVSExporter exporter() {
      AbstractVSExporter exporter = mock(AbstractVSExporter.class, CALLS_REAL_METHODS);
      doReturn(new BufferedImage(800, 600, BufferedImage.TYPE_4BYTE_ABGR))
         .when(exporter).getChartImage(any(), any());
      return exporter;
   }

   private static ChartVSAssembly chart() {
      ChartVSAssembly chart = mock(ChartVSAssembly.class);
      when(chart.getPixelSize()).thenReturn(new Dimension(400, 300));
      when(chart.getAbsoluteName()).thenReturn("Chart1");
      return chart;
   }

   private static Thread start(Callable<Void> task) {
      Thread thread = new Thread(() -> {
         try {
            task.call();
         }
         catch(Exception ex) {
            throw new IllegalStateException(ex);
         }
      });

      thread.start();
      return thread;
   }

   /**
    * Wait until the thread is parked waiting for the budget.
    */
   private static void awaitWaiting(Thread thread) {
      while(thread.getState() != Thread.State.WAITING) {
         assertTrue(thread.isAlive(), "thread ended instead of waiting");
         Thread.onSpinWait();
      }
   }

   private static final long KB = 1024;
}
