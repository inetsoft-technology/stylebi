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

import inetsoft.report.composition.WorksheetService;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.ConditionList;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.ScalarBindingInfo;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardData;
import org.junit.jupiter.api.*;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * No read of a KPI card shows rows that a condition hides. Each hidden row is in a period of its
 * own, so that a leak of one read gives a wrong number; the control has no condition and shows it.
 */
@Tag("core")
class KpiCardSecurityTest extends KpiCardFixture {
   private static final String[] CONDITIONS =
      { "nothing", "vpm", "worksheet", "author", "all", "vpm or" };

   private static ConditionList notSouth() {
      return is(col("Region"), "East", "West", "North");
   }

   private void hide(String how, String table, TextVSAssembly card) {
      if(how.equals("vpm") || how.equals("all")) {
         secure("region <> 'South'");
      }

      if(how.equals("vpm or")) {
         secure("region = 'East'", "region = 'West'", "region = 'North'");
      }

      if(how.equals("worksheet") || how.equals("all")) {
         ((TableAssembly) ws.getAssembly(table)).setPreConditionList(notSouth());
      }

      if(how.equals("author") || how.equals("all")) {
         card.setPreConditionList(notSouth());
      }
   }

   private KpiCardData open(String how, String table, KpiCard settings, String... dates)
      throws Exception
   {
      sheet(table);
      TextVSAssembly card = card("Card", table, settings);
      hide(how, table, card);

      if(dates.length > 0) {
         calendar("Cal", table, col("Odate"), dates);
      }

      open();
      return read(card);
   }

   private void close() {
      tearDown();
      setUp();
   }

   @Test
   void theNewestDateShown() throws Exception {
      for(String how : CONDITIONS) {
         boolean leak = how.equals("nothing");
         KpiCardData data = open(how, "secured", withTrend(months()));
         // a hidden row of July
         assertEquals(leak ? "July 2024" : "June 2024", data.period(), how);
         assertEquals(leak ? 524288 : 126976, num(data.value()), how);
         assertEquals(leak ? 524288 : 126976, points(data).get(11), how);
         assertNull(data.error(), how);
         close();
      }
   }

   /** The newest date past the viewer's filters, which decides if the month is finished. */
   @Test
   void theNewestDate() throws Exception {
      List<Object[]> rows = new ArrayList<>(List.of(until("2024-06-10")));
      rows.add(new Object[] { "2024-06-30 10:00:00", "South", "C9", 8388608 });
      createTable("unfinished", rows.toArray(Object[][]::new));

      for(String how : CONDITIONS) {
         boolean leak = how.equals("nothing");
         KpiCardData data = open(how, "unfinished", months(), "m2024-5");
         assertEquals(leak ? 4032 : 64, num(data.previous()), how);
         assertEquals(leak ? 8392704 : 4096, num(data.value()), how);
         close();
      }
   }

   @Test
   void thePeriodsAndTheTrend() throws Exception {
      for(String how : CONDITIONS) {
         boolean leak = how.equals("nothing");

         // the value and the earlier period alone, then together
         for(ThisPeriod period : new ThisPeriod[] { ThisPeriod.FOLLOW, ThisPeriod.DATE }) {
            KpiCard settings = withTrend(months());
            settings.setThisPeriod(period);
            settings.setDateValue("2024-06-15");
            KpiCardData data = open(how, "secured", settings, "m2024-5");
            String name = how + " " + period;
            assertEquals(leak ? 2224128 : 126976, num(data.value()), name);
            assertEquals(leak ? 1052608 : 4032, num(data.previous()), name);
            assertEquals(leak ? 4194308 : 4, points(data).get(7), name);
            assertEquals(leak ? 1052608 : 4032, points(data).get(10), name);
            assertEquals(period == ThisPeriod.FOLLOW ? 4 : 3, reads, name);
            close();
         }

         // the month to the newest date and the one before
         KpiCard settings = months();
         settings.setComparison(Comparison.LAST_N);
         settings.setComparisonUnit(Period.MONTH);
         settings.setCount(1);
         KpiCardData data = open(how, "secured", settings);
         assertEquals(leak ? 638976 : 126976, num(data.value()), how);
         assertEquals(leak ? 2113024 : 4032, num(data.previous()), how);
         close();

         assertEquals(leak ? 8388607 : 524287, num(open(how, "secured", new KpiCard()).value()), how);
         close();
      }
   }

   /** Read a row, and the trend from its own table, which the card's conditions aren't on. */
   @Test
   void aRowAndItsTrend() throws Exception {
      createTable("kpirows", new Object[][] { { "2024-06-01 10:00:00", "South", "C9", 7 },
                                           { "2024-06-02 10:00:00", "East", "C1", 5 },
                                           { "2024-06-03 10:00:00", "South", "C9", 9 } });

      for(String how : CONDITIONS) {
         boolean leak = how.equals("nothing");
         sheet("kpirows");
         sql(ws, "secured");
         KpiCard settings = withTrend(new KpiCard());
         settings.setMode(Mode.ROW);
         settings.setTargetColumn("Amount");
         settings.setTrendTable("secured");
         settings.setTrendDateField("Odate");
         settings.setTrendMeasure("Amount");
         TextVSAssembly card = turn(text("Card", "kpirows", "Amount", "None"), settings);
         hide(how, "kpirows", card);

         if(how.equals("worksheet") || how.equals("all")) {
            ((TableAssembly) ws.getAssembly("secured")).setPreConditionList(notSouth());
         }

         open();
         KpiCardData data = read(card);
         assertEquals(leak ? 7 : 5, num(data.value()), how);
         assertEquals(leak ? 7 : 5, num(data.target()), how);
         assertEquals(leak ? "South" : "East", data.fields().get("Region"), how);
         assertEquals(leak, data.moreRows(), how);
         boolean open = leak || how.equals("author");
         assertEquals(open ? 524288 : 126976, points(data).get(11), how);
         close();
      }
   }

   // ------------------------------------------------------------------ hidden columns

   /**
    * A rule hides the date field or the measure, and the worksheet still offers it. The product
    * leaves out the conditions on it, so the sum of all rows would pass for a period's.
    */
   @Test
   void aHiddenDateOrMeasure() throws Exception {
      for(String column : new String[] { "Odate", "Amount" }) {
         for(ThisPeriod period : ThisPeriod.values()) {
            for(String filter : new String[] { null, "m2024-5" }) {
               for(boolean trend : new boolean[] { true, false }) {
                  sheet();
                  KpiCard settings = trend ? withTrend(months()) : months();
                  settings.setThisPeriod(period);
                  settings.setDateValue("2024-06-15");
                  settings.setTargetValue("100");
                  TextVSAssembly card = card("Card", "orders", settings);
                  text("Twin", "orders");

                  if(filter != null) {
                     calendar("Cal", "orders", col("Odate"), filter);
                  }

                  hideColumn(column.toLowerCase());
                  open();
                  String name = column + " " + period + " " + filter + " " + trend;
                  assertEquals(column.equals("Odate") ? 524287 : null, num(box.getData("Twin")),
                               "premise: " + name);
                  List<Exception> messages = new ArrayList<>();
                  WorksheetService.ASSET_EXCEPTIONS.set(messages);
                  KpiCardData data;

                  try {
                     data = read(card);
                  }
                  finally {
                     WorksheetService.ASSET_EXCEPTIONS.remove();
                  }

                  assertHidden(data, column, name);
                  assertEquals(100, num(data.target()), name);
                  assertEquals(0, reads, name);
                  // only the author's form tells the name
                  assertEquals(List.of(), messages, name);
                  assertFalse(info(card).getText().contains(column), info(card).getText());
                  assertEquals(data, box.readCard((TextVSAssembly) card.clone()), name);
                  close();
               }
            }
         }
      }
   }

   private static void assertHidden(KpiCardData data, String column, String name) {
      assertValues(null, null, data);
      assertNull(data.change(), name);
      assertNull(data.targetChange(), name);
      assertNull(data.period(), name);
      assertNull(data.compareLabel(), name);
      assertEquals(List.of(), data.trend(), name);
      assertEquals("The card cannot use the column " + column + ".", data.error(), name);
   }

   /** The value of a card that needs no date is the one of a text. */
   @Test
   void aHiddenDateThatOnlyTheTrendNeeds() throws Exception {
      for(boolean trend : new boolean[] { true, false }) {
         sheet();
         KpiCard settings = trend ? withTrend(months()) : months();
         settings.setComparison(Comparison.NONE);
         TextVSAssembly card = card("Card", "orders", settings);
         text("Twin", "orders");
         hideColumn("odate");
         open();
         KpiCardData data = read(card);
         assertValues(524287, null, data);
         assertEquals(num(box.getData("Twin")), num(data.value()));
         assertEquals(List.of(), data.trend());
         assertEquals(trend ? "The card cannot use the column Odate." : null, data.error());
         assertEquals(1, reads);
         close();
      }
   }

   /** The worksheet's own names, its mirrors and joins, and date levels lead to the hidden column. */
   @Test
   void aHiddenColumnByAnotherName() throws Exception {
      createTable("segments", new Object[][] { { null, "S1", "C1", 1 }, { null, "S2", "C2", 1 },
                                               { null, "S3", "C3", 1 } });

      for(String hidden : new String[] { "odate", "amount" }) {
         for(String table : new String[] { "orders", "mirror", "join" }) {
            sheet();
            TableAssembly orders = (TableAssembly) ws.getAssembly("orders");
            ColumnSelection columns = orders.getColumnSelection(false);
            ((ColumnRef) columns.getAttribute("Odate")).setAlias("Day of it");
            ((ColumnRef) columns.getAttribute("Amount")).setAlias("Total");
            orders.setColumnSelection(columns, false);
            orders.resetColumnSelection();
            ws.addAssembly(new MirrorTableAssembly(ws, "mirror", null, false, orders));
            ws.addAssembly(new RelationalJoinTableAssembly(
               ws, "join", new TableAssembly[] { orders, sql(ws, "segments") },
               new TableAssemblyOperator[] { new TableAssemblyOperator(
                  "orders", col("Customer"), "segments", col("Customer"),
                  TableAssemblyOperator.INNER_JOIN) }));
            KpiCard settings = withTrend(months());
            settings.setDateField("Day of it");
            TextVSAssembly card = turn(text("Card", table, "Total", "Sum"), settings);
            ScalarBindingInfo binding = card.getScalarBindingInfo();
            binding.setColumn((ColumnRef) ((TableAssembly) ws.getAssembly(table))
               .getColumnSelection(true).getAttribute("Total"));
            open();
            assertValues(126976, 4032, read(card));
            // the rule comes while the dashboard is open
            hideColumn(hidden);
            assertHidden(read(card), hidden.equals("odate") ? "Day of it" : "Total",
                         table + " " + hidden);
            close();
         }
      }
   }

   /** A rule on a column that the card doesn't use changes nothing, nor does an empty table. */
   @Test
   void anotherHiddenColumn() throws Exception {
      createTable("norows", new Object[0][]);

      for(String table : new String[] { "orders", "norows" }) {
         for(String hidden : new String[] { null, "customer" }) {
            sheet(table);
            TextVSAssembly card = card("Card", table, withTrend(months()));
            calendar("Cal", table, col("Odate"), "m2024-5");

            if(hidden != null) {
               hideColumn(hidden);
            }

            open();
            KpiCardData data = read(card);
            boolean empty = table.equals("norows");
            assertValues(empty ? null : 126976, empty ? null : 4032, data);
            assertEquals("June 2024", data.period());
            assertNull(data.error(), table + " " + hidden);
            assertEquals(4, reads, table + " " + hidden);
            close();
         }
      }
   }

   /** The product leaves out a condition on a hidden column for each object, a card is no exception. */
   @Test
   void aConditionOnAHiddenColumn() throws Exception {
      sheet("secured");
      TextVSAssembly card = card("Card", "secured", months());
      TextVSAssembly twin = text("Twin", "secured");
      card.setPreConditionList(notSouth());
      twin.setPreConditionList(notSouth());
      calendar("Cal", "secured", col("Odate"), "m2024-5");
      open();
      assertValues(126976, 4032, read(card));
      hideColumn("region");
      KpiCardData data = read(card);
      box.resetDataMap("Twin");
      assertEquals(num(box.getData("Twin")), num(data.value()));
      assertEquals("June 2024", data.period());
   }

   /** Read a row: the other columns are shown, and the trend needs both of its own. */
   @Test
   void aHiddenColumnOfARow() throws Exception {
      for(String hidden : new String[] { "Amount", "Odate" }) {
         sheet("visits");
         sql(ws, "orders");
         KpiCard settings = withTrend(new KpiCard());
         settings.setMode(Mode.ROW);
         settings.setTargetColumn("Amount");
         settings.setTrendTable("orders");
         settings.setTrendDateField("Odate");
         settings.setTrendMeasure("Amount");
         TextVSAssembly card = turn(text("Card", "visits", "Amount", "None"), settings);
         hideColumn(hidden.toLowerCase());
         open();
         KpiCardData data = read(card);
         boolean measure = hidden.equals("Amount");
         assertEquals(measure ? null : 1, num(data.value()), hidden);
         assertEquals(measure ? null : 1, num(data.target()), hidden);
         assertEquals("East", data.fields().get("Region"), hidden);
         assertFalse(data.fields().containsKey(hidden), hidden);
         assertEquals(List.of(), data.trend(), hidden);
         assertEquals("The card cannot use the column " + hidden + ".", data.error());
         close();
      }
   }

   /** What a formula gives without its column isn't foreseen, but it is never another period's. */
   @Test
   void aFormulaOfAHiddenColumn() throws Exception {
      for(String hidden : new String[] { "amount", "odate" }) {
         for(String filter : new String[] { null, "m2024-5" }) {
            boolean date = hidden.equals("odate");
            String measure = date ? "Amount" : "Twice";
            sheet();
            calc("orders", "Twice", true, XSchema.DOUBLE, "field['Amount'] * 2");
            calc("orders", "Next", true, XSchema.TIME_INSTANT, "field['Odate']");
            KpiCard settings = withTrend(months());
            settings.setDateField(date ? "Next" : "Odate");
            TextVSAssembly card = turn(text("Card", "orders", measure, "Sum"), settings);

            if(filter != null) {
               calendar("Cal", "orders", col("Odate"), filter);
            }

            open();
            assertEquals(date ? 126976 : 253952, num(read(card).value()));
            hideColumn(hidden);
            KpiCardData data = read(card);
            assertValues(null, null, data);
            assertEquals(List.of(), data.trend());
            close();
         }
      }
   }

   /** A limit on the date itself, which is not the viewer's: the periods stay inside it. */
   @Test
   void limitsOnTheDate() throws Exception {
      Object[][] cases = {
         // from, to, value, earlier value
         { "2023-01-01", "2024-06-21", 28672, 960 }, { "2024-05-10", "2024-07-01", 126976, 3968 },
         // equal to the calendar's own condition
         { "2024-06-01", "2024-07-01", 126976, null } };

      for(Object[] test : cases) {
         for(String how : new String[] { "vpm", "worksheet", "author" }) {
            sheet();
            TextVSAssembly card = card("Card", "orders", withTrend(months()));
            ConditionList list = between(col("Odate"), (String) test[0], (String) test[1]);

            switch(how) {
            case "vpm" -> secure("odate between '" + test[0] + " 00:00:00' and '" +
                                    java.time.LocalDate.parse((String) test[1]).minusDays(1) +
                                    " 23:59:59'");
            case "worksheet" -> ((TableAssembly) ws.getAssembly("orders")).setPreConditionList(list);
            default -> card.setPreConditionList(list);
            }

            calendar("Cal", "orders", col("Odate"), "m2024-5");
            open();
            KpiCardData data = read(card);
            String name = how + " " + Arrays.toString(test);
            assertEquals(test[2], num(data.value()), name);
            assertEquals(test[3], num(data.previous()), name);
            assertEquals(test[2], points(data).get(11), name);
            close();
         }
      }
   }
}
