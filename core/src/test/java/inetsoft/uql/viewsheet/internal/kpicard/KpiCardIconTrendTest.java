/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Dimension;
import java.util.*;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The icon and the trend a card draws, their colours, and what a card without enough room shows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardIconTrendTest {
   @ParameterizedTest
   @EnumSource(Layout.class)
   void aCardDrawsItsIconAndItsTrend(Layout layout) {
      TextVSAssemblyInfo info = info(pictured(layout), VizMark.MODERN_LIGHT);
      info.setPixelSize(new Dimension(420, 200));
      assertSame(TrendPoints.NONE, info.getTrendPoints());
      assertFalse(drawn(info).containsKey("trend"), "no data");

      run(info, data().build());
      assertEquals(new TrendPoints(Arrays.asList(30100d, 33500d, null, 38800d, 41200d), null),
                   info.getTrendPoints());
      Map<String, ResolvedRun> drawn = drawn(info);
      assertEquals(1, drawn.get("icon").getShapes().size());
      assertFalse(drawn.get("trend").getShapes().isEmpty());
      assertEquals(TrendRun.DEFAULT_HEIGHT, drawn.get("trend").getHeight());
      assertTrue(info.getSpokenTitle().contains("trend from 30100 to 41200"),
                 info.getSpokenTitle());
      assertFalse(info.getText().contains("trend"), info.getText());

      // copies draw it too
      assertTrue(drawn(info.clone(false)).containsKey("trend"));
      assertTrue(drawn(info.clone(true)).containsKey("trend"));

      run(info, data().trend(Arrays.asList(null, 5d)).build());
      assertFalse(drawn(info).containsKey("trend"), "one value is no trend");
      info.setKpiCard(null);
      assertSame(TrendPoints.NONE, info.getTrendPoints());
      assertFalse(info.isRichTitleValueWhole());
   }

   @Test
   void theIconHasTheAccentAndMayStandInACircle() {
      KpiCard card = pictured(Layout.TREND_BELOW);
      Color accent = new Color(0x6A3D9A);

      for(Color own : new Color[] { null, accent }) {
         for(boolean dark : new boolean[] { false, true }) {
            for(boolean circle : new boolean[] { false, true }) {
               card.setAccent(own);
               card.setIconCircle(circle);
               TextVSAssemblyInfo info =
                  info(card, dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT);
               info.setPixelSize(new Dimension(420, 200));
               run(info, data().build());
               Color ink = info.getRichTitleAccent(dark);
               assertTrue(own == null || own.equals(ink));
               ResolvedRun icon = drawn(info).get("icon");
               List<ResolvedShape> shapes = icon.getShapes();
               assertEquals(circle ? 2 : 1, shapes.size());
               assertEquals(ink, shapes.get(shapes.size() - 1).color());
               assertEquals(circle, icon.getWidth() > IconRun.DEFAULT_SIZE);

               if(circle) {
                  Color tint = shapes.get(0).color();
                  assertEquals(ink.getRGB() & 0xFFFFFF, tint.getRGB() & 0xFFFFFF);
                  assertTrue(tint.getAlpha() > 0 && tint.getAlpha() < 60, "a light tint");
               }

               assertEquals(ink, drawn(info).get("trend").getAwtColor());
            }
         }
      }

      // an unknown icon leaves its label where it is without one
      card.setIcon("no-such-icon");
      TextVSAssemblyInfo unknown = info(card, VizMark.MODERN_LIGHT);
      card = card.clone();
      card.setIcon(null);
      TextVSAssemblyInfo none = info(card, VizMark.MODERN_LIGHT);
      assertEquals(drawn(none).get("New MRR").getX(), drawn(unknown).get("New MRR").getX());
   }

   @Test
   void theTargetsBarHasTheAccentUnlessItHasItsOwnColour() {
      Color violet = new Color(0x9A2DDC);

      for(boolean dark : new boolean[] { false, true }) {
         for(boolean tinted : new boolean[] { false, true }) {
            KpiCard card = compared(Layout.TREND_BESIDE);
            card.setTinted(tinted);
            TextVSAssemblyInfo info =
               info(card, dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT);
            info.setPixelSize(new Dimension(420, 200));
            run(info, data().build());
            ResolvedRun bar = bar(info);
            assertEquals(ProgressRun.defaultFill(dark), bar.getAwtColor(), "as before");
            assertEquals(Tone.MUTED.fill(dark), bar.getAwtTrack(), "as before");

            info.getKpiCard().setAccent(violet);
            assertEquals(violet, bar(info).getAwtColor());
            assertEquals(Tone.MUTED.fill(dark), bar(info).getAwtTrack());

            info.getKpiCard().setAccent(Tone.MUTED.fill(dark));
            assertEquals(ProgressRun.defaultFill(dark), bar(info).getAwtColor(), "too near");
            assertEquals(Tone.MUTED.fill(dark), bar(info).getAwtTrack());

            info.getRichTitle().getRun("target").setForeground(RunColor.fixed(Color.RED));
            assertEquals(Color.RED, bar(info).getAwtColor());
            assertEquals(Tone.MUTED.fill(dark), bar(info).getAwtTrack());
         }
      }
   }

   private static ResolvedRun bar(TextVSAssemblyInfo info) {
      boolean dark = info.getVizMark() == VizMark.MODERN_DARK;
      return info.resolveCardTitle(dark, false).getCells().stream()
         .flatMap(cell -> cell.getLines().stream()).flatMap(line -> line.getRuns().stream())
         .filter(run -> "progress".equals(run.getKind())).findFirst().orElseThrow();
   }

   @ParameterizedTest
   @EnumSource(Layout.class)
   void aTrendIsRefusedOnlyWhereItHasPointsAndNoRoom(Layout layout) {
      TextVSAssemblyInfo info = info(pictured(layout), VizMark.MODERN_LIGHT);
      Set<Boolean> seen = new HashSet<>();

      for(int width = 420; width >= 40; width -= 4) {
         info.setPixelSize(new Dimension(width, 200));
         run(info, data().build());
         boolean refused = info.resolveCardTitle(false, false).isTrendRefused();
         assertEquals(!drawn(info).containsKey("trend"), refused, "width " + width);
         seen.add(refused);

         run(info, data().trend(Arrays.asList(null, 5d)).build());
         assertFalse(info.resolveCardTitle(false, false).isTrendRefused(), "nothing to draw");
      }

      assertEquals(Set.of(true, false), seen);
   }

   @Test
   void theTrendGoesFirstWhenACardIsNarrowed() {
      TextVSAssemblyInfo info = info(pictured(Layout.TREND_BESIDE), VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo plain = info(compared(Layout.TREND_BESIDE), VizMark.MODERN_LIGHT);
      run(info, data().build());
      run(plain, data().build());
      boolean shown = true;
      int gone = 0;

      for(int width = 500; width >= 60; width -= 2) {
         info.setPixelSize(new Dimension(width, 200));
         Map<String, ResolvedRun> drawn = drawn(info);
         assertTrue(shown || !drawn.containsKey("trend"), "it never comes back: " + width);
         shown = drawn.containsKey("trend");

         if(shown) {
            assertTrue(drawn.keySet().containsAll(
               List.of("41200", "6.2%", "vs previous month", "New MRR", "82% of 50,000")),
                       width + " " + drawn.keySet());
            assertTrue(drawn.get("trend").getWidth() >= TrendRun.FILL_MIN_WIDTH);
         }
         else if(gone == 0) {
            gone = width;
            assertTrue(drawn.containsKey("vs previous month"), "only the trend went: " + width);
         }
      }

      assertTrue(gone > 60, "premise");
   }

   @ParameterizedTest
   @EnumSource(Layout.class)
   void aNumberIsWholeCompactOrNotThere(Layout layout) {
      KpiCard card = pictured(layout);
      card.setChangeDisplay(ChangeDisplay.BOTH);
      card.setTargetDisplay(TargetDisplay.DIFFERENCE);
      card.setUnit(null);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      run(info, data().value(319500).change(19500).percentChange(0.065).targetChange(-80500)
         .targetLabel("80% of 400,000").build());
      Set<String> cut = new TreeSet<>();

      for(int width = 420; width >= 40; width--) {
         info.setPixelSize(new Dimension(width, 200));

         for(ResolvedCell cell : info.resolveCardTitle(false, false).getCells()) {
            for(ResolvedLine line : cell.getLines()) {
               for(ResolvedRun run : line.getRuns()) {
                  String text = run.getText();
                  boolean inside = run.getX() + run.getWidth() <= cell.getX() + cell.getWidth();

                  // the target's label is words, which end where the room does
                  if(text != null && text.matches(".*[0-9].*") && !text.startsWith("8") &&
                     (!inside || !NUMBERS.contains(text)))
                  {
                     cut.add(width + " " + text);
                  }
               }
            }
         }
      }

      assertEquals(Set.of(), cut);
   }

   // the drawn runs by text, and the icon and the trend by their kind
   private static Map<String, ResolvedRun> drawn(TextVSAssemblyInfo info) {
      Map<String, ResolvedRun> runs = new LinkedHashMap<>();
      boolean dark = info.getVizMark() == VizMark.MODERN_DARK;

      for(ResolvedCell cell : info.resolveCardTitle(dark, false).getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            line.getRuns().forEach(run -> runs.put(
               List.of("icon", "trend").contains(String.valueOf(run.getKind())) ?
                  run.getKind() : String.valueOf(run.getText()).strip(), run));
         }
      }

      return runs;
   }

   private static final Set<String> NUMBERS = Set.of(
      "319500", "319.5K", "320K", "+19500", "+19.5K", "(6.5%)", "-80500", "-80.5K");
}
