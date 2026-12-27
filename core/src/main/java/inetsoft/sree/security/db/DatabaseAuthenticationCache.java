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

package inetsoft.sree.security.db;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.DistributedLong;
import inetsoft.sree.internal.cluster.DistributedMap;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.PermissionRequestScope;
import org.apache.ignite.IgniteException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

class DatabaseAuthenticationCache implements AutoCloseable {
   public DatabaseAuthenticationCache(DatabaseAuthenticationProvider provider) {
      this.provider = provider;
   }

   private boolean initialize() {
      if(closed) {
         return false;
      }

      if(service != null) {
         return true;
      }

      if(provider.getProviderName() == null) {
         return false;
      }

      serviceLock.lock();

      try {
         // Exponential backoff: don't hammer the cluster when the security provider is unavailable
         // (e.g. immediately after a GKE node restart before SecurityEngine has loaded providers).
         if(closed || System.currentTimeMillis() < nextRetryTime) {
            return false;
         }

         if(service == null) {
            try {
               Cluster cluster = Cluster.getInstance();
               String prefix = "DatabaseSecurity:" + provider.getProviderName();
               this.lists = cluster.getReplicatedMap(prefix + ".lists");
               this.orgNames = cluster.getReplicatedMap(prefix + ".orgNames");
               this.orgMembers = cluster.getReplicatedMap(prefix + ".orgMembers");
               this.groupUsers = cluster.getReplicatedMap(prefix + ".groupUsers");
               this.userRoles = cluster.getReplicatedMap(prefix + ".userRoles");
               this.userEmails = cluster.getReplicatedMap(prefix + ".userEmails");
               this.lastLoadTime = cluster.getLong(prefix + ".lastLoadTime");
               // Set service last to avoid race condition - other threads check service != null
               // as a fast-path to skip initialization, so all fields must be set before service
               this.service = cluster.getSingletonService(
                  prefix, DatabaseAuthenticationCacheService.class,
                  () -> new DatabaseAuthenticationCacheServiceImpl(provider.getProviderName()));
               service.connect();
               // Reset backoff on success
               currentRetryDelayMs = INITIAL_RETRY_DELAY_MS;
               nextRetryTime = 0L;
            }
            catch(Exception ex) {
               service = null;
               long retryDelayMs = currentRetryDelayMs;
               nextRetryTime = System.currentTimeMillis() + retryDelayMs;
               currentRetryDelayMs = Math.min(currentRetryDelayMs * 2, MAX_RETRY_DELAY_MS);
               LOG.warn(
                  "Failed to initialize service for provider '{}', will retry in {}s: {}",
                  provider.getProviderName(), retryDelayMs / 1000,
                  ex.getMessage());
               LOG.debug("Service initialization failure detail", ex);
               return false;
            }
         }
      }
      finally {
         serviceLock.unlock();
      }

      return true;
   }

   @Override
   public void close() throws Exception {
      serviceLock.lock();

      try {
         // final: a closed client does not connect to the service again (Bug #79352)
         closed = true;

         if(service != null) {
            try {
               service.disconnect();
            }
            catch(IgniteException e) {
               // Service may have been undeployed by another node, ignore
               LOG.debug("Error disconnecting from service, may have been undeployed", e);
            }
            finally {
               service = null;
            }
         }
      }
      finally {
         serviceLock.unlock();
      }
   }

   public void load() {
      if(!initialize()) {
         return;
      }

      try {
         service.load();
      }
      catch(IgniteException e) {
         if(isServiceNotFoundError(e)) {
            resetService();
            if(initialize()) {
               service.load();
            }
         }
         else {
            throw e;
         }
      }
   }

   public void refresh() {
      if(!initialize()) {
         return;
      }

      try {
         service.refresh();
      }
      catch(IgniteException e) {
         if(isServiceNotFoundError(e)) {
            resetService();
            if(initialize()) {
               service.refresh();
            }
         }
         else {
            throw e;
         }
      }
   }

   public IdentityID[] getUsers() {
      return getIdentityList(USER_LIST);
   }

   public long getLoadTime() {
      return initialize() ? lastLoadTime.get() : 0L;
   }

   /**
    * Gets the cached user list indexed for the merged user check, which is made for every user
    * whose roles or emails are loaded. The index is kept until the cache is loaded again.
    *
    * @return the index, or {@code null} if there is no cached user list.
    */
   @SuppressWarnings("unchecked")
   AuthenticationDAO.IdentityIndex getUserIndex() {
      if(!initialize()) {
         return null;
      }

      // read before the list, so that a load in between only makes the index be built again
      long loadTime = lastLoadTime.get();
      UserIndex current = userIndex;

      if(current == null || current.loadTime() != loadTime) {
         Set<IdentityID> users = lists.get(USER_LIST);

         if(users == null || users.isEmpty()) {
            return null;
         }

         current = new UserIndex(loadTime, provider.getDao().indexIdentities(users));
         userIndex = current;
      }

      return current.index();
   }

   @SuppressWarnings("unchecked")
   public String[] getOrganizations() {
      String[] result = PermissionRequestScope.memoIfPresent(this, "getList", ORG_LIST, () -> {
         Set<String> organizations = initialize() ? lists.get(ORG_LIST) : null;
         return organizations == null ? null : organizations.toArray(new String[0]);
      });

      return result == null ? new String[0] : result.clone();
   }

   /**
    * Reads one of the cached identity lists. Each read copies the whole list out of the cluster,
    * so it is done once per {@link PermissionRequestScope}. A list that is not available is not
    * remembered.
    */
   @SuppressWarnings("unchecked")
   private IdentityID[] getIdentityList(String listName) {
      IdentityID[] result = PermissionRequestScope.memoIfPresent(this, "getList", listName, () -> {
         Set<IdentityID> identities = initialize() ? lists.get(listName) : null;
         return identities == null ? null : identities.toArray(new IdentityID[0]);
      });

      return result == null ? new IdentityID[0] : result.clone();
   }

   public String getOrganizationName(String orgID) {
      if(!initialize()) {
         return null;
      }

      return orgNames.get(orgID);
   }

   public String[] getOrganizationMembers(String orgID) {
      if(!initialize()) {
         return null;
      }

      return orgMembers.get(orgID);
   }

   public IdentityID[] getUsers(IdentityID groupIdentity) {
      if(!initialize()) {
         return new IdentityID[0];
      }

      return PermissionRequestScope.memo(
         this, "getGroupUsers", groupIdentity, () -> groupUsers.computeIfAbsent(groupIdentity, k ->
            new IdentityArray(provider.getDao().getUsers(k).result())).getValue()).clone();
   }

   public IdentityID[] getRoles() {
      return getIdentityList(ROLE_LIST);
   }

   public IdentityID[] getRoles(IdentityID userId) {
      if(!initialize()) {
         return new IdentityID[0];
      }

      IdentityID[] roles = PermissionRequestScope.memoIfPresent(
         this, "getUserRoles", userId, () -> loadRoles(userId));

      // null is a failed lookup, which has no roles
      return roles == null ? new IdentityID[0] : roles.clone();
   }

   private IdentityID[] loadRoles(IdentityID userId) {
      IdentityArray roles = userRoles.get(userId);

      if(roles != null) {
         return roles.getValue();
      }

      QueryResult<IdentityID[]> result = provider.getDao().getRoles(userId);

      // a failed lookup returns no roles and is not cached, so a transient database error does
      // not hide the roles until the cache is cleared
      if(result.failed()) {
         return null;
      }

      roles = userRoles.putIfAbsent(userId, new IdentityArray(result.result()));
      return roles == null ? result.result() : roles.getValue();
   }

   public Map<IdentityID, IdentityID[]> getAllUserRoles() {
      if(!initialize()) {
         return Map.of();
      }

      Map<IdentityID, IdentityID[]> result = new HashMap<IdentityID, IdentityID[]>();

      for(Map.Entry<IdentityID, IdentityArray> entry : userRoles.entrySet()) {
         result.put(entry.getKey(), entry.getValue().getValue());
      }

      return result;
   }

   public IdentityID[] getGroups() {
      return getIdentityList(GROUP_LIST);
   }

   public String[] getEmails(IdentityID userIdentity) {
      if(!initialize()) {
         return new String[0];
      }

      String[] emails = userEmails.get(userIdentity);

      if(emails != null) {
         return emails;
      }

      QueryResult<String[]> result = provider.getDao().getEmails(userIdentity);

      // a failed lookup is not cached, see getRoles(IdentityID)
      if(result.failed()) {
         return result.result();
      }

      emails = userEmails.putIfAbsent(userIdentity, result.result());
      return emails == null ? result.result() : emails;
   }

   public boolean isLoading() {
      if(!initialize()) {
         return false;
      }

      try {
         return service.isLoading();
      }
      catch(IgniteException e) {
         if(isServiceNotFoundError(e)) {
            resetService();
            return initialize() && service.isLoading();
         }
         throw e;
      }
   }

   public boolean isInitialized() {
      if(!initialize()) {
         return false;
      }

      try {
         return service.isInitialized();
      }
      catch(IgniteException e) {
         if(isServiceNotFoundError(e)) {
            resetService();
            return initialize() && service.isInitialized();
         }
         throw e;
      }
   }

   public long getAge() {
      if(!initialize()) {
         return 0L;
      }

      try {
         return service.getAge();
      }
      catch(IgniteException e) {
         if(isServiceNotFoundError(e)) {
            resetService();
            return initialize() ? service.getAge() : 0L;
         }
         throw e;
      }
   }

   /**
    * Checks if the exception indicates that the Ignite service was not found.
    */
   private boolean isServiceNotFoundError(IgniteException e) {
      for(Throwable t = e; t != null; t = t.getCause()) {
         // GridServiceNotFoundException (org.apache.ignite.internal) is the typed signal;
         // check by simple name to avoid a hard dependency on Ignite's internal API.
         if("GridServiceNotFoundException".equals(t.getClass().getSimpleName())) {
            return true;
         }

         // Fall back to message text in case the wrapping changes across Ignite versions.
         String message = t.getMessage();

         if(message != null && message.contains("Failed to find deployed service")) {
            return true;
         }
      }

      return false;
   }

   /**
    * Resets the service reference so it can be reinitialized on next access.
    * This is used to recover from cases where the service was unexpectedly undeployed.
    */
   private void resetService() {
      serviceLock.lock();

      try {
         LOG.warn("Service not found, resetting for reinitialization: DatabaseSecurity:{}",
            provider.getProviderName());
         service = null;
         lists = null;
         orgNames = null;
         orgMembers = null;
         groupUsers = null;
         userRoles = null;
         userEmails = null;
         lastLoadTime = null;
         userIndex = null;
         // Reset backoff so the next access retries immediately
         currentRetryDelayMs = INITIAL_RETRY_DELAY_MS;
         nextRetryTime = 0L;
      }
      finally {
         serviceLock.unlock();
      }
   }

   private record UserIndex(long loadTime, AuthenticationDAO.IdentityIndex index) {}

   private final DatabaseAuthenticationProvider provider;
   private volatile DatabaseAuthenticationCacheService service;
   private volatile boolean closed;
   private final Lock serviceLock = new ReentrantLock();
   @SuppressWarnings("rawtypes")
   private DistributedMap<String, Set> lists;
   private DistributedMap<String, String> orgNames;
   private DistributedMap<String, String[]> orgMembers;
   private DistributedMap<IdentityID, IdentityArray> groupUsers;
   private DistributedMap<IdentityID, IdentityArray> userRoles;
   private DistributedMap<IdentityID, String[]> userEmails;
   private DistributedLong lastLoadTime;
   private volatile UserIndex userIndex;

   // Exponential backoff state for initialize() failures
   private volatile long nextRetryTime = 0L;
   private volatile long currentRetryDelayMs = INITIAL_RETRY_DELAY_MS;

   private static final Logger LOG = LoggerFactory.getLogger(DatabaseAuthenticationCache.class);
   private static final String ORG_LIST = "orgs";
   private static final String USER_LIST = "users";
   private static final String GROUP_LIST = "groups";
   private static final String ROLE_LIST = "roles";
   // Initial backoff after a failed initialize(): 1 second, doubling up to 5 minutes. Keep it
   // short: the singleton host can lag the saving node by a second or two after a provider is
   // added, and every getter returns empty while the backoff is armed.
   private static final long INITIAL_RETRY_DELAY_MS = 1_000L;
   private static final long MAX_RETRY_DELAY_MS = 300_000L;
}