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
package inetsoft.mv.data;

import inetsoft.mv.MVDef;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.RangeCondition;
import inetsoft.util.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83086. The range of a composite range slider on a string column, evaluated by an MV
 * (condition list of the slider -> MVConditionListHandler -> XDimDictionary.fixFilter, the
 * dictionary is sorted case sensitively), selects the rows of the ticks between the selected
 * ends, as the tick order (Tool.compare) defines them, i.e. the rows without the MV.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class MVCompositeSliderStringRangeTest {
   // (pid, vs) of the 25 rows of the bug report. Row 6 ('') and rows 12-25 (null) are the
   // null ticks, left out of the compared ranges (an MV folds '' into null, a known limit).
   private static final Object[][] ROWS = {
      { 1, "abc" }, { 2, "abc" }, { 3, "ABC" }, { 4, "abc " }, { 5, " abc" }, { 6, "" },
      { 7, "a%c" }, { 8, "a_c" }, { 9, "O'Brien" }, { 10, "null" }, { 11, "abd" },
      { 12, null }, { 13, null }, { 14, null }, { 15, null }, { 16, null }, { 17, null },
      { 18, null }, { 19, null }, { 20, null }, { 21, null }, { 22, null }, { 23, null },
      { 24, null }, { 25, null }
   };

   private String oldSensitive;

   @BeforeEach
   void setUp() {
      oldSensitive = SreeEnv.getProperty("string.compare.casesensitive");
      caseSensitive("false");
   }

   @AfterEach
   void tearDown() {
      caseSensitive(oldSensitive);
   }

   private static void caseSensitive(String value) {
      if(value == null) {
         SreeEnv.remove("string.compare.casesensitive");
      }
      else {
         SreeEnv.setProperty("string.compare.casesensitive", value);
      }

      Tool.invalidateCaseSensitive();
   }

   /** the five ranges of the report (ends given as ticks (vs, pid)) */
   @Test
   void reportedRanges() {
      assertRanges(new Object[][][] {
         { { " abc", 5 }, { "a_c", 8 } },
         { { "ABC", 3 }, { "abd", 11 } },
         { { "abd", 11 }, { "O'Brien", 9 } },
         { { "a_c", 8 }, { "abc ", 4 } },
         { { "abc", 2 }, { "abc ", 4 } },
      });

      // the expected rows of the report
      assertEquals(List.of(5, 7, 8), mvRows(new Object[] { " abc", 5 }, new Object[] { "a_c", 8 }));
      assertEquals(List.of(3, 4, 11),
                   mvRows(new Object[] { "ABC", 3 }, new Object[] { "abd", 11 }));
      assertEquals(List.of(9, 10, 11),
                   mvRows(new Object[] { "abd", 11 }, new Object[] { "O'Brien", 9 }));
      assertEquals(List.of(1, 2, 3, 4, 8),
                   mvRows(new Object[] { "a_c", 8 }, new Object[] { "abc ", 4 }));
      assertEquals(List.of(2, 3, 4),
                   mvRows(new Object[] { "abc", 2 }, new Object[] { "abc ", 4 }));
   }

   /** every pair of ticks of the table */
   @Test
   void allRanges() {
      List<Object[]> ticks = ticks();

      for(int i = 0; i < ticks.size(); i++) {
         for(int j = i; j < ticks.size(); j++) {
            assertEquals(tickRows(ticks, i, j), mvRows(ticks.get(i), ticks.get(j)),
                         "range " + Arrays.toString(ticks.get(i)) + " - " +
                         Arrays.toString(ticks.get(j)));
         }
      }
   }

   /** the setting string.compare.casesensitive=true keeps its (ordinal) result */
   @Test
   void caseSensitiveSetting() {
      caseSensitive("true");
      List<Object[]> ticks = ticks();
      // ordinal order
      assertEquals(" abc", ticks.get(0)[0]);
      assertEquals("ABC", ticks.get(1)[0]);

      for(int i = 0; i < ticks.size(); i++) {
         for(int j = i; j < ticks.size(); j++) {
            assertEquals(tickRows(ticks, i, j), mvRows(ticks.get(i), ticks.get(j)));
         }
      }

      // 'ABC' sorts below 'a%c' and above 'O'Brien' only in the ordinal order
      assertEquals(List.of(3, 7, 8, 9), mvRows(new Object[] { "ABC", 3 }, new Object[] { "a_c", 8 }));
   }

   /** a lower case only column: the result is the one of the index range */
   @Test
   void lowerCaseControl() {
      Object[][] rows = {
         { 1, "abc" }, { 2, "abc" }, { 3, "abd" }, { 4, "b" }, { 5, "b" }, { 6, "c" },
         { 7, "d" }, { 8, "e" }, { 9, "f" }, { 10, "g" }
      };
      List<Object[]> ticks = ticks(rows);

      for(int i = 0; i < ticks.size(); i++) {
         for(int j = i; j < ticks.size(); j++) {
            assertEquals(tickRows(ticks, i, j), mvRows(rows, ticks.get(i), ticks.get(j)));
         }
      }
   }

   /** a numeric/date composite range is not marked, keeps the index range of the MV */
   @Test
   void numericRangeIsNotMarked() {
      RangeCondition range = range(new DataRef[] { ref("pid", XSchema.INTEGER) },
                                   new Object[] { 3 }, new Object[] { 8 });
      assertFalse(marked(range.createMemoryOrderConditionList()));
   }

   /** the conditions of a string composite range are marked, the cached list is not */
   @Test
   void stringRangeIsMarked() {
      RangeCondition range = range(strRefs(), new Object[] { "a", 1 }, new Object[] { "b", 2 });
      assertTrue(marked(range.createMemoryOrderConditionList()));
      assertFalse(marked(range.createConditionList()));
   }

   /** the marker reaches the condition node of the MV */
   @Test
   void markerReachesConditionNode() {
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(XCondition.GREATER_THAN);
      cond.addValue("a");
      XExpression field = new XExpression("vs", XExpression.FIELD);
      MVConditionListHandler handler = new MVConditionListHandler(
         mock(BoundTableAssembly.class), mock(MV.class), new VariableTable(), mock(MVDef.class));

      assertNull(handler.createCondNode(cond, field, new VariableTable())
                    .getAttribute(MVConditionListHandler.MEMORY_ORDER));
      cond.setMemoryOnly(true);
      assertEquals("true", handler.createCondNode(cond, field, new VariableTable())
         .getAttribute(MVConditionListHandler.MEMORY_ORDER));
   }

   private void assertRanges(Object[][][] ranges) {
      List<Object[]> ticks = ticks();

      for(Object[][] range : ranges) {
         int lo = indexOf(ticks, range[0]);
         int hi = indexOf(ticks, range[1]);
         assertTrue(lo >= 0 && hi >= 0 && lo <= hi, Arrays.deepToString(range));
         assertEquals(tickRows(ticks, lo, hi), mvRows(range[0], range[1]));
      }
   }

   private static int indexOf(List<Object[]> ticks, Object[] tick) {
      for(int i = 0; i < ticks.size(); i++) {
         if(Arrays.equals(ticks.get(i), tick)) {
            return i;
         }
      }

      return -1;
   }

   private static boolean marked(ConditionList list) {
      for(int i = 0; i < list.getSize(); i += 2) {
         if(((Condition) list.getConditionItem(i).getXCondition()).isMemoryOnly()) {
            return true;
         }
      }

      return false;
   }

   private static List<Object[]> ticks() {
      return ticks(ROWS);
   }

   /** distinct (vs, pid) of the non null rows, in the order of the ticks (sortNullFirst) */
   private static List<Object[]> ticks(Object[][] rows) {
      List<Object[]> ticks = new ArrayList<>();

      for(Object[] row : rows) {
         if(row[1] != null && !"".equals(row[1])) {
            ticks.add(new Object[] { row[1], row[0] });
         }
      }

      ticks.sort((a, b) -> {
         for(int i = 0; i < 2; i++) {
            int rc = Tool.compare(a[i], b[i]);

            if(rc != 0) {
               return rc;
            }
         }

         return 0;
      });

      return ticks;
   }

   /** the pids of the rows of the ticks lo..hi */
   private static List<Integer> tickRows(List<Object[]> ticks, int lo, int hi) {
      List<Integer> pids = new ArrayList<>();

      for(int i = lo; i <= hi; i++) {
         pids.add((Integer) ticks.get(i)[1]);
      }

      Collections.sort(pids);
      return pids;
   }

   private static DataRef ref(String name, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(type);
      return ref;
   }

   private static DataRef[] strRefs() {
      return new DataRef[] { ref("vs", XSchema.STRING), ref("pid", XSchema.INTEGER) };
   }

   private static RangeCondition range(DataRef[] refs, Object[] min, Object[] max) {
      CompositeTimeInfo tinfo = mock(CompositeTimeInfo.class);
      TimeSliderVSAssembly assembly = mock(TimeSliderVSAssembly.class);
      when(assembly.getTimeInfo()).thenReturn(tinfo);
      when(assembly.getSplitSelectedMinValues()).thenReturn(min);
      when(assembly.getSplitSelectedMaxValues()).thenReturn(max);
      when(assembly.getName()).thenReturn("RangeSlider1");
      return RangeCondition.from(assembly, refs);
   }

   private static List<Integer> mvRows(Object[] min, Object[] max) {
      return mvRows(ROWS, min, max);
   }

   /**
    * The pids of the rows the MV selects for the range: the real condition list of the range,
    * the real condition handler and the real dictionary rewrite of the MV (the dictionaries are
    * built from the rows), then the rewritten filter is evaluated on the dictionary indexes of
    * the rows.
    */
   private static List<Integer> mvRows(Object[][] rows, Object[] min, Object[] max) {
      RangeCondition range = range(strRefs(), min, max);
      ConditionList conds = range.createMemoryOrderConditionList();

      BoundTableAssembly table = mock(BoundTableAssembly.class);
      when(table.getSource()).thenReturn("ds");
      MVConditionListHandler handler = new MVConditionListHandler(
         table, mock(MV.class), new VariableTable(), mock(MVDef.class));
      XFilterNode filter = handler.createXFilterNode(conds, new UniformSQL(), new VariableTable());

      Map<String, XDimDictionary> dicts = new HashMap<>();
      dicts.put("vs", dict(String.class, rows, 1));
      dicts.put("pid", dict(Integer.class, rows, 0));
      fix(filter, dicts);

      List<Integer> pids = new ArrayList<>();

      for(Object[] row : rows) {
         if(row[1] != null && !"".equals(row[1]) && eval(filter, dicts, row)) {
            pids.add((Integer) row[0]);
         }
      }

      Collections.sort(pids);
      return pids;
   }

   private static XDimDictionary dict(Class<?> cls, Object[][] rows, int col) {
      XDimDictionary dict = new XDimDictionary();
      dict.setDataType(cls);

      for(Object[] row : rows) {
         dict.addValue(row[col]);
      }

      dict.complete();
      return dict;
   }

   private static void fix(XNode node, Map<String, XDimDictionary> dicts) {
      if(node instanceof XBinaryCondition) {
         XBinaryCondition cond = (XBinaryCondition) node;
         dicts.get(colName(cond)).fixFilter(cond);
      }
      else {
         for(int i = 0; i < node.getChildCount(); i++) {
            fix(node.getChild(i), dicts);
         }
      }
   }

   private static String colName(XBinaryCondition cond) {
      String col = (String) cond.getExpression1().getValue();
      return col.endsWith("vs") ? "vs" : "pid";
   }

   private static boolean eval(XNode node, Map<String, XDimDictionary> dicts, Object[] row) {
      if(node instanceof XBinaryCondition) {
         XBinaryCondition cond = (XBinaryCondition) node;
         String name = colName(cond);
         XDimDictionary dict = dicts.get(name);
         int idx = dict.indexOf(name.equals("vs") ? row[1] : row[0], -1);
         Object val = cond.getExpression2().getValue();
         String op = cond.getOp();
         boolean result;

         if("IN".equals(op)) {
            result = false;

            for(Object obj : (Object[]) val) {
               result |= Integer.parseInt(obj.toString()) == idx;
            }
         }
         else {
            int ival = Integer.parseInt(val.toString());

            switch(op) {
            case "=":
               result = idx == ival;
               break;
            case ">":
               result = idx > ival;
               break;
            case ">=":
               result = idx >= ival;
               break;
            case "<":
               result = idx < ival;
               break;
            case "<=":
               result = idx <= ival;
               break;
            default:
               throw new IllegalStateException("op " + op);
            }
         }

         return cond.isIsNot() != result;
      }

      XSet set = node instanceof XSet ? (XSet) node : null;
      boolean and = set == null || !XSet.OR.equals(set.getRelation());
      boolean result = and;

      for(int i = 0; i < node.getChildCount(); i++) {
         boolean child = eval(node.getChild(i), dicts, row);
         result = and ? result && child : result || child;
      }

      return result;
   }
}
