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
package inetsoft.report.composition;

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.web.viewsheet.controller.table.BaseTableService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A table, crosstab or freehand table that a mobile device shows enlarged takes touch-sized rows:
 * at least 40 px data rows and 44 px header rows. A taller author or density height stays. Nothing
 * else changes: the same lens keeps its own heights until the mode is switched on, and returns to them
 * when it is switched off.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class MobileMaxRowHeightTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   void dataAndHeaderRowsTakeTheTouchHeights() {
      VSTableLens lens = new VSTableLens(XTableUtil.getDefaultTableLens());
      TableVSAssemblyInfo info = new TableVSAssemblyInfo();
      lens.setMobileMaxRows(true);
      lens.initTableGrid(info);
      int header = lens.getHeaderRowCount();

      assertEquals(VSDensityDefaults.MOBILE_MAX_HEADER_ROW_HEIGHT,
                   lens.getRowHeight(0) + lens.getRowPadding(0, info), "header row");
      assertEquals(VSDensityDefaults.MOBILE_MAX_ROW_HEIGHT,
                   lens.getRowHeight(header) + lens.getRowPadding(header, info), "data row");
   }

   @Test
   void aTallerAuthorRowHeightStays() {
      VSTableLens lens = new VSTableLens(XTableUtil.getDefaultTableLens());
      TableVSAssemblyInfo info = new TableVSAssemblyInfo();
      info.setDataRowHeight(90);
      info.setUserDataRowHeight(true);
      lens.setMobileMaxRows(true);
      lens.initTableGrid(info);
      int header = lens.getHeaderRowCount();

      assertEquals(90, lens.getRowHeight(header));
   }

   @Test
   void aShorterAuthorRowHeightIsRaised() {
      VSTableLens lens = new VSTableLens(XTableUtil.getDefaultTableLens());
      TableVSAssemblyInfo info = new TableVSAssemblyInfo();
      info.setDataRowHeight(12);
      info.setUserDataRowHeight(true);
      lens.setMobileMaxRows(true);
      lens.initTableGrid(info);
      int header = lens.getHeaderRowCount();

      assertEquals(VSDensityDefaults.MOBILE_MAX_ROW_HEIGHT,
                   lens.getRowHeight(header) + lens.getRowPadding(header, info));
   }

   @Test
   void aLensKeepsItsOwnHeightsUntilTheModeIsOnAndGetsThemBackWhenItIsOff() {
      VSTableLens lens = new VSTableLens(XTableUtil.getDefaultTableLens());
      TableVSAssemblyInfo info = new TableVSAssemblyInfo();
      int header = lens.getHeaderRowCount();

      lens.initTableGrid(info);
      int own = lens.getRowHeight(header);
      assertNotEquals(VSDensityDefaults.MOBILE_MAX_ROW_HEIGHT - lens.getRowPadding(header, info),
                      own - 1, "sanity");

      lens.setMobileMaxRows(true);
      lens.initTableGrid(info);
      assertEquals(VSDensityDefaults.MOBILE_MAX_ROW_HEIGHT,
                   lens.getRowHeight(header) + lens.getRowPadding(header, info), "on");

      lens.setMobileMaxRows(false);
      lens.initTableGrid(info);
      assertEquals(own, lens.getRowHeight(header), "off again");
   }

   @Test
   void aHiddenRowStaysHidden() {
      TableVSAssemblyInfo info = new TableVSAssemblyInfo();
      info.setRowHeight(0, 0);
      VSTableLens plain = new VSTableLens(XTableUtil.getDefaultTableLens());
      plain.initTableGrid(info);
      VSTableLens lens = new VSTableLens(XTableUtil.getDefaultTableLens());
      lens.setMobileMaxRows(true);
      lens.initTableGrid(info);

      assertTrue(plain.getRowHeight(0) <= 0, "sanity: the row is hidden without the mode");
      assertEquals(plain.getRowHeight(0), lens.getRowHeight(0));
   }

   @Test
   void mobileMaxNeedsAMobileDeviceAndMaxMode() {
      assertTrue(isMobileMax(true, "true"));
      assertFalse(isMobileMax(true, "false"), "desktop");
      assertFalse(isMobileMax(true, null), "no device property");
      assertFalse(isMobileMax(false, "true"), "not enlarged");
      assertFalse(BaseTableService.isMobileMax(null));
   }

   private boolean isMobileMax(boolean maxMode, String mobile) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class);
      AssetEntry entry = mock(AssetEntry.class);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getEntry()).thenReturn(entry);
      when(vs.isMaxMode()).thenReturn(maxMode);
      when(entry.getProperty("_device_mobile")).thenReturn(mobile);
      return BaseTableService.isMobileMax(rvs);
   }
}
