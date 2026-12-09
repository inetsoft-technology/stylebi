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
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.coord.PolarCoord;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.data.AttributeDataSet;
import inetsoft.graph.data.HRef;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.graph.internal.GTool;
import inetsoft.graph.visual.ElementVO;
import inetsoft.graph.visual.VOText;
import inetsoft.graph.visual.VisualObject;
import inetsoft.report.Hyperlink;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.report.StyleFont;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Font;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83490: in the modern look the link cue of an axis label is drawn by the client on hover,
 * so {@link GraphUtil#processHyperlink(inetsoft.uql.viewsheet.graph.ChartInfo, VGraph,
 * inetsoft.graph.data.DataSet, boolean)} adds no underline to the labels of a rectangular axis or
 * to a data label. The polar axes of a radar are painted inside the plot, where the client has no
 * hover path, so they keep it. Classic charts and the report engine (the 3-argument method) are
 * as before, and a hyperlink.indicator other than "true" underlines nothing at all.
 *
 * Criteria 2a-2c (T1, T2, T3, T16). The panel-join half of the exception cannot exist (the join
 * axes have no labels), see plan.md.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GraphUtilProcessHyperlinkTest {
   private static final String[] NAMES = { "Alpha", "Bravo", "Charlie", "Delta" };
   private static final int[] RECT_AXES = { Coordinate.TOP_AXIS, Coordinate.BOTTOM_AXIS,
                                            Coordinate.LEFT_AXIS, Coordinate.RIGHT_AXIS };

   @AfterEach
   void reset() {
      SreeEnv.setProperty("hyperlink.indicator", null);
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   // [2a, 1a, 13] modern: no underline on the labels of a rectangular axis, nor on a data label
   @Test
   void modernUnderlinesNoRectangularAxisLabelAndNoDataLabel() {
      Built built = bar(false);
      assertTrue(underlinedTexts(built.vgraph) == 0 && underlinedLabels(built.vgraph) == 0,
                 "premise: nothing underlined before");
      assertTrue(texts(built.vgraph) > 0, "premise: the chart has data labels");

      GraphUtil.processHyperlink(built.info, built.vgraph, built.data, true);

      assertEquals(0, underlinedLabels(built.vgraph), "axis labels");
      assertEquals(0, underlinedTexts(built.vgraph), "data labels");
   }

   // [2b, 1a, 13] classic: every label of the linked axis and every data label of a linked element
   @Test
   void classicUnderlinesTheLinkedAxisLabelsAndTheDataLabels() {
      Built built = bar(false);

      GraphUtil.processHyperlink(built.info, built.vgraph, built.data, false);

      assertEquals(NAMES.length, underlinedLabels(built.vgraph), "axis labels");
      assertEquals(texts(built.vgraph), underlinedTexts(built.vgraph), "data labels");
   }

   // [2f, 3b] the 3-argument method (the report engine, ChartPainter) is the classic one
   @Test
   void theThreeArgumentMethodUnderlinesAsBefore() {
      Built built = bar(false);

      GraphUtil.processHyperlink(built.info, built.vgraph, built.data);

      assertEquals(NAMES.length, underlinedLabels(built.vgraph), "axis labels");
      assertEquals(texts(built.vgraph), underlinedTexts(built.vgraph), "data labels");
   }

   // [2b] every rectangular axis: a dimension on the left axis (a horizontal bar chart)
   @Test
   void modernAndClassicOnALeftAxis() {
      Built classic = bar(true);
      GraphUtil.processHyperlink(classic.info, classic.vgraph, classic.data, false);
      assertEquals(NAMES.length, underlinedLabels(classic.vgraph), "classic, left axis");

      Built modern = bar(true);
      GraphUtil.processHyperlink(modern.info, modern.vgraph, modern.data, true);
      assertEquals(0, underlinedLabels(modern.vgraph), "modern, left axis");
   }

   // [3] a modern chart without any link has nothing to underline in either mode
   @Test
   void aChartWithoutLinksIsNotUnderlined() {
      Built built = bar(false, false);

      GraphUtil.processHyperlink(built.info, built.vgraph, built.data, false);

      assertEquals(0, underlinedLabels(built.vgraph));
   }

   // [8a, 8g, T3] hyperlink.indicator other than "true": no underline, either mode
   @Test
   void anIndicatorOtherThanTrueUnderlinesNothing() {
      for(String value : new String[] { "false", "", "yes", "no" }) {
         SreeEnv.setProperty("hyperlink.indicator", value);

         for(boolean modern : new boolean[] { true, false }) {
            Built built = bar(false);
            GraphUtil.processHyperlink(built.info, built.vgraph, built.data, modern);

            assertEquals(0, underlinedLabels(built.vgraph),
                         "axis labels, indicator '" + value + "', modern " + modern);
            assertEquals(0, underlinedTexts(built.vgraph),
                         "data labels, indicator '" + value + "', modern " + modern);
         }
      }

      SreeEnv.setProperty("hyperlink.indicator", "true");
      Built built = bar(false);
      GraphUtil.processHyperlink(built.info, built.vgraph, built.data, false);
      assertEquals(NAMES.length, underlinedLabels(built.vgraph), "premise: 'true' underlines");
   }

   // [1f] the property defaults to true
   @Test
   void theIndicatorDefaultsToTrue() {
      assertEquals("true", SreeEnv.getProperty("hyperlink.indicator"));
   }

   // [2c, 21a] the polar axes of a radar keep the underline in the modern look
   @Test
   void aRadarKeepsItsPolarAxisUnderlineInTheModernLook() {
      Built classic = radar();
      GraphUtil.processHyperlink(classic.info, classic.vgraph, classic.data, false);
      int expected = polarUnderlined(classic.vgraph);
      assertTrue(expected > 0, "premise: a classic radar underlines its polar axis labels");

      Built modern = radar();
      GraphUtil.processHyperlink(modern.info, modern.vgraph, modern.data, true);

      assertEquals(expected, polarUnderlined(modern.vgraph));
      assertEquals(0, underlinedLabels(modern.vgraph), "no rectangular axis in a radar");
   }

   // [2c] the radar's data labels are still left alone in the modern look
   @Test
   void aModernRadarHasNoUnderlinedDataLabels() {
      Built modern = radar();

      GraphUtil.processHyperlink(modern.info, modern.vgraph, modern.data, true);

      assertEquals(0, underlinedTexts(modern.vgraph));
   }

   // ---------------------------------------------------------------------------------------

   private record Built(VSChartInfo info, VGraph vgraph, AttributeDataSet data) {
   }

   private static Built bar(boolean down) {
      return bar(down, true);
   }

   // a bar chart of four names with a hyperlink on the dimension and on the measure
   private static Built bar(boolean down, boolean linked) {
      VSChartDimensionRef dim = dim("Name");
      VSChartAggregateRef total = agg("Total");
      Hyperlink link = new Hyperlink("http://example.org/", Hyperlink.WEB_LINK);

      if(linked) {
         dim.setHyperlink(link);
         total.setHyperlink(link);
      }

      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_BAR);
      cinfo.setRTChartType(GraphTypes.CHART_BAR);

      if(down) {
         cinfo.addXField(total);
         cinfo.addYField(dim);
      }
      else {
         cinfo.addXField(dim);
         cinfo.addYField(total);
      }

      cinfo.updateChartType(false);
      Object[][] rows = new Object[NAMES.length + 1][];
      rows[0] = new Object[] { GraphUtil.getName(dim), GraphUtil.getName(total) };

      for(int i = 0; i < NAMES.length; i++) {
         rows[i + 1] = new Object[] { NAMES[i], (i + 1) * 10.0 };
      }

      return build(cinfo, rows, true);
   }

   // a one measure radar of four names, a hyperlink on the dimension
   private static Built radar() {
      RadarVSChartInfo cinfo = new RadarVSChartInfo();
      VSChartAggregateRef total = agg("Total");
      VSChartDimensionRef dim = dim("Name");
      dim.setHyperlink(new Hyperlink("http://example.org/", Hyperlink.WEB_LINK));
      cinfo.addYField(total);
      cinfo.addGroupField(dim);
      cinfo.setChartType(GraphTypes.CHART_RADAR);
      cinfo.setRTChartType(GraphTypes.CHART_RADAR);
      cinfo.updateChartType(false);
      Object[][] rows = new Object[NAMES.length + 1][];
      rows[0] = new Object[] { GraphUtil.getName(dim), GraphUtil.getName(total) };

      for(int i = 0; i < NAMES.length; i++) {
         rows[i + 1] = new Object[] { NAMES[i], (i + 1) * 10.0 };
      }

      return build(cinfo, rows, false);
   }

   private static Built build(VSChartInfo cinfo, Object[][] rows, boolean values) {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setValuesVisible(true);
      assemblyInfo.setChartDescriptor(desc);
      assemblyInfo.setVizMark(VizMark.MODERN_LIGHT);
      Dimension size = new Dimension(400, 300);
      GraphGenerator gen = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, size);
      EGraph egraph = gen.createEGraph();
      LinkedRows data = new LinkedRows(rows);
      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(data, 0, 0, size.width, size.height);
      return new Built(cinfo, vgraph, data);
   }

   // every cell of the rows carries a link
   private static final class LinkedRows extends DefaultDataSet implements AttributeDataSet {
      LinkedRows(Object[][] rows) {
         super(rows);
      }

      @Override
      public HRef getHyperlink(int col, int row) {
         return new Hyperlink.Ref(new Hyperlink("http://example.org/", Hyperlink.WEB_LINK),
                                  new java.util.HashMap<>());
      }

      @Override
      public void setHyperlink(int col, int row, HRef link) {
      }
   }

   private static boolean underlined(Font font) {
      return font instanceof StyleFont && (((StyleFont) font).getStyle() & StyleFont.UNDERLINE) != 0;
   }

   private static int underlinedLabels(VGraph vgraph) {
      int n = 0;

      for(int pos : RECT_AXES) {
         for(Axis axis : vgraph.getAxesAt(pos)) {
            for(VLabel label : axis.getLabels()) {
               n += underlined(label.getFont()) ? 1 : 0;
            }
         }
      }

      return n;
   }

   private static int polarUnderlined(VGraph vgraph) {
      assertInstanceOf(PolarCoord.class, vgraph.getCoordinate(), "premise: a radar");
      int n = 0;

      for(Axis axis : vgraph.getCoordinate().getAxes(false)) {
         for(VLabel label : axis.getLabels()) {
            n += underlined(label.getFont()) ? 1 : 0;
         }
      }

      return n;
   }

   private static List<VOText> voTexts(VGraph vgraph) {
      List<VOText> texts = new ArrayList<>();

      for(VisualObject vo : GTool.getVOs(vgraph)) {
         if(vo instanceof ElementVO) {
            for(VOText text : ((ElementVO) vo).getVOTexts()) {
               if(text != null) {
                  texts.add(text);
               }
            }
         }
      }

      return texts;
   }

   private static int texts(VGraph vgraph) {
      return voTexts(vgraph).size();
   }

   private static int underlinedTexts(VGraph vgraph) {
      return (int) voTexts(vgraph).stream().filter(t -> underlined(t.getFont())).count();
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      BaseField field = new BaseField(name);
      field.setDataType(XSchema.DOUBLE);
      agg.setDataRef(field);
      agg.setFormulaValue("Sum");
      return agg;
   }
}
