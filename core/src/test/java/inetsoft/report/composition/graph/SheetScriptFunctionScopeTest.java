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
package inetsoft.report.composition.graph;

import inetsoft.graph.VGraph;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.guide.legend.Legend;
import inetsoft.graph.guide.legend.LegendGroup;
import inetsoft.graph.guide.legend.LegendItem;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.filter.DefaultComparer;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameWrapper;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A function declared in the onInit script of a sheet and called by the script of a chart reads
 * the vars that chart script declared, as it did on the previous script engine.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("core")
@Tag("integration")
class SheetScriptFunctionScopeTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      SreeEnv.setProperty("viewsheet.density", null);
   }

   // a function the sheet's onInit script declares, called by a chart script, reads a var the
   // chart script declared as it did on Rhino (a var is a property of the executing scope there)
   @Test
   void aSheetFunctionReadsAVarOfTheCallingChartScript() throws Exception {
      String init = "function f() { return typeof metricData == 'undefined' ? -1 : metricData; }";
      assertEquals(1, forms(init, "var metricData = 5; if(f() === 5) graph.addForm(new RectForm());"));
   }

   @Test
   void aSheetFunctionSeesTheVarChangedAfterTheCall() throws Exception {
      String init = "function f() { return typeof metricData == 'undefined' ? -1 : metricData; }";
      assertEquals(1, forms(init, "var metricData = 5; metricData = 7; if(f() === 7) graph.addForm(new RectForm());"));
   }

   // the var of the calling script must not shadow a global the declaring script defined, whatever
   // its value (each case adds a form only if the function returns exactly the declared value)
   @Test
   void aCallerVarDoesNotShadowAnOnInitGlobal() throws Exception {
      assertDeclaringValueWins("var n = 1;", "1");
   }

   @Test
   void aCallerVarDoesNotShadowAnOnInitNull() throws Exception {
      assertDeclaringValueWins("var n = null;", "null");
   }

   @Test
   void aCallerVarDoesNotShadowAnOnInitZero() throws Exception {
      assertDeclaringValueWins("var n = 0;", "0");
   }

   @Test
   void aCallerVarDoesNotShadowAnOnInitFalse() throws Exception {
      assertDeclaringValueWins("var n = false;", "false");
   }

   @Test
   void aCallerVarDoesNotShadowAnOnInitEmptyString() throws Exception {
      assertDeclaringValueWins("var n = '';", "''");
   }

   @Test
   void aCallerVarDoesNotShadowAGlobalAssignedAfterTheFunction() throws Exception {
      assertDeclaringValueWins("function g() { return n; } var n = 1;", "1");
   }

   // the function's own var is lexical in JS, so this documents the rule
   @Test
   void aCallerVarDoesNotShadowAVarTheFunctionDeclares() throws Exception {
      String init = "function f() { var n = 1; return n; }";
      assertEquals(1, forms(init, "var n = 99; if(f() === 1) graph.addForm(new RectForm());"));
   }

   // a sheet function called from a chart script that declares no such var finds none
   @Test
   void aVarOfAnotherChartScriptIsNotVisible() throws Exception {
      String init = "function f() { return typeof metricData == 'undefined' ? -1 : metricData; }";
      assertEquals(1, forms(init, "if(f() === -1) graph.addForm(new RectForm());"));
   }

   private void assertDeclaringValueWins(String declaration, String expected) throws Exception {
      String init = declaration + " function f() { return n; }";
      assertEquals(1, forms(init, "var n = 99; if(f() === " + expected +
                                  ") graph.addForm(new RectForm());"));
   }

   private int forms(String init, String chartScript) throws Exception {
      ViewsheetSandbox box = composer.getRuntimeViewsheet().getViewsheetSandbox().orElseThrow();
      box.getViewsheet().getViewsheetInfo().setOnInit(init);
      addChart(box, chartScript);
      VGraphPair pair = box.getVGraphPair(CHART, true, null);
      assertFalse(pair.isFailed(), () -> String.valueOf(pair.getFailure()));
      return pair.getRealSizeVGraph().getEGraph().getFormCount();
   }

   // a funnel of Sum(wind) by storm type, coloured by the type
   private static ChartVSAssemblyInfo addChart(ViewsheetSandbox box, String script)
   {
      Viewsheet vs = box.getViewsheet();
      SourceInfo source =
         (SourceInfo) ((TableVSAssembly) vs.getAssembly(TABLE)).getSourceInfo().clone();
      ChartVSAssembly chart = new ChartVSAssembly(vs, CHART);
      chart.setSourceInfo(source);
      VSChartInfo cinfo = chart.getVSChartInfo();

      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("wind");
      agg.setFormulaValue("Sum");
      cinfo.addXField(agg);
      cinfo.addYField(dim("type"));

      VSAestheticRef colorRef = new VSAestheticRef();
      colorRef.setDataRef(dim("type"));
      colorRef.setVisualFrameWrapper(new CategoricalColorFrameWrapper());
      cinfo.setColorField(colorRef);
      cinfo.setChartType(GraphTypes.CHART_FUNNEL);

      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
            info.setScript(script);
      info.setScriptEnabled(script != null);
      info.initDefaultFormat();
      vs.addAssembly(chart);
      return info;
   }

   private static VSChartDimensionRef dim(String col) {
      VSChartDimensionRef dim = new VSChartDimensionRef(new ColumnRef(new AttributeRef(null, col)));
      dim.setGroupColumnValue(col);
      dim.setOrder(XConstants.SORT_ASC);
      return dim;
   }

   private static OpenViewsheetEvent openViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(false);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(openViewsheetEvent());

   private static final String TABLE = "TableView1";
   private static final String CHART = "ChartScopeProbe";
}
