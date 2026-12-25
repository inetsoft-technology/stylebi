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
package inetsoft.report.io.viewsheet.ppt;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFPictureShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Point;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bug #85437 (D5): the PowerPoint export of a Date field is its resolved dates as text, never a
 * picture, whatever its stored Show as value is.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PPTDateFieldExportTest {
   private XSLFSlide slide;
   private PPTVSExporter exporter;
   private Viewsheet vs;

   @BeforeEach
   void setUp() throws Exception {
      XMLSlideShow show = new XMLSlideShow();
      slide = show.createSlide();
      PPTContext context = Mockito.mock(PPTContext.class);
      Mockito.when(context.getSlideShow()).thenReturn(show);
      exporter = new PPTVSExporter(context, new ByteArrayOutputStream());
      vs = new Viewsheet();
      PPTCoordinateHelper coordinator = new PPTCoordinateHelper();
      coordinator.setViewsheet(vs);
      set("slide", slide);
      set("coordinator", coordinator);
   }

   private void set(String name, Object value) throws Exception {
      Field field = PPTVSExporter.class.getDeclaredField(name);
      field.setAccessible(true);
      field.set(exporter, value);
   }

   private CalendarVSAssembly calendar(boolean dateField) {
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, "Calendar1");
      calendar.initDefaultFormat();
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setViewModeValue(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      info.setShowTypeValue(CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);
      info.setSelectedDateFormat("MMM d, yyyy");
      info.setPixelOffset(new Point(10, 10));
      info.setPixelSize(new Dimension(300, 26));
      info.setDates(new String[] { "d2024-8-10", "d2024-8-16" }, true);

      if(dateField) {
         info.setDateControlValue("field");
      }

      vs.addAssembly(calendar);
      return calendar;
   }

   @Test
   void dateRangeIsWrittenAsTextNotAPicture() {
      exporter.writeCalendar(calendar(true));

      String expected = "Sep 10, 2024 \u2013 Sep 16, 2024";
      boolean text = false;

      for(var shape : slide.getShapes()) {
         assertFalse(shape instanceof XSLFPictureShape, "a Date field is never a picture");
         text |= shape instanceof XSLFTextShape &&
            expected.equals(((XSLFTextShape) shape).getText());
      }

      assertTrue(text, "the resolved dates are written as text");
   }
}
