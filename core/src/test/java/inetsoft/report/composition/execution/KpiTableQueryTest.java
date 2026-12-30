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

import inetsoft.report.TableLens;
import inetsoft.test.SreeHome;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.internal.OutputVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.kpicard.DateSpan;
import inetsoft.uql.viewsheet.internal.kpicard.KpiPeriods.Unit;
import inetsoft.uql.viewsheet.internal.kpicard.KpiPeriods;
import inetsoft.util.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The table reads of a KPI card, on Derby. Expected sums are literals that name their rows.
 */
@SreeHome
@Tag("core")
class KpiTableQueryTest extends KpiCardFixture {
   // ------------------------------------------------------------------ periods and trend

   @Test
   void juneAndMay() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      KpiCardFilters filters = filters();

      // the text itself stays with June
      assertEquals(126976, num(box.getData("Text1")));
      assertEquals(126976, plain(JUNE));
      assertRead(4032, query(filters.getWide()).during(date(filters), MAY_2024));
      assertEquals(4032, plain(MAY));

      // both in one read
      KpiTableQuery both = query(filters.getWide()).during(date(filters), JUNE_2024, MAY_2024)
         .groupBy(date(filters), Unit.MONTH);
      assertEquals(1, count(both));
      assertEquals(126976, num(both.getValue(JUNE_2024)));
      assertEquals(4032, num(both.getValue(MAY_2024)));

      // a period without rows, and one that wasn't asked for
      assertRead(null, query(filters.getWide()).during(date(filters), days("2024-08-01", "2024-08-31")));
      assertNull(both.getValue(days("2024-04-01", "2024-04-30")));
   }

   @Test
   void trend() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      assertEquals(Arrays.asList(null, null, null, null, 262144, null, 2, 4, 8, 48, 4032, 126976),
                   trend("Text1", Unit.MONTH, 12, JUNE_2024));
      assertEquals(Arrays.asList(262144, 14, 131056), trend("Text1", Unit.QUARTER, 3, JUNE_2024));
      assertEquals(Arrays.asList(262145, 131070), trend("Text1", Unit.YEAR, 2, JUNE_2024));
      assertEquals(Arrays.asList(16384, null, null, null, null, 32768, null, null, null, null, 65536),
                   trend("Text1", Unit.DAY, 11, JUNE_2024));
      // weeks from 2, 9, 16, 23 and 30 June
      assertEquals(Arrays.asList(4096, 8192, 16384, 32768, 65536),
                   trend("Text1", Unit.WEEK, 5, JUNE_2024));

      click(region, "East"::equals);
      assertEquals(Arrays.asList(null, null, null, null, null, null, 2, null, 8, 16, 576, 53248),
                   trend("Text1", Unit.MONTH, 12, JUNE_2024));
   }

   @Test
   void newestDates() throws Exception {
      sheet();
      text("Text1", "orders");
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      click(region, "East"::equals);
      KpiCardFilters filters = filters();
      assertEquals(LocalDateTime.parse("2024-06-25T10:00"), newest(filters, filters.getStrict(), true));
      assertEquals(LocalDateTime.parse("2024-06-30T23:30"), newest(filters, null, false));
   }

   private LocalDateTime newest(KpiCardFilters filters, ConditionList list, boolean viewer)
      throws Exception
   {
      OutputVSAssembly newest = KpiTableQuery.bind(text(), "orders", date(filters), "Max");
      KpiTableQuery query = new KpiTableQuery(box, newest, list);

      if(!viewer) {
         query.withoutViewerFilters();
      }

      assertEquals(1, count(query));
      return KpiFilterDates.toLocal((java.util.Date) query.getValue());
   }

   // ------------------------------------------------------------------ formulas

   @Test
   void formulas() throws Exception {
      Object[][] cases = {
         { "Amount", "Average", 25395.2, 672.0, "avg(cast(amount as double))" },
         { "Customer", "DistinctCount", 2.0, 3.0, "count(distinct customer)" },
         { "Amount", "Min", 4096.0, 64.0, "min(amount)" },
         { "Amount", "Max", 65536.0, 2048.0, "max(amount)" },
         { "Amount", "Count", 5.0, 6.0, "count(amount)" },
         { "Amount", "Median", 16384.0, 384.0, null },
         { "Amount", "StandardDeviation", 24982.24, 759.15, "stddev_samp(cast(amount as double))" },
         { "Ratio", "None", 25395.2, 672.0, null },
      };

      for(Object[] test : cases) {
         sheet();
         vs.addAggrField("orders", new AggregateRef(col("Amount"), AggregateFormula.SUM));
         vs.addAggrField("orders", new AggregateRef(col("Amount"), AggregateFormula.COUNT_ALL));
         calc("orders", "Ratio", false, XSchema.DOUBLE,
              "field['Sum([Amount])'] / field['Count([Amount])']");
         text("Text1", "orders", (String) test[0], (String) test[1]);
         calendar("Cal", "orders", col("Odate"), "m2024-5");
         open();
         KpiCardFilters filters = filters();
         KpiTableQuery both = query(filters.getWide()).during(date(filters), JUNE_2024, MAY_2024)
            .groupBy(date(filters), Unit.MONTH);
         String name = test[1] + " of " + test[0];
         assertEquals(1, count(both), name);

         assertEquals((double) test[2], number(both.getValue(JUNE_2024)), 0.1, name);
         assertEquals((double) test[3], number(both.getValue(MAY_2024)), 0.1, name);
         assertEquals((double) test[2], number(box.getData("Text1")), 0.1, name);
         assertEquals((double) test[3], number(query(filters.getWide())
            .during(date(filters), MAY_2024).read().getValue()), 0.1, name);

         if(test[4] != null) {
            assertEquals(plain((String) test[4], "orders", MAY), number(both.getValue(MAY_2024)), 1e-6);
            assertEquals(plain((String) test[4], "orders", JUNE), number(both.getValue(JUNE_2024)), 1e-6);
         }

         box.dispose();
      }
   }

   @Test
   void weekOverTheNewYear() throws Exception {
      createTable("weeks", new Object[][] {
         { "2023-12-29 00:00:00", "East", "C1", 1 }, { "2024-01-04 23:59:59", "West", "C2", 2 },
         { "2024-01-02 10:00:00", "West", "C2", 4 }, { "2024-01-05 00:00:00", "West", "C5", 8 },
         { "2024-12-29 00:00:00", "East", "C1", 16 }, { "2025-01-04 23:59:59", "West", "C2", 32 },
         { "2025-01-05 00:00:00", "West", "C5", 64 }, { "2024-06-01 00:00:00", "West", "C5", 128 } });

      for(String[] test : new String[][] { { "Amount", "Sum", "48", "7" },
                                           { "Customer", "DistinctCount", "2", "2" } })
      {
         sheet("weeks");
         text("Text1", "weeks", test[0], test[1]);
         open();
         KpiCardFilters filters = new KpiCardFilters(box, "weeks", "Odate");
         DateSpan week = days("2024-12-29", "2025-01-04");
         DateSpan before = days("2023-12-29", "2024-01-04");
         assertNull(KpiPeriods.separatingUnit(week, before, DayOfWeek.SUNDAY));
         KpiTableQuery query = query(null).during(date(filters), week, before).groupByPeriods();
         assertTrue(query.isBaseTable());
         assertEquals(1, count(query));
         assertEquals(Integer.valueOf(test[2]), num(query.getValue(week)));
         assertEquals(Integer.valueOf(test[3]), num(query.getValue(before)));
         box.dispose();
      }

      sheet();
      text("Text1", "orders");
      open();
      ColumnRef date = date(filters());
      assertThrows(IllegalArgumentException.class,
                   () -> query(null).during(date, JUNE_2024, MAY_2024).groupByPeriods());
      assertThrows(IllegalStateException.class,
                   () -> query(null).during(date, JUNE_2024).groupByPeriods());
   }

   @Test
   void scaleFormatAndDrill() throws Exception {
      sheet();
      TextVSAssembly text = text("Text1", "orders");
      text.getScalarBindingInfo().setScale(1000);
      open();
      box.getData("Text1");
      OutputVSAssemblyInfo info = (OutputVSAssemblyInfo) text.getInfo();
      info.setDefaultFormat(null);
      KpiCardFilters filters = filters();
      KpiTableQuery query = new KpiTableQuery(box, (OutputVSAssembly) text.clone(), null)
         .during(date(filters), MAY_2024).read();
      assertEquals(4.032, query.getValue());
      OutputVSAssembly newest = KpiTableQuery.bind(text, "orders", date(filters), "Max");
      // the measure's scale isn't the date's, and the text itself keeps its binding
      assertEquals(1, newest.getScalarBindingInfo().getScale());
      assertEquals("Amount", text.getScalarBindingInfo().getColumnValue());
      assertNull(info.getDefaultFormat());
   }

   // ------------------------------------------------------------------ conditions that stay

   private static final String NOT_SOUTH = "region <> 'South'";

   /**
    * Each read against the rows that a condition hides: without it, a leak gives a wrong number.
    */
   @Test
   void hiddenRowsStayHiddenInEveryRead() throws Exception {
      for(String how : new String[] { "nothing", "vpm", "worksheet", "author", "all", "vpm or" }) {
         boolean leak = how.equals("nothing");
         sheet("secured");
         TextVSAssembly text = text("Text1", "secured");
         ConditionList list = is(col("Region"), "East", "West", "North");

         if(how.equals("vpm") || how.equals("all")) {
            secure(NOT_SOUTH);
         }

         if(how.equals("vpm or")) {
            secure("region = 'East'", "region = 'West'", "region = 'North'");
         }

         if(how.equals("worksheet") || how.equals("all")) {
            ((TableAssembly) ws.getAssembly("secured")).setPreConditionList(list);
         }

         if(how.equals("author") || how.equals("all")) {
            text.setPreConditionList(list);
         }

         calendar("Cal", "secured", col("Odate"), "m2024-5");
         open();
         KpiCardFilters filters = new KpiCardFilters(box, "secured", "Odate");
         ColumnRef date = date(filters);

         // the newest date, with and without the viewer's filters
         OutputVSAssembly newest = KpiTableQuery.bind(text, "secured", date, "Max");
         assertEquals(leak ? "2024-07-15 10:00:00.0" : "2024-06-30 23:30:00.0", String.valueOf(
            new KpiTableQuery(box, newest, null).withoutViewerFilters().read().getValue()), how);
         assertEquals("2024-06-30 23:30:00.0", String.valueOf(
            new KpiTableQuery(box, newest, filters.getStrict()).read().getValue()), how);

         // the periods, together and alone
         KpiTableQuery both = query(filters.getWide()).during(date, JUNE_2024, MAY_2024)
            .groupBy(date, Unit.MONTH).read();
         assertEquals(leak ? 2224128 : 126976, num(both.getValue(JUNE_2024)), how);
         assertEquals(leak ? 1052608 : 4032, num(both.getValue(MAY_2024)), how);
         assertEquals(leak ? 1052608 : 4032, num(query(filters.getWide()).during(date, MAY_2024)
                                                    .read().getValue()), how);
         assertEquals(leak ? 2224128 : 126976, num(box.getData("Text1")), how);

         // named ranges
         KpiTableQuery ranges = query(filters.getWide())
            .during(date, JUNE_2024, days("2024-02-01", "2024-02-29")).groupByPeriods().read();
         assertEquals(leak ? 2224128 : 126976, num(ranges.getValue(JUNE_2024)), how);
         assertEquals(leak ? 4194308 : 4, num(ranges.getValue(days("2024-02-01", "2024-02-29"))), how);

         // the trend
         List<LocalDateTime> units = KpiPeriods.trendUnits(
            LocalDateTime.parse("2024-07-01T00:00"), Unit.MONTH, 6, DayOfWeek.SUNDAY);
         KpiTableQuery trend = query(filters.getWide())
            .during(date, new DateSpan(units.get(0), units.get(5).plusMonths(1)))
            .groupBy(date, Unit.MONTH).read();
         assertEquals(leak ? Arrays.asList(4194308, 8, 48, 1052608, 2224128, 524288) :
                         Arrays.asList(4, 8, 48, 4032, 126976, null),
                      trend.getValues(units).stream().map(KpiCardFixture::num).toList(), how);

         // rows
         TableLens rows = new KpiTableQuery(
            box, KpiTableQuery.bind(text, "secured", filters.getColumn("Amount"), "None"),
            filters.getWide()).read().getTable();
         int region = findColumn(rows, "Region");
         boolean south = false;

         for(int r = 1; rows.moreRows(r); r++) {
            south |= "South".equals(rows.getObject(r, region));
         }

         assertEquals(leak, south, how);
         tearDown();
         setUp();
      }
   }

   /** Conditions on the date itself, which the reads must not take for the viewer's. */
   @Test
   void hiddenDatesStayHiddenInEveryRead() throws Exception {
      for(String how : new String[] { "vpm", "worksheet", "author" }) {
         sheet();
         TextVSAssembly text = text("Text1", "orders");
         ConditionList from = between(col("Odate"), "2024-05-10", "2024-06-21");

         switch(how) {
         case "vpm" -> secure("odate between '2024-05-10 00:00:00' and '2024-06-20 23:59:59'");
         case "worksheet" -> ((TableAssembly) ws.getAssembly("orders")).setPreConditionList(from);
         default -> text.setPreConditionList(from);
         }

         calendar("Cal", "orders", col("Odate"), "m2024-5");
         open();
         KpiCardFilters filters = filters();
         ColumnRef date = date(filters);
         assertEquals("2024-06-20 23:30:00.0", String.valueOf(new KpiTableQuery(
            box, KpiTableQuery.bind(text, "orders", date, "Max"), null).withoutViewerFilters()
            .read().getValue()), how);
         KpiTableQuery both = query(filters.getWide()).during(date, JUNE_2024, MAY_2024)
            .groupBy(date, Unit.MONTH).read();
         assertEquals(28672, num(both.getValue(JUNE_2024)), how);
         assertEquals(3968, num(both.getValue(MAY_2024)), how);
         assertEquals(Arrays.asList(null, 3968, 28672), trend("Text1", Unit.MONTH, 3, JUNE_2024), how);
         tearDown();
         setUp();
      }
   }

   /** A condition that reads like the calendar's own is told apart by where it is. */
   @Test
   void conditionsEqualToTheFilterStay() throws Exception {
      for(String how : new String[] { "vpm", "worksheet", "author" }) {
         sheet();
         TextVSAssembly text = text("Text1", "orders");
         ConditionList june = between(col("Odate"), "2024-06-01", "2024-07-01");

         switch(how) {
         case "vpm" -> secure("odate between '2024-06-01 00:00:00' and '2024-06-30 23:59:59'");
         case "worksheet" -> ((TableAssembly) ws.getAssembly("orders")).setPreConditionList(june);
         default -> text.setPreConditionList(june);
         }

         calendar("Cal", "orders", col("Odate"), "m2024-5");
         open();
         KpiCardFilters filters = filters();
         assertNull(query(filters.getWide()).during(date(filters), MAY_2024).read().getValue(), how);
         assertEquals(126976, num(query(filters.getWide()).during(date(filters), JUNE_2024).read()
                                     .getValue()), how);
         tearDown();
         setUp();
      }
   }

   @Test
   void brushAndTipStay() throws Exception {
      sheet();
      TextVSAssembly text = text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "orders"));
      VSChartDimensionRef dim = new VSChartDimensionRef(col("Region"));
      dim.setGroupColumnValue("Region");
      chart.getVSChartInfo().addXField(dim);
      vs.addAssembly(chart);
      open();
      VSPoint point = new VSPoint();
      point.addValue(new VSFieldValue("Region", "East"));
      VSSelection brush = new VSSelection();
      brush.addPoint(point);
      chart.setBrushSelection(brush);
      KpiCardFilters filters = filters();
      assertRead(576, query(filters.getWide()).during(date(filters), MAY_2024));
      text.setTipConditionList(is(col("Customer"), "C2"));
      assertRead(512, query(filters.getWide()).during(date(filters), MAY_2024));
      assertRead(4032, query(null).withoutViewerFilters().during(date(filters), MAY_2024));
   }

   @Test
   void conditionsOfADraft() throws Exception {
      sheet();
      TextVSAssembly text = text("Text1", "orders");
      text.setPreConditionList(is(col("Region"), "East"));
      open();
      KpiCardFilters filters = filters();
      assertRead(576, query(null).during(date(filters), MAY_2024));

      // the draft's conditions, not those of the text in the viewsheet
      TextVSAssembly draft = (TextVSAssembly) text.clone();
      draft.setPreConditionList(is(col("Region"), "North"));
      assertRead(1280, new KpiTableQuery(box, draft, null).during(date(filters), MAY_2024));
      draft.setPreConditionList(null);
      assertRead(4032, new KpiTableQuery(box, draft, null).during(date(filters), MAY_2024));
      assertEquals(184923, num(box.getData("Text1")));
   }

   @Test
   void anotherTableTakesNoConditionsOfTheText() throws Exception {
      sheet();
      sql(ws, "visits");
      TextVSAssembly text = text("Text1", "orders");
      text.setPreConditionList(is(col("Region"), "East"));
      open();
      KpiCardFilters filters = new KpiCardFilters(box, "visits", "Odate");
      OutputVSAssembly other =
         KpiTableQuery.bind(text, "visits", filters.getColumn("Amount"), "Sum");
      assertRead(3, new KpiTableQuery(box, other, filters.getStrict()));
      assertRead(2, new KpiTableQuery(box, other, filters.getStrict())
         .during(date(filters), MAY_2024));
   }

   // ------------------------------------------------------------------ tables

   @Test
   void tableWithItsOwnGroups() throws Exception {
      sheet();
      group((TableAssembly) ws.getAssembly("orders"));
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      KpiCardFilters filters = filters();
      assertRead(4032, query(filters.getWide()).during(date(filters), MAY_2024));
      click(region, "East"::equals);
      filters = filters();
      KpiTableQuery both = query(filters.getWide()).during(date(filters), JUNE_2024, MAY_2024)
         .groupBy(date(filters), Unit.MONTH).read();
      assertEquals(53248, num(both.getValue(JUNE_2024)));
      assertEquals(576, num(both.getValue(MAY_2024)));
   }

   private static void group(TableAssembly table) {
      ColumnSelection columns = table.getColumnSelection(false);
      AggregateInfo info = new AggregateInfo();
      info.addGroup(new GroupRef(columns.getAttribute(0)));
      info.addGroup(new GroupRef(columns.getAttribute(1)));
      info.addAggregate(new AggregateRef(columns.getAttribute(3), AggregateFormula.SUM));
      table.setAggregateInfo(info);
      table.setAggregate(true);
   }

   @Test
   void mirror() throws Exception {
      sheet();
      MirrorTableAssembly mirror =
         new MirrorTableAssembly(ws, "M1", (TableAssembly) ws.getAssembly("orders"));
      ws.addAssembly(mirror);
      mirror.updateColumnSelection();
      text("Text1", "M1");
      calendar("Cal", "M1", col("Odate"), "m2024-5");
      open();
      KpiCardFilters filters = new KpiCardFilters(box, "M1", "Odate");
      KpiTableQuery both = query(filters.getWide()).during(date(filters), JUNE_2024, MAY_2024)
         .groupBy(date(filters), Unit.MONTH);
      assertEquals(1, count(both));
      assertEquals(126976, num(both.getValue(JUNE_2024)));
      assertEquals(4032, num(both.getValue(MAY_2024)));
   }

   @Test
   void join() throws Exception {
      // C3 isn't there
      createTable("segments", new Object[][] { { null, "S1", "C1", 1 }, { null, "S2", "C2", 1 } });
      sheet();
      RelationalJoinTableAssembly join = new RelationalJoinTableAssembly(
         ws, "J", new TableAssembly[] { (TableAssembly) ws.getAssembly("orders"), sql(ws, "segments") },
         new TableAssemblyOperator[] { new TableAssemblyOperator(
            "orders", col("Customer"), "segments", col("Customer"),
            TableAssemblyOperator.INNER_JOIN) });
      ws.addAssembly(join);
      text("Text1", "J");
      calendar("Cal", "J", col("Odate"), "m2024-5");
      SelectionListVSAssembly region = list("Regions", col("Region"), "J");
      open();
      KpiCardFilters filters = new KpiCardFilters(box, "J", "Odate");
      assertEquals(JUNE_2024, filters.getDates().span());
      KpiTableQuery both = query(filters.getWide()).during(date(filters), JUNE_2024, MAY_2024)
         .groupBy(date(filters), Unit.MONTH).read();
      assertEquals(126976, num(both.getValue(JUNE_2024)));
      // G, H, J, L
      assertEquals(2752, num(both.getValue(MAY_2024)));
      click(region, "East"::equals);
      filters = new KpiCardFilters(box, "J", "Odate");
      assertEquals(576, num(query(filters.getWide()).during(date(filters), MAY_2024).read().getValue()));
   }

   @Test
   void dateWithoutTime() throws Exception {
      try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
         try {
            s.executeUpdate("drop table dayorders");
         }
         catch(SQLException ignore) {
            // not there yet
         }

         s.executeUpdate("create table dayorders (odate date, region varchar(10), " +
                            "customer varchar(10), amount int)");
         s.executeUpdate("insert into dayorders select cast(odate as date), region, customer, amount " +
                            "from orders");
      }

      String type = TYPES[0];
      TYPES[0] = XSchema.DATE;

      try {
         sheet("dayorders");
         text("Text1", "dayorders");
         calendar("Cal", "dayorders", col("Odate"), "m2024-5");
         open();
         KpiCardFilters filters = new KpiCardFilters(box, "dayorders", "Odate");
         assertEquals(JUNE_2024, filters.getDates().span());
         KpiTableQuery both = query(filters.getWide())
            .during(date(filters), JUNE_2024, days("2024-05-10", "2024-05-20"))
            .groupBy(date(filters), Unit.MONTH);
         assertEquals(1, count(both));
         assertEquals(126976, num(both.getValue(JUNE_2024)));
         assertEquals(896, num(both.getValue(days("2024-05-10", "2024-05-20"))));
         assertEquals(Arrays.asList(48, 4032, 126976),
                      trend("Text1", "dayorders", Unit.MONTH, 3, JUNE_2024));

         // a part of a day keeps the day
         assertRead(256, query(filters.getWide()).during(date(filters), new DateSpan(
            LocalDateTime.parse("2024-05-15T00:00"), LocalDateTime.parse("2024-05-15T09:30"))));
      }
      finally {
         TYPES[0] = type;
      }
   }

   /** No row is lost or doubled at the ends of a day, also when the clock changes. */
   @Test
   void firstAndLastInstants() throws Exception {
      createTable("instants", new Object[][] {
         { "2024-02-29 00:00:00", "", "", 1 }, { "2024-03-06 23:59:59.999", "", "", 2 },
         { "2024-03-07 00:00:00", "", "", 4 }, { "2024-03-13 23:59:59.999", "", "", 8 },
         { "2024-03-14 00:00:00", "", "", 16 }, { "2024-02-28 23:59:59.999", "", "", 32 },
         { "2024-03-30 23:59:59.999", "", "", 64 }, { "2024-03-31 01:00:00", "", "", 128 },
         { "2024-03-31 23:59:59.999", "", "", 256 }, { "2024-04-01 00:00:00", "", "", 512 } });
      TimeZone zone = TimeZone.getDefault();

      try {
         for(String id : new String[] { "America/New_York", "Asia/Beirut", "Asia/Tokyo" }) {
            TimeZone.setDefault(TimeZone.getTimeZone(id));
            sheet("instants");
            text("Text1", "instants");
            open();
            KpiCardFilters filters = new KpiCardFilters(box, "instants", "Odate");
            Integer[] sums = { 12, 3, 384, 64, 512 };
            DateSpan[] spans = {
               days("2024-03-07", "2024-03-13"), days("2024-02-29", "2024-03-06"),
               days("2024-03-31", "2024-03-31"), days("2024-03-30", "2024-03-30"),
               days("2024-04-01", "2024-04-01") };

            for(int i = 0; i < sums.length; i++) {
               assertRead(sums[i], query(null).during(date(filters), spans[i]));
            }

            box.dispose();
         }
      }
      finally {
         TimeZone.setDefault(zone);
      }
   }

   @Test
   void firstRows() throws Exception {
      sheet();
      TextVSAssembly text = text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      KpiCardFilters filters = filters();
      KpiTableQuery query = new KpiTableQuery(box, KpiTableQuery.bind(
         text, "orders", filters.getColumn("Amount"), "None"), filters.getStrict()).limitRows(2);
      assertEquals(1, count(query));
      assertEquals(4096, num(query.getTable().getObject(1, findColumn(query.getTable(), "Amount"))));
      assertTrue(query.getTable().moreRows(2));
      assertFalse(query.getTable().moreRows(3));
   }

   // ------------------------------------------------------------------ shared state, cache

   @Test
   void nothingSharedChanges() throws Exception {
      sheet();
      text("Text1", "orders");
      calc("orders", "Both", true, XSchema.STRING, "field['Region'] + '-' + field['Customer']");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      SelectionListVSAssembly both = list("Boths", col("Both"), "orders");
      open();
      click(region, v -> !v.equals("West"));
      click(both, v -> v.equals("East-C1") || v.equals("North-C3"));
      pickDates(calendar, "m2024-5");
      box.getData("Text1");
      Map<String, String> before = tables(true);
      String conditions = "" + region.getConditionList() + both.getConditionList();
      String values = values(region.getSelectionList()) + values(region.getStateSelectionList());
      KpiCardFilters filters = filters();
      // May of East C1 and North C3: G, I, K
      assertRead(1344, query(filters.getWide()).during(date(filters), MAY_2024));
      query(filters.getWide()).during(date(filters), JUNE_2024, days("2024-02-01", "2024-02-29"))
         .groupByPeriods().read();
      trend("Text1", Unit.MONTH, 12, JUNE_2024);
      query(null).withoutViewerFilters().read();
      assertEquals(before, tables(true));
      assertEquals(conditions, "" + region.getConditionList() + both.getConditionList());
      assertEquals(values, values(region.getSelectionList()) + values(region.getStateSelectionList()));
      box.resetDataMap("Text1");
      assertEquals(4096, num(box.getData("Text1")));
   }

   @Test
   void cachedResultsAreToldApart() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      KpiCardFilters filters = filters();
      int from = SQL.size();

      // the cache stays on
      for(int i = 0; i < 2; i++) {
         assertEquals(4032, num(query(filters.getWide()).during(date(filters), MAY_2024).read().getValue()));
         assertEquals(48, num(query(filters.getWide()).during(date(filters),
            days("2024-04-01", "2024-04-30")).read().getValue()));
         assertEquals(524287, num(query(filters.getWide()).read().getValue()));
         assertEquals(126976, num(query(filters.getStrict()).read().getValue()));
      }

      assertTrue(SQL.size() - from <= 4, "" + (SQL.size() - from));
   }

   @Test
   void unboundOutput() throws Exception {
      sheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(text);
      open();
      text.setScalarBindingInfo(new ScalarBindingInfo());
      KpiTableQuery query = new KpiTableQuery(box, text, null).read();
      assertNull(query.getTable());
      assertNull(query.getValue());
      assertNull(new KpiTableQuery(box, text, null).groupBy(col("Odate"), Unit.MONTH).read()
                    .getValue(MAY_2024));
   }

   // ------------------------------------------------------------------

   private TextVSAssembly text() {
      return (TextVSAssembly) vs.getAssembly("Text1");
   }

   private KpiCardFilters filters() throws Exception {
      return new KpiCardFilters(box, "orders", "Odate");
   }

   private static ColumnRef date(KpiCardFilters filters) {
      return filters.getDateColumn();
   }

   private KpiTableQuery query(ConditionList list) {
      return new KpiTableQuery(box, text(), list);
   }

   /** Run a query, and get the number of statements that it sends. */
   private static int count(KpiTableQuery query) throws Exception {
      AssetDataCache.getCache().clearCache();
      int from = SQL.size();
      query.read();
      return SQL.size() - from;
   }

   private static void assertRead(Integer expected, KpiTableQuery query) throws Exception {
      assertEquals(1, count(query));
      assertEquals(expected, num(query.getValue()));
      assertFalse(query.isCut());
   }

   private List<Integer> trend(String text, Unit unit, int count, DateSpan last) throws Exception {
      return trend(text, "orders", unit, count, last);
   }

   private List<Integer> trend(String text, String table, Unit unit, int count, DateSpan last)
      throws Exception
   {
      KpiCardFilters filters = new KpiCardFilters(box, table, "Odate");
      List<LocalDateTime> units = KpiPeriods.trendUnits(last.lastDay().atStartOfDay(), unit, count,
                                                        KpiFilterDates.getWeekStart());
      DateSpan span = new DateSpan(units.get(0), KpiPeriods.unitOf(
         units.get(count - 1), unit, KpiFilterDates.getWeekStart()).end());
      KpiTableQuery query =
         new KpiTableQuery(box, (OutputVSAssembly) vs.getAssembly(text), filters.getWide())
         .during(date(filters), span).groupBy(date(filters), unit);
      assertEquals(1, count(query));
      return query.getValues(units).stream().map(KpiCardFixture::num).toList();
   }

   private static void createTable(String name, Object[][] rows) throws Exception {
      try(Connection c = derby().getConnection(); Statement s = c.createStatement()) {
         createTable(s, name, rows);
      }
   }

   private static int findColumn(TableLens table, String name) {
      for(int i = 0; i < table.getColCount(); i++) {
         if(name.equals(table.getObject(0, i))) {
            return i;
         }
      }

      return fail("No column " + name);
   }

   private static double number(Object value) {
      return ((Number) value).doubleValue();
   }

   private static DateSpan days(String first, String last) {
      return DateSpan.ofDays(LocalDate.parse(first), LocalDate.parse(last));
   }

   private static final DateSpan MAY_2024 = days("2024-05-01", "2024-05-31");
   private static final DateSpan JUNE_2024 = days("2024-06-01", "2024-06-30");
}
