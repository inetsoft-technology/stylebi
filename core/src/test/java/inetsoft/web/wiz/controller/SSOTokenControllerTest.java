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
package inetsoft.web.wiz.controller;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.uql.XPrincipal;
import inetsoft.web.portal.WizPortalEntry;
import inetsoft.web.assistant.AIAssistantController;
import inetsoft.web.wiz.security.SSOTokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link SSOTokenController}'s own logic — callback allowlist matching, the
 * unauthenticated-principal login redirect, and HTML escaping in the auto-submit form. JWT
 * claim encoding is covered separately by {@code SSOTokenServiceTest}.
 */
@Tag("core")
class SSOTokenControllerTest {

   private SSOTokenController controller;
   private SSOTokenService tokenService;
   private MockedStatic<SreeEnv> sreeEnvMock;

   @BeforeEach
   void setUp() {
      tokenService = mock(SSOTokenService.class);
      controller = new SSOTokenController(tokenService);

      sreeEnvMock = mockStatic(SreeEnv.class);
      sreeEnvMock.when(() -> SreeEnv.getProperty(AIAssistantController.CHAT_APP_SERVER_URL))
         .thenReturn("https://chat.example.com");
      sreeEnvMock.when(() -> SreeEnv.getProperty(WizPortalEntry.WIZ_SERVICE_URL))
         .thenReturn("https://wiz.example.com");
   }

   @AfterEach
   void tearDown() {
      sreeEnvMock.close();
   }

   private HttpServletRequest mockRequest() {
      HttpServletRequest request = mock(HttpServletRequest.class);
      when(request.getScheme()).thenReturn("https");
      when(request.getServerName()).thenReturn("stylebi.example.com");
      when(request.getServerPort()).thenReturn(443);
      when(request.getHeader("X-Inetsoft-Remote-Uri")).thenReturn(null);
      when(request.getContextPath()).thenReturn("");
      return request;
   }

   private boolean isCallbackAllowed(String callback, HttpServletRequest request) {
      return ReflectionTestUtils.invokeMethod(controller, "isCallbackAllowed", callback, request);
   }

   @Test
   void isCallbackAllowed_sameOrigin_allowed() {
      assertTrue(isCallbackAllowed(
         "https://stylebi.example.com/api/assistant/proxy/foo", mockRequest()));
   }

   @Test
   void isCallbackAllowed_chatAppPrefix_allowed() {
      assertTrue(isCallbackAllowed(
         "https://chat.example.com/api/wiz/auth/callback", mockRequest()));
   }

   @Test
   void isCallbackAllowed_wizServicePrefix_withQueryString_allowed() {
      assertTrue(isCallbackAllowed(
         "https://wiz.example.com/api/wiz/auth/callback?nonce=abc", mockRequest()));
   }

   @Test
   void isCallbackAllowed_pathBoundaryGap_rejected() {
      // Regression test for the boundary gap flagged in review: a longer, unrelated path must
      // not match just because it shares the callback path as a literal string prefix.
      assertFalse(isCallbackAllowed(
         "https://chat.example.com/api/wiz/auth/callback-evil", mockRequest()));
   }

   @Test
   void isCallbackAllowed_unrelatedOrigin_rejected() {
      assertFalse(isCallbackAllowed("https://attacker.example.com/steal", mockRequest()));
   }

   @Test
   void isCallbackAllowed_nullOrEmpty_rejected() {
      assertFalse(isCallbackAllowed(null, mockRequest()));
      assertFalse(isCallbackAllowed("", mockRequest()));
   }

   @Test
   void authorize_nullPrincipal_redirectsToLogin() throws Exception {
      HttpServletRequest request = mockRequest();
      when(request.getUserPrincipal()).thenReturn(null);
      when(request.getServletPath()).thenReturn("/sso/authorize");
      when(request.getPathInfo()).thenReturn(null);
      when(request.getQueryString())
         .thenReturn("callback=https://chat.example.com/api/wiz/auth/callback");

      HttpServletResponse response = mock(HttpServletResponse.class);

      controller.authorize(
         "https://chat.example.com/api/wiz/auth/callback", null, request, response);

      ArgumentCaptor<String> redirectCaptor = ArgumentCaptor.forClass(String.class);
      verify(response).sendRedirect(redirectCaptor.capture());
      assertTrue(redirectCaptor.getValue()
         .startsWith("https://stylebi.example.com/login.html?requestedUrl="),
         "Unauthenticated requests must be redirected to login with the original URL preserved");
   }

   private boolean isFirstPartyWizCallback(String callback) {
      return isFirstPartyWizCallback(callback, mockRequest());
   }

   private boolean isFirstPartyWizCallback(String callback, HttpServletRequest request) {
      return ReflectionTestUtils.invokeMethod(
         controller, "isFirstPartyWizCallback", callback, request);
   }

   /**
    * A request signed in to {@code orgId} on a multi-tenant server whose organizations are told
    * apart by subdomain (or by path when {@code orgLocation} says so).
    */
   private HttpServletRequest orgRequest(MockedStatic<SUtil> sutil, String orgId,
                                         String orgLocation)
   {
      sutil.when(SUtil::isMultiTenant).thenReturn(true);
      sreeEnvMock.when(() -> SreeEnv.getProperty("security.login.orgLocation", "domain"))
         .thenReturn(orgLocation);
      XPrincipal principal = mock(XPrincipal.class);
      when(principal.getOrgId()).thenReturn(orgId);
      HttpServletRequest request = mockRequest();
      when(request.getUserPrincipal()).thenReturn(principal);
      return request;
   }

   @Test
   void isCallbackAllowed_wizCallbackOnTheUsersOrgSubdomain_allowed() {
      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class)) {
         HttpServletRequest request = orgRequest(sutil, "organization0", "domain");

         assertTrue(isCallbackAllowed(
            "https://organization0.wiz.example.com/api/wiz/auth/callback", request));
         assertTrue(isFirstPartyWizCallback(
            "https://organization0.wiz.example.com/api/wiz/auth/callback", request));
         // the remote-MCP OAuth binding on the org host still needs consent
         assertTrue(isCallbackAllowed(
            "https://organization0.wiz.example.com/api/wiz/auth/callback?nonce=abc", request));
         assertFalse(isFirstPartyWizCallback(
            "https://organization0.wiz.example.com/api/wiz/auth/callback?nonce=abc", request));
      }
   }

   @Test
   void isCallbackAllowed_orgReadFromIdentityKeyOfAPlainPrincipal() {
      // SSOTokenService reads the organization from the identity key when the principal is not
      // an SRPrincipal, so the allow-list must read it the same way
      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class)) {
         HttpServletRequest request = orgRequest(sutil, "unused", "domain");
         java.security.Principal plain = mock(java.security.Principal.class);
         when(plain.getName())
            .thenReturn(new IdentityID("alice", "organization0").convertToKey());
         when(request.getUserPrincipal()).thenReturn(plain);

         assertTrue(isCallbackAllowed(
            "https://organization0.wiz.example.com/api/wiz/auth/callback", request));
         assertFalse(isCallbackAllowed(
            "https://organization1.wiz.example.com/api/wiz/auth/callback", request));
      }
   }

   @Test
   void isCallbackAllowed_wizCallbackOnAnotherOrgSubdomain_rejected() {
      // the token of an organization0 user must never be handed to another organization's host
      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class)) {
         HttpServletRequest request = orgRequest(sutil, "organization0", "domain");

         assertFalse(isCallbackAllowed(
            "https://organization1.wiz.example.com/api/wiz/auth/callback", request));
         assertFalse(isFirstPartyWizCallback(
            "https://organization1.wiz.example.com/api/wiz/auth/callback", request));
      }
   }

   @Test
   void isCallbackAllowed_orgSubdomainOutsideDomainMode_rejected() {
      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class)) {
         HttpServletRequest request = orgRequest(sutil, "organization0", "path");

         assertFalse(isCallbackAllowed(
            "https://organization0.wiz.example.com/api/wiz/auth/callback", request));
      }

      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class)) {
         HttpServletRequest request = orgRequest(sutil, "organization0", "domain");
         sutil.when(SUtil::isMultiTenant).thenReturn(false);

         assertFalse(isCallbackAllowed(
            "https://organization0.wiz.example.com/api/wiz/auth/callback", request));
      }
   }

   @Test
   void isFirstPartyWizCallback_exactWizCallback_true() {
      assertTrue(isFirstPartyWizCallback("https://wiz.example.com/api/wiz/auth/callback"));
      assertTrue(isFirstPartyWizCallback("HTTPS://WIZ.EXAMPLE.COM/api/wiz/auth/callback"));
   }

   @Test
   void isFirstPartyWizCallback_nonceQuery_false() {
      // The OAuth flow binds a nonce here and hands the token to a third party's client, so it
      // must keep the explicit consent page.
      assertFalse(isFirstPartyWizCallback(
         "https://wiz.example.com/api/wiz/auth/callback?nonce=abc"));
   }

   @Test
   void isFirstPartyWizCallback_otherAllowedCallbacks_false() {
      assertFalse(isFirstPartyWizCallback("https://chat.example.com/api/wiz/auth/callback"));
      assertFalse(isFirstPartyWizCallback("https://stylebi.example.com/api/assistant/proxy/x"));
      assertFalse(isFirstPartyWizCallback(null));
   }

   @Test
   void isFirstPartyWizCallback_noWizServiceConfigured_false() {
      sreeEnvMock.when(() -> SreeEnv.getProperty(WizPortalEntry.WIZ_SERVICE_URL))
         .thenReturn(null);
      assertFalse(isFirstPartyWizCallback("https://wiz.example.com/api/wiz/auth/callback"));
   }

   @Test
   void buildAutoSubmitForm_silent_submitsWithoutConsentPage() {
      String html = ReflectionTestUtils.invokeMethod(controller, "buildAutoSubmitForm",
         "https://wiz.example.com/api/wiz/auth/callback", "tok", "/chat", null, true);

      assertTrue(html.contains("<script>document.getElementById(\"sso-form\").submit();</script>"));
      assertTrue(html.contains("name=\"redirect_url\" value=\"/chat\""));
      assertFalse(html.contains("An AI agent is requesting access"));
   }

   @Test
   void buildAutoSubmitForm_consent_hasNoAutoSubmitScript() {
      String html = ReflectionTestUtils.invokeMethod(controller, "buildAutoSubmitForm",
         "https://chat.example.com/api/wiz/auth/callback?nonce=abc", "tok", null, null, false);

      assertFalse(html.contains("<script>"));
      assertTrue(html.contains("An AI agent is requesting access"));
   }

   @Test
   void buildAutoSubmitForm_silent_escapesHtmlInAllFields() {
      String html = ReflectionTestUtils.invokeMethod(controller, "buildAutoSubmitForm",
         "https://wiz.example.com/cb\"><b>x</b>", "token\"><b>y</b>", "/r\"><b>z</b>",
         "csrf\"><b>w</b>", true);

      assertFalse(html.contains("<b>"), "Interpolated values must be HTML-escaped");
      assertTrue(html.contains("&lt;b&gt;"));
   }

   @Test
   void buildAutoSubmitForm_escapesHtmlInAllFields() {
      String html = ReflectionTestUtils.invokeMethod(controller, "buildAutoSubmitForm",
         "https://chat.example.com/cb\"><script>alert(1)</script>",
         "token\"><script>alert(2)</script>",
         "https://example.com/redirect\"><script>alert(3)</script>",
         "csrf\"><script>alert(4)</script>");

      assertNotNull(html);
      assertFalse(html.contains("<script>"), "Raw <script> must never appear unescaped");
      assertTrue(html.contains("&lt;script&gt;"), "Interpolated values must be HTML-escaped");
   }

   /**
    * Runs {@code authorize} for a signed-in user and returns the {@code sessionBound} argument the
    * token was issued with (Bug #83567), or fails when no token was issued.
    */
   private boolean issuedSessionBound(String callback) throws Exception {
      clearInvocations(tokenService);
      HttpServletRequest request = mockRequest();
      when(request.getUserPrincipal()).thenReturn(mock(Principal.class));
      HttpServletResponse response = mock(HttpServletResponse.class);
      when(response.getWriter()).thenReturn(new PrintWriter(new StringWriter()));
      when(tokenService.createSSOToken(any(), anyString(), any(), anyBoolean()))
         .thenReturn("tok");

      controller.authorize(callback, null, request, response);

      ArgumentCaptor<Boolean> bound = ArgumentCaptor.forClass(Boolean.class);
      verify(tokenService).createSSOToken(any(), anyString(), isNull(), bound.capture());
      return bound.getValue();
   }

   @Test
   void authorize_exactWizPortalCallback_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound("https://wiz.example.com/api/wiz/auth/callback"));
   }

   @Test
   void authorize_wizCallbackWithNonce_isSessionUnbound() throws Exception {
      assertFalse(issuedSessionBound(
         "https://wiz.example.com/api/wiz/auth/callback?nonce=abc"));
   }

   @Test
   void authorize_styleBIOriginCallbackWithNonce_isSessionUnbound() throws Exception {
      // the plugin's deployment host can be StyleBI itself, which getWizCallbacks does not hold
      assertFalse(issuedSessionBound(
         "https://stylebi.example.com/api/wiz/auth/callback?nonce=abc"));
   }

   @Test
   void authorize_orgSubdomainWizCallbackWithNonce_isSessionUnbound() throws Exception {
      try(MockedStatic<SUtil> sutil = mockStatic(SUtil.class)) {
         HttpServletRequest request = orgRequest(sutil, "organization0", "domain");
         HttpServletResponse response = mock(HttpServletResponse.class);
         when(response.getWriter()).thenReturn(new PrintWriter(new StringWriter()));
         when(tokenService.createSSOToken(any(), anyString(), any(), anyBoolean()))
            .thenReturn("tok");

         controller.authorize(
            "https://organization0.wiz.example.com/api/wiz/auth/callback?nonce=abc", null,
            request, response);

         ArgumentCaptor<Boolean> bound = ArgumentCaptor.forClass(Boolean.class);
         verify(tokenService).createSSOToken(any(), anyString(), isNull(), bound.capture());
         assertFalse(bound.getValue());
      }
   }

   @Test
   void authorize_trailingSlashCallbackWithNonce_isSessionUnbound() throws Exception {
      assertFalse(issuedSessionBound(
         "https://wiz.example.com/api/wiz/auth/callback/?nonce=abc"));
   }

   @Test
   void authorize_upperCaseHostCallbackWithNonce_isSessionUnbound() throws Exception {
      assertFalse(issuedSessionBound(
         "HTTPS://WIZ.EXAMPLE.COM/api/wiz/auth/callback?nonce=abc"));
   }

   @Test
   void authorize_nonceAmongOtherParameters_isSessionUnbound() throws Exception {
      assertFalse(issuedSessionBound(
         "https://wiz.example.com/api/wiz/auth/callback?x=1&nonce=abc"));
   }

   @Test
   void authorize_emptyNonce_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound(
         "https://wiz.example.com/api/wiz/auth/callback?nonce="));
   }

   @Test
   void authorize_noNonceParameter_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound(
         "https://wiz.example.com/api/wiz/auth/callback?state=abc"));
   }

   @Test
   void authorize_nonceOnlyInFragment_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound(
         "https://wiz.example.com/api/wiz/auth/callback?state=abc#nonce=abc"));
      assertTrue(issuedSessionBound(
         "https://wiz.example.com/api/wiz/auth/callback?state=abc#x?nonce=abc"));
   }

   private boolean isPluginLoginCallback(String callback) {
      return Boolean.TRUE.equals(ReflectionTestUtils.invokeMethod(
         controller, "isPluginLoginCallback", callback, mockRequest()));
   }

   @Test
   void isPluginLoginCallback_fragmentOnlyOrUnparsable_false() {
      String wiz = "https://wiz.example.com/api/wiz/auth/callback";
      assertFalse(isPluginLoginCallback(wiz + "#nonce=abc"));
      assertFalse(isPluginLoginCallback(wiz + "?nonce=a b"));
      assertFalse(isPluginLoginCallback(null));
      assertTrue(isPluginLoginCallback(wiz + "?nonce=a"));
   }

   @Test
   void isPluginLoginCallback_onlyTheAcceptedBasesQualify() {
      // chat-app callback, own-origin and proxy paths that merely end with the callback path
      assertFalse(isPluginLoginCallback("https://chat.example.com/api/wiz/auth/callback?nonce=1"));
      assertFalse(isPluginLoginCallback(
         "https://stylebi.example.com/x/api/wiz/auth/callback?nonce=1"));
      assertFalse(isPluginLoginCallback(
         "https://stylebi.example.com/api/assistant/proxy/api/wiz/auth/callback?nonce=1"));
      assertFalse(isPluginLoginCallback(
         "https://wiz.example.com/api/wiz/auth/callback/x/api/wiz/auth/callback?nonce=1"));
      // percent-encoded path
      assertFalse(isPluginLoginCallback(
         "https://wiz.example.com/api/wiz/auth/%63allback?nonce=1"));
      // the accepted bases
      assertTrue(isPluginLoginCallback(
         "https://stylebi.example.com/api/wiz/auth/callback?nonce=1"));
      assertTrue(isPluginLoginCallback(
         "https://stylebi.example.com/api/wiz/auth/callback/?nonce=1"));
   }

   @Test
   void isPluginLoginCallback_nonceParameterShapes() {
      String wiz = "https://wiz.example.com/api/wiz/auth/callback";
      assertFalse(isPluginLoginCallback(wiz + "?NONCE=abc"));
      assertFalse(isPluginLoginCallback(wiz + "?NONCE="));
      assertFalse(isPluginLoginCallback(wiz + "?nonce"));
      // a repeated nonce is ambiguous and stays bound
      assertFalse(isPluginLoginCallback(wiz + "?nonce=&nonce=x"));
      assertFalse(isPluginLoginCallback(wiz + "?nonce=x&nonce=y"));
      assertTrue(isPluginLoginCallback(wiz + "?a=b&nonce=x&c=d"));
   }

   @Test
   void authorize_chatAppCallbackWithNonce_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound("https://chat.example.com/api/wiz/auth/callback?nonce=abc"));
   }

   @Test
   void authorize_ownOriginSuffixOnlyPathWithNonce_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound(
         "https://stylebi.example.com/x/api/wiz/auth/callback?nonce=1"));
   }

   @Test
   void authorize_assistantProxySuffixPathWithNonce_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound(
         "https://stylebi.example.com/api/assistant/proxy/api/wiz/auth/callback?nonce=1"));
   }

   @Test
   void authorize_upperCaseNonceName_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound("https://wiz.example.com/api/wiz/auth/callback?NONCE="));
      assertTrue(issuedSessionBound("https://wiz.example.com/api/wiz/auth/callback?NONCE=abc"));
   }

   @Test
   void authorize_repeatedNonce_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound(
         "https://wiz.example.com/api/wiz/auth/callback?nonce=&nonce=x"));
   }

   @Test
   void authorize_percentEncodedPath_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound(
         "https://stylebi.example.com/api/wiz/auth/%63allback?nonce=abc"));
   }

   @Test
   void authorize_assistantProxyCallback_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound(
         "https://stylebi.example.com/api/assistant/proxy/api/wiz/auth/callback-x"));
      assertTrue(issuedSessionBound(
         "https://stylebi.example.com/api/assistant/proxy?nonce=abc"));
   }

   @Test
   void authorize_chatAppCallbackWithoutNonce_staysSessionBound() throws Exception {
      assertTrue(issuedSessionBound("https://chat.example.com/api/wiz/auth/callback"));
   }
}
