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
package inetsoft.web.composer.vs.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.TimeSliderVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.TimeSliderVSAssemblyInfo;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.model.vs.RangeSliderPropertyDialogModel;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith({MockitoExtension.class})
@Tag("core")
class RangeSliderPropertyDialogServiceTest {
   @BeforeEach
   void setup() throws Exception {
      service = new RangeSliderPropertyDialogService(
         vsObjectPropertyService,
         vsOutputService,
         engine,
         dialogService,
         trapService,
         selectionDialogService,
         assemblyInfoHandler,
         mock(QueryManagerService.class));

      when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly(anyString())).thenReturn(timeSliderAssembly);
      when(timeSliderAssembly.getVSAssemblyInfo()).thenReturn(timeSliderVSAssemblyInfoSpy);
      when(dialogService.getAssemblySize(any(), any())).thenReturn(new java.awt.Dimension(200, 40));
   }

   @Test
   void logValueUpdates() throws Exception {
      given(rangeSliderPropertyDialogModel.getRangeSliderAdvancedPaneModel()
               .getRangeSliderSizePaneModel().isLogScale()).willReturn(true);
      given(rangeSliderPropertyDialogModel.getRangeSliderGeneralPaneModel()
               .getGeneralPropPaneModel().getBasicGeneralPaneModel().getName())
         .willReturn("RangeSlider1");
      given(rangeSliderPropertyDialogModel.getRangeSliderDataPaneModel().getAdditionalTables())
         .willReturn(Collections.emptyList());

      service.setRangeSliderPropertyModel("Viewsheet1", "RangeSlider1",
                                          rangeSliderPropertyDialogModel,
                                          "", null, commandDispatcher);

      ArgumentCaptor<TimeSliderVSAssemblyInfo> argument =
         ArgumentCaptor.forClass(TimeSliderVSAssemblyInfo.class);
      verify(vsObjectPropertyService).editObjectProperty(any(RuntimeViewsheet.class),
                                                         argument.capture(),
                                                         any(String.class),
                                                         any(String.class),
                                                         any(String.class),
                                                         nullable(Principal.class),
                                                         any(CommandDispatcher.class),
                                                         eq(true),
                                                         nullable(Integer.class));

      assertTrue(argument.getValue().getLogScaleValue());
   }

   @Spy TimeSliderVSAssemblyInfo timeSliderVSAssemblyInfoSpy = new TimeSliderVSAssemblyInfo();
   @Mock VSOutputService vsOutputService;
   @Mock CommandDispatcher commandDispatcher;
   @Mock RuntimeViewsheet rvs;
   @Mock Viewsheet viewsheet;
   @Mock VSObjectPropertyService vsObjectPropertyService;
   @Mock TimeSliderVSAssembly timeSliderAssembly;
   @Mock ViewsheetService engine;
   @Mock VSDialogService dialogService;
   @Mock VSTrapService trapService;
   @Mock SelectionDialogService selectionDialogService;
   @Mock
   VSAssemblyInfoHandler assemblyInfoHandler;
   @Mock (answer = Answers.RETURNS_DEEP_STUBS)
   private RangeSliderPropertyDialogModel rangeSliderPropertyDialogModel;
   private RangeSliderPropertyDialogService service;
}
