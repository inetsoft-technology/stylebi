/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.sree.security;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.nimbusds.jwt.SignedJWT;
import org.slf4j.LoggerFactory;
import inetsoft.sree.ClientInfo;
import inetsoft.sree.RepletRepository;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.ignite.IgniteDistributedMap;
import inetsoft.web.session.IgniteSessionRepository;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.test.*;
import inetsoft.util.ThreadContext;
import inetsoft.util.audit.SessionRecord;
import inetsoft.web.admin.server.NodeProtectionService;
import inetsoft.web.wiz.security.SSOTokenService;
import inetsoft.web.wiz.security.WizServiceAuthenticationFilter;
import inetsoft.web.wiz.security.WizTokenDenylist;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.apache.ignite.Ignite;
import org.apache.ignite.IgniteCache;
import org.apache.ignite.Ignition;
import org.apache.ignite.cache.CacheAtomicityMode;
import org.apache.ignite.cache.CacheMode;
import org.apache.ignite.cache.CacheWriteSynchronizationMode;
import org.apache.ignite.configuration.CacheConfiguration;
import org.apache.ignite.configuration.IgniteConfiguration;
import org.apache.ignite.spi.communication.tcp.TcpCommunicationSpi;
import org.apache.ignite.spi.discovery.tcp.TcpDiscoverySpi;
import org.apache.ignite.spi.discovery.tcp.ipfinder.vm.TcpDiscoveryVmIpFinder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #83567: a token issued for a plugin login (session-unbound, claim {@code sessionBound=false})
 * keeps working after the browser session that clicked Authorize ends, while a session-bound token
 * of the same session (the Wiz portal cookie token) is refused with 401 {@code token-revoked}.
 *
 * <p>The chain is real: tokens from {@link SSOTokenService#createSSOToken}, the browser login from
 * {@code SecurityEngine.authenticate}, the logout from {@link AuthenticationService#logout}, which
 * reaches {@link SecurityEngine#loggedOut} (it writes the denylist key {@code session:<sid>}), and
 * the verdict from {@link WizServiceAuthenticationFilter#doFilter}. The harness is that of
 * {@code ThrowawaySessionExpiryTest}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizPluginLoginSurvivesLogoutTest {
   static final String IP = "192.168.65.1";
   static Ignite ignite;
   static Path workDir;
   static int seq;

   final String org = Organization.getDefaultOrganizationID();
   final IdentityID admin = new IdentityID("admin", org);
   final IdentityID other = new IdentityID("other", org);
   MockedStatic<SecurityEngine> engineStatic;
   SecurityEngine realEngine;
   SecurityProvider provider;
   AuthenticationService auth;
   IgniteSessionRepository repository;
   SSOTokenService tokenService;
   WizServiceAuthenticationFilter wizFilter;
   Principal threadPrincipal;

   @BeforeAll
   static void startIgnite() throws Exception {
      int discoPort = freePort();
      int commPort = freePort();
      TcpDiscoveryVmIpFinder ipFinder = new TcpDiscoveryVmIpFinder();
      ipFinder.setAddresses(Collections.singletonList("127.0.0.1:" + discoPort));
      TcpDiscoverySpi disco = new TcpDiscoverySpi();
      disco.setLocalAddress("127.0.0.1");
      disco.setLocalPort(discoPort);
      disco.setLocalPortRange(0);
      disco.setIpFinder(ipFinder);
      TcpCommunicationSpi comm = new TcpCommunicationSpi();
      comm.setLocalAddress("127.0.0.1");
      comm.setLocalPort(commPort);
      comm.setLocalPortRange(0);
      workDir = Files.createTempDirectory("ignite-83567-plugin");
      IgniteConfiguration config = new IgniteConfiguration();
      config.setIgniteInstanceName("plugin-login-" + UUID.randomUUID());
      config.setWorkDirectory(workDir.toString());
      config.setLocalHost("127.0.0.1");
      config.setDiscoverySpi(disco);
      config.setCommunicationSpi(comm);
      config.setMetricsLogFrequency(0);
      config.setPeerClassLoadingEnabled(false);
      ignite = Ignition.start(config);
   }

   @AfterAll
   static void stopIgnite() throws Exception {
      if(ignite != null) {
         ignite.close();
      }

      if(workDir != null) {
         try(var paths = Files.walk(workDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
         }
      }
   }

   private static int freePort() throws Exception {
      try(ServerSocket s = new ServerSocket(0)) {
         return s.getLocalPort();
      }
   }

   @BeforeEach
   void setUp() throws Exception {
      threadPrincipal = ThreadContext.getContextPrincipal();
      provider = mock(SecurityProvider.class);
      AuthenticationProvider ap = mock(AuthenticationProvider.class);
      when(provider.getAuthenticationProvider()).thenReturn(ap);
      when(ap.isVirtual()).thenReturn(false);
      when(provider.authenticate(any(), any())).thenReturn(true);
      when(provider.getRoles(any())).thenReturn(new IdentityID[0]);
      when(provider.getUserGroups(any())).thenReturn(new String[0]);

      WizTokenDenylist.setMapForTesting(new ConcurrentHashMap<>());
      realEngine = new SecurityEngine(mock(inetsoft.report.internal.license.LicenseManager.class),
                                      mock(Cluster.class));
      CacheConfiguration<Object, Object> cc = new CacheConfiguration<>("users83567-" + (seq++));
      cc.setCacheMode(CacheMode.REPLICATED);
      cc.setAtomicityMode(CacheAtomicityMode.TRANSACTIONAL);
      cc.setWriteSynchronizationMode(CacheWriteSynchronizationMode.FULL_SYNC);
      IgniteCache<Object, Object> cache = ignite.getOrCreateCache(cc);
      setField(realEngine, "users", new IgniteDistributedMap<>(cache));

      engineStatic = mockStatic(SecurityEngine.class,
                                withSettings().defaultAnswer(CALLS_REAL_METHODS));
      engineStatic.when(SecurityEngine::getSecurity).thenReturn(realEngine);

      // the real logout: AuthenticationService publishes a SessionLoggedOutEvent, which Spring
      // delivers to the @EventListener methods SecurityEngine.loggedOut and
      // IgniteSessionRepository.loggedOut
      ApplicationEventPublisher publisher = new ApplicationEventPublisher() {
         @Override
         public void publishEvent(Object event) {
            if(event instanceof SessionLoggedOutEvent logout) {
               realEngine.loggedOut(logout);
               repository.loggedOut(logout);
            }
         }
      };
      auth = new AuthenticationService(
         realEngine, null, null, null, null, mock(SessionLicenseServiceProvider.class),
         publisher, null);

      repository = new IgniteSessionRepository(
         realEngine, auth, mock(NodeProtectionService.class), Cluster.getInstance());
      repository.afterPropertiesSet();

      KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
      gen.initialize(2048);
      KeyPair keys = gen.generateKeyPair();
      tokenService = new SSOTokenService(provider);
      setField(tokenService, "ssoKeyPair", keys);
      wizFilter = new WizServiceAuthenticationFilter(
         mock(SessionLicenseServiceProvider.class), auth);
      setField(wizFilter, "ssoKeyPair", keys);
   }

   @AfterEach
   void tearDown() {
      WizTokenDenylist.setMapForTesting(null);
      engineStatic.close();
      ThreadContext.setContextPrincipal(threadPrincipal);
   }

   @Test
   void anUnboundTokenSurvivesAnExplicitLogoutOfTheBrowser() throws Exception {
      Browser browser = login(admin);
      String bound = tokenService.createSSOToken(browser.principal, "http://localhost");
      String unbound = tokenService.createSSOToken(
         browser.principal, "http://localhost", null, false);
      assertEquals(browser.sid, clientSessionOf(unbound));
      assertEquals(200, serve(bound).status, "premise: the bound token works before the logout");
      assertEquals(200, serve(unbound).status);

      auth.logout(browser.principal, IP, "", true);

      assertFalse(realEngine.isActiveUser(browser.principal), "the browser login ended");
      assertTrue(WizTokenDenylist.isSessionRevoked(browser.sid), "loggedOut wrote the revoke");
      Result refused = serve(bound);
      assertEquals(401, refused.status);
      assertTrue(refused.body.contains("token-revoked"), refused.body);
      assertEquals(200, serve(unbound).status,
                   "the plugin login must survive the browser logout");
   }

   @Test
   void anUnboundTokenSurvivesAPerClientLimitEvictionOfTheBrowser() throws Exception {
      Browser browser = login(admin);
      String bound = tokenService.createSSOToken(browser.principal, "http://localhost");
      String unbound = tokenService.createSSOToken(
         browser.principal, "http://localhost", null, false);

      auth.logout(browser.principal, IP, SessionRecord.LOGOFF_SESSION_LIMIT, true,
                  SessionLoggedOutEvent.REASON_LIMIT);

      assertTrue(WizTokenDenylist.isSessionRevoked(browser.sid));
      assertEquals(401, serve(bound).status);
      assertEquals(200, serve(unbound).status);
   }

   @Test
   void anUnboundTokenSurvivesTheExpiryOfTheBrowserSession() throws Exception {
      Browser browser = login(admin);
      String bound = tokenService.createSSOToken(browser.principal, "http://localhost");
      String unbound = tokenService.createSSOToken(
         browser.principal, "http://localhost", null, false);

      expire(browser.sid);
      repository.checkSessions();

      assertNull(repository.findById(browser.sid));
      assertEquals(401, serve(bound).status);
      assertEquals(200, serve(unbound).status);
   }

   @Test
   void anUnboundTokenOfAnotherSessionIsUnaffected() throws Exception {
      Browser first = login(admin);
      Browser second = login(other);
      String unbound = tokenService.createSSOToken(
         second.principal, "http://localhost", null, false);

      auth.logout(first.principal, IP, "", true);

      assertEquals(200, serve(unbound).status);
   }

   private record Result(int status, String body) {
   }

   /**
    * A cookieless plugin request carrying the token, through the real filter; the principal's
    * session is a real repository session, as in a production request.
    */
   private Result serve(String token) throws Exception {
      IgniteSessionRepository.IgniteSession session = repository.createSession();
      HttpServletRequest request = mock(HttpServletRequest.class);
      HttpServletResponse response = mock(HttpServletResponse.class);
      StringWriter body = new StringWriter();
      when(response.getWriter()).thenReturn(new PrintWriter(body));
      AtomicInteger status = new AtomicInteger(200);
      doAnswer(inv -> {
         status.set(inv.getArgument(0));
         return null;
      }).when(response).setStatus(anyInt());
      FilterChain chain = mock(FilterChain.class);
      when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
      when(request.getContextPath()).thenReturn("");
      when(request.getServletPath()).thenReturn("/api/wiz/v1/sheets");
      when(request.getRequestURI()).thenReturn("/api/wiz/v1/sheets");
      when(request.getRemoteHost()).thenReturn("172.28.0.9");
      HttpSession http = mock(HttpSession.class);
      when(http.getId()).thenReturn(session.getId());
      doAnswer(inv -> {
         session.setAttribute(inv.getArgument(0), inv.getArgument(1));
         repository.save(session);
         return null;
      }).when(http).setAttribute(anyString(), any());
      when(request.getSession(true)).thenReturn(http);

      wizFilter.doFilter(request, response, chain);

      if(status.get() == 200) {
         verify(chain).doFilter(any(), any());
      }
      else {
         verify(chain, never()).doFilter(any(), any());
      }

      return new Result(status.get(), body.toString());
   }

   private record Browser(String sid, SRPrincipal principal) {
   }

   /** A browser login: an HTTP session in the real repository, then the real authenticate. */
   private Browser login(IdentityID user) throws Exception {
      IgniteSessionRepository.IgniteSession session = repository.createSession();
      String sid = session.getId();
      ClientInfo info = new ClientInfo(user, IP, sid);
      SRPrincipal principal = (SRPrincipal) realEngine.authenticate(
         info, new DefaultTicket(user, "pw"), provider);
      session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, principal);
      repository.save(session);
      return new Browser(sid, principal);
   }

   /** Moves the last access of a session past the 30 minute timeout. */
   private void expire(String sid) {
      IgniteSessionRepository.IgniteSession session = repository.findById(sid);
      session.setLastAccessedTime(Instant.now().minus(Duration.ofMinutes(31)));
      repository.save(session);
   }

   /** A heartbeat of the browser: the session's last access is now. */
   private void touch(String sid) {
      IgniteSessionRepository.IgniteSession session = repository.findById(sid);
      session.setLastAccessedTime(Instant.now());
      repository.save(session);
   }

   private static String clientSessionOf(String token) throws Exception {
      return SignedJWT.parse(token).getJWTClaimsSet().getStringClaim("clientSession");
   }

   private static void setField(Object target, String name, Object value) throws Exception {
      Class<?> c = target.getClass();

      while(c != null) {
         try {
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            f.set(target, value);
            return;
         }
         catch(NoSuchFieldException e) {
            c = c.getSuperclass();
         }
      }

      throw new NoSuchFieldException(name);
   }
}
