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
import inetsoft.graph.data.DataSetFilter;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.graph.EGraph;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * "Show Summary Data" on a Gantt with dependency fields lists one row per bar: the data is
 * joined to its links (a row per link), and the Predecessor cell holds the task's links.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartShowDataGanttLinkTest {
   @Test
   void summaryDataHasOneRowPerBar() {
      DataSet shown = VSChartShowDataService.getShownDataSet(data(), gantt(true, true, true, true), null);

      assertEquals(11, shown.getRowCount());
      assertEquals(7, shown.getColCount());

      for(int i = 0; i < 11; i++) {
         assertEquals(String.format("T%02d", i + 1), shown.getData("id", i));
      }
   }

   @Test
   void thePredecessorCellIsThePackedList() {
      DataSet shown = VSChartShowDataService.getShownDataSet(data(), gantt(true, true, true, true), null);

      assertEquals("T02,T03", shown.getData("predecessor_id", row(shown, "T04")));
      assertEquals("T04SS+2,T07FF", shown.getData("predecessor_id", row(shown, "T08")));
      assertEquals("T06FS-1", shown.getData("predecessor_id", row(shown, "T09")));
      assertEquals("T11SF", shown.getData("predecessor_id", row(shown, "T10")));
      assertEquals("T07,T08,T09", shown.getData("predecessor_id", row(shown, "T11")));
      assertEquals("", shown.getData("predecessor_id", row(shown, "T01")));
      // the other cells are the task's
      assertEquals("Task 4", shown.getData("name", row(shown, "T04")));
      assertEquals(4, shown.getData("start", row(shown, "T04")));
   }

   @Test
   void linkTypeAndLagCellsAreEmpty() {
      DataSet shown = VSChartShowDataService.getShownDataSet(data(), gantt(true, true, true, true), null);

      for(int i = 0; i < shown.getRowCount(); i++) {
         assertNull(shown.getData("type", i), "type row " + i);
         assertNull(shown.getData("lag", i), "lag row " + i);
      }
   }

   @Test
   void detailDataIsUnchanged() {
      // Show Detail Data reads the chart's own rows: this service never wraps without the
      // chart's link fields
      DataSet data = data();
      DataSet shown = VSChartShowDataService.getShownDataSet(data);

      assertSame(data, shown);
      assertEquals(16, shown.getRowCount());
      assertEquals("T01", shown.getData("predecessor_id", 2));
      assertEquals("FS", shown.getData("type", 2));
      assertEquals(0, shown.getData("lag", 2));
   }

   @Test
   void unboundLinkFieldsLeaveTheDataAlone() {
      DataSet data = data();

      assertSame(data, VSChartShowDataService.getShownDataSet(data, gantt(false, false, false, false), null));
      // the Predecessor without the Task ID, and the Task ID without the Predecessor
      assertSame(data, VSChartShowDataService.getShownDataSet(data, gantt(false, true, true, true), null));
      assertSame(data, VSChartShowDataService.getShownDataSet(data, gantt(true, false, true, true), null));
      // a plain Gantt-less chart
      assertSame(data, VSChartShowDataService.getShownDataSet(data, null, null));
   }

   @Test
   void aMilestoneColoredByItsOwnFieldIsStillOneRow() {
      // one bar with two milestones, colored by a status that differs between them
      Object[][] rows = {
         { "id", "name", "start", "end", "due", "status", "predecessor_id" },
         { "A", "Alpha", day(2), day(20), day(5), "Done", null },
         { "A", "Alpha", day(2), day(20), day(15), "Late", null },
         { "B", "Beta", day(3), day(9), null, "None", "A" },
      };
      VSChartAggregateRef start = agg("start");
      VSChartAggregateRef end = agg("end");
      VSChartAggregateRef due = agg("due");
      rows[0][2] = GraphUtil.getName(start);
      rows[0][3] = GraphUtil.getName(end);
      rows[0][4] = GraphUtil.getName(due);
      VSChartDimensionRef name = dim("name");
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      gantt.addYField(name);
      gantt.setRTYFields(new ChartRef[] { name });
      gantt.setStartField(start);
      gantt.setEndField(end);
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);
      gantt.setMilestoneField(due);
      gantt.setRTMilestoneField(due);
      gantt.setRTTaskIdField(dim("id"));
      gantt.setRTPredecessorField(dim("predecessor_id"));
      VSChartDimensionRef status = dim("status");
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(status);
      color.setRTDataRef(status);
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      due.setColorField(color);
      ChartVSAssemblyInfo assembly = assembly(gantt, VizMark.MODERN_LIGHT);
      GraphGenerator gen = GraphGenerator.getGenerator(
         assembly, null, new DefaultDataSet(rows), new VariableTable(), null, XSourceInfo.NONE,
         new Dimension(400, 240));
      EGraph graph = gen.createEGraph();
      DataSet shown = VSChartShowDataService.getShownDataSet(gen.getData(), assembly, graph);

      assertEquals(2, shown.getRowCount(), "a bar per task");
      assertEquals("B", shown.getData("id", 1));
      assertEquals("A", shown.getData("predecessor_id", 1));
      // the milestone's color field is not part of the task only because the bar's own selector
      // lets rows differ in it
      assertEquals(3, VSChartShowDataService.getShownDataSet(gen.getData(), assembly, null)
                      .getRowCount());
   }

   @Test
   void aPredecessorIdEndingInATypeCodeIsNotSplit() {
      DataSet shown = VSChartShowDataService.getShownDataSet(
         table(row("PASS", "Pass", 1, 2, null, null, null),
               row("T2", "Two", 3, 4, "PASS", null, null),
               row("T3", "Three", 3, 4, "T2SS+2", null, null)),
         gantt(true, true, true, true), null);

      assertEquals("PASS", shown.getData("predecessor_id", 1));
      assertEquals("T2SS+2", shown.getData("predecessor_id", 2));
   }

   @Test
   void aSelfLinkAndARepeatWithAnotherLagArePackedOnce() {
      DataSet shown = VSChartShowDataService.getShownDataSet(
         table(row("T1", "One", 1, 2, null, null, null),
               row("T2", "Two", 3, 4, "T1", "FS", 0),
               row("T2", "Two", 3, 4, "T1", "FS", 3),
               row("T2", "Two", 3, 4, "T2", "FS", 0),
               row("T2", "Two", 3, 4, "T1", "SS", 1)),
         gantt(true, true, true, true), null);

      assertEquals(2, shown.getRowCount());
      assertEquals("T1,T1SS+1", shown.getData("predecessor_id", 1));
   }

   @Test
   void aNumericIdIsMatchedAsTheChartMatchesIt() {
      DataSet shown = VSChartShowDataService.getShownDataSet(
         table(row(1, "One", 1, 2, null, null, null), row(2, "Two", 3, 4, "1.0", null, null)),
         gantt(true, true, true, true), null);

      assertEquals("1", shown.getData("predecessor_id", 1));
      assertEquals(String.class, shown.getType("predecessor_id"));
   }

   @Test
   void theBaseRowIsTheFirstRowOfTheTask() {
      DataSet shown = VSChartShowDataService.getShownDataSet(data(), gantt(true, true, true, true),
                                                             null);

      assertEquals(0, ((DataSetFilter) shown).getBaseRow(row(shown, "T01")));
      assertEquals(3, ((DataSetFilter) shown).getBaseRow(row(shown, "T04")));
      assertEquals(9, ((DataSetFilter) shown).getBaseRow(row(shown, "T08")));
   }

   @Test
   void aRowWithoutATaskIdIsItsOwnRowWithNoLinks() {
      // the chart keys such a row by its other cells and draws no link from it
      DataSet shown = VSChartShowDataService.getShownDataSet(
         table(row("T1", "One", 1, 2, null, null, null),
               row(null, "Unnamed", 3, 4, "T1", "FS", 0),
               row(null, "Other", 3, 4, null, null, null)),
         gantt(true, true, true, true), null);

      assertEquals(3, shown.getRowCount());
      assertEquals("", shown.getData("predecessor_id", 1));
   }

   @Test
   void aClassicGanttIsShownAsBefore() {
      DataSet data = data();

      assertSame(data, VSChartShowDataService.getShownDataSet(
         data, assembly(ganttInfo(true, true, true, true), null), null));
   }

   // ---- harness -----------------------------------------------------------------------------

   private static final String[] COLS = { "id", "name", "start", "end", "predecessor_id", "type",
                                          "lag" };

   // [task, predecessor, type, lag]
   private static final Object[][] LINKS = {
      { 1, null, null, null }, { 2, 1, "FS", 0 }, { 3, 1, "FS", 0 }, { 4, 2, "FS", 0 },
      { 4, 3, "FS", 0 }, { 5, 2, "FS", 0 }, { 6, 4, "FS", 0 }, { 6, 5, "FS", 0 },
      { 7, 6, "FS", 0 }, { 8, 4, "SS", 2 }, { 8, 7, "FF", 0 }, { 9, 6, "FS", -1 },
      { 10, 11, "SF", 0 }, { 11, 7, "FS", 0 }, { 11, 8, "FS", 0 }, { 11, 9, "FS", 0 },
   };

   private static Object[] row(Object... cells) {
      return cells;
   }

   private static Date day(int day) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(2026, Calendar.JANUARY, day);
      return cal.getTime();
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue("Max");
      return agg;
   }

   private static int row(DataSet shown, String id) {
      for(int i = 0; i < shown.getRowCount(); i++) {
         if(id.equals(shown.getData("id", i))) {
            return i;
         }
      }

      return fail("no task " + id);
   }

   // the 16 joined rows of the spec: a row per link, one for the task with none
   private static DataSet data() {
      Object[][] rows = new Object[LINKS.length][];

      for(int r = 0; r < LINKS.length; r++) {
         Object[] link = LINKS[r];
         int task = (Integer) link[0];
         rows[r] = new Object[] { String.format("T%02d", task), "Task " + task, task, task + 3,
                                  link[1] == null ? null : String.format("T%02d", (Integer) link[1]),
                                  link[2], link[3] };
      }

      return table(rows);
   }

   // a data set of the columns id, name, start, end, predecessor_id, type, lag
   private static DataSet table(Object[]... rows) {
      VSDataRef[] refs = new VSDataRef[COLS.length];
      DefaultTableLens table = new DefaultTableLens(rows.length + 1, COLS.length);

      for(int c = 0; c < COLS.length; c++) {
         refs[c] = dim(COLS[c]);
         table.setObject(0, c, GraphUtil.getName(refs[c]));
      }

      for(int r = 0; r < rows.length; r++) {
         for(int c = 0; c < COLS.length; c++) {
            table.setObject(r + 1, c, rows[r][c]);
         }
      }

      table.setHeaderRowCount(1);
      return new VSDataSet(table, refs);
   }

   private static ChartVSAssemblyInfo gantt(boolean taskId, boolean predecessor, boolean type,
                                            boolean lag)
   {
      return assembly(ganttInfo(taskId, predecessor, type, lag), VizMark.MODERN_LIGHT);
   }

   private static ChartVSAssemblyInfo assembly(GanttVSChartInfo gantt, VizMark mark) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(gantt);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(mark);
      return info;
   }

   private static GanttVSChartInfo ganttInfo(boolean taskId, boolean predecessor, boolean type,
                                             boolean lag)
   {
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      gantt.setRTChartType(GraphTypes.CHART_GANTT);
      VSChartDimensionRef name = dim("name");
      gantt.addYField(name);
      gantt.setRTYFields(new ChartRef[] { name });

      if(taskId) {
         gantt.setRTTaskIdField(dim("id"));
      }

      if(predecessor) {
         gantt.setRTPredecessorField(dim("predecessor_id"));
      }

      if(type) {
         gantt.setRTLinkTypeField(dim("type"));
      }

      if(lag) {
         gantt.setRTLagField(dim("lag"));
      }

      return gantt;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }
}
