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
package inetsoft.web.viewsheet.controller.dialog;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.admin.schedule.ScheduleService;
import inetsoft.web.viewsheet.model.dialog.*;
import inetsoft.web.viewsheet.service.VSEmailService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85033: the Export and Email dialogs learn from the server whether the dashboard, or
 * one embedded in it, has dark content, and the Email dialog's choice reaches the mail service.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DarkContentFlagTest {
   @BeforeEach
   void setUp() throws Exception {
      viewsheetService = mock(ViewsheetService.class);
      securityEngine = mock(SecurityEngine.class);
      emailService = mock(VSEmailService.class);
      principal = mock(Principal.class);
      when(principal.getName()).thenReturn("user~;~host-org");
      when(securityEngine.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getBookmarks()).thenReturn(List.of());
      when(viewsheetService.getViewsheet("vs-1", principal)).thenReturn(rvs);
   }

   static Stream<Arguments> sheets() {
      return Stream.of(
         Arguments.of("legacy", sheet(null, null), false),
         Arguments.of("light", sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT), false),
         Arguments.of("dark", sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK), true),
         Arguments.of("light with a dark embedded one",
                      embed(sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT),
                            sheet(null, VizMark.MODERN_DARK)), true),
         Arguments.of("legacy with a dark one two levels down",
                      embed(sheet(null, null),
                            embed(sheet(null, null), sheet(null, VizMark.MODERN_DARK))), true),
         Arguments.of("light with a legacy embedded one",
                      embed(sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT),
                            sheet(null, null)), false));
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("sheets")
   void bothDialogsReportDarkContent(String name, Viewsheet vs, boolean dark) throws Exception {
      when(rvs.getViewsheet()).thenReturn(vs);

      FileFormatPaneModel export = exportModel();
      FileFormatPaneModel email = emailDialog().getEmailDialogModel("vs-1", principal)
         .fileFormatPaneModel();

      assertEquals(dark, export.darkContent(), "Export dialog");
      assertEquals(dark, email.darkContent(), "Email dialog");
      // the choice starts off
      assertFalse(export.lightExport());
      assertFalse(email.lightExport());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theEmailDialogPassesTheChoiceOn(boolean light) throws Exception {
      when(rvs.getViewsheet()).thenReturn(sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK));
      EmailDialogModel shown = emailDialog().getEmailDialogModel("vs-1", principal);
      EmailDialogModel sent = EmailDialogModel.builder().from(shown)
         .fileFormatPaneModel(FileFormatPaneModel.builder().from(shown.fileFormatPaneModel())
                                 .formatType(FileFormatInfo.EXPORT_TYPE_PDF)
                                 .lightExport(light).build())
         .build();

      assertTrue(emailDialog().emailViewsheet("vs-1", sent, principal, "http://x/").success());

      // exportAllTabbedTables is off and includeCurrent on, so a mix-up of the flags shows
      verify(emailService).emailViewsheet(
         same(rvs), eq(FileFormatInfo.EXPORT_TYPE_PDF), any(), anyBoolean(), eq(false), eq(false),
         any(), eq(false), eq(light), eq(true), any(), any(), any(), any(), any(), any(),
         eq(false), eq("http://x/"), same(principal));
      verifyNoMoreInteractions(emailService);
   }

   private FileFormatPaneModel exportModel() throws Exception {
      ExportDialogService service = new ExportDialogService(
         mock(AssetRepository.class), mock(AnalyticRepository.class), viewsheetService,
         securityEngine);

      try(MockedStatic<VSUtil> vsUtil = mockStatic(VSUtil.class, CALLS_REAL_METHODS)) {
         vsUtil.when(() -> VSUtil.getBookmarks(nullable(inetsoft.uql.asset.AssetEntry.class),
                                               any()))
            .thenReturn(new VSBookmarkInfo[0]);
         return service.getExportDialogModel("vs-1", principal).fileFormatPaneModel();
      }
   }

   private EmailDialogService emailDialog() {
      return new EmailDialogService(viewsheetService, mock(ScheduleService.class),
                                    securityEngine, emailService);
   }

   private static Viewsheet sheet(VizMark sheetMark, VizMark textMark) {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(text);
      vs.getVSAssemblyInfo().setVizMark(sheetMark);
      text.getVSAssemblyInfo().setVizMark(textMark);
      return vs;
   }

   private static Viewsheet embed(Viewsheet host, Viewsheet child) {
      child.getVSAssemblyInfo().setName("Embedded1");
      VizMark mark = child.getVSAssemblyInfo().getVizMark();
      host.addAssembly(child);
      child.getVSAssemblyInfo().setVizMark(mark);
      return host;
   }

   private ViewsheetService viewsheetService;
   private SecurityEngine securityEngine;
   private VSEmailService emailService;
   private Principal principal;
   private RuntimeViewsheet rvs;
}
