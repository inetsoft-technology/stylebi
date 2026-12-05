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
import inetsoft.graph.element.TreemapElement;
import inetsoft.graph.geometry.TreemapGeometry;
import inetsoft.graph.visual.TreemapVO;
import inetsoft.graph.visual.VOText;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearSizeFrameWrapper;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A marked icicle draws its first value at the top, in its legend's order; a classic icicle and
 * the other hierarchy charts keep today's layout. In VGraph space y points up.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class IcicleOrderTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMarkedIcicleIsTopDown() {
      assertTrue(element(GraphTypes.CHART_ICICLE, VizMark.MODERN_LIGHT).isTopDown(), "light");
      assertTrue(element(GraphTypes.CHART_ICICLE, VizMark.MODERN_DARK).isTopDown(), "dark");
   }

   @Test
   void aClassicIcicleIsNot() {
      TreemapElement elem = element(GraphTypes.CHART_ICICLE, null);

      assertEquals(TreemapElement.Type.ICICLE, elem.getMapType());
      assertFalse(elem.isTopDown());
   }

   @Test
   void theOtherHierarchyChartsAreNot() {
      for(int type : new int[] { GraphTypes.CHART_SUNBURST, GraphTypes.CHART_TREEMAP,
                                 GraphTypes.CHART_CIRCLE_PACKING })
      {
         assertFalse(element(type, VizMark.MODERN_LIGHT).isTopDown(), "chart type " + type);
      }
   }

   @Test
   void aMarkedIcicleDrawsTheLegendsFirstValueAtTheTop() {
      Drawn drawn = draw(VizMark.MODERN_LIGHT);
      List<String> legend = drawn.legend();

      assertEquals(SEGMENTS, legend, "premise: the legend lists the sort order");
      assertEquals(SEGMENTS, drawn.topDown(drawn.level(1)), "segments from the top");

      for(String segment : SEGMENTS) {
         assertEquals(List.of("Online", "Retail"), drawn.topDown(drawn.children(segment)),
                      "departments of " + segment + " from the top");
      }
   }

   @Test
   void aMarkedDarkIcicleToo() {
      Drawn drawn = draw(VizMark.MODERN_DARK);

      assertEquals(SEGMENTS, drawn.topDown(drawn.level(1)));
      assertEquals(List.of("Online", "Retail"), drawn.topDown(drawn.children("Consumer")));
   }

   @Test
   void aClassicIcicleKeepsTheFirstValueAtTheBottom() {
      Drawn drawn = draw(null);
      List<String> reversed = new ArrayList<>(SEGMENTS);
      Collections.reverse(reversed);

      assertEquals(SEGMENTS, drawn.legend(), "premise: the legend lists the sort order");
      assertEquals(reversed, drawn.topDown(drawn.level(1)));
      assertEquals(List.of("Retail", "Online"), drawn.topDown(drawn.children("Consumer")));
   }

   // only positions move: every label is its own node's value, inside its own bar
   @Test
   void everyLabelStaysOnItsOwnBar() {
      Drawn drawn = draw(VizMark.MODERN_LIGHT);
      int checked = 0;

      for(TreemapVO vo : drawn.nodes) {
         VOText text = vo.getVOText();

         if(text == null || text.getZIndex() < 0 || text.getBounds().getHeight() <= 0) {
            continue;
         }

         Rectangle2D bar = vo.getBounds();
         Rectangle2D label = text.getBounds();

         assertEquals(drawn.value(vo), text.getText(), "label of " + drawn.value(vo));
         assertTrue(label.getCenterY() >= bar.getMinY() - 1 && label.getCenterY() <= bar.getMaxY() + 1,
                    drawn.value(vo) + " label " + label + " in bar " + bar);
         checked++;
      }

      assertTrue(checked >= 6, "premise: the segment and most department labels are drawn, got " +
                 checked);
   }

   @Test
   void aBrushedMarkedIcicleIsTopDownInBothElements() {
      EGraph graph = generator(chart(GraphTypes.CHART_ICICLE), VizMark.MODERN_LIGHT,
                               new Object[][] { ROWS[0], ROWS[1], ROWS[2] }).createEGraph();
      int count = 0;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof TreemapElement elem) {
            assertTrue(elem.isTopDown(), "element " + i);
            count++;
         }
      }

      assertEquals(2, count, "premise: the all-data and the brushed element");
   }

   private static TreemapElement element(int chartType, VizMark mark) {
      EGraph graph = generator(chart(chartType), mark, null).createEGraph();

      assertInstanceOf(TreemapElement.class, graph.getElement(0));
      return (TreemapElement) graph.getElement(0);
   }

   private static Drawn draw(VizMark mark) {
      GraphGenerator gen = generator(chart(GraphTypes.CHART_ICICLE), mark, null);
      EGraph graph = gen.createEGraph();
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(gen.getData(), 0, 0, 400, 300);
      List<TreemapVO> nodes = new ArrayList<>();

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof TreemapVO vo) {
            nodes.add(vo);
         }
      }

      assertEquals(12, nodes.size(), "premise: 4 segments and 8 departments");
      return new Drawn(nodes, gen.getData(), (TreemapElement) graph.getElement(0));
   }

   private record Drawn(List<TreemapVO> nodes, DataSet data, TreemapElement elem) {
      // level 1 is the segment, level 0 the department
      String value(TreemapVO vo) {
         TreemapGeometry gobj = (TreemapGeometry) vo.getGeometry();
         String dim = gobj.getLevel() == 1 ? "Segment" : "Department";
         return String.valueOf(data.getData(dim, gobj.getSubRowIndex()));
      }

      List<TreemapVO> level(int level) {
         return nodes.stream()
            .filter(vo -> ((TreemapGeometry) vo.getGeometry()).getLevel() == level).toList();
      }

      List<TreemapVO> children(String segment) {
         return level(0).stream().filter(vo -> segment.equals(data.getData(
            "Segment", ((TreemapGeometry) vo.getGeometry()).getSubRowIndex()))).toList();
      }

      // the node values ordered from the top (highest y) down
      List<String> topDown(List<TreemapVO> vos) {
         return vos.stream()
            .sorted(Comparator.comparingDouble((TreemapVO vo) -> vo.getBounds().getMaxY()).reversed())
            .map(this::value).toList();
      }

      List<String> legend() {
         return Arrays.stream(elem.getColorFrame().getValues()).map(String::valueOf).toList();
      }
   }

   // Segment then Department in the tree, sized by Sum(Sales), coloured by Segment
   private static VSChartInfo chart(int chartType) {
      VSAestheticRef size = new VSAestheticRef();
      size.setDataRef(agg("Sales"));
      size.setVisualFrameWrapper(new LinearSizeFrameWrapper());

      VSChartDimensionRef segment = dim("Segment");
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(segment);
      color.setRTDataRef(segment);
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());

      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(chartType);
      cinfo.setRTChartType(chartType);
      cinfo.addGroupField(dim("Segment"));
      cinfo.addGroupField(dim("Department"));
      cinfo.setSizeField(size);
      cinfo.setColorField(color);
      cinfo.updateChartType(false);
      return cinfo;
   }

   private static GraphGenerator generator(VSChartInfo cinfo, VizMark mark, Object[][] brushed) {
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      VizModernizeUtil.reseedAfterRestore(assemblyInfo);
      DefaultDataSet all = new DefaultDataSet(ROWS);

      return brushed == null
         ? GraphGenerator.getGenerator(assemblyInfo, null, all, new VariableTable(), null,
                                       XSourceInfo.NONE, null)
         : GraphGenerator.getGenerator(assemblyInfo, all, new DefaultDataSet(brushed),
                                       new VariableTable(), null, XSourceInfo.NONE, null);
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue("Sum");
      return agg;
   }

   private static final List<String> SEGMENTS =
      List.of("Consumer", "Enterprise", "Partner", "Public");
   private static final Object[][] ROWS = {
      { "Segment", "Department", "Sum(Sales)" },
      { "Consumer", "Online", 250.0 },
      { "Consumer", "Retail", 400.0 },
      { "Enterprise", "Online", 150.0 },
      { "Enterprise", "Retail", 300.0 },
      { "Partner", "Online", 120.0 },
      { "Partner", "Retail", 200.0 },
      { "Public", "Online", 80.0 },
      { "Public", "Retail", 100.0 },
   };
}
