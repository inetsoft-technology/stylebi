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
package inetsoft.report.io.viewsheet.pdf;

import inetsoft.report.io.viewsheet.DateFieldExportFixture;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Insets;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * Bug #85437 (G16, D5, N-2): the PDF export of a Date field is its resolved dates as text, never
 * a picture; a Classic calendar is untouched.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PDFDateFieldExportTest {
   private Viewsheet vs;
   private PDFVSExporter exporter;
   private PDFCoordinateHelper helper;

   @BeforeEach
   void setUp() throws Exception {
      vs = new Viewsheet();
      helper = mock(PDFCoordinateHelper.class);
      exporter = spy(new PDFVSExporter(null, null, null, null, new ByteArrayOutputStream()));
      Field field = PDFVSExporter.class.getDeclaredField("helper");
      field.setAccessible(true);
      field.set(exporter, helper);
      doNothing().when(exporter).writePicture(any());
   }

   @Test
   void g16DateRangeIsDrawnAsTheResolvedDatesNotAPicture() {
      CalendarVSAssembly calendar = DateFieldExportFixture.calendar(
         vs, true, "last28days", CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);

      exporter.writeCalendar(calendar);

      verify(exporter, never()).writePicture(any());
      ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
      verify(helper).drawTextBox(nullable(Rectangle2D.class), nullable(Rectangle2D.class),
                                 any(VSCompositeFormat.class), text.capture(), anyBoolean(),
                                 nullable(Insets.class));
      assertEquals(DateFieldExportFixture.RANGE_TEXT, text.getValue());
   }

   @Test
   void classicCalendarShowAsCalendarIsStillAPicture() {
      CalendarVSAssembly calendar = DateFieldExportFixture.calendar(
         vs, false, null, CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);

      exporter.writeCalendar(calendar);

      verify(exporter).writePicture(calendar);
      verifyNoInteractions(helper);
   }
}
