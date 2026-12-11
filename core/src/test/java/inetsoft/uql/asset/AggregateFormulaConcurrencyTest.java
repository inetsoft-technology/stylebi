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
package inetsoft.uql.asset;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The formula lookup of {@link AggregateFormula} is lazily built on first use and shared by
 * every thread. A schedule task runs its viewsheet actions on a thread pool, so in a fresh
 * JVM several threads parse aggregates at the same time. Before the fix the shared map was
 * a fastutil open hash map read and written without synchronization, and a reader that
 * overlapped the first population (a rehash) threw ArrayIndexOutOfBoundsException
 * (Bug #82549).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AggregateFormulaConcurrencyTest {
   @AfterEach
   void restoreLookup() throws Exception {
      // leave the lazily built state complete for later tests in this JVM
      resetLazyState();
      AggregateFormula.getFormulas();
      AggregateFormula.getIdentifiers(false);
   }

   @Test
   void concurrentFirstUseOfGetFormulaIsSafe() throws Exception {
      // the names that resolve directly, the case variants that go to the write path of
      // "null"/"none", and names that go through the lower case fallback
      String[] names = {
         "Sum", "sum", "SUM", "Average", "avg", "AVG", "Max", "max", "Min", "Count",
         "COUNT ALL", "DistinctCount", "Median", "StandardDeviation", "Correlation",
         "None", "none", "NONE", "nOnE", "null", "NULL", "Null", "nULL",
         "Sum(col)", "Max<abc>"
      };
      Map<String, AggregateFormula> expected = new HashMap<>();

      for(String name : names) {
         expected.put(name, AggregateFormula.getFormula(name));
      }

      for(String name : names) {
         assertNotNull(expected.get(name), "no formula for " + name);
      }

      int threads = 16;
      int rounds = 300;
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      List<String> failures = Collections.synchronizedList(new ArrayList<>());

      try {
         for(int round = 0; round < rounds && failures.isEmpty(); round++) {
            resetLazyState();
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> futures = new ArrayList<>();

            for(int t = 0; t < threads; t++) {
               final int offset = t;

               futures.add(pool.submit(() -> {
                  start.await();

                  for(int i = 0; i < names.length * 4; i++) {
                     String name = names[(i + offset) % names.length];

                     try {
                        AggregateFormula formula = AggregateFormula.getFormula(name);

                        if(formula != expected.get(name)) {
                           failures.add(name + " -> " + formula);
                        }
                     }
                     catch(Throwable ex) {
                        StackTraceElement[] stack = ex.getStackTrace();
                        failures.add(name + " -> " + ex +
                           (stack.length > 0 ? " at " + stack[0] : ""));
                     }
                  }

                  return null;
               }));
            }

            start.countDown();

            for(Future<?> future : futures) {
               try {
                  future.get(10, TimeUnit.SECONDS);
               }
               catch(TimeoutException ex) {
                  failures.add("getFormula did not return (corrupted map)");
                  break;
               }
            }
         }
      }
      finally {
         pool.shutdownNow();
         assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS), "lookup threads still running");
      }

      assertTrue(failures.isEmpty(), "concurrent getFormula failed: " +
         failures.subList(0, Math.min(5, failures.size())));
   }

   /**
    * Put the class back into its fresh-JVM state: no formulas array, no identifiers and an
    * empty lookup map of the original, unsized kind.
    */
   private static void resetLazyState() throws Exception {
      Field formulas = AggregateFormula.class.getDeclaredField("formulas");
      formulas.setAccessible(true);
      formulas.set(null, null);

      Field ids = AggregateFormula.class.getDeclaredField("ids");
      ids.setAccessible(true);
      ids.set(null, null);

      Field fmap = AggregateFormula.class.getDeclaredField("fmap");
      fmap.setAccessible(true);
      Object map = fmap.get(null);

      if(Modifier.isFinal(fmap.getModifiers())) {
         ((Map<?, ?>) map).clear();
      }
      else {
         // a new map, since clear() keeps the grown table and so would skip the rehash
         fmap.set(null, map.getClass().getDeclaredConstructor().newInstance());
      }
   }
}
