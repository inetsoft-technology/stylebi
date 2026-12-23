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
import inetsoft.report.filter.HighlightGroup;
import inetsoft.report.filter.TextHighlight;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.io.viewsheet.excel.CSVUtil;
import inetsoft.report.script.viewsheet.ViewsheetScope;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.storage.ExternalStorageService;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.erm.AttributeRef;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Color;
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

      VSBookmarkInfo bookmark = bookmark();

      try(MockedStatic<VSUtil> vsUtil = mockStatic(VSUtil.class, CALLS_REAL_METHODS);
          MockedStatic<CSVUtil> csvUtil = mockStatic(CSVUtil.class, CALLS_REAL_METHODS);
          MockedConstruction<ViewsheetSandbox> boxes = mockConstruction(ViewsheetSandbox.class);
          MockedConstruction<DefaultScheduleMailService> mail =
             mockConstruction(DefaultScheduleMailService.class))
      {
         vsUtil.when(() -> VSUtil.getBookmarks(any(AssetEntry.class), any()))
            .thenReturn(new VSBookmarkInfo[] { bookmark });
         csvUtil.when(() -> CSVUtil.hasLargeDataTable(any())).thenReturn(false);

         run(action);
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

   // N4: the highlight condition is checked on the dashboard as designed, by the real check
   @ParameterizedTest
   @CsvSource({ "true,true", "true,false", "false,true", "false,false" })
   void aHighlightConditionDecidesTheSameWithAndWithoutLight(boolean light, boolean met,
                                                             @TempDir Path dir)
      throws Throwable
   {
      Viewsheet dark = new Viewsheet();
      // gives the sandbox of the check a worksheet sandbox, as a stored dashboard has
      ReflectionTestUtils.setField(dark, "ws", new Worksheet());
      GaugeVSAssembly gauge = new GaugeVSAssembly(dark, "Gauge1");
      dark.addAssembly(gauge);
      TextVSAssembly text = new TextVSAssembly(dark, "Text1");
      text.setTextValue(met ? "hot" : "cold");
      dark.addAssembly(text);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setHighlightGroup(hotRule());
      VizModernizeUtil.applyMark(dark, VizMark.MODERN_DARK);

      ScheduleAlert alert = new ScheduleAlert();
      alert.setElementId("Text1");
      alert.setHighlightName("Hot");
      VSExporter email = mock(VSExporter.class);
      ViewsheetAction action = action(dir);
      action.setFilePath(FileFormatInfo.EXPORT_TYPE_PDF, (ServerPathInfo) null);
      action.setAlerts(new ScheduleAlert[] { alert });
      action.setEmailLightExport(light);
      doReturn(email).when(action)
         .getVSExporter(eq(FileFormatInfo.EXPORT_TYPE_PDF), any(OutputStream.class), any());
      RuntimeViewsheet rvs = action.getRuntimeViewsheet(null, null);
      when(rvs.getViewsheet()).thenReturn(dark);
      when(rvs.getOriginalBookmark(anyString())).thenAnswer(inv -> dark.clone());
      when(rvs.getOriginalBookmark(anyString(), any())).thenAnswer(inv -> dark.clone());
      VSBookmarkInfo bookmark = bookmark();

      try(MockedStatic<VSUtil> vsUtil = mockStatic(VSUtil.class, CALLS_REAL_METHODS);
          MockedConstruction<DefaultScheduleMailService> mail =
             mockConstruction(DefaultScheduleMailService.class))
      {
         vsUtil.when(() -> VSUtil.getBookmarks(any(AssetEntry.class), any()))
            .thenReturn(new VSBookmarkInfo[] { bookmark });
         run(action);
         assertEquals(met ? 1 : 0, mail.constructed().size(), "emails sent");
      }

      verify(email, times(met ? 1 : 0)).setLightExport(light);
      verify(email, times(met ? 1 : 0)).write();
   }

   private static HighlightGroup hotRule() {
      Condition hot = new Condition(XSchema.STRING);
      hot.setOperation(XCondition.EQUAL_TO);
      hot.addValue("hot");
      ConditionList conditions = new ConditionList();
      conditions.append(new ConditionItem(new AttributeRef(null, "value"), hot, 0));
      TextHighlight highlight = new TextHighlight();
      highlight.setName("Hot");
      highlight.setForeground(Color.RED);
      highlight.setConditionGroup(conditions);
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("Hot", highlight);
      return group;
   }

   private static VSBookmarkInfo bookmark() {
      VSBookmarkInfo bookmark = mock(VSBookmarkInfo.class);
      when(bookmark.getName()).thenReturn("b1");
      when(bookmark.getType()).thenReturn(VSBookmarkInfo.ALLSHARE);
      when(bookmark.getOwner()).thenReturn(OWNER);
      return bookmark;
   }

   private static void run(ViewsheetAction action) throws Exception {
      Method run = ViewsheetAction.class.getDeclaredMethod(
         "runViewsheetAction", Principal.class, ScheduleViewsheetService.class);
      run.setAccessible(true);
      run.invoke(action, new XPrincipal(OWNER), mock(ScheduleViewsheetService.class));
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
      when(box.getScope()).thenReturn(mock(ViewsheetScope.class));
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
