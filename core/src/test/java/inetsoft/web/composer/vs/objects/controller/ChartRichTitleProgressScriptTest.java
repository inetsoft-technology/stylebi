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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.ThreadContext;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A chart script's title read and write, and the plain title, on a rich title with a progress
 * run: the bar gives them no word, and a write does what it does without the bar.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartRichTitleProgressScriptTest {
   @BeforeEach
   void setUp() {
      principal = ThreadContext.getContextPrincipal();
      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setContextPrincipal(principal);
   }

   @Test
   void theReadAndThePlainTitleGetNoWordFromTheBar() throws Exception {
      for(ProgressRun bar : new ProgressRun[] { bar("72", "100"), bar("118", "100"), missing() }) {
         info().setRichTitle(title(new TextRun("title", "Quota"), new TextRun("pct", "72%"), bar,
                                   new TextRun("target", "Target $3.2M")));
         info().resetRuntimeValues();
         box().executeView(CHART, true);

         assertEquals("Quota", info().getScriptTitle());
         String plain = info().getTitle();
         assertTrue(plain.contains("72% Target $3.2M"), "one space for the bar: " + plain);
         assertFalse(plain.contains("of target"), plain);
         assertFalse(plain.contains("No quota set"), plain);
         assertFalse(plain.contains("118"), plain);
         assertFalse(plain.contains("  "), "never two spaces: " + plain);
      }
   }

   @Test
   void aWriteDoesWhatItDoesWithoutTheBar() throws Exception {
      String[] withBar = writeOutcome(true);
      String[] without = writeOutcome(false);

      assertEquals("Mine", withBar[0]);
      assertEquals(without[0], withBar[0], "the title run shows the write");
      assertEquals(without[1], withBar[1], "the script read after the write");
      assertEquals(without[2], withBar[2], "the write is taken");
   }

   // the title run's drawn text, the script read and whether the write was taken
   private String[] writeOutcome(boolean withBar) throws Exception {
      RichTitle title = withBar ?
         title(new TextRun("title", "Revenue"), bar("72", "100"), new TextRun("other", "2024")) :
         title(new TextRun("title", "Revenue"), new TextRun("other", "2024"));
      info().setRichTitle(title);
      info().resetRuntimeValues();
      info().setScript("title = 'Mine';");
      info().setScriptEnabled(true);

      box().executeView(CHART, true);

      ResolvedRichTitle resolved = info().resolveRichTitle(1000, false);
      assertNotNull(resolved, "premise: the chart draws a rich title");
      String drawn = resolved.getCells().get(0).getLines().get(0).getRuns().get(0).getText();
      String read = info().getScriptTitle();
      boolean taken = info().takeTitleWritten();
      info().setScriptEnabled(false);
      info().setScript(null);
      return new String[] { drawn, read, String.valueOf(taken) };
   }

   private static ProgressRun bar(String value, String target) {
      return new ProgressRun("bar", value, target);
   }

   private static ProgressRun missing() {
      ProgressRun bar = bar("72", "0");
      bar.setNullText("No quota set");
      return bar;
   }

   private static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);

      for(TitleRun run : runs) {
         cell.getRuns().add(run);
      }

      title.getCells().add(cell);
      return title;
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
      event.setViewer(true);
      return event;
   }

   private Principal principal;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
}
