/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

import inetsoft.sree.internal.cluster.*;
import inetsoft.sree.security.*;
import inetsoft.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.naming.NamingException;
import javax.naming.directory.SearchControls;
import javax.naming.event.*;
import javax.naming.ldap.LdapContext;
import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.UnaryOperator;

class LdapAuthenticationCache implements AutoCloseable, NamespaceChangeListener, ObjectChangeListener {
   public LdapAuthenticationCache(LdapAuthenticationProvider provider) {
      this.provider = provider;
      this.cluster = Cluster.getInstance();
      this.debouncer = new DefaultDebouncer<>();
      prefix = "LdapSecurity:" + provider.getProviderName();
      this.loadCount = cluster.getLong(prefix + ".loadCount");
      this.lastLoad = cluster.getLong(prefix + ".lastLoad");
      this.initialized = cluster.getLong(prefix + ".initialized");
      this.lists = cluster.getReplicatedMap(prefix + ".lists");
      this.userDns = cluster.getReplicatedMap(prefix + ".userDns");
      this.groupDns = cluster.getReplicatedMap(prefix + ".groupDns");
      this.roleDns = cluster.getReplicatedMap(prefix + ".roleDns");
      this.emailsMap = cluster.getReplicatedMap(prefix + ".emailsMap");
      this.usersMap = cluster.getReplicatedMap(prefix + ".usersMap");
      this.groupsMap = cluster.getReplicatedMap(prefix + ".groupsMap");
      this.rolesMap = cluster.getReplicatedMap(prefix + ".rolesMap");
      this.identityMap = cluster.getReplicatedMap(prefix + ".identityMap");
      this.identityRoleMap = cluster.getReplicatedMap(prefix + ".identityRoleMap");
      this.commonNames = cluster.getReplicatedMap(prefix + ".commonNames");
   }

   @Override
   public void close() throws Exception {
      closed = true;
      cancelRetry();
      removeListeners();
      executor.shutdown();
      loadExecutor.shutdown();
      debouncer.close();
   }

   public void reset() {
      cancelRetry();
      lastLoadFailure = false;
      removeListeners();
      initialized.compareAndSet(1L, 0L);
      load();
   }

   public void load() {
      refresh(false, true);
   }

   public void refresh() {
      refresh(true, false);
   }

   private void refresh(boolean force, boolean reschedule) {
      refresh(prepareLoad(force), reschedule);
   }

   /**
    * Does the part of a load that takes the locks of the security engine, the provider chain and
    * the provider, on the calling thread, which may already hold them. The returned load takes
    * none of them, so it can be waited for by a thread that does.
    */
   private Callable<Long> prepareLoad(boolean force) {
      try {
         LoadCacheTask task = new LoadCacheTask(provider.getProviderName(), force);

         if(!Tool.equals(cluster.getServiceOwner(prefix), cluster.getLocalMember())) {
            return () -> cluster.submit(prefix, task).get(10L, TimeUnit.MINUTES);
         }

         LdapAuthenticationCache target = task.getProvider().getCache(false);
         return () -> target.load(force).get();
      }
      catch(Exception e) {
         return () -> {
            throw e;
         };
      }
   }

   private void refresh(Callable<Long> loader, boolean reschedule) {
      long next = -1;

      try {
         next = loader.call();
      }
      catch(Exception e) {
         LOG.warn("Failed to refresh LDAP authentication cache", e);
      }

      if(reschedule && next > 0L) {
         try {
            executor.schedule(() -> refresh(false, true), next, TimeUnit.MILLISECONDS);
         }
         catch(RejectedExecutionException e) {
            LOG.debug("LDAP authentication cache closed, reload not scheduled", e);
         }
      }

      listenerLock.lock();

      try {
         // if the load failed, another connection would most likely fail too
         if(!listenersAdded && isInitialized()) {
            addListeners();
            listenersAdded = true;
         }
      }
      finally {
         listenerLock.unlock();
      }
   }

   /**
    * Waits for the first load of the directory. There is one attempt per node, which all callers
    * join, so that new callers don't postpone the debounced load. Once an attempt has failed, or
    * the directory has proved unreachable, callers don't wait anymore: the load is retried in the
    * background until it succeeds.
    */
   void awaitFirstLoad() {
      // a load must not wait for itself
      if(isLoadThread()) {
         return;
      }

      boolean wait = !lastLoadFailure && !provider.hasCommunicationFailure();
      Future<?> attempt;

      synchronized(firstLoadLock) {
         if(closed || retry != null) {
            return;
         }

         attempt = firstLoad == null || firstLoad.isDone() ? null : firstLoad;
      }

      if(attempt == null) {
         // not under firstLoadLock, this may wait for the chain lock
         Callable<Long> loader = prepareLoad(false);

         synchronized(firstLoadLock) {
            if(closed || retry != null) {
               return;
            }

            if(firstLoad == null || firstLoad.isDone()) {
               try {
                  // not on the retry executor, whose tasks may wait for locks the caller holds
                  firstLoad = loadExecutor.submit(() -> runFirstLoad(loader));
               }
               catch(RejectedExecutionException e) {
                  LOG.debug("LDAP authentication cache closed, not loading", e);
                  return;
               }
            }

            attempt = firstLoad;
         }
      }

      if(wait) {
         try {
            attempt.get();
         }
         catch(InterruptedException e) {
            Thread.currentThread().interrupt();
         }
         catch(ExecutionException | CancellationException e) {
            LOG.warn("Failed to load LDAP authentication cache", e);
         }
      }
   }

   /**
    * Makes sure that a retry of the first load is pending, so that requests which are refused
    * because the directory is unreachable are not refused forever.
    */
   void ensureRetry() {
      synchronized(firstLoadLock) {
         if(firstLoad == null || firstLoad.isDone()) {
            scheduleRetry();
         }
      }
   }

   static boolean isLoadThread() {
      return LOAD_THREAD.get() != null;
   }

   private void runFirstLoad(Callable<Long> loader) {
      try {
         refresh(loader, true);
      }
      finally {
         if(!isInitialized()) {
            lastLoadFailure = true;
            scheduleRetry();
         }
      }
   }

   private void scheduleRetry() {
      synchronized(firstLoadLock) {
         if(closed || retry != null) {
            return;
         }

         long delay = LdapAuthenticationProvider.getFailureRetryInterval();

         // a disabled or tiny failure memory must not turn the retry into a reload loop
         if(delay < MIN_RETRY_DELAY) {
            delay = LdapAuthenticationProvider.DEFAULT_FAILURE_RETRY_INTERVAL;
         }

         try {
            int generation = retryGeneration;
            retry = executor.schedule(
               () -> retryFirstLoad(generation), delay, TimeUnit.MILLISECONDS);
         }
         catch(RejectedExecutionException e) {
            LOG.debug("LDAP authentication cache closed, retry not scheduled", e);
         }
      }
   }

   private void retryFirstLoad(int generation) {
      boolean loaded = false;

      try {
         // probe this node's own connection first, the load may run on another node
         if(!closed && !isInitialized() && provider.probeConnection()) {
            refresh(false, true);
         }

         loaded = isInitialized();
      }
      catch(Exception e) {
         LOG.warn("Failed to retry loading LDAP authentication cache", e);
      }
      finally {
         synchronized(firstLoadLock) {
            // a cancelled retry must not replace the one scheduled after it
            if(generation == retryGeneration) {
               retry = null;

               if(!loaded) {
                  scheduleRetry();
               }
            }
         }
      }
   }

   private void cancelRetry() {
      synchronized(firstLoadLock) {
         retryGeneration++;

         if(retry != null) {
            retry.cancel(false);
            retry = null;
         }
      }
   }

   Future<Long> load(boolean force) {
      return debouncer.debounce("load", 1L, TimeUnit.SECONDS, new LoadTask(force), this::reduce);
   }

   private long loadInternal(boolean force) {
      if(!force && !isReloadRequired()) {
         return getNextReloadDelay();
      }

      loadCount.incrementAndGet();

      try {
         String[] newIndividualUsers = provider.getClient().getIndividualUsers();
         String[] newIndividualEmails = provider.getClient().getIndividualEmailAddresses();
         Map<String, String> newUserDns = provider.getClient().getUsers();
         Map<String, String> newGroupDns = provider.getClient().getGroups();
         Map<String, String> newRoleDns = provider.getClient().getRoles();

         try(DistributedTransaction tx = cluster.startTx()) {
            lists.removeAll(new HashSet<>(lists.keySet()));
            lists.put(USER_LIST, new TreeSet<>(Arrays.asList(newIndividualUsers)));
            lists.put(EMAIL_LIST, new TreeSet<>(Arrays.asList(newIndividualEmails)));

            userDns.removeAll(new HashSet<>(userDns.keySet()));
            userDns.putAll(newUserDns);

            groupDns.removeAll(new HashSet<>(groupDns.keySet()));
            groupDns.putAll(newGroupDns);

            roleDns.removeAll(new HashSet<>(roleDns.keySet()));
            roleDns.putAll(newRoleDns);

            emailsMap.removeAll(new HashSet<>(emailsMap.keySet()));
            usersMap.removeAll(new HashSet<>(usersMap.keySet()));
            groupsMap.removeAll(new HashSet<>(groupsMap.keySet()));
            rolesMap.removeAll(new HashSet<>(rolesMap.keySet()));
            identityMap.removeAll(new HashSet<>(identityMap.keySet()));
            identityRoleMap.removeAll(new HashSet<>(identityRoleMap.keySet()));
            commonNames.removeAll(new HashSet<>(commonNames.keySet()));

            tx.commit();
            lastLoad.set(System.currentTimeMillis());
            initialized.compareAndSet(0L, 1L);
         }

         return getNextReloadDelay();
      }
      finally {
         loadCount.decrementAndGet();
      }
   }

   public String[] getUsers() {
      validateListeners();
      return getNames("userNames", userDns);
   }

   public String[] getSubIdentities(String group, int type) {
      validateListeners();
      IdentityKey key = new IdentityKey(group, type);
      return PermissionRequestScope.memo(this, "getSubIdentities", key, () ->
         identityMap.computeIfAbsent(
            key, k -> provider.getClient().searchSubIdentities(group, getGroupDn(group), type)
               .toArray(new String[0]))).clone();
   }

   public String[] getEmails(String user) {
      validateListeners();
      return emailsMap.computeIfAbsent(user, provider.getClient()::getEmails);
   }

   public String[] getIndividualUsers() {
      validateListeners();
      Set<String> individualUsers = lists.get(USER_LIST);
      return individualUsers.toArray(new String[0]);
   }

   public String[] getIndividualEmails() {
      validateListeners();
      Set<String> individualEmails = lists.get(EMAIL_LIST);
      return individualEmails.toArray(new String[0]);
   }

   public String[] getRoles() {
      validateListeners();
      return getNames("roleNames", roleDns);
   }

   public String[] getGroups() {
      validateListeners();
      return getNames("groupNames", groupDns);
   }

   /**
    * Lists the names in a directory map. Listing reads the whole map out of the cluster, so it is
    * done once per {@link PermissionRequestScope}. An empty list is not remembered, since it may
    * only mean that the directory has not been loaded.
    */
   private String[] getNames(String operation, DistributedMap<String, String> map) {
      String[] result = PermissionRequestScope.memoIfPresent(this, operation, null, () -> {
         String[] names = map.keySet().toArray(new String[0]);
         return names.length == 0 ? null : names;
      });

      return result == null ? new String[0] : result.clone();
   }

   /**
    * Gets the common name of a user, which is cached until the next load of the directory.
    *
    * @param name   the login name of the user.
    * @param lookup searches the directory for the common name, and returns null if the search
    *               failed, which is not cached.
    */
   public String getCommonName(String name, UnaryOperator<String> lookup) {
      validateListeners();
      String commonName = commonNames.get(name);

      if(commonName == null) {
         commonName = lookup.apply(name);

         if(commonName != null) {
            commonNames.put(name, commonName);
         }
      }

      return commonName;
   }

   public String getUserDn(String user) {
      validateListeners();
      return userDns.get(user);
   }

   public String getGroupDn(String group) {
      validateListeners();
      return groupDns.get(group);
   }

   public String getRoleDn(String role) {
      validateListeners();
      return roleDns.get(role);
   }

   public String[] getRoles(String name, String dn, int type) {
      validateListeners();
      IdentityKey key = new IdentityKey(name, type);
      return identityRoleMap.computeIfAbsent(key, k -> provider.searchRoles(name, dn, type));
   }

   public User getUser(String name) {
      validateListeners();
      return usersMap.computeIfAbsent(
         name, k -> provider.getClient().getUser(new IdentityID(name, Organization.getDefaultOrganizationID())));
   }

   public Group getGroup(String name) {
      validateListeners();
      return groupsMap.computeIfAbsent(name, provider.getClient()::getGroup);
   }

   public Role getRole(String name) {
      validateListeners();
      return rolesMap.computeIfAbsent(name, provider.getClient()::getRole);
   }

   public boolean isLoading() {
      return loadCount.get() > 0;
   }

   public long getAge() {
      long loaded = lastLoad.get();
      return loaded == 0L ? 0L : System.currentTimeMillis() - loaded;
   }

   public boolean isInitialized() {
      return initialized.get() > 0L;
   }

   private Instant getLastLoadTime() {
      long ts = lastLoad.get();

      if(ts == 0L) {
         return null;
      }

      return Instant.ofEpochMilli(ts);
   }

   private boolean isReloadRequired() {
      Instant loaded = getLastLoadTime();
      return loaded == null ||
         Instant.now().isAfter(loaded.plusMillis(provider.getCacheRefreshDelay()));
   }

   private long getNextReloadDelay() {
      Instant loaded = getLastLoadTime();
      long interval = provider.getCacheRefreshDelay();

      if(loaded == null) {
         return interval;
      }

      long delay = interval - Duration.between(loaded, Instant.now()).toMillis();

      if(delay <= 0) {
         return 1L;
      }

      return delay;
   }

   private Callable<Long> reduce(Callable<Long> c1, Callable<Long> c2) {
      if(c1 instanceof LoadTask t1 && c2 instanceof LoadTask t2) {
         t2.force = t2.force || t1.force;
      }

      return c2;
   }

   @Override
   public void objectAdded(NamingEvent evt) {
      refresh(true, true);
   }

   @Override
   public void objectRemoved(NamingEvent evt) {
      refresh(true, true);
   }

   @Override
   public void objectRenamed(NamingEvent evt) {
      refresh(true, true);
   }

   @Override
   public void objectChanged(NamingEvent evt) {
      refresh(true, true);
   }

   @Override
   public void namingExceptionThrown(NamingExceptionEvent evt) {
      LOG.warn("LDAP exception occurred", evt.getException());
   }

   private void validateListeners() {
      validateLock.lock();

      try {
         Instant now = Instant.now();

         if(validateTimestamp == null || now.isAfter(validateTimestamp)) {
            LdapContext context = dirContext;

            if(dirContext != null && !provider.testContext(context)) {
               addListeners();
            }

            validateTimestamp = now.plus(5L, ChronoUnit.MINUTES);
         }
      }
      finally {
         validateLock.unlock();
      }
   }

   private void addListeners() {
      removeListeners();

      try {
         dirContext = provider.createContext();
         eventContext = (EventDirContext) dirContext.lookup("");

         if(provider.supportsNamingListener()) {
            eventContext.addNamingListener("", SearchControls.SUBTREE_SCOPE, this);
         }
      }
      catch(Exception e) {
         LOG.error("Failed to add LDAP listener, automatic cache invalidation disabled", e);

         if(eventContext != null) {
            try {
               eventContext.close();
            }
            catch(NamingException ignore) {
            }
            finally {
               eventContext = null;
            }
         }

         if(dirContext != null) {
            try {
               dirContext.close();
            }
            catch(NamingException ignore) {
            }
            finally {
               dirContext = null;
            }
         }
      }
   }

   private void removeListeners() {
      if(eventContext != null) {
         listenersAdded = false;

         try {
            //noinspection SynchronizeOnNonFinalField
            synchronized(eventContext) {
               eventContext.removeNamingListener(this);
               eventContext.close();
            }
         }
         catch(NamingException e) {
            LOG.warn("Failed to remove LDAP listener", e);
         }
         finally {
            eventContext = null;
         }
      }

      if(dirContext != null) {
         try {
            dirContext.close();
         }
         catch(NamingException e) {
            LOG.warn("Failed to close LDAP context", e);
         }
         finally {
            dirContext = null;
         }
      }
   }

   private final LdapAuthenticationProvider provider;
   private final Cluster cluster;
   private final Debouncer<String> debouncer;
   private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
      r -> new Thread(r, "LdapAuthenticationCache"));
   private final String prefix;
   private final DistributedLong loadCount;
   private final DistributedLong lastLoad;
   private final DistributedLong initialized;
   private final DistributedMap<String, Set<String>> lists;
   private final DistributedMap<String, String> userDns;
   private final DistributedMap<String, String> groupDns;
   private final DistributedMap<String, String> roleDns;
   private final DistributedMap<String, String[]> emailsMap;
   private final DistributedMap<String, User> usersMap;
   private final DistributedMap<String, Group> groupsMap;
   private final DistributedMap<String, Role> rolesMap;
   private final DistributedMap<IdentityKey, String[]> identityMap;
   private final DistributedMap<IdentityKey, String[]> identityRoleMap;
   private final DistributedMap<String, String> commonNames;
   private boolean listenersAdded = false;
   private LdapContext dirContext;
   private EventDirContext eventContext;
   private Instant validateTimestamp;
   private final Lock validateLock = new ReentrantLock();
   private final Lock listenerLock =  new ReentrantLock();
   private final Object firstLoadLock = new Object();
   private final ExecutorService loadExecutor = Executors.newCachedThreadPool(
      r -> new Thread(r, "LdapAuthenticationCacheLoad"));
   private int retryGeneration;
   private Future<?> firstLoad;
   private Future<?> retry;
   private volatile boolean lastLoadFailure;
   private volatile boolean closed;

   private static final Logger LOG = LoggerFactory.getLogger(LdapAuthenticationCache.class);
   private static final String USER_LIST = "individualUsers";
   private static final String EMAIL_LIST = "individualEmails";
   private static final long MIN_RETRY_DELAY = 1000L;
   private static final ThreadLocal<Boolean> LOAD_THREAD = new ThreadLocal<>();

   private final class LoadTask implements Callable<Long> {
      public LoadTask(boolean force) {
         this.force = force;
      }

      @Override
      public Long call() throws Exception {
         LOAD_THREAD.set(Boolean.TRUE);

         try {
            return loadInternal(force);
         }
         finally {
            LOAD_THREAD.remove();
         }
      }

      private boolean force;
   }

   private static final class IdentityKey implements Serializable {
      public IdentityKey(String name, int type) {
         this.name = name;
         this.type = type;
      }

      @Override
      public boolean equals(Object o) {
         if(this == o) {
            return true;
         }

         if(o == null || getClass() != o.getClass()) {
            return false;
         }

         IdentityKey that = (IdentityKey) o;
         return type == that.type && Objects.equals(name, that.name);
      }

      @Override
      public int hashCode() {
         return Objects.hash(name, type);
      }

      private final String name;
      private final int type;
   }
}
