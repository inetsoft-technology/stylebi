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

package inetsoft.web.wiz.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.filter.ColumnHighlight;
import inetsoft.report.filter.Highlight;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.AggregateRef;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.PhysicalBoundTableAssembly;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.CrosstabVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.DefaultVSChartInfo;
import inetsoft.uql.viewsheet.graph.MergedVSChartInfo;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.web.wiz.model.ApplyWarning;
import inetsoft.web.wiz.model.CreateViewsheetResult;
import inetsoft.web.wiz.model.CreateVisualizationModel;
import inetsoft.web.wiz.model.VisualizationConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * Bug #83825: a replace-in-place re-bind (update_binding, change_chart_type's recommender reslot)
 * swaps in a chart built from the recommender's temporary chart, which holds no highlight, so the old
 * chart's rules were lost without a word. The rules must follow the chart where they still mean the
 * same thing, and a rule that cannot follow must come back as a {@code highlight:<name>} warning
 * instead of disappearing or being rebound to a different aggregate.
 *
 * <p>Drives the real {@code createViewsheet} replace branch (same construction as
 * {@link WizVsServiceCarryConditionOutputAssemblyTest}) with real charts, so the assertions read the
 * highlight groups off the assembly that ends up in the viewsheet.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizVsServiceReplaceInPlaceHighlightTest {
   private Viewsheet vs;
   private WizVsService service;
   private Principal user;
   private AssetEntry sourceWsEntry;

   @BeforeEach
   void setUp() throws Exception {
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      AssetRepository engine = mock(AssetRepository.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
      user = mock(Principal.class);
      service = spy(new WizVsService(viewsheetService, engine, securityEngine, null, null, null));

      sourceWsEntry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "ws1", null);
      Worksheet worksheet = new Worksheet();
      worksheet.addAssembly(new PhysicalBoundTableAssembly(worksheet, "BASE"));
      worksheet.setPrimaryAssembly("BASE");
      when(engine.getSheet(any(AssetEntry.class), eq(user), eq(true), any())).thenReturn(worksheet);

      vs = new Viewsheet(sourceWsEntry, false, true, null, null);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getID()).thenReturn("rt-1");
      when(viewsheetService.getViewsheet(eq("rt-1"), eq(user))).thenReturn(rvs);

      doReturn(new CreateViewsheetResult()).when(service).executeAndExtract(any(), any(), anyInt());
      doReturn(null).when(service).collectFlatBinding(any());
      doReturn("vs-identifier").when(service).persistViewsheet(any(), any(), any());
   }

   // ── fixtures ──────────────────────────────────────────────────────────────

   private static ConditionList over(DataRef field, int threshold) {
      Condition cond = new Condition();
      cond.addValue(threshold);
      cond.setOperation(XCondition.GREATER_THAN);
      ConditionList conditions = new ConditionList();
      conditions.append(new ConditionItem(field, cond, 0));
      return conditions;
   }

   /** A rule colouring where {@code field > threshold}, the field spelled the way the chart's view does. */
   private static Highlight rule(String field, int threshold) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, field));
      ref.setDataType(XSchema.DOUBLE);
      return rule(ref, threshold);
   }

   private static Highlight rule(DataRef field, int threshold) {
      ColumnHighlight highlight = new ColumnHighlight();
      highlight.setConditionGroup(over(field, threshold));
      highlight.setForeground(Color.RED);
      return highlight;
   }

   private static HighlightGroup group(String name, Highlight highlight) {
      HighlightGroup group = new HighlightGroup();
      group.addHighlight(name, highlight);
      return group;
   }

   private static VSChartAggregateRef measure(String column, String formula) {
      AttributeRef attribute = new AttributeRef(null, column);
      attribute.setDataType(XSchema.DOUBLE);
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new ColumnRef(attribute));
      ref.setFormulaValue(formula);
      return ref;
   }

   private static VSChartDimensionRef dimension(String column) {
      AttributeRef attribute = new AttributeRef(null, column);
      attribute.setDataType(XSchema.STRING);
      VSChartDimensionRef ref = new VSChartDimensionRef();
      ref.setDataRef(new ColumnRef(attribute));
      ref.setDateLevelValue(String.valueOf(XConstants.NONE_DATE_GROUP));
      return ref;
   }

   private static ChartVSAssembly chart(Viewsheet owner, String name, VSChartInfo info) {
      ChartVSAssembly chart = new ChartVSAssembly(owner, name);
      chart.setVSChartInfo(info);
      return chart;
   }

   private static VSChartInfo barOf(VSChartDimensionRef dim, VSChartAggregateRef agg) {
      VSChartInfo info = new DefaultVSChartInfo();
      info.addXField(dim);
      info.addYField(agg);
      return info;
   }

   /** The chart already in the session: category by Sum(PRICE), the measure carrying {@code group}. */
   private ChartVSAssembly existing(HighlightGroup group, HighlightGroup textGroup) {
      VSChartAggregateRef agg = measure("PRICE", "Sum");
      agg.setHighlightGroup(group);
      agg.setTextHighlightGroup(textGroup);
      ChartVSAssembly chart = chart(vs, "vs_1", barOf(dimension("CATEGORY"), agg));
      chart.setPrimary(true);
      vs.addAssembly(chart);
      return chart;
   }

   private ChartVSAssembly recommended(String column, String formula) {
      return chart(new Viewsheet(), "wizardChart", barOf(dimension("CATEGORY"), measure(column, formula)));
   }

   /** What update_binding sends: re-bind the named chart in place to {@code replacement}. */
   private CreateViewsheetResult rebind(VSAssembly replacement) throws Exception {
      return service.createViewsheet(modelFor(replacement), user);
   }

   /** What changeType's fast path sends: the same model, executed by createViewsheetSkipExecution. */
   private CreateViewsheetResult rebindSkippingExecution(VSAssembly replacement) throws Exception {
      return service.createViewsheetSkipExecution(modelFor(replacement), user);
   }

   private CreateVisualizationModel modelFor(VSAssembly replacement) {
      VisualizationConfig.DataSource dataSource = new VisualizationConfig.DataSource();
      dataSource.setSource(sourceWsEntry.toIdentifier());
      VisualizationConfig config = new VisualizationConfig();
      config.setData(dataSource);

      CreateVisualizationModel model = new CreateVisualizationModel();
      model.setRuntimeId("rt-1");
      model.setAssemblyName("vs_1");
      model.setConfig(config);
      model.setPrimaryAssembly(replacement);
      return model;
   }

   private ChartVSAssembly rebound(CreateViewsheetResult result) {
      return assertInstanceOf(ChartVSAssembly.class, vs.getAssembly(result.getAssemblyName()));
   }

   private static VSChartAggregateRef firstMeasure(ChartVSAssembly chart) {
      return (VSChartAggregateRef) chart.getVSChartInfo().getYFields()[0];
   }

   private static VSChartDimensionRef firstDimension(ChartVSAssembly chart) {
      return (VSChartDimensionRef) chart.getVSChartInfo().getXFields()[0];
   }

   private static List<String> warningOptions(CreateViewsheetResult result) {
      return result.getWarnings() == null ? List.of()
         : result.getWarnings().stream().map(ApplyWarning::getOption).toList();
   }

   // ── tests ─────────────────────────────────────────────────────────────────

   @Test
   void aPerMeasureRuleSurvivesARebindOfTheSameMeasure() throws Exception {
      existing(group("hi", rule("Sum(PRICE)", 1000)), null);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      HighlightGroup carried = firstMeasure(rebound(result)).getHighlightGroup();
      assertNotNull(carried, "the re-bind dropped the chart's highlight rule");
      assertEquals(List.of("hi"), List.of(carried.getNames()));
      assertEquals("Sum(PRICE)",
                   carried.getHighlight("hi").getConditionGroup().getConditionItem(0).getAttribute().getName());
      assertEquals(Color.RED, carried.getHighlight("hi").getForeground());
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void theCarriedRuleIsACopyNotTheOldChartsObject() throws Exception {
      HighlightGroup original = group("hi", rule("Sum(PRICE)", 1000));
      existing(original, null);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      HighlightGroup carried = firstMeasure(rebound(result)).getHighlightGroup();
      assertNotNull(carried);
      assertFalse(carried == original);
      assertFalse(carried.getHighlight("hi") == original.getHighlight("hi"));
   }

   @Test
   void aDataLabelRuleSurvivesToo() throws Exception {
      existing(null, group("label", rule("Sum(PRICE)", 500)));

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      HighlightGroup text = firstMeasure(rebound(result)).getTextHighlightGroup();
      assertNotNull(text, "the re-bind dropped the chart's data-label highlight rule");
      assertEquals(List.of("label"), List.of(text.getNames()));
      assertNull(firstMeasure(rebound(result)).getHighlightGroup());
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void aMergedChartsChartLevelRuleSurvives() throws Exception {
      VSChartInfo oldInfo = new MergedVSChartInfo();
      oldInfo.addXField(dimension("CATEGORY"));
      oldInfo.addYField(measure("PRICE", "Sum"));
      oldInfo.setHighlightGroup(group("hi", rule("Sum(PRICE)", 1000)));
      ChartVSAssembly old = chart(vs, "vs_1", oldInfo);
      old.setPrimary(true);
      vs.addAssembly(old);

      VSChartInfo newInfo = new MergedVSChartInfo();
      newInfo.addXField(dimension("CATEGORY"));
      newInfo.addYField(measure("PRICE", "Sum"));

      CreateViewsheetResult result = rebind(chart(new Viewsheet(), "wizardChart", newInfo));

      HighlightGroup carried = rebound(result).getVSChartInfo().getHighlightGroup();
      assertNotNull(carried, "the re-bind dropped the merged chart's chart-level rule");
      assertEquals(List.of("hi"), List.of(carried.getNames()));
      assertNull(firstMeasure(rebound(result)).getHighlightGroup(),
                 "a merged chart's rule must live only in the chart-level group");
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void aRuleOnAChangedAggregateIsDroppedAndNamedInAWarning() throws Exception {
      existing(group("hi", rule("Sum(PRICE)", 1000)), null);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Average"));

      assertNull(firstMeasure(rebound(result)).getHighlightGroup(),
                 "a threshold written for Sum(PRICE) must not move to Average(PRICE)");
      assertEquals(List.of("highlight:hi"), warningOptions(result));
      assertTrue(result.getWarnings().get(0).getReason().contains("'hi'"));
   }

   /** A chart whose only rule sits on the CATEGORY axis field but reads a measure in its condition. */
   private void existingWithRuleOnCategory(Highlight rule) {
      VSChartDimensionRef dim = dimension("CATEGORY");
      dim.setHighlightGroup(group("hi", rule));
      ChartVSAssembly chart = chart(vs, "vs_1", barOf(dim, measure("PRICE", "Sum")));
      chart.setPrimary(true);
      vs.addAssembly(chart);
   }

   /**
    * The rule's own field (CATEGORY) is still bound, so only its CONDITION can tell that Sum(PRICE) is
    * gone: a threshold written for the sum must not be re-read as one for the average.
    */
   @Test
   void aConditionOnAChangedAggregateIsDropped() throws Exception {
      existingWithRuleOnCategory(rule("Sum(PRICE)", 1000));

      CreateViewsheetResult result = rebind(recommended("PRICE", "Average"));

      assertNull(firstDimension(rebound(result)).getHighlightGroup());
      assertEquals(List.of("highlight:hi"), warningOptions(result));
   }

   /**
    * A condition built from an aggregate ref (base column plus formula, the shape a HAVING filter
    * takes) must not be rebound by rebindConditionFieldsToViewColumns' fallback scan onto whichever
    * aggregate of that column the new chart lists.
    */
   @Test
   void aFormulaShapedConditionIsNotReboundToAnotherAggregate() throws Exception {
      AggregateRef sumOfPrice = new AggregateRef(
         new ColumnRef(new AttributeRef(null, "PRICE")), AggregateFormula.SUM);
      existingWithRuleOnCategory(rule(sumOfPrice, 1000));

      CreateViewsheetResult result = rebind(recommended("PRICE", "Average"));

      assertNull(firstDimension(rebound(result)).getHighlightGroup());
      assertEquals(List.of("highlight:hi"), warningOptions(result));
   }

   @Test
   void aConditionOnTheSameAggregateStaysBoundWhenTheRuleIsOnTheCategory() throws Exception {
      existingWithRuleOnCategory(rule("Sum(PRICE)", 1000));

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      assertNotNull(firstDimension(rebound(result)).getHighlightGroup());
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void aRuleOnAChangedAggregateOfItsOwnFieldIsDropped() throws Exception {
      AggregateRef sumOfPrice = new AggregateRef(
         new ColumnRef(new AttributeRef(null, "PRICE")), AggregateFormula.SUM);
      existing(group("hi", rule(sumOfPrice, 1000)), null);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Average"));

      assertNull(firstMeasure(rebound(result)).getHighlightGroup());
      assertEquals(List.of("highlight:hi"), warningOptions(result));
   }

   @Test
   void aRuleOnARemovedMeasureIsDroppedAndNamedInAWarning() throws Exception {
      existing(group("hi", rule("Sum(PRICE)", 1000)), null);

      CreateViewsheetResult result = rebind(recommended("COST", "Sum"));

      assertNull(firstMeasure(rebound(result)).getHighlightGroup(),
                 "a rule written for PRICE must not colour the COST measure");
      assertEquals(List.of("highlight:hi"), warningOptions(result));
   }

   @Test
   void onlyTheRulesThatCannotFollowAreReported() throws Exception {
      HighlightGroup both = group("hi", rule("Sum(PRICE)", 1000));
      both.addHighlight("keep", rule("CATEGORY_NO", 1));
      VSChartAggregateRef agg = measure("PRICE", "Sum");
      agg.setHighlightGroup(both);
      VSChartInfo info = barOf(dimension("CATEGORY"), agg);
      ChartVSAssembly old = chart(vs, "vs_1", info);
      old.setPrimary(true);
      vs.addAssembly(old);

      // "keep" reads CATEGORY_NO, which the new chart does not bind; "hi" still has its measure.
      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      HighlightGroup carried = firstMeasure(rebound(result)).getHighlightGroup();
      assertNotNull(carried);
      assertEquals(List.of("hi"), List.of(carried.getNames()));
      assertEquals(List.of("highlight:keep"), warningOptions(result));
   }

   @Test
   void theFilterIsStillCarriedAlongsideTheHighlight() throws Exception {
      ChartVSAssembly old = existing(group("hi", rule("Sum(PRICE)", 1000)), null);
      Condition cond = new Condition();
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue("A");
      ConditionList filter = new ConditionList();
      filter.append(new ConditionItem(new AttributeRef(null, "CATEGORY"), cond, 0));
      old.setPreConditionList(filter);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      ChartVSAssembly chart = rebound(result);
      assertNotNull(chart.getPreConditionList());
      assertEquals("CATEGORY", chart.getPreConditionList().getConditionItem(0).getAttribute().getName());
      assertNotNull(firstMeasure(chart).getHighlightGroup());
   }

   @Test
   void aChartWithoutHighlightsGainsNoneAndNoWarning() throws Exception {
      existing(null, null);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Average"));

      ChartVSAssembly chart = rebound(result);
      assertNull(firstMeasure(chart).getHighlightGroup());
      assertNull(firstMeasure(chart).getTextHighlightGroup());
      assertNull(chart.getVSChartInfo().getHighlightGroup());
      assertEquals(List.of(), warningOptions(result));
   }

   /**
    * A table or crosstab keys a highlight to a cell path of its executed lens, which a re-bind has not
    * produced yet, so a chart turned into a crosstab cannot take its rules along: they are reported.
    */
   @Test
   void aRebindIntoACrosstabReportsTheRulesItCannotCarry() throws Exception {
      existing(group("hi", rule("Sum(PRICE)", 1000)), null);

      CreateViewsheetResult result = rebind(new CrosstabVSAssembly(new Viewsheet(), "wizardCrosstab"));

      assertInstanceOf(CrosstabVSAssembly.class, vs.getAssembly(result.getAssemblyName()));
      assertEquals(List.of("highlight:hi"), warningOptions(result));
   }

   /**
    * changeType's fast path (createViewsheetSkipExecution) replaces the chart in place too, but it
    * carries the highlight itself after executing (syncHighlightOnTypeChange). The strict carry must
    * stay out of it, or it warns about rules changeType then keeps.
    */
   @Test
   void theChangeTypePathCarriesNothingAndWarnsNothingForACrosstab() throws Exception {
      existing(group("hi", rule("Sum(PRICE)", 1000)), null);

      CreateViewsheetResult result =
         rebindSkippingExecution(new CrosstabVSAssembly(new Viewsheet(), "wizardCrosstab"));

      assertInstanceOf(CrosstabVSAssembly.class, vs.getAssembly(result.getAssemblyName()));
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void theChangeTypePathLeavesAChartToChartCarryToChangeType() throws Exception {
      existing(group("hi", rule("Sum(PRICE)", 1000)), null);

      CreateViewsheetResult same = rebindSkippingExecution(recommended("PRICE", "Sum"));

      assertNull(firstMeasure(rebound(same)).getHighlightGroup(),
                 "changeType owns the carry on its path; carrying here too would double it");
      assertEquals(List.of(), warningOptions(same));
   }

   @Test
   void aRuleKeptOnlyOnSomeOfItsFieldsNamesTheOnesItLost() throws Exception {
      VSChartAggregateRef price = measure("PRICE", "Sum");
      price.setHighlightGroup(group("hi", rule("Sum(PRICE)", 1000)));
      VSChartAggregateRef cost = measure("COST", "Sum");
      cost.setHighlightGroup(group("hi", rule("Sum(PRICE)", 1000)));
      VSChartInfo info = barOf(dimension("CATEGORY"), price);
      info.addYField(cost);
      ChartVSAssembly old = chart(vs, "vs_1", info);
      old.setPrimary(true);
      vs.addAssembly(old);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      assertNotNull(firstMeasure(rebound(result)).getHighlightGroup());
      assertEquals(List.of("highlight:hi"), warningOptions(result));
      assertTrue(result.getWarnings().get(0).getReason().contains("Sum(COST)"));
   }

   @Test
   void aFailingCarryStillRebindsAndSaysSo() throws Exception {
      existing(group("hi", rule("Sum(PRICE)", 1000)), null);
      doThrow(new IllegalStateException("boom")).when(service)
         .rebindConditionFieldsToViewColumns(any(), any());

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      assertNotNull(rebound(result));
      assertEquals(List.of("highlight"), warningOptions(result));
   }
}
