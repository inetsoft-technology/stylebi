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
package inetsoft.web.composer.vs.richtitle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.report.StyleFont;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.adhoc.model.FormatInfoModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.rule;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A progress bar in the rich title dialog's draft: every field travels both ways, sizes are
 * kept in range, a bar never follows a series, and other runs' draft JSON is unchanged.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressDraftTest {
   @Test
   void everyFieldRoundTripsThroughTheDraft() throws Exception {
      RichTitle title = threeRuns(fullBar());

      String json = MAPPER.writeValueAsString(RichTitleDrafts.fromRichTitle(title));
      RichTitle back = RichTitleDrafts.toRichTitle(MAPPER.readValue(json, RichTitleDraft.class));

      assertEquals(title, back);
      assertEquals(xml(title), xml(back), "the stored XML is the same");
      List<TitleRun> runs = back.getRuns();
      assertEquals(List.of("r1", "r2", "r3"), runs.stream().map(TitleRun::getId).toList());
      assertInstanceOf(TextRun.class, runs.get(0));
      assertInstanceOf(TextRun.class, runs.get(2));
      ProgressRun bar = assertInstanceOf(ProgressRun.class, runs.get(1));
      assertEquals(VALUE, bar.getValue().getDValue());
      assertEquals("$(goal)", bar.getTarget().getDValue());
      assertEquals(120, bar.getBarWidth());
      assertFalse(bar.isFill());
      assertEquals(16, bar.getBarHeight());
      assertEquals(RunColor.fixed(new Color(0xaa3300)), bar.getForeground());
      assertEquals(RunColor.tone(Tone.NEUTRAL), bar.getTrack());
      assertEquals("No quota set", bar.getNullText());
      assertTrue(bar.isHideWhenEmpty());
      assertTrue(bar.isBreakBefore());
      assertEquals("=$(pace)", bar.getDriver().getDValue());
      assertEquals("Roboto-BOLD-13", StyleFont.toString(bar.getFont()));
      List<RunHighlight> rules = bar.getHighlightGroup().getRules();
      assertEquals(List.of("Met", "Close"), rules.stream().map(RunHighlight::getName).toList());
      assertEquals(RunColor.tone(Tone.GOOD), rules.get(0).getRunForeground());
      assertEquals(RunColor.fixed(new Color(0xffb000)), rules.get(1).getRunForeground());
   }

   @Test
   void theDraftUsesTheBrowsersNames() throws Exception {
      JsonNode bar = runNodes(RichTitleDrafts.fromRichTitle(threeRuns(fullBar()))).get(1);

      assertEquals("progress", bar.path("type").asText(), bar.toString());
      assertEquals("r2", bar.path("id").asText());
      assertEquals(VALUE, bar.path("value").asText());
      assertEquals("$(goal)", bar.path("target").asText());
      assertTrue(bar.path("barWidth").isInt(), bar.toString());
      assertEquals(120, bar.path("barWidth").asInt());
      assertEquals(16, bar.path("barHeight").asInt());
      assertEquals("#aa3300", bar.path("foreground").asText());
      assertEquals("tone:neutral", bar.path("track").asText());
      assertEquals("No quota set", bar.path("nullText").asText());
      assertEquals("=$(pace)", bar.path("driver").asText());
      assertTrue(bar.path("hideWhenEmpty").asBoolean());
      assertTrue(bar.path("breakBefore").asBoolean());
      assertEquals(2, bar.path("highlights").size());
      assertEquals("tone:good", bar.path("highlights").path(0).path("foreground").asText());
   }

   @Test
   void aNewBarSendsItsDefaults() throws Exception {
      JsonNode bar = runNodes(RichTitleDrafts.fromRichTitle(threeRuns(
         new ProgressRun("r2", "72", "100")))).get(1);

      assertEquals(0, bar.path("barWidth").asInt(), "Fill: " + bar);
      assertTrue(bar.path("barWidth").isInt(), bar.toString());
      assertEquals(8, bar.path("barHeight").asInt());
      assertTrue(bar.path("foreground").isNull(), "the default blue: " + bar);
      assertTrue(bar.path("nullText").isNull(), "the default missing text: " + bar);
      assertFalse(bar.has("track"), "the muted track is sent as no value: " + bar);
      assertTrue(bar.path("driver").isNull(), "the ratio: " + bar);
      assertEquals(0, bar.path("highlights").size());
      assertFalse(bar.path("hideWhenEmpty").asBoolean());
   }

   // the run the dialog's + Progress adds, as the browser sends it
   @Test
   void theBrowsersNewBarConvertsToTheDefaults() throws Exception {
      ObjectNode bar = MAPPER.createObjectNode();
      bar.put("type", "progress");
      bar.put("id", "r2");
      bar.put("value", "");
      bar.put("target", "");
      bar.putNull("nullText");
      bar.putNull("format");
      bar.putNull("font");
      bar.putNull("foreground");
      bar.put("breakBefore", false);
      bar.put("barWidth", 0);
      bar.put("barHeight", 8);
      bar.putNull("track");
      bar.putNull("driver");
      bar.putNull("highlights");
      bar.put("hideWhenEmpty", false);

      ProgressRun run = assertInstanceOf(ProgressRun.class, convert(bar));

      assertEquals(new ProgressRun("r2", "", ""), run);
      assertTrue(run.isFill());
      assertEquals(ProgressRun.DEFAULT_HEIGHT, run.getBarHeight());
      assertNull(run.getForeground());
      assertNull(run.getTrack());
      assertEquals(TextRun.DEFAULT_NULL_TEXT, run.getNullText());
      assertNull(run.getDriver());
      assertNull(run.getHighlightGroup());
   }

   @Test
   void missingFieldsTakeTheirDefaults() throws Exception {
      ObjectNode bar = MAPPER.createObjectNode();
      bar.put("type", "progress");
      bar.put("id", "r2");

      ProgressRun run = assertInstanceOf(ProgressRun.class, convert(bar));

      assertEquals("", run.getValue().getDValue());
      assertEquals("", run.getTarget().getDValue());
      assertTrue(run.isFill());
      assertEquals(ProgressRun.DEFAULT_HEIGHT, run.getBarHeight());
      assertNull(run.getTrack());
      assertNull(run.getForeground());
      assertEquals(TextRun.DEFAULT_NULL_TEXT, run.getNullText());
      assertEquals(new ProgressRun("r2", "", ""), run);

      bar.putNull("value");
      bar.putNull("target");
      bar.putNull("barWidth");
      bar.putNull("barHeight");

      assertEquals(new ProgressRun("r2", "", ""), convert(bar), "explicit nulls");
   }

   @Test
   void storedSizesAreKeptInRange() throws Exception {
      int[][] widths = { { 5, 16 }, { 15, 16 }, { 16, 16 }, { 96, 96 }, { 1000, 1000 },
                         { 1001, 1000 }, { 5000, 1000 }, { 0, ProgressRun.FILL },
                         { -1, ProgressRun.FILL }, { -300, ProgressRun.FILL } };

      for(int[] w : widths) {
         ObjectNode bar = barNode();
         bar.put("barWidth", w[0]);

         assertEquals(w[1], ((ProgressRun) convert(bar)).getBarWidth(), "width " + w[0]);
      }

      int[][] heights = { { 1, 2 }, { 0, 2 }, { -4, 2 }, { 2, 2 }, { 6, 6 }, { 16, 16 },
                          { 17, 16 }, { 40, 16 } };

      for(int[] h : heights) {
         ObjectNode bar = barNode();
         bar.put("barHeight", h[0]);

         assertEquals(h[1], ((ProgressRun) convert(bar)).getBarHeight(), "height " + h[0]);
      }
   }

   @Test
   void aSeriesFillOrTrackIsDropped() throws Exception {
      ObjectNode bar = barNode();
      bar.put("foreground", SERIES);
      bar.put("track", SERIES);

      ProgressRun run = (ProgressRun) convert(bar);

      assertNull(run.getForeground(), "a series fill");
      assertNull(run.getTrack(), "a series track");
      assertFalse(xml(run).contains("series"), xml(run));

      bar.put("foreground", "tone:nosuch");
      bar.put("track", "not a colour");
      run = (ProgressRun) convert(bar);

      assertNull(run.getForeground(), "an unknown tone");
      assertNull(run.getTrack(), "an unreadable colour");

      bar.put("foreground", "tone:good");
      bar.put("track", "#123456");
      run = (ProgressRun) convert(bar);

      assertEquals(RunColor.tone(Tone.GOOD), run.getForeground(), "a tone stays");
      assertEquals(RunColor.fixed(new Color(0x123456)), run.getTrack(), "a fixed colour stays");
   }

   @Test
   void aRulesSeriesColourIsDropped() throws Exception {
      ObjectNode bar = barNode();
      ObjectNode rule = ruleNode("Met", 1);
      rule.put("foreground", SERIES);
      bar.set("highlights", MAPPER.createArrayNode().add(rule));

      RunHighlight met = convert(bar).getHighlightGroup().getRules().get(0);

      assertNull(met.getRunForeground());
   }

   @Test
   void aBarTakesNoTextFieldsFromTheDraft() throws Exception {
      ObjectNode bar = barNode();
      bar.put("valueRun", true);
      bar.put("spaceBefore", true);
      bar.put("shape", "UP");
      bar.put("background", "tone:bad");
      bar.put("polarity", "HIGHER_WORSE");
      bar.put("showStateWord", true);
      bar.put("leadingDriver", "=x");
      bar.put("tooltip", "tip");
      FormatInfoModel percent = new FormatInfoModel();
      percent.setFormat(XConstants.PERCENT_FORMAT);
      bar.set("format", MAPPER.valueToTree(percent));

      TitleRun run = convert(bar);

      assertEquals(new ProgressRun("r2", "72", "100"), run);
      assertEquals(xml(new ProgressRun("r2", "72", "100")), xml(run));
   }

   @Test
   void aStoredBarSendsNoTextFields() {
      RichTitleDraft.Run bar = RichTitleDrafts.fromRichTitle(threeRuns(fullBar()))
         .getCells().get(0).getRuns().get(1);

      assertEquals("progress", bar.getType());
      assertFalse(bar.isValueRun());
      assertFalse(bar.isSpaceBefore());
      assertNull(bar.getFormat());
      assertNull(bar.getShape());
      assertNull(bar.getBackground());
      assertNull(bar.getPolarity());
      assertFalse(bar.isShowStateWord());
      assertNull(bar.getLeadingDriver());
      assertNull(bar.getTooltip());
   }

   // the same rule as a text run's: only the default is sent as null, and "" is kept
   @Test
   void theMissingTextTravelsAsATextRunsDoes() throws Exception {
      for(String stored : new String[] { null, TextRun.DEFAULT_NULL_TEXT, "No quota set", "" }) {
         ProgressRun bar = new ProgressRun("r2", "72", "100");
         bar.setNullText(stored);
         TextRun text = new TextRun("r2", "72");
         text.setNullText(stored);

         RichTitleDraft.Run barDraft = onlyDraftRun(bar);
         RichTitleDraft.Run textDraft = onlyDraftRun(text);

         assertEquals(textDraft.getNullText(), barDraft.getNullText(), "sent: " + stored);

         ProgressRun barBack = (ProgressRun) roundTrip(bar);
         TextRun textBack = (TextRun) roundTrip(text);

         assertEquals(textBack.getNullText(), barBack.getNullText(), "back: " + stored);
      }

      ProgressRun custom = new ProgressRun("r2", "72", "100");
      custom.setNullText("No quota set");
      assertEquals("No quota set", onlyDraftRun(custom).getNullText());
      assertNull(onlyDraftRun(new ProgressRun("r2", "72", "100")).getNullText());
      ObjectNode blank = barNode();
      blank.put("nullText", "");
      assertEquals("", ((ProgressRun) convert(blank)).getNullText(),
                   "an emptied missing text is kept, as on a text run");
   }

   @Test
   void otherRunsDraftJsonIsUnchanged() throws Exception {
      List<RichTitle> titles = new ArrayList<>();

      for(String name : new String[] { "A", "B", "C", "D" }) {
         titles.add(RichTitleFixtures.pattern(name));
         titles.add(RichTitleFixtures.pattern("gallery-s3.xml", name));
      }

      RichTitle kinds = threeRuns(new SymbolRun("r2", SymbolShape.DOT));
      kinds.getCells().get(0).getRuns().add(new BadgeRun("r4", "12%"));
      kinds.getCells().get(0).getRuns().add(new KeyRun("r5"));
      titles.add(kinds);
      int checked = 0;

      for(RichTitle title : titles) {
         for(JsonNode run : runNodes(RichTitleDrafts.fromRichTitle(title))) {
            assertEquals(RUN_KEYS, keys(run), run.toString());
            checked++;
         }
      }

      assertTrue(checked > 20, "premise: every kind of run but a bar: " + checked);
   }

   @Test
   void aTitleWithoutABarRoundTripsAsBefore() throws Exception {
      for(String name : new String[] { "A", "B", "C", "D" }) {
         for(RichTitle pattern : new RichTitle[] { RichTitleFixtures.pattern(name),
                                                   RichTitleFixtures.pattern("gallery-s3.xml",
                                                                             name) })
         {
            String json = MAPPER.writeValueAsString(RichTitleDrafts.fromRichTitle(pattern));
            RichTitle back =
               RichTitleDrafts.toRichTitle(MAPPER.readValue(json, RichTitleDraft.class));

            assertFalse(json.contains("\"target\"") || json.contains("\"barWidth\"") ||
                           json.contains("\"barHeight\"") || json.contains("\"track\""), json);
            assertEquals(pattern, back, name);
            assertEquals(xml(pattern), xml(back), name);
            assertEquals(json, MAPPER.writeValueAsString(RichTitleDrafts.fromRichTitle(back)),
                         name);
         }
      }
   }

   @Test
   void twoBarsKeepTheirOwnFields() throws Exception {
      ProgressRun fixed = new ProgressRun("r1", "36", "100");
      fixed.setBarWidth(96);
      fixed.setTrack(RunColor.tone(Tone.GOOD));
      ProgressRun fill = new ProgressRun("r2", "=Text1.value", "$(goal)");
      fill.setBarHeight(4);
      fill.setForeground(RunColor.fixed(new Color(0x123456)));
      RichTitle title = oneRun(fixed);
      title.getCells().get(0).getRuns().add(fill);

      RichTitle back = roundTrip(title);

      assertEquals(title, back);
      assertEquals(List.of(fixed, fill), back.getRuns());
   }

   // a bar with every field off its default
   private static ProgressRun fullBar() {
      ProgressRun bar = new ProgressRun("r2", VALUE, "$(goal)");
      bar.setBarWidth(120);
      bar.setBarHeight(16);
      bar.setForeground(RunColor.fixed(new Color(0xaa3300)));
      bar.setTrack(RunColor.tone(Tone.NEUTRAL));
      bar.setNullText("No quota set");
      bar.setHideWhenEmpty(true);
      bar.setBreakBefore(true);
      bar.setDriver("=$(pace)");
      bar.setFont(StyleFont.decode("Roboto-BOLD-13"));
      RunHighlight met = rule("Met", XSchema.DOUBLE, XCondition.GREATER_THAN, 1.0);
      met.setRunForeground(RunColor.tone(Tone.GOOD));
      RunHighlight close = rule("Close", XSchema.DOUBLE, XCondition.GREATER_THAN, 0.5);
      close.setRunForeground(RunColor.fixed(new Color(0xffb000)));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(met.getName(), met);
      group.addHighlight(close.getName(), close);
      bar.setHighlightGroup(group);
      return bar;
   }

   // one cell: a text run, the run, then a text run
   private static RichTitle threeRuns(TitleRun middle) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "72%"));
      cell.getRuns().add(middle);
      cell.getRuns().add(new TextRun("r3", "Target $3.2M"));
      title.getCells().add(cell);
      return title;
   }

   private static RichTitle oneRun(TitleRun run) {
      RichTitle title = threeRuns(run);
      title.getCells().get(0).getRuns().remove(2);
      title.getCells().get(0).getRuns().remove(0);
      return title;
   }

   private static RichTitleDraft.Run onlyDraftRun(TitleRun run) {
      return RichTitleDrafts.fromRichTitle(oneRun(run)).getCells().get(0).getRuns().get(0);
   }

   private static TitleRun roundTrip(TitleRun run) throws Exception {
      return roundTrip(oneRun(run)).getRuns().get(0);
   }

   private static RichTitle roundTrip(RichTitle title) throws Exception {
      String json = MAPPER.writeValueAsString(RichTitleDrafts.fromRichTitle(title));
      return RichTitleDrafts.toRichTitle(MAPPER.readValue(json, RichTitleDraft.class));
   }

   // a bar of 72 against 100 with nothing else set, as the browser sends it
   private static ObjectNode barNode() {
      ObjectNode bar = MAPPER.createObjectNode();
      bar.put("type", "progress");
      bar.put("id", "r2");
      bar.put("value", "72");
      bar.put("target", "100");
      return bar;
   }

   // a Driver >= threshold rule in the condition dialog's form
   private static ObjectNode ruleNode(String name, double threshold) throws Exception {
      String condition = "{\"jsonType\":\"condition\",\"field\":{\"classType\":\"ColumnRef\"," +
         "\"name\":\"Driver\",\"view\":\"Driver\",\"dataType\":\"double\",\"dataRefModel\":" +
         "{\"classType\":\"AttributeRef\",\"name\":\"Driver\",\"attribute\":\"Driver\"," +
         "\"view\":\"Driver\",\"dataType\":\"double\"}},\"operation\":4,\"values\":" +
         "[{\"value\":" + threshold + ",\"type\":\"VALUE\"}],\"level\":0,\"equal\":true," +
         "\"negated\":false}";
      ObjectNode rule = MAPPER.createObjectNode();
      rule.put("name", name);
      rule.set("conditions", MAPPER.createArrayNode().add(MAPPER.readTree(condition)));
      rule.putNull("background");
      rule.putNull("font");
      return rule;
   }

   // the run converted from a draft of a plain title plus the run
   private static TitleRun convert(ObjectNode run) throws Exception {
      ObjectNode tree = MAPPER.valueToTree(RichTitleDrafts.fromPlain("x"));
      ((ArrayNode) tree.get("cells").get(0).get("runs")).add(run);
      RichTitleDraft draft = MAPPER.treeToValue(tree, RichTitleDraft.class);
      return RichTitleDrafts.toRichTitle(draft).getRuns().get(1);
   }

   private static List<JsonNode> runNodes(RichTitleDraft draft) {
      List<JsonNode> runs = new ArrayList<>();

      for(JsonNode cell : MAPPER.valueToTree(draft).get("cells")) {
         cell.get("runs").forEach(runs::add);
      }

      return runs;
   }

   private static Set<String> keys(JsonNode node) {
      Set<String> keys = new TreeSet<>();

      for(Iterator<String> it = node.fieldNames(); it.hasNext(); ) {
         keys.add(it.next());
      }

      return keys;
   }

   private static String xml(RichTitle title) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      title.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static String xml(TitleRun run) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      run.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static final ObjectMapper MAPPER = new ObjectMapper();
   private static final String VALUE = "=Text1.value * 2 < 3 && \"a\" != 'b'";
   private static final String SERIES = "series:f=Region;v=West";
   // the keys every run that is not a bar sends, as before bars
   private static final Set<String> RUN_KEYS = new TreeSet<>(List.of(
      "type", "valueRun", "spaceBefore", "id", "name", "value", "nullText", "format", "font",
      "foreground", "breakBefore", "shape", "driver", "background", "highlights",
      "hideWhenEmpty", "polarity", "showStateWord", "leadingDriver", "tooltip"));
}
