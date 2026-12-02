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
package inetsoft.web.viewsheet.service;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.uql.viewsheet.Viewsheet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82980: the pre-export refresh in doExportViewsheet ran with the sandbox export format
 * unset, so a missing on-demand MV raised the PROGRESS ConfirmException (the sandbox only falls
 * back to a live query when the export format is set). The format must be set during that
 * refresh and restored afterwards.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSExportServiceMvProgressTest {
   private static final String SENTINEL = "sentinel82980";

   @Test
   void mvProgressDoesNotBlockExportAndFormatIsRestored() throws Exception {
      AtomicReference<String> format = new AtomicReference<>();
      CoreLifecycleService lifecycle = lifecycle(format, () -> {
         if(format.get() == null) {
            throw new ConfirmException("mv building", ConfirmException.PROGRESS);
         }
      });

      Throwable ex = assertThrows(InvocationTargetException.class,
                                  () -> export(lifecycle, format)).getCause();

      // the refresh passed and the export reached the writer
      assertEquals(SENTINEL, ex.getMessage());
      assertNull(format.get());
   }

   @Test
   void formatIsRestoredWhenRefreshFails() throws Exception {
      AtomicReference<String> format = new AtomicReference<>("prev");
      CoreLifecycleService lifecycle = lifecycle(format, () -> {
         throw new IllegalStateException("refresh failed");
      });

      Throwable ex = assertThrows(InvocationTargetException.class,
                                  () -> export(lifecycle, format)).getCause();

      assertEquals("refresh failed", ex.getMessage());
      assertEquals("prev", format.get());
   }

   private static CoreLifecycleService lifecycle(AtomicReference<String> format, Runnable onRefresh)
      throws Exception
   {
      CoreLifecycleService lifecycle = mock(CoreLifecycleService.class);
      doAnswer(inv -> {
         onRefresh.run();
         return null;
      }).when(lifecycle).refreshViewsheet(any(), any(), any(), any(), anyBoolean(), anyBoolean(),
                                          anyBoolean(), any());
      return lifecycle;
   }

   private static void export(CoreLifecycleService lifecycle, AtomicReference<String> format)
      throws Exception
   {
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getExportFormat()).thenAnswer(inv -> format.get());
      doAnswer(inv -> {
         format.set(inv.getArgument(0));
         return null;
      }).when(box).setExportFormat(any());

      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      Viewsheet vs = mock(Viewsheet.class, RETURNS_DEEP_STUBS);
      when(rvs.getViewsheet()).thenReturn(vs);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.getID()).thenReturn("rvs82980");

      OutputStream out = new OutputStream() {
         @Override
         public void write(int b) throws IOException {
            throw new IOException(SENTINEL);
         }
      };
      ExportResponse response = new ExportResponse(out) {
         @Override
         public OutputStream getOutputStream() {
            throw new IllegalStateException(SENTINEL);
         }
      };

      Method method = VSExportService.class.getDeclaredMethod(
         "doExportViewsheet", RuntimeViewsheet.class, int.class, boolean.class, boolean.class,
         boolean.class, boolean.class, boolean.class, String[].class, boolean.class,
         boolean.class, inetsoft.report.io.csv.CSVConfig.class, boolean.class,
         ExportResponse.class, Principal.class);
      method.setAccessible(true);
      VSExportService service = new VSExportService(null, lifecycle, null, null, null, null);
      method.invoke(service, rvs, FileFormatInfo.EXPORT_TYPE_PDF, false, false, true, false,
                    false, new String[0], false, false, null, false, response,
                    mock(Principal.class));
   }
}
