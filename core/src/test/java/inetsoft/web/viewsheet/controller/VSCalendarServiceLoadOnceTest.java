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
package inetsoft.web.viewsheet.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.TableLens;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.XTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.ThreadContext;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.viewsheet.command.AddVSObjectCommand;
import inetsoft.web.viewsheet.command.LoadTableDataCommand;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import inetsoft.web.viewsheet.event.calendar.ImmutableCalendarSelectionEvent;
import inetsoft.web.viewsheet.model.VSTextModel;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mockito.invocation.Invocation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82544: one calendar change loads each table it filters once. The calendar used to run
 * the incremental change (processChange + execute, which already loads the tables) and then a
 * full reset and refresh of the viewsheet, which loaded every table a second time.
 *
 * Runs the real {@link VSCalendarService} on EmbeddedVS1 with a capturing dispatcher. Besides
 * the count, it checks that the loaded data follows the date (so the fix can't pass by loading
 * nothing) and that a Text whose script reads the calendar's selection still shows the new
 * value without the full refresh.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("slow")
class VSCalendarServiceLoadOnceTest {
   @BeforeEach
   void setUp() {
      oldPrincipal = ThreadContext.getContextPrincipal();
      AssetDataCache.getCache().clear();
   }

   @AfterEach
   void restore() {
      ThreadContext.setContextPrincipal(oldPrincipal);
   }

   @Test
   void applyAndClearCalendarLoadEachTableOnce() throws Exception {
      Fixture f = fixture(false);
      VSCalendarService service = calendarService();
      int all = rows(f.box, TB);

      CommandDispatcher d1 = dispatcher();
      service.applyCalendar(f.rid, CAL, event("m2024-0"), f.principal, d1, "");
      assertLoadedOnce(d1);
      int january = rows(f.box, TB);
      assertTrue(january > 1 && january < all,
                 "the table must be filtered to January: " + january + " of " + all);
      assertEquals("n=1", sentText(d1), "the Text reading the calendar must be updated");

      CommandDispatcher d2 = dispatcher();
      service.applyCalendar(f.rid, CAL, event("m2024-1"), f.principal, d2, "");
      assertLoadedOnce(d2);
      int february = rows(f.box, TB);
      assertTrue(february > 1 && february < all,
                 "the table must be filtered to February: " + february + " of " + all);
      assertNotEquals(january, february, "the rows must follow the selected month");

      CommandDispatcher d3 = dispatcher();
      service.clearCalendar(f.rid, CAL, f.principal, d3, "");
      assertLoadedOnce(d3);
      assertEquals(all, rows(f.box, TB), "clearing the calendar must show every row");
      assertEquals("n=0", sentText(d3), "the Text reading the calendar must be updated");
   }

   /**
    * Period comparison changes the crosstab's structure (a period header), not only its rows.
    * It is applied on the incremental pass, so it doesn't need the full refresh either.
    */
   @Test
   void periodComparisonLoadsEachTableOnce() throws Exception {
      Fixture f = fixture(true);
      CommandDispatcher d = dispatcher();
      calendarService().applyCalendar(f.rid, CAL, periodEvent(), f.principal, d, "");
      assertLoadedOnce(d);
      assertEquals("n=2", sentText(d), "the Text reading the calendar must be updated");

      TableLens crosstab = (TableLens) f.box.getData(XT);
      assertNotNull(crosstab, "the crosstab must have data");
      crosstab.moreRows(XTable.EOT);
      boolean period = false;

      for(int c = 0; c < crosstab.getColCount(); c++) {
         period |= String.valueOf(crosstab.getObject(0, c)).contains("Period");
      }

      assertTrue(period, "the crosstab must get the period header");
   }

   private void assertLoadedOnce(CommandDispatcher d) {
      for(String table : new String[] { TB, XT, "TableView1" }) {
         assertEquals(1, loads(d, table),
                      table + " must be loaded exactly once by one calendar change");
      }
   }

   private static long loads(CommandDispatcher dispatcher, String name) {
      return mockingDetails(dispatcher).getInvocations().stream()
         .filter(inv -> inv.getMethod().getName().equals("sendCommand"))
         .map(Invocation::getArguments)
         .filter(args -> Arrays.asList(args).contains(name) &&
            Arrays.stream(args).anyMatch(LoadTableDataCommand.class::isInstance))
         .count();
   }

   /** The text of the last Text model sent to the client, null if none was sent. */
   private static String sentText(CommandDispatcher dispatcher) {
      return mockingDetails(dispatcher).getInvocations().stream()
         .filter(inv -> inv.getMethod().getName().equals("sendCommand"))
         .flatMap(inv -> Arrays.stream(inv.getArguments()))
         .filter(AddVSObjectCommand.class::isInstance)
         .map(AddVSObjectCommand.class::cast)
         .filter(cmd -> TX.equals(cmd.getName()) && cmd.getModel() instanceof VSTextModel)
         .map(cmd -> ((VSTextModel) cmd.getModel()).getText())
         .reduce((a, b) -> b)
         .orElse(null);
   }

   private static int rows(ViewsheetSandbox box, String name) throws Exception {
      TableLens lens = (TableLens) box.getData(name);
      assertNotNull(lens, name + " must have data");
      lens.moreRows(XTable.EOT);
      return lens.getRowCount();
   }

   /**
    * A plain table and a crosstab on the base embedded table, a calendar on its date column,
    * and a Text whose script reads the calendar's selection. TableView1 is on a mirror of the
    * base table, so the calendar filters it too.
    */
   private Fixture fixture(boolean period) throws Exception {
      Fixture f = new Fixture();
      RuntimeViewsheet rvs = vsResource.getRuntimeViewsheet();
      f.rid = vsResource.getRuntimeId();
      f.principal = ThreadContext.getPrincipal();
      f.box = rvs.getViewsheetSandbox().orElseThrow();
      Viewsheet vs = f.box.getViewsheet();
      TableVSAssembly tableView = (TableVSAssembly) vs.getAssembly("TableView1");
      Worksheet ws0 = f.box.getWorksheet();
      Assembly base = ws0.getAssembly(tableView.getSourceInfo().getSource());

      while(base instanceof MirrorTableAssembly m) {
         base = ws0.getAssembly(m.getAssemblyName());
      }

      SourceInfo source = new SourceInfo(SourceInfo.ASSET, null, base.getName());
      addDateColumn(f.box, vs, source.getSource());

      TableVSAssembly table = (TableVSAssembly) tableView.clone();
      table.getVSAssemblyInfo().setName(TB);
      table.setSourceInfo(source);
      vs.addAssembly(table);

      CrosstabVSAssembly crosstab = new CrosstabVSAssembly(vs, XT);
      crosstab.setSourceInfo(source);
      VSCrosstabInfo cinfo = new VSCrosstabInfo();
      VSDimensionRef dim = new VSDimensionRef(new AttributeRef(null, "type"));
      dim.setGroupColumnValue("type");
      VSAggregateRef sum = new VSAggregateRef();
      sum.setDataRef(new AttributeRef(null, "wind"));
      sum.setColumnValue("wind");
      sum.setFormulaValue("Sum");
      sum.setOriginalDataType(XSchema.INTEGER);
      cinfo.setDesignRowHeaders(new DataRef[] { dim });
      cinfo.setDesignAggregates(new DataRef[] { sum });
      crosstab.setVSCrosstabInfo(cinfo);
      vs.addAssembly(crosstab);

      CalendarVSAssembly cal = new CalendarVSAssembly(vs, CAL);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) cal.getVSAssemblyInfo();
      info.setTableName(source.getSource());
      ColumnRef date = new ColumnRef(new AttributeRef(null, "d"));
      date.setDataType(XSchema.DATE);
      info.setDataRef(date);

      if(period) {
         info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
         info.setPeriod(true);
      }

      vs.addAssembly(cal);

      // added after the calendar, as a designer would, so its script dependency is recorded
      TextVSAssembly text = new TextVSAssembly(vs, TX);
      text.getVSAssemblyInfo().setScriptEnabled(true);
      text.getVSAssemblyInfo().setScript("text = 'n=' + " + CAL + ".selectedObjects.length;");
      vs.addAssembly(text);

      f.box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
      assertNotNull(f.box.getData(XT), "the crosstab must have data");
      return f;
   }

   /** Adds a date column "d" (Jan 1 to Mar 30, 2024) to the base embedded table. */
   private static void addDateColumn(ViewsheetSandbox box, Viewsheet vs, String tname) {
      Set<Worksheet> sheets = new LinkedHashSet<>();
      sheets.add(box.getWorksheet());

      if(vs.getBaseWorksheet() != null) {
         sheets.add(vs.getBaseWorksheet());
      }

      for(Worksheet ws : sheets) {
         EmbeddedTableAssembly table = (EmbeddedTableAssembly) ws.getAssembly(tname);
         XEmbeddedTable old = table.getEmbeddedData();
         old.moreRows(XTable.EOT);
         int cols = old.getColCount();
         int rows = old.getRowCount();
         String[] types = new String[cols + 1];
         Object[][] data = new Object[rows][cols + 1];

         for(int c = 0; c < cols; c++) {
            types[c] = old.getDataType(c);
         }

         types[cols] = XSchema.DATE;

         for(int row = 0; row < rows; row++) {
            for(int c = 0; c < cols; c++) {
               data[row][c] = old.getObject(row, c);
            }

            data[row][cols] = row == 0 ? "d" :
               java.sql.Date.valueOf(java.time.LocalDate.of(2024, 1, 1).plusDays(row % 90));
         }

         table.setEmbeddedData(new XEmbeddedTable(types, data));
         ColumnRef d = new ColumnRef(new AttributeRef(null, "d"));
         d.setDataType(XSchema.DATE);

         if(table.getColumnSelection(false).getAttribute("d") == null) {
            table.getColumnSelection(false).addAttribute(d);
         }
      }

      vs.resetWS();
   }

   private VSCalendarService calendarService() {
      return new VSCalendarService(coreLifecycleService, mock(VSObjectPropertyService.class),
                                   viewsheetService);
   }

   /** A direct click on the calendar (not a Submit), which always refreshed before. */
   private static ImmutableCalendarSelectionEvent event(String month) {
      return ImmutableCalendarSelectionEvent.builder()
         .dates(new String[] { month })
         .currentDate1(month.replace("m", ""))
         .eventSource(CAL)
         .build();
   }

   /** January in the first calendar compared with February in the second. */
   private static ImmutableCalendarSelectionEvent periodEvent() {
      return ImmutableCalendarSelectionEvent.builder()
         .dates(new String[] { "m2024-0", "m2024-1" })
         .currentDate1("2024-0")
         .currentDate2("2024-1")
         .eventSource(CAL)
         .build();
   }

   private static CommandDispatcher dispatcher() {
      CommandDispatcher d = mock(CommandDispatcher.class);
      when(d.detach()).thenReturn(d);
      when(d.iterator()).thenAnswer(inv -> Collections.emptyIterator());
      return d;
   }

   private static final class Fixture {
      String rid;
      Principal principal;
      ViewsheetSandbox box;
   }

   private static OpenViewsheetEvent openViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension vsResource = new RuntimeViewsheetExtension(openViewsheetEvent());

   @Autowired
   CoreLifecycleService coreLifecycleService;
   @Autowired
   ViewsheetService viewsheetService;

   private Principal oldPrincipal;
   private static final String TB = "T82544";
   private static final String XT = "X82544";
   private static final String CAL = "C82544";
   private static final String TX = "TX82544";
}
