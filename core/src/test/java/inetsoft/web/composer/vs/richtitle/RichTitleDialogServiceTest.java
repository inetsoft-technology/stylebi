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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.DataMap;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.Util;
import inetsoft.report.lens.xnode.XNodeTableLens;
import inetsoft.test.*;
import inetsoft.uql.XTable;
import inetsoft.uql.asset.EmbeddedTableAssembly;
import inetsoft.uql.asset.MirrorTableAssembly;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizContext;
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

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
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
      assertTrue(info.getFormat().isDefaultCardTint(), "premise: the translucent card tint");

      // #aaaaaa at 15% over the light page, #f8f7f4
      assertEquals("#ecebe9", previewBackground());

      info.setVizMark(VizMark.MODERN_DARK);
      info.seedCardSurface(VizContext.of(info));

      // over the dark page, #1c1b1f
      assertEquals("#313034", previewBackground());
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
   void thePreviewSaysWhichLookTheChartHas() throws Exception {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("Sales");
      assertFalse(service.preview(id(), CHART, request(draft), null).isDark());

      info().setVizMark(VizMark.MODERN_DARK);

      assertTrue(service.preview(id(), CHART, request(draft), null).isDark());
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

   // a plain "Sales" title followed by the run, in the browser's form
   private static RichTitleDraft draftWith(ObjectNode run) throws IOException {
      ObjectNode tree = MAPPER.valueToTree(RichTitleDrafts.fromPlain("Sales"));
      ((ArrayNode) tree.get("cells").get(0).get("runs")).add(run);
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
   private static final String TABLE = "RegionalProductSales";
   private static final int SAMPLE = 100;
   private static final ObjectMapper MAPPER = new ObjectMapper();
}
