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
import inetsoft.sree.portal.PortalCustomCss;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.util.DataSpace;
import inetsoft.util.ThreadContext;
import inetsoft.web.portal.CustomCssSource;
import inetsoft.web.portal.ShellDarkMode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.servlet.ModelAndView;

import java.security.Principal;
import java.util.*;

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
   private static final String ORG = "org1";
   private CustomThemesManager themes;
   private SecurityEngine securityEngine;
   private HomePageController controller;
   private MockedStatic<UserEnv> userEnv;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(null);

      DataSpace dataSpace = mock(DataSpace.class);
      securityEngine = mock(SecurityEngine.class);
      when(securityEngine.getSecurityProvider()).thenReturn(mock(SecurityProvider.class));
      themes = mock(CustomThemesManager.class);
      when(themes.getScriptThemeCssPath(anyBoolean())).thenReturn("../codemirror-eclipse.css");

      controller = new HomePageController(new PortalCustomCss(dataSpace), securityEngine, themes);
      userEnv = mockStatic(UserEnv.class);
   }

   @AfterEach
   void tearDown() {
      userEnv.close();
      CustomCssSource.removeAll(ORG);
      SreeEnv.setProperty("portal.additional.scripts", null);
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

   // ---- Custom CSS ----

   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void customCssIsLightWithoutBeingATheme(CustomCssSource source) {
      for(String uri : new String[] { "/app/portal", "/app/composer", "/app/viewer/view/global/D" }) {
         // the default, the locked default and the user's own choice
         for(String why : new String[] { "default", "locked", "chosen" }) {
            SreeEnv.setProperty(ShellDarkMode.PROPERTY, !"chosen".equals(why) + "");
            SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "locked".equals(why) + "");
            MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
            preference(request, "chosen".equals(why) ? ShellDarkMode.DARK : null);

            assertPage(true, showStart(request));
            source.add();
            assertPage(false, showStart(request));
            CustomCssSource.removeAll();
            assertPage(true, showStart(request));
         }
      }
   }

   // the choice isn't touched, so it applies again without the Custom CSS
   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void customCssKeepsTheChoice(CustomCssSource source) {
      SreeEnv.setProperty("security.enabled", "true");
      MockHttpServletRequest request = new MockHttpServletRequest();
      preference(request, ShellDarkMode.DARK);
      request.setCookies(new Cookie(ShellDarkMode.COOKIE, ShellDarkMode.DARK));

      source.add();
      MockHttpServletResponse response = new MockHttpServletResponse();
      assertPage(false, startController().showHomePage(request, response, "http://localhost/"));
      // the hint for the login page, as under a theme
      assertExpired(response);

      CustomCssSource.removeAll();
      request.setCookies();
      response = new MockHttpServletResponse();
      assertPage(true, startController().showHomePage(request, response, "http://localhost/"));
      assertEquals(ShellDarkMode.DARK, response.getCookie(ShellDarkMode.COOKIE).getValue());
      userEnv.verify(() -> UserEnv.setProperty(any(), any(), any()), never());
   }

   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void customCssKeepsTheGuestsCookie(CustomCssSource source) {
      for(String uri : new String[] { "/app/portal", "/app/composer", "/app/viewer/view/global/D" }) {
         for(String value : new String[] { ShellDarkMode.DARK, ShellDarkMode.LIGHT }) {
            boolean dark = ShellDarkMode.DARK.equals(value);
            SreeEnv.setProperty(ShellDarkMode.PROPERTY, !dark + "");

            source.add();
            controller = startController();
            assertGuestPage(uri, value, false, false);
            assertGuestPage(uri, "x", false, true);

            CustomCssSource.removeAll();
            assertGuestPage(uri, value, dark, false);
         }
      }

      // the built-in administrator in the guest's browser
      source.add();
      controller = startController();
      MockHttpServletRequest request = new MockHttpServletRequest();
      preference(request, ShellDarkMode.DARK);
      request.setCookies(new Cookie(ShellDarkMode.COOKIE, ShellDarkMode.DARK));
      MockHttpServletResponse response = new MockHttpServletResponse();
      assertPage(false, showHomePage(request, response));
      assertNull(response.getCookie(ShellDarkMode.COOKIE));
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void customCssAndTheme(boolean customCss) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      if(customCss) {
         CustomCssSource.CUSTOM_CSS.add();
      }

      assertPage(!customCss, showStart(new MockHttpServletRequest()));
      when(themes.isCustomThemeApplied()).thenReturn(true);
      Map<String, Object> model = showStart(new MockHttpServletRequest()).getModel();
      assertEquals(Boolean.TRUE, model.get("customTheme"));
      assertEquals(Boolean.FALSE, model.get("shellDark"));
   }

   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void customCssLeavesAnEmbedAlone(CustomCssSource source) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      String uri = "/app/embed/chart/global/Dash/Chart1";

      for(String value : new String[] { "dark", "light", "x" }) {
         controller = startController();
         assertGuestPage(uri, value, false, false);
         source.add();
         controller = startController();
         assertGuestPage(uri, value, false, false);
         CustomCssSource.removeAll();
      }
   }

   // the property's links come first and in order, a relative one is resolved
   @Test
   void customFilesAreLinkedAsBefore() {
      SreeEnv.setProperty("portal.customCss", "custom/site.css");
      SreeEnv.setProperty("portal.additional.styles", " z.css, ,https://cdn.example.com/a.css,");
      SreeEnv.setProperty("portal.additional.scripts", "z.js,https://cdn.example.com/a.js, ");

      for(String file : new String[] { "one.css", "TWO.CSS", "one.js", "TWO.JS", "a.css.map" }) {
         CustomCssSource.addFile("web-assets", file);
      }

      CustomCssSource.addFile("web-assets/x.css/deep", "three.css");
      CustomCssSource.addFile("web-assets/x.css/deep", "three.js");
      Map<String, Object> model = showStart(new MockHttpServletRequest()).getModel();

      assertEquals("custom/site.css", model.get("customCss"));
      String link = "http://localhost:8080/";
      assertLinks(model, "additionalStyles",
                  List.of(link + "z.css", "https://cdn.example.com/a.css"),
                  Set.of(link + "one.css", link + "TWO.CSS", link + "x.css/deep/three.css"));
      assertLinks(model, "additionalScripts",
                  List.of(link + "z.js", "https://cdn.example.com/a.js"),
                  Set.of(link + "one.js", link + "TWO.JS", link + "x.css/deep/three.js"));
   }

   // the page is light exactly when it links a custom style sheet, and the shared check that the
   // other pages and dashboards use gives the same answer for the user's organization
   @Test
   void detectedIsLinked() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      String orgCss = CustomCssSource.orgProperty(ORG, CustomCssSource.CUSTOM_CSS_PROPERTY);
      String orgStyles = CustomCssSource.orgProperty(ORG, CustomCssSource.STYLES_PROPERTY);
      Set<Boolean> answers = new HashSet<>();

      for(String[] css : new String[][] { { null, null }, { "a.css", null }, { " ", null },
                                          { null, "a.css" }, { "a.css", "" }, { "", "a.css" } })
      {
         for(String[] styles : new String[][] { { null, null }, { "b.css", null }, { " ,", null },
                                                { null, "b.css" }, { "b.css", "," } })
         {
            for(String file : new String[] { null, "a.js", "a.css.map", "A.CSS", "x.css/a.txt",
                                             "x.css/a.css" })
            {
               CustomCssSource.removeAll(ORG);
               SreeEnv.setProperty(CustomCssSource.CUSTOM_CSS_PROPERTY, css[0]);
               SreeEnv.setProperty(orgCss, css[1]);
               SreeEnv.setProperty(CustomCssSource.STYLES_PROPERTY, styles[0]);
               SreeEnv.setProperty(orgStyles, styles[1]);

               if(file != null) {
                  int index = file.indexOf('/');
                  CustomCssSource.addFile(index < 0 ? "web-assets" : "web-assets/x.css",
                                          file.substring(index + 1));
               }

               PortalCustomCss customCss = new PortalCustomCss(DataSpace.getDataSpace());
               controller = new HomePageController(customCss, securityEngine, themes);
               String row = Arrays.toString(css) + Arrays.toString(styles) + file;

               for(String org : new String[] { ORG, "org2" }) {
                  answers.add(assertDetectedIsLinked(customCss, org, row + org));
               }
            }
         }
      }

      assertEquals(Set.of(true, false), answers, "the table has both answers");
   }

   // the folder is looked up when the controller is created: created later it isn't linked
   @Test
   void detectedIsLinkedWhenTheFolderChanges() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      PortalCustomCss customCss = new PortalCustomCss(DataSpace.getDataSpace());
      controller = new HomePageController(customCss, securityEngine, themes);
      assertFalse(assertDetectedIsLinked(customCss, ORG, "no folder"));
      CustomCssSource.WEB_ASSETS.add();
      assertFalse(assertDetectedIsLinked(customCss, ORG, "created after start"));

      controller = new HomePageController(customCss, securityEngine, themes);
      assertTrue(assertDetectedIsLinked(customCss, ORG, "restarted"));
      DataSpace.getDataSpace().delete("web-assets", "site.css");
      assertFalse(assertDetectedIsLinked(customCss, ORG, "file deleted"));
      CustomCssSource.addFile("web-assets/sub", "a.css");
      assertTrue(assertDetectedIsLinked(customCss, ORG, "nested file added"));
      DataSpace.getDataSpace().delete(null, "web-assets");
      assertFalse(assertDetectedIsLinked(customCss, ORG, "folder deleted"));
      CustomCssSource.WEB_ASSETS.add();
      assertTrue(assertDetectedIsLinked(customCss, ORG, "created again"));
   }

   private boolean assertDetectedIsLinked(PortalCustomCss customCss, String org, String row) {
      SRPrincipal principal = new SRPrincipal(
         new IdentityID("alice", org), new IdentityID[0], new String[0], org, 1L);
      MockHttpServletRequest request = new MockHttpServletRequest();
      request.setUserPrincipal(principal);
      ThreadContext.setContextPrincipal(principal);

      try {
         Map<String, Object> model =
            showHomePage(request, new MockHttpServletResponse()).getModel();
         String css = (String) model.get("customCss");
         // the template links it when it isn't blank
         boolean linked = css != null && !css.isBlank() ||
            !((List<?>) model.get("additionalStyles")).isEmpty();
         assertEquals(!linked, model.get("shellDark"), row);
         assertEquals(linked, customCss.isPresent(), row);
         assertEquals(linked, customCss.isPresent(org), row);
         return linked;
      }
      finally {
         ThreadContext.setContextPrincipal(null);
      }
   }

   private static void assertLinks(Map<String, Object> model, String key, List<String> first,
                                   Set<String> files)
   {
      List<?> links = (List<?>) model.get(key);
      assertEquals(first, links.subList(0, first.size()), key);
      assertEquals(files, new HashSet<>(links.subList(first.size(), links.size())), key);
      assertEquals(first.size() + files.size(), links.size(), key);
   }

   private static void assertPage(boolean dark, ModelAndView model) {
      assertEquals(dark, model.getModel().get("shellDark"));
      assertEquals(Boolean.FALSE, model.getModel().get("customTheme"));
      assertEquals(dark ? "../codemirror-darcula.css" : "../codemirror-eclipse.css",
                   model.getModel().get("scriptThemeCssPath"));
   }

   /** The controller of a server that has just started, with the context's data space. */
   private HomePageController startController() {
      return new HomePageController(new PortalCustomCss(DataSpace.getDataSpace()), securityEngine,
                                    themes);
   }

   private ModelAndView showStart(MockHttpServletRequest request) {
      return startController().showHomePage(request, new MockHttpServletResponse(),
                                            "http://localhost:8080/");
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
