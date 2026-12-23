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
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import inetsoft.web.service.BinaryTransferService;
import inetsoft.web.viewsheet.controller.AssemblyImageService;
import inetsoft.web.viewsheet.controller.AssemblyImageServiceProxy;
import inetsoft.web.viewsheet.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

import java.security.Principal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85033: the lightExport request parameter reaches the exporter. A request without it,
 * and a caller of the overload without it (Wiz), export as designed.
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
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);
      // the light flag is right after exportAllTabbedTables, which is off here
      Boolean[] passed = new Boolean[2];
      ExportControllerServiceProxy proxy = mock(ExportControllerServiceProxy.class, inv -> {
         assertEquals(15, inv.getArguments().length);
         passed[0] = inv.getArgument(11);
         passed[1] = inv.getArgument(12);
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

      if(param != null) {
         request.param("lightExport", param);
      }

      Exception ex = assertThrows(Exception.class, () ->
         MockMvcBuilders.standaloneSetup(controller)
            .setCustomArgumentResolvers(new PathResolver()).build().perform(request));

      assertEquals(PASSED, ex.getCause().getMessage());
      assertEquals(false, passed[0]);
      assertEquals(light, passed[1]);
   }

   @ParameterizedTest
   @CsvSource(value = { "true", "false", "null" }, nullValues = "null")
   void theServiceSetsTheOptionBeforeTheExport(Boolean light) throws Exception {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getViewsheetInfo()).thenReturn(new ViewsheetInfo());
      when(vs.getVSAssemblyInfo()).thenReturn(mock(VSAssemblyInfo.class));
      when(vs.getAssemblies()).thenReturn(new Assembly[0]);
      when(vs.getAssemblies(anyBoolean())).thenReturn(new Assembly[0]);
      when(vs.clone()).thenReturn(vs);
      AssetEntry entry = AssetEntry.createAssetEntry("1^128^__NULL__^Dashboard^host-org");
      RuntimeViewsheet rvs = spy(new RuntimeViewsheet());
      doReturn(vs).when(rvs).getViewsheet();
      doReturn(entry).when(rvs).getEntry();
      doReturn("vs-1").when(rvs).getID();
      doReturn(Optional.of(box)).when(rvs).getViewsheetSandbox();
      ViewsheetService viewsheetService = mock(ViewsheetService.class);
      when(viewsheetService.getViewsheet("vs-1", principal)).thenReturn(rvs);
      ExportControllerService service = new ExportControllerService(
         viewsheetService, mock(CoreLifecycleService.class), mock(BinaryTransferService.class));
      VSExporter exporter = mock(VSExporter.class);

      try(MockedStatic<CommandDispatcher> dispatcher = mockStatic(CommandDispatcher.class);
          MockedStatic<PortalThemesManager> themes = mockStatic(PortalThemesManager.class);
          MockedStatic<AbstractVSExporter> exporters =
             mockStatic(AbstractVSExporter.class, CALLS_REAL_METHODS))
      {
         exporters.when(() -> AbstractVSExporter.getVSExporter(
            anyInt(), any(), any(), anyBoolean(), any())).thenReturn(exporter);
         String[] bookmarks = new String[0];
         CSVConfig csv = new CSVConfig();

         if(light == null) {
            service.exportViewsheet("vs-1", FileFormatInfo.EXPORT_TYPE_PDF, null, false, true,
                                    false, true, false, false, bookmarks, false, false, csv,
                                    principal);
         }
         else {
            service.exportViewsheet("vs-1", FileFormatInfo.EXPORT_TYPE_PDF, null, false, true,
                                    false, true, false, false, bookmarks, false, false, light,
                                    csv, principal);
         }
      }

      InOrder order = inOrder(exporter);
      order.verify(exporter).setLightExport(Boolean.TRUE.equals(light));
      order.verify(exporter).export(same(box), anyString(), any());
      order.verify(exporter).write();
      verify(exporter, times(1)).setLightExport(anyBoolean());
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
   private Principal principal;
}
