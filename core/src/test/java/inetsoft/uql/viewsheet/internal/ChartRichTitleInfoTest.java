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
package inetsoft.uql.viewsheet.internal;

import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ChartRichTitleInfoTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   private ChartVSAssemblyInfo marked() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
      return info;
   }

   private ChartVSAssemblyInfo unmarked() {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.initDefaultFormat();
      return info;
   }

   @Test
   void activeOnlyWhenMarked() throws Exception {
      ChartVSAssemblyInfo marked = marked();
      marked.setRichTitle(RichTitleFixtures.pattern("B"));
      assertTrue(marked.isRichTitleActive());

      ChartVSAssemblyInfo plain = unmarked();
      plain.setRichTitle(RichTitleFixtures.pattern("B"));
      assertFalse(plain.isRichTitleActive());

      assertFalse(marked().isRichTitleActive());
   }

   @Test
   void getTitleIsTheOneLineTextMarkedOrNot() throws Exception {
      ChartVSAssemblyInfo marked = marked();
      marked.setRichTitle(RichTitleFixtures.pattern("B"));
      ChartVSAssemblyInfo plain = unmarked();
      plain.setRichTitle(RichTitleFixtures.pattern("B"));

      String expected = "Orders by Region \u00b7 Updated 9:40 AM \u00b7 " +
         "North 12,480   South 9,115   West 20,307 \u00b7 Total 41,902";
      assertEquals(expected, marked.getTitle());
      assertEquals(expected, plain.getTitle());
      assertEquals("Chart", marked.getTitleValue());
   }

   @Test
   void aChartWithoutARichTitleWritesTheSameXml() throws Exception {
      ChartVSAssemblyInfo info = marked();
      String before = write(info);

      info.setRichTitle(RichTitleFixtures.pattern("A"));
      info.setRichTitle(null);
      String after = write(info);

      assertEquals(before, after);
      assertFalse(before.contains("richTitle"));
   }

   @Test
   void aChartsRichTitleRoundTrips() throws Exception {
      ChartVSAssemblyInfo info = marked();
      info.setRichTitle(RichTitleFixtures.pattern("C"));

      Document doc = Tool.parseXML(new StringReader(write(info)));
      ChartVSAssemblyInfo parsed = new ChartVSAssemblyInfo();
      parsed.parseXML(doc.getDocumentElement());

      RichTitle rich = parsed.getRichTitle();
      assertNotNull(rich);
      assertEquals(RichTitleFixtures.pattern("C"), rich);
   }

   @Test
   void aRunRulesVariableJoinsTheChartsVariables() throws Exception {
      ChartVSAssembly plain = new ChartVSAssembly();
      String[] before = names(plain.getAllVariables());
      assertEquals(0, before.length);

      ChartVSAssembly chart = new ChartVSAssembly();
      chart.getChartInfo().setVizMark(VizMark.MODERN_LIGHT);
      assertArrayEquals(before, names(chart.getAllVariables()));

      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun("r1", "x");
      run.setDriver("1");
      RunHighlightGroup group = new RunHighlightGroup();
      RunHighlight rule = RichTitleRuleFixtures.rule(
         "Over", XSchema.DOUBLE, XCondition.GREATER_THAN, new UserVariable("limit"));
      group.addHighlight(rule.getName(), rule);
      run.setHighlightGroup(group);
      cell.getRuns().add(run);
      title.getCells().add(cell);
      chart.getChartInfo().setRichTitle(title);

      String[] after = names(chart.getAllVariables());
      assertEquals(before.length + 1, after.length);
      assertTrue(Arrays.asList(after).contains("limit"));

      chart.getChartInfo().setRichTitle(null);
      assertArrayEquals(before, names(chart.getAllVariables()));
   }

   private static String[] names(UserVariable[] vars) {
      return Arrays.stream(vars).map(UserVariable::getName).toArray(String[]::new);
   }
   private static String write(ChartVSAssemblyInfo info) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      info.writeXML(writer);
      writer.flush();
      return buf.toString();
   }
}
