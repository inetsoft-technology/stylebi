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
package inetsoft.report.io.viewsheet;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.data.AttributeDataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.data.HRef;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.report.Hyperlink;
import inetsoft.report.StyleFont;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Shape;
import java.awt.geom.Rectangle2D;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;

/**
 * Bug #83490 (T6, criteria 4a/4b): the exporter's link pass. For a modern chart it adds no
 * underline to the axis labels, but still registers the link of every linked axis label (the
 * PDF label stays clickable); a classic chart gets both. Note (N10): in the PDF exporter the
 * pass runs after the chart is painted, so this asserts the graph state and the links it
 * registers; the underline of a PDF comes from VGraphPair, see VGraphPairLinkUnderlineTest.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class AbstractVSExporterLinkUnderlineTest {
   private SVGSupport savedSvgSupport;

   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = Mockito.mock(SVGSupport.class);
   }

   @AfterEach
   void restore() {
      SVGSupport._CACHE[0] = savedSvgSupport;
   }

   @Test
   void aModernChartKeepsTheLinksAndLosesTheUnderline() {
      Run run = run(VizMark.MODERN_LIGHT);

      assertEquals(0, run.underlined, "no underline");
      assertTrue(run.links >= run.labels, "a link per axis label, " + run.links);
   }

   @Test
   void aClassicChartKeepsTheLinksAndTheUnderline() {
      Run run = run(null);

      assertEquals(run.labels, run.underlined, "every label underlined");
      assertTrue(run.links >= run.labels, "a link per axis label, " + run.links);
   }

   private record Run(int labels, int underlined, int links) {
   }

   private static Run run(VizMark mark) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField("Name"));
      dim.setGroupColumnValue("Name");
      dim.setHyperlink(new Hyperlink("http://example.org/", Hyperlink.WEB_LINK));
      VSChartAggregateRef total = new VSChartAggregateRef();
      total.setDataRef(new BaseField("Total"));
      total.setFormulaValue("Sum");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_BAR);
      cinfo.setRTChartType(GraphTypes.CHART_BAR);
      cinfo.addXField(dim);
      cinfo.addYField(total);
      cinfo.updateChartType(false);
      Object[][] rows = { { GraphUtil.getName(dim), GraphUtil.getName(total) },
                          { "Alpha", 1.0 }, { "Bravo", 2.0 }, { "Charlie", 3.0 } };
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(cinfo);
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(mark);
      GraphGenerator gen = GraphGenerator.getGenerator(
         info, null, new DefaultDataSet(rows), new VariableTable(), null, XSourceInfo.NONE,
         new Dimension(400, 300));
      EGraph egraph = gen.createEGraph();
      Rows data = new Rows(rows);
      VGraph vgraph = Plotter.getPlotter(egraph).plotAndLayout(data, 0, 0, 400, 300);

      AbstractVSExporter exporter = Mockito.mock(AbstractVSExporter.class,
                                                 Mockito.CALLS_REAL_METHODS);
      int[] links = { 0 };
      Mockito.doAnswer(inv -> links[0]++)
         .when(exporter).setHyperlink(any(VGraph.class), any(Rectangle2D.class),
                                      any(Hyperlink.Ref.class), any(Shape.class));
      exporter.processHyperlink(vgraph, data, info, new Rectangle2D.Double(0, 0, 400, 300));

      int labels = 0;
      int underlined = 0;

      for(Axis axis : vgraph.getAxesAt(Coordinate.BOTTOM_AXIS)) {
         for(VLabel label : axis.getLabels()) {
            labels++;
            underlined += label.getFont() instanceof StyleFont &&
               (((StyleFont) label.getFont()).getStyle() & StyleFont.UNDERLINE) != 0 ? 1 : 0;
         }
      }

      return new Run(labels, underlined, links[0]);
   }

   private static final class Rows extends DefaultDataSet implements AttributeDataSet {
      Rows(Object[][] rows) {
         super(rows);
      }

      @Override
      public HRef getHyperlink(int col, int row) {
         return null;
      }

      @Override
      public void setHyperlink(int col, int row, HRef link) {
      }
   }
}
