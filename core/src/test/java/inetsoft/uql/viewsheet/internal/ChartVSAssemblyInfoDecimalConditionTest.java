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
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83007. The brush / show details condition on a whole-number point of a decimal dimension
 * must carry a number, not the string "0", which PostgreSQL does not compare with a numeric.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartVSAssemblyInfoDecimalConditionTest {
   @ParameterizedTest
   @ValueSource(strings = {"0", "1", "100", "-3"})
   void wholeNumberOfDecimalDimensionIsNumeric(String value) {
      Object val = conditionValue(XSchema.DECIMAL, value);

      assertTrue(val instanceof Number, "value is " + val.getClass());
      assertEquals(0, new BigDecimal(value).compareTo(new BigDecimal(val.toString())));
   }

   @Test
   void doubleDimensionIsStillNumeric() {
      assertTrue(conditionValue(XSchema.DOUBLE, "0") instanceof Number);
   }

   // Bug #83757: 2^53 + 1 of a double dimension is selected exactly, not as 2^53
   @Test
   void wholeNumberAboveTwoPow53OfDoubleDimensionIsExact() {
      Object val = conditionValue(XSchema.DOUBLE, "9007199254740993");

      assertEquals(new BigDecimal("9007199254740993"), val);
   }

   // Bug #83757 feedback: the 2^53 bar itself must not match the rows of 2^53 + 1
   @ParameterizedTest
   @ValueSource(strings = {"9007199254740992", "-9007199254740992"})
   void twoPow53OfDoubleDimensionIsExact(String value) {
      assertEquals(new BigDecimal(value), conditionValue(XSchema.DOUBLE, value));
   }

   @Test
   void belowTwoPow53StaysDouble() {
      assertTrue(conditionValue(XSchema.DOUBLE, "9007199254740991") instanceof Double);
   }

   @Test
   void doubleCellTextWithExponentStaysDouble() {
      assertTrue(conditionValue(XSchema.DOUBLE, "9.007199254740994E15") instanceof Double);
   }

   private Object conditionValue(String dtype, String value) {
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

      VSPoint point = new VSPoint();
      point.addValue(new VSFieldValue("DEC", value));
      VSSelection selection = new VSSelection();
      selection.addPoint(point);

      ConditionList conds = ainfo.getConditionList(selection, columns);
      assertNotNull(conds);
      Condition cond = ((ConditionItem) conds.getConditionItem(0)).getCondition();
      return cond.getValue(0);
   }
}
