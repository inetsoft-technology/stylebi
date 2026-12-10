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
package inetsoft.report.composition.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.report.composition.region.ChartArea;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XConstants;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.lang.reflect.Field;
import java.util.Calendar;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The axis controls of a Gantt's Y fields: what each field's drill control offers at a level,
 * where a control leads, and which charts have the controls.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttSummaryLevelsTest {
   // ---- the state table, 3 Y fields ---------------------------------------------------------

   @Test
   void axisOpsAtTheDeepestLevel() {
      assertEquals("-", GanttSummaryLevels.axisOp(0, 2, 3));
      assertEquals("-", GanttSummaryLevels.axisOp(1, 2, 3));
      assertEquals("", GanttSummaryLevels.axisOp(2, 2, 3));
   }

   @Test
   void axisOpsAtTheMiddleLevel() {
      assertEquals("-", GanttSummaryLevels.axisOp(0, 1, 3));
      assertEquals("+", GanttSummaryLevels.axisOp(1, 1, 3));
   }

   @Test
   void axisOpsAtTheTopLevel() {
      assertEquals("+", GanttSummaryLevels.axisOp(0, 0, 3));
   }

   @Test
   void aLevelOfTwoFieldsOffersOnlyTheControlOfItsDeepestField() {
      assertEquals("-", GanttSummaryLevels.axisOp(0, 1, 2));
      assertEquals("", GanttSummaryLevels.axisOp(1, 1, 2));
      assertEquals("+", GanttSummaryLevels.axisOp(0, 0, 2));
   }

   // ---- where a control leads ---------------------------------------------------------------

   @Test
   void drillUpOnAnOuterFieldCollapsesToIt() {
      assertEquals(0, GanttSummaryLevels.nextLevel(2, 0, true, 3));
      assertEquals(1, GanttSummaryLevels.nextLevel(2, 1, true, 3));
      assertEquals(0, GanttSummaryLevels.nextLevel(1, 0, true, 3));
   }

   @Test
   void drillDownOnTheDeepestFieldExpandsOneLevel() {
      assertEquals(1, GanttSummaryLevels.nextLevel(0, 0, false, 3));
      assertEquals(2, GanttSummaryLevels.nextLevel(1, 1, false, 3));
   }

   @Test
   void aControlThatIsNotEnabledLeavesTheLevel() {
      // no drill up on the deepest field, nor on one past it
      assertEquals(2, GanttSummaryLevels.nextLevel(2, 2, true, 3));
      assertEquals(1, GanttSummaryLevels.nextLevel(1, 1, true, 3));
      assertEquals(0, GanttSummaryLevels.nextLevel(0, 0, true, 3));
      assertEquals(0, GanttSummaryLevels.nextLevel(0, 1, true, 3));
      // no drill down on the last field, on an outer field, or on a hidden one
      assertEquals(2, GanttSummaryLevels.nextLevel(2, 2, false, 3));
      assertEquals(2, GanttSummaryLevels.nextLevel(2, 0, false, 3));
      assertEquals(2, GanttSummaryLevels.nextLevel(2, 1, false, 3));
      assertEquals(0, GanttSummaryLevels.nextLevel(0, 1, false, 3));
      assertEquals(0, GanttSummaryLevels.nextLevel(0, 2, false, 3));
   }

   // ---- which charts have the controls ------------------------------------------------------

   @Test
   void oneYDimCannotCollapse() {
      assertFalse(GanttSummaryLevels.collapseAllowed(info(plain("TC")), true));
   }

   @Test
   void threePlainDimsCanCollapse() {
      assertTrue(GanttSummaryLevels.collapseAllowed(
         info(plain("Site"), plain("Area"), plain("TC")), true));
   }

   @Test
   void aClassicChartCannotCollapse() {
      assertFalse(GanttSummaryLevels.collapseAllowed(
         info(plain("Site"), plain("Area"), plain("TC")), false));
   }

   @Test
   void aDateYFieldWithADateLevelDrillTurnsCollapseOff() {
      assertFalse(GanttSummaryLevels.collapseAllowed(
         info(plain("Site"), plain("Area"), date("Due")), true));
   }

   // ---- the axis of a chart -----------------------------------------------------------------

   @Test
   void axisAreaReportsOpsForAGanttYAxis() throws Exception {
      // Site > Area > TC: the outermost field leads the axis
      assertArrayEquals(new String[] { "Site", "Area" },
                        chartArea(1, true, false, null).getLeftYAxisArea().getAxisField());
      assertArrayEquals(new String[] { "-", "+" },
                        chartArea(1, true, false, null).getLeftYAxisArea().getAxisOps());
   }

   @Test
   void axisAreaReportsOpsOfTheTopLevel() throws Exception {
      assertArrayEquals(new String[] { "+" },
                        chartArea(0, true, false, null).getLeftYAxisArea().getAxisOps());
   }

   @Test
   void axisAreaReportsOpsOfTheFullyExpandedChart() throws Exception {
      assertArrayEquals(new String[] { "-", "-", "" },
                        chartArea(2, true, false, null).getLeftYAxisArea().getAxisOps());
   }

   @Test
   void aClassicGanttAxisHasNoLevelControls() throws Exception {
      assertArrayEquals(new String[] { "", "", "" },
                        chartArea(2, false, false, null).getLeftYAxisArea().getAxisOps());
   }

   @Test
   void aBrushedGanttAxisHasNoLevelControls() throws Exception {
      // a brushed chart draws fully expanded, so the controls would do nothing
      assertArrayEquals(new String[] { "", "", "" },
                        chartArea(1, true, true, null).getLeftYAxisArea().getAxisOps());
   }

   @Test
   void aHiddenLabelDoesNotShiftTheOps() throws Exception {
      // Area's labels are hidden at level 1: Site still collapses, the axis has one field
      ChartArea area = chartArea(1, true, false, "Area");

      assertArrayEquals(new String[] { "Site" }, area.getLeftYAxisArea().getAxisField());
      assertArrayEquals(new String[] { "-" }, area.getLeftYAxisArea().getAxisOps());
   }

   // ---- harness -----------------------------------------------------------------------------

   private static VSChartDimensionRef plain(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartDimensionRef date(String name) {
      VSChartDimensionRef dim = plain(name);
      dim.setDataType(XSchema.DATE);
      dim.setDateLevelValue(String.valueOf(XConstants.MONTH_DATE_GROUP));
      return dim;
   }

   private static GanttVSChartInfo info(VSChartDimensionRef... ydims) {
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);

      for(VSChartDimensionRef y : ydims) {
         gantt.addYField(y);
      }

      gantt.setRTYFields(ydims);
      return gantt;
   }

   private static VSChartAggregateRef agg(String name, String formula) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue(formula);
      return agg;
   }

   private static Date day(int month, int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, month, day);
      return cal.getTime();
   }

   // the chart area of a Site > Area > TC Gantt collapsed to a level, as the viewer builds it, with
   // the chart's drill on
   private static ChartArea chartArea(int level, boolean modern, boolean brushed,
                                      String hiddenLabel)
      throws Exception
   {
      VSChartAggregateRef start = agg("Start", "Min");
      VSChartAggregateRef end = agg("End", "Max");
      GanttVSChartInfo gantt = info(plain("Site"), plain("Area"), plain("TC"));
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);

      Object[][] rows = {
         { "Site", "Area", "TC", GraphUtil.getName(start), GraphUtil.getName(end) },
         { "Site 01", "A001", "TC1", day(0, 9), day(0, 19) },
         { "Site 01", "A001", "TC2", day(0, 22), day(0, 29) },
         { "Site 01", "A012", "TC1", day(0, 14), day(0, 23) },
         { "Site 02", "A024", "TC1", day(0, 4), day(0, 12) },
      };
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());

      if(modern) {
         info.setVizMark(VizMark.MODERN_LIGHT);
      }

      info.setGanttDeepestLevel(level);

      Dimension size = new Dimension(880, 640);
      DataSet adata = brushed ? new DefaultDataSet(rows) : null;
      GraphGenerator gen = GraphGenerator.getGenerator(info, adata, new DefaultDataSet(rows),
                                                       new VariableTable(), null,
                                                       XSourceInfo.NONE, size);
      EGraph egraph = gen.createEGraph();

      if(hiddenLabel != null) {
         egraph.getScale(hiddenLabel).getAxisSpec().setLabelVisible(false);
      }

      DataSet data = gen.getData();
      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(data, 0, 0, size.width, size.height);
      VGraphPair pair = new VGraphPair();
      set(pair, "egraph", egraph);
      set(pair, "data", data);
      set(pair, "vgraph", vgraph);
      set(pair, "cinfo", gantt);
      set(pair, "width", size.width);
      set(pair, "ewidth", size.width);
      set(pair, "height", size.height);
      set(pair, "eheight", size.height);
      set(pair, "modern", modern);
      set(pair, "ganttLevel", gen.getGanttLevel());
      return new ChartArea(pair, null, gantt, null, true, true, "Chart1");
   }

   private static void set(Object obj, String name, Object value) throws Exception {
      Field field = VGraphPair.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(obj, value);
   }
}
