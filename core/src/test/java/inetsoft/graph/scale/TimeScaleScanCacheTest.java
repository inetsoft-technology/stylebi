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
package inetsoft.graph.scale;

import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphtDataSelector;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A time scale initialised with a cache of the dates read from the dataset must end up in the
 * same state as one initialised without it.
 */
@Tag("core")
class TimeScaleScanCacheTest {
   private static final DateHolder D = new DateHolder();

   @Test
   void cachedInitMatchesUncached() {
      DataSet data = data(8);
      assertSameState(data, null, null);
   }

   @Test
   void nullDatesAreKept() {
      DataSet data = new DefaultDataSet(new Object[][] {
         { "d" }, { D.at(1) }, { null }, { D.at(9) }, { D.at(5) } });
      TimeScale plain = init(data, null, null, null);
      Map<Object, Object> scans = new HashMap<>();
      TimeScale first = init(data, scans, "src", null);
      TimeScale second = init(data, scans, "src", null);

      assertEquals(1, scans.size());
      assertEquals(describe(plain), describe(first));
      assertEquals(describe(plain), describe(second));
   }

   @Test
   void extraValuesAreAppliedAfterTheCachedScan() {
      DataSet data = data(8);
      Map<Object, Object> scans = new HashMap<>();
      init(data, scans, "src", null);

      TimeScale a = new TimeScale("d");
      a.setExtraValues(new long[] { D.at(40).getTime() });
      a.init(data, scans, "src");
      TimeScale b = new TimeScale("d");
      b.setExtraValues(new long[] { D.at(40).getTime() });
      b.init(data);

      assertEquals(describe(b), describe(a));
      // the range covers the extra value, up to the tick that follows it
      assertTrue(a.getMax() >= D.at(40).getTime() && a.getMax() < D.at(42).getTime());
      // the extra values were not stored with the scan
      TimeScale c = init(data, scans, "src", null);
      assertTrue(c.getMax() < D.at(40).getTime());
   }

   @Test
   void selectorBypassesTheCache() {
      DataSet data = data(8);
      Map<Object, Object> scans = new HashMap<>();
      GraphtDataSelector selector = (d, row, fields) -> row < 3;
      TimeScale sel = init(data, scans, "src", selector);
      TimeScale expected = init(data, null, null, selector);

      assertTrue(scans.isEmpty());
      assertEquals(describe(expected), describe(sel));
      // an unselected scale afterwards still sees every row
      double max = init(data, scans, "src", null).getMax();
      assertTrue(max >= D.at(8).getTime() && max < D.at(10).getTime());
   }

   @Test
   void differentSourceRowsAndFieldsAreNotShared() {
      Map<Object, Object> scans = new HashMap<>();
      TimeScale a = init(data(4), scans, "src", null);
      TimeScale b = init(data(8), scans, "src", null);
      TimeScale c = init(data(8), scans, "other", null);

      assertEquals(3, scans.size());
      assertTrue(a.getMax() < b.getMax());
      assertEquals(describe(b), describe(c));
   }

   @Test
   void ticksAreRecalculatedWhenTheStateChanges() {
      DataSet data = data(60);
      TimeScale scale = init(data, null, null, null);
      double[] before = scale.getTicks();
      scale.setMax(D.at(30));
      double[] narrowed = scale.getTicks();
      scale.setMax(D.at(60));
      double[] after = scale.getTicks();

      assertTrue(narrowed.length < before.length);
      assertArrayEquals(before, after);
      // the returned array is a copy
      after[0] = -1;
      assertNotEquals(-1, scale.getTicks()[0]);
   }

   private static void assertSameState(DataSet data, Map<Object, Object> scans, Object src) {
      Map<Object, Object> cache = new HashMap<>();
      TimeScale plain = init(data, null, null, null);
      TimeScale first = init(data, cache, "src", null);
      TimeScale second = init(data, cache, "src", null);

      assertEquals(describe(plain), describe(first));
      assertEquals(describe(plain), describe(second));
   }

   private static TimeScale init(DataSet data, Map<Object, Object> scans, Object source,
                                 GraphtDataSelector selector)
   {
      TimeScale scale = new TimeScale("d");
      scale.setGraphDataSelector(selector);
      scale.init(data, scans, source);
      return scale;
   }

   private static String describe(TimeScale s) {
      return s.getMin() + " " + s.getMax() + " " + s.getType() + " " +
         Arrays.toString(s.getTicks());
   }

   private static DataSet data(int days) {
      Object[][] rows = new Object[days + 1][];
      rows[0] = new Object[] { "d" };

      for(int i = 1; i <= days; i++) {
         rows[i] = new Object[] { D.at(i) };
      }

      return new DefaultDataSet(rows);
   }

   private static final class DateHolder {
      Date at(int day) {
         return new Date(1_700_000_000_000L + day * 86_400_000L);
      }
   }
}
