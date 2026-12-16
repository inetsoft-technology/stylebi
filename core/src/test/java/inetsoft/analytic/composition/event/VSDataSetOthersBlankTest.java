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
import inetsoft.report.filter.*;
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

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83745. The "Others" group of a chart expanded to one field value per member, built without
 * the strict-null flag, so the member '' became IS NULL (as the NULL member) and the rows of ''
 * were dropped from the flyover, Show Details and the other selections of the Others segment.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSDataSetOthersBlankTest {
   @Test
   void othersKeepsEmptyAndNullAsSeparatePairs() {
      VSFieldValue[] pairs = othersPairs(XSchema.STRING, "abc", "abc", "def", "", null, "xyz");
      Map<String, VSFieldValue> byText = byText(pairs);

      assertEquals(3, pairs.length, Arrays.toString(pairs));
      assertNotNull(byText.get(""));
      assertFalse(byText.get("").isNullValueIsObjectNull());
      assertNotNull(byText.get("null"));
      assertTrue(byText.get("null").isNullValueIsObjectNull());
      assertNotNull(byText.get("xyz"));
   }

   @Test
   void othersEmptyMemberSelectsEmptyNotNull() {
      ConditionList conds = conditions(XSchema.STRING, "", "abc", "abc", "def", "", null, "xyz");

      assertTrue(matches(conds, ""), conds.toString());
      assertFalse(matches(conds, null), conds.toString());
      assertFalse(matches(conds, "abc"), conds.toString());
   }

   @Test
   void othersNullMemberSelectsNullNotEmpty() {
      ConditionList conds = conditions(XSchema.STRING, "null", "abc", "abc", "def", "", null,
                                       "xyz");

      assertTrue(matches(conds, null), conds.toString());
      assertFalse(matches(conds, ""), conds.toString());
   }

   @Test
   void othersEmptyMemberWithoutNullMember() {
      // '' and a real value, no NULL member: the points merge into one condition
      ConditionList conds = conditions(XSchema.STRING, "", "abc", "abc", "def", "", "xyz");
      assertTrue(matches(conds, ""), conds.toString());
      assertFalse(matches(conds, null), conds.toString());

      conds = conditions(XSchema.STRING, "xyz", "abc", "abc", "def", "", "xyz");
      assertTrue(matches(conds, "xyz"), conds.toString());
      assertFalse(matches(conds, ""), conds.toString());
   }

   @Test
   void numberNullMemberStaysNull() {
      ConditionList conds = conditions(XSchema.INTEGER, "null", 10, 10, 5, null, 7);

      assertEquals(XCondition.NULL, conds.getXCondition(0).getOperation(), conds.toString());
      assertTrue(matches(conds, null), conds.toString());
      assertFalse(matches(conds, 0), conds.toString());
   }

   private VSFieldValue[] othersPairs(String dtype, Object... values) {
      VSDataSet data = othersData(dtype, values);
      return data.getFieldValues("V", "Others", true, false, othersRow(data));
   }

   private VSDataSet othersData(String dtype, Object... values) {
      // values[0] is the first top value (30), values[1] is repeated top value (adds 30 more),
      // values[2] is the second top value (20), the rest are others (1 each)
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "V", "Amount" });

      for(int i = 0; i < values.length; i++) {
         int amount = i < 2 ? 30 : i == 2 ? 20 : 1;
         rows.add(new Object[] { values[i], amount });
      }

      SummaryFilter summary = new SummaryFilter(
         new SortFilter(new DefaultTableLens(rows.toArray(new Object[0][])), new int[] { 0 },
                        new boolean[] { true }),
         new int[] { 0 }, new int[] { 1 }, new SumFormula(), null);
      summary.setGroupOrder(0, new SortOrder(XConstants.SORT_ASC));
      summary.setTopN(0, 0, 2, false, false, true);

      VSDimensionRef ref = new VSDimensionRef();
      ref.setDataRef(new AttributeRef("V"));
      ref.setDataType(dtype);
      ref.setOrder(XConstants.SORT_ASC);
      ref.setRankingOptionValue(XCondition.TOP_N + "");
      ref.setRankingNValue("2");
      ref.setGroupOthersValue("true");

      return new VSDataSet(summary, new VSDataRef[] { ref });
   }

   private int othersRow(VSDataSet data) {
      for(int i = 0; i < data.getRowCount(); i++) {
         if("Others".equals(data.getData("V", i))) {
            return i;
         }
      }

      fail("no Others row");
      return -1;
   }

   private Map<String, VSFieldValue> byText(VSFieldValue[] pairs) {
      Map<String, VSFieldValue> map = new HashMap<>();

      for(VSFieldValue pair : pairs) {
         map.put(pair.getFieldValue().getValue(), pair);
      }

      return map;
   }

   /** The condition of the Others member whose pair text is <code>text</code>. */
   private ConditionList conditions(String dtype, String text, Object... values) {
      VSDataSet data = othersData(dtype, values);
      VSFieldValue pair = byText(data.getFieldValues("V", "Others", true, false, othersRow(data)))
         .get(text);
      assertNotNull(pair, text);

      VSSelection selection = new VSSelection();
      VSPoint point = new VSPoint();
      point.addValue(pair);
      selection.addPoint(point);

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
      ConditionList conds = ainfo.getConditionList(selection, columns);
      assertNotNull(conds);
      return conds;
   }

   private static boolean matches(ConditionList conds, Object value) {
      return new ConditionGroup(conds, name -> 0).evaluate(new Object[] { value });
   }
}
