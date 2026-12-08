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
package inetsoft.uql.gdata;

import inetsoft.test.*;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.swap.XSwapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import com.google.api.client.http.LowLevelHttpRequest;
import com.google.api.client.http.LowLevelHttpResponse;
import com.google.api.client.testing.http.MockHttpTransport;
import com.google.api.client.testing.http.MockLowLevelHttpRequest;
import com.google.api.client.testing.http.MockLowLevelHttpResponse;
import com.google.api.services.sheets.v4.Sheets;
import com.google.api.services.sheets.v4.model.NumberFormat;
import inetsoft.uql.XTableNode;
import inetsoft.uql.VariableTable;
import inetsoft.uql.tabular.GoogleFile;
import inetsoft.uql.tabular.GooglePicker;
import inetsoft.util.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Method;
import java.sql.Date;
import java.sql.Timestamp;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies {@code GDataRuntime}'s conversion of a Google Sheets DATE-formatted serial number:
 * the calendar day it represents must not shift regardless of the JVM's default time zone (bug
 * #80408 - the server-side default zone, not the spreadsheet's own zone, used to leak into a
 * date-only value and shift it a day in zones at or east of UTC).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, GDataRuntimeTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class GDataRuntimeTest {
   @AfterAll
   static void resetContext() {
      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @BeforeEach
   void setUp() {
      originalDefault = TimeZone.getDefault();
   }

   @AfterEach
   void tearDown() {
      TimeZone.setDefault(originalDefault);
   }

   @ParameterizedTest
   @ValueSource(strings = {"UTC", "Asia/Tokyo", "America/New_York", "Pacific/Kiritimati", "Etc/GMT+12"})
   void convertsDateSerialToTheSameCalendarDayInEveryTimeZone(String zoneId) throws Exception {
      TimeZone.setDefault(TimeZone.getTimeZone(zoneId));

      // 45292 is the Google Sheets serial number for 2024-01-01.
      Object converted = formatNumberValue(45292d, new NumberFormat().setType("DATE"));

      assertEquals(Date.valueOf("2024-01-01").toString(), converted.toString());
   }

   @Test
   void doesNotRegressDateTimeConversion() throws Exception {
      TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

      // 45292.5 is the Google Sheets serial number for 2024-01-01 12:00:00.
      Object converted = formatNumberValue(45292.5d, new NumberFormat().setType("DATE_TIME"));

      assertEquals(Timestamp.class, converted.getClass());
      assertEquals("2024-01-01 12:00:00.0", converted.toString());
   }

   // Bug #83463: a chart sheet has no gridProperties
   @Test
   void chartSheetGivesMessageInsteadOfNpe() {
      XTableNode result = run("7", FIELDS_META_CHART, null);

      assertFalse(result.next());
      assertTrue(Tool.existUserMessage(bundle("error.notGridSheet")));
   }

   // Bug #83463: a sheet without cells has no rowData in the range response
   @Test
   void emptySheetGivesMessageInsteadOfNpe() {
      XTableNode result = run("0", META_GRID, "{\"sheets\":[{\"data\":[{}]}]}");

      assertFalse(result.next());
      assertTrue(Tool.existUserMessage(bundle("error.emptySheet")));
   }

   // Bug #83463: no worksheet selected
   @Test
   void missingWorksheetIdGivesMessageInsteadOfNpe() {
      XTableNode result = run(null, META_GRID, null);

      assertFalse(result.next());
      assertTrue(Tool.existUserMessage(bundle("error.nullWorksheet")));
   }

   @Test
   void gridSheetStillReturnsRows() {
      String data = "{\"sheets\":[{\"data\":[{\"rowData\":[" +
         "{\"values\":[{\"effectiveValue\":{\"stringValue\":\"name\"}}]}," +
         "{\"values\":[{\"effectiveValue\":{\"stringValue\":\"a\"}}]}]}]}]}";
      XTableNode result = run("0", META_GRID, data);

      assertTrue(result.next());
      assertFalse(Tool.existUserMessage(bundle("error.emptySheet")));
      assertFalse(Tool.existUserMessage(bundle("error.notGridSheet")));
   }

   @Test
   void listWorksheetsSkipsChartSheets() throws Exception {
      MockHttpTransport transport = transport(META_ALL, null);
      Sheets sheets = new Sheets.Builder(transport, GDataRuntime.JSON_FACTORY, null).build();
      String[][] list = GDataRuntime.listWorksheets(sheets, "abc");

      assertEquals(1, list.length);
      assertEquals("Grid", list[0][0]);
      assertEquals("0", list[0][1]);
   }

   private XTableNode run(String worksheetId, String meta, String data) {
      // mocks: constructing the real data source/query needs a Spring context
      GDataDataSource ds = mock(GDataDataSource.class);
      GoogleFile file = new GoogleFile();
      file.setId("abc");
      GDataQuery query = mock(GDataQuery.class);
      when(query.getDataSource()).thenReturn(ds);
      when(query.getSpreadsheet()).thenReturn(new GooglePicker(file));
      when(query.getWorksheetId()).thenReturn(worksheetId);
      when(query.isFirstRowAsHeader()).thenReturn(true);
      Sheets sheets = new Sheets.Builder(transport(meta, data), GDataRuntime.JSON_FACTORY, null)
         .build();
      Tool.clearUserMessage();

      GDataRuntime runtime = new GDataRuntime() {
         @Override
         Sheets createSheets(GDataDataSource ds) {
            return sheets;
         }
      };

      return runtime.runQuery(query, new VariableTable());
   }

   private static String bundle(String key) {
      return java.util.ResourceBundle.getBundle("inetsoft.uql.gdata.Bundle").getString(key);
   }

   private static MockHttpTransport transport(String meta, String data) {
      return new MockHttpTransport() {
         @Override
         public LowLevelHttpRequest buildRequest(String method, String url) {
            return new MockLowLevelHttpRequest() {
               @Override
               public LowLevelHttpResponse execute() {
                  boolean ranges = url.contains("ranges=");
                  return new MockLowLevelHttpResponse()
                     .setContentType("application/json")
                     .setContent(ranges ? data : meta);
               }
            };
         }
      };
   }

   private static final String META_GRID = "{\"sheets\":[{\"properties\":{\"sheetId\":0," +
      "\"title\":\"Grid\",\"gridProperties\":{\"rowCount\":10,\"columnCount\":3}}}]}";
   private static final String FIELDS_META_CHART = "{\"sheets\":[{\"properties\":{" +
      "\"sheetId\":7,\"title\":\"Chart1\",\"sheetType\":\"OBJECT\"}}]}";
   private static final String META_ALL = "{\"sheets\":[{\"properties\":{\"sheetId\":0," +
      "\"title\":\"Grid\",\"gridProperties\":{\"rowCount\":10,\"columnCount\":3}}}," +
      "{\"properties\":{\"sheetId\":7,\"title\":\"Chart1\",\"sheetType\":\"OBJECT\"}}]}";

   private static Object formatNumberValue(Double value, NumberFormat format) throws Exception {
      Method method = GDataRuntime.class
         .getDeclaredMethod("formatNumberValue", Double.class, NumberFormat.class);
      method.setAccessible(true);
      return method.invoke(null, value, format);
   }

   private TimeZone originalDefault;

   @Configuration
   static class TestConfig {
      @Bean
      public XSwapper xSwapper() {
         return new XSwapper();
      }
   }
}
