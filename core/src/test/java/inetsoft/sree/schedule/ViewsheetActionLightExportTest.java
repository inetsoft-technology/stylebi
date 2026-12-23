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
package inetsoft.sree.schedule;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.io.viewsheet.excel.CSVUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.storage.ExternalStorageService;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSUtil;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.security.Principal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #85033: one task emails and saves the same dashboard as a PDF. The email's exporter
 * gets the light option before it exports; the exporter of the saved file never does.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  ViewsheetActionLightExportTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ViewsheetActionLightExportTest {
   @Configuration
   static class TestConfig {
      @Bean
      public ExternalStorageService externalStorageService() {
         return mock(ExternalStorageService.class);
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void onlyTheEmailUsesTheOption(boolean light, @TempDir Path dir) throws Throwable {
      VSExporter email = mock(VSExporter.class);
      VSExporter saved = mock(VSExporter.class);
      ViewsheetAction action = action(dir);
      action.setEmailLightExport(light);
      // the email is exported first, then the file
      doReturn(email).doReturn(saved).when(action)
         .getVSExporter(eq(FileFormatInfo.EXPORT_TYPE_PDF), any(OutputStream.class), any());

      VSBookmarkInfo bookmark = mock(VSBookmarkInfo.class);
      when(bookmark.getName()).thenReturn("b1");
      when(bookmark.getType()).thenReturn(VSBookmarkInfo.ALLSHARE);
      when(bookmark.getOwner()).thenReturn(OWNER);

      try(MockedStatic<VSUtil> vsUtil = mockStatic(VSUtil.class, CALLS_REAL_METHODS);
          MockedStatic<CSVUtil> csvUtil = mockStatic(CSVUtil.class, CALLS_REAL_METHODS);
          MockedConstruction<ViewsheetSandbox> boxes = mockConstruction(ViewsheetSandbox.class);
          MockedConstruction<DefaultScheduleMailService> mail =
             mockConstruction(DefaultScheduleMailService.class))
      {
         vsUtil.when(() -> VSUtil.getBookmarks(any(AssetEntry.class), any()))
            .thenReturn(new VSBookmarkInfo[] { bookmark });
         csvUtil.when(() -> CSVUtil.hasLargeDataTable(any())).thenReturn(false);

         Method run = ViewsheetAction.class.getDeclaredMethod(
            "runViewsheetAction", Principal.class, ScheduleViewsheetService.class);
         run.setAccessible(true);
         run.invoke(action, new XPrincipal(OWNER), mock(ScheduleViewsheetService.class));

         assertEquals(1, mail.constructed().size(), "the email was sent");
      }

      InOrder order = inOrder(email, saved);
      order.verify(email).setLightExport(light);
      order.verify(email).export(any(ViewsheetSandbox.class), anyString(), any());
      order.verify(email).write();
      order.verify(saved).export(any(ViewsheetSandbox.class), anyString(), any());
      order.verify(saved).write();
      verify(saved, never()).setLightExport(anyBoolean());
   }

   private static ViewsheetAction action(Path dir) throws Throwable {
      ViewsheetAction action = spy(new ViewsheetAction());
      action.setBookmarks(new String[] { "b1" });
      action.setBookmarkTypes(new int[] { VSBookmarkInfo.ALLSHARE });
      action.setBookmarkUsers(new IdentityID[] { OWNER });

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "test/Feature85033", null,
         OrganizationManager.getInstance().getCurrentOrgID());
      doReturn(entry).when(action).buildAssetEntry(any());
      doReturn(entry).when(action).getViewsheetEntry();

      AssetQuerySandbox abox = mock(AssetQuerySandbox.class);
      when(abox.getVariableTable()).thenReturn(new VariableTable());
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getVariableTable()).thenReturn(new VariableTable());
      when(box.getAssetQuerySandbox()).thenReturn(abox);
      Viewsheet vs = mock(Viewsheet.class);
      when(vs.getAssemblies()).thenReturn(new Assembly[0]);
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getID()).thenReturn("rvs85033");
      when(rvs.getEntry()).thenReturn(entry);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getOriginalBookmark(anyString(), any())).thenAnswer(inv -> mock(Viewsheet.class));
      doReturn(rvs).when(action).getRuntimeViewsheet(any(), any());

      doReturn("a@b.c").when(action).getScheduleEmails(any());
      doReturn(FileFormatInfo.EXPORT_TYPE_PDF).when(action).getFileType();
      action.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF, new ServerPathInfo(
         dir.resolve("out85033").toString().replace('\\', '/')));
      return action;
   }

   private static final IdentityID OWNER = new IdentityID("admin", "host-org");
}
