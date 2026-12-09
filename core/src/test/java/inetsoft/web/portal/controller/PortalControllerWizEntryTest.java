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
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.test.*;
import inetsoft.uql.util.Identity;
import inetsoft.util.ThreadContext;
import inetsoft.web.admin.presentation.AISettingsService;
import inetsoft.web.portal.WizPortalEntry;
import inetsoft.web.portal.model.PortalModel;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * The portal model tells the Angular portal whether to show the floating button that opens the Wiz
 * portal, and where it points.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PortalControllerWizEntryTest {
   // lower case: the strategy reads permissions with the lower-cased current org id, so a
   // mixed-case id never finds the Visual Composer grants below
   private static final String ORG = "orgwizentry";
   private static final String USER = "aliceWizEntry";

   private SecurityTestDataBuilder builder;
   private PortalController controller;
   private SRPrincipal principal;
   private String oldProvider;
   private String oldVisible;
   private String oldUrl;
   private Principal savedContextPrincipal;
   private Principal savedPrincipal;

   @BeforeEach
   void setUp() throws Exception {
      savedContextPrincipal = ThreadContext.getContextPrincipal();
      savedPrincipal = ThreadContext.getPrincipal();
      oldProvider = SreeEnv.getProperty("security.provider");
      oldVisible = SreeEnv.getProperty(WizPortalEntry.WIZ_PORTAL_VISIBLE);
      oldUrl = SreeEnv.getProperty(WizPortalEntry.WIZ_SERVICE_URL);
      SreeEnv.setProperty("security.provider", "file");

      builder = SecurityTestDataBuilder.create()
         .addOrg(ORG, ORG)
         .addUser(USER, ORG, "password")
         // Visual Composer > Viewsheet and Worksheet: without them the button is shown disabled
         // and gets no URL (see PortalControllerWizEntryPermissionTest)
         .grantPermission(ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS,
                          USER, Identity.USER, ORG)
         .grantPermission(ResourceType.WORKSHEET, "*", ResourceAction.ACCESS,
                          USER, Identity.USER, ORG)
         .setup();
      principal = builder.principalOf(USER, ORG);
      ThreadContext.setContextPrincipal(principal);

      AISettingsService aiSettings = mock(AISettingsService.class);
      LicenseManager licenseManager = mock(LicenseManager.class);
      DashboardManager dashboardManager = mock(DashboardManager.class);
      when(dashboardManager.getDashboards(any(Identity.class), anyBoolean()))
         .thenReturn(new String[0]);
      PortalThemesManager themes = mock(PortalThemesManager.class);

      controller = new PortalController(SecurityEngine.getSecurity(),
                                        mock(AnalyticRepository.class), null, aiSettings,
                                        licenseManager, dashboardManager, themes);
   }

   @AfterEach
   void tearDown() {
      ThreadContext.setContextPrincipal(savedContextPrincipal);
      ThreadContext.setPrincipal(savedPrincipal);
      SreeEnv.setProperty("security.provider", oldProvider == null ? "" : oldProvider);
      restore(WizPortalEntry.WIZ_PORTAL_VISIBLE, oldVisible);
      restore(WizPortalEntry.WIZ_SERVICE_URL, oldUrl);

      if(builder != null) {
         builder.teardown();
      }
   }

   private static void restore(String name, String oldValue) {
      if(oldValue == null) {
         SreeEnv.remove(name);
      }
      else {
         SreeEnv.setProperty(name, oldValue);
      }
   }

   @Test
   void wizEntryIsVisibleWithConfiguredUrl() throws Exception {
      SreeEnv.setProperty(WizPortalEntry.WIZ_PORTAL_VISIBLE, "true");
      SreeEnv.setProperty(WizPortalEntry.WIZ_SERVICE_URL, "https://wiz.example.com/");

      PortalModel model = controller.getUserPortal(principal, "/", null);

      assertTrue(model.wizVisible());
      assertTrue(model.wizEnabled());
      assertEquals("https://wiz.example.com/", model.wizUrl());
   }

   @Test
   void wizEntryIsVisibleForAUserWithoutRolesGroupsOrProviderRecord() throws Exception {
      SreeEnv.setProperty(WizPortalEntry.WIZ_PORTAL_VISIBLE, "true");
      SreeEnv.setProperty(WizPortalEntry.WIZ_SERVICE_URL, "https://wiz.example.com/");
      SRPrincipal sso = builder.principalOf("ssoNoRolesWizEntry", ORG);
      assertEquals(0, sso.getRoles().length);

      assertTrue(controller.getUserPortal(sso, "/", null).wizVisible());
   }

   @Test
   void wizEntryIsHiddenWhenFlagIsOff() throws Exception {
      SreeEnv.setProperty(WizPortalEntry.WIZ_PORTAL_VISIBLE, "false");
      SreeEnv.setProperty(WizPortalEntry.WIZ_SERVICE_URL, "https://wiz.example.com/");

      PortalModel model = controller.getUserPortal(principal, "/", null);

      assertFalse(model.wizVisible());
   }

   @Test
   void wizEntryIsHiddenWhenUrlIsUnsafe() throws Exception {
      SreeEnv.setProperty(WizPortalEntry.WIZ_PORTAL_VISIBLE, "true");
      SreeEnv.setProperty(WizPortalEntry.WIZ_SERVICE_URL, "javascript:alert(1)");

      PortalModel model = controller.getUserPortal(principal, "/", null);

      assertFalse(model.wizVisible());
      assertNull(model.wizUrl());
   }

   @Test
   void wizEntryIsHiddenWhenServiceUrlIsRootRelative() throws Exception {
      SreeEnv.setProperty(WizPortalEntry.WIZ_PORTAL_VISIBLE, "true");
      SreeEnv.setProperty(WizPortalEntry.WIZ_SERVICE_URL, "/wiz/");

      PortalModel model = controller.getUserPortal(principal, "/", null);

      assertFalse(model.wizVisible());
      assertNull(model.wizUrl());
   }

   @Test
   void wizUrlCarriesTheOrganizationSubdomainOfThePortalRequest() throws Exception {
      // a user on organization0.localhost:8080 must land on organization0.localhost:8000, or the
      // Wiz sign-in loses the organization and falls back to the host organization
      SreeEnv.setProperty(WizPortalEntry.WIZ_PORTAL_VISIBLE, "true");
      SreeEnv.setProperty(WizPortalEntry.WIZ_SERVICE_URL, "http://localhost:8000");
      HttpServletRequest request = mock(HttpServletRequest.class);

      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class, CALLS_REAL_METHODS)) {
         sutil.when(SUtil::isMultiTenant).thenReturn(true);
         sutil.when(() -> SUtil.getLoginOrganization(request)).thenReturn("organization0");

         PortalModel model = controller.getUserPortal(principal, "/", request);

         assertEquals("http://organization0.localhost:8000", model.wizUrl());
      }
   }
}
