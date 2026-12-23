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
package inetsoft.web.security;

import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.ClientInfo;
import inetsoft.sree.RepletRepository;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.security.*;
import inetsoft.sree.security.db.DatabaseAuthenticationProvider;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.test.*;
import inetsoft.web.security.support.FilterTestSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Bug #84134: a Basic login request on a live HTTP session whose principal has the same user
 * name must be checked against the password, not accepted as already authorized. Runs through
 * the real {@link BasicAuthenticationFilter}, the real {@link SecurityEngine} principal
 * building and a {@link DatabaseAuthenticationProvider} with a password per user, so that
 * the authentication of a wrong password really fails.
 *
 * <p>The cookie-jar case of Bug #77081 (a client that keeps re-sending the same correct Basic
 * credentials on its session keeps that session: one login, no logout) is asserted here
 * too, as the control for the rejection tests.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class BasicAuthenticationFilterSessionPasswordTest {
   private static final String ALICE = "alice";
   private static final String ALICE_PW = "alice-secret";
   private static final String BOB = "bob";
   private static final String BOB_PW = "bob-secret";

   private MockedStatic<SecurityEngine> securityEngineStatic;
   private AuthenticationService authService;
   private SecurityProvider securityProvider;
   private SecurityEngine realEngine;
   private MockMvc mvc;
   private final String org = Organization.getDefaultOrganizationID();

   @BeforeEach
   void setUp() throws Exception {
      Map<String, String> passwords = Map.of(ALICE, ALICE_PW, BOB, BOB_PW);
      DatabaseAuthenticationProvider db = spy(new DatabaseAuthenticationProvider());
      IdentityID[] stored = passwords.keySet().stream()
         .map(n -> new IdentityID(n, org)).toArray(IdentityID[]::new);
      doReturn(stored).when(db).getUsers();
      doReturn(new String[] { org }).when(db).getOrganizationIDs();
      doReturn(new String[0]).when(db).getEmails(any(IdentityID.class));
      doReturn(new String[0]).when(db).getUserGroups(any(IdentityID.class));
      doReturn(new String[0]).when(db).getUserGroups(any(IdentityID.class), anyBoolean());
      doReturn(new IdentityID[0]).when(db).getRoles(any(IdentityID.class));
      // the password check of the provider: the user must exist and the password must match
      doAnswer(inv -> {
         DefaultTicket ticket = (DefaultTicket) inv.getArgument(1);
         return ticket.getName() != null && passwords.containsKey(ticket.getName().name) &&
            passwords.get(ticket.getName().name).equals(ticket.getPassword());
      }).when(db).authenticate(any(), any());

      securityProvider =
         CompositeSecurityProvider.create(db, mock(AuthorizationProvider.class));

      // the real principal-building code (SecurityEngine.authenticate(ClientInfo, ...))
      realEngine = new SecurityEngine(mock(LicenseManager.class), mock(Cluster.class));
      Field users = SecurityEngine.class.getDeclaredField("users");
      users.setAccessible(true);
      users.set(realEngine, new HashMap<>());

      // the engine the filter sees
      SecurityEngine filterEngine = mock(SecurityEngine.class, withSettings().lenient());
      when(filterEngine.getSecurityProvider()).thenReturn(securityProvider);
      when(filterEngine.getAuthenticationChain()).thenReturn(Optional.empty());
      when(filterEngine.getActivePrincipalList()).thenReturn(List.of());
      securityEngineStatic = mockStatic(
         SecurityEngine.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
      securityEngineStatic.when(SecurityEngine::getSecurity).thenReturn(filterEngine);

      authService = mock(AuthenticationService.class, withSettings().lenient());
      doAnswer(inv -> {
         IdentityID userId = inv.getArgument(0);
         String password = inv.getArgument(2);
         ClientInfo info = new ClientInfo(userId, "127.0.0.1", inv.getArgument(10));
         // package-private in SecurityEngine
         Method method = SecurityEngine.class.getDeclaredMethod(
            "authenticate", ClientInfo.class, Object.class, SecurityProvider.class);
         method.setAccessible(true);
         Principal principal = (Principal) method.invoke(
            realEngine, info, new DefaultTicket(userId, password), securityProvider);

         if(principal instanceof SRPrincipal srPrincipal) {
            srPrincipal.setProperty(SUtil.TICKET, userId + ":" + password);
         }

         return principal;
      }).when(authService).authenticate(
         any(), any(), any(), any(), any(), any(), any(), any(),
         anyBoolean(), anyBoolean(), any(), any());

      mvc = FilterTestSupport.builder()
         .withFilter(new BasicAuthenticationFilter(
            mock(SessionLicenseServiceProvider.class), authService))
         .build();
   }

   @AfterEach
   void tearDown() {
      if(securityEngineStatic != null) {
         securityEngineStatic.close();
      }
   }

   // the reported case: a live session for alice, Basic alice with a wrong password
   @Test
   void liveSession_sameUserWrongPassword_isRejected() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      assertEquals(200, login.status());
      assertEquals(key(ALICE), login.principal());

      Result wrong = send(login.session(), ALICE, "wrong");

      // 401 means the chain was not invoked (the dummy controller answers 200)
      assertEquals(401, wrong.status());
      assertNull(wrong.principal(), "no principal may survive the rejected request");
      verifyLogins(2);
   }

   // control: the correct password on a live session is accepted
   @Test
   void liveSession_sameUserRightPassword_isAccepted() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      Result again = send(login.session(), ALICE, ALICE_PW);

      assertEquals(200, again.status());
      assertEquals(key(ALICE), again.principal());
   }

   // a client that keeps re-sending the same correct Basic credentials on its session keeps
   // it: one login in total, never a logout (Bug #77081)
   @Test
   void liveSession_repeatedRightPassword_reusesSessionWithoutAuthenticating() throws Exception {
      Result first = send(new MockHttpSession(), ALICE, ALICE_PW);
      Result second = send(first.session(), ALICE, ALICE_PW);
      Result third = send(second.session(), ALICE, ALICE_PW);

      assertEquals(List.of(200, 200, 200),
                   List.of(first.status(), second.status(), third.status()));
      assertEquals(1, new HashSet<>(List.of(first.sessionId(), second.sessionId(),
                                            third.sessionId())).size());
      verifyLogins(1);
      verify(authService, never()).logout(any(Principal.class), any(), any());
   }

   // another valid user switches the session: the existing logout + authenticate path
   @Test
   void liveSession_otherValidUser_switchesSession() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      Result other = send(login.session(), BOB, BOB_PW);

      assertEquals(200, other.status());
      assertEquals(key(BOB), other.principal());
      assertNotEquals(login.sessionId(), other.sessionId());
      verifyLogins(2);
      verify(authService, atLeastOnce()).logout(any(Principal.class), any(), any());
   }

   // control: another user with a wrong password is rejected the same way (existing behavior)
   @Test
   void liveSession_otherUserWrongPassword_isRejected() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      Result other = send(login.session(), BOB, "wrong");

      assertEquals(401, other.status());
      assertNull(other.principal());
   }

   @Test
   void liveSession_nonexistentUser_isRejected() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      Result other = send(login.session(), "nobody", "whatever");

      assertEquals(401, other.status());
      assertNull(other.principal());
   }

   // the wrong password ends the session like any failed switch does; a fresh correct login
   // afterwards works
   @Test
   void afterRejection_freshCorrectLoginSucceeds() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      Result wrong = send(login.session(), ALICE, "wrong");
      Result retry = send(wrong.session(), ALICE, ALICE_PW);

      assertEquals(401, wrong.status());
      assertEquals(200, retry.status());
      assertEquals(key(ALICE), retry.principal());
   }

   // a session the filter did not log in (another filter/SSO, another node, no fingerprint):
   // a wrong password is rejected, never trusted because of the matching name
   @Test
   void sessionWithoutFingerprint_sameUserWrongPassword_isRejected() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      MockHttpSession session = login.session();
      session.removeAttribute(SessionCredentialFingerprint.ATTRIBUTE);

      Result wrong = send(session, ALICE, "wrong");

      assertEquals(401, wrong.status());
      assertNull(wrong.principal());
   }

   // ... and the right password simply re-authenticates that session (not a bypass, not broken)
   @Test
   void sessionWithoutFingerprint_sameUserRightPassword_reauthenticates() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      MockHttpSession session = login.session();
      session.removeAttribute(SessionCredentialFingerprint.ATTRIBUTE);

      Result again = send(session, ALICE, ALICE_PW);

      assertEquals(200, again.status());
      assertEquals(key(ALICE), again.principal());
      verifyLogins(2);
   }

   // a fingerprint that belongs to another principal (e.g. a login-as session) is of no use
   @Test
   void fingerprintOfAnotherPrincipal_isRejected() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      MockHttpSession session = login.session();
      session.setAttribute(SessionCredentialFingerprint.ATTRIBUTE,
                           SessionCredentialFingerprint.create(key(BOB), ALICE_PW));

      Result wrong = send(session, ALICE, ALICE_PW + "x");

      assertEquals(401, wrong.status());

      // and the right password verified for another principal does not make the session reusable
      Result login2 = send(new MockHttpSession(), ALICE, ALICE_PW);
      login2.session().setAttribute(SessionCredentialFingerprint.ATTRIBUTE,
                                    SessionCredentialFingerprint.create(key(BOB), ALICE_PW));
      Result again = send(login2.session(), ALICE, ALICE_PW);
      assertEquals(200, again.status());
      verify(authService, times(4)).authenticate(
         any(), any(), any(), any(), any(), any(), any(), any(),
         anyBoolean(), anyBoolean(), any(), any());
   }

   // the callers of the login page: the sign-in XHR (X-Requested-With, LoginAsUser empty,
   // FirstLogin), the same with the organization header, and the embedded Basic-only fetch
   @Test
   void liveSession_sameUserWrongPassword_isRejectedForEveryCaller() throws Exception {
      String[][][] callers = {
         // sign-in form XHR
         { { "X-Requested-With", "XMLHttpRequest" }, { "LoginAsUser", "" },
           { "FirstLogin", "true" } },
         // sign-in form XHR with the organization header and the same user as login-as
         { { "X-Requested-With", "XMLHttpRequest" }, { "LoginAsUser", ALICE },
           { "FirstLogin", "false" }, { "X-Inetsoft-Organization-ID", org } },
         // embedded Basic-only fetch
         { }
      };

      for(String[][] headers : callers) {
         Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
         Result wrong = send(login.session(), ALICE, "wrong", headers);

         assertEquals(401, wrong.status(), Arrays.deepToString(headers));
         assertNull(wrong.principal(), Arrays.deepToString(headers));
      }
   }

   // the same callers with the right password are accepted
   @Test
   void liveSession_sameUserRightPassword_isAcceptedForEveryCaller() throws Exception {
      Result login = send(new MockHttpSession(), ALICE, ALICE_PW);
      Result xhr = send(login.session(), ALICE, ALICE_PW,
                        new String[] { "X-Requested-With", "XMLHttpRequest" },
                        new String[] { "LoginAsUser", "" },
                        new String[] { "X-Inetsoft-Organization-ID", org });

      assertEquals(200, xhr.status());
      assertEquals(login.sessionId(), xhr.sessionId());
      verifyLogins(1);
   }

   // the fingerprint holds no plaintext, survives serialization and is bound to its principal
   @Test
   void fingerprint_isOneWaySerializableAndBoundToPrincipal() throws Exception {
      SessionCredentialFingerprint fingerprint =
         SessionCredentialFingerprint.create(key(ALICE), "plain-text-password");
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(fingerprint);
      }

      assertFalse(new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1)
                     .contains("plain-text-password"));

      SessionCredentialFingerprint copy;

      try(ObjectInputStream in = new ObjectInputStream(
         new ByteArrayInputStream(bytes.toByteArray())))
      {
         copy = (SessionCredentialFingerprint) in.readObject();
      }

      assertTrue(copy.matches(key(ALICE), "plain-text-password"));
      assertFalse(copy.matches(key(ALICE), "plain-text-passwor"));
      assertFalse(copy.matches(key(ALICE), ""));
      assertFalse(copy.matches(key(ALICE), null));
      assertFalse(copy.matches(key(BOB), "plain-text-password"));
      assertFalse(copy.matches(null, "plain-text-password"));
   }

   // two fingerprints of the same password differ (per-session random salt)
   @Test
   void fingerprint_usesAPerSessionSalt() throws Exception {
      SessionCredentialFingerprint one = SessionCredentialFingerprint.create(key(ALICE), "pw");
      SessionCredentialFingerprint two = SessionCredentialFingerprint.create(key(ALICE), "pw");
      Field hash = SessionCredentialFingerprint.class.getDeclaredField("hash");
      hash.setAccessible(true);

      assertFalse(Arrays.equals((byte[]) hash.get(one), (byte[]) hash.get(two)));
      assertTrue(one.matches(key(ALICE), "pw"));
      assertTrue(two.matches(key(ALICE), "pw"));
   }

   private String key(String name) {
      return name + IdentityID.KEY_DELIMITER + org;
   }

   // sends one Basic request carrying the session (the client's cookie) and snapshots the
   // outcome before a later request can invalidate the session
   private Result send(MockHttpSession session, String user, String password,
                       String[]... headers) throws Exception
   {
      MockHttpServletRequestBuilder request = post("/api/internal/data")
         .session(session)
         .header("Authorization", basicAuth(user, password));

      for(String[] header : headers) {
         request.header(header[0], header[1]);
      }

      MvcResult result = mvc.perform(request).andReturn();
      MockHttpSession next = (MockHttpSession) result.getRequest().getSession(false);
      Principal principal = next == null ? null :
         (Principal) next.getAttribute(RepletRepository.PRINCIPAL_COOKIE);
      return new Result(result.getResponse().getStatus(),
                        next == null ? new MockHttpSession() : next,
                        next == null ? null : next.getId(),
                        principal == null ? null : principal.getName());
   }

   private void verifyLogins(int count) throws Exception {
      verify(authService, times(count)).authenticate(
         any(), any(), any(), any(), any(), any(), any(), any(),
         anyBoolean(), anyBoolean(), any(), any());
   }

   private record Result(int status, MockHttpSession session, String sessionId,
                         String principal)
   {
   }

   private static String basicAuth(String user, String pass) {
      byte[] bytes = (user + ":" + pass).getBytes(StandardCharsets.US_ASCII);
      return "Basic " + Base64.getEncoder().encodeToString(bytes);
   }
}
