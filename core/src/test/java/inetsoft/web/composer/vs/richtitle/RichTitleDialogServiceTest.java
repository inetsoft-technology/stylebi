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
import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.CompositeColorFrame;
import inetsoft.graph.aesthetic.VisualFrame;
import inetsoft.graph.element.IntervalElement;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.ChartSeriesTable;
import inetsoft.report.composition.graph.SeriesNames;
import inetsoft.report.composition.graph.calc.ChangeCalc;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.report.lens.xnode.XNodeTableLens;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.XTable;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.EmbeddedTableAssembly;
import inetsoft.uql.asset.MirrorTableAssembly;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.CalculateRef;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.GaugeVSAssembly;
import inetsoft.uql.viewsheet.OutputVSAssembly;
import inetsoft.uql.viewsheet.ScalarBindingInfo;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.VSDimensionRef;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.LegendDescriptor;
import inetsoft.uql.viewsheet.graph.LegendsDescriptor;
import inetsoft.uql.viewsheet.graph.VSAestheticRef;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.uql.viewsheet.internal.DateComparisonInterval;
import inetsoft.uql.viewsheet.internal.OutputVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.StandardPeriods;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;
import inetsoft.util.ConfigurationContext;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.viewsheet.controller.chart.VSChartLegendsVisibilityService;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The rich title dialog's open and preview requests, run against a composer sheet.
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
class RichTitleDialogServiceTest {
   @BeforeEach
   void setUp() {
      // the sample tests change the rows a query returns
      AssetDataCache.getCache().clear();
      service = new RichTitleDialogService(viewsheetService);
      info().setVizMark(VizMark.MODERN_LIGHT);
   }

   @AfterEach
   void tearDown() {
      AssetDataCache.getCache().clear();
   }

   @Test
   void aChartCutAtTheSampleSizeIsSampled() throws Exception {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      ViewsheetSandbox box = box();
      assertEquals(Viewsheet.SHEET_DESIGN_MODE, box.getMode(), "premise: a composer sheet");
      assertTrue(tableRows(box) > SAMPLE, "premise: the table has more rows than the sample");

      // as the dashboard options dialog applies a new sample size
      rvs.getViewsheet().getViewsheetInfo().setDesignMaxRows(SAMPLE);
      rvs.resetRuntime();
      AssetDataCache.getCache().clear();
      box.resetDataMap(CHART);
      assertNotNull(box.getData(CHART), "premise: the chart has data");
      assertEquals(SAMPLE, box.getWorksheet().getWorksheetInfo().getDesignMaxRows(),
                   "premise: the queries read the sample size");

      assertTrue(RichTitleSample.isCut(box, CHART));
   }

   @Test
   void aChartUnderTheSampleSizeIsNot() throws Exception {
      ViewsheetSandbox box = box();
      int max = box.getWorksheet().getWorksheetInfo().getDesignMaxRows();
      assertTrue(max <= 0 || max > tableRows(box), "premise: the sample holds every row");
      assertNotNull(box.getData(CHART), "premise: the chart has data");

      assertFalse(RichTitleSample.isCut(box, CHART));
   }

   @Test
   void aRowLimitHintReachedAtTheSampleSizeIsSampled() {
      assertTrue(RichTitleSample.isCut(hinted(100, 100), 100));
      assertFalse(RichTitleSample.isCut(hinted(100, 40), 100), "the limit was not reached");
      assertFalse(RichTitleSample.isCut(hinted(100, 100), 500), "an author's limit, not the sample");
   }

   @Test
   void aPlainChartOpensItsConvertedTitle() throws Exception {
      RichTitleDialogModel model = service.getModel(id(), CHART, null);

      assertFalse(model.isRich());
      List<RichTitleDraft.Cell> cells = model.getDraft().getCells();
      assertEquals(1, cells.size());
      assertEquals(1, cells.get(0).getRuns().size());
      assertEquals("title", cells.get(0).getRuns().get(0).getId());
      assertEquals(info().getTitleValue(), cells.get(0).getRuns().get(0).getValue());
   }

   @Test
   void modelCarriesScriptSetsTitle() throws Exception {
      assertFalse(service.getModel(id(), CHART, null).isScriptSetsTitle());

      ChartVSAssemblyInfo chart = info();
      String script = chart.getScript();
      boolean enabled = chart.isScriptEnabled();

      try {
         chart.setScript("title = 'From script'");
         chart.setScriptEnabled(true);
         assertTrue(service.getModel(id(), CHART, null).isScriptSetsTitle());
         chart.setScriptEnabled(false);
         assertFalse(service.getModel(id(), CHART, null).isScriptSetsTitle());
      }
      finally {
         chart.setScript(script);
         chart.setScriptEnabled(enabled);
      }
   }

   @Test
   void aRichChartOpensItsStoredTitle() throws Exception {
      RichTitle a = RichTitleFixtures.pattern("A");
      info().setRichTitle(a.clone());

      RichTitleDialogModel model = service.getModel(id(), CHART, null);

      assertTrue(model.isRich());
      assertEquals(a, RichTitleDrafts.toRichTitle(model.getDraft()));
   }

   @Test
   void thePreviewMatchesWhatTheChartDraws() throws Exception {
      RichTitle a = RichTitleFixtures.pattern("A");
      ChartVSAssemblyInfo info = info();
      assertNull(info.getRichTitle(), "premise: a plain chart");

      RichTitlePreviewModel model = service.preview(
         id(), CHART, request(RichTitleDrafts.fromRichTitle(a)), null);

      assertNull(info.getRichTitle(), "the stored title is untouched");
      info.setRichTitle(a);
      box().executeDynamicValues(CHART, a.getDynamicValues());
      ObjectMapper mapper = new ObjectMapper();
      assertEquals(mapper.valueToTree(info.resolveRichTitle()), mapper.valueToTree(model.getTitle()));
      assertEquals("$4.82M", model.getTitle().getCells().get(2).getLines().get(0).getRuns().get(0)
                      .getText(), "premise: the expression ran");
   }

   @Test
   void theWidthOverrideIsUsed() throws Exception {
      RichTitlePreviewRequest request = request(RichTitleDrafts.fromPlain("Sales"));
      request.setWidth(300);

      RichTitlePreviewModel model = service.preview(id(), CHART, request, null);

      assertEquals(info().getRichTitleLaneWidth(300), model.getLaneWidth());
      assertNotEquals(info().getRichTitleLaneWidth(info().getPixelSize().width),
                      model.getLaneWidth(), "premise: the stored width differs");
   }

   @Test
   void modelCarriesTheRunNamesOfTheScript() throws Exception {
      ChartVSAssemblyInfo chart = info();
      String script = chart.getScript();
      boolean enabled = chart.isScriptEnabled();

      try {
         chart.setScript("titleRun('delta').value = 1; " + CHART + ".titleRun('goal').value = 2;");
         chart.setScriptEnabled(true);

         for(RichTitle title : new RichTitle[] {
            null, RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Sales")) })
         {
            chart.setRichTitle(title);
            RichTitleDialogModel model = service.getModel(id(), CHART, null);
            assertEquals(title != null, model.isRich());
            assertEquals(List.of("delta", "goal"), model.getScriptRunNames());
            assertEquals("title", model.getDraft().getCells().get(0).getRuns().get(0).getName());
         }

         chart.setScriptEnabled(false);
         assertFalse(MAPPER.valueToTree(service.getModel(id(), CHART, null))
                        .has("scriptRunNames"));
      }
      finally {
         chart.setRichTitle(null);
         chart.setScript(script);
         chart.setScriptEnabled(enabled);
      }
   }

   @Test
   void aPreviewWithABlankOrDuplicateNameIsAnswered() throws Exception {
      RichTitleDraft draft = draftWith(List.of(runNode("text", "r1", "One"),
                                               runNode("text", "r2", "Two"),
                                               runNode("text", "r3", "Three")));
      String good = MAPPER.writeValueAsString(preview(draft));
      List<RichTitleDraft.Run> runs = draft.getCells().get(0).getRuns();
      runs.get(0).setName(" ");
      runs.get(1).setName("same");
      runs.get(2).setName("same");

      assertEquals(good, MAPPER.writeValueAsString(preview(draft)));
   }

   @Test
   void aSetHeightBelowTheContentIsTooTall() throws Exception {
      // a plain chart's set height is cleared on OK, so only a rich one keeps it
      info().setRichTitle(RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Old")));
      RichTitlePreviewRequest request = request(RichTitleDrafts.fromPlain("Sales"));
      request.setUserTitleHeight(true);
      request.setTitleHeight(10);

      RichTitlePreviewModel model = service.preview(id(), CHART, request, null);

      assertTrue(model.isTooTall());
      assertEquals(10, model.getSetHeight());

      request.setUserTitleHeight(false);
      model = service.preview(id(), CHART, request, null);

      assertFalse(model.isTooTall());
      assertEquals(0, model.getSetHeight());
   }

   @Test
   void aPlainChartPreviewsWithoutItsSetHeight() throws Exception {
      ChartVSAssemblyInfo info = info();
      assertNull(info.getRichTitle(), "premise: a plain chart");
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(40);

      RichTitlePreviewModel model = service.preview(
         id(), CHART, request(RichTitleDrafts.fromPlain("Sales")), null);

      assertEquals(0, model.getSetHeight());
      assertNotEquals(40, model.getLaneHeight(), "the density height, as after OK");
      assertTrue(info().isUserTitleHeight(), "the stored chart is untouched");

      RichTitlePreviewRequest request = request(RichTitleDrafts.fromPlain("Sales"));
      request.setUserTitleHeight(true);
      request.setTitleHeight(40);
      model = service.preview(id(), CHART, request, null);

      assertEquals(0, model.getSetHeight(), "after the property dialog's overrides too");
   }

   @Test
   void aRichChartPreviewsWithItsSetHeight() throws Exception {
      ChartVSAssemblyInfo info = info();
      info.setRichTitle(RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Old")));
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(40);

      RichTitlePreviewModel model = service.preview(
         id(), CHART, request(RichTitleDrafts.fromPlain("Sales")), null);

      assertEquals(40, model.getSetHeight());
      assertEquals(40, model.getLaneHeight());
   }

   @Test
   void aHeightSetAgainAfterTheFirstConversionIsKept() throws Exception {
      // the property dialog's pane turned rich, then the author set a height again
      ChartVSAssemblyInfo info = info();
      assertNull(info.getRichTitle(), "premise: the stored chart is still plain");
      RichTitlePreviewRequest request = request(RichTitleDrafts.fromPlain("Sales"));
      request.setUserTitleHeight(true);
      request.setTitleHeight(40);
      request.setOpenedPlain(false);

      RichTitlePreviewModel model = service.preview(id(), CHART, request, null);

      assertEquals(40, model.getSetHeight());
      assertEquals(40, model.getLaneHeight());

      request.setOpenedPlain(true);
      model = service.preview(id(), CHART, request, null);

      assertEquals(0, model.getSetHeight(), "a dialog opened on a plain title clears it");
   }

   @Test
   void theTitleBackgroundComesFirst() throws Exception {
      ChartVSAssemblyInfo info = info();
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#123456");
      info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false).getUserDefinedFormat()
         .setBackgroundValue("#336699");

      assertEquals("#336699", previewBackground());
   }

   @Test
   void theChartBackgroundIsNext() throws Exception {
      ChartVSAssemblyInfo info = info();
      VSCompositeFormat title = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH);
      assertTrue(title == null || title.getUserDefinedFormat().getBackgroundValue() == null,
                 "premise: no title background of its own");
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#123456");

      assertEquals("#123456", previewBackground());
   }

   @Test
   void theCardSurfaceIsLast() throws Exception {
      ChartVSAssemblyInfo info = info();
      info.seedCardSurface(VizContext.of(info));
      assertEquals("#ffffff", info.getFormat().getDefaultFormat().getBackgroundValue(),
                   "premise: the opaque white card");

      // the light card is opaque, so the page behind it does not show
      assertEquals("#ffffff", previewBackground());

      info.setVizMark(VizMark.MODERN_DARK);
      info.seedCardSurface(VizContext.of(info));

      // over the dark page, #1c1b1f
      assertEquals("#313034", previewBackground());
   }

   @Test
   void aTransparentChartShowsTheCardSurface() throws Exception {
      // a chart laid over a dark card shape, its own fill white at alpha 0
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_DARK);
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#ffffff");
      info.getFormat().getUserDefinedFormat().setAlphaValue(0);
      assertEquals(0, info.getFormat().getBackground().getAlpha(), "premise: a transparent fill");

      assertEquals("#313034", previewBackground());
   }

   @Test
   void aTranslucentTitleLaysOverTheChart() throws Exception {
      ChartVSAssemblyInfo info = info();
      info.getFormat().getUserDefinedFormat().setBackgroundValue("#123456");
      VSCompositeFormat title = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false);
      title.getUserDefinedFormat().setBackgroundValue("#336699");
      title.getUserDefinedFormat().setAlphaValue(50);

      // #336699 at 128/255 over #123456
      assertEquals("#234d78", previewBackground());
   }

   @Test
   void theSampleCheckReadsOnlyAWarmCache() throws Exception {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      ViewsheetSandbox box = box();
      rvs.getViewsheet().getViewsheetInfo().setDesignMaxRows(SAMPLE);
      rvs.resetRuntime();
      AssetDataCache.getCache().clear();
      box.resetDataMap(CHART);
      assertEquals(SAMPLE, box.getWorksheet().getWorksheetInfo().getDesignMaxRows(),
                   "premise: the queries read the sample size");
      assertNull(box.getData(CHART, false, DataMap.NORMAL), "premise: a cold cache");

      assertFalse(RichTitleSample.isCut(box, CHART));
      assertNull(box.getData(CHART, false, DataMap.NORMAL), "the check ran no query");
   }

   @Test
   void aFailingExpressionShowsItsNullText() throws Exception {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("=thisDoesNotExist()");
      draft.getCells().get(0).getRuns().get(0).setNullText("n/a");

      RichTitlePreviewModel model = service.preview(id(), CHART, request(draft), null);

      assertEquals("n/a", model.getTitle().getCells().get(0).getLines().get(0).getRuns().get(0)
                      .getText());
   }

   @Test
   void theComparisonIsOnlyForAMarkedChart() throws Exception {
      RichTitleComparisonModel model = service.getComparison(id(), CHART, null);
      assertFalse(model.isAvailable());
      assertEquals("none", model.getReason());
      assertFalse(model.getMeasures().isEmpty());

      assertNull(service.getComparison(id(), "NoSuchChart", null));
      info().setVizMark(null);
      assertNull(service.getComparison(id(), CHART, null));
   }

   @Test
   void aRunThatReadsAMissingComparisonSaysSo() throws Exception {
      ObjectNode badge = runNode("badge", "r3", "=this.dateComparison.change('Sum(Sales)')");
      badge.put("leadingDriver", "=dateComparison.change('Sum(Sales)')");
      badge.put("shape", "AUTO");
      RichTitleDraft draft = draftWith(List.of(
         runNode("text", "r2", "dateComparison"), badge,
         runNode("text", "r4", "=Other.dateComparison.label()"), runNode("text", "r5", "=1 + 1")));
      RichTitleDraft.Box box = new RichTitleDraft.Box();
      box.setDriver("=this.dateComparison.label()");
      draft.getCells().get(0).setBox(box);

      RichTitlePreviewModel model = preview(draft);

      assertEquals(List.of(), comparisonFields(model.getRuns().get(1).getFindings()),
                   "plain text");
      assertEquals(List.of(RichTitleFinding.Field.VALUE, RichTitleFinding.Field.LEADING_DRIVER),
                   comparisonFields(model.getRuns().get(2).getFindings()));
      assertEquals(List.of(), comparisonFields(model.getRuns().get(3).getFindings()),
                   "another chart's");
      assertEquals(List.of(), comparisonFields(model.getRuns().get(4).getFindings()));
      assertEquals(List.of(RichTitleFinding.Field.DRIVER),
                   comparisonFields(model.getBoxes().get(0).getFindings()));
   }

   @Test
   void aRunThatReadsAnAppliedComparisonHasNoNote() throws Exception {
      StandardPeriods periods = new StandardPeriods();
      periods.setDateLevelValue(XConstants.YEAR_DATE_GROUP + "");
      periods.setPreCountValue("1");
      DateComparisonInfo dc = new DateComparisonInfo();
      dc.setDateComparisonPeriods(periods);
      dc.setDateComparisonInterval(new DateComparisonInterval());
      dc.setComparisonOption(DateComparisonInfo.VALUE);
      info().setDateComparisonEnabled(true);
      info().setDateComparisonInfo(dc);
      RichTitleDraft draft = draftWith(runNode("text", "r2", "=this.dateComparison.label()"));

      assertEquals("notApplied", service.getComparison(id(), CHART, null).getReason());
      assertEquals(List.of(RichTitleFinding.Field.VALUE),
                   comparisonFields(preview(draft).getRuns().get(1).getFindings()));

      info().getVSChartInfo().setRuntimeDateComparisonRefs(
         new ChartRef[] { new VSChartDimensionRef(new AttributeRef(null, "Date")) });

      assertTrue(service.getComparison(id(), CHART, null).isAvailable());
      assertEquals(List.of(),
                   comparisonFields(preview(draft).getRuns().get(1).getFindings()));
   }

   // the fields with a date comparison note
   private static List<RichTitleFinding.Field> comparisonFields(List<RichTitleFinding> findings) {
      String note = Catalog.getCatalog().getString("richTitle.comparison.off");
      List<RichTitleFinding.Field> fields = new ArrayList<>();

      for(RichTitleFinding finding : findings == null ? List.<RichTitleFinding>of() : findings) {
         if(finding.getKind() == RichTitleFinding.Kind.COMPARISON) {
            assertEquals(note, finding.getMessage());
            fields.add(finding.getField());
         }
      }

      return fields;
   }

   @Test
   void aFailingBoxDriverReportsItsErrorOnTheBox() throws Exception {
      RichTitleDraft draft = draftWith(List.of(runNode("text", "r2", "=nosuch.value")));
      RichTitleDraft.Box box = new RichTitleDraft.Box();
      box.setDriver("=nosuchbox.value");
      draft.getCells().get(0).setBox(box);

      RichTitlePreviewModel model = preview(draft);

      assertEquals(1, model.getBoxes().size());
      List<RichTitleFinding> findings = model.getBoxes().get(0).getFindings();
      assertEquals(1, findings.size());
      assertEquals(RichTitleFinding.Kind.SCRIPT, findings.get(0).getKind());
      assertEquals(RichTitleFinding.Field.DRIVER, findings.get(0).getField());
      assertTrue(findings.get(0).getMessage().contains("nosuchbox"));
      assertEquals(1, model.getRuns().get(1).getFindings().size(), "the run's is unchanged");
   }

   @Test
   void aFailingExpressionReportsItsError() throws Exception {
      ObjectNode symbol = runNode("symbol", "r3", "");
      symbol.put("shape", "AUTO");
      symbol.put("driver", "=nosuch2.value");
      RichTitleDraft draft = draftWith(List.of(runNode("text", "r2", "=nosuch.value"), symbol));
      draft.setAltText("=nosuch3.value");

      RichTitlePreviewModel model = preview(draft);

      assertNull(model.getRuns().get(0).getFindings(), "a working run has none");
      List<RichTitleFinding> value = model.getRuns().get(1).getFindings();
      assertEquals(1, value.size());
      assertEquals(RichTitleFinding.Kind.SCRIPT, value.get(0).getKind());
      assertEquals(RichTitleFinding.Field.VALUE, value.get(0).getField());
      assertTrue(value.get(0).getMessage().contains("nosuch"), value.get(0).getMessage());
      assertFalse(value.get(0).getMessage().contains("Script execution error"),
                  value.get(0).getMessage());
      List<RichTitleFinding> driver = model.getRuns().get(2).getFindings();
      assertEquals(1, driver.size());
      assertEquals(RichTitleFinding.Kind.SCRIPT, driver.get(0).getKind());
      assertEquals(RichTitleFinding.Field.DRIVER, driver.get(0).getField());
      assertNotNull(model.getAltTextError());
   }

   @Test
   void aMissingTitleFontIsNoted() throws Exception {
      Font missing = new Font("NoSuchFontXyz", Font.PLAIN, 12);
      info().getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false).getUserDefinedFormat()
         .setFontValue(missing);

      assertEquals("NoSuchFontXyz",
                   preview(RichTitleDrafts.fromPlain("Sales")).getMissingTitleFont());

      FontInfo fontInfo = new FontInfo();
      fontInfo.setFontFamily("NoSuchFontXyz");
      fontInfo.setFontSize("12");
      ObjectNode run = runNode("text", "r2", " up");
      run.set("font", MAPPER.valueToTree(fontInfo));

      RichTitlePreviewModel model = preview(draftWith(run));

      assertEquals(List.of(RichTitleFinding.font(RichTitleFinding.Field.FONT, null,
                                                 "NoSuchFontXyz")),
                   model.getRuns().get(1).getFindings());
   }

   @Test
   void aThrowingCheckLeavesThePreview() throws Exception {
      service.setFontProbe(throwingProbe());

      RichTitlePreviewModel model = preview(draftWith(runNode("text", "r2", " up")));

      assertEquals("Sales up", model.getFlatText());
      assertEquals(2, model.getRuns().size());
      assertNull(model.getRuns().get(0).getFindings());
      assertNull(model.getRuns().get(1).getFindings());
      assertNull(model.getMissingTitleFont());
   }

   @Test
   void aThrowingFontCheckKeepsTheScriptFindings() throws Exception {
      service.setFontProbe(throwingProbe());
      RichTitleDraft draft = draftWith(runNode("text", "r2", "=nosuch.value"));
      draft.setAltText("=nosuch3.value");

      RichTitlePreviewModel model = preview(draft);

      assertNull(model.getMissingTitleFont());
      assertNull(model.getRuns().get(0).getFindings());
      List<RichTitleFinding> value = model.getRuns().get(1).getFindings();
      assertNotNull(value, "the script finding survives the font check");
      assertEquals(1, value.size(), value.toString());
      assertEquals(RichTitleFinding.Kind.SCRIPT, value.get(0).getKind());
      assertEquals(RichTitleFinding.Field.VALUE, value.get(0).getField());
      assertTrue(value.get(0).getMessage().contains("nosuch"), value.get(0).getMessage());
      assertNotNull(model.getAltTextError());
   }

   private static FontProbe throwingProbe() {
      return new FontProbe() {
         @Override
         public boolean isMissing(Font font) {
            throw new IllegalStateException("probe");
         }

         @Override
         public int[] undrawable(Font font, String text) {
            throw new IllegalStateException("probe");
         }
      };
   }

   @Test
   void aCleanTitleHasNoFindingsInItsJson() throws Exception {
      info().getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false).getUserDefinedFormat()
         .setFontValue(new Font("SansSerif", Font.PLAIN, 12));

      String json = MAPPER.writeValueAsString(preview(RichTitleDrafts.fromPlain("Sales")));

      assertFalse(json.contains("\"findings\""), json);
      assertFalse(json.contains("\"missingTitleFont\""), json);
      assertFalse(json.contains("\"altTextError\""), json);
   }

   @Test
   void aMissingChartHasNoPreview() throws Exception {
      assertNull(service.preview(id(), "NoSuchChart", request(RichTitleDrafts.fromPlain("x")),
                                 null));
      assertNull(service.getModel(id(), "NoSuchChart", null));
   }

   @Test
   void anUnmarkedChartHasNoModel() throws Exception {
      info().setVizMark(null);

      assertNull(service.getModel(id(), CHART, null));
      assertNull(service.preview(id(), CHART, request(RichTitleDrafts.fromPlain("x")), null));
   }

   @Test
   void textValuesListOneAggregateOutputs() {
      Viewsheet vs = new Viewsheet();
      bound(vs, new TextVSAssembly(vs, "Text3"), "Orders", "Amount", "Sum");
      OutputVSAssembly gauge =
         bound(vs, new GaugeVSAssembly(vs, "Gauge1"), "Orders", "Qty", "Average");
      ((VSAssemblyInfo) gauge.getVSAssemblyInfo()).setVisibleValue("hide");
      bound(vs, new TextVSAssembly(vs, "Text4"), "Orders", "Amount", "none");
      vs.addAssembly(new TextVSAssembly(vs, "Text5"));
      bound(vs, new TextVSAssembly(vs, "Text6"), "Orders", "Amount", "$(agg)");
      bound(vs, new TextVSAssembly(vs, "text2"), "Orders", "Amount", "Max");

      List<RichTitleTextValue> values = RichTitleDialogService.textValues(vs, null);

      assertEquals(List.of("Gauge1", "text2", "Text3", "Text6"),
                   values.stream().map(RichTitleTextValue::getName).toList());
      assertEquals("Average(Qty)", values.get(0).getLabel());
      assertTrue(values.get(0).isHidden());
      assertEquals("Sum(Amount)", values.get(2).getLabel());
      assertFalse(values.get(2).isHidden());
   }

   @Test
   void aCalcFieldOutputIsListed() {
      Viewsheet vs = new Viewsheet();
      CalculateRef calc = new CalculateRef(false);
      calc.setDataRef(new AttributeRef("Margin"));
      vs.addCalcField("Orders", calc);
      bound(vs, new TextVSAssembly(vs, "Text7"), "Orders", "Margin", "none");
      CalculateRef detail = new CalculateRef(true);
      detail.setDataRef(new AttributeRef("Row"));
      vs.addCalcField("Orders", detail);
      bound(vs, new TextVSAssembly(vs, "Text8"), "Orders", "Row", "none");

      assertEquals(List.of("Text7"), RichTitleDialogService.textValues(vs, null).stream()
                      .map(RichTitleTextValue::getName).toList());
   }

   @Test
   void outputsInsideAnEmbeddedViewsheetAreNot() {
      Viewsheet vs = new Viewsheet();
      Viewsheet inner = new Viewsheet();
      inner.getVSAssemblyInfo().setName("Inner");
      bound(inner, new TextVSAssembly(inner, "Text1"), "Orders", "Amount", "Sum");
      vs.addAssembly(inner);

      assertTrue(RichTitleDialogService.textValues(vs, null).isEmpty());
   }

   @Test
   void anUnmarkedChartHasNoTextValues() throws Exception {
      info().setVizMark(null);

      assertTrue(service.getTextValues(id(), CHART, null).isEmpty());
   }

   private static OutputVSAssembly bound(Viewsheet vs, OutputVSAssembly assembly, String table,
                                         String column, String aggregate)
   {
      ScalarBindingInfo binding = new ScalarBindingInfo();
      ((OutputVSAssemblyInfo) assembly.getVSAssemblyInfo()).setScalarBindingInfo(binding);
      binding.setTableName(table);
      binding.setColumnValue(column);
      binding.setAggregateValue(aggregate);
      vs.addAssembly(assembly);
      return assembly;
   }

   @Test
   void thePreviewSaysWhichLookTheChartHas() throws Exception {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");
      assertFalse(service.preview(id(), CHART, request(draft), null).isDark());

      info().setVizMark(VizMark.MODERN_DARK);

      assertTrue(service.preview(id(), CHART, request(draft), null).isDark());
   }

   @Test
   void theTitleInkIsWhatAnInheritingRunDraws() throws Exception {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");
      RichTitlePreviewModel light = preview(draft);
      assertEquals(resolvedRuns(light).get(0).getColor(), light.getTitleInk());

      info().setVizMark(VizMark.MODERN_DARK);
      info().getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH, false).getDefaultFormat()
         .setForegroundValue("0xcac4d0");
      RichTitlePreviewModel dark = preview(draft);

      assertEquals("#cac4d0", dark.getTitleInk());
      assertEquals(resolvedRuns(dark).get(0).getColor(), dark.getTitleInk());
   }

   @Test
   void thePlainValueFollowsD7() throws Exception {
      RichTitlePreviewModel model = service.preview(
         id(), CHART, request(RichTitleDrafts.fromPlain("=revenue")), null);

      assertEquals("=revenue", model.getPlainValue());
   }

   @Test
   void thePreviewShowsTheMatchAndTheDriver() throws Exception {
      ObjectNode badge = runNode("badge", "r2", "vs Q2");
      badge.put("driver", "-3.2");
      badge.set("highlights", seededPair());

      RichTitlePreviewModel model = service.preview(id(), CHART, request(draftWith(badge)), null);

      assertEquals(List.of("title", "r2"),
                   model.getRuns().stream().map(RichTitleRunPreview::getId).toList());
      RichTitleRunPreview run = model.getRuns().get(1);
      assertEquals("Worse", run.getMatch());
      assertEquals(XSchema.DOUBLE, run.getDriverType());
      assertEquals("-3.2", run.getDriverText());
      ResolvedRun pill = resolvedRuns(model).stream()
         .filter(r -> "badge".equals(r.getKind())).findFirst().orElseThrow();
      assertEquals(Tone.BAD.fill(false), pill.getBadge().getAwtFill());
   }

   @Test
   void aTextDriverPreviewsAsAString() throws Exception {
      ObjectNode text = runNode("text", "r2", "West");
      text.put("driver", "=('West')");
      text.put("hideWhenEmpty", true);

      RichTitlePreviewModel model = service.preview(id(), CHART, request(draftWith(text)), null);

      RichTitleRunPreview run = model.getRuns().get(1);
      assertEquals("r2", run.getId());
      assertEquals(XSchema.STRING, run.getDriverType());
      assertEquals("West", run.getDriverText());
      assertNull(run.getMatch());
   }

   @Test
   void anEmptyDriverPreviewsAsANumber() throws Exception {
      ObjectNode symbol = runNode("symbol", "r2", "");
      symbol.put("shape", "AUTO");

      RichTitlePreviewModel model = service.preview(id(), CHART, request(draftWith(symbol)), null);

      RichTitleRunPreview run = model.getRuns().get(1);
      assertEquals("r2", run.getId());
      assertEquals(XSchema.DOUBLE, run.getDriverType());
      assertNull(run.getDriverText());
      assertNull(run.getMatch());
   }

   @Test
   void aVariableRulePreviewsItsMatch() throws Exception {
      ObjectNode rule = (ObjectNode) seededPair().get(0);
      rule.put("name", "Hot");
      rule.put("foreground", "#ff0000");
      rule.putNull("background");
      ((ObjectNode) rule.get("conditions").get(0)).set("values", MAPPER.createArrayNode()
         .add(MAPPER.createObjectNode().put("value", "$(limit)").put("type", "VARIABLE")));
      ObjectNode text = runNode("text", "r2", "Up");
      text.put("driver", "5");
      text.set("highlights", MAPPER.createArrayNode().add(rule));
      box().getVariableTable().put("limit", 3);

      RichTitlePreviewModel model = service.preview(id(), CHART, request(draftWith(text)), null);

      assertEquals("Hot", model.getRuns().get(1).getMatch());
      ResolvedRun up = resolvedRuns(model).stream()
         .filter(r -> "Up".equals(r.getText())).findFirst().orElseThrow();
      assertEquals("#ff0000", up.getColor());
   }

   @Test
   void thePreviewListsTheChartsColourSeries() throws Exception {
      RichTitlePreviewModel model = preview(RichTitleDrafts.fromPlain("Sales"));
      List<ChartSeriesTable.Entry> entries = plotTable().getEntries();
      assertTrue(entries.size() > 1, "premise: the plot colours by " + FIELD);

      assertEquals(entries.stream().map(e -> e.key().toAttribute()).toList(),
                   keys(model.getSeries()));

      SeriesKey key = SeriesKey.value(FIELD, PRESENT);
      ChartSeriesTable.Entry entry = entries.stream()
         .filter(e -> e.key().equals(key)).findFirst().orElseThrow();
      RichTitleSeriesModel east = model.getSeries().stream()
         .filter(s -> s.getKey().equals(key.toAttribute())).findFirst().orElseThrow();

      assertEquals("f=Region;v=USA+East", east.getKey());
      assertEquals(entry.label(), east.getLabel());
      assertEquals(hex(entry.color()), east.getColor());
      assertEquals(entry.fixed(), east.isFixed());
      assertFalse(east.isMeasure());
      assertEquals(FIELD, east.getField());

      JsonNode json = MAPPER.valueToTree(model);
      JsonNode first = json.path("series").path(0);

      assertNull(east.getAggregate());

      for(String name : new String[] { "key", "label", "color", "fixed", "measure", "field",
                                       "aggregate" })
      {
         assertTrue(first.has(name), name + " in " + first);
      }

      for(String name : new String[] { "colorLegendShown", "legendOffer", "spoken",
                                       "footnoteNote" })
      {
         assertTrue(json.has(name), name);
      }
   }

   @Test
   void thePreviewDrawsSeriesColours() throws Exception {
      assertNull(info().getRichTitle(), "premise: a plain chart records no series colours");
      SeriesKey key = SeriesKey.value(FIELD, PRESENT);
      ObjectNode east = runNode("text", "r2", " East");
      east.put("foreground", "series:" + key.toAttribute());

      RichTitlePreviewModel model = preview(draftWith(east));

      Color expected = plotTable().colorOf(key);
      assertNotNull(expected, "premise: the plot gives the series a colour");
      ResolvedRun run = resolvedRuns(model).stream()
         .filter(r -> "East".equals(r.getText().trim())).findFirst().orElseThrow();
      assertEquals(hex(expected), run.getColor());
      assertSame(SeriesColors.NONE, info().getSeriesColors(), "the stored chart is untouched");
   }

   @Test
   void theLegendOfferNeedsEverySeriesNamedByAVisibleTextRun() throws Exception {
      List<RichTitleSeriesModel> series = preview(RichTitleDrafts.fromPlain("Sales")).getSeries();
      assertTrue(series.size() > 1, "premise: several series");
      RichTitleSeriesModel first = series.get(0);
      List<RichTitleSeriesModel> rest = series.subList(1, series.size());

      RichTitlePreviewModel all = preview(draftWith(namedRuns(series)));

      assertTrue(all.isColorLegendShown(), "premise: the colour legend shows");
      assertTrue(all.isLegendOffer());
      assertFalse(preview(draftWith(namedRuns(rest))).isLegendOffer(), "all but one named");
      assertFalse(preview(RichTitleDrafts.fromPlain("Sales")).isLegendOffer(), "none named");

      List<ObjectNode> dot = namedRuns(rest);
      ObjectNode symbol = runNode("symbol", "d1", "");
      symbol.put("shape", "DOT");
      symbol.put("foreground", "series:" + first.getKey());
      dot.add(symbol);

      assertFalse(preview(draftWith(dot)).isLegendOffer(), "a dot alone names nothing");

      List<ObjectNode> hidden = namedRuns(rest);
      ObjectNode empty = namedRun(first, "h1");
      empty.put("hideWhenEmpty", true);
      empty.put("driver", "=null");
      hidden.add(empty);

      assertFalse(preview(draftWith(hidden)).isLegendOffer(), "a hidden run names nothing");
   }

   @Test
   void theOfferNeedsAShownColourLegend() throws Exception {
      List<RichTitleSeriesModel> series = preview(RichTitleDrafts.fromPlain("Sales")).getSeries();
      RichTitleDraft all = draftWith(namedRuns(series));
      assertTrue(preview(all).isLegendOffer(), "premise: offered while the colour legend shows");

      List<LegendsDescriptor> legends = legendsDescriptors();
      int layout = legends.get(0).getLayout();
      legends.forEach(l -> l.setLayout(LegendsDescriptor.NO_LEGEND));
      RichTitlePreviewModel none = preview(all);

      assertFalse(none.isColorLegendShown(), "no legend at all");
      assertFalse(none.isLegendOffer());

      legends.forEach(l -> l.setLayout(layout));
      assertTrue(preview(all).isColorLegendShown(), "premise: the layout is back");
      VSChartLegendsVisibilityService.hideColorLegends(info(), List.of());
      RichTitlePreviewModel hidden = preview(all);

      assertFalse(hidden.isColorLegendShown());
      assertFalse(hidden.isLegendOffer());
      assertEquals(keys(series), keys(hidden.getSeries()), "the series are still listed");
   }

   @Test
   void onAMultiStyleChartTheOfferCountsOnlyTheShownColourLegends() {
      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      VSChartInfo binding = new VSChartInfo();
      binding.setMultiStyles(true);
      VSChartAggregateRef total = aggregate("Total");
      VSChartAggregateRef paid = aggregate("Paid");
      binding.addYField(total);
      binding.addYField(paid);
      chart.setVSChartInfo(binding);
      assertTrue(binding.isMultiAesthetic(), "premise: each aggregate has its own legends");
      LegendDescriptor totalLegend = total.getColorField().getLegendDescriptor();
      LegendDescriptor paidLegend = paid.getColorField().getLegendDescriptor();
      totalLegend.setVisible(true);
      paidLegend.setVisible(false);
      SeriesKey totalWest = valueOf(total, "West");
      SeriesKey totalEast = valueOf(total, "East");
      SeriesKey paidWest = valueOf(paid, "West");
      SeriesKey paidEast = valueOf(paid, "East");
      List<ChartSeriesTable.Entry> entries = new ArrayList<>();

      for(SeriesKey key : List.of(totalWest, totalEast, paidWest, paidEast)) {
         entries.add(new ChartSeriesTable.Entry(key, key.getValue(), Color.RED, true));
      }

      assertTrue(offerWithoutKey(chart, naming(totalWest, totalEast), null, entries),
                 "every series of the shown legend is named");
      assertFalse(offerWithoutKey(chart, naming(totalWest), null, entries),
                  "a series of the shown legend is not named");
      assertFalse(offerWithoutKey(chart, naming(paidWest, paidEast), null, entries),
                  "only the hidden legend's series are named");

      paidLegend.setVisible(true);

      assertFalse(offerWithoutKey(chart, naming(totalWest, totalEast), null, entries),
                  "both legends shown");
      assertTrue(offerWithoutKey(
         chart, naming(totalWest, totalEast, paidWest, paidEast), null, entries));

      totalLegend.setVisible(false);
      paidLegend.setVisible(false);

      assertFalse(offerWithoutKey(
         chart, naming(totalWest, totalEast, paidWest, paidEast), null, entries), "no legend shown");
   }

   @Test
   void aSeriesWithoutItsOwnColourLegendFollowsTheChartsColourLegend() {
      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      VSChartInfo binding = new VSChartInfo();
      binding.setMultiStyles(true);
      VSChartAggregateRef total = aggregate("Total");
      binding.addYField(total);
      chart.setVSChartInfo(binding);
      total.getColorField().getLegendDescriptor().setVisible(true);
      SeriesKey totalWest = valueOf(total, "West");
      // a measure the binding no longer has
      SeriesKey gone = SeriesKey.value("Sum(Gone)", "GoneRegion", "West");
      List<ChartSeriesTable.Entry> entries = List.of(
         new ChartSeriesTable.Entry(totalWest, "West", Color.RED, true),
         new ChartSeriesTable.Entry(gone, "West", Color.BLUE, true));
      List<LegendDescriptor> chartLegends = colorLegends(chart);
      chartLegends.forEach(l -> l.setVisible(true));

      assertFalse(offerWithoutKey(chart, naming(totalWest), null, entries),
                  "the chart's colour legend shows the unnamed series");
      assertTrue(offerWithoutKey(chart, naming(totalWest, gone), null, entries));

      chartLegends.forEach(l -> l.setVisible(false));

      assertTrue(offerWithoutKey(chart, naming(totalWest), null, entries),
                 "the chart's colour legend is hidden");
   }

   @Test
   void underDateComparisonThePickerStoresDesignNames() {
      ChangeCalc calc = new ChangeCalc();
      calc.setComparisonDateDims(new ArrayList<>());
      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      VSChartInfo binding = new VSChartInfo();
      binding.setMultiStyles(true);
      VSChartAggregateRef sales = aggregate("Sales");
      sales.setColumnValue("Sales");
      sales.setFormula(AggregateFormula.getFormula("Sum"));
      sales.setCalculator(calc);
      binding.addYField(sales);
      chart.setVSChartInfo(binding);
      sales.getColorField().getLegendDescriptor().setVisible(true);
      String runtime = sales.getFullName();
      String design = SeriesNames.keyName(sales);
      assertNotEquals(design, runtime, "premise: date comparison renames the measure");
      String field = sales.getColorField().getFullName();
      CategoricalColorFrame frame = new CategoricalColorFrame(field);
      frame.init(new Object[] { "West", "East" }, new Color[] { Color.RED, Color.ORANGE });
      IntervalElement element = new IntervalElement(field, runtime);
      element.setColorFrame(frame);
      EGraph graph = new EGraph();
      graph.addElement(element);
      ChartSeriesTable table = ChartSeriesTable.of(graph, binding);
      List<ChartSeriesTable.Entry> entries = table.getEntries();

      List<RichTitleSeriesModel> series = RichTitleDialogService.seriesModels(table, entries);

      assertEquals(2, series.size());
      assertEquals(SeriesKey.value(design, field, "West").toAttribute(), series.get(0).getKey());
      assertEquals(design, series.get(0).getAggregate());
      assertEquals(RunColor.fixed(Color.RED).toAttribute(), series.get(0).getColor());
      assertEquals(SeriesKey.value(design, field, "East").toAttribute(), series.get(1).getKey());
      assertTrue(offerWithoutKey(
         chart, naming(SeriesKey.value(design, field, "West"),
                       SeriesKey.value(design, field, "East")), table, entries),
         "words bound to the design names match the entries");
      assertFalse(offerWithoutKey(
         chart, naming(SeriesKey.value(design, field, "West")), table, entries));
   }

   @Test
   void withoutDateComparisonThePickerStoresTheEntryKeys() {
      VSChartAggregateRef total = aggregate("Total");
      SeriesKey value = valueOf(total, "West");
      ChartSeriesTable.Entry entry = new ChartSeriesTable.Entry(value, "West", Color.RED, true);
      VSChartInfo binding = new VSChartInfo();
      binding.setMultiStyles(true);
      binding.addYField(total);
      ChartSeriesTable table = ChartSeriesTable.of(new EGraph(), binding);

      List<RichTitleSeriesModel> series =
         RichTitleDialogService.seriesModels(table, List.of(entry));

      assertEquals(value.toAttribute(), series.get(0).getKey());
      assertEquals(total.getFullName(), series.get(0).getAggregate());
   }

   @Test
   void aMultiStyleValueCarriesItsAggregate() {
      VSChartAggregateRef total = aggregate("Total");
      SeriesKey value = valueOf(total, "West");

      List<RichTitleSeriesModel> series = RichTitleDialogService.seriesModels(null, List.of(
         new ChartSeriesTable.Entry(value, "West", Color.RED, true),
         new ChartSeriesTable.Entry(SeriesKey.measure("Sum(Sales)"), "Sales", Color.BLUE, true),
         new ChartSeriesTable.Entry(SeriesKey.value(FIELD, PRESENT), PRESENT, null, false)));

      assertEquals(total.getFullName(), series.get(0).getAggregate());
      assertEquals(total.getColorField().getFullName(), series.get(0).getField());
      assertNull(series.get(1).getAggregate(), "a measure");
      assertTrue(series.get(1).isMeasure());
      assertNull(series.get(2).getAggregate(), "a value of a chart without multiple styles");
      assertNull(series.get(2).getColor());
   }

   @Test
   void aFailingPlotGivesNoSeriesButThePreviewAnswers() throws Exception {
      assertFalse(preview(RichTitleDrafts.fromPlain("Sales")).getSeries().isEmpty(),
                  "premise: the chart has series");
      RuntimeViewsheet rvs = spy(composer.getRuntimeViewsheet());
      ViewsheetSandbox box = spy(box());
      doThrow(new IllegalStateException("no plot")).when(box)
         .getVGraphPair(eq(CHART), anyBoolean(), any());
      doReturn(Optional.of(box)).when(rvs).getViewsheetSandbox();
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(id(), null)).thenReturn(rvs);
      ObjectNode east = runNode("text", "r2", " East");
      east.put("foreground", "series:" + SeriesKey.value(FIELD, PRESENT).toAttribute());

      RichTitlePreviewModel model = new RichTitleDialogService(engine)
         .preview(id(), CHART, request(draftWith(east)), null);

      verify(box).getVGraphPair(eq(CHART), anyBoolean(), any());
      assertNotNull(model);
      assertTrue(model.getSeries().isEmpty());
      assertFalse(model.isLegendOffer());
      assertEquals("Sales East", model.getSpoken());
      assertTrue(resolvedRuns(model).stream().anyMatch(r -> "East".equals(r.getText().trim())),
                 "the bound word still shows");
   }

   @Test
   void theFootnoteNoteNeedsAShownInfoSymbol() throws Exception {
      for(String tooltip : new String[] { "", "=' '" }) {
         ObjectNode info = runNode("symbol", "r2", "");
         info.put("shape", "INFO");
         info.put("tooltip", tooltip);
         RichTitleDraft draft = draftWith(info);
         draft.setInfoFootnote(true);

         assertFalse(preview(draft).isFootnoteNote(), "tooltip [" + tooltip + "]");
      }
   }

   @Test
   void aSeriesTheLegendHidesIsNotListed() throws Exception {
      VGraphPair pair = box().getVGraphPair(CHART, true, info().getMaxSize());
      SeriesKey key = SeriesKey.value(FIELD, PRESENT);
      // hides one value's item, as date comparison hides a measure's
      drawnFrame(pair.getEGraph()).getLegendSpec().setVisible(PRESENT, false);

      RichTitlePreviewModel model = preview(RichTitleDrafts.fromPlain("Sales"));

      assertSame(pair, box().getVGraphPair(CHART, true, info().getMaxSize()),
                 "premise: the plot is reused");
      List<ChartSeriesTable.Entry> entries = plotTable().getEntries();
      assertTrue(entries.stream().anyMatch(e -> e.key().equals(key)),
                 "premise: the plot still colours it");
      assertFalse(keys(model.getSeries()).contains(key.toAttribute()));
      assertEquals(entries.size() - 1, model.getSeries().size());

      RichTitlePreviewModel named = preview(draftWith(namedRuns(model.getSeries())));

      assertTrue(named.isLegendOffer(), "a series the legend hides needs no name");
   }

   private static ResolvedRichTitle resolvedWith(String more) {
      ResolvedRun run = ResolvedRun.key(new Font("Dialog", Font.PLAIN, 10), Color.BLACK, 0, 0, 60,
                                        14, 10, List.of(), more, 40);
      ResolvedLine line = new ResolvedLine(0, 0, 60, 14, 10, List.of(run));
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 0, 0, 60, 14);
      cell.getLines().add(line);
      return new ResolvedRichTitle(60, new int[] { 60 }, new int[] { 14 }, List.of(cell));
   }

   @Test
   void aKeyThatGaveWayIsNotWhole() {
      assertFalse(RichTitleDialogService.keyWhole(resolvedWith("+2 more")));
   }

   @Test
   void aKeyWithNoMoreIsWhole() {
      assertTrue(RichTitleDialogService.keyWhole(resolvedWith(null)));
   }

   @Test
   void aTitleWithNoKeyRunIsNotWhole() {
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 0, 0, 60, 14);
      ResolvedRichTitle none =
         new ResolvedRichTitle(60, new int[] { 60 }, new int[] { 14 }, List.of(cell));

      assertFalse(RichTitleDialogService.keyWhole(none));
   }

   @Test
   void aNarrowKeyThatGivesWayGetsNoOffer() throws Exception {
      RichTitlePreviewRequest request = request(draftWith(runNode("key", "k1", "")));
      request.setWidth(KEY_NARROW);

      RichTitlePreviewModel model = service.preview(id(), CHART, request, null);

      assertTrue(resolvedRuns(model).stream()
                    .anyMatch(r -> "key".equals(r.getKind()) && r.getMore() != null),
                 "premise: the key gives way to a more text");
      assertFalse(model.isLegendOffer());
   }

   @Test
   void aDroppedKeyCellGetsNoOffer() throws Exception {
      RichTitleDraft draft = draftWith(runNode("key", "k1", ""));
      RichTitleDraft.Cell titleCell = draft.getCells().get(0);
      RichTitleDraft.Cell keyCell = new RichTitleDraft.Cell();
      keyCell.setCol(1);
      keyCell.setHideWhenNarrow(true);
      keyCell.getRuns().add(titleCell.getRuns().remove(1));
      draft.getCells().add(keyCell);
      RichTitleDraft.Column column = new RichTitleDraft.Column();
      column.setWidth(TitleColumn.Width.AUTO.name());
      draft.getColumns().add(column);

      RichTitlePreviewRequest wide = request(draft);
      wide.setWidth(1200);
      RichTitlePreviewModel whole = service.preview(id(), CHART, wide, null);

      assertTrue(resolvedRuns(whole).stream().anyMatch(r -> "key".equals(r.getKind())),
                 "premise: the key shows at a wide width");
      assertTrue(whole.isLegendOffer(), "premise: offered while the key shows");

      RichTitlePreviewRequest narrow = request(draft);
      narrow.setWidth(KEY_DROPPED);
      RichTitlePreviewModel model = service.preview(id(), CHART, narrow, null);

      assertTrue(resolvedRuns(model).stream().noneMatch(r -> "key".equals(r.getKind())),
                 "premise: the narrow layout drops the key");
      assertFalse(model.isLegendOffer());
   }

   @Test
   void aKeyPreviewsTheFreshLegendEntries() throws Exception {
      List<RichTitleSeriesModel> series = preview(RichTitleDrafts.fromPlain("Sales")).getSeries();
      assertTrue(series.size() > 1, "premise: a colour legend with several series");
      RichTitlePreviewModel plain = preview(RichTitleDrafts.fromPlain("Sales"));
      assertFalse(plain.isKeyEmpty());
      assertFalse(plain.isLegendOffer(), "premise: no key and nothing named");

      RichTitlePreviewModel model = preview(draftWith(runNode("key", "k1", "")));

      assertFalse(model.isKeyEmpty());
      assertTrue(model.isLegendOffer(), "a key with the colour legend shown");
      List<ResolvedKeyEntry> drawn = resolvedRuns(model).stream()
         .filter(r -> r.getEntries() != null).findFirst().orElseThrow().getEntries();
      assertEquals(series.size(), drawn.size(), "the key draws every series");
      String spoken = "Sales " + Catalog.getCatalog().getString("Legend") + ": " +
         drawn.get(0).getLabel() + ", " + drawn.get(1).getLabel();
      assertTrue(model.getSpoken().startsWith(spoken), model.getSpoken());
   }

   @Test
   void aKeyPreviewNamesItsLegendsAndTheirSize() throws Exception {
      RichTitlePreviewModel model = preview(draftWith(runNode("key", "k1", "")));

      RichTitleLegendSymbolsModel symbols = model.getLegendSymbols();
      assertNotNull(symbols);
      assertFalse(symbols.getLegends().isEmpty());
      assertTrue(symbols.getLegends().stream().anyMatch(r -> "color".equalsIgnoreCase(r.getType())),
                 symbols.getLegends().toString());
      assertEquals(colorLegends(info()).get(0).getSymbolSize(), symbols.getSymbolSize());
   }

   @Test
   void anEditedSizePreviewsAtOnce() throws Exception {
      RichTitleDraft draft = draftWith(runNode("key", "k1", ""));
      RichTitlePreviewModel base = preview(draft);
      VGraphPair pair = box().getVGraphPair(CHART, true, info().getMaxSize());
      int stored = colorLegends(info()).get(0).getSymbolSize();
      int drawn = drawnFrame(pair.getEGraph()).getLegendSpec().getSymbolSize();
      KeySwatch before = firstEntries(base).get(0).getKeySwatch();

      RichTitlePreviewModel model = service.preview(id(), CHART,
         request(draft, edits(base, 20)), null);

      KeySwatch after = firstEntries(model).get(0).getKeySwatch();
      assertEquals(Math.round(11 * 20 / 12f), after.height(11));
      assertEquals(Math.round(11 * stored / 12f), before.height(11), "premise: the stored size");
      assertEquals(stored, model.getLegendSymbols().getSymbolSize(), "the stored size is named");

      for(LegendDescriptor legend : colorLegends(info())) {
         assertEquals(stored, legend.getSymbolSize());
      }

      assertEquals(drawn, drawnFrame(pair.getEGraph()).getLegendSpec().getSymbolSize());
      assertSame(pair, box().getVGraphPair(CHART, true, info().getMaxSize()));
   }

   @Test
   void anEditedShapePreviewsAtOnce() throws Exception {
      RichTitleDraft draft = draftWith(runNode("key", "k1", ""));
      RichTitlePreviewModel base = preview(draft);
      assertTrue(base.getLegendSymbols().isShapeVisible(), "premise: a modern chart offers Shape");
      assertTrue(base.getLegendSymbols().isDotVisible(), "premise: a colour legend offers Dot");
      VGraphPair pair = box().getVGraphPair(CHART, true, info().getMaxSize());
      boolean drawn = drawnFrame(pair.getEGraph()).getLegendSpec().isSymbolDot();
      KeySwatch before = firstEntries(base).get(0).getKeySwatch();
      RichTitleLegendSymbolEdits dot = edits(base, null);
      dot.setSymbolDot(true);

      RichTitlePreviewModel model = service.preview(id(), CHART, request(draft, dot), null);

      KeySwatch after = firstEntries(model).get(0).getKeySwatch();
      assertTrue(swatchAlpha(before) > 64 && swatchAlpha(after) <= 64, "the corner turns transparent");
      assertFalse(model.getLegendSymbols().isSymbolDot(), "the stored shape is named");

      for(LegendDescriptor legend : colorLegends(info())) {
         assertFalse(legend.isSymbolDot());
      }

      assertEquals(drawn, drawnFrame(pair.getEGraph()).getLegendSpec().isSymbolDot());
      assertSame(pair, box().getVGraphPair(CHART, true, info().getMaxSize()));
   }

   // the alpha of a swatch's top left corner
   private static int swatchAlpha(KeySwatch swatch) {
      java.awt.image.BufferedImage image =
         new java.awt.image.BufferedImage(40, 20, java.awt.image.BufferedImage.TYPE_INT_ARGB);
      java.awt.Graphics2D g = image.createGraphics();
      inetsoft.util.graphics.SVGSupport saved = inetsoft.util.graphics.SVGSupport._CACHE[0];
      inetsoft.util.graphics.SVGSupport._CACHE[0] = mock(inetsoft.util.graphics.SVGSupport.class);

      try {
         swatch.paint(g, 2, 2, 12);
      }
      finally {
         inetsoft.util.graphics.SVGSupport._CACHE[0] = saved;
         g.dispose();
      }

      return image.getRGB(2, 2) >>> 24;
   }

   @Test
   void theOfferJudgesTheKeyAtThePendingSize() throws Exception {
      RichTitleDraft draft = draftWith(runNode("key", "k1", ""));
      RichTitlePreviewModel base = preview(draft);
      RichTitleLegendSymbolEdits large = edits(base, 50);
      int whole = narrowestOffer(draft, null);
      int wholeAtLarge = narrowestOffer(draft, large);
      assertTrue(wholeAtLarge > whole, "premise: the size 50 key needs more room than the stored one");

      RichTitlePreviewRequest plain = request(draft);
      plain.setWidth(whole);
      assertTrue(service.preview(id(), CHART, plain, null).isLegendOffer());

      RichTitlePreviewRequest big = request(draft, large);
      big.setWidth(whole);

      assertFalse(service.preview(id(), CHART, big, null).isLegendOffer());
   }

   @Test
   void aFailingLegendNameStepStillAnswers() throws Exception {
      RichTitleDialogService failing = spy(service);
      doThrow(new IllegalStateException("no legends")).when(failing).legendSources(any());

      RichTitlePreviewModel model = failing.preview(id(), CHART,
         request(draftWith(runNode("key", "k1", ""))), null);

      assertNotNull(model);
      assertNull(model.getLegendSymbols());
      assertFalse(model.getSeries().isEmpty());
   }

   @Test
   void aTitleWithoutAKeyHasNoLegendSymbols() throws Exception {
      RichTitlePreviewModel model = preview(RichTitleDrafts.fromPlain("Sales"));

      assertNull(model.getLegendSymbols());
      assertFalse(MAPPER.writeValueAsString(model).contains("legendSymbols"));
   }

   @Test
   void aFailingPlotGivesNoLegendSymbols() throws Exception {
      RuntimeViewsheet rvs = spy(composer.getRuntimeViewsheet());
      ViewsheetSandbox box = spy(box());
      doThrow(new IllegalStateException("no plot")).when(box)
         .getVGraphPair(eq(CHART), anyBoolean(), any());
      doReturn(Optional.of(box)).when(rvs).getViewsheetSandbox();
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(id(), null)).thenReturn(rvs);

      RichTitlePreviewModel model = new RichTitleDialogService(engine)
         .preview(id(), CHART, request(draftWith(runNode("key", "k1", ""))), null);

      verify(box).getVGraphPair(eq(CHART), anyBoolean(), any());
      assertNotNull(model);
      assertNull(model.getLegendSymbols());
   }

   @Test
   void theTitleHeightDoesNotFollowTheSize() throws Exception {
      RichTitleDraft draft = draftWith(runNode("key", "k1", ""));
      RichTitlePreviewModel base = preview(draft);
      int height = base.getLaneHeight();

      for(int size : new int[] { 6, 12, 50 }) {
         RichTitlePreviewModel model =
            service.preview(id(), CHART, request(draft, edits(base, size)), null);

         assertEquals(height, model.getLaneHeight(), "size " + size);
      }
   }

   // the least chart width at which the key is whole and offered
   private int narrowestOffer(RichTitleDraft draft, RichTitleLegendSymbolEdits edits)
      throws Exception
   {
      int low = 1;
      int high = 4000;
      assertTrue(offered(draft, edits, high), "premise: the key is whole at a wide chart");

      while(low < high) {
         int mid = (low + high) / 2;

         if(offered(draft, edits, mid)) {
            high = mid;
         }
         else {
            low = mid + 1;
         }
      }

      return low;
   }

   private boolean offered(RichTitleDraft draft, RichTitleLegendSymbolEdits edits, int width)
      throws Exception
   {
      RichTitlePreviewRequest request = request(draft, edits);
      request.setWidth(width);
      return service.preview(id(), CHART, request, null).isLegendOffer();
   }
   private static List<ResolvedKeyEntry> firstEntries(RichTitlePreviewModel model) {
      return resolvedRuns(model).stream().filter(r -> r.getEntries() != null).findFirst()
         .orElseThrow().getEntries();
   }

   private static RichTitleLegendSymbolEdits edits(RichTitlePreviewModel model, Integer size) {
      RichTitleLegendSymbolEdits edits = new RichTitleLegendSymbolEdits();
      edits.setLegends(model.getLegendSymbols().getLegends());
      edits.setSymbolSize(size);
      return edits;
   }

   private static RichTitlePreviewRequest request(RichTitleDraft draft,
                                                  RichTitleLegendSymbolEdits edits)
   {
      RichTitlePreviewRequest request = request(draft);
      request.setLegendSymbols(edits);
      return request;
   }

   @Test
   void aKeyWithoutAPlotIsNotCalledEmpty() throws Exception {
      RuntimeViewsheet rvs = spy(composer.getRuntimeViewsheet());
      ViewsheetSandbox box = spy(box());
      doThrow(new IllegalStateException("no plot")).when(box)
         .getVGraphPair(eq(CHART), anyBoolean(), any());
      doReturn(Optional.of(box)).when(rvs).getViewsheetSandbox();
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(id(), null)).thenReturn(rvs);
      RichTitleDialogService dialog = new RichTitleDialogService(engine);

      RichTitlePreviewModel model =
         dialog.preview(id(), CHART, request(draftWith(runNode("key", "k1", ""))), null);

      verify(box).getVGraphPair(eq(CHART), anyBoolean(), any());
      assertFalse(model.isKeyEmpty(), "a failed plot");
      assertEquals("Sales", model.getSpoken());

      VGraphPair cancelled = mock(VGraphPair.class);
      when(cancelled.isCancelled()).thenReturn(true);
      when(cancelled.getEGraph()).thenReturn(new EGraph());
      doReturn(cancelled).when(box).getVGraphPair(eq(CHART), anyBoolean(), any());

      model = dialog.preview(id(), CHART, request(draftWith(runNode("key", "k1", ""))), null);

      assertFalse(model.isKeyEmpty(), "a cancelled plot");
   }

   @Test
   void aPlotWithoutAColourLegendHasAnEmptyKey() throws Exception {
      RuntimeViewsheet rvs = spy(composer.getRuntimeViewsheet());
      ViewsheetSandbox box = spy(box());
      VGraphPair pair = mock(VGraphPair.class);
      when(pair.getEGraph()).thenReturn(new EGraph());
      doReturn(pair).when(box).getVGraphPair(eq(CHART), anyBoolean(), any());
      doReturn(Optional.of(box)).when(rvs).getViewsheetSandbox();
      ViewsheetService engine = mock(ViewsheetService.class);
      when(engine.getViewsheet(id(), null)).thenReturn(rvs);

      RichTitlePreviewModel model = new RichTitleDialogService(engine)
         .preview(id(), CHART, request(draftWith(runNode("key", "k1", ""))), null);

      verify(box).getVGraphPair(eq(CHART), anyBoolean(), any());
      assertTrue(model.isKeyEmpty());
      assertTrue(model.isColorLegendShown(), "premise: the descriptor shows a colour legend");
      assertFalse(model.isLegendOffer(), "a key with no entries names no colour");
   }

   @Test
   void thePreviewCarriesTheGeneratedSentenceEvenWithAltText() throws Exception {
      RichTitleDraft draft = draftWith(runNode("text", "r2", " up"));

      assertEquals("Sales up", preview(draft).getSpoken());

      draft.setAltText("Custom words");
      RichTitlePreviewModel model = preview(draft);

      assertEquals("Sales up", model.getSpoken());
   }

   @Test
   void theFootnoteNoteShowsOnlyWithTheOptionAndAnInfoSymbol() throws Exception {
      ObjectNode info = runNode("symbol", "r2", "");
      info.put("shape", "INFO");
      info.put("tooltip", "Revenue this month.");
      RichTitleDraft draft = draftWith(info);
      draft.setInfoFootnote(true);

      assertTrue(preview(draft).isFootnoteNote());

      draft.setInfoFootnote(false);

      assertFalse(preview(draft).isFootnoteNote(), "the option is off");

      RichTitleDraft plain = RichTitleDrafts.fromPlain("Sales");
      plain.setInfoFootnote(true);

      assertFalse(preview(plain).isFootnoteNote(), "no info symbol");
   }

   @Test
   void previewTranslatesItsTitleLineAndSentence() throws Exception {
      String key = Catalog.class.getName() + ".catalogGetter";
      Object previous = ConfigurationContext.getContext().get(key);
      Catalog.CatalogGetter before = Catalog.getCatalogGetter();
      Catalog.setCatalogGetter((user, type) -> Catalog.REPORT.equals(type) ?
         Catalog.getResCatalog(TEST_BUNDLE, Locale.ENGLISH) : before.getCatalog(user, type));

      try {
         ViewsheetInfo ids = composer.getRuntimeViewsheet().getViewsheet().getViewsheetInfo();
         ids.setLocalID(CHART + "^_^Title", "rtTitle");
         ids.setLocalID(CHART + "^_^Run.r2", "rtRun");
         RichTitleDraft draft = draftWith(runNode("text", "r2", " vs Q2"));

         RichTitlePreviewModel model = preview(draft);

         String drawn = resolvedRuns(model).stream().map(r -> r.getText() == null ? "" : r.getText())
            .reduce("", String::concat);
         assertTrue(drawn.contains("Umsatz"), drawn);
         assertTrue(drawn.contains("gg\u00fc. Q2"), drawn);
         assertFalse(drawn.contains("Revenue") || drawn.contains("Sales"), drawn);
         assertTrue(model.getFlatText().contains("Umsatz"), model.getFlatText());
         assertTrue(model.getFlatText().contains("gg\u00fc. Q2"), model.getFlatText());
         assertTrue(model.getSpoken().contains("Umsatz"), model.getSpoken());
         assertTrue(model.getSpoken().contains("gg\u00fc. Q2"), model.getSpoken());
         assertEquals("Sales vs Q2", model.getPlainValue());
      }
      finally {
         if(previous == null) {
            ConfigurationContext.getContext().remove(key);
         }
         else {
            ConfigurationContext.getContext().put(key, previous);
         }
      }
   }

   @Test
   void aTwoLineLegendNamesTheNeededHeight() throws Exception {
      RichTitlePreviewModel two = tallPreview(true, 1200);
      RichTitlePreviewModel one = tallPreview(false, 1200);
      assertTrue(two.isTooTall());
      assertEquals(two.getTitle().getContentHeight() + inset(), two.getNeedHeight());
      assertTrue(two.getNeedHeight() > one.getTitle().getContentHeight() + inset(),
                 "a second legend line is taller");
      assertTrue(two.getNeedHeight() > 0);
   }

   @Test
   void aOneLineLegendKeepsTheOldNote() throws Exception {
      RichTitlePreviewModel model = tallPreview(false, 1200);

      assertTrue(model.isTooTall());
      assertEquals(0, model.getNeedHeight());
   }

   @Test
   void keyTwoLinesReadsTheResolvedRuns() throws Exception {
      assertTrue(RichTitleDialogService.keyTwoLines(resolvedKey(2, null, 0)));
      assertFalse(RichTitleDialogService.keyTwoLines(resolvedKey(1, null, 0)));
      assertFalse(RichTitleDialogService.keyTwoLines(
         new ResolvedRichTitle(60, new int[] { 60 }, new int[] { 14 },
                               List.of(new ResolvedCell(0, 0, 1, 1, 0, 0, 60, 14)))));

      RichTitleDraft draft = draftWith(runNode("key", "k1", ""));
      RichTitleDraft.Cell keyCell = new RichTitleDraft.Cell();
      keyCell.setCol(1);
      keyCell.setWrap(true);
      keyCell.setHideWhenNarrow(true);
      keyCell.getRuns().add(draft.getCells().get(0).getRuns().remove(1));
      draft.getCells().add(keyCell);
      RichTitleDraft.Column column = new RichTitleDraft.Column();
      column.setWidth(TitleColumn.Width.AUTO.name());
      draft.getColumns().add(column);

      RichTitlePreviewRequest wide = request(draft);
      wide.setWidth(1200);
      assertTrue(RichTitleDialogService.keyTwoLines(
         service.preview(id(), CHART, wide, null).getTitle()), "premise: shown when wide");

      RichTitlePreviewRequest narrow = request(draft);
      narrow.setWidth(KEY_DROPPED);
      assertFalse(RichTitleDialogService.keyTwoLines(
         service.preview(id(), CHART, narrow, null).getTitle()));
   }

   @Test
   void keyWholeOnTwoLines() {
      assertTrue(RichTitleDialogService.keyWhole(resolvedKey(2, null, 0)));
      assertFalse(RichTitleDialogService.keyWhole(resolvedKey(2, "+2 more", 16)));
   }

   @Test
   void keyCutFollowsTheShownLines() {
      ResolvedRichTitle both = legendRows(2, 150, "Alpha", "Beta", "Gamma", "Delta");
      assertEquals(20, both.getCells().get(1).getY(), "premise: a text row, a gap, the legend");
      assertTrue(RichTitleDialogService.keyTwoLines(both));
      assertTrue(RichTitleDialogService.keyCut(both, 51));
      assertFalse(RichTitleDialogService.keyCut(both, 52));

      ResolvedRichTitle blank = legendRows(2, 400, "Alpha", "Beta");
      assertTrue(RichTitleDialogService.keyTwoLines(blank));
      assertFalse(RichTitleDialogService.keyCut(blank, 36));
      assertTrue(RichTitleDialogService.keyCut(blank, 35));

      ResolvedRichTitle one = legendRows(1, 400, "Alpha", "Beta");
      assertFalse(RichTitleDialogService.keyTwoLines(one));
      assertTrue(RichTitleDialogService.keyCut(one, 35));
      assertFalse(RichTitleDialogService.keyCut(one, 36));
   }

   @Test
   void keyCutFollowsASettledLine() {
      // the legend's room is 20 to 52
      ResolvedRichTitle center = legendRows(2, 400, TitleCell.VAlign.CENTER, "Alpha", "Beta");
      assertTrue(RichTitleDialogService.keyCut(center, 43));
      assertFalse(RichTitleDialogService.keyCut(center, 44));

      ResolvedRichTitle bottom = legendRows(2, 400, TitleCell.VAlign.END, "Alpha", "Beta");
      assertTrue(RichTitleDialogService.keyCut(bottom, 51));
      assertFalse(RichTitleDialogService.keyCut(bottom, 52));

      ResolvedRichTitle both = legendRows(2, 150, TitleCell.VAlign.CENTER, "Alpha", "Beta",
                                          "Gamma", "Delta");
      assertTrue(RichTitleDialogService.keyCut(both, 51));
      assertFalse(RichTitleDialogService.keyCut(both, 52));
   }

   @Test
   void aBottomLineInTheCutPartMakesNoOffer() throws Exception {
      for(boolean bottom : new boolean[] { false, true }) {
         RichTitleDraft draft = legendRowDraft(true);
         draft.getCells().get(1).setVAlign(bottom ? "END" : null);
         RichTitlePreviewRequest request = request(draft);
         request.setWidth(1200);
         request.setOpenedPlain(false);
         RichTitlePreviewModel open = service.preview(id(), CHART, request, null);
         assertTrue(open.isLegendOffer(), "premise: offered without a set height");

         // cuts the last pixels of the room for two lines
         request.setUserTitleHeight(true);
         request.setTitleHeight(open.getTitle().getContentHeight() + inset() - 3);
         RichTitlePreviewModel set = service.preview(id(), CHART, request, null);

         assertTrue(set.isTooTall());
         assertEquals(!bottom, set.isLegendOffer(), "bottom " + bottom);
      }
   }

   @Test
   void aCutLegendMakesNoOffer() throws Exception {
      RichTitleDraft draft = legendRowDraft(true);
      RichTitlePreviewRequest request = request(draft);
      request.setWidth(1200);
      request.setOpenedPlain(false);

      RichTitlePreviewModel open = service.preview(id(), CHART, request, null);

      assertTrue(open.isColorLegendShown(), "premise: the colour legend shows");
      assertTrue(open.isLegendOffer());

      request.setUserTitleHeight(true);
      request.setTitleHeight(10);
      RichTitlePreviewModel set = service.preview(id(), CHART, request, null);

      assertTrue(set.isTooTall(), "premise: the height is set");
      assertFalse(set.isLegendOffer());
   }

   @Test
   void aSetHeightThatCutsNothingKeepsTheOffer() throws Exception {
      RichTitleDraft draft = legendRowDraft(true);
      RichTitlePreviewRequest request = request(draft);
      request.setWidth(1200);
      request.setOpenedPlain(false);

      RichTitlePreviewModel open = service.preview(id(), CHART, request, null);

      assertTrue(open.isColorLegendShown(), "premise: the colour legend shows");
      assertTrue(open.isLegendOffer());
      assertTrue(RichTitleDialogService.keyTwoLines(open.getTitle()), "premise: two lines");

      // exactly the height the content needs
      int need = open.getTitle().getContentHeight() + inset();
      request.setUserTitleHeight(true);
      request.setTitleHeight(need);
      RichTitlePreviewModel set = service.preview(id(), CHART, request, null);

      assertEquals(need, set.getSetHeight(), "premise: the height is set");
      assertFalse(set.isTooTall());
      assertTrue(set.isLegendOffer());
   }

   // the preview of a legend row under a text, in a height of 10
   private RichTitlePreviewModel tallPreview(boolean wrap, int width) throws Exception {
      RichTitlePreviewRequest request = request(legendRowDraft(wrap));
      request.setWidth(width);
      request.setOpenedPlain(false);
      request.setUserTitleHeight(true);
      request.setTitleHeight(10);
      return service.preview(id(), CHART, request, null);
   }

   private int inset() {
      return info().getRichTitleInsets().top + info().getRichTitleInsets().bottom;
   }

   // the plain title with its key moved to a row of its own
   private static RichTitleDraft legendRowDraft(boolean wrap) throws IOException {
      RichTitleDraft draft = draftWith(runNode("key", "k1", ""));
      RichTitleDraft.Cell keyCell = new RichTitleDraft.Cell();
      keyCell.setRow(1);
      keyCell.setWrap(wrap);
      keyCell.getRuns().add(draft.getCells().get(0).getRuns().remove(1));
      draft.getCells().add(keyCell);
      RichTitleDraft.Row row = new RichTitleDraft.Row();
      row.setHeight(0);
      draft.getRows().add(row);
      return draft;
   }

   // a title of one key run of the given line count
   private static ResolvedRichTitle resolvedKey(int lines, String more, int moreTop) {
      ResolvedRun run = ResolvedRun.key(new Font("Dialog", Font.PLAIN, 10), Color.BLACK, 0, 0, 60,
                                        14 * lines, 10, List.of(), more, 40,
                                        more == null ? 0 : moreTop, lines);
      ResolvedLine line = new ResolvedLine(0, 0, 60, 14 * lines, 10, List.of(run));
      ResolvedCell cell = new ResolvedCell(0, 0, 1, 1, 0, 0, 60, 14 * lines);
      cell.getLines().add(line);
      return new ResolvedRichTitle(60, new int[] { 60 }, new int[] { 14 * lines }, List.of(cell));
   }

   // a text row over a legend row of up to maxLines lines, laid out with the fake measurer
   private static ResolvedRichTitle legendRows(int maxLines, int width, String... labels) {
      return legendRows(maxLines, width, null, labels);
   }

   private static ResolvedRichTitle legendRows(int maxLines, int width, TitleCell.VAlign vAlign,
                                               String... labels)
   {
      Font font = new Font("Dialog", Font.PLAIN, 12);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell text = new TitleCell(0, 0);
      text.getRuns().add(new TextRun("t", "Sales"));
      TitleCell legend = new TitleCell(1, 0);
      legend.setMaxLines(maxLines);
      legend.setVAlign(vAlign);
      legend.getRuns().add(new KeyRun("k"));
      title.getCells().add(text);
      title.getCells().add(legend);
      List<KeyEntry> entries = new ArrayList<>();

      for(String label : labels) {
         entries.add(new KeyEntry(label, square()));
      }

      KeyEntries keys = new KeyEntries() {
         @Override
         public List<KeyEntry> entries() {
            return entries;
         }

         @Override
         public int total() {
            return entries.size();
         }

         @Override
         public int entryGap() {
            return 12;
         }
      };
      Map<String, RunContent> content = new HashMap<>();
      content.put("t", new RunContent("Sales", font, Color.BLACK));
      content.put("k", RunContent.key(font, Color.BLACK, keys, "+{0} more"));
      return RichTitleLayout.layout(title, content, width, new FakeTextMeasurer());
   }

   private static KeySwatch square() {
      return new KeySwatch() {
         @Override
         public int width(int height) {
            return height;
         }

         @Override
         public void paint(java.awt.Graphics2D g, int x, int y, int height) {
         }

         @Override
         public String svg(int height) {
            return "<svg/>";
         }
      };
   }

   // an aggregate with its own colour field
   private static VSChartAggregateRef aggregate(String name) {
      VSChartAggregateRef ref = new VSChartAggregateRef();
      ref.setDataRef(new BaseField(name));
      VSDimensionRef dimension = new VSDimensionRef();
      dimension.setDataRef(new BaseField(name + "Region"));
      VSAestheticRef color = new VSAestheticRef();
      color.setDataRef(dimension);
      ref.setColorField(color);
      return ref;
   }

   // a value of the aggregate's colour field, as the series table keys it
   private static SeriesKey valueOf(VSChartAggregateRef aggregate, String value) {
      return SeriesKey.value(aggregate.getFullName(), aggregate.getColorField().getFullName(),
                             value);
   }

   // a title with a shown text run bound to each series
   private static RichTitle naming(SeriesKey... keys) {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);

      for(int i = 0; i < keys.length; i++) {
         TextRun run = new TextRun("r" + (i + 1), keys[i].getValue());
         run.setForeground(RunColor.series(keys[i]));
         cell.getRuns().add(run);
      }

      title.getCells().add(cell);
      return title;
   }

   // the offer for a title without a key
   private static boolean offerWithoutKey(ChartVSAssemblyInfo chart, RichTitle rich,
                                          ChartSeriesTable table,
                                          List<ChartSeriesTable.Entry> entries)
   {
      return RichTitleDialogService.isLegendOffer(chart, rich, table, entries, KeyEntries.NONE, true,
                                                  List.of());
   }

   private RichTitlePreviewModel preview(RichTitleDraft draft) throws Exception {
      return service.preview(id(), CHART, request(draft), null);
   }

   // the table of the chart's built plot
   private ChartSeriesTable plotTable() throws Exception {
      return ChartSeriesTable.of(box().getVGraphPair(CHART, true, info().getMaxSize()).getEGraph(),
                                 info().getVSChartInfo());
   }

   // the chart's own colour legend, design and runtime
   private static List<LegendDescriptor> colorLegends(ChartVSAssemblyInfo chart) {
      List<LegendDescriptor> legends = new ArrayList<>();

      for(ChartDescriptor desc : new ChartDescriptor[] { chart.getChartDescriptor(),
                                                         chart.getRTChartDescriptor() })
      {
         if(desc != null && desc.getLegendsDescriptor() != null) {
            legends.add(desc.getLegendsDescriptor().getColorLegendDescriptor());
         }
      }

      assertFalse(legends.isEmpty(), "premise: the chart has a colour legend");
      return legends;
   }

   // the design and runtime legends of the chart
   private List<LegendsDescriptor> legendsDescriptors() {
      List<LegendsDescriptor> legends = new ArrayList<>();

      for(ChartDescriptor desc : new ChartDescriptor[] { info().getChartDescriptor(),
                                                         info().getRTChartDescriptor() })
      {
         if(desc != null && desc.getLegendsDescriptor() != null) {
            legends.add(desc.getLegendsDescriptor());
         }
      }

      assertFalse(legends.isEmpty(), "premise: the chart has legends");
      return legends;
   }

   // a text run naming each series
   private static List<ObjectNode> namedRuns(List<RichTitleSeriesModel> series) {
      List<ObjectNode> runs = new ArrayList<>();

      for(int i = 0; i < series.size(); i++) {
         runs.add(namedRun(series.get(i), "n" + i));
      }

      return runs;
   }

   private static ObjectNode namedRun(RichTitleSeriesModel series, String id) {
      ObjectNode run = runNode("text", id, " " + series.getLabel());
      run.put("foreground", "series:" + series.getKey());
      return run;
   }

   private static List<String> keys(List<RichTitleSeriesModel> series) {
      return series.stream().map(RichTitleSeriesModel::getKey).toList();
   }

   private static String hex(Color color) {
      return String.format("#%06x", color.getRGB() & 0xFFFFFF);
   }

   // the colour field's frame on the graph's first element
   private static CategoricalColorFrame drawnFrame(EGraph graph) {
      VisualFrame frame = graph.getElement(0).getColorFrame();

      while(frame instanceof CompositeColorFrame) {
         CompositeColorFrame composite = (CompositeColorFrame) frame;
         frame = composite.getFrame(composite.getFrameCount() - 1);
      }

      assertTrue(frame instanceof CategoricalColorFrame, "premise: a categorical frame drawn");
      assertEquals(FIELD, frame.getField(), "premise: the colour field's frame");
      return (CategoricalColorFrame) frame;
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

   // the rules the browser sends for a higher-is-better badge
   private static ArrayNode seededPair() throws IOException {
      try(InputStream in =
             RichTitleDialogServiceTest.class.getResourceAsStream("seeded-pair.json"))
      {
         return (ArrayNode) MAPPER.readTree(in);
      }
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

   private String previewBackground() throws Exception {
      return service.preview(id(), CHART, request(RichTitleDrafts.fromPlain("Sales")), null)
         .getBackground();
   }

   private static RichTitlePreviewRequest request(RichTitleDraft draft) {
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(draft);
      return request;
   }

   // a query result that reached a row limit hint
   private static XTable hinted(int hint, int rows) {
      XNodeTableLens table = mock(XNodeTableLens.class);
      HashMap<Object, Object> map = new HashMap<>();
      map.put(Util.HINT_MAX_ROW_KEY, hint);
      when(table.getMaxRowHintMap()).thenReturn(map);
      when(table.getHeaderRowCount()).thenReturn(1);
      when(table.getRowCount()).thenReturn(rows + 1);
      return table;
   }

   private static int tableRows(ViewsheetSandbox box) {
      Object table = box.getWorksheet().getAssembly(TABLE);

      while(table instanceof MirrorTableAssembly) {
         table = ((MirrorTableAssembly) table).getTableAssembly();
      }

      XTable data = ((EmbeddedTableAssembly) table).getEmbeddedData();
      data.moreRows(XTable.EOT);
      return data.getRowCount() - data.getHeaderRowCount();
   }

   private String id() {
      return composer.getRuntimeId();
   }

   private ViewsheetSandbox box() {
      return composer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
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
      // the dialog is a composer dialog, and only the composer samples its data
      event.setViewer(false);
      return event;
   }

   @Autowired
   private ViewsheetService viewsheetService;
   private RichTitleDialogService service;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String FIELD = "Region";
   private static final String PRESENT = "USA East";
   private static final String TABLE = "RegionalProductSales";
   private static final String TEST_BUNDLE =
      "inetsoft/uql/viewsheet/internal/richtitle/RichTitleTestBundle";
   private static final int SAMPLE = 100;
   private static final int KEY_NARROW = 120;
   private static final int KEY_DROPPED = 90;
   private static final ObjectMapper MAPPER = new ObjectMapper();
}
