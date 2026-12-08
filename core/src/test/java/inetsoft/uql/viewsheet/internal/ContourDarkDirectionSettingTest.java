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

import inetsoft.graph.aesthetic.*;
import inetsoft.report.internal.graph.ChangeChartTypeProcessor;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Issue #83363, Requirement 2: what sets, keeps, clears and never sets a contour's saved
 * darkDirection, and how it is stored. The id in each test's name or comment is the issue's
 * criterion; expected values are the issue's.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ContourDarkDirectionSettingTest {
   /** R2.3: the JVM-computed id of LinearColorFrameWrapper at epic-74519 51babf0eaf. */
   private static final long BASE_SERIAL_VERSION_UID = 6405274542751241028L;

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
   }

   // R2.1 / AC24: written only when true, read with a false default, class name stays Teal
   @Test
   void r2XmlRoundTrip() throws Exception {
      TealColorFrameWrapper flagged = new TealColorFrameWrapper();
      flagged.setDarkDirection(true);
      String xml = xml(flagged);
      assertTrue(xml.contains("classname=\"inetsoft.graph.aesthetic.TealColorFrame\""), xml);
      assertTrue(xml.contains("darkDirection=\"true\""), xml);
      assertFalse(xml.contains("Reversed"), xml);
      LinearColorFrameWrapper parsed = parse(xml);
      assertInstanceOf(TealColorFrameWrapper.class, parsed);
      assertTrue(parsed.isDarkDirection());
      assertFalse(parsed.isAuthorRamp());

      String plain = xml(new TealColorFrameWrapper());
      assertFalse(plain.contains("darkDirection"), plain);
      assertFalse(parse(plain).isDarkDirection());

      // R2.6: an older build's XML (no attribute) reads false
      assertFalse(parse("<legendFrame classname=\"inetsoft.graph.aesthetic.TealColorFrame\" " +
                        "changed=\"false\"></legendFrame>").isDarkDirection());
   }

   // R2.2: part of equality, copied by clone
   @Test
   void r2EqualityAndClone() {
      TealColorFrameWrapper flagged = new TealColorFrameWrapper();
      flagged.setDarkDirection(true);
      TealColorFrameWrapper plain = new TealColorFrameWrapper();
      assertNotEquals(flagged, plain);
      assertFalse(flagged.equalsContent(plain));

      TealColorFrameWrapper copy = (TealColorFrameWrapper) flagged.clone();
      assertTrue(copy.isDarkDirection());
      assertEquals(flagged, copy);
      assertTrue(flagged.equalsContent(copy));
   }

   // R2.3: serialVersionUID pinned to the value before this change; a serialized flag survives
   @Test
   void r2SerialVersionUidIsPinned() throws Exception {
      assertEquals(BASE_SERIAL_VERSION_UID,
                   ObjectStreamClass.lookup(LinearColorFrameWrapper.class).getSerialVersionUID());

      TealColorFrameWrapper flagged = new TealColorFrameWrapper();
      flagged.setDarkDirection(true);
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(flagged);
      }

      try(ObjectInputStream in = new ObjectInputStream(
         new ByteArrayInputStream(bytes.toByteArray())))
      {
         assertTrue(((LinearColorFrameWrapper) in.readObject()).isDarkDirection());
      }
   }

   // Req 2 sets: a type change into a contour (copyToContour's new wrapper), light and dark
   @Test
   void setsOnATypeChangeIntoAContour() {
      for(VizMark mark : new VizMark[] { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         for(int type : new int[] { GraphTypes.CHART_SCATTER_CONTOUR,
            GraphTypes.CHART_MAP_CONTOUR })
         {
            ChartInfo info = process(barInfo(), GraphTypes.CHART_BAR, type, VizContext.of(mark));
            assertSeeded(info, true, mark + " " + type);
         }
      }
   }

   // Req 2 sets: fixColorFrame seeds a contour whose frame is not linear
   @Test
   void setsWhenFixColorFrameSeedsTheRamp() {
      VSChartInfo info = barInfo();
      info.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      assertInstanceOf(StaticColorFrame.class, info.getColorFrame(), "premise: a static frame");
      ChartInfo processed = process(info, GraphTypes.CHART_SCATTER_CONTOUR,
                                    GraphTypes.CHART_SCATTER_CONTOUR,
                                    VizContext.of(VizMark.MODERN_DARK));
      assertSeeded(processed, true, "fixColorFrame");
   }

   // Req 2 never: report charts (LEGACY) and a classic chart are born on Blues without it
   @Test
   void neverSetsOnLegacyOrClassic() {
      ChartInfo info = process(barInfo(), GraphTypes.CHART_BAR, GraphTypes.CHART_SCATTER_CONTOUR,
                               VizContext.LEGACY);
      assertInstanceOf(BluesColorFrameWrapper.class, info.getColorFrameWrapper());
      assertFalse(((LinearColorFrameWrapper) info.getColorFrameWrapper()).isDarkDirection());
   }

   // Req 2 never: setStampsDarkDirection(false), and setChartStyle (a runtime chartStyle script)
   @Test
   void neverSetsWithStampingOffOrFromAChartStyleScript() {
      VSChartInfo bar = barInfo();
      ChangeChartTypeProcessor processor = new ChangeChartTypeProcessor(
         GraphTypes.CHART_BAR, GraphTypes.CHART_SCATTER_CONTOUR, false, false, null, bar, true,
         null, VizContext.of(VizMark.MODERN_DARK));
      processor.setStampsDarkDirection(false);
      assertSeeded(processor.process(), false, "stamping off");

      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(barInfo());
      info.setChartDescriptor(new ChartDescriptor());
      info.setVizMark(VizMark.MODERN_DARK);
      info.setChartStyle(GraphTypes.CHART_SCATTER_CONTOUR);
      assertSeeded(info.getVSChartInfo(), false, "setChartStyle");
   }

   // Req 2 keeps: a change between scatter contour and contour map reuses the wrapper
   @Test
   void keepsBetweenScatterContourAndContourMap() {
      for(boolean flag : new boolean[] { true, false }) {
         VSChartInfo info = contourInfo(flag);
         ColorFrameWrapper wrapper = info.getColorFrameWrapper();
         ChartInfo map = process(info, GraphTypes.CHART_SCATTER_CONTOUR,
                                 GraphTypes.CHART_MAP_CONTOUR, VizContext.of(VizMark.MODERN_DARK));
         assertSame(wrapper, map.getColorFrameWrapper());
         assertEquals(flag, ((LinearColorFrameWrapper) map.getColorFrameWrapper())
            .isDarkDirection());
      }
   }

   // Req 2 keeps: the same-type processor callers (date comparison)
   @Test
   void keepsOnSameTypeProcessing() {
      for(boolean flag : new boolean[] { true, false }) {
         ChartInfo info = process(contourInfo(flag), GraphTypes.CHART_SCATTER_CONTOUR,
                                  GraphTypes.CHART_SCATTER_CONTOUR,
                                  VizContext.of(VizMark.MODERN_DARK));
         assertSeeded(info, flag, "same type " + flag);
      }
   }

   // Req 2 clears: a type change away (a static frame), also the switch to Auto; back sets again
   @Test
   void clearsOnATypeChangeAwayAndSetsAgainOnTheWayBack() {
      VizContext dark = VizContext.of(VizMark.MODERN_DARK);
      ChartInfo bar = process(contourInfo(true), GraphTypes.CHART_SCATTER_CONTOUR,
                              GraphTypes.CHART_BAR, dark);
      assertInstanceOf(StaticColorFrame.class, bar.getColorFrame());

      ChartInfo auto = process(contourInfo(true), GraphTypes.CHART_SCATTER_CONTOUR,
                               GraphTypes.CHART_AUTO, dark);
      assertInstanceOf(StaticColorFrame.class, auto.getColorFrame());

      ChartInfo back = process(bar, GraphTypes.CHART_BAR, GraphTypes.CHART_SCATTER_CONTOUR, dark);
      assertSeeded(back, true, "back to contour");
   }

   // AC18: Modernize (Keep my formatting) on classic contours: Teal with the setting; an author
   // ramp, edge alpha and levels kept; marked content not touched
   @Test
   void ac18ModernizeSetsOnUnmarkedContours() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly classic = contour(vs, "Classic", new BluesColorFrameWrapper());
      classic.getChartDescriptor().getPlotDescriptor().setContourEdgeAlpha(0.5);
      classic.getChartDescriptor().getPlotDescriptor().setContourLevels(6);
      AmberColorFrameWrapper amber = new AmberColorFrameWrapper();
      amber.setAuthorRamp(true);
      ChartVSAssembly author = contour(vs, "Author", amber);
      ChartVSAssembly marked = contour(vs, "Marked", new TealColorFrameWrapper());
      marked.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);

      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertTrue(VizModernizeUtil.modernize(vs) > 0, "premise: modernize ran");

      assertSeeded(classic.getVSChartInfo(), true, "classic contour");
      assertEquals(0.5, classic.getChartDescriptor().getPlotDescriptor().getContourEdgeAlpha());
      assertEquals(6, classic.getChartDescriptor().getPlotDescriptor().getContourLevels());
      assertSame(AmberColorFrame.class, author.getVSChartInfo().getColorFrame().getClass());
      assertFalse(((LinearColorFrameWrapper) author.getVSChartInfo().getColorFrameWrapper())
                     .isDarkDirection());
      assertSeeded(marked.getVSChartInfo(), false, "marked content is not touched");
   }

   // AC18: under a light gate the setting is set too
   @Test
   void ac18ModernizeUnderALightGateSetsToo() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly classic = contour(vs, "Classic", new BluesColorFrameWrapper());
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      VizModernizeUtil.modernize(vs);
      assertEquals(VizMark.MODERN_LIGHT, classic.getVSAssemblyInfo().getVizMark());
      assertSeeded(classic.getVSChartInfo(), true, "light gate");
   }

   // AC21: the switch sets it on every contour whose mark changes; not on one already on the
   // target mark, nor inside an embedded dashboard
   @Test
   void ac21DarkSwitch() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly light = contour(vs, "Light", new TealColorFrameWrapper());
      light.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      ChartVSAssembly already = contour(vs, "Already", new TealColorFrameWrapper());
      already.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);

      Viewsheet embedded = new Viewsheet();
      embedded.getVSAssemblyInfo().setName("EmbeddedVS");
      ChartVSAssembly inner = contour(embedded, "Inner", new TealColorFrameWrapper());
      inner.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      vs.addAssembly(embedded);

      VizModernizeUtil.applyMark(vs, VizMark.MODERN_DARK);
      assertSeeded(light.getVSChartInfo(), true, "light to dark");
      assertSeeded(already.getVSChartInfo(), false, "already on the target mark");
      assertSeeded(inner.getVSChartInfo(), false, "inside an embedded dashboard");

      // dark to light keeps the Teal (and its setting); back to dark draws reversed again
      VizModernizeUtil.applyMark(vs, VizMark.MODERN_LIGHT);
      assertSeeded(light.getVSChartInfo(), true, "dark to light");
   }

   // AC19: Reset all gives every contour the default Teal with the setting, an author ramp
   // included; edge alpha and levels kept
   @Test
   void ac19ResetAll() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
      TealColorFrameWrapper authorTeal = new TealColorFrameWrapper();
      authorTeal.setAuthorRamp(true);
      ChartVSAssembly teal = contour(vs, "AuthorTeal", authorTeal);
      AmberColorFrameWrapper amber = new AmberColorFrameWrapper();
      amber.setAuthorRamp(true);
      ChartVSAssembly other = contour(vs, "Amber", amber);
      other.getChartDescriptor().getPlotDescriptor().setContourEdgeAlpha(0.4);
      other.getChartDescriptor().getPlotDescriptor().setContourLevels(5);

      VizModernizeUtil.resetToModern(vs);
      assertSeeded(teal.getVSChartInfo(), true, "author Teal");
      assertSeeded(other.getVSChartInfo(), true, "author Amber");
      assertEquals(0.4, other.getChartDescriptor().getPlotDescriptor().getContourEdgeAlpha());
      assertEquals(5, other.getChartDescriptor().getPlotDescriptor().getContourLevels());
   }

   // AC20: Revert makes the default Teal Blues; the setting goes with it; an author Teal is kept
   @Test
   void ac20Revert() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly seeded = contour(vs, "Seeded", seededTeal(true));
      seeded.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
      TealColorFrameWrapper authorTeal = new TealColorFrameWrapper();
      authorTeal.setAuthorRamp(true);
      ChartVSAssembly author = contour(vs, "Author", authorTeal);
      author.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);

      VizModernizeUtil.revert(vs);
      assertNull(seeded.getVSAssemblyInfo().getVizMark());
      assertInstanceOf(BluesColorFrameWrapper.class, seeded.getVSChartInfo().getColorFrameWrapper());
      assertFalse(((LinearColorFrameWrapper) seeded.getVSChartInfo().getColorFrameWrapper())
                     .isDarkDirection());
      assertSame(TealColorFrame.class, author.getVSChartInfo().getColorFrame().getClass());
      assertTrue(((LinearColorFrameWrapper) author.getVSChartInfo().getColorFrameWrapper())
                    .isAuthorRamp());
   }

   // Req 2 keeps: copyInputDataInfo carries the setting (it is part of equality); copyViewInfo,
   // the view half, leaves the target's own value alone in both directions
   @Test
   void keepsThroughCopyInputDataInfo() {
      ChartVSAssemblyInfo target = new ChartVSAssemblyInfo();
      target.setVSChartInfo(contourInfo(false));
      ChartVSAssemblyInfo source = new ChartVSAssemblyInfo();
      source.setVSChartInfo(contourInfo(true));
      target.copyInputDataInfo(source, 0);
      assertSeeded(target.getVSChartInfo(), true, "copyInputDataInfo");

      ChartVSAssemblyInfo unflagged = new ChartVSAssemblyInfo();
      unflagged.setVSChartInfo(contourInfo(false));
      ChartVSAssemblyInfo flagged = new ChartVSAssemblyInfo();
      flagged.setVSChartInfo(contourInfo(true));
      flagged.copyViewInfo(unflagged, false);
      assertSeeded(flagged.getVSChartInfo(), true, "copyViewInfo keeps a set value");

      ChartVSAssemblyInfo view = new ChartVSAssemblyInfo();
      view.setVSChartInfo(contourInfo(false));
      view.copyViewInfo(source, false);
      assertSeeded(view.getVSChartInfo(), false, "copyViewInfo grants nothing");
   }

   // Req 2 keeps / AC22: a density change (reseed, not a transition) neither stamps nor clears it
   @Test
   void keepsThroughADensityChange() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
      ChartVSAssembly flagged = contour(vs, "Flagged", seededTeal(true));
      flagged.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
      ChartVSAssembly unflagged = contour(vs, "Unflagged", seededTeal(false));
      unflagged.getVSAssemblyInfo().setVizMark(VizMark.MODERN_DARK);
      ChartVSAssembly light = contour(vs, "Light", seededTeal(false));
      light.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);

      assertTrue(VizModernizeUtil.reseed(vs) > 0, "premise: reseed ran");
      assertSeeded(flagged.getVSChartInfo(), true, "a flagged contour stays flagged");
      assertSeeded(unflagged.getVSChartInfo(), false, "an unflagged contour stays unflagged");
      assertSeeded(light.getVSChartInfo(), false, "a light unflagged contour stays unflagged");
   }

   // Req 2 keeps: a saved chart (Save As, deploy, undo checkpoints) carries the setting
   @Test
   void keepsThroughTheChartXml() throws Exception {
      VSChartInfo info = contourInfo(true);
      StringWriter out = new StringWriter();
      info.writeXML(new PrintWriter(out, true));
      Document doc = Tool.parseXML(new StringReader(out.toString()));
      VSChartInfo parsed = VSChartInfo.createVSChartInfo(doc.getDocumentElement());
      assertSeeded(parsed, true, "chart XML");
   }

   private static void assertSeeded(ChartInfo info, boolean dark, String msg) {
      assertInstanceOf(TealColorFrameWrapper.class, info.getColorFrameWrapper(), msg);
      assertSame(TealColorFrame.class, info.getColorFrame().getClass(), msg);
      LinearColorFrameWrapper wrapper = (LinearColorFrameWrapper) info.getColorFrameWrapper();
      assertFalse(wrapper.isAuthorRamp(), msg);
      assertEquals(dark, wrapper.isDarkDirection(), msg);
   }

   private static ChartInfo process(ChartInfo info, int from, int to, VizContext ctx) {
      return new ChangeChartTypeProcessor(from, to, null, info, ctx).process();
   }

   private static TealColorFrameWrapper seededTeal(boolean dark) {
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

   private static VSChartInfo contourInfo(boolean dark) {
      VSChartInfo info = barInfo();
      info.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      info.setColorFrameWrapper(seededTeal(dark));
      return info;
   }

   private static ChartVSAssembly contour(Viewsheet vs, String name, ColorFrameWrapper ramp) {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.getVSAssemblyInfo().initDefaultFormat();
      VSChartInfo info = barInfo();
      info.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      info.setColorFrameWrapper(ramp);
      chart.setVSChartInfo(info);
      vs.addAssembly(chart);
      return chart;
   }

   private static String xml(VisualFrameWrapper wrapper) {
      StringWriter out = new StringWriter();
      wrapper.writeXML(new PrintWriter(out, true));
      return out.toString();
   }

   private static LinearColorFrameWrapper parse(String xml) throws Exception {
      Document doc = Tool.parseXML(new StringReader(xml));
      Element elem = doc.getDocumentElement();
      return (LinearColorFrameWrapper) VisualFrameWrapper.createVisualFrame(elem);
   }
}
