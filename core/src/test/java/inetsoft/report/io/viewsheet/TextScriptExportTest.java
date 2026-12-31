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
package inetsoft.report.io.viewsheet;

import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * What an export writes for a text whose script reads and writes its own text, and what the open
 * dashboard shows afterwards. The expected texts were recorded without cards in the product.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class TextScriptExportTest {
   // the first file has the text the open dashboard shows, and the file counts there as a run
   @ParameterizedTest
   @ValueSource(strings = { "text = text + '!'", "text = text + '!'; alignment = 2;" })
   void aScriptThatAppendsToTheText(String script) throws Exception {
      check(script, "New MRR", """
         live New MRR!
         file New MRR!
         live New MRR!!
         file New MRR!!!
         live New MRR!!
         view New MRR!!!""");
   }

   // the value of an unbound text is its own text
   @Test
   void aScriptThatFormatsItsOwnText() throws Exception {
      check("text = formatNumber(Number(value)*100,'0.0')+'%'", "0", """
         live 0.0%
         file 0.0%
         live NaN%
         file NaN%
         live NaN%
         view NaN%""");
   }

   @Test
   void aScriptThatFormatsTheBoundValue() throws Exception {
      check("text = formatNumber(Number(value)*100,'0.0')+'%'", null, """
         live 1765685400.0%
         file 1765685400.0%
         live 1765685400.0%
         file 1765685400.0%
         live 1765685400.0%
         view 1765685400.0%""");
   }

   private void check(String script, String value, String expected) throws Exception {
      Viewsheet vs = chart.vs();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      text.initDefaultFormat();

      if(value != null) {
         text.setTextValue(value);
      }
      else {
         ScalarBindingInfo binding = new ScalarBindingInfo();
         binding.setType(SourceInfo.ASSET);
         binding.setTableName(chart.chart().getTableName());
         binding.setColumnValue(chart.chart().getVSChartInfo().getYField(0).getName());
         binding.setAggregateValue("Sum");
         info.setScalarBindingInfo(binding);
      }

      info.setScript(script);
      info.setScriptEnabled(true);
      vs.addAssembly(text);
      // as in a dashboard that was just opened: the script has run once
      chart.box().executeOutput(text.getAssemblyEntry());
      info.resetRuntimeValues();
      chart.view("Text1");
      StringBuilder seen = new StringBuilder("live " + text.getText());

      for(int i = 0; i < 2; i++) {
         seen.append("\nfile ").append(export()).append("\nlive ").append(text.getText());
      }

      chart.view("Text1");
      seen.append("\nview ").append(text.getText());
      assertEquals(expected, seen.toString());
   }

   // the text a format gets to write
   private String export() throws Exception {
      List<String> written = new ArrayList<>();
      AbstractVSExporter exporter = mock(
         AbstractVSExporter.class,
         withSettings().useConstructor().defaultAnswer(CALLS_REAL_METHODS));
      doAnswer(call -> written.add(call.getArgument(1, TextVSAssembly.class).getText()))
         .when(exporter).writeText(any(VariableTable.class), any(TextVSAssembly.class));
      exporter.setSandbox(chart.box());
      exporter.setAssetEntry(chart.rvs().getEntry());
      exporter.setRuntimeViewsheet(chart.rvs());
      exporter.setMatchLayout(true);
      exporter.export(chart.box(), "Current View", 0, null);
      return String.join(", ", written);
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
}
