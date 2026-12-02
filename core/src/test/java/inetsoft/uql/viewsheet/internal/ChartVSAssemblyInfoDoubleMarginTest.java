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
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.CoreTool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83008. The brush / show details condition on a point with a fraction used a fixed
 * +-0.0001 margin, which selected the neighbouring values 2.4999 and 2.5001 of 2.5 when the
 * bounds are compared exactly (DB2 binds them as strings).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartVSAssemblyInfoDoubleMarginTest {
   @Test
   void neighboursOfDoublePointAreNotSelected() {
      ConditionList conds = conditions(XSchema.DOUBLE, VSSelection.NONE_RANGE, "2.5");
      Condition cond = ((ConditionItem) conds.getConditionItem(0)).getCondition();

      assertEquals(XCondition.BETWEEN, cond.getOperation());
      assertTrue(cond.evaluate(2.5));
      assertTrue(cond.evaluate(0.1 + 2.4));
      assertFalse(cond.evaluate(2.4999));
      assertFalse(cond.evaluate(2.5001));
      assertFalse(cond.evaluate(2.50005));
   }

   @Test
   void db2BindStringOfBoundsEqualsValue() {
      ConditionList conds = conditions(XSchema.DOUBLE, VSSelection.NONE_RANGE, "2.5");
      Condition cond = ((ConditionItem) conds.getConditionItem(0)).getCondition();

      // JDBCHandler binds a number on DB2 with setString(CoreTool.toString(val))
      assertEquals("2.5", CoreTool.toString(cond.getValue(0)));
      assertEquals("2.5", CoreTool.toString(cond.getValue(1)));
   }

   @Test
   void marginScalesWithMagnitude() {
      assertEquals(1E-9, ChartVSAssemblyInfo.doubleMargin(0.5), 1E-18);
      assertEquals(1E-9, ChartVSAssemblyInfo.doubleMargin(-1), 1E-18);
      assertEquals(1E-3, ChartVSAssemblyInfo.doubleMargin(-1E6), 1E-12);
   }

   @Test
   void logicalRangeMarginIsAppliedOnceNotPerPoint() {
      ConditionList conds = conditions(XSchema.DOUBLE, VSSelection.LOGICAL_RANGE,
                                       "1.5", "2.5", "3.5", "4.5", "5.5");
      Condition lo = ((ConditionItem) conds.getConditionItem(0)).getCondition();
      Condition hi = ((ConditionItem) conds.getConditionItem(2)).getCondition();

      assertEquals(1.5, ((Number) lo.getValue(0)).doubleValue(), 1E-8);
      assertEquals(5.5, ((Number) hi.getValue(0)).doubleValue(), 1E-8);
      assertTrue(((Number) lo.getValue(0)).doubleValue() < 1.5);
      assertTrue(((Number) hi.getValue(0)).doubleValue() > 5.5);
   }

   private ConditionList conditions(String dtype, int range, String... values) {
      ColumnSelection columns = new ColumnSelection();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "DEC"));
      col.setDataType(dtype);
      columns.addAttribute(col);

      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("DEC");
      dim.setDataType(dtype);
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.addXField(dim);
      info.update(new Viewsheet(), columns, false, null, null, null);

      ChartVSAssemblyInfo ainfo = new ChartVSAssemblyInfo();
      ainfo.setVSChartInfo(info);

      VSSelection selection = new VSSelection();
      selection.setRange(range);

      for(String value : values) {
         VSPoint point = new VSPoint();
         point.addValue(new VSFieldValue("DEC", value));
         selection.addPoint(point);
      }

      ConditionList conds = ainfo.getConditionList(selection, columns);
      assertNotNull(conds);
      return conds;
   }
}
