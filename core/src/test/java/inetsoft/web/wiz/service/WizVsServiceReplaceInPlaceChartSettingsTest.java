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
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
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
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.DefaultVSChartInfo;
import inetsoft.uql.viewsheet.graph.aesthetic.StaticColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonInterval;
import inetsoft.uql.viewsheet.internal.StandardPeriods;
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
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * Bugs #83842, #83841, #83831: a replace-in-place re-bind (update_binding) swaps in a chart built from
 * the recommender's temporary chart, which never saw the chart title, axis titles, date comparison or
 * static colour the user set, so they were lost without a word. Each must follow the chart where it
 * still means what it did, and come back as a {@code chartTitle} / {@code xAxisTitle} /
 * {@code yAxisTitle} / {@code dateComparison} / {@code staticColor} warning where it cannot.
 *
 * <p>Drives the real {@code createViewsheet} replace branch like
 * {@link WizVsServiceReplaceInPlaceHighlightTest}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizVsServiceReplaceInPlaceChartSettingsTest {
   private Viewsheet vs;
   private WizVsService service;
   private Principal user;
   private AssetEntry sourceWsEntry;
   /** Whether the stubbed execution leaves the carried date comparison applied, as StyleBI would. */
   private boolean executionAppliesComparison = true;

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

      doAnswer(inv -> {
         VSAssembly assembly = inv.getArgument(1);

         if(executionAppliesComparison && assembly instanceof ChartVSAssembly chart &&
            ((ChartVSAssemblyInfo) chart.getVSAssemblyInfo()).getDateComparisonInfo() != null)
         {
            chart.getVSChartInfo().setRuntimeDateComparisonRefs(new ChartRef[]{ dateDimension() });
         }

         return new CreateViewsheetResult();
      }).when(service).executeAndExtract(any(), any(), anyInt());
      doReturn(null).when(service).collectFlatBinding(any());
      doReturn("vs-identifier").when(service).persistViewsheet(any(), any(), any());
   }

   // ── fixtures ──────────────────────────────────────────────────────────────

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

   private static VSChartDimensionRef dateDimension() {
      AttributeRef attribute = new AttributeRef(null, "ORDER_DATE");
      attribute.setDataType(XSchema.DATE);
      ColumnRef column = new ColumnRef(attribute);
      column.setDataType(XSchema.DATE);
      VSChartDimensionRef ref = new VSChartDimensionRef();
      ref.setDataRef(column);
      ref.setGroupColumnValue("ORDER_DATE");
      ref.setDataType(XSchema.DATE);
      ref.setDateLevelValue(String.valueOf(XConstants.MONTH_DATE_GROUP));
      return ref;
   }

   private static DateComparisonInfo comparison() {
      DateComparisonInfo dc = new DateComparisonInfo();
      StandardPeriods periods = new StandardPeriods();
      periods.setDateLevel(XConstants.YEAR_DATE_GROUP);
      periods.setPreCount(1);
      periods.setToDayAsEndDay(false);
      periods.setEndDateValue("2021-11-10");
      periods.setToDate(false);
      periods.setInclusive(true);
      dc.setDateComparisonPeriods(periods);
      DateComparisonInterval interval = new DateComparisonInterval();
      interval.setGranularity(DateComparisonInfo.DAY);
      interval.setLevel(DateComparisonInfo.WEEK_TO_DATE);
      interval.setContextLevel(XConstants.WEEK_DATE_GROUP);
      dc.setDateComparisonInterval(interval);
      dc.setComparisonOption(DateComparisonInfo.VALUE);
      return dc;
   }

   private static ChartVSAssembly chart(Viewsheet owner, String name, VSChartDimensionRef x,
                                        VSChartAggregateRef y)
   {
      VSChartInfo info = new DefaultVSChartInfo();
      info.addXField(x);
      info.addYField(y);
      ChartVSAssembly chart = new ChartVSAssembly(owner, name);
      chart.setVSChartInfo(info);
      return chart;
   }

   private static ChartVSAssemblyInfo infoOf(ChartVSAssembly chart) {
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   /** The chart already in the session: CATEGORY by Sum(PRICE). */
   private ChartVSAssembly existing() {
      ChartVSAssembly chart = chart(vs, "vs_1", dimension("CATEGORY"), measure("PRICE", "Sum"));
      chart.setPrimary(true);
      vs.addAssembly(chart);
      return chart;
   }

   private ChartVSAssembly existingByDate() {
      ChartVSAssembly chart = chart(vs, "vs_1", dateDimension(), measure("PRICE", "Sum"));
      chart.setPrimary(true);
      vs.addAssembly(chart);
      return chart;
   }

   private static ChartVSAssembly recommended(String column, String formula) {
      return chart(new Viewsheet(), "wizardChart", dimension("CATEGORY"), measure(column, formula));
   }

   private static ChartVSAssembly recommendedByDate(String column, String formula) {
      return chart(new Viewsheet(), "wizardChart", dateDimension(), measure(column, formula));
   }

   private CreateViewsheetResult rebind(VSAssembly replacement) throws Exception {
      return service.createViewsheet(modelFor(replacement), user);
   }

   /** The /changeType path: the same replace-in-place re-bind, but without executing the chart. */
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

   private static String xTitle(ChartVSAssembly chart) {
      return infoOf(chart).getChartDescriptor().getTitlesDescriptor().getXTitleDescriptor().getTitleValue();
   }

   private static String yTitle(ChartVSAssembly chart) {
      return infoOf(chart).getChartDescriptor().getTitlesDescriptor().getYTitleDescriptor().getTitleValue();
   }

   private static List<String> warningOptions(CreateViewsheetResult result) {
      return result.getWarnings() == null ? List.of()
         : result.getWarnings().stream().map(ApplyWarning::getOption).toList();
   }

   // ── chart title ───────────────────────────────────────────────────────────

   @Test
   void aUserSetChartTitleSurvivesARebind() throws Exception {
      ChartVSAssembly old = existing();
      infoOf(old).setTitleValue("Revenue by category");
      infoOf(old).setTitleVisible(true);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      assertEquals("Revenue by category", infoOf(rebound(result)).getTitleValue());
      assertTrue(infoOf(rebound(result)).isTitleVisible());
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void aTitleTheBindingDerivedIsNotCarriedOverAChangedMeasure() throws Exception {
      ChartVSAssembly old = existing();
      infoOf(old).setTitleValue("Sum(PRICE) by CATEGORY");

      CreateViewsheetResult result = rebind(recommended("PRICE", "Average"));

      assertEquals("Average(PRICE) by CATEGORY", infoOf(rebound(result)).getTitleValue(),
                   "a title the old binding derived must not stick to a re-bound measure");
      assertEquals(List.of(), warningOptions(result));
   }

   // ── axis titles ───────────────────────────────────────────────────────────

   @Test
   void axisTitlesSurviveWhileTheirFieldsAreUnchanged() throws Exception {
      ChartVSAssembly old = existing();
      infoOf(old).getChartDescriptor().getTitlesDescriptor().getXTitleDescriptor().setTitleValue("Category");
      infoOf(old).getChartDescriptor().getTitlesDescriptor().getYTitleDescriptor().setTitleValue("Total price");

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      assertEquals("Category", xTitle(rebound(result)));
      assertEquals("Total price", yTitle(rebound(result)));
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void theYAxisTitleIsDroppedAndNamedWhenTheMeasureChanged() throws Exception {
      ChartVSAssembly old = existing();
      infoOf(old).getChartDescriptor().getTitlesDescriptor().getXTitleDescriptor().setTitleValue("Category");
      infoOf(old).getChartDescriptor().getTitlesDescriptor().getYTitleDescriptor().setTitleValue("Total price");

      CreateViewsheetResult result = rebind(recommended("PRICE", "Average"));

      assertEquals("Category", xTitle(rebound(result)), "the x fields did not change");
      assertTrue(yTitle(rebound(result)) == null || yTitle(rebound(result)).isEmpty(),
                 "a title for Sum(PRICE) must not label Average(PRICE)");
      assertEquals(List.of("yAxisTitle"), warningOptions(result));
   }

   @Test
   void aTitleTheNewChartAlreadyHasWinsOverTheCarriedOne() throws Exception {
      ChartVSAssembly old = existing();
      infoOf(old).getChartDescriptor().getTitlesDescriptor().getYTitleDescriptor().setTitleValue("Old label");
      ChartVSAssembly replacement = recommended("PRICE", "Sum");
      infoOf(replacement).getChartDescriptor().getTitlesDescriptor().getYTitleDescriptor()
         .setTitleValue("New label");

      CreateViewsheetResult result = rebind(replacement);

      assertEquals("New label", yTitle(rebound(result)));
      assertEquals(List.of(), warningOptions(result));
   }

   // ── date comparison ───────────────────────────────────────────────────────

   @Test
   void aDateComparisonSurvivesARebindThatKeepsTheDateAxis() throws Exception {
      ChartVSAssembly old = existingByDate();
      infoOf(old).setDateComparisonInfo(comparison());

      CreateViewsheetResult result = rebind(recommendedByDate("PRICE", "Average"));

      assertNotNull(infoOf(rebound(result)).getDateComparisonInfo(),
                    "the re-bind dropped the chart's date comparison");
      assertEquals(DateComparisonInfo.VALUE, infoOf(rebound(result)).getDateComparisonInfo().getComparisonOption());
      assertFalse(infoOf(rebound(result)).getDateComparisonInfo() == infoOf(old).getDateComparisonInfo());
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void aDateComparisonIsDroppedAndNamedWhenTheDateAxisIsGone() throws Exception {
      ChartVSAssembly old = existingByDate();
      infoOf(old).setDateComparisonInfo(comparison());

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      assertNull(infoOf(rebound(result)).getDateComparisonInfo());
      assertEquals(List.of("dateComparison"), warningOptions(result));
   }

   @Test
   void aComparisonStyleBILeftInertIsRemovedAndNamed() throws Exception {
      executionAppliesComparison = false;
      ChartVSAssembly old = existingByDate();
      infoOf(old).setDateComparisonInfo(comparison());

      CreateViewsheetResult result = rebind(recommendedByDate("PRICE", "Sum"));

      assertNull(infoOf(rebound(result)).getDateComparisonInfo());
      assertEquals(List.of("dateComparison"), warningOptions(result));
   }

   // ── static colour ─────────────────────────────────────────────────────────

   private static void paint(VSChartAggregateRef ref, Color color) {
      ((StaticColorFrameWrapper) ref.getColorFrameWrapper()).setUserColor(color);
   }

   @Test
   void aStaticMeasureColourSurvivesARebindOfTheSameMeasure() throws Exception {
      ChartVSAssembly old = existing();
      paint(firstMeasure(old), Color.RED);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Sum"));

      StaticColorFrameWrapper wrapper =
         assertInstanceOf(StaticColorFrameWrapper.class, firstMeasure(rebound(result)).getColorFrameWrapper());
      assertEquals(Color.RED, wrapper.getUserColor());
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void aStaticColourOnAChangedMeasureIsDroppedAndNamed() throws Exception {
      ChartVSAssembly old = existing();
      paint(firstMeasure(old), Color.RED);

      CreateViewsheetResult result = rebind(recommended("PRICE", "Average"));

      StaticColorFrameWrapper wrapper =
         assertInstanceOf(StaticColorFrameWrapper.class, firstMeasure(rebound(result)).getColorFrameWrapper());
      assertNull(wrapper.getUserColor(), "a colour set on Sum(PRICE) must not paint Average(PRICE)");
      assertEquals(List.of("staticColor"), warningOptions(result));
   }

   // ── changeType path (skipExecution) ───────────────────────────────────────

   @Test
   void theChangeTypePathKeepsTheChartAndAxisTitles() throws Exception {
      ChartVSAssembly old = existing();
      infoOf(old).setTitleValue("Revenue by category");
      infoOf(old).setTitleVisible(true);
      infoOf(old).getChartDescriptor().getTitlesDescriptor().getXTitleDescriptor().setTitleValue("Category");
      infoOf(old).getChartDescriptor().getTitlesDescriptor().getYTitleDescriptor().setTitleValue("Total price");

      CreateViewsheetResult result = rebindSkippingExecution(recommended("PRICE", "Sum"));

      assertEquals("Revenue by category", infoOf(rebound(result)).getTitleValue());
      assertTrue(infoOf(rebound(result)).isTitleVisible());
      assertEquals("Category", xTitle(rebound(result)));
      assertEquals("Total price", yTitle(rebound(result)));
      assertEquals(List.of(), warningOptions(result));
   }

   @Test
   void theChangeTypePathNamesAnAxisTitleItCouldNotKeep() throws Exception {
      ChartVSAssembly old = existing();
      infoOf(old).getChartDescriptor().getTitlesDescriptor().getXTitleDescriptor().setTitleValue("Category");
      infoOf(old).getChartDescriptor().getTitlesDescriptor().getYTitleDescriptor().setTitleValue("Total price");

      CreateViewsheetResult result = rebindSkippingExecution(recommended("PRICE", "Average"));

      assertEquals("Category", xTitle(rebound(result)));
      assertTrue(yTitle(rebound(result)) == null || yTitle(rebound(result)).isEmpty());
      assertEquals(List.of("yAxisTitle"), warningOptions(result));
   }

   @Test
   void theChangeTypePathKeepsAStaticMeasureColour() throws Exception {
      ChartVSAssembly old = existing();
      paint(firstMeasure(old), Color.RED);

      CreateViewsheetResult result = rebindSkippingExecution(recommended("PRICE", "Sum"));

      StaticColorFrameWrapper wrapper =
         assertInstanceOf(StaticColorFrameWrapper.class, firstMeasure(rebound(result)).getColorFrameWrapper());
      assertEquals(Color.RED, wrapper.getUserColor());
   }

   // ── nothing to carry ──────────────────────────────────────────────────────

   @Test
   void aChartWithNoSuchSettingGetsNoWarning() throws Exception {
      existing();

      CreateViewsheetResult result = rebind(recommended("PRICE", "Average"));

      assertEquals(List.of(), warningOptions(result));
      assertNull(infoOf(rebound(result)).getDateComparisonInfo());
      assertNull(((StaticColorFrameWrapper) firstMeasure(rebound(result)).getColorFrameWrapper()).getUserColor());
   }
}
