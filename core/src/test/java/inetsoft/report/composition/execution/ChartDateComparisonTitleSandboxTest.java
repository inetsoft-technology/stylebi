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
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.XConstants;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.graalvm.polyglot.proxy.ProxyExecutable;
import org.graalvm.polyglot.proxy.ProxyObject;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.util.*;

import static inetsoft.report.composition.execution.PeriodChartFixture.*;
import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.title;
import static org.junit.jupiter.api.Assertions.*;

/**
 * When the sandbox evaluates a rich title that reads the date comparison of its chart. The
 * title reads it through a stand-in for the script object.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
               DcInMemoryViewsheetFixture.Config.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartDateComparisonTitleSandboxTest {
   /** What evaluates the title of a chart first. */
   enum Entry { VIEW, DATA, PLOT, EXPORT, SCHEDULE }

   @BeforeEach
   void setUp() {
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   @ParameterizedTest
   @EnumSource(Entry.class)
   void theTitleReadsAnAppliedComparisonAtOnce(Entry entry) throws Exception {
      open(SUM, AVERAGE);
      TextRun run = run(CHART, "=this.dateComparison.change('" + AVERAGE + "')");

      // as on the first open
      fixture.chart().getChartInfo().clearRuntimeDateComparisonRefs();
      assertFalse(DateComparisonUtil.appliedDateComparison(fixture.chart().getChartInfo()));

      switch(entry) {
      case VIEW -> box.executeView(CHART, true);
      case DATA -> box.getData(CHART);
      case PLOT -> box.getVGraphPair(CHART);
      case EXPORT -> box.getVGraphPair(CHART, true, null, true, 1);
      case SCHEDULE -> box.resetAll(new ChangedAssemblyList());
      }

      assertEquals("-82.5", value(run));
      box.prepareForExport();
      assertEquals("-82.5", value(run), "exported");
      box.getVGraphPair(CHART, true, null, true, 1);
      assertEquals("-82.5", value(run), "exported again");
   }

   @Test
   void theTitleFollowsTheSettings() throws Exception {
      open(SUM);
      TextRun run = run(CHART, "=this.dateComparison.change('" + SUM + "')");
      box.executeView(CHART, true);
      assertEquals("510", value(run));

      fixture.chart().getChartInfo().setDateComparisonInfo(
         standard("M-all-gD", "2021-08-17", true, true, DateComparisonInfo.CHANGE, 1));
      box.resetDataMap(CHART);
      box.executeView(CHART, true);
      assertEquals("320", value(run));

      fixture.chart().getChartInfo().setDateComparisonInfo(null);
      box.resetDataMap(CHART);
      box.executeView(CHART, true);
      assertEquals("missing", value(run));
   }

   // no other title pays for this: the same order, no query
   @ParameterizedTest
   @EnumSource(value = Entry.class, names = { "VIEW", "DATA" })
   void anotherTitleRunsBeforeTheComparisonIsApplied(Entry entry) throws Exception {
      open(AVERAGE);
      List<Boolean> applied = new ArrayList<>();
      box.getScope().getVSAScriptable(CHART).addProperty("probe", (ProxyExecutable) args -> {
         applied.add(DateComparisonUtil.appliedDateComparison(fixture.chart().getChartInfo()));
         return 1;
      });
      run(CHART, "=this.probe()");
      fixture.chart().getChartInfo().clearRuntimeDateComparisonRefs();

      if(entry == Entry.VIEW) {
         box.executeView(CHART, true);
      }
      else {
         box.getData(CHART);
      }

      assertEquals(List.of(false), applied.subList(0, 1));
      box.getVGraphPair(CHART);
      assertNull(dmap().get(CHART, DataMap.PERIOD));
   }

   @Test
   void allRunsShareOneQuery() throws Exception {
      open(SUM, AVERAGE);
      List<Object> read = new ArrayList<>();
      standIn(CHART, CHART, read);
      TextRun first = new TextRun("r1", "=this.dateComparison.change('" + SUM + "')");
      TextRun second = new TextRun("r2", "=this.dateComparison.change('" + AVERAGE + "')");
      fixture.chart().getChartInfo().setRichTitle(title(first, second));

      box.executeView(CHART, true);
      box.getVGraphPair(CHART);

      assertEquals("510", value(first));
      assertEquals("-82.5", value(second));
      assertTrue(read.size() >= 2);
      assertEquals(1, new HashSet<>(read).size());
   }

   @Test
   void aSharedComparisonIsReadBeforeItsChartRuns() throws Exception {
      open(SUM);
      DateComparisonInfo dc =
         standard("Q-all-gM", "2021-08-17", false, true, DateComparisonInfo.CHANGE, 1);
      ((StandardPeriods) dc.getPeriods()).setEndDateValue("='2021-08-' + '17'");
      fixture.chart().getChartInfo().setDateComparisonInfo(dc);
      ChartVSAssembly sharer =
         fixture.addChart("Chart2", null, XConstants.MONTH_DATE_GROUP, SUM);
      sharer.getChartInfo().setComparisonShareFrom(CHART);
      TextRun run = run("Chart2", "=this.dateComparison.change('" + SUM + "')");
      DateComparisonInfo design = dc.clone();
      // as on the first open
      fixture.chart().getChartInfo().clearRuntimeDateComparisonRefs();
      sharer.getChartInfo().clearRuntimeDateComparisonRefs();
      box.executeView("Chart2", true);

      assertEquals("510", value(run));
      assertEquals(design, fixture.chart().getChartInfo().getDateComparisonInfo());
      assertFalse(DateComparisonUtil.appliedDateComparison(fixture.chart().getChartInfo()),
                  "the source itself was not updated");
      assertNull(dmap().get(CHART, DataMap.NORMAL));

      box.executeView(CHART, true);
      assertEquals("1010 / 500", text(box.getDateComparisonPeriods(CHART), SUM));
   }

   // each title asks for the other chart's periods, whose query reads this chart's brush
   @Test
   void titlesThatReadEachOtherEnd() throws Exception {
      open(AVERAGE);
      brushing();
      TextRun first = run(CHART, "=this.dateComparison.change('" + AVERAGE + "')", "Chart2");
      TextRun second = run("Chart2", "=this.dateComparison.change('" + AVERAGE + "')", CHART);

      for(int i = 0; i < 2; i++) {
         box.executeView(CHART, true);
         box.executeView("Chart2", true);
         box.getVGraphPair(CHART);
         box.getVGraphPair("Chart2");
      }

      box.executeView(CHART, true);
      assertEquals("-102.8571", value(second), "brushed by Chart2");
      assertNotEquals("missing", value(first));
   }

   // the query updates the chart that brushes it, whose title must not ask for the same periods
   @Test
   void aScriptThatReadsThePeriodsRunsNoTitle() throws Exception {
      open(AVERAGE);
      ChartVSAssembly other = brushing();
      List<Object> read = new ArrayList<>();
      standIn("Chart2", CHART, read);
      TextRun run = new TextRun("r1", "=this.dateComparison.change('" + AVERAGE + "')");
      other.getChartInfo().setRichTitle(title(run));
      box.executeView("Chart2", true);
      box.getVGraphPair(CHART);
      assertEquals("-102.8571", value(run), "premise");
      box.resetDataMap(CHART);
      read.clear();

      assertEquals("87.1429 / 190", text(box.getDateComparisonPeriods(CHART), AVERAGE));
      assertEquals(List.of(), read);
      assertEquals("-102.8571", value(run));
   }

   private ChartVSAssembly brushing() {
      ChartVSAssembly other = fixture.addChart(
         "Chart2", standard("Q-all-gM", "2021-08-17", false, true, DateComparisonInfo.CHANGE, 1),
         XConstants.MONTH_DATE_GROUP, AVERAGE);
      other.getVSChartInfo().addXField(dimension("Region"));
      VSPoint point = new VSPoint();
      point.addValue(new VSFieldValue("Region", "East"));
      VSSelection brush = new VSSelection();
      brush.addPoint(point);
      other.setBrushSelection(brush);
      return other;
   }

   private void open(String... measures) throws Exception {
      box = fixture.open(
         standard("Q-all-gM", "2021-08-17", false, true, DateComparisonInfo.CHANGE, 1),
         XConstants.MONTH_DATE_GROUP, measures);
   }

   private TextRun run(String chart, String value) {
      return run(chart, value, chart);
   }

   private TextRun run(String chart, String value, String target) {
      standIn(chart, target, new ArrayList<>());
      TextRun run = new TextRun("r1", value);
      ((ChartVSAssembly) fixture.sheet().vs().getAssembly(chart)).getChartInfo()
         .setRichTitle(title(run));
      return run;
   }

   private void standIn(String chart, String target, List<Object> read) {
      ProxyExecutable change = args -> {
         DateComparisonPeriodValues values = box.getDateComparisonPeriods(target);
         read.add(values);
         return values == null ? null : values.getChange(args[0].asString());
      };
      box.getScope().getVSAScriptable(chart).addProperty(
         "dateComparison", ProxyObject.fromMap(Map.of("change", change)));
   }

   private static String value(TextRun run) {
      Object value = run.getDynamicValues().get(0).getRValue();
      return value == null || "".equals(value) ? "missing" :
         text(Double.valueOf(String.valueOf(value)));
   }

   private DataMap dmap() throws Exception {
      Field field = ViewsheetSandbox.class.getDeclaredField("dmap");
      field.setAccessible(true);
      return (DataMap) field.get(box);
   }

   private final PeriodChartFixture fixture = new PeriodChartFixture();
   private ViewsheetSandbox box;
}
