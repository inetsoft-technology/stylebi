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
package inetsoft.report.gui.viewsheet.gauge;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.GaugeVSAssemblyInfo;
import inetsoft.web.vswizard.model.recommender.VSSubType;
import inetsoft.web.vswizard.recommender.object.VSGaugeRecommendationFactory;
import inetsoft.util.Tool;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The modern gauge faces: registration, the colour rules, the drawing geometry of the arc,
 * progress bar and bullet, and the degrade ladder. Faces are addressed by their picker (prefix)
 * ids: 11000 semicircle, 11010 240 degree arc, 11020 ring, 11040 progress bar, 11050 bullet.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ModernGaugeTest {
   private static final Color RED = new Color(0xdd0000);
   private static final Color AMBER = new Color(0xffaa00);
   private static final Color GREEN = new Color(0x00aa00);

   // ---- registration and the picker ----

   @Test
   void registersTheModernFaces() {
      assertInstanceOf(ModernArcVSGauge.class, VSGauge.getGauge(11000));
      assertInstanceOf(ModernArcVSGauge.class, VSGauge.getGauge(11010));
      assertInstanceOf(ModernArcVSGauge.class, VSGauge.getGauge(11020));
      assertInstanceOf(ModernProgressBarVSGauge.class, VSGauge.getGauge(11040));
      assertInstanceOf(ModernBulletVSGauge.class, VSGauge.getGauge(11050));
      assertInstanceOf(ModernNeedleVSGauge.class, VSGauge.getGauge(11060));
      assertInstanceOf(ModernNeedleVSGauge.class, VSGauge.getGauge(11070));
      assertInstanceOf(ModernSegmentedVSGauge.class, VSGauge.getGauge(11080));
   }

   @Test
   void modernFacesAppearInThePicker() {
      java.util.List<String> ids = Arrays.asList(VSGauge.getPrefixIDs());

      for(String id : new String[] { "11000", "11010", "11020", "11040", "11050", "11060", "11070",
                                     "11080" }) {
         assertTrue(ids.contains(id), () -> id + " missing from " + ids);
      }
   }

   @Test
   void aNewGaugeDefaultsToTheModernSemicircle() {
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();

      assertEquals(11000, info.getFace());
      assertInstanceOf(ModernArcVSGauge.class, VSGauge.getGauge(info.getFace()));
      assertEquals(new Dimension(200, 126), info.getPixelSize());
   }

   @Test
   void theDefaultFormatOfAModernFaceHasAColourAndAFont() {
      // a null format falls back to the face's default format; it must not fail on a modern face
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();
      info.setFormat(null);
      assertNotNull(info.getFormat());
      assertNotNull(VSGauge.getDefaultFormat(11000).getForeground());
      assertNotNull(VSGauge.getDefaultFormat(11000).getFont());
   }

   @Test
   void theRecommenderListsTheModernFacesFirst() {
      java.util.List<String> types = new java.util.ArrayList<>();

      for(VSSubType type : VSGaugeRecommendationFactory.GAUGE_FACES) {
         types.add(type.getType());
         // every recommended face resolves to a renderer
         assertNotNull(VSGauge.getGauge(Integer.parseInt(type.getType())), type.getType());
      }

      assertEquals(Arrays.asList("11000", "11010", "11020", "11040", "11050", "11060", "11070",
                                 "11080"), types.subList(0, 8));
      // the earlier faces are still offered
      assertTrue(types.containsAll(Arrays.asList("90820", "10920", "10120")));
   }

   @Test
   void modernFacesAreListedFirstInThePicker() {
      String[] ids = VSGauge.getPrefixIDs();
      String[] modern = { "11000", "11010", "11020", "11040", "11050", "11060", "11070",
                          "11080" };

      assertArrayEquals(modern, Arrays.copyOf(ids, modern.length));

      for(int i = modern.length; i < ids.length; i++) {
         assertFalse(VSGauge.isModernFace(Integer.parseInt(ids[i])), ids[i]);
      }

      // the other faces keep their id order
      for(int i = modern.length + 1; i < ids.length; i++) {
         assertTrue(Integer.parseInt(ids[i - 1]) <= Integer.parseInt(ids[i]), ids[i]);
      }
   }

   @Test
   void degradeLadderThresholds() {
      assertEquals(3, ModernVSGauge.ladder(250));
      assertEquals(3, ModernVSGauge.ladder(200));
      assertEquals(2, ModernVSGauge.ladder(199.9));
      assertEquals(2, ModernVSGauge.ladder(140));
      assertEquals(1, ModernVSGauge.ladder(139));
      assertEquals(1, ModernVSGauge.ladder(100));
      assertEquals(0, ModernVSGauge.ladder(99));
   }

   // ---- colour rules ----

   @Test
   void activeBandIsTheFirstRowThatContainsTheValue() {
      double[] ranges = { 40, 70, 100 };
      assertEquals(0, ModernGaugeStyle.activeBand(10, ranges));
      assertEquals(0, ModernGaugeStyle.activeBand(40, ranges));
      assertEquals(1, ModernGaugeStyle.activeBand(41, ranges));
      assertEquals(2, ModernGaugeStyle.activeBand(99, ranges));
      // above every bound: the last row that has a bound
      assertEquals(2, ModernGaugeStyle.activeBand(150, ranges));
   }

   @Test
   void activeBandSkipsEmptyRowsAndHandlesNoRanges() {
      assertEquals(2, ModernGaugeStyle.activeBand(60, new double[] { 40, Double.NaN, 100 }));
      assertEquals(-1, ModernGaugeStyle.activeBand(60, new double[0]));
      assertEquals(-1, ModernGaugeStyle.activeBand(60, null));
   }

   @Test
   void valueColorPrecedence() {
      double[] ranges = { 40, 70, 100 };
      Color[] colors = { RED, AMBER, GREEN };

      assertEquals(Color.MAGENTA,
                   ModernGaugeStyle.resolveValueColor(Color.MAGENTA, 62, ranges, colors, Color.BLUE));
      assertEquals(AMBER, ModernGaugeStyle.resolveValueColor(null, 62, ranges, colors, Color.BLUE));
      assertEquals(Color.BLUE, ModernGaugeStyle.resolveValueColor(null, 62, new double[0], colors,
                                                                  Color.BLUE));
      assertEquals(Color.BLUE, ModernGaugeStyle.resolveValueColor(null, 62, ranges, null,
                                                                  Color.BLUE));
      // a row without a colour falls back
      assertEquals(Color.BLUE, ModernGaugeStyle.resolveValueColor(
         null, 62, ranges, new Color[] { RED, null, GREEN }, Color.BLUE));
   }

   @Test
   void gradientEndsOnTheActiveBandColour() {
      ModernGaugeStyle style = ModernGaugeStyle.of(new GaugeVSAssemblyInfo());
      Color[] stops = style.gradientStops(null, 0, 62, new double[] { 40, 70, 100 },
                                          new Color[] { RED, AMBER, GREEN }, style.accent);
      assertEquals(3, stops.length);
      assertEquals(RED, stops[0]);
      assertEquals(AMBER, stops[2]);
   }

   @Test
   void gradientWithoutRangesIsATonalSweepEndingOnTheAccent() {
      ModernGaugeStyle style = ModernGaugeStyle.of(new GaugeVSAssemblyInfo());
      Color[] stops = style.gradientStops(null, 0, 62, new double[0], null, style.accent);
      assertEquals(2, stops.length);
      assertEquals(style.accent, stops[1]);
      assertNotEquals(style.accent, stops[0]);
   }

   // ---- the semicircle ----

   @Test
   void imageHasTheDesignSizeScaledToThePixelSize() {
      BufferedImage full = render(11000, 62, 200, 126, i -> { });
      assertEquals(200, full.getWidth());
      assertEquals(126, full.getHeight());

      BufferedImage half = render(11000, 62, 100, 63, i -> { });
      assertEquals(100, half.getWidth());
      assertEquals(63, half.getHeight());
   }

   @Test
   void valueArcCoversAProportionalSweep() {
      // 180 degrees, value 50: the arc runs from the left end to the top
      BufferedImage img = render(11000, 50, 200, 126, i -> { });
      Color accent = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).accent;

      assertEquals(accent.getRGB(), onArc(img, -45).getRGB());
      Color track = onArc(img, 45);
      assertTrue(track.getAlpha() < 100, "track is a low-alpha tint: " + track);
   }

   @Test
   void valueAtTheMinimumStillShowsAStartDot() {
      BufferedImage img = render(11000, 0, 200, 126, i -> { });
      Color accent = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).accent;
      // the start cap sits at the nominal start angle plus half a stroke
      double capDeg = Math.toDegrees(7.0 / 80);
      assertEquals(accent.getRGB(), onArc(img, -90 + capDeg).getRGB());
      assertTrue(onArc(img, -45).getAlpha() < 100);
   }

   @Test
   void valueColourFollowsTheContainingBand() {
      BufferedImage img = render(11000, 62, 200, 126, i -> {
         i.setRangeValues(new String[] { "40", "70", "100", "", "" });
         i.setRangeColorsValue(new Color[] { RED, AMBER, GREEN, null, null, null });
         i.setRangeGradientValue(false);
      });

      assertEquals(AMBER.getRGB(), onArc(img, -45).getRGB());
   }

   @Test
   void explicitValueFillColourWins() {
      BufferedImage img = render(11000, 62, 200, 126, i -> {
         i.setRangeValues(new String[] { "40", "70", "100", "", "" });
         i.setRangeColorsValue(new Color[] { RED, AMBER, GREEN, null, null, null });
         i.setValueFillColor(Color.MAGENTA);
      });

      assertEquals(Color.MAGENTA.getRGB(), onArc(img, -45).getRGB());
   }

   @Test
   void tonalGradientGetsDarkerAlongTheArc() {
      BufferedImage img = render(11000, 100, 200, 126, i -> i.setRangeGradientValue(true));
      // clear of the pointer dot at the track end (about 85 degrees)
      Color start = onArc(img, -70);
      Color end = onArc(img, 70);
      int startSum = start.getRed() + start.getGreen() + start.getBlue();
      int endSum = end.getRed() + end.getGreen() + end.getBlue();
      assertTrue(startSum > endSum, "light at the start, full accent at the end: " + start + " " + end);
   }

   @Test
   void unusableNumberRangeRendersNothing() {
      BufferedImage img = render(11000, 10, 200, 126, i -> {
         i.setMin("10");
         i.setMax("10");
      });

      for(int y = 0; y < img.getHeight(); y++) {
         for(int x = 0; x < img.getWidth(); x++) {
            assertEquals(0, new Color(img.getRGB(x, y), true).getAlpha());
         }
      }
   }

   @Test
   void valueAboveTheMaximumClampsToTheEndOfTheTrack() {
      BufferedImage img = render(11000, 500, 200, 126, i -> { });
      Color accent = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).accent;
      // sampled at 70 degrees, clear of the pointer dot at the track end (about 85 degrees)
      assertEquals(accent.getRGB(), onArc(img, 70).getRGB());
   }

   @Test
   void smallSizesStillRender() {
      BufferedImage img = render(11000, 62, 60, 38, i -> { });
      assertEquals(60, img.getWidth());
      boolean any = false;

      for(int y = 0; y < img.getHeight() && !any; y++) {
         for(int x = 0; x < img.getWidth(); x++) {
            if(new Color(img.getRGB(x, y), true).getAlpha() > 0) {
               any = true;
               break;
            }
         }
      }

      assertTrue(any, "something is drawn at 60 px wide");
   }

   // ---- the other arc shapes ----

   @Test
   void arc240AndRingRender() {
      BufferedImage arc = render(11010, 50, 200, 170, i -> { });
      assertEquals(170, arc.getHeight());
      // 240 degrees, value 50: the top of the arc is value coloured
      Color accent = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).accent;
      assertEquals(accent.getRGB(), pixelOnArc(arc, 100, 100, 80, -30).getRGB());

      BufferedImage ring = render(11020, 50, 200, 200, i -> { });
      assertEquals(200, ring.getHeight());
      // the ring starts at 12 o'clock and runs clockwise: 3 o'clock (90 deg) is inside 50% of 330
      assertEquals(accent.getRGB(), pixelOnArc(ring, 100, 100, 78, 45).getRGB());
      assertTrue(pixelOnArc(ring, 100, 100, 78, 270).getAlpha() < 100);
   }

   @Test
   void targetValueSurvivesSaveAndReload() throws Exception {
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();
      info.setTargetValue("12345");
      StringWriter sw = new StringWriter();
      info.writeXML(new PrintWriter(sw));
      org.w3c.dom.Document doc = Tool.parseXML(
         new ByteArrayInputStream(sw.toString().getBytes(StandardCharsets.UTF_8)), "UTF-8");
      GaugeVSAssemblyInfo reloaded = new GaugeVSAssemblyInfo();
      reloaded.parseXML(Tool.getFirstElement(doc));
      assertEquals("12345", reloaded.getTargetValue());
   }

   // ---- the end marker and the format controls ----

   @Test
   void markerIsOnByDefaultAndSurvivesClone() {
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();
      assertTrue(info.isMarkerVisible());
      assertTrue(info.getMarkerVisibleValue());

      info.setMarkerVisibleValue(false);
      assertFalse(info.getMarkerVisibleValue());
      assertFalse(((GaugeVSAssemblyInfo) info.clone()).getMarkerVisibleValue());

      // the runtime value (a script) overrides the design value until reset
      info.setMarkerVisible(true);
      assertTrue(info.isMarkerVisible());
      info.resetRuntimeValues();
      assertFalse(info.isMarkerVisible());
   }

   @Test
   void semicircleMarkerSitsAtTheEndOfTheValue() {
      ModernGaugeStyle style = ModernGaugeStyle.of(new GaugeVSAssemblyInfo());
      // value 50 of a 180 degree arc ends at the top, (100, 22)
      BufferedImage shown = render(11000, 50, 200, 126, i -> { });
      assertEquals(style.card.getRGB(), new Color(shown.getRGB(100, 22), true).getRGB());

      BufferedImage hidden = render(11000, 50, 200, 126, i -> i.setMarkerVisibleValue(false));
      assertEquals(style.accent.getRGB(), new Color(hidden.getRGB(100, 22), true).getRGB());
   }

   @Test
   void ringHasAMarkerThatCanBeHidden() {
      ModernGaugeStyle style = ModernGaugeStyle.of(new GaugeVSAssemblyInfo());
      // value 50 of the 330 degree ring ends at about 165 degrees: (120, 175)
      BufferedImage shown = render(11020, 50, 200, 200, i -> { });
      assertEquals(style.card.getRGB(), new Color(shown.getRGB(120, 175), true).getRGB());

      BufferedImage hidden = render(11020, 50, 200, 200, i -> i.setMarkerVisibleValue(false));
      assertEquals(style.accent.getRGB(), new Color(hidden.getRGB(120, 175), true).getRGB());
   }

   @Test
   void progressBarHasAMarkerThatCanBeHidden() {
      ModernGaugeStyle style = ModernGaugeStyle.of(new GaugeVSAssemblyInfo());
      // value 50: the bar ends at x = 110; the marker is centred on its rounded end, (104, 30)
      BufferedImage shown = render(11040, 50, 220, 50, i -> { });
      assertEquals(style.card.getRGB(), new Color(shown.getRGB(104, 30), true).getRGB());

      BufferedImage hidden = render(11040, 50, 220, 50, i -> i.setMarkerVisibleValue(false));
      assertEquals(style.accent.getRGB(), new Color(hidden.getRGB(104, 30), true).getRGB());
   }

   @Test
   void aNewGaugeHasNoAuthoredTextColour() {
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();
      VSGauge gauge = VSGauge.getGauge(11000);
      gauge.setAssemblyInfo(info);
      java.lang.reflect.Field vf;

      try {
         vf = VSGauge.class.getDeclaredField("valueFmt");
         vf.setAccessible(true);
         inetsoft.uql.viewsheet.VSCompositeFormat fmt =
            (inetsoft.uql.viewsheet.VSCompositeFormat) vf.get(gauge);
         assertNull(ModernGaugeStyle.authoredForeground(fmt), "no authored text colour");
      }
      catch(ReflectiveOperationException e) {
         fail(e);
      }
   }

   @Test
   void textColourSetInTheFormatPaneDrivesTheTrack() {
      BufferedImage img = render(11000, 50, 200, 126, i ->
         i.getFormat().getUserDefinedFormat().setForegroundValue(
            String.valueOf(Color.RED.getRGB())));

      // the unfilled half of the track is the authored text colour at low alpha
      Color track = onArc(img, 45);
      assertTrue(track.getAlpha() > 0 && track.getAlpha() < 100, "low alpha: " + track);
      assertTrue(track.getRed() > 200 && track.getGreen() < 40 && track.getBlue() < 40,
                 "red tint: " + track);
   }

   // ---- the progress bar ----

   @Test
   void progressBarFillsProportionally() {
      BufferedImage img = render(11040, 50, 220, 50, i -> { });
      Color accent = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).accent;
      int y = 30;

      assertEquals(accent.getRGB(), new Color(img.getRGB(4 + 53, y), true).getRGB());
      assertTrue(new Color(img.getRGB(4 + 159, y), true).getAlpha() < 100);
   }

   @Test
   void progressBarAtTheMinimumShowsADot() {
      BufferedImage img = render(11040, 0, 220, 50, i -> { });
      Color accent = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).accent;
      assertEquals(accent.getRGB(), new Color(img.getRGB(4 + 6, 30), true).getRGB());
      assertTrue(new Color(img.getRGB(4 + 40, 30), true).getAlpha() < 100);
   }

   // ---- the bullet ----

   @Test
   void bulletDrawsBarAndTarget() {
      BufferedImage img = render(11050, 50, 220, 56, i -> i.setTargetValue("80"));
      ModernGaugeStyle style = ModernGaugeStyle.of(new GaugeVSAssemblyInfo());
      int y = 31;

      assertEquals(style.bar.getRGB(), new Color(img.getRGB(4 + 53, y), true).getRGB());
      // the target tick at 80% sits beyond the bar's end
      assertEquals(style.bar.getRGB(), new Color(img.getRGB(4 + 169, y), true).getRGB());
   }

   @Test
   void bulletHonoursAllFiveRangeRows() {
      BufferedImage img = render(11050, 10, 220, 56, i -> {
         i.setRangeValues(new String[] { "10", "20", "30", "40", "50" });
         i.setRangeColorsValue(new Color[] { RED, AMBER, GREEN, Color.BLUE, Color.MAGENTA, null });
         i.setMax("50");
         i.setTargetValue("45");
      });
      ModernGaugeStyle style = ModernGaugeStyle.of(new GaugeVSAssemblyInfo());
      // the fifth band covers 80%..100% of the scale; sample at 97%, clear of the bar (it ends at
      // 20%) and of the target tick (at 90%, x about 195)
      Color expected = ModernGaugeStyle.mix(style.card, Color.MAGENTA, 0.35);
      assertEquals(expected.getRGB(), new Color(img.getRGB(4 + 205, 31), true).getRGB());
   }

   @Test
   void bulletBandBackgroundReplacesTheDefaultTints() {
      Color bg = new Color(0xe8e0f5);
      BufferedImage img = render(11050, 10, 220, 56, i -> {
         i.setBandColor(bg);
         i.setTargetValue("80");
      });
      // every band without a colour of its own takes the authored background
      assertEquals(bg.getRGB(), new Color(img.getRGB(4 + 100, 31), true).getRGB());
      assertEquals(bg.getRGB(), new Color(img.getRGB(4 + 205, 31), true).getRGB());
   }

   @Test
   void bulletTargetLineTakesItsOwnColor() {
      BufferedImage img = render(11050, 50, 220, 56, i -> {
         i.setTargetValue("80");
         i.setTargetColor(Color.BLUE);
      });
      assertEquals(Color.BLUE.getRGB(), new Color(img.getRGB(4 + 169, 31), true).getRGB());
   }

   @Test
   void bandAndTargetColorsSurviveSaveAndReload() throws Exception {
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();
      info.setBandColorValue("15000000");
      info.setTargetColorValue("255");
      StringWriter sw = new StringWriter();
      info.writeXML(new PrintWriter(sw));
      org.w3c.dom.Document doc = Tool.parseXML(
         new ByteArrayInputStream(sw.toString().getBytes(StandardCharsets.UTF_8)), "UTF-8");
      GaugeVSAssemblyInfo reloaded = new GaugeVSAssemblyInfo();
      reloaded.parseXML(Tool.getFirstElement(doc));
      assertEquals("15000000", reloaded.getBandColorValue());
      assertEquals("255", reloaded.getTargetColorValue());
      assertEquals("15000000", ((GaugeVSAssemblyInfo) info.clone()).getBandColorValue());
   }

   @Test
   void needlePointsAtTheValue() {
      Color ink = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).ink;
      // the hub is at (100, 94) and the needle is 57 long: half scale points straight up
      BufferedImage half = render(11060, 50, 200, 138, i -> { });
      assertEquals(ink.getRGB(), new Color(half.getRGB(100, 64), true).getRGB());
      BufferedImage low = render(11060, 10, 200, 138, i -> { });
      assertTrue(new Color(low.getRGB(100, 64), true).getAlpha() < 100);
   }

   @Test
   void needle240PointsAtTheValue() {
      Color ink = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).ink;
      BufferedImage half = render(11070, 50, 200, 182, i -> { });
      assertEquals(ink.getRGB(), new Color(half.getRGB(100, 70), true).getRGB());
   }

   @Test
   void segmentedArcLightsTheSegmentsUpToTheValue() {
      Color accent = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).accent;
      BufferedImage img = render(11080, 50, 200, 126, i -> { });
      assertEquals(accent.getRGB(), new Color(pixelOnArc(img, 100, 102, 76, -40).getRGB(), true).getRGB());
      assertTrue(pixelOnArc(img, 100, 102, 76, 40).getAlpha() < 100);
   }

   @Test
   void segmentsTakeTheirRangeColour() {
      BufferedImage img = render(11080, 100, 200, 126, i -> {
         i.setRangeValues(new String[] { "40", "70", "100", "", "" });
         i.setRangeColorsValue(new Color[] { RED, AMBER, GREEN, null, null, null });
      });
      assertEquals(RED.getRGB(), pixelOnArc(img, 100, 102, 76, -40).getRGB());
      assertEquals(GREEN.getRGB(), pixelOnArc(img, 100, 102, 76, 40).getRGB());
   }

   @Test
   void unlitSegmentsShowTheirRangeColourSoftly() {
      BufferedImage img = render(11080, 20, 200, 126, i -> {
         i.setRangeValues(new String[] { "40", "70", "100", "", "" });
         i.setRangeColorsValue(new Color[] { RED, AMBER, GREEN, null, null, null });
      });
      ModernGaugeStyle style = ModernGaugeStyle.of(new GaugeVSAssemblyInfo());
      // the segment at 40 degrees is unlit (value 20) but sits in the green band
      assertEquals(ModernGaugeStyle.mix(style.card, GREEN, 0.28).getRGB(),
                   pixelOnArc(img, 100, 102, 76, 40).getRGB());
   }

   @Test
   void needleFacesDrawTheRangeBandAndColourTheValueArc() {
      Consumer<GaugeVSAssemblyInfo> ranges = i -> {
         i.setRangeValues(new String[] { "40", "70", "100", "", "" });
         i.setRangeColorsValue(new Color[] { RED, AMBER, GREEN, null, null, null });
      };
      // outer band: radius 76 + 5 + 7 from the hub (100, 94); 40 degrees left of top is red
      BufferedImage img = render(11060, 62, 200, 138, ranges);
      assertEquals(RED.getRGB(), pixelOnArc(img, 100, 94, 88, -40).getRGB());
      assertEquals(GREEN.getRGB(), pixelOnArc(img, 100, 94, 88, 75).getRGB());
      // the value arc (62 is in the amber row) ends on the active band colour
      BufferedImage solid = render(11060, 62, 200, 138, i -> {
         ranges.accept(i);
         i.setRangeGradientValue(false);
      });
      assertEquals(AMBER.getRGB(), pixelOnArc(solid, 100, 94, 76, -10).getRGB());

      BufferedImage img240 = render(11070, 62, 200, 182, ranges);
      assertEquals(RED.getRGB(), pixelOnArc(img240, 100, 100, 88, -60).getRGB());
   }

   @Test
   void theProgressBarShowsItsMinimumAndMaximumWhenThereIsRoom() {
      // the labels hang under the two ends of the bar (y 41..50); the strip above them ends at 38
      BufferedImage wide = render(11040, 50, 220, 50, i -> { });
      assertTrue(inkIn(wide, 4, 41, 20, 50) > 5, "min label");
      assertTrue(inkIn(wide, 190, 41, 216, 50) > 5, "max label");
      assertEquals(0, inkIn(wide, 60, 41, 150, 50), "nothing between the labels");

      // too narrow for the scale labels (rendered 170 wide): none under the bar
      BufferedImage narrow = render(11040, 50, 170, 39, i -> { });
      assertEquals(0, inkIn(narrow, 3, 34, 17, 39), "no min label when narrow");

      // hidden with the value text off? the labels follow the scale, not the value; they stay
      assertTrue(inkIn(render(11040, 50, 220, 50, i -> i.setLabelVisibleValue(false)),
                       4, 41, 20, 50) > 5);
   }

   /** The number of visibly painted pixels in the rectangle. */
   private static int inkIn(BufferedImage img, int x0, int y0, int x1, int y1) {
      int n = 0;

      for(int y = y0; y < y1 && y < img.getHeight(); y++) {
         for(int x = x0; x < x1 && x < img.getWidth(); x++) {
            if(new Color(img.getRGB(x, y), true).getAlpha() > 100) {
               n++;
            }
         }
      }

      return n;
   }

   // ---- the range indicator ----

   @Test
   void theRangeIndicatorCanBeHiddenWhileTheValueKeepsItsRangeColour() {
      Consumer<GaugeVSAssemblyInfo> ranges = i -> {
         i.setRangeValues(new String[] { "40", "70", "100", "", "" });
         i.setRangeColorsValue(new Color[] { RED, AMBER, GREEN, null, null, null });
         i.setRangeGradientValue(false);
      };
      GaugeVSAssemblyInfo defaults = new GaugeVSAssemblyInfo();
      assertTrue(defaults.isRangeBandVisible());
      defaults.setRangeBandVisibleValue(false);
      assertFalse(((GaugeVSAssemblyInfo) defaults.clone()).getRangeBandVisibleValue());

      // semicircle: the outer band is at radius 80 + 7 + 7
      BufferedImage shown = render(11000, 62, 200, 126, ranges);
      BufferedImage hidden = render(11000, 62, 200, 126, ranges.andThen(
         i -> i.setRangeBandVisibleValue(false)));
      assertEquals(RED.getRGB(), pixelOnArc(shown, 100, 102, 94, -60).getRGB());
      assertTrue(pixelOnArc(hidden, 100, 102, 94, -60).getAlpha() < 100);
      // the value arc keeps the active range colour either way
      assertEquals(AMBER.getRGB(), pixelOnArc(hidden, 100, 102, 80, -30).getRGB());

      // progress bar strip under the track (y 35..38 with the scale labels), x at 20 percent
      BufferedImage barShown = render(11040, 62, 220, 50, ranges);
      BufferedImage barHidden = render(11040, 62, 220, 50, ranges.andThen(
         i -> i.setRangeBandVisibleValue(false)));
      assertEquals(RED.getRGB(), barShown.getRGB(46, 36));
      assertTrue(new Color(barHidden.getRGB(46, 36), true).getAlpha() < 100);

      // needle arc band: radius 76 + 5 + 7
      BufferedImage needleHidden = render(11060, 62, 200, 138, ranges.andThen(
         i -> i.setRangeBandVisibleValue(false)));
      assertTrue(pixelOnArc(needleHidden, 100, 94, 88, -60).getAlpha() < 100);

      // segmented arc: unlit segments lose their range tint (value 20, segment at 40 degrees)
      BufferedImage segHidden = render(11080, 20, 200, 126, ranges.andThen(
         i -> i.setRangeBandVisibleValue(false)));
      ModernGaugeStyle style = ModernGaugeStyle.of(new GaugeVSAssemblyInfo());
      assertNotEquals(ModernGaugeStyle.mix(style.card, GREEN, 0.28).getRGB(),
                      pixelOnArc(segHidden, 100, 102, 76, 40).getRGB());
   }

   // ---- the target line on the arcs ----

   @Test
   void arcsAndTheBarDrawTheTargetLineOnlyWhenOneIsDefined() {
      // face, width, height, cx, cy, radius, start, end, track width
      double[][] faces = {
         { 11000, 200, 126, 100, 102, 80, -90, 90, 14 },
         { 11010, 200, 170, 100, 100, 80, -120, 120, 14 },
         { 11020, 200, 200, 100, 100, 78, 0, 330, 14 },
         { 11060, 200, 138, 100, 94, 76, -90, 90, 10 },
         { 11070, 200, 182, 100, 100, 76, -120, 120, 10 } };

      // the progress bar: x = 4 + 212 * 0.8 on the bar's centre line
      BufferedImage bar = render(11040, 50, 220, 50, i -> {
         i.setTargetValue("80");
         i.setTargetColor(Color.BLUE);
      });
      assertSolid(Color.BLUE, new Color(bar.getRGB((int) Math.round(4 + 212 * 0.8), 30), true),
                  "bar target");
      BufferedImage noBar = render(11040, 50, 220, 50, i -> { });
      assertNotEquals(Color.BLUE.getRGB(), noBar.getRGB((int) Math.round(4 + 212 * 0.8), 30));

      for(double[] f : faces) {
         double cap = Math.toDegrees((f[8] / 2) / f[5]);
         double angle = (f[6] + cap) + ((f[7] - cap) - (f[6] + cap)) * 0.8;
         BufferedImage on = render((int) f[0], 50, (int) f[1], (int) f[2], i -> {
            i.setTargetValue("80");
            i.setTargetColor(Color.BLUE);
         });
         assertSolid(Color.BLUE, pixelOnArc(on, f[3], f[4], f[5], angle),
                     "target on " + (int) f[0]);

         // a blank target is none
         BufferedImage off = render((int) f[0], 50, (int) f[1], (int) f[2], i -> {
            i.setTargetValue("");
            i.setTargetColor(Color.BLUE);
         });
         assertNotEquals(Color.BLUE.getRGB(), pixelOnArc(off, f[3], f[4], f[5], angle).getRGB(),
                         "no target on " + (int) f[0]);
      }
   }

   @Test
   void segmentedArcDrawsTheTargetLine() {
      // the segmented arc spans the nominal -90..90, 80 percent is 54 degrees
      BufferedImage on = render(11080, 50, 200, 126, i -> {
         i.setTargetValue("80");
         i.setTargetColor(Color.BLUE);
      });
      assertSolid(Color.BLUE, pixelOnArc(on, 100, 102, 76, 54), "segmented target");
   }

   @Test
   void aBlankTargetIsNoneAndTheLineDefaultsToTheTextColour() throws Exception {
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();
      assertFalse(info.hasTarget());
      assertNull(info.getTargetValue());
      assertEquals("", info.getTargetString());
      // the older bullet graph still reads 80 for none
      assertEquals(80.0, info.getTarget());

      info.setTargetValue("42");
      assertTrue(info.hasTarget());
      assertEquals("42", info.getTargetString());
      assertEquals(42.0, info.getTarget());
      info.setTargetValue("  ");
      assertFalse(info.hasTarget());

      // a script can set and clear it
      info.setTargetValue("10");
      info.setTarget("55");
      assertEquals(55.0, info.getTarget());
      info.setTarget("");
      assertFalse(info.hasTarget());
      info.resetRuntimeValues();
      assertTrue(info.hasTarget());

      // saved and reloaded, with and without a target
      for(String target : new String[] { "42", null }) {
         info.setTargetValue(target);
         StringWriter sw = new StringWriter();
         info.writeXML(new PrintWriter(sw));
         org.w3c.dom.Document doc = Tool.parseXML(
            new ByteArrayInputStream(sw.toString().getBytes(StandardCharsets.UTF_8)), "UTF-8");
         GaugeVSAssemblyInfo reloaded = new GaugeVSAssemblyInfo();
         reloaded.parseXML(Tool.getFirstElement(doc));
         assertEquals(target != null, reloaded.hasTarget(), "target " + target);
         assertEquals(target, reloaded.getTargetValue());
      }

      info.setTargetValue("80");

      Color ink = ModernGaugeStyle.of(new GaugeVSAssemblyInfo()).ink;
      BufferedImage img = render(11000, 50, 200, 126, i -> {
         i.setTargetValue("80");
      });
      double cap = Math.toDegrees(7.0 / 80);
      assertSolid(ink, pixelOnArc(img, 100, 102, 80, -90 + cap + (180 - 2 * cap) * 0.8), "ink");
   }

   // ---- the caption ----

   @Test
   void captionIsDrawnInItsColourOnEveryModernFace() {
      Color c = new Color(0xcc0044);
      Consumer<GaugeVSAssemblyInfo> cfg = i -> {
         i.setCaptionValue("Revenue vs plan");
         i.setCaptionColorValue(Integer.toString(c.getRGB()));
      };
      // face, width, height, caption area x0, y0, x1, y1
      int[][] faces = {
         { 11000, 200, 126, 40, 94, 160, 110 }, { 11010, 200, 170, 40, 112, 160, 130 },
         { 11020, 200, 200, 40, 112, 160, 130 }, { 11040, 220, 50, 4, 5, 130, 20 },
         { 11050, 220, 56, 4, 3, 130, 16 }, { 11060, 200, 138, 40, 124, 160, 138 },
         { 11070, 200, 182, 40, 160, 160, 178 }, { 11080, 200, 126, 40, 94, 160, 110 } };

      for(int[] f : faces) {
         BufferedImage with = render(f[0], 50, f[1], f[2], cfg);
         BufferedImage without = render(f[0], 50, f[1], f[2], i -> { });
         assertTrue(countNear(with, c, f[3], f[4], f[5], f[6]) > 20, "caption on " + f[0]);
         assertEquals(0, countNear(without, c, f[3], f[4], f[5], f[6]), "no caption on " + f[0]);
      }
   }

   @Test
   void captionFontAndSurvivesSaveAndReload() throws Exception {
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();
      info.setCaptionValue("Sales");
      info.setCaptionColorValue("255");
      info.setCaptionFontValue("Default-BOLD-14");
      StringWriter sw = new StringWriter();
      info.writeXML(new PrintWriter(sw));
      org.w3c.dom.Document doc = Tool.parseXML(
         new ByteArrayInputStream(sw.toString().getBytes(StandardCharsets.UTF_8)), "UTF-8");
      GaugeVSAssemblyInfo reloaded = new GaugeVSAssemblyInfo();
      reloaded.parseXML(Tool.getFirstElement(doc));
      assertEquals("Sales", reloaded.getCaptionValue());
      assertEquals("255", reloaded.getCaptionColorValue());
      assertEquals("Default-BOLD-14", reloaded.getCaptionFontValue());
      assertEquals("Sales", reloaded.getCaption());

      GaugeVSAssemblyInfo copy = (GaugeVSAssemblyInfo) info.clone();
      assertEquals("Default-BOLD-14", copy.getCaptionFontValue());
      // a script value overrides the design value until reset
      info.setCaption("Scripted");
      assertEquals("Scripted", info.getCaption());
      info.resetRuntimeValues();
      assertEquals("Sales", info.getCaption());
   }

   @Test
   void captionTextCannotBreakTheSavedXml() throws Exception {
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();
      info.setCaptionValue("a]]>b <c> & d");
      StringWriter sw = new StringWriter();
      info.writeXML(new PrintWriter(sw));
      org.w3c.dom.Document doc = Tool.parseXML(
         new ByteArrayInputStream(sw.toString().getBytes(StandardCharsets.UTF_8)), "UTF-8");
      GaugeVSAssemblyInfo reloaded = new GaugeVSAssemblyInfo();
      reloaded.parseXML(Tool.getFirstElement(doc));
      assertEquals("a]]>b <c> & d", reloaded.getCaptionValue());
   }

   @Test
   void captionFontSizeZeroUsesTheFaceDefault() {
      // a bold caption with no size is the face's default size (12 on the bar), not 11
      Color c = new Color(0xcc0044);
      Consumer<GaugeVSAssemblyInfo> base = i -> {
         i.setCaptionValue("Revenue vs plan");
         i.setCaptionColorValue(Integer.toString(c.getRGB()));
      };
      BufferedImage zero = render(11040, 50, 220, 50, i -> {
         base.accept(i);
         i.setCaptionFontValue("Default-PLAIN-0");
      });
      BufferedImage twelve = render(11040, 50, 220, 50, i -> {
         base.accept(i);
         i.setCaptionFontValue("Default-PLAIN-12");
      });
      assertArrayEquals(twelve.getRGB(0, 0, 220, 50, null, 0, 220),
                        zero.getRGB(0, 0, 220, 50, null, 0, 220));
   }

   /** The pixel is the colour and (nearly) opaque; a thin stroke's edge may be a hair translucent. */
   private static void assertSolid(Color expected, Color actual, String message) {
      assertTrue(Math.abs(expected.getRed() - actual.getRed()) < 16 &&
                 Math.abs(expected.getGreen() - actual.getGreen()) < 16 &&
                 Math.abs(expected.getBlue() - actual.getBlue()) < 16, message + " " + actual);
      assertTrue(actual.getAlpha() > 200, message + " alpha " + actual.getAlpha());
   }

   /** The number of pixels in the rectangle within a small distance of the colour. */
   private static int countNear(BufferedImage img, Color c, int x0, int y0, int x1, int y1) {
      int n = 0;

      for(int y = y0; y < y1 && y < img.getHeight(); y++) {
         for(int x = x0; x < x1 && x < img.getWidth(); x++) {
            Color p = new Color(img.getRGB(x, y), true);

            if(p.getAlpha() > 200 && Math.abs(p.getRed() - c.getRed()) < 40 &&
               Math.abs(p.getGreen() - c.getGreen()) < 40 &&
               Math.abs(p.getBlue() - c.getBlue()) < 40)
            {
               n++;
            }
         }
      }

      return n;
   }

   // ---- SVG output ----

   @Test
   void svgOutputContainsTheTrackAndTheValueArc() {
      // the Batik implementation lives in utils/inetsoft-xml-formats and is not on core's test
      // classpath; the server run covers this path when it is absent
      Assumptions.assumeTrue(svgSupportAvailable(), "no SVGSupport implementation on the classpath");
      GaugeVSAssemblyInfo info = info(11000, 62, i -> { });
      VSGauge gauge = VSGauge.getGauge(info.getFace());
      gauge.setAssemblyInfo(info);
      gauge.setPixelSize(new Dimension(200, 126));
      gauge.setDrawbg(false);

      Graphics2D g = gauge.getContentSvg(false);
      assertNotNull(g);
      Element root = SVGSupport.getInstance().getSVGRootElement(g);
      assertTrue(root.getElementsByTagName("path").getLength() >= 2,
                 "track and value arc are paths");
   }

   // ---- helpers ----

   private static boolean svgSupportAvailable() {
      try {
         return SVGSupport.getInstance() != null;
      }
      catch(Throwable e) {
         return false;
      }
   }

   private static GaugeVSAssemblyInfo info(int face, double value, Consumer<GaugeVSAssemblyInfo> cfg)
   {
      GaugeVSAssemblyInfo info = new GaugeVSAssemblyInfo();
      info.setFace(face);
      info.setMin("0");
      info.setMax("100");
      info.setValue(value);
      // a gauge's gradient option defaults to true; the geometry tests want solid colours
      info.setRangeGradientValue(false);
      cfg.accept(info);
      return info;
   }

   private static BufferedImage render(int face, double value, int w, int h,
                                       Consumer<GaugeVSAssemblyInfo> cfg)
   {
      GaugeVSAssemblyInfo info = info(face, value, cfg);
      VSGauge gauge = VSGauge.getGauge(info.getFace());
      assertNotNull(gauge, "face " + face);
      gauge.setAssemblyInfo(info);
      gauge.setPixelSize(new Dimension(w, h));
      gauge.setDrawbg(false);
      return gauge.getContentImage();
   }

   /** The pixel on the semicircle track at the angle (degrees clockwise from 12 o'clock). */
   private static Color onArc(BufferedImage img, double angle) {
      return pixelOnArc(img, 100, 102, 80, angle);
   }

   private static Color pixelOnArc(BufferedImage img, double cx, double cy, double r,
                                   double angle)
   {
      double rad = Math.toRadians(angle);
      int x = (int) Math.round(cx + r * Math.sin(rad));
      int y = (int) Math.round(cy - r * Math.cos(rad));
      return new Color(img.getRGB(x, y), true);
   }
}
