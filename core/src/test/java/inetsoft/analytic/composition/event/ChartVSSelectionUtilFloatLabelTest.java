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
import inetsoft.report.filter.SortFilter;
import inetsoft.report.filter.SortOrder;
import inetsoft.report.filter.SumFormula;
import inetsoft.report.filter.SummaryFilter;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83008. The selection of an axis label / legend (<code>col^VALUE:text^INDEX:row</code>) of
 * a REAL value (declared double, Float cells) was the text parsed as a double: 0.1 is not the
 * float 0.1f, so the brush, zoom and exclude of the label selected nothing, while the same value
 * selected as a plot point did. The label of a float cell is now the float, as for the plot point;
 * the other cell types are not changed.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartVSSelectionUtilFloatLabelTest {
   private static final float[] FLOATS = { 0.1f, 2.3f, 19.99f, 2.5f, 2.4999f, 2.5001f, 0.10001f,
                                           19.9901f, 1.0000001f, -0.1f, 176366.72f };

   @Test
   void labelOfFloatCellSelectsTheFloat() {
      for(int i = 0; i < FLOATS.length; i++) {
         float f = FLOATS[i];
         Object[] column = new Object[FLOATS.length];

         for(int k = 0; k < column.length; k++) {
            column[k] = FLOATS[k];
         }

         ConditionList conds = labelConditions(column, XSchema.DOUBLE,
                                               "NUM^VALUE:" + inetsoft.util.Tool.getDataString(f)
                                                  + "^INDEX:" + i);
         Condition cond = conds.getConditionItem(0).getCondition();
         assertTrue(cond.evaluate(f), "" + f);
         assertEquals((double) f, ((Number) cond.getValue(0)).doubleValue(), "" + f);
         assertFalse(cond.evaluate(Math.nextUp(f)), "up " + f);
         assertFalse(cond.evaluate(Math.nextDown(f)), "down " + f);
         assertFalse(cond.evaluate(Math.nextUp(Math.nextUp(f))), "up2 " + f);
         assertFalse(cond.evaluate(Math.nextDown(Math.nextDown(f))), "down2 " + f);

         // the same as the plot point of the value
         Condition point = pointCondition(f);
         assertEquals(point.getValue(0), cond.getValue(0), "" + f);
         assertEquals(point.getValue(1), cond.getValue(1), "" + f);
      }
   }

   @Test
   void labelOfFloatCellDoesNotSelectDecimalNeighbours() {
      Object[] column = { 0.1f, 2.5f };
      Condition cond = labelConditions(column, XSchema.DOUBLE, "NUM^VALUE:2.5^INDEX:1")
         .getConditionItem(0).getCondition();
      assertTrue(cond.evaluate(2.5f));
      assertFalse(cond.evaluate(2.4999));
      assertFalse(cond.evaluate(2.5001));
      assertFalse(cond.evaluate(new BigDecimal("2.5000001")));
   }

   @Test
   void labelWithoutRowIndexAndWhole() {
      // the label of a legend has no row, the text finds the float
      Object[] column = { 0.1f, 2.0f, 3.5f };
      ConditionList conds = labelConditions(column, XSchema.DOUBLE, "NUM^VALUE:0.1");
      assertTrue(conds.getConditionItem(0).getCondition().evaluate(0.1f));
      conds = labelConditions(column, XSchema.DOUBLE, "NUM^VALUE:2");
      assertTrue(conds.getConditionItem(0).getCondition().evaluate(2.0f));
      assertFalse(conds.getConditionItem(0).getCondition().evaluate(2.5f));
   }

   @Test
   void labelOfFloatCellWithNullAndBlankRows() {
      Object[] column = { null, 0.1f, null };
      ConditionList conds = labelConditions(column, XSchema.DOUBLE, "NUM^VALUE:0.1^INDEX:1");
      assertTrue(conds.getConditionItem(0).getCondition().evaluate(0.1f));
   }

   @Test
   void labelOfOtherCellTypesIsNotChanged() {
      // the double of a double cell, and of a decimal cell of up to 17 digits
      for(Object value : new Object[] { 0.1, 2.3, 19.99, new BigDecimal("2.3"),
                                        new BigDecimal("0.1") })
      {
         String text = inetsoft.util.Tool.getDataString(value);
         Object[] column = { value, 7.5 };
         VSFieldValue pair = labelPair(column, "NUM^VALUE:" + text + "^INDEX:0");
         assertFalse(pair.isFloatData(), text);

         ConditionList conds = conditions(pair, XSchema.DOUBLE);
         Condition cond = conds.getConditionItem(0).getCondition();
         assertEquals(Double.parseDouble(text), ((Number) cond.getValue(0)).doubleValue(), text);
         assertEquals(Double.parseDouble(text), ((Number) cond.getValue(1)).doubleValue(), text);
         assertTrue(cond.evaluate(Double.parseDouble(text)), text);
         // a double text is not the float
         assertFalse(cond.evaluate((double) Float.parseFloat(text)) &&
                     Float.parseFloat(text) != Double.parseDouble(text), text);
      }

      // the item stays the double 0.1 of a double column, which a double cell matches. Bug
      // #83898: a Float cell holding the text of that double (a REAL column typed Double, read in
      // memory) now matches as well, but the widened float of a double cell still does not.
      Object[] doubles = { 0.1, 2.3 };
      Condition cond = labelConditions(doubles, XSchema.DOUBLE, "NUM^VALUE:0.1^INDEX:0")
         .getConditionItem(0).getCondition();
      assertTrue(cond.evaluate(0.1));
      assertTrue(cond.evaluate(0.1f));
      assertFalse(cond.evaluate((double) 0.1f));
   }

   @Test
   void labelOfLongDecimalIsTheExactDecimal() {
      BigDecimal exact = new BigDecimal("0.12345678901234567891");
      Object[] column = { exact, new BigDecimal("1.23456789012345678") };
      ConditionList conds = labelConditions(column, XSchema.DOUBLE,
                                            "NUM^VALUE:" + exact + "^INDEX:0");
      Condition cond = conds.getConditionItem(0).getCondition();
      assertEquals(XCondition.EQUAL_TO, cond.getOperation());
      assertEquals(exact, cond.getValue(0));
      assertTrue(cond.evaluate(exact));
      assertFalse(cond.evaluate(new BigDecimal("0.12345678901234567890")));
   }

   @Test
   void labelOfStringAndBlankColumnsIsNotMarkedFloat() {
      Object[] column = { "abc", "0.1" };
      VSFieldValue pair = labelPair(column, "NUM^VALUE:0.1^INDEX:1", XSchema.STRING);
      assertFalse(pair.isFloatData());
      pair = labelPair(column, "NUM^VALUE:abc^INDEX:0", XSchema.STRING);
      assertFalse(pair.isFloatData());
      pair = labelPair(new Object[] { 1, 2 }, "NUM^VALUE:1^INDEX:0", XSchema.INTEGER);
      assertFalse(pair.isFloatData());
   }

   @Test
   void othersGroupOfFloatValuesIsMarkedFloat() {
      Object[][] rows = new Object[1 + 2 * FLOATS.length][];
      rows[0] = new Object[] { "NUM", "Amount" };

      for(int pass = 0; pass < 2; pass++) {
         for(int i = 0; i < FLOATS.length; i++) {
            rows[1 + pass * FLOATS.length + i] = new Object[] { FLOATS[i], (i + 1) * 10 + pass };
         }
      }

      SummaryFilter summary = new SummaryFilter(
         new SortFilter(new DefaultTableLens(rows), new int[] { 0 }, new boolean[] { true }),
         new int[] { 0 }, new int[] { 1 }, new SumFormula(), null);
      summary.setGroupOrder(0, new SortOrder(XConstants.SORT_ASC));
      summary.setTopN(0, 0, 3, false, false, true);

      VSDimensionRef ref = new VSDimensionRef();
      ref.setDataRef(new AttributeRef("NUM"));
      ref.setDataType(XSchema.DOUBLE);
      ref.setOrder(XConstants.SORT_ASC);
      ref.setRankingOptionValue(XCondition.TOP_N + "");
      ref.setRankingNValue("3");
      ref.setGroupOthersValue("true");

      VSDataSet data = new VSDataSet(summary, new VSDataRef[] { ref });
      int others = -1;

      for(int i = 0; i < data.getRowCount(); i++) {
         if("Others".equals(data.getData("NUM", i))) {
            others = i;
         }
      }

      assertTrue(others >= 0);
      VSFieldValue[] pairs = data.getFieldValues("NUM", "Others", true, false, others);
      assertEquals(FLOATS.length - 3, pairs.length);

      for(VSFieldValue pair : pairs) {
         assertTrue(pair.isFloatData(), pair.getFieldValue().getValue());
      }
   }

   private Condition pointCondition(float f) {
      VSFieldValue pair = new VSFieldValue("NUM", Float.valueOf(f), true);
      return conditions(pair, XSchema.DOUBLE).getConditionItem(0).getCondition();
   }

   private ConditionList labelConditions(Object[] column, String dtype, String selected) {
      return conditions(labelPair(column, selected, dtype), dtype);
   }

   private VSFieldValue labelPair(Object[] column, String selected) {
      return labelPair(column, selected, XSchema.DOUBLE);
   }

   private VSFieldValue labelPair(Object[] column, String selected, String dtype) {
      VSDataSet lens = dataSet(column, dtype);
      VSSelection selection = ChartVSSelectionUtil.getVSSelection(
         selected, lens, null, lens, false, info(dtype), false, null, false, false, false);
      assertNotNull(selection);
      assertFalse(selection.isEmpty());
      return selection.getPoint(0).getValue(0);
   }

   private ConditionList conditions(VSFieldValue pair, String dtype) {
      VSSelection selection = new VSSelection();
      VSPoint point = new VSPoint();
      point.addValue(pair);
      selection.addPoint(point);

      ChartVSAssemblyInfo ainfo = new ChartVSAssemblyInfo();
      ainfo.setVSChartInfo(info(dtype));
      ConditionList conds = ainfo.getConditionList(selection, columns(dtype));
      assertNotNull(conds);
      return conds;
   }

   private ColumnSelection columns(String dtype) {
      ColumnSelection columns = new ColumnSelection();
      ColumnRef col = new ColumnRef(new AttributeRef(null, "NUM"));
      col.setDataType(dtype);
      columns.addAttribute(col);
      return columns;
   }

   private VSChartInfo info(String dtype) {
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("NUM");
      dim.setDataType(dtype);
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.addXField(dim);
      info.update(new Viewsheet(), columns(dtype), false, null, null, null);
      return info;
   }

   private VSDataSet dataSet(Object[] column, String dtype) {
      Object[][] data = new Object[column.length + 1][];
      data[0] = new Object[] { "NUM" };

      for(int i = 0; i < column.length; i++) {
         data[i + 1] = new Object[] { column[i] };
      }

      DefaultTableLens table = new DefaultTableLens(data);
      table.setHeaderRowCount(1);
      VSChartInfo info = info(dtype);
      return new VSDataSet(table, new VSDataRef[] { info.getXFields()[0] });
   }
}
