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

import inetsoft.report.XSessionManager;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XConstants;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.TableLoadException;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.internal.DateComparisonInfo;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.util.CoreTool;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.sql.*;
import java.time.LocalDate;
import java.util.List;

import static inetsoft.report.composition.execution.PeriodChartFixture.*;
import static inetsoft.report.script.viewsheet.TitleRunScriptFixture.title;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * The rows of the compared periods fail to load while the chart's own data is fine. A scheduled
 * run fails, as for the chart's own data, instead of sending the chart without its numbers.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
               LibManagerTestConfiguration.class, RowFetchFailureTest.JdbcConfig.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
@Tag("database")
class ChartPeriodLoadFailureTest {
   private static final int ROWS = 60000;
   private static final int FAIL_ROW = 50000;
   private static final String MEASURE = "Average(x)";

   @BeforeEach
   void setUp() throws Exception {
      SreeEnv.setProperty("replet.streaming", "true");
      CoreTool.clearUserMessage();
      principal = ThreadContext.getPrincipal();
      ThreadContext.setPrincipal(SUtil.getPrincipal(
         new IdentityID(XPrincipal.SYSTEM, OrganizationManager.getInstance().getCurrentOrgID()),
         null, false));

      try(Connection conn = RowFetchFailureTest.derby().getConnection()) {
         try(Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("create table periods (id int, g timestamp, x int)");
         }

         conn.setAutoCommit(false);

         try(PreparedStatement insert =
                conn.prepareStatement("insert into periods values (?, ?, ?)"))
         {
            for(int i = 1; i <= ROWS; i++) {
               LocalDate day = LocalDate.of(2021, 4, 1).plusDays(i % 130);
               insert.setInt(1, i);
               insert.setTimestamp(2, Timestamp.valueOf(day.atStartOfDay()));
               // the newest quarter is 100 / 1, the one before 100 / 2
               insert.setInt(3, day.getMonthValue() > 6 ? 1 : 2);
               insert.addBatch();
            }

            insert.executeBatch();
         }

         conn.commit();
      }

      clearCaches();
   }

   @AfterEach
   void tearDown() throws Exception {
      if(box != null) {
         box.dispose();
      }

      update("drop table periods");
      ThreadContext.setPrincipal(principal);
      WorksheetService.ASSET_EXCEPTIONS.remove();
      SreeEnv.remove("replet.streaming");
      CoreTool.clearUserMessage();
   }

   @Test
   void aScheduledRunFailsEachTimeThePeriodsAreRead() throws Exception {
      open(true);
      assertNotNull(box.getData(CHART), "the chart's own data");
      failRows();

      for(int i = 0; i < 2; i++) {
         assertLoadFailure(() -> box.getDateComparisonPeriods(CHART));
         assertLoadFailure(() -> box.updateAssembly(CHART));
         // the view keeps a script failure for the caller, as for any other component
         WorksheetService.ASSET_EXCEPTIONS.remove();
         box.executeView(CHART, true);
         List<Exception> kept = WorksheetService.ASSET_EXCEPTIONS.get();
         assertEquals(1, kept.size());
         assertNotNull(TableLoadException.find(kept.get(0)));
      }

      update("update periods set x = 2 where id = " + FAIL_ROW);
      clearCaches();
      box.executeView(CHART, true);
      assertEquals("50.0", value());
   }

   // what draws the chart in an export
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void aScheduledRunNeverDrawsTheChartWithoutItsNumbers(boolean readsData) throws Exception {
      open(true);

      if(readsData) {
         // leaves the chart's own data in the cache before the periods are read
         TextRun data = new TextRun("r0", "=this.data.length");
         ((ChartVSAssembly) box.getViewsheet().getAssembly(CHART)).getChartInfo()
            .setRichTitle(title(data, run));
      }

      // the chart's own rows are read from the cache of the first load
      VSDataSet own = (VSDataSet) box.getData(CHART);
      assertNotNull(own);
      box.executeView(CHART, true);
      assertEquals("50.0", value());
      failRows();
      box.resetDataMap(CHART);
      VSAQuery good = mock(VSAQuery.class);
      when(good.getData()).thenReturn(own);

      try(MockedStatic<VSAQuery> queries = mockStatic(VSAQuery.class, CALLS_REAL_METHODS)) {
         queries.when(() -> VSAQuery.createVSAQuery(any(), any(), eq(DataMap.NORMAL)))
            .thenReturn(good);
         box.executeView(CHART, true);
         assertEquals("null", value());

         for(int i = 0; i < 2; i++) {
            assertLoadFailure(() -> box.getData(CHART));
            box.clearGraph(CHART);
            assertLoadFailure(() -> box.getVGraphPair(CHART, true, null, true, 1));
         }
      }
   }

   @Test
   void aScheduledRunWithGoodRowsIsUnchanged() throws Exception {
      open(true);
      box.executeView(CHART, true);
      assertEquals("50.0", value());
   }

   // the numbers of the rows that were read and the database error, as for the chart itself
   @Test
   void aViewerIsWarned() throws Exception {
      open(false);
      assertNotNull(box.getData(CHART));
      failRows();

      box.executeView(CHART, true);

      assertEquals("50.0", value());
      assertTrue(String.valueOf(CoreTool.getUserMessage()).contains("divide by zero"));
   }

   private void open(boolean scheduler) throws Exception {
      Worksheet ws = new Worksheet();
      SQLBoundTableAssembly table = RowFetchFailureTest.sqlTable(
         ws, "T1", "select periods.id, periods.g, 100/periods.x as x from periods");
      table.setSQLMergeable(false);

      for(boolean pub : new boolean[] { false, true }) {
         ColumnSelection columns = table.getColumnSelection(pub);
         ((ColumnRef) columns.getAttribute("g")).setDataType(XSchema.TIME_INSTANT);
      }

      Viewsheet vs = RowFetchFailureTest.viewsheet(ws);
      ChartVSAssembly chart = PeriodChartFixture.addChart(
         vs, new SourceInfo(XSourceInfo.ASSET, null, "T1"), CHART,
         standard("Q-all-gM", "2021-08-17", false, true, DateComparisonInfo.CHANGE, 1),
         XConstants.MONTH_DATE_GROUP, MEASURE);
      ColumnRef date = new ColumnRef(new AttributeRef(null, "g"));
      date.setDataType(XSchema.TIME_INSTANT);
      VSChartDimensionRef dim = (VSChartDimensionRef) chart.getVSChartInfo().getXField(0);
      dim.setDataRef(date);
      dim.setGroupColumnValue("g");
      box = RowFetchFailureTest.viewsheetSandbox(
         vs, RowFetchFailureTest.querySandbox(ws, scheduler));
      box.getData(CHART);
      run = new TextRun("r1", "=this.dateComparison.change('" + MEASURE + "')");
      chart.getChartInfo().setRichTitle(title(run));
   }

   private void failRows() throws Exception {
      update("update periods set x = 0 where id = " + FAIL_ROW);
      clearCaches();
   }

   private static void clearCaches() {
      XSessionManager.clear();
      AssetDataCache.getCache().clearCache();
   }

   private static void update(String sql) throws Exception {
      try(Connection conn = RowFetchFailureTest.derby().getConnection();
          Statement stmt = conn.createStatement())
      {
         stmt.executeUpdate(sql);
      }
   }

   private String value() {
      return String.valueOf(run.getDynamicValues().get(0).getRValue());
   }

   private static void assertLoadFailure(Executable read) {
      RuntimeException ex = assertThrows(RuntimeException.class, read);
      assertNotNull(TableLoadException.find(ex), String.valueOf(ex));
      assertTrue(ex.getMessage().contains("divide by zero"), String.valueOf(ex));
   }

   private ViewsheetSandbox box;
   private TextRun run;
   private Principal principal;
}
