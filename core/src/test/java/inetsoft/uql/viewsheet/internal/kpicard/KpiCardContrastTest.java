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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.model.VSTextModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The muted, good and bad words of a card can be read on its tint: 4.5 to 1 on the colour that is
 * drawn.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardContrastTest {
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void theMutedTextIsReadableOnEveryTint(boolean dark) {
      VizContext look = VizContext.of(mark(dark));
      List<Color> accents = new ArrayList<>(List.of(VSChartPaletteDefaults.activePalette(look)));
      assertTrue(accents.size() > 5, "premise: a palette");
      accents.add(null);

      for(Color accent : accents) {
         TextVSAssemblyInfo info = card(dark, accent);
         Color fill = drawn(info, PAGES.get(dark));

         for(String id : List.of("label", "unit", "targetLabel")) {
            double contrast = contrast(color(info, dark, id), fill);
            assertTrue(contrast >= 4.5, id + " on " + accent + ": " + contrast);
         }
      }
   }

   /** The change with its arrow, and the difference to the target. */
   @ParameterizedTest
   @CsvSource({ "false, 0", "false, 1", "true, 0", "true, 1" })
   void goodAndBadAreReadableOnEveryTint(boolean dark, int rule) {
      List<Color> accents = new ArrayList<>(
         List.of(VSChartPaletteDefaults.activePalette(VizContext.of(mark(dark)))));
      accents.add(null);
      Color tone = (rule == 0 ? Tone.GOOD : Tone.BAD).ink(dark);
      int changed = 0;

      for(Color accent : accents) {
         TextVSAssemblyInfo info = ruled(dark, accent, rule);
         String saved = KpiCardFixtures.write(info.getRichTitle());
         Color fill = drawn(info, PAGES.get(dark));
         Color change = color(info, dark, "change");

         for(Color ink : List.of(change, color(info, dark, "target"), arrow(info, dark))) {
            assertEquals(change, ink, "one colour on " + accent);
            assertTrue(contrast(ink, fill) >= 4.5, ink + " on " + accent + ": " +
               contrast(ink, fill));
         }

         changed += change.equals(tone) ? 0 : 1;
         assertEquals(contrast(tone, fill) >= 4.6, change.equals(tone), "changed only if needed");
         assertEquals(saved, KpiCardFixtures.write(info.getRichTitle()), "nothing is stored");
      }

      assertTrue(changed > 0, "premise: some tint needs it");
      TextVSAssemblyInfo plain = ruled(dark, null, rule);
      plain.getKpiCard().setTinted(false);
      assertEquals(tone, color(plain, dark, "change"), "without a tint");
      assertEquals(tone, arrow(plain, dark));
   }

   /** What the author set beside the rules stays, and so does a piece with a fill. */
   @Test
   void ownColoursOfTheRulesAndFillsStay() {
      TextVSAssemblyInfo info = ruled(true, null, 1);
      Color own = new Color(0x777777);
      info.getRichTitle().getRun("change").getMatch().setRunForeground(RunColor.fixed(own));
      CellBox box = new CellBox();
      box.setBackground(RunColor.fixed(Color.BLACK));
      info.getRichTitle().getCells().stream()
         .filter(cell -> cell.getRuns().contains(info.getRichTitle().getRun("target")))
         .forEach(cell -> cell.setBox(box));
      assertEquals(own, color(info, true, "change"));
      assertNotEquals(Tone.BAD.ink(true), arrow(info, true));
      assertEquals(Tone.BAD.ink(true), color(info, true, "target"));
   }

   /** A card as it is seeded: the colours were recorded before any tone could change. */
   @ParameterizedTest
   @CsvSource({ "false, 0, #646464, #19766d", "false, 1, #646464, #9d5817",
                "true, 0, #a8a5ad, #3fbfb2", "true, 1, #a8a5ad, #e8954a" })
   void aDefaultCardKeepsEveryColour(boolean dark, int rule, String muted, String tone) {
      TextVSAssemblyInfo info = ruled(dark, null, rule);
      info.getKpiCard().setTinted(false);
      assertEquals(Color.decode(muted), color(info, dark, "label"));
      assertEquals(Color.decode(muted), color(info, dark, "compareLabel"));
      assertEquals(Color.decode(tone), color(info, dark, "change"));
      assertEquals(Color.decode(tone), color(info, dark, "target"));
      assertEquals(Color.decode(tone), arrow(info, dark));
   }

   /** Without a tint, on a middle fill and on one that doesn't suit the look. */
   @ParameterizedTest
   @CsvSource({ "false, #A4A4A5, 0", "false, #A4A4A5, 1", "true, #A4A4A5, 0", "true, #A4A4A5, 1",
                "false, #808080, 0", "false, #808080, 1", "true, #808080, 0", "true, #808080, 1",
                "false, #203040, 0", "false, #203040, 1", "true, #F0F0F0, 0", "true, #F0F0F0, 1" })
   void everyToneIsReadableOnAFillOfTheAuthor(boolean dark, String background, int rule) {
      TextVSAssemblyInfo info = ruled(dark, null, rule);
      info.getKpiCard().setTinted(false);
      fill(info, background, 100);
      Color fill = Color.decode(background);
      assertEquals(fill, drawn(info, null), "premise: no tint");
      assertTrue(contrast((rule == 0 ? Tone.GOOD : Tone.BAD).ink(dark), fill) < 4.5, "premise");
      assertTrue(contrast(Tone.MUTED.ink(dark), fill) < 4.5, "premise");
      String saved = KpiCardFixtures.write(info.getRichTitle());

      for(Color ink : List.of(color(info, dark, "label"), color(info, dark, "compareLabel"),
                              color(info, dark, "change"), color(info, dark, "target"),
                              arrow(info, dark)))
      {
         assertTrue(contrast(ink, fill) >= 4.5, ink + ": " + contrast(ink, fill));
      }

      Color own = new Color(0x777777);
      info.getRichTitle().getRun("label").setForeground(RunColor.fixed(own));
      assertEquals(own, color(info, dark, "label"), "the author's colour stays");
      info.getRichTitle().getRun("label").setForeground(RunColor.tone(Tone.MUTED));
      assertEquals(saved, KpiCardFixtures.write(info.getRichTitle()), "nothing is stored");
   }

   @ParameterizedTest
   @CsvSource({ "false, #FF0000", "true, #FF0000", "false,", "true," })
   void aCardWithoutAFillIsReadOnThePage(boolean dark, String background) {
      TextVSAssemblyInfo info = ruled(dark, null, 0);
      info.getKpiCard().setTinted(false);
      Color page = new Color(0x808080);
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackgroundValue("#808080");
      info.setViewsheet(vs);

      if(background == null) {
         info.getFormat().getDefaultFormat().setBackgroundValue(null);
         assertNull(info.getCardBox().fill(), "premise");
      }
      else {
         fill(info, background, 0);
      }

      for(String id : List.of("label", "change")) {
         assertTrue(contrast(color(info, dark, id), page) >= 4.5, id);
      }
   }

   @Test
   void theDefaultDarkTintTakesTheNextLighterGrey() {
      TextVSAssemblyInfo info = card(true, null);
      assertEquals(4.07, contrast(new Color(0xA8A5AD), drawn(info, PAGES.get(true))), 0.1,
                   "premise: the muted tone itself");
      Color label = color(info, true, "label");
      assertTrue(contrast(label, drawn(info, PAGES.get(true))) < 4.8, "not more than needed");
      assertTrue(label.getRed() > 0xA8 && label.getRed() < 0xC0, label.toString());
   }

   @Test
   void aReadableToneStays() {
      assertEquals(Tone.MUTED.ink(false), color(card(false, null), false, "label"));

      for(boolean dark : new boolean[] { false, true }) {
         TextVSAssemblyInfo info = card(dark, null);
         info.getKpiCard().setTinted(false);
         assertEquals(Tone.MUTED.ink(dark), color(info, dark, "label"), "without a tint");
      }
   }

   @Test
   void theAuthorsColourAndTheOtherTonesStay() {
      TextVSAssemblyInfo info = card(true, null);
      String saved = KpiCardFixtures.write(info.getRichTitle());
      Color own = new Color(0x777777);
      info.getRichTitle().getRun("label").setForeground(RunColor.fixed(own));
      info.getRichTitle().getRun("unit").setForeground(RunColor.tone(Tone.WARNING));
      assertEquals(own, color(info, true, "label"));
      assertEquals(Tone.WARNING.ink(true), color(info, true, "unit"));

      info.getRichTitle().getRun("label").setForeground(RunColor.tone(Tone.MUTED));
      info.getRichTitle().getRun("unit").setForeground(RunColor.tone(Tone.MUTED));
      color(info, true, "label");
      assertEquals(saved, KpiCardFixtures.write(info.getRichTitle()), "nothing is stored");
   }

   @Test
   void aRuleInTheMutedToneIsReadableToo() {
      TextVSAssemblyInfo info = card(true, null);
      RunHighlight rule = new RunHighlight();
      rule.setName("Quiet");
      rule.setRunForeground(RunColor.tone(Tone.MUTED));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Quiet", rule);
      TitleRun value = info.getRichTitle().getRun("value");
      value.setHighlightGroup(group);
      value.setMatchName("Quiet");

      double contrast = contrast(color(info, true, "value"), drawn(info, PAGES.get(true)));

      assertTrue(contrast >= 4.5, "" + contrast);
      assertEquals(RunColor.tone(Tone.MUTED), rule.getRunForeground(), "nothing is stored");
   }

   @Test
   void aBoxWithItsOwnFillKeepsTheTone() {
      TextVSAssemblyInfo info = card(true, null);
      CellBox box = new CellBox();
      box.setBackground(RunColor.fixed(Color.BLACK));
      info.getRichTitle().getCells().stream()
         .filter(cell -> cell.getRuns().contains(info.getRichTitle().getRun("label")))
         .forEach(cell -> cell.setBox(box));
      assertEquals(Tone.MUTED.ink(true), color(info, true, "label"));
   }

   @ParameterizedTest
   @CsvSource({ "false, #203040", "true, #f0f0f0", "false, #777777", "true, #777777" })
   void anyFillOfTheAuthorIsReadable(boolean dark, String background) {
      TextVSAssemblyInfo info = card(dark, null);
      info.getFormat().getUserDefinedFormat().setBackgroundValue(background);
      info.getFormat().getUserDefinedFormat().setAlphaValue(100);
      double contrast = contrast(color(info, dark, "label"), drawn(info, null));
      assertTrue(contrast >= 4.5, background + ": " + contrast);
   }

   // the card lets the page show through
   @Test
   void thePageOfTheDashboardCounts() {
      TextVSAssemblyInfo info = card(true, null);
      Color page = new Color(0x505050);
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().getFormat().getUserDefinedFormat().setBackgroundValue("#505050");
      info.setViewsheet(vs);
      double contrast = contrast(color(info, true, "label"), drawn(info, page));
      assertTrue(contrast >= 4.5, "" + contrast);
   }

   @ParameterizedTest
   @CsvSource({ "false,", "true,", "false, #A4A4A5", "true, #808080" })
   void theBrowserGetsTheSameColour(boolean dark, String background) {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.setVSAssemblyInfo(ruled(dark, null, 1));
      vs.addAssembly(text);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();

      if(background != null) {
         info.getKpiCard().setTinted(false);
         fill(info, background, 100);
      }

      JsonNode model = new ObjectMapper().valueToTree(new VSTextModel(text, rvs));

      List<String> colours = model.path("richTitle").findValues("runs").stream()
         .flatMap(runs -> runs.findValuesAsText("color").stream()).toList();

      for(String id : List.of("label", "change")) {
         Color ink = color(info, dark, id);
         assertTrue(colours.contains(String.format("#%06x", ink.getRGB() & 0xffffff)),
                    id + " " + ink + " in " + colours);
      }
   }

   private static void fill(TextVSAssemblyInfo info, String background, int alpha) {
      VSFormat format = info.getFormat().getUserDefinedFormat();
      format.setBackgroundValue(background);
      format.setAlphaValue(alpha);
   }

   private static TextVSAssemblyInfo card(boolean dark, Color accent) {
      KpiCard card = new KpiCard();
      card.setLabel("New MRR");
      card.setUnit("USD");
      card.setTargetValue("50000");
      card.setTinted(true);
      card.setAccent(accent);
      TextVSAssemblyInfo info = KpiCardFixtures.info(card, mark(dark));
      info.initDefaultFormat();
      KpiCardFixtures.run(info, KpiCardFixtures.data().build());
      return info;
   }

   // with a change and a difference to the target that match the first or second seeded rule
   private static TextVSAssemblyInfo ruled(boolean dark, Color accent, int rule) {
      KpiCard card = new KpiCard();
      card.setLabel("New MRR");
      card.setComparison(KpiCard.Comparison.PREVIOUS_PERIOD);
      card.setPolarity(Polarity.HIGHER_BETTER);
      card.setTargetValue("50000");
      card.setTargetDisplay(KpiCard.TargetDisplay.DIFFERENCE);
      card.setTinted(true);
      card.setAccent(accent);
      TextVSAssemblyInfo info = KpiCardFixtures.info(card, mark(dark));
      info.initDefaultFormat();
      KpiCardFixtures.run(info, KpiCardFixtures.data().build());

      for(String id : List.of("direction", "change", "target")) {
         TitleRun run = info.getRichTitle().getRun(id);
         run.setMatchName(
            ((RunHighlightGroup) run.getHighlightGroup()).getRules().get(rule).getName());
      }

      return info;
   }

   private static Color arrow(TextVSAssemblyInfo info, boolean dark) {
      return info.resolveCardTitle(dark, false).getCells().stream()
         .flatMap(cell -> cell.getLines().stream()).flatMap(line -> line.getRuns().stream())
         .filter(run -> run.getShape() != null).findFirst().orElseThrow().getAwtColor();
   }

   private static VizMark mark(boolean dark) {
      return dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
   }

   private static Color color(TextVSAssemblyInfo info, boolean dark, String id) {
      String text = RichTitleText.runText(
         (TextRun) info.getRuntimeRichTitle().getRun(id), info.getRichTitleFormat());

      return info.resolveCardTitle(dark, false).getCells().stream()
         .flatMap(cell -> cell.getLines().stream()).flatMap(line -> line.getRuns().stream())
         .filter(run -> text.equals(run.getText())).findFirst().orElseThrow().getAwtColor();
   }

   // source-over by hand
   private static Color drawn(TextVSAssemblyInfo info, Color page) {
      Color fill = info.getCardBox().fill();

      if(page == null) {
         assertEquals(255, fill.getAlpha(), "premise: opaque");
         return fill;
      }

      double alpha = fill.getAlpha() / 255d;
      return new Color(over(fill.getRed(), page.getRed(), alpha),
                       over(fill.getGreen(), page.getGreen(), alpha),
                       over(fill.getBlue(), page.getBlue(), alpha));
   }

   private static int over(int top, int under, double alpha) {
      return (int) Math.round(top * alpha + under * (1 - alpha));
   }

   private static double contrast(Color a, Color b) {
      double la = luminance(a);
      double lb = luminance(b);
      return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
   }

   private static double luminance(Color color) {
      double sum = 0;
      double[] weights = { 0.2126, 0.7152, 0.0722 };
      float[] parts = color.getRGBColorComponents(null);

      for(int i = 0; i < 3; i++) {
         sum += weights[i] *
            (parts[i] <= 0.04045 ? parts[i] / 12.92 : Math.pow((parts[i] + 0.055) / 1.055, 2.4));
      }

      return sum;
   }

   // the pages of the two looks
   private static final Map<Boolean, Color> PAGES =
      Map.of(false, Color.WHITE, true, new Color(0x1C1B1F));
}
