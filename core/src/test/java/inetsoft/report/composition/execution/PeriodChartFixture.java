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

import inetsoft.test.dc.DcInMemoryViewsheetFixture;
import inetsoft.test.dc.DcShape;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.*;

import java.sql.Timestamp;
import java.util.*;

/**
 * A date comparison chart over a small table of orders: three measures over months.
 */
final class PeriodChartFixture {
   static final String CHART = DcInMemoryViewsheetFixture.CHART;
   static final String SUM = "Sum(Amount)";
   static final String AVERAGE = "Average(Amount)";
   static final String DISTINCT = "DistinctCount(Customer)";

   void setUp() {
      fixture.setUp();
   }

   void tearDown() {
      fixture.tearDown();
   }

   ViewsheetSandbox open(DateComparisonInfo dc, int level, String... measures) throws Exception {
      sheet = fixture.openRuntime(
         new String[] { "When", "Region", "Customer", "Amount" },
         new String[] { XSchema.TIME_INSTANT, XSchema.STRING, XSchema.STRING, XSchema.INTEGER },
         rows());
      addChart(CHART, dc, level, measures);
      return sheet.box();
   }

   ChartVSAssembly addChart(String name, DateComparisonInfo dc, int level, String... measures) {
      return addChart(sheet.vs(), sheet.source(), name, dc, level, measures);
   }

   static ChartVSAssembly addChart(Viewsheet vs, SourceInfo source, String name,
                                   DateComparisonInfo dc, int level, String... measures)
   {
      ChartVSAssembly chart = new ChartVSAssembly(vs, name);
      chart.setSourceInfo((SourceInfo) source.clone());
      VSChartInfo info = chart.getVSChartInfo();
      ColumnRef date = new ColumnRef(new AttributeRef(null, "When"));
      date.setDataType(XSchema.TIME_INSTANT);
      VSChartDimensionRef dim = new VSChartDimensionRef(date);
      dim.setGroupColumnValue("When");
      dim.setDateLevelValue(level + "");
      dim.setTimeSeries(true);
      info.addXField(dim);

      for(String measure : measures) {
         info.addYField(aggregate(measure));
      }

      info.setChartType(GraphTypes.CHART_BAR);
      info.setRTChartType(GraphTypes.CHART_BAR);
      ChartVSAssemblyInfo chartInfo = chart.getChartInfo();
      chartInfo.setDateComparisonEnabled(true);
      chartInfo.setDateComparisonInfo(dc);
      vs.addAssembly(chart);

      return chart;
   }

   static VSChartAggregateRef aggregate(String measure) {
      int open = measure.indexOf('(');
      VSChartAggregateRef aggregate = new VSChartAggregateRef();
      aggregate.setColumnValue(measure.substring(open + 1, measure.length() - 1));
      aggregate.setFormulaValue(measure.substring(0, open));

      return aggregate;
   }

   static VSChartDimensionRef dimension(String column) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, column));
      ref.setDataType(XSchema.STRING);
      VSChartDimensionRef dim = new VSChartDimensionRef(ref);
      dim.setGroupColumnValue(column);

      return dim;
   }

   ChartVSAssembly chart() {
      return (ChartVSAssembly) sheet.vs().getAssembly(CHART);
   }

   DcInMemoryViewsheetFixture.RuntimeSheet sheet() {
      return sheet;
   }

   /** current / prior, rounded to 4 digits; "missing" for none. */
   static String text(DateComparisonPeriodValues values, String measure) {
      return values == null ? "none" :
         text(values.getCurrent(measure)) + " / " + text(values.getPrior(measure));
   }

   static String text(Double value) {
      return value == null ? "missing" :
         new java.math.BigDecimal(value).setScale(4, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString();
   }

   static DateComparisonInfo standard(String shape, String end, boolean toDate, boolean inclusive,
                                      int option, int preCount)
   {
      return DcShape.byId(shape).toInfo(end, toDate, inclusive, option, preCount, true);
   }

   static DateComparisonInfo custom(int option, String... ranges) {
      CustomPeriods periods = new CustomPeriods();
      List<DatePeriod> list = new ArrayList<>();

      for(String range : ranges) {
         String[] ends = range.split("\\.\\.");
         list.add(new DatePeriod(java.sql.Date.valueOf(ends[0]), java.sql.Date.valueOf(ends[1])));
      }

      periods.setDatePeriods(list);
      DateComparisonInfo dc = new DateComparisonInfo();
      dc.setDateComparisonPeriods(periods);
      dc.getInterval().setLevel(DateComparisonInfo.ALL);
      dc.getInterval().setGranularity(DateComparisonInfo.MONTH);
      dc.setComparisonOption(option);

      return dc;
   }

   static List<Object[]> rows() {
      List<Object[]> rows = new ArrayList<>();

      for(String line : ROWS.strip().split("\\s*\\n\\s*")) {
         String[] cells = line.split("\\|", -1);
         rows.add(new Object[] { Timestamp.valueOf(cells[0] + ":00"), cells[1], cells[2],
                                 cells[3].isEmpty() ? null : Integer.valueOf(cells[3]) });
      }

      return rows;
   }

   private static final String ROWS = """
      2019-08-05 09:00|East|C1|100
      2019-08-16 10:00|West|C2|50
      2019-11-10 10:00|West|C3|80
      2019-12-30 10:00|East|C1|70
      2020-01-02 10:00|East|C1|120
      2020-02-28 10:00|West|C1|40
      2020-02-29 10:00|East|C2|200
      2020-03-01 10:00|West|C3|60
      2020-03-31 10:00|East|C2|90
      2020-05-14 10:00|East|C4|150
      2020-07-03 10:00|East|C1|110
      2020-07-20 10:00|West|C2|90
      2020-08-03 10:00|East|C1|130
      2020-08-12 10:00|West|C2|70
      2020-08-17 10:00|East|C3|100
      2020-08-25 10:00|West|C5|240
      2020-09-10 10:00|West|C5|-200
      2020-09-30 10:00|East|C2|160
      2020-10-08 10:00|East|C4|75
      2020-10-20 10:00|West|C4|-75
      2020-11-17 10:00|West|C1|95
      2020-12-27 10:00|East|C2|55
      2020-12-31 23:45|West|C3|145
      2021-01-01 00:00|East|C3|35
      2021-01-04 10:00|West|C1|65
      2021-01-20 10:00|East|C2|210
      2021-02-10 10:00|East|C2|100
      2021-02-28 10:00|West|C4|180
      2021-03-02 10:00|East|C1|50
      2021-03-31 10:00|West|C2|220
      2021-04-06 10:00|East|C5|
      2021-06-08 10:00|East|C1|300
      2021-06-15 10:00|West|C2|120
      2021-06-30 23:45|East|C6|80
      2021-07-01 00:00|East|C1|140
      2021-07-15 10:00|West|C2|160
      2021-07-31 10:00|East|C3|90
      2021-08-02 10:00|East|C1|105
      2021-08-08 10:00|West|C2|45
      2021-08-10 10:00|East|C1|85
      2021-08-12 10:00|West|C4|60
      2021-08-14 23:30|East|C2|20
      2021-08-15 10:00|East|C1|75
      2021-08-16 10:00|West|C1|110
      2021-08-17 08:00|East|C3|95
      2021-08-17 23:59|West|C1|25
      2021-08-18 10:00|West|C5|500
      2021-08-25 10:00|East|C6|400
      """;

   private final DcInMemoryViewsheetFixture fixture = new DcInMemoryViewsheetFixture();
   private DcInMemoryViewsheetFixture.RuntimeSheet sheet;
}
