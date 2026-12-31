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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.report.composition.execution.RichTitleTestHost;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.*;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How the resolver turns an icon and a trend run into content: colours, sizes and when there is
 * none; and what a host without points and a footer draw of them.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RichTitleResolverIconTrendTest {
   private static final TrendPoints POINTS = new TrendPoints(List.of(1d, 2d, 3d), null);
   private static final Color ACCENT = new Color(0x7A3FF2);

   @Test
   void theColourIsTheRulesThenTheRunsThenTheAccentThenTheDefault() {
      for(boolean dark : new boolean[] { false, true }) {
         for(TitleRun run : List.of(icon(), trend(), bar())) {
            assertEquals(ProgressRun.defaultFill(dark), ink(run, dark, null));
            assertEquals(ACCENT, ink(run, dark, ACCENT));

            run.setForeground(RunColor.tone(Tone.BAD));
            assertEquals(Tone.BAD.ink(dark), ink(run, dark, ACCENT));

            RunHighlight rule = RichTitleRuleFixtures.rule(
               "Good", XSchema.DOUBLE, XCondition.GREATER_THAN, 0.0);
            rule.setRunForeground(RunColor.tone(Tone.GOOD));
            RunHighlightGroup group = new RunHighlightGroup();
            group.addHighlight(rule.getName(), rule);
            run.setHighlightGroup(group);
            assertEquals(Tone.BAD.ink(dark), ink(run, dark, ACCENT), "no match yet");
            run.setMatchName("Good");
            assertEquals(Tone.GOOD.ink(dark), ink(run, dark, ACCENT));
         }
      }
   }

   @Test
   void anAccentIsOpaque() {
      Color faint = new Color(0x7A, 0x3F, 0xF2, 20);
      IconRun icon = icon();
      icon.setCircle(true);
      Map<String, RunContent> content = content(faint, icon, trend());
      assertEquals(ACCENT, content.get("t").getColor());
      assertEquals(ACCENT, content.get("i").getColor());
      assertEquals(content(ACCENT, icon, trend()), content);
   }

   @Test
   void anAccentThatWouldBeLostOnTheTrackLeavesTheBarAsItIs() {
      for(boolean dark : new boolean[] { false, true }) {
         Color usual = ProgressRun.defaultFill(dark);
         Color track = Tone.MUTED.fill(dark);
         int kept = 0;

         // every eighth step of each channel
         for(int i = 0; i < 32 * 32 * 32; i++) {
            Color accent = new Color((i >> 10) * 8, (i >> 5 & 31) * 8, (i & 31) * 8);
            boolean clear = PageMarkCheck.contrast(accent, track) >= 1.5;
            assertEquals(clear ? accent : usual, ink(bar(), dark, accent));
            assertEquals(track, track(bar(), dark, accent));
            kept += clear ? 1 : 0;
         }

         assertTrue(kept > 32 * 32 * 16 && kept < 32 * 32 * 32, "most accents: " + kept);
         assertEquals(usual, ink(bar(), dark, usual));
      }
   }

   @Test
   void theAuthorsColoursOfABarAndItsTrackStay() {
      for(boolean dark : new boolean[] { false, true }) {
         Color faint = Tone.MUTED.fill(dark);
         ProgressRun bar = bar();
         bar.setForeground(RunColor.fixed(faint));
         assertEquals(faint, ink(bar, dark, ACCENT));
         assertEquals(faint, track(bar, dark, ACCENT));

         // the accent is compared with the track that is drawn
         bar = bar();
         bar.setTrack(RunColor.fixed(ACCENT));
         assertEquals(ACCENT, track(bar, dark, ACCENT));
         assertEquals(ProgressRun.defaultFill(dark), ink(bar, dark, ACCENT));

         // no better with the default
         Color usual = ProgressRun.defaultFill(dark);
         bar.setTrack(RunColor.fixed(usual));
         Color near = new Color(usual.getRed(), usual.getGreen(), 200);
         assertEquals(near, ink(bar, dark, near));
      }
   }

   @Test
   void neitherTheBoxNorTheTitleColoursThem() {
      RichTitle title = RichTitleTestHost.title(icon(), trend(), new TextRun("x", "a"));
      CellBox box = new CellBox();
      box.setForeground(RunColor.tone(Tone.BAD));
      title.getCells().get(0).setBox(box);
      Map<String, RunContent> content = content(title, format(1), false, null, POINTS);
      assertEquals(Tone.BAD.ink(false), content.get("x").getColor(), "premise");
      assertEquals(ProgressRun.defaultFill(false), content.get("i").getColor());
      assertEquals(ProgressRun.defaultFill(false), content.get("t").getColor());
   }

   @Test
   void theCirclesTintFollowsTheInkAndTheLook() {
      IconRun icon = icon();
      icon.setCircle(true);
      Color light = content(ACCENT, icon).get("i").getIcon().tint();
      Color dark = content(RichTitleTestHost.title(icon), format(1), true, ACCENT, POINTS)
         .get("i").getIcon().tint();
      assertEquals(ACCENT.getRGB() & 0xFFFFFF, light.getRGB() & 0xFFFFFF);
      assertEquals(ACCENT.getRGB() & 0xFFFFFF, dark.getRGB() & 0xFFFFFF);
      assertTrue(dark.getAlpha() > light.getAlpha());

      // its own colour, not the accent
      icon.setForeground(RunColor.tone(Tone.BAD));

      for(boolean look : new boolean[] { false, true }) {
         Color tint = content(RichTitleTestHost.title(icon), format(1), look, ACCENT, POINTS)
            .get("i").getIcon().tint();
         assertEquals(Tone.BAD.ink(look).getRGB() & 0xFFFFFF, tint.getRGB() & 0xFFFFFF);
      }
   }

   @Test
   void theSizesFollowTheFontScale() {
      IconRun icon = icon();
      icon.setCircle(true);
      TrendRun fixed = trend();
      fixed.setWidth(80);
      fixed.setHeight(20);
      RichTitle title = RichTitleTestHost.title(icon, trend());

      TrendSpec spec = content(title, format(1), false, null, POINTS).get("t").getTrend();
      assertEquals(new TrendSpec(POINTS, TrendRun.Type.LINE, true, 0, 40, 32, 1), spec);

      Map<String, RunContent> content = content(title, format(1.5f), false, null, POINTS);
      assertEquals(24, content.get("i").getIcon().size());
      assertEquals(38, content.get("i").getIcon().box());
      assertEquals(new TrendSpec(POINTS, TrendRun.Type.LINE, true, 0, 60, 48, 1.5f),
                   content.get("t").getTrend());
      assertEquals(new TrendSpec(POINTS, TrendRun.Type.LINE, true, 120, 120, 30, 1.5f),
                   content(RichTitleTestHost.title(fixed), format(1.5f), false, null, POINTS)
                      .get("t").getTrend());
      assertEquals(1, content(title, null, false, null, POINTS).get("t").getTrend().scale());
   }

   @Test
   void theTypeAndTheEndDotAreTheRuns() {
      TrendRun run = new TrendRun("t", TrendRun.Type.AREA);
      run.setEndDot(false);
      TrendSpec spec = content(null, run).get("t").getTrend();
      assertEquals(TrendRun.Type.AREA, spec.type());
      assertFalse(spec.endDot());
   }

   @Test
   void whatDrawsNothingHasNoContent() {
      assertEquals(Set.of(), content(null, new IconRun("i", "rocket")).keySet());
      IconRun hidden = icon();
      hidden.applyScript(TitleProperty.VISIBLE, false);
      TrendRun hiddenTrend = trend();
      hiddenTrend.applyScript(TitleProperty.VISIBLE, false);
      assertEquals(Set.of(), content(null, hidden, hiddenTrend).keySet());

      for(TrendPoints points : Arrays.asList(
         null, TrendPoints.NONE, new TrendPoints(List.of(5d), null),
         new TrendPoints(Arrays.asList(null, 5d, Double.NaN), null)))
      {
         RichTitle title = RichTitleTestHost.title(new TextRun("a", "Revenue"), trend());
         TrendRun below = new TrendRun("b", TrendRun.Type.AREA);
         below.setBreakBefore(true);
         title.getCells().get(0).getRuns().add(below);
         Map<String, RunContent> content = content(title, format(1), false, null, points);
         assertEquals(Set.of("a"), content.keySet());

         // no width, no gap and no line
         ResolvedRichTitle resolved =
            RichTitleLayout.layout(title, content, 400, new FakeTextMeasurer());
         ResolvedRichTitle without = RichTitleLayout.layout(
            RichTitleTestHost.title(new TextRun("a", "Revenue")), content, 400,
            new FakeTextMeasurer());
         assertEquals(without.getContentHeight(), resolved.getContentHeight());
         assertEquals(1, resolved.getCells().get(0).getLines().size());
         assertEquals(without.getCells().get(0).getLines().get(0).getWidth(),
                      resolved.getCells().get(0).getLines().get(0).getWidth());
      }
   }

   @Test
   void aChartAndATableDrawTheIconAndNoTrend() throws Exception {
      Viewsheet vs = new Viewsheet();

      for(VSAssembly assembly : List.of(new ChartVSAssembly(vs, "c"),
                                        new TableVSAssembly(vs, "t")))
      {
         RichTitle stored = parse(write(RichTitleTestHost.title(
            icon(), new TextRun("a", "Revenue"), trend(), new TextRun("b", "up")), null));
         assertEquals(4, stored.getRuns().size(), "both are loaded");
         assertEquals(write(stored, null), write(parse(write(stored, null)), null));
         assembly.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
         RichTitleAssemblyInfo host = RichTitleAssemblyInfo.of(assembly);
         host.setRichTitle(stored);
         List<ResolvedRun> runs =
            host.resolveRichTitle(400).getCells().get(0).getLines().get(0).getRuns();
         assertEquals(Arrays.asList("icon", null, null),
                      runs.stream().map(ResolvedRun::getKind).toList());
         assertEquals(runs.get(1).getX() + runs.get(1).getWidth(), runs.get(2).getX(),
                      "the trend leaves no gap");
         assertEquals(4, host.getRichTitle().getRuns().size(), "and both are kept");
      }
   }

   @Test
   void aFooterDrawsNeither() throws Exception {
      RichTitle footer = FooterFixtures.texts("Source: Billing");
      ResolvedRichTitle plain = layout(footer);
      FooterFixtures.add(footer, 0, 0, icon());
      FooterFixtures.add(footer, 0, 0, trend());
      RichTitle stored = parse(write(footer, TitleFooter.TAG));
      assertEquals(3, stored.getRuns().size(), "both are loaded");
      ResolvedRichTitle drawn = layout(stored);
      assertEquals("Source: Billing", FooterFixtures.drawn(drawn));
      assertEquals(plain.getLaneHeight(), drawn.getLaneHeight());
      assertEquals(1, drawn.getCells().get(0).getLines().get(0).getRuns().size());
      assertEquals(write(footer, TitleFooter.TAG), write(stored, TitleFooter.TAG));
   }

   private static ResolvedRichTitle layout(RichTitle footer) {
      return TitleFooter.layout(footer, format(1), 400, 100, false, DataTime.NONE,
                                RunTranslator.NONE, new FakeTextMeasurer(),
                                new ResolvedTitleCache());
   }

   private static Color ink(TitleRun run, boolean dark, Color accent) {
      return content(RichTitleTestHost.title(run), format(1), dark, accent, POINTS)
         .get(run.getId()).getColor();
   }

   private static Map<String, RunContent> content(Color accent, TitleRun... runs) {
      return content(RichTitleTestHost.title(runs), format(1), false, accent, POINTS);
   }

   private static Map<String, RunContent> content(RichTitle title, VSCompositeFormat format,
                                                  boolean dark, Color accent, TrendPoints points)
   {
      return RichTitleResolver.content(title, format, dark, SeriesColors.NONE, KeyEntries.NONE,
                                       false, RunTranslator.NONE, points, accent);
   }

   private static VSCompositeFormat format(float scale) {
      VSCompositeFormat format = new VSCompositeFormat();
      format.setRScaleFont(scale);
      return format;
   }

   private static Color track(ProgressRun run, boolean dark, Color accent) {
      return content(RichTitleTestHost.title(run), format(1), dark, accent, POINTS)
         .get(run.getId()).getProgress().track();
   }

   private static ProgressRun bar() {
      return new ProgressRun("p", "72", "100");
   }

   private static IconRun icon() {
      return new IconRun("i", "mail");
   }

   private static TrendRun trend() {
      return new TrendRun("t", TrendRun.Type.LINE);
   }

   private static String write(RichTitle title, String tag) {
      StringWriter text = new StringWriter();
      PrintWriter writer = new PrintWriter(text);

      if(tag == null) {
         title.writeXML(writer);
      }
      else {
         title.writeXML(writer, tag);
      }

      writer.flush();
      return text.toString();
   }

   private static RichTitle parse(String xml) throws Exception {
      RichTitle title = new RichTitle();
      title.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return title;
   }
}
