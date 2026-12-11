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
package inetsoft.mv.data;

import inetsoft.mv.MVDef;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.BoundTableAssembly;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.XBinaryCondition;
import inetsoft.uql.jdbc.XFilterNodeItem;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82930: a fractional url parameter ("2.5", a String without a __type__) on an integral
 * mv column was truncated to 2 by Condition.getValue, so &gt;= 2.5 behaved as &gt;= 2. The mv
 * rows must equal the comparison in double space (as in memory and with the parameter dialog,
 * which delivers a Double). The cause varies with the Java type of the value (String vs Number),
 * the integral column type and the operator; all three are covered.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVConditionListHandlerFractionalVariableTest {
   // the reporter data in small (1 x1, 2 x2, 3 x3), plus more rows and a null row (negative bounds are used too)
   private static final double NULL = Tool.NULL_DOUBLE;
   private static final double[] VALS = { 1, 2, 2, 3, 3, 3, 1, 2, 1, 3, NULL };
   private static final String[] TYPES =
      { XSchema.INTEGER, XSchema.LONG, XSchema.SHORT };

   @ParameterizedTest
   @ValueSource(strings = { "2.5", "1.5", "0.5", "-0.5", "-2.5", "2.0", "2", "3.7", "-1.2" })
   void stringAndDoubleMatchDoubleSpace(String text) throws Exception {
      double bound = Double.parseDouble(text);

      for(String type : TYPES) {
         for(Object value : new Object[] { text, bound }) {
            assertMatches(type, value, bound);
         }
      }
   }

   @Test
   void otherNumberTypes() throws Exception {
      assertMatches(XSchema.INTEGER, new BigDecimal("2.5"), 2.5);
      assertMatches(XSchema.INTEGER, 2.5f, 2.5);
      assertMatches(XSchema.INTEGER, 2, 2);
      assertMatches(XSchema.LONG, 2L, 2);
   }

   /** The reporter's cases: v=2.5 then v=1.5 on the 1:9, 2:23, 3:18 data. */
   @Test
   void reporterRows() throws Exception {
      assertEquals(List.of(3, 4, 5, 9),
                   rows(XSchema.INTEGER, op(XCondition.GREATER_THAN, true), "2.5"));
      assertEquals(List.of(0, 1, 2, 6, 7, 8),
                   rows(XSchema.INTEGER, op(XCondition.LESS_THAN, false), "2.5"));
      assertEquals(List.of(), rows(XSchema.INTEGER, op(XCondition.EQUAL_TO, false), "2.5"));
      assertEquals(List.of(1, 2, 3, 4, 5, 7, 9),
                   rows(XSchema.INTEGER, op(XCondition.GREATER_THAN, true), "1.5"));
      assertEquals(List.of(0, 6, 8),
                   rows(XSchema.INTEGER, op(XCondition.LESS_THAN, false), "1.5"));
   }

   @Test
   void oneOfFractionalMatchesNothingWholeMatches() throws Exception {
      assertEquals(List.of(), rows(XSchema.INTEGER, op(XCondition.ONE_OF, false), "2.5"));
      assertEquals(List.of(1, 2, 7), rows(XSchema.INTEGER, op(XCondition.ONE_OF, false), "2"));
      assertEquals(List.of(1, 2, 7), rows(XSchema.INTEGER, op(XCondition.ONE_OF, false), "2.0"));
   }

   @Test
   void wholeStringStillBecomesIntegral() {
      for(String text : new String[] { "2", "2.0", " 2 " }) {
         Condition cond = new Condition(XSchema.INTEGER);
         cond.setOperation(XCondition.EQUAL_TO);
         cond.addValue(text);
         assertEquals(2, cond.getComparisonValue(0), text);
      }

      Condition cond = new Condition(XSchema.INTEGER);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue("2.5");
      assertEquals(2.5, cond.getComparisonValue(0));
      assertEquals(2, cond.getValue(0), "getValue is unchanged");
   }

   @Test
   void nonNumericStringBehavesAsBefore() throws Exception {
      for(String text : new String[] { "abc", "" }) {
         Condition cond = new Condition(XSchema.INTEGER);
         cond.setOperation(XCondition.EQUAL_TO);
         cond.addValue(text);
         assertEquals(cond.getValue(0), cond.getComparisonValue(0), "'" + text + "'");
         assertDoesNotThrow(() -> rows(XSchema.INTEGER, op(XCondition.EQUAL_TO, false), text));
      }
   }

   /**
    * A byte column parses only whole numbers in getValue() (a pre-existing limit, "2.0" is 0),
    * but a fractional string is kept as a Double like the other integral types.
    */
   @Test
   void byteColumnFractionalStringKept() {
      Condition cond = new Condition(XSchema.BYTE);
      cond.setOperation(XCondition.GREATER_THAN);
      cond.addValue("2.5");
      assertEquals(2.5, cond.getComparisonValue(0));
      Condition whole = new Condition(XSchema.BYTE);
      whole.setOperation(XCondition.GREATER_THAN);
      whole.addValue("2");
      assertEquals((byte) 2, whole.getComparisonValue(0));
   }

   @Test
   void oneOfArrayElements() {
      for(String type : TYPES) {
         Condition cond = new Condition(type);
         cond.setOperation(XCondition.ONE_OF);
         cond.addValue(new Object[] { "2.5", "2", "abc" });
         Object[] arr = (Object[]) cond.getComparisonValue(0);
         assertEquals(2.5, arr[0], type);
         assertEquals("2", arr[1], type);
         // bug #83269: text that is not a number matches nothing, it is left out
         assertEquals(2, arr.length, type);
      }
   }

   @Test
   void doubleColumnUnchanged() {
      Condition cond = new Condition(XSchema.DOUBLE);
      cond.setOperation(XCondition.GREATER_THAN);
      cond.addValue("2.5");
      assertEquals(2.5, cond.getComparisonValue(0));
      assertEquals(cond.getValue(0), cond.getComparisonValue(0));
   }

   private static void assertMatches(String type, Object value, double bound) throws Exception {
      String msg = type + " " + value.getClass().getSimpleName() + " " + value;

      for(boolean eq : new boolean[] { false, true }) {
         for(int o : new int[] { XCondition.GREATER_THAN, XCondition.LESS_THAN }) {
            List<Integer> expected = new ArrayList<>();

            for(int i = 0; i < VALS.length; i++) {
               if(VALS[i] == NULL) {
                  continue;
               }

               boolean m = o == XCondition.GREATER_THAN ?
                  (eq ? VALS[i] >= bound : VALS[i] > bound) :
                  (eq ? VALS[i] <= bound : VALS[i] < bound);

               if(m) {
                  expected.add(i);
               }
            }

            assertEquals(expected, rows(type, op(o, eq), value), msg + " op " + o + " eq " + eq);
         }
      }

      List<Integer> eqRows = new ArrayList<>();

      for(int i = 0; i < VALS.length; i++) {
         if(VALS[i] != NULL && VALS[i] == bound) {
            eqRows.add(i);
         }
      }

      assertEquals(eqRows, rows(type, op(XCondition.EQUAL_TO, false), value), msg + " =");
      assertEquals(eqRows, rows(type, op(XCondition.ONE_OF, false), value), msg + " one of");

      // between bound and bound + 1.5
      AssetCondition between = new AssetCondition();
      between.setOperation(XCondition.BETWEEN);
      between.addValue(new UserVariable("p"));
      between.addValue(new UserVariable("q"));
      VariableTable vars = new VariableTable();
      vars.put("p", value);
      Object upper = value instanceof String ? (Object) String.valueOf(bound + 1.5) :
         (Object) Double.valueOf(bound + 1.5);
      vars.put("q", upper);
      List<Integer> expected = new ArrayList<>();

      for(int i = 0; i < VALS.length; i++) {
         if(VALS[i] != NULL && VALS[i] >= bound && VALS[i] <= bound + 1.5) {
            expected.add(i);
         }
      }

      assertEquals(expected, rows(type, between, vars), msg + " between");
   }

   private static AssetCondition op(int op, boolean equal) {
      AssetCondition cond = new AssetCondition();
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.addValue(new UserVariable("p"));
      return cond;
   }

   private static List<Integer> rows(String type, AssetCondition cond, Object value)
      throws Exception
   {
      VariableTable vars = new VariableTable();
      vars.put("p", value);
      return rows(type, cond, vars);
   }

   private static List<Integer> rows(String type, AssetCondition cond, VariableTable vars)
      throws Exception
   {
      cond.setType(type);
      BoundTableAssembly table = mock(BoundTableAssembly.class);
      MVDef def = mock(MVDef.class);
      MVConditionListHandler handler =
         new MVConditionListHandler(table, mock(MV.class), vars, def);
      AttributeRef ref = new AttributeRef(null, "col");
      ref.setDataType(type);
      XFilterNodeItem item = handler.createItem(new ConditionItem(ref, cond, 0), vars);
      XBinaryCondition node = (XBinaryCondition) item.getNode();

      MVIntColumn col = new MVIntColumn(VALS.length, 1, 3);

      for(int i = 0; i < VALS.length; i++) {
         col.setValue(i, VALS[i]);
      }

      DefaultTableBlock block = mock(DefaultTableBlock.class);
      when(block.indexOfHeader(anyString())).thenReturn(0);
      SubMV sub = new SubMV(new XDimIndex[] { col }, block);
      Field f = SubMV.class.getDeclaredField("rtdims");
      f.setAccessible(true);
      f.set(sub, new XDimIndex[] { col });

      BitSet set = sub.getRows(node);
      List<Integer> rows = new ArrayList<>();

      for(int i = 0; i < VALS.length; i++) {
         if(set != null && set.get(i)) {
            rows.add(i);
         }
      }

      return rows;
   }
}
