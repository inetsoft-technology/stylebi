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
import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.test.*;
import inetsoft.uql.XPrincipal;
import inetsoft.util.ThreadContext;
import inetsoft.web.admin.presentation.AISettingsService;
import inetsoft.web.portal.model.PortalModel;
import inetsoft.web.viewsheet.service.ComposerClientService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The portal model hides Preferences from the guest of an installation with security on, and
 * otherwise follows the site's button switch.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PortalControllerPreferencesVisibleTest {
   private static final String ORG = Organization.getDefaultOrganizationID();

   private PortalThemesManager themes;
   private PortalController controller;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() {
      savedPrincipal = ThreadContext.getContextPrincipal();
      themes = mock(PortalThemesManager.class);
      when(themes.isButtonVisible(PortalThemesManager.LOGOUT_BUTTON)).thenReturn(true);
      DashboardManager dashboards = mock(DashboardManager.class);
      when(dashboards.getDashboards(any(), anyBoolean())).thenReturn(new String[0]);
      controller = new PortalController(
         mock(SecurityEngine.class), mock(AnalyticRepository.class),
         mock(ComposerClientService.class), mock(AISettingsService.class),
         mock(LicenseManager.class), dashboards, themes);
   }

   @AfterEach
   void tearDown() {
      SreeEnv.remove("security.enabled");
      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   @ParameterizedTest(name = "user {0}, security {1}, button {2}")
   @CsvSource({
      "anonymous,  true,  true,  false",
      "anonymous,  false, true,  true",
      "anonymous,  false, false, false",
      "alice,      true,  true,  true",
      "alice,      true,  false, false",
      "alice,      false, true,  true",
      // only the exact name is the guest's
      "Anonymous1, true,  true,  true"
   })
   void preferencesVisible(String user, boolean security, boolean button, boolean visible)
      throws Exception
   {
      SreeEnv.setProperty("security.enabled", security + "");
      when(themes.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON)).thenReturn(button);
      Principal principal = new SRPrincipal(
         new IdentityID(user, ORG), new IdentityID[0], new String[0], ORG, 1L);
      ThreadContext.setContextPrincipal(principal);
      PortalModel model =
         controller.getUserPortal(principal, "http://localhost/", new MockHttpServletRequest());

      assertEquals(visible, model.preferencesVisible());
      assertTrue(model.logoutVisible(), "Log In stays");
      assertEquals(XPrincipal.ANONYMOUS.equals(user), model.currentUser().anonymous());
   }

   @Test
   void aMissingUserIsTheGuest() {
      when(themes.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON)).thenReturn(true);
      assertTrue(PreferencesDialogController.isAvailable(themes, null));
      SreeEnv.setProperty("security.enabled", "true");
      assertFalse(PreferencesDialogController.isAvailable(themes, null));
      assertFalse(PreferencesDialogController.isAvailable(themes, () -> "anonymous"));
      assertTrue(PreferencesDialogController.isAvailable(themes, () -> "alice"), "control");
   }
}
