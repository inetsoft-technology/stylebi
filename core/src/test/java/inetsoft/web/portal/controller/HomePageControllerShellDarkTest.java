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
package inetsoft.web.portal.controller;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.UserEnv;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.util.DataSpace;
import inetsoft.util.ThreadContext;
import inetsoft.web.portal.ShellDarkMode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.servlet.ModelAndView;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The portal, viewer and composer page writes the shell-dark class from the server, so dark
 * styles apply before the first paint. The cookie remembers the user's own choice only, so a server
 * whose users have none never writes it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class HomePageControllerShellDarkTest {
   private static final String MODERN_PROPERTY = "viewsheet.modernVisualization";
   private CustomThemesManager themes;
   private HomePageController controller;
   private MockedStatic<UserEnv> userEnv;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(null);

      DataSpace dataSpace = mock(DataSpace.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.getSecurityProvider()).thenReturn(mock(SecurityProvider.class));
      themes = mock(CustomThemesManager.class);
      when(themes.getScriptThemeCssPath(anyBoolean())).thenReturn("../codemirror-eclipse.css");

      controller = new HomePageController(dataSpace, securityEngine, themes);
      userEnv = mockStatic(UserEnv.class);
   }

   @AfterEach
   void tearDown() {
      userEnv.close();
      SreeEnv.remove("security.enabled");
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, null);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, null);
      SreeEnv.setProperty(MODERN_PROPERTY, null);
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   @Test
   void offWritesNoClassAndNoCookie() {
      MockHttpServletResponse response = new MockHttpServletResponse();
      ModelAndView model = showHomePage(new MockHttpServletRequest(), response);

      assertEquals(Boolean.FALSE, model.getModel().get("shellDark"));
      assertNull(response.getCookie(ShellDarkMode.COOKIE));
      assertEquals("../codemirror-eclipse.css", model.getModel().get("scriptThemeCssPath"));
   }

   @Test
   void onWritesClassAndNoCookie() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletResponse response = new MockHttpServletResponse();
      ModelAndView model = showHomePage(new MockHttpServletRequest(), response);

      assertEquals(Boolean.TRUE, model.getModel().get("shellDark"));
      assertEquals("../codemirror-darcula.css", model.getModel().get("scriptThemeCssPath"));
      assertNull(response.getCookie(ShellDarkMode.COOKIE), "no preference, no cookie");
   }

   @ParameterizedTest(name = "preference {0}, setting {1}")
   @CsvSource({ "dark, false", "light, true" })
   void preferenceRemembered(String preference, String setting) {
      SreeEnv.setProperty("security.enabled", "true");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, setting);
      MockHttpServletRequest request = new MockHttpServletRequest();
      preference(request, preference);
      MockHttpServletResponse response = new MockHttpServletResponse();
      ModelAndView model = showHomePage(request, response);

      assertEquals(ShellDarkMode.DARK.equals(preference), model.getModel().get("shellDark"));
      Cookie cookie = response.getCookie(ShellDarkMode.COOKIE);
      assertNotNull(cookie, "the preference is remembered");
      assertEquals(preference, cookie.getValue(), "cookie value");
      assertTrue(cookie.getMaxAge() > 0, "cookie max-age");
   }

   @Test
   void customThemeSuppressesShellDark() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      when(themes.isCustomThemeApplied()).thenReturn(true);
      MockHttpServletResponse response = new MockHttpServletResponse();
      ModelAndView model = showHomePage(new MockHttpServletRequest(), response);

      assertEquals(Boolean.TRUE, model.getModel().get("customTheme"));
      assertEquals(Boolean.FALSE, model.getModel().get("shellDark"));
      assertNull(response.getCookie(ShellDarkMode.COOKIE));
   }

   // a theme decides before the user's choice, so the choice isn't remembered under it
   @ParameterizedTest
   @ValueSource(strings = { ShellDarkMode.DARK, ShellDarkMode.LIGHT })
   void themeExpiresPreferenceCookie(String preference) {
      SreeEnv.setProperty("security.enabled", "true");
      when(themes.isCustomThemeApplied()).thenReturn(true);
      MockHttpServletRequest request = new MockHttpServletRequest();
      preference(request, preference);
      request.setCookies(new Cookie(ShellDarkMode.COOKIE, preference));
      MockHttpServletResponse response = new MockHttpServletResponse();
      ModelAndView model = showHomePage(request, response);

      assertEquals(Boolean.FALSE, model.getModel().get("shellDark"));
      assertExpired(response);
   }

   // 1 is the value written before the cookie was limited to the user's choice
   @ParameterizedTest
   @ValueSource(strings = { "1", ShellDarkMode.DARK })
   void turningOffExpiresRememberedMode(String value) {
      SreeEnv.setProperty("security.enabled", "true");
      MockHttpServletRequest request = new MockHttpServletRequest();
      preference(request, null);
      request.setCookies(new Cookie(ShellDarkMode.COOKIE, value));
      MockHttpServletResponse response = new MockHttpServletResponse();
      ModelAndView model = showHomePage(request, response);

      assertEquals(Boolean.FALSE, model.getModel().get("shellDark"));
      assertExpired(response);
   }

   // ---- the guest with security off: the cookie is the choice ----

   @ParameterizedTest(name = "{0}, cookie {1}")
   @CsvSource({
      "/app/portal, dark", "/app/portal, light", "/app/composer, dark", "/app/composer, light",
      "/app/viewer/view/global/Dash, dark", "/app/viewer/view/global/Dash, light"
   })
   void guestChoiceIsShownAndKept(String uri, String value) {
      boolean dark = ShellDarkMode.DARK.equals(value);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, !dark + "");
      assertGuestPage(uri, value, dark, false);

      // the lock and a theme decide first, and keep the choice for when they are lifted
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      assertGuestPage(uri, value, !dark, false);
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, null);
      when(themes.isCustomThemeApplied()).thenReturn(true);
      assertGuestPage(uri, value, false, false);
      when(themes.isCustomThemeApplied()).thenReturn(false);
      assertGuestPage(uri, value, dark, false);
   }

   // the built-in administrator signs in and out in the guest's browser; each pair of rows differs
   // only in the security switch
   @ParameterizedTest(name = "security {0}, administrator's choice {1}: cookie {2}")
   @CsvSource({
      "false, ,      kept", "true, ,      expired",
      "false, light, kept", "true, light, light"
   })
   void namedUserPageWithTheGuestsCookie(boolean security, String own, String expected) {
      for(String uri : new String[] { "/app/portal", "/app/composer", "/app/viewer/view/global/D" }) {
         SreeEnv.setProperty("security.enabled", "false");
         assertGuestPage(uri, "dark", true, false);

         SreeEnv.setProperty("security.enabled", security + "");
         MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
         preference(request, own);
         request.setCookies(new Cookie(ShellDarkMode.COOKIE, "dark"));
         MockHttpServletResponse response = new MockHttpServletResponse();
         assertEquals(Boolean.FALSE, controller.showHomePage(request, response, "http://localhost/")
            .getModel().get("shellDark"), "the administrator's own mode");

         if("kept".equals(expected)) {
            assertNull(response.getCookie(ShellDarkMode.COOKIE));
            assertGuestPage(uri, "dark", true, false);
         }
         else if("expired".equals(expected)) {
            assertExpired(response);
         }
         else {
            assertEquals(expected, response.getCookie(ShellDarkMode.COOKIE).getValue());
         }
      }
   }

   // with security off a named user's choice is not put in the guest's cookie, junk is removed
   @Test
   void securityOffNamedUserWritesNoCookie() {
      MockHttpServletRequest request = new MockHttpServletRequest();
      preference(request, "dark");
      MockHttpServletResponse response = new MockHttpServletResponse();
      assertEquals(Boolean.TRUE, showHomePage(request, response).getModel().get("shellDark"));
      assertNull(response.getCookie(ShellDarkMode.COOKIE));

      request.setCookies(new Cookie(ShellDarkMode.COOKIE, "1"));
      showHomePage(request, response);
      assertExpired(response);
   }

   @ParameterizedTest
   @ValueSource(strings = { "/app/portal", "/app/composer", "/app/viewer/view/global/Dash" })
   void guestUnknownValueIsExpired(String uri) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertGuestPage(uri, "x", true, true);
      assertGuestPage(uri, null, true, false);
   }

   @ParameterizedTest
   @ValueSource(strings = { "iframe", "document" })
   void guestFramedViewerFollowsTheChoice(String destination) {
      MockHttpServletRequest request = guestRequest("/app/viewer/view/global/Dash", "dark");
      request.addHeader("Sec-Fetch-Dest", destination);
      MockHttpServletResponse response = new MockHttpServletResponse();
      assertEquals(Boolean.TRUE, controller.showHomePage(request, response, "http://localhost/")
         .getModel().get("shellDark"));
      assertNull(response.getCookie(ShellDarkMode.COOKIE));
   }

   @ParameterizedTest
   @ValueSource(strings = { "dark", "light", "x" })
   void guestEmbedIsLightAndLeavesTheCookieAlone(String value) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertGuestPage("/app/embed/chart/global/Dash/Chart1", value, false, false);
   }

   // security turned on afterwards: the choice left in the browser counts for no one
   @Test
   void securityOnIgnoresTheGuestsChoice() {
      SreeEnv.setProperty("security.enabled", "true");
      assertGuestPage("/app/portal", "dark", false, true);

      MockHttpServletRequest request = new MockHttpServletRequest();
      preference(request, null);
      request.setCookies(new Cookie(ShellDarkMode.COOKIE, "dark"));
      MockHttpServletResponse response = new MockHttpServletResponse();
      assertEquals(Boolean.FALSE, showHomePage(request, response).getModel().get("shellDark"));
      assertExpired(response);

      preference(request, "light");
      response = new MockHttpServletResponse();
      assertEquals(Boolean.FALSE, showHomePage(request, response).getModel().get("shellDark"));
      assertEquals("light", response.getCookie(ShellDarkMode.COOKIE).getValue());
   }

   private void assertGuestPage(String uri, String cookie, boolean dark, boolean expired) {
      MockHttpServletResponse response = new MockHttpServletResponse();
      ModelAndView model =
         controller.showHomePage(guestRequest(uri, cookie), response, "http://localhost:8080/");
      assertEquals(dark, model.getModel().get("shellDark"));

      if(expired) {
         assertExpired(response);
      }
      else {
         assertNull(response.getCookie(ShellDarkMode.COOKIE));
      }
   }

   private static MockHttpServletRequest guestRequest(String uri, String cookie) {
      String org = Organization.getDefaultOrganizationID();
      MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
      request.setUserPrincipal(new SRPrincipal(
         new IdentityID(XPrincipal.ANONYMOUS, org), new IdentityID[0], new String[0], org, 0L));

      if(cookie != null) {
         request.setCookies(new Cookie(ShellDarkMode.COOKIE, cookie));
      }

      return request;
   }

   // An embed page lives inside a customer's own page: it renders light, and it never shows the
   // shell mode, so it leaves the remembered mode (login page, workspace chooser) alone. The user
   // chose dark, which a portal page would remember.
   @Test
   void embedRendersLightAndLeavesTheCookieAlone() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletRequest request = new MockHttpServletRequest();
      preference(request, ShellDarkMode.DARK);
      request.setRequestURI("/app/embed/chart/global/Dash/Chart1");
      MockHttpServletResponse response = new MockHttpServletResponse();
      ModelAndView model = controller.showHomePage(request, response, "http://localhost:8080/");

      assertEquals(Boolean.FALSE, model.getModel().get("shellDark"));
      assertEquals("../codemirror-eclipse.css", model.getModel().get("scriptThemeCssPath"));
      assertNull(response.getCookie(ShellDarkMode.COOKIE));
   }

   // an embed that resolves light (e.g. another principal) must not expire a dark user's cookie,
   // nor the 1 of an earlier version
   @ParameterizedTest
   @ValueSource(strings = { ShellDarkMode.DARK, "1" })
   void embedDoesNotExpireRememberedDark(String value) {
      MockHttpServletRequest request = new MockHttpServletRequest();
      request.setRequestURI("/app/embed/chart/global/Dash/Chart1");
      request.setCookies(new Cookie(ShellDarkMode.COOKIE, value));
      MockHttpServletResponse response = new MockHttpServletResponse();
      controller.showHomePage(request, response, "http://localhost:8080/");

      assertNull(response.getCookie(ShellDarkMode.COOKIE));
   }

   @Test
   void embedUnderAContextPathRendersLight() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletRequest request = new MockHttpServletRequest();
      preference(request, ShellDarkMode.DARK);
      request.setContextPath("/sree");
      request.setRequestURI("/sree/app/embed/chart/global/Dash/Chart1");
      ModelAndView model = controller.showHomePage(request, new MockHttpServletResponse(),
                                                   "http://localhost:8080/sree/");

      assertEquals(Boolean.FALSE, model.getModel().get("shellDark"));
   }

   // the cool canvas keys off body.viz-shell: the page writes it, so it is there before the
   // portal model arrives; Classic and embed pages never get it
   @Test
   void modernLookWritesVizShellWithThePage() {
      SreeEnv.setProperty(MODERN_PROPERTY, "true");
      ModelAndView model = showHomePage(new MockHttpServletRequest(),
                                        new MockHttpServletResponse());

      assertEquals(Boolean.TRUE, model.getModel().get("vizShell"));
   }

   @Test
   void classicLookWritesNoVizShell() {
      SreeEnv.setProperty(MODERN_PROPERTY, "false");
      ModelAndView model = showHomePage(new MockHttpServletRequest(),
                                        new MockHttpServletResponse());

      assertEquals(Boolean.FALSE, model.getModel().get("vizShell"));
   }

   @Test
   void embedWritesNoVizShell() {
      SreeEnv.setProperty(MODERN_PROPERTY, "true");
      MockHttpServletRequest request = new MockHttpServletRequest();
      request.setRequestURI("/app/embed/chart/global/Dash/Chart1");
      ModelAndView model = controller.showHomePage(request, new MockHttpServletResponse(),
                                                   "http://localhost:8080/");

      assertEquals(Boolean.FALSE, model.getModel().get("vizShell"));
   }

   private void preference(MockHttpServletRequest request, String value) {
      String org = Organization.getDefaultOrganizationID();
      request.setUserPrincipal(
         new SRPrincipal(new IdentityID("alice", org), new IdentityID[0], new String[0], org, 1L));
      userEnv.when(() -> UserEnv.getProperty(any(Principal.class),
                                             eq(ShellDarkMode.USER_PREFERENCE)))
         .thenReturn(value);
   }

   private static void assertExpired(MockHttpServletResponse response) {
      Cookie cookie = response.getCookie(ShellDarkMode.COOKIE);
      assertNotNull(cookie, "portal expiry: the cookie is sent");
      assertEquals(0, cookie.getMaxAge(), "portal expiry: max-age");
   }

   private ModelAndView showHomePage(MockHttpServletRequest request,
                                     MockHttpServletResponse response)
   {
      request.setRequestURI("/app/portal");
      return controller.showHomePage(request, response, "http://localhost:8080/");
   }
}
