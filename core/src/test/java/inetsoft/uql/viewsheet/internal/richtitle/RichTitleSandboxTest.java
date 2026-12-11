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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.TextInputVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import inetsoft.web.viewsheet.event.OpenViewsheetEvent;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.rule;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class RichTitleSandboxTest {
   @AfterEach
   void clearScriptErrors() {
      // a failed title script is recorded on the thread
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @Test
   void anExpressionRunIsEvaluatedByTheSandbox() throws Exception {
      ChartVSAssemblyInfo info = markedChart("=1+2");
      box().executeDynamicValues(CHART, info.getDynamicValues());
      assertEquals("3", firstRunText(info));
   }

   @Test
   void aVariableRunReadsTheParameter() throws Exception {
      ChartVSAssemblyInfo info = markedChart("$(region)");
      TextInputVSAssembly input = new TextInputVSAssembly(
         viewsheetResource.getRuntimeViewsheet().getViewsheet(), "region");
      input.setSelectedObject("West");
      viewsheetResource.getRuntimeViewsheet().getViewsheet().addAssembly(input);
      box().executeDynamicValues(CHART, info.getDynamicValues());
      assertEquals("West", firstRunText(info));
   }

   @Test
   void aVariableThresholdMatchesAfterTheRefresh() throws Exception {
      ChartVSAssemblyInfo info = ruledChart("5", hot(limit()));
      String normal = normalColor(info);
      assertNotEquals(RED, normal, "premise: the run is not red without its rule");

      box().getVariableTable().put("limit", 3);
      box().executeView(CHART, true);

      assertEquals(RED, firstRunColor(info));

      box().getVariableTable().remove("limit");
      box().executeView(CHART, true);

      assertEquals(normal, firstRunColor(info));
   }

   @Test
   void anExpressionThresholdReadsAnotherAssembly() throws Exception {
      Viewsheet vs = viewsheetResource.getRuntimeViewsheet().getViewsheet();
      TextInputVSAssembly goal = new TextInputVSAssembly(vs, "goal");
      goal.setSelectedObject(3);
      vs.addAssembly(goal);
      ChartVSAssemblyInfo info = ruledChart("5", hot(expression("goal.value")));
      String normal = normalColor(info);

      box().executeView(CHART, true);

      assertEquals(RED, firstRunColor(info));

      goal.setSelectedObject(9);
      box().executeView(CHART, true);

      assertEquals(normal, firstRunColor(info), "the threshold follows the assembly");
   }

   @Test
   void aFailingThresholdExpressionIsNoMatch() throws Exception {
      ChartVSAssemblyInfo info = ruledChart("5", hot(expression("missingThing.x")));
      String normal = normalColor(info);

      assertDoesNotThrow(() -> box().executeView(CHART, true));

      assertEquals(normal, firstRunColor(info));
      assertNull(info.getRichTitle().getRuns().get(0).getMatchName());
   }

   @Test
   void aNullThresholdExpressionIsNoMatch() throws Exception {
      ChartVSAssemblyInfo info = ruledChart("5", hot(expression("null")));
      String normal = normalColor(info);

      assertDoesNotThrow(() -> box().executeView(CHART, true));

      assertEquals(normal, firstRunColor(info));
      assertNull(info.getRichTitle().getRuns().get(0).getMatchName());
   }

   @Test
   void theDataPathAlsoMatches() throws Exception {
      ChartVSAssemblyInfo info = ruledChart("5", hot(limit()));
      String normal = normalColor(info);

      box().getVariableTable().put("limit", 3);
      box().updateAssembly(CHART);

      assertEquals(RED, firstRunColor(info));

      box().getVariableTable().put("limit", 9);
      box().updateAssembly(CHART);

      assertEquals(normal, firstRunColor(info));
   }

   @Test
   void theOpenTimePromptListsARunRulesVariable() {
      ruledChart("5", hot(limit()));
      UserVariable[] vars = viewsheetResource.getRuntimeViewsheet().getViewsheet()
         .getAllVariables();

      assertTrue(Arrays.stream(vars).anyMatch(v -> "limit".equals(v.getName())),
                 Arrays.toString(vars));
   }

   @Test
   void aFailingDriverHidesItsRunAndMatchesNothing() throws Exception {
      ChartVSAssemblyInfo info = markedChart("Sales");
      TextRun delta = new TextRun("r2", "+12%");
      delta.setDriver("=missingThing.x");
      delta.setHideWhenEmpty(true);
      delta.setHighlightGroup(group(hot(0.0)));
      info.getRichTitle().getCells().get(0).getRuns().add(delta);

      assertDoesNotThrow(() -> box().executeView(CHART, true));

      assertEquals(List.of("Sales"), runTexts(info));
      assertNull(delta.getMatchName());
   }

   @Test
   @Timeout(30)
   void aThresholdReadingItsOwnChartDoesNotRecurse() throws Exception {
      TextInputVSAssembly calls = counter("calls");
      ChartVSAssemblyInfo info = ruledChart("5", hot(expression(
         "calls.value = calls.value + 1; Chart1.data.length > 1 ? 1 : 100")));
      box().resetDataMap(CHART);

      box().executeView(CHART, true);

      assertEquals(1, ((Number) calls.getSelectedObject()).intValue(),
                   "the threshold runs once, not again for each read of the chart's data");
      assertEquals("Hot", info.getRichTitle().getRuns().get(0).getMatchName());
   }

   @Test
   @Timeout(30)
   void twoChartsReadingEachOtherDoNotRecurse() throws Exception {
      Viewsheet vs = viewsheetResource.getRuntimeViewsheet().getViewsheet();
      ChartVSAssembly copy = (ChartVSAssembly) vs.getAssembly(CHART).clone();
      copy.getVSAssemblyInfo().setName("Chart2");
      vs.addAssembly(copy);
      TextInputVSAssembly calls1 = counter("calls1");
      TextInputVSAssembly calls2 = counter("calls2");
      ChartVSAssemblyInfo info1 = ruledChart(CHART, "5", hot(expression(
         "calls1.value = calls1.value + 1; Chart2.data.length > 1 ? 1 : 100")));
      ChartVSAssemblyInfo info2 = ruledChart("Chart2", "5", hot(expression(
         "calls2.value = calls2.value + 1; Chart1.data.length > 1 ? 1 : 100")));
      box().resetDataMap(CHART);
      box().resetDataMap("Chart2");

      box().executeView(CHART, true);

      assertEquals(1, ((Number) calls1.getSelectedObject()).intValue());
      assertEquals(1, ((Number) calls2.getSelectedObject()).intValue());
      assertEquals("Hot", info1.getRichTitle().getRuns().get(0).getMatchName());
      assertEquals("Hot", info2.getRichTitle().getRuns().get(0).getMatchName());
   }

   private ViewsheetSandbox box() {
      return viewsheetResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   // a text input a threshold script counts its runs in
   private TextInputVSAssembly counter(String name) {
      Viewsheet vs = viewsheetResource.getRuntimeViewsheet().getViewsheet();
      TextInputVSAssembly input = new TextInputVSAssembly(vs, name);
      input.setSelectedObject(0);
      vs.addAssembly(input);
      return input;
   }

   // the chart's title is one run "Sales" with the driver and the rule
   private ChartVSAssemblyInfo ruledChart(String driver, RunHighlight rule) {
      return ruledChart(CHART, driver, rule);
   }

   private ChartVSAssemblyInfo ruledChart(String chart, String driver, RunHighlight rule) {
      ChartVSAssemblyInfo info = markedChart(chart, "Sales");
      TitleRun run = info.getRichTitle().getRuns().get(0);
      run.setDriver(driver);
      run.setHighlightGroup(group(rule));
      return info;
   }

   // the first run's colour with the rules taken off
   private String normalColor(ChartVSAssemblyInfo info) {
      RichTitle ruled = info.getRichTitle();
      RichTitle plain = ruled.clone();
      plain.getRuns().forEach(run -> run.setHighlightGroup(null));
      info.setRichTitle(plain);

      try {
         return firstRunColor(info);
      }
      finally {
         info.setRichTitle(ruled);
      }
   }

   private String firstRunColor(ChartVSAssemblyInfo info) {
      ResolvedRichTitle rt = info.resolveRichTitle(600);
      return rt.getCells().get(0).getLines().get(0).getRuns().get(0).getColor();
   }

   private List<String> runTexts(ChartVSAssemblyInfo info) {
      List<String> texts = new ArrayList<>();

      for(ResolvedCell cell : info.resolveRichTitle(600).getCells()) {
         for(ResolvedLine line : cell.getLines()) {
            for(ResolvedRun run : line.getRuns()) {
               texts.add(run.getText());
            }
         }
      }

      return texts;
   }

   // Driver > threshold, drawn red
   private static RunHighlight hot(Object threshold) {
      RunHighlight rule = rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold);
      rule.setRunForeground(RunColor.fixed(new Color(0xff0000)));
      return rule;
   }

   private static RunHighlightGroup group(RunHighlight rule) {
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      return group;
   }

   private static UserVariable limit() {
      UserVariable var = new UserVariable("limit");
      var.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      return var;
   }

   private static ExpressionValue expression(String script) {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression(script);
      return value;
   }

   private ChartVSAssemblyInfo markedChart(String runValue) {
      return markedChart(CHART, runValue);
   }

   private ChartVSAssemblyInfo markedChart(String name, String runValue) {
      RuntimeViewsheet rvs = viewsheetResource.getRuntimeViewsheet();
      ChartVSAssembly chart = (ChartVSAssembly) rvs.getViewsheet().getAssembly(name);
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", runValue));
      title.getCells().add(cell);
      info.setRichTitle(title);
      return info;
   }

   private String firstRunText(ChartVSAssemblyInfo info) {
      ResolvedRichTitle rt = info.resolveRichTitle(600);
      return rt.getCells().get(0).getLines().get(0).getRuns().get(0).getText();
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
   private static final String RED = "#ff0000";
}
