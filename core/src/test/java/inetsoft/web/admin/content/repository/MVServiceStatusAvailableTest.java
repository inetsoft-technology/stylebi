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
package inetsoft.web.admin.content.repository;

import inetsoft.mv.MVDef;
import inetsoft.mv.MVManager;
import inetsoft.mv.data.MV;
import inetsoft.mv.data.MVStorage;
import inetsoft.sree.internal.DataCycleManager;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.SecurityEngine;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug #85328: a failed update leaves the def unsuccessful while the file of the previous build is
 * still successful. MVManager does not use such an MV, so the status must not read "Successful".
 */
@Tag("core")
class MVServiceStatusAvailableTest {
   @Test
   void anUnsuccessfulDefWithASuccessfulFileIsNotAvailable() throws Exception {
      assertEquals(false, isAvailable(false, true));
   }

   @Test
   void aSuccessfulDefUsesTheFlagOfItsFile() throws Exception {
      assertEquals(true, isAvailable(true, true));
      assertEquals(false, isAvailable(true, false));
   }

   private static boolean isAvailable(boolean defSuccess, boolean fileSuccess) throws Exception {
      MVStorage storage = mock(MVStorage.class);
      MV file = mock(MV.class);
      when(file.isSuccess()).thenReturn(fileSuccess);
      when(storage.exists(anyString())).thenReturn(true);
      when(storage.get(anyString())).thenReturn(file);
      MVService service = new MVService(mock(ContentRepositoryTreeService.class),
                                        mock(MVSupportService.class), mock(Cluster.class),
                                        mock(MVManager.class), mock(DataCycleManager.class),
                                        mock(SecurityEngine.class), storage);
      MVDef def = new MVDef();
      def.setMVName("vs1_T_1_0_host-org");
      def.setSuccess(defSuccess);

      Method method = MVService.class.getDeclaredMethod("isAvailable", MVDef.class);
      method.setAccessible(true);
      return (Boolean) method.invoke(service, def);
   }
}
