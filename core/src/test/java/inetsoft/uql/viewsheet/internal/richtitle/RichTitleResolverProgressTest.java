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

import inetsoft.report.StyleFont;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.TextInputVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How the resolver turns a progress run into a bar: colours, sizes and the fill, and how its
 * value and target read in the dashboard's scope.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class RichTitleResolverProgressTest {
   private static final Color FILL_LIGHT = new Color(0x0490FF);
   private static final Color FILL_DARK = new Color(0x4FA5FF);
   private static final Color TRACK_LIGHT = new Color(0xE4E3E0);
   private static final Color TRACK_DARK = new Color(0x3D3B41);
   private static final Color TITLE_INK = new Color(0x222222);

   @AfterEach
   void clearScriptErrors() {
      // a failed title script is recorded on the thread
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @Test
   void aBarWithNoColoursIsTheModernBlueOnTheMutedTrack() {
      ProgressRun bar = bar("p", "72", "100");

      RunContent light = content(title(bar), format(), false).get("p");
      assertEquals(RunKind.PROGRESS, light.getKind());
      assertNull(light.getText(), "a bar draws no text");
      assertEquals(FILL_LIGHT, light.getColor());
      assertEquals(TRACK_LIGHT, light.getProgress().track());

      RunContent dark = content(title(bar), format(), true).get("p");
      assertEquals(FILL_DARK, dark.getColor());
      assertEquals(TRACK_DARK, dark.getProgress().track());

      // no other blue or grey stands in
      for(RunContent rc : new RunContent[] { light, dark }) {
         assertNotEquals(new Color(0x2563EB), rc.getColor());
         assertNotEquals(new Color(0xE5E7EB), rc.getProgress().track());
      }
   }

   @Test
   void theDefaultsAreTheConstantsAndTheMutedTone() {
      assertEquals(ProgressRun.defaultFill(false), FILL_LIGHT);
      assertEquals(ProgressRun.defaultFill(true), FILL_DARK);
      assertEquals(Tone.MUTED.fill(false), TRACK_LIGHT);
      assertEquals(Tone.MUTED.fill(true), TRACK_DARK);
   }

   @Test
   void aToneFillTakesTheTonesInkAndAToneTrackTheTonesFill() {
      for(boolean dark : new boolean[] { false, true }) {
         ProgressRun bar = bar("p", "72", "100");
         bar.setForeground(RunColor.tone(Tone.GOOD));
         bar.setTrack(RunColor.tone(Tone.NEUTRAL));
         TextRun text = new TextRun("t", "72%");
         text.setForeground(RunColor.tone(Tone.GOOD));
         BadgeRun badge = new BadgeRun("b", "Up");
         badge.setBackground(RunColor.tone(Tone.NEUTRAL));
         Map<String, RunContent> content = content(title(bar, text, badge), format(), dark);
         RunContent rc = content.get("p");

         assertEquals(Tone.GOOD.ink(dark), rc.getColor(), "dark " + dark);
         assertEquals(Tone.NEUTRAL.fill(dark), rc.getProgress().track(), "dark " + dark);
         // the same tone gives a text run the same ink and a badge the same fill
         assertEquals(content.get("t").getColor(), rc.getColor());
         assertEquals(content.get("b").getFill(), rc.getProgress().track());
      }
   }

   @Test
   void aToneSurvivesTheXmlAndFollowsTheLook() throws Exception {
      ProgressRun bar = bar("p", "72", "100");
      bar.setForeground(RunColor.tone(Tone.BAD));
      bar.setTrack(RunColor.tone(Tone.WARNING));
      RichTitle reloaded = reload(title(bar));

      RunContent light = content(reloaded, format(), false).get("p");
      RunContent dark = content(reloaded, format(), true).get("p");
      assertEquals(Tone.BAD.ink(false), light.getColor());
      assertEquals(Tone.BAD.ink(true), dark.getColor());
      assertEquals(Tone.WARNING.fill(false), light.getProgress().track());
      assertEquals(Tone.WARNING.fill(true), dark.getProgress().track());
   }

   @Test
   void aFixedColourIsUsedAsStoredInBothLooks() {
      ProgressRun bar = bar("p", "72", "100");
      bar.setForeground(RunColor.fixed(new Color(0xAA3300)));
      bar.setTrack(RunColor.fixed(new Color(0x101010)));

      for(boolean dark : new boolean[] { false, true }) {
         RunContent rc = content(title(bar), format(), dark).get("p");
         assertEquals(new Color(0xAA3300), rc.getColor(), "dark " + dark);
         assertEquals(new Color(0x101010), rc.getProgress().track(), "dark " + dark);
      }
   }

   @Test
   void neitherTheBoxInkNorTheTitleInkReachesTheBar() {
      for(boolean dark : new boolean[] { false, true }) {
         ProgressRun bar = bar("p", "72", "100");
         TextRun text = new TextRun("t", "72%");
         RichTitle plain = title(bar, text);
         Map<String, RunContent> content = content(plain, format(), dark);
         assertEquals(TITLE_INK, content.get("t").getColor(), "premise: text takes the title ink");
         assertEquals(ProgressRun.defaultFill(dark), content.get("p").getColor());

         CellBox box = new CellBox();
         box.setForeground(RunColor.tone(Tone.BAD));
         plain.getCells().get(0).setBox(box);
         content = content(plain, format(), dark);
         assertEquals(Tone.BAD.ink(dark), content.get("t").getColor(),
                      "premise: text takes the box ink");
         assertEquals(ProgressRun.defaultFill(dark), content.get("p").getColor());
         assertEquals(Tone.MUTED.fill(dark), content.get("p").getProgress().track());
      }
   }

   @Test
   void aSeriesColourNeverReachesTheBar() {
      ProgressRun bar = bar("p", "72", "100");
      RunHighlight rule = RichTitleRuleFixtures.rule("S", XSchema.DOUBLE, XCondition.GREATER_THAN,
                                                     0.0);
      rule.setRunForeground(RunColor.series(SeriesKey.measure("Sum(Sales)")));
      bar.setHighlightGroup(group(rule));
      bar.setMatchName("S");
      SeriesColors series = key -> Color.GREEN;

      RunContent rc = RichTitleResolver.content(title(bar), format(), false, series, false,
                                                RunTranslator.NONE).get("p");
      assertEquals(FILL_LIGHT, rc.getColor());
   }

   @Test
   void aFillBarIsFortyPixelsAtLeastAndEightTall() {
      ProgressBar bar = content(title(bar("p", "72", "100")), format(), false).get("p")
         .getProgress();

      assertEquals(0, bar.fixedWidth(), "0 is a bar that takes the rest of its line");
      assertEquals(ProgressRun.FILL_MIN_WIDTH, bar.minWidth());
      assertEquals(ProgressRun.DEFAULT_HEIGHT, bar.height());
   }

   @Test
   void aFixedBarIsItsWidth() {
      ProgressRun run = bar("p", "72", "100");
      run.setBarWidth(96);
      run.setBarHeight(16);
      ProgressBar bar = content(title(run), format(), false).get("p").getProgress();

      assertEquals(96, bar.fixedWidth());
      assertEquals(96, bar.minWidth(), "a fixed bar never narrows");
      assertEquals(16, bar.height());
   }

   @Test
   void theSizesFollowTheFontScale() {
      ProgressRun fill = bar("f", "72", "100");
      ProgressRun fixed = bar("x", "72", "100");
      fixed.setBarWidth(96);
      fixed.setBarHeight(12);
      VSCompositeFormat half = format();
      half.setRScaleFont(0.5f);
      Map<String, RunContent> content = content(title(fill, fixed), half, false);

      assertEquals(new ProgressBar(0, 20, 4, TRACK_LIGHT, 0.72), content.get("f").getProgress());
      assertEquals(new ProgressBar(48, 48, 6, TRACK_LIGHT, 0.72), content.get("x").getProgress());

      VSCompositeFormat twice = format();
      twice.setRScaleFont(2f);
      content = content(title(fill, fixed), twice, false);
      assertEquals(new ProgressBar(0, 80, 16, TRACK_LIGHT, 0.72), content.get("f").getProgress());
      assertEquals(new ProgressBar(192, 192, 24, TRACK_LIGHT, 0.72),
                   content.get("x").getProgress());
   }

   @Test
   void aTinyScaleKeepsTheBarVisible() {
      ProgressRun fixed = bar("x", "72", "100");
      fixed.setBarWidth(16);
      fixed.setBarHeight(2);
      VSCompositeFormat tiny = format();
      tiny.setRScaleFont(0.01f);
      ProgressBar bar = content(title(fixed), tiny, false).get("x").getProgress();

      assertEquals(1, bar.fixedWidth());
      assertEquals(1, bar.minWidth());
      assertEquals(2, bar.height(), "a bar is at least 2 px tall");

      ProgressBar fill = content(title(bar("f", "72", "100")), tiny, false).get("f")
         .getProgress();
      assertEquals(0, fill.fixedWidth());
      assertEquals(1, fill.minWidth());
   }

   @Test
   void theFontIsTheRunsOwnScaledAndARulesFontIsIgnored() {
      ProgressRun run = bar("p", "72", "100");
      Font own = new StyleFont("Dialog", Font.PLAIN, 20);
      run.setFont(own);
      RunHighlight rule = RichTitleRuleFixtures.rule("Big", XSchema.DOUBLE,
                                                     XCondition.GREATER_THAN, 0.0);
      rule.setFont(new StyleFont("Dialog", Font.BOLD, 40));
      run.setHighlightGroup(group(rule));
      run.setMatchName("Big");
      VSCompositeFormat half = format();
      half.setRScaleFont(0.5f);

      Font font = content(title(run), half, false).get("p").getFont();
      assertEquals(10f, font.getSize2D());
      assertEquals(Font.PLAIN, font.getStyle());

      ProgressRun plain = bar("q", "72", "100");
      VSCompositeFormat titled = format();
      titled.getDefaultFormat().setFont(new StyleFont("Dialog", Font.PLAIN, 13));
      assertEquals(titled.getFont(), content(title(plain), titled, false).get("q").getFont(),
                   "a bar with no font takes the title's");
   }

   @Test
   void theFillIsTheRatioKeptWithinTheTrack() {
      String[] values = { "0", "36", "50", "72", "100", "104", "118", "120", "-20" };
      double[] fills = { 0, 0.36, 0.5, 0.72, 1, 1, 1, 1, 0 };

      for(int i = 0; i < values.length; i++) {
         ProgressBar bar = content(title(bar("p", values[i], "100")), format(), false).get("p")
            .getProgress();
         assertEquals(fills[i], bar.fraction(), 1e-12, "value " + values[i]);
      }
   }

   @Test
   void missingDataDrawsTheTrackOnly() {
      String[][] pairs = { { "", "100" }, { "abc", "100" }, { "72%", "100" }, { "72", "" },
                           { "72", "0" }, { "72", "-5" }, { "72", "abc" }, { "NaN", "100" },
                           { "Infinity", "100" } };

      for(String[] pair : pairs) {
         ProgressRun run = bar("p", pair[0], pair[1]);
         RunContent rc = content(title(run), format(), false).get("p");
         String what = pair[0] + " / " + pair[1];
         assertNotNull(rc, "the track still shows: " + what);
         assertEquals(0, rc.getProgress().fraction(), what);
         assertEquals(TRACK_LIGHT, rc.getProgress().track(), what);
         assertEquals(FILL_LIGHT, rc.getColor(), what);
      }
   }

   @Test
   void hideWhenMissingTakesTheBarOut() {
      ProgressRun missing = bar("m", "72", "0");
      missing.setHideWhenEmpty(true);
      ProgressRun shown = bar("s", "72", "100");
      shown.setHideWhenEmpty(true);
      ProgressRun zero = bar("z", "0", "100");
      zero.setHideWhenEmpty(true);
      Map<String, RunContent> content = content(title(missing, shown, zero), format(), false);

      assertFalse(content.containsKey("m"));
      assertTrue(content.containsKey("s"));
      assertTrue(content.containsKey("z"), "0 % is data, not missing");
   }

   @Test
   void runtimeValuesReadAsTheirLiterals() {
      ProgressRun literal = bar("a", "72", "100");
      ProgressRun spaced = bar("b", " 72 ", " 100 ");
      ProgressRun numbers = bar("c", "=v", "=t");
      numbers.getValue().setRValue(72);
      numbers.getTarget().setRValue(100.0);
      ProgressRun variables = bar("d", "$(v)", "$(t)");
      variables.getValue().setRValue("72");
      variables.getTarget().setRValue("100");
      Map<String, RunContent> content =
         content(title(literal, spaced, numbers, variables), format(), false);

      for(String id : new String[] { "a", "b", "c", "d" }) {
         assertEquals(0.72, content.get(id).getProgress().fraction(), 1e-12, id);
         assertEquals(content.get("a"), content.get(id), id);
      }
   }

   @Test
   void otherRunsResolveAsBefore() {
      TextRun text = new TextRun("t", "Quota");
      TextRun alone = new TextRun("t", "Quota");
      RunContent with = content(title(text, bar("p", "72", "100")), format(), false).get("t");
      RunContent without = content(title(alone), format(), false).get("t");
      assertEquals(without, with);
   }

   // each value form is read in the dashboard's scope
   @Test
   void everyValueFormGivesTheSameRatioAsAValueRunReads() throws Exception {
      input("v", 72);
      input("t", 100);
      String[] values = { "72", "=36 * 2", "$(v)" };
      String[] targets = { "100", "=50 * 2", "$(t)" };

      for(String value : values) {
         for(String target : targets) {
            ProgressRun bar = bar("p", value, target);
            TextRun valueRun = new TextRun("r", value);
            valueRun.setValueRun(true);
            ChartVSAssemblyInfo info = chart(valueRun, bar);
            box().executeDynamicValues(CHART, info.getTitleDynamicValues());
            String what = value + " / " + target;

            assertEquals(0.72, bar.ratio(), 1e-12, what);
            assertEquals(0.72, content(info.getRichTitle(), format(), false).get("p")
               .getProgress().fraction(), 1e-12, what);
            assertEquals("72% of target", RichTitleSpeech.sentence(title(bar), format()), what);
            // the same evaluation as the value run's
            assertEquals(ProgressRun.number(valueRun.getValue().getRuntimeValue(true)),
                         ProgressRun.number(bar.getValue().getRuntimeValue(true)), what);
         }
      }
   }

   // a failing expression leaves a bar missing as it leaves a text run
   @Test
   void aFailingExpressionLeavesTheBarMissingAsItLeavesATextRun() throws Exception {
      TextRun text = new TextRun("r", "=missingThing.x");
      ProgressRun badTarget = bar("p", "72", "=missingThing.x");
      ProgressRun badValue = bar("q", "=missingThing.x", "100");
      ChartVSAssemblyInfo info = chart(text, badTarget, badValue);

      assertDoesNotThrow(() -> box().executeView(CHART, true));

      assertNull(text.getValue().getRValue(), "premise: the text run's value is cleared");
      assertEquals(TextRun.DEFAULT_NULL_TEXT, RichTitleText.runText(text, format()));
      assertNull(badTarget.getTarget().getRValue());
      assertNull(badValue.getValue().getRValue());
      assertNull(badTarget.ratio());
      assertNull(badValue.ratio());

      Map<String, RunContent> content = content(info.getRichTitle(), format(), false);
      assertEquals(0, content.get("p").getProgress().fraction());
      assertEquals(0, content.get("q").getProgress().fraction());
      assertEquals("\u2014 \u2014 \u2014", RichTitleSpeech.sentence(info.getRichTitle(), format()),
                   "each says its missing text");
   }

   private ViewsheetSandbox box() {
      return viewsheetResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   private void input(String name, Object value) {
      Viewsheet vs = viewsheetResource.getRuntimeViewsheet().getViewsheet();
      TextInputVSAssembly input = new TextInputVSAssembly(vs, name);
      input.setSelectedObject(value);
      vs.addAssembly(input);
   }

   private ChartVSAssemblyInfo chart(TitleRun... runs) {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      ChartVSAssembly chart = (ChartVSAssembly) rvs.getViewsheet().getAssembly(CHART);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setRichTitle(title(runs));
      return info;
   }

   private static Map<String, RunContent> content(RichTitle rt, VSCompositeFormat fmt,
                                                  boolean dark)
   {
      return RichTitleResolver.content(rt, fmt, dark);
   }

   private static RichTitle reload(RichTitle title) throws Exception {
      java.io.StringWriter out = new java.io.StringWriter();
      title.writeXML(new java.io.PrintWriter(out));
      RichTitle parsed = new RichTitle();
      parsed.parseXML(inetsoft.util.Tool.parseXML(new java.io.StringReader(out.toString()))
                         .getDocumentElement());
      return parsed;
   }

   private static VSCompositeFormat format() {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getDefaultFormat().setForeground(TITLE_INK);
      return fmt;
   }

   private static ProgressRun bar(String id, String value, String target) {
      return new ProgressRun(id, value, target);
   }

   private static RunHighlightGroup group(RunHighlight... rules) {
      RunHighlightGroup group = new RunHighlightGroup();

      for(RunHighlight rule : rules) {
         group.addHighlight(rule.getName(), rule);
      }

      return group;
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(java.util.Arrays.asList(runs));
      title.getCells().add(cell);
      return title;
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewsheetResource =
      new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(true);
      return event;
   }

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
}
