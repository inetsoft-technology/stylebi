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
package inetsoft.sree.schedule;

import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.KpiCardExportFixture;
import inetsoft.analytic.composition.VSPortalHelper;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.lang.reflect.Constructor;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A scheduled task that is sent only when a highlight of a text applies goes on after the text
 * was turned into a KPI card, which draws no highlight. Runs the export the task checks its
 * alerts with.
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
class ViewsheetActionCardAlertTest {
   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @ParameterizedTest
   @CsvSource({ "-1, true", "1e15, false" })
   void anAlertOnTheBoundValueGoesOn(double limit, boolean sent) throws Exception {
      ScalarBindingInfo binding = new ScalarBindingInfo();
      ChartVSAssembly bound = chart.chart();
      binding.setTableName(bound.getTableName());
      binding.setColumnValue(bound.getVSChartInfo().getYField(0).getName());
      binding.setAggregateValue("Sum");
      TextVSAssembly text = text("text", binding, XSchema.DOUBLE, XCondition.GREATER_THAN, limit);

      assertEquals(sent, isSent(), "premise: the text");
      turn(text);
      assertEquals(sent, isSent());
      ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).setVizMark(null);
      assertEquals(sent, isSent(), "without the mark");
   }

   @ParameterizedTest
   @CsvSource({ "New MRR, true", "Other, false" })
   void anAlertOnAStaticTextGoesOn(String expected, boolean sent) throws Exception {
      TextVSAssembly text = text("New MRR", null, XSchema.STRING, XCondition.EQUAL_TO, expected);

      assertEquals(sent, isSent(), "premise: the text");
      turn(text);
      assertEquals(sent, isSent());
   }

   // without its value a condition is met, so the dashboard has to ask for it
   @ParameterizedTest
   @CsvSource({ "-1, true", "1e15, false" })
   void theLimitOfAnAlertIsAskedFor(double limit, boolean sent) throws Exception {
      ScalarBindingInfo binding = new ScalarBindingInfo();
      ChartVSAssembly bound = chart.chart();
      binding.setTableName(bound.getTableName());
      binding.setColumnValue(bound.getVSChartInfo().getYField(0).getName());
      binding.setAggregateValue("Sum");
      UserVariable variable = new UserVariable("limit");
      variable.setTypeNode(XSchema.createPrimitiveType(XSchema.DOUBLE));
      TextVSAssembly text =
         text("text", binding, XSchema.DOUBLE, XCondition.GREATER_THAN, variable);

      assertEquals(List.of("limit"), asked(), "premise: the text");
      turn(text);
      assertEquals(List.of("limit"), asked());

      chart.box().getAssetQuerySandbox().getVariableTable().put("limit", limit);
      assertEquals(List.of(), asked(), "given");
      assertEquals(sent, isSent());
   }

   // June has 41,200 of the 109,995 that a text shows
   @ParameterizedTest
   @CsvSource({ "41000, true", "42000, false" })
   void anAlertSeesTheNumberOfTheCard(double limit, boolean sent) throws Exception {
      TextVSAssembly card = new KpiCardExportFixture(chart).full(
         NAME, new Rectangle(0, 0, 220, 100), VizMark.MODERN_LIGHT, settings -> {});
      alert(card, XSchema.DOUBLE, XCondition.GREATER_THAN, limit);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);

      assertEquals(sent, isSent());
      ((TextVSAssemblyInfo) card.getVSAssemblyInfo()).setKpiCard(null);
      assertTrue(isSent(), "control: the text's sum is over both limits");
   }

   // what the viewer and the task's dialog prompt for
   private List<String> asked() {
      AssetQuerySandbox box = chart.box().getAssetQuerySandbox();
      return Arrays.stream(AssetEventUtil.executeVariables(
         null, box, box.getVariableTable(), null, "Dashboard", null, null, false))
         .map(UserVariable::getName).toList();
   }

   private TextVSAssembly text(String value, ScalarBindingInfo binding, String type, int operation,
                               Object limit)
   {
      TextVSAssembly text = new TextVSAssembly(chart.vs(), NAME);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      text.initDefaultFormat();
      info.setPixelSize(new Dimension(220, 100));
      info.setTextValue(value);
      info.setScalarBindingInfo(binding);
      alert(text, type, operation, limit);
      chart.vs().addAssembly(text);
      chart.vs().removeAssembly(TitleRunScriptFixture.CHART);
      return text;
   }

   private static void alert(TextVSAssembly text, String type, int operation, Object limit) {
      Condition condition = new Condition(type);
      condition.setOperation(operation);
      condition.addValue(limit);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef(null, "value"), condition, 0));
      TextHighlight highlight = new TextHighlight();
      highlight.setName("Hot");
      highlight.setForeground(Color.RED);
      highlight.setConditionGroup(list);
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("Hot", highlight);
      ((TextVSAssemblyInfo) text.getVSAssemblyInfo()).setHighlightGroup(group);
   }

   // drawn as a card, so without the highlight
   private void turn(TextVSAssembly text) throws Exception {
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      KpiCard card = new KpiCard();
      card.setLabel("New MRR");
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      chart.view(NAME);
      assertNull(info.getHighlightForeground());
      TextVSAssemblyInfo flat = (TextVSAssemblyInfo) text.toFlatText().getVSAssemblyInfo();
      assertNull(flat.getHighlightForeground());
   }

   // the map is keyed on another copy of the dashboard, as the task does it
   private boolean isSent() throws Exception {
      chart.box().reset(new inetsoft.report.composition.ChangedAssemblyList());
      ScheduleAlert alert = new ScheduleAlert();
      alert.setElementId(NAME);
      alert.setHighlightName("Hot");
      Map<Assembly, List<ScheduleAlert>> alerts = new HashMap<>();
      alerts.put(chart.vs().clone().getAssembly(NAME), List.of(alert));
      AtomicBoolean triggered = new AtomicBoolean();
      Class<?> exporter = Arrays.stream(ViewsheetAction.class.getDeclaredClasses())
         .filter(c -> "AlertExporter".equals(c.getSimpleName())).findFirst().orElseThrow();
      Constructor<?> constructor = exporter.getDeclaredConstructor(
         Map.class, AtomicBoolean.class, ViewsheetSandbox.class);
      constructor.setAccessible(true);
      ((AbstractVSExporter) constructor.newInstance(alerts, triggered, chart.box()))
         .export(chart.box(), "Current View", new VSPortalHelper());
      return triggered.get();
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private static final String NAME = "Text9";
}
