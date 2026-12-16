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
package inetsoft.sree.security;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Without a listener bean, {@link SessionLogoutListener#get()} returns the community default,
 * which does nothing when a session is logged out.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SessionLogoutListenerDefaultTest {
   @Test
   void getReturnsTheDefaultListenerWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultSessionLogoutListener.class, SessionLogoutListener.get());
   }

   @Test
   void defaultListenerDoesNothing() {
      SRPrincipal principal = mock(SRPrincipal.class);

      assertDoesNotThrow(() -> SessionLogoutListener.get().sessionLoggedOut(principal, "S1"));
      assertDoesNotThrow(() -> SessionLogoutListener.get().sessionLoggedOut(null, null));
      verifyNoInteractions(principal);
   }
}
