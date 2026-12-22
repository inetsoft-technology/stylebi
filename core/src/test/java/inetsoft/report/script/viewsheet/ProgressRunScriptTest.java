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
package inetsoft.report.script.viewsheet;

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.WorksheetService;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.TextInputVSAssembly;
import inetsoft.uql.viewsheet.VSAssembly;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;

import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A progress run that scripts set, from the script engine to the bar that is drawn.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ProgressRunScriptTest {
   @BeforeEach
   void setUp() throws Exception {
      bar = new ProgressRun("p", "=36", "=100");
      bar.setBarWidth(200);
      bar.setNullText("no quota");
      chart.use(title(new TextRun("title", "Revenue"), bar));
      chart.view();
      assertEquals(72, drawn().getFillWidth(), "premise");
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   @Test
   void aScriptedValueAndTargetDrawTheBar() throws Exception {
      chart.run("titleRun('progress1').value = 31; titleRun('progress1').target = 50;" +
                   "titleRun('progress1').track = 'good';");
      assertEquals(124, drawn().getFillWidth());
      assertEquals(200, drawn().getWidth(), "the width is the design's");
      assertEquals(Tone.GOOD.fill(false), drawn().getAwtTrack());
      assertEquals("Revenue 62% of target", chart.info().getSpokenTitle());
      assertEquals("Revenue", chart.info().getTitle());

      chart.run("");
      assertEquals(72, drawn().getFillWidth());
   }

   @Test
   void aTargetReadFromTheDashboardCanBeZeroOrMissing() throws Exception {
      TextInputVSAssembly goal = new TextInputVSAssembly(chart.vs(), "goal");
      chart.vs().addAssembly(goal);
      chart.script("titleRun('progress1').target = goal.value;");

      for(Object none : new Object[] { 0, null, "" }) {
         goal.setSelectedObject(none);
         chart.view();
         assertEquals(0, drawn().getFillWidth(), String.valueOf(none));
         assertEquals("Revenue no quota", chart.info().getSpokenTitle());
      }

      goal.setSelectedObject(24);
      chart.view();
      assertEquals(200, drawn().getFillWidth(), "over the target");
      assertEquals("Revenue 150% of target", chart.info().getSpokenTitle());
      chart.run("titleRun('progress1').target = 0 / 0; titleRun('progress1').value = 1 / 0;");
      assertEquals(0, drawn().getFillWidth());
   }

   @Test
   void aBarHiddenWhenMissingFollowsTheScript() throws Exception {
      bar.setHideWhenEmpty(true);
      int height = chart.info().getTitleHeight();
      chart.run("titleRun('progress1').target = null;");
      assertNull(chart.content().get("p"));
      assertEquals("Revenue", chart.info().getSpokenTitle());
      chart.run("titleRun('progress1').target = null; titleRun('progress1').visible = true;");
      assertNull(chart.content().get("p"));
      chart.run("titleRun('progress1').visible = false;");
      assertNull(chart.content().get("p"));
      chart.run("titleRun('progress1').target = 40;");
      assertEquals(180, drawn().getFillWidth());
      assertEquals(height, chart.info().getTitleHeight());
   }

   @Test
   void theRulesAreMatchedAgainForEveryWriter() throws Exception {
      bar.setHighlightGroup(hot(0.5));
      chart.view();
      assertNull(bar.getMatchName(), "premise");

      chart.run("titleRun('progress1').value = 62;");
      assertHot("its own script");
      chart.run("titleRun('progress1').target = 40;");
      assertHot("a target alone");
      chart.run("titleRun('progress1').target = 0;");
      assertNull(bar.getMatchName());

      chart.script("titleRun('progress1').value = 62;");
      chart.box().clearGraph(CHART);
      chart.box().getVGraphPair(CHART, true, null);
      assertHot("the plot");

      chart.run("");
      assertNull(bar.getMatchName());
      chart.addText("Text9", "Chart1.titleRun('progress1').target = 40;");
      chart.view("Text9");
      assertHot("another assembly");
      chart.vs().getAssembly("Text9").getVSAssemblyInfo().setScript("");
      chart.view("Text9");
      assertNull(bar.getMatchName());

      chart.vs().getViewsheetInfo().setOnLoad("Chart1.titleRun('progress1').value = 62;");
      chart.vs().getViewsheetInfo().setScriptEnabled(true);
      chart.box().prepareForExport();
      assertHot("onLoad");
   }

   private void assertHot(String writer) {
      assertEquals("Hot", bar.getMatchName(), writer);
      assertEquals(Color.RED, chart.content().get("p").getColor(), writer);
   }

   @Test
   void aNumberReadAndDoubledIsDoubledOnceByEveryWriter() throws Exception {
      String twice = "Chart1.titleRun('progress1').%1$s = Chart1.titleRun('progress1').%1$s * 2;";
      chart.vs().getViewsheetInfo().setOnLoad(twice.formatted("target"));
      chart.vs().getViewsheetInfo().setScriptEnabled(true);
      chart.addText("Text9", twice.formatted("value"));
      chart.script(twice.formatted("target"));

      for(int i = 0; i < 3; i++) {
         chart.box().processChange(CHART, VSAssembly.OUTPUT_DATA_CHANGED,
                                   new ChangedAssemblyList());
         chart.view("Text9");
         chart.view();
         chart.box().getVGraphPair(CHART, true, null);
         assertEquals(36, drawn().getFillWidth(), "72 of 400");
         chart.box().prepareForExport();
         assertEquals(36, drawn().getFillWidth(), "72 of 400");
      }
   }

   private ResolvedRun drawn() {
      return chart.info().resolveRichTitle(1000, false).getCells().get(0).getLines().get(0)
         .getRuns().stream().filter(r -> "progress".equals(r.getKind())).findFirst()
         .orElseThrow();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(composer);
   private ProgressRun bar;
}
