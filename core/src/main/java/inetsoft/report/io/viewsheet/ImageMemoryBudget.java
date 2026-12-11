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

import java.util.concurrent.Semaphore;

/**
 * A JVM-wide budget of heap for the large images that exports draw and encode, such as a
 * chart drawn as one picture (Bug #81607). A scheduled task runs its actions concurrently
 * on a pool sized by the CPU count, so several exports can each hold a chart image of up to
 * 16 million pixels at the same time and exhaust the heap. An export acquires the bytes its
 * image needs before it allocates the image and releases them once the image is written;
 * when the budget is used up it waits for other exports to finish theirs.
 * <p>
 * The budget is a quarter of the maximum heap. That leaves three quarters for everything
 * else the exports hold (sandboxes, data, the workbook or document being written) and for
 * G1's headroom: an image this size is a humongous allocation that needs contiguous free
 * regions. A request larger than the whole budget is reduced to the budget, so it runs
 * alone instead of never. Waiting is fair, so a large request is not starved by small ones.
 */
public final class ImageMemoryBudget {
   /**
    * Create a budget of the given number of bytes.
    */
   ImageMemoryBudget(long budgetBytes) {
      budgetKb = toKb(budgetBytes);
      semaphore = new Semaphore(budgetKb, true);
   }

   /**
    * Get the budget shared by the JVM.
    */
   public static ImageMemoryBudget getInstance() {
      return INSTANCE;
   }

   /**
    * Estimate the heap an image of the given size needs while it is drawn and encoded as a
    * PNG: the 4-byte-per-pixel raster plus the encoder's row buffers (about 32 bytes per
    * column: two scan lines in the image, the writer's current and prior line, two filter
    * buffers and a row of int pixels) and a fixed 64 KB for the deflate and stream buffers.
    * The encoded PNG is not counted: a chart picture compresses to a small fraction of it.
    */
   public static long estimateImageBytes(int width, int height) {
      long w = Math.max(0, width);
      long h = Math.max(0, height);
      return 4L * w * h + 32L * w + 64 * 1024;
   }

   /**
    * Acquire the given number of bytes, waiting until they are available. A thread that
    * already holds bytes of this budget is not made to wait again, so nested use cannot
    * deadlock on itself.
    *
    * @param bytes the number of bytes.
    * @return the permit to close when the image is no longer needed.
    * @throws InterruptedException if the thread is interrupted while it waits.
    */
   public Permit acquire(long bytes) throws InterruptedException {
      if(held.get() != null) {
         return new Permit(0);
      }

      int kb = Math.min(budgetKb, toKb(bytes));
      semaphore.acquire(kb);
      Permit permit = new Permit(kb);
      held.set(permit);
      return permit;
   }

   /**
    * Get the size of the budget in KB.
    */
   int getBudgetKb() {
      return budgetKb;
   }

   /**
    * Get the number of KB not acquired at the moment.
    */
   int getAvailableKb() {
      return semaphore.availablePermits();
   }

   private static int toKb(long bytes) {
      bytes = Math.max(0, bytes);
      long kb = bytes / 1024 + (bytes % 1024 == 0 ? 0 : 1);
      return (int) Math.max(1, Math.min(Integer.MAX_VALUE, kb));
   }

   private static long defaultBudget() {
      long max = Runtime.getRuntime().maxMemory();

      if(max == Long.MAX_VALUE) {
         max = Runtime.getRuntime().totalMemory();
      }

      return max / 4;
   }

   /**
    * Bytes acquired from the budget, released when closed.
    */
   public final class Permit implements AutoCloseable {
      private Permit(int kb) {
         this.kb = kb;
      }

      @Override
      public void close() {
         if(kb > 0 && !closed) {
            closed = true;
            held.remove();
            semaphore.release(kb);
         }
      }

      private final int kb;
      private boolean closed;
   }

   private final int budgetKb;
   private final Semaphore semaphore;
   private final ThreadLocal<Permit> held = new ThreadLocal<>();
   private static final ImageMemoryBudget INSTANCE = new ImageMemoryBudget(defaultBudget());
}
