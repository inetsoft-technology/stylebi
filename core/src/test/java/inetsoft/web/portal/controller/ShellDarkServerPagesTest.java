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
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.util.ThreadContext;
import inetsoft.web.ErrorController;
import inetsoft.web.admin.AdminPageController;
import inetsoft.web.factory.RemainingPathResolver;
import inetsoft.web.portal.CustomCssSource;
import inetsoft.web.portal.ShellDarkMode;
import inetsoft.web.portal.service.UserSignupService;
import inetsoft.web.viewsheet.service.LinkUriArgumentResolver;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.mock.web.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.View;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The signup, signup detail, restricted and error pages carry the shell mode in their model: the
 * portal's mode for a known user, the login page's for an unknown user or the guest, and light for
 * a custom theme or a page inside another page. They never write the cookie.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ShellDarkServerPagesTest {
   private static final String ORG = "org1";
   private static final String MIXED_CASE_ORG = "Org2";
   private static final String ORG_PROPERTY =
      PropertiesEngine.getOrgPropertyPrefix(ORG) + ShellDarkMode.PROPERTY;
   private static final String LINK_URI = "http://localhost/";
   private static final String NO_HEADER = null;

   private MockedStatic<SUtil> sUtilStatic;
   private MockedStatic<SecurityEngine> securityEngineStatic;
   private MockedStatic<LicenseManager> licenseManagerStatic;
   private MockedStatic<UserEnv> userEnv;
   private CustomThemesManager themes;
   private SecurityEngine securityEngine;
   private SecurityProvider provider;
   private SignupController signupController;
   private SessionErrorController sessionErrorController;
   private ErrorController errorController;
   private AdminPageController adminPageController;
   private Principal user;
   private Principal guest;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(null);

      sUtilStatic = mockStatic(SUtil.class, CALLS_REAL_METHODS);
      sUtilStatic.when(SUtil::isMultiTenant).thenReturn(false);

      provider = mock(SecurityProvider.class);
      securityEngine = mock(SecurityEngine.class);
      when(securityEngine.getSecurityProvider()).thenReturn(provider);
      when(securityEngine.getOrganizations())
         .thenReturn(new String[] { Organization.getDefaultOrganizationID(), ORG });
      when(securityEngine.isSelfSignupEnabled()).thenReturn(true);
      securityEngineStatic = mockStatic(SecurityEngine.class, CALLS_REAL_METHODS);
      securityEngineStatic.when(SecurityEngine::getSecurity).thenReturn(securityEngine);
      licenseManagerStatic = mockStatic(LicenseManager.class, CALLS_REAL_METHODS);
      licenseManagerStatic.when(LicenseManager::isEnterprise).thenReturn(true);

      user = principal("alice");
      guest = principal(XPrincipal.ANONYMOUS);
      userEnv = mockStatic(UserEnv.class);
      preference(null);

      themes = mock(CustomThemesManager.class);
      when(themes.getSelectedTheme()).thenReturn("default");

      UserSignupService signupService = mock(UserSignupService.class);
      when(signupService.isValidEmailCode("Ab12Cd")).thenReturn(true);
      PortalThemesManager portalThemes = mock(PortalThemesManager.class);
      signupController = new SignupController(signupService, themes, portalThemes, securityEngine);
      sessionErrorController = new SessionErrorController(themes, securityEngine);
      errorController = new ErrorController(themes, securityEngine);
      adminPageController = new AdminPageController(securityEngine, themes, portalThemes);
   }

   @AfterEach
   void tearDown() {
      userEnv.close();
      licenseManagerStatic.close();
      securityEngineStatic.close();
      sUtilStatic.close();
      CustomCssSource.removeAll(ORG);
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, null);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, null);
      SreeEnv.setProperty(ORG_PROPERTY, null);
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   /**
    * The pages that can be shown before the user is known.
    */
   enum PublicPage { SIGNUP, SIGNUP_DETAIL, SIGNUP_DETAIL_FALLBACK, SESSION_ERROR }

   // ---- signup, signup detail and /error/**: unknown user ----

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void anonymousPageNeedsATopLevelNavigation(PublicPage page) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      assertShellDark(true, show(page, request("document", null)));
      assertShellDark(false, show(page, request(NO_HEADER, null)));
      assertShellDark(false, show(page, request("iframe", null)));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void anonymousPageFollowsTheCookie(PublicPage page) {
      assertShellDark(false, show(page, request("document", null)));
      assertShellDark(true, show(page, request("document", null, ShellDarkMode.DARK)));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertShellDark(false, show(page, request("document", null, ShellDarkMode.LIGHT)));
   }

   // 1 is the value written before the cookie was limited to the user's choice
   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void anonymousPageIgnoresTheLegacyCookie(PublicPage page) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      assertShellDark(false, show(page, request("document", null, "1")));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertShellDark(true, show(page, request("document", null, "1")));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void anonymousPageFollowsTheLoginOrganization(PublicPage page) {
      sUtilStatic.when(SUtil::isMultiTenant).thenReturn(true);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      SreeEnv.setProperty(ORG_PROPERTY, "true");
      MockHttpServletRequest ownHost = request("document", null);
      ownHost.setServerName(ORG + ".example.com");
      MockHttpServletRequest otherHost = request("document", null);
      otherHost.setServerName("www.example.com");

      assertShellDark(true, show(page, ownHost));
      assertShellDark(false, show(page, otherHost));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void anonymousPageIsLightWithTheSelectedTheme(PublicPage page) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertModel(false, true, show(page, request("document", null)));

      when(themes.getSelectedTheme()).thenReturn("corporate");
      assertModel(true, false, show(page, request("document", null)));
   }

   // the page reads the default organization's theme, the login page that of the organization in
   // the URL: the second one keeps the page light, but doesn't change its customTheme
   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void anonymousPageIsLightWithTheLoginTheme(PublicPage page) {
      sUtilStatic.when(SUtil::isMultiTenant).thenReturn(true);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletRequest request = request("document", null);
      request.setServerName(ORG + ".example.com");
      assertModel(false, true, show(page, request));

      loginTheme("corporate");
      assertModel(false, false, show(page, request));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void anonymousPageIsLightWithItsOwnTheme(PublicPage page) {
      sUtilStatic.when(SUtil::isMultiTenant).thenReturn(true);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletRequest request = request("document", null);
      request.setServerName(ORG + ".example.com");
      when(themes.getSelectedTheme()).thenAnswer(
         i -> ORG.equals(OrganizationContextHolder.getCurrentOrgId()) ? "default" : "corporate");

      assertModel(true, false, show(page, request));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void pageForwardedFromAnEmbedIsLight(PublicPage page) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      preference(ShellDarkMode.DARK);

      for(Principal principal : new Principal[] { null, guest, user }) {
         MockHttpServletRequest embed = request("document", principal);
         embed.setAttribute(RequestDispatcher.FORWARD_REQUEST_URI,
                            "/app/embed/chart/global/Dash/Chart1");
         MockHttpServletRequest portal = request("document", principal);
         portal.setAttribute(RequestDispatcher.FORWARD_REQUEST_URI, "/app/portal");

         assertShellDark(false, show(page, embed));
         assertShellDark(true, show(page, portal));
      }
   }

   // ---- signup, signup detail and /error/**: guest and named user ----

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void guestFollowsTheLoginPage(PublicPage page) {
      preference(ShellDarkMode.DARK);

      assertShellDark(false, show(page, request(NO_HEADER, guest)));
      assertShellDark(false, show(page, request("document", guest)));
      assertShellDark(true, show(page, request("document", guest, ShellDarkMode.DARK)));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertShellDark(false, show(page, request(NO_HEADER, guest)));
      assertShellDark(true, show(page, request("document", guest)));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void userFollowsThePreference(PublicPage page) {
      assertShellDark(false, show(page, request(NO_HEADER, user)));

      preference(ShellDarkMode.DARK);
      assertShellDark(true, show(page, request(NO_HEADER, user)));
      assertShellDark(false, show(page, request("iframe", user)));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void userFollowsTheOrganization(PublicPage page) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      SreeEnv.setProperty(ORG_PROPERTY, "true");

      assertShellDark(true, show(page, request(NO_HEADER, user)));
      assertShellDark(false, show(page, request("document", null)));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void principalFallsBackToTheThread(PublicPage page) {
      preference(ShellDarkMode.DARK);
      ThreadContext.setContextPrincipal(user);
      assertShellDark(true, show(page, request(NO_HEADER, null)));

      // the request's principal comes first
      assertShellDark(false, show(page, request(NO_HEADER, guest)));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void guestOfAThemedOrganizationIsLight(PublicPage page) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertModel(false, true, show(page, request("document", guest)));

      organizationTheme("corporate");
      assertModel(false, false, show(page, request("document", guest)));
      // an unknown user has no organization, so its theme doesn't count
      assertModel(false, true, show(page, request("document", null)));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void guestIsLightWithTheSelectedTheme(PublicPage page) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertModel(false, true, show(page, request("document", guest)));

      when(themes.getSelectedTheme()).thenReturn("corporate");
      assertModel(true, false, show(page, request("document", guest)));
   }

   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void userOfAThemedOrganizationIsLight(PublicPage page) {
      preference(ShellDarkMode.DARK);
      assertModel(false, true, show(page, request(NO_HEADER, user)));

      organizationTheme("corporate");
      assertModel(false, false, show(page, request(NO_HEADER, user)));

      organizationTheme("default");
      assertModel(false, true, show(page, request(NO_HEADER, user)));
      when(themes.isCustomThemeApplied()).thenReturn(true);
      assertModel(false, false, show(page, request(NO_HEADER, user)));
   }

   // the page links its own theme style sheet although the portal's rule finds no theme
   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void userIsLightWithThePageTheme(PublicPage page) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertModel(false, true, show(page, request(NO_HEADER, user)));

      when(themes.getSelectedTheme()).thenReturn("corporate");
      assertModel(true, false, show(page, request(NO_HEADER, user)));
   }

   // the organization is found by the ID the portal uses, which keeps its case (enterprise;
   // community's portal lower-cases)
   @ParameterizedTest
   @EnumSource(PublicPage.class)
   void userOfAMixedCaseThemedOrganizationIsLight(PublicPage page) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      mixedCaseOrganizationTheme(null);
      assertModel(false, true, show(page, request(NO_HEADER, mixedCaseUser())));

      mixedCaseOrganizationTheme("corporate");
      assertModel(false, false, show(page, request(NO_HEADER, mixedCaseUser())));
   }

   @Test
   void composerErrorFollowsTheUser() {
      preference(ShellDarkMode.DARK);

      for(String path : new String[] { SessionErrorController.NO_COMPOSER_LICENSE,
                                       SessionErrorController.NO_COMPOSER_PERMISSION })
      {
         assertShellDark(true, sessionError(path, request(NO_HEADER, user)));
         assertShellDark(false, sessionError(path, request(NO_HEADER, guest)));
      }
   }

   // ---- restricted ----

   @Test
   void restrictedFollowsTheUser() throws Exception {
      assertShellDark(false, admin("restricted", request(NO_HEADER, user)));

      preference(ShellDarkMode.DARK);
      assertShellDark(true, admin("restricted", request(NO_HEADER, user)));
      assertShellDark(false, admin("restricted", request("iframe", user)));
      assertShellDark(false, admin("restricted", request(NO_HEADER, guest)));

      ThreadContext.setContextPrincipal(user);
      assertShellDark(true, admin("restricted", request(NO_HEADER, null)));
   }

   @Test
   void restrictedFollowsTheOrganization() throws Exception {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      assertShellDark(false, admin("restricted", request(NO_HEADER, user)));

      SreeEnv.setProperty(ORG_PROPERTY, "true");
      assertShellDark(true, admin("restricted", request(NO_HEADER, user)));
   }

   @Test
   void restrictedIsLightWithATheme() throws Exception {
      preference(ShellDarkMode.DARK);
      // the controller finds the organization of its theme through the thread
      ThreadContext.setContextPrincipal(user);
      assertModel(false, true, admin("restricted", request(NO_HEADER, user)));

      organizationTheme("corporate");
      assertModel(true, false, admin("restricted", request(NO_HEADER, user)));

      organizationTheme(null);
      when(themes.isCustomThemeApplied()).thenReturn(true);
      assertModel(true, false, admin("restricted", request(NO_HEADER, user)));
   }

   @Test
   void enterpriseManagerHasNoShellMode() throws Exception {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      when(securityEngine.checkPermission(user, ResourceType.EM, "*", ResourceAction.ACCESS))
         .thenReturn(true);

      ModelAndView model = admin("em/index", request("document", user));
      assertFalse(model.getModel().containsKey("shellDark"));
      assertEquals(false, model.getModel().get("customTheme"));
   }

   // ---- common/error and errors ----

   @Test
   void commonErrorFollowsTheUser() {
      assertShellDark(false, commonError(request(NO_HEADER, user)));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertShellDark(true, commonError(request(NO_HEADER, user)));
      assertShellDark(false, commonError(request("iframe", user)));
      assertShellDark(false, commonError(request(NO_HEADER, guest)));
      assertShellDark(true, commonError(request("document", guest)));

      preference(ShellDarkMode.LIGHT);
      assertShellDark(false, commonError(request(NO_HEADER, user)));

      preference(ShellDarkMode.DARK);
      ThreadContext.setContextPrincipal(user);
      assertShellDark(true, commonError(request(NO_HEADER, null)));
   }

   @Test
   void commonErrorWithoutAUserNeedsATopLevelNavigation() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      assertShellDark(false, commonError(request(NO_HEADER, null)));
      assertShellDark(true, commonError(request("document", null)));
   }

   @Test
   void commonErrorFollowsTheOrganization() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      assertShellDark(false, commonError(request(NO_HEADER, user)));

      SreeEnv.setProperty(ORG_PROPERTY, "true");
      assertShellDark(true, commonError(request(NO_HEADER, user)));
   }

   @Test
   void commonErrorIsLightWithATheme() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertModel(false, true, commonError(request(NO_HEADER, user)));

      organizationTheme("corporate");
      assertModel(false, false, commonError(request(NO_HEADER, user)));

      organizationTheme(null);
      when(themes.isCustomThemeApplied()).thenReturn(true);
      when(themes.getSelectedTheme()).thenReturn("corporate");
      assertModel(true, false, commonError(request(NO_HEADER, user)));
   }

   // the page links its own theme style sheet although the portal's rule finds no theme
   @Test
   void commonErrorIsLightWithThePageTheme() {
      assertCommonErrorIsLightWithThePageTheme(request(NO_HEADER, user));
   }

   @Test
   void commonErrorGuestIsLightWithThePageTheme() {
      assertCommonErrorIsLightWithThePageTheme(request("document", guest));
   }

   @Test
   void commonErrorWithoutAUserIsLightWithThePageTheme() {
      assertCommonErrorIsLightWithThePageTheme(request("document", null));
   }

   // the organization is found by the ID the portal uses, which keeps its case (enterprise;
   // community's portal lower-cases)
   @Test
   void commonErrorUserOfAMixedCaseThemedOrganizationIsLight() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      mixedCaseOrganizationTheme(null);
      assertModel(false, true, commonError(request(NO_HEADER, mixedCaseUser())));

      mixedCaseOrganizationTheme("corporate");
      assertModel(false, false, commonError(request(NO_HEADER, mixedCaseUser())));
   }

   // as on signup and /error/**: the login page's theme, that of the organization in the URL,
   // keeps the page light for a visitor who isn't signed in, but doesn't change its customTheme
   @Test
   void commonErrorGuestIsLightWithTheLoginTheme() {
      assertCommonErrorIsLightWithTheLoginTheme(guest);
   }

   @Test
   void commonErrorWithoutAUserIsLightWithTheLoginTheme() {
      assertCommonErrorIsLightWithTheLoginTheme(null);
   }

   // a named user's page doesn't read the login page's theme
   @Test
   void commonErrorUserIgnoresTheLoginTheme() {
      sUtilStatic.when(SUtil::isMultiTenant).thenReturn(true);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletRequest request = request(NO_HEADER, user);
      request.setServerName(ORG + ".example.com");
      assertModel(false, true, commonError(request));

      loginTheme("corporate");
      assertModel(false, true, commonError(request));
   }

   private void assertCommonErrorIsLightWithTheLoginTheme(Principal principal) {
      sUtilStatic.when(SUtil::isMultiTenant).thenReturn(true);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletRequest request = request("document", principal);
      request.setServerName(ORG + ".example.com");
      assertModel(false, true, commonError(request));

      loginTheme("corporate");
      assertModel(false, false, commonError(request));
   }

   // the theme selected for the organization in the URL only
   private void loginTheme(String theme) {
      when(themes.getSelectedTheme()).thenAnswer(
         i -> ORG.equals(OrganizationContextHolder.getCurrentOrgId()) ? theme : "default");
   }

   private void assertCommonErrorIsLightWithThePageTheme(MockHttpServletRequest request) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertModel(false, true, commonError(request));

      when(themes.getSelectedTheme()).thenReturn("corporate");
      assertModel(true, false, commonError(request));
   }

   @Test
   void errorsRouteHasNoShellMode() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletRequest request = request("document", user);
      request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 404);

      ModelAndView model = errorController.renderErrorPage(request, user);
      assertFalse(model.getModel().containsKey("shellDark"));
      assertEquals(false, model.getModel().get("customTheme"));
   }

   // ---- Custom CSS ----

   private interface Page {
      ModelAndView show(MockHttpServletRequest request) throws Exception;
   }

   private Map<String, Page> pages() {
      Map<String, Page> pages = new LinkedHashMap<>();

      for(PublicPage page : PublicPage.values()) {
         pages.put(page.name(), request -> show(page, request));
      }

      pages.put("composer licence",
                request -> sessionError(SessionErrorController.NO_COMPOSER_LICENSE, request));
      pages.put("composer permission",
                request -> sessionError(SessionErrorController.NO_COMPOSER_PERMISSION, request));
      pages.put("common error", this::commonError);
      pages.put("restricted", request -> admin("restricted", request));
      return pages;
   }

   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void customCssIsLightWithoutBeingATheme(CustomCssSource source) throws Exception {
      for(Map.Entry<String, Page> page : pages().entrySet()) {
         for(Principal principal : new Principal[] { user, guest, null }) {
            // the restricted page always has a user
            if(principal == null && "restricted".equals(page.getKey())) {
               continue;
            }

            // the default, the locked default and the visitor's own choice
            for(String why : new String[] { "default", "locked", "chosen" }) {
               boolean chosen = "chosen".equals(why);
               SreeEnv.setProperty(ShellDarkMode.PROPERTY, !chosen + "");
               SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "locked".equals(why) + "");
               preference(chosen ? ShellDarkMode.DARK : null);
               String[] cookies = chosen ? new String[] { ShellDarkMode.DARK } : new String[0];
               String row = page.getKey() + ", " + principal + ", " + why;

               assertPage(true, page.getValue(), principal, cookies, row);
               source.add();
               assertPage(false, page.getValue(), principal, cookies, row);
               CustomCssSource.removeAll();
               assertPage(true, page.getValue(), principal, cookies, row);
            }
         }
      }
   }

   // org1 is the user's and the guest's organization, the login page's is the default one
   @Test
   void customCssOfTheUsersOrganization() throws Exception {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      SreeEnv.setProperty(CustomCssSource.orgProperty(ORG, CustomCssSource.STYLES_PROPERTY), "a.css");

      for(Map.Entry<String, Page> page : pages().entrySet()) {
         assertPage(false, page.getValue(), user, new String[0], page.getKey());
         assertPage(false, page.getValue(), guest, new String[0], page.getKey());
         assertPage(true, page.getValue(), mixedCaseUser(), new String[0], page.getKey());

         if(!"restricted".equals(page.getKey())) {
            assertPage(true, page.getValue(), null, new String[0], page.getKey());
         }
      }
   }

   private static void assertPage(boolean dark, Page page, Principal principal, String[] cookies,
                                  String row) throws Exception
   {
      Map<String, Object> model =
         page.show(request("document", principal, cookies)).getModel();
      assertEquals(dark, model.get("shellDark"), row);
      assertEquals(false, model.get("customTheme"), row);
   }

   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void customCssLeavesEnterpriseManagerAlone(CustomCssSource source) throws Exception {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      when(securityEngine.checkPermission(user, ResourceType.EM, "*", ResourceAction.ACCESS))
         .thenReturn(true);
      Map<String, Object> without =
         new HashMap<>(admin("em/index", request("document", user)).getModel());
      source.add();
      assertEquals(without, admin("em/index", request("document", user)).getModel());
   }

   // ---- the cookie is never written ----

   @Test
   void pagesNeverWriteTheCookie() throws Exception {
      View view = mock(View.class);
      MockMvc mvc = MockMvcBuilders
         .standaloneSetup(signupController, sessionErrorController, errorController,
                          adminPageController)
         .setCustomArgumentResolvers(new RemainingPathResolver(), new LinkUriArgumentResolver())
         .setViewResolvers((name, locale) -> view)
         .build();

      for(String url : new String[] { "/signup.html", "/signupDetail.html", "/em", "/common/error",
                                      "/error/sessions-exceeded" })
      {
         for(boolean dark : new boolean[] { true, false }) {
            for(String cookie : new String[] { null, ShellDarkMode.DARK }) {
               preference(dark ? ShellDarkMode.DARK : ShellDarkMode.LIGHT);
               MockHttpServletRequestBuilder request =
                  get(url).session(signupSession()).principal(user);

               if(cookie != null) {
                  request.cookie(new Cookie(ShellDarkMode.COOKIE, cookie));
               }

               MockHttpServletResponse response = mvc.perform(request)
                  .andExpect(status().isOk())
                  .andExpect(model().attribute("shellDark", dark))
                  .andReturn().getResponse();
               assertNull(response.getCookie(ShellDarkMode.COOKIE), url);
               assertTrue(response.getHeaders("Set-Cookie").isEmpty(), url);
            }
         }
      }
   }

   // the guest's pages follow the choice in the cookie, or the default, and never touch the cookie
   @ParameterizedTest(name = "security {0}")
   @ValueSource(booleans = { true, false })
   void guestPagesNeverWriteTheCookie(boolean security) throws Exception {
      when(securityEngine.isSecurityEnabled()).thenReturn(security);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      View view = mock(View.class);
      MockMvc mvc = MockMvcBuilders
         .standaloneSetup(signupController, sessionErrorController, errorController,
                          adminPageController)
         .setCustomArgumentResolvers(new RemainingPathResolver(), new LinkUriArgumentResolver())
         .setViewResolvers((name, locale) -> view)
         .build();

      for(String url : new String[] { "/signup.html", "/signupDetail.html", "/em", "/common/error",
                                      "/error/sessions-exceeded" })
      {
         for(String cookie : new String[] { null, ShellDarkMode.LIGHT, ShellDarkMode.DARK }) {
            MockHttpServletRequestBuilder request = get(url).session(signupSession())
               .principal(guest).header("Sec-Fetch-Dest", "document");

            if(cookie != null) {
               request.cookie(new Cookie(ShellDarkMode.COOKIE, cookie));
            }

            MockHttpServletResponse response = mvc.perform(request)
               .andExpect(status().isOk())
               .andExpect(model().attribute("shellDark", !ShellDarkMode.LIGHT.equals(cookie)))
               .andReturn().getResponse();
            assertNull(response.getCookie(ShellDarkMode.COOKIE), url);
            assertTrue(response.getHeaders("Set-Cookie").isEmpty(), url);
         }
      }
   }

   private ModelAndView show(PublicPage page, MockHttpServletRequest request) {
      MockHttpServletResponse response = new MockHttpServletResponse();
      ModelAndView model;

      switch(page) {
      case SIGNUP:
         model = signupController.showSignUpPage(request, response, LINK_URI);
         assertEquals("signup", model.getViewName());
         return model;
      case SIGNUP_DETAIL:
         request.setSession(signupSession());
         model = signupController.showSignUpDetailPage(request, response, LINK_URI);
         assertEquals("signupDetail", model.getViewName());
         return model;
      case SIGNUP_DETAIL_FALLBACK:
         request.setSession(new MockHttpSession());
         model = signupController.showSignUpDetailPage(request, response, LINK_URI);
         assertEquals("signup", model.getViewName());
         return model;
      default:
         return sessionError(SessionErrorController.SESSIONS_EXCEEDED, request);
      }
   }

   private ModelAndView sessionError(String path, MockHttpServletRequest request) {
      ModelAndView model = sessionErrorController.showErrorPage(request, path);
      assertEquals("error/error-template", model.getViewName());
      return model;
   }

   private ModelAndView commonError(MockHttpServletRequest request) {
      ModelAndView model = errorController.showErrorPage(request);
      assertEquals("error/error-template", model.getViewName());
      return model;
   }

   private ModelAndView admin(String view, MockHttpServletRequest request) throws Exception {
      ModelAndView model = adminPageController.showAdminPage(
         request, new MockHttpServletResponse(), request.getUserPrincipal(), LINK_URI);
      assertEquals(view, model.getViewName());
      return model;
   }

   private static void assertShellDark(boolean dark, ModelAndView model) {
      assertEquals(dark, model.getModel().get("shellDark"));
   }

   private static void assertModel(boolean customTheme, boolean dark, ModelAndView model) {
      assertEquals(customTheme, model.getModel().get("customTheme"));
      assertShellDark(dark, model);
   }

   private static MockHttpServletRequest request(String destination, Principal principal,
                                                 String... cookies)
   {
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/page");
      request.setUserPrincipal(principal);

      if(destination != null) {
         request.addHeader("Sec-Fetch-Dest", destination);
      }

      for(String cookie : cookies) {
         request.setCookies(new Cookie(ShellDarkMode.COOKIE, cookie));
      }

      return request;
   }

   private static MockHttpSession signupSession() {
      MockHttpSession session = new MockHttpSession();
      session.setAttribute("SIGNUP_USER_EMAIL", "user@example.com");
      session.setAttribute("SIGNUP_EMAIL_CODE", "Ab12Cd");
      return session;
   }

   private static Principal principal(String name) {
      return new SRPrincipal(new IdentityID(name, ORG), new IdentityID[0], new String[0], ORG, 1L);
   }

   private void organizationTheme(String theme) {
      Organization organization = mock(Organization.class);
      when(organization.getTheme()).thenReturn(theme);
      when(provider.getOrganization(ORG)).thenReturn(organization);
   }

   private static Principal mixedCaseUser() {
      return new SRPrincipal(new IdentityID("bob", MIXED_CASE_ORG), new IdentityID[0],
                             new String[0], MIXED_CASE_ORG, 1L);
   }

   // a storage lookup: the organization is found by its exact ID only
   private void mixedCaseOrganizationTheme(String theme) {
      Organization organization = mock(Organization.class);
      when(organization.getTheme()).thenReturn(theme);
      when(provider.getOrganization(any())).thenReturn(null);
      when(provider.getOrganization(MIXED_CASE_ORG)).thenReturn(organization);
   }

   private void preference(String value) {
      userEnv.when(() -> UserEnv.getProperty(any(Principal.class), eq(ShellDarkMode.USER_PREFERENCE)))
         .thenReturn(value);
   }
}
