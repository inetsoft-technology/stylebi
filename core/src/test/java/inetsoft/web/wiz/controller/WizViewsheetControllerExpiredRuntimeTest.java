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
import inetsoft.web.wiz.model.GeoDetectRequest;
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
 * An unknown or expired runtime id reaching an endpoint that goes through
 * {@code WizViewsheetController#run} must be answered with a 404 naming the runtime, not the
 * generic 500 whose text blames a StyleBI-side bug.
 */
@Tag("core")
class WizViewsheetControllerExpiredRuntimeTest {
   @Test
   void expiredRuntimeIsNotFoundNamingTheRuntime() throws Exception {
      WizGeoService geo = mock(WizGeoService.class);
      when(geo.detect(any(), any())).thenThrow(new ExpiredSheetException("ghost-runtime-1", null));
      WizViewsheetController controller = new WizViewsheetController(
         mock(WizVsService.class), mock(WizAutoBindingService.class), geo,
         mock(WizHyperlinkService.class));

      ResponseEntity<?> resp = controller.geoDetect(new GeoDetectRequest(), mock(Principal.class));

      assertEquals(HttpStatus.NOT_FOUND, resp.getStatusCode());
      String error = (String) ((Map<?, ?>) resp.getBody()).get("error");
      assertTrue(error.contains("ghost-runtime-1"), error);
      assertFalse(error.contains("StyleBI-side bug"), error);
   }
}
