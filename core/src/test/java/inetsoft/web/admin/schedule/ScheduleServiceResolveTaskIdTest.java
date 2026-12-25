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
package inetsoft.web.admin.schedule;

import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.SecurityProvider;
import org.junit.jupiter.api.*;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * Redmine #82615: the id a task name resolves to when no owner is given. A name that already
 * carries an owner key is kept as it is, so it names that owner's task; the
 * {@link ScheduleTaskScope#OWN} scope of {@link ScheduleTaskService} relies on this to refuse a
 * name in another owner's namespace.
 */
@Tag("core")
class ScheduleServiceResolveTaskIdTest {
   private static final IdentityID CALLER = new IdentityID("alice", "orga");
   private static final IdentityID OTHER = new IdentityID("carol", "orga");

   private ScheduleService service;
   private Principal principal;

   @BeforeEach
   void setUp() throws Exception {
      SecurityProvider securityProvider = mock(SecurityProvider.class);
      when(securityProvider.isVirtual()).thenReturn(false);
      principal = mock(Principal.class);
      when(principal.getName()).thenReturn(CALLER.convertToKey());
      service = new ScheduleService(null, null, null, null, securityProvider, null, null, null,
                                    null, null, null, null, null);
   }

   @Test
   void aPlainNameIsPrefixedWithTheCaller() {
      assertEquals(CALLER.convertToKey() + ":Task1",
                   service.resolveTaskId("Task1", null, principal));
   }

   @Test
   void aNameCarryingAnotherOwnersKeyKeepsThatOwner() {
      String name = OTHER.convertToKey() + ":Task1";

      assertEquals(name, service.resolveTaskId(name, null, principal));
   }
}
