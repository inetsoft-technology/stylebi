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
package inetsoft.analytic.composition.event;

import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83089. The selection of an axis label (<code>col^VALUE:text^INDEX:row</code>) of the
 * blank label sent '' as the text and of the NULL label the text {@link Tool#FAKE_NULL}; both were
 * turned into null, so the '' label selected the NULL rows. Only the NULL label is null.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartVSSelectionUtilBlankLabelTest {
   @Test
   void blankLabelSelectsTheEmptyValue() {
      ConditionList conds = labelConditions("VS^VALUE:^INDEX:2");
      assertEquals(1, conds.getSize(), conds.toString());
      Condition cond = ((ConditionItem) conds.getConditionItem(0)).getCondition();
      assertEquals(XCondition.EQUAL_TO, cond.getOperation());
      assertEquals("", cond.getValue(0));
   }

   @Test
   void nullLabelSelectsNull() {
      ConditionList conds = labelConditions("VS^VALUE:" + Tool.FAKE_NULL + "^INDEX:3");
      assertEquals(1, conds.getSize(), conds.toString());
      assertEquals(XCondition.NULL,
                   ((ConditionItem) conds.getConditionItem(0)).getCondition().getOperation());
   }

   @Test
   void textLabelSelectsTheText() {
      ConditionList conds = labelConditions("VS^VALUE:abc^INDEX:0");
      Condition cond = ((ConditionItem) conds.getConditionItem(0)).getCondition();
      assertEquals(XCondition.EQUAL_TO, cond.getOperation());
      assertEquals("abc", cond.getValue(0));
   }

   private ConditionList labelConditions(String selected) {
      Object[][] data = { { "VS" }, { "abc" }, { "xyz" }, { "" }, { null } };
      DefaultTableLens table = new DefaultTableLens(data);
      table.setHeaderRowCount(1);

      ColumnSelection columns = new ColumnSelection();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "VS"));
      col.setDataType(XSchema.STRING);
      columns.addAttribute(col);

      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("VS");
      dim.setDataType(XSchema.STRING);
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.addXField(dim);
      info.update(new Viewsheet(), columns, false, null, null, null);

      VSDataSet lens = new VSDataSet(table, new VSDataRef[] { dim });
      VSSelection selection = ChartVSSelectionUtil.getVSSelection(
         selected, lens, null, lens, false, info, false, null, false, false, false);
      assertNotNull(selection);
      assertFalse(selection.isEmpty());

      inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo ainfo =
         new inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo();
      ainfo.setVSChartInfo(info);
      return ainfo.getConditionList(selection, columns);
   }
}
