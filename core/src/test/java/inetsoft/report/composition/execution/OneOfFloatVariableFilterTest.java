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

import inetsoft.report.TableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82410 (round 3): a Float variable in a "one of" condition on a String column (a
 * String-typed script column) kept no row when the first non-empty cell was not a number.
 * The sorted value list was normalized against the first cell ("N/A" leaves the Float as
 * 0.15f) and reused for every later String cell, so "0.15" (compared as the Double 0.15) never
 * matched. The rows go through the worksheet's in-memory filter chain: variable substitution
 * ({@code ConditionList.replaceVariables}), {@link AssetConditionGroup} and
 * {@link PostProcessor#filter}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OneOfFloatVariableFilterTest {
   @Test
   void floatVariableNonNumericFirst() {
      assertEquals(List.of(1, 3),
         filter(XSchema.STRING, XCondition.ONE_OF, 0.15f, "N/A", "0.15", "N/A", "0.15"));
   }

   @Test
   void floatArrayVariableNonNumericFirst() {
      assertEquals(List.of(1, 3), filter(XSchema.STRING, XCondition.ONE_OF,
         new Object[] { 0.15f }, "N/A", "0.15", "N/A", "0.15"));
      assertEquals(List.of(1, 2), filter(XSchema.STRING, XCondition.ONE_OF,
         new Object[] { 0.15f, 0.3f }, "N/A", "0.15", "0.3", "N/A"));
   }

   @Test
   void floatVariableNullThenNonNumericFirst() {
      assertEquals(List.of(2, 3),
         filter(XSchema.STRING, XCondition.ONE_OF, 0.15f, null, "N/A", "0.15", "0.15"));
   }

   // a list mixing a Float and a Double: both elements must match
   @Test
   void mixedFloatDoubleArrayVariable() {
      assertEquals(List.of(1, 2), filter(XSchema.STRING, XCondition.ONE_OF,
         new Object[] { 0.15f, 0.3d }, "N/A", "0.15", "0.3"));
   }

   // a double-typed column whose cells mix Float and Double (a Float cell first)
   @Test
   void floatVariableOnMixedFloatDoubleColumn() {
      assertEquals(List.of(0, 1, 2),
         filter(XSchema.DOUBLE, XCondition.ONE_OF, 0.15f, 0.15f, 0.15d, 0.15d));
   }

   // controls: already right before the fix and must stay so

   @Test
   void numericFirstOrder() {
      assertEquals(List.of(0, 2),
         filter(XSchema.STRING, XCondition.ONE_OF, 0.15f, "0.15", "N/A", "0.15"));
      assertEquals(List.of(1, 2),
         filter(XSchema.STRING, XCondition.ONE_OF, 0.15f, "0.3", "0.15", "0.15"));
   }

   @Test
   void doubleVariable() {
      assertEquals(List.of(1, 3),
         filter(XSchema.STRING, XCondition.ONE_OF, 0.15d, "N/A", "0.15", "N/A", "0.15"));
   }

   @Test
   void equalToFloatVariable() {
      assertEquals(List.of(1, 3),
         filter(XSchema.STRING, XCondition.EQUAL_TO, 0.15f, "N/A", "0.15", "N/A", "0.15"));
   }

   @Test
   void stringAndIntegerVariables() {
      assertEquals(List.of(1, 3),
         filter(XSchema.STRING, XCondition.ONE_OF, "0.15", "N/A", "0.15", "N/A", "0.15"));
      assertEquals(List.of(1, 2),
         filter(XSchema.STRING, XCondition.ONE_OF, 2, "N/A", "2", "2.0"));
   }

   @Test
   void exactFloatVariable() {
      assertEquals(List.of(1), filter(XSchema.STRING, XCondition.ONE_OF, 1.5f, "N/A", "1.5"));
   }

   /**
    * Filters a one-column table (column MIX, the given cells) with "MIX op $(v)" and returns
    * the kept rows as 0-based indexes into the cells.
    */
   private static List<Integer> filter(String type, int op, Object variable, Object... cells) {
      Object[][] data = new Object[cells.length + 1][2];
      data[0] = new Object[] { "ROW", "MIX" };

      for(int i = 0; i < cells.length; i++) {
         data[i + 1] = new Object[] { i, cells[i] };
      }

      TableLens base = new DefaultTableLens(data);

      AssetCondition cond = new AssetCondition(type);
      cond.setOperation(op);
      cond.addValue(new UserVariable("v"));
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef(null, "MIX"), cond, 0));

      VariableTable vars = new VariableTable();
      vars.put("v", variable);
      list.replaceVariables(vars);

      AssetConditionGroup group =
         new AssetConditionGroup(base, list, AssetQuerySandbox.RUNTIME_MODE, null, 0L);
      TableLens filtered = PostProcessor.filter(base, group, null);
      List<Integer> rows = new ArrayList<>();

      for(int r = filtered.getHeaderRowCount(); filtered.moreRows(r); r++) {
         rows.add((Integer) filtered.getObject(r, 0));
      }

      return rows;
   }
}
