/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

package inetsoft.report.script.viewsheet;

import inetsoft.graph.EGraph;
import inetsoft.graph.GraphConstants;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.LineElement;
import inetsoft.report.StyleConstants;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.region.ChartConstants;
import inetsoft.report.script.*;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.viewsheet.graph.ChartInfo;
import inetsoft.uql.viewsheet.graph.PlotDescriptor;
import inetsoft.uql.viewsheet.graph.TitleDescriptor;
import inetsoft.uql.viewsheet.graph.TitlesDescriptor;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.swap.SwapFileReadException;
import inetsoft.util.swap.SwapLostTestSupport;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.Tag;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.MockitoAnnotations.openMocks;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "ChartVSAScriptableTest.vso")
@Tag("core")
@Tag("integration")
public class ChartVSAScriptableTest {
   private ViewsheetSandbox viewsheetSandbox;
   private ChartVSAScriptable chartVSAScriptable, chartVSAScriptable1;
   private ChartVSAssemblyInfo chartVSAssemblyInfo;
   private ChartVSAssembly chartVSAssembly,  chartVSAssembly1;

   @BeforeEach
   void setUp() {
      openMocks(this);
      Viewsheet viewsheet = new Viewsheet();
      viewsheet.getVSAssemblyInfo().setName("vs-chart-1");

      chartVSAssembly = new ChartVSAssembly();
      chartVSAssemblyInfo = (ChartVSAssemblyInfo) chartVSAssembly.getVSAssemblyInfo();
      chartVSAssemblyInfo.setName("chart1");

      viewsheet.addAssembly(chartVSAssembly);

      viewsheetSandbox = mock(ViewsheetSandbox.class);
      when(viewsheetSandbox.getID()).thenReturn("vs-chart-1");
      when(viewsheetSandbox.getViewsheet()).thenReturn(viewsheet);

      chartVSAScriptable = new ChartVSAScriptable(viewsheetSandbox);
      chartVSAScriptable.setAssembly("chart1");
   }

   @Test
   void tipAlphaScriptValueIsRevertedToDesignValueOnReset() {
      chartVSAssemblyInfo.setAlphaValue("30");
      chartVSAssemblyInfo.setAlpha("70");
      assertEquals("70", chartVSAssemblyInfo.getAlpha());

      chartVSAssemblyInfo.resetRuntimeValues();
      assertEquals("30", chartVSAssemblyInfo.getAlpha());
   }
   @Test
   void testAddProperties() throws Exception {
      // Call the addProperties method on the chartVSAScriptable object
      chartVSAScriptable.addProperties();

      // Assert that the "combinedTooltip" property is of type Boolean
      assert chartVSAScriptable.getMember("combinedTooltip") instanceof Boolean;
      // Create an array of keys to check
      String[] keys = {"xAxis", "yAxis", "y2Axis"};
      // Loop through the keys and assert that each property is of type AxisScriptable
      for (String key : keys) {
         assert chartVSAScriptable.getMember(key) instanceof AxisScriptable;
      }
      // Assert that the "axis" property is of type ChartArray
      assert chartVSAScriptable.getMember("axis") instanceof ChartArray;
      // Assert that the "bindingInfo" property is of type BindingInfo (commented out)
      //assert chartVSAScriptable.getMember("bindingInfo") instanceof BindingInfo;
      // Assert that the "singleStyle" property is of type VSChartArray
      assert chartVSAScriptable.getMember("singleStyle") instanceof VSChartArray;
      // Assert that the "dateComparisonEnabled" property is of type Boolean
      assert chartVSAScriptable.getMember("dateComparisonEnabled") instanceof Boolean;
   }

   /**
    * Bug #78583: graph/data/query are applied by putMember itself, so they must not be reported
    * as unrecognized writes. table (no setter) and unknown names still are.
    */
   @Test
   void appliedGraphDataQueryWritesAreNotReportedAsUnrecognized() {
      chartVSAScriptable.addProperties();
      EGraph graph = new EGraph();
      DefaultDataSet dataset = new DefaultDataSet(new Object[][] { { "a" }, { 1 } });

      chartVSAScriptable.putMember("graph", graph);
      chartVSAScriptable.putMember("data", dataset);
      chartVSAScriptable.putMember("query", "ws:global:Examples/AllSales");

      assertEquals(java.util.List.of(), chartVSAScriptable.getUnrecognizedWrites());
      assertSame(graph, chartVSAScriptable.getMember("graph"));
      assertSame(dataset, chartVSAScriptable.getMember("dataset"), "data was applied");
      assertEquals("ws:global:Examples/AllSales",
                   chartVSAssemblyInfo.getSourceInfo().getSource());

      chartVSAScriptable.putMember("table", new Object[][] { { "a" } });
      chartVSAScriptable.putMember("noSuchProp", 1);
      chartVSAScriptable.putMember("graph", "not a graph");

      assertEquals(java.util.List.of("table", "noSuchProp", "graph"),
                   chartVSAScriptable.getUnrecognizedWrites());
   }

   @Test
   void testBarCornerRadiusScriptProperty() {
      chartVSAScriptable.addProperties();
      PlotDescriptor plot = chartVSAScriptable.getRTChartDescriptor().getPlotDescriptor();

      chartVSAScriptable.putMember("barCornerRadius", 0.4);
      assertEquals(0.4, plot.getBarCornerRadius(), 0.001);
      assertEquals(0.4, (double) chartVSAScriptable.getMember("barCornerRadius"), 0.001);

      // clamped to 0 for negative values
      chartVSAScriptable.putMember("barCornerRadius", -0.1);
      assertEquals(0, plot.getBarCornerRadius(), 0.001);

      // clamped to 0.5 for values exceeding max
      chartVSAScriptable.putMember("barCornerRadius", 0.8);
      assertEquals(0.5, plot.getBarCornerRadius(), 0.001);

      // boundary values
      chartVSAScriptable.putMember("barCornerRadius", 0.0);
      assertEquals(0.0, plot.getBarCornerRadius(), 0.001);

      chartVSAScriptable.putMember("barCornerRadius", 0.5);
      assertEquals(0.5, plot.getBarCornerRadius(), 0.001);

      chartVSAScriptable.putMember("barRoundAllCorners", true);
      assertTrue(plot.isBarRoundAllCorners());
      assertTrue((boolean) chartVSAScriptable.getMember("barRoundAllCorners"));

      chartVSAScriptable.putMember("barRoundAllCorners", false);
      assertFalse(plot.isBarRoundAllCorners());
      assertFalse((boolean) chartVSAScriptable.getMember("barRoundAllCorners"));
   }

   @Test
   void testSmoothLinesScriptProperty() {
      chartVSAScriptable.addProperties();
      PlotDescriptor plot = chartVSAScriptable.getRTChartDescriptor().getPlotDescriptor();

      chartVSAScriptable.putMember("smoothLines", true);
      assertTrue(plot.isSmoothLines());
      assertTrue((boolean) chartVSAScriptable.getMember("smoothLines"));

      chartVSAScriptable.putMember("smoothLines", false);
      assertFalse(plot.isSmoothLines());
      assertFalse((boolean) chartVSAScriptable.getMember("smoothLines"));
   }

   @Test
   void testTitleTextScriptPropertyShowsASeedHiddenTitle() {
      chartVSAssemblyInfo.setVizMark(VizMark.MODERN_LIGHT);
      chartVSAScriptable.addProperties();
      TitlesDescriptor titles = chartVSAScriptable.getRTChartDescriptor().getTitlesDescriptor();
      TitleDescriptor x = titles.getXTitleDescriptor();
      TitleDescriptor y = titles.getYTitleDescriptor();
      // as the modern seed hides a bar's titles
      x.setVisible(false, CompositeValue.Type.DEFAULT);
      y.setVisible(false, CompositeValue.Type.DEFAULT);

      ((TitleScriptable) chartVSAScriptable.getMember("xTitle")).putMember("text", "Revenue");
      // the older flat property
      chartVSAScriptable.putMember("yTitle.text", "Units");

      assertEquals("Revenue", x.getTitle());
      assertTrue(x.isVisible());
      assertEquals("Units", y.getTitle());
      assertTrue(y.isVisible());
      assertFalse(chartVSAssemblyInfo.getChartDescriptor().getTitlesDescriptor()
                     .getXTitleDescriptor().hasVisibleUserValue(), "the design descriptor");
   }

   @Test
   void testTreeLayoutScriptProperty() {
      chartVSAScriptable.addProperties();
      PlotDescriptor plot = chartVSAScriptable.getRTChartDescriptor().getPlotDescriptor();

      // round-trip each valid value
      for(String layout : new String[] {
         PlotDescriptor.TREE_LAYOUT_AUTO,
         PlotDescriptor.TREE_LAYOUT_TOP_BOTTOM,
         PlotDescriptor.TREE_LAYOUT_BOTTOM_TOP,
         PlotDescriptor.TREE_LAYOUT_LEFT_RIGHT,
         PlotDescriptor.TREE_LAYOUT_RIGHT_LEFT })
      {
         chartVSAScriptable.putMember("treeLayout", layout);
         assertEquals(layout, plot.getTreeLayout());
         assertEquals(layout, chartVSAScriptable.getMember("treeLayout"));
      }

      // unknown values fall back to TOP_BOTTOM
      chartVSAScriptable.putMember("treeLayout", "BOGUS");
      assertEquals(PlotDescriptor.TREE_LAYOUT_TOP_BOTTOM, plot.getTreeLayout());

      // so does an empty value, and AUTO is only reached by naming it
      chartVSAScriptable.putMember("treeLayout", PlotDescriptor.TREE_LAYOUT_AUTO);
      chartVSAScriptable.putMember("treeLayout", "");
      assertEquals(PlotDescriptor.TREE_LAYOUT_TOP_BOTTOM, plot.getTreeLayout());
   }

   @Test
   void testPutProperties() {
      EGraph graph = new EGraph();
      LineElement elem = new LineElement("State", "Quantity");
      graph.addElement(elem);
      chartVSAScriptable.putMember("graph", graph);
      assert chartVSAScriptable.getMember("graph") instanceof EGraph;
      //put data
      Object[][] data1 = {{"State", "Quantity"}, {"NJ", 200}, {"NY", 300}};
      DefaultDataSet dataSet1 = new DefaultDataSet(data1);
      chartVSAScriptable.putMember("data", dataSet1);
      assert chartVSAScriptable.getMember("data") instanceof TableArray;

      //put dataset
      Object[][] data2 = {{"CA", 200, false}, {"NJ", 3000, true}, {"NY", 2000, true}};
      chartVSAScriptable.putMember("dataset", data2);
      assert chartVSAScriptable.getMember("dataset") instanceof DefaultDataSet;

      //put dataset as a DataSet instance. Under GraalJS a script-created DataSet
      //(dataset = new DefaultDataSet(...)) arrives here unwrapped, so it must
      //still be routed to the creator rather than dropped. (Bug #75580)
      DefaultDataSet dataSet2 = new DefaultDataSet(
         new Object[][]{{"State", "Quantity"}, {"NJ", 200}, {"NY", 300}});
      chartVSAScriptable.putMember("dataset", dataSet2);
      assertSame(dataSet2, chartVSAScriptable.getMember("dataset"));

      //put query
      chartVSAScriptable.putMember("query", "q1");
      assertEquals("q1", chartVSAScriptable.getMember("query"));

      //put chart style
      chartVSAScriptable.putMember("chartStyle", StyleConstants.CHART_LINE);
      assertEquals(StyleConstants.CHART_LINE, chartVSAssemblyInfo.getChartStyle());

      //under GraalJS a numeric constant (e.g. Chart.CHART_MAP) unwraps to a
      //Double, so chartStyle must be coerced via Number rather than a hard
      //(Integer) cast that throws ClassCastException. (Bug #75679)
      chartVSAScriptable.putMember("chartStyle", (double) StyleConstants.CHART_BAR);
      assertEquals(StyleConstants.CHART_BAR, chartVSAssemblyInfo.getChartStyle());
   }

   /**
    * Bug #78099: a lock stall or a lost swap file read while computing the chart's dataset
    * must propagate out of getDataSet(), not be swallowed into a null dataset.
    */
   @Test
   void testGetDataSetRethrowsLostSwapFile() throws Exception {
      SwapFileReadException lost = SwapLostTestSupport.swapLost();
      when(viewsheetSandbox.getData("chart1")).thenThrow(lost);

      RuntimeException thrown = assertThrows(RuntimeException.class,
         () -> chartVSAScriptable.getDataSet(),
         "getDataSet() should rethrow a lost swap file instead of returning null");
      SwapLostTestSupport.assertSwapOf(lost, thrown);
   }

   /**
    * Bug #78099: the same lost swap file, reached through the real script-visible "data"
    * member (TableArray2.getTable()), must also propagate instead of handing back a
    * non-null, 0-row table.
    */
   @Test
   void testGetTableRethrowsLostSwapFile() throws Exception {
      SwapFileReadException lost = SwapLostTestSupport.swapLost();
      when(viewsheetSandbox.getData("chart1")).thenThrow(lost);

      Object dataMember = chartVSAScriptable.getMember("data");
      assertTrue(dataMember instanceof TableArray);
      TableArray tableArray = (TableArray) dataMember;

      RuntimeException thrown = assertThrows(RuntimeException.class, tableArray::getTable,
         "TableArray2.getTable() should rethrow a lost swap file instead of returning a 0-row table");
      SwapLostTestSupport.assertSwapOf(lost, thrown);
   }

   @Test
   void testSetFontBorderFormat() {
      Font font1 = new Font("Arial", Font.PLAIN, 12);
      chartVSAScriptable.setFont(font1);
      assertEquals(font1, chartVSAScriptable.getFont());

      chartVSAScriptable.setForeground(Color.BLUE);
      assertEquals(Color.BLUE, chartVSAScriptable.getForeground());

      chartVSAScriptable.setBackground(Color.WHITE);
      assertEquals(Color.WHITE, chartVSAScriptable.getBackground());

      chartVSAScriptable.setFormat("##,###.00");
      assertEquals("##,###.00", chartVSAScriptable.getFormat());

      chartVSAScriptable.setFormatExtent("0,100");
      assertEquals("0,100", chartVSAScriptable.getFormatExtent());

      chartVSAScriptable.setAlignment(ChartConstants.LEFT_ALIGNMENT);
      assertEquals(ChartConstants.LEFT_ALIGNMENT, chartVSAScriptable.getAlignment());

      Insets borders = new Insets(ChartConstants.DOT_LINE, ChartConstants.DASH_LINE, ChartConstants.THIN_LINE, ChartConstants.MEDIUM_LINE);
      chartVSAScriptable.setBorders(borders);
      assertEquals(borders, chartVSAScriptable.getBorders());

      BorderColors borderColors = new BorderColors(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW);
      chartVSAScriptable.setBorderColors(borderColors);
      assertEquals(borderColors, chartVSAScriptable.getBorderColors());

      chartVSAScriptable.setAlpha(20);
      assertEquals(20, chartVSAScriptable.getAlpha());
   }

   @Test
   void testCommonFunctions() throws Exception {
      chartVSAScriptable.setWrapping(true);
      assertTrue(chartVSAScriptable.isWrapping());

      chartVSAScriptable.setVisible("Chart1");
      chartVSAScriptable.setVisibleValue("yTitle");
      assertTrue(chartVSAScriptable.isVisible());

      //check single assembly positions
      Point position = new Point(100, 100);
      when(viewsheetSandbox.isRuntime()).thenReturn(true);
      chartVSAScriptable.setPosition(position);
      assertEquals(position, chartVSAScriptable.getPosition());

      assertNull(chartVSAScriptable.getScaledPosition());
      assertNull(chartVSAScriptable.getScaledSize());

      chartVSAScriptable.addAction("icon1", "action1", "click");
      chartVSAScriptable.scheduleAction(true, new Object[] {"test1@inetsoft.com"});

      chartVSAScriptable.setTipViewValue("this is a tip view value");
      chartVSAScriptable.setTipView("this is a tip view");
      assertEquals("this is a tip view", chartVSAScriptable.getTipView());

      assertEquals(156, chartVSAScriptable.getMemberKeys().length);
   }

   @Test
   void testSnapTooltipScriptProperty() {
      chartVSAScriptable.addProperties();
      VSChartInfo info = chartVSAssemblyInfo.getVSChartInfo();
      info.setSnapTooltipValue(false);

      chartVSAScriptable.putMember("snapTooltip", true);

      assertTrue((boolean) chartVSAScriptable.getMember("snapTooltip"));
      assertTrue(info.isSnapTooltip());
      assertFalse(info.getSnapTooltipValue(), "script put must not mutate dvalue");

      chartVSAScriptable.putMember("snapTooltip", false);
      assertFalse(info.isSnapTooltip());
      assertFalse(info.getSnapTooltipValue());
   }

   @Test
   void testTooltipStyleScriptProperty() {
      chartVSAScriptable.addProperties();
      VSChartInfo info = chartVSAssemblyInfo.getVSChartInfo();
      info.setTooltipStyleValue(ChartInfo.TooltipStyle.DEFAULT);

      chartVSAScriptable.putMember("tooltipStyle", "CARD");

      assertEquals("CARD", chartVSAScriptable.getMember("tooltipStyle"));
      assertEquals(ChartInfo.TooltipStyle.CARD, info.getTooltipStyle());
      assertEquals(ChartInfo.TooltipStyle.DEFAULT, info.getTooltipStyleValue(),
                   "script put must not mutate dvalue");

      // case-insensitive
      chartVSAScriptable.putMember("tooltipStyle", "default");
      assertEquals(ChartInfo.TooltipStyle.DEFAULT, info.getTooltipStyle());

      // unknown values fall back to DEFAULT
      chartVSAScriptable.putMember("tooltipStyle", "BOGUS");
      assertEquals(ChartInfo.TooltipStyle.DEFAULT, info.getTooltipStyle());
   }

   /**
    * use a imported vs to test get all binding options
    */
   @Test
   void testGetBindingField() throws Exception {
      processAssembly("Chart1");

      //check x,y,color,shape,text,size fields on bar chart
      assertArrayEquals(new String[] {"State"},
                        (String[])chartVSAScriptable1.getMember("xFields"));
      assertArrayEquals(new String[] {"Population"},
                        (String[])chartVSAScriptable1.getMember("yFields"));
      assertEquals("Region", chartVSAScriptable1.getMember("colorField"));
      assertEquals("Division", chartVSAScriptable1.getMember("shapeField"));
      assertEquals("Median Income", chartVSAScriptable1.getMember("sizeField"));
      assertEquals("Property Value", chartVSAScriptable1.getMember("textField"));
      assertNotNull(chartVSAScriptable1.getMember("data"));
      // Bug #75568: "table" is an alias of "data" and must be resolvable. Under GraalJS,
      // hasMember gates getMember, so "table" must be registered as a member.
      assertTrue(chartVSAScriptable1.hasMember("table"));
      assertNotNull(chartVSAScriptable1.getMember("table"));
      assertEquals("Data", chartVSAScriptable1.getMember("query"));

      //check getSuffix
      String[] items = {"xFields", "yFields", "axis", "singleStyle"};
      for (String item : items) {
         assertEquals("[]", chartVSAScriptable1.getSuffix(item));
      }
      assertEquals("", chartVSAScriptable1.getSuffix("highlighted"));
      assertEquals("", chartVSAScriptable1.getSuffix("webMapStyle"));
      assertEquals("()", chartVSAScriptable1.getSuffix("setHyperlink"));

      //check get others
      assertNotEquals(0, chartVSAScriptable1.getAxisIds().length);
      assertNotEquals(0, chartVSAScriptable1.getFieldAxisIds().length);
      assertNotEquals(0, chartVSAScriptable1.getLegendIds().length);
      assertNotEquals(0, chartVSAScriptable1.getTitleIds().length);
      assertNotEquals(0, chartVSAScriptable1.getValueFormatIds().length);
      assertNotEquals(0, chartVSAScriptable1.getEGraphIds().length);

      //check geo field
      final ChartVSAssembly Map = (ChartVSAssembly) viewsheetResource
         .getRuntimeViewsheet().getViewsheet().getAssembly("Map");
      ChartVSAScriptable chartVSAScriptable2 = new ChartVSAScriptable(viewsheetSandbox);
      chartVSAScriptable2.setAssembly(Map.getName());

      assertArrayEquals(new String[] {"State"},
                        (String[])chartVSAScriptable2.getMember("geoFields"));
      assertEquals("[]", chartVSAScriptable2.getSuffix("geoFields"));

      EGraph eGraph = chartVSAScriptable2.getEGraph();
      assertNotNull(eGraph);
      assertEquals(1, eGraph.getElementCount());
   }

   @Test
   void testSetHyperlinkActionVisible() throws Exception {
      processAssembly("Chart1");

      //check set hyperlink
      chartVSAScriptable1.setHyperlink(0, "www.google.com");
      assertTrue(chartVSAScriptable1.hasHyperlink());

      //check set action visible
      chartVSAScriptable1.setActionVisible("Color Legend", true);
      chartVSAScriptable1.setActionVisible("Shape Legend", false);
      chartVSAScriptable1.setActionVisible("Size Legend", true);
      assertTrue(chartVSAScriptable1.isActionVisible("Color Legend"));
      assertFalse(chartVSAScriptable1.isActionVisible("Shape Legend"));
      assertTrue(chartVSAScriptable1.isActionVisible("Size Legend"));
   }

   /**
    * check add target line function @TODO
    */
   @Test
   void testAddTargetLine() throws Exception {
      processAssembly("Chart1");

      //clrs: color
      chartVSAScriptable1.addProperties();
      Map<String, Object> targetOptions = new HashMap<>();

      targetOptions.put("lineStyle", GraphConstants.THIN_LINE);
      chartVSAScriptable1.addTargetLine("Sum(Population)", "0xDD99DD",
                                        new String[]{"aver"}, targetOptions);

      targetOptions.put("fillAbove", new Color(255, 255, 255));
      targetOptions.put("fillBelow", new Color(255, 255, 255));
      targetOptions.put("label", "{1},{1}");
      targetOptions.put("lineColor", new Color(255, 0, 0));
      targetOptions.put("lineStyle", GraphConstants.THICK_LINE);
      chartVSAScriptable1.addTargetBand("Sum(Population)", "0xDD99DD",
                                        new String[]{"min", "max"}, targetOptions);
      assertEquals(2, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());

      chartVSAScriptable1.clearTargets();
      assertEquals(0, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());
      chartVSAScriptable1.addConfidenceIntervalTarget("Sum(Population)","0xDDAAAA", 99, targetOptions);
      assertEquals(1, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());

      chartVSAScriptable1.clearTargets();
      assertEquals(0, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());
      chartVSAScriptable1.addPercentageTarget("Sum(Population)","null", 125, targetOptions);
      assertEquals(1, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());

      chartVSAScriptable1.clearTargets();
      assertEquals(0, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());
      chartVSAScriptable1.addPercentileTarget("Sum(Population)","null", 95, targetOptions);
      assertEquals(1, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());

      chartVSAScriptable1.clearTargets();
      assertEquals(0, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());
      chartVSAScriptable1.addQuantileTarget("Sum(Population)",new String[] {"0xDDAAAA","0xDDCCCC"},
                                            4, targetOptions);
      assertEquals(1, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());

      chartVSAScriptable1.clearTargets();
      assertEquals(0, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());
      chartVSAScriptable1.addStandardDeviationTarget("Sum(Population)",new String[] {"0xDDCCCC","0xDDAAAA","0xDDCCCC"},
                                                     new Object[] {-1,1,-2,2}, targetOptions);
      assertEquals(1, chartVSAScriptable1.getRTChartDescriptor().getTargetCount());
   }

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(true);

      return event;
   }

   /**
    * Processes the specified assembly by retrieving it from the runtime viewsheet
    * and initializing the `ChartVSAScriptable` instance with the assembly name.
    *
    * @param assemblyName the name of the assembly to process
    * @throws Exception if an error occurs during the processing of the assembly
    */
   private void processAssembly(String assemblyName) throws Exception {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      viewsheetSandbox = rvs.getViewsheetSandbox().orElseThrow();

      chartVSAssembly1 = (ChartVSAssembly) viewsheetResource
         .getRuntimeViewsheet().getViewsheet().getAssembly(assemblyName);
      chartVSAScriptable1 = new ChartVSAScriptable(viewsheetSandbox);
      chartVSAScriptable1.setAssembly(chartVSAssembly1.getName());
   }
   public static final String ASSET_ID = "1^128^__NULL__^ChartVSAScriptableTest";

   @RegisterExtension
   RuntimeViewsheetExtension viewsheetResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());
}
