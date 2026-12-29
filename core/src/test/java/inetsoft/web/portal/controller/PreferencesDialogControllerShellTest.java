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
import inetsoft.web.portal.CustomCssSource;
import inetsoft.web.portal.ShellDarkMode;
import inetsoft.web.portal.model.PreferencesDialogModel;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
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
   private PortalThemesManager portalThemes;
   private SecurityEngine securityEngine;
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

      securityEngine = mock(SecurityEngine.class);
      when(securityEngine.getSecurityProvider()).thenReturn(mock(SecurityProvider.class));
      portalThemes = mock(PortalThemesManager.class);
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
      CustomCssSource.removeAll(ORG);
      SreeEnv.remove("security.enabled");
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
      SreeEnv.setProperty("security.enabled", "true");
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
      SreeEnv.setProperty("security.enabled", "true");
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
      SreeEnv.setProperty("security.enabled", "true");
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

   // with security on the guest has no Preferences: refused like a switched-off button
   @Test
   void guestCannotWrite() throws Exception {
      SreeEnv.setProperty("security.enabled", "true");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      // a named user in the same organization is offered the row
      assertTrue(get(alice).isShellAppearanceVisible(), "control: a named user");
      post(alice, body(null), new MockHttpServletRequest(), new MockHttpServletResponse());

      when(portalThemes.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON)).thenReturn(false);
      String refusal = assertThrows(java.lang.SecurityException.class, () -> get(alice)).getMessage();
      when(portalThemes.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON)).thenReturn(true);
      clearInvocations(securityEngine);

      for(Principal principal : new Principal[] { guest, null }) {
         assertEquals(refusal, assertThrows(java.lang.SecurityException.class,
                                            () -> get(principal)).getMessage());

         MockHttpServletRequest request = cookieRequest(ShellDarkMode.DARK);
         MockHttpServletResponse response = new MockHttpServletResponse();
         PreferencesDialogModel model = body("light");
         model.setEmail("a@b.com");
         model.setHistoryBarEnabled(true);
         assertEquals(refusal, assertThrows(java.lang.SecurityException.class,
            () -> post(principal, model, request, response)).getMessage());
         assertNoCookie(response);
      }

      userEnv.verify(() -> UserEnv.setProperty(any(), any(), any()), never());
      verifyNoInteractions(securityEngine);
      // the portal itself reads the status for the guest
      assertDoesNotThrow(() -> controller.getHistoryBarStatus(guest));
   }

   // ---- the guest with security off: the choice is the browser's ----

   @ParameterizedTest
   @ValueSource(strings = { ShellDarkMode.LIGHT, ShellDarkMode.DARK })
   void securityOffGuestSavesToTheBrowser(String choice) {
      // the default already shows the choice: it is written all the same
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, ShellDarkMode.DARK.equals(choice) + "");
      MockHttpServletRequest request = new MockHttpServletRequest();
      request.setContextPath("/sree");
      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result = post(guest, body(choice), request, response);
      assertNoAppearanceWrite();

      Cookie cookie = response.getCookie(ShellDarkMode.COOKIE);
      assertNotNull(cookie);
      assertEquals(choice, cookie.getValue());
      assertEquals(60 * 60 * 24 * 365, cookie.getMaxAge());
      assertEquals(ShellDarkMode.DARK.equals(choice), result.getShellDark());

      // the same attributes as a named user's, which is written with security on only
      SreeEnv.setProperty("security.enabled", "true");
      MockHttpServletRequest named = new MockHttpServletRequest();
      named.setContextPath("/sree");
      MockHttpServletResponse namedResponse = new MockHttpServletResponse();
      post(alice, body(choice), named, namedResponse);
      assertEquals(namedResponse.getHeader("Set-Cookie").replaceAll("Expires=[^;]*", ""),
                   response.getHeader("Set-Cookie").replaceAll("Expires=[^;]*", ""));

      SreeEnv.setProperty("security.enabled", "false");

      // saved again with the cookie already there: the year starts again
      response = new MockHttpServletResponse();
      post(guest, body(choice), cookieRequest(choice), response);
      assertEquals(choice, response.getCookie(ShellDarkMode.COOKIE).getValue());
   }

   // the built-in administrator can sign in with security off; saving must not cost the guest of the
   // same browser the choice. Each row differs only in the security switch.
   @ParameterizedTest(name = "security {0}, stored {1}, saves {2}: cookie {3}")
   @CsvSource({
      "false, ,      ,        kept",  "true, ,      ,        expired",
      "false, light, ,        kept",  "true, light, ,        light",
      "false, ,      light,   kept",  "true, ,      light,   light",
      "false, light, default, kept",  "true, light, default, expired"
   })
   void namedUserSavesWithTheGuestsCookie(boolean security, String own, String saved,
                                          String expected)
   {
      MockHttpServletResponse response = new MockHttpServletResponse();
      post(guest, body("dark"), new MockHttpServletRequest(), response);
      String cookie = response.getCookie(ShellDarkMode.COOKIE).getValue();

      SreeEnv.setProperty("security.enabled", security + "");
      stored = own;
      response = new MockHttpServletResponse();
      PreferencesDialogModel result = post(alice, body(saved), cookieRequest(cookie), response);
      assertEquals(Boolean.FALSE, result.getShellDark(), "her own choice or the default");
      assertEquals(saved == null ? own : "default".equals(saved) ? null : saved, stored);

      switch(expected) {
      case "kept" -> assertNoCookie(response);
      case "expired" -> assertExpired(response);
      default -> assertEquals(expected, response.getCookie(ShellDarkMode.COOKIE).getValue());
      }
   }

   @Test
   void securityOffGuestDefaultExpiresTheCookie() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result =
         post(guest, body("default"), cookieRequest(ShellDarkMode.LIGHT), response);
      assertExpired(response);
      assertEquals(Boolean.TRUE, result.getShellDark(), "the default");

      response = new MockHttpServletResponse();
      post(guest, body("default"), new MockHttpServletRequest(), response);
      assertNoCookie(response);
      assertNoAppearanceWrite();
   }

   @ParameterizedTest
   @NullSource
   @ValueSource(strings = { "DARK", "1", "", "true", "dark; Path=/" })
   void securityOffGuestUnknownValueIsNoChange(String value) {
      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result =
         post(guest, body(value), cookieRequest(ShellDarkMode.DARK), response);

      assertNoAppearanceWrite();
      assertNoCookie(response);
      assertEquals(Boolean.TRUE, result.getShellDark(), "the cookie's choice");
   }

   @ParameterizedTest
   @ValueSource(strings = { "light", "default" })
   void securityOffGuestWritesNothingUnderLockOrTheme(String value) throws Exception {
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      MockHttpServletRequest request = cookieRequest(ShellDarkMode.DARK);
      MockHttpServletResponse response = new MockHttpServletResponse();
      PreferencesDialogModel result = post(guest, body(value), request, response);
      assertNoCookie(response);
      assertEquals(Boolean.FALSE, result.getShellDark(), "the locked default");
      PreferencesDialogModel model = get(guest, ShellDarkMode.DARK);
      assertTrue(model.isShellAppearanceVisible());
      assertTrue(model.isShellAppearanceLocked());

      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, null);
      when(themes.isCustomThemeApplied()).thenReturn(true);
      response = new MockHttpServletResponse();
      result = post(guest, body(value), cookieRequest(ShellDarkMode.DARK), response);
      assertNoCookie(response);
      assertNull(result.getShellDark());
      assertNotOffered(get(guest, ShellDarkMode.DARK));
      assertNoAppearanceWrite();
   }

   @Test
   void securityOffGuestReadsTheCookie() throws Exception {
      // a value in the file every guest shares decides nothing
      stored = ShellDarkMode.DARK;

      for(String[] row : new String[][] { { null, "default" }, { "light", "light" },
                                          { "dark", "dark" }, { "1", "default" } })
      {
         PreferencesDialogModel model = get(guest, row[0]);
         assertTrue(model.isShellAppearanceVisible());
         assertEquals(row[1], model.getShellAppearance());
      }

      assertEquals("dark", get(alice, "light").getShellAppearance(), "a named user's is stored");
   }

   @Test
   void securityOffGuestHasNoEmail() throws Exception {
      assertFalse(get(alice).isEmailHidden());
      clearInvocations(securityEngine);

      for(Principal principal : new Principal[] { guest, null }) {
         PreferencesDialogModel model = get(principal);
         assertTrue(model.isEmailHidden());
         assertNull(model.getEmail());
      }

      SecurityProvider provider = mock(SecurityProvider.class);
      when(securityEngine.getSecurityProvider()).thenReturn(provider);

      for(Principal principal : new Principal[] { guest, null }) {
         for(String email : new String[] { "a@b.com", "", null }) {
            PreferencesDialogModel model = body(null);
            model.setEmail(email);
            post(principal, model, new MockHttpServletRequest(), new MockHttpServletResponse());
         }
      }

      verify(provider, never()).getUser(any());
      verify(provider, never()).getAuthenticationProvider();
   }

   @Test
   void securityOffGuestSavesTheHistoryBar() {
      PreferencesDialogModel model = body("dark");
      model.setHistoryBarEnabled(true);
      post(guest, model, new MockHttpServletRequest(), new MockHttpServletResponse());
      userEnv.verify(() -> UserEnv.setProperty(guest, HISTORY_BAR, "true"));
      assertNoAppearanceWrite();

      userEnv.clearInvocations();
      post(guest, body(null), new MockHttpServletRequest(), new MockHttpServletResponse());
      userEnv.verify(() -> UserEnv.setProperty(any(), any(), any()), never());
   }

   // a site that never set an appearance: a named user is offered the row, Default (Light)
   @Test
   void offeredWithDefaultLight() throws Exception {
      SreeEnv.setProperty("security.enabled", "true");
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
      // the guest with security off, default dark: the resolved mode too
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      PreferencesDialogModel model = body(null);
      model.setShellDark(false);
      assertEquals(Boolean.TRUE,
                   post(guest, model, new MockHttpServletRequest(), new MockHttpServletResponse())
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

   // a named user with security on and off, and the guest with security off
   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void customCssHidesAndIgnores(CustomCssSource source) throws Exception {
      for(String lock : new String[] { "false", "true" }) {
         SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, lock);
         assertCustomCssHidesAndIgnores(source, alice, true);
         assertCustomCssHidesAndIgnores(source, alice, false);
         assertCustomCssHidesAndIgnores(source, guest, false);
      }
   }

   private void assertCustomCssHidesAndIgnores(CustomCssSource source, Principal principal,
                                               boolean security) throws Exception
   {
      SreeEnv.setProperty("security.enabled", security + "");
      stored = ShellDarkMode.DARK;
      assertTrue(get(principal, ShellDarkMode.DARK).isShellAppearanceVisible(), "control");
      source.add();
      assertNotOffered(get(principal, ShellDarkMode.DARK));

      for(String value : new String[] { "dark", "light", "default" }) {
         userEnv.clearInvocations();
         MockHttpServletRequest request = cookieRequest(ShellDarkMode.DARK);
         MockHttpSession session = new MockHttpSession();
         session.setAttribute(ShellDarkMode.COOKIE, ShellDarkMode.DARK);
         request.setSession(session);
         MockHttpServletResponse response = new MockHttpServletResponse();
         PreferencesDialogModel model = body(value);
         model.setHistoryBarEnabled(true);
         PreferencesDialogModel result = post(principal, model, request, response);

         assertNoAppearanceWrite();
         assertNoCookie(response);
         assertEquals(ShellDarkMode.DARK, session.getAttribute(ShellDarkMode.COOKIE));
         assertNull(result.getShellDark());
         // the rest of the dialog is saved
         userEnv.verify(() -> UserEnv.setProperty(principal, HISTORY_BAR, "true"));
      }

      // the choice is still there without the Custom CSS
      CustomCssSource.removeAll();
      PreferencesDialogModel model = get(principal, ShellDarkMode.DARK);
      assertTrue(model.isShellAppearanceVisible());
      assertEquals(ShellDarkMode.DARK, model.getShellAppearance());
      userEnv.clearInvocations();
   }

   // the control of the test above: without the Custom CSS the same request saves the choice
   @Test
   void withoutCustomCssTheChoiceIsSaved() {
      MockHttpServletRequest request = cookieRequest(ShellDarkMode.DARK);
      MockHttpSession session = new MockHttpSession();
      session.setAttribute(ShellDarkMode.COOKIE, ShellDarkMode.DARK);
      request.setSession(session);
      MockHttpServletResponse response = new MockHttpServletResponse();
      post(guest, body("light"), request, response);
      assertEquals(ShellDarkMode.LIGHT, response.getCookie(ShellDarkMode.COOKIE).getValue());
      assertEquals(ShellDarkMode.LIGHT, session.getAttribute(ShellDarkMode.COOKIE));

      post(alice, body("light"), new MockHttpServletRequest(), new MockHttpServletResponse());
      assertEquals(ShellDarkMode.LIGHT, stored);
   }

   // the organization's own value counts for its users only
   @Test
   void customCssOfTheOrganizationHides() throws Exception {
      String other = "org2";
      Principal bob = new SRPrincipal(new IdentityID("bob", other), new IdentityID[0],
                                      new String[0], other, 1L);
      SreeEnv.setProperty(
         CustomCssSource.orgProperty(ORG, CustomCssSource.CUSTOM_CSS_PROPERTY), "a.css");
      assertNotOffered(get(alice));
      assertTrue(get(bob).isShellAppearanceVisible());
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

   private static MockHttpServletRequest cookieRequest(String value) {
      MockHttpServletRequest request = new MockHttpServletRequest();

      if(value != null) {
         request.setCookies(new Cookie(ShellDarkMode.COOKIE, value));
      }

      return request;
   }

   private PreferencesDialogModel get(Principal principal) throws Exception {
      return get(principal, null);
   }

   private PreferencesDialogModel get(Principal principal, String cookie) throws Exception {
      ThreadContext.setContextPrincipal(principal);

      try {
         return controller.getPreferencesDialogModel(principal, cookieRequest(cookie));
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
