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
package inetsoft.uql.viewsheet.internal;

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.vslayout.VSAssemblyLayout;
import inetsoft.uql.viewsheet.vslayout.ViewsheetLayout;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Point;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #85437: the Date field on the server side of layout and container: the bottom tab child
 * height (G15, D6), a device layout that never doubles the width (G13), creation defaults (A1)
 * and Composer copy (I2).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class CalendarDateFieldLayoutTest {
   private static CalendarVSAssembly calendar(Viewsheet vs, String name, boolean dateField,
                                              int mode)
   {
      CalendarVSAssembly calendar = new CalendarVSAssembly(vs, name);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();

      if(dateField) {
         info.setDateControlValue("field");
      }

      info.setViewModeValue(mode);
      vs.addAssembly(calendar);
      return calendar;
   }

   // G15 / D6 -----------------------------------------------------------------------------

   @Test
   void g15ClosedFieldHeightForEachDensityReplacesTheTitleHeight() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly calendar = calendar(vs, "Calendar1", true,
                                             CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setShowTypeValue(CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      info.setTitleHeightValue(48);
      Dimension size = new Dimension(300, 26);

      assertEquals(26, TabVSAssemblyInfo.getBottomTabChildHeight(info, size, "compact"));
      assertEquals(30, TabVSAssemblyInfo.getBottomTabChildHeight(info, size, "comfortable"));
      assertEquals(20, TabVSAssemblyInfo.getBottomTabChildHeight(info, size, "dense"));

      // the density is read from the child's own dashboard when it is not passed in
      vs.getViewsheetInfo().setVizDensity("dense");
      assertEquals(20, TabVSAssemblyInfo.getBottomTabChildHeight(info, size));
      vs.getViewsheetInfo().setVizDensity("comfortable");
      assertEquals(30, TabVSAssemblyInfo.getBottomTabChildHeight(info, size));
   }

   @Test
   void g15ShowAsCalendarDateFieldAlsoUsesTheClosedFieldHeight() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly calendar = calendar(vs, "Calendar1", true,
                                             CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setShowTypeValue(CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);

      assertEquals(26, TabVSAssemblyInfo.getBottomTabChildHeight(
         info, new Dimension(300, 306), "compact"));
   }

   @Test
   void g15ClassicCalendarIsUnchanged() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly calendar = calendar(vs, "Calendar1", false,
                                             CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setTitleHeightValue(36);

      info.setShowTypeValue(CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      assertEquals(info.getTitleHeight(), TabVSAssemblyInfo.getBottomTabChildHeight(
         info, new Dimension(300, 18), "dense"));

      info.setShowTypeValue(CalendarVSAssemblyInfo.CALENDAR_SHOW_TYPE);
      assertEquals(300, TabVSAssemblyInfo.getBottomTabChildHeight(
         info, new Dimension(300, 300), "dense"));
   }

   @Test
   void a5DateFieldThatRendersClassicKeepsTheClassicHeight() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly calendar = calendar(vs, "Calendar1", true,
                                             CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) calendar.getVSAssemblyInfo();
      info.setPeriod(true);
      info.setShowTypeValue(CalendarVSAssemblyInfo.DROPDOWN_SHOW_TYPE);
      info.setTitleHeightValue(36);

      assertEquals(info.getTitleHeight(), TabVSAssemblyInfo.getBottomTabChildHeight(
         info, new Dimension(300, 26), "compact"));
   }

   @Test
   void g15BottomTabChildStandsOnTheStripWithTheClosedFieldHeight() {
      Viewsheet vs = new Viewsheet();
      vs.getViewsheetInfo().setVizDensity("comfortable");
      CalendarVSAssembly calendar = calendar(vs, "Calendar1", true,
                                             CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      calendar.setPixelOffset(new Point(10, 100));
      calendar.setPixelSize(new Dimension(300, 30));
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      tab.setPixelOffset(new Point(10, 400));
      tab.setPixelSize(new Dimension(300, 24));
      vs.addAssembly(tab);
      tab.setAssemblies(new String[] { "Calendar1" });
      TabVSAssemblyInfo tabInfo = (TabVSAssemblyInfo) tab.getVSAssemblyInfo();

      TabVSAssemblyInfo.repositionForBottomTabs(tabInfo, vs, true);

      // the tab bar goes under the child's bottom edge (top 100 + 30), the child's bottom edge
      // sits flush on it
      assertEquals(130, tabInfo.getPixelOffset().y);
      assertEquals(100, calendar.getVSAssemblyInfo().getPixelOffset().y);

      // and when the strip is somewhere else the child is moved up by its closed height
      tabInfo.setPixelOffset(new Point(10, 400));
      TabVSAssemblyInfo.repositionChildForBottomTabs(tabInfo, calendar.getVSAssemblyInfo(),
                                                     calendar.getPixelSize());
      assertEquals(400 - 30, calendar.getVSAssemblyInfo().getPixelOffset().y);
   }

   // G13 device layout ---------------------------------------------------------------------

   @Test
   void g13DeviceLayoutNeverDoublesADateRange() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly field = calendar(vs, "Field1", true,
                                          CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      field.setPixelOffset(new Point(0, 0));
      field.setPixelSize(new Dimension(300, 26));
      CalendarVSAssembly classic = calendar(vs, "Classic1", false,
                                            CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      classic.setPixelOffset(new Point(0, 100));
      classic.setPixelSize(new Dimension(600, 300));

      ViewsheetLayout layout = new ViewsheetLayout();
      VSAssemblyLayout fieldLayout =
         new VSAssemblyLayout("Field1", new Point(5, 5), new Dimension(240, 26));
      // an older layout may carry the flag, a Date field ignores it
      fieldLayout.setDoubleCalendar(true);
      VSAssemblyLayout classicLayout =
         new VSAssemblyLayout("Classic1", new Point(5, 50), new Dimension(480, 240));
      classicLayout.setDoubleCalendar(true);
      layout.setVSAssemblyLayouts(List.of(fieldLayout, classicLayout));

      Viewsheet applied = layout.apply(vs);

      assertEquals(new Dimension(240, 26), ((VSAssembly) applied.getAssembly("Field1"))
         .getVSAssemblyInfo().getLayoutSize());
      // the Classic calendar is as before: halved then doubled, the stored width
      assertEquals(new Dimension(480, 240), ((VSAssembly) applied.getAssembly("Classic1"))
         .getVSAssemblyInfo().getLayoutSize());
   }

   // A1 creation defaults ------------------------------------------------------------------

   private static VSAssembly create(VizMark mark, String density) {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setVizMark(mark);
      vs.getViewsheetInfo().setVizDensity(density);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      return VSEventUtil.createVSAssembly(rvs, AbstractSheet.CALENDAR_ASSET);
   }

   @Test
   void a1NewCalendarOnAModernDashboardIsADateRange() {
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo)
         create(VizMark.MODERN_LIGHT, "compact").getVSAssemblyInfo();

      assertTrue(info.isDateField());
      assertEquals(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE, info.getViewModeValue());
      assertTrue(info.getDaySelectionValue());
      assertFalse(info.isPeriod());
      assertNull(info.getQuickRangeToken());
      // Bug #85489 L1d: a new calendar stores all fifteen built-ins
      assertEquals(CalendarQuickRange.BUILT_INS, info.getQuickRangeBuiltInsValue());
      // the object height is the closed field height
      assertEquals(26, info.getPixelSize().height);
   }

   @Test
   void a1NewCalendarOnADarkModernDashboardAtDenseHasTheDenseHeight() {
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo)
         create(VizMark.MODERN_DARK, "dense").getVSAssemblyInfo();

      assertTrue(info.isDateField());
      assertEquals(20, info.getPixelSize().height);
   }

   @Test
   void a1NewCalendarOnALegacyDashboardIsTheClassicCalendar() {
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo)
         create(null, "compact").getVSAssemblyInfo();

      assertFalse(info.isDateField());
      assertEquals(CalendarVSAssemblyInfo.SINGLE_CALENDAR_MODE, info.getViewModeValue());
      assertEquals(new Dimension(300, 300), info.getPixelSize());
      assertEquals("classic", info.getDateControlValue());
   }

   @Test
   void dateFieldFollowsTheDensityHeightOnADensityChange() {
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo)
         create(VizMark.MODERN_LIGHT, "compact").getVSAssemblyInfo();
      assertTrue(info.followsDensitySize());

      info.seedDensitySize(VizContext.ofTransition(null, VizMark.MODERN_LIGHT));
      Dimension size = info.getPixelSize();
      assertEquals(300, size.width);
      assertTrue(VSDensityDefaults.isDateFieldHeight(size.height));

      // a height an author typed is not followed
      info.setPixelSize(new Dimension(300, 40));
      assertFalse(info.followsDensitySize());
   }

   // I2 copy, paste, undo ------------------------------------------------------------------

   @Test
   void i2CloneCarriesKindModeTokenAndBuiltIns() {
      Viewsheet vs = new Viewsheet();
      CalendarVSAssembly source = calendar(vs, "Calendar1", true,
                                           CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE);
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) source.getVSAssemblyInfo();
      info.setQuickRangeBuiltInsValue(new java.util.ArrayList<>(List.of("today", "last7days")));
      info.setQuickRange("last7days", null);

      CalendarVSAssembly copy = (CalendarVSAssembly) source.clone();
      CalendarVSAssemblyInfo copyInfo = (CalendarVSAssemblyInfo) copy.getVSAssemblyInfo();

      assertTrue(copyInfo.isDateField());
      assertEquals(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE, copyInfo.getViewModeValue());
      assertEquals("last7days", copyInfo.getQuickRangeToken());
      assertEquals(List.of("today", "last7days"), copyInfo.getQuickRangeBuiltInsValue());
      assertArrayEquals(info.getDates(), copyInfo.getDates());

      // the copy is independent of the source
      copyInfo.getQuickRangeBuiltInsValue().add("thisYear");
      assertEquals(List.of("today", "last7days"), info.getQuickRangeBuiltInsValue());
   }
}
