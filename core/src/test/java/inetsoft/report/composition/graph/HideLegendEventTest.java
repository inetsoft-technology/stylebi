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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.internal.GTool;
import inetsoft.report.StyleConstants;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.viewsheet.controller.chart.VSChartLegendsVisibilityService;
import inetsoft.web.viewsheet.event.chart.VSChartLegendsVisibilityEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.sql.Date;
import java.util.*;

import static inetsoft.report.composition.graph.ChartKeyTableTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * The menu's Hide Legend, from the client's event to the legends the chart draws after it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class HideLegendEventTest {
   // the flag is the client's guess at merged colours; with a plot it must not matter
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aMeasuresMergedLegendGoesAsAWhole(boolean flag) throws Exception {
      assertHides(multi(LINE, color("Region"), line("Region"), LINE, null, null), flag,
                  "Line:Region", "Color:null");
      assertHides(multi(LINE, color("Region"), line("Region"), LINE, color("Tier"), null), flag,
                  "Line:Region", "Color:Tier");
      assertHides(multi(LINE, color("Region"), line("Region"), LINE, null, line("Region")), flag,
                  "Line:Region", "Color:null");
      assertHides(multi(LINE, color("Region"), line("Region"), LINE, color("Tier"),
                        line("Region")), flag, "Line:Region", "Color:Tier");
      assertHides(multi(LINE, color("Region"), line("Region"), GraphTypes.CHART_POINT, null,
                        aesthetic("Tier", new CategoricalShapeFrameWrapper())), flag,
                  "Line:Region", "Color:null", "Shape:Tier");
      assertHides(multi(STACK, color("Region"), texture("Region"), STACK, color("Tier"), null),
                  flag, "Texture:Region", "Color:Tier");
      assertHides(multi(LINE, color("Region"), line("Region"), LINE, color("Tier"), line("Tier")),
                  flag, "Line:Region", "Line:Tier");
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aColourLegendOfAnotherFieldStays(boolean flag) throws Exception {
      assertHides(multi(LINE, color("Region"), line("Tier"), LINE, null, null), flag,
                  "Line:Tier", "Color:Region", "Color:null");
      assertHides(multi(STACK, color("Region"), texture("Tier"), STACK, color("Region"),
                        texture("Tier")), flag, "Texture:Tier", "Color:Region");
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aGanttsMergedMilestoneLegendGoesAsAWhole(boolean flag) throws Exception {
      Chart chart = gantt();
      assertFalse(chart.cinfo().isMultiStyles(), "premise: not a multi-style chart");

      assertHides(chart, flag, "Shape:Status", "Color:Task");
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theLineLegendOfTheMeasuresLeavesTheirColourLegend(boolean flag) throws Exception {
      Chart after = assertHides(threeMeasures(), flag, "Line:null", "Color:null", "Color:Tier");
      assertHides(after, false, "Color:Tier", "Color:null");
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theLineLegendHiddenAfterAColourLegendLeavesTheOther(boolean flag) throws Exception {
      Chart after = assertHides(threeMeasures(), false, "Color:Tier", "Color:null", "Line:null");
      assertHides(after, flag, "Line:null", "Color:null");
   }

   @Test
   void otherHidesFollowTheEvent() throws Exception {
      // a single-style chart has one colour legend
      assertHides(single(color("Region"), line("Tier")), false, "Line:Tier", "Color:Region");
      assertHides(single(color("Region"), line("Tier")), true, "Line:Tier");
      assertHides(single(color("Region"), line("Region")), true, "Line:Region");
      assertHides(multi(LINE, color("Region"), null, LINE, color("Tier"), null), false,
                  "Color:Region", "Color:Tier");
   }

   @Test
   void withoutAPlotOfTheLegendTheEventDecides() throws Exception {
      for(boolean flag : new boolean[] { true, false }) {
         Chart chart = multi(LINE, color("Region"), line("Region"), LINE, color("Tier"), null);
         List<String> left = flag ? List.of("Color:Tier") : List.of("Color:Region", "Color:Tier");
         VSChartLegendsVisibilityEvent event = event(chart.build(), "Line:Region", flag);
         // not finished
         VGraphPair building = mock(VGraphPair.class);

         for(VGraphPair pair : new VGraphPair[] { null, building, pair(new EGraph()) }) {
            assertEquals(left, names(send(chart, event, pair).build()), "flag " + flag);
         }
      }
   }

   @Test
   void inMaxModeTheMergedLegendIsHiddenThereOnly() throws Exception {
      Chart chart = multi(LINE, color("Region"), line("Region"), LINE, color("Tier"), null);
      chart.info().setMaxSize(new Dimension(800, 400));
      EGraph graph = chart.build();

      Chart after = send(chart, event(graph, "Line:Region", false), pair(graph));

      ChartAggregateRef total = (ChartAggregateRef) after.cinfo().getYField(0);

      for(AestheticRef ref : List.of(total.getColorField(), total.getShapeField())) {
         assertFalse(ref.getLegendDescriptor().isMaxModeVisible());
         assertTrue(ref.getLegendDescriptor().isVisible());
      }
   }

   @Test
   void theWizardsHideHidesEveryLegend() throws Exception {
      Chart chart = multi(LINE, color("Region"), line("Region"), LINE, color("Tier"), null);
      Map<String, Object> fields = Map.of("chartName", CHART, "hide", true, "colorMerged", true);

      assertEquals(List.of(), names(send(chart, event(fields), pair(chart.build())).build()));
   }

   // hides a drawn legend and returns the chart after it
   private static Chart assertHides(Chart chart, boolean flag, String legend, String... left)
      throws Exception
   {
      EGraph graph = chart.build();
      assertTrue(names(graph).contains(legend), "premise: " + legend + " in " + names(graph));

      Chart after = send(chart, event(graph, legend, flag), pair(graph));

      assertEquals(Arrays.stream(left).sorted().toList(), names(after.build()),
                   legend + " hidden, flag " + flag);
      return after;
   }

   // as a client names a drawn legend
   private static VSChartLegendsVisibilityEvent event(EGraph graph, String legend,
                                                      boolean colorMerged)
   {
      VisualFrame frame = Arrays.stream(graph.getVisualFrames())
         .filter(f -> name(f).equals(legend)).findFirst().orElseThrow();
      Map<String, Object> fields = new HashMap<>();
      fields.put("chartName", CHART);
      fields.put("hide", true);
      fields.put("field", frame.getField());
      fields.put("targetFields", GraphUtil.getTargetFields(frame, graph));
      fields.put("aestheticType", GTool.getFrameType(frame.getClass()));
      fields.put("colorMerged", colorMerged);
      return event(fields);
   }

   private static VSChartLegendsVisibilityEvent event(Map<String, Object> fields) {
      return new ObjectMapper().convertValue(fields, VSChartLegendsVisibilityEvent.class);
   }

   private static VGraphPair pair(EGraph graph) {
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.isCompleted()).thenReturn(true);
      when(pair.getEGraph()).thenReturn(graph);
      return pair;
   }

   // handles the event with the plot cached, and returns the chart it stores
   private static Chart send(Chart chart, VSChartLegendsVisibilityEvent event, VGraphPair pair)
      throws Exception
   {
      ChartVSAssembly assembly = mock(ChartVSAssembly.class);
      when(assembly.getChartInfo()).thenReturn(chart.info());
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getAssembly(CHART)).thenReturn(assembly);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.peekVGraphPair(CHART)).thenReturn(pair);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(any(), any())).thenReturn(rvs);
      VSObjectPropertyService properties = mock(VSObjectPropertyService.class);

      new VSChartLegendsVisibilityService(null, engine, null, properties, null).eventHandler(
         "vs1", event, "", new SRPrincipal(new IdentityID("admin", "host-org")),
         mock(CommandDispatcher.class));

      ArgumentCaptor<VSAssemblyInfo> stored = ArgumentCaptor.forClass(VSAssemblyInfo.class);
      verify(properties).editObjectProperty(any(RuntimeViewsheet.class), stored.capture(), any(),
                                            any(), any(), any(), any(CommandDispatcher.class));
      verify(box, never()).getVGraphPair(any(), anyBoolean(), any());
      return new Chart((ChartVSAssemblyInfo) stored.getValue(), chart.rows());
   }

   private static Chart single(VSAestheticRef color, VSAestheticRef shape) {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(false);
      cinfo.setChartType(LINE);
      cinfo.setRTChartType(LINE);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("Year")));
      cinfo.addYField(measure("Total"));
      cinfo.setColorField(color);
      cinfo.setShapeField(shape);
      cinfo.updateChartType(false);
      return chart(cinfo, ROWS);
   }

   // Total and Profit, each with its own type, colour and shape
   private static Chart multi(int type1, VSAestheticRef color1, VSAestheticRef shape1,
                              int type2, VSAestheticRef color2, VSAestheticRef shape2)
   {
      return multi(ROWS, aggregate("Total", type1, color1, shape1),
                   aggregate("Profit", type2, color2, shape2));
   }

   // Total has its own colours; the lines of all three are in one legend
   private static Chart threeMeasures() {
      VSChartAggregateRef profit = aggregate("Profit", LINE, null, null);
      StaticLineFrameWrapper dash = new StaticLineFrameWrapper();
      dash.setLine(StyleConstants.DASH_LINE);
      profit.setLineFrameWrapper(dash);
      Object[][] rows = new Object[ROWS.length][];

      for(int i = 0; i < rows.length; i++) {
         rows[i] = Arrays.copyOf(ROWS[i], ROWS[i].length + 1);
         rows[i][ROWS[i].length] = i == 0 ? "Cost" : (Object) (2.0 + i);
      }

      return multi(rows, aggregate("Total", LINE, color("Tier"), null), profit,
                   aggregate("Cost", LINE, null, null));
   }

   private static Chart multi(Object[][] rows, VSChartAggregateRef... measures) {
      VSChartDimensionRef year = new VSChartDimensionRef(new BaseField("Year"));
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(true);
      cinfo.addXField(year);
      Arrays.stream(measures).forEach(cinfo::addYField);
      cinfo.setRTXFields(new ChartRef[] { year });
      cinfo.setRTYFields(measures);
      return chart(cinfo, rows);
   }

   // bars coloured by Task, milestones coloured and shaped by Status
   private static Chart gantt() {
      VSChartDimensionRef task = new VSChartDimensionRef(new BaseField("Task"));
      VSChartAggregateRef start = date("Start", "Min");
      VSChartAggregateRef end = date("End", "Max");
      VSChartAggregateRef due = date("Due", "Max");
      start.setColorField(color("Task"));
      due.setColorField(color("Status"));
      due.setShapeField(aesthetic("Status", new CategoricalShapeFrameWrapper()));
      GanttVSChartInfo cinfo = new GanttVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_GANTT);
      cinfo.setRTChartType(GraphTypes.CHART_GANTT);
      cinfo.setMultiStyles(false);
      cinfo.addYField(task);
      cinfo.setRTYFields(new ChartRef[] { task });
      cinfo.setStartField(start);
      cinfo.setRTStartField(start);
      cinfo.setEndField(end);
      cinfo.setRTEndField(end);
      cinfo.setMilestoneField(due);
      cinfo.setRTMilestoneField(due);
      return chart(cinfo, new Object[][] {
         { "Task", GraphUtil.getName(start), GraphUtil.getName(end), GraphUtil.getName(due),
           "Status" },
         { "Gamma", day(5), day(25), day(8), "Done" },
         { "Beta", day(3), day(15), day(20), "Late" },
         { "Alpha", day(2), day(10), day(9), "Done" } });
   }

   private static Date day(int day) {
      return Date.valueOf(String.format("2024-01-%02d", day));
   }

   private static VSChartAggregateRef date(String field, String formula) {
      VSChartAggregateRef ref = measure(field);
      ref.setFormulaValue(formula);
      return ref;
   }

   private static VSChartAggregateRef aggregate(String field, int type, VSAestheticRef color,
                                                VSAestheticRef shape)
   {
      VSChartAggregateRef ref = measure(field);
      ref.setChartType(type);
      ref.setRTChartType(type);
      ref.setColorField(color);
      ref.setShapeField(shape);
      return ref;
   }

   private static VSAestheticRef line(String field) {
      return aesthetic(field, new CategoricalLineFrameWrapper());
   }

   private static VSAestheticRef texture(String field) {
      return aesthetic(field, new CategoricalTextureFrameWrapper());
   }

   private static Chart chart(VSChartInfo cinfo, Object[][] rows) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(cinfo);
      info.setChartDescriptor(new ChartDescriptor());
      info.setViewsheet(new Viewsheet());
      return new Chart(info, rows);
   }

   private static List<String> names(EGraph graph) {
      return Arrays.stream(graph.getVisualFrames()).map(HideLegendEventTest::name).sorted()
         .toList();
   }

   private static String name(VisualFrame frame) {
      return frame.getFrameType() + ":" + frame.getField();
   }

   private record Chart(ChartVSAssemblyInfo info, Object[][] rows) {
      VSChartInfo cinfo() {
         return info.getVSChartInfo();
      }

      EGraph build() {
         GraphGenerator generator = GraphGenerator.getGenerator(
            info, null, new DefaultDataSet(rows), new VariableTable(), null, XSourceInfo.NONE,
            info.getMaxSize());
         EGraph graph = generator.createEGraph();
         Plotter.getPlotter(graph).plotAndLayout(generator.getData(), 0, 0, 800, 400);
         return graph;
      }
   }

   private static final String CHART = "Chart1";
   private static final int LINE = GraphTypes.CHART_LINE;
   private static final int STACK = GraphTypes.CHART_BAR_STACK;
}
