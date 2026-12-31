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
package inetsoft.sree.security.ldap;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import javax.naming.CommunicationException;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.*;
import javax.naming.ldap.LdapContext;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85647: a directory that has never been loaded and cannot be loaded must not make every
 * lookup wait, since a chain asks it before the providers that follow it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("slow")
class LdapUnreachableColdStartTest {
   @BeforeEach
   void setUp() {
      SreeEnv.setProperty(LdapAuthenticationProvider.FAILURE_RETRY_INTERVAL_PROPERTY, "1000");

      provider = new TestProvider();
      provider.setUserSearch("(objectClass=inetOrgPerson)");
      provider.setUserBase("ou=people");
      provider.setUserAttribute("uid");
      provider.setMailAttribute("mail");
      provider.setGroupSearch("(objectClass=groupOfNames)");
      provider.setGroupBase("ou=groups");
      provider.setGroupAttribute("cn");
      provider.setRoleSearch("(objectClass=organizationalRole)");
      provider.setRoleBase("ou=roles");
      provider.setRoleAttribute("cn");
      provider.setProviderName("cold85647-" + (counter++));

      resolvable = true;
      SecurityProvider root = mock(SecurityProvider.class);
      when(root.getAuthenticationProvider()).thenAnswer(i -> resolvable ? provider : null);
      doReturn(root).when(SecurityEngine.getSecurity()).getSecurityProvider();

      executor = Executors.newCachedThreadPool();
   }

   @AfterEach
   void tearDown() {
      executor.shutdownNow();
      provider.tearDown();
      reset(SecurityEngine.getSecurity());
      SreeEnv.remove(LdapAuthenticationProvider.FAILURE_RETRY_INTERVAL_PROPERTY);
   }

   @Test
   void lookupsDoNotWaitAfterTheFirstLoadFailed() {
      SreeEnv.setProperty(LdapAuthenticationProvider.FAILURE_RETRY_INTERVAL_PROPERTY, "30000");
      provider.down = true;
      assertEquals(0, provider.getUsers().length);
      int connects = provider.connects.get();

      assertFasterThan(1000, () -> {
         for(int i = 0; i < 10; i++) {
            assertEquals(0, provider.getUsers().length);
            assertEquals(0, provider.getRoles().length);
            assertNull(provider.getUser(user("alice")));
         }
      });
      assertEquals(connects, provider.connects.get());
   }

   @Test
   void newCallersDoNotPostponeTheFirstLoad() throws Exception {
      List<Future<Long>> calls = new ArrayList<>();

      for(int i = 0; i < 8; i++) {
         calls.add(executor.submit(() -> {
            long start = System.nanoTime();
            assertEquals(1, provider.getUsers().length);
            return Duration.ofNanos(System.nanoTime() - start).toMillis();
         }));
         Thread.sleep(400);
      }

      long first = calls.get(0).get(20, TimeUnit.SECONDS);

      for(Future<Long> call : calls) {
         call.get(20, TimeUnit.SECONDS);
      }

      assertTrue(first < 2500, "first caller waited " + first + " ms");
   }

   @Test
   void callersOfASlowHealthyColdStartGetTheDirectory() throws Exception {
      provider.searchDelay = 2000;
      List<Future<IdentityID[]>> calls = new ArrayList<>();

      for(int i = 0; i < 5; i++) {
         calls.add(executor.submit(() -> provider.getUsers()));
         Thread.sleep(200);
      }

      for(Future<IdentityID[]> call : calls) {
         assertArrayEquals(new IdentityID[] { user("alice") }, call.get(30, TimeUnit.SECONDS));
      }

      assertTrue(provider.getCache(false).isInitialized());
   }

   @Test
   void lookupsDoNotQueueBehindARetryThatIsConnecting() throws Exception {
      provider.down = true;
      provider.getUsers();
      int connects = provider.connects.get();
      provider.connectDelay = 5000;

      // the retry connects by itself
      await(() -> provider.connects.get() > connects);

      assertFasterThan(1000, () -> {
         List<Future<?>> calls = new ArrayList<>();

         for(int i = 0; i < 4; i++) {
            calls.add(executor.submit(() -> provider.getUsers()));
            calls.add(executor.submit(() -> provider.getUser(user("alice"))));
         }

         for(Future<?> call : calls) {
            call.get(20, TimeUnit.SECONDS);
         }
      });
   }

   @Test
   void theDirectoryIsLoadedAfterRecoveryWithoutAnyLookup() throws Exception {
      provider.down = true;
      assertEquals(0, provider.getUsers().length);
      provider.down = false;

      await(() -> provider.getCache(false).isInitialized());
      assertEquals(1, provider.getUsers().length);
   }

   @Test
   void liveLookupsWorkWhileTheRecoveryLoadRuns() throws Exception {
      provider.down = true;
      provider.getUsers();
      provider.roleSearchDelay = 5000;
      provider.down = false;

      await(() -> provider.getCache(false).isLoading());

      assertFasterThan(1000, () -> assertNotNull(provider.getUser(user("alice"))));
      assertFalse(provider.getCache(false).isInitialized());
   }

   @Test
   void aSearchTimeoutDuringTheLoadDoesNotBlockLiveLookups() {
      provider.roleSearchFails = true;
      assertEquals(1, provider.getUsers().length);

      assertFasterThan(1000, () -> {
         for(int i = 0; i < 5; i++) {
            assertNotNull(provider.getUser(user("alice")));
         }
      });
   }

   @Test
   void liveLookupsReturnWhenTheLoadOfThisNodeKeepsFailing() throws Exception {
      provider.down = true;
      provider.getUsers();
      // the load fails before it reaches the directory, as when it is run by another node
      resolvable = false;
      provider.down = false;

      await(() -> !provider.hasNoUsers());
      assertFalse(provider.getCache(false).isInitialized());

      // and it keeps being retried
      resolvable = true;
      await(() -> provider.getCache(false).isInitialized());
   }

   @Test
   void aReloadOfTheConfigurationLoadsAtOnce() {
      SreeEnv.setProperty(LdapAuthenticationProvider.FAILURE_RETRY_INTERVAL_PROPERTY, "30000");
      provider.down = true;
      provider.getUsers();
      provider.down = false;

      provider.flushContextPool();

      assertTrue(provider.getCache(false).isInitialized());
      assertEquals(1, provider.getUsers().length);
   }

   @Test
   void clearCacheDoesNotDeadlockBeforeTheFirstLoad() {
      assertTimeoutPreemptively(Duration.ofSeconds(20), provider::clearCache);
      assertTrue(provider.getCache(false).isInitialized());
   }

   @Test
   void aLookupUnderTheChainWriteLockCompletes() {
      AuthenticationChain chain = new AuthenticationChain();
      chain.setProviders(List.of(provider));
      SecurityProvider root = mock(SecurityProvider.class);
      when(root.getAuthenticationProvider()).thenReturn(chain);
      doReturn(root).when(SecurityEngine.getSecurity()).getSecurityProvider();

      try {
         // as when another provider is removed from the chain
         assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            chain.writeLock();

            try {
               assertEquals(0, provider.getRoles().length);
            }
            finally {
               chain.writeUnlock();
            }
         });
         assertTrue(provider.getCache(false).isInitialized());
      }
      finally {
         chain.setProviders(new ArrayList<>());
         chain.tearDown();
      }
   }

   @Test
   void aLookupWhileHoldingTheSecurityEngineLockCompletes() {
      Lock engineLock = new ReentrantLock();
      SecurityEngine engine = SecurityEngine.getSecurity();
      SecurityProvider root = engine.getSecurityProvider();
      doAnswer(i -> {
         engineLock.lock();
         engineLock.unlock();
         return root;
      }).when(engine).getSecurityProvider();

      assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
         engineLock.lock();

         try {
            assertEquals(1, provider.getUsers().length);
         }
         finally {
            engineLock.unlock();
         }
      });
      assertTrue(provider.getCache(false).isInitialized());
   }

   private static void assertFasterThan(long millis, Executable action) {
      long start = System.nanoTime();
      assertDoesNotThrow(action::run);
      long elapsed = Duration.ofNanos(System.nanoTime() - start).toMillis();
      assertTrue(elapsed < millis, "took " + elapsed + " ms");
   }

   private static void await(BooleanSupplier condition) throws InterruptedException {
      long end = System.nanoTime() + Duration.ofSeconds(15).toNanos();

      while(!condition.getAsBoolean()) {
         assertTrue(System.nanoTime() < end, "condition not met in time");
         Thread.sleep(50);
      }
   }

   private static IdentityID user(String name) {
      return new IdentityID(name, Organization.getDefaultOrganizationID());
   }

   private interface Executable {
      void run() throws Exception;
   }

   /**
    * A provider on a fake directory with one user, which can be down or slow.
    */
   private static final class TestProvider extends GenericLdapAuthenticationProvider {
      boolean hasNoUsers() {
         return getUsers().length == 0;
      }

      @Override
      protected LdapContext createContext() throws NamingException {
         connects.incrementAndGet();
         sleep(connectDelay);

         if(down) {
            throw new CommunicationException("connect refused");
         }

         LdapContext context = mock(LdapContext.class);
         when(context.search(anyString(), anyString(), any(SearchControls.class)))
            .thenAnswer(i -> search(i.getArgument(0)));
         return context;
      }

      @Override
      protected boolean testContext(LdapContext context) {
         return true;
      }

      @Override
      protected boolean supportsNamingListener() {
         return false;
      }

      private NamingEnumeration<SearchResult> search(String base) throws NamingException {
         List<SearchResult> results = new ArrayList<>();

         if(base.contains("roles")) {
            sleep(roleSearchDelay);

            if(roleSearchFails) {
               throw new CommunicationException("LDAP response read timed out");
            }
         }
         else if(base.contains("people")) {
            sleep(searchDelay);
            BasicAttributes attributes = new BasicAttributes();
            attributes.put("uid", "alice");
            attributes.put("entrydn", "uid=alice,ou=people");
            results.add(new SearchResult("uid=alice", null, attributes));
         }

         return new Results(results.iterator());
      }

      private static void sleep(long millis) throws NamingException {
         try {
            Thread.sleep(millis);
         }
         catch(InterruptedException e) {
            throw new NamingException("interrupted");
         }
      }

      final AtomicInteger connects = new AtomicInteger();
      volatile boolean down;
      volatile boolean roleSearchFails;
      volatile long connectDelay;
      volatile long searchDelay;
      volatile long roleSearchDelay;
   }

   private record Results(Iterator<SearchResult> iterator)
      implements NamingEnumeration<SearchResult>
   {
      @Override
      public SearchResult next() {
         return iterator.next();
      }

      @Override
      public boolean hasMore() {
         return iterator.hasNext();
      }

      @Override
      public boolean hasMoreElements() {
         return iterator.hasNext();
      }

      @Override
      public SearchResult nextElement() {
         return iterator.next();
      }

      @Override
      public void close() {
         // nothing to close
      }
   }

   private static int counter;
   private volatile boolean resolvable;
   private TestProvider provider;
   private ExecutorService executor;
}
