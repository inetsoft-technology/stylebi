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
package inetsoft.web.wiz.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import inetsoft.sree.RepletRepository;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.uql.util.XSessionService;
import inetsoft.util.PasswordEncryption;
import inetsoft.util.ThreadContext;
import inetsoft.web.wiz.controller.WizTokenRevokeController;
import inetsoft.web.security.RequestPrincipalFilter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Principal;
import java.security.interfaces.RSAPublicKey;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug 76489: a stale/invalid wiz_auth JWT (expiry, or an SSO signing-key rotation) used to
 * hard-401 unconditionally, even when the browser separately held a still-valid StyleBI session
 * -- turning any JWT staleness into a permanent, silent "Generating..." hang in the Composer's
 * AI-agent pairing flow, since the client had nothing to recover from. These tests exercise the
 * fallthrough this fix adds, and -- the load-bearing case -- that it does NOT reopen the
 * stale/deactivated-session gap. InvalidateSessionFilter exempts a wiz-tagged session principal
 * because this filter re-verifies it before serving it without a Bearer (bug #83509).
 */
@ExtendWith(MockitoExtension.class)
@Tag("core")
class WizServiceAuthenticationFilterTest {

   @Mock private SessionLicenseServiceProvider licenseProvider;
   @Mock private AuthenticationService authService;
   @Mock private FilterChain chain;

   private MockedStatic<SreeEnv> sreeEnvMock;
   private MockedStatic<SecurityEngine> securityEngineMock;
   private SecurityEngine mockEngine;
   private SecurityProvider mockProvider;
   private WizServiceAuthenticationFilter filter;
   private KeyPair keyPair;

   @BeforeEach
   void setUp() {
      // isWizAuthEnabled() calls SreeEnv.getProperty(WIZ_AUTH_ENABLED_PROPERTY, "true"), which
      // without a real Spring context throws ShutdownException via PropertiesEngine.getInstance()
      // -> ConfigurationContext.getSpringBean(). Mock it to just return the caller's own default,
      // same as every other security-filter test in this package (see AnonymousUserFilterTest).
      sreeEnvMock = mockStatic(SreeEnv.class, withSettings().strictness(Strictness.LENIENT));
      sreeEnvMock.when(() -> SreeEnv.getProperty(anyString(), anyString()))
         .thenAnswer(invocation -> invocation.getArgument(1));

      securityEngineMock = mockStatic(SecurityEngine.class, withSettings().strictness(Strictness.LENIENT));
      mockEngine = mock(SecurityEngine.class, withSettings().lenient());
      mockProvider = mock(SecurityProvider.class, withSettings().lenient());
      when(mockEngine.getSecurityProvider()).thenReturn(mockProvider);
      // Unstubbed default method -> Mockito does not invoke it; isVirtual() unstubbed -> false,
      // so isSecurityEnabled() defaults to true, matching a standard (non-virtual) deployment.
      // Same gotcha as InvalidateSessionFilterTest.
      when(mockProvider.getAuthenticationProvider()).thenReturn(mockProvider);
      securityEngineMock.when(SecurityEngine::getSecurity).thenReturn(mockEngine);

      // by default the provider knows every user as active, in an active organization, with no
      // roles of its own
      when(mockProvider.getUser(any(IdentityID.class))).thenAnswer(inv -> {
         IdentityID id = inv.getArgument(0);
         User user = mock(User.class, withSettings().lenient());
         when(user.isActive()).thenReturn(true);
         when(user.getOrganizationID()).thenReturn(id.orgID);
         when(user.getGroups()).thenReturn(new String[0]);
         return user;
      });
      when(mockProvider.getOrganization(anyString())).thenAnswer(inv -> {
         Organization org = mock(Organization.class, withSettings().lenient());
         when(org.isActive()).thenReturn(true);
         return org;
      });
      when(mockProvider.getRoles(any(IdentityID.class))).thenReturn(new IdentityID[0]);

      WizTokenDenylist.setMapForTesting(new java.util.concurrent.ConcurrentHashMap<>());
      filter = new WizServiceAuthenticationFilter(licenseProvider, authService);

      // @PostConstruct never fires on a plain "new" in a unit test, so ssoKeyPair starts null;
      // validateTokenAndCreatePrincipal()'s lazy-load fallback then calls
      // PasswordEncryption.newInstance(), which needs a real Spring context and throws
      // ShutdownException -- masking the actual JWT-parse failure these tests mean to exercise
      // under the generic catch(Exception) branch instead of catch(WizAuthenticationException).
      // Set a real key pair directly so validateTokenAndCreatePrincipal reaches SignedJWT.parse()
      // and fails there instead, for a genuine WizAuthenticationException.
      try {
         KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
         generator.initialize(2048);
         keyPair = generator.generateKeyPair();
         ReflectionTestUtils.setField(filter, "ssoKeyPair", keyPair);
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }
   }

   @AfterEach
   void tearDown() {
      WizTokenDenylist.setMapForTesting(null);
      sreeEnvMock.close();
      securityEngineMock.close();
   }

   // ── Bug #76784: @PostConstruct must not crash the server ───────────────────

   @Test
   void initializeKeyPair_getSSOKeyPairThrowsRuntimeException_doesNotPropagate() {
      // A fresh filter, not the one from setUp() whose ssoKeyPair is preset directly -- this
      // exercises initializeKeyPair() itself, the @PostConstruct method.
      WizServiceAuthenticationFilter freshFilter =
         new WizServiceAuthenticationFilter(licenseProvider, authService);

      try(MockedStatic<PasswordEncryption> peMock = mockStatic(PasswordEncryption.class)) {
         PasswordEncryption encryption = mock(PasswordEncryption.class);
         peMock.when(PasswordEncryption::newInstance).thenReturn(encryption);
         try {
            when(encryption.getSSOKeyPair()).thenThrow(
               new RuntimeException("not a valid cloud secret reference"));
         }
         catch(Exception e) {
            throw new IllegalStateException(e);
         }

         // Bug #76784: switching secrets.type away from "local" made getSSOKeyPair() throw an
         // uncaught RuntimeException for a pre-existing local-encrypted key, which used to
         // propagate out of this @PostConstruct, fail the bean, and crash Tomcat startup.
         assertDoesNotThrow(freshFilter::initializeKeyPair,
            "a RuntimeException from getSSOKeyPair() must be caught, not crash the server");
      }
   }

   // ── outer gates, unchanged behavior ───────────────────────────────────────

   @Test
   void doFilter_notWizRequest_skipsFilter_callsChain() throws Exception {
      MockHttpServletRequest request = wizPathRequest();
      request.setServletPath("/portal/dashboard"); // no wiz_auth cookie, not /api/wiz/**
      MockHttpServletResponse response = new MockHttpServletResponse();

      filter.doFilter(request, response, chain);

      verify(chain).doFilter(request, response);
      assertEquals(200, response.getStatus());
   }

   @Test
   void doFilter_noAuthorizationHeader_fallsThroughForOtherFiltersToHandle() throws Exception {
      MockHttpServletRequest request = wizPathRequest();
      MockHttpServletResponse response = new MockHttpServletResponse();

      filter.doFilter(request, response, chain);

      verify(chain).doFilter(request, response);
      assertEquals(200, response.getStatus());
   }

   @Test
   void doFilter_cookieOnlyNoBearer_staleSession_stillPassesThisFilter() throws Exception {
      // The active-user check for such a session belongs to InvalidateSessionFilter (which no
      // longer exempts a wiz_auth cookie); this filter must not start rejecting cookie-only,
      // Bearer-less requests.
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/vs-events/x");
      request.setServletPath("/vs-events/x");
      request.setCookies(new jakarta.servlet.http.Cookie("wiz_auth", "x"));
      SRPrincipal principal = activePrincipal();
      request.getSession(true).setAttribute(RepletRepository.PRINCIPAL_COOKIE, principal);
      when(mockEngine.isActiveUser(principal)).thenReturn(false);
      MockHttpServletResponse response = new MockHttpServletResponse();

      filter.doFilter(request, response, chain);

      verify(chain).doFilter(request, response);
      assertEquals(200, response.getStatus());
   }

   // ── invalid JWT, no existing session to fall back to: still 401 (unchanged) ──

   @Test
   void doFilter_invalidJwt_noExistingSession_stays401_neverCallsChain() throws Exception {
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer not-a-real-jwt");
      MockHttpServletResponse response = new MockHttpServletResponse();

      filter.doFilter(request, response, chain);

      assertEquals(401, response.getStatus());
      verify(chain, never()).doFilter(any(), any());
   }

   // ── invalid JWT, existing session: the new fallthrough ────────────────────

   @Test
   void doFilter_invalidJwt_existingActiveSession_fallsThrough_neverSends401() throws Exception {
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer not-a-real-jwt");
      SRPrincipal principal = activePrincipal();
      request.getSession(true).setAttribute(RepletRepository.PRINCIPAL_COOKIE, principal);
      when(mockEngine.isActiveUser(principal)).thenReturn(true);
      MockHttpServletResponse response = new MockHttpServletResponse();

      filter.doFilter(request, response, chain);

      verify(chain).doFilter(request, response);
      assertEquals(200, response.getStatus());
      assertNull(request.getAttribute(WizServiceAuthenticationFilter.VERIFIED_TOKEN_EXPIRATION_ATTR),
         "A request that fell through to a session must not carry a verified token expiration");
   }

   // ── valid JWT: the verified expiration is exposed to downstream handlers ──

   private SignedJWT signedToken(String user, String org, String clientSession,
                                 IdentityID... tokenRoles) throws Exception
   {
      JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
         .subject(new IdentityID(user, org).convertToKey())
         .audience(List.of("wiz-service"))
         .expirationTime(new Date((System.currentTimeMillis() / 1000L + 3600L) * 1000L))
         .claim("organizationId", org)
         .claim("roles", java.util.Arrays.stream(tokenRoles).map(IdentityID::convertToKey).toList());

      if(clientSession != null) {
         claims.claim("clientSession", clientSession);
      }

      SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims.build());
      jwt.sign(new RSASSASigner(keyPair.getPrivate()));
      return jwt;
   }

   /** A token of {@code clientSession} whose {@code sessionBound} claim is {@code value}. */
   private SignedJWT sessionBoundToken(String clientSession, Object value) throws Exception {
      JWTClaimsSet claims = new JWTClaimsSet.Builder()
         .subject(new IdentityID("alice", "default").convertToKey())
         .audience(List.of("wiz-service"))
         .expirationTime(new Date((System.currentTimeMillis() / 1000L + 3600L) * 1000L))
         .claim("organizationId", "default")
         .claim("roles", List.of())
         .claim("clientSession", clientSession)
         .claim("sessionBound", value)
         .build();
      SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
      jwt.sign(new RSASSASigner(keyPair.getPrivate()));
      return jwt;
   }

   /** Runs the filter on a Bearer request; the principal the chain saw is returned, or null. */
   private Principal serve(SignedJWT jwt, MockHttpServletResponse response) throws Exception {
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer " + jwt.serialize());
      XSessionService sessionService = mock(XSessionService.class);
      lenient().when(sessionService.createSessionID(anyString(), any())).thenReturn("test-session-id");
      AtomicReference<Principal> seen = new AtomicReference<>();
      FilterChain recording = (req, res) ->
         seen.set(((HttpServletRequest) req).getUserPrincipal());

      try(MockedStatic<XSessionService> xss = mockStatic(XSessionService.class)) {
         xss.when(XSessionService::getService).thenReturn(sessionService);
         filter.doFilter(request, response, recording);
      }

      return seen.get();
   }

   @Test
   void principalRolesAndGroupsAreTheProvidersNotTheTokens() throws Exception {
      IdentityID revoked = new IdentityID("Designer", "default");
      IdentityID current = new IdentityID("Analyst", "default");
      when(mockProvider.getRoles(any(IdentityID.class))).thenReturn(new IdentityID[] { current });

      MockHttpServletResponse response = new MockHttpServletResponse();
      SRPrincipal principal = (SRPrincipal) serve(signedToken("alice", "default", null, revoked),
                                                  response);

      assertNotNull(principal);
      assertArrayEquals(new IdentityID[] { current }, principal.getRoles());
   }

   @Test
   void aDeletedUserIsRefusedAsRevoked() throws Exception {
      when(mockProvider.getUser(any(IdentityID.class))).thenReturn(null);
      MockHttpServletResponse response = new MockHttpServletResponse();

      assertNull(serve(signedToken("alice", "default", null), response));
      assertEquals(401, response.getStatus());
   }

   @Test
   void aDeactivatedUserIsRefused() throws Exception {
      when(mockProvider.getUser(any(IdentityID.class))).thenAnswer(inv -> {
         User user = mock(User.class, withSettings().lenient());
         when(user.isActive()).thenReturn(false);
         return user;
      });
      MockHttpServletResponse response = new MockHttpServletResponse();

      assertNull(serve(signedToken("alice", "default", null), response));
      assertEquals(401, response.getStatus());
   }

   @Test
   void anInactiveOrganizationIsRefused() throws Exception {
      when(mockProvider.getOrganization(anyString())).thenAnswer(inv -> {
         Organization org = mock(Organization.class, withSettings().lenient());
         when(org.isActive()).thenReturn(false);
         return org;
      });
      MockHttpServletResponse response = new MockHttpServletResponse();

      assertNull(serve(signedToken("alice", "default", null), response));
      assertEquals(401, response.getStatus());
   }

   @Test
   void aVirtualProviderKeepsTheTokensRoles() throws Exception {
      when(mockProvider.isVirtual()).thenReturn(true);
      when(mockProvider.getUser(any(IdentityID.class))).thenReturn(null);
      IdentityID fromToken = new IdentityID("Designer", "default");

      SRPrincipal principal = (SRPrincipal) serve(
         signedToken("alice", "default", null, fromToken), new MockHttpServletResponse());

      assertNotNull(principal);
      assertArrayEquals(new IdentityID[] { fromToken }, principal.getRoles());
   }

   @Test
   void aTokenOfASessionThatLoggedOutIsRefused() throws Exception {
      WizTokenDenylist.revokeSession("browser-session-1", System.currentTimeMillis() + 60_000L);
      MockHttpServletResponse response = new MockHttpServletResponse();

      assertNull(serve(signedToken("alice", "default", "browser-session-1"), response));
      assertEquals(401, response.getStatus());
      // another session of the same user is unaffected
      assertNotNull(serve(signedToken("alice", "default", "browser-session-2"),
                          new MockHttpServletResponse()));
   }

   // Bug #83567: a plugin-login token (sessionBound=false) outlives the browser session

   @Test
   void anUnboundTokenSurvivesTheLogoutOfItsBrowserSession() throws Exception {
      WizTokenDenylist.revokeSession("browser-session-1", System.currentTimeMillis() + 60_000L);
      MockHttpServletResponse response = new MockHttpServletResponse();

      Principal principal = serve(sessionBoundToken("browser-session-1", Boolean.FALSE), response);

      assertNotNull(principal);
      assertEquals(200, response.getStatus());
      assertEquals("false",
         ((SRPrincipal) principal).getProperty(WizServiceAuthenticationFilter.SESSION_BOUND_PROPERTY));
   }

   @Test
   void aBoundTokenLeavesNoUnboundMarkOnThePrincipal() throws Exception {
      SRPrincipal principal = (SRPrincipal) serve(
         signedToken("alice", "default", "browser-session-2"), new MockHttpServletResponse());

      assertNotNull(principal);
      assertNull(principal.getProperty(WizServiceAuthenticationFilter.SESSION_BOUND_PROPERTY));
   }

   @Test
   void anExplicitlyBoundOrOddSessionBoundClaimIsStillRefusedAfterLogout() throws Exception {
      WizTokenDenylist.revokeSession("browser-session-1", System.currentTimeMillis() + 60_000L);

      // only a JSON false unbinds; true, a string, a number or null stay bound (fail closed)
      for(Object value : new Object[] { Boolean.TRUE, "false", "FALSE", 0, null }) {
         MockHttpServletResponse response = new MockHttpServletResponse();

         assertNull(serve(sessionBoundToken("browser-session-1", value), response),
                    "sessionBound=" + value);
         assertEquals(401, response.getStatus(), "sessionBound=" + value);
      }
   }

   @Test
   void anUnboundTokenIsStillRefusedWhenItsOwnHashIsRevoked() throws Exception {
      SignedJWT jwt = sessionBoundToken("browser-session-1", Boolean.FALSE);
      WizTokenDenylist.revoke(WizTokenDenylist.hash(jwt), System.currentTimeMillis() + 60_000L);
      MockHttpServletResponse response = new MockHttpServletResponse();

      assertNull(serve(jwt, response));
      assertEquals(401, response.getStatus());
   }

   @Test
   void doFilter_validJwt_setsVerifiedTokenExpirationAttribute() throws Exception {
      Date exp = new Date((System.currentTimeMillis() / 1000L + 3600L) * 1000L);
      JWTClaimsSet claims = new JWTClaimsSet.Builder()
         .subject(new IdentityID("alice", "default").convertToKey())
         .audience(List.of("wiz-service"))
         .expirationTime(exp)
         .claim("organizationId", "default")
         .build();
      SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
      jwt.sign(new RSASSASigner(keyPair.getPrivate()));

      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer " + jwt.serialize());
      MockHttpServletResponse response = new MockHttpServletResponse();

      // SRPrincipal's XPrincipal constructor needs XSessionService, which needs Spring
      XSessionService sessionService = mock(XSessionService.class);
      when(sessionService.createSessionID(anyString(), any())).thenReturn("test-session-id");

      try(MockedStatic<XSessionService> xss = mockStatic(XSessionService.class)) {
         xss.when(XSessionService::getService).thenReturn(sessionService);
         filter.doFilter(request, response, chain);
      }

      ArgumentCaptor<ServletRequest> passed = ArgumentCaptor.forClass(ServletRequest.class);
      verify(chain).doFilter(passed.capture(), any());
      assertEquals(exp, passed.getValue().getAttribute(
         WizServiceAuthenticationFilter.VERIFIED_TOKEN_EXPIRATION_ATTR));
      assertEquals(WizTokenDenylist.hash(jwt), passed.getValue().getAttribute(
         WizServiceAuthenticationFilter.VERIFIED_TOKEN_HASH_ATTR));
   }

   @Test
   void doFilter_invalidJwt_existingInactiveSession_stays401_neverCallsChain() throws Exception {
      // The load-bearing case: InvalidateSessionFilter skips its OWN isActiveUser() check for
      // any isWizRequest()==true request, trusting this filter to be the sole gate. A naive
      // fallthrough (chain.doFilter() unconditionally on any invalid JWT) would let an
      // already-deactivated user's stale session ride through with NEITHER filter's check ever
      // having run. This proves that gap is NOT reopened: an inactive principal still 401s.
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer not-a-real-jwt");
      SRPrincipal principal = activePrincipal();
      request.getSession(true).setAttribute(RepletRepository.PRINCIPAL_COOKIE, principal);
      when(mockEngine.isActiveUser(principal)).thenReturn(false);
      MockHttpServletResponse response = new MockHttpServletResponse();

      filter.doFilter(request, response, chain);

      assertEquals(401, response.getStatus());
      verify(chain, never()).doFilter(any(), any());
   }

   @Test
   void doFilter_invalidJwt_sessionWithNoPrincipal_stays401() throws Exception {
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer not-a-real-jwt");
      request.getSession(true); // session exists but carries no PRINCIPAL_COOKIE attribute
      MockHttpServletResponse response = new MockHttpServletResponse();

      filter.doFilter(request, response, chain);

      assertEquals(401, response.getStatus());
      verify(mockEngine, never()).isActiveUser(any());
      verify(chain, never()).doFilter(any(), any());
   }

   @Test
   void doFilter_invalidJwt_securityDisabled_existingSession_fallsThroughWithoutCheckingActiveUser()
      throws Exception
   {
      when(mockProvider.isVirtual()).thenReturn(true); // isSecurityEnabled() -> false
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer not-a-real-jwt");
      request.getSession(true).setAttribute(RepletRepository.PRINCIPAL_COOKIE, activePrincipal());
      MockHttpServletResponse response = new MockHttpServletResponse();

      filter.doFilter(request, response, chain);

      verify(chain).doFilter(request, response);
      assertEquals(200, response.getStatus());
      verify(mockEngine, never()).isActiveUser(any());
   }

   @Test
   void doFilter_invalidJwt_securityEngineUnavailable_stays401() throws Exception {
      // getSecurityEngine() can return null (e.g. cluster shutdown) even when
      // isSecurityEnabled() reported true a moment earlier -- same race
      // InvalidateSessionFilterTest guards for its own doFilter(). Must not NPE, and must not
      // treat "engine unavailable" as "fall through".
      securityEngineMock.when(SecurityEngine::getSecurity).thenReturn(mockEngine, (SecurityEngine) null);
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer not-a-real-jwt");
      request.getSession(true).setAttribute(RepletRepository.PRINCIPAL_COOKIE, activePrincipal());
      MockHttpServletResponse response = new MockHttpServletResponse();

      assertDoesNotThrow(() -> filter.doFilter(request, response, chain));

      assertEquals(401, response.getStatus());
      verify(chain, never()).doFilter(any(), any());
   }

   // ── Bug #81086: the 401 body carries a coarse reason ──────────────────────

   private static final String REASON_PREFIX = "{\"error\":\"Unauthorized\",\"reason\":\"";

   @Test
   void doFilter_expiredToken_reportsTokenExpired() throws Exception {
      assertEquals(REASON_PREFIX + "token-expired\"}",
                   rejectedBody(signed(keyPair, "wiz-service", "alice", -3600L)));
   }

   @Test
   void doFilter_otherKeyToken_reportsSignatureInvalid() throws Exception {
      assertEquals(REASON_PREFIX + "token-signature-invalid\"}",
                   rejectedBody(signed(otherKey(), "wiz-service", "alice", 3600L)));
   }

   @Test
   void doFilter_otherKeyAndExpired_reportsSignatureInvalid() throws Exception {
      // signature is verified before expiry
      assertEquals(REASON_PREFIX + "token-signature-invalid\"}",
                   rejectedBody(signed(otherKey(), "wiz-service", "alice", -3600L)));
   }

   @Test
   void doFilter_wrongAudience_reportsAudienceInvalid() throws Exception {
      assertEquals(REASON_PREFIX + "token-audience-invalid\"}",
                   rejectedBody(signed(keyPair, "someone-else", "alice", 3600L)));
   }

   @Test
   void doFilter_missingSubject_reportsMalformed() throws Exception {
      assertEquals(REASON_PREFIX + "token-malformed\"}",
                   rejectedBody(signed(keyPair, "wiz-service", null, 3600L)));
   }

   @Test
   void doFilter_missingExpiration_reportsMalformed() throws Exception {
      JWTClaimsSet claims = new JWTClaimsSet.Builder()
         .subject("alice").audience(List.of("wiz-service")).build();
      SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
      jwt.sign(new RSASSASigner(keyPair.getPrivate()));
      assertEquals(REASON_PREFIX + "token-malformed\"}", rejectedBody(jwt.serialize()));
   }

   @Test
   void doFilter_garbageToken_reportsMalformed() throws Exception {
      assertEquals(REASON_PREFIX + "token-malformed\"}", rejectedBody("not-a-real-jwt"));
   }

   @Test
   void doFilter_hs256Token_reportsMalformed() throws Exception {
      JWTClaimsSet claims = new JWTClaimsSet.Builder()
         .subject("alice").audience(List.of("wiz-service"))
         .expirationTime(new Date(System.currentTimeMillis() + 3600_000L)).build();
      SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
      jwt.sign(new com.nimbusds.jose.crypto.MACSigner(new byte[32]));
      assertEquals(REASON_PREFIX + "token-malformed\"}", rejectedBody(jwt.serialize()));
   }

   @Test
   void doFilter_keyPairNotInitialized_sendsNoReason() throws Exception {
      ReflectionTestUtils.setField(filter, "ssoKeyPair", null);
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer abc.def.ghi");
      MockHttpServletResponse response = new MockHttpServletResponse();

      try(MockedStatic<PasswordEncryption> peMock = mockStatic(PasswordEncryption.class)) {
         PasswordEncryption encryption = mock(PasswordEncryption.class);
         peMock.when(PasswordEncryption::newInstance).thenReturn(encryption);
         when(encryption.getSSOKeyPair()).thenReturn(null);
         filter.doFilter(request, response, chain);
      }

      assertEquals(401, response.getStatus());
      assertEquals("{\"error\":\"Unauthorized\"}", response.getContentAsString());
   }

   @Test
   void doFilter_unexpectedException_keepsAuthenticationErrorBodyWithoutReason() throws Exception {
      ReflectionTestUtils.setField(filter, "ssoKeyPair", null);
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer abc.def.ghi");
      MockHttpServletResponse response = new MockHttpServletResponse();

      try(MockedStatic<PasswordEncryption> peMock = mockStatic(PasswordEncryption.class)) {
         PasswordEncryption encryption = mock(PasswordEncryption.class);
         peMock.when(PasswordEncryption::newInstance).thenReturn(encryption);
         when(encryption.getSSOKeyPair()).thenThrow(new RuntimeException("boom"));
         filter.doFilter(request, response, chain);
      }

      assertEquals(401, response.getStatus());
      assertEquals("{\"error\":\"Authentication error\"}", response.getContentAsString());
   }

   // ── Bug #82841: a revoked token is rejected ───────────────────────────────

   @Test
   void doFilter_revokedToken_reportsTokenRevoked_neverFallsThroughToActiveSession()
      throws Exception
   {
      String token = signed(keyPair, "wiz-service", "alice", 3600L);
      WizTokenDenylist.revoke(WizTokenDenylist.hash(token),
                              System.currentTimeMillis() + 3600_000L);
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer " + token);
      SRPrincipal principal = activePrincipal();
      request.getSession(true).setAttribute(RepletRepository.PRINCIPAL_COOKIE, principal);
      when(mockEngine.isActiveUser(principal)).thenReturn(true);
      MockHttpServletResponse response = new MockHttpServletResponse();

      filter.doFilter(request, response, chain);

      assertEquals(401, response.getStatus());
      assertEquals(REASON_PREFIX + "token-revoked\"}", response.getContentAsString());
      verify(chain, never()).doFilter(any(), any());
   }

   @Test
   void doFilter_sessionCreatedByRevokedToken_isInvalidatedForCookieOnlyRequest()
      throws Exception
   {
      String token = signed(keyPair, "wiz-service", "alice", 3600L);
      MockHttpServletRequest first = wizPathRequest();
      first.addHeader("Authorization", "Bearer " + token);
      XSessionService sessionService = mock(XSessionService.class);
      when(sessionService.createSessionID(anyString(), any())).thenReturn("test-session-id");

      try(MockedStatic<XSessionService> xss = mockStatic(XSessionService.class)) {
         xss.when(XSessionService::getService).thenReturn(sessionService);
         filter.doFilter(first, new MockHttpServletResponse(), chain);
      }

      MockHttpSession session = (MockHttpSession) first.getSession(false);
      assertNotNull(session.getAttribute(RepletRepository.PRINCIPAL_COOKIE));

      WizTokenDenylist.revoke(WizTokenDenylist.hash(token),
                              System.currentTimeMillis() + 3600_000L);
      MockHttpServletRequest cookieOnly = wizPathRequest();
      cookieOnly.setSession(session);
      filter.doFilter(cookieOnly, new MockHttpServletResponse(), chain);

      assertTrue(session.isInvalid(), "the session minted by the revoked token must be invalidated");
   }

   @Test
   void doFilter_signatureVariantOfRevokedToken_isRejectedAsRevoked() throws Exception {
      String token = signed(keyPair, "wiz-service", "alice", 3600L);
      String variant = signatureVariant(token);
      assertNotEquals(token, variant);
      assertTrue(SignedJWT.parse(variant).verify(
         new RSASSAVerifier((RSAPublicKey) keyPair.getPublic())),
         "precondition: the re-encoded variant still verifies");
      assertEquals(WizTokenDenylist.hash(token), WizTokenDenylist.hash(variant));

      WizTokenDenylist.revoke(WizTokenDenylist.hash(token),
                              System.currentTimeMillis() + 3600_000L);

      assertEquals(REASON_PREFIX + "token-revoked\"}", rejectedBody(variant));
   }

   @Test
   void doFilter_tokenRevokedThroughFilterAndController_rejectsSignatureVariant()
      throws Exception
   {
      String token = signed(keyPair, "wiz-service", "alice", 3600L);
      MockHttpServletRequest revokeRequest = wizPathRequest();
      revokeRequest.addHeader("Authorization", "Bearer " + token);
      MockHttpServletResponse revokeResponse = new MockHttpServletResponse();
      FilterChain revokeChain = (req, res) -> {
         int status = new WizTokenRevokeController().revoke((HttpServletRequest) req)
            .getStatusCode().value();
         ((MockHttpServletResponse) res).setStatus(status);
      };
      XSessionService sessionService = mock(XSessionService.class);
      when(sessionService.createSessionID(anyString(), any())).thenReturn("test-session-id");

      try(MockedStatic<XSessionService> xss = mockStatic(XSessionService.class)) {
         xss.when(XSessionService::getService).thenReturn(sessionService);
         filter.doFilter(revokeRequest, revokeResponse, revokeChain);
      }

      assertEquals(200, revokeResponse.getStatus());
      assertEquals(REASON_PREFIX + "token-revoked\"}", rejectedBody(signatureVariant(token)));
   }

   @Test
   void doFilter_sessionCreatedBySignatureVariant_isInvalidatedWhenOriginalRevoked()
      throws Exception
   {
      String token = signed(keyPair, "wiz-service", "alice", 3600L);
      MockHttpServletRequest first = wizPathRequest();
      first.addHeader("Authorization", "Bearer " + signatureVariant(token));
      XSessionService sessionService = mock(XSessionService.class);
      when(sessionService.createSessionID(anyString(), any())).thenReturn("test-session-id");

      try(MockedStatic<XSessionService> xss = mockStatic(XSessionService.class)) {
         xss.when(XSessionService::getService).thenReturn(sessionService);
         filter.doFilter(first, new MockHttpServletResponse(), chain);
      }

      MockHttpSession session = (MockHttpSession) first.getSession(false);
      assertNotNull(session.getAttribute(RepletRepository.PRINCIPAL_COOKIE));

      WizTokenDenylist.revoke(WizTokenDenylist.hash(token),
                              System.currentTimeMillis() + 3600_000L);
      MockHttpServletRequest cookieOnly = wizPathRequest();
      cookieOnly.setSession(session);
      filter.doFilter(cookieOnly, new MockHttpServletResponse(), chain);

      assertTrue(session.isInvalid(),
                 "the session minted by a variant of the revoked token must be invalidated");
   }

   /**
    * Returns the token with the last signature character changed in an unused low bit only. A
    * 2048-bit RS256 signature is 342 base64url characters, whose last character carries just 2
    * of its 6 bits, so the result decodes to the same signature bytes and still verifies.
    */
   private static String signatureVariant(String token) {
      String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
      int last = token.length() - 1;
      int index = alphabet.indexOf(token.charAt(last));
      return token.substring(0, last) + alphabet.charAt(index ^ 1);
   }

   private String rejectedBody(String token) throws Exception {
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer " + token);
      MockHttpServletResponse response = new MockHttpServletResponse();
      filter.doFilter(request, response, chain);
      assertEquals(401, response.getStatus());
      verify(chain, never()).doFilter(any(), any());
      return response.getContentAsString();
   }

   private static KeyPair otherKey() throws Exception {
      KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
      generator.initialize(2048);
      return generator.generateKeyPair();
   }

   private static String signed(KeyPair kp, String aud, String sub, long expOffsetSeconds)
      throws Exception
   {
      JWTClaimsSet.Builder b = new JWTClaimsSet.Builder()
         .audience(List.of(aud))
         .expirationTime(new Date(System.currentTimeMillis() + expOffsetSeconds * 1000L));

      if(sub != null) {
         b.subject(sub);
      }

      SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), b.build());
      jwt.sign(new RSASSASigner(kp.getPrivate()));
      return jwt.serialize();
   }

   // ── Bug #83019: a wiz bearer must not change a browser session's permissions ──

   private static SRPrincipal wizTagged(String user) {
      SRPrincipal principal = mock(SRPrincipal.class, withSettings().lenient());
      when(principal.getRoles()).thenReturn(new IdentityID[0]);
      when(principal.getName()).thenReturn(user + IdentityID.KEY_DELIMITER + "default");
      when(principal.getProperty("wiz")).thenReturn("true");
      return principal;
   }

   /** Runs the filter for a bearer token and returns the request the chain received. */
   private ServletRequest runBearer(MockHttpServletRequest request, String user) throws Exception {
      request.addHeader("Authorization",
                        "Bearer " + signed(keyPair, "wiz-service", user, 3600L));
      XSessionService sessionService = mock(XSessionService.class);
      lenient().when(sessionService.createSessionID(anyString(), any())).thenReturn("test-session-id");
      FilterChain localChain = mock(FilterChain.class);

      try(MockedStatic<XSessionService> xss = mockStatic(XSessionService.class)) {
         xss.when(XSessionService::getService).thenReturn(sessionService);
         filter.doFilter(request, new MockHttpServletResponse(), localChain);
      }

      ArgumentCaptor<ServletRequest> passed = ArgumentCaptor.forClass(ServletRequest.class);
      verify(localChain).doFilter(passed.capture(), any());
      return passed.getValue();
   }

   private static MockHttpServletRequest portalRequest(MockHttpSession session) {
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/portal/dashboard");
      request.setServletPath("/portal/dashboard");
      request.setSession(session);
      return request;
   }

   @Test
   void doFilter_bearerWithNonWizSession_keepsSessionPrincipal_cookieOnlyRequestStaysNonWiz()
      throws Exception
   {
      SRPrincipal browser = activePrincipal();
      MockHttpSession session = new MockHttpSession();
      session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, browser);
      MockHttpServletRequest request = wizPathRequest();
      request.setSession(session);

      ServletRequest passed = runBearer(request, "alice");

      assertSame(browser, session.getAttribute(RepletRepository.PRINCIPAL_COOKIE));
      Principal verified = SUtil.getPrincipal((HttpServletRequest) passed);
      assertTrue(SRPrincipal.isWizPrincipal(verified),
                 "the bearer request itself is served as the verified wiz principal");

      Principal later = SUtil.getPrincipal(portalRequest(session));
      assertSame(browser, later);
      assertFalse(SRPrincipal.isWizPrincipal(later));
   }

   @Test
   void doFilter_sessionOfUserA_bearerOfUserB_doesNotSwapTheSession() throws Exception {
      SRPrincipal userA = activePrincipal();
      MockHttpSession session = new MockHttpSession();
      session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, userA);
      MockHttpServletRequest request = wizPathRequest();
      request.setSession(session);

      ServletRequest passed = runBearer(request, "bob");

      assertSame(userA, session.getAttribute(RepletRepository.PRINCIPAL_COOKIE));
      assertTrue(SUtil.getPrincipal((HttpServletRequest) passed).getName().startsWith("bob"));
   }

   @Test
   void doFilter_wizOnlySession_servesBearerRequestOnNonWizPathWithWizPrincipal() throws Exception {
      MockHttpServletRequest first = wizPathRequest();
      runBearer(first, "alice");
      MockHttpSession session = (MockHttpSession) first.getSession(false);
      assertTrue(SRPrincipal.isWizPrincipal(
         (Principal) session.getAttribute(RepletRepository.PRINCIPAL_COOKIE)),
         "a new session still receives the wiz principal for the session-lifecycle code");

      MockHttpServletRequest second = new MockHttpServletRequest("GET", "/vs-events/x");
      second.setServletPath("/vs-events/x");
      second.setSession(session);
      second.setCookies(new jakarta.servlet.http.Cookie("wiz_auth", "gateway-sent"));
      ServletRequest passed = runBearer(second, "alice");

      assertTrue(SRPrincipal.isWizPrincipal(SUtil.getPrincipal((HttpServletRequest) passed)));
   }

   @Test
   void getPrincipal_wizTaggedSessionPrincipal_usedOnlyOnWizApiPaths() {
      MockHttpSession session = new MockHttpSession();
      SRPrincipal wiz = wizTagged("alice");
      session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, wiz);

      assertNull(SUtil.getPrincipal(portalRequest(session)),
                 "a cookie-only portal request must not inherit the wiz bypass");
      MockHttpServletRequest em = portalRequest(session);
      em.addHeader(RepletRepository.EM_CLIENT, "true");
      assertNull(SUtil.getPrincipal(em));

      MockHttpServletRequest wizPath = wizPathRequest();
      wizPath.setSession(session);
      assertSame(wiz, SUtil.getPrincipal(wizPath));
   }

   @Test
   void getPrincipal_emClonedWizTaggedPrincipal_notReturnedOnNonWizPath() {
      MockHttpSession session = new MockHttpSession();
      session.setAttribute(RepletRepository.EM_PRINCIPAL_COOKIE, wizTagged("alice"));
      MockHttpServletRequest em = portalRequest(session);
      em.addHeader(RepletRepository.EM_CLIENT, "true");

      assertNull(SUtil.getPrincipal(em));
   }

   @Test
   void httpServiceRequestGetPrincipal_sessionFallbackIgnoresWizTaggedSessionPrincipal() {
      MockHttpSession session = new MockHttpSession();
      SRPrincipal wiz = wizTagged("alice");
      session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, wiz);

      Principal onPortal =
         new inetsoft.sree.web.HttpServiceRequest(portalRequest(session)).getPrincipal();

      assertNull(onPortal, "the session fallback must not hand the wiz principal to a portal path");
      assertSame(wiz, session.getAttribute(RepletRepository.PRINCIPAL_COOKIE));

      MockHttpServletRequest wizPath = wizPathRequest();
      wizPath.setSession(session);
      assertSame(wiz, new inetsoft.sree.web.HttpServiceRequest(wizPath).getPrincipal());
   }

   @Test
   void doFilter_revokedTokenDoesNotInvalidateNonWizBrowserSession()throws Exception {
      String token = signed(keyPair, "wiz-service", "alice", 3600L);
      MockHttpSession session = new MockHttpSession();
      session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, activePrincipal());
      MockHttpServletRequest first = wizPathRequest();
      first.setSession(session);
      first.addHeader("Authorization", "Bearer " + token);
      XSessionService sessionService = mock(XSessionService.class);
      when(sessionService.createSessionID(anyString(), any())).thenReturn("test-session-id");

      try(MockedStatic<XSessionService> xss = mockStatic(XSessionService.class)) {
         xss.when(XSessionService::getService).thenReturn(sessionService);
         filter.doFilter(first, new MockHttpServletResponse(), chain);
      }

      WizTokenDenylist.revoke(WizTokenDenylist.hash(token),
                              System.currentTimeMillis() + 3600_000L);
      MockHttpServletRequest cookieOnly = wizPathRequest();
      cookieOnly.setSession(session);
      filter.doFilter(cookieOnly, new MockHttpServletResponse(), chain);

      assertFalse(session.isInvalid(),
                  "revoking a wiz token must not end the browser's own StyleBI session");
   }

   @Test
   void requestPrincipalFilter_prefersTheVerifiedRequestPrincipalOverTheSessionPrincipal()
      throws Exception
   {
      SRPrincipal browser = activePrincipal();
      SRPrincipal verified = wizTagged("alice");
      MockHttpSession session = new MockHttpSession();
      session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, browser);
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/vs-events/x");
      request.setServletPath("/vs-events/x");
      request.setSession(session);
      request.setAttribute(SUtil.VERIFIED_WIZ_PRINCIPAL_ATTR, verified);

      AtomicReference<Principal> seen = new AtomicReference<>();
      AtomicReference<Principal> context = new AtomicReference<>();
      FilterChain capture = (req, res) -> {
         seen.set(((HttpServletRequest) req).getUserPrincipal());
         context.set(ThreadContext.getContextPrincipal());
      };

      new RequestPrincipalFilter(licenseProvider, authService)
         .doFilter(request, new MockHttpServletResponse(), capture);

      assertSame(verified, seen.get());
      assertSame(verified, context.get());
   }

   // ── Bug #83509: a stored wiz principal is re-verified before it is served without a Bearer ──

   /** Sets the expiration the session recorded for its token to a past instant. */
   private static void expireStoredToken(MockHttpSession session) {
      for(String name : java.util.Collections.list(session.getAttributeNames())) {
         if(name.endsWith("tokenExpiration")) {
            session.setAttribute(name, System.currentTimeMillis() - 1000L);
         }
      }
   }

   /** Mints a wiz session through a verified Bearer request and returns that session. */
   private MockHttpSession mintSession(SignedJWT jwt) throws Exception {
      MockHttpServletRequest request = wizPathRequest();
      request.addHeader("Authorization", "Bearer " + jwt.serialize());
      MockHttpServletResponse response = new MockHttpServletResponse();
      XSessionService sessionService = mock(XSessionService.class);
      lenient().when(sessionService.createSessionID(anyString(), any())).thenReturn("test-session-id");

      try(MockedStatic<XSessionService> xss = mockStatic(XSessionService.class)) {
         xss.when(XSessionService::getService).thenReturn(sessionService);
         filter.doFilter(request, response, chain);
      }

      assertEquals(200, response.getStatus());
      MockHttpSession session = (MockHttpSession) request.getSession(false);
      assertNotNull(session);
      assertFalse(session.isInvalid());
      return session;
   }

   /** Runs a request on {@code session} with the given Authorization header (or none). */
   private boolean serveOnSession(MockHttpSession session, String authorization,
                                  MockHttpServletResponse response) throws Exception
   {
      MockHttpServletRequest request = wizPathRequest();
      request.setSession(session);

      if(authorization != null) {
         request.addHeader("Authorization", authorization);
      }

      AtomicReference<Boolean> ran = new AtomicReference<>(false);
      XSessionService sessionService = mock(XSessionService.class);
      lenient().when(sessionService.createSessionID(anyString(), any())).thenReturn("test-session-id");

      try(MockedStatic<XSessionService> xss = mockStatic(XSessionService.class)) {
         xss.when(XSessionService::getService).thenReturn(sessionService);
         filter.doFilter(request, response, (req, res) -> ran.set(true));
      }

      return ran.get();
   }

   @Test
   void storedWizSession_userDeactivated_isInvalidatedOnBearerlessRequest() throws Exception {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));
      when(mockProvider.getUser(any(IdentityID.class))).thenAnswer(inv -> {
         User user = mock(User.class, withSettings().lenient());
         when(user.isActive()).thenReturn(false);
         return user;
      });

      serveOnSession(session, null, new MockHttpServletResponse());

      assertTrue(session.isInvalid(), "a deactivated user's wiz session must not keep serving");
   }

   @Test
   void storedWizSession_userDeleted_isInvalidatedOnBearerlessRequest() throws Exception {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));
      when(mockProvider.getUser(any(IdentityID.class))).thenReturn(null);

      serveOnSession(session, null, new MockHttpServletResponse());

      assertTrue(session.isInvalid());
   }

   @Test
   void storedWizSession_organizationDeactivated_isInvalidatedOnBearerlessRequest()
      throws Exception
   {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));
      when(mockProvider.getOrganization(anyString())).thenAnswer(inv -> {
         Organization org = mock(Organization.class, withSettings().lenient());
         when(org.isActive()).thenReturn(false);
         return org;
      });

      serveOnSession(session, null, new MockHttpServletResponse());

      assertTrue(session.isInvalid());
   }

   @Test
   void storedWizSession_tokenExpired_isInvalidatedOnBearerlessRequest() throws Exception {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));
      expireStoredToken(session);

      serveOnSession(session, null, new MockHttpServletResponse());

      assertTrue(session.isInvalid(), "the JWT that created the session has expired");
   }

   @Test
   void storedWizSession_noRecordedExpiry_failsClosed() throws Exception {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));
      for(String name : java.util.Collections.list(session.getAttributeNames())) {
         if(name.endsWith("tokenExpiration")) {
            session.removeAttribute(name);
         }
      }

      serveOnSession(session, null, new MockHttpServletResponse());

      assertTrue(session.isInvalid());
   }

   @Test
   void storedWizSession_boundBrowserSessionLoggedOut_isInvalidated() throws Exception {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));
      WizTokenDenylist.revokeSession("browser-1", System.currentTimeMillis() + 60_000L);

      serveOnSession(session, null, new MockHttpServletResponse());

      assertTrue(session.isInvalid());
   }

   @Test
   void storedWizSession_unboundTokenSurvivesBrowserLogout() throws Exception {
      MockHttpSession session = mintSession(sessionBoundToken("browser-1", Boolean.FALSE));
      WizTokenDenylist.revokeSession("browser-1", System.currentTimeMillis() + 60_000L);

      assertTrue(serveOnSession(session, null, new MockHttpServletResponse()));
      assertFalse(session.isInvalid());
   }

   @Test
   void storedWizSession_stillValid_isServedOnBearerlessRequest() throws Exception {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));

      assertTrue(serveOnSession(session, null, new MockHttpServletResponse()),
                 "the chain must run for a session whose principal is still valid");
      assertFalse(session.isInvalid());
   }

   @Test
   void storedWizSession_invalidBearerFallback_staleSessionIs401() throws Exception {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));
      when(mockProvider.getUser(any(IdentityID.class))).thenAnswer(inv -> {
         User user = mock(User.class, withSettings().lenient());
         when(user.isActive()).thenReturn(false);
         return user;
      });
      // the registry still lists the user, so only the provider re-check can catch it
      when(mockEngine.isActiveUser(any())).thenReturn(true);
      MockHttpServletResponse response = new MockHttpServletResponse();

      boolean ran = serveOnSession(session, "Bearer not-a-real-jwt", response);

      assertFalse(ran, "a stale session must not be served through the invalid-Bearer fallback");
      assertEquals(401, response.getStatus());
      assertTrue(session.isInvalid());
   }

   @Test
   void storedWizSession_validBearer_keepsSessionEvenWhenStoredPrincipalWouldBeStale()
      throws Exception
   {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));
      expireStoredToken(session);
      MockHttpServletResponse response = new MockHttpServletResponse();

      assertTrue(serveOnSession(session,
         "Bearer " + signedToken("alice", "default", "browser-1").serialize(), response));
      assertFalse(session.isInvalid(), "a refreshed token must not drop the session");
   }

   @Test
   void storedWizSession_providerThrows_failsClosed() throws Exception {
      MockHttpSession session = mintSession(signedToken("alice", "default", "browser-1"));
      when(mockProvider.getUser(any(IdentityID.class))).thenThrow(new IllegalStateException("down"));

      assertFalse(serveOnSession(session, "Bearer not-a-real-jwt", new MockHttpServletResponse()));
      assertTrue(session.isInvalid());
   }

   @Test
   void browserSessionPrincipal_cookieOnlyRequest_isNotTouchedByTheWizRecheck() throws Exception {
      MockHttpSession session = new MockHttpSession();
      session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, activePrincipal());
      when(mockProvider.getUser(any(IdentityID.class))).thenReturn(null);

      assertTrue(serveOnSession(session, null, new MockHttpServletResponse()));
      assertFalse(session.isInvalid());
   }

   // ── helpers ────────────────────────────────────────────────────────────────

   private static MockHttpServletRequest wizPathRequest() {
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/wiz/pairing/mint");
      request.setServletPath("/api/wiz/pairing/mint");
      return request;
   }

   private static SRPrincipal activePrincipal() {
      SRPrincipal principal = mock(SRPrincipal.class, withSettings().lenient());
      when(principal.getRoles()).thenReturn(new IdentityID[0]);
      when(principal.getName()).thenReturn("alice" + IdentityID.KEY_DELIMITER + "default");
      return principal;
   }
}
