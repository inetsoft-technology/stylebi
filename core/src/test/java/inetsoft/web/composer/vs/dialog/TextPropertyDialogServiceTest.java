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
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.TextVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import inetsoft.web.composer.model.vs.SizePositionPaneModel;
import inetsoft.web.composer.model.vs.TextPropertyDialogModel;
import inetsoft.web.composer.vs.objects.controller.VSObjectPropertyService;
import inetsoft.web.composer.vs.objects.controller.VSTrapService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Point;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@ExtendWith({MockitoExtension.class})
@Tag("core")
public class TextPropertyDialogServiceTest {

   @BeforeEach
   public void setup() throws Exception {
      service = new TextPropertyDialogService(vsObjectPropertyService,
                                              vsOutputService,
                                              engine,
                                              dialogService,
                                              trapService,
                                              infoHandler,
                                              mock(QueryManagerService.class));

      when(engine.getViewsheet(anyString(), nullable(Principal.class))).thenReturn(rvs);
      when(rvs.getViewsheet()).thenReturn(viewsheet);
      when(viewsheet.getAssembly(anyString())).thenReturn(textAssembly);
      when(textAssembly.getVSAssemblyInfo()).thenReturn(textVSAssemblyInfoSpy);
   }

   @Test
   public void should_apply_dialog_model_to_text_assembly() throws Exception {
      BDDMockito.given(textPropertyDialogModel.getTextGeneralPaneModel().getOutputGeneralPaneModel()
                          .getGeneralPropPaneModel().getBasicGeneralPaneModel().getName())
         .willReturn("Text1");

      TextPropertyDialogModel model = new TextPropertyDialogModel();
      model.getTextGeneralPaneModel().getOutputGeneralPaneModel().getGeneralPropPaneModel()
         .getBasicGeneralPaneModel().setName("Text1");

      service.setTextPropertyDialogModel("Viewsheet1", "Text1", textPropertyDialogModel, "", null, commandDispatcher);

      ArgumentCaptor<VSAssemblyInfo> infoCaptor = ArgumentCaptor.forClass(VSAssemblyInfo.class);
      verify(vsObjectPropertyService).editObjectProperty(any(RuntimeViewsheet.class),
                                                         infoCaptor.capture(),
                                                         eq("Text1"),
                                                         any(String.class),
                                                         any(String.class),
                                                         nullable(Principal.class),
                                                         any(CommandDispatcher.class),
                                                         eq(true),
                                                         nullable(Integer.class));
      assertNotNull(infoCaptor.getValue(), "Assembly info must be passed to the property service");
   }

   @AfterEach
   void clearDensity() {
      SreeEnv.setProperty("viewsheet.density", null);
   }

   @Test
   public void the_dialog_offers_follow_default_density_for_a_marked_text() throws Exception {
      SreeEnv.setProperty("viewsheet.density", "compact");
      textVSAssemblyInfoSpy.setVizMark(VizMark.MODERN_LIGHT);
      textVSAssemblyInfoSpy.setPixelSize(new Dimension(100, 28));
      when(dialogService.getAssemblyPosition(any(), any())).thenReturn(new Point(0, 0));
      when(dialogService.getAssemblySize(any(), any())).thenReturn(new Dimension(100, 28));

      TextPropertyDialogModel model = service.getTextPropertyDialogModel("Viewsheet1", "Text1", null);

      SizePositionPaneModel pane = model.getTextGeneralPaneModel().getSizePositionPaneModel();
      assertEquals(Boolean.TRUE, pane.getSizeFollowsDensity());
      assertTrue(pane.isDensityHeightOnly());
   }

   @Test
   public void the_dialog_does_not_offer_it_for_an_auto_size_text() throws Exception {
      textVSAssemblyInfoSpy.setVizMark(VizMark.MODERN_LIGHT);
      textVSAssemblyInfoSpy.setAutoSizeValue(true);
      when(dialogService.getAssemblyPosition(any(), any())).thenReturn(new Point(0, 0));
      when(dialogService.getAssemblySize(any(), any())).thenReturn(new Dimension(100, 28));

      TextPropertyDialogModel model = service.getTextPropertyDialogModel("Viewsheet1", "Text1", null);

      assertNull(model.getTextGeneralPaneModel().getSizePositionPaneModel().getSizeFollowsDensity());
   }

   @Test
   public void saving_writes_the_size_through_the_density_rule() throws Exception {
      BDDMockito.given(textPropertyDialogModel.getTextGeneralPaneModel().getOutputGeneralPaneModel()
                          .getGeneralPropPaneModel().getBasicGeneralPaneModel().getName())
         .willReturn("Text1");

      service.setTextPropertyDialogModel("Viewsheet1", "Text1", textPropertyDialogModel, "", null, commandDispatcher);

      // the setter edits a clone of the stored info
      verify(dialogService).setAssemblySizeFollowingDensity(any(TextVSAssemblyInfo.class), any(), eq(viewsheet));
      verify(dialogService, never()).setAssemblySize(any(VSAssemblyInfo.class), any(SizePositionPaneModel.class));
   }

   @Spy TextVSAssemblyInfo textVSAssemblyInfoSpy = new TextVSAssemblyInfo();
   @Mock VSOutputService vsOutputService;
   @Mock VSTrapService trapService;
   @Mock CommandDispatcher commandDispatcher;
   @Mock RuntimeViewsheet rvs;
   @Mock Viewsheet viewsheet;
   @Mock VSObjectPropertyService vsObjectPropertyService;
   @Mock TextVSAssembly textAssembly;
   @Mock ViewsheetService engine;
   @Mock
   VSAssemblyInfoHandler infoHandler;
   @Mock VSDialogService dialogService;
   @Mock(answer = Answers.RETURNS_DEEP_STUBS)
   private TextPropertyDialogModel textPropertyDialogModel;
   private TextPropertyDialogService service;
}
