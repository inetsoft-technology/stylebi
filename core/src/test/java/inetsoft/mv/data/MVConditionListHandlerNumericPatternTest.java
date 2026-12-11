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
import inetsoft.uql.schema.XSchema;
import inetsoft.util.CoreTool;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #82491: a like, starting with or contains condition on a numeric mv column whose value
 * is a javascript expression or a variable goes through {@link MVConditionListHandler}: the
 * handler runs the script (or replaces the variable) and builds the mv condition. A result
 * such as 2%, _1 or 12% must reach the mv as the pattern and match no row, not as 0.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVConditionListHandlerNumericPatternTest {
   private static final double NULL = Tool.NULL_DOUBLE;
   // row 1 is null
   private static final double[] VALS = { 0, NULL, 2, 20, 21, 11, 12 };
   private static final List<Integer> NON_NULL = List.of(0, 2, 3, 4, 5, 6);
   private static final int[] OPS =
      { XCondition.LIKE, XCondition.STARTING_WITH, XCondition.CONTAINS };

   @ParameterizedTest
   @CsvSource({ "integer, 2%", "integer, _1", "integer, 12%", "double, 12%", "double, _1" })
   void expressionRunByTheHandlerMatchesNoRow(String type, String value) throws Exception {
      for(int op : OPS) {
         String msg = type + " op " + op;
         assertEquals(List.of(), rows(type, expression(type, op, value, false), null), msg);
         assertEquals(NON_NULL, rows(type, expression(type, op, value, true), null),
                      msg + " negated");
      }
   }

   @ParameterizedTest
   @CsvSource({ "integer, 2%", "integer, _1", "integer, 12%", "double, 12%", "double, _1" })
   void promptVariableReplacedByTheHandlerMatchesNoRow(String type, String value)
      throws Exception
   {
      for(int op : OPS) {
         String msg = type + " op " + op;
         assertEquals(List.of(), rows(type, variable(type, op, false), prompt(type, op, value)),
                      msg);
         assertEquals(NON_NULL, rows(type, variable(type, op, true), prompt(type, op, value)),
                      msg + " negated");
      }
   }

   @Test
   void numberStillMatches() throws Exception {
      assertEquals(List.of(2), rows(XSchema.INTEGER,
         expression(XSchema.INTEGER, XCondition.LIKE, "2", false), null));
      assertEquals(List.of(2, 3, 4), rows(XSchema.INTEGER,
         expression(XSchema.INTEGER, XCondition.STARTING_WITH, "2", false), null));
      assertEquals(List.of(2), rows(XSchema.INTEGER,
         variable(XSchema.INTEGER, XCondition.LIKE, false),
         prompt(XSchema.INTEGER, XCondition.LIKE, "2")));
   }

   private static AssetCondition expression(String type, int op, String value, boolean not) {
      AssetCondition cond =
         NumericPatternChannels.expressionCondition(type, op, "'" + value + "'");
      cond.setNegated(not);
      return cond;
   }

   private static AssetCondition variable(String type, int op, boolean not) {
      AssetCondition cond = new AssetCondition();
      cond.setOperation(op);
      cond.setType(type);
      cond.addValue("$(p)");
      cond.setNegated(not);
      return cond;
   }

   /**
    * The variable table the prompt fills: the entered text converted with the type the
    * condition gives its variable.
    */
   private static VariableTable prompt(String type, int op, String entered) throws Exception {
      String vtype = NumericPatternChannels.variableType(variable(type, op, false));
      VariableTable vars = new VariableTable();
      vars.put("p", CoreTool.getData(vtype, entered, true));
      return vars;
   }

   private static List<Integer> rows(String type, Condition cond, VariableTable vars)
      throws Exception
   {
      if(vars == null) {
         vars = new VariableTable();
      }

      BoundTableAssembly table = mock(BoundTableAssembly.class);
      MVDef def = mock(MVDef.class);
      MVConditionListHandler handler =
         new MVConditionListHandler(table, mock(MV.class), vars, def);
      AttributeRef ref = new AttributeRef(null, "col");
      ref.setDataType(type);
      XFilterNodeItem item = handler.createItem(new ConditionItem(ref, cond, 0), vars);
      XBinaryCondition node = (XBinaryCondition) item.getNode();
      assertFalse(cond.isIgnored(), "condition dropped");

      XDimIndex dim = XSchema.DOUBLE.equals(type) ? doubleColumn() : intColumn();
      DefaultTableBlock block = mock(DefaultTableBlock.class);
      when(block.indexOfHeader(anyString())).thenReturn(0);
      SubMV sub = new SubMV(new XDimIndex[] { dim }, block);
      Field f = SubMV.class.getDeclaredField("rtdims");
      f.setAccessible(true);
      f.set(sub, new XDimIndex[] { dim });

      BitSet set = sub.getRows(node);
      List<Integer> rows = new ArrayList<>();

      for(int i = 0; i < VALS.length; i++) {
         if(set != null && set.get(i)) {
            rows.add(i);
         }
      }

      return rows;
   }

   private static MVIntColumn intColumn() {
      MVIntColumn col = new MVIntColumn(VALS.length, 0, 21);

      for(int i = 0; i < VALS.length; i++) {
         col.setValue(i, VALS[i]);
      }

      return col;
   }

   private static MVDoubleColumn doubleColumn() {
      MVDoubleColumn col = new MVDoubleColumn(null, 0, null, VALS.length, true);

      for(int i = 0; i < VALS.length; i++) {
         col.setValue(i, VALS[i]);
      }

      return col;
   }
}
