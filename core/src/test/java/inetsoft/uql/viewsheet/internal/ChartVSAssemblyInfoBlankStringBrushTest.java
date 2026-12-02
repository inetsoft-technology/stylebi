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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83089. A chart shows the '' value and the NULL value of a string dimension as two bars, so
 * brushing the '' bar must select the '' rows only. The condition of the '' bar was a NULL
 * condition (the same as the NULL bar), which pushed to a database is IS NULL and does not match ''.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartVSAssemblyInfoBlankStringBrushTest {
   /** The '' bar: the value is '' and not null (as VSDataSet builds it from the cell). */
   private static VSFieldValue blankBar() {
      return new VSFieldValue("VS", "", true);
   }

   /** The NULL bar. */
   private static VSFieldValue nullBar() {
      return new VSFieldValue("VS", null, true);
   }

   private static VSFieldValue textBar(String text) {
      return new VSFieldValue("VS", text, true);
   }

   // ---- none range ----

   @Test
   void blankBarOfStringIsEqualToEmpty() {
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.NONE_RANGE, blankBar());
      assertEquals(1, conds.getSize());
      Condition cond = cond(conds, 0);
      assertEquals(XCondition.EQUAL_TO, cond.getOperation());
      assertEquals(List.of(""), cond.getValues());
      assertEquals("", cond.getValue(0));
   }

   @Test
   void nullBarOfStringIsNull() {
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.NONE_RANGE, nullBar());
      assertEquals(1, conds.getSize());
      assertEquals(XCondition.NULL, cond(conds, 0).getOperation());
   }

   @Test
   void textNullBarIsTheText() {
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.NONE_RANGE,
                                       textBar("null"));
      assertEquals(XCondition.EQUAL_TO, cond(conds, 0).getOperation());
      assertEquals("null", cond(conds, 0).getValue(0));
   }

   @Test
   void textBarIsEqualTo() {
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.NONE_RANGE,
                                       textBar("abc"));
      assertEquals(XCondition.EQUAL_TO, cond(conds, 0).getOperation());
      assertEquals("abc", cond(conds, 0).getValue(0));
   }

   @Test
   void blankStringOfNonStringStaysNull() {
      // a value of a non-string column that arrives as '' must stay NULL: "col = ''" is an
      // error on e.g. PostgreSQL for an integer column
      for(String type : new String[] { XSchema.INTEGER, XSchema.LONG, XSchema.DOUBLE,
                                       XSchema.DECIMAL })
      {
         ConditionList conds = conditions(type, false, VSSelection.NONE_RANGE, blankBar());
         assertNotNull(conds, type);
         assertEquals(1, conds.getSize(), type);
         assertEquals(XCondition.NULL, cond(conds, 0).getOperation(), type);
      }
   }

   @Test
   void blankStringOfCubeDimensionKeepsTheOldCondition() {
      // a cube dimension member without value is meaningless; the cube path is not changed
      ConditionList conds = conditions(XSchema.STRING, true, VSSelection.NONE_RANGE, blankBar());

      if(conds != null) {
         assertEquals(XCondition.NULL, cond(conds, 0).getOperation());
      }
   }

   @Test
   void blankAndNullBarsStaySeparateInOneSelection() {
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.NONE_RANGE,
                                       blankBar(), nullBar());
      assertEquals(3, conds.getSize(), conds.toString());
      assertEquals(XCondition.EQUAL_TO, cond(conds, 0).getOperation());
      assertEquals("", cond(conds, 0).getValue(0));
      assertEquals(JunctionOperator.OR, conds.getJunction(1));
      assertEquals(XCondition.NULL, cond(conds, 2).getOperation());
   }

   // ---- physical range ----

   @Test
   void physicalRangeBlankBar() {
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.PHYSICAL_RANGE,
                                       blankBar());
      assertEquals(1, conds.getSize());
      assertEquals(XCondition.EQUAL_TO, cond(conds, 0).getOperation());
      assertEquals("", cond(conds, 0).getValue(0));
   }

   @Test
   void physicalRangeNullBar() {
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.PHYSICAL_RANGE,
                                       nullBar());
      assertEquals(1, conds.getSize());
      assertEquals(XCondition.NULL, cond(conds, 0).getOperation());
   }

   @Test
   void physicalRangeBlankAndTextBarsMergeIntoOneOf() {
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.PHYSICAL_RANGE,
                                       textBar("abc"), blankBar());
      assertEquals(1, conds.getSize(), conds.toString());
      Condition cond = cond(conds, 0);
      assertEquals(XCondition.ONE_OF, cond.getOperation());
      assertEquals(2, cond.getValueCount());
      assertTrue(Arrays.asList(cond.getValue(0), cond.getValue(1)).containsAll(
         List.of("abc", "")), cond.getValues().toString());
   }

   @Test
   void physicalRangeBlankAndNullBarsAreNotMerged() {
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.PHYSICAL_RANGE,
                                       blankBar(), nullBar());
      assertEquals(3, conds.getSize(), conds.toString());
      int nulls = 0;
      int empties = 0;

      for(int i = 0; i < conds.getSize(); i += 2) {
         Condition cond = cond(conds, i);

         if(cond.getOperation() == XCondition.NULL) {
            nulls++;
         }
         else if(cond.getOperation() == XCondition.EQUAL_TO && "".equals(cond.getValue(0))) {
            empties++;
         }
      }

      assertEquals(1, nulls, conds.toString());
      assertEquals(1, empties, conds.toString());
   }

   // ---- logical range ----

   @Test
   void logicalRangeIsStillBuilt() {
      // the range condition of a logical range selection does not go through createCondition;
      // it is not changed by bug #83089
      ConditionList conds = conditions(XSchema.STRING, false, VSSelection.LOGICAL_RANGE,
                                       textBar("abc"), textBar("abd"));
      assertNotNull(conds);
   }

   // ---- helpers ----

   private static Condition cond(ConditionList conds, int index) {
      return ((ConditionItem) conds.getConditionItem(index)).getCondition();
   }

   /** One point per value, all on the dimension VS. */
   private ConditionList conditions(String dtype, boolean cube, int range, VSFieldValue... values) {
      ColumnSelection columns = new ColumnSelection();
      AttributeRef attr = new AttributeRef(null, "VS");

      if(cube) {
         attr.setRefType(DataRef.CUBE_DIMENSION);
      }

      ColumnRef col = new ColumnRef(attr);
      col.setDataType(dtype);
      columns.addAttribute(col);

      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("VS");
      dim.setDataType(dtype);
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.addXField(dim);
      info.update(new Viewsheet(), columns, false, null, null, null);

      ChartVSAssemblyInfo ainfo = new ChartVSAssemblyInfo();
      ainfo.setVSChartInfo(info);

      VSSelection selection = new VSSelection();
      selection.setRange(range);

      for(VSFieldValue value : values) {
         VSPoint point = new VSPoint();
         point.addValue(value);
         selection.addPoint(point);
      }

      return ainfo.getConditionList(selection, columns);
   }
}
