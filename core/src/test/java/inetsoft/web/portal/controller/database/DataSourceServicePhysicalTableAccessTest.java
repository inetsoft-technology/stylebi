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
package inetsoft.web.portal.controller.database;

import inetsoft.sree.security.*;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.service.DataSourceRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import inetsoft.uql.util.XSessionService;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Global Physical Table ACCESS is evaluated for the real user, never with the wiz bypass. */
@Tag("core")
class DataSourceServicePhysicalTableAccessTest {
   @BeforeEach
   void mockSessionService() {
      sessionService = mockStatic(XSessionService.class);
      sessionService.when(XSessionService::getService).thenReturn(new XSessionService());
   }

   @AfterEach
   void closeSessionService() {
      sessionService.close();
   }

   @Test
   void reflectsTheEnginesAnswerForAPlainUser() throws Exception {
      SecurityEngine engine = mock(SecurityEngine.class);
      DataSourceService service = service(engine);
      when(engine.checkPermission(any(Principal.class), eq(ResourceType.PHYSICAL_TABLE), eq("*"),
                                  eq(ResourceAction.ACCESS))).thenReturn(true);
      assertTrue(service.checkPhysicalTableAccess(principal(false)));

      when(engine.checkPermission(any(Principal.class), eq(ResourceType.PHYSICAL_TABLE), eq("*"),
                                  eq(ResourceAction.ACCESS))).thenReturn(false);
      assertFalse(service.checkPhysicalTableAccess(principal(false)));
   }

   @Test
   void aWizTaggedPrincipalDoesNotBypass() throws Exception {
      SecurityEngine engine = mock(SecurityEngine.class);
      DataSourceService service = service(engine);
      // Like WizDelegatingCheckPermissionStrategy: the wiz tag approves everything.
      when(engine.checkPermission(any(Principal.class), eq(ResourceType.PHYSICAL_TABLE), eq("*"),
                                  eq(ResourceAction.ACCESS)))
         .thenAnswer(inv -> SRPrincipal.isWizPrincipal(inv.getArgument(0)));
      SRPrincipal wiz = principal(true);

      assertFalse(service.checkPhysicalTableAccess(wiz));

      ArgumentCaptor<Principal> asked = ArgumentCaptor.forClass(Principal.class);
      verify(engine).checkPermission(asked.capture(), eq(ResourceType.PHYSICAL_TABLE), eq("*"),
                                     eq(ResourceAction.ACCESS));
      assertFalse(SRPrincipal.isWizPrincipal(asked.getValue()));
      assertEquals(wiz.getName(), asked.getValue().getName());
      assertTrue(SRPrincipal.isWizPrincipal(wiz), "the caller's principal is not modified");
   }

   private static DataSourceService service(SecurityEngine engine) {
      return new DataSourceService(mock(AssetRepository.class), engine, mock(XRepository.class),
                                   mock(DataSourceRegistry.class));
   }

   private static SRPrincipal principal(boolean wiz) {
      SRPrincipal principal = new SRPrincipal(
         new IdentityID("alice", "host-org"), new IdentityID[0], new String[0], "host-org", 7L);

      if(wiz) {
         principal.setProperty("wiz", "true");
      }

      return principal;
   }

   private MockedStatic<XSessionService> sessionService;
}
