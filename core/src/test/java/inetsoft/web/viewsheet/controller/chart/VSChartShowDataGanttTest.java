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
package inetsoft.web.viewsheet.controller.chart;

import inetsoft.graph.data.DataSet;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.Calendar;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/**
 * "Show Summary Data" on a collapsed Gantt shows the chart's task rows, not the summary rows
 * and columns the collapsed level appends for its summary bars.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartShowDataGanttTest {
   @Test
   void aCollapsedGanttShowsItsTaskRowsOnly() {
      DataSet expanded = VSChartShowDataService.getShownDataSet(chartData(2));
      DataSet collapsed = chartData(1);
      DataSet shown = VSChartShowDataService.getShownDataSet(collapsed);

      assertTrue(collapsed.getRowCount() > ROWS.length,
                 "premise: the collapsed chart's data has summary rows");
      assertEquals(ROWS.length, shown.getRowCount(), "no summary row");
      assertEquals(expanded.getColCount(), shown.getColCount(), "no summary column");

      for(int c = 0; c < shown.getColCount(); c++) {
         assertFalse(shown.getHeader(c).startsWith("__gantt_summary"), shown.getHeader(c));
      }
   }

   @Test
   void anExpandedGanttIsShownAsBefore() {
      DataSet data = chartData(2);

      assertSame(data, VSChartShowDataService.getShownDataSet(data));
   }

   // ---- harness -----------------------------------------------------------------------------

   private static final Object[][] ROWS = {
      { "Site 01", "A001", "TC1", day(9), day(19) },
      { "Site 01", "A001", "TC2", day(22), day(29) },
      { "Site 01", "A012", "TC1", day(14), day(23) },
      { "Site 02", "A024", "TC1", day(4), day(12) },
   };

   // the data of a Site > Area > TC Gantt drawn at a level, as the chart's pair holds it
   private static DataSet chartData(int level) {
      VSChartDimensionRef site = dim("Site");
      VSChartDimensionRef area = dim("Area");
      VSChartDimensionRef tc = dim("TC");
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(site);
      gantt.addYField(area);
      gantt.addYField(tc);
      gantt.setRTYFields(new ChartRef[] { site, area, tc });
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      VSDataRef[] refs = { site, area, tc, start, end };
      DefaultTableLens table = new DefaultTableLens(ROWS.length + 1, refs.length);

      for(int c = 0; c < refs.length; c++) {
         table.setObject(0, c, GraphUtil.getName(refs[c]));
      }

      for(int r = 0; r < ROWS.length; r++) {
         for(int c = 0; c < refs.length; c++) {
            table.setObject(r + 1, c, ROWS[r][c]);
         }
      }

      table.setHeaderRowCount(1);
      VSDataSet lens = new VSDataSet(table, refs);

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setGanttDeepestLevel(level);

      GraphGenerator gen = GraphGenerator.getGenerator(info, null, lens, new VariableTable(),
                                                       null, XSourceInfo.NONE,
                                                       new Dimension(880, 640));
      gen.createEGraph();
      return gen.getData();
   }

   private static Date day(int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, Calendar.JANUARY, day);
      return cal.getTime();
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }
}
