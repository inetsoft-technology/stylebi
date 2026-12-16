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

package inetsoft.report.composition;

import inetsoft.report.composition.execution.TimeSliderVSAQuery;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.XExpression;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.web.viewsheet.service.VSSelectionService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Types;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82645: a number range slider on a long column with values above 2^53 must have a tick
 * for every value and filter with exact (Long) bounds.
 * Bug #82941: the same for a double column holding whole values above 2^53 (a DECIMAL(19,0)
 * column, read as BigDecimal), with exact (BigDecimal) bounds where a double can't hold them.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TimeSliderLongPrecisionTest {
   @ParameterizedTest
   @CsvSource({ "true", "false" })
   void longTicksHaveEveryValueOnce(boolean upperInclusive) throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.LONG, 1, upperInclusive);
      query(vs, new Object[] { P53 - 1, P53 + 3 });

      List<Long> ticks = longValues(ts);
      assertEquals(new HashSet<>(ticks).size(), ticks.size(), "duplicate ticks " + ticks);

      for(int i = 1; i < ticks.size(); i++) {
         assertEquals(1, ticks.get(i) - ticks.get(i - 1), "ticks " + ticks);
      }

      for(long v = P53 - 1; v <= P53 + 3; v++) {
         assertTrue(ticks.contains(v), v + " is not a tick: " + ticks);
      }

      SelectionList list = ts.getSelectionList();

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         assertEquals(list.getSelectionValue(i).getValue(),
                      list.getSelectionValue(i).getLabel(), "label of tick " + i);
      }
   }

   @Test
   void inclusiveSelectionComparesExactly() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.LONG, 1, true);
      query(vs, new Object[] { P53 - 2, P53 + 3 });
      select(ts, indexOf(ts, P53 - 2), indexOf(ts, P53));

      ConditionList conds = ts.getConditionList();
      assertEquals(List.of(P53 - 2, P53 - 1, P53), selectedRows(conds));
   }

   @Test
   void exclusiveSelectionComparesExactly() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.LONG, 1, false);
      query(vs, new Object[] { P53 - 2, P53 + 3 });
      // 994 -> 996: the last selected tick is the exclusive end
      select(ts, indexOf(ts, P53 + 2), indexOf(ts, P53 + 4));

      ConditionList conds = ts.getConditionList();
      Condition max = conditions(conds).stream()
         .filter(c -> c.getOperation() == XCondition.LESS_THAN).findFirst().orElseThrow();
      assertFalse(max.isEqual(), "exclusive upper bound " + max);
      assertEquals(P53 + 4, max.getValue(0));
      assertEquals(List.of(P53 + 2, P53 + 3), selectedRows(conds));
   }

   /**
    * The bounds handed to the condition (and so to the sql parameter) are Longs, and a BIGINT
    * field passes them through unconverted. Not verified against a database.
    */
   @Test
   void boundsOfLongColumnAreLongs() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.LONG, 1, true);
      query(vs, new Object[] { P53 - 2, P53 + 3 });
      select(ts, indexOf(ts, P53 - 1), indexOf(ts, P53 + 1));

      assertEquals(P53 - 1, ts.getSelectedMin());
      assertEquals(P53 + 1, ts.getSelectedMax());

      List<Condition> list = conditions(ts.getConditionList());
      assertEquals(2, list.size(), "conditions " + list);
      XExpression field = new XExpression("orders.id", XExpression.FIELD);
      field.setSqlType(Types.BIGINT);
      Method toDecimal = Class.forName("inetsoft.uql.jdbc.util.ConditionListHandler")
         .getDeclaredMethod("toDecimalValue", XExpression.class, Object.class);
      toDecimal.setAccessible(true);

      for(Condition cond : list) {
         Object value = cond.getValue(0);
         assertInstanceOf(Long.class, value, "bound of " + cond);
         assertSame(value, toDecimal.invoke(null, field, value));
      }
   }

   /**
    * A double column keeps its Double bounds.
    */
   @Test
   void boundsOfDoubleColumnStayDoubles() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 1, true);
      query(vs, new Object[] { 0.0, 10.0 });
      select(ts, 1, 3);

      assertInstanceOf(Double.class, ts.getSelectedMin());
      assertInstanceOf(Double.class, ts.getSelectedMax());
   }

   /**
    * A selected tick above 2^53 is found again when the slider is refreshed.
    */
   @Test
   void selectionIsRestoredOnRefresh() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.LONG, 1, true);
      query(vs, new Object[] { P53 - 2, P53 + 6 });
      select(ts, indexOf(ts, P53 + 1), indexOf(ts, P53 + 3));
      assertEquals(P53 + 1, ts.getSelectedMin());

      query(vs, new Object[] { P53 - 2, P53 + 6 });

      assertEquals(P53 + 1, ts.getSelectedMin());
   }

   /**
    * An integral increment steps without fractional noise (123456789012999.98).
    */
   @ParameterizedTest
   @CsvSource({
      "123456789012000, 123456789017000, 1000",
      "473000000000, 478000000000, 1000000000",
      "2000000000000001, 2000000000000005, 1"
   })
   void preferredTicksWithIntegralIncrementAreWhole(double min, double max, double inc) {
      double[] ticks = TimeSliderVSAssembly.getPreferredTicks(min, max, 0, false, false, inc);

      assertTrue(ticks.length > 2, Arrays.toString(ticks));

      for(int i = 0; i < ticks.length; i++) {
         assertEquals(min + inc * i, ticks[i], 0, "tick " + i + " " + Arrays.toString(ticks));
      }
   }

   /**
    * A double column slider with an integral increment at 1.2e14 gets whole ticks too.
    */
   @Test
   void doubleColumnTicksWithIntegralIncrementAreWhole() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 1000, true);
      query(vs, new Object[] { 123456789012000.0, 123456789017000.0 });

      SelectionList list = ts.getSelectionList();
      assertTrue(list.getSelectionValueCount() > 2);

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         double v = Double.parseDouble(list.getSelectionValue(i).getValue());
         assertEquals(Math.rint(v), v, 0, "tick " + i + " " + v);
      }
   }

   /**
    * A narrow range at a high magnitude with an automatic increment doesn't collapse to one
    * tick outside the data (GTool's nice numbers overflow there).
    */
   @ParameterizedTest
   @CsvSource({
      "9007199254740992, 9007199254740996",
      "100000000000001, 100000000000005",
      "1800000000000001, 1800000000000041"
   })
   void autoIncrementCoversNarrowHighRange(long min, long max) throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.LONG, 0, true);
      query(vs, new Object[] { min, max });

      List<Long> ticks = longValues(ts);
      assertTrue(ticks.size() > 2, "ticks " + ticks);
      assertTrue(ticks.get(0) <= min, "first tick above the data min: " + ticks);
      assertTrue(ticks.get(ticks.size() - 1) >= max, "last tick below the data max: " + ticks);
      assertEquals(new HashSet<>(ticks).size(), ticks.size(), "duplicate ticks " + ticks);

      if(max - min <= 5) {
         for(long v = min; v <= max; v++) {
            assertTrue(ticks.contains(v), v + " is not a tick: " + ticks);
         }
      }
   }

   // ---------------------------------------------------------------- bug #82941

   @ParameterizedTest
   @CsvSource({ "true", "false" })
   void decimalTicksHaveEveryValueOnce(boolean upperInclusive) throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 1, upperInclusive);
      query(vs, new Object[] { dec(P53 - 1), dec(P53 + 3) });

      List<Long> ticks = longValues(ts);
      assertEquals(new HashSet<>(ticks).size(), ticks.size(), "duplicate ticks " + ticks);

      for(long v = P53 - 1; v <= P53 + 3; v++) {
         assertTrue(ticks.contains(v), v + " is not a tick: " + ticks);
      }

      SelectionList list = ts.getSelectionList();

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         assertEquals(list.getSelectionValue(i).getValue(),
                      list.getSelectionValue(i).getLabel(), "label of tick " + i);
      }
   }

   @Test
   void decimalInclusiveSelectionComparesExactly() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 1, true);
      query(vs, new Object[] { dec(P53 - 1), dec(P53 + 3) });
      // 993 -> 994
      select(ts, indexOf(ts, P53 + 1), indexOf(ts, P53 + 2));

      assertEquals(dec(P53 + 1), ts.getSelectedMin());
      assertEquals(List.of(P53 + 1, P53 + 2), selectedDecimalRows(ts.getConditionList()));
   }

   @Test
   void decimalExclusiveSelectionComparesExactly() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 1, false);
      query(vs, new Object[] { dec(P53 - 1), dec(P53 + 3) });
      // 993 -> 995: the last selected tick is the exclusive end
      select(ts, indexOf(ts, P53 + 1), indexOf(ts, P53 + 3));

      ConditionList conds = ts.getConditionList();
      Condition max = conditions(conds).stream()
         .filter(c -> c.getOperation() == XCondition.LESS_THAN).findFirst().orElseThrow();
      assertFalse(max.isEqual(), "exclusive upper bound " + max);
      assertEquals(dec(P53 + 3), max.getValue(0));
      assertEquals(List.of(P53 + 1, P53 + 2), selectedDecimalRows(conds));
   }

   /**
    * A bound a double can't hold is a BigDecimal, and a DECIMAL field passes it through, so it
    * is bound as a DECIMAL sql parameter instead of a DOUBLE one. A bound a double holds stays
    * a Double. Not verified against a database.
    */
   @Test
   void boundsOfDecimalColumnAreExact() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 1, true);
      query(vs, new Object[] { dec(P53 - 1), dec(P53 + 3) });
      select(ts, indexOf(ts, P53), indexOf(ts, P53 + 1));

      // 2^53 is held by a double, but is still exact so the sql parameter is a DECIMAL
      assertEquals(dec(P53), ts.getSelectedMin());
      assertEquals(dec(P53 + 1), ts.getSelectedMax());

      XExpression field = new XExpression("orders.id", XExpression.FIELD);
      field.setSqlType(Types.DECIMAL);
      Method toDecimal = Class.forName("inetsoft.uql.jdbc.util.ConditionListHandler")
         .getDeclaredMethod("toDecimalValue", XExpression.class, Object.class);
      toDecimal.setAccessible(true);
      Object bound = toDecimal.invoke(null, field, ts.getSelectedMax());
      assertEquals(dec(P53 + 1), bound);
   }

   /**
    * The reported data (K11=..991, K1=K2=..992, K3=..993, K4=..994, K5=..995 in a DECIMAL(19,0)
    * column) and both reported ranges. Every bound of 2^53 or more reaches the sql bind of a
    * DECIMAL field as an exact BigDecimal, including the ones a double holds (2^53, 2^53 + 2,
    * 2^53 + 4): with a
    * DOUBLE parameter MySQL/SQL Server compare in double precision, so the inclusive ..991..992
    * also returned K3 and the exclusive ..994 -> ..996 dropped K5. The database comparison is
    * modelled (DECIMAL parameter exact, DOUBLE parameter in double), not run.
    */
   @ParameterizedTest
   @CsvSource({ "true, -1, 0, K1|K2|K11", "false, 2, 4, K4|K5" })
   void reportedRangesBindExactDecimalBounds(boolean incl, long from, long to, String expected)
      throws Exception
   {
      String[] keys = { "K1", "K2", "K3", "K4", "K5", "K11" };
      long[] vals = { P53, P53, P53 + 1, P53 + 2, P53 + 3, P53 - 1 };
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 1, incl);
      query(vs, new Object[] { dec(P53 - 1), dec(P53 + 3) });
      select(ts, indexOf(ts, P53 + from), indexOf(ts, P53 + to));

      List<Condition> conds = conditions(ts.getConditionList());
      XExpression field = new XExpression("orders.id", XExpression.FIELD);
      field.setSqlType(Types.DECIMAL);
      Method toDecimal = Class.forName("inetsoft.uql.jdbc.util.ConditionListHandler")
         .getDeclaredMethod("toDecimalValue", XExpression.class, Object.class);
      toDecimal.setAccessible(true);
      Map<Condition, Object> binds = new HashMap<>();

      for(Condition c : conds) {
         Object bind = toDecimal.invoke(null, field, c.getValue(0));
         long expectedBound = c.getOperation() == XCondition.GREATER_THAN ?
            P53 + from : P53 + to;
         // a bound below 2^53 (..991) is exact as a double and stays one
         Class<?> expectedType = expectedBound >= P53 ? BigDecimal.class : Double.class;
         assertEquals(expectedType, bind.getClass(), "sql bind of " + c);
         assertEquals(0, dec(expectedBound).compareTo(new BigDecimal(bind.toString())),
                      "sql bind of " + c);
         binds.put(c, bind);
      }

      List<String> inMemory = new ArrayList<>();
      List<String> inSql = new ArrayList<>();

      for(int i = 0; i < keys.length; i++) {
         BigDecimal row = dec(vals[i]);

         if(conds.stream().allMatch(c -> c.evaluate(row))) {
            inMemory.add(keys[i]);
         }

         boolean all = true;

         for(Condition c : conds) {
            Object bind = binds.get(c);
            int cmp = bind instanceof BigDecimal bd ? row.compareTo(bd) :
               Double.compare(row.doubleValue(), ((Number) bind).doubleValue());
            all &= c.getOperation() == XCondition.GREATER_THAN ?
               cmp > 0 || c.isEqual() && cmp == 0 : cmp < 0 || c.isEqual() && cmp == 0;
         }

         if(all) {
            inSql.add(keys[i]);
         }
      }

      assertEquals(List.of(expected.split("\\|")), inMemory, "in-memory rows");
      assertEquals(List.of(expected.split("\\|")), inSql, "sql rows (modelled)");
   }

   /**
    * A DOUBLE column beyond the long range gets its ticks from the double grid, where a tick
    * string such as "50000000000000000000000" is not the exact value of the double 5e22. Its
    * bounds stay Doubles, so a row equal to a selected tick is still selected.
    */
   @Test
   void doubleColumnBeyondLongRangeKeepsRowsOnTicks() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 0, true);
      query(vs, new Object[] { 0.0, 5e23 });
      select(ts, doubleIndexOf(ts, 5e22), doubleIndexOf(ts, 7e22));

      assertEquals(List.of(5e22, 6e22, 7e22),
                   selectedDoubleRows(ts.getConditionList(), 4e22, 5e22, 6e22, 7e22, 8e22));
      assertInstanceOf(Double.class, ts.getSelectedMin());
      assertInstanceOf(Double.class, ts.getSelectedMax());
   }

   /**
    * Single-valued DOUBLE data beyond 2^63: the only tick is the raw value, and the row equal
    * to it passes the condition a shared filter builds from the slider.
    */
   @Test
   void singleDoubleValueBeyondLongRangeIsSelected() throws Exception {
      double v = 18446744073709551616.0; // 2^64
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 0, true);
      query(vs, new Object[] { v, v });
      int idx = doubleIndexOf(ts, v);
      select(ts, idx, idx);

      DataRef ref = ((SingleTimeInfo) ts.getTimeInfo()).getDataRef();
      ConditionList conds = ts.getConditionList(new DataRef[] { ref }, true);
      assertEquals(List.of(v), selectedDoubleRows(conds, v));
      assertInstanceOf(Double.class, ts.getSelectedMin());
   }

   /**
    * A DOUBLE range wider than ~4.5e17 inside the long range uses the double grid (the
    * increment is 2^53 or more). Its last tick is the data max, whose shortest string
    * "8386540684481380000" is not the double's exact value 8386540684481380352. Selecting the
    * last segment inclusive keeps the row holding the data max.
    */
   @Test
   void doubleGridLastTickKeepsDataMaxRow() throws Exception {
      double lo = 413426738744471900.0;
      double hi = 8386540684481380000.0;
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 0, true);
      query(vs, new Object[] { lo, hi });
      int last = ts.getSelectionList().getSelectionValueCount() - 1;
      assertEquals(hi, Double.parseDouble(ts.getSelectionList().getSelectionValue(last).getValue()));
      select(ts, last - 1, last);

      assertEquals(List.of(hi), selectedDoubleRows(ts.getConditionList(), hi));
   }

   /**
    * The negative side of {@link #doubleGridLastTickKeepsDataMaxRow}: the first tick is the
    * data min -2817123436608480256, printed as "-2817123436608480000". Selecting the first
    * segment keeps the row holding the data min.
    */
   @Test
   void doubleGridFirstTickKeepsDataMinRow() throws Exception {
      double lo = -2817123436608480000.0;
      double hi = 7799971329562946000.0;
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 0, true);
      query(vs, new Object[] { lo, hi });
      assertEquals(lo, Double.parseDouble(ts.getSelectionList().getSelectionValue(0).getValue()));
      select(ts, 0, 1);

      assertEquals(List.of(lo), selectedDoubleRows(ts.getConditionList(), lo));
   }

   /**
    * A genuine DOUBLE column (data read as Double) with whole values of 2^53 or more keeps the
    * double grid, so every tick is a value a double holds: the exact long grid is only for
    * DECIMAL/NUMERIC (BigDecimal) data. The data is 2^54 + 4k (a double holds only every 4th
    * whole value there), as a MySQL CAST(... AS DOUBLE) or a PostgreSQL DOUBLE PRECISION
    * column returns it.
    */
   @ParameterizedTest
   @CsvSource({ "true", "false" })
   void wholeDoubleDataBeyond2p53KeepsDoubleTicks(boolean upperInclusive) throws Exception {
      double lo = 18014398509481984.0; // 2^54
      double hi = lo + 16;
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 1, upperInclusive);
      query(vs, new Object[] { lo, hi });
      SelectionList list = ts.getSelectionList();
      assertTrue(list.getSelectionValueCount() > 2);

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         String value = list.getSelectionValue(i).getValue();
         BigDecimal exact = new BigDecimal(value);
         assertEquals(0, exact.compareTo(new BigDecimal(Double.parseDouble(value))),
                      "tick " + i + " " + value + " is not a value a double holds");
      }

      // inclusive: the segment from 2^54 to 2^54+4 keeps both rows on its ticks
      if(upperInclusive) {
         select(ts, doubleIndexOf(ts, lo), doubleIndexOf(ts, lo + 4));
         assertEquals(List.of(lo, lo + 4), selectedDoubleRows(
            ts.getConditionList(), lo, lo + 4, lo + 8, lo + 12, lo + 16));
      }
   }

   /**
    * Seeded random DOUBLE ranges (negative and positive, magnitudes 1e15 .. 1e30): every tick
    * value parses to a bound equal to the tick's double, the segments holding the data min and
    * max (usually the first and last), selected inclusive, keep the data min and max rows, and
    * the segment holding the data min, selected exclusive, keeps the data min row and drops a
    * row on its exclusive end tick.
    */
   @Test
   void randomDoubleRangesKeepRowsOnTicks() throws Exception {
      Random random = new Random(82941);
      Method parse = TimeSliderVSAssembly.class.getDeclaredMethod("parseNumber", String.class);
      parse.setAccessible(true);
      List<String> failures = new ArrayList<>();
      int checked = 0;

      for(int n = 0; n < 300; n++) {
         double scale = Math.pow(10, 15 + random.nextInt(16));
         double lo = Math.rint((random.nextDouble() * 2 - 1) * scale);
         double hi = lo + Math.rint(random.nextDouble() * scale * Math.pow(10, random.nextInt(3)));

         if(!(hi > lo)) {
            continue;
         }

         boolean inclusive = n % 2 == 0;
         String range = lo + " .. " + hi + (inclusive ? " incl" : " excl");
         Viewsheet vs = new Viewsheet();
         TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 0, inclusive);
         query(vs, new Object[] { lo, hi });
         SelectionList list = ts.getSelectionList();
         List<Integer> ticks = new ArrayList<>();
         List<BigDecimal> bounds = new ArrayList<>();
         boolean onDouble = true;

         for(int i = 0; i < list.getSelectionValueCount(); i++) {
            SelectionValue sval = list.getSelectionValue(i);

            if(sval instanceof SelectionValue.UpperExclusiveEndValue) {
               continue;
            }

            ticks.add(i);
            String value = sval.getValue();
            Number bound = (Number) parse.invoke(ts, value);
            BigDecimal exact = bound instanceof BigDecimal ? (BigDecimal) bound :
               new BigDecimal(bound.doubleValue());
            double dval = Double.parseDouble(value);
            // a whole bound in the long range is the value string's exact number, others the tick's
            // double
            BigDecimal str = new BigDecimal(value);
            boolean inLong = str.stripTrailingZeros().scale() <= 0 &&
               str.compareTo(BigDecimal.valueOf(Long.MIN_VALUE)) >= 0 &&
               str.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0;
            BigDecimal expected = inLong ? str : new BigDecimal(dval);

            if(exact.compareTo(expected) != 0) {
               failures.add(range + ": tick " + value + " parses to " + bound);
            }

            bounds.add(exact);
            onDouble &= exact.compareTo(new BigDecimal(dval)) == 0;
         }

         // every bound is the tick's double, unless the ticks are an exact long grid (evenly
         // spaced by a whole increment), whose ticks a double may not hold
         if(!onDouble && !isEvenGrid(bounds)) {
            failures.add(range + ": double tick bounds " + bounds + " are not the ticks");
         }

         if(ticks.size() < 3) {
            continue;
         }

         // the rounded nice min/max can miss the data min/max by a few ulps (the same as
         // before bug #82941); only a row the first/last tick covers is checked
         BigDecimal loDec = new BigDecimal(lo);
         BigDecimal hiDec = new BigDecimal(hi);
         boolean minCovered = bounds.get(0).compareTo(loDec) <= 0 ||
            tick(list, ticks.get(0)) <= lo;
         boolean maxCovered = bounds.get(bounds.size() - 1).compareTo(hiDec) >= 0 ||
            tick(list, ticks.get(ticks.size() - 1)) >= hi;
         checked += minCovered ? 1 : 0;

         // the segment holding the data min (the nice min may be a whole increment lower)
         int k = 0;

         while(k + 2 < ticks.size() && bounds.get(k + 1).compareTo(loDec) <= 0) {
            k++;
         }

         select(ts, ticks.get(k), ticks.get(k + 1));
         double end = tick(list, ticks.get(k + 1));
         ConditionList conds = ts.getConditionList();

         if(minCovered && !selectedDoubleRows(conds, lo).equals(List.of(lo))) {
            failures.add(range + ": data min row dropped by the segment holding it");
         }

         // (a row can only be on a tick a double holds)
         if(bounds.get(k + 1).compareTo(new BigDecimal(end)) == 0 &&
            selectedDoubleRows(conds, end).isEmpty() == inclusive)
         {
            failures.add(range + ": row on the end tick " + end +
                            (inclusive ? " dropped" : " kept"));
         }

         if(inclusive && maxCovered) {
            checked++;
            // the segment holding the data max
            int m = ticks.size() - 1;

            while(m > 1 && bounds.get(m - 1).compareTo(hiDec) >= 0) {
               m--;
            }

            select(ts, ticks.get(m - 1), ticks.get(m));

            if(!selectedDoubleRows(ts.getConditionList(), hi).equals(List.of(hi))) {
               failures.add(range + ": data max row dropped by the segment holding it");
            }
         }
      }

      assertEquals(List.of(), failures);
      assertTrue(checked > 300, "rows checked: " + checked);
   }

   /**
    * A double tick's value string is its exact decimal from 2^53 through the long range, and
    * the shortest string otherwise.
    */
   @Test
   void tickValueIsExactInLongRange() {
      assertEquals("9007199254740991", TimeSliderVSAssembly.getTickValue(P53 - 1.0));
      assertEquals("9007199254740992", TimeSliderVSAssembly.getTickValue(P53));
      assertEquals("8386540684481380352", TimeSliderVSAssembly.getTickValue(8386540684481380000.0));
      assertEquals("-2817123436608480256", TimeSliderVSAssembly.getTickValue(-2817123436608480000.0));
      assertEquals("-9223372036854775808", TimeSliderVSAssembly.getTickValue(-0x1p63));
      assertEquals(inetsoft.util.Tool.toString(0x1p63), TimeSliderVSAssembly.getTickValue(0x1p63));
      assertEquals(inetsoft.util.Tool.toString(5e22), TimeSliderVSAssembly.getTickValue(5e22));
      assertEquals(inetsoft.util.Tool.toString(0.1), TimeSliderVSAssembly.getTickValue(0.1));
      assertEquals(inetsoft.util.Tool.toString(1234.5), TimeSliderVSAssembly.getTickValue(1234.5));
   }

   /**
    * A state saved before the double tick strings in the long range became exact (e.g. a
    * bookmark applied to a running viewsheet) holds the shortest strings. It keeps its
    * segment: the old strings are mapped to the ticks, and the rows on them are kept.
    */
   @ParameterizedTest
   @CsvSource({ "-3, -1", "10, 14", "0, 1" })
   void oldShortestTickStringsKeepTheirSegment(int from, int to) throws Exception {
      double lo = 413426738744471900.0;
      double hi = 8386540684481380000.0;
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 0, true);
      query(vs, new Object[] { lo, hi });
      int n = ts.getSelectionList().getSelectionValueCount();
      int a = from < 0 ? n + from : from;
      int b = to < 0 ? n + to : to;
      select(ts, a, b);
      List<String> fresh = stateValues(ts);
      SelectionList old = new SelectionList();
      boolean changed = false;

      for(String v : fresh) {
         String shortest = inetsoft.util.Tool.toString(Double.parseDouble(v));
         changed = changed || !shortest.equals(v);
         SelectionValue ov = new SelectionValue(shortest, shortest);
         ov.setState(SelectionValue.STATE_SELECTED);
         old.addSelectionValue(ov);
      }

      assertTrue(changed, "no old-form string in " + fresh);
      ts.setStateSelectionList(old);

      assertEquals(a, ts.getCurrentPos());
      assertEquals(fresh, stateValues(ts));

      query(vs, new Object[] { lo, hi });

      assertEquals(fresh, stateValues(ts));
      double first = Double.parseDouble(fresh.get(0));
      double end = Double.parseDouble(fresh.get(fresh.size() - 1));
      assertEquals(List.of(first, end), selectedDoubleRows(ts.getConditionList(), first, end));
   }

   /**
    * An exact long tick whose string is also the shortest string of a double tick (here
    * 8386540684481380000) is kept as is when its state is applied again.
    */
   @Test
   void exactLongTickStringIsNotMapped() throws Exception {
      long lo = 8386540684481380000L;
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.LONG, 1, true);
      query(vs, new Object[] { lo - 2, lo + 6 });
      select(ts, indexOf(ts, lo), indexOf(ts, lo + 2));
      List<String> values = stateValues(ts);
      assertEquals("8386540684481380000", values.get(0));
      assertEquals(2, indexOf(ts, lo));

      // apply it to another slider on the same data, as a bookmark is
      Viewsheet vs2 = new Viewsheet();
      TimeSliderVSAssembly ts2 = createSlider(vs2, XSchema.LONG, 1, true);
      query(vs2, new Object[] { lo - 2, lo + 6 });
      ts2.setStateSelectionList((SelectionList) ts.getStateSelectionList().clone());

      assertEquals(values, stateValues(ts2));
      assertEquals(indexOf(ts2, lo), ts2.getCurrentPos());
      assertEquals(lo, ts2.getSelectedMin());
   }

   private static List<String> stateValues(TimeSliderVSAssembly ts) {
      SelectionList state = ts.getStateSelectionList();
      List<String> values = new ArrayList<>();

      for(int i = 0; i < state.getSelectionValueCount(); i++) {
         values.add(state.getSelectionValue(i).getValue());
      }

      return values;
   }

   private static boolean isEvenGrid(List<BigDecimal> bounds) {
      if(bounds.size() < 2) {
         return true;
      }

      BigDecimal inc = bounds.get(1).subtract(bounds.get(0));

      for(int i = 2; i < bounds.size(); i++) {
         if(bounds.get(i).subtract(bounds.get(i - 1)).compareTo(inc) != 0) {
            return false;
         }
      }

      return inc.stripTrailingZeros().scale() <= 0;
   }

   private static double tick(SelectionList list, int idx) {
      return Double.parseDouble(list.getSelectionValue(idx).getValue());
   }

   private static List<Double> selectedDoubleRows(ConditionList conds, double... rows) {
      List<Condition> list = conditions(conds);
      assertFalse(list.isEmpty(), "no conditions");
      List<Double> result = new ArrayList<>();

      for(double v : rows) {
         final Double row = v;

         if(list.stream().allMatch(c -> c.evaluate(row))) {
            result.add(v);
         }
      }

      return result;
   }

   private static int doubleIndexOf(TimeSliderVSAssembly ts, double value) {
      SelectionList list = ts.getSelectionList();
      List<String> ticks = new ArrayList<>();

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         String tick = list.getSelectionValue(i).getValue();
         ticks.add(tick);

         if(Double.parseDouble(tick) == value) {
            return i;
         }
      }

      fail(value + " is not a tick: " + ticks);
      return -1;
   }

   /**
    * Fractional and small whole bounds of a double column stay Doubles.
    */
   @Test
   void fractionalBoundsOfDoubleColumnStayDoubles() throws Exception {
      Viewsheet vs = new Viewsheet();
      TimeSliderVSAssembly ts = createSlider(vs, XSchema.DOUBLE, 0.1, true);
      query(vs, new Object[] { new BigDecimal("0.1"), new BigDecimal("1.5") });
      select(ts, 1, 3);

      assertInstanceOf(Double.class, ts.getSelectedMin());
      assertInstanceOf(Double.class, ts.getSelectedMax());
   }

   /**
    * A double column of ordinary size keeps the ticks it had, whether its data is a BigDecimal
    * or a Double.
    */
   @ParameterizedTest
   @CsvSource({ "0, 10, 1", "1000, 98765, 0", "-5, 5, 1" })
   void ordinaryDecimalTicksAreUnchanged(long min, long max, double inc) throws Exception {
      Viewsheet vs1 = new Viewsheet();
      TimeSliderVSAssembly ts1 = createSlider(vs1, XSchema.DOUBLE, inc, true);
      query(vs1, new Object[] { dec(min), dec(max) });
      Viewsheet vs2 = new Viewsheet();
      TimeSliderVSAssembly ts2 = createSlider(vs2, XSchema.DOUBLE, inc, true);
      query(vs2, new Object[] { (double) min, (double) max });

      assertEquals(tickValues(ts2), tickValues(ts1));
      assertFalse(tickValues(ts1).isEmpty());
   }

   private static List<String> tickValues(TimeSliderVSAssembly ts) {
      SelectionList list = ts.getSelectionList();
      List<String> v = new ArrayList<>();

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         v.add(list.getSelectionValue(i).getValue() + "|" +
                  list.getSelectionValue(i).getLabel());
      }

      return v;
   }

   // the rows of a DECIMAL column, as BigDecimal
   private static List<Long> selectedDecimalRows(ConditionList conds) {
      List<Condition> list = conditions(conds);
      assertFalse(list.isEmpty(), "no conditions");
      List<Long> rows = new ArrayList<>();

      for(long v = P53 - 2; v <= P53 + 5; v++) {
         final BigDecimal row = dec(v);

         if(list.stream().allMatch(c -> c.evaluate(row))) {
            rows.add(v);
         }
      }

      return rows;
   }

   private static BigDecimal dec(long v) {
      return BigDecimal.valueOf(v);
   }

   private static List<Long> selectedRows(ConditionList conds) {
      List<Condition> list = conditions(conds);
      assertFalse(list.isEmpty(), "no conditions");
      List<Long> rows = new ArrayList<>();

      for(long v = P53 - 2; v <= P53 + 5; v++) {
         final Long row = v;

         if(list.stream().allMatch(c -> c.evaluate(row))) {
            rows.add(v);
         }
      }

      return rows;
   }

   private static List<Condition> conditions(ConditionList conds) {
      assertNotNull(conds, "a partial selection filters");
      List<Condition> list = new ArrayList<>();

      for(int i = 0; i < conds.getSize(); i++) {
         if(conds.getItem(i) instanceof ConditionItem item &&
            item.getXCondition() instanceof Condition cond)
         {
            list.add(cond);
         }
      }

      return list;
   }

   private static List<Long> longValues(TimeSliderVSAssembly ts) {
      SelectionList list = ts.getSelectionList();
      List<Long> v = new ArrayList<>();

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         v.add(Long.parseLong(list.getSelectionValue(i).getValue()));
      }

      return v;
   }

   private static int indexOf(TimeSliderVSAssembly ts, long value) {
      int idx = longValues(ts).indexOf(value);
      assertTrue(idx >= 0, value + " is not a tick: " + longValues(ts));
      return idx;
   }

   private static TimeSliderVSAssembly createSlider(Viewsheet vs, String type, double rangeSize,
                                                    boolean upperInclusive)
   {
      TimeSliderVSAssembly ts = new TimeSliderVSAssembly(vs, SLIDER);
      SingleTimeInfo tinfo = new SingleTimeInfo();
      ColumnRef ref = new ColumnRef(new AttributeRef("Order", "ID"));
      ref.setDataType(type);
      tinfo.setDataRef(ref);
      tinfo.setRangeTypeValue(TimeInfo.NUMBER);
      tinfo.setRangeSizeValue(rangeSize);
      ts.setTimeInfo(tinfo);
      ts.setUpperInclusiveValue(upperInclusive);
      vs.addAssembly(ts);
      return ts;
   }

   private static void query(Viewsheet vs, Object[] minMax) throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getID()).thenReturn("vs1");
      when(box.getViewsheet()).thenReturn(vs);
      when(box.getMode()).thenReturn(RuntimeViewsheet.VIEWSHEET_RUNTIME_MODE);
      new TimeSliderVSAQuery(box, SLIDER).refreshSelectionValue(minMax);
   }

   // the same selection the client's ApplySelectionEvent makes (selected = start <= i <= end)
   private static void select(TimeSliderVSAssembly ts, int from, int to) throws Exception {
      SelectionList slist = ts.getSelectionList();

      for(int i = 0; i < slist.getSelectionValueCount(); i++) {
         slist.getSelectionValue(i).setSelected(i >= from && i <= to);
      }

      Method apply = VSSelectionService.class.getDeclaredMethod(
         "applySelection", SelectionVSAssembly.class, SelectionList.class, boolean.class);
      apply.setAccessible(true);
      apply.invoke(mock(VSSelectionService.class), ts, slist, true);
   }

   private static final long P53 = 9007199254740992L; // 2^53
   private static final String SLIDER = "RangeSlider1";
}
