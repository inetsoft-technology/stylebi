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

package inetsoft.web.wiz.controller;

import inetsoft.util.InvalidUserException;
import inetsoft.web.wiz.model.HyperlinkRequest;
import inetsoft.web.wiz.service.WizAutoBindingService;
import inetsoft.web.wiz.service.WizGeoService;
import inetsoft.web.wiz.service.WizHyperlinkService;
import inetsoft.web.wiz.service.WizVsService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.security.Principal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #82738: the viz-chat hyperlink endpoints. These stub {@link WizHyperlinkService}, so they pin
 * only request mapping and the status each failure becomes; what the service does is
 * {@code WizHyperlinkServiceTest}'s.
 */
@Tag("core")
class WizViewsheetControllerHyperlinkTest {
   private final WizHyperlinkService hyperlinks = mock(WizHyperlinkService.class);
   private final WizViewsheetController controller = new WizViewsheetController(
      mock(WizVsService.class), mock(WizAutoBindingService.class), mock(WizGeoService.class),
      hyperlinks);
   private final Principal user = mock(Principal.class);

   @Test
   void setReturnsTheServiceResult() throws Exception {
      HyperlinkRequest request = new HyperlinkRequest();
      Map<String, Object> result = Map.of("runtimeId", "rt-1");
      when(hyperlinks.setHyperlink(request, user)).thenReturn(result);

      ResponseEntity<?> resp = controller.setHyperlink(request, user);

      assertEquals(HttpStatus.OK, resp.getStatusCode());
      assertSame(result, resp.getBody());
   }

   @Test
   void aRefusalIsA400CarryingItsMessage() throws Exception {
      when(hyperlinks.setHyperlink(any(), any()))
         .thenThrow(new IllegalArgumentException("field is required"));

      ResponseEntity<?> resp = controller.setHyperlink(new HyperlinkRequest(), user);

      assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
      assertEquals(Map.of("error", "field is required"), resp.getBody());
   }

   @Test
   void someoneElsesRuntimeIsA403() throws Exception {
      when(hyperlinks.readHyperlink(any(), any()))
         .thenThrow(new InvalidUserException("common.invalidUser", mock(Principal.class)));

      ResponseEntity<?> resp = controller.readHyperlink(new HyperlinkRequest(), user);

      assertEquals(HttpStatus.FORBIDDEN, resp.getStatusCode());
   }

   @Test
   void targetsPassTheirQueryParameters() throws Exception {
      when(hyperlinks.listTargets("F", "q", 5, "D", user)).thenReturn(Map.of());

      ResponseEntity<?> resp = controller.listHyperlinkTargets("F", "q", 5, "D", user);

      assertEquals(HttpStatus.OK, resp.getStatusCode());
      verify(hyperlinks).listTargets("F", "q", 5, "D", user);
   }
}
