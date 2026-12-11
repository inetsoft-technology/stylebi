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

import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A Gantt task with two predecessors has one row per link. Selecting its bar must select the
 * task, not one of its link rows: the Predecessor, Link Type and Lag columns are left out of
 * the selection point (Task ID stays, it is part of the task).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartVSSelectionUtilGanttLinkTest {
   @Test
   void aGanttBarSelectsTheTaskNotItsLinkRow() {
      GanttVSChartInfo info = gantt(true);
      Set<String> fields = selectedFields(info);

      assertTrue(fields.contains("id"), fields.toString());
      assertTrue(fields.contains("name"), fields.toString());
      assertFalse(fields.contains("predecessor_id"), fields.toString());
      assertFalse(fields.contains("type"), fields.toString());
      assertFalse(fields.contains("lag"), fields.toString());
   }

   @Test
   void aGanttWithTheLinkFieldsUnboundIsUnchanged() {
      Set<String> fields = selectedFields(gantt(false));
      assertTrue(fields.containsAll(Set.of("id", "name", "predecessor_id", "type", "lag")),
                 fields.toString());
   }

   @Test
   void aNonGanttChartIsUnchanged() {
      VSChartInfo info = new DefaultVSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      info.setRTChartType(GraphTypes.CHART_BAR);
      Set<String> fields = selectedFields(info);
      assertTrue(fields.containsAll(Set.of("id", "name", "predecessor_id", "type", "lag")),
                 fields.toString());
   }

   // the fields of the selection point of the T04 bar drawn from its second link row
   private static Set<String> selectedFields(VSChartInfo info) {
      Object[][] data = {
         { "id", "name", START, END, "predecessor_id", "type", "lag" },
         { "T02", "Design", 17, 23, "T01", "FS", 0 },
         { "T04", "Backend", 24, 31, "T02", "FS", 0 },
         { "T04", "Backend", 24, 31, "T03", "FS", 0 },
      };
      DefaultTableLens table = new DefaultTableLens(data);
      table.setHeaderRowCount(1);
      VSDataRef[] refs = {
         dim("id"), dim("name"), START_REF, END_REF, dim("predecessor_id"), dim("type"),
         dim("lag")
      };
      VSDataSet lens = new VSDataSet(table, refs);

      VSSelection selection = ChartVSSelectionUtil.getVSSelection(
         START + "^INDEX:2", lens, null, lens, false, info, false, null, false, false, false);

      assertEquals(1, selection.getPointCount(), selection.toString());
      VSPoint point = selection.getPoint(0);
      Set<String> fields = new HashSet<>();

      for(int i = 0; i < point.getValueCount(); i++) {
         fields.add(point.getValue(i).getFieldName());
      }

      return fields;
   }

   private static GanttVSChartInfo gantt(boolean links) {
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      VSChartDimensionRef name = dim("name");
      gantt.addYField(name);
      gantt.setRTYFields(new ChartRef[] { name });
      gantt.setStartField(START_REF);
      gantt.setEndField(END_REF);
      gantt.setRTStartField(START_REF);
      gantt.setRTEndField(END_REF);

      if(links) {
         gantt.setRTTaskIdField(link("id"));
         gantt.setRTPredecessorField(link("predecessor_id"));
         gantt.setRTLinkTypeField(link("type"));
         gantt.setRTLagField(link("lag"));
      }

      return gantt;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartDimensionRef link(String name) {
      VSChartDimensionRef dim = dim(name);
      dim.setOrder(XConstants.SORT_NONE);
      return dim;
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }

   private static final VSChartAggregateRef START_REF = agg("start", "Min");
   private static final VSChartAggregateRef END_REF = agg("end", "Max");
   private static final String START = GraphUtil.getName(START_REF);
   private static final String END = GraphUtil.getName(END_REF);
}
