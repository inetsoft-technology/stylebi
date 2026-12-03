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
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A marked candle split into rows by a Y dimension scales each row to its own prices; the shared
 * range is a plain field, so the author's value is kept by its flag.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CandleSharedRangeSeedTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   // ---- the seed --------------------------------------------------------------------------

   @Test
   void aMarkedCandleWithYPanelsScalesEachPanel() {
      gateOn();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[] { "Ticker" });
      assertNotNull(info.getVizMark(), "premise: the chart is marked");

      AxisDescriptor axis = info.getVSChartInfo().getAxisDescriptor();
      assertFalse(axis.isSharedRange());
      assertFalse(axis.isUserSharedRange(), "a seed, not the author");
   }

   @Test
   void aMarkedCandleWithoutAPanelKeepsTheSharedRange() {
      gateOn();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[0]);

      assertTrue(info.getVSChartInfo().getAxisDescriptor().isSharedRange());
   }

   @Test
   void aMarkedCandleWithXPanelsKeepsTheSharedRange() {
      gateOn();
      // panels side by side share the one value axis drawn on the left
      ChartVSAssemblyInfo info = candle(new String[] { "Ticker", "Day" }, new String[0]);
      assertTrue(info.getVSChartInfo().getAxisDescriptor().isSharedRange(), "X panels only");

      ChartVSAssemblyInfo grid = candle(new String[] { "Market", "Day" }, new String[] { "Ticker" });
      assertTrue(grid.getVSChartInfo().getAxisDescriptor().isSharedRange(), "X and Y panels");
   }

   @Test
   void aMarkedStockKeepsTheSharedRange() {
      gateOn();
      ChartVSAssemblyInfo info = chart(new StockVSChartInfo(), GraphTypes.CHART_STOCK,
                                       new String[] { "Day" }, new String[] { "Ticker" });

      assertTrue(info.getVSChartInfo().getAxisDescriptor().isSharedRange());
   }

   @Test
   void aClassicCandleKeepsTheSharedRange() {
      gateOff();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[] { "Ticker" });
      assertNull(info.getVizMark(), "premise: the chart is classic");

      AxisDescriptor axis = info.getVSChartInfo().getAxisDescriptor();
      assertTrue(axis.isSharedRange());
      assertFalse(axis.isUserSharedRange());
      assertFalse(xml(axis).contains("userSharedRange"), "a classic descriptor writes no flag");
   }

   @Test
   void aPanelDroppedOnAMarkedCandleIsSeeded() {
      gateOn();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[0]);
      assertTrue(info.getVSChartInfo().getAxisDescriptor().isSharedRange(), "premise: one panel");

      info.getVSChartInfo().addYField(dim("Ticker"));
      info.reseedIfResolvedTypeChanged();

      assertFalse(info.getVSChartInfo().getAxisDescriptor().isSharedRange());
   }

   @Test
   void removingThePanelSharesTheRangeAgain() {
      gateOn();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[] { "Ticker" });
      assertFalse(info.getVSChartInfo().getAxisDescriptor().isSharedRange(), "premise: seeded");

      info.getVSChartInfo().removeYField(0);
      info.reseedIfResolvedTypeChanged();

      assertTrue(info.getVSChartInfo().getAxisDescriptor().isSharedRange());
   }

   @Test
   void aScriptsRuntimeCopyIsSeededAndAnAuthoredOneKept() {
      gateOn();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[0]);
      VSChartInfo cinfo = info.getVSChartInfo();
      // a copy made as a script makes it
      AxisDescriptor copied = cinfo.getAxisDescriptor().clone();
      cinfo.setRTAxisDescriptor(copied);

      cinfo.addYField(dim("Ticker"));
      info.reseedIfResolvedTypeChanged();
      assertFalse(copied.isSharedRange(), "the runtime copy the render prefers");

      AxisDescriptor authored = cinfo.getAxisDescriptor().clone();
      authored.setAuthorSharedRange(true);
      cinfo.setRTAxisDescriptor(authored);
      cinfo.removeYField(0);
      info.reseedIfResolvedTypeChanged();
      cinfo.addYField(dim("Ticker"));
      info.reseedIfResolvedTypeChanged();

      assertFalse(cinfo.getAxisDescriptor().isSharedRange(), "premise: the per-type seed ran");
      assertTrue(authored.isSharedRange(), "a script's value");
   }

   // ---- the author wins -----------------------------------------------------------------

   @Test
   void anAuthorsSharedRangeSurvivesTheSeed() {
      gateOn();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[0]);
      info.getVSChartInfo().getAxisDescriptor().setAuthorSharedRange(true);

      info.getVSChartInfo().addYField(dim("Ticker"));
      info.reseedIfResolvedTypeChanged();

      assertTrue(info.getVSChartInfo().getAxisDescriptor().isSharedRange());
   }

   @Test
   void anAuthorsRangeOffSurvivesModernizeAndRevert() {
      gateOff();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[0]);
      AxisDescriptor axis = info.getVSChartInfo().getAxisDescriptor();
      axis.setAuthorSharedRange(false);

      modernize(info);
      assertFalse(axis.isSharedRange(), "Modernize");
      revert(info);
      assertFalse(axis.isSharedRange(), "Revert");
   }

   @Test
   void anOldFilesRangeOffSurvivesModernizeAndRevert() throws Exception {
      gateOff();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[] { "Ticker" });
      info.getVSChartInfo().getAxisDescriptor().setSharedRange(false);
      String xml = xml(info);
      String old = xml.replaceAll("\\s+userSharedRange=\"[a-z]*\"", "");
      assertNotEquals(xml, old, "premise: the range wrote its flag");

      ChartVSAssemblyInfo loaded = parse(old);

      modernize(loaded);
      assertFalse(loaded.getVSChartInfo().getAxisDescriptor().isSharedRange(), "Modernize");
      revert(loaded);
      assertFalse(loaded.getVSChartInfo().getAxisDescriptor().isSharedRange(), "Revert");
   }

   // ---- Revert ----------------------------------------------------------------------------

   @Test
   void modernizeThenRevertRestoresTheSharedRange() {
      gateOff();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[] { "Ticker" });
      AxisDescriptor axis = info.getVSChartInfo().getAxisDescriptor();
      String before = xml(axis);

      // the switch is on while Modernize runs (#83075: a gate-off org renders a marked chart classic)
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      modernize(info);
      assertFalse(axis.isSharedRange(), "premise: Modernize split the range");
      revert(info);

      assertTrue(axis.isSharedRange());
      assertFalse(axis.isUserSharedRange());
      assertEquals(before, xml(axis), "the classic descriptor's bytes");
   }

   @Test
   void aSavedSeedStillRevertsAfterAReload() throws Exception {
      gateOn();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[] { "Ticker" });

      ChartVSAssemblyInfo loaded = parse(xml(info));
      AxisDescriptor axis = loaded.getVSChartInfo().getAxisDescriptor();
      assertFalse(axis.isSharedRange(), "premise: the seed travelled");
      assertFalse(axis.isUserSharedRange(), "and stayed the seed's");

      revert(loaded);

      assertTrue(axis.isSharedRange());
   }

   // ---- Modernize and the reset copy ------------------------------------------------------

   @Test
   void modernizeClearsAnAuthorsSharedRangeAsResidue() {
      Viewsheet vs = sheet();
      ChartVSAssemblyInfo info = candleOn(vs);
      AxisDescriptor axis = info.getVSChartInfo().getAxisDescriptor();
      // ticked back on, the classic value
      axis.setAuthorSharedRange(true);

      VizModernizeUtil.modernize(vs);

      assertNotNull(info.getVizMark(), "premise: Modernize marked the chart");
      assertFalse(axis.isUserSharedRange(), "the classic value is residue");
      assertFalse(axis.isSharedRange(), "and the seed takes it");
   }

   @Test
   void modernizeKeepsAnAuthorsRangeOff() {
      Viewsheet vs = sheet();
      ChartVSAssemblyInfo info = candleOn(vs);
      info.getVSChartInfo().getAxisDescriptor().setAuthorSharedRange(false);
      info.getVSChartInfo().removeYField(0);

      VizModernizeUtil.modernize(vs);

      AxisDescriptor axis = info.getVSChartInfo().getAxisDescriptor();
      assertTrue(axis.isUserSharedRange());
      assertFalse(axis.isSharedRange());
   }

   @Test
   void theResetCopyHandsTheRangeBackToTheSeed() {
      Viewsheet vs = sheet();
      ChartVSAssemblyInfo info = candleOn(vs);
      AxisDescriptor axis = info.getVSChartInfo().getAxisDescriptor();
      axis.setAuthorSharedRange(true);

      VizModernizeUtil.resetToModern(vs);

      AxisDescriptor after = info.getVSChartInfo().getAxisDescriptor();
      assertFalse(after.isUserSharedRange());
      assertFalse(after.isSharedRange());
   }

   @Test
   void theSharedRangeIsAResidueEligibleSlot() {
      gateOn();
      ChartVSAssemblyInfo info = candle(new String[] { "Day" }, new String[] { "Ticker" });
      AxisDescriptor axis = info.getVSChartInfo().getAxisDescriptor();
      axis.setAuthorSharedRange(true);

      ChromeSlot slot = info.chromeSlots().stream()
         .filter(s -> s.key().equals("chart:axis:sharedRange")).findFirst().orElseThrow();
      assertTrue(slot.isAuthorSet(info));
      assertTrue(slot.residueEligible());
      assertEquals(true, slot.authorValue(info));

      slot.clearAuthor(info);
      assertFalse(axis.isUserSharedRange());
      assertTrue(axis.isSharedRange(), "the range is left to the next seed");
   }

   // ---- harness -----------------------------------------------------------------------------

   private static void gateOn() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
   }

   private static void gateOff() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
   }

   // a classic sheet the gate then opens on
   private static Viewsheet sheet() {
      gateOff();
      Viewsheet vs = new Viewsheet();
      gateOn();
      return vs;
   }

   // a classic candle with Y panels on the sheet
   private static ChartVSAssemblyInfo candleOn(Viewsheet vs) {
      gateOff();
      ChartVSAssembly assembly = new ChartVSAssembly(vs, "Chart1");
      assembly.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(assembly);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      bind(info, new CandleVSChartInfo(), GraphTypes.CHART_CANDLE, new String[] { "Day" },
           new String[] { "Ticker" });
      gateOn();
      assertNull(info.getVizMark(), "premise: the candle is classic");
      assertTrue(info.getVSChartInfo().getAxisDescriptor().isSharedRange(), "premise: shared");
      return info;
   }

   private static ChartVSAssemblyInfo candle(String[] x, String[] y) {
      return chart(new CandleVSChartInfo(), GraphTypes.CHART_CANDLE, x, y);
   }

   private static ChartVSAssemblyInfo chart(VSChartInfo cinfo, int type, String[] x, String[] y) {
      ChartVSAssembly assembly = new ChartVSAssembly(new Viewsheet(), "Chart1");
      assembly.getVSAssemblyInfo().initDefaultFormat();
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) assembly.getVSAssemblyInfo();
      bind(info, cinfo, type, x, y);
      return info;
   }

   private static void bind(ChartVSAssemblyInfo info, VSChartInfo cinfo, int type, String[] x,
                            String[] y)
   {
      cinfo.setChartType(type);

      for(String name : x) {
         cinfo.addXField(dim(name));
      }

      for(String name : y) {
         cinfo.addYField(dim(name));
      }

      info.setVSChartInfo(cinfo);
      info.seedChromeDefaults(VizContext.of(info));
   }

   private static void modernize(ChartVSAssemblyInfo info) {
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.seedChromeDefaults(VizContext.of(info));
   }

   private static void revert(ChartVSAssemblyInfo info) {
      info.setVizMark(null);
      info.seedChromeDefaults(VizContext.of(info));
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new AttributeRef(null, name));
      dim.setDataType(XSchema.STRING);
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static String xml(AxisDescriptor axis) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      axis.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private static String xml(ChartVSAssemblyInfo info) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      info.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private static ChartVSAssemblyInfo parse(String xml) throws Exception {
      ChartVSAssemblyInfo restored = new ChartVSAssemblyInfo();
      restored.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return restored;
   }
}
