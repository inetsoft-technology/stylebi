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
package inetsoft.web.vswizard.handler;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import inetsoft.web.binding.controller.ChangeChartRefService;
import inetsoft.web.binding.event.ChangeChartRefEvent;
import inetsoft.web.binding.handler.*;
import inetsoft.web.binding.model.ChartBindingModel;
import inetsoft.web.binding.service.VSBindingService;
import inetsoft.web.graph.handler.ChartRegionHandler;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.vswizard.controller.VSCloseObjectWizardService;
import inetsoft.web.vswizard.controller.VSWizardObjectService;
import inetsoft.web.vswizard.event.CloseObjectWizardEvent;
import inetsoft.web.vswizard.event.UpdateWizardObjectEvent;
import inetsoft.web.vswizard.model.*;
import inetsoft.web.vswizard.model.recommender.*;
import inetsoft.web.vswizard.recommender.WizardRecommenderUtil;
import inetsoft.web.vswizard.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Point;
import java.io.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A chart edited in the wizard keeps its rich title: in the preview, after Done and through the
 * full editor.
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
class WizardRichTitleTest {
   @BeforeEach
   void setUp() throws Exception {
      temporaryInfoService = new VSWizardTemporaryInfoService(viewsheetService);
      SyncChartHandler chartHandler = new SyncChartHandler(new ChartRegionHandler());
      SyncInfoHandler syncHandler = new SyncInfoHandler(
         chartHandler, new SyncTableHandler(), new SyncCrosstabHandler());
      handler = new VSWizardBindingHandler(
         null, null, mock(VSBindingService.class), new ChartRegionHandler(), syncHandler,
         viewsheetService, mock(VSChartDataHandler.class), mock(CoreLifecycleService.class), null,
         null, null, temporaryInfoService, null, null);
      WizardViewsheetService wizardService = mock(WizardViewsheetService.class);
      VSWizardObjectHandler objectHandler = new VSWizardObjectHandler(
         syncHandler, viewsheetService, mock(CoreLifecycleService.class), handler, wizardService,
         temporaryInfoService);
      objectService = new VSWizardObjectService(
         null, viewsheetService, mock(WizardVSObjectService.class), objectHandler,
         mock(CoreLifecycleService.class), null, handler, wizardService, temporaryInfoService,
         null, null);
      closeService = new VSCloseObjectWizardService(
         chartHandler, viewsheetService, objectHandler,
         mock(WizardVSObjectService.class), handler, wizardService, objectModelService,
         temporaryInfoService);

      // a new chart takes the sheet's mark
      rvs().getViewsheet().getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleValue("Plain");
      info.setTitleVisibleValue(true);
      measure = measure(info).getFullName();
      assertTrue(measure.startsWith("Sum("), "premise: " + measure);
      changed = "Max" + measure.substring(3);
      info.setRichTitle(title());
   }

   @Test
   void aChangedChartKeepsTheTitleInThePreviewAndAfterDone() throws Exception {
      RichTitle stored = info().getRichTitle();
      RichTitle before = stored.clone();
      RichTitle expected = moved(before);
      open();

      change(MAX);

      assertEquals(expected, preview().getRichTitle());
      assertTrue(preview().isRichTitleActive());

      close(true);

      assertNotSame(stored, info().getRichTitle());
      assertEquals(changed, measure(info()).getFullName(), "premise: the new binding is saved");
      assertEquals(expected, info().getRichTitle());
      assertEquals("Plain", info().getTitleValue());
      assertEquals(before, stored, "the original's title is left alone");
      assertTrue(xml().contains("<richTitle"), "the saved title");
   }

   @Test
   void theSeriesColoursAndTheComparedMeasureFollowTheNewMeasure() throws Exception {
      open();
      change(MAX);
      close(true);

      RichTitle title = info().getRichTitle();
      assertEquals(SeriesKey.measure(changed), title.getRun("r2").getSeries());
      assertEquals(SeriesKey.value(changed, FIELD, "USA East"), title.getRun("r3").getSeries());
      assertEquals(DateComparisonExpressions.changeValue(changed), text(title, "r4"));
      // the chart's own name, not the wizard's temporary one
      assertEquals("=" + CHART + ".dateComparison.change('" + changed + "')", text(title, "r5"));
   }

   @Test
   void aSecondChangeStillMatchesTheOriginal() throws Exception {
      open();
      // the measure goes, then comes back with another formula
      change(cinfo -> cinfo.removeYFields());
      assertEquals(SeriesKey.measure(measure), preview().getRichTitle().getRun("r2").getSeries());
      change(MAX);
      close(true);

      assertEquals(SeriesKey.measure(changed), info().getRichTitle().getRun("r2").getSeries());
   }

   @Test
   void theKeptChartSharesNothingWithTheOriginal() throws Exception {
      RichTitle stored = info().getRichTitle();
      open();
      change(MAX);
      RichTitle copy = preview().getRichTitle();
      RichTitle before = stored.clone();

      ((TextRun) copy.getRun("title")).setValue("Edited");
      copy.getRun("r3").getHighlightGroup().getRules().get(0).setName("Edited");
      copy.getColumns().clear();
      copy.getRows().clear();
      copy.getCells().clear();

      assertEquals(before, stored);
      assertEquals("Hot", stored.getRun("r3").getHighlightGroup().getRules().get(0).getName());
   }

   @Test
   void theLegendAndTheRulesStay() throws Exception {
      open();
      change(MAX);
      close(true);

      RichTitle title = info().getRichTitle();
      assertEquals(3, title.getRows().size());
      assertTrue(title.hasKey());
      assertTrue(title.hasRules());
      assertEquals("Hot", title.getRun("r3").getHighlightGroup().getRules().get(0).getName());
   }

   @Test
   void aChangeOfChartTypeKeepsTheTitle() throws Exception {
      RichTitle before = info().getRichTitle().clone();
      open();
      int type = info().getVSChartInfo().getChartType() == GraphTypes.CHART_LINE ?
         GraphTypes.CHART_BAR : GraphTypes.CHART_LINE;

      change(cinfo -> cinfo.setChartType(type));
      assertEquals(before, preview().getRichTitle());
      close(true);

      assertEquals(type, info().getVSChartInfo().getChartType(), "premise: the new type");
      assertEquals(before, info().getRichTitle());
   }

   @Test
   void theHeightTheAuthorSetStays() throws Exception {
      info().setTitleHeightValue(77);
      info().setUserTitleHeight(true);
      open();
      change(MAX);
      assertEquals(77, preview().getTitleHeightValue());
      close(true);

      assertEquals(77, info().getTitleHeightValue());
      assertTrue(info().isUserTitleHeight());
   }

   @Test
   void aHeightThatFollowsTheContentIsNotFixed() throws Exception {
      assertFalse(info().isUserTitleHeight(), "premise");
      open();
      change(MAX);
      close(true);

      assertFalse(info().isUserTitleHeight());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theVisibilityStays(boolean visible) throws Exception {
      info().setTitleVisibleValue(visible);
      // a script's value isn't the author's
      info().setTitleVisible(!visible);
      open();
      change(MAX);
      assertEquals(visible, preview().getTitleVisibleValue());
      close(true);

      assertEquals(visible, info().getTitleVisibleValue());
      assertNotNull(info().getRichTitle());
   }

   @Test
   void theTranslationsStillReachTheTitle() throws Exception {
      ViewsheetInfo ids = rvs().getViewsheet().getViewsheetInfo();
      ids.setLocalID(CHART + "^_^Title", "wizTitle");
      ids.setLocalID(CHART + "^_^Run.r2", "wizRun");
      open();
      change(MAX);
      close(true);

      assertEquals("wizTitle", VSUtil.getLocalMap(rvs().getViewsheet(), CHART).get("Title"));
      assertEquals("wizRun", VSUtil.getLocalMap(rvs().getViewsheet(), CHART).get("Run.r2"));
      assertNotNull(info().getRichTitle().getRun("title"));
      assertNotNull(info().getRichTitle().getRun("r2"));
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void anEditInTheFullEditorAfterTheWizardIsFollowed(boolean changedInWizard) throws Exception {
      ((TextRun) info().getRichTitle().getRun("title"))
         .setValue(ChartAutoTitle.titleFor(info().getVSChartInfo()));
      open();

      if(changedInWizard) {
         change(MAX);
      }

      editInFullEditor(cinfo -> measure(cinfo).setFormulaValue("Min"));
      finishFullEditor();

      String min = "Min" + measure.substring(3);
      assertEquals(min, measure(info()).getFullName(), "premise: the editor's binding is saved");
      assertEquals(CHART, info().getName());
      assertFalse(info().isWizardTemporary());
      assertNull(WizardRecommenderUtil.getTempAssembly(rvs().getViewsheet()));
      RichTitle title = info().getRichTitle();
      assertEquals(ChartAutoTitle.titleFor(info().getVSChartInfo()), text(title, "title"));
      assertTrue(text(title, "title").contains(min), text(title, "title"));
      assertEquals(SeriesKey.measure(min), title.getRun("r2").getSeries());
      assertEquals(SeriesKey.value(min, FIELD, "USA East"), title.getRun("r3").getSeries());
      assertEquals(DateComparisonExpressions.changeValue(min), text(title, "r4"));
      assertEquals("=" + CHART + ".dateComparison.change('" + min + "')", text(title, "r5"));
      assertEquals("Plain", info().getTitleValue());
   }

   @Test
   void aVisibilityExpressionStays() throws Exception {
      String xml = xml().replace("titleVisibleValue=\"true\"", "titleVisibleValue=\"$(shown)\"");
      info().parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      assertTrue(xml().contains("titleVisibleValue=\"$(shown)\""), "premise");
      open();
      change(MAX);
      close(true);

      assertTrue(xml().contains("titleVisibleValue=\"$(shown)\""), xml());
   }

   @Test
   void doneWorksOutTheValuesAndTheRules() throws Exception {
      TextRun run = new TextRun("r7", "=200 * 2");
      run.setHighlightGroup((RunHighlightGroup)
         info().getRichTitle().getRun("r3").getHighlightGroup().clone());
      info().getRichTitle().getCells().get(0).getRuns().add(run);
      open();
      change(MAX);
      close(true);

      assertNull(run.getMatchName(), "premise: the original was not worked out");
      TextRun kept = (TextRun) info().getRichTitle().getRun("r7");
      assertEquals(400.0, ((Number) kept.getValue().getRuntimeValue(true)).doubleValue());
      assertEquals("Hot", kept.getMatchName());
   }

   @Test
   void aSyncWithoutAWizardCopiesTheTitle() {
      ChartVSAssembly target = new ChartVSAssembly(rvs().getViewsheet(), "Rebuilt");
      target.initDefaultFormat();
      VSChartInfo cinfo = info().getVSChartInfo().clone();
      MAX.apply(cinfo);
      target.setVSChartInfo(cinfo);

      new SyncInfoHandler(new SyncChartHandler(new ChartRegionHandler()), new SyncTableHandler(),
                          new SyncCrosstabHandler()).syncConfigs(null, chart(), target);

      assertEquals(moved(info().getRichTitle()), target.getChartInfo().getRichTitle());
   }

   @Test
   void cancelLeavesTheTitle() throws Exception {
      RichTitle stored = info().getRichTitle();
      RichTitle before = stored.clone();
      open();
      change(MAX);
      close(false);

      assertSame(stored, info().getRichTitle());
      assertEquals(before, stored);
      assertEquals(measure, measure(info()).getFullName());
   }

   @Test
   void doneWithoutAChangeLeavesTheTitle() throws Exception {
      RichTitle before = info().getRichTitle().clone();
      open();
      close(true);

      assertEquals(before, info().getRichTitle());
   }

   @Test
   void aRunThatReadsTheAutoTitleFollowsTheBinding() throws Exception {
      String auto = ChartAutoTitle.titleFor(info().getVSChartInfo());
      ((TextRun) info().getRichTitle().getRun("title")).setValue(auto);
      open();
      change(MAX);
      close(true);

      String followed = ChartAutoTitle.titleFor(info().getVSChartInfo());
      assertNotEquals(auto, followed, "premise: the binding names the title");
      assertEquals(followed, text(info().getRichTitle(), "title"));
      assertEquals("Plain", info().getTitleValue());
   }

   @Test
   void aChartWithoutARichTitleIsAsBefore() throws Exception {
      String auto = ChartAutoTitle.titleFor(info().getVSChartInfo());
      info().setRichTitle(null);
      info().setTitleValue(auto);
      info().setTitleHeightValue(77);
      info().setUserTitleHeight(true);
      info().setTitleVisibleValue(true);
      info().setTitleVisible(false);
      open();
      change(MAX);
      close(true);

      assertNull(info().getRichTitle());
      assertEquals(auto, info().getTitleValue());
      assertFalse(info().getTitleVisibleValue());
      assertFalse(info().isUserTitleHeight());
      assertNotEquals(77, info().getTitleHeightValue());
      assertFalse(xml().contains("<richTitle"));
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theFooterStaysWithARichOrAPlainTitle(boolean rich) throws Exception {
      RichTitle footer = FooterFixtures.twoRows();
      RichTitle before = footer.clone();
      info().setFooter(footer);

      if(!rich) {
         info().setRichTitle(null);
      }

      open();
      change(MAX);
      assertEquals(before, preview().getFooter());
      assertNotSame(footer, preview().getFooter());
      ((TextRun) preview().getFooter().getRun("r1")).setValue("Edited");
      assertEquals(before, footer, "the original's footer is left alone");
      change(cinfo -> { });
      assertEquals(before, preview().getFooter());
      close(true);

      assertEquals(before, info().getFooter());
      assertTrue(info().isFooterActive());
      assertEquals(rich, info().getRichTitle() != null);
      assertTrue(xml().contains("<chartFooter"), "the saved footer");
   }

   @Test
   void theFootersTranslationsAndValuesStay() throws Exception {
      info().setFooter(FooterFixtures.texts("Source", "=200 * 2"));
      ViewsheetInfo ids = rvs().getViewsheet().getViewsheetInfo();
      ids.setLocalID(CHART + "^_^Footer.Run.r1", "wizFooter");
      open();
      change(MAX);
      close(true);

      assertEquals("wizFooter",
                   VSUtil.getLocalMap(rvs().getViewsheet(), CHART).get("Footer.Run.r1"));
      TextRun kept = (TextRun) info().getFooter().getRun("r2");
      assertEquals(400.0, ((Number) kept.getValue().getRuntimeValue(true)).doubleValue());
   }

   @Test
   void cancelLeavesTheFooterAndNoneIsMade() throws Exception {
      open();
      change(MAX);
      assertNull(preview().getFooter());
      close(true);
      assertNull(info().getFooter());
      assertFalse(xml().contains("<chartFooter"));

      RichTitle footer = FooterFixtures.updated();
      info().setFooter(footer);
      open();
      change(MAX);
      close(false);
      assertSame(footer, info().getFooter());
   }

   @Test
   void aClassicTargetStoresTheTitleAndShowsItsText() throws Exception {
      String auto = ChartAutoTitle.titleFor(info().getVSChartInfo());
      ((TextRun) info().getRichTitle().getRun("title")).setValue(auto);
      info().setVizMark(null);
      open();
      change(MAX);
      close(true);

      assertNull(info().getVizMark(), "premise: a classic chart");
      assertFalse(info().isRichTitleActive());
      // an auto title isn't followed on a classic chart, a series is
      assertEquals(auto, text(info().getRichTitle(), "title"));
      assertEquals(SeriesKey.measure(changed), info().getRichTitle().getRun("r2").getSeries());
      assertTrue(info().getTitle().startsWith(auto), info().getTitle());
   }

   // ---- the look -----------------------------------------------------------------------------

   @ParameterizedTest
   @MethodSource("looks")
   void aChangedChartKeepsItsOwnLook(VizMark mark, VizMark sheet, boolean rich, boolean type)
      throws Exception
   {
      look(mark, sheet);

      if(!rich) {
         info().setRichTitle(null);
      }

      VSAssembly twin = chart().copyAssembly("Twin");
      rvs().getViewsheet().addAssembly(twin);
      int other = info().getVSChartInfo().getChartType() == GraphTypes.CHART_AREA ?
         GraphTypes.CHART_BAR : GraphTypes.CHART_AREA;
      Change change = type ? cinfo -> cinfo.setChartType(other) : MAX;
      editInFullEditor("Twin", change);
      List<String> matching = onAMatchingSheet(change);
      ChartVSAssemblyInfo expected =
         ((ChartVSAssembly) rvs().getViewsheet().getAssembly("Twin")).getChartInfo();
      open();
      assertEquals(mark, preview().getVizMark(), "the original previewed");
      change(change);
      assertEquals(mark, preview().getVizMark(), "the preview");
      assertEquals(rich && mark != null, preview().isRichTitleActive());
      close(true);

      assertEquals(mark, info().getVizMark());
      assertEquals(rich && mark != null, info().isRichTitleActive());
      Map<String, Object> look = seeded(info());
      seeded(expected).forEach((name, value) -> assertEquals(value, look.get(name), name));
      assertEquals(matching, stored());
   }

   // the same change where the sheet has the chart's mark
   private List<String> onAMatchingSheet(Change change) throws Exception {
      Viewsheet vs = rvs().getViewsheet();
      VizMark sheet = vs.getVSAssemblyInfo().getVizMark();
      ChartVSAssembly original = chart().clone();
      vs.getVSAssemblyInfo().setVizMark(info().getVizMark());
      open();
      change(change);
      close(true);
      List<String> stored = stored();
      vs.getVSAssemblyInfo().setVizMark(sheet);
      vs.removeAssembly(CHART);
      vs.addAssembly(original);
      return stored;
   }

   private List<String> stored() {
      return List.of(xml(info().getChartDescriptor()::writeXML),
                     xml(info().getVSChartInfo()::writeXML),
                     xml(info().getFormatInfo()::writeXML));
   }

   static Stream<Arguments> looks() {
      VizMark[][] marks = {
         { VizMark.MODERN_LIGHT, null }, { null, VizMark.MODERN_LIGHT },
         { VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT }, { null, null },
         { VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }
      };
      return Arrays.stream(marks).flatMap(pair -> Stream.of(
         Arguments.of(pair[0], pair[1], true, false), Arguments.of(pair[0], pair[1], false, false),
         Arguments.of(pair[0], pair[1], true, true)));
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theRecommendationIsSeededForTheChartsOwnLook(boolean modern) throws Exception {
      VizMark mark = modern ? VizMark.MODERN_LIGHT : null;
      look(mark, modern ? null : VizMark.MODERN_LIGHT);
      open();

      assertEquals(modern, handler.getTempChartContext(
         new VSWizardData(null, tempInfo())).modern);
   }

   // a rule that runs before the formats are seeded
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aPieIsOrderedForTheChartsOwnLook(boolean modern) throws Exception {
      look(modern ? VizMark.MODERN_LIGHT : null, modern ? null : VizMark.MODERN_LIGHT);
      open();
      change(cinfo -> cinfo.setChartType(GraphTypes.CHART_PIE));

      VSDimensionRef slice = assertInstanceOf(
         VSDimensionRef.class, preview().getVSChartInfo().getColorField().getDataRef());
      assertEquals(modern ? XConstants.SORT_VALUE_DESC : XConstants.SORT_ASC, slice.getOrder());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aNewChartTakesTheSheetsLook(boolean modern) throws Exception {
      VizMark mark = modern ? VizMark.MODERN_LIGHT : null;
      look(modern ? null : VizMark.MODERN_LIGHT, mark);
      temporaryInfoService.initTemporary(composer.getRuntimeId(), null, new Point(0, 0));
      tempInfo().getTempChart().setSourceInfo(chart().getSourceInfo());
      change(MAX);

      assertEquals(mark, preview().getVizMark());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aCrosstabInBetweenKeepsTheChartsLook(boolean modern) throws Exception {
      VizMark mark = modern ? VizMark.MODERN_LIGHT : null;
      VizMark sheet = modern ? null : VizMark.MODERN_LIGHT;
      look(mark, sheet);
      open();
      VSCrosstabRecommendation recommendation = new VSCrosstabRecommendation();
      recommendation.setCrosstabInfo(new VSCrosstabInfo());
      recommend(recommendation);
      VSAssembly crosstab = WizardRecommenderUtil.getTempAssembly(rvs().getViewsheet());
      assertInstanceOf(CrosstabVSAssembly.class, crosstab, "premise");
      assertEquals(sheet, crosstab.getVSAssemblyInfo().getVizMark(), "a new crosstab");

      change(MAX);
      assertEquals(mark, preview().getVizMark());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aChartMadeFromACrosstabTakesTheSheetsLook(boolean modern) throws Exception {
      VizMark sheet = modern ? VizMark.MODERN_LIGHT : null;
      look(null, sheet);
      temporaryInfoService.initTemporary(composer.getRuntimeId(), null, new Point(0, 0));
      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(rvs().getViewsheet(), "Cross");
      crosstab.setVSCrosstabInfo(new VSCrosstabInfo());
      crosstab.getVSAssemblyInfo().setVizMark(modern ? null : VizMark.MODERN_LIGHT);
      handler.convertBinding(rvs().getViewsheet(), tempInfo().getTempChart(), crosstab, tempInfo());

      assertEquals(sheet, tempInfo().getTempChart().getVSAssemblyInfo().getVizMark());
   }

   // the chart as it is created under its mark, on a sheet of another
   private void look(VizMark mark, VizMark sheet) {
      rvs().getViewsheet().getVSAssemblyInfo().setVizMark(sheet);
      info().setVizMark(mark);
      info().initDefaultFormat();
   }

   // what the mark seeds
   private static Map<String, Object> seeded(ChartVSAssemblyInfo info) {
      PlotDescriptor plot = info.getChartDescriptor().getPlotDescriptor();
      LegendsDescriptor legends = info.getChartDescriptor().getLegendsDescriptor();
      LegendDescriptor color = legends.getColorLegendDescriptor();
      Map<String, Object> look = new LinkedHashMap<>();
      look.put("bar corners", plot.getBarCornerRadius());
      look.put("node corners", plot.getNodeCornerRadius());
      look.put("smooth lines", plot.isSmoothLines());
      look.put("x grid", plot.getXGridColor());
      look.put("y grid", plot.getYGridColor());
      look.put("facet grid", plot.getFacetGridColor());
      look.put("diagonal", plot.getDiagonalColor());
      look.put("quadrant", plot.getQuadrantColor());
      look.put("empty", plot.getEmptyColor());
      look.put("pareto", plot.getParetoLineColor());
      look.put("label ink", plot.getTextFormat().getDefaultFormat().getColor());
      look.put("values", plot.isValuesVisible());
      look.put("legend border", legends.getBorder());
      look.put("legend border color", legends.getBorderColor());
      look.put("legend layout", legends.getLayout());
      look.put("legend title", color.isTitleVisible());
      look.put("saved defaults",
               xml(info.getChartDescriptor()::writeXML).contains("xGridColor=\"^^DEF^^"));
      VSFormat card = info.getFormat().getDefaultFormat();
      VSFormat title = info.getFormatInfo().getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat();
      look.put("card border", card.getBordersValue());
      look.put("card border color", card.getBorderColorsValue());
      look.put("card corners", card.getRoundCornerValue());
      look.put("card background", card.getBackgroundValue());
      look.put("card alpha", card.getAlphaValue());
      look.put("title color", title.getForegroundValue());
      look.put("title border", title.getBordersValue());
      look.put("color frame", info.getVSChartInfo().getColorFrame());
      look.put("shape frame", info.getVSChartInfo().getShapeFrame());
      look.put("tooltip", info.getVSChartInfo().getTooltipStyle());
      look.put("padding", info.getPadding());
      look.put("title height", info.getTitleHeight());
      return look;
   }

   private static String xml(Consumer<PrintWriter> source) {
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      source.accept(writer);
      writer.flush();
      return buffer.toString();
   }

   // ---- the wizard ---------------------------------------------------------------------------

   // the wizard opens on the chart and previews it as it is
   private void open() throws Exception {
      temporaryInfoService.initTemporary(composer.getRuntimeId(), null, new Point(0, 0));
      VSTemporaryInfo tempInfo = tempInfo();
      tempInfo.getTempChart().setSourceInfo(chart().getSourceInfo());
      tempInfo.getTempChart().setVSChartInfo(info().getVSChartInfo().clone());
      handler.convertBinding(
         rvs().getViewsheet(), tempInfo.getTempChart(), chart().clone(), tempInfo);
      handler.syncChartAssembly(chart(), tempInfo.getTempChart());
      VSWizardOriginalModel original = new VSWizardOriginalModel();
      original.setOriginalName(CHART);
      original.setOriginalType(VSRecommendType.ORIGINAL_TYPE);
      original.setTempBinding(tempInfo.getTempChart().clone());
      tempInfo.setOriginalModel(original);
      handler.addOriginalAsPrimary(composer.getRuntimeId(), null, null, true, dispatcher);
   }

   // a change of the binding or of the chart type, recommended and previewed
   private void change(Change change) throws Exception {
      VSChartInfo cinfo = info().getVSChartInfo().clone();
      change.apply(cinfo);
      VSChartRecommendation recommendation = new VSChartRecommendation();
      recommendation.setChartInfos(List.of(cinfo));
      recommendation.setSelectedIndex(0);
      recommend(recommendation);
   }

   private void recommend(VSObjectRecommendation recommendation) throws Exception {
      // the wizard drops the description when it recommends
      tempInfo().setDescription(null);
      VSAssembly shown = WizardRecommenderUtil.getTempAssembly(rvs().getViewsheet());
      String previous = shown == null ? "" : shown.getName();

      // the temporary names are timestamps
      while(previous.equals(WizardRecommenderUtil.nextPrimaryAssemblyName())) {
         Thread.onSpinWait();
      }

      handler.updatePrimaryAssembly(recommendation, rvs(), false, null, dispatcher, false);
      assertNotEquals(previous,
                      WizardRecommenderUtil.getTempAssembly(rvs().getViewsheet()).getName(),
                      "premise: another chart is previewed");
   }

   private void close(boolean save) throws Exception {
      CloseObjectWizardEvent event = new CloseObjectWizardEvent();
      closeService.closeHandle(composer.getRuntimeId(), save, event, null, null, dispatcher);
   }

   // a binding edit in the full editor, which has the wizard's chart open
   private void editInFullEditor(Change change) throws Exception {
      editInFullEditor(
         WizardRecommenderUtil.getTempAssembly(rvs().getViewsheet()).getName(), change);
   }

   private void editInFullEditor(String chart, Change change) throws Exception {
      VSBindingService binding = mock(VSBindingService.class);
      when(binding.updateAssembly(any(), any(), any())).thenAnswer(call -> {
         ChartVSAssembly clone = call.getArgument(1);
         change.apply(clone.getVSChartInfo());
         return clone;
      });
      ChangeChartRefEvent event = new ChangeChartRefEvent();
      event.setName(chart);
      event.setModel(new ChartBindingModel());

      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      when(lifecycle.createList(anyBoolean(), any(), any(), any()))
         .thenReturn(new ChangedAssemblyList());

      new ChangeChartRefService(
         binding, lifecycle, mock(VSAssemblyInfoHandler.class),
         mock(VSChartHandler.class), mock(VSChartDataHandler.class), viewsheetService)
         .changeChartRef(composer.getRuntimeId(), event, null, dispatcher, null);
   }

   // Done in the full editor
   private void finishFullEditor() throws Exception {
      UpdateWizardObjectEvent event = new UpdateWizardObjectEvent();
      event.setAssemblyName(
         WizardRecommenderUtil.getTempAssembly(rvs().getViewsheet()).getName());
      objectService.updateObjectByTempAssembly(
         composer.getRuntimeId(), event, null, dispatcher, null);
   }

   private interface Change {
      void apply(VSChartInfo cinfo);
   }

   private static final Change MAX =
      cinfo -> measure(cinfo).setFormulaValue("Max");

   // ---- the title ----------------------------------------------------------------------------

   // three rows: text, coloured words with a rule and compared values, a legend
   private RichTitle title() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      TextRun one = new TextRun("r2", "Measure");
      one.setForeground(RunColor.series(SeriesKey.measure(measure)));
      TextRun two = new TextRun("r3", "East");
      two.setForeground(RunColor.series(SeriesKey.value(measure, FIELD, "USA East")));
      RunHighlight rule =
         RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, 300.0);
      rule.setRunForeground(RunColor.fixed(Color.RED));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("Hot", rule);
      two.setHighlightGroup(group);
      addRow(title, new TextRun("title", "Sales"));
      addRow(title, one, two,
             new TextRun("r4", DateComparisonExpressions.changeValue(measure)),
             new TextRun("r5", "=" + CHART + ".dateComparison.change('" + measure + "')"));
      addRow(title, new KeyRun("r6"));
      return title;
   }

   private static void addRow(RichTitle title, TitleRun... runs) {
      TitleCell cell = new TitleCell(title.getRows().size(), 0);
      cell.getRuns().addAll(List.of(runs));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(cell);
   }

   // the title with every measure named after the change
   private RichTitle moved(RichTitle title) {
      RichTitle moved = title.clone();
      moved.getRun("r2").setForeground(RunColor.series(SeriesKey.measure(changed)));
      moved.getRun("r3").setForeground(
         RunColor.series(SeriesKey.value(changed, FIELD, "USA East")));
      ((TextRun) moved.getRun("r4")).setValue(DateComparisonExpressions.changeValue(changed));
      ((TextRun) moved.getRun("r5"))
         .setValue("=" + CHART + ".dateComparison.change('" + changed + "')");
      return moved;
   }

   private static String text(RichTitle title, String run) {
      return ((TextRun) title.getRun(run)).getValue().getDValue();
   }

   private static VSAggregateRef measure(VSChartInfo cinfo) {
      for(ChartRef ref : cinfo.getYFields()) {
         if(ref instanceof VSAggregateRef agg) {
            return agg;
         }
      }

      throw new AssertionError("no measure on y");
   }

   private static VSAggregateRef measure(ChartVSAssemblyInfo info) {
      return measure(info.getVSChartInfo());
   }

   private String xml() {
      return xml(info()::writeXML);
   }

   private VSTemporaryInfo tempInfo() {
      return temporaryInfoService.getVSTemporaryInfo(rvs());
   }

   private ChartVSAssemblyInfo preview() {
      return ((ChartVSAssembly) WizardRecommenderUtil.getTempAssembly(rvs().getViewsheet()))
         .getChartInfo();
   }

   private RuntimeViewsheet rvs() {
      return composer.getRuntimeViewsheet();
   }

   private ChartVSAssembly chart() {
      return (ChartVSAssembly) rvs().getViewsheet().getAssembly(CHART);
   }

   private ChartVSAssemblyInfo info() {
      return chart().getChartInfo();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(false);
      return event;
   }

   @Autowired
   private ViewsheetService viewsheetService;
   @Autowired
   private VSObjectModelFactoryService objectModelService;
   private final CommandDispatcher dispatcher = mock(CommandDispatcher.class);
   private VSWizardTemporaryInfoService temporaryInfoService;
   private VSWizardBindingHandler handler;
   private VSCloseObjectWizardService closeService;
   private VSWizardObjectService objectService;
   private String measure;
   private String changed;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String FIELD = "Region";
}
