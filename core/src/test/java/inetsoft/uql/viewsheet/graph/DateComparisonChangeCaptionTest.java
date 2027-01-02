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
package inetsoft.uql.viewsheet.graph;

import inetsoft.graph.EGraph;
import inetsoft.graph.aesthetic.ColorFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.composition.graph.VGraphPair;
import inetsoft.test.*;
import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.SourceInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A value-and-change Date Comparison draws the change of a measure on the secondary axis. When the
 * measure has a caption (a field title), the change series and its axis must still say that they
 * show a change, or both axes and both legend entries read the same. This is also so for a
 * change-only comparison, and for a stored axis title that is only the name of the measure.
 *
 * <p>With custom periods the color legend is the date field, and its title must stay the caption
 * of that field after the data is queried.</p>
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  DcInMemoryViewsheetFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DateComparisonChangeCaptionTest {
   private static final String NAME = "Number of orders";

   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();

   @BeforeEach
   void setUp() {
      fixture.setUp();
   }

   @AfterEach
   void tearDown() {
      fixture.tearDown();
   }

   @ParameterizedTest
   @ValueSource(ints = { DateComparisonInfo.CHANGE, DateComparisonInfo.PERCENT })
   void colorLegendOfACaptionedDateKeepsItsTitle(int option) throws Exception {
      DcInMemoryViewsheetFixture.Sheet sheet = sheet(null, "Order Date", option);
      ViewsheetSandbox box = sheet.box();
      String name = DcInMemoryViewsheetFixture.CHART;

      // the graph, then an export graph of the same data, as an image export does
      box.getVGraphPair(name);
      EGraph graph = box.getVGraphPair(name, true, null, true, 1).getEGraph();

      assertEquals(Set.of("Order Date"), colorLegendTitles(graph));
   }

   @Test
   void changeAxisOfACaptionedMeasureIsTitledAsAChange() throws Exception {
      EGraph graph = chart(NAME).getEGraph();
      String valueTitle = graph.getYTitleSpec().getLabel();
      String changeTitle = graph.getY2TitleSpec().getLabel();

      assertEquals("Number of orders", valueTitle);
      assertTrue(changeTitle.startsWith("% Change from "), changeTitle);
      assertTrue(changeTitle.endsWith(": Number of orders"), changeTitle);
   }

   @ParameterizedTest
   @ValueSource(ints = { DateComparisonInfo.CHANGE, DateComparisonInfo.PERCENT })
   void changeOnlyAxisOfACaptionedMeasureIsTitledAsAChange(int option) throws Exception {
      EGraph graph = graph(sheet(NAME, null, option));

      assertChangeTitle(option, graph.getYTitleSpec().getLabel());
   }

   @ParameterizedTest
   @ValueSource(ints = { DateComparisonInfo.CHANGE, DateComparisonInfo.PERCENT })
   void storedAxisTitleThatIsTheMeasureNameDoesNotHideTheChange(int option) throws Exception {
      DcInMemoryViewsheetFixture.Sheet sheet = sheet(NAME, null, option);
      titles(sheet).getYTitleDescriptor().setTitleValue(NAME);

      assertChangeTitle(option, graph(sheet).getYTitleSpec().getLabel());
      assertEquals(NAME, titles(sheet).getYTitleDescriptor().getTitle());
   }

   @Test
   void storedAxisTitleOfTheUsersOwnWordingIsKept() throws Exception {
      DcInMemoryViewsheetFixture.Sheet sheet = sheet(NAME, null, DateComparisonInfo.CHANGE);
      titles(sheet).getYTitleDescriptor().setTitleValue("Orders (thousands)");

      assertEquals("Orders (thousands)", graph(sheet).getYTitleSpec().getLabel());
   }

   @Test
   void changeAxisOfAMeasureDesignedOnTheSecondaryAxisIsTitledAsAChange() throws Exception {
      DcInMemoryViewsheetFixture.Sheet sheet = sheet(NAME, null, DateComparisonInfo.PERCENT_VALUE);
      ((VSChartAggregateRef) chartInfo(sheet).getYField(0)).setSecondaryY(true);
      titles(sheet).getY2TitleDescriptor().setTitleValue(NAME);
      EGraph graph = graph(sheet);

      assertEquals(NAME, graph.getYTitleSpec().getLabel());
      assertChangeTitle(DateComparisonInfo.PERCENT, graph.getY2TitleSpec().getLabel());
   }

   @Test
   void changeOnXAxisIsTitledAsAChange() throws Exception {
      DcInMemoryViewsheetFixture.Sheet sheet = sheet(NAME, null, DateComparisonInfo.CHANGE);
      VSChartInfo info = chartInfo(sheet);
      ChartRef date = info.getXField(0);
      ChartRef measure = info.getYField(0);
      info.removeXFields();
      info.removeYFields();
      info.addXField(measure);
      info.addYField(date);
      // a modern chart hides the X title until an author gives it a text
      titles(sheet).getXTitleDescriptor().setAuthorTitleValue(NAME);

      assertChangeTitle(DateComparisonInfo.CHANGE, graph(sheet).getXTitleSpec().getLabel());
   }

   @Test
   void clearingTheComparisonRestoresTheTitle() throws Exception {
      DcInMemoryViewsheetFixture.Sheet sheet = sheet(NAME, null, DateComparisonInfo.CHANGE);
      titles(sheet).getYTitleDescriptor().setTitleValue(NAME);
      assertChangeTitle(DateComparisonInfo.CHANGE, graph(sheet).getYTitleSpec().getLabel());

      ViewsheetSandbox box = sheet.box();
      ((ChartVSAssemblyInfo) assembly(sheet).getVSAssemblyInfo()).setDateComparisonInfo(null);
      box.updateAssembly(DcInMemoryViewsheetFixture.CHART);
      box.clearGraph(DcInMemoryViewsheetFixture.CHART);

      assertEquals(NAME, graph(sheet).getYTitleSpec().getLabel());
      assertEquals(NAME, ((VSChartAggregateRef) chartInfo(sheet).getYField(0)).getCaption());
      assertEquals(NAME, titles(sheet).getYTitleDescriptor().getTitle());
   }

   @Test
   void chartWithoutAComparisonKeepsItsStoredTitle() throws Exception {
      DcInMemoryViewsheetFixture.Sheet sheet = sheet(NAME, null, DateComparisonInfo.CHANGE);
      ((ChartVSAssemblyInfo) assembly(sheet).getVSAssemblyInfo()).setDateComparisonInfo(null);
      titles(sheet).getYTitleDescriptor().setTitleValue("Stored title");

      assertEquals("Stored title", graph(sheet).getYTitleSpec().getLabel());
   }

   // the caption of the change must not reach the column headers of the result
   @Test
   void dataHeaderOfACaptionedChangeIsUnchanged() throws Exception {
      DataSet data = sheet(NAME, null, DateComparisonInfo.CHANGE).box()
         .getVGraphPair(DcInMemoryViewsheetFixture.CHART).getData();
      List<String> headers = new ArrayList<>();

      for(int i = 0; i < data.getColCount(); i++) {
         headers.add(data.getHeader(i));
      }

      assertTrue(headers.contains("Change from previous range of Date: Sum(Paid)"),
                 headers.toString());
   }

   private static void assertChangeTitle(int option, String title) {
      String prefix = option == DateComparisonInfo.PERCENT ? "% Change from " : "Change from ";

      assertTrue(title.startsWith(prefix), title);
      assertTrue(title.endsWith(": " + NAME), title);
   }

   private static EGraph graph(DcInMemoryViewsheetFixture.Sheet sheet) throws Exception {
      return sheet.box().getVGraphPair(DcInMemoryViewsheetFixture.CHART).getEGraph();
   }

   private static ChartVSAssembly assembly(DcInMemoryViewsheetFixture.Sheet sheet) {
      return (ChartVSAssembly) sheet.vs().getAssembly(DcInMemoryViewsheetFixture.CHART);
   }

   private static VSChartInfo chartInfo(DcInMemoryViewsheetFixture.Sheet sheet) {
      return assembly(sheet).getVSChartInfo();
   }

   private static TitlesDescriptor titles(DcInMemoryViewsheetFixture.Sheet sheet) {
      return assembly(sheet).getChartDescriptor().getTitlesDescriptor();
   }

   private static Set<String> colorLegendTitles(EGraph graph) {
      Set<String> titles = new LinkedHashSet<>();

      for(int i = 0; i < graph.getElementCount(); i++) {
         ColorFrame frame = graph.getElement(i).getColorFrame();

         if(frame != null && frame.getTitle() != null) {
            titles.add(frame.getTitle());
         }
      }

      return titles;
   }

   private VGraphPair chart(String caption) throws Exception {
      return sheet(caption, null, DateComparisonInfo.PERCENT_VALUE).box()
         .getVGraphPair(DcInMemoryViewsheetFixture.CHART);
   }

   private DcInMemoryViewsheetFixture.Sheet sheet(String caption, String dateCaption, int option)
      throws Exception
   {
      List<Object[]> rows = new ArrayList<>();

      for(LocalDate day = LocalDate.of(2024, 1, 1); day.isBefore(LocalDate.of(2026, 1, 1));
          day = day.plusDays(1))
      {
         rows.add(new Object[] { java.sql.Date.valueOf(day), 1 });
      }

      DcInMemoryViewsheetFixture.Sheet sheet = fixture.open("Date", "Paid", rows);
      Viewsheet vs = sheet.vs();
      ChartVSAssembly chart = new ChartVSAssembly(vs, DcInMemoryViewsheetFixture.CHART);
      chart.setSourceInfo((SourceInfo) sheet.source().clone());
      VSChartInfo info = chart.getVSChartInfo();
      ColumnRef date = new ColumnRef(new AttributeRef(null, "Date"));
      date.setDataType(XSchema.DATE);
      VSChartDimensionRef dim = new VSChartDimensionRef(date);
      dim.setGroupColumnValue("Date");
      dim.setDateLevelValue(XConstants.YEAR_DATE_GROUP + "");
      dim.setTimeSeries(true);

      if(dateCaption != null) {
         dim.setCaption(dateCaption);
         dim.setGroupType("0");
      }

      info.addXField(dim);
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setColumnValue("Paid");
      agg.setFormulaValue("Sum");
      agg.setCaption(caption);
      info.addYField(agg);
      info.setChartType(GraphTypes.CHART_BAR);
      info.setRTChartType(GraphTypes.CHART_BAR);

      List<DatePeriod> list = new ArrayList<>();
      list.add(period(2024));
      list.add(period(2025));
      CustomPeriods periods = new CustomPeriods();
      periods.setDatePeriods(list);
      DateComparisonInterval interval = new DateComparisonInterval();
      interval.setLevel(DateComparisonInfo.ALL);
      interval.setGranularity(DateComparisonInfo.MONTH);
      DateComparisonInfo dc = new DateComparisonInfo();
      dc.setDateComparisonPeriods(periods);
      dc.setDateComparisonInterval(interval);
      dc.setComparisonOption(option);

      ChartVSAssemblyInfo chartInfo = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      chartInfo.setDateComparisonEnabled(true);
      chartInfo.setDateComparisonInfo(dc);
      vs.addAssembly(chart);

      return sheet;
   }

   private static DatePeriod period(int year) {
      return new DatePeriod(java.sql.Date.valueOf(LocalDate.of(year, 1, 1)),
                            java.sql.Date.valueOf(LocalDate.of(year, 12, 31)));
   }
}
