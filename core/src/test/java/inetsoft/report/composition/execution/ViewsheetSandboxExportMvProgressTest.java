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
package inetsoft.report.composition.execution;

import inetsoft.mv.MVManager;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83262: the viewer's export refreshes the viewsheet before the exporter sets the sandbox
 * export format, and a snapshot export never has a format. After {@code mv.maxAge} the MV is
 * missing and MVManager raises the PROGRESS ConfirmException; the sandbox must swallow it (live
 * query) during the export refresh, and still raise it for a normal viewer refresh.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class,
                                  ViewsheetSandboxExportMvProgressTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ViewsheetSandboxExportMvProgressTest {
   static final MVManager MGR = mock(MVManager.class);

   @Configuration
   static class TestConfig {
      @Bean
      public MVManager mvManager() {
         return MGR;
      }
   }

   @BeforeEach
   void setUp() throws Exception {
      principal = ThreadContext.getContextPrincipal();
      doThrow(new ConfirmException("mv building", ConfirmException.PROGRESS))
         .when(MGR).findRuntimeMV(any(), any(), any(), any(), any(), any(), anyBoolean());

      Worksheet ws = new Worksheet();
      table = new EmbeddedTableAssembly(ws, "T");
      ws.addAssembly(table);
      Viewsheet vs = new Viewsheet();
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, "test/ViewsheetSandboxExportMvProgress", null);
      vs.setEntry(entry);
      box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
   }

   @AfterEach
   void tearDown() {
      ViewsheetSandbox.exportRefresh.set(false);
      box.dispose();
      reset(MGR);
      ThreadContext.setContextPrincipal(principal);
   }

   @Test
   void viewerRefreshStillRaisesProgress() {
      assertThrows(ConfirmException.class, () -> box.getBoundTable(table, "V", false));
   }

   @Test
   void exportRefreshWithoutFormatFallsBackToLiveQuery() throws Exception {
      // the viewer export (and its snapshot): refresh flag set, export format not
      ViewsheetSandbox.exportRefresh.set(true);
      assertNull(box.getExportFormat());
      TableAssembly bound = box.getBoundTable(table, "V", false);

      assertNotNull(bound);
      assertNull(bound.getRuntimeMV());
   }

   @Test
   void exportFormatStillFallsBackToLiveQuery() throws Exception {
      box.setExportFormat("pdf");
      TableAssembly bound = box.getBoundTable(table, "V", false);

      assertNotNull(bound);
      assertNull(bound.getRuntimeMV());
   }

   @Test
   void flagDoesNotLeakIntoNextRefresh() {
      ViewsheetSandbox.exportRefresh.set(true);
      ViewsheetSandbox.exportRefresh.set(false);
      assertThrows(ConfirmException.class, () -> box.getBoundTable(table, "V", false));
   }

   private ViewsheetSandbox box;
   private TableAssembly table;
   private Principal principal;
}
