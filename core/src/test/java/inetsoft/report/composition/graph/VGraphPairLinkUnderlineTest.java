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

import inetsoft.graph.VGraph;
import inetsoft.graph.coord.Coordinate;
import inetsoft.graph.guide.VLabel;
import inetsoft.graph.guide.axis.Axis;
import inetsoft.report.Hyperlink;
import inetsoft.report.StyleFont;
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
 * Bug #83490 (T4): the same chart with a hyperlinked dimension, marked modern versus classic. The
 * VGraphPair passes its modern flag to GraphUtil.processHyperlink, so the axis labels the axis
 * tiles draw carry no underline in the modern look (criteria 0a, 1a) and all of them in the
 * classic look (0e, 11).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("core")
@Tag("integration")
class VGraphPairLinkUnderlineTest {
   @Test
   void aModernChartsAxisLabelsAreNotUnderlined() throws Exception {
      VGraph vgraph = pair(VizMark.MODERN_LIGHT, "ModernLinked").getExpandedVGraph();

      assertTrue(labels(vgraph) > 0, "premise: the axis has labels");
      assertEquals(0, underlined(vgraph));
   }

   @Test
   void aClassicChartsAxisLabelsAreAllUnderlined() throws Exception {
      VGraph vgraph = pair(null, "ClassicLinked").getExpandedVGraph();

      assertTrue(labels(vgraph) > 0, "premise: the axis has labels");
      assertEquals(labels(vgraph), underlined(vgraph));
   }

   private VGraphPair pair(VizMark mark, String name) throws Exception {
      ViewsheetSandbox box = vsResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
      Viewsheet vs = box.getViewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.setSourceInfo(
         (SourceInfo) ((TableVSAssembly) vs.getAssembly(TABLE)).getSourceInfo().clone());
      VSChartInfo info = chart.getVSChartInfo();
      VSChartDimensionRef type = new VSChartDimensionRef(
         new ColumnRef(new AttributeRef(null, "type")));
      type.setGroupColumnValue("type");
      type.setHyperlink(new Hyperlink("http://example.org/", Hyperlink.WEB_LINK));
      info.addXField(type);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      info.addYField(agg);
      chart.getChartInfo().setVizMark(mark);
      vs.addAssembly(chart);
      return box.getVGraphPair(name, true, null);
   }

   private static int labels(VGraph vgraph) {
      int n = 0;

      for(Axis axis : vgraph.getAxesAt(Coordinate.BOTTOM_AXIS)) {
         n += axis.getLabels().length;
      }

      return n;
   }

   private static int underlined(VGraph vgraph) {
      int n = 0;

      for(Axis axis : vgraph.getAxesAt(Coordinate.BOTTOM_AXIS)) {
         for(VLabel label : axis.getLabels()) {
            n += label.getFont() instanceof StyleFont &&
               (((StyleFont) label.getFont()).getStyle() & StyleFont.UNDERLINE) != 0 ? 1 : 0;
         }
      }

      return n;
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
}
