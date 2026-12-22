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
package inetsoft.uql.viewsheet;

import inetsoft.sree.security.IdentityID;
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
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

import java.awt.Color;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A bookmark keeps the title visibility of a chart with a rich title, and a restore keeps
 * the rich title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ChartVSAssemblyRichTitleStateTest {
   @BeforeEach
   void setUp() {
      principal = ThreadContext.getContextPrincipal();
      info().setVizMark(VizMark.MODERN_LIGHT);
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setContextPrincipal(principal);
   }

   @Test
   void anEmptyRichTitleStillWritesTitleVisible() {
      info().setRichTitle(title(new SymbolRun("title", SymbolShape.INFO)));
      info().setTitleVisibleValue(false);

      assertNull(info().getTitle(), "premise: a symbol has no one-line text");
      assertEquals(1, count(state(false), HIDDEN));
      assertEquals(2, count(state(true), HIDDEN));
   }

   @Test
   void aPlainChartWritesAsBefore() {
      assertNull(info().getRichTitle(), "premise: a plain chart");
      info().setTitleValue("Plain");
      info().setTitleVisibleValue(true);

      assertNotNull(info().getTitle());
      assertEquals(PLAIN_HEAD + "<titleVisible>true</titleVisible>\n" + PLAIN_TAIL,
                   normalized(state(false)));
      assertEquals(PLAIN_RUNTIME_LENGTH + SHOWN_LINES, normalized(state(true)).length());

      info().setTitleValue("");
      info().setTitle(null);

      assertNull(info().getTitle(), "premise: no title");
      assertEquals(PLAIN_HEAD + PLAIN_TAIL, normalized(state(false)));
      assertEquals(PLAIN_RUNTIME_LENGTH, normalized(state(true)).length());
   }

   @Test
   void restoreKeepsTheRichTitleAndMatchesAgain() throws Exception {
      info().setRichTitle(title(hotBadge("5")));
      info().setTitleVisibleValue(false);
      info().setTitleVisible(false);

      VSBookmark bookmark = new VSBookmark("id", new IdentityID("u", null));
      bookmark.addBookmark("b", composer.getRuntimeViewsheet().getViewsheet(),
                           VSBookmarkInfo.PRIVATE, false, true);

      Viewsheet fresh = freshOpen.getRuntimeViewsheet().getViewsheet();
      ChartVSAssembly freshChart = (ChartVSAssembly) fresh.getAssembly(CHART);
      ChartVSAssemblyInfo freshInfo = (ChartVSAssemblyInfo) freshChart.getVSAssemblyInfo();
      assertNotSame(info(), freshInfo, "premise: a fresh open of the sheet");
      freshInfo.setVizMark(VizMark.MODERN_LIGHT);
      freshInfo.setRichTitle(title(hotBadge("5")));
      freshInfo.setTitleVisibleValue(true);
      freshInfo.setTitleVisible(true);

      bookmark.getBookmark("b", fresh);

      assertFalse(freshInfo.isTitleVisible(), "the saved visibility comes back");
      assertEquals(info().getRichTitle(), freshInfo.getRichTitle(), "the rich title stays");

      ResolvedRichTitle before = freshInfo.resolveRichTitle(1000, false);
      assertTrue(before == null || !RED.equals(firstRun(before).getColor()),
                 "no match before the refresh");

      freshInfo.resetRuntimeValues();
      freshOpen.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow()
         .executeView(CHART, true);

      ResolvedRichTitle resolved = freshInfo.resolveRichTitle(1000, false);
      assertNotNull(resolved, "premise: the chart draws a rich title");
      ResolvedRun run = firstRun(resolved);
      assertEquals(RED, run.getColor());
      assertTrue(run.getText().contains("Hot"), run.getText());
   }

   private static String normalized(String text) {
      return text.replace("\r\n", "\n");
   }

   private static ResolvedRun firstRun(ResolvedRichTitle resolved) {
      return resolved.getCells().get(0).getLines().get(0).getRuns().get(0);
   }

   private static int count(String text, String fragment) {
      int count = 0;

      for(int at = text.indexOf(fragment); at >= 0; at = text.indexOf(fragment, at + 1)) {
         count++;
      }

      return count;
   }

   private String state(boolean runtime) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      chart().writeState(writer, runtime);
      writer.flush();
      return out.toString();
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

   private ChartVSAssembly chart() {
      return (ChartVSAssembly) composer.getRuntimeViewsheet().getViewsheet().getAssembly(CHART);
   }

   private ChartVSAssemblyInfo info() {
      return (ChartVSAssemblyInfo) chart().getVSAssemblyInfo();
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension freshOpen = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private Principal principal;

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String RED = "#ff0000";
   private static final String HIDDEN = "<titleVisible>false</titleVisible>";
   // length of the runtime state writeState writes, not of the whole chart info; it includes
   // dataTypeInferred 7 x 25, markerSize 1 x 16 and maxSize 3 x 15
   private static final int PLAIN_RUNTIME_LENGTH = 46446;
   private static final int SHOWN_LINES = 68;
   private static final String PLAIN_HEAD = """
      <assembly class="inetsoft.uql.viewsheet.ChartVSAssembly"><name><![CDATA[Chart1]]></name><formatInfo class="inetsoft.uql.viewsheet.FormatInfo"><aFormat><tableDataPath>
      <level>-1</level>
      <index>0</index>
      <col>false</col>
      <row>true</row>
      <type>32768</type>
      <dataType>string</dataType>
      <path>
      </path>
      </tableDataPath>
      <VSCompositeFormat class="inetsoft.uql.viewsheet.VSCompositeFormat" runtime="false"><defaultFormat><VSFormat class="inetsoft.uql.viewsheet.VSFormat"  alignValue="-1" wrapValue="false" align="9" wrap="false" alphaValue="100" alpha="100" backgroundDefined="false" fgColor="0" hint="0" roundCorner="0">
      <foreground><![CDATA[0]]></foreground>
      </VSFormat></defaultFormat>
      <cssFormat><VSCSSFormat class="inetsoft.uql.viewsheet.VSCSSFormat"  align="-1" wrap="false" alpha="100" cssType="null">
      </VSCSSFormat></cssFormat>
      <userFormat><VSFormat class="inetsoft.uql.viewsheet.VSFormat"  alignValue="-1" wrapValue="false" align="9" wrap="false" alphaValue="100" alpha="100" backgroundDefined="false" fgColor="0" hint="0" roundCorner="0">
      <foreground><![CDATA[0]]></foreground>
      </VSFormat></userFormat>
      </VSCompositeFormat></aFormat></formatInfo><drill_filters>
      </drill_filters>
      """;
   private static final String PLAIN_TAIL = "</assembly>";
}
