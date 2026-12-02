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
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.graph.LegendsDescriptor;
import inetsoft.util.css.CSSDictionary;
import inetsoft.web.graph.handler.ChartRegionHandler;
import inetsoft.web.vswizard.handler.SyncChartHandler;
import inetsoft.web.vswizard.model.recommender.VSTemporaryInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The stored flag that lets a marked chart draw its date-comparison legend by the modern rules
 * (rows F1-F7, D6-D8, D12): only a deliberate restyle sets it, nothing clears it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SeededComparisonLegendTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
      CSSDictionary.resetDictionaryCache();
   }

   // D6: a plain attribute, always written, absent reads false
   @Test
   void theAttributeIsAlwaysWrittenAndAbsentReadsFalse() throws Exception {
      LegendsDescriptor legends = new LegendsDescriptor();
      assertFalse(legends.isSeededComparisonLegend());
      assertTrue(xml(legends).contains("seededComparisonLegend=\"false\""));

      legends.setSeededComparisonLegend(true);
      String saved = xml(legends);
      assertTrue(saved.contains("seededComparisonLegend=\"true\""));

      LegendsDescriptor read = new LegendsDescriptor();
      read.parseXML(parse(saved));
      assertTrue(read.isSeededComparisonLegend(), "F7: a saved true reads back true");

      LegendsDescriptor old = new LegendsDescriptor();
      old.parseXML(parse(saved.replace(" seededComparisonLegend=\"true\"", "")));
      assertFalse(old.isSeededComparisonLegend(), "F1b: a file without the attribute is false");
   }

   // D6, F7: clone keeps it; equalsContent sees it
   @Test
   void cloneKeepsTheFlagAndEqualsContentComparesIt() {
      LegendsDescriptor legends = new LegendsDescriptor();
      legends.setSeededComparisonLegend(true);
      LegendsDescriptor copy = (LegendsDescriptor) legends.clone();
      assertTrue(copy.isSeededComparisonLegend());
      assertTrue(legends.equalsContent(copy));

      copy.setSeededComparisonLegend(false);
      assertFalse(legends.equalsContent(copy));
   }

   // F1a, I1: every creation path runs initDefaultFormat, gate on or off
   @Test
   void aChartCreatedThroughInitDefaultFormatHasTheFlag() {
      assertTrue(flag(newChart(new Viewsheet(), "Chart1")));

      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertTrue(flag(newChart(new Viewsheet(), "Chart1")));
   }

   // F7: a clone of the assembly info keeps the flag, false as well as true
   @Test
   void anAssemblyCloneKeepsTheFlag() {
      ChartVSAssemblyInfo info = newChart(new Viewsheet(), "Chart1");
      assertTrue(flag((ChartVSAssemblyInfo) info.clone()));

      legends(info).setSeededComparisonLegend(false);
      assertFalse(flag((ChartVSAssemblyInfo) info.clone()));
   }

   // F2a, F2b: Modernize flags each chart it moves into a mark, never one already marked
   @Test
   void modernizeFlagsOnlyTheChartsItMoves() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssemblyInfo classic = legacyChart(vs, "Classic");
      ChartVSAssemblyInfo marked = legacyChart(vs, "Marked");
      marked.setVizMark(VizMark.MODERN_LIGHT);

      modernizeViaGate(vs);

      assertTrue(flag(classic), "F2a");
      assertFalse(flag(marked), "F2b");
   }

   // F3a: a mark switch flags every chart it moves into a modern mark
   @Test
   void aModeOrDarkSwitchFlagsTheChartsItMoves() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssemblyInfo light = legacyChart(vs, "Light");
      light.setVizMark(VizMark.MODERN_LIGHT);
      ChartVSAssemblyInfo dark = legacyChart(vs, "Dark");
      dark.setVizMark(VizMark.MODERN_DARK);

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK);

      assertTrue(flag(light), "moved light to dark");
      assertFalse(flag(dark), "already dark: not moved");

      Viewsheet vs2 = new Viewsheet();
      ChartVSAssemblyInfo classic = legacyChart(vs2, "Classic");
      VizModernizeUtil.applyMark(vs2, VizMark.MODERN_LIGHT);
      assertTrue(flag(classic), "classic to modern through the Viewsheet Options mark change");
   }

   // F3b, F5: a move to classic (Revert) writes nothing
   @Test
   void aMoveToClassicWritesNothing() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssemblyInfo unflagged = legacyChart(vs, "Unflagged");
      unflagged.setVizMark(VizMark.MODERN_LIGHT);
      ChartVSAssemblyInfo flagged = legacyChart(vs, "Flagged");
      flagged.setVizMark(VizMark.MODERN_LIGHT);
      legends(flagged).setSeededComparisonLegend(true);

      VizModernizeUtil.revert(vs);

      assertNull(unflagged.getVizMark(), "premise: reverted");
      assertFalse(flag(unflagged));
      assertTrue(flag(flagged), "the flag stays, inert while unmarked");
   }

   // F4: Reset all flags every chart of the sheet it runs on (the copy)
   @Test
   void resetAllFlagsEveryChart() {
      Viewsheet vs = new Viewsheet();
      ChartVSAssemblyInfo marked = legacyChart(vs, "Marked");
      marked.setVizMark(VizMark.MODERN_LIGHT);
      ChartVSAssemblyInfo classic = legacyChart(vs, "Classic");
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");

      VizModernizeUtil.resetToModern(vs);

      assertTrue(flag(marked));
      assertTrue(flag(classic));
   }

   // F5: density change, a restore re-seed, a legend move re-seed and a type re-seed leave it
   @Test
   void reseedsThatAreNotARestyleNeitherSetNorClear() {
      for(boolean before : new boolean[] { false, true }) {
         Viewsheet vs = new Viewsheet();
         ChartVSAssemblyInfo info = legacyChart(vs, "Chart1");
         info.setVizMark(VizMark.MODERN_LIGHT);
         legends(info).setSeededComparisonLegend(before);

         SreeEnv.setProperty("viewsheet.density", "comfortable");
         VizModernizeUtil.reseed(vs);
         assertEquals(before, flag(info), "density change");

         VizModernizeUtil.reseedAfterRestore(info);
         assertEquals(before, flag(info), "restore re-seed (open, refresh, bookmark)");

         legends(info).setLayout(LegendsDescriptor.IN_PLACE);
         info.reseedLegendPlacement();
         info.reseedLegendTitles();
         assertEquals(before, flag(info), "legend move, show legends");

         info.getVSChartInfo().setChartType(inetsoft.uql.viewsheet.graph.GraphTypes.CHART_LINE);
         info.getVSChartInfo().updateChartType(false);
         info.reseedIfResolvedTypeChanged();
         assertEquals(before, flag(info), "chart type change");

         SreeEnv.setProperty("viewsheet.density", null);
      }
   }

   // F6a, D8: a bookmark taken before the chart was flagged leaves it flagged
   @Test
   void aBookmarkRestoreNeverChangesTheFlag() throws Exception {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(chart);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      legends(info).setSeededComparisonLegend(false);
      String unflaggedState = writeState(chart);
      assertTrue(unflaggedState.contains("seededComparisonLegend=\"false\""),
                 "premise: the state carries the descriptor");

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK);
      assertTrue(flag(info), "premise: the switch flagged it");
      ChartDescriptor before = info.getChartDescriptor();

      chart.parseState(parse(unflaggedState));

      assertNotSame(before, info.getChartDescriptor(), "premise: the restore installed a new one");
      assertTrue(flag(info), "F6a: the restore keeps the flag");

      // and a restore never sets it
      String flaggedState = writeState(chart);
      legends(info).setSeededComparisonLegend(false);
      chart.parseState(parse(flaggedState));
      assertFalse(flag(info));
   }

   // I2: the wizard's chart is born flagged; closing a wizard edit gives it the original's flag
   @Test
   void aWizardEditKeepsTheOriginalsFlag() {
      for(boolean original : new boolean[] { false, true }) {
         Viewsheet vs = new Viewsheet();
         ChartVSAssemblyInfo from = newChart(vs, "Chart1");
         legends(from).setSeededComparisonLegend(original);
         ChartVSAssemblyInfo wizard = newChart(vs, "Wizard");
         assertTrue(flag(wizard), "premise: the wizard's chart is created flagged");

         new SyncChartHandler(new ChartRegionHandler()).syncChart(
            new VSTemporaryInfo(), (ChartVSAssembly) vs.getAssembly("Chart1"),
            (ChartVSAssembly) vs.getAssembly("Wizard"), false, false);

         assertEquals(original, flag(wizard));
      }
   }

   // D12: false only for a modern top or bottom legend
   @Test
   void legendTitleVisibleTruthTable() {
      int[] layouts = { LegendsDescriptor.TOP, LegendsDescriptor.BOTTOM, LegendsDescriptor.LEFT,
                        LegendsDescriptor.RIGHT, LegendsDescriptor.IN_PLACE };

      for(int layout : layouts) {
         boolean topOrBottom = layout == LegendsDescriptor.TOP ||
            layout == LegendsDescriptor.BOTTOM;
         assertTrue(VSChartChromeDefaults.legendTitleVisible(VizContext.LEGACY, layout));
         assertTrue(VSChartChromeDefaults.legendTitleVisible(
            VizContext.of((VizMark) null), layout));
         assertEquals(!topOrBottom, VSChartChromeDefaults.legendTitleVisible(
            VizContext.of(VizMark.MODERN_LIGHT), layout), "light " + layout);
         assertEquals(!topOrBottom, VSChartChromeDefaults.legendTitleVisible(
            VizContext.of(VizMark.MODERN_DARK), layout), "dark " + layout);
      }
   }

   private static ChartVSAssemblyInfo newChart(Viewsheet vs, String name) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(chart);
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   // a chart as a file saved before the flag existed loads it: unmarked and unflagged
   private static ChartVSAssemblyInfo legacyChart(Viewsheet vs, String name) {
      ChartVSAssemblyInfo info = newChart(vs, name);
      info.setVizMark(null);
      legends(info).setSeededComparisonLegend(false);
      return info;
   }

   private static LegendsDescriptor legends(ChartVSAssemblyInfo info) {
      return info.getChartDescriptor().getLegendsDescriptor();
   }

   private static boolean flag(ChartVSAssemblyInfo info) {
      return legends(info).isSeededComparisonLegend();
   }

   private static void modernizeViaGate(Viewsheet vs) {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "false");

      try {
         VizModernizeUtil.modernize(vs);
      }
      finally {
         SreeEnv.setProperty("viewsheet.modernVisualization", null);
         SreeEnv.setProperty("viewsheet.darkMode", null);
      }
   }

   private static String xml(LegendsDescriptor legends) {
      StringWriter sw = new StringWriter();
      legends.writeXML(new PrintWriter(sw));
      return sw.toString();
   }

   // a bookmark writes and parses its state with runtime true
   private static String writeState(ChartVSAssembly chart) {
      StringWriter sw = new StringWriter();
      chart.writeState(new PrintWriter(sw), true);
      return sw.toString();
   }

   private static Element parse(String xml) throws Exception {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      Document doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes()));
      return doc.getDocumentElement();
   }
}
