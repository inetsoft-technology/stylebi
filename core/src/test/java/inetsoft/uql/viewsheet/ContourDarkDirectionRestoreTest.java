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
package inetsoft.uql.viewsheet;

import inetsoft.graph.aesthetic.TealColorFrame;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Issue #83363, Requirement 2 "State restores" and AC23: a restore neither grants nor removes the
 * dark direction of a live seeded Teal; on a live author ramp or a live non-contour the restored
 * state's own value stands. Bookmarks (Viewsheet.parseState(elem, true)), snapshots and the
 * embedded refresh (Viewsheet.parseState(elem)) and the home bookmark all reach
 * ChartVSAssembly.parseStateContent through the assembly's parseState.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ContourDarkDirectionRestoreTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
   }

   // AC23: a bookmark taken before a re-modernize opens with the live (reversed) setting
   @Test
   void ac23BookmarkKeepsTheLiveSettingOnASeededTeal() throws Exception {
      Viewsheet state = sheet(contourInfo(teal(false)));
      Viewsheet live = sheet(contourInfo(teal(true)));
      live.parseState(stateOf(state), true);
      assertDark(live, true, "bookmark: live flagged, state unflagged");

      Viewsheet live2 = sheet(contourInfo(teal(false)));
      live2.parseState(stateOf(sheet(contourInfo(teal(true)))), true);
      assertDark(live2, false, "bookmark: live unflagged, state flagged");
   }

   // AC23: a snapshot and the embedded refresh restore through Viewsheet.parseState(elem)
   @Test
   void ac23SnapshotAndEmbeddedRefreshKeepTheLiveSetting() throws Exception {
      Viewsheet live = sheet(contourInfo(teal(true)));
      live.parseState(stateOf(sheet(contourInfo(teal(false)))));
      assertDark(live, true, "snapshot: live flagged");

      Viewsheet live2 = sheet(contourInfo(teal(false)));
      live2.parseState(stateOf(sheet(contourInfo(teal(true)))));
      assertDark(live2, false, "snapshot: live unflagged");
   }

   // AC23: the home bookmark save and any other assembly-level restore
   @Test
   void ac23AssemblyRestoreKeepsTheLiveSetting() throws Exception {
      Viewsheet live = sheet(contourInfo(teal(true)));
      Viewsheet state = sheet(contourInfo(teal(false)));
      ChartVSAssembly chart = (ChartVSAssembly) live.getAssembly("Chart1");
      chart.parseState(assemblyStateOf((ChartVSAssembly) state.getAssembly("Chart1")));
      assertDark(live, true, "assembly restore");
   }

   // AC23: on a live author ramp the restored state's own value stands
   @Test
   void ac23LiveAuthorRampLetsTheStateStand() throws Exception {
      AmberColorFrameWrapper amber = new AmberColorFrameWrapper();
      amber.setAuthorRamp(true);
      Viewsheet live = sheet(contourInfo(amber));
      live.parseState(stateOf(sheet(contourInfo(teal(true)))), true);
      assertDark(live, true, "live author Amber, state flagged");

      TealColorFrameWrapper authorTeal = teal(true);
      authorTeal.setAuthorRamp(true);
      Viewsheet live2 = sheet(contourInfo(authorTeal));
      live2.parseState(stateOf(sheet(contourInfo(teal(false)))), true);
      assertDark(live2, false, "live author Teal, state unflagged");
   }

   // AC23: on a live non-contour the restored state's own value stands
   @Test
   void ac23LiveNonContourLetsTheStateStand() throws Exception {
      VSChartInfo bar = barInfo();
      Viewsheet live = sheet(bar);
      assertInstanceOf(StaticColorFrameWrapper.class, bar.getColorFrameWrapper(),
                       "premise: a non-contour holds a static frame");
      live.parseState(stateOf(sheet(contourInfo(teal(true)))), true);
      assertDark(live, true, "live bar, state flagged contour");
   }

   private static void assertDark(Viewsheet vs, boolean dark, String msg) {
      VSChartInfo info = ((ChartVSAssembly) vs.getAssembly("Chart1")).getVSChartInfo();
      assertInstanceOf(TealColorFrameWrapper.class, info.getColorFrameWrapper(), msg);
      assertSame(TealColorFrame.class, info.getColorFrame().getClass(), msg);
      assertEquals(dark, ((LinearColorFrameWrapper) info.getColorFrameWrapper())
         .isDarkDirection(), msg);
   }

   private static Element stateOf(Viewsheet vs) throws Exception {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      vs.writeState(writer, true);
      writer.flush();
      return Tool.parseXML(new StringReader(out.toString())).getDocumentElement();
   }

   private static Element assemblyStateOf(ChartVSAssembly chart) throws Exception {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      chart.writeState(writer, true);
      writer.flush();
      return Tool.parseXML(new StringReader(out.toString())).getDocumentElement();
   }

   // a dark dashboard with one chart on the table pt_500
   private static Viewsheet sheet(VSChartInfo cinfo) {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_DARK);
      info.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "pt_500"));
      info.setVSChartInfo(cinfo);
      vs.addAssembly(chart);
      return vs;
   }

   private static TealColorFrameWrapper teal(boolean dark) {
      TealColorFrameWrapper wrapper = new TealColorFrameWrapper();
      wrapper.setDarkDirection(dark);
      return wrapper;
   }

   private static VSChartInfo barInfo() {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_BAR);
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("Item");
      dim.setDataType(XSchema.STRING);
      info.addXField(dim);
      VSChartAggregateRef aggr = new VSChartAggregateRef();
      aggr.setColumnValue("Units");
      aggr.setFormula(AggregateFormula.SUM);
      info.addYField(aggr);
      return info;
   }

   private static VSChartInfo contourInfo(ColorFrameWrapper ramp) {
      VSChartInfo info = barInfo();
      info.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      info.setColorFrameWrapper(ramp);
      return info;
   }
}
