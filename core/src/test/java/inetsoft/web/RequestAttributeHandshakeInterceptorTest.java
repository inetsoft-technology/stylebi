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
package inetsoft.web;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.web.portal.ShellDarkMode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.socket.WebSocketHandler;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * The handshake copies the guest's shell appearance from the cookie to the HTTP session, and never
 * fails because of it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RequestAttributeHandshakeInterceptorTest {
   private final MockHttpSession session = new MockHttpSession();

   @AfterEach
   void tearDown() {
      SreeEnv.remove("security.enabled");
   }

   @Test
   void copiesReplacesAndRemovesTheChoice() throws Exception {
      handshake(XPrincipal.ANONYMOUS, "dark", session);
      assertEquals("dark", copy());
      handshake(XPrincipal.ANONYMOUS, "light", session);
      assertEquals("light", copy());
      handshake(XPrincipal.ANONYMOUS, "1", session);
      assertNull(copy(), "an unknown value is no choice");
      handshake(XPrincipal.ANONYMOUS, "dark", session);
      handshake(XPrincipal.ANONYMOUS, null, session);
      assertNull(copy());
   }

   @Test
   void ignoresANamedUserAndSecurityOn() throws Exception {
      handshake("alice", "dark", session);
      assertNull(copy(), "a named user");

      SreeEnv.setProperty("security.enabled", "true");
      handshake(XPrincipal.ANONYMOUS, "dark", session);
      assertNull(copy(), "security on");

      SreeEnv.setProperty("security.enabled", "false");
      handshake(XPrincipal.ANONYMOUS, "dark", session);
      assertEquals("dark", copy(), "control: only the security switch differs");
   }

   @Test
   void survivesAMissingOrEndedSession() throws Exception {
      handshake(XPrincipal.ANONYMOUS, "dark", null);

      // a session that ends while the handshake holds it
      MockHttpSession ended = new MockHttpSession() {
         @Override
         public Object getAttribute(String name) {
            throw new IllegalStateException("ended");
         }
      };
      handshake(XPrincipal.ANONYMOUS, "dark", ended);
   }

   @Test
   void survivesAFailedSessionWrite() throws Exception {
      int[] writes = { 0 };
      MockHttpSession failing = new MockHttpSession() {
         @Override
         public void setAttribute(String name, Object value) {
            writes[0]++;
            throw new RuntimeException("cache failure");
         }
      };
      handshake(XPrincipal.ANONYMOUS, "dark", failing);
      assertEquals(1, writes[0], "the write was tried");
   }

   private Object copy() {
      return session.getAttribute(ShellDarkMode.COOKIE);
   }

   private static void handshake(String user, String cookie, MockHttpSession session)
      throws Exception
   {
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/vs-events");
      String org = Organization.getDefaultOrganizationID();
      request.setUserPrincipal(
         new SRPrincipal(new IdentityID(user, org), new IdentityID[0], new String[0], org, 1L));

      if(session != null) {
         request.setSession(session);
      }

      if(cookie != null) {
         request.setCookies(new Cookie(ShellDarkMode.COOKIE, cookie));
      }

      Map<String, Object> attributes = new HashMap<>();
      assertTrue(new RequestAttributeHandshakeInterceptor().beforeHandshake(
         new ServletServerHttpRequest(request), mock(ServerHttpResponse.class),
         mock(WebSocketHandler.class), attributes));
      assertNotNull(attributes.get("viewsheetLinkUri"), "the handshake's own attributes");
   }
}
