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
package inetsoft.uql.onedrive;

import inetsoft.report.lens.xnode.XNodeTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.tabular.ColumnDefinition;
import inetsoft.util.ConfigurationContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83226: a ;-delimited text file in OneDrive whose ShippedAt column holds ISO 8601
 * date-times with an offset. Load File types the columns (OneDriveFileUtil.getColumnDefinition)
 * and the query run converts the rows with the saved type and format (OneDriveRuntime). The time
 * and offset must survive; plain dates, space-separated date-times and dates followed by text
 * keep their types. The JVM zone is not UTC so a lost offset shows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  OneDriveRuntimeTests.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OneDriveIsoDateTimeTest {
   @AfterAll
   static void resetContext() {
      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @BeforeEach
   void setZone() {
      zone = TimeZone.getDefault();
      TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"));
   }

   @AfterEach
   void restoreZone() {
      TimeZone.setDefault(zone);
   }

   @Test
   void isoDateTimeColumnKeepsItsTimeThroughLoadFileAndRun() throws Exception {
      StringBuilder file = new StringBuilder(
         "OrderId;ShippedAt;OrderDate;PickedAt;Note\n" +
         "E-201;2026-02-05T14:30:00+01:00;2026-02-05;2026-02-05 14:30:00;2026-02-05 hello\n");

      // more than 10 rows that the saved format can't read (no offset): XSelection then
      // switches the column to DateTime.parse
      for(int i = 0; i < 12; i++) {
         file.append("F-").append(i).append(";2026-03-").append(10 + i).append("T08:00:00")
            .append(";2026-03-01;2026-03-01 08:00:00;2026-03-01 x\n");
      }

      file.append("E-202;2026-02-06T09:00:00-05:00;2026-02-06;2026-02-06 09:00:00;2026-02-06 y\n");

      OneDriveQuery query = createQuery("Orders/orders.txt", file.toString());
      query.loadColumns();
      ColumnDefinition[] cols = query.getColumns();

      assertEquals(5, cols.length);
      assertColumn(cols[1], XSchema.TIME_INSTANT, "yyyy-MM-dd'T'HH:mm:ssXXX");
      assertColumn(cols[2], XSchema.DATE, "yyyy-MM-dd");
      assertColumn(cols[3], XSchema.TIME_INSTANT, "yyyy-MM-dd HH:mm:ss");
      // a tail that is not a time keeps the date, as before
      assertColumn(cols[4], XSchema.DATE, "yyyy-MM-dd");

      XNodeTableLens table = new XNodeTableLens(new OneDriveRuntime().runQuery(query, new VariableTable()));

      try {
         table.moreRows(XTable.EOT);
         assertEquals(15, table.getRowCount());

         // the reported value: 14:30 at +01:00, not 2026-02-05 midnight
         assertEquals("E-201", table.getObject(1, 0));
         assertInstant("2026-02-05T13:30:00Z", table.getObject(1, 1));
         assertLocalDate(LocalDate.of(2026, 2, 5), table.getObject(1, 2));
         assertLocal(LocalDateTime.of(2026, 2, 5, 14, 30), table.getObject(1, 3));
         assertLocalDate(LocalDate.of(2026, 2, 5), table.getObject(1, 4));

         // rows with no offset keep their local time
         for(int r = 2; r <= 13; r++) {
            assertLocal(LocalDateTime.of(2026, 3, 8 + r, 8, 0), table.getObject(r, 1));
         }

         // an offset row after the parser switch
         assertEquals("E-202", table.getObject(14, 0));
         assertInstant("2026-02-06T14:00:00Z", table.getObject(14, 1));
      }
      finally {
         table.dispose();
      }
   }

   private static OneDriveQuery createQuery(String path, String content) {
      OneDriveDataSource dataSource = new OneDriveDataSource();
      dataSource.setName("OneDrive Test");
      dataSource.setAccessToken("AnyAccessToken");

      OneDriveQuery query = spy(new OneDriveQuery());
      query.setDataSource(dataSource);
      query.setName("OneDrive ISO Query");
      query.setPath(path);
      query.setDelimiter(";");
      byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
      doAnswer(invocation -> new ByteArrayInputStream(bytes)).when(query).getFile();
      query.loadFile();
      return query;
   }

   private static void assertColumn(ColumnDefinition col, String type, String format) {
      assertEquals(type, col.getType().type(), col.getName());
      assertEquals(format, col.getFormat(), col.getName());
   }

   private static void assertInstant(String expected, Object value) {
      Date date = assertInstanceOf(Date.class, value);
      assertEquals(Instant.parse(expected), Instant.ofEpochMilli(date.getTime()));
   }

   private static void assertLocal(LocalDateTime expected, Object value) {
      Date date = assertInstanceOf(Date.class, value);
      assertEquals(expected, LocalDateTime.ofInstant(Instant.ofEpochMilli(date.getTime()),
                                                     ZoneId.systemDefault()));
   }

   // date-only values are compared by calendar day; their time of day comes from a shared
   // date format cache whose zone depends on which test created it first
   private static void assertLocalDate(LocalDate expected, Object value) {
      Date date = assertInstanceOf(Date.class, value);
      LocalDate actual = date instanceof java.sql.Date sqlDate ? sqlDate.toLocalDate() :
         LocalDate.ofInstant(Instant.ofEpochMilli(date.getTime()), ZoneId.systemDefault());
      assertEquals(expected, actual);
   }

   private TimeZone zone;
}
