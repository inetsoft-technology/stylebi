/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.web.viewsheet.controller;

import inetsoft.web.service.BinaryTransferService;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85765: PresenterService returns null when there is no presenter image
 * (e.g. row/col out of bounds); the controller must answer with an empty 200
 * instead of throwing an NPE from BinaryTransferService.isEmpty. The code path
 * returns before any Spring bean (CacheFS) is reached, so no Spring context is needed.
 */
@Tag("core")
class PresenterControllerNullImageTest {
   @Test
   void isEmptyTreatsNullAsEmpty() {
      assertTrue(new BinaryTransferService(null).isEmpty(null));
   }

   @Test
   void tablePresenterWithNullImageWritesNothing() throws Exception {
      PresenterServiceProxy proxy = mock(PresenterServiceProxy.class);
      when(proxy.getPresenterImage(anyString(), anyString(), anyInt(), anyInt(), anyInt(),
                                   anyInt(), anyInt(), any(Principal.class)))
         .thenReturn(null);
      PresenterController controller =
         new PresenterController(proxy, new BinaryTransferService(null));
      HttpServletResponse response = mock(HttpServletResponse.class);

      controller.getPresenterImage("Table1", 99, 0, 10, 10, 1, "rid", response,
                                   mock(Principal.class));

      verify(proxy).getPresenterImage(eq("rid"), eq("Table1"), eq(99), eq(0), eq(10), eq(10),
                                      eq(1), any(Principal.class));
      verifyNoInteractions(response);
   }

   @Test
   void textPresenterWithNullImageWritesNothing() throws Exception {
      PresenterServiceProxy proxy = mock(PresenterServiceProxy.class);
      when(proxy.getPresenterImage(anyString(), anyString(), anyInt(), anyInt(), anyBoolean(),
                                   anyInt(), anyInt(), any(Principal.class)))
         .thenReturn(null);
      PresenterController controller =
         new PresenterController(proxy, new BinaryTransferService(null));
      HttpServletResponse response = mock(HttpServletResponse.class);

      controller.getPresenterImage("Text1", 10, 10, false, 0, 1, "rid", response,
                                   mock(Principal.class));

      verify(proxy).getPresenterImage(eq("rid"), eq("Text1"), eq(10), eq(10), eq(false), eq(0),
                                      eq(1), any(Principal.class));
      verifyNoInteractions(response);
   }
}
