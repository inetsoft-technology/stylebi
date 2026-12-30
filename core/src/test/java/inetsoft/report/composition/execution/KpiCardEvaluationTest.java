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
package inetsoft.report.composition.execution;

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static inetsoft.report.composition.execution.RichTitleRequestTrace.script;
import static inetsoft.report.composition.execution.RichTitleRequestTrace.step;
import static org.junit.jupiter.api.Assertions.*;

/**
 * How often the requests of a dashboard run the values of a KPI card. One letter each: d the
 * target, l the label, v the value, t the threshold of a rule, s the card's script, U an update
 * of the card and F a fetch of its data.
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
class KpiCardEvaluationTest {
   @BeforeEach
   void setUp() {
      trace = new RichTitleRequestTrace(viewsheet());
      TextInputVSAssembly goal = new TextInputVSAssembly(viewsheet(), "goal");
      goal.setDataType(XSchema.DOUBLE);
      goal.setSelectedObject(3.0);
      viewsheet().addAssembly(goal);
   }

   @AfterEach
   void clearScriptErrors() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @Test
   void eachValueRunsOnceAView() throws Exception {
      twin("Twin");
      assertEquals("""
         view: none
         view again: none
         export values: none
         reset: F
         """, counts("Twin"));
      viewsheet().removeAssembly("Twin");
      card("Card");
      assertEquals("""
         view: dlvt
         view again: none
         export values: dlvt
         reset: Fdlvt
         """, counts("Card"), "the same reads as a text's");
   }

   @Test
   void aScriptRunsNoValueAgain() throws Exception {
      TextVSAssembly card = card("Card");
      card.setScript(script("s") + "goal.value;");
      card.getVSAssemblyInfo().setScriptEnabled(true);
      assertEquals("dlvts", trace.of("Card", () -> box().executeView("Card", true)));
      assertEquals("dlvts", trace.of("Card", () -> box().executeView("Card", true)));
   }

   @Test
   void theValuesReachTheRulesAndTheText() throws Exception {
      TextVSAssembly card = card("Card");
      box().executeOutput(card.getAssemblyEntry());
      box().executeView("Card", true);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card.getVSAssemblyInfo();
      assertEquals("New MRR\n5", info.getText());
      assertEquals("Hot", info.getRichTitle().getRun("value").getMatchName());
      assertEquals(50d, info.getCardValue("target"));
      assertInstanceOf(Number.class, info.getCardValue("value"), "the bound value");
   }

   @Test
   void aFailingPieceCostsOnlyItself() throws Exception {
      TextVSAssembly card = card("Card");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) card.getVSAssemblyInfo();
      ((TextRun) info.getRichTitle().getRun("label")).setValue("=nosuch.thing");
      WorksheetService.ASSET_EXCEPTIONS.remove();
      WorksheetService.ASSET_EXCEPTIONS.set(new java.util.ArrayList<>());
      assertEquals("dvt", trace.of("Card", () -> box().executeView("Card", true)));
      assertEquals(1, WorksheetService.ASSET_EXCEPTIONS.get().size());
      assertEquals("\u2014\n5", info.getText());

      twin("Twin");
      box().reset(new ChangedAssemblyList());
      assertNotNull(((TextVSAssembly) viewsheet().getAssembly("Twin")).getValue());
   }

   @Test
   @Timeout(60)
   void cardsThatReadEachOtherEnd() throws Exception {
      TextVSAssembly first = card("Card");
      TextVSAssembly second = card("Card2");
      ((TextRun) info(first).getRichTitle().getRun("label")).setValue(step("l", "Card2.value"));
      ((TextRun) info(second).getRichTitle().getRun("label")).setValue(step("m", "Card.value"));
      String ran = trace.of("Card", () -> box().reset(new ChangedAssemblyList()));
      assertEquals(1, ran.chars().filter(c -> c == 'l').count(), ran);
      assertEquals(1, ran.chars().filter(c -> c == 'm').count(), ran);
   }

   private String counts(String name) throws Exception {
      StringBuilder counts = new StringBuilder();
      count(counts, "view", name, () -> box().executeView(name, true));
      count(counts, "view again", name, () -> box().executeView(name, false));
      count(counts, "export values", name, () -> box().executeViewDynamicValues(
         name, viewsheet().getAssembly(name)));
      count(counts, "reset", name, () -> box().reset(new ChangedAssemblyList()));
      return counts.toString();
   }

   private void count(StringBuilder counts, String request, String name,
                      RichTitleRequestTrace.Request run)
      throws Exception
   {
      counts.append(request).append(": ").append(trace.of(name, run)).append('\n');
   }

   private TextVSAssembly card(String name) {
      TextVSAssembly text = twin(name);
      TextVSAssemblyInfo info = info(text);
      KpiCard card = new KpiCard();
      card.setLabel(step("l", "'New MRR'"));
      card.setTargetValue(step("d", "50"));
      // without the target's pieces, which read the card object
      RichTitle title = KpiCardLayouts.build(card);
      KpiCardLayouts.removePiece(title, "target");
      KpiCardLayouts.removePiece(title, "targetLabel");
      TextRun value = (TextRun) title.getRun("value");
      value.setValue(step("v", "5"));
      ExpressionValue threshold = new ExpressionValue();
      threshold.setType(ExpressionValue.JAVASCRIPT);
      threshold.setExpression(step("t", "goal.value").substring(1));
      RunHighlight hot =
         RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold);
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", hot);
      value.setHighlightGroup(group);
      info.setKpiCard(card);
      info.setRichTitle(title);
      return text;
   }

   private TextVSAssembly twin(String name) {
      Viewsheet vs = viewsheet();
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly("Chart1");
      TextVSAssembly text = new TextVSAssembly(vs, name);
      TextVSAssemblyInfo info = info(text);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setType(SourceInfo.ASSET);
      binding.setTableName(chart.getTableName());
      binding.setColumnValue(chart.getVSChartInfo().getYField(0).getName());
      binding.setAggregateValue("Sum");
      info.setScalarBindingInfo(binding);
      vs.addAssembly(text);
      return text;
   }

   private static TextVSAssemblyInfo info(TextVSAssembly text) {
      return (TextVSAssemblyInfo) text.getVSAssemblyInfo();
   }

   private Viewsheet viewsheet() {
      return viewer.getRuntimeViewsheet().getViewsheet();
   }

   private ViewsheetSandbox box() {
      return viewer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = new RuntimeViewsheetExtension(open());

   private static OpenViewsheetEvent open() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(true);
      return event;
   }

   private RichTitleRequestTrace trace;
}
