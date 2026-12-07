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

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("core")
@ExtendWith(MockitoExtension.class)
class WizPortalEntryTest {
   private MockedStatic<SreeEnv> sreeEnvStatic;

   @BeforeEach
   void setUp() {
      sreeEnvStatic = mockStatic(SreeEnv.class, withSettings().lenient());
   }

   @AfterEach
   void tearDown() {
      sreeEnvStatic.close();
   }

   private void configure(String visible, String url) {
      sreeEnvStatic.when(() -> SreeEnv.getProperty(WizPortalEntry.WIZ_PORTAL_VISIBLE, "false"))
         .thenReturn(visible == null ? "false" : visible);
      sreeEnvStatic.when(() -> SreeEnv.getProperty(WizPortalEntry.WIZ_SERVICE_URL))
         .thenReturn(url);
   }

   @ParameterizedTest
   @ValueSource(strings = { "false", "FALSE", "no", "1", "" })
   void notVisibleWhenFlagIsNotTrue(String flag) {
      configure(flag, "https://wiz.example.com/");
      assertFalse(WizPortalEntry.isVisible(),
                  "a configured URL must not make the entry visible while the flag is off");
   }

   @ParameterizedTest
   @ValueSource(strings = { "true", "TRUE", "True" })
   void flagCheckIsCaseInsensitive(String flag) {
      configure(flag, "https://wiz.example.com/");
      assertTrue(WizPortalEntry.isVisible());
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "", "   ", "javascript:alert(1)", "ftp://x", "wiz.example.com", "data:text/html,x",
      "//evil.example/x", "/\\evil.example", "\\\\evil.example", "https://x\n.evil",
      "https://x\t.evil", "https://exa mple.com", "/wiz /x", "/wi\u0000z", "https:///",
      "https:evil", "https://", "https://user@evil.example/", "https://x\\.evil",
      // root-relative paths are not a gateway address and cannot back the SSO callback
      "/", "/wiz/", "/wiz/?a=b#c",
      // the SSO callback is this value plus a path, so a query or fragment would break it
      "https://wiz.example.com/?a=b#c", "https://wiz.example.com/?a=b",
      "https://wiz.example.com/#c", "https://wiz.example.com?"
   })
   void notVisibleWhenUrlIsBlankOrUnsafe(String url) {
      configure("true", url);
      assertFalse(WizPortalEntry.isVisible());
      assertNull(WizPortalEntry.getUrl());
   }

   @ParameterizedTest
   @ValueSource(strings = { "HTTP://localhost:8000/", "HTTPS://wiz.example.com/",
                            "https://wiz.example.com/gateway/" })
   void acceptsLegitimateForms(String url) {
      configure("true", url);
      assertEquals(url, WizPortalEntry.getUrl());
      assertTrue(WizPortalEntry.isVisible());
   }

   @Test
   void notVisibleWhenUrlIsNull() {
      configure("true", null);
      assertFalse(WizPortalEntry.isVisible());
   }

   @Test
   void acceptsHttpsAndHttpUrls() {
      configure("true", "  https://wiz.example.com/  ");
      assertEquals("https://wiz.example.com/", WizPortalEntry.getUrl());

      configure("true", "http://localhost:8000/");
      assertEquals("http://localhost:8000/", WizPortalEntry.getUrl());
   }

   @Test
   void urlComesFromTheWizServiceUrl() {
      configure("true", "https://gateway.example.com/");
      sreeEnvStatic.when(() -> SreeEnv.getProperty("wiz.portal.url"))
         .thenReturn("https://other.example.com/");

      assertEquals("https://gateway.example.com/", WizPortalEntry.getUrl());
      assertTrue(WizPortalEntry.isVisible());
   }

   @Test
   void theRetiredWizPortalUrlIsIgnored() {
      configure("true", null);
      sreeEnvStatic.when(() -> SreeEnv.getProperty("wiz.portal.url"))
         .thenReturn("https://wiz.example.com/");

      assertNull(WizPortalEntry.getUrl());
      assertFalse(WizPortalEntry.isVisible());
   }

   @Test
   void organizationSubdomainIsPutInFrontOfTheGatewayHost() {
      assertEquals("http://organization0.localhost:8000",
                   WizPortalEntry.withOrganizationSubdomain("http://localhost:8000", "organization0"));
      assertEquals("https://org1.wiz.example.com/base/",
                   WizPortalEntry.withOrganizationSubdomain("https://wiz.example.com/base/", "Org1"));
   }

   @Test
   void organizationSubdomainLeavesTheUrlAloneWhenItCannotApply() {
      assertEquals("http://localhost:8000",
                   WizPortalEntry.withOrganizationSubdomain("http://localhost:8000", null));
      assertEquals("http://10.0.0.5:8000",
                   WizPortalEntry.withOrganizationSubdomain("http://10.0.0.5:8000", "org0"));
      assertEquals("http://[::1]:8000",
                   WizPortalEntry.withOrganizationSubdomain("http://[::1]:8000", "org0"));
      assertEquals("http://org0.wiz.example.com",
                   WizPortalEntry.withOrganizationSubdomain("http://org0.wiz.example.com", "org0"));
      // not a DNS label, so it can never have been read from a subdomain
      assertEquals("http://localhost:8000",
                   WizPortalEntry.withOrganizationSubdomain("http://localhost:8000", "a.b"));
      assertNull(WizPortalEntry.withOrganizationSubdomain(null, "org0"));
   }

   @Test
   void requestUrlCarriesTheOrganizationOfTheRequestSubdomain() {
      configure("true", "http://localhost:8000");
      HttpServletRequest request = mock(HttpServletRequest.class);

      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class)) {
         sutil.when(SUtil::isMultiTenant).thenReturn(true);
         sutil.when(() -> SUtil.getLoginOrganization(request)).thenReturn("organization0");
         sreeEnvStatic.when(() -> SreeEnv.getProperty("security.login.orgLocation", "domain"))
            .thenReturn("domain");

         assertEquals("http://organization0.localhost:8000", WizPortalEntry.getUrl(request));

         // the host organization has no subdomain, so its link stays the configured address
         sutil.when(() -> SUtil.getLoginOrganization(request)).thenReturn(null);
         assertEquals("http://localhost:8000", WizPortalEntry.getUrl(request));
      }
   }

   @Test
   void requestUrlIgnoresTheOrganizationWhenItIsNotCarriedInTheDomain() {
      configure("true", "http://localhost:8000");
      HttpServletRequest request = mock(HttpServletRequest.class);

      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class)) {
         sutil.when(SUtil::isMultiTenant).thenReturn(true);
         sutil.when(() -> SUtil.getLoginOrganization(request)).thenReturn("organization0");
         sreeEnvStatic.when(() -> SreeEnv.getProperty("security.login.orgLocation", "domain"))
            .thenReturn("path");

         assertEquals("http://localhost:8000", WizPortalEntry.getUrl(request));

         sutil.when(SUtil::isMultiTenant).thenReturn(false);
         sreeEnvStatic.when(() -> SreeEnv.getProperty("security.login.orgLocation", "domain"))
            .thenReturn("domain");
         assertEquals("http://localhost:8000", WizPortalEntry.getUrl(request));
      }
   }
}
