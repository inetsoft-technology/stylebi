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

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.graph.SeriesNames;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.sql.Timestamp;
import java.util.*;

import static inetsoft.report.composition.execution.PeriodChartFixture.*;
import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.title;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The comparison runs of a measure that the viewer chooses with an input.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
               DcInMemoryViewsheetFixture.Config.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class ChartDateComparisonDynamicMeasureTest {
   @BeforeEach
   void setUp() {
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      Tool.getUserMessage();
      fixture.tearDown();
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void theRunsFollowTheChosenColumn(boolean several) throws Exception {
      input("Pick", "Amount");
      open(several ? new String[] { "Max(Amount)", "Average($(Pick))", SUM } :
              new String[] { "Average($(Pick))" });
      addRuns(several ? 1 : 0);
      assertEquals("12 | 4", view());

      pick("Pick", "Profit");
      assertEquals("-5500 | -0.7857", view());

      pick("Pick", "Amount");
      assertEquals("12 | 4", view());
   }

   @Test
   void theRunsFollowTheChosenAggregate() throws Exception {
      input("Agg", "Average");
      open(SUM, "$(Agg)(Profit)");
      addRuns(1);
      assertEquals("-5500 | -0.7857", view());

      pick("Agg", "Sum");
      assertEquals("-4000 | -0.5714", view());
   }

   // a value such as Average(Profit) also chooses the aggregate
   @Test
   void theRunsFollowAValueWithItsOwnAggregate() throws Exception {
      input("Pick", "Amount");
      open("Sum($(Pick))");
      addRuns(0);
      assertEquals("27 | 9", view());

      pick("Pick", "Average(Profit)");
      assertEquals("-5500 | -0.7857", view());
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void theRunsFollowAnExpressionAlsoWhenSaved(boolean saved) throws Exception {
      input("Pick", "Amount");
      open("Sum(" + EXPRESSION + ")", "Average(Amount)");
      addRuns(0);

      if(saved) {
         saveAndOpen();
      }

      assertEquals("27 | 9", view());

      pick("Pick", "Profit");
      assertEquals("-4000 | -0.5714", view());
   }

   @ParameterizedTest
   @ValueSource(strings = { "\n", "\r\n", "  \n", "\n\n\t\r\n ", " " })
   void aSavedExpressionKeepsItsRunsWhateverItEndsWith(String end) throws Exception {
      input("Pick", "Amount");
      input("Agg", "Average");
      open("Sum(=Pick.selectedObject" + end + ")", "Sum(Profit)");
      addRuns(0);
      assertEquals("27 | 9", view());
      saveAndOpen();
      assertEquals("27 | 9", view());

      measure(1).setFormulaValue("=Agg.selectedObject" + end);
      sheet.box().resetDataMap(CHART);
      addRuns(1);
      assertEquals("-5500 | -0.7857", view());
      saveAndOpen();
      assertEquals("-5500 | -0.7857", view());
   }

   private void saveAndOpen() throws Exception {
      ChartVSAssembly restored = new ChartVSAssembly(sheet.vs(), CHART);
      StringWriter buffer = new StringWriter();
      PrintWriter writer = new PrintWriter(buffer);
      chart().writeXML(writer);
      writer.flush();
      restored.parseXML(
         Tool.parseXML(new StringReader(buffer.toString())).getDocumentElement());
      restored.getChartInfo().setDateComparisonInfo(dc());
      sheet.vs().removeAssembly(CHART);
      sheet.vs().addAssembly(restored);
      sheet.box().resetDataMap(CHART);
   }

   @ParameterizedTest
   @ValueSource(strings = { "Average($(Pick))", "$(Pick)(Amount)", "Sum(" + EXPRESSION + ")" })
   void theRunsFollowARenamedInput(String measure) throws Exception {
      boolean aggregate = measure.startsWith("$");
      input("Pick", aggregate ? "Sum" : "Amount");
      open("Max(Amount)", measure);
      TextRun[] runs = addRuns(1);
      // names a chart's column, not the input
      TextRun fixed = new TextRun("r3", "=this.dateComparison.change('Max(Pick)')");
      chart().getChartInfo().getRichTitle().getCells().get(0).getRuns().add(fixed);
      String before = view();

      assertTrue(sheet.vs().renameAssembly("Pick", "It's"));
      String name = SeriesNames.dynamicName(measure(1));
      assertFalse(name.contains("Pick"), name);
      assertEquals(DateComparisonExpressions.changeValue(name), runs[0].getValue().getDValue());
      assertEquals(DateComparisonExpressions.percentChangeValue(name),
                   runs[1].getValue().getDValue());
      assertEquals("=this.dateComparison.change('Max(Pick)')", fixed.getValue().getDValue());

      if(!measure.contains("=")) {
         assertEquals(before, view());
         pick("It's", aggregate ? "Average" : "Profit");
         assertNotEquals(before, view());
         assertFalse(view().contains("null"));
      }
   }

   @Test
   void twoInputsWithTheSameValueStayApart() throws Exception {
      input("Pick", "Amount");
      input("Other", "Amount");
      open("Sum($(Pick))", "Sum($(Other))", SUM);
      addRuns(1);
      assertEquals("27 | 9", view());

      pick("Pick", "Profit");
      assertEquals("27 | 9", view());

      pick("Other", "Profit");
      pick("Pick", "Amount");
      assertEquals("-4000 | -0.5714", view());
   }

   @Test
   void aRuntimeNameWrittenByHandWorksWhileItIsChosen() throws Exception {
      input("Pick", "Amount");
      open("Average($(Pick))");
      addRuns(AVERAGE);
      assertEquals("12 | 4", view());

      pick("Pick", "Profit");
      assertEquals("null | null", view());
   }

   @Test
   void noChosenMeasureHidesTheRuns() throws Exception {
      input("Pick", "Amount");
      open(SUM, "Average($(Pick))");
      addRuns(1);
      view();

      pick("Pick", null);
      assertEquals("null | null", view());
   }

   // the binding changes without a reset, as the chart's own data allows
   @ParameterizedTest
   @ValueSource(strings = { SUM, AVERAGE })
   void theKeptValuesNoticeAnotherDateColumn(String measure) throws Exception {
      open(measure);
      addRuns(measure);
      String before = view();

      VSChartDimensionRef dim = (VSChartDimensionRef) chart().getVSChartInfo().getXField(0);
      ColumnRef column = new ColumnRef(new AttributeRef(null, "Shipped"));
      column.setDataType(XSchema.TIME_INSTANT);
      dim.setDataRef(column);
      dim.setGroupColumnValue("Shipped");
      String after = view();
      assertNotEquals(before, after);

      sheet.box().resetDataMap(CHART);
      assertEquals(view(), after);
   }

   private void open(String... measures) {
      addChart(sheet().vs(), sheet().source(), CHART, dc(), XConstants.MONTH_DATE_GROUP, measures);
      VSChartInfo info = chart().getVSChartInfo();

      // the fixture splits a name at its first bracket
      for(int i = 0; i < measures.length; i++) {
         if(measures[i].startsWith("$(")) {
            int open = measures[i].lastIndexOf('(');
            measure(i).setFormulaValue(measures[i].substring(0, open));
            measure(i).setColumnValue(measures[i].substring(open + 1, measures[i].length() - 1));
         }
      }

      assertEquals(measures.length, info.getYFieldCount());
   }

   private DcInMemoryViewsheetFixture.RuntimeSheet sheet() {
      if(sheet == null) {
         try {
            sheet = fixture.openRuntime(
               new String[] { "When", "Shipped", "Amount", "Profit" },
               new String[] { XSchema.TIME_INSTANT, XSchema.TIME_INSTANT, XSchema.INTEGER,
                              XSchema.INTEGER },
               List.of(row("2021-08-05", "2021-05-05", 10, 1000),
                       row("2021-08-06", "2021-08-06", 20, 2000),
                       row("2021-05-06", "2021-08-05", 3, 7000)));
         }
         catch(Exception ex) {
            throw new RuntimeException(ex);
         }
      }

      return sheet;
   }

   private static Object[] row(String when, String shipped, int amount, int profit) {
      return new Object[] { Timestamp.valueOf(when + " 10:00:00"),
                            Timestamp.valueOf(shipped + " 10:00:00"), amount, profit };
   }

   private static DateComparisonInfo dc() {
      DateComparisonInfo dc =
         standard("Q-all-gM", "2021-08-17", false, true, DateComparisonInfo.CHANGE, 1);
      return dc;
   }

   private void input(String name, String value) {
      RadioButtonVSAssembly radio = new RadioButtonVSAssembly(sheet().vs(), name);
      sheet.vs().addAssembly(radio);
      radio.setSelectedObject(value);
   }

   // as a viewer does
   private void pick(String name, String value) throws Exception {
      int hint = ((RadioButtonVSAssembly) sheet.vs().getAssembly(name)).setSelectedObject(value);
      ViewsheetSandbox box = sheet.box();
      box.lockWrite();

      try {
         box.processChange(name, hint, new ChangedAssemblyList(true));
      }
      finally {
         box.unlockWrite();
      }
   }

   private ChartVSAssembly chart() {
      return (ChartVSAssembly) sheet.vs().getAssembly(CHART);
   }

   private VSChartAggregateRef measure(int index) {
      return (VSChartAggregateRef) chart().getVSChartInfo().getYField(index);
   }

   // as the dialog adds them
   private TextRun[] addRuns(int measure) {
      return addRuns(SeriesNames.comparedName(measure(measure)));
   }

   private TextRun[] addRuns(String name) {
      TextRun[] runs = {
         new TextRun("r1", DateComparisonExpressions.changeValue(name)),
         new TextRun("r2", DateComparisonExpressions.percentChangeValue(name)) };
      chart().getChartInfo().setRichTitle(title(runs));
      return runs;
   }

   private String view() throws Exception {
      sheet.box().executeView(CHART, true);
      sheet.box().getVGraphPair(CHART);
      List<String> values = new ArrayList<>();

      for(TitleRun run : chart().getChartInfo().getRichTitle().getRuns().subList(0, 2)) {
         Object value = ((TextRun) run).getValue().getRValue();
         values.add(value == null ? "null" : text(((Number) value).doubleValue()));
      }

      return String.join(" | ", values);
   }

   private static final String EXPRESSION =
      "=Pick.selectedObject == 'Profit' ?\r\n   \"Profit\" : // $(x), \\\\ )\n   'Amount'";
   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private DcInMemoryViewsheetFixture.RuntimeSheet sheet;
}
