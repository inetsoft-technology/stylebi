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
import inetsoft.report.script.viewsheet.VSAScriptable;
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
 * When the sandbox evaluates a rich title that reads the date comparison of its chart.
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

      draw(entry, CHART);

      assertEquals("-82.5", value(run));
      box.prepareForExport();
      assertEquals("-82.5", value(run), "exported");
      box.getVGraphPair(CHART, true, null, true, 1);
      assertEquals("-82.5", value(run), "exported again");
   }

   @ParameterizedTest
   @EnumSource(Entry.class)
   void aFooterReadsAnAppliedComparisonAtOnce(Entry entry) throws Exception {
      open(SUM, AVERAGE);
      TextRun run = run(CHART, "=this.dateComparison.change('" + AVERAGE + "')");
      footerOnly(CHART);
      fixture.chart().getChartInfo().clearRuntimeDateComparisonRefs();

      draw(entry, CHART);

      assertEquals("-82.5", value(run));
      box.getVGraphPair(CHART, true, null, true, 1);
      assertEquals("-82.5", value(run), "exported");
   }

   @Test
   void footersThatReadEachOtherEnd() throws Exception {
      open(AVERAGE);
      brushing();
      TextRun first = run(CHART, "=Chart2.dateComparison.change('" + AVERAGE + "')");
      TextRun second = run("Chart2", "=Chart1.dateComparison.change('" + AVERAGE + "')");
      footerOnly(CHART);
      footerOnly("Chart2");

      for(int i = 0; i < 2; i++) {
         box.executeView(CHART, true);
         box.executeView("Chart2", true);
         assertTrue(box.getVGraphPair(CHART).isPlotted());
         assertTrue(box.getVGraphPair("Chart2").isPlotted());
      }

      box.executeView(CHART, true);
      assertEquals("-102.8571", value(second), "brushed by Chart2");
      assertNotEquals("missing", value(first));
   }

   // the rich title of a chart becomes its footer
   private void footerOnly(String chart) {
      ChartVSAssemblyInfo info =
         ((ChartVSAssembly) box.getViewsheet().getAssembly(chart)).getChartInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.setFooter(info.getRichTitle());
      info.setRichTitle(null);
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
      countReads(CHART, CHART, read);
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
      TextRun first = run(CHART, "=Chart2.dateComparison.change('" + AVERAGE + "')");
      TextRun second = run("Chart2", "=Chart1.dateComparison.change('" + AVERAGE + "')");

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
      countReads("Chart2", CHART, read);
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

   // the query updates the chart that brushes it, whose own title asks for no periods
   @Test
   void anotherChartsTitleStillRunsDuringTheQuery() throws Exception {
      open(AVERAGE);
      ChartVSAssembly other = brushing();
      List<Object> read = new ArrayList<>();
      box.getScope().getVSAScriptable("Chart2").addProperty("probe", (ProxyExecutable) args -> {
         read.add("title");
         return 7;
      });
      TextRun run = new TextRun("r1", "=this.probe()");
      other.getChartInfo().setRichTitle(title(run));
      box.getDateComparisonPeriods(CHART);

      assertFalse(read.isEmpty());
      assertEquals("7", value(run));
   }

   // left out during the query, so whatever draws the chart next must run it
   @ParameterizedTest
   @EnumSource(Entry.class)
   void aTitleLeftOutOfTheQueryRunsWhenItsChartIsDrawn(Entry entry) throws Exception {
      open(AVERAGE);
      ChartVSAssembly other = brushing();
      List<Object> read = new ArrayList<>();
      countReads("Chart2", CHART, read);
      TextRun run = new TextRun("r1", "=this.dateComparison.change('" + AVERAGE + "')");
      other.getChartInfo().setRichTitle(title(run));
      box.getDateComparisonPeriods(CHART);
      assertEquals(List.of(), read, "premise");

      draw(entry, "Chart2");

      assertEquals("-102.8571", value(run));
   }

   // as when an expression of the worksheet reads the data of a chart during the query
   @ParameterizedTest
   @EnumSource(value = Entry.class, mode = EnumSource.Mode.EXCLUDE, names = "DATA")
   void aTitleLeftOutWithItsDataCachedRunsWhenItsChartIsDrawn(Entry entry) throws Exception {
      open(SUM);
      ChartVSAssembly other = brushing();
      other.setBrushSelection(null);
      List<Object> read = new ArrayList<>();
      countReads("Chart2", CHART, read);
      TextRun run = new TextRun("r1", "=this.dateComparison.change('" + AVERAGE + "')");
      other.getChartInfo().setRichTitle(title(run));
      Field field = ViewsheetSandbox.class.getDeclaredField("readingPeriods");
      field.setAccessible(true);
      @SuppressWarnings("unchecked")
      ThreadLocal<Set<String>> reading = (ThreadLocal<Set<String>>) field.get(null);
      reading.set(new HashSet<>(Set.of(CHART)));

      try {
         box.getData("Chart2");
      }
      finally {
         reading.remove();
      }

      assertEquals(List.of(), read, "premise");
      assertNotNull(dmap().get("Chart2", DataMap.NORMAL), "premise");
      draw(entry, "Chart2");
      assertFalse(read.isEmpty());
   }

   private void draw(Entry entry, String chart) throws Exception {
      switch(entry) {
      case VIEW -> box.executeView(chart, true);
      case DATA -> box.getData(chart);
      case PLOT -> box.getVGraphPair(chart);
      case EXPORT -> box.getVGraphPair(chart, true, null, true, 1);
      case SCHEDULE -> box.resetAll(new ChangedAssemblyList());
      }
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
      TextRun run = new TextRun("r1", value);
      ((ChartVSAssembly) fixture.sheet().vs().getAssembly(chart)).getChartInfo()
         .setRichTitle(title(run));
      return run;
   }

   // the script object, noting what it reads
   private void countReads(String chart, String target, List<Object> read) {
      ProxyExecutable change = args -> {
         DateComparisonPeriodValues values = box.getDateComparisonPeriods(target);
         read.add(values);
         return values == null ? null : values.getChange(args[0].asString());
      };
      VSAScriptable scriptable = box.getScope().getVSAScriptable(chart);
      assertTrue(scriptable.hasMember("dateComparison"), "its own members are there first");
      scriptable.addProperty(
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
