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
package inetsoft.uql.viewsheet.internal;

import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The seed leaves a Y measure that sits beside an X measure on the slot it was stored on: the
 * Y-side colour pick applies to new drops only.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class YMeasureSlotSeedTest {
   private static final Color LEGACY_1 = new Color(0x518DB9);
   private static final Color LEGACY_2 = new Color(0xB9DBF4);
   private static final Color MODERN_1 = new Color(0x0490FF);
   private static final Color MODERN_2 = new Color(0xFF5A35);
   private static final Color DARK_2 = new Color(0xFF8367);

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
      VSChartPaletteDefaults.clearMemo();
   }

   // a modern chart saved with its Y measure on slot two, opened again
   @Test
   void aSavedModernYMeasureOnSlotTwoKeepsIt() {
      Point p = point(MODERN_1, MODERN_2);
      p.info.setVizMark(VizMark.MODERN_LIGHT);

      p.info.seedChromeDefaults(VizContext.of(p.info));

      assertEquals(MODERN_1, frame(p.x).getDefaultColor());
      assertEquals(MODERN_2, frame(p.y).getDefaultColor());
   }

   @Test
   void modernizingAClassicXFirstChartKeepsTheYMeasureOnSlotTwo() {
      Point p = point(LEGACY_1, LEGACY_2);

      p.info.seedChromeDefaults(VizContext.ofTransition(null, VizMark.MODERN_LIGHT));

      assertEquals(MODERN_1, frame(p.x).getDefaultColor());
      assertEquals(MODERN_2, frame(p.y).getDefaultColor());
   }

   @Test
   void modernizingToDarkKeepsTheYMeasureOnTheDarkSlotTwo() {
      Point p = point(LEGACY_1, LEGACY_2);

      p.info.seedChromeDefaults(VizContext.ofTransition(null, VizMark.MODERN_DARK));

      assertEquals(DARK_2, frame(p.y).getDefaultColor());
   }

   private record Point(ChartVSAssemblyInfo info, VSChartAggregateRef x, VSChartAggregateRef y) {
   }

   private static Point point(Color x, Color y) {
      ChartVSAssemblyInfo info = newChart();
      DefaultVSChartInfo chart = new DefaultVSChartInfo();
      chart.setChartType(GraphTypes.CHART_POINT);
      VSChartAggregateRef xref = agg("Price", x);
      VSChartAggregateRef yref = agg("Units", y);
      chart.addXField(xref);
      chart.addYField(yref);
      info.setVSChartInfo(chart);
      return new Point(info, xref, yref);
   }

   private static StaticColorFrameWrapper frame(ChartAggregateRef ref) {
      return (StaticColorFrameWrapper) ref.getColorFrameWrapper();
   }

   private static VSChartAggregateRef agg(String name, Color color) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new AttributeRef(null, name));
      agg.setColumnValue(name);
      agg.setFormula(AggregateFormula.SUM);
      frame(agg).setDefaultColor(color);
      return agg;
   }

   private static ChartVSAssemblyInfo newChart() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }
}
