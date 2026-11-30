/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.SelectionVSAssembly;
import inetsoft.uql.viewsheet.internal.RangeCondition;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import inetsoft.util.swap.XSwappableObjectList;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Range selections (calendar, range slider) in the association scan of
 * {@link RealtimeTableMetaData#getAssociatedValues}. Bug #82565: a range was evaluated once per
 * table row, although its result depends only on the value of the range column.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RealtimeTableMetaDataRangeTest {
   private static final String[] COLS = { "Key", "Cat", "Day", "Id" };
   private static final int ROWS = 20000;
   private static final int DAYS = 365;
   private static final long BASE = java.sql.Date.valueOf("2024-01-01").getTime();
   private static final long DAY = 86400000L;

   /**
    * Data rows: Key (target, ~4000 values, so a wrongly accepted or rejected row changes the
    * result), Cat (8 values), Day (365 dates, ~3% null), Id (unique per row). Rows marked as
    * overflow get a unique key, so their presence in the result is visible.
    */
   private static Object[][] data(boolean overflowRows) {
      Random rnd = new Random(82565);
      Object[][] rows = new Object[ROWS][];

      for(int r = 0; r < ROWS; r++) {
         Object day = rnd.nextInt(100) < 3 ? null :
            new java.sql.Date(BASE + rnd.nextInt(DAYS) * DAY);
         String key = overflowRows && isOverflow(r) ? "OVF" + r : "K" + rnd.nextInt(4000);
         rows[r] = new Object[] { key, "C" + rnd.nextInt(8), day, (long) r };
      }

      return rows;
   }

   private static boolean isOverflow(int r) {
      return r % 97 == 5;
   }

   private static RealtimeTableMetaData metaData(Object[][] rows) {
      DefaultTableLens table = new DefaultTableLens(rows.length + 1, COLS.length);
      table.setHeaderRowCount(1);

      for(int c = 0; c < COLS.length; c++) {
         table.setObject(0, c, COLS[c]);
      }

      for(int r = 0; r < rows.length; r++) {
         for(int c = 0; c < COLS.length; c++) {
            table.setObject(r + 1, c, rows[r][c]);
         }
      }

      RealtimeTableMetaData md = new RealtimeTableMetaData("test");
      md.process(table, COLS, new ArrayList<>());
      return md;
   }

   /**
    * Mark the Day value of the overflow rows as index -1, as process() does for a column with
    * more than 1,000,000 distinct values.
    */
   private static void setDayOverflow(RealtimeTableMetaData md) throws Exception {
      Field tuplesField = RealtimeTableMetaData.class.getDeclaredField("tuples");
      tuplesField.setAccessible(true);
      XSwappableObjectList<?> tuples = (XSwappableObjectList<?>) tuplesField.get(md);
      int dayIdx = md.getColumnMetaData("Day").getIndex();
      Field tupleField = null;

      for(int r = 0; r < ROWS; r++) {
         if(isOverflow(r)) {
            Object rowTuple = tuples.get(r);

            if(tupleField == null) {
               tupleField = rowTuple.getClass().getDeclaredField("tuple");
               tupleField.setAccessible(true);
            }

            ((int[]) tupleField.get(rowTuple))[dayIdx] = -1;
         }
      }

      // make sure the change is held by the list
      assertEquals(-1, ((int[]) tupleField.get(tuples.get(5)))[dayIdx]);
   }

   /** A calendar selection: one [from, to) range per pair of day offsets, OR'ed. */
   private static List<Object> calendar(String id, int... fromTo) {
      DataRef ref = new AttributeRef(null, "Day");
      ConditionList conds = new ConditionList();

      for(int i = 0; i < fromTo.length; i += 2) {
         if(i > 0) {
            conds.append(new JunctionOperator(JunctionOperator.OR, 0));
         }

         conds.append(new ConditionItem(ref, condition(
            XSchema.DATE, Condition.GREATER_THAN, true, new java.sql.Date(BASE + fromTo[i] * DAY)), 0));
         conds.append(new JunctionOperator(JunctionOperator.AND, 0));
         conds.append(new ConditionItem(ref, condition(
            XSchema.DATE, Condition.LESS_THAN, false, new java.sql.Date(BASE + fromTo[i + 1] * DAY)), 0));
      }

      return RangeCondition.createRangeConditions(conds, id);
   }

   /** A range slider selection on Id: min <= Id <= max. */
   private static List<Object> idSlider(long min, long max) {
      DataRef ref = new AttributeRef(null, "Id");
      ConditionList conds = new ConditionList();
      conds.append(new ConditionItem(ref, condition(XSchema.LONG, Condition.GREATER_THAN, true, min), 0));
      conds.append(new JunctionOperator(JunctionOperator.AND, 0));
      conds.append(new ConditionItem(ref, condition(XSchema.LONG, Condition.LESS_THAN, true, max), 0));
      return RangeCondition.createRangeConditions(conds, "RangeSlider1");
   }

   private static Condition condition(String type, int op, boolean equal, Object value) {
      Condition cond = new Condition(type);
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.addValue(value);
      return cond;
   }

   /** Wrap the ranges so the calls of evaluate() are counted. */
   private static List<Object> counted(List<Object> ranges, AtomicInteger counter) {
      List<Object> result = new ArrayList<>();

      for(Object range : ranges) {
         RangeCondition spy = Mockito.mock(RangeCondition.class, Mockito.withSettings()
            .spiedInstance(range).defaultAnswer(Mockito.CALLS_REAL_METHODS).stubOnly());
         Mockito.doAnswer(inv -> {
            counter.incrementAndGet();
            return inv.callRealMethod();
         }).when(spy).evaluate(Mockito.any());
         result.add(spy);
      }

      return result;
   }

   private static Set<Object> associated(RealtimeTableMetaData md, Map<String, Collection<Object>> sel) {
      SelectionSet set = md.getAssociatedValues("List1", sel, new DataRef[] { new AttributeRef(null, "Key") },
                                                null, new SelectionMeasureAggregation(false));
      return new HashSet<>(set);
   }

   /**
    * The associated Key values computed row by row: the Cat selection, then each RANGE key as
    * an AND of groups, the ranges of one group (consecutive, same id) OR'ed. An overflow value
    * is evaluated on no values, as getAssociatedValues always did.
    */
   @SuppressWarnings("unchecked")
   private static Set<Object> bruteForce(Object[][] rows, boolean overflow,
                                         Map<String, Collection<Object>> sel)
   {
      Set<Object> result = new HashSet<>();
      Collection<Object> cats = sel.get("Cat");

      rows:
      for(int r = 0; r < rows.length; r++) {
         if(cats != null && !cats.contains(rows[r][1])) {
            continue;
         }

         for(Map.Entry<String, Collection<Object>> e : sel.entrySet()) {
            if(!e.getKey().startsWith(SelectionVSAssembly.RANGE)) {
               continue;
            }

            String col = e.getKey().substring(SelectionVSAssembly.RANGE.length());
            Object val = "Day".equals(col) ? rows[r][2] : rows[r][3];
            Object[] vals = overflow && isOverflow(r) && "Day".equals(col) ?
               new Object[0] : new Object[] { val };
            List<Object> conds = (List<Object>) e.getValue();

            for(int i = 0; i < conds.size(); ) {
               String id = ((RangeCondition) conds.get(i)).getId();
               boolean ok = false;

               for(; i < conds.size() && id.equals(((RangeCondition) conds.get(i)).getId()); i++) {
                  ok = ok || ((RangeCondition) conds.get(i)).evaluate(vals);
               }

               if(!ok) {
                  continue rows;
               }
            }
         }

         result.add(rows[r][0]);
      }

      return result;
   }

   private static Map<String, Collection<Object>> selection(Object... keyValues) {
      Map<String, Collection<Object>> sel = new HashMap<>();

      for(int i = 0; i < keyValues.length; i += 2) {
         sel.put((String) keyValues[i], (Collection<Object>) keyValues[i + 1]);
      }

      return sel;
   }

   /**
    * A range is evaluated once per distinct value of its column, not once per row, and the
    * low-cardinality calendar rejects rows before the unique-valued slider is evaluated.
    */
   @Test
   void rangeIsEvaluatedPerDistinctValueNotPerRow() {
      Object[][] rows = data(false);
      RealtimeTableMetaData md = metaData(rows);
      int dayValues = md.getColumnMetaData("Day").getValueCount();
      AtomicInteger calendarCalls = new AtomicInteger();
      List<Object> cal = counted(calendar("Calendar1", 10, 11, 40, 41, 200, 207), calendarCalls);

      Set<Object> result = associated(md, selection(SelectionVSAssembly.RANGE + "Day", cal));

      assertEquals(bruteForce(rows, false, selection(SelectionVSAssembly.RANGE + "Day",
                                                       calendar("Calendar1", 10, 11, 40, 41, 200, 207))),
                   result);
      // each distinct Day value evaluates at most the 3 OR'ed ranges (one row per value would
      // otherwise be ROWS evaluations or more)
      assertTrue(calendarCalls.get() <= dayValues * cal.size(),
                 "range evaluations: " + calendarCalls.get() + ", distinct values: " + dayValues);

      // calendar + slider on the unique Id: the slider is reached only by rows the calendar
      // accepted
      AtomicInteger dayCalls = new AtomicInteger();
      AtomicInteger idCalls = new AtomicInteger();
      Map<String, Collection<Object>> sel = selection(
         SelectionVSAssembly.RANGE + "Day", counted(calendar("Calendar1", 10, 11), dayCalls),
         SelectionVSAssembly.RANGE + "Id", counted(idSlider(0, ROWS), idCalls));
      long dayRows = Arrays.stream(rows)
         .filter(row -> new java.sql.Date(BASE + 10 * DAY).equals(row[2])).count();

      result = associated(md, sel);

      assertFalse(result.isEmpty());
      assertTrue(dayCalls.get() <= dayValues, "calendar evaluations: " + dayCalls.get());
      assertTrue(idCalls.get() <= dayRows,
                 "slider evaluations: " + idCalls.get() + ", rows in the calendar range: " + dayRows);
   }

   /**
    * The associated values are the same as a row by row evaluation, for selective calendar
    * ranges, a range on a unique column, both together with a value selection, a calendar and
    * a slider on one column, null values and overflow (-1) value indexes.
    */
   @Test
   void rangeSelectionsMatchRowByRowEvaluation() throws Exception {
      for(boolean overflow : new boolean[] { false, true }) {
         Object[][] rows = data(overflow);
         RealtimeTableMetaData md = metaData(rows);

         if(overflow) {
            setDayOverflow(md);
         }

         Map<String, Collection<Object>> cal = selection(
            SelectionVSAssembly.RANGE + "Day", calendar("Calendar1", 3, 4, 50, 52, 120, 127, 300, 301));
         Map<String, Collection<Object>> slider = selection(
            SelectionVSAssembly.RANGE + "Id", idSlider(4000, 4700));
         Map<String, Collection<Object>> both = selection(
            SelectionVSAssembly.RANGE + "Day", calendar("Calendar1", 0, 60, 180, 240),
            SelectionVSAssembly.RANGE + "Id", idSlider(2500, 9000),
            "Cat", new ArrayList<>(List.of("C1", "C2", "C5")));
         List<Object> sameColumn = new ArrayList<>(calendar("Calendar1", 0, 30, 100, 130, 250, 260));
         sameColumn.addAll(calendar("Slider2", 20, 110));
         Map<String, Collection<Object>> twoGroups = selection(
            SelectionVSAssembly.RANGE + "Day", sameColumn);
         Map<String, Collection<Object>> nothing = selection(
            SelectionVSAssembly.RANGE + "Day", calendar("Calendar1", 400, 401));

         for(Map<String, Collection<Object>> sel : List.of(cal, slider, both, twoGroups, nothing)) {
            Set<Object> expected = bruteForce(rows, overflow, sel);
            Set<Object> actual = associated(md, sel);

            assertEquals(expected, actual, "overflow=" + overflow + " selection=" + sel.keySet());

            if(sel != nothing) {
               // selective: some keys, not all of them
               assertFalse(expected.isEmpty(), "selection=" + sel.keySet());
               assertTrue(expected.size() < 2000, "selection=" + sel.keySet());
            }

            // a row whose Day value overflowed passes every Day range
            if(overflow && sel != slider && sel != both) {
               assertTrue(actual.stream().anyMatch(k -> ((String) k).startsWith("OVF")),
                          "selection=" + sel.keySet());
            }
         }
      }
   }
}
