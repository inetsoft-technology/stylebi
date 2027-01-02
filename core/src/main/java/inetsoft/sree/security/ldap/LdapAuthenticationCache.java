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
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

class LdapAuthenticationCache implements AutoCloseable, NamespaceChangeListener, ObjectChangeListener {
   public LdapAuthenticationCache(LdapAuthenticationProvider provider) {
      this.provider = provider;
      this.activeProvider = () -> LoadCacheTask.isActiveProvider(provider);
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
      this.disabledUsers = cluster.getReplicatedMap(prefix + ".disabledUsers");

      // Every instance of a live provider reloads periodically, not only the one that did the
      // first load: that one is closed when the provider is reconfigured, and its node may leave
      // the cluster. A reload that is not yet due does nothing.
      scheduleReload(provider.getCacheRefreshDelay());
   }

   @Override
   public void close() throws Exception {
      removeListeners();

      synchronized(this) {
         // shutdown() alone would keep the delayed reload, and the thread, until it is due. A load
         // that is already running is not interrupted.
         if(scheduledReload != null) {
            scheduledReload.cancel(false);
         }

         executor.shutdown();
      }

      debouncer.close();
   }

   public void reset() {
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
      long next = -1;

      try {
         next = runLoadTask(force);
      }
      catch(Exception e) {
         LOG.warn("Failed to refresh LDAP authentication cache", e);
      }

      if(reschedule) {
         // a failed load is retried, so that a directory outage does not end the periodic reload
         scheduleReload(next > 0L ? next : getRetryDelay());
      }

      listenerLock.lock();

      try {
         if(!listenersAdded) {
            addListeners();
            listenersAdded = true;
         }
      }
      finally {
         listenerLock.unlock();
      }
   }

   /**
    * Schedules the next periodic load, replacing any pending one.
    */
   private synchronized void scheduleReload(long delay) {
      if(delay <= 0L || executor.isShutdown()) {
         return;
      }

      if(scheduledReload != null) {
         scheduledReload.cancel(false);
      }

      try {
         scheduledReload = executor.schedule(() -> {
            // a provider that is only used to test a configuration stops here
            if(activeProvider.getAsBoolean()) {
               refresh(false, true);
            }
         }, delay, TimeUnit.MILLISECONDS);
      }
      catch(RejectedExecutionException e) {
         LOG.debug("The cache was closed, not scheduling a reload", e);
      }
   }

   private long getRetryDelay() {
      return Math.max(minRetryDelay, Math.min(provider.getCacheRefreshDelay(), MAX_RETRY_DELAY));
   }

   void setMinRetryDelay(long minRetryDelay) {
      this.minRetryDelay = minRetryDelay;
   }

   void setActiveProvider(BooleanSupplier activeProvider) {
      this.activeProvider = activeProvider;
   }

   public boolean isDisabled(String name) {
      // the map outlives a configuration change, so the setting is checked too
      return provider.getDisabledFilter() != null && disabledUsers.containsKey(name);
   }

   /**
    * Updates the disabled state of a single user, read from the directory between two loads.
    *
    * @param name     the lower-cased user name.
    * @param disabled if the directory reports the user as disabled.
    */
   public void setDisabled(String name, boolean disabled) {
      boolean changed = disabled ?
         disabledUsers.put(name, Boolean.TRUE) == null : disabledUsers.remove(name) != null;

      if(changed) {
         usersMap.remove(name);
      }
   }

   /**
    * Reads the disabled users. A failure does not fail the load.
    *
    * @return the disabled user names, or {@code null} to keep the ones already known.
    */
   private Set<String> readDisabledUsers() {
      String filter = provider.getDisabledFilter();

      if(filter == null) {
         return Collections.emptySet();
      }

      Set<String> disabled;

      try {
         disabled = provider.getClient().getDisabledUsers(filter);
      }
      catch(Exception e) {
         LOG.warn(
            "Failed to read the disabled users of security provider {}, keeping the previous list",
            provider.getProviderName(), e);
         return null;
      }

      LOG.info("Security provider {} has {} disabled users", provider.getProviderName(),
               disabled.size());
      String unreadable = provider.getDisabledUnreadableFilter();

      if(unreadable != null) {
         try {
            int count = provider.getClient().getDisabledUsers(unreadable).size();

            if(count > 0) {
               LOG.warn(
                  "The disabled state of {} users of security provider {} can't be read, they " +
                  "are treated as enabled. Check the read permissions of the LDAP administrator.",
                  count, provider.getProviderName());
            }
         }
         catch(Exception e) {
            LOG.debug("Failed to check if the disabled state can be read", e);
         }
      }

      return disabled;
   }

   /**
    * Loads the directory on the cluster node that owns this cache.
    *
    * @return the delay until the next load.
    */
   long runLoadTask(boolean force) throws Exception {
      if(!Tool.equals(cluster.getServiceOwner(prefix), cluster.getLocalMember())) {
         return cluster.submit(prefix, new LoadCacheTask(provider.getProviderName(), force))
            .get(10L, TimeUnit.MINUTES);
      }

      return new LoadCacheTask(provider.getProviderName(), force).call();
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
         Set<String> newDisabledUsers = readDisabledUsers();

         try(DistributedTransaction tx = cluster.startTx()) {
            if(newDisabledUsers != null) {
               disabledUsers.removeAll(new HashSet<>(disabledUsers.keySet()));
               newDisabledUsers.forEach(name -> disabledUsers.put(name, Boolean.TRUE));
            }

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
      return usersMap.computeIfAbsent(name, k -> {
         User user = provider.getClient().getUser(
            new IdentityID(name, Organization.getDefaultOrganizationID()));

         if(isDisabled(name)) {
            return new User(user.getIdentityID(), user.getEmails(), user.getGroups(),
                            user.getRoles(), user.getLocale(), user.getPassword(), false);
         }

         return user;
      });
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
   private final DistributedMap<String, Boolean> disabledUsers;
   private volatile BooleanSupplier activeProvider;
   private ScheduledFuture<?> scheduledReload;
   private long minRetryDelay = 60000L;
   private boolean listenersAdded = false;
   private LdapContext dirContext;
   private EventDirContext eventContext;
   private Instant validateTimestamp;
   private final Lock validateLock = new ReentrantLock();
   private final Lock listenerLock =  new ReentrantLock();

   private static final Logger LOG = LoggerFactory.getLogger(LdapAuthenticationCache.class);
   private static final String USER_LIST = "individualUsers";
   private static final String EMAIL_LIST = "individualEmails";
   private static final long MAX_RETRY_DELAY = 300000L;

   private final class LoadTask implements Callable<Long> {
      public LoadTask(boolean force) {
         this.force = force;
      }

      @Override
      public Long call() throws Exception {
         return loadInternal(force);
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
