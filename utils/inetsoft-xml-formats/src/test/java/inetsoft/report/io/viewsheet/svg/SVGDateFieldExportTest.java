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
package inetsoft.report.io.viewsheet.svg;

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

import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Point;
import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

/**
 * Bug #85437 (G16, D5, N-2): the SVG (and so the PNG) export of a Date field is its resolved dates
 * as text, never a picture; a Classic calendar is untouched. The SVG classes need batik, which
 * is in this module.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SVGDateFieldExportTest {
   private Viewsheet vs;
   private SVGVSExporter exporter;
   private SVGCoordinateHelper helper;

   @BeforeEach
   void setUp() {
      vs = new Viewsheet();
      helper = mock(SVGCoordinateHelper.class);
      exporter = spy(new SVGVSExporter(new ByteArrayOutputStream(), helper));
      doNothing().when(exporter).writePicture(any());
   }

   private CalendarVSAssembly calendar(boolean dateField, int showType) {
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, "Calendar1");
      calendar.initDefaultFormat();
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setShowTypeValue(showType);
      info.setSelectedDateFormat("MMM d, yyyy");
      info.setPixelOffset(new Point(10, 10));
      info.setPixelSize(new Dimension(300, 26));
      info.setDates(new String[] { "d2024-8-10", "d2024-8-16" }, true);

      if(dateField) {
         info.setDateControlValue("field");
         info.setQuickRangeToken("last7days");
      }

      vs.addAssembly(calendar);
      return calendar;
   }

   @Test
   void g16DateRangeIsDrawnAsTheResolvedDatesNotAPicture() {
      exporter.writeCalendar(calendar(true, CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE));

      verify(exporter, never()).writePicture(any());
      ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
      verify(helper).drawTextBox(nullable(Rectangle2D.class), nullable(Rectangle2D.class),
                                 any(VSCompositeFormat.class), text.capture(), anyBoolean(),
                                 nullable(Insets.class));
      assertEquals("Sep 10, 2024 \u2013 Sep 16, 2024", text.getValue());
   }

   @Test
   void classicCalendarShowAsCalendarIsStillAPicture() {
      CalendarVSAssembly calendar = calendar(false, CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);

      exporter.writeCalendar(calendar);

      verify(exporter).writePicture(calendar);
      verifyNoInteractions(helper);
   }
}
