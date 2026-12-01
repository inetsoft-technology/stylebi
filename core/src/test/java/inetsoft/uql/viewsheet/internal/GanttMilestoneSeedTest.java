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
import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A modern Gantt milestone takes the second palette slot, off the bars' colour, through
 * Modernize, a restore and a type change; Revert puts it back on the classic slot one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GanttMilestoneSeedTest {
   private static final Color LEGACY_1 = new Color(0x518DB9);
   private static final Color LEGACY_2 = new Color(0xB9DBF4);
   private static final Color MODERN_1 = new Color(0x0490FF);
   private static final Color MODERN_2 = new Color(0xFF5A35);
   private static final Color MODERN_3 = new Color(0x241C4F);
   private static final Color DARK_2 = new Color(0xFF8367);
   private static final Color AUTHOR = new Color(0x123456);

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
      VSChartPaletteDefaults.clearMemo();
   }

   @Test
   void modernizeMovesTheMilestoneToSlotTwo() {
      Gantt g = gantt(LEGACY_1, LEGACY_1);

      g.info.seedChromeDefaults(VizContext.ofTransition(null, VizMark.MODERN_LIGHT));

      assertEquals(MODERN_1, frame(g.start).getDefaultColor());
      assertEquals(MODERN_2, frame(g.milestone).getDefaultColor());
   }

   @Test
   void theRuntimeMilestoneMovesToo() {
      Gantt g = gantt(LEGACY_1, LEGACY_1);
      VSChartAggregateRef rtStart = agg("Start", LEGACY_1);
      VSChartAggregateRef rtMilestone = agg("Due", LEGACY_1);
      g.gantt.setRTStartField(rtStart);
      g.gantt.setRTMilestoneField(rtMilestone);

      g.info.seedChromeDefaults(VizContext.ofTransition(null, VizMark.MODERN_LIGHT));

      assertEquals(MODERN_1, frame(rtStart).getDefaultColor());
      assertEquals(MODERN_2, frame(rtMilestone).getDefaultColor());
   }

   // the viewer's re-seed of a Gantt saved before the rule
   @Test
   void aRestoreMovesAnEarlierModernMilestone() {
      Gantt g = gantt(MODERN_1, MODERN_1);
      g.info.setVizMark(VizMark.MODERN_LIGHT);

      g.info.seedChromeDefaults(VizContext.of(g.info));

      assertEquals(MODERN_1, frame(g.start).getDefaultColor());
      assertEquals(MODERN_2, frame(g.milestone).getDefaultColor());
   }

   @Test
   void aDarkMilestoneTakesTheDarkSlotTwo() {
      Gantt g = gantt(LEGACY_1, LEGACY_1);

      g.info.seedChromeDefaults(VizContext.ofTransition(null, VizMark.MODERN_DARK));

      assertEquals(DARK_2, frame(g.milestone).getDefaultColor());
   }

   @Test
   void aSwitchToDarkKeepsTheMilestoneOnSlotTwo() {
      Gantt g = gantt(MODERN_1, MODERN_2);
      g.info.setVizMark(VizMark.MODERN_DARK);

      g.info.seedChromeDefaults(VizContext.of(g.info));

      assertEquals(DARK_2, frame(g.milestone).getDefaultColor());
   }

   @Test
   void theMilestoneSkipsTheSlotTheAuthorGaveTheBars() {
      Gantt g = gantt(LEGACY_1, LEGACY_1);
      frame(g.start).setUserColor(MODERN_2);

      g.info.seedChromeDefaults(VizContext.ofTransition(null, VizMark.MODERN_LIGHT));

      assertEquals(MODERN_3, frame(g.milestone).getDefaultColor());
   }

   @Test
   void anAuthorMilestoneColourStillDraws() {
      Gantt g = gantt(LEGACY_1, LEGACY_1);
      frame(g.milestone).setUserColor(AUTHOR);

      g.info.seedChromeDefaults(VizContext.ofTransition(null, VizMark.MODERN_LIGHT));

      assertEquals(AUTHOR, frame(g.milestone).getColor());
   }

   @Test
   void aMilestoneOffSlotOneIsLeftAlone() {
      Gantt g = gantt(MODERN_1, MODERN_3);
      g.info.setVizMark(VizMark.MODERN_LIGHT);

      g.info.seedChromeDefaults(VizContext.of(g.info));

      assertEquals(MODERN_3, frame(g.milestone).getDefaultColor());
   }

   @Test
   void aTypeChangeIntoAGanttMovesTheMilestone() {
      ChartVSAssemblyInfo info = newChart();
      info.getVSChartInfo().setChartType(GraphTypes.CHART_BAR);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.seedChromeDefaults(VizContext.of(info));
      Gantt g = gantt(info, MODERN_1, MODERN_1);

      info.reseedIfResolvedTypeChanged();

      assertEquals(MODERN_2, frame(g.milestone).getDefaultColor());
   }

   @Test
   void revertPutsTheMilestoneBackOnTheClassicSlotOne() {
      Gantt g = gantt(LEGACY_1, LEGACY_1);
      g.info.setVizMark(VizMark.MODERN_LIGHT);
      g.info.seedChromeDefaults(VizContext.ofTransition(null, VizMark.MODERN_LIGHT));

      g.info.setVizMark(null);
      g.info.seedChromeDefaults(VizContext.ofTransition(null, null));

      assertEquals(LEGACY_1, frame(g.start).getDefaultColor());
      assertEquals(LEGACY_1, frame(g.milestone).getDefaultColor());
   }

   @Test
   void aRevertedDarkMilestoneComesBackToo() {
      Gantt g = gantt(LEGACY_1, LEGACY_1);
      g.info.seedChromeDefaults(VizContext.ofTransition(null, VizMark.MODERN_DARK));

      g.info.seedChromeDefaults(VizContext.ofTransition(null, null));

      assertEquals(LEGACY_1, frame(g.milestone).getDefaultColor());
   }

   @Test
   void aClassicGanttsXmlIsUnchanged() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");

      for(Color milestone : new Color[] { LEGACY_1, LEGACY_2 }) {
         Gantt g = gantt(LEGACY_1, milestone);
         String before = writeXml(g.info);

         g.info.seedChromeDefaults(VizContext.of(g.info));

         assertEquals(before, writeXml(g.info));
         assertEquals(milestone, frame(g.milestone).getDefaultColor());
      }
   }

   private record Gantt(ChartVSAssemblyInfo info, GanttVSChartInfo gantt,
                        VSChartAggregateRef start, VSChartAggregateRef milestone)
   {
   }

   private static Gantt gantt(Color start, Color milestone) {
      return gantt(newChart(), start, milestone);
   }

   private static Gantt gantt(ChartVSAssemblyInfo info, Color start, Color milestone) {
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      gantt.setChartType(GraphTypes.CHART_GANTT);
      VSChartAggregateRef startRef = agg("Start", start);
      VSChartAggregateRef milestoneRef = agg("Due", milestone);
      gantt.setStartField(startRef);
      gantt.setEndField(agg("End", start));
      gantt.setMilestoneField(milestoneRef);
      info.setVSChartInfo(gantt);
      return new Gantt(info, gantt, startRef, milestoneRef);
   }

   private static StaticColorFrameWrapper frame(ChartAggregateRef ref) {
      return (StaticColorFrameWrapper) ref.getColorFrameWrapper();
   }

   private static VSChartAggregateRef agg(String name, Color color) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new AttributeRef(null, name));
      agg.setColumnValue(name);
      agg.setFormula(AggregateFormula.NONE);
      frame(agg).setDefaultColor(color);
      return agg;
   }

   private static ChartVSAssemblyInfo newChart() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   private static String writeXml(ChartVSAssemblyInfo info) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      info.writeXML(writer);
      writer.flush();
      return buf.toString();
   }
}
