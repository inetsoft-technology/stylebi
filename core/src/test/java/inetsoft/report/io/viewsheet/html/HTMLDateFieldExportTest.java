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
package inetsoft.report.io.viewsheet.html;

import inetsoft.report.io.viewsheet.DateFieldExportFixture;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85437 (G16, D5, N-2): the HTML export of a Date field is its resolved dates as text,
 * never a picture and never only the token; a Classic calendar is untouched.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class HTMLDateFieldExportTest {
   private Viewsheet vs;
   private HTMLVSExporter exporter;
   private StringWriter out;

   @BeforeEach
   void setUp() throws Exception {
      vs = new Viewsheet();
      HTMLCoordinateHelper coord = new HTMLCoordinateHelper();
      coord.setViewsheet(vs);
      exporter = spy(new HTMLVSExporter(new ByteArrayOutputStream()));
      out = new StringWriter();
      setField(exporter, "writer", new PrintWriter(out));
      setField(exporter, "helper", coord);
      doNothing().when(exporter).writePicture(any());
   }

   private static void setField(Object target, String name, Object value) throws Exception {
      Class<?> cls = target.getClass();

      while(cls != null) {
         try {
            Field field = cls.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
            return;
         }
         catch(NoSuchFieldException e) {
            cls = cls.getSuperclass();
         }
      }

      fail("no field " + name);
   }

   private String text() {
      return Jsoup.parse(out.toString()).text();
   }

   @Test
   void g16DateRangeIsWrittenAsTheResolvedDatesNotAPicture() {
      CalendarVSAssembly calendar = DateFieldExportFixture.calendar(
         vs, true, null, CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);

      exporter.writeCalendar(calendar);

      verify(exporter, never()).writePicture(any());
      assertEquals(DateFieldExportFixture.RANGE_TEXT, text());
   }

   @Test
   void g16LiveQuickRangeWritesTheDatesNeverOnlyTheToken() {
      CalendarVSAssembly calendar = DateFieldExportFixture.calendar(
         vs, true, "last7days", CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE);

      exporter.writeCalendar(calendar);

      assertEquals(DateFieldExportFixture.RANGE_TEXT, text());
      assertFalse(out.toString().contains("last7days"));
   }

   @Test
   void g16NothingSelectedWritesTheTitleOrNothing() {
      CalendarVSAssembly calendar = DateFieldExportFixture.calendar(
         vs, true, null, CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setDates(new String[0], true);
      info.setTitleValue("Order date");
      info.setTitleVisibleValue(true);

      exporter.writeCalendar(calendar);

      assertEquals("Order date", text());
   }

   @Test
   void classicCalendarShowAsCalendarIsStillAPicture() {
      CalendarVSAssembly calendar = DateFieldExportFixture.calendar(
         vs, false, null, CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);

      exporter.writeCalendar(calendar);

      verify(exporter).writePicture(calendar);
      assertEquals("", text());
   }

   @Test
   void classicDropdownKeepsItsOwnDisplayValue() {
      CalendarVSAssembly calendar = DateFieldExportFixture.calendar(
         vs, false, null, CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setTitleVisibleValue(true);

      exporter.writeCalendar(calendar);

      verify(exporter, never()).writePicture(any());
      assertEquals(info.getDisplayValue(), text());
   }

   @Test
   void a5DateFieldThatRendersClassicIsExportedAsClassic() {
      CalendarVSAssembly calendar = DateFieldExportFixture.calendar(
         vs, true, null, CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);
      ((CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo()).setPeriod(true);

      exporter.writeCalendar(calendar);

      verify(exporter).writePicture(calendar);
   }
}
