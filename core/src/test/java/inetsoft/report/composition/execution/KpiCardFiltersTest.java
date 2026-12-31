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
import inetsoft.report.composition.execution.KpiFilterDates.Kind;
import inetsoft.test.SreeHome;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.DateSpan;
import inetsoft.uql.viewsheet.vslayout.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.awt.Dimension;
import java.awt.Point;
import java.time.LocalDate;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which selections a KPI card leaves out, and which picks it brings back.
 */
@SreeHome
@Tag("core")
class KpiCardFiltersTest extends KpiCardFixture {
   // ------------------------------------------------------------------ left out

   @Test
   void selectionsOnTheDateAreLeftOut() throws Exception {
      Map<String, String> left = new LinkedHashMap<>();
      left.put("month slider", "2024-06-01 2024-06-30");
      left.put("day slider", "2024-06-10 2024-06-20");
      left.put("month list", "2024-06-01 2024-06-30");
      left.put("quarter list", "2024-04-01 2024-06-30");
      left.put("year list", "2024-01-01 2024-12-31");
      left.put("year month tree", "2024-06-01 2024-06-30");
      left.put("calendar", "2024-06-01 2024-06-30");

      for(Map.Entry<String, String> entry : left.entrySet()) {
         String what = entry.getKey();
         sheet();
         text("Text1", "orders");
         levels("orders", DateRangeRef.YEAR_INTERVAL, DateRangeRef.QUARTER_INTERVAL,
                DateRangeRef.MONTH_INTERVAL);
         SelectionVSAssembly selection = switch(what) {
            case "month slider" -> slider("Date", "orders", TimeInfo.MONTH, col("Odate"));
            case "day slider" -> slider("Date", "orders", TimeInfo.DAY, col("Odate"));
            case "month list" ->
               list("Date", levelCol(DateRangeRef.MONTH_INTERVAL), "orders");
            case "quarter list" ->
               list("Date", levelCol(DateRangeRef.QUARTER_INTERVAL), "orders");
            case "year list" -> list("Date", levelCol(DateRangeRef.YEAR_INTERVAL), "orders");
            case "year month tree" -> tree("Date", "orders", levelCol(DateRangeRef.YEAR_INTERVAL),
                                           levelCol(DateRangeRef.MONTH_INTERVAL));
            default -> calendar("Date", "orders", col("Odate"), "m2024-5");
         };
         SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
         open();

         switch(what) {
         case "month slider" -> {
            ((TimeSliderVSAssembly) selection).setUpperInclusiveValue(true);
            click(selection, v -> v != null && v.contains("2024-06"));
         }
         case "day slider" -> {
            ((TimeSliderVSAssembly) selection).setUpperInclusiveValue(true);
            click(selection, v -> v.contains("2024-06-01") || v.contains("2024-06-020"));
         }
         case "quarter list" -> click(selection, v -> v != null && v.contains("2024-04"));
         case "year list" -> click(selection, v -> v != null && v.contains("2024"));
         case "calendar" -> { }
         default -> click(selection, v -> v != null && v.contains("2024-06"));
         }

         KpiCardFilters filters = filters();
         assertEquals(span(entry.getValue()), filters.getDates().span(),
                      what + " " + selection.getConditionList());
         assertNotNull(filters.getStrict(), what);
         assertNull(filters.getWide(), what);
         assertEquals(4032, may(filters), what);

         click(region, "East"::equals);
         filters = filters();
         assertEquals(576, may(filters), what);
         assertEquals(span(entry.getValue()), filters.getDates().span(), what);
         box.dispose();
      }
   }

   @Test
   void withoutSelections() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"));
      slider("Slider", "orders", TimeInfo.MONTH, col("Odate"));
      open();
      KpiCardFilters filters = filters();
      assertNull(filters.getStrict());
      assertNull(filters.getWide());
      assertEquals(Kind.NONE, filters.getDates().kind());
   }

   @Test
   void comparingCalendarIsLeftOut() throws Exception {
      sheet();
      text("Text1", "orders");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      calendar.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      calendar.setPeriod(true);
      calendar.setDates(new String[] { "m2024-3", "m2024-5" });
      open();
      KpiCardFilters filters = filters();
      assertEquals(Kind.GAPS, filters.getDates().kind());
      assertNull(filters.getWide());
      assertEquals(48 + 126976, num(query(filters.getStrict()).read().getValue()));
   }

   @Test
   void selectionTheViewerCanSee() throws Exception {
      // how, left out or kept
      Map<String, Boolean> cases = new LinkedHashMap<>();
      cases.put("other tab", true);
      cases.put("pop-up", true);
      cases.put("property", false);
      cases.put("script", false);
      cases.put("hidden group", false);

      for(Map.Entry<String, Boolean> entry : cases.entrySet()) {
         String how = entry.getKey();
         sheet();
         TextVSAssembly text = text("Text1", "orders");
         CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"), "m2024-5");

         switch(how) {
         case "property" -> calendar.getVSAssemblyInfo().setVisibleValue("hide");
         case "pop-up" -> {
            TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getInfo();
            info.setPopOptionValue(PopVSAssemblyInfo.POP_OPTION);
            info.setPopComponentValue("Cal");
         }
         case "hidden group", "other tab" -> {
            calendar("Other", "orders", col("Odate"));
            AbstractContainerVSAssembly group = how.equals("other tab") ?
               new TabVSAssembly(vs, "G") : new GroupContainerVSAssembly(vs, "G");
            vs.addAssembly(group);
            group.setAssemblies(new String[] { "Other", "Cal" });

            if(group instanceof TabVSAssembly tab) {
               tab.setSelectedValue("Other");
            }
            else {
               group.getVSAssemblyInfo().setVisibleValue("hide");
            }
         }
         default -> { }
         }

         open();

         if(how.equals("script")) {
            calendar.getVSAssemblyInfo().setVisible("false");
         }

         KpiCardFilters filters = filters();
         assertEquals(126976, num(query(filters.getStrict()).read().getValue()), how);

         if(entry.getValue()) {
            assertEquals(span("2024-06-01 2024-06-30"), filters.getDates().span(), how);
            assertEquals(4032, may(filters), how);
         }
         else {
            // it limits the data, and says nothing about the card's period
            assertEquals(Kind.NONE, filters.getDates().kind(), how);
            assertNull(may(filters), how);
         }

         box.dispose();
      }
   }

   /** A layout and the print mode hide a filter that the viewer has on the desktop. */
   @Test
   void selectionThatOnlyALayoutOrThePrintHides() throws Exception {
      // how, left out or kept
      Map<String, Boolean> cases = new LinkedHashMap<>();
      cases.put("layout", true);
      cases.put("layout, in a group", true);
      cases.put("layout, in another tab", true);
      cases.put("layout, in an embedded dashboard", true);
      cases.put("layout, hidden by the author", false);
      cases.put("layout, in a group hidden by the author", false);
      cases.put("print", true);
      cases.put("print, in a group", true);
      cases.put("print, in an embedded dashboard", true);
      cases.put("print, hidden by the author", false);

      for(Map.Entry<String, Boolean> entry : cases.entrySet()) {
         String how = entry.getKey();
         boolean print = how.startsWith("print");
         sheet();
         text("Text1", "orders");
         VSAssembly place = calendar("Cal", "orders", col("Odate"), "m2024-5");
         String onPrint = print ? "" + VSAssembly.HIDE_ON_PRINT : "show";

         if(how.contains("group") || how.contains("tab")) {
            calendar("Other", "orders", col("Odate"));
            AbstractContainerVSAssembly group = how.contains("tab") ?
               new TabVSAssembly(vs, "G") : new GroupContainerVSAssembly(vs, "G");
            vs.addAssembly(group);
            group.setAssemblies(new String[] { "Other", "Cal" });
            place = group;

            if(group instanceof TabVSAssembly tab) {
               tab.setSelectedValue("Other");
            }
         }

         // the dashboard that the filter is in stands for the embedded one
         place = how.contains("embedded") ? vs : place;
         place.getVSAssemblyInfo().setVisibleValue(how.contains("by the author") ? "hide" : onPrint);

         if(how.contains("embedded") && !print) {
            vs.getVSAssemblyInfo().setLayoutVisible(VSAssembly.ALWAYS_HIDE);
         }
         else if(!print) {
            ViewsheetLayout layout = new ViewsheetLayout();
            layout.setVSAssemblyLayouts(new ArrayList<>(List.of(
               new VSAssemblyLayout("Text1", new Point(0, 0), new Dimension(200, 100)))));
            vs = layout.apply(vs);
         }

         vs.setPrintMode(print);
         open();
         assertFalse(((VSAssembly) vs.getAssembly("Cal")).isVisible(), "premise: " + how);
         KpiCardFilters filters = filters();
         assertEquals(126976, num(query(filters.getStrict()).read().getValue()), how);
         assertEquals(entry.getValue(), filters.isFilteredByViewer(), how);

         if(entry.getValue()) {
            assertEquals(span("2024-06-01 2024-06-30"), filters.getDates().span(), how);
            assertEquals(4032, may(filters), how);
         }
         else {
            assertEquals(Kind.NONE, filters.getDates().kind(), how);
            assertNull(may(filters), how);
         }

         box.dispose();
      }
   }

   @Test
   void hiddenAndVisibleSelections() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Hidden", "orders", col("Odate"), "y2024").getVSAssemblyInfo().setVisibleValue("hide");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      KpiCardFilters filters = filters();
      assertEquals(span("2024-06-01 2024-06-30"), filters.getDates().span());
      assertEquals(4032, may(filters));
      // without T, of November 2023, and A
      assertEquals(131070, num(query(filters.getWide()).read().getValue()));
   }

   @Test
   void disabledSelectionFiltersNothing() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5").getVSAssemblyInfo().setEnabledValue("false");
      open();
      KpiCardFilters filters = filters();
      assertNull(filters.getStrict());
      assertEquals(Kind.NONE, filters.getDates().kind());
      assertEquals(524287, num(box.getData("Text1")));
   }

   /** Planned rows run to 30 June, actual ones to 5 June. The author's hidden list keeps the actual. */
   @Test
   void theNewestDateKeepsWhatTheAuthorHid() throws Exception {
      createTable("plans", new Object[][] {
         { "2024-05-05 10:00:00", "Actual", "C1", 1 }, { "2024-05-20 10:00:00", "Actual", "C2", 2 },
         { "2024-06-05 10:00:00", "Actual", "C1", 4 }, { "2024-06-30 10:00:00", "Plan", "C1", 8 } });
      sheet("plans");
      TextVSAssembly text = text("Text1", "plans");
      SelectionListVSAssembly hidden = list("Hidden", col("Region"), "plans");
      hidden.getVSAssemblyInfo().setVisibleValue("hide");
      SelectionListVSAssembly customer = list("Customers", col("Customer"), "plans");
      CalendarVSAssembly calendar = calendar("Cal", "plans", col("Odate"));
      open();
      click(hidden, "Actual"::equals);
      KpiCardFilters filters = new KpiCardFilters(box, "plans", "Odate");
      assertEquals("2024-06-05 10:00:00.0", newest(text, filters, filters.getHidden()));
      // the premise: without it a plan is the newest
      assertEquals("2024-06-30 10:00:00.0", newest(text, filters, null));
      // nothing of the viewer's
      assertFalse(filters.isFilteredByViewer());

      click(customer, "C2"::equals);
      filters = new KpiCardFilters(box, "plans", "Odate");
      assertTrue(filters.isFilteredByViewer());
      assertEquals("2024-05-20 10:00:00.0", newest(text, filters, filters.getStrict()));
      assertEquals("2024-06-05 10:00:00.0", newest(text, filters, filters.getHidden()));

      // the hidden picks that the viewer's dates exclude count again
      click(customer, v -> true);
      click(hidden, v -> true);
      pickDates(calendar, "m2024-4");
      assertFalse(String.valueOf(hidden.getConditionList()).contains("Plan"));
      filters = new KpiCardFilters(box, "plans", "Odate");
      assertEquals("2024-06-30 10:00:00.0", newest(text, filters, filters.getHidden()));
   }

   private String newest(TextVSAssembly text, KpiCardFilters filters, ConditionList list)
      throws Exception
   {
      return String.valueOf(new KpiTableQuery(
         box, KpiTableQuery.bind(text, "plans", filters.getDateColumn(), "Max"), list)
         .withoutViewerFilters().read().getValue());
   }

   /** The dates picked stay the card's period when another filter has no rows in some of them. */
   @Test
   void anotherSelectionDoesNotShortenTheDates() throws Exception {
      // the picked months, a region, the dates
      Object[][] cases = {
         // North has rows in May only
         { List.of("2024-04", "2024-05", "2024-06"), "North", "2024-04-01 2024-06-30" },
         // West has none in March, the month in the middle
         { List.of("2024-02", "2024-03", "2024-04"), "West", "2024-02-01 2024-04-30" } };

      for(boolean list : new boolean[] { true, false }) {
         for(Object[] test : cases) {
            sheet();
            text("Text1", "orders");
            levels("orders", DateRangeRef.YEAR_INTERVAL, DateRangeRef.MONTH_INTERVAL);
            SelectionVSAssembly dates = list ?
               list("Date", levelCol(DateRangeRef.MONTH_INTERVAL), "orders") :
               tree("Date", "orders", levelCol(DateRangeRef.YEAR_INTERVAL),
                    levelCol(DateRangeRef.MONTH_INTERVAL));
            SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
            open();
            List<?> months = (List<?>) test[0];
            click(dates, v -> v != null && months.stream().anyMatch(m -> v.contains((String) m)));
            assertEquals(span((String) test[2]), filters().getDates().span());
            String before = String.valueOf(dates.getConditionList());
            click(region, test[1]::equals);
            // the premise: the product drops the months without rows
            assertNotEquals(before, String.valueOf(dates.getConditionList()));
            KpiCardFilters filters = filters();
            assertEquals(span((String) test[2]), filters.getDates().span(), list + " " + test[1]);
            // the value is the text's
            assertEquals(num(box.getData("Text1")), num(query(filters.getStrict()).read().getValue()));
            box.dispose();
         }
      }

      // two filters of the dates still leave what both have
      sheet();
      text("Text1", "orders");
      levels("orders", DateRangeRef.MONTH_INTERVAL);
      SelectionListVSAssembly months =
         list("Date", levelCol(DateRangeRef.MONTH_INTERVAL), "orders");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      open();
      click(months, v -> v != null && v.startsWith("2024-0"));
      pickDates(calendar, "m2024-5");
      assertEquals(span("2024-06-01 2024-06-30"), filters().getDates().span());
   }

   /** A selection whose script changes in the second update stays what it was in the first. */
   @Test
   void datesAndConditionsAreOfOneState() throws Exception {
      sheet();
      text("Text1", "orders");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();
      ViewsheetSandbox changing = org.mockito.Mockito.spy(box);
      org.mockito.Mockito.doAnswer(inv -> {
         Object result = inv.callRealMethod();
         calendar.getVSAssemblyInfo().setVisible("false");
         return result;
      }).when(changing).getMergedConditionList(
         org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean(),
         org.mockito.ArgumentMatchers.any());
      KpiCardFilters filters = new KpiCardFilters(changing, "orders", "Odate");
      assertEquals(span("2024-06-01 2024-06-30"), filters.getDates().span());
      assertNull(filters.getWide());
   }

   // ------------------------------------------------------------------ kept

   @Test
   void selectionsWithOtherFieldsAreKept() throws Exception {
      for(String what : new String[] { "mixed tree", "mixed slider", "calculated month",
                                       "parent-child tree" })
      {
         sheet();
         text("Text1", "orders");
         calc("orders", "Mon", true, XSchema.STRING,
              "field['Odate'] == null ? null : 'm' + (field['Odate'].getMonth() + 1)");
         SelectionVSAssembly selection = switch(what) {
            case "mixed tree" -> tree("Date", "orders", col("Region"), col("Odate"));
            case "mixed slider" ->
               slider("Date", "orders", TimeInfo.MEMBER, col("Region"), col("Odate"));
            case "parent-child tree" -> {
               SelectionTreeVSAssembly tree = tree("Date", "orders", col("Odate"));
               tree.setMode(SelectionTreeVSAssemblyInfo.ID);
               tree.setParentIDValue("Odate");
               tree.setIDValue("Odate");
               tree.setLabelValue("Odate");
               yield tree;
            }
            default -> list("Date", col("Mon"), "orders");
         };
         open();

         if(what.equals("parent-child tree")) {
            CompositeSelectionValue root = new CompositeSelectionValue();
            SelectionList picks = new SelectionList();
            SelectionValue pick = new SelectionValue("2024-06-05 10:00:00", "2024-06-05 10:00:00");
            pick.setSelected(true);
            picks.addSelectionValue(pick);
            root.setSelectionList(picks);
            ((SelectionTreeVSAssembly) selection).setStateCompositeSelectionValue(root);
            assertNotNull(selection.getConditionList());
         }
         else {
            click(selection, v -> v != null && (v.equals("m6") || v.contains("2024-06-05")));
         }

         KpiCardFilters filters = filters();
         assertEquals(Kind.NONE, filters.getDates().kind(), what);
         assertEquals(String.valueOf(filters.getStrict()), String.valueOf(filters.getWide()), what);
         assertNull(may(filters), what);
         box.dispose();
      }
   }

   @Test
   void selectionOnAnotherTable() throws Exception {
      sheet();
      sql(ws, "visits");
      MirrorTableAssembly mirror =
         new MirrorTableAssembly(ws, "M1", (TableAssembly) ws.getAssembly("orders"));
      ws.addAssembly(mirror);
      mirror.updateColumnSelection();
      text("Text1", "M1");
      calendar("Other", "visits", col("Odate"), "m2024-4");
      calendar("Up", "orders", col("Odate"), "m2024-5");
      open();
      // the filter of the table below stays, the other table's isn't there
      KpiCardFilters filters = new KpiCardFilters(box, "M1", "Odate");
      assertNull(filters.getStrict());
      assertEquals(Kind.NONE, filters.getDates().kind());
      assertNull(may(filters));
      assertEquals(126976, num(query(filters.getWide()).read().getValue()));
   }

   @Test
   void selectionOnTwoTables() throws Exception {
      sheet();
      sql(ws, "visits");
      text("Text1", "orders");
      calendar("Cal", "visits", col("Odate"), "m2024-5").setTableNames(List.of("visits", "orders"));
      open();
      KpiCardFilters filters = filters();
      assertEquals(span("2024-06-01 2024-06-30"), filters.getDates().span());
      assertEquals(4032, may(filters));
   }

   @Test
   void withoutADateField() throws Exception {
      sheet();
      text("Text1", "orders");
      calendar("Cal", "orders", col("Odate"), "m2024-5");
      open();

      // none, one that isn't there, one that holds no dates
      for(String field : new String[] { null, "Gone", "Region" }) {
         KpiCardFilters filters = new KpiCardFilters(box, "orders", field);
         assertNull(filters.getDateColumn(), field);
         assertEquals(Kind.NONE, filters.getDates().kind());
         assertEquals(126976, num(query(filters.getWide()).read().getValue()));
      }

      assertNull(new KpiCardFilters(box, "gone", "Odate").getDateColumn());
      assertFalse(filters().isCube());
   }

   @Test
   void conditionsThatWereNotReadAreNotNone() throws Exception {
      sheet();
      text("Text1", "orders");
      open();
      KpiCardFilters filters = new KpiCardFilters(box, "gone", "Odate");
      assertThrows(IllegalStateException.class, filters::getStrict);
      assertThrows(IllegalStateException.class, filters::getWide);
      assertThrows(IllegalStateException.class, filters::getHidden);
   }

   /** Whatever other objects have read before. */
   @Test
   void calculatedDateField() throws Exception {
      // conditions of the text, a calendar on the field
      boolean[][] cases = { { true, false }, { false, false }, { true, true }, { false, true } };

      for(boolean[] test : cases) {
         String name = Arrays.toString(test);
         sheet();
         TextVSAssembly text = text("Text1", "orders");
         calc("orders", "CDate", true, XSchema.TIME_INSTANT, "field['Odate']");
         calc("orders", "Twice", true, XSchema.INTEGER, "field['Amount'] * 2");

         // a text with conditions of its own reads a private worksheet
         if(test[0]) {
            text.setPreConditionList(is(col("Region"), "East", "West", "North"));
         }

         if(test[1]) {
            calendar("Cal", "orders", col("CDate"), "m2024-5");
         }

         open();
         box.getData("Text1");
         Map<String, String> before = tables(true);
         KpiCardFilters filters = new KpiCardFilters(box, "orders", "CDate");
         assertNotNull(filters.getDateColumn(), name);
         assertNotNull(filters.getColumn("Twice"), name);
         assertEquals(test[1] ? span("2024-06-01 2024-06-30") : null, filters.getDates().span());
         assertEquals(4032, may(filters), name);
         assertEquals(before, tables(true));
         box.dispose();
      }
   }

   @Test
   void dateFieldThatIsALevel() throws Exception {
      String month = DateRangeRef.getName("Odate", DateRangeRef.MONTH_INTERVAL);
      // the selection's field, its picks, the dates; null: kept
      Object[][] cases = {
         { levelCol(DateRangeRef.MONTH_INTERVAL), "2024-06", "2024-06-01 2024-06-30" },
         // coarser levels of the same column
         { levelCol(DateRangeRef.QUARTER_INTERVAL), "2024-04", "2024-04-01 2024-06-30" },
         { levelCol(DateRangeRef.YEAR_INTERVAL), "2024", "2024-01-01 2024-12-31" },
         // finer ones, which cut a month
         { levelCol(DateRangeRef.DAY_INTERVAL), "2024-06-05", null },
         { col("Odate"), "2024-06-05", null } };

      for(Object[] test : cases) {
         sheet();
         text("Text1", "orders");
         levels("orders", DateRangeRef.YEAR_INTERVAL, DateRangeRef.QUARTER_INTERVAL,
                DateRangeRef.MONTH_INTERVAL, DateRangeRef.DAY_INTERVAL);
         SelectionListVSAssembly list = list("Date", (ColumnRef) test[0], "orders");
         open();
         click(list, v -> v != null && v.contains((String) test[1]));
         KpiCardFilters filters = new KpiCardFilters(box, "orders", month);
         assertNotNull(filters.getDateColumn());
         String name = test[0].toString();

         if(test[2] != null) {
            assertEquals(span((String) test[2]), filters.getDates().span(), name);
            assertNull(filters.getWide(), name);
            assertEquals(4032, may(filters), name);
         }
         else {
            assertEquals(Kind.NONE, filters.getDates().kind(), name);
            assertNull(may(filters), name);
            assertEquals(4096, num(query(filters.getWide()).read().getValue()), name);
         }

         box.dispose();
      }
   }

   // ------------------------------------------------------------------ picks

   /** East and North, then June, in which North has no rows. */
   @Test
   void picksExcludedByTheDateComeBack() throws Exception {
      sheet();
      text("Text1", "orders");
      text("Text2", "orders");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      click(region, v -> v.equals("East") || v.equals("North"));
      pickDates(calendar, "m2024-5");
      String before = values(region.getStateSelectionList()) + values(region.getSelectionList()) +
         region.getConditionList();
      Map<String, String> tables = tables(true);
      // the premise: North doesn't filter any more
      assertFalse(String.valueOf(region.getConditionList()).contains("North"));
      KpiCardFilters filters = filters();
      assertEquals(1856, may(filters));
      assertEquals(53248, num(query(filters.getWide()).during(filters.getDateColumn(),
         span("2024-06-01 2024-06-30")).read().getValue()));
      assertEquals(53248, num(query(filters.getStrict()).read().getValue()));

      // nothing else sees it
      assertEquals(before, values(region.getStateSelectionList()) +
         values(region.getSelectionList()) + region.getConditionList());
      assertEquals(tables, tables(true));
      box.resetDataMap("Text2");
      assertEquals(53248, num(box.getData("Text2")));

      // without a date filter the excluded picks stay out
      calendar.getVSAssemblyInfo().setVisibleValue("hide");
      reset();
      filters = filters();
      assertEquals(String.valueOf(filters.getStrict()), String.valueOf(filters.getWide()));
   }

   @Test
   void picksExcludedInATree() throws Exception {
      Map<String, Integer> cases = new LinkedHashMap<>();
      // East and North: G, I, J, K
      cases.put("regions", 1856);
      // C2 of East, C3 of North: I, J, K
      cases.put("customers", 1792);

      for(Map.Entry<String, Integer> entry : cases.entrySet()) {
         sheet();
         text("Text1", "orders");
         CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
         SelectionTreeVSAssembly tree = tree("Tree", "orders", col("Region"), col("Customer"));
         open();

         if(entry.getKey().equals("regions")) {
            click(tree, v -> "East".equals(v) || "North".equals(v));
         }
         else {
            pick(tree, Map.of("East", Set.of("C2"), "North", Set.of("C3")));
         }

         pickDates(calendar, "m2024-5");
         String before = String.valueOf(tree.getConditionList());
         assertFalse(before.contains("North"), before);
         assertEquals(entry.getValue(), may(filters()), entry.getKey());
         assertEquals(before, String.valueOf(tree.getConditionList()));
         box.dispose();
      }
   }

   /** In April East has rows of C2 only: E. West has rows of C2 only: F. */
   @Test
   @SuppressWarnings("unchecked")
   void picksExcludedBelowANodeThatStays() throws Exception {
      // the picks, the value of April, May
      Object[][] cases = {
         // C1 of East comes back: G, J
         { Map.of("East", Set.of("C1", "C2")), 16, 576 },
         // no pick of East is left, so East counts as a whole, in April and in May: G, J and H
         { Map.of("East", Set.of("C1"), "West", Set.of("C2")), 48, 704 } };

      for(Object[] test : cases) {
         sheet();
         text("Text1", "orders");
         CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
         SelectionTreeVSAssembly tree = tree("Tree", "orders", col("Region"), col("Customer"));
         open();
         pick(tree, (Map<String, Set<String>>) test[0]);
         pickDates(calendar, "m2024-3");
         KpiCardFilters filters = filters();
         assertEquals(test[1], num(box.getData("Text1")), "" + tree.getConditionList());
         assertEquals(test[1], num(query(filters.getWide()).during(filters.getDateColumn(),
            span("2024-04-01 2024-04-30")).read().getValue()));
         assertEquals(test[2], may(filters));
         box.dispose();
      }
   }

   private void pick(SelectionTreeVSAssembly tree, Map<String, Set<String>> picks) throws Exception {
      CompositeSelectionValue root =
         (CompositeSelectionValue) tree.getCompositeSelectionValue().clone();

      for(SelectionValue node : root.getSelectionList().getSelectionValues()) {
         Set<String> children = picks.getOrDefault(node.getValue(), Set.of());
         node.setSelected(!children.isEmpty());
         mark(((CompositeSelectionValue) node).getSelectionList(), children::contains);
      }

      root.getSelectionList().setSelectionValues(SelectionVSUtil.shrinkSelectionValues(
         tree, root.getSelectionList().getSelectionValues()));
      box.lockWrite();

      try {
         box.processChange(tree.getAbsoluteName(), tree.setStateCompositeSelectionValue(root),
                           new ChangedAssemblyList(true));
      }
      finally {
         box.unlockWrite();
      }
   }

   @Test
   void picksExcludedByAnotherSelectionToo() throws Exception {
      sheet();
      text("Text1", "orders");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      SelectionListVSAssembly customer = list("Customers", col("Customer"), "orders");
      open();
      click(region, v -> v.equals("East") || v.equals("North"));
      click(customer, "C1"::equals);
      pickDates(calendar, "m2024-5");
      // the customer still applies: G
      assertEquals(64, may(filters()));
   }

   @Test
   void allPicksExcluded() throws Exception {
      sheet();
      text("Text1", "orders");
      CalendarVSAssembly calendar = calendar("Cal", "orders", col("Odate"));
      SelectionListVSAssembly region = list("Regions", col("Region"), "orders");
      open();
      click(region, "North"::equals);
      pickDates(calendar, "m2024-5");
      // the list filters nothing, in both periods alike
      assertEquals(126976, num(box.getData("Text1")));
      assertEquals(4032, may(filters()));
   }

   @Test
   void picksOfAListOnTwoTables() throws Exception {
      sheet();
      sql(ws, "visits");
      text("Text1", "orders");
      CalendarVSAssembly calendar = calendar("Cal", "visits", col("Odate"));
      calendar.setTableNames(List.of("visits", "orders"));
      SelectionListVSAssembly region = list("Regions", col("Region"), "visits", "orders");
      open();
      click(region, v -> v.equals("East") || v.equals("North"));
      pickDates(calendar, "m2024-5");
      assertEquals(1856, may(filters()));
   }

   // ------------------------------------------------------------------

   private KpiCardFilters filters() throws Exception {
      box.lockWrite();

      try {
         return new KpiCardFilters(box, "orders", "Odate");
      }
      finally {
         box.unlockWrite();
      }
   }

   private KpiTableQuery query(ConditionList list) {
      return new KpiTableQuery(box, (OutputVSAssembly) vs.getAssembly("Text1"), list);
   }

   private Integer may(KpiCardFilters filters) throws Exception {
      return num(query(filters.getWide())
         .during(filters.getDateColumn(), span("2024-05-01 2024-05-31")).read().getValue());
   }

   private static DateSpan span(String days) {
      return DateSpan.ofDays(LocalDate.parse(days.split(" ")[0]), LocalDate.parse(days.split(" ")[1]));
   }
}
