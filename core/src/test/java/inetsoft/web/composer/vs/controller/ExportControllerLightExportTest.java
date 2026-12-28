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
package inetsoft.web.composer.vs.controller;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.csv.CSVConfig;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.VizModernizeUtil;
import inetsoft.uql.viewsheet.vslayout.PrintLayout;
import inetsoft.uql.viewsheet.vslayout.VSEditableAssemblyLayout;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.controller.AssemblyImageService;
import inetsoft.web.viewsheet.controller.AssemblyImageServiceProxy;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.springframework.core.MethodParameter;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.awt.Dimension;
import java.awt.Point;
import java.io.IOException;
import java.security.Principal;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85033: the lightExport request parameter reaches the exporter. A request without it,
 * and a caller of the overload without it (Wiz), export as designed.
 *
 * <p>Feature #85586: the viewer's Print and the Composer's print layout preview, which are the
 * requests with previewPrintLayout, are light whenever the open sheet has dark content.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ExportControllerLightExportTest {
   @BeforeEach
   void setUp() {
      principal = mock(Principal.class);
      when(principal.getName()).thenReturn("user~;~host-org");
   }

   @ParameterizedTest
   @CsvSource(value = { "true,true", "false,false", "null,false" }, nullValues = "null")
   void theRequestParameterIsPassedOn(String param, boolean light) throws Exception {
      Object[] passed = request(param, false);

      assertEquals(false, passed[EXPORT_ALL_TABS]);
      assertEquals(light, passed[LIGHT_EXPORT]);
      assertEquals(false, passed[PRINT_PREVIEW]);
   }

   // the service must know that it is a print, also when the address says lightExport=false
   @ParameterizedTest
   @CsvSource(value = { "true,true", "false,false", "null,false" }, nullValues = "null")
   void aPrintIsPassedOnWhateverItsLightParameter(String param, boolean light) throws Exception {
      Object[] passed = request(param, true);

      assertEquals(true, passed[PRINT_PREVIEW]);
      assertEquals(light, passed[LIGHT_EXPORT]);
   }

   /** The arguments that the service gets for a PDF request. */
   private Object[] request(String lightExport, boolean print) throws Exception {
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      List<Object> passed = new ArrayList<>();
      ExportControllerServiceProxy proxy = mock(ExportControllerServiceProxy.class, inv -> {
         assertEquals(15, inv.getArguments().length);
         passed.addAll(Arrays.asList(inv.getArguments()));
         throw new IllegalStateException(PASSED);
      });
      ExportController controller = new ExportController(
         mock(VSLifecycleService.class), mock(BinaryTransferService.class),
         mock(AssemblyImageServiceProxy.class), mock(AssemblyImageService.class),
         mock(VSExportService.class), proxy, securityEngine);

      MockHttpServletRequestBuilder request =
         MockMvcRequestBuilders.get("/export/viewsheet/vs-1").principal(principal)
            // makes the controller throw instead of forwarding to the error page
            .header("referer", "http://localhost/")
            .param("format", String.valueOf(FileFormatInfo.EXPORT_TYPE_PDF));

      if(lightExport != null) {
         request.param("lightExport", lightExport);
      }

      if(print) {
         request.param("previewPrintLayout", "true");
      }

      Exception ex = assertThrows(Exception.class, () ->
         MockMvcBuilders.standaloneSetup(controller)
            .setCustomArgumentResolvers(new PathResolver()).build().perform(request));

      assertEquals(PASSED, ex.getCause().getMessage());
      return passed.toArray();
   }

   // the sheet is dark, so only the request decides
   @ParameterizedTest
   @CsvSource(value = { "true", "false", "null" }, nullValues = "null")
   void theServiceSetsTheOptionBeforeTheExport(Boolean light) throws Exception {
      open(sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK));

      assertLight(Boolean.TRUE.equals(light), export(false, light));
   }

   static Stream<Arguments> sheets() {
      Viewsheet hidden = sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_DARK);
      hidden.getAssembly("Text1").getInfo().setVisible(false);
      return Stream.of(
         Arguments.of("legacy", sheet(null, null), false),
         Arguments.of("light", sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT), false),
         Arguments.of("light with a light print layout",
                      printLayout(sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT),
                                  VizMark.MODERN_LIGHT), false),
         Arguments.of("light with a legacy embedded one",
                      embed(sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT),
                            sheet(null, null)), false),
         Arguments.of("dark", sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK), true),
         Arguments.of("dark with a print layout",
                      printLayout(sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK),
                                  VizMark.MODERN_DARK), true),
         Arguments.of("only a component is dark", sheet(null, VizMark.MODERN_DARK), true),
         Arguments.of("only a hidden component is dark", hidden, true),
         Arguments.of("only a print layout text is dark",
                      printLayout(sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT),
                                  VizMark.MODERN_DARK), true),
         Arguments.of("dark with a light embedded one",
                      embed(sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK),
                            sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT)), true),
         Arguments.of("light with a dark embedded one",
                      embed(sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT),
                            sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK)), true),
         Arguments.of("legacy with a dark one two levels down",
                      embed(sheet(null, null),
                            embed(sheet(null, null),
                                  sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK))), true));
   }

   @ParameterizedTest(name = "{0}")
   @MethodSource("sheets")
   void aPrintIsLightWhenThereIsDarkContent(String name, Viewsheet vs, boolean dark) {
      assertEquals(dark, ExportControllerService.isLightExport(false, true, vs));
      // what the export dialog offers the choice by
      assertEquals(VizModernizeUtil.hasDarkContent(vs),
                   ExportControllerService.isLightExport(false, true, vs));
      assertFalse(ExportControllerService.isLightExport(false, false, vs), "not a print");
      assertTrue(ExportControllerService.isLightExport(true, false, vs), "chosen");
      assertTrue(ExportControllerService.isLightExport(true, true, vs), "chosen");
   }

   @Test
   void aPrintWithoutASheetIsNotLight() {
      assertFalse(ExportControllerService.isLightExport(false, true, null));
   }

   // a light dashboard is not even drawn through the light path
   @ParameterizedTest(name = "{0}")
   @MethodSource("sheets")
   void theServiceSetsTheOptionOfAPrint(String name, Viewsheet vs, boolean dark) throws Exception {
      open(vs);

      assertLight(dark, export(true, false));
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aPrintIsJudgedByTheSheetAfterTheRefresh(boolean dark) throws Exception {
      Viewsheet darkSheet = sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK);
      Viewsheet lightSheet = sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT);
      open(dark ? lightSheet : darkSheet);
      refresh = () -> live = dark ? darkSheet : lightSheet;

      assertLight(dark, export(true, false));
   }

   @Test
   void everyPrintJudgesTheSheetAgain() throws Exception {
      Viewsheet darkSheet = sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK);
      Viewsheet lightSheet = sheet(VizMark.MODERN_LIGHT, VizMark.MODERN_LIGHT);
      open(darkSheet);

      for(Viewsheet vs : new Viewsheet[] { darkSheet, lightSheet, darkSheet }) {
         live = vs;
         assertLight(vs == darkSheet, export(true, false));
         assertLight(false, export(false, false));
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void aFailedPrintIsReportedAndNotRemembered(boolean whileWriting) throws Exception {
      open(sheet(VizMark.MODERN_DARK, VizMark.MODERN_DARK));
      VSExporter failing = mock(VSExporter.class);
      IOException failure = new IOException("disk full");

      if(whileWriting) {
         doThrow(failure).when(failing).write();
      }
      else {
         doThrow(failure).when(failing).export(any(), anyString(), any());
      }

      assertSame(failure, assertThrows(IOException.class, () -> export(failing, true, false)));
      verify(failing).setLightExport(true);

      // it isn't refused as a second export either
      assertLight(false, export(false, false));
      assertLight(true, export(true, false));
   }

   private void open(Viewsheet vs) {
      live = vs;
      refresh = () -> {};
      box = mock(ViewsheetSandbox.class);
      rvs = spy(new RuntimeViewsheet());
      doAnswer(inv -> live).when(rvs).getViewsheet();
      doReturn(AssetEntry.createAssetEntry("1^128^__NULL__^Dashboard^host-org")).when(rvs)
         .getEntry();
      doReturn("vs-1").when(rvs).getID();
      doReturn(Optional.of(box)).when(rvs).getViewsheetSandbox();
   }

   private VSExporter export(boolean print, Boolean light) throws Exception {
      VSExporter exporter = mock(VSExporter.class);
      export(exporter, print, light);
      return exporter;
   }

   /** Exports the open sheet, through the overload without lightExport if that is null. */
   private void export(VSExporter exporter, boolean print, Boolean light) throws Exception {
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      when(viewsheetService.getViewsheet("vs-1", principal)).thenReturn(rvs);
      ExportControllerService service = new ExportControllerService(
         viewsheetService, mock(CoreLifecycleService.class), mock(BinaryTransferService.class));

      try(MockedStatic<CommandDispatcher> dispatcher = mockStatic(CommandDispatcher.class);
          MockedStatic<PortalThemesManager> themes = mockStatic(PortalThemesManager.class);
          MockedStatic<AbstractVSExporter> exporters =
             mockStatic(AbstractVSExporter.class, CALLS_REAL_METHODS))
      {
         dispatcher.when(() -> CommandDispatcher.withDummyDispatcher(any(), any()))
            .thenAnswer(inv -> {
               refresh.run();
               return null;
            });
         exporters.when(() -> AbstractVSExporter.getVSExporter(
            anyInt(), any(), any(), anyBoolean(), any())).thenReturn(exporter);
         String[] bookmarks = new String[0];
         CSVConfig csv = new CSVConfig();

         if(light == null) {
            service.exportViewsheet("vs-1", FileFormatInfo.EXPORT_TYPE_PDF, null, false, true,
                                    false, true, print, false, bookmarks, false, false, csv,
                                    principal);
         }
         else {
            service.exportViewsheet("vs-1", FileFormatInfo.EXPORT_TYPE_PDF, null, false, true,
                                    false, true, print, false, bookmarks, false, false, light,
                                    csv, principal);
         }
      }
   }

   private void assertLight(boolean light, VSExporter exporter) throws Exception {
      InOrder order = inOrder(exporter);
      order.verify(exporter).setLightExport(light);
      order.verify(exporter).export(same(box), anyString(), any());
      order.verify(exporter).write();
      verify(exporter, times(1)).setLightExport(anyBoolean());
   }

   private static Viewsheet sheet(VizMark sheetMark, VizMark textMark) {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(text(vs, "Text1", textMark));
      vs.getVSAssemblyInfo().setVizMark(sheetMark);
      return vs;
   }

   private static TextVSAssembly text(Viewsheet vs, String name, VizMark mark) {
      TextVSAssembly text = new TextVSAssembly(vs, name);
      text.getVSAssemblyInfo().setVizMark(mark);
      return text;
   }

   private static Viewsheet embed(Viewsheet host, Viewsheet child) {
      child.getVSAssemblyInfo().setName("Embedded1");
      VizMark mark = child.getVSAssemblyInfo().getVizMark();
      host.addAssembly(child);
      child.getVSAssemblyInfo().setVizMark(mark);
      return host;
   }

   private static Viewsheet printLayout(Viewsheet vs, VizMark headerMark) {
      PrintLayout layout = new PrintLayout();
      layout.setHeaderLayouts(new ArrayList<>(List.of(new VSEditableAssemblyLayout(
         text(vs, "Header", headerMark).getVSAssemblyInfo(), "Header", new Point(),
         new Dimension(200, 20)))));
      vs.getLayoutInfo().setPrintLayout(layout);
      return vs;
   }

   /** Resolves the path and organization, which the server's own resolvers do. */
   private static final class PathResolver implements HandlerMethodArgumentResolver {
      @Override
      public boolean supportsParameter(MethodParameter parameter) {
         return parameter.getParameterType() == String.class &&
            parameter.getParameterIndex() < 2;
      }

      @Override
      public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                    NativeWebRequest request, WebDataBinderFactory factory)
      {
         return parameter.getParameterIndex() == 0 ? "vs-1" : "host-org";
      }
   }

   private static final String PASSED = "reached the export service";
   // positions in the arguments of the service
   private static final int PRINT_PREVIEW = 7;
   private static final int EXPORT_ALL_TABS = 11;
   private static final int LIGHT_EXPORT = 12;
   private Principal principal;
   private RuntimeViewsheet rvs;
   private ViewsheetSandbox box;
   private Viewsheet live;
   private Runnable refresh;
}
