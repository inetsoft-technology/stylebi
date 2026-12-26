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

import inetsoft.mv.MVManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.test.*;
import inetsoft.uql.XQuery;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CalendarQuickRange;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import inetsoft.uql.service.DataSourceRegistry;

import java.lang.reflect.Method;
import java.sql.Date;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85437, criterion H4: for a Date field calendar with no author Min and Max, the limits come
 * from the full data range of the column, not from the rows left by the max rows of the source:
 * a source with Max Rows 1,000 and 1,500 rows, where only row 1,400 has the earliest date
 * (2019-03-04), has 2019-03-04 as the effective Min. The Classic calendar keeps its limits.
 * <p>
 * The test runs the real sandbox: the calendar's MIN/MAX aggregate of the column over the
 * viewsheet table (a mirror of the worksheet table, whose own max rows cut its rows before the
 * aggregate), then the reset that sets the range on the calendar.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  CalendarVSAQueryDateFieldRangeTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class CalendarVSAQueryDateFieldRangeTest {
   @Configuration
   static class TestConfig {
      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }
   }

   private static final int ROWS = 1500;
   private static final int MAX_ROWS = 1000;
   private static final LocalDate EARLIEST = LocalDate.of(2019, 3, 4);
   private static final LocalDate LATEST = LocalDate.of(2024, 6, 30);

   private Viewsheet vs;
   private ViewsheetSandbox box;
   private TimeZone savedZone;

   @BeforeEach
   void setUp() throws Exception {
      savedZone = TimeZone.getDefault();
      CalendarQuickRange.setClockForTesting(
         Clock.fixed(Instant.parse("2024-09-17T12:00:00Z"), ZoneOffset.UTC));
      TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly table = new EmbeddedTableAssembly(ws, "D");
      Object[][] data = new Object[ROWS + 1][];
      data[0] = new Object[] { "d", "id" };

      for(int i = 1; i <= ROWS; i++) {
         // every row is later than the earliest date except row 1,400, which is the only one
         // with it. The latest date is in row 1,500, past the row limit as well
         LocalDate day = i == 1400 ? EARLIEST :
            i == ROWS ? LATEST : LocalDate.of(2020, 1, 1).plusDays(i % 1000);
         data[i] = new Object[] { Date.valueOf(day), i };
      }

      table.setEmbeddedData(new XEmbeddedTable(
         new String[] { XSchema.DATE, XSchema.INTEGER }, data));
      table.setMaxRows(MAX_ROWS);
      ws.addAssembly(table);

      vs = new Viewsheet();
      Method setBase = Viewsheet.class.getDeclaredMethod("setBaseWorksheet", Worksheet.class);
      setBase.setAccessible(true);
      setBase.invoke(vs, ws);
   }

   @AfterEach
   void tearDown() {
      CalendarQuickRange.setClockForTesting(null);
      TimeZone.setDefault(savedZone);

      if(box != null) {
         box.dispose();
      }
   }

   private CalendarVSAssembly calendar(String name, boolean dateField) {
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, name);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setTableName("D");
      ColumnRef date = new ColumnRef(new AttributeRef(null, "d"));
      date.setDataType(XSchema.DATE);
      info.setDataRef(date);
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);

      if(dateField) {
         info.setDateControlValue("field");
      }

      vs.addAssembly(calendar);
      return calendar;
   }

   private void open() throws Exception {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "test/Bug85437", null);
      vs.setEntry(entry);
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
   }

   private static String day(LocalDate day) {
      return "d" + day.getYear() + "-" + (day.getMonthValue() - 1) + "-" + day.getDayOfMonth();
   }

   private static String limit(LocalDate day) {
      return day.getYear() + "-" + (day.getMonthValue() - 1) + "-" + day.getDayOfMonth();
   }

   /**
    * H4: the effective Min is the earliest date of all 1,500 rows, and so is the Max.
    */
   @Test
   void h4DateFieldLimitsComeFromTheFullDataRange() throws Exception {
      CalendarVSAssembly field = calendar("Field1", true);
      open();

      assertArrayEquals(new String[] { limit(EARLIEST), limit(LATEST) }, field.getRange(),
                        "the rows past the max rows hide the earliest and latest date");

      // March 2019 is reachable: a pick of 4 March 2019 is not clamped
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) field.getVSAssemblyInfo();
      assertEquals(LocalDate.of(2019, 3, 4), info.setDateFieldSelection(
         new String[] { day(EARLIEST) }, null, null).firstAllowed());
   }

   /**
    * H4: the Classic calendar keeps its current limits (whatever they are in this build: the
    * test records that the Date field is the only one that changed).
    */
   @Test
   void h4ClassicCalendarKeepsItsLimits() throws Exception {
      CalendarVSAssembly classic = calendar("Classic1", false);
      open();
      String[] range = classic.getRange();
      assertNotNull(range);
      // the max rows cut the data of the classic query: the earliest date, only in row 1,400,
      // is not among the first 1,000 rows
      assertNotEquals(limit(EARLIEST), range[0], "the Classic calendar read the full data range");
   }

   /**
    * The full-data override belongs to the Date field's own query: the sandbox's shared variable
    * table, which every other query of the viewsheet reads, never carries it, and a Classic
    * calendar of the same sandbox keeps its max rows cut while the Date field reads all rows.
    */
   @Test
   void h4OverrideIsNotSharedWithOtherQueriesOfTheSandbox() throws Exception {
      CalendarVSAssembly classic = calendar("Classic1", false);
      CalendarVSAssembly field = calendar("Field1", true);
      open();

      assertNull(box.getVariableTable().get(XQuery.HINT_IGNORE_MAX_ROWS),
                 "the override leaked into the shared variable table");
      assertEquals(limit(EARLIEST), field.getRange()[0]);
      assertNotEquals(limit(EARLIEST), classic.getRange()[0],
                      "the Classic calendar of the same sandbox lost its max rows cut");
   }

   /**
    * H4: the author's own Min and Max win and need no data.
    */
   @Test
   void h4AuthorMinAndMaxAreNotReplaced() throws Exception {
      CalendarVSAssembly field = calendar("Field1", true);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) field.getVSAssemblyInfo();
      info.setMinValue("2021-01-01");
      info.setMaxValue("2021-12-31");
      open();
      assertArrayEquals(new String[] { "2021-0-1", "2021-11-31" }, field.getRange());
   }

   /**
    * Resolution on every reset: the quick range token writes the dates of the server's day
    * (17 Sep 2024), then the Min/Max clamp limits them to the data.
    */
   @Test
   void resetResolvesTheQuickRangeAndAppliesTheClamp() throws Exception {
      CalendarVSAssembly field = calendar("Field1", true);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) field.getVSAssemblyInfo();
      // stale dates of an earlier day with the token of the quick range
      info.setDates(new String[] { "d2020-0-1", "d2020-0-2" }, true);
      info.setQuickRangeToken("last30days");
      open();

      assertEquals("last30days", info.getQuickRangeToken());
      // the data ends on 30 Jun 2024: the range of 18 Aug to 16 Sep 2024 is limited to it
      assertArrayEquals(new String[] { day(LATEST), day(LATEST) }, info.getDates());
   }
}
