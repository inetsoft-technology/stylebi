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
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The chart title dialog on a title that holds an icon and a trend, which it doesn't offer:
 * it opens, previews and is confirmed without losing either.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class RichTitleDialogServiceIconTrendTest {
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
   void openingAndConfirmingKeepsBoth() throws Exception {
      RichTitle stored = title("=1");
      info().setRichTitle(stored);
      String before = xml(info().getRichTitle());

      RichTitleDialogModel model = service.getModel(id(), CHART, null);

      assertTrue(model.isRich());
      assertEquals(List.of("text", "icon", "trend"), model.getDraft().getCells().get(0).getRuns()
         .stream().map(RichTitleDraft.Run::getType).toList());

      // as the browser sends it back, then as both OK paths store it
      RichTitleDraft posted =
         MAPPER.readValue(MAPPER.writeValueAsString(model.getDraft()), RichTitleDraft.class);
      info().setRichTitle(RichTitleDrafts.toRichTitle(posted));
      RichTitleLocalization.prune(info().getViewsheet(), info().getName(), info().getRichTitle());

      assertEquals(before, xml(info().getRichTitle()));
      assertInstanceOf(IconRun.class, info().getRichTitle().getRun("r1"));
      assertInstanceOf(TrendRun.class, info().getRichTitle().getRun("r2"));
   }

   @Test
   void thePreviewReportsBothRuns() throws Exception {
      RichTitlePreviewRequest request = new RichTitlePreviewRequest();
      request.setDraft(RichTitleDrafts.fromRichTitle(title("=nosuch.value")));

      RichTitlePreviewModel model = service.preview(id(), CHART, request, null);

      assertEquals(List.of("title", "r1", "r2"),
                   model.getRuns().stream().map(RichTitleRunPreview::getId).toList());
      assertEquals("Sales", model.getFlatText());
      assertEquals("Sales", model.getSpoken(), "a chart has no trend points");
      List<RichTitleFinding> findings = model.getRuns().get(1).getFindings();
      assertEquals(1, findings.size());
      assertEquals(RichTitleFinding.Field.DRIVER, findings.get(0).getField());
      assertNull(model.getRuns().get(2).getFindings());
   }

   private static RichTitle title(String driver) {
      RichTitle title = RichTitleDrafts.toRichTitle(RichTitleDrafts.fromPlain("Sales"));
      IconRun icon = new IconRun("r1", "truck");
      icon.setCircle(true);
      icon.setDriver(driver);
      TrendRun trend = new TrendRun("r2", TrendRun.Type.LINE);
      trend.setWidth(96);
      trend.setForeground(RunColor.tone(Tone.GOOD));
      title.getCells().get(0).getRuns().addAll(List.of(icon, trend));
      return title;
   }

   private static String xml(RichTitle title) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      title.writeXML(writer);
      writer.flush();
      return out.toString();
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
