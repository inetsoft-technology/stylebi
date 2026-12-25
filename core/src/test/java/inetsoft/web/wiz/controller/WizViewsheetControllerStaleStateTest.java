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

import inetsoft.report.composition.ExpiredSheetException;
import inetsoft.web.wiz.model.CreateVisualizationModel;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A runtime that expired and cannot be restored is the caller's stale state, so the controller
 * answers 404 with a "Runtime not found" body rather than the retryable generic 500; a caller
 * mistake (IllegalArgumentException) stays a 400.
 */
@Tag("core")
class WizViewsheetControllerStaleStateTest {
   private ResponseEntity<?> create(Exception thrown) throws Exception {
      WizVsService svc = mock(WizVsService.class);
      when(svc.createViewsheet(any(), any())).thenThrow(thrown);
      WizViewsheetController controller = new WizViewsheetController(
         svc, mock(WizAutoBindingService.class), mock(WizGeoService.class),
         mock(WizHyperlinkService.class));
      return controller.createViewsheet(new CreateVisualizationModel(), mock(Principal.class));
   }

   @Test
   void anUnrestorableExpiredRuntimeIs404RuntimeNotFound() throws Exception {
      ResponseEntity<?> resp = create(new ExpiredSheetException("rt-1", null));

      assertEquals(HttpStatus.NOT_FOUND, resp.getStatusCode());
      String error = (String) ((Map<?, ?>) resp.getBody()).get("error");
      assertTrue(error.startsWith("Runtime not found"), error);
   }

   @Test
   void aCallerMistakeStaysA400() throws Exception {
      ResponseEntity<?> resp = create(new IllegalArgumentException("bad input"));

      assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
   }
}
