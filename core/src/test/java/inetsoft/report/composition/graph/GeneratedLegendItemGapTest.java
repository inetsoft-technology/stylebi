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
import inetsoft.graph.GraphConstants;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.guide.legend.LegendItem;
import inetsoft.graph.internal.GTool;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The generator gives a modern chart's top and bottom legends the density's legend gap after each
 * entry; a classic chart keeps equal columns.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class GeneratedLegendItemGapTest {
   @Test
   void aModernChartTakesTheDensitysLegendGap() {
      assertEquals(12, generate(VizMark.MODERN_LIGHT, "dense", GraphConstants.TOP)
         .createEGraph().getLegendItemGap());
      assertEquals(16, generate(VizMark.MODERN_LIGHT, "compact", GraphConstants.TOP)
         .createEGraph().getLegendItemGap());
      assertEquals(20, generate(VizMark.MODERN_LIGHT, "comfortable", GraphConstants.TOP)
         .createEGraph().getLegendItemGap());
      assertEquals(16, generate(VizMark.MODERN_DARK, "compact", GraphConstants.BOTTOM)
         .createEGraph().getLegendItemGap());
   }

   @Test
   void aClassicChartKeepsTheColumns() {
      for(int layout : new int[] { GraphConstants.TOP, GraphConstants.BOTTOM }) {
         assertEquals(0, generate(null, "compact", layout).createEGraph().getLegendItemGap());
      }
   }

   @Test
   void aModernTopRowSpacesItsEntriesByTheGap() {
      List<LegendItem> row = items(generate(VizMark.MODERN_LIGHT, "compact", GraphConstants.TOP));

      for(int i = 0; i + 1 < row.size(); i++) {
         assertEquals(16, row.get(i + 1).getSymbolX() - labelEnd(row.get(i)), 0.01,
                      "after " + row.get(i).getLabel());
      }
   }

   @Test
   void aModernTopRowEntryKeepsItsPaddingInsideItsBounds() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         List<LegendItem> row = items(generate(mark, "compact", GraphConstants.TOP));

         for(int i = 0; i < row.size(); i++) {
            LegendItem item = row.get(i);
            assertEquals(item.getSymbolX() - 2, item.getBounds().getX(), 0.01,
                         mark + ": room before " + item.getLabel() + "'s swatch");

            // the last entry's padding stops at the legend's edge
            if(i + 1 < row.size()) {
               assertEquals(labelEnd(item) + 5, item.getBounds().getMaxX(), 0.01,
                            mark + ": padding after " + item.getLabel());
            }
         }
      }
   }

   @Test
   void aModernSideLegendKeepsItsColumns() {
      List<LegendItem> items = items(generate(VizMark.MODERN_LIGHT, "compact", GraphConstants.RIGHT));
      double width = items.get(0).getBounds().getWidth();

      for(LegendItem item : items) {
         assertEquals(width, item.getBounds().getWidth(), 0.01, item.getLabel());
         assertEquals(item.getBounds().getX(), item.getSymbolX(), 0.01, item.getLabel());
      }
   }

   @Test
   void aClassicTopLegendKeepsItsEntriesAtTheirSwatch() {
      for(LegendItem item : items(generate(null, "compact", GraphConstants.TOP))) {
         assertEquals(item.getBounds().getX(), item.getSymbolX(), 0.01, item.getLabel());
      }
   }

   private static double labelEnd(LegendItem item) {
      for(int i = 0; i < item.getVisualCount(); i++) {
         if(item.getVisual(i) instanceof VLabel label) {
            return label.getBounds().getX() +
               GTool.stringWidth(new String[] { label.getText() }, label.getFont());
         }
      }

      return fail("no label in " + item);
   }

   // the legend entries, top row first, left to right
   private static List<LegendItem> items(GraphGenerator generator) {
      EGraph graph = generator.createEGraph();
      VGraph vg = Plotter.getPlotter(graph).plotAndLayout(generator.getData(), 0, 0, 400, 240);
      assertEquals(1, vg.getLegendGroup().getLegendCount(), "premise: one legend");
      Legend legend = vg.getLegendGroup().getLegend(0);
      List<LegendItem> result = new ArrayList<>();

      for(int j = 0; j < legend.getVisualCount(); j++) {
         if(legend.getVisual(j) instanceof LegendItem item) {
            result.add(item);
         }
      }

      result.sort(Comparator.comparingDouble((LegendItem i) -> -i.getBounds().getY())
                     .thenComparingDouble(i -> i.getBounds().getX()));
      assertEquals(3, result.size());
      return result;
   }

   // a line chart of Total by Year, coloured by three regions of different lengths
   private static GraphGenerator generate(VizMark mark, String density, int layout) {
      List<Object[]> rows = new ArrayList<>();
      rows.add(new Object[] { "Year", "Region", "Total" });

      for(String year : new String[] { "2020", "2021" }) {
         for(String region : new String[] { "North", "Southeast", "West" }) {
            rows.add(new Object[] { year, region, 10.0 * region.length() });
         }
      }

      VSChartAggregateRef total = new VSChartAggregateRef();
      total.setDataRef(new BaseField("Total"));
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setMultiStyles(false);
      cinfo.setChartType(GraphTypes.CHART_LINE);
      cinfo.setRTChartType(GraphTypes.CHART_LINE);
      cinfo.addXField(new VSChartDimensionRef(new BaseField("Year")));
      cinfo.addYField(total);
      VSAestheticRef color = new VSAestheticRef();
      color.setALLDataRef(new VSChartDimensionRef(new BaseField("Region")));
      color.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      cinfo.setColorField(color);
      cinfo.updateChartType(false);

      ChartDescriptor chartDesc = new ChartDescriptor();
      chartDesc.getLegendsDescriptor().setAuthorLayout(layout);
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity(density);
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(cinfo);
      assemblyInfo.setChartDescriptor(chartDesc);
      assemblyInfo.setVizMark(mark);
      assemblyInfo.setViewsheet(vs);

      return GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows.toArray(new Object[0][])),
         new VariableTable(), null, XSourceInfo.NONE, null);
   }
}
