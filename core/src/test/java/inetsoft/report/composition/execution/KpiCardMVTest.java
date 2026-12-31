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

import inetsoft.mv.MVColumn;
import inetsoft.mv.MVDef;
import inetsoft.mv.MVManager;
import inetsoft.sree.SreeEnv;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A KPI card whose table has a materialized view: the same numbers, from the view where it can
 * answer.
 */
@Tag("core")
class KpiCardMVTest extends KpiCardFixture {
   private void close() {
      tearDown();
      dropMV();
      clearMV();
      dropDate = false;
      setUp();
   }

   private int viewReads(TextVSAssembly card) throws Exception {
      int from = hits.get();
      read(card);
      return hits.get() - from;
   }

   @Test
   void aViewGivesTheSameNumbers() throws Exception {
      Object[][] cases = { { "Amount", "Sum", 53248, 1856 }, { "Amount", "Average", 17749, 464 },
                           { "Customer", "DistinctCount", 2, 3 } };

      for(Object[] test : cases) {
         for(boolean mirror : new boolean[] { false, true }) {
            for(boolean conditions : new boolean[] { false, true }) {
               sheet();
               String table = mirror ? "M1" : "orders";

               if(mirror) {
                  MirrorTableAssembly m1 =
                     new MirrorTableAssembly(ws, "M1", (TableAssembly) ws.getAssembly("orders"));
                  ws.addAssembly(m1);
                  m1.updateColumnSelection();
               }

               TextVSAssembly card = turn(
                  text("Card", table, (String) test[0], (String) test[1]), withTrend(months()));

               if(conditions) {
                  // both leave every row of the regions picked
                  ((TableAssembly) ws.getAssembly(table)).setPreConditionList(
                     between(col("Odate"), "2024-05-01", null));
                  card.setPreConditionList(is(col("Region"), "East", "North"));
               }

               CalendarVSAssembly calendar = calendar("Cal", table, col("Odate"));
               SelectionListVSAssembly region = list("Regions", col("Region"), table);
               open();
               materialize(table);
               reset();
               click(region, v -> v.equals("East") || v.equals("North"));
               pickDates(calendar, "m2024-5");
               String name = Arrays.toString(test) + " " + mirror + " " + conditions;

               assertEquals(4, viewReads(card), name);
               assertEquals(0, reads, name);
               KpiCardData view = data(card);
               assertValues(test[2], test[3], view);
               assertEquals(test[2], points(view).get(11), name);
               assertEquals(test[3], points(view).get(10), name);

               // and without it
               org.mockito.Mockito.reset(MGR);
               reset();
               assertEquals(0, viewReads(card), name);
               assertEquals(4, reads, name);
               assertValues(test[2], test[3], data(card));
               assertEquals(points(view), points(data(card)), name);
               assertEquals(view.percentChange().doubleValue(),
                            data(card).percentChange().doubleValue(), 1e-9, name);
               close();
            }
         }
      }
   }

   /** The table answers what the view can't, and the view isn't built again for it. */
   @Test
   void aViewWithoutTheDate() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      TextVSAssembly twin = text("Twin", "orders");
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      dropDate = true;
      materialize();
      reset();
      click(region, "East"::equals);
      clearInvocations(MGR);

      // the newest date fails in the view, the later reads don't ask it again
      assertEquals(1, viewReads(card));
      assertEquals(4, reads);
      assertValues(53248, 576, data(card));
      assertEquals(53248, points(data(card)).get(11));
      assertNull(data(card).error());
      verify(MGR, never()).list(anyBoolean(), any(MVManager.MVFilter.class));
      int from = hits.get();
      AssetDataCache.getCache().clearCache();
      box.resetDataMap("Twin");
      assertNotNull(box.getData("Twin"));
      assertEquals(from + 1, hits.get(), "the view still answers the text");
   }

   /** A view for a dashboard where only the card uses the date holds the date. */
   @Test
   void theViewHoldsTheDate() throws Exception {
      sheet();
      TextVSAssembly card = card("Card", "orders", months());
      open();
      materialize();
      assertTrue(columns().contains("Odate"), columns().toString());
      reset();
      assertEquals(2, viewReads(card));
      assertEquals(0, reads);
      assertValues(126976, 4032, data(card));

      // the view's rows don't pass the limit
      SreeEnv.setProperty("query.runtime.maxrow", "7");

      try {
         assertEquals(2, viewReads(card));
         assertValues(126976, 4032, data(card));
         assertFalse(data(card).limited());
      }
      finally {
         SreeEnv.remove("query.runtime.maxrow");
      }

      close();

      // the trend's own table
      createTable("one", new Object[][] { { "2024-06-01 10:00:00", "East", "C1", 5 } });
      sheet("one");
      sql(ws, "orders");
      KpiCard settings = withTrend(new KpiCard());
      settings.setMode(Mode.ROW);
      settings.setTrendTable("orders");
      settings.setTrendDateField("Odate");
      settings.setTrendMeasure("Amount");
      card = turn(text("Card", "one", "Amount", "None"), settings);
      // a view is made for the tables that objects are bound to
      text("Other", "orders");
      open();
      materialize("orders");
      assertTrue(columns().containsAll(List.of("Odate", "Amount")), columns().toString());
      reset();
      assertEquals(2, viewReads(card), "the newest date and the trend");
      assertEquals(1, reads, "the row");
      assertEquals(126976, points(data(card)).get(11));
   }

   /** The view leaves out the rows after today as the table does. */
   @Test
   void todayFromAView() throws Exception {
      sheet();
      KpiCard settings = withTrend(months());
      settings.setThisPeriod(ThisPeriod.TODAY);
      TextVSAssembly card = card("Card", "orders", settings);
      open();
      materialize();
      reset();
      KpiCardVSAQuery.clock = () -> java.time.LocalDateTime.parse("2024-06-10T09:00");

      try {
         assertEquals(2, viewReads(card));
      }
      finally {
         KpiCardVSAQuery.clock = java.time.LocalDateTime::now;
      }

      assertEquals(0, reads);
      assertValues(4096, 192, data(card));
      assertEquals("June 2024", data(card).period());
      assertEquals(126976, points(data(card)).get(11));
   }

   /** The author lets the dashboard and its view pass the rules by, so no column is hidden. */
   @Test
   void aViewThatPassesTheRulesBy() throws Exception {
      sheet();
      vs.getViewsheetInfo().setBypassVPM(true);
      TextVSAssembly card = card("Card", "orders", withTrend(months()));
      open();
      materialize();
      reset();
      hideColumn("odate");
      assertEquals(3, viewReads(card));
      assertEquals(0, reads);
      assertValues(126976, 4032, data(card));
      assertNull(data(card).error());
   }

   private List<String> columns() {
      MVDef def = (MVDef) ReflectionTestUtils.getField(this, KpiCardFixture.class, "def");
      return def.getColumns().stream().map(MVColumn::getName).toList();
   }
}
