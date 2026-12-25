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

import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetPermissionException;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.web.wiz.model.WizWorksheetSaveResult;
import inetsoft.web.wiz.request.WizWorksheetSaveRequest;
import inetsoft.web.wiz.service.WizWorksheetSaveService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.security.Principal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83843: {@link WizWorksheetSaveController#saveWorksheet} answers 400 for a bad request, 404
 * for an unknown source (with an {@code error} body, which wiz-services tells apart from a missing
 * route), 403 for a refusal and 500 for anything else.
 */
@Tag("core")
class WizWorksheetSaveControllerTest {
   private static final WizWorksheetSaveRequest REQUEST =
      new WizWorksheetSaveRequest("1^2^__NULL__^ws^host-org", "My WS", "Reports");

   @Test
   void returnsResultOnSuccess() throws Exception {
      WizWorksheetSaveService svc = mock(WizWorksheetSaveService.class);
      WizWorksheetSaveResult r = new WizWorksheetSaveResult(
         "1^2^__NULL__^Reports/My WS^host-org", "Reports/My WS", "My WS", "Reports", false, null);
      when(svc.saveWorksheet(any(), any())).thenReturn(r);

      ResponseEntity<?> resp = call(svc);

      assertEquals(HttpStatus.OK, resp.getStatusCode());
      assertSame(r, resp.getBody());
   }

   @Test
   void mapsIllegalArgumentTo400() throws Exception {
      WizWorksheetSaveService svc = mock(WizWorksheetSaveService.class);
      when(svc.saveWorksheet(any(), any())).thenThrow(new IllegalArgumentException("name is required"));

      ResponseEntity<?> resp = call(svc);

      assertEquals(HttpStatus.BAD_REQUEST, resp.getStatusCode());
      assertEquals("name is required", ((Map<?, ?>) resp.getBody()).get("error"));
   }

   @Test
   void mapsUnknownSourceTo404WithAnErrorBody() throws Exception {
      WizWorksheetSaveService svc = mock(WizWorksheetSaveService.class);
      when(svc.saveWorksheet(any(), any())).thenThrow(
         new WizWorksheetSaveService.SourceNotFoundException("No worksheet with identifier: x"));

      ResponseEntity<?> resp = call(svc);

      assertEquals(HttpStatus.NOT_FOUND, resp.getStatusCode());
      assertEquals("No worksheet with identifier: x", ((Map<?, ?>) resp.getBody()).get("error"));
   }

   @Test
   void mapsARepositoryRefusalToAStructured403() throws Exception {
      AssetEntry folder = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, "Reports", null, "host-org");
      SecurityException denied = new SecurityException("denied");
      denied.initCause(new AssetPermissionException("denied", ResourceAction.WRITE, folder));
      WizWorksheetSaveService svc = mock(WizWorksheetSaveService.class);
      when(svc.saveWorksheet(any(), any())).thenThrow(denied);

      ResponseEntity<?> resp = call(svc);

      assertEquals(HttpStatus.FORBIDDEN, resp.getStatusCode());
      assertEquals("permission_denied", ((Map<?, ?>) resp.getBody()).get("error"));
   }

   @Test
   void mapsAPlainSecurityExceptionTo403() throws Exception {
      WizWorksheetSaveService svc = mock(WizWorksheetSaveService.class);
      when(svc.saveWorksheet(any(), any())).thenThrow(new SecurityException("no"));

      assertEquals(HttpStatus.FORBIDDEN, call(svc).getStatusCode());
   }

   @Test
   void mapsGenericExceptionTo500() throws Exception {
      WizWorksheetSaveService svc = mock(WizWorksheetSaveService.class);
      when(svc.saveWorksheet(any(), any())).thenThrow(new RuntimeException("boom"));

      assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, call(svc).getStatusCode());
   }

   private static ResponseEntity<?> call(WizWorksheetSaveService svc) {
      return new WizWorksheetSaveController(svc).saveWorksheet(REQUEST, mock(Principal.class));
   }
}
