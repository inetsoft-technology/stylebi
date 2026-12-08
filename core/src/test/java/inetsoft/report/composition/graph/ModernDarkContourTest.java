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
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.guide.form.DensityForm;
import inetsoft.graph.scale.LogScale;
import inetsoft.graph.scale.Scale;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.CompositeValue;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.VSCSSFormat;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.uql.viewsheet.internal.*;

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
import static org.mockito.Mockito.*;

/**
 * Issue #83363: a flagged modern dark contour draws the shipped Teal stops in reverse, at render
 * only. Every expected colour, alpha and contrast is the issue's design value (Requirement 1, AC1
 * to AC8); the id in each test's name or comment is the issue's criterion. Band lists are nested
 * composites with per-layer 8-bit rounding; the card, land and region contrast rows use the
 * unrounded composite, the Excel and black-page rows the per-layer rounding (criteria note N2).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernDarkContourTest {
   // surfaces, issue "How to read values"
   private static final Color CARD_DARK = new Color(0x313034);
   private static final Color CARD_LIGHT = new Color(0xECEBE9);
   private static final Color LAND_DARK = new Color(0x4A484F);
   private static final Color REGION_DARK = new Color(0x3A5371);
   private static final Color EXCEL_DARK = new Color(0x252428);
   private static final Color BLACK_PAGE = new Color(0x1A1A1A);

   // Requirement 1, fill and alpha rows
   private static final int[] FILLS = {
      0x355D59, 0x376F6A, 0x36807B, 0x33918B, 0x37A29A, 0x4EB0A9, 0x6DBCB5, 0x8BC6C0, 0xA5CCC8,
      0xBCD2CF };
   private static final int[] ALPHAS = { 71, 91, 112, 132, 153, 173, 193, 214, 234, 255 };

   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
      SreeEnv.setProperty("webmap.service", null);
      SreeEnv.setProperty("mapbox.user", null);
      SreeEnv.setProperty("mapbox.token", null);
      SreeEnv.setProperty("mapbox.style", null);
      SreeEnv.setProperty("webmap.suspend.until", null);
      SreeEnv.setProperty("map.default.color", null);
   }

   // AC25 / R1.1-R1.3: ratio 0.1 gives #355D59 at alpha 71, ratio 1.0 #BCD2CF at alpha 255
   @Test
   void ac1FlaggedDarkScatterContourDrawsReversedTeal() {
      LinearColorFrame frame = contourFrame(scatter(flagged()));
      assertSame(ReversedTealColorFrame.class, frame.getClass());
      assertColor(0x355D59, 71, frame.getColor(0.1));
      assertColor(0xBCD2CF, 255, frame.getColor(1.0));
   }

   // R1.2, R1.3, R1.9: every fill and alpha of the ten levels, and no fill is #324B49
   @Test
   void r1FillsAndAlphasAreTheReversedShippedStops() {
      LinearColorFrame frame = contourFrame(scatter(flagged()));

      for(int i = 0; i < 10; i++) {
         Color c = frame.getColor((i + 1) / 10.0);
         assertColor(FILLS[i], ALPHAS[i], c);
         assertNotEquals(0x324B49, c.getRGB() & 0xFFFFFF, "L" + i);
      }
   }

   // R1.9: the reversed stops equal Teal(1 - t) channel for channel
   @Test
   void r1ReversedStopsEqualTealAtOneMinusT() {
      ReversedTealColorFrame reversed = new ReversedTealColorFrame();
      TealColorFrame teal = new TealColorFrame();

      for(int i = 0; i <= 20; i++) {
         double t = i / 20.0;
         assertEquals(teal.getColor(1 - t).getRGB(), reversed.getColor(t).getRGB(), "t " + t);
      }
   }

   // AC1 bands on the card; AC2 on the land; AC3 on a region with data; AC8 Excel backing
   @Test
   void ac1Ac2Ac3Ac8BandColoursAreNestedComposites() {
      LinearColorFrame frame = contourFrame(scatter(flagged()));
      assertBands(frame, CARD_DARK, 0x323D3E, 0x344F4E, 0x356562, 0x347C77, 0x36938C, 0x46A7A0,
                  0x64B7B0, 0x85C4BD, 0xA2CBC7, 0xBCD2CF);
      assertBands(frame, LAND_DARK, 0x444E52, 0x3F5A5B, 0x3B6B69, 0x377F7B, 0x37948E, 0x47A7A0,
                  0x64B7B0, 0x85C4BD, 0xA2CBC7, 0xBCD2CF);
      assertBands(frame, REGION_DARK, 0x39566A, 0x385F6A, 0x376D71, 0x35807E, 0x36948F,
                  0x46A7A1, 0x64B7B0, 0x85C4BD, 0xA2CBC7, 0xBCD2CF);
      assertBands(frame, EXCEL_DARK, 0x293436, 0x2E4949, 0x32615F, 0x337A76, 0x35928C,
                  0x46A6A0, 0x64B7B0, 0x85C4BD, 0xA2CBC7, 0xBCD2CF);
   }

   // Requirement 1 contrast rows (R1.4-R1.8), rising strictly (AC1-2)
   @Test
   void r1DesignContrastsRiseFromL0ToL9() {
      LinearColorFrame frame = contourFrame(scatter(flagged()));
      assertContrasts(exactContrasts(frame, 10, CARD_DARK),
                      1.16, 1.47, 1.97, 2.66, 3.54, 4.53, 5.56, 6.60, 7.45, 8.27);
      assertContrasts(exactContrasts(frame, 10, LAND_DARK),
                      1.05, 1.21, 1.49, 1.91, 2.48, 3.13, 3.83, 4.54, 5.12, 5.69);
      assertContrasts(exactContrasts(frame, 10, REGION_DARK),
                      1.02, 1.13, 1.36, 1.71, 2.19, 2.75, 3.36, 3.99, 4.50, 4.99);
      assertContrasts(roundedContrasts(frame, 10, EXCEL_DARK),
                      1.20, 1.59, 2.21, 3.07, 4.14, 5.30, 6.57, 7.81, 8.74, 9.74);
      assertContrasts(roundedContrasts(frame, 10, BLACK_PAGE),
                      1.23, 1.68, 2.41, 3.41, 4.67, 5.98, 7.41, 8.81, 9.87, 10.99);
   }

   // AC1-4: L0's design contrast is below the gridline colour's (#4A484F, 1.45)
   @Test
   void ac1L0IsBelowTheGridline() {
      double l0 = exactContrasts(contourFrame(scatter(flagged())), 10, CARD_DARK)[0];
      assertTrue(l0 < contrast(LAND_DARK, CARD_DARK), "L0 " + l0);
      assertEquals(1.45, round2(contrast(new Color(0x4A484F), CARD_DARK)));
   }

   // AC2 / AC3: a flagged dark contour map, with and without a polygon field
   @Test
   void ac2Ac3FlaggedDarkContourMapDrawsReversedTeal() {
      for(boolean polygon : new boolean[] { false, true }) {
         LinearColorFrame frame = contourFrame(map(flagged(), polygon));
         assertSame(ReversedTealColorFrame.class, frame.getClass(), "polygon " + polygon);
         assertColor(0x355D59, 71, frame.getColor(0.1));
         assertColor(0xBCD2CF, 255, frame.getColor(1.0));
      }
   }

   // R5.6 / AC17: an unflagged dark contour keeps today's direction, #324B49 at ratio 1.0
   @Test
   void r5UnflaggedDarkContourDrawsTodaysDirection() {
      LinearColorFrame frame = contourFrame(scatter(new TealColorFrameWrapper()));
      assertSame(TealColorFrame.class, frame.getClass());
      assertColor(0x324B49, 255, frame.getColor(1.0));

      LinearColorFrame map = contourFrame(map(new TealColorFrameWrapper(), false));
      assertSame(TealColorFrame.class, map.getClass());
   }

   // AC5: light keeps the frame; design values #D8E2E0 to #324B49, 1.11 to 7.88
   @Test
   void ac5LightKeepsItsFrame() {
      ChartVSAssemblyInfo info = scatter(flagged());
      info.setVizMark(VizMark.MODERN_LIGHT);
      LinearColorFrame frame = contourFrame(info);
      assertSame(TealColorFrame.class, frame.getClass());
      Color[] bands = roundedBands(frame, 10, CARD_LIGHT);
      assertEquals(0xD8E2E0, bands[0].getRGB() & 0xFFFFFF);
      assertEquals(0x324B49, bands[9].getRGB() & 0xFFFFFF);
      double[] c = exactContrasts(frame, 10, CARD_LIGHT);
      assertEquals(1.11, round2(c[0]));
      assertEquals(7.88, round2(c[9]));
   }

   // AC6 / AC15: author Teal, Amber, classic and a null mark keep their frame
   @Test
   void ac6Ac15AuthorRampsAndClassicKeepTheirFrame() {
      TealColorFrameWrapper author = flagged();
      author.setAuthorRamp(true);
      assertSame(TealColorFrame.class, contourFrame(scatter(author)).getClass(), "author Teal");

      AmberColorFrameWrapper amber = new AmberColorFrameWrapper();
      amber.setAuthorRamp(true);
      assertSame(AmberColorFrame.class, contourFrame(scatter(amber)).getClass(), "Amber");

      ChartVSAssemblyInfo classic = scatter(flagged());
      classic.setVizMark(null);
      assertSame(TealColorFrame.class, contourFrame(classic).getClass(), "classic");
   }

   // AC13: the brushing source draws the flat highlight, a brushing target draws Reds
   @Test
   void ac13BrushingKeepsItsFrames() {
      ChartVSAssemblyInfo source = spy(scatter(flagged()));
      ConditionList conds = new ConditionList();
      AssetCondition cond = new AssetCondition(XSchema.STRING);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue("A");
      conds.append(new ConditionItem(new ColumnRef(new AttributeRef(null, "Item")), cond, 0));
      doReturn(conds).when(source).getBrushConditionList(null, false);
      ColorFrame brushed = contourColors(generator(source, rows(), null));
      assertInstanceOf(StaticColorFrame.class, brushed);

      ColorFrame target = contourColors(generator(scatter(flagged()), rows(), rows()));
      assertSame(RedsColorFrame.class, target.getClass());
   }

   // AC4-1/2: default alphas; edge alpha 0, edge alpha 1 and plot alpha 0.6
   @Test
   void ac4OpacityOptions() {
      ChartVSAssemblyInfo edge0 = scatter(flagged());
      edge0.getChartDescriptor().getPlotDescriptor().setContourEdgeAlpha(0);
      double[] c0 = exactContrasts(contourFrame(edge0), 10, CARD_DARK);
      assertEquals(1.05, round2(c0[0]));
      assertEquals(8.27, round2(c0[9]));

      ChartVSAssemblyInfo edge1 = scatter(flagged());
      edge1.getChartDescriptor().getPlotDescriptor().setContourEdgeAlpha(1.0);
      LinearColorFrame frame1 = contourFrame(edge1);
      assertEquals(255, frame1.getColor(0.1).getAlpha(), "edge alpha 1.0 gives 255");
      double[] c1 = exactContrasts(frame1, 10, CARD_DARK);
      assertEquals(1.79, round2(c1[0]));
      assertEquals(8.27, round2(c1[9]));

      ChartVSAssemblyInfo plot6 = scatter(flagged());
      plot6.getChartDescriptor().getPlotDescriptor().setAlpha(0.6);
      double[] c6 = exactContrasts(contourFrame(plot6), 10, CARD_DARK);
      assertEquals(1.14, round2(c6[0]));
      assertEquals(7.60, round2(c6[9]));
   }

   // AC4-4 / R1.11: three levels on the dark card, 1.67 / 4.22 / 8.27, densest still #BCD2CF
   @Test
   void ac4FewerLevels() {
      LinearColorFrame frame = contourFrame(scatter(flagged()));
      assertContrasts(exactContrasts(frame, 3, CARD_DARK), 1.67, 4.22, 8.27);
      assertColor(0xBCD2CF, 255, frame.getColor(1.0));
   }

   // AC4-3: legend log and zero options keep applying (field, spec, option and a cloned scale)
   @Test
   void ac4LogAndZeroOptionsAreCopied() {
      TealColorFrame teal = new TealColorFrame();
      teal.setField("Units");
      LogScale log = new LogScale();
      teal.setScale(log);
      teal.setScaleOption(Scale.ZERO);

      ReversedTealColorFrame reversed = ReversedTealColorFrame.from(teal);
      assertEquals("Units", reversed.getField());
      assertSame(teal.getLegendSpec(), reversed.getLegendSpec());
      assertEquals(Scale.ZERO, reversed.getScaleOption());
      assertInstanceOf(LogScale.class, reversed.getScale());
      assertNotSame(log, reversed.getScale());
   }

   // AC24 / R1.13: the stored frame is untouched and the XML keeps the Teal class name
   @Test
   void ac24NoLeak() {
      TealColorFrameWrapper wrapper = flagged();
      ChartVSAssemblyInfo info = scatter(wrapper);
      TealColorFrame stored = (TealColorFrame) wrapper.getVisualFrame();
      contourFrame(info);

      assertSame(wrapper, info.getVSChartInfo().getColorFrameWrapper());
      assertSame(stored, wrapper.getVisualFrame());
      assertSame(TealColorFrame.class, stored.getClass());
      assertEquals(new TealColorFrame().getMinAlpha(), stored.getMinAlpha(),
                   "the alpha block wrote the render frame only");

      StringWriter out = new StringWriter();
      wrapper.writeXML(new PrintWriter(out, true));
      String xml = out.toString();
      assertTrue(xml.contains("classname=\"inetsoft.graph.aesthetic.TealColorFrame\""), xml);
      assertTrue(xml.contains("darkDirection=\"true\""), xml);
      assertFalse(xml.contains("Reversed"), xml);
   }

   // AC9-4: a script on graph reading the contour form's colour frame gets the reversed frame
   @Test
   void ac9TheFormCarriesTheReversedFrame() {
      ColorFrame colors = contourColors(generator(scatter(flagged()), rows(), null));
      assertEquals("inetsoft.graph.aesthetic.ReversedTealColorFrame", colors.getClass().getName());
   }

   // AC14: a colour-field Teal whose data crosses zero still diverges on a dark mark
   @Test
   void ac14ColourFieldTealCrossingZeroStillDiverges() {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_POINT);
      cinfo.setRTChartType(GraphTypes.CHART_POINT);
      cinfo.addXField(dim("State"));
      cinfo.addYField(agg("Total"));
      VSChartAggregateRef var = agg("Var");
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(var);
      color.setRTDataRef(var);
      color.setVisualFrameWrapper(new TealColorFrameWrapper());
      cinfo.setColorField(color);
      cinfo.updateChartType(false);
      ChartVSAssemblyInfo info = assembly(cinfo, VizMark.MODERN_DARK);
      Object[][] rows = {
         { "State", "Sum(Total)", "Sum(Var)" }, { "CA", 100.0, -0.2 }, { "NY", 200.0, 0.8 },
         { "TX", 300.0, 0.3 } };
      EGraph graph = generator(info, rows, null).createEGraph();
      VisualFrame frame = linear(graph.getElement(0).getColorFrame());
      assertInstanceOf(AutoDivergingColorFrame.class, frame);
      assertTrue(((AutoDivergingColorFrame) frame).isDiverging());
   }

   // the linear frame, inside a highlight composite if there is one
   private static VisualFrame linear(VisualFrame frame) {
      if(frame instanceof CompositeColorFrame) {
         CompositeColorFrame composite = (CompositeColorFrame) frame;

         for(int i = 0; i < composite.getFrameCount(); i++) {
            VisualFrame found = linear(composite.getFrame(i));

            if(found instanceof LinearColorFrame) {
               return found;
            }
         }
      }

      return frame;
   }

   // AC7a: a USER light plot background, a USER or CSS light card background keep today's way
   @Test
   void ac7aLightAuthorSurfacesKeepTodaysDirection() {
      ChartVSAssemblyInfo plot = scatter(flagged());
      plot.getChartDescriptor().getPlotDescriptor().setBackground(CARD_LIGHT);
      assertSame(TealColorFrame.class, contourFrame(plot).getClass(), "USER plot #ECEBE9");

      ChartVSAssemblyInfo card = scatter(flagged());
      card.getFormat().getUserDefinedFormat().setBackground(Color.WHITE);
      assertSame(TealColorFrame.class, contourFrame(card).getClass(), "USER card white");

      VSCompositeFormat css = new VSCompositeFormat();
      VSCSSFormat cssfmt = mock(VSCSSFormat.class);
      when(cssfmt.isBackgroundValueDefined()).thenReturn(true);
      when(cssfmt.getBackgroundValue()).thenReturn("" + (Color.WHITE.getRGB() & 0xFFFFFF));
      css.setCSSFormat(cssfmt);
      assertTrue(css.isAuthorBackground());
      assertFalse(draws(scatterInfo(), new ChartDescriptor(), css), "CSS card white");

      // design values: on #ECEBE9 1.11 to 7.88, on white 1.16 to 9.38 (today's Teal)
      LinearColorFrame teal = contourFrame(plot);
      double[] onCard = exactContrasts(teal, 10, CARD_LIGHT);
      assertEquals(1.11, round2(onCard[0]));
      assertEquals(7.88, round2(onCard[9]));
      double[] onWhite = exactContrasts(teal, 10, Color.WHITE);
      assertEquals(1.16, round2(onWhite[0]));
      assertEquals(9.38, round2(onWhite[9]));
   }

   // AC7b: a dark plot background draws the reversed ramp
   @Test
   void ac7bDarkPlotBackgroundDrawsReversed() {
      ChartVSAssemblyInfo plot = scatter(flagged());
      plot.getChartDescriptor().getPlotDescriptor().setBackground(CARD_DARK);
      assertSame(ReversedTealColorFrame.class, contourFrame(plot).getClass());
   }

   // AC7c: a light author land keeps today's direction, 1.04 to 6.22
   @Test
   void ac7cLightAuthorLandKeepsTodaysDirection() {
      ChartVSAssemblyInfo map = map(flagged(), false);
      map.getChartDescriptor().getPlotDescriptor().setEmptyColor(
         new Color(0xD6D2C8), CompositeValue.Type.USER);
      LinearColorFrame frame = contourFrame(map);
      assertSame(TealColorFrame.class, frame.getClass());
      double[] c = exactContrasts(frame, 10, new Color(0xD6D2C8));
      assertEquals(1.04, round2(c[0]));
      assertEquals(6.22, round2(c[9]));
   }

   // AC7d: translucent card and plot backgrounds are judged after flattening
   @Test
   void ac7dTranslucentSurfacesAreFlattened() {
      assertCardAlpha(20, 0x49494C, true, 5.66);
      assertCardAlpha(39, 0x747476, true, 2.94);
      assertCardAlpha(40, 0x777679, false, 2.08);
      assertCardAlpha(80, 0xD2D1D2, false, 6.16);

      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setBackground(new Color(255, 255, 255, 128),
                                             CompositeValue.Type.CSS);
      Color surface = DivergingRamps.contourSurface(scatterInfo(), desc, null, dark(), null);
      assertEquals(0x98989A, surface.getRGB() & 0xFFFFFF);
      assertFalse(DivergingRamps.drawsDarkDirection(flagged(), GraphTypes.CHART_SCATTER_CONTOUR,
                                                    dark(), surface));
      assertEquals(3.26, round2(contrast(new Color(0x324B49), surface)));
   }

   // AC7e: #767676 keeps today's direction (2.07), #757575 draws reversed (2.91); a card
   // background or land of the same colour decides the same way
   @Test
   void ac7eGreys() {
      Color keep = new Color(0x767676);
      Color flip = new Color(0x757575);

      for(Color grey : new Color[] { keep, flip }) {
         boolean reversed = grey == flip;
         ChartVSAssemblyInfo plot = scatter(flagged());
         plot.getChartDescriptor().getPlotDescriptor().setBackground(grey);
         assertEquals(reversed, contourFrame(plot) instanceof ReversedTealColorFrame, "plot");

         VSCompositeFormat card = new VSCompositeFormat();
         card.getUserDefinedFormat().setBackground(grey);
         assertEquals(reversed, draws(scatterInfo(), new ChartDescriptor(), card), "card");

         ChartDescriptor land = new ChartDescriptor();
         land.getPlotDescriptor().setEmptyColor(grey, CompositeValue.Type.USER);
         assertEquals(reversed, draws(mapInfo(), land, null), "land");
      }

      assertEquals(2.07, round2(contrast(new Color(0x324B49), keep)));
      assertEquals(2.91, round2(contrast(new Color(0xBCD2CF), flip)));
   }

   // AC7f: a light page under the default card tint follows the mark: reversed, 1.33 / 1.41
   @Test
   void ac7fDefaultCardTintFollowsTheMark() {
      ChartVSAssemblyInfo info = scatter(flagged());
      assertTrue(info.getFormat().isDefaultCardTint(), "premise: the seeded card tint");
      assertNull(DivergingRamps.contourSurface(info.getVSChartInfo(), info.getChartDescriptor(),
                                               info.getFormat(), dark(), null));
      assertSame(ReversedTealColorFrame.class, contourFrame(info).getClass());

      LinearColorFrame frame = contourFrame(info);
      assertEquals(1.33, round2(exactContrasts(frame, 10, CARD_LIGHT)[9]));
      assertEquals(1.41, round2(exactContrasts(frame, 10, new Color(0xF2F2F2))[9]));
   }

   // AC7 export substitutes: an opaque light card fill written into the DEFAULT tier (Excel's
   // card fill, PPT's tint over a light page) never decides
   @Test
   void ac7ExportSubstitutesNeverDecide() {
      VSCompositeFormat excel = new VSCompositeFormat();
      excel.getDefaultFormat().setBackground(Color.WHITE);
      assertFalse(excel.isAuthorBackground());
      assertTrue(draws(scatterInfo(), new ChartDescriptor(), excel), "Excel card fill");

      VSCompositeFormat ppt = new VSCompositeFormat();
      ppt.getDefaultFormat().setBackground(CARD_LIGHT);
      assertTrue(draws(scatterInfo(), new ChartDescriptor(), ppt), "PPT tint on a light page");
   }

   // AC7g: a configured web map follows the mark; no service, suspended or a facet read the land
   @Test
   void ac7gWebMap() {
      ChartDescriptor desc = new ChartDescriptor();
      desc.getPlotDescriptor().setWebMap(true);
      desc.getPlotDescriptor().setEmptyColor(new Color(0xD6D2C8), CompositeValue.Type.USER);
      VSMapInfo map = mapInfo();
      map.setFacet(false);

      assertEquals(new Color(0xD6D2C8),
                   DivergingRamps.contourSurface(map, desc, null, dark(), null), "no service");

      SreeEnv.setProperty("webmap.service", "mapbox");
      SreeEnv.setProperty("mapbox.user", "user");
      SreeEnv.setProperty("mapbox.token", "token");
      SreeEnv.setProperty("mapbox.style", "style");
      assertNull(DivergingRamps.contourSurface(map, desc, null, dark(), null), "configured");
      assertTrue(draws(map, desc, null));

      map.setFacet(true);
      assertNotNull(DivergingRamps.contourSurface(map, desc, null, dark(), null), "facet");
      map.setFacet(false);

      SreeEnv.setProperty("webmap.suspend.until", "" + (System.currentTimeMillis() + 3600000));
      assertNotNull(DivergingRamps.contourSurface(map, desc, null, dark(), null), "suspended");
   }

   // AC7h: the land decides; regions with data are not read
   @Test
   void ac7hMixedMapColours() {
      ChartVSAssemblyInfo lightLand = map(flagged(), true);
      lightLand.getChartDescriptor().getPlotDescriptor().setEmptyColor(
         new Color(0xD6D2C8), CompositeValue.Type.USER);
      assertSame(TealColorFrame.class, contourFrame(lightLand).getClass());
      assertEquals(1.19, round2(contrast(new Color(0x324B49), REGION_DARK)));

      SreeEnv.setProperty("map.default.color", "#A6D0F0");
      ChartVSAssemblyInfo darkLand = map(flagged(), true);
      assertSame(ReversedTealColorFrame.class, contourFrame(darkLand).getClass());
      assertEquals(1.03, round2(contrast(new Color(0xBCD2CF), new Color(0xA6D0F0))));
   }

   // AC7i: removing the light surface brings the reversed ramp back at the next draw
   @Test
   void ac7iRemovingTheLightSurface() {
      ChartVSAssemblyInfo info = scatter(flagged());
      info.getChartDescriptor().getPlotDescriptor().setBackground(CARD_LIGHT);
      assertSame(TealColorFrame.class, contourFrame(info).getClass());
      info.getChartDescriptor().getPlotDescriptor().setBackground(null, CompositeValue.Type.USER);
      assertSame(ReversedTealColorFrame.class, contourFrame(info).getClass());
   }

   // AC7j: a runtime plotBackground script moves the render (the RT descriptor) only
   @Test
   void ac7jRuntimeScriptMovesTheRender() {
      ChartVSAssemblyInfo info = scatter(flagged());
      ChartDescriptor rt = (ChartDescriptor) info.getChartDescriptor().clone();
      rt.getPlotDescriptor().setBackground(CARD_LIGHT);
      info.setRTChartDescriptor(rt);
      assertSame(TealColorFrame.class, contourFrame(info).getClass(), "script light plot");
      assertNull(info.getChartDescriptor().getPlotDescriptor().getBackground(),
                 "the design descriptor the editor reads is unchanged");

      ChartVSAssemblyInfo map = map(flagged(), false);
      ChartDescriptor mrt = (ChartDescriptor) map.getChartDescriptor().clone();
      mrt.getPlotDescriptor().setEmptyColor(new Color(0xD6D2C8), CompositeValue.Type.USER);
      map.setRTChartDescriptor(mrt);
      assertSame(TealColorFrame.class, contourFrame(map).getClass(), "script light land");
   }

   private static void assertCardAlpha(int percent, int flattened, boolean reversed,
                                       double core)
   {
      VSCompositeFormat card = new VSCompositeFormat();
      card.getUserDefinedFormat().setBackground(Color.WHITE);
      card.getUserDefinedFormat().setAlphaValue(percent);
      Color surface = DivergingRamps.contourSurface(scatterInfo(), new ChartDescriptor(), card,
                                                    dark(), null);
      assertEquals(flattened, surface.getRGB() & 0xFFFFFF, percent + "%");
      assertEquals(reversed, DivergingRamps.drawsDarkDirection(
         flagged(), GraphTypes.CHART_SCATTER_CONTOUR, dark(), surface), percent + "%");
      Color densest = new Color(reversed ? 0xBCD2CF : 0x324B49);
      assertEquals(core, round2(contrast(densest, surface)), percent + "%");
   }

   private static boolean draws(ChartInfo info, ChartDescriptor desc, VSCompositeFormat card) {
      Color surface = DivergingRamps.contourSurface(info, desc, card, dark(), null);
      return DivergingRamps.drawsDarkDirection(flagged(), info.getChartType(), dark(), surface);
   }

   private static VizContext dark() {
      return VizContext.of(VizMark.MODERN_DARK);
   }

   private static TealColorFrameWrapper flagged() {
      TealColorFrameWrapper wrapper = new TealColorFrameWrapper();
      wrapper.setDarkDirection(true);
      return wrapper;
   }

   private static VSChartInfo scatterInfo() {
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      cinfo.setRTChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      return cinfo;
   }

   private static VSMapInfo mapInfo() {
      VSMapInfo map = new VSMapInfo();
      map.setChartType(GraphTypes.CHART_MAP_CONTOUR);
      map.setRTChartType(GraphTypes.CHART_MAP_CONTOUR);
      return map;
   }

   // a dark scatter contour of Units by Price, one point per Item
   private static ChartVSAssemblyInfo scatter(LinearColorFrameWrapper ramp) {
      VSChartInfo cinfo = scatterInfo();
      cinfo.addXField(agg("Price"));
      cinfo.addYField(agg("Units"));
      cinfo.addGroupField(dim("Item"));
      cinfo.setColorFrameWrapper(ramp);
      return assembly(cinfo, VizMark.MODERN_DARK);
   }

   // a dark contour map of cities, with a state polygon field when asked
   private static ChartVSAssemblyInfo map(LinearColorFrameWrapper ramp, boolean polygon) {
      VSMapInfo map = mapInfo();
      map.setMeasureMapType("U.S.");

      if(polygon) {
         VSChartGeoRef state = geo("State", "2");
         map.addGeoField(state);
         map.addRTGeoField(state);
      }

      VSChartGeoRef city = geo("City", "1001");
      map.addGeoField(city);
      map.addRTGeoField(city);
      map.setColorFrameWrapper(ramp);
      return assembly(map, VizMark.MODERN_DARK);
   }

   private static ChartVSAssemblyInfo assembly(VSChartInfo cinfo, VizMark mark) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVSChartInfo(cinfo);
      info.setChartDescriptor(new ChartDescriptor());
      info.setViewsheet(new Viewsheet());
      info.setVizMark(mark);
      VizModernizeUtil.reseedAfterRestore(info);
      return info;
   }

   private static Object[][] rows() {
      return new Object[][] {
         { "Item", "Sum(Price)", "Sum(Units)", "State", "City" },
         { "A", 10.0, 5.0, "New York", "New York" },
         { "B", 11.0, 6.0, "California", "Los Angeles" },
         { "C", 12.0, 5.5, "Texas", "Dallas" },
         { "D", 30.0, 20.0, "New York", "New York" },
      };
   }

   private static GraphGenerator generator(ChartVSAssemblyInfo info, Object[][] all,
                                           Object[][] brushed)
   {
      return brushed == null
         ? GraphGenerator.getGenerator(info, null, new DefaultDataSet(all), new VariableTable(),
                                       null, XSourceInfo.NONE, null)
         : GraphGenerator.getGenerator(info, new DefaultDataSet(all), new DefaultDataSet(brushed),
                                       new VariableTable(), null, XSourceInfo.NONE, null);
   }

   private static ColorFrame contourColors(GraphGenerator gen) {
      EGraph graph = gen.createEGraph();

      for(int i = 0; i < graph.getFormCount(); i++) {
         if(graph.getForm(i) instanceof DensityForm) {
            return ((DensityForm) graph.getForm(i)).getColorFrame();
         }
      }

      return fail("premise: a density form");
   }

   private static LinearColorFrame contourFrame(ChartVSAssemblyInfo info) {
      ColorFrame frame = contourColors(generator(info, rows(), null));
      assertInstanceOf(LinearColorFrame.class, frame, "premise: a ramp");
      return (LinearColorFrame) frame;
   }

   private static void assertColor(int rgb, int alpha, Color c) {
      assertEquals(String.format("#%06X a%d", rgb, alpha),
                   String.format("#%06X a%d", c.getRGB() & 0xFFFFFF, c.getAlpha()));
   }

   private static void assertBands(LinearColorFrame frame, Color surface, int... expected) {
      Color[] bands = roundedBands(frame, expected.length, surface);

      for(int i = 0; i < expected.length; i++) {
         assertEquals(String.format("L%d #%06X", i, expected[i]),
                      String.format("L%d #%06X", i, bands[i].getRGB() & 0xFFFFFF),
                      "on " + Integer.toHexString(surface.getRGB() & 0xFFFFFF));
      }
   }

   private static void assertContrasts(double[] actual, double... expected) {
      for(int i = 0; i < expected.length; i++) {
         assertEquals(expected[i], round2(actual[i]), "L" + i);

         if(i > 0) {
            assertTrue(actual[i] > actual[i - 1], "strictly rising at L" + i);
         }
      }
   }

   // nested source-over of levels 0..i, each layer rounded to 8 bits per channel
   private static Color[] roundedBands(LinearColorFrame frame, int n, Color surface) {
      long r = surface.getRed(), g = surface.getGreen(), b = surface.getBlue();
      Color[] bands = new Color[n];

      for(int i = 0; i < n; i++) {
         Color c = frame.getColor((i + 1) / (double) n);
         double a = c.getAlpha() / 255.0;
         r = Math.round(r * (1 - a) + c.getRed() * a);
         g = Math.round(g * (1 - a) + c.getGreen() * a);
         b = Math.round(b * (1 - a) + c.getBlue() * a);
         bands[i] = new Color((int) r, (int) g, (int) b);
      }

      return bands;
   }

   private static double[] roundedContrasts(LinearColorFrame frame, int n, Color surface) {
      Color[] bands = roundedBands(frame, n, surface);
      double[] out = new double[n];

      for(int i = 0; i < n; i++) {
         out[i] = contrast(bands[i], surface);
      }

      return out;
   }

   // nested source-over without rounding between layers
   private static double[] exactContrasts(LinearColorFrame frame, int n, Color surface) {
      double r = surface.getRed(), g = surface.getGreen(), b = surface.getBlue();
      double[] out = new double[n];

      for(int i = 0; i < n; i++) {
         Color c = frame.getColor((i + 1) / (double) n);
         double a = c.getAlpha() / 255.0;
         r = r * (1 - a) + c.getRed() * a;
         g = g * (1 - a) + c.getGreen() * a;
         b = b * (1 - a) + c.getBlue() * a;
         out[i] = contrast(luminance(r, g, b), luminance(surface));
      }

      return out;
   }

   private static double contrast(Color a, Color b) {
      return contrast(luminance(a), luminance(b));
   }

   private static double contrast(double la, double lb) {
      return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
   }

   private static double luminance(Color c) {
      return luminance(c.getRed(), c.getGreen(), c.getBlue());
   }

   private static double luminance(double r, double g, double b) {
      return 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b);
   }

   private static double linear(double channel) {
      double c = channel / 255.0;
      return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
   }

   private static double round2(double v) {
      return Math.round(v * 100) / 100.0;
   }

   private static VSChartDimensionRef dim(String name) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new BaseField(name));
      dim.setGroupColumnValue(name);
      return dim;
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      agg.setFormulaValue("Sum");
      return agg;
   }

   private static VSChartGeoRef geo(String name, String layer) {
      VSChartGeoRef geo = new VSChartGeoRef(new AttributeRef(null, name));
      geo.setGroupColumnValue(name);
      geo.setDataType(XSchema.STRING);
      geo.getGeographicOption().setLayerValue(layer);
      return geo;
   }
}
