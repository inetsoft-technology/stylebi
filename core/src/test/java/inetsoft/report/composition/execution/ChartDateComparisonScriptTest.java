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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.script.viewsheet.*;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.XConstants;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.util.script.graal.ScriptScope;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static inetsoft.report.composition.execution.PeriodChartFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A chart's dateComparison object in scripts of the dashboard.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
               DcInMemoryViewsheetFixture.Config.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartDateComparisonScriptTest {
   @BeforeEach
   void setUp() throws Exception {
      locale = Locale.getDefault();
      fixture.setUp();
      box = fixture.open(
         standard("Q-all-gM", "2021-08-17", false, true, DateComparisonInfo.CHANGE, 1),
         XConstants.MONTH_DATE_GROUP, SUM, AVERAGE);
      ThreadContext.setLocale(Locale.US);
      box.getVGraphPair(CHART);
      logger = (Logger) LoggerFactory.getLogger(ChartDateComparisonScriptable.class);
      log.start();
      logger.addAppender(log);
   }

   @AfterEach
   void tearDown() {
      logger.detachAppender(log);
      ThreadContext.setLocale(null);
      Locale.setDefault(locale);
      Tool.getUserMessage();
      fixture.tearDown();
   }

   @Test
   void theChartsOwnScriptReadsIt() throws Exception {
      assertEquals("vs Q2", eval("dateComparison.label()"));
      assertEquals("vs Q2", eval("this.dateComparison.label()"));
      assertEquals(510.0, number("dateComparison.change('Sum(Amount)')"));
      assertEquals(1.02, number("dateComparison.percentChange('Sum(Amount)')"), 1e-9);
      assertEquals(-82.5, number("dateComparison.change('Average(Amount)')"), 1e-9);
      assertEquals("string number number", eval(
         "typeof dateComparison.label() + ' ' + typeof dateComparison.change() + ' ' + " +
         "typeof dateComparison.percentChange()"));
   }

   @Test
   void anotherComponentsScriptReadsIt() throws Exception {
      addText("Text1");
      assertEquals("vs Q2", box.getScope().execute("Chart1.dateComparison.label()", "Text1"));
      assertEquals(510.0, ((Number) box.getScope().execute(
         "Chart1.dateComparison.change('Sum(Amount)')", "Text1")).doubleValue());
   }

   @Test
   void noMeasureIsTheFirstOne() throws Exception {
      assertEquals(510.0, number("dateComparison.change()"));
      assertEquals(1.02, number("dateComparison.percentChange()"), 1e-9);
      assertTrue(log.list.isEmpty());
   }

   @Test
   void anUnknownMeasureIsNullAndWarnsOnce() throws Exception {
      for(int i = 0; i < 3; i++) {
         assertNull(eval("dateComparison.change('Sum(Nothing)')"));
         assertNull(eval("dateComparison.percentChange('Sum(Nothing)')"));
      }

      List<ILoggingEvent> warnings =
         log.list.stream().filter(e -> e.getLevel() == Level.WARN).toList();
      assertEquals(1, warnings.size(), warnings.toString());
      assertEquals("Chart1 has no measure named Sum(Nothing) to compare",
                   warnings.get(0).getFormattedMessage());
   }

   @Test
   void nothingToCompareIsNull() throws Exception {
      fixture.chart().getChartInfo().setDateComparisonInfo(null);
      box.resetDataMap(CHART);
      box.executeView(CHART, true);

      assertEquals("null null null", eval(
         "dateComparison.label() + ' ' + dateComparison.change('Sum(Amount)') + ' ' + " +
         "dateComparison.percentChange('Sum(Nothing)')"));
      assertTrue(log.list.isEmpty(), "the comparison is off, not the name wrong");
   }

   @Test
   void theLabelIsInTheLanguageOfTheViewer() throws Exception {
      fixture.chart().getChartInfo().setDateComparisonInfo(
         custom(DateComparisonInfo.VALUE, "2020-08-01..2020-08-17", "2021-08-01..2021-08-17"));
      box.resetDataMap(CHART);
      box.executeView(CHART, true);
      assertEquals("vs Aug 1, 2020 – Aug 17, 2020", eval("dateComparison.label()"));

      ThreadContext.setLocale(Locale.FRANCE);
      assertEquals("vs ao\u00fbt 1, 2020 \u2013 ao\u00fbt 17, 2020", eval("dateComparison.label()"),
                   "the month names of the viewer, not of the server");
   }

   @ParameterizedTest
   @ValueSource(strings = { "var dateComparison = 6", "dateComparison = 6",
                            "this.dateComparison = 6", "Chart1.dateComparison = 6",
                            "let dateComparison = 6",
                            "var dateComparison = 5; dateComparison = dateComparison + 1" })
   void aScriptReadsItsOwnValueOfThatName(String write) throws Exception {
      Set<Object> members = members();
      Object data = box.getData(CHART);

      assertEquals(6, number(write + "; dateComparison"));
      assertEquals(6, number("dateComparison"), "a later script of the chart");
      assertEquals(members, members());
      assertSame(data, box.getData(CHART));

      box.resetAll(new ChangedAssemblyList());
      assertEquals(6, number("dateComparison"), "after a refresh");

      box.resetRuntime();
      assertEquals("vs Q2", eval("dateComparison.label()"));
   }

   @ParameterizedTest
   @ValueSource(strings = { "var dateComparison = 6", "dateComparison = 6",
                            "this.dateComparison = 6" })
   void aWrittenValueStaysInItsChart(String write) throws Exception {
      DateComparisonInfo dc =
         standard("Q-all-gM", "2021-08-17", false, true, DateComparisonInfo.CHANGE, 1);
      fixture.addChart("Chart2", dc, XConstants.MONTH_DATE_GROUP, SUM);
      box.getVGraphPair("Chart2");
      eval(write);
      assertEquals("vs Q2", box.getScope().execute("dateComparison.label()", "Chart2"));
      assertEquals("vs Q2", box.getScope().execute("this.dateComparison.label()", "Chart2"));
   }

   @ParameterizedTest
   @ValueSource(strings = { "dateComparison.label = 5", "delete dateComparison.label" })
   void theFunctionsCannotBeReplaced(String write) throws Exception {
      Set<Object> members = members();
      Object data = box.getData(CHART);

      eval(write + "; 1");
      assertEquals("vs Q2", eval("dateComparison.label()"));
      assertEquals(510.0, number("this.dateComparison.change('Sum(Amount)')"));
      assertEquals(members, members());
      assertSame(data, box.getData(CHART));
   }

   @Test
   void aFunctionsVariableOfThatNameIsItsOwn() throws Exception {
      assertEquals(5, number("(function() { var dateComparison = 5; return dateComparison; })()"));
      assertEquals("vs Q2", eval("this.dateComparison.label()"));
   }

   // the accepted exception: only the bare name in the chart's own script
   @Test
   void aComponentOfThatNameIsHiddenOnlyInTheChart() throws Exception {
      addText("dateComparison");
      addText("Text1");
      String kind = "typeof dateComparison.label";

      assertEquals("function", eval(kind));
      assertEquals("undefined", box.getScope().execute(kind, "Text1"));
      assertEquals("undefined", eval("typeof viewsheet['dateComparison'].label"));
   }

   @Test
   void onlyAChartHasIt() throws Exception {
      addText("Text1");
      assertEquals("undefined", box.getScope().execute("typeof dateComparison", "Text1"));
      assertEquals("undefined", box.getScope().execute("typeof this.dateComparison", "Text1"));
      assertEquals("undefined", eval("typeof dateComparisons"));
   }

   @Test
   void itIsOneMemberWithThreeFunctions() {
      VSAScriptable chart = box.getScope().getVSAScriptable(CHART);
      assertTrue(chart.hasMember("dateComparison"));
      assertTrue(chart.hasMember("dateComparisonEnabled"));
      assertEquals(1, Arrays.stream(chart.getMemberKeys())
         .filter("dateComparison"::equals).count());

      ScriptScope object = (ScriptScope) chart.getMember("dateComparison");
      assertArrayEquals(new Object[] { "label", "change", "percentChange" },
                        object.getMemberKeys());
      assertFalse(object.hasMember("toString"));
      assertNull(object.getMember("other"));
   }

   private Set<Object> members() {
      return new HashSet<>(Arrays.asList(
         box.getScope().getVSAScriptable(CHART).getMemberKeys()));
   }

   private void addText(String name) {
      fixture.sheet().vs().addAssembly(new TextVSAssembly(fixture.sheet().vs(), name));
   }

   private Object eval(String script) throws Exception {
      return box.getScope().execute(script, CHART);
   }

   private double number(String script) throws Exception {
      return ((Number) eval(script)).doubleValue();
   }

   private final PeriodChartFixture fixture = new PeriodChartFixture();
   private final ListAppender<ILoggingEvent> log = new ListAppender<>();
   private Logger logger;
   private Locale locale;
   private ViewsheetSandbox box;
}
