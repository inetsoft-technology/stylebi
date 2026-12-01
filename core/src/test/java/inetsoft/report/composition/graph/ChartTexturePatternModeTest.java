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
import inetsoft.graph.aesthetic.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82588: the upright texture patterns are only for a modern (marked) chart. The chart's own
 * vizMark decides, on the final graph; a classic chart keeps the classic PATTERN_n textures.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("core")
@Tag("integration")
class ChartTexturePatternModeTest {
   @Test
   void aClassicChartKeepsTheClassicTextures() throws Exception {
      TextureFrame frame = textureFrame(pair(null));

      assertFalse(frame.isModernPatterns());
      assertSame(GTexture.PATTERN_3, frame.getTexture((Object) "probe"));
   }

   @Test
   void aModernChartDrawsTheUprightTextures() throws Exception {
      TextureFrame frame = textureFrame(pair(VizMark.MODERN_LIGHT));

      assertTrue(frame.isModernPatterns());
      assertSame(GTexture.modernOf(GTexture.PATTERN_3), frame.getTexture((Object) "probe"));
      assertNotSame(GTexture.PATTERN_3, frame.getTexture((Object) "probe"));
   }

   private static TextureFrame textureFrame(VGraphPair pair) {
      EGraph graph = pair.getEGraph();
      assertTrue(graph.getElementCount() > 0, "premise: the chart has an element");
      TextureFrame frame = graph.getElement(0).getTextureFrame();
      assertNotNull(frame, "premise: the element has the texture frame of the chart");
      // hand the frame a built-in texture, as a bound texture would be
      ((CategoricalTextureFrame) frame).setTexture("probe", GTexture.PATTERN_3);
      return frame;
   }

   private VGraphPair pair(VizMark mark) throws Exception {
      ViewsheetSandbox box = vsResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
      Viewsheet vs = box.getViewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(
         (SourceInfo) ((TableVSAssembly) vs.getAssembly(TABLE)).getSourceInfo().clone());
      VSChartInfo info = chart.getVSChartInfo();
      VSChartDimensionRef type = new VSChartDimensionRef(
         new ColumnRef(new AttributeRef(null, "type")));
      type.setGroupColumnValue("type");
      info.addXField(type);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      info.addYField(agg);
      chart.getChartInfo().setVizMark(mark);
      vs.addAssembly(chart);
      return box.getVGraphPair(CHART, true, null);
   }

   private static OpenViewsheetEvent openViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension vsResource = new RuntimeViewsheetExtension(openViewsheetEvent());

   private static final String TABLE = "TableView1";
   private static final String CHART = "ChartTexturePatternMode";
}
