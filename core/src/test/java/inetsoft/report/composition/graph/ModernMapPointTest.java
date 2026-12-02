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
import inetsoft.graph.aesthetic.ColorFrame;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.PointElement;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearSizeFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.TealColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A point on a map keeps today's alpha and colour under the modern mark. The colour frame
 * the element has when the modern point rules run is the map's GeoColorFrame, which is neither
 * a static nor a categorical frame, so the opaque-point rule does not match it, and
 * MapGenerator.fixColorFrame replaces the frame afterwards without any darkening.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernMapPointTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void aMapPointKeepsItsAlphaAndColourWhateverItsBinding() {
      for(boolean colored : new boolean[] { false, true }) {
         for(boolean sized : new boolean[] { false, true }) {
            PointElement modern = point(VizMark.MODERN_LIGHT, colored, sized);
            PointElement classic = point(null, colored, sized);
            String binding = "colored " + colored + " sized " + sized;

            assertEquals(0.8, ((Number) modern.getHint(GraphElement.HINT_ALPHA)).doubleValue(),
                         1e-9, binding);
            assertEquals(((Number) classic.getHint(GraphElement.HINT_ALPHA)).doubleValue(),
                         ((Number) modern.getHint(GraphElement.HINT_ALPHA)).doubleValue(), 1e-9,
                         binding);
            assertEquals(((ColorFrame) classic.getColorFrame()).getBrightness(),
                         ((ColorFrame) modern.getColorFrame()).getBrightness(), 1e-9, binding);
         }
      }
   }

   // the point element of a city map, with or without a measure on Color or on Size
   private static PointElement point(VizMark mark, boolean colored, boolean sized) {
      VSMapInfo map = new VSMapInfo();
      map.setMeasureMapType("U.S.");
      VSChartGeoRef geo = new VSChartGeoRef(new AttributeRef(null, "City"));
      geo.setGroupColumnValue("City");
      geo.setDataType(XSchema.STRING);
      geo.getGeographicOption().setLayerValue("1001");
      map.addGeoField(geo);
      map.addRTGeoField(geo);
      map.setChartType(GraphTypes.CHART_MAP);
      VSChartAggregateRef var = new VSChartAggregateRef();
      var.setDataRef(new BaseField("Var"));
      var.setFormulaValue("Sum");

      if(colored) {
         VSAestheticRef color = new VSAestheticRef();
         color.setDataRef(var);
         color.setRTDataRef(var);
         color.setVisualFrameWrapper(new TealColorFrameWrapper());
         map.setColorField(color);
      }

      if(sized) {
         VSAestheticRef size = new VSAestheticRef();
         size.setDataRef(var);
         size.setRTDataRef(var);
         size.setVisualFrameWrapper(new LinearSizeFrameWrapper());
         map.setSizeField(size);
      }

      Object[][] rows = {
         { "City", "Sum(Var)" },
         { "California", 10.0 }, { "New York", 50.0 }, { "Texas", 90.0 },
      };
      ChartVSAssemblyInfo assemblyInfo = new ChartVSAssemblyInfo();
      assemblyInfo.setVSChartInfo(map);
      assemblyInfo.setChartDescriptor(new ChartDescriptor());
      assemblyInfo.setVizMark(mark);
      EGraph graph = GraphGenerator.getGenerator(
         assemblyInfo, null, new DefaultDataSet(rows), new VariableTable(), null,
         XSourceInfo.NONE, null).createEGraph();

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof PointElement elem) {
            return elem;
         }
      }

      return fail("premise: the map draws a point element");
   }
}
