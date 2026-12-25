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
package inetsoft.report.io.viewsheet.excel;

import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.CalendarQuickRange;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.viewsheet.service.PrintLayoutHighlightFixture;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import inetsoft.util.ThreadContext;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85437 (G16, D5, N-2): the real Excel exporter writes a Date field as the resolved dates in a
 * cell, never a picture and never only the token. A Classic
 * calendar is still a picture. The calendars go through the real exporters, as in
 * {@link ExcelCalendarDarkOptOutTest}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  PrintLayoutHighlightFixture.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ExcelDateFieldExportTest {
   private static final String RANGE_TEXT = "Sep 10, 2024 \u2013 Sep 16, 2024";
   private Principal principal;

   @BeforeEach
   void setUp() {
      principal = ThreadContext.getContextPrincipal();
      // 17 Sep 2024 in the JVM zone
      CalendarQuickRange.setClockForTesting(Clock.fixed(
         LocalDate.of(2024, 9, 17).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(),
         ZoneId.systemDefault()));
   }

   @AfterEach
   void tearDown() {
      CalendarQuickRange.setClockForTesting(null);
      ThreadContext.setContextPrincipal(principal);
   }

   private static CalendarVSAssembly dateField(Consumer<CalendarVSAssemblyInfo> setup)
      throws Exception
   {
      return ExcelCalendarDarkOptOutTest.calendar(VizMark.MODERN_LIGHT, info -> {
         info.setDateControlValue("field");
         info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
         info.setSelectedDateFormat("MMM d, yyyy");
         setup.accept(info);
      });
   }

   private static List<String> cellTexts(XSSFWorkbook book) {
      List<String> texts = new ArrayList<>();

      for(Sheet sheet : book) {
         for(Row row : sheet) {
            for(Cell cell : row) {
               if(cell.getCellType() == CellType.STRING) {
                  texts.add(cell.getStringCellValue());
               }
            }
         }
      }

      return texts;
   }

   private static XSSFWorkbook excel(CalendarVSAssembly calendar, boolean match) throws Exception {
      return new XSSFWorkbook(new ByteArrayInputStream(ExcelCalendarDarkOptOutTest.exportBytes(
         calendar, FileFormatInfo.EXPORT_TYPE_EXCEL, match)));
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void g16DateFieldIsACellWithTheResolvedDatesNotAPicture(boolean match) throws Exception {
      // Show as stays calendar: the kind decides, not Show as
      XSSFWorkbook book = excel(dateField(info -> {
         info.setShowTypeValue(CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);
         info.setDates(new String[] { "d2024-8-10", "d2024-8-16" }, true);
      }), match);

      assertTrue(book.getAllPictures().isEmpty(), "no picture for a Date field");
      assertTrue(cellTexts(book).contains(RANGE_TEXT), cellTexts(book).toString());
   }

   @Test
   void g16LiveQuickRangeIsExportedAsTheDatesOfTheRunDay() throws Exception {
      XSSFWorkbook book = excel(dateField(info -> {
         info.setQuickRange("last7days", null);
      }), true);

      assertTrue(cellTexts(book).contains(RANGE_TEXT), cellTexts(book).toString());
      assertFalse(cellTexts(book).stream().anyMatch(t -> t.contains("last7days")));
   }

   @Test
   void g16SingleDateIsTheOneDateAlone() throws Exception {
      XSSFWorkbook book = excel(dateField(info -> {
         info.setViewModeValue(CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
         info.setDates(new String[] { "d2024-8-10" }, true);
      }), true);

      assertTrue(cellTexts(book).contains("Sep 10, 2024"), cellTexts(book).toString());
   }

   @Test
   void classicCalendarIsStillAPicture() throws Exception {
      XSSFWorkbook book = excel(ExcelCalendarDarkOptOutTest.calendar(VizMark.MODERN_LIGHT, info -> {
         info.setDates(new String[] { "d2024-8-10" }, true);
      }), true);

      assertEquals(1, book.getAllPictures().size(), "the Classic calendar's picture");
   }

   @Test
   void a5DateFieldThatRendersClassicIsStillAPicture() throws Exception {
      XSSFWorkbook book = excel(dateField(info -> info.setPeriod(true)), true);

      assertEquals(1, book.getAllPictures().size(), "period true is drawn as Classic");
   }
}
