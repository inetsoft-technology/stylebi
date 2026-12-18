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
package inetsoft.report.composition.execution;

import inetsoft.report.composition.WorksheetService;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.script.ScriptException;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A failing expression of a chart's rich title, in the sandbox's data and view phases.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartRichTitleFailureTest {
   // the view phase records a failed script on the thread, which an earlier class may have left
   @BeforeEach
   void saveScriptErrors() {
      oldScriptErrors = WorksheetService.ASSET_EXCEPTIONS.get();
      WorksheetService.ASSET_EXCEPTIONS.remove();
   }

   @AfterEach
   void restoreScriptErrors() {
      if(oldScriptErrors == null) {
         WorksheetService.ASSET_EXCEPTIONS.remove();
      }
      else {
         WorksheetService.ASSET_EXCEPTIONS.set(oldScriptErrors);
      }
   }

   @Test
   void aFailingRunStillFailsThePlotOutsideExport() throws Exception {
      richChart("Revenue", "=noSuchThing.value");
      box().resetDataMap(CHART);

      assertThrows(ScriptException.class, () -> box().getData(CHART));
      assertNull(box().getExportSkippedScript());
   }

   @Test
   void aFailingRunIsClearedNotStale() throws Exception {
      TextRun run = run(richChart("Revenue", REGION_RUN), 1);
      box().getVariableTable().put("region", "north");
      box().updateAssembly(CHART);
      assertEquals("in NORTH", run.getValue().getRValue(), "premise: the run is evaluated");

      box().getVariableTable().remove("region");

      assertThrows(ScriptException.class, () -> box().updateAssembly(CHART));
      assertNull(run.getValue().getRValue(), "the run keeps no value from the earlier state");
      assertEquals(TextRun.DEFAULT_NULL_TEXT, RichTitleText.runText(run, null));
   }

   @Test
   void aFailingRunIsClearedNotStaleInTheViewPhase() throws Exception {
      TextRun run = run(richChart("Revenue", REGION_RUN), 1);
      box().getVariableTable().put("region", "north");
      box().executeView(CHART, true);
      assertEquals("in NORTH", run.getValue().getRValue(), "premise: the run is evaluated");
      assertTrue(scriptErrors().isEmpty(), "premise: nothing failed: " + scriptErrors());

      box().getVariableTable().remove("region");
      box().executeView(CHART, true);

      assertNull(run.getValue().getRValue(), "the run keeps no value from the earlier state");
      assertTrue(scriptErrors().stream().anyMatch(ScriptException.class::isInstance),
                 "the failure is still reported: " + scriptErrors());
   }

   @Test
   void aWorkingRunAfterAFailingOneIsEvaluated() throws Exception {
      TextRun ok = run(richChart("=noSuchThing.value", "=\"ok\""), 1);

      ScriptException ex = assertThrows(ScriptException.class, () -> box().updateAssembly(CHART));

      assertTrue(ex.getMessage().contains("noSuchThing"), ex.getMessage());
      assertEquals("ok", ok.getValue().getRValue());
   }

   @Test
   void theViewPhaseStillStopsAtAFailingRun() throws Exception {
      TextRun ok = run(richChart("=noSuchThing.value", "=\"ok\""), 1);

      assertDoesNotThrow(() -> box().executeView(CHART, true));

      assertTrue(scriptErrors().stream().anyMatch(ScriptException.class::isInstance),
                 "the failure is reported: " + scriptErrors());
      assertNull(ok.getValue().getRValue(), "the values after the failing one are not run");
   }

   @Test
   void failingAltTextIsClearedNotStale() throws Exception {
      ChartVSAssemblyInfo info = richChart("Revenue");
      RichTitle rt = info.getRichTitle();
      rt.setAltTextValue("='Revenue in ' + parameter.region.toUpperCase()");
      box().getVariableTable().put("region", "north");
      box().updateAssembly(CHART);
      assertEquals("Revenue in NORTH", RichTitleSpeech.sentence(rt, null),
                   "premise: the alt text is evaluated");

      box().getVariableTable().remove("region");

      assertThrows(ScriptException.class, () -> box().updateAssembly(CHART));
      assertNull(rt.getAltText().getRValue(), "the alt text keeps no earlier value");
      assertEquals("Revenue", RichTitleSpeech.sentence(rt, null),
                   "the spoken title falls back to the visible text");
   }

   @Test
   void aFailingHiddenPlainTitleDoesNotFailARichTitleChart() throws Exception {
      ChartVSAssemblyInfo info = richChart("Revenue");
      info.setTitleValue("=noSuchThing.value");
      box().resetDataMap(CHART);

      Object data = assertDoesNotThrow(() -> box().getData(CHART));

      assertNotNull(data, "the plot's data is fetched");
      assertDoesNotThrow(() -> box().executeView(CHART, true));
      assertTrue(scriptErrors().isEmpty(), "nothing is reported: " + scriptErrors());
   }

   @Test
   void aFailingPlainTitleStillFailsAChartWithoutARichTitle() throws Exception {
      ChartVSAssemblyInfo info = chartInfo();
      info.setRichTitle(null);
      info.setTitleValue("=noSuchThing.value");
      box().resetDataMap(CHART);

      assertThrows(ScriptException.class, () -> box().getData(CHART));
   }

   private ViewsheetSandbox box() {
      return viewsheetResource.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   private ChartVSAssemblyInfo chartInfo() {
      ChartVSAssembly chart =
         (ChartVSAssembly) viewsheetResource.getRuntimeViewsheet().getViewsheet().getAssembly(CHART);
      return (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
   }

   // one cell holding a text run per value, r1, r2, ...
   private ChartVSAssemblyInfo richChart(String... values) {
      ChartVSAssemblyInfo info = chartInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);

      for(int i = 0; i < values.length; i++) {
         cell.getRuns().add(new TextRun("r" + (i + 1), values[i]));
      }

      title.getCells().add(cell);
      info.setRichTitle(title);
      return info;
   }

   private static TextRun run(ChartVSAssemblyInfo info, int index) {
      return (TextRun) info.getRichTitle().getRuns().get(index);
   }

   private static List<Exception> scriptErrors() {
      List<Exception> errors = WorksheetService.ASSET_EXCEPTIONS.get();
      return errors == null ? List.of() : errors;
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

   private List<Exception> oldScriptErrors;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   // fails while the region parameter is unset
   private static final String REGION_RUN = "='in ' + parameter.region.toUpperCase()";
}
