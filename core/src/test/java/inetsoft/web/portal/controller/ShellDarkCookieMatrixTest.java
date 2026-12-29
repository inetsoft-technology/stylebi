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

import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.*;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.PortalCustomCss;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.util.DataSpace;
import inetsoft.util.ThreadContext;
import inetsoft.web.portal.CustomCssSource;
import inetsoft.web.portal.ShellDarkMode;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.ModelAndView;

import java.security.Principal;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The portal, the workspace chooser (/) and the login page agree on the shell mode: a browser loads
 * the portal once, then the chooser and the login page with the cookies of that load, before and
 * after the setting is flipped. The setting is stored for the organization, with the opposite site
 * value, so a page that reads the wrong one is seen.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ShellDarkCookieMatrixTest {
   private static final String DEFAULT_ORG = Organization.getDefaultOrganizationID();
   private static final String ORG = "org1";
   private static final String LINK_URI = "http://localhost/";
   private static final String LEGACY_DARK = "1";

   private MockedStatic<SUtil> sUtilStatic;
   private MockedStatic<CustomThemesManager> customThemesStatic;
   private MockedStatic<SecurityEngine> securityEngineStatic;
   private MockedStatic<LicenseManager> licenseManagerStatic;
   private MockedStatic<UserEnv> userEnv;
   private CustomThemesManager themes;
   private SecurityProvider provider;
   private HomePageController homePageController;
   private LoginController loginController;
   private Principal savedPrincipal;
   private final Map<String, String> savedProperties = new HashMap<>();
   private final List<String> themeOrgs = new ArrayList<>();

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(null);

      for(String name : new String[] { ShellDarkMode.PROPERTY, orgProperty(DEFAULT_ORG),
                                       orgProperty(ORG) })
      {
         savedProperties.put(name, SreeEnv.getProperty(name, false, false));
      }

      sUtilStatic = mockStatic(SUtil.class, CALLS_REAL_METHODS);

      themes = mock(CustomThemesManager.class);
      when(themes.getScriptThemeCssPath(anyBoolean())).thenReturn("../codemirror-eclipse.css");
      selectedTheme(Map.of());
      customThemesStatic = mockStatic(CustomThemesManager.class);
      customThemesStatic.when(CustomThemesManager::getManager).thenReturn(themes);

      provider = mock(SecurityProvider.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.getSecurityProvider()).thenReturn(provider);
      when(securityEngine.isSecurityEnabled()).thenReturn(true);
      when(securityEngine.getOrganizations()).thenReturn(new String[] { DEFAULT_ORG, ORG });
      securityEngineStatic = mockStatic(SecurityEngine.class, CALLS_REAL_METHODS);
      securityEngineStatic.when(SecurityEngine::getSecurity).thenReturn(securityEngine);
      licenseManagerStatic = mockStatic(LicenseManager.class, CALLS_REAL_METHODS);
      licenseManagerStatic.when(LicenseManager::isEnterprise).thenReturn(true);
      userEnv = mockStatic(UserEnv.class);

      homePageController = new HomePageController(
         new PortalCustomCss(mock(DataSpace.class)), securityEngine, themes);
      loginController =
         new LoginController(securityEngine, themes, mock(PortalThemesManager.class));
   }

   @AfterEach
   void tearDown() {
      userEnv.close();
      licenseManagerStatic.close();
      securityEngineStatic.close();
      customThemesStatic.close();
      sUtilStatic.close();
      savedProperties.forEach(SreeEnv::setProperty);
      CustomCssSource.removeAll(DEFAULT_ORG, ORG);
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   /**
    * How the server is shared, with the host the browser uses and the organization of the user.
    */
   enum Tenancy {
      SINGLE("single-tenant", false, "localhost", DEFAULT_ORG),
      HOST_NAMES_ORG("multi-tenant, the host names the org", true, ORG + ".example.com", ORG),
      // the known limit: without a preference the chooser and the login page show the site value
      NO_ORG_SITE_VALUE("multi-tenant, the host names no org: the site value", true,
                        "www.example.com", ORG);

      Tenancy(String label, boolean multiTenant, String host, String org) {
         this.label = label;
         this.multiTenant = multiTenant;
         this.host = host;
         this.org = org;
      }

      final String label;
      final boolean multiTenant;
      final String host;
      final String org;
   }

   record Row(Tenancy tenancy, boolean on, String preference) {
      @Override
      public String toString() {
         return tenancy.label + ", principal of " + tenancy.org + ", setting " +
            (on ? "on" : "off") + ", preference " + preference;
      }
   }

   static Stream<Row> rows() {
      List<Row> rows = new ArrayList<>();

      for(Tenancy tenancy : Tenancy.values()) {
         for(boolean on : new boolean[] { true, false }) {
            for(String preference : new String[] { null, ShellDarkMode.DARK, ShellDarkMode.LIGHT }) {
               rows.add(new Row(tenancy, on, preference));
            }
         }
      }

      return rows.stream();
   }

   // On a host that names no organization the dark decision of the chooser and the login page reads
   // the site key, while their theme check reads the theme of the default organization.
   @ParameterizedTest(name = "{0}")
   @MethodSource("rows")
   void loginMatchesPortal(Row row) throws Exception {
      Tenancy tenancy = row.tenancy();
      boolean noOrg = tenancy == Tenancy.NO_ORG_SITE_VALUE;
      prepare(tenancy, row.preference());
      setting(tenancy.org, row.on(), !row.on());
      List<Executable> legs = new ArrayList<>();

      Browser browser = new Browser(tenancy);
      boolean portal = browser.portal();
      boolean expected = expected(row.preference(), noOrg ? !row.on() : row.on());
      addLeg(legs, "initial portal", expected(row.preference(), row.on()), portal);
      addLeg(legs, "initial chooser", noOrg ? expected : portal, browser.chooser());
      addLeg(legs, "initial login", noOrg ? expected : portal, browser.login());

      // the setting changes and this browser doesn't load the portal again
      setting(tenancy.org, !row.on(), noOrg ? row.on() : !row.on());
      boolean freshPortal = new Browser(tenancy).portal();
      boolean flipped = expected(row.preference(), noOrg ? row.on() : !row.on());
      addLeg(legs, "flip portal", expected(row.preference(), !row.on()), freshPortal);
      addLeg(legs, "flip chooser", noOrg ? flipped : freshPortal, browser.chooser());
      addLeg(legs, "flip login", noOrg ? flipped : freshPortal, browser.login());

      assertAll(row.toString(), legs);
   }

   // The twin is the row "multi-tenant, the host names the org, principal of org1, setting off,
   // preference null" above. It has the same site value, so only the org-scoped key differs.
   @Test
   @DisplayName("control: the site key only, twin of multi-tenant, the host names the org, " +
      "principal of org1, setting off, preference null")
   void siteKeyOnlyDiffersFromItsOrganizationTwin() throws Exception {
      prepare(Tenancy.HOST_NAMES_ORG, null);
      setting(ORG, false, true);
      Browser twin = new Browser(Tenancy.HOST_NAMES_ORG);
      twin.portal();
      boolean twinChooser = twin.chooser();
      boolean twinLogin = twin.login();

      SreeEnv.setProperty(orgProperty(ORG), null);
      Browser control = new Browser(Tenancy.HOST_NAMES_ORG);
      control.portal();
      boolean controlChooser = control.chooser();
      boolean controlLogin = control.login();

      assertAll(
         () -> assertFalse(twinChooser, "org-scoped twin, initial chooser"),
         () -> assertFalse(twinLogin, "org-scoped twin, initial login"),
         () -> assertTrue(controlChooser, "site key only, initial chooser"),
         () -> assertTrue(controlLogin, "site key only, initial login"));
   }

   // A signed-in user (principal of org1) opens the chooser on a host that names no organization.
   // The dark decision reads the site key, but the theme check reads the user's organization. The
   // other organizations have a theme, so a check of one of them would turn the page light.
   @ParameterizedTest(name = "multi-tenant, the host names no org, principal of org1, " +
      "org default dark {0}, site value the opposite, no preference")
   @ValueSource(booleans = { true, false })
   void signedInChooserShowsTheSiteValue(boolean orgDark) {
      prepare(Tenancy.NO_ORG_SITE_VALUE, null);
      setting(ORG, orgDark, !orgDark);
      selectedTheme(Map.of(ORG, "default", DEFAULT_ORG, "corporate"));
      Browser browser = new Browser(Tenancy.NO_ORG_SITE_VALUE);
      boolean portal = browser.portal();
      themeOrgs.clear();
      boolean chooser = browser.signedInChooser();

      assertAll(
         () -> assertEquals(orgDark, portal, "initial portal"),
         () -> assertEquals(List.of(ORG), themeOrgs, "organization of the chooser's theme check"),
         () -> assertEquals(!orgDark, chooser, "initial chooser"));
   }

   @Test
   @DisplayName("theme that both checks see: multi-tenant, the host names the org, " +
      "principal of org1, setting on, preference dark")
   void themeSeenByBothChecks() throws Exception {
      prepare(Tenancy.HOST_NAMES_ORG, ShellDarkMode.DARK);
      setting(ORG, true, false);
      when(themes.isCustomThemeApplied()).thenReturn(true);
      selectedTheme(Map.of(ORG, "corporate"));

      Browser noCookie = new Browser(Tenancy.HOST_NAMES_ORG);
      boolean noCookiePortal = noCookie.portal();

      Browser browser = new Browser(Tenancy.HOST_NAMES_ORG, ShellDarkMode.DARK);
      boolean chooserBefore = browser.chooser();
      boolean loginBefore = browser.login();
      boolean portal = browser.portal();
      boolean chooser = browser.chooser();
      boolean login = browser.login();

      assertAll(
         () -> assertFalse(noCookiePortal, "portal without a cookie"),
         () -> assertNull(noCookie.lastCookie, "portal without a cookie writes none"),
         () -> assertFalse(chooserBefore, "initial chooser, before the portal load"),
         () -> assertFalse(loginBefore, "initial login, before the portal load"),
         () -> assertFalse(portal, "initial portal"),
         () -> assertExpired(browser),
         () -> assertFalse(chooser, "initial chooser"),
         () -> assertFalse(login, "initial login"));
   }

   @ParameterizedTest
   @EnumSource(Tenancy.class)
   @DisplayName("custom CSS of the site: light everywhere, and the choice is back without it")
   void customCssOfTheSite(Tenancy tenancy) throws Exception {
      prepare(tenancy, ShellDarkMode.DARK);
      setting(tenancy.org, true, true);
      Browser browser = new Browser(tenancy, ShellDarkMode.DARK);
      assertPages(browser, true, true);

      // the page's own check has a mock data space, so a property and not the folder
      for(CustomCssSource source : new CustomCssSource[] { CustomCssSource.CUSTOM_CSS,
                                                           CustomCssSource.ADDITIONAL_STYLES })
      {
         source.add();
         assertPages(browser, false, false);
         assertExpired(browser);
         CustomCssSource.removeAll();
         assertPages(browser, true, true);
         assertEquals(ShellDarkMode.DARK, browser.lastCookie.getValue());
      }
   }

   // on a host that names no organization the check reads the site value, as the default does
   @ParameterizedTest
   @EnumSource(Tenancy.class)
   @DisplayName("custom CSS of the user's organization only")
   void customCssOfTheOrganization(Tenancy tenancy) throws Exception {
      prepare(tenancy, null);
      setting(tenancy.org, true, true);
      String property =
         CustomCssSource.orgProperty(tenancy.org, CustomCssSource.CUSTOM_CSS_PROPERTY);
      SreeEnv.setProperty(property, "a.css");
      assertPages(new Browser(tenancy), false, tenancy == Tenancy.NO_ORG_SITE_VALUE);

      // the organization's blank value hides the site's
      SreeEnv.setProperty(property, " ");
      SreeEnv.setProperty(CustomCssSource.CUSTOM_CSS_PROPERTY, "a.css");
      assertPages(new Browser(tenancy), true, tenancy != Tenancy.NO_ORG_SITE_VALUE);
   }

   private static void assertPages(Browser browser, boolean portal, boolean login)
      throws Exception
   {
      assertEquals(portal, browser.portal(), "portal");
      assertEquals(login, browser.chooser(), "chooser");
      assertEquals(login, browser.login(), "login");
   }

   // The login page checks the selected theme only, so it doesn't see this one and stays dark.
   @Test
   @DisplayName("theme set only through Organization.theme: multi-tenant, the host names the org, " +
      "principal of org1, setting on, no preference")
   void themeOfTheOrganizationOnly() throws Exception {
      prepare(Tenancy.HOST_NAMES_ORG, null);
      setting(ORG, true, false);
      Organization organization = mock(Organization.class);
      when(organization.getTheme()).thenReturn("corporate");
      when(provider.getOrganization(ORG)).thenReturn(organization);

      Browser browser = new Browser(Tenancy.HOST_NAMES_ORG, ShellDarkMode.DARK);
      boolean portal = browser.portal();
      boolean chooser = browser.chooser();
      boolean login = browser.login();

      assertAll(
         () -> assertFalse(portal, "initial portal"),
         () -> assertExpired(browser),
         () -> assertTrue(chooser, "initial chooser"),
         () -> assertTrue(login, "initial login"));
   }

   @Test
   @DisplayName("legacy cookie 1: single-tenant, principal of the default org, setting off, " +
      "no preference")
   void legacyCookieIsIgnoredAndExpired() throws Exception {
      prepare(Tenancy.SINGLE, null);
      setting(DEFAULT_ORG, false, true);

      Browser browser = new Browser(Tenancy.SINGLE, LEGACY_DARK);
      boolean chooser = browser.chooser();
      boolean login = browser.login();
      boolean portal = browser.portal();

      assertAll(
         () -> assertFalse(chooser, "initial chooser, before the portal load"),
         () -> assertFalse(login, "initial login, before the portal load"),
         () -> assertFalse(portal, "initial portal"),
         () -> assertExpired(browser));
   }

   /**
    * Sets the tenancy and the user's preference, and checks that the mocks give the tenancy.
    */
   private void prepare(Tenancy tenancy, String preference) {
      sUtilStatic.when(SUtil::isMultiTenant).thenReturn(tenancy.multiTenant);
      userEnv.when(() -> UserEnv.getProperty(any(Principal.class),
                                             eq(ShellDarkMode.USER_PREFERENCE)))
         .thenReturn(preference);

      assertEquals(tenancy.multiTenant, SUtil.isMultiTenant(), "precondition: multi-tenant");
      assertEquals(tenancy == Tenancy.HOST_NAMES_ORG ? tenancy.org : null,
                   SUtil.getLoginOrganization(new Browser(tenancy).request("/login.html")),
                   "precondition: organization of the host");
      assertEquals(tenancy.org,
                   OrganizationManager.getInstance().getCurrentOrgID(principal(tenancy.org)),
                   "precondition: organization of the principal");

      if(tenancy.multiTenant) {
         assertNotEquals(DEFAULT_ORG, tenancy.org, "precondition: not the default organization");
      }
      else {
         assertEquals(DEFAULT_ORG, tenancy.org, "precondition: the default organization");
      }
   }

   private static void setting(String org, boolean orgValue, boolean siteValue) {
      SreeEnv.setProperty(orgProperty(org), Boolean.toString(orgValue));
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, Boolean.toString(siteValue));
   }

   private static String orgProperty(String org) {
      return PropertiesEngine.getOrgPropertyPrefix(org) + ShellDarkMode.PROPERTY;
   }

   /**
    * Stubs the selected theme of each organization, "default" if it isn't listed, and records the
    * organization it is asked for.
    */
   private void selectedTheme(Map<String, String> orgThemes) {
      when(themes.getSelectedTheme()).thenAnswer(i -> {
         String org = OrganizationManager.getInstance().getCurrentOrgID();
         themeOrgs.add(org);
         return orgThemes.getOrDefault(org, "default");
      });
   }

   private static boolean expected(String preference, boolean defaultDark) {
      return preference == null ? defaultDark : ShellDarkMode.DARK.equals(preference);
   }

   private static void addLeg(List<Executable> legs, String leg, boolean expected, boolean actual) {
      legs.add(() -> assertEquals(expected, actual, leg + ": shellDark"));
   }

   private static void assertExpired(Browser browser) {
      assertNotNull(browser.lastCookie, "portal expiry: the cookie is sent");
      assertEquals(0, browser.lastCookie.getMaxAge(), "portal expiry: max-age");
   }

   private static Principal principal(String org) {
      return new SRPrincipal(new IdentityID("alice", org), new IdentityID[0], new String[0], org, 1L);
   }

   /**
    * A browser that keeps the cookies of the portal, as the pages send them. It never has an
    * organization cookie.
    */
   private final class Browser {
      Browser(Tenancy tenancy) {
         this.tenancy = tenancy;
      }

      Browser(Tenancy tenancy, String cookie) {
         this(tenancy);
         cookies.put(ShellDarkMode.COOKIE, cookie);
      }

      boolean portal() {
         Principal principal = principal(tenancy.org);
         MockHttpServletRequest request = request("/app/portal");
         request.setUserPrincipal(principal);
         MockHttpServletResponse response = new MockHttpServletResponse();
         ModelAndView model;
         ThreadContext.setContextPrincipal(principal);

         try {
            model = homePageController.showHomePage(request, response, LINK_URI);
         }
         finally {
            ThreadContext.setContextPrincipal(null);
         }

         for(Cookie cookie : response.getCookies()) {
            if(cookie.getMaxAge() == 0) {
               cookies.remove(cookie.getName());
            }
            else {
               cookies.put(cookie.getName(), cookie.getValue());
            }
         }

         lastCookie = response.getCookie(ShellDarkMode.COOKIE);
         return (Boolean) model.getModel().get("shellDark");
      }

      boolean chooser() {
         assertNull(ThreadContext.getContextPrincipal());
         ExtendedModelMap model = new ExtendedModelMap();
         assertEquals("index", new IndexController().home(request("/"), model));
         return (Boolean) model.get("shellDark");
      }

      boolean signedInChooser() {
         Principal principal = principal(tenancy.org);
         MockHttpServletRequest request = request("/");
         request.setUserPrincipal(principal);
         ExtendedModelMap model = new ExtendedModelMap();
         ThreadContext.setContextPrincipal(principal);

         try {
            assertEquals("index", new IndexController().home(request, model));
         }
         finally {
            ThreadContext.setContextPrincipal(null);
         }

         return (Boolean) model.get("shellDark");
      }

      boolean login() throws Exception {
         assertNull(ThreadContext.getContextPrincipal());
         ModelAndView model = loginController.showLoginPage(
            null, request("/login.html"), new MockHttpServletResponse(), LINK_URI);
         return (Boolean) model.getModel().get("shellDark");
      }

      MockHttpServletRequest request(String uri) {
         MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
         request.setServerName(tenancy.host);

         if(!cookies.isEmpty()) {
            request.setCookies(cookies.entrySet().stream()
                                  .map(e -> new Cookie(e.getKey(), e.getValue()))
                                  .toArray(Cookie[]::new));
         }

         return request;
      }

      private final Tenancy tenancy;
      private final Map<String, String> cookies = new LinkedHashMap<>();
      private Cookie lastCookie;
   }
}
