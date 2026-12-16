/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.tabular.*;
import inetsoft.uql.util.Config;
import inetsoft.util.Tool;
import inetsoft.util.credential.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83223, #83253: Load File types the columns of a text file from its rows, not from the
 * first data row, so a later value is not lost when the query runs. Each case goes through the
 * real path: the column definitions are loaded from the file, and the query run converts every
 * value to the loaded type.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  OneDriveTextColumnTypeTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
class OneDriveTextColumnTypeTest {
   @BeforeEach
   void setUp() {
      dataSource = new OneDriveDataSource();
      dataSource.setName("OneDrive Test");
      dataSource.setAccessToken("AnyAccessToken");
   }

   // #83223: the first Note is empty, later notes are text
   @Test
   void emptyFirstCellKeepsLaterText() throws Exception {
      OneDriveQuery query = query("Test/orders.csv",
         "OrderId,Amount,Note\n" +
         "O-1001,10.5,\n" +
         "O-1002,20,\"Gift wrap, red\"\n" +
         "O-1003,30,\n" +
         "O-1007,40,Return\n");
      Object[][] data = run(query);

      assertEquals("string", type(query, "Note"));
      assertEquals("double", type(query, "Amount"));
      assertEquals("Gift wrap, red", data[2][2]);
      assertEquals("Return", data[4][2]);
      assertEquals(20.0, ((Number) data[2][1]).doubleValue());
   }

   // #83253: Feb is 15000 in the first row and 8500.5 later
   @Test
   void laterDecimalIsNotTruncated() throws Exception {
      OneDriveQuery query = query("Test/budget.csv",
         "Department,Owner,Jan,Feb,Mar,Apr\n" +
         "Marketing,Li,12000,15000,9500,11000\n" +
         "Operations,Zhao,8000,8500.5,9000,8000\n");
      Object[][] data = run(query);

      assertEquals("double", type(query, "Feb"));
      assertEquals("integer", type(query, "Jan"));
      assertEquals(8500.5, ((Number) data[2][3]).doubleValue());
      assertEquals(15000.0, ((Number) data[1][3]).doubleValue());
   }

   // #83253: ShipDays holds TBD after whole numbers
   @Test
   void laterTextIsNotNulled() throws Exception {
      OneDriveQuery query = query("Test/shipping.txt", "OrderId,ShipDays\n1,3\n2,5\n3,TBD\n4,2\n");
      Object[][] data = run(query);

      assertEquals("string", type(query, "ShipDays"));
      assertEquals("TBD", data[3][1]);
      assertEquals("3", data[1][1]);
   }

   // a date column with date-time rows is typed with the date-time format; more than 10 rows
   // fail that format, so the conversion switches to its fallback parser for the later rows.
   // The values have no zone; they are compared with the date read by that fallback, so the
   // check holds whatever zone it uses, and the time of day must be kept on top of it.
   @Test
   void dateColumnWithDateTimeRowsKeepsEveryValue() throws Exception {
      StringBuilder text = new StringBuilder("Id,When\n");

      for(int i = 1; i <= 12; i++) {
         text.append(i).append(",2026-02-").append(String.format("%02d", i)).append('\n');
      }

      text.append("13,2026-02-13 14:30:00\n");
      text.append("14,2026-02-14 09:05:30\n");
      OneDriveQuery query = query("Test/events.csv", text.toString());
      Object[][] data = run(query);

      assertEquals("timeInstant", type(query, "When"));
      ColumnDefinition when = column(query, "When");
      assertEquals("yyyy-MM-dd HH:mm:ss", when.getFormat());
      assertEquals(midnight("2026-02-01"), ((Date) data[1][1]).toInstant());
      assertEquals(midnight("2026-02-12"), ((Date) data[12][1]).toInstant());
      assertEquals(midnight("2026-02-13").plus(Duration.parse("PT14H30M")),
                   ((Date) data[13][1]).toInstant());
      assertEquals(midnight("2026-02-14").plus(Duration.parse("PT9H5M30S")),
                   ((Date) data[14][1]).toInstant());
   }

   // an upper-case .CSV is read as csv, so a quoted line break stays inside its cell
   @Test
   void upperCaseCsvExtensionIsReadAsCsv() throws Exception {
      String text = "\"Order\nId\",Note\n1,\"first line\nsecond line\"\n2,Return\n";
      ColumnDefinition[] upper = query("Test/NOTES.CSV", text).getColumns();
      ColumnDefinition[] txt = query("Test/notes.txt", text).getColumns();

      assertEquals(2, upper.length);
      assertEquals("integer", upper[0].getType().type());
      assertEquals("string", upper[1].getType().type());
      // since Bug #83822 a .txt header is read as one delimited record too, so the quoted line break stays inside the first column name
      assertEquals(2, txt.length);
   }

   // the query dialog reloads the columns on every open, refresh and OK (setExcelSheet), and
   // keeps what it loads, so the reload must give the merged types too
   @Test
   void dialogRefreshKeepsTheMergedTypes() throws Exception {
      OneDriveQuery query = query("Test/budget.csv",
         "Department,Jan,Feb\nMarketing,12000,15000\nOperations,8000,8500.5\n");
      query.loadColumns(null);
      TabularView view = new LayoutCreator().createLayout(query);

      TabularUtil.refreshView(view, query);
      TabularUtil.refreshView(view, query);

      assertEquals("double", type(query, "Feb"));
      assertEquals("integer", type(query, "Jan"));
   }

   // the dialog's repeated reloads of the same file reuse the typed header instead of reading
   // up to TYPE_ROWS rows each time
   @Test
   void typedHeaderIsReusedForTheSameContent(@TempDir Path dir)
      throws Exception
   {
      File a = Files.writeString(dir.resolve("a.dat"), "A,B\n1,x\n2.5,y\n").toFile();
      File b = Files.writeString(dir.resolve("b.dat"), "A,B\n1,x\n2.5,y\n").toFile();
      File c = Files.writeString(dir.resolve("c.dat"), "A,B\n1,x\nz,y\n").toFile();

      XTypeNode header = OneDriveFileUtil.getTypedTextHeader(a, "x.csv", "UTF8", ",", true, true);

      assertEquals("double", ((XTypeNode) header.getChild(0)).getType());
      // a new download of the same content
      assertSame(header, OneDriveFileUtil.getTypedTextHeader(b, "x.csv", "UTF8", ",", true, true));
      // other content or other settings are read again
      XTypeNode other = OneDriveFileUtil.getTypedTextHeader(c, "x.csv", "UTF8", ",", true, true);
      assertNotSame(header, other);
      assertEquals("string", ((XTypeNode) other.getChild(0)).getType());
      assertNotSame(header, OneDriveFileUtil.getTypedTextHeader(b, "x.csv", "UTF8", ";", true, true));
      assertNotSame(header, OneDriveFileUtil.getTypedTextHeader(b, "x.txt", "UTF8", ",", true, true));
   }

   // #83226 with #83253: an ISO offset column typed over several rows (the first cell is empty)
   // keeps each value's instant through the query run
   @Test
   void isoOffsetColumnOverSeveralRows() throws Exception {
      OneDriveQuery query = query("Test/events.csv",
         "Id,When\n" +
         "1,\n" +
         "2,2026-02-05T14:30:00+01:00\n" +
         "3,2026-02-06T09:00:00Z\n" +
         "4,2026-02-07\n");
      Object[][] data = run(query);

      assertEquals("timeInstant", type(query, "When"));
      assertEquals("yyyy-MM-dd'T'HH:mm:ssXXX", column(query, "When").getFormat());
      assertNull(data[1][1]);
      assertEquals(Instant.parse("2026-02-05T13:30:00Z"), ((Date) data[2][1]).toInstant());
      assertEquals(Instant.parse("2026-02-06T09:00:00Z"), ((Date) data[3][1]).toInstant());
      // a date-only row fails the format and is read by the fallback
      assertEquals(midnight("2026-02-07"), ((Date) data[4][1]).toInstant());
   }

   // the instant the conversion gives a date without a time: midnight in the zone it uses
   private static Instant midnight(String date) {
      Date value = (Date) Tool.getData("timeInstant", date);
      assertNotNull(value, date);
      return value.toInstant();
   }

   private OneDriveQuery query(String path, String text) {
      OneDriveQuery query = spy(new OneDriveQuery());
      query.setDataSource(dataSource);
      query.setName("OneDrive Test Query");
      query.setPath(path);
      query.setDelimiter(",");
      doAnswer(invocation -> new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)))
         .when(query).getFile();
      return query;
   }

   private static ColumnDefinition column(OneDriveQuery query, String name) {
      for(ColumnDefinition column : query.getColumns()) {
         if(name.equals(column.getName())) {
            return column;
         }
      }

      fail("No column " + name);
      return null;
   }

   private static String type(OneDriveQuery query, String name) {
      return column(query, name).getType().type();
   }

   private static Object[][] run(OneDriveQuery query) {
      XTableNode node = new OneDriveRuntime().runQuery(query, new VariableTable());
      assertNotNull(node);
      XNodeTableLens table = new XNodeTableLens(node);

      try {
         table.moreRows(XTable.EOT);
         Object[][] data = new Object[table.getRowCount()][];

         for(int i = 0; i < data.length; i++) {
            data[i] = new Object[table.getColCount()];

            for(int j = 0; j < table.getColCount(); j++) {
               data[i][j] = table.getObject(i, j);
            }
         }

         return data;
      }
      finally {
         table.dispose();
      }
   }

   private OneDriveDataSource dataSource;

   @Configuration
   static class TestConfig {
      @Bean
      public Config config() {
         return mock(Config.class);
      }

      @Bean
      public CredentialService credentialService() {
         CredentialService credentialService = mock(CredentialService.class);
         when(credentialService.createCredential(CredentialType.PASSWORD))
            .thenReturn(mock(LocalPasswordCredential.class));
         when(credentialService.createCredential(CredentialType.PASSWORD, false))
            .thenReturn(mock(LocalPasswordCredential.class));
         return credentialService;
      }
   }
}
