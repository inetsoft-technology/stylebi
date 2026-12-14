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
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.XCondition;
import inetsoft.util.Catalog;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;

import java.awt.Color;
import java.security.Principal;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A chart script's title reads and writes the title run of a rich title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartRichTitleScriptTest {
   @BeforeEach
   void setUp() {
      principal = ThreadContext.getContextPrincipal();
      getterKey = Catalog.class.getName() + ".catalogGetter";
      previousGetter = ConfigurationContext.getContext().get(getterKey);
      Catalog.CatalogGetter before = Catalog.getCatalogGetter();
      Catalog.setCatalogGetter((user, type) -> Catalog.REPORT.equals(type) ?
         Catalog.getResCatalog(BUNDLE, Locale.ENGLISH) : before.getCatalog(user, type));

      ChartVSAssemblyInfo info = info();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setTitleVisibleValue(true);
      info.setTitleVisible(true);
   }

   @AfterEach
   void tearDown() {
      if(previousGetter == null) {
         ConfigurationContext.getContext().remove(getterKey);
      }
      else {
         ConfigurationContext.getContext().put(getterKey, previousGetter);
      }

      ThreadContext.setContextPrincipal(principal);
   }

   @Test
   void aWriteShowsInTheTitleTextRun() throws Exception {
      info().setRichTitle(title(new TextRun("title", "Revenue")));
      script("title = 'Mine';");

      box().executeView(CHART, true);

      assertEquals("Mine", firstRun().getText());
   }

   @Test
   void aWrittenBadgeIsMatchedAgain() throws Exception {
      info().setRichTitle(title(hotBadge("-1")));
      script("title = '5';");

      box().executeView(CHART, true);

      ResolvedRun run = firstRun();
      assertEquals(RED, run.getColor());
      assertTrue(run.getText().contains("Hot"), run.getText());
      assertTrue(run.getText().contains("5"), run.getText());
   }

   @Test
   void theGraphScriptRunMatchesAWrittenBadge() throws Exception {
      info().setRichTitle(title(hotBadge("-1")));
      script("title = '5';");

      box().getVGraphPair(CHART, true, info().getMaxSize());

      assertEquals(RED, firstRun().getColor());
   }

   @Test
   void symbolOrMissingTitleRunIgnoresTheWrite() throws Exception {
      String plain = info().getTitleValue();
      SymbolRun symbol = new SymbolRun("title", SymbolShape.INFO);
      info().setRichTitle(title(symbol, new TextRun("other", "Other")));
      script("title = 'Mine';");

      box().executeView(CHART, true);

      assertEquals("Other", info().getTitle());
      assertNull(info().getRichTitle().getRun("title").getDriverValue());

      info().setTitle("Mine");
      assertFalse(info().takeTitleWritten(), "a symbol title run takes no write");
      info().setRichTitle(null);
      assertNotEquals("Mine", info().getTitle(), "the plain runtime value is not written");

      info().setRichTitle(title(new TextRun("other", "Other")));
      info().setTitle("Mine");
      assertFalse(info().takeTitleWritten(), "no title run takes no write");

      assertEquals("Other", info().getTitle());
      assertEquals(plain, info().getTitleValue());
      info().setRichTitle(null);
      assertNotEquals("Mine", info().getTitle(), "the plain runtime value is not written");
   }

   @Test
   void anExpressionTitleRunShowsTheWrite() throws Exception {
      info().setRichTitle(title(new TextRun("title", "='Rev' + 'enue'")));
      script("title = 'Mine';");

      box().executeView(CHART, true);

      assertEquals("Mine", firstRun().getText());

      info().setScriptEnabled(false);
      info().resetRuntimeValues();
      box().executeView(CHART, true);

      assertEquals("Revenue", firstRun().getText(), "the next update evaluates it again");

      info().setRichTitle(null);
      info().setTitleValue("='Rev' + 'enue'");
      info().setTitle("Mine");
      assertEquals("Mine", info().getTitle());

      info().resetRuntimeValues();
      box().executeView(CHART, true);

      assertEquals("Revenue", info().getTitle(), "the plain title does the same");
   }

   @Test
   void theReadGivesTheTitleRunsText() {
      info().setRichTitle(title(new TextRun("title", "Revenue"), new TextRun("other", "2024")));
      ids().setLocalID(CHART + "^_^Title", "rtTitle");

      assertEquals("Umsatz", info().getScriptTitle());
      assertNotEquals("Umsatz", info().getTitle());
      assertTrue(info().getTitle().contains("2024"), info().getTitle());

      info().setTitle("Mine");

      assertEquals("Mine", info().getScriptTitle());
      assertTrue(info().takeTitleWritten());
      assertFalse(info().takeTitleWritten(), "taking clears the mark");
   }

   @Test
   void aNullValueReadsAsNull() throws Exception {
      info().setRichTitle(title(new TextRun("title", "=null"), new TextRun("other", "2024")));

      box().executeView(CHART, true);

      assertNull(info().getScriptTitle());
      assertNotNull(info().getTitle());
   }

   @Test
   void aBadgeReadLeavesOutTheStateWord() throws Exception {
      info().setRichTitle(title(hotBadge("5")));

      box().executeView(CHART, true);

      assertEquals("5", info().getScriptTitle());
      assertTrue(info().getTitle().contains("Hot"), info().getTitle());
   }

   @Test
   void withoutATitleRunTheReadIsTheOneLineText() {
      info().setRichTitle(title(new TextRun("other", "Other")));

      assertEquals("Other", info().getScriptTitle());
      assertEquals(info().getTitle(), info().getScriptTitle());
   }

   @Test
   void aPlainChartReadsAndWritesAsToday() {
      assertNull(info().getRichTitle(), "premise: a plain chart");
      info().setTitleValue("Plain");
      assertEquals(info().getTitle(), info().getScriptTitle());

      info().setTitle("Written");

      assertEquals("Written", info().getTitle());
      assertEquals("Written", info().getScriptTitle());
      assertFalse(info().takeTitleWritten());
   }

   @Test
   void appendScriptParity() throws Exception {
      script("title = title + ' (YTD)';");
      info().setTitleValue("Revenue");

      box().executeView(CHART, true);
      String plainOnce = info().getTitle();
      box().executeView(CHART, true);
      String plainTwice = info().getTitle();

      info().setTitleValue("");
      info().setTitle(null);
      info().setRichTitle(title(new TextRun("title", "Revenue"), new TextRun("other", "2024")));
      box().executeView(CHART, true);
      String richOnce = firstRun().getText();
      box().executeView(CHART, true);
      String richTwice = firstRun().getText();

      assertEquals("Revenue (YTD)", plainOnce);
      assertEquals("Revenue (YTD)", richOnce);
      assertEquals(plainTwice, richTwice, "plain reads " + plainTwice + ", rich " + richTwice);
   }

   @Test
   void oddScriptWrites() {
      ids().setLocalID(CHART + "^_^Title", "rtTitle");
      info().setRichTitle(title(new TextRun("title", "='Revenue'")));

      info().setTitle("42");
      assertEquals("42", firstRun().getText());

      info().setTitle(null);
      assertEquals(TextRun.DEFAULT_NULL_TEXT, firstRun().getText());

      info().setRichTitle(title(new TextRun("title", "Revenue")));
      info().setTitle("42");
      assertEquals("42", firstRun().getText());

      info().setTitle(null);
      assertEquals("Umsatz", firstRun().getText(), "a literal run falls back to its design text");

      info().setRichTitle(title(new TextRun("title", "Revenue")));
      info().setTitle("Revenue");
      assertEquals("Umsatz", firstRun().getText());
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

   // a badge titled by its own value: red and the word Hot above zero
   private static BadgeRun hotBadge(String value) {
      BadgeRun badge = new BadgeRun("title", value);
      badge.setShowStateWord(true);
      RunHighlight rule = RichTitleRuleFixtures.rule(
         "Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, 0.0);
      rule.setRunForeground(RunColor.fixed(Color.RED));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      badge.setHighlightGroup(group);
      return badge;
   }

   private void script(String script) {
      ChartVSAssemblyInfo info = info();
      info.setScript(script);
      info.setScriptEnabled(true);
   }

   private ResolvedRun firstRun() {
      ResolvedRichTitle resolved = info().resolveRichTitle(1000, false);
      assertNotNull(resolved, "premise: the chart draws a rich title");
      return resolved.getCells().get(0).getLines().get(0).getRuns().get(0);
   }

   private ViewsheetSandbox box() {
      return composer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
   }

   private inetsoft.uql.viewsheet.ViewsheetInfo ids() {
      return composer.getRuntimeViewsheet().getViewsheet().getViewsheetInfo();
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
   private String getterKey;
   private Object previousGetter;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String RED = "#ff0000";
   private static final String BUNDLE = "inetsoft/uql/viewsheet/internal/richtitle/RichTitleTestBundle";
}
