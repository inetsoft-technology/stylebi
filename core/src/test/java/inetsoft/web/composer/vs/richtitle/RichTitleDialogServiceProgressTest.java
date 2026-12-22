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
package inetsoft.web.composer.vs.richtitle;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.TextInputVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A progress bar in the rich title dialog: the preview evaluates its value and target in the
 * chart's scope and draws the bar, a failing value or target is reported on its own field, and
 * OK stores the bar the dialog opens again.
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
class RichTitleDialogServiceProgressTest {
   @BeforeEach
   void setUp() {
      AssetDataCache.getCache().clear();
      service = new RichTitleDialogService(viewsheetService);
      info().setVizMark(VizMark.MODERN_LIGHT);
   }

   @AfterEach
   void tearDown() {
      AssetDataCache.getCache().clear();
   }

   @Test
   void thePreviewDrawsABarFromItsValueAndTargetInTheChartsScope() throws Exception {
      input("goal", 100);
      input("done", 72);
      String[][] forms = { { "72", "100" }, { "=36 * 2", "$(goal)" }, { "$(done)", "=50 * 2" } };

      for(String[] form : forms) {
         String what = form[0] + " / " + form[1];
         RichTitlePreviewModel model = preview(draftWith(barNode("r2", form[0], form[1])));
         ResolvedRun bar = onlyBar(model);

         assertTrue(bar.getWidth() >= ProgressRun.FILL_MIN_WIDTH, what + ": " + bar.getWidth());
         assertEquals(Math.round(bar.getWidth() * 0.72), (long) bar.getFillWidth(), what);
         assertEquals(ProgressRun.DEFAULT_HEIGHT, bar.getHeight(), what);
         assertEquals("#0490ff", bar.getColor(), what);
         assertEquals("#e4e3e0", bar.getTrackColor(), what);
         RichTitleRunPreview run = model.getRuns().get(1);
         assertEquals("r2", run.getId());
         assertEquals(XSchema.DOUBLE, run.getDriverType(), what);
         assertEquals(0.72, Double.parseDouble(run.getDriverText()), 1e-12, what);
         assertNull(run.getFindings(), what);
         assertTrue(model.getSpoken().contains("72% of target"), what + ": " + model.getSpoken());
         assertEquals("Sales", model.getFlatText(), what);
      }
   }

   @Test
   void theBarFollowsTheChartsLook() throws Exception {
      info().setVizMark(VizMark.MODERN_DARK);

      ResolvedRun bar = onlyBar(preview(draftWith(barNode("r2", "72", "100"))));

      assertEquals("#4fa5ff", bar.getColor());
      assertEquals("#3d3b41", bar.getTrackColor());
   }

   @Test
   void aMatchingRuleColoursTheFillOnly() throws Exception {
      ResolvedRun plain = onlyBar(preview(draftWith(barNode("r2", "72", "100"))));
      ObjectNode node = barNode("r2", "72", "100");
      node.set("highlights", MAPPER.createArrayNode().add(ruleNode("Met", 1, "tone:good"))
         .add(ruleNode("Close", 0.5, "#ffb000")));

      RichTitlePreviewModel model = preview(draftWith(node));
      ResolvedRun ruled = onlyBar(model);

      assertEquals("Close", model.getRuns().get(1).getMatch());
      assertEquals("#ffb000", ruled.getColor());
      assertEquals(plain.getTrackColor(), ruled.getTrackColor());
      assertEquals(plain.getWidth(), ruled.getWidth());
      assertEquals(plain.getFillWidth(), ruled.getFillWidth());
      assertEquals(plain.getHeight(), ruled.getHeight());
   }

   @Test
   void aMissingTargetDrawsTheTrackAndAHiddenBarTakesNoSpace() throws Exception {
      ResolvedRun bar = onlyBar(preview(draftWith(barNode("r2", "72", "=0"))));

      assertEquals(0, bar.getFillWidth());
      assertEquals("#e4e3e0", bar.getTrackColor());
      assertTrue(bar.getWidth() >= ProgressRun.FILL_MIN_WIDTH);

      ObjectNode hidden = barNode("r2", "72", "=0");
      hidden.put("hideWhenEmpty", true);
      RichTitlePreviewModel model = preview(draftWith(hidden));

      assertTrue(bars(model).isEmpty(), "a hidden bar is not drawn");
      assertEquals("Sales", model.getSpoken());
   }

   // the dialog reports a failing bar expression on its field, as it does a text run's value
   @Test
   void aFailingValueOrTargetIsReportedOnItsOwnField() throws Exception {
      ObjectNode driver = barNode("r5", "72", "100");
      driver.put("driver", "=nosuch4.value");
      RichTitleDraft draft = draftWith(List.of(
         runNode("text", "r2", "=nosuch.value"), barNode("r3", "72", "=nosuch2.value"),
         barNode("r4", "=nosuch3.value", "100"), driver));

      RichTitlePreviewModel model = preview(draft);

      assertNull(model.getRuns().get(0).getFindings(), "a working run has none");
      assertScript(model, "r2", RichTitleFinding.Field.VALUE, "nosuch");
      assertScript(model, "r3", RichTitleFinding.Field.TARGET, "nosuch2");
      assertScript(model, "r4", RichTitleFinding.Field.VALUE, "nosuch3");
      assertScript(model, "r5", RichTitleFinding.Field.DRIVER, "nosuch4");

      assertTrue(resolvedRuns(model).stream().anyMatch(
                    r -> r.getKind() == null && TextRun.DEFAULT_NULL_TEXT.equals(r.getText())),
                 "the text run shows its null text");
      List<ResolvedRun> bars = bars(model);
      assertEquals(3, bars.size());
      assertEquals(0, bars.get(0).getFillWidth(), "a failing target draws the track only");
      assertEquals(0, bars.get(1).getFillWidth(), "a failing value draws the track only");
      assertNotNull(bars.get(0).getTrackColor());
      assertNotNull(bars.get(1).getTrackColor());
      assertEquals(Math.round(bars.get(2).getWidth() * 0.72), (long) bars.get(2).getFillWidth(),
                   "a failing Driver leaves the fill");

      JsonNode json = MAPPER.valueToTree(model).get("runs");
      assertEquals("TARGET", json.get(2).get("findings").get(0).get("field").asText());
   }

   @Test
   void okStoresTheBarAndTheDialogOpensItAgain() throws Exception {
      ObjectNode node = barNode("r2", "=36 * 2", "$(goal)");
      node.put("barWidth", 120);
      node.put("barHeight", 6);
      node.put("foreground", "tone:good");
      node.put("track", "#dddddd");
      node.put("nullText", "No quota set");
      node.put("driver", "=1");
      node.put("hideWhenEmpty", true);
      node.put("breakBefore", true);
      node.set("highlights", MAPPER.createArrayNode().add(ruleNode("Met", 1, "#ffb000")));
      RichTitleDraft draft = draftWith(node);

      // what both OK paths store
      RichTitle stored = RichTitleDrafts.toRichTitle(draft);
      ChartVSAssemblyInfo info = info();
      info.setRichTitle(stored);
      RichTitleLocalization.prune(info.getViewsheet(), info.getName(), info.getRichTitle());

      ProgressRun bar = assertInstanceOf(ProgressRun.class, info.getRichTitle().getRuns().get(1));
      assertEquals("=36 * 2", bar.getValue().getDValue());
      assertEquals("$(goal)", bar.getTarget().getDValue());
      assertEquals(120, bar.getBarWidth());
      assertEquals(6, bar.getBarHeight());
      assertEquals(RunColor.tone(Tone.GOOD), bar.getForeground());
      assertEquals(RunColor.fixed(new Color(0xdddddd)), bar.getTrack());
      assertEquals("No quota set", bar.getNullText());
      assertEquals("=1", bar.getDriver().getDValue());
      assertTrue(bar.isHideWhenEmpty());
      assertTrue(bar.isBreakBefore());
      assertEquals("Met", bar.getHighlightGroup().getRules().get(0).getName());

      RichTitleDialogModel model = service.getModel(id(), CHART, null);

      assertTrue(model.isRich());
      assertEquals(stored, RichTitleDrafts.toRichTitle(model.getDraft()));
      JsonNode sent = MAPPER.valueToTree(draft).get("cells").get(0).get("runs").get(1);
      JsonNode opened = MAPPER.valueToTree(model.getDraft()).get("cells").get(0).get("runs").get(1);

      for(String field : new String[] { "type", "id", "value", "target", "barWidth", "barHeight",
                                        "foreground", "track", "nullText", "driver",
                                        "hideWhenEmpty", "breakBefore" })
      {
         assertEquals(sent.get(field), opened.get(field), field);
      }
   }

   private static void assertScript(RichTitlePreviewModel model, String id,
                                    RichTitleFinding.Field field, String text)
   {
      RichTitleRunPreview run = model.getRuns().stream().filter(r -> id.equals(r.getId()))
         .findFirst().orElseThrow();
      List<RichTitleFinding> findings = run.getFindings();
      assertNotNull(findings, id);
      assertEquals(1, findings.size(), id + ": " + findings);
      assertEquals(RichTitleFinding.Kind.SCRIPT, findings.get(0).getKind(), id);
      assertEquals(field, findings.get(0).getField(), id);
      assertTrue(findings.get(0).getMessage().contains(text), findings.get(0).getMessage());
   }

   private static ResolvedRun onlyBar(RichTitlePreviewModel model) {
      List<ResolvedRun> bars = bars(model);
      assertEquals(1, bars.size(), "one bar");
      return bars.get(0);
   }

   private static List<ResolvedRun> bars(RichTitlePreviewModel model) {
      return resolvedRuns(model).stream().filter(r -> "progress".equals(r.getKind())).toList();
   }

   private static List<ResolvedRun> resolvedRuns(RichTitlePreviewModel model) {
      List<ResolvedRun> runs = new ArrayList<>();

      for(ResolvedCell cell : model.getTitle().getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            runs.addAll(line.getRuns());
         }
      }

      return runs;
   }

   private RichTitlePreviewModel preview(RichTitleDraft draft) throws Exception {
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(draft);
      return service.preview(id(), CHART, request, null);
   }

   // an input the title's $(name) reads
   private void input(String name, Object value) {
      Viewsheet vs = composer.getRuntimeViewsheet().getViewsheet();
      TextInputVSAssembly input = new TextInputVSAssembly(vs, name);
      input.setSelectedObject(value);
      vs.addAssembly(input);
   }

   // a plain "Sales" title followed by the run, in the browser's form
   private static RichTitleDraft draftWith(ObjectNode run) throws IOException {
      return draftWith(List.of(run));
   }

   // a plain "Sales" title followed by the runs, in the browser's form
   private static RichTitleDraft draftWith(List<ObjectNode> runs) throws IOException {
      ObjectNode tree = MAPPER.valueToTree(RichTitleDrafts.fromPlain("Sales"));
      ArrayNode cell = (ArrayNode) tree.get("cells").get(0).get("runs");
      runs.forEach(cell::add);
      return MAPPER.treeToValue(tree, RichTitleDraft.class);
   }

   private static ObjectNode runNode(String type, String id, String value) {
      ObjectNode run = MAPPER.createObjectNode();
      run.put("type", type);
      run.put("id", id);
      run.put("value", value);
      return run;
   }

   // a Fill bar with the dialog's defaults
   private static ObjectNode barNode(String id, String value, String target) {
      ObjectNode run = runNode("progress", id, value);
      run.put("target", target);
      run.put("barWidth", 0);
      run.put("barHeight", 8);
      return run;
   }

   // a Driver >= threshold rule in the condition dialog's form
   private static ObjectNode ruleNode(String name, double threshold, String colour)
      throws IOException
   {
      String condition = "{\"jsonType\":\"condition\",\"field\":{\"classType\":\"ColumnRef\"," +
         "\"name\":\"Driver\",\"view\":\"Driver\",\"dataType\":\"double\",\"dataRefModel\":" +
         "{\"classType\":\"AttributeRef\",\"name\":\"Driver\",\"attribute\":\"Driver\"," +
         "\"view\":\"Driver\",\"dataType\":\"double\"}},\"operation\":4,\"values\":" +
         "[{\"value\":" + threshold + ",\"type\":\"VALUE\"}],\"level\":0,\"equal\":true," +
         "\"negated\":false}";
      ObjectNode rule = MAPPER.createObjectNode();
      rule.put("name", name);
      rule.set("conditions", MAPPER.createArrayNode().add(MAPPER.readTree(condition)));
      rule.put("foreground", colour);
      rule.putNull("background");
      rule.putNull("font");
      return rule;
   }

   private String id() {
      return composer.getRuntimeId();
   }

   private ChartVSAssemblyInfo info() {
      ChartVSAssembly chart =
         (ChartVSAssembly) composer.getRuntimeViewsheet().getViewsheet().getAssembly(CHART);
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      // the dialog is a composer dialog
      event.setViewer(false);
      return event;
   }

   @Autowired
   private ViewsheetService viewsheetService;
   private RichTitleDialogService service;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final ObjectMapper MAPPER = new ObjectMapper();
}
