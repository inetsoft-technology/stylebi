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
package inetsoft.web.viewsheet.controller.table;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.web.viewsheet.event.table.ImmutableMaxTableEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.security.Principal;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith({MockitoExtension.class})
@Tag("core")
class VSTableMaxModeServiceTest {
   @BeforeEach
   void setup() throws Exception {
      service = new VSTableMaxModeService(viewsheetService, coreLifecycleService);
      when(viewsheetService.getViewsheet(any(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(rvs.getID()).thenReturn("rvs1");
      when(viewsheet.getAssembly("Table1")).thenReturn(new TableVSAssembly());
      when(viewsheet.getViewsheetInfo()).thenReturn(vsinfo);
   }

   // Bug #84226: the toggle refresh clears the scaled column widths and only scales again for a
   // non-zero size, so enlarge (0, 0) must re-scale with the size the sheet was scaled with
   @Test
   void enlargeKeepsAppliedScale() throws Exception {
      scaledViewer();
      toggle(new Dimension(1581, 848), 0, 0);
      verifyRefreshSize(1600, 900);
   }

   // restore sends the container size, which is not the box the scale was computed with
   @Test
   void restoreUsesAppliedScaleNotContainerSize() throws Exception {
      scaledViewer();
      toggle(null, 1300, 700);
      verifyRefreshSize(1600, 900);
   }

   @Test
   void unscaledSheetKeepsEventSize() throws Exception {
      vsinfo.setScaleToScreen(false);
      lenient().when(rvs.getProperty("viewsheet.appliedScale")).thenReturn(new Dimension(1600, 900));
      toggle(null, 1300, 700);
      verifyRefreshSize(1300, 700);
   }

   @Test
   void noAppliedScaleKeepsEventSize() throws Exception {
      vsinfo.setScaleToScreen(true);
      lenient().when(rvs.isViewer()).thenReturn(true);
      lenient().when(rvs.getProperty("viewsheet.appliedScale")).thenReturn(null);
      toggle(new Dimension(1581, 848), 0, 0);
      verifyRefreshSize(0, 0);
   }

   // fit to width scales with a zero height, and the applied scale is stored with it
   @Test
   void fitToWidthKeepsAppliedScale() throws Exception {
      vsinfo.setScaleToScreen(true);
      vsinfo.setFitToWidth(true);
      when(rvs.isViewer()).thenReturn(true);
      when(rvs.getProperty("viewsheet.appliedScale")).thenReturn(new Dimension(1600, 0));
      toggle(new Dimension(1581, 848), 0, 0);
      verifyRefreshSize(1600, 0);
   }

   private void scaledViewer() {
      vsinfo.setScaleToScreen(true);
      lenient().when(rvs.isViewer()).thenReturn(true);
      lenient().when(rvs.getProperty("viewsheet.appliedScale")).thenReturn(new Dimension(1600, 900));
   }

   private void toggle(Dimension maxSize, int width, int height) throws Exception {
      service.toggleMaxMode("rvs1", ImmutableMaxTableEvent.builder().tableName("Table1")
                               .maxSize(maxSize).width(width).height(height).build(),
                            null, "/", dispatcher);
   }

   private void verifyRefreshSize(int width, int height) throws Exception {
      verify(coreLifecycleService).refreshViewsheet(
         any(), any(), any(), eq(width), eq(height), anyBoolean(), any(), anyBoolean(), any(),
         anyBoolean(), anyBoolean(), anyBoolean(), any(), any(), any(), anyBoolean(),
         anyBoolean(), anyBoolean(), anyBoolean());
   }

   private VSTableMaxModeService service;
   private final ViewsheetInfo vsinfo = new ViewsheetInfo();
   @Mock private ViewsheetService viewsheetService;
   @Mock private CoreLifecycleService coreLifecycleService;
   @Mock private RuntimeViewsheet rvs;
   @Mock private Viewsheet viewsheet;
   @Mock private CommandDispatcher dispatcher;
}
