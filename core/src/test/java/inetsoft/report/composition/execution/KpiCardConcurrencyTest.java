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

import inetsoft.test.SreeHome;
import inetsoft.uql.ConditionList;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.kpicard.DateSpan;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The reads of a KPI card beside those of other objects on the same table.
 */
@SreeHome
@Tag("slow")
class KpiCardConcurrencyTest extends KpiCardFixture {
   @Test
   void otherObjectsReadAtTheSameTime() throws Exception {
      sheet();
      text("Text1", "orders");
      text("Text2", "orders");
      text("Text3", "orders").setPreConditionList(is(col("Customer"), "C2"));
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      click(region, v -> v.equals("East") || v.equals("North"));
      pickDates(calendar, "m2024-5");
      box.getData("Text2");
      box.getData("Text3");
      Map<String, String> before = tables(true);
      Principal user = ThreadContext.getPrincipal();
      Map<String, Integer> wrong = new ConcurrentHashMap<>();
      Map<String, Integer> right = new ConcurrentHashMap<>();
      long end = System.currentTimeMillis() + 8000;
      ExecutorService pool = Executors.newFixedThreadPool(4);
      List<Future<?>> all = new ArrayList<>();
      Map<String, Object> expected = Map.of("card", 1856, "Text2", 53248, "Text3", 49152,
                                            "shared", before);

      for(Map.Entry<String, Object> entry : expected.entrySet()) {
         String name = entry.getKey();
         all.add(pool.submit(() -> {
            ThreadContext.setPrincipal(user);

            while(System.currentTimeMillis() < end) {
               Object got;

               if(name.equals("shared")) {
                  Thread.sleep(1);
                  got = tables(true);
                  // the texts replace their own copies
                  ((Map<?, ?>) got).keySet().removeIf(t -> ((String) t).startsWith("V_M"));
                  got = got.equals(shared(before)) ? before : got;
               }
               else if(name.equals("card")) {
                  AssetDataCache.getCache().clearCache();
                  got = may(filters());
               }
               else {
                  box.resetDataMap(name);
                  got = num(box.getData(name));
               }

               (entry.getValue().equals(got) ? right : wrong).merge(
                  entry.getValue().equals(got) ? name : name + "=" + got, 1, Integer::sum);
            }

            return null;
         }));
      }

      for(Future<?> future : all) {
         future.get(60, TimeUnit.SECONDS);
      }

      pool.shutdown();
      assertEquals(Map.of(), wrong);
      assertEquals(4, right.size(), right.toString());
   }

   private static Map<String, String> shared(Map<String, String> tables) {
      Map<String, String> shared = new TreeMap<>(tables);
      shared.keySet().removeIf(name -> name.startsWith("V_M"));
      return shared;
   }

   // ------------------------------------------------------------------

   private KpiCardFilters filters() throws Exception {
      box.lockWrite();

      try {
         return new KpiCardFilters(box, "orders", "Odate");
      }
      finally {
         box.unlockWrite();
      }
   }

   private KpiTableQuery query(ConditionList list) {
      return new KpiTableQuery(box, (OutputVSAssembly) vs.getAssembly("Text1"), list);
   }

   private Integer may(KpiCardFilters filters) throws Exception {
      return num(query(filters.getWide())
         .during(filters.getDateColumn(), span("2024-05-01 2024-05-31")).read().getValue());
   }

   private static DateSpan span(String days) {
      return DateSpan.ofDays(LocalDate.parse(days.split(" ")[0]), LocalDate.parse(days.split(" ")[1]));
   }
}
