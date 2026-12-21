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

import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.UserEnv;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.util.ThreadContext;
import inetsoft.web.portal.ShellDarkMode;
import inetsoft.web.portal.model.PreferencesDialogModel;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The Preferences endpoint reads and writes the user's shell appearance, only when the dialog
 * offers it (see {@link ShellDarkMode#isAppearanceOffered}). When it is not offered the endpoint
 * does exactly what it did before: it writes the history bar setting and nothing else.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PreferencesDialogControllerShellTest {
   private static final String ORG = Organization.getDefaultOrganizationID();
   private static final String ORG_PROPERTY =
      PropertiesEngine.getOrgPropertyPrefix(ORG) + ShellDarkMode.PROPERTY;
   private static final String ORG_LOCK_PROPERTY =
      PropertiesEngine.getOrgPropertyPrefix(ORG) + ShellDarkMode.LOCK_PROPERTY;
   private static final String HISTORY_BAR = "historyBarEnable";

   private CustomThemesManager themes;
   private PreferencesDialogController controller;
   private MockedStatic<UserEnv> userEnv;
   private Principal savedPrincipal;
   private Principal alice;
   private Principal guest;
   // the user's stored appearance, as UserEnv holds it
   private String stored;

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(null);
      alice = new SRPrincipal(new IdentityID("alice", ORG), new IdentityID[0], new String[0], ORG, 1L);
      guest = new SRPrincipal(new IdentityID(XPrincipal.ANONYMOUS, ORG), new IdentityID[0],
                              new String[0], ORG, 1L);
      stored = null;

      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.getSecurityProvider()).thenReturn(mock(SecurityProvider.class));
      PortalThemesManager portalThemes = mock(PortalThemesManager.class);
      when(portalThemes.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON)).thenReturn(true);
      themes = mock(CustomThemesManager.class);
      controller = new PreferencesDialogController(mock(AnalyticRepository.class), securityEngine,
                                                   portalThemes, themes);

      userEnv = mockStatic(UserEnv.class);
      userEnv.when(() -> UserEnv.getProperty(any(Principal.class),
                                             eq(ShellDarkMode.USER_PREFERENCE)))
         .thenAnswer(invocation -> stored);
      userEnv.when(() -> UserEnv.getProperty(any(Principal.class), eq(HISTORY_BAR), any()))
         .thenAnswer(invocation -> invocation.getArgument(2));
      userEnv.when(() -> UserEnv.setProperty(any(Principal.class),
                                             eq(ShellDarkMode.USER_PREFERENCE), any()))
         .thenAnswer(invocation -> {
            Object value = invocation.getArgument(2);
            stored = value == null ? null : value.toString();
            return null;
         });
   }

   @AfterEach
   void tearDown() {
      userEnv.close();
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, null);
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, null);
      SreeEnv.setProperty(ORG_PROPERTY, null);
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, null);
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   @Test
   void getReportsChoice() throws Exception {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      SreeEnv.setProperty(ORG_PROPERTY, "true");

      PreferencesDialogModel model = get(alice);
      assertTrue(model.isShellAppearanceVisible());
      assertEquals("default", model.getShellAppearance());
      assertTrue(model.isShellDefaultDark(), "the organization's default, not the site's");
      assertFalse(model.isShellAppearanceLocked());

      stored = ShellDarkMode.DARK;
      assertEquals("dark", get(alice).getShellAppearance());
      stored = ShellDarkMode.LIGHT;
      assertEquals("light", get(alice).getShellAppearance());

      // a stored value that is neither light nor dark is no choice
      stored = "DARK";
      assertEquals("default", get(alice).getShellAppearance());

      // the organization's lock and default, over the site's
      stored = ShellDarkMode.DARK;
      SreeEnv.setProperty(ORG_PROPERTY, "false");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "true");
      model = get(alice);
      assertTrue(model.isShellAppearanceVisible(), "a stored choice keeps the row");
      assertFalse(model.isShellDefaultDark());
      assertTrue(model.isShellAppearanceLocked());
      assertEquals("dark", model.getShellAppearance(), "the lock keeps the choice");
      assertNull(model.getShellDark(), "the GET never sets the resolved mode");
   }

   @Test
   void absentFieldKeepsChoice() {
      stored = ShellDarkMode.DARK;
      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result = post(alice, body(null), new MockHttpServletRequest(), response);

      assertNoAppearanceWrite();
      assertEquals(ShellDarkMode.DARK, stored);
      assertEquals(Boolean.TRUE, result.getShellDark());
   }

   @Test
   void defaultRemovesChoice() {
      stored = ShellDarkMode.DARK;
      MockHttpServletRequest request = new MockHttpServletRequest();
      request.setCookies(new Cookie(ShellDarkMode.COOKIE, ShellDarkMode.DARK));
      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result = post(alice, body("default"), request, response);

      userEnv.verify(() -> UserEnv.setProperty(alice, ShellDarkMode.USER_PREFERENCE, null));
      assertNull(stored);
      assertEquals(Boolean.FALSE, result.getShellDark(), "the site default, light");
      assertExpired(response);
   }

   @Test
   void lightWritesChoiceAndCookie() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result =
         post(alice, body("light"), new MockHttpServletRequest(), response);

      userEnv.verify(() -> UserEnv.setProperty(alice, ShellDarkMode.USER_PREFERENCE, "light"));
      Cookie cookie = response.getCookie(ShellDarkMode.COOKIE);
      assertNotNull(cookie, "the choice is remembered for the login page");
      assertEquals(ShellDarkMode.LIGHT, cookie.getValue());
      assertTrue(cookie.getMaxAge() > 0);
      assertEquals(Boolean.FALSE, result.getShellDark());
   }

   @Test
   void lockedIgnoresField() {
      // locked dark: nothing stored, the default offers the row
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      MockHttpServletRequest request = new MockHttpServletRequest();
      request.setCookies(new Cookie(ShellDarkMode.COOKIE, ShellDarkMode.LIGHT));
      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result = post(alice, body("light"), request, response);

      assertNoAppearanceWrite();
      assertEquals(Boolean.TRUE, result.getShellDark(), "the locked default");
      assertExpired(response);

      // locked light: a stored choice offers the row, and is kept
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      stored = ShellDarkMode.LIGHT;
      request = new MockHttpServletRequest();
      request.setCookies(new Cookie(ShellDarkMode.COOKIE, ShellDarkMode.LIGHT));
      response = new MockHttpServletResponse();
      result = post(alice, body("dark"), request, response);

      assertNoAppearanceWrite();
      assertEquals(ShellDarkMode.LIGHT, stored);
      assertEquals(Boolean.FALSE, result.getShellDark(), "the locked default");
      assertExpired(response);
   }

   // the organization's own lock wins over the site's, both ways
   @Test
   void organizationLockWins() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "false");
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "true");
      PreferencesDialogModel result =
         post(alice, body("dark"), new MockHttpServletRequest(), new MockHttpServletResponse());

      assertNoAppearanceWrite();
      assertEquals(Boolean.TRUE, result.getShellDark(), "the locked default");

      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "false");
      result = post(alice, body("dark"), new MockHttpServletRequest(), new MockHttpServletResponse());

      userEnv.verify(() -> UserEnv.setProperty(alice, ShellDarkMode.USER_PREFERENCE, "dark"));
      assertEquals(ShellDarkMode.DARK, stored);
      assertEquals(Boolean.TRUE, result.getShellDark());
   }

   @Test
   void guestCannotWrite() throws Exception {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      // a named user in the same organization is offered the row
      assertTrue(get(alice).isShellAppearanceVisible(), "control: a named user");

      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result = post(guest, body("dark"), new MockHttpServletRequest(), response);

      assertNoAppearanceWrite();
      assertNoCookie(response);
      assertNull(result.getShellDark());
      assertNotOffered(get(guest));
   }

   // a site that never set an appearance: a named user is offered the row, Default (Light)
   @Test
   void offeredWithDefaultLight() throws Exception {
      PreferencesDialogModel model = get(alice);
      assertTrue(model.isShellAppearanceVisible());
      assertEquals("default", model.getShellAppearance());
      assertFalse(model.isShellDefaultDark(), "Default (Light)");
      assertFalse(model.isShellAppearanceLocked());

      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result =
         post(alice, body("dark"), new MockHttpServletRequest(), response);

      userEnv.verify(() -> UserEnv.setProperty(alice, ShellDarkMode.USER_PREFERENCE, "dark"));
      assertEquals(ShellDarkMode.DARK, stored);
      assertEquals(Boolean.TRUE, result.getShellDark());
      Cookie cookie = response.getCookie(ShellDarkMode.COOKIE);
      assertNotNull(cookie, "the choice is remembered for the login page");
      assertEquals(ShellDarkMode.DARK, cookie.getValue());
   }

   @Test
   void responseShellDarkIsServerResolved() {
      // the guest, default dark
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      PreferencesDialogModel model = body(null);
      model.setShellDark(true);
      assertNull(post(guest, model, new MockHttpServletRequest(), new MockHttpServletResponse())
                    .getShellDark(), "the guest");

      // no keys: offered, the default light
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, null);
      model = body(null);
      model.setShellDark(true);
      assertEquals(Boolean.FALSE,
                   post(alice, model, new MockHttpServletRequest(), new MockHttpServletResponse())
                      .getShellDark(), "default light");

      // offered: the resolved mode, whatever the request said
      stored = ShellDarkMode.LIGHT;
      model = body(null);
      model.setShellDark(true);
      assertEquals(Boolean.FALSE,
                   post(alice, model, new MockHttpServletRequest(), new MockHttpServletResponse())
                      .getShellDark(), "offered");
   }

   // enterprise test clients POST the GET body back
   @Test
   void echoKeepsChoice() throws Exception {
      for(String choice : new String[] { ShellDarkMode.DARK, ShellDarkMode.LIGHT }) {
         stored = choice;
         PreferencesDialogModel model = get(alice);
         assertEquals(choice, model.getShellAppearance(), "the GET body carries the choice");
         post(alice, model, new MockHttpServletRequest(), new MockHttpServletResponse());
         assertEquals(choice, stored, choice);
      }

      // nothing stored, default dark: "default" stays nothing
      stored = null;
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      post(alice, get(alice), new MockHttpServletRequest(), new MockHttpServletResponse());
      assertNull(stored);
   }

   @Test
   void themedHidesAndIgnores() throws Exception {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertTrue(get(alice).isShellAppearanceVisible(), "control: no theme");
      when(themes.isCustomThemeApplied()).thenReturn(true);

      assertNotOffered(get(alice));

      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result = post(alice, body("dark"), new MockHttpServletRequest(), response);
      assertNoAppearanceWrite();
      assertNoCookie(response);
      assertNull(result.getShellDark());
   }

   @ParameterizedTest
   @ValueSource(strings = { "DARK", "1", "", "true" })
   void badValueIgnored(String value) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result =
         post(alice, body(value), new MockHttpServletRequest(), response);

      assertNoAppearanceWrite();
      assertEquals(Boolean.TRUE, result.getShellDark());
      assertNoCookie(response);
   }

   // (guard) the history bar is written as before, offered or not
   @Test
   void historyBarUnchanged() {
      for(String setting : new String[] { null, "true" }) {
         SreeEnv.setProperty(ShellDarkMode.PROPERTY, setting);

         for(boolean enabled : new boolean[] { true, false }) {
            PreferencesDialogModel model = body(null);
            model.setHistoryBarEnabled(enabled);
            post(alice, model, new MockHttpServletRequest(), new MockHttpServletResponse());
            userEnv.verify(() -> UserEnv.setProperty(alice, HISTORY_BAR, enabled + ""),
                           atLeastOnce());
         }
      }
   }

   private static PreferencesDialogModel body(String appearance) {
      PreferencesDialogModel model = new PreferencesDialogModel();
      model.setShellAppearance(appearance);
      return model;
   }

   private PreferencesDialogModel get(Principal principal) throws Exception {
      ThreadContext.setContextPrincipal(principal);

      try {
         return controller.getPreferencesDialogModel(principal);
      }
      finally {
         ThreadContext.setContextPrincipal(null);
      }
   }

   // the security filters put the request's principal on the thread
   private PreferencesDialogModel post(Principal principal, PreferencesDialogModel model,
                                       MockHttpServletRequest request,
                                       MockHttpServletResponse response)
   {
      ThreadContext.setContextPrincipal(principal);
      request.setUserPrincipal(principal);

      try {
         return controller.setPreferencesDialogModel(model, principal, request, response);
      }
      finally {
         ThreadContext.setContextPrincipal(null);
      }
   }

   private void assertNoAppearanceWrite() {
      userEnv.verify(() -> UserEnv.setProperty(any(Principal.class),
                                               eq(ShellDarkMode.USER_PREFERENCE), any()),
                     never());
   }

   private static void assertNotOffered(PreferencesDialogModel model) {
      assertFalse(model.isShellAppearanceVisible(), "visible");
      assertFalse(model.isShellAppearanceLocked(), "nothing new leaks: locked");
      assertFalse(model.isShellDefaultDark(), "nothing new leaks: default");
      assertNull(model.getShellAppearance(), "nothing new leaks: appearance");
      assertNull(model.getShellDark());
   }

   private static void assertNoCookie(MockHttpServletResponse response) {
      assertNull(response.getCookie(ShellDarkMode.COOKIE));
      assertTrue(response.getHeaders("Set-Cookie").isEmpty(), "no Set-Cookie");
   }

   private static void assertExpired(MockHttpServletResponse response) {
      Cookie cookie = response.getCookie(ShellDarkMode.COOKIE);
      assertNotNull(cookie, "the cookie is expired");
      assertEquals(0, cookie.getMaxAge(), "max-age");
   }
}
