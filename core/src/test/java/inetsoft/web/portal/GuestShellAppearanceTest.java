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
package inetsoft.web.portal;

import inetsoft.sree.ClientInfo;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.UserEnv;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.viewsheet.internal.FollowPortal;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.web.RequestAttributeHandshakeInterceptor;
import inetsoft.web.admin.server.NodeProtectionService;
import inetsoft.web.session.IgniteSessionRepository;
import jakarta.servlet.http.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.mock.web.*;
import org.springframework.session.web.http.HeaderHttpSessionIdResolver;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.socket.WebSocketHandler;

import java.io.*;
import java.security.Principal;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The guest's shell appearance with security off, from the WebSocket handshake to the theme of a
 * Follow portal dashboard, which is resolved with a principal and no request. The sessions are
 * those of the real session repository and its servlet filter, so the writer and the reader of the
 * copy are tested together.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  GuestShellAppearanceTest.ThemesConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GuestShellAppearanceTest {
   @Configuration
   static class ThemesConfiguration {
      @Bean
      CustomThemesManager customThemesManager() {
         return THEMES;
      }
   }

   private static final CustomThemesManager THEMES = mock(CustomThemesManager.class);
   private static final String ORG = Organization.getDefaultOrganizationID();
   private static final String OTHER_ORG = "org2";

   private IgniteSessionRepository repository;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(null);
      when(THEMES.isCustomThemeApplied()).thenReturn(false);
      repository = new IgniteSessionRepository(
         mock(SecurityEngine.class), mock(AuthenticationService.class),
         mock(NodeProtectionService.class), Cluster.getInstance());
      repository.afterPropertiesSet();
   }

   @AfterEach
   void tearDown() throws Exception {
      repository.destroy();
      CustomCssSource.removeAll(ORG, OTHER_ORG);
      SreeEnv.remove("security.enabled");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, null);
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, null);
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   // theme, lock, choice, default, in that order
   @ParameterizedTest(name = "theme {0}, lock {1}, cookie {2}, default dark {3}")
   @CsvSource({
      "false, false, dark,  false, true",
      "false, false, light, true,  false",
      "false, false, x,     true,  true",
      "false, false, x,     false, false",
      "false, false, ,      true,  true",
      "false, true,  dark,  false, false",
      "false, true,  light, true,  true",
      "true,  false, dark,  true,  false"
   })
   void followDashboardMatchesThePage(boolean themed, boolean locked, String cookie,
                                      boolean defaultDark, boolean dark) throws Exception
   {
      when(THEMES.isCustomThemeApplied()).thenReturn(themed);
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, locked + "");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, defaultDark + "");
      Browser browser = new Browser(cookie);
      browser.handshake();

      assertEquals(dark, ShellDarkMode.resolve(
         browser.request(), browser.principal, themed).dark(), "page");
      assertEquals(mark(dark), FollowPortal.effectiveMark(browser.principal), "dashboard");
   }

   // light with Custom CSS for the guest, a named user and no user; the copy of the guest's choice
   // is kept, so the same open is dark again without it
   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void followDashboardIsLightWithCustomCss(CustomCssSource source) throws Exception {
      Browser browser = new Browser("dark");
      browser.handshake();
      assertCustomCssIsLight(source, browser.principal);

      SRPrincipal alice = principal("alice", browser.sessionId);
      UserEnv.setProperty(alice, ShellDarkMode.USER_PREFERENCE, ShellDarkMode.DARK);

      try {
         assertCustomCssIsLight(source, alice);
         assertEquals(ShellDarkMode.DARK,
                      UserEnv.getProperty(alice, ShellDarkMode.USER_PREFERENCE), "kept");
      }
      finally {
         UserEnv.setProperty(alice, ShellDarkMode.USER_PREFERENCE, null);
      }

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertCustomCssIsLight(source, null);
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      assertCustomCssIsLight(source, alice);
   }

   private static void assertCustomCssIsLight(CustomCssSource source, Principal user) {
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMark(user));
      source.add();
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(user));
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMarkOfUser(user));
      CustomCssSource.removeAll();
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMark(user));
   }

   // the organization of the thread, as for a theme; a restore reads the user's own
   @Test
   void customCssOfAnOrganization() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      Principal member = new SRPrincipal(
         new IdentityID("bob", OTHER_ORG), new IdentityID[0], new String[0], OTHER_ORG, 1L);
      Principal alice = principal("alice", "s1");
      ThreadContext.setContextPrincipal(alice);
      String property = CustomCssSource.CUSTOM_CSS_PROPERTY;
      SreeEnv.setProperty(CustomCssSource.orgProperty(OTHER_ORG, property), "a.css");
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMark(member));
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMarkOfUser(member));
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMarkOfUser(alice));

      SreeEnv.setProperty(CustomCssSource.orgProperty(OTHER_ORG, property), null);
      SreeEnv.setProperty(CustomCssSource.orgProperty(ORG, property), "a.css");
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(member));
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMarkOfUser(member));
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMarkOfUser(alice));
   }

   @Test
   void twoBrowsersKeepTheirOwnChoice() throws Exception {
      Browser first = new Browser("dark");
      Browser second = new Browser("light");
      first.handshake();
      second.handshake();
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMark(first.principal));
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(second.principal));

      first.save(ShellDarkMode.LIGHT);
      second.save(ShellDarkMode.DARK);
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(first.principal));
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMark(second.principal));
   }

   // saving Default, or a handshake without the cookie, removes the copy
   @Test
   void copyIsRemovedWithTheChoice() throws Exception {
      Browser browser = new Browser("dark");
      browser.handshake();
      browser.save(null);
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(browser.principal));

      browser.handshake();
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMark(browser.principal));
      browser.cookie = null;
      browser.handshake();
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(browser.principal));
   }

   // a runtime that is moved to another node or restored has a plain principal parsed from XML
   @Test
   void restoredPrincipalFindsTheChoice() throws Exception {
      Browser browser = new Browser("dark");
      browser.handshake();
      StringWriter xml = new StringWriter();
      PrintWriter writer = new PrintWriter(xml);
      browser.principal.writeXML(writer);
      writer.flush();
      SRPrincipal restored = new SRPrincipal();
      restored.parseXML(Tool.parseXML(new StringReader(xml.toString())).getDocumentElement());

      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMarkOfUser(restored));
   }

   @Test
   void withoutASessionTheDefaultDecides() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      for(String session : new String[] { null, "unknown" }) {
         assertEquals(VizMark.MODERN_DARK,
                      FollowPortal.effectiveMark(principal(XPrincipal.ANONYMOUS, session)));
      }

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      assertEquals(VizMark.MODERN_LIGHT,
                   FollowPortal.effectiveMark(principal(XPrincipal.ANONYMOUS, "unknown")));
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(null));
   }

   // security turned on: neither the guest nor a named user of the same session gets the choice
   @Test
   void securityOnIgnoresTheCopy() throws Exception {
      Browser browser = new Browser("dark");
      browser.handshake();
      SRPrincipal alice = principal("alice", browser.sessionId);
      assertEquals(VizMark.MODERN_DARK, FollowPortal.effectiveMark(browser.principal), "control");
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(alice), "a named user");

      SreeEnv.setProperty("security.enabled", "true");
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(browser.principal));
      assertEquals(VizMark.MODERN_LIGHT, FollowPortal.effectiveMark(alice));
   }

   // the real store: a value in the file all guests share decides nothing for them
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void sharedGuestFileDecidesNothing(boolean security) {
      SRPrincipal guest = principal(XPrincipal.ANONYMOUS, "s1");
      SreeEnv.setProperty("security.enabled", security + "");
      UserEnv.setProperty(guest, ShellDarkMode.USER_PREFERENCE, ShellDarkMode.DARK);

      try {
         assertEquals(ShellDarkMode.DARK,
                      UserEnv.getProperty(guest, ShellDarkMode.USER_PREFERENCE), "premise");
         assertNull(ShellDarkMode.getUserChoice(guest));
         assertFalse(ShellDarkMode.isDark(guest, false));
         assertFalse(ShellDarkMode.resolve(new MockHttpServletRequest(), guest, false).dark());
      }
      finally {
         UserEnv.setProperty(guest, ShellDarkMode.USER_PREFERENCE, null);
      }
   }

   private static VizMark mark(boolean dark) {
      return dark ? VizMark.MODERN_DARK : VizMark.MODERN_LIGHT;
   }

   private static SRPrincipal principal(String name, String session) {
      return new DestinationUserNameProviderPrincipal(
         new ClientInfo(new IdentityID(name, ORG), "127.0.0.1", session), new IdentityID[0],
         new String[0], ORG, 0L);
   }

   private interface Action {
      void run(HttpServletRequest request) throws Exception;
   }

   /** A browser of the guest: its cookie, its HTTP session and the principal of that session. */
   private final class Browser {
      Browser(String cookie) throws Exception {
         this.cookie = cookie;
         send(request -> sessionId = request.getSession(true).getId());
         principal = principal(XPrincipal.ANONYMOUS, sessionId);
      }

      void handshake() throws Exception {
         send(request -> assertTrue(new RequestAttributeHandshakeInterceptor().beforeHandshake(
            new ServletServerHttpRequest(request), mock(ServerHttpResponse.class),
            mock(WebSocketHandler.class), new HashMap<>())));
      }

      void save(String choice) throws Exception {
         send(request -> ShellDarkMode.saveBrowserChoice(request, choice));
      }

      MockHttpServletRequest request() {
         MockHttpServletRequest request = new MockHttpServletRequest();
         request.setUserPrincipal(principal);

         if(cookie != null) {
            request.setCookies(new Cookie(ShellDarkMode.COOKIE, cookie));
         }

         if(sessionId != null) {
            request.addHeader("X-Auth-Token", sessionId);
         }

         return request;
      }

      private void send(Action action) throws Exception {
         SessionRepositoryFilter<?> filter = new SessionRepositoryFilter<>(repository);
         filter.setHttpSessionIdResolver(HeaderHttpSessionIdResolver.xAuthToken());
         filter.doFilter(request(), new MockHttpServletResponse(), new MockFilterChain(
            new HttpServlet() {
               @Override
               protected void service(HttpServletRequest request, HttpServletResponse response)
                  throws IOException
               {
                  try {
                     action.run(request);
                  }
                  catch(Exception e) {
                     throw new IOException(e);
                  }
               }
            }));
      }

      private String cookie;
      private String sessionId;
      private SRPrincipal principal;
   }
}
