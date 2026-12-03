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

import inetsoft.report.filter.ConditionGroup;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82547 with bug #83089. "is null" matches only null, and a chart shows the '' value and the
 * null value of a string dimension as two points, so the brush / show details condition of each
 * point selects only its own rows in memory: the '' point is "= ''", the null point "is null".
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartVSAssemblyInfoBlankConditionTest {
   @ParameterizedTest
   @ValueSource(ints = { VSSelection.NONE_RANGE, VSSelection.PHYSICAL_RANGE })
   void emptyPointMatchesOnlyEmpty(int range) {
      ConditionList conds = brush(XSchema.STRING, range, "");

      assertTrue(matches(conds, ""), conds.toString());
      assertFalse(matches(conds, null), conds.toString());
      assertFalse(matches(conds, "abc"), conds.toString());
      assertFalse(matches(conds, "null"), conds.toString());
   }

   @ParameterizedTest
   @ValueSource(ints = { VSSelection.NONE_RANGE, VSSelection.PHYSICAL_RANGE })
   void nullPointMatchesOnlyNull(int range) {
      ConditionList conds = brush(XSchema.STRING, range, (String) null);

      assertEquals(1, conds.getSize(), conds.toString());
      assertEquals(XCondition.NULL, conds.getXCondition(0).getOperation());
      assertTrue(matches(conds, null), conds.toString());
      assertFalse(matches(conds, ""), conds.toString());
      assertFalse(matches(conds, "null"), conds.toString());
   }

   @ParameterizedTest
   @ValueSource(ints = { VSSelection.NONE_RANGE, VSSelection.PHYSICAL_RANGE })
   void emptyAndValuePoints(int range) {
      ConditionList conds = brush(XSchema.STRING, range, "", "abc");

      assertTrue(matches(conds, ""), conds.toString());
      assertFalse(matches(conds, null), conds.toString());
      assertTrue(matches(conds, "abc"), conds.toString());
      assertFalse(matches(conds, "abd"), conds.toString());
   }

   @ParameterizedTest
   @ValueSource(ints = { VSSelection.NONE_RANGE, VSSelection.PHYSICAL_RANGE })
   void nullAndValuePoints(int range) {
      ConditionList conds = brush(XSchema.STRING, range, null, "abc");

      assertFalse(matches(conds, ""), conds.toString());
      assertTrue(matches(conds, null), conds.toString());
      assertTrue(matches(conds, "abc"), conds.toString());
   }

   @Test
   void blankPointOfANumberIsNull() {
      ConditionList conds = brush(XSchema.INTEGER, VSSelection.PHYSICAL_RANGE, "");

      assertEquals(1, conds.getSize(), conds.toString());
      assertEquals(XCondition.NULL, conds.getXCondition(0).getOperation());
      assertTrue(matches(conds, null));
      assertFalse(matches(conds, 0));
   }

   private static boolean matches(ConditionList conds, Object value) {
      return new ConditionGroup(conds, name -> 0).evaluate(new Object[] { value });
   }

   private static ConditionList brush(String dtype, int range, String... values) {
      ColumnSelection columns = new ColumnSelection();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "V"));
      col.setDataType(dtype);
      columns.addAttribute(col);

      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("V");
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
         // as VSDataSet builds the value of a point from the cell
         point.addValue(new VSFieldValue("V", value, true));
         selection.addPoint(point);
      }

      ConditionList conds = ainfo.getConditionList(selection, columns);
      assertNotNull(conds);
      return conds;
   }
}
