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
package inetsoft.uql.viewsheet.internal.kpicard;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.internal.table.PresenterRef;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.model.VSTextModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.write;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Texts that are not a card, and objects with a rich title, are saved and sent to the browser as
 * before there were cards. The files were written by the code of that time.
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
class NormalTextUnchangedTest {
   @Test
   void classicTexts() throws Exception {
      check("texts-classic.txt", texts(null));
   }

   @Test
   void lightTexts() throws Exception {
      check("texts-light.txt", texts(VizMark.MODERN_LIGHT));
   }

   @Test
   void darkTexts() throws Exception {
      check("texts-dark.txt", texts(VizMark.MODERN_DARK));
   }

   @Test
   void titledObjects() throws Exception {
      StringBuilder out = new StringBuilder();
      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      complete(chart, "chart");
      chart.setRichTitle(title());
      chart.setFooter(title());
      append(out, "chart", write(chart));
      TableVSAssemblyInfo table = new TableVSAssemblyInfo();
      complete(table, "table");
      table.setRichTitle(title());
      append(out, "table", write(table));
      check("titles.txt", out.toString());
   }

   private static void complete(VSAssemblyInfo info, String name) {
      info.setName(name);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.initDefaultFormat();
   }

   // every kind of run
   private static RichTitle title() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.END));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell first = new TitleCell(0, 0);
      TextRun value = new TextRun("title", "=1 + 1");
      value.setValueRun(true);
      value.setFont(new Font("Arial", Font.BOLD, 20));
      first.getRuns().add(value);
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.AUTO);
      symbol.setDriver("5");
      symbol.setHighlightGroup(Polarity.HIGHER_BETTER.seededRules());
      first.getRuns().add(symbol);
      TitleCell second = new TitleCell(0, 1);
      second.getRuns().add(new BadgeRun("r2", "new"));
      second.getRuns().add(new KeyRun("r3"));
      second.getRuns().add(new ProgressRun("r4", "3", "4"));
      title.getCells().addAll(List.of(first, second));
      return title;
   }

   private String texts(VizMark mark) throws Exception {
      StringBuilder out = new StringBuilder();

      for(String kind : List.of("default", "bound", "parameter", "expression", "highlighted",
                                "auto size", "url", "presenter", "author"))
      {
         String xml = null;

         for(RuntimeViewsheetExtension sheet : List.of(viewer, composer)) {
            RuntimeViewsheet rvs = sheet.getRuntimeViewsheet();
            ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
            TextVSAssembly text = text(rvs.getViewsheet(), kind, mark);

            if(xml == null) {
               xml = write(text.getVSAssemblyInfo());
               append(out, kind + " design", xml);
            }

            box.executeOutput(text.getAssemblyEntry());
            box.executeView(text.getName(), true);
            TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
            info.setDisplayText(info.getText());
            String place = rvs.isRuntime() ? " viewer" : " composer";

            if(rvs.isRuntime()) {
               append(out, kind + place + " saved", write(info));
            }

            // the line height is measured with the fonts of the machine
            append(out, kind + place, new ObjectMapper().writeValueAsString(
               new VSTextModel(text, rvs)).replaceAll("\"(genTime|lineHeight)\":[\\d.]+",
                                                     "\"$1\":0"));
         }
      }

      return out.toString();
   }

   private static TextVSAssembly text(Viewsheet vs, String kind, VizMark mark) {
      if(vs.getAssembly("p") == null) {
         TextInputVSAssembly input = new TextInputVSAssembly(vs, "p");
         input.setSelectedObject("hello");
         vs.addAssembly(input);
      }

      TextVSAssembly text = new TextVSAssembly(vs, "Text" + kind.replace(" ", ""));
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(mark);
      info.initDefaultFormat();
      info.setPixelOffset(new Point(10, 20));
      info.setPixelSize(new Dimension(150, 40));
      vs.addAssembly(text);
      VSFormat format = info.getFormat().getUserDefinedFormat();

      switch(kind) {
      case "bound":
         bind(vs, info);
         break;
      case "parameter":
         info.setTextValue("$(p)");
         break;
      case "expression":
         info.setTextValue("='New ' + 1");
         break;
      case "highlighted":
         bind(vs, info);
         info.setHighlightGroup(highlight());
         break;
      case "auto size":
         info.setTextValue("a\nb");
         info.setAutoSizeValue(true);
         info.setShadowValue(true);
         break;
      case "url":
         info.setTextValue("https://example.com");
         info.setUrlValue(true);
         break;
      case "presenter":
         bind(vs, info);
         format.setPresenterValue(new PresenterRef("inetsoft.report.painter.BarPresenter"));
         break;
      case "author":
         bind(vs, info);
         info.setPadding(new Insets(1, 2, 3, 4));
         format.setFontValue(new Font("Arial", Font.ITALIC, 14));
         format.setForegroundValue("#102030");
         format.setBackgroundValue("#ffeedd");
         format.setAlphaValue(40);
         format.setBordersValue(new Insets(1, 0, 4097, 0));
         format.setRoundCornerValue(20);
         format.setFormatValue(XConstants.DECIMAL_FORMAT);
         format.setFormatExtentValue("$#,##0");
         break;
      default:
         break;
      }

      return text;
   }

   private static void bind(Viewsheet vs, TextVSAssemblyInfo info) {
      ChartVSAssembly chart = (ChartVSAssembly) vs.getAssembly("Chart1");
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setType(SourceInfo.ASSET);
      binding.setTableName(chart.getTableName());
      binding.setColumnValue(chart.getVSChartInfo().getYField(0).getName());
      binding.setAggregateValue("Sum");
      info.setScalarBindingInfo(binding);
   }

   private static HighlightGroup highlight() {
      Condition condition = new Condition(XSchema.DOUBLE);
      condition.setOperation(XCondition.GREATER_THAN);
      condition.addValue(-1d);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef(null, "value"), condition, 0));
      TextHighlight highlight = new TextHighlight();
      highlight.setName("Hot");
      highlight.setForeground(Color.RED);
      highlight.setBackground(Color.YELLOW);
      highlight.setConditionGroup(list);
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("Hot", highlight);
      return group;
   }

   private static void append(StringBuilder out, String name, String content) {
      out.append("### ").append(name).append('\n')
         .append(content.replace("\r", "").strip()).append('\n');
   }

   private static void check(String file, String actual) throws Exception {
      String expected;

      try(InputStream in = NormalTextUnchangedTest.class.getResourceAsStream(file)) {
         expected = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
      }

      String[] sections = expected.split("(?m)^### ");
      String[] found = actual.split("(?m)^### ");

      for(int i = 0; i < Math.min(sections.length, found.length); i++) {
         assertEquals(sections[i], found[i], file);
      }

      assertEquals(sections.length, found.length);
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = new RuntimeViewsheetExtension(open(true));
   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(open(false));

   private static OpenViewsheetEvent open(boolean viewer) {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^TEST_GraphRender");
      event.setViewer(viewer);
      return event;
   }
}
