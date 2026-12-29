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

import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.UserEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.CustomTheme;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.PortalCustomCss;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.util.DataSpace;
import inetsoft.util.ThreadContext;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.Set;

import static inetsoft.web.portal.ShellDarkMode.Resolution.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ShellDarkModeTest {
   private static final String ORG = "org1";
   private static final String ORG_PROPERTY =
      PropertiesEngine.getOrgPropertyPrefix(ORG) + ShellDarkMode.PROPERTY;
   private static final String ORG_LOCK_PROPERTY =
      PropertiesEngine.getOrgPropertyPrefix(ORG) + ShellDarkMode.LOCK_PROPERTY;

   private MockedStatic<UserEnv> userEnv;
   private Principal user;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(null);
      user = () -> "alice~;~" + ORG;
      userEnv = mockStatic(UserEnv.class);
      userEnv.when(() -> UserEnv.getProperty(any(Principal.class), eq(ShellDarkMode.USER_PREFERENCE)))
         .thenReturn(null);
   }

   @AfterEach
   void tearDown() {
      userEnv.close();
      CustomCssSource.removeAll(ORG);
      SreeEnv.remove("security.enabled");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, null);
      SreeEnv.setProperty(ORG_PROPERTY, null);
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, null);
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, null);
      SreeEnv.setProperty("same.site", null);
      SreeEnv.setProperty("secure.cookie", null);
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   // ---- default: off means off ----

   @Test
   void defaultIsLight() {
      assertFalse(ShellDarkMode.isDark(null, false));
      assertFalse(ShellDarkMode.isDark(user, false));
   }

   @Test
   void shippedDefaultIsFalse() {
      assertEquals("false", SreeEnv.getProperty(ShellDarkMode.PROPERTY));
      assertEquals("false", SreeEnv.getProperty(ShellDarkMode.LOCK_PROPERTY));
      assertFalse(ShellDarkMode.isLocked(null));
   }

   // ---- property ----

   @Test
   void sitePropertyTurnsShellDark() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      assertTrue(ShellDarkMode.isDark(null, false));
      assertTrue(ShellDarkMode.isDark(user, false));
   }

   @Test
   void portalAndLoginReadTheValueTheSameWay() {
      // a value saved with surrounding spaces must not give a dark login page and a light portal
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, " true ");

      assertTrue(ShellDarkMode.isDark(null, false));
      assertTrue(ShellDarkMode.isLoginDark(new MockHttpServletRequest(), null, false));
   }

   // ---- custom theme wins ----

   @Test
   void customThemeIsNeverDark() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      preference(ShellDarkMode.DARK);

      assertFalse(ShellDarkMode.isDark(user, true));
   }

   // ---- user preference ----

   @Test
   void userDarkOverridesLightDefault() {
      preference(ShellDarkMode.DARK);

      assertTrue(ShellDarkMode.isDark(user, false));
   }

   @Test
   void userLightOverridesDarkDefault() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      preference(ShellDarkMode.LIGHT);

      assertFalse(ShellDarkMode.isDark(user, false));
   }

   @Test
   void unknownPreferenceFallsBackToDefault() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      preference("purple");

      assertTrue(ShellDarkMode.isDark(user, false));
   }

   @Test
   void noPrincipalSkipsPreferenceLookup() {
      ShellDarkMode.isDark(null, false);

      userEnv.verify(() -> UserEnv.getProperty(any(Principal.class), any(String.class)), never());
   }

   // ---- what decided the mode ----

   @Test
   void resolveOrder() {
      assertEquals(DEFAULT_LIGHT, ShellDarkMode.resolve(user, false));
      preference(ShellDarkMode.DARK);
      assertEquals(USER_DARK, ShellDarkMode.resolve(user, false));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertEquals(THEME, ShellDarkMode.resolve(user, true));
      preference(ShellDarkMode.LIGHT);
      assertEquals(USER_LIGHT, ShellDarkMode.resolve(user, false));
      preference(null);
      assertEquals(DEFAULT_DARK, ShellDarkMode.resolve(user, false));
      assertEquals(DEFAULT_DARK, ShellDarkMode.resolve(null, false));
   }

   @Test
   void resolutionFlags() {
      for(ShellDarkMode.Resolution resolution : ShellDarkMode.Resolution.values()) {
         assertEquals(resolution == USER_DARK || resolution == DEFAULT_DARK ||
                      resolution == LOCKED_DARK, resolution.dark(), resolution.name());
         assertEquals(resolution == USER_DARK || resolution == USER_LIGHT, resolution.byUser(),
                      resolution.name());
         assertEquals(resolution == LOCKED_DARK || resolution == LOCKED_LIGHT, resolution.locked(),
                      resolution.name());
      }
   }

   // ---- the admin lock ----

   @Test
   void lockOverridesPreference() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      preference(ShellDarkMode.LIGHT);
      assertEquals(LOCKED_DARK, ShellDarkMode.resolve(user, false));

      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "false");
      assertEquals(USER_LIGHT, ShellDarkMode.resolve(user, false));

      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      preference(ShellDarkMode.DARK);
      assertEquals(LOCKED_LIGHT, ShellDarkMode.resolve(user, false));
   }

   // the portal finds the organization's lock through the thread's principal, and the
   // organization's own value wins over the site's
   @Test
   void resolveReadsOrganizationLock() {
      Principal member = new SRPrincipal(
         new IdentityID("alice", ORG), new IdentityID[0], new String[0], ORG, 1L);
      SreeEnv.setProperty(ORG_PROPERTY, "true");
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "false");
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "true");
      preference(ShellDarkMode.LIGHT);

      // without a principal on the thread only the site values are read
      assertEquals(USER_LIGHT, ShellDarkMode.resolve(member, false));

      ThreadContext.setContextPrincipal(member);
      assertEquals(LOCKED_DARK, ShellDarkMode.resolve(member, false));
      SreeEnv.setProperty(ORG_PROPERTY, "false");
      preference(ShellDarkMode.DARK);
      assertEquals(LOCKED_LIGHT, ShellDarkMode.resolve(member, false));

      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "false");
      assertEquals(USER_DARK, ShellDarkMode.resolve(member, false));
   }

   // a locked mode is never the user's choice, so it is never remembered
   @Test
   void lockedWritesNoCookie() {
      SreeEnv.setProperty("security.enabled", "true");
      for(String sameSite : new String[] { "Lax", "None" }) {
         SreeEnv.setProperty("same.site", sameSite);
         MockHttpServletRequest userRequest = new MockHttpServletRequest();
         userRequest.setContextPath("/sree");
         Cookie written = ShellDarkMode.getCookieUpdate(userRequest, USER_DARK);
         MockHttpServletRequest request = cookie(ShellDarkMode.DARK);
         request.setContextPath("/sree");
         Cookie expiring = ShellDarkMode.getCookieUpdate(request, LOCKED_DARK);

         assertNotNull(expiring, sameSite);
         assertEquals(ShellDarkMode.COOKIE, expiring.getName(), sameSite);
         assertEquals(0, expiring.getMaxAge(), sameSite);
         assertEquals(written.getPath(), expiring.getPath(), sameSite);
         assertEquals(written.getSecure(), expiring.getSecure(), sameSite);
         assertNull(ShellDarkMode.getCookieUpdate(new MockHttpServletRequest(), LOCKED_DARK),
                    sameSite);
      }

      // what the portal does: the user chose dark, the lock decides
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      preference(ShellDarkMode.DARK);
      ShellDarkMode.Resolution resolution = ShellDarkMode.resolve(user, false);
      assertEquals(0, ShellDarkMode.getCookieUpdate(cookie(ShellDarkMode.DARK), resolution)
         .getMaxAge());
      assertNull(ShellDarkMode.getCookieUpdate(new MockHttpServletRequest(), resolution));

      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "false");
      resolution = ShellDarkMode.resolve(user, false);
      assertNull(ShellDarkMode.getCookieUpdate(cookie(ShellDarkMode.DARK), resolution));
      assertEquals("dark", ShellDarkMode.getCookieUpdate(new MockHttpServletRequest(), resolution)
         .getValue());
   }

   @Test
   void loginIgnoresCookieUnderLock() {
      MockHttpServletRequest request = cookie(ShellDarkMode.DARK);
      SreeEnv.setProperty(ORG_PROPERTY, "false");
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "true");
      assertFalse(ShellDarkMode.isLoginDark(request, ORG, false));

      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "false");
      assertTrue(ShellDarkMode.isLoginDark(request, ORG, false));
   }

   @Test
   void lockSiteFallback() {
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      assertTrue(ShellDarkMode.isLocked(ORG));
      assertTrue(ShellDarkMode.isLocked(null));

      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "false");
      assertFalse(ShellDarkMode.isLocked(ORG));
      assertTrue(ShellDarkMode.isLocked(null));

      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "false");
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, " true ");
      assertTrue(ShellDarkMode.isLocked(ORG));
      assertFalse(ShellDarkMode.isLocked(null));
   }

   @Test
   void serverPageNamedUserUnderLock() {
      preference(ShellDarkMode.DARK);
      MockHttpServletRequest request = new MockHttpServletRequest();
      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "true");
      assertFalse(ShellDarkMode.isServerPageDark(request, user, ORG, null, false));

      SreeEnv.setProperty(ORG_LOCK_PROPERTY, "false");
      assertTrue(ShellDarkMode.isServerPageDark(request, user, ORG, null, false));
   }

   @Test
   void themeBeatsLock() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      preference(ShellDarkMode.LIGHT);

      assertEquals(THEME, ShellDarkMode.resolve(user, true));
      assertEquals(LOCKED_DARK, ShellDarkMode.resolve(user, false));
   }

   // ---- Custom CSS ----

   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void customCssIsNeverDark(CustomCssSource source) {
      Runnable[] darks = {
         () -> SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true"),
         () -> SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true"),
         () -> {
            SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, null);
            SreeEnv.setProperty(ShellDarkMode.PROPERTY, null);
            preference(ShellDarkMode.DARK);
         }
      };
      ShellDarkMode.Resolution[] expected = { DEFAULT_DARK, LOCKED_DARK, USER_DARK };

      for(int i = 0; i < darks.length; i++) {
         darks[i].run();
         assertEquals(expected[i], ShellDarkMode.resolve(user, false));
         assertEquals(expected[i], ShellDarkMode.resolve(request(), user, false));

         source.add();
         assertEquals(CUSTOM_CSS, ShellDarkMode.resolve(user, false));
         assertEquals(CUSTOM_CSS, ShellDarkMode.resolve(request(), user, false));
         assertFalse(ShellDarkMode.isDark(user, false));
         assertEquals(THEME, ShellDarkMode.resolve(user, true), "a theme decides first");

         CustomCssSource.removeAll();
         assertEquals(expected[i], ShellDarkMode.resolve(user, false));
      }
   }

   // a light mode keeps what decided it, so a light choice is still remembered for the login page
   @Test
   void customCssLeavesALightModeAlone() {
      CustomCssSource.CUSTOM_CSS.add();
      assertEquals(DEFAULT_LIGHT, ShellDarkMode.resolve(user, false));
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      preference(ShellDarkMode.LIGHT);
      assertEquals(USER_LIGHT, ShellDarkMode.resolve(user, false));
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      SreeEnv.setProperty(ShellDarkMode.LOCK_PROPERTY, "true");
      assertEquals(LOCKED_LIGHT, ShellDarkMode.resolve(user, false));
   }

   @Test
   void pageThatKnowsItsCustomCssIsNotAskedAgain() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      CustomCssSource.CUSTOM_CSS.add();
      assertEquals(DEFAULT_DARK, ShellDarkMode.resolve(request(), user, false, false));
      CustomCssSource.removeAll();
      assertEquals(CUSTOM_CSS, ShellDarkMode.resolve(request(), user, false, true));
      assertEquals(THEME, ShellDarkMode.resolve(request(), user, true, true));
   }

   @Test
   void customCssCookieIsATheme() {
      for(boolean security : new boolean[] { true, false }) {
         SreeEnv.setProperty("security.enabled", security + "");

         for(String value : new String[] { ShellDarkMode.DARK, ShellDarkMode.LIGHT, "1" }) {
            Cookie theme = ShellDarkMode.getCookieUpdate(cookie(value), THEME);
            Cookie customCss = ShellDarkMode.getCookieUpdate(cookie(value), CUSTOM_CSS);
            boolean expired = security || "1".equals(value);
            assertEquals(expired, theme != null, "premise");
            assertEquals(expired, customCss != null, security + ", " + value);

            if(expired) {
               assertEquals(0, customCss.getMaxAge());
            }
         }

         assertNull(ShellDarkMode.getCookieUpdate(request(), CUSTOM_CSS));
      }
   }

   @ParameterizedTest
   @EnumSource(CustomCssSource.class)
   void customCssIsNotOffered(CustomCssSource source) {
      for(Principal principal : new Principal[] { user, () -> "anonymous", null }) {
         for(String org : new String[] { ORG, null }) {
            assertTrue(ShellDarkMode.isAppearanceOffered(principal, org, false));
            source.add();
            assertFalse(ShellDarkMode.isAppearanceOffered(principal, org, false));
            CustomCssSource.removeAll();
            assertTrue(ShellDarkMode.isAppearanceOffered(principal, org, false));
         }
      }
   }

   // the organization is the given one, not the thread's
   @Test
   void customCssOfAnOrganization() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      SreeEnv.setProperty(CustomCssSource.orgProperty(ORG, CustomCssSource.CUSTOM_CSS_PROPERTY),
                          "a.css");
      Principal guest = () -> "anonymous~;~" + ORG;

      assertFalse(ShellDarkMode.isAppearanceOffered(user, ORG, false));
      assertTrue(ShellDarkMode.isAppearanceOffered(user, "org2", false));
      assertFalse(ShellDarkMode.isLoginDark(request(), ORG, false));
      assertTrue(ShellDarkMode.isLoginDark(request(), null, false));
      assertFalse(ShellDarkMode.isServerPageDark(request(), user, ORG, null, false));
      assertTrue(ShellDarkMode.isServerPageDark(request(), user, "org2", ORG, false));

      // the guest: either of the login page's organization and the guest's own
      assertFalse(ShellDarkMode.isServerPageDark(navigation("document"), guest, ORG, null, false));
      assertFalse(ShellDarkMode.isServerPageDark(navigation("document"), guest, "org2", ORG, false));
      assertTrue(ShellDarkMode.isServerPageDark(navigation("document"), guest, "org2", null, false));
      // an unknown visitor has no organization of their own
      assertTrue(ShellDarkMode.isServerPageDark(navigation("document"), null, ORG, null, false));
   }

   // the files are listed only when the mode would be dark, and once
   @Test
   void customCssIsLookedUpLast() {
      PortalCustomCss check = mock(PortalCustomCss.class);
      Principal guest = () -> "anonymous~;~" + ORG;

      try(MockedStatic<PortalCustomCss> customCss =
             mockStatic(PortalCustomCss.class, CALLS_REAL_METHODS))
      {
         customCss.when(PortalCustomCss::getInstance).thenReturn(check);
         ShellDarkMode.resolve(user, false);
         ShellDarkMode.isLoginDark(request(), ORG, false);
         ShellDarkMode.isServerPageDark(request(), user, ORG, null, false);
         ShellDarkMode.isServerPageDark(navigation("document"), guest, ORG, null, false);
         ShellDarkMode.isAppearanceOffered(user, ORG, true);
         SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
         ShellDarkMode.resolve(user, true);
         ShellDarkMode.isServerPageDark(navigation("iframe"), user, ORG, null, false);
         verifyNoInteractions(check);

         assertTrue(ShellDarkMode.isServerPageDark(
            navigation("document"), guest, ORG, ORG, false));
         verify(check, times(1)).isPresent(ORG);
         verifyNoMoreInteractions(check);
         assertEquals(DEFAULT_DARK, ShellDarkMode.resolve(user, false));
         verify(check, times(1)).isPresent();
         verifyNoMoreInteractions(check);
      }
   }

   // if the data space can't be read the shell is light, and nothing fails
   @Test
   void failedCustomCssCheckIsLight() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      DataSpace noFolderTest = mock(DataSpace.class);
      when(noFolderTest.isDirectory(any())).thenThrow(new RuntimeException("test"));
      DataSpace noList = mock(DataSpace.class);
      when(noList.isDirectory("web-assets")).thenReturn(true);
      when(noList.list(any())).thenThrow(new RuntimeException("test"));
      DataSpace noNestedList = mock(DataSpace.class);
      when(noNestedList.isDirectory("web-assets")).thenReturn(true);
      when(noNestedList.isDirectory("web-assets/sub")).thenReturn(true);
      when(noNestedList.list("web-assets")).thenReturn(new String[] { "sub" });
      when(noNestedList.list("web-assets/sub")).thenThrow(new RuntimeException("test"));

      try(MockedStatic<PortalCustomCss> customCss =
             mockStatic(PortalCustomCss.class, CALLS_REAL_METHODS))
      {
         assertCheckedModes(true);

         for(DataSpace dataSpace : new DataSpace[] { noFolderTest, noList, noNestedList }) {
            customCss.when(PortalCustomCss::getInstance)
               .thenReturn(new PortalCustomCss(dataSpace));
            assertCheckedModes(false);
         }

         customCss.when(PortalCustomCss::getInstance).thenThrow(new RuntimeException("no bean"));
         assertCheckedModes(false);
      }
   }

   private void assertCheckedModes(boolean dark) {
      assertEquals(dark ? DEFAULT_DARK : CUSTOM_CSS, ShellDarkMode.resolve(user, false));
      assertEquals(dark, ShellDarkMode.isLoginDark(request(), null, false));
      assertEquals(dark, ShellDarkMode.isServerPageDark(request(), user, ORG, null, false));
      assertEquals(dark, isAnonymousPageDark(navigation("document")));
      assertEquals(dark, ShellDarkMode.isAppearanceOffered(user, ORG, false));
   }

   // ---- the Appearance offer ----

   @Test
   void appearanceOffered() {
      SreeEnv.setProperty("security.enabled", "true");
      SreeEnv.setProperty(ORG_PROPERTY, "true");
      assertFalse(ShellDarkMode.isAppearanceOffered(null, ORG, false));

      // with security on the guest has no choice
      for(String name : new String[] { "anonymous~;~" + ORG, "anonymous" }) {
         Principal guest = () -> name;
         assertFalse(ShellDarkMode.isAppearanceOffered(guest, ORG, false), name);
      }

      assertTrue(ShellDarkMode.isAppearanceOffered(user, ORG, false));
      assertFalse(ShellDarkMode.isAppearanceOffered(user, ORG, true));

      // default light: still offered to every named user, whatever is stored
      SreeEnv.setProperty(ORG_PROPERTY, "false");
      assertTrue(ShellDarkMode.isAppearanceOffered(user, ORG, false));
      preference(ShellDarkMode.LIGHT);
      assertTrue(ShellDarkMode.isAppearanceOffered(user, ORG, false));
      preference("x");
      assertTrue(ShellDarkMode.isAppearanceOffered(user, ORG, false));
      assertFalse(ShellDarkMode.isAppearanceOffered(user, ORG, true));

      for(String name : new String[] { "anonymous~;~" + ORG, "anonymous" }) {
         Principal guest = () -> name;
         assertFalse(ShellDarkMode.isAppearanceOffered(guest, ORG, false), name);
      }
   }

   // with security off every visitor is the guest, whose choice is the browser's
   @Test
   void appearanceOfferedToGuestWithSecurityOff() {
      for(Principal guest : new Principal[] { () -> "anonymous~;~" + ORG, () -> "anonymous", null }) {
         assertTrue(ShellDarkMode.isBrowserChoice(guest));
         assertTrue(ShellDarkMode.isAppearanceOffered(guest, ORG, false));
         assertFalse(ShellDarkMode.isAppearanceOffered(guest, ORG, true));
      }

      assertFalse(ShellDarkMode.isBrowserChoice(user));
      assertFalse(ShellDarkMode.isBrowserChoice(() -> "Anonymous1~;~" + ORG));
      SreeEnv.setProperty("security.enabled", "true");
      assertFalse(ShellDarkMode.isBrowserChoice(() -> "anonymous"));
      assertFalse(ShellDarkMode.isBrowserChoice(null));
   }

   // (guard) the release flips no default: with no keys anywhere the shell is light, no cookie
   @Test
   void absentStaysLight() {
      SreeEnv.setProperty("security.enabled", "true");
      assertEquals(DEFAULT_LIGHT, ShellDarkMode.resolve(user, false));
      assertEquals(DEFAULT_LIGHT, ShellDarkMode.resolve(null, false));
      assertFalse(ShellDarkMode.isDefaultDark(ORG));
      assertFalse(ShellDarkMode.isLocked(ORG));
      assertNull(ShellDarkMode.getCookieUpdate(new MockHttpServletRequest(),
                                               ShellDarkMode.resolve(user, false)));
   }

   // the one reader of the stored choice: exactly light or dark, anything else is none
   @Test
   void userChoice() {
      assertNull(ShellDarkMode.getUserChoice(user), "none");
      assertNull(ShellDarkMode.getUserChoice(null), "no user");
      preference(ShellDarkMode.LIGHT);
      assertEquals(ShellDarkMode.LIGHT, ShellDarkMode.getUserChoice(user));
      preference(ShellDarkMode.DARK);
      assertEquals(ShellDarkMode.DARK, ShellDarkMode.getUserChoice(user));

      for(String garbage : new String[] { "DARK", "x", "", " dark" }) {
         preference(garbage);
         assertNull(ShellDarkMode.getUserChoice(user), garbage);
      }
   }

   // ---- explicit organization (login page, no principal on the thread) ----

   @Test
   void orgValueOverridesSiteValue() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      SreeEnv.setProperty(ORG_PROPERTY, "true");

      assertTrue(ShellDarkMode.isDefaultDark(ORG));
   }

   @Test
   void orgLightOverridesSiteDark() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      SreeEnv.setProperty(ORG_PROPERTY, "false");

      assertFalse(ShellDarkMode.isDefaultDark(ORG));
   }

   @Test
   void orgWithoutValueFallsBackToSite() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      assertTrue(ShellDarkMode.isDefaultDark(ORG));
      assertTrue(ShellDarkMode.isDefaultDark(null));
   }

   // ---- cookie ----

   @Test
   void cookieWrittenOnlyForPreference() {
      SreeEnv.setProperty("security.enabled", "true");
      assertNull(ShellDarkMode.getCookieUpdate(new MockHttpServletRequest(), DEFAULT_DARK));
      assertEquals("dark", ShellDarkMode.getCookieUpdate(
         new MockHttpServletRequest(), USER_DARK).getValue());
      assertEquals("light", ShellDarkMode.getCookieUpdate(
         new MockHttpServletRequest(), USER_LIGHT).getValue());
      assertNull(ShellDarkMode.getCookieUpdate(cookie("dark"), USER_DARK));
   }

   @Test
   void lightWithoutCookieWritesNothing() {
      SreeEnv.setProperty("security.enabled", "true");
      assertNull(ShellDarkMode.getCookieUpdate(new MockHttpServletRequest(), DEFAULT_LIGHT));
   }

   @Test
   void preferenceDarkRemembersDark() {
      SreeEnv.setProperty("security.enabled", "true");
      Cookie cookie = ShellDarkMode.getCookieUpdate(new MockHttpServletRequest(), USER_DARK);

      assertNotNull(cookie);
      assertEquals(ShellDarkMode.COOKIE, cookie.getName());
      assertEquals("dark", cookie.getValue());
      assertTrue(cookie.getMaxAge() > 0);
      assertTrue(cookie.isHttpOnly());
      assertEquals("/", cookie.getPath());
      assertEquals("Lax", cookie.getAttribute("SameSite"));
      assertFalse(cookie.getSecure());
   }

   @Test
   void unchangedModeWritesNothing() {
      SreeEnv.setProperty("security.enabled", "true");
      assertNull(ShellDarkMode.getCookieUpdate(cookie("dark"), USER_DARK));
      assertNull(ShellDarkMode.getCookieUpdate(cookie("light"), USER_LIGHT));
   }

   @ParameterizedTest
   @ValueSource(strings = { "light", "1", "0", "", "x" })
   void preferenceReplacesAnyOtherCookie(String value) {
      SreeEnv.setProperty("security.enabled", "true");
      Cookie cookie = ShellDarkMode.getCookieUpdate(cookie(value), USER_DARK);

      assertNotNull(cookie);
      assertEquals("dark", cookie.getValue());
      assertTrue(cookie.getMaxAge() > 0);
   }

   @Test
   void lightAfterDarkExpiresCookie() {
      SreeEnv.setProperty("security.enabled", "true");
      Cookie cookie = ShellDarkMode.getCookieUpdate(cookie("dark"), DEFAULT_LIGHT);

      assertNotNull(cookie);
      assertEquals(0, cookie.getMaxAge());
   }

   // a browser drops a deletion whose path differs, or a SameSite=None one that isn't secure, so
   // the expiring cookie has the attributes of the written one
   @ParameterizedTest
   @ValueSource(strings = { "1", "0", "dark", "light", "x", "" })
   void defaultOrThemeExpiresAnyCookie(String value) {
      SreeEnv.setProperty("security.enabled", "true");
      for(String sameSite : new String[] { "Lax", "None" }) {
         SreeEnv.setProperty("same.site", sameSite);

         for(ShellDarkMode.Resolution resolution :
            new ShellDarkMode.Resolution[] { DEFAULT_DARK, DEFAULT_LIGHT, THEME })
         {
            MockHttpServletRequest request = cookie(value);
            request.setContextPath("/sree");
            MockHttpServletRequest userRequest = new MockHttpServletRequest();
            userRequest.setContextPath("/sree");
            Cookie written = ShellDarkMode.getCookieUpdate(userRequest, USER_DARK);
            Cookie expiring = ShellDarkMode.getCookieUpdate(request, resolution);
            String message = resolution + ", SameSite=" + sameSite;

            assertNotNull(expiring, message);
            assertEquals(ShellDarkMode.COOKIE, expiring.getName(), message);
            assertEquals(0, expiring.getMaxAge(), message);
            assertEquals("/sree", expiring.getPath(), message);
            assertEquals("None".equals(sameSite), expiring.getSecure(), message);
            assertEquals(written.getPath(), expiring.getPath(), message);
            assertEquals(written.getSecure(), expiring.getSecure(), message);
            assertEquals(written.isHttpOnly(), expiring.isHttpOnly(), message);
            assertEquals(written.getAttribute("SameSite"), expiring.getAttribute("SameSite"),
                         message);
         }
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void noPreferenceNoCookie(boolean dark) {
      SreeEnv.setProperty("security.enabled", "true");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, Boolean.toString(dark));

      for(boolean themed : new boolean[] { true, false }) {
         for(Principal principal : new Principal[] { user, null }) {
            assertNull(ShellDarkMode.getCookieUpdate(
               new MockHttpServletRequest(), ShellDarkMode.resolve(principal, themed)));
         }
      }
   }

   @Test
   void otherCookiesAreLeftAlone() {
      SreeEnv.setProperty("security.enabled", "true");
      MockHttpServletRequest request = request(new Cookie("other", "dark"));

      assertNull(ShellDarkMode.getCookieUpdate(request, DEFAULT_LIGHT));
      assertNull(ShellDarkMode.readCookie(request));
   }

   @Test
   void cookieUsesContextPath() {
      SreeEnv.setProperty("security.enabled", "true");
      MockHttpServletRequest request = new MockHttpServletRequest();
      request.setContextPath("/sree");

      assertEquals("/sree", ShellDarkMode.getCookieUpdate(request, USER_DARK).getPath());
   }

   @Test
   void cookieIsSecureWhenRequired() {
      SreeEnv.setProperty("security.enabled", "true");
      MockHttpServletRequest secureRequest = new MockHttpServletRequest();
      secureRequest.setSecure(true);
      assertTrue(ShellDarkMode.getCookieUpdate(secureRequest, USER_DARK).getSecure());

      SreeEnv.setProperty("same.site", "None");
      Cookie crossSite = ShellDarkMode.getCookieUpdate(new MockHttpServletRequest(), USER_DARK);
      assertEquals("None", crossSite.getAttribute("SameSite"));
      assertTrue(crossSite.getSecure());
   }

   @ParameterizedTest
   @ValueSource(strings = { "yes", "1", "0", "" })
   void malformedCookieIsIgnored(String value) {
      assertNull(ShellDarkMode.readCookie(cookie(value)));
   }

   // ---- embed ----

   @Test
   void embedUrlsAreRecognized() {
      assertTrue(ShellDarkMode.isEmbedUrl("/app/embed/chart/global/Dash/Chart1", ""));
      assertTrue(ShellDarkMode.isEmbedUrl("app/embed/chart/global/Dash/Chart1", null));
      assertTrue(ShellDarkMode.isEmbedUrl("/sree/app/embed/chart/global/Dash/Chart1", "/sree"));
      assertTrue(ShellDarkMode.isEmbedUrl(
         "http://localhost:8080/sree/app/embed/chart/global/Dash/Chart1?a=1#x", "/sree"));
      assertTrue(ShellDarkMode.isEmbedUrl("/app/embed/chart/global/Dash/Chart1?x=/app/portal", ""));
   }

   @Test
   void otherUrlsAreNotEmbed() {
      assertFalse(ShellDarkMode.isEmbedUrl(null, ""));
      assertFalse(ShellDarkMode.isEmbedUrl("", ""));
      assertFalse(ShellDarkMode.isEmbedUrl("/app/portal", ""));
      assertFalse(ShellDarkMode.isEmbedUrl("/app/embedded/x", ""));
      assertFalse(ShellDarkMode.isEmbedUrl("/app/portal?next=/app/embed/chart/x", ""));
      assertFalse(ShellDarkMode.isEmbedUrl("http://localhost:8080/app/portal", "/sree"));
   }

   // ---- login ----

   @Test
   void loginFollowsRememberedDark() {
      assertTrue(ShellDarkMode.isLoginDark(
         request(remembered(ShellDarkMode.DARK)), null, false));
   }

   // the values written before the cookie was limited to the user's choice
   @Test
   void legacyCookieIgnoredAtLogin() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      assertFalse(ShellDarkMode.isLoginDark(cookie("1"), null, false));
      assertTrue(ShellDarkMode.isLoginDark(cookie("dark"), null, false));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertTrue(ShellDarkMode.isLoginDark(cookie("0"), null, false));
      assertFalse(ShellDarkMode.isLoginDark(cookie("light"), null, false));
   }

   @Test
   void loginWithoutCookieUsesDefault() {
      assertFalse(ShellDarkMode.isLoginDark(new MockHttpServletRequest(), null, false));

      SreeEnv.setProperty(ORG_PROPERTY, "true");
      assertTrue(ShellDarkMode.isLoginDark(new MockHttpServletRequest(), ORG, false));
   }

   @Test
   void loginWithCustomThemeIsNeverDark() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      assertFalse(ShellDarkMode.isLoginDark(
         request(remembered(ShellDarkMode.DARK)), null, true));
   }

   // ---- server pages (signup, signup detail, restricted, error) ----

   @Test
   void serverPageThemeIsLight() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletRequest request = navigation("document", remembered(ShellDarkMode.DARK));

      assertFalse(ShellDarkMode.isServerPageDark(request, null, null, null, true));
      assertTrue(ShellDarkMode.isServerPageDark(request, null, null, null, false));
   }

   @Test
   void serverPageThemeIsLightForUser() {
      preference(ShellDarkMode.DARK);
      MockHttpServletRequest request = new MockHttpServletRequest();

      assertFalse(ShellDarkMode.isServerPageDark(request, user, ORG, null, true));
      assertTrue(ShellDarkMode.isServerPageDark(request, user, ORG, null, false));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "jakarta.servlet.forward.request_uri", "jakarta.servlet.error.request_uri"
   })
   void serverPageEmbedForwardIsLight(String attribute) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      for(String contextPath : new String[] { "", "/sree" }) {
         MockHttpServletRequest embed = navigation("document");
         embed.setContextPath(contextPath);
         embed.setAttribute(attribute, contextPath + "/app/embed/chart/global/Dash/Chart1");
         MockHttpServletRequest portal = navigation("document");
         portal.setContextPath(contextPath);
         portal.setAttribute(attribute, contextPath + "/app/portal");

         assertFalse(isAnonymousPageDark(embed), contextPath);
         assertTrue(isAnonymousPageDark(portal), contextPath);

         preference(ShellDarkMode.DARK);
         assertFalse(ShellDarkMode.isServerPageDark(embed, user, ORG, null, false), contextPath);
         assertTrue(ShellDarkMode.isServerPageDark(portal, user, ORG, null, false), contextPath);
      }
   }

   @Test
   void serverPageEmbedRequestIsLight() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      MockHttpServletRequest request = navigation("document");
      request.setContextPath("/sree");

      request.setRequestURI("/sree/app/embed/chart/global/Dash/Chart1");
      assertFalse(isAnonymousPageDark(request));

      request.setRequestURI("/sree/signup.html");
      assertTrue(isAnonymousPageDark(request));
   }

   @ParameterizedTest
   @ValueSource(strings = { "iframe", "IFRAME", "frame" })
   void serverPageFramedIsLight(String destination) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      assertFalse(isAnonymousPageDark(navigation(destination)));
      assertTrue(isAnonymousPageDark(navigation("document")));
   }

   @Test
   void serverPageAnonymousNeedsDocument() {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      assertFalse(isAnonymousPageDark(new MockHttpServletRequest()));
      assertTrue(isAnonymousPageDark(navigation("document")));
      assertTrue(isAnonymousPageDark(navigation("Document")));
      assertFalse(isAnonymousPageDark(navigation("empty")));
   }

   @ParameterizedTest
   @ValueSource(strings = { "anonymous~;~host-org", "anonymous" })
   void serverPageGuestNeedsDocument(String name) {
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      Principal guest = () -> name;
      Principal named = () -> "alice~;~host-org";
      MockHttpServletRequest noHeader = new MockHttpServletRequest();

      assertFalse(ShellDarkMode.isServerPageDark(noHeader, guest, "host-org", null, false));
      assertTrue(ShellDarkMode.isServerPageDark(noHeader, named, "host-org", null, false));

      // the guest follows the login rule, not a preference
      MockHttpServletRequest dark = navigation("document", remembered(ShellDarkMode.DARK));
      MockHttpServletRequest light = navigation("document", remembered(ShellDarkMode.LIGHT));
      assertTrue(ShellDarkMode.isServerPageDark(dark, guest, "host-org", null, false));
      assertFalse(ShellDarkMode.isServerPageDark(light, guest, "host-org", null, false));

      preference(ShellDarkMode.LIGHT);
      assertTrue(ShellDarkMode.isServerPageDark(dark, guest, "host-org", null, false));
      preference(ShellDarkMode.DARK);
      assertFalse(ShellDarkMode.isServerPageDark(light, guest, "host-org", null, false));
   }

   @Test
   void serverPageSecurityOff() {
      // with security off every user is the anonymous user of the default organization
      String orgId = Organization.getDefaultOrganizationID();
      Principal everyone = () -> "anonymous~;~" + orgId;
      MockHttpServletRequest document = navigation("document");
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");

      assertFalse(ShellDarkMode.isServerPageDark(
         new MockHttpServletRequest(), everyone, orgId, orgId, false));
      assertTrue(ShellDarkMode.isServerPageDark(document, everyone, orgId, orgId, false));
      assertFalse(ShellDarkMode.isServerPageDark(
         navigation("document", remembered(ShellDarkMode.LIGHT)), everyone, orgId, orgId,
         false));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      assertFalse(ShellDarkMode.isServerPageDark(document, everyone, orgId, orgId, false));
      assertTrue(ShellDarkMode.isServerPageDark(
         navigation("document", remembered(ShellDarkMode.DARK)), everyone, orgId, orgId,
         false));
   }

   @Test
   void serverPageUserFollowsPreference() {
      MockHttpServletRequest request = new MockHttpServletRequest();

      assertFalse(ShellDarkMode.isServerPageDark(request, user, ORG, null, false));
      preference(ShellDarkMode.DARK);
      assertTrue(ShellDarkMode.isServerPageDark(request, user, ORG, null, false));

      preference(null);
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertTrue(ShellDarkMode.isServerPageDark(request, user, ORG, null, false));
      preference(ShellDarkMode.LIGHT);
      assertFalse(ShellDarkMode.isServerPageDark(request, user, ORG, null, false));
   }

   @Test
   void serverPageUserFollowsExplicitOrganization() {
      // no principal is on the thread, so only the organization passed in can find the value
      assertNull(ThreadContext.getContextPrincipal());
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      MockHttpServletRequest request = new MockHttpServletRequest();

      assertFalse(ShellDarkMode.isServerPageDark(request, user, ORG, null, false));

      SreeEnv.setProperty(ORG_PROPERTY, "true");
      assertTrue(ShellDarkMode.isServerPageDark(request, user, ORG, null, false));
      assertFalse(ShellDarkMode.isServerPageDark(request, user, null, ORG, false));
   }

   @Test
   void serverPageUserIgnoresCookie() {
      assertFalse(ShellDarkMode.isServerPageDark(
         navigation("document", remembered(ShellDarkMode.DARK)), user, ORG, null, false));
      assertTrue(ShellDarkMode.isServerPageDark(
         navigation("document", remembered(ShellDarkMode.DARK)), null, ORG, null, false));
   }

   @Test
   void serverPageIgnoresLegacyCookie() {
      MockHttpServletRequest request =
         navigation("document", remembered("1"));
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      SreeEnv.setProperty(ORG_PROPERTY, "false");
      assertFalse(ShellDarkMode.isServerPageDark(request, null, null, ORG, false));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      SreeEnv.setProperty(ORG_PROPERTY, "true");
      assertTrue(ShellDarkMode.isServerPageDark(request, null, null, ORG, false));
   }

   @Test
   void serverPageUserFramedIsLight() {
      preference(ShellDarkMode.DARK);

      assertFalse(ShellDarkMode.isServerPageDark(navigation("iframe"), user, ORG, null, false));
      assertTrue(ShellDarkMode.isServerPageDark(
         new MockHttpServletRequest(), user, ORG, null, false));
   }

   @Test
   void serverPageAnonymousFollowsLogin() {
      assertTrue(isAnonymousPageDark(navigation("document", remembered(ShellDarkMode.DARK))));

      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "true");
      assertFalse(isAnonymousPageDark(navigation("document", remembered(ShellDarkMode.LIGHT))));

      // no cookie: the default of the login page's organization
      SreeEnv.setProperty(ShellDarkMode.PROPERTY, "false");
      SreeEnv.setProperty(ORG_PROPERTY, "true");
      assertTrue(ShellDarkMode.isServerPageDark(navigation("document"), null, null, ORG, false));
      assertFalse(ShellDarkMode.isServerPageDark(navigation("document"), null, ORG, null, false));
   }

   @ParameterizedTest
   @ValueSource(strings = { "iframe", "frame", "embed", "object", "fencedframe", "FencedFrame" })
   void framedDestinationsAreRecognized(String destination) {
      assertTrue(ShellDarkMode.isEmbedOrFramed(navigation(destination)));
      assertFalse(ShellDarkMode.isTopLevelNavigation(navigation(destination)));
   }

   @Test
   void otherDestinationsAreNotFramed() {
      assertFalse(ShellDarkMode.isEmbedOrFramed(navigation("document")));
      assertFalse(ShellDarkMode.isEmbedOrFramed(navigation("empty")));
      assertFalse(ShellDarkMode.isEmbedOrFramed(new MockHttpServletRequest()));
   }

   // ---- organization lookups for the server pages ----

   @Test
   void loginPageOrgIdWhenSingleTenant() {
      loginPageOrgIds(false, () -> assertEquals(
         Organization.getDefaultOrganizationID(), ShellDarkMode.getLoginPageOrgId(host("a"))));
   }

   @Test
   void loginPageOrgIdFollowsHost() {
      loginPageOrgIds(true, () -> {
         assertEquals("a", ShellDarkMode.getLoginPageOrgId(host("a")));
         assertEquals("b", ShellDarkMode.getLoginPageOrgId(host("b")));
      });
   }

   @Test
   void loginPageOrgIdIgnoresOrgCookie() {
      loginPageOrgIds(true, () -> {
         MockHttpServletRequest request = host("www");
         request.setCookies(new Cookie("X-INETSOFT-ORGID", "b"));

         assertNull(ShellDarkMode.getLoginPageOrgId(request));
      });
   }

   @Test
   void principalOrgIdKeepsItsCase() {
      // no principal is on the thread, so the organization can only come from the argument
      assertNull(ThreadContext.getContextPrincipal());
      Principal principal = new SRPrincipal(
         new IdentityID("alice", "MixedOrg"), new IdentityID[0], new String[0], "MixedOrg", 1L);

      // the ID the portal's theme check uses on enterprise (community's portal lower-cases), which
      // an organization lookup matches exactly
      assertEquals("MixedOrg", ShellDarkMode.getPrincipalOrgId(principal));
      assertEquals(Organization.getDefaultOrganizationID(), ShellDarkMode.getPrincipalOrgId(null));
   }

   // ---- the portal's theme rule ----

   @Test
   void portalThemedByTheAppliedTheme() {
      CustomThemesManager themes = mock(CustomThemesManager.class);
      SecurityProvider provider = mock(SecurityProvider.class);

      for(String orgId : new String[] { ORG, null }) {
         when(themes.isCustomThemeApplied()).thenReturn(false);
         assertFalse(ShellDarkMode.isPortalThemed(themes, provider, orgId), orgId);
         when(themes.isCustomThemeApplied()).thenReturn(true);
         assertTrue(ShellDarkMode.isPortalThemed(themes, provider, orgId), orgId);
      }
   }

   @Test
   void portalThemedByTheOrganizationTheme() {
      CustomThemesManager themes = mock(CustomThemesManager.class);
      when(themes.getCustomThemes()).thenReturn(Set.of(themeOf(ORG)));
      Organization organization = mock(Organization.class);
      SecurityProvider provider = mock(SecurityProvider.class);
      when(provider.getOrganization(ORG)).thenReturn(organization);

      try(MockedStatic<SUtil> sUtil = mockStatic(SUtil.class, CALLS_REAL_METHODS)) {
         sUtil.when(SUtil::isMultiTenant).thenReturn(true);

         for(String none : new String[] { null, "", "default" }) {
            when(organization.getTheme()).thenReturn(none);
            assertFalse(ShellDarkMode.isPortalThemed(themes, provider, ORG), none);
         }

         when(organization.getTheme()).thenReturn("t1");
         assertTrue(ShellDarkMode.isPortalThemed(themes, provider, ORG));
         assertFalse(ShellDarkMode.isPortalThemed(themes, provider, "org2"));

         // a theme of another organization is hidden from this one
         when(themes.getCustomThemes()).thenReturn(Set.of(themeOf("org2")));
         assertFalse(ShellDarkMode.isPortalThemed(themes, provider, ORG));
      }
   }

   private static CustomTheme themeOf(String orgId) {
      CustomTheme theme = new CustomTheme();
      theme.setId("t1");
      theme.setName("t1");
      theme.setOrgID(orgId);
      return theme;
   }

   private static boolean isAnonymousPageDark(MockHttpServletRequest request) {
      return ShellDarkMode.isServerPageDark(request, null, null, null, false);
   }

   private static MockHttpServletRequest navigation(String destination, Cookie... cookies) {
      MockHttpServletRequest request = request(cookies);
      request.addHeader("Sec-Fetch-Dest", destination);
      return request;
   }

   private static MockHttpServletRequest host(String subdomain) {
      MockHttpServletRequest request = new MockHttpServletRequest();
      request.setServerName(subdomain + ".example.com");
      return request;
   }

   /**
    * Runs a check on a server that has the organizations "a" and "b".
    */
   private static void loginPageOrgIds(boolean multiTenant, Runnable check) {
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      when(securityEngine.getOrganizations()).thenReturn(new String[] { "a", "b" });

      try(MockedStatic<SUtil> sUtil = mockStatic(SUtil.class, CALLS_REAL_METHODS);
          MockedStatic<SecurityEngine> security =
             mockStatic(SecurityEngine.class, CALLS_REAL_METHODS))
      {
         sUtil.when(SUtil::isMultiTenant).thenReturn(multiTenant);
         security.when(SecurityEngine::getSecurity).thenReturn(securityEngine);
         check.run();
      }
   }

   private void preference(String value) {
      userEnv.when(() -> UserEnv.getProperty(any(Principal.class), eq(ShellDarkMode.USER_PREFERENCE)))
         .thenReturn(value);
   }

   private static MockHttpServletRequest cookie(String value) {
      return request(remembered(value));
   }

   private static Cookie remembered(String value) {
      return new Cookie(ShellDarkMode.COOKIE, value);
   }

   private static MockHttpServletRequest request(Cookie... cookies) {
      MockHttpServletRequest request = new MockHttpServletRequest();
      request.setCookies(cookies);
      return request;
   }
}
