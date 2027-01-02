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

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.internal.SUtil;
import inetsoft.storage.*;
import inetsoft.uql.util.Identity;
import inetsoft.uql.XPrincipal;
import inetsoft.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

/**
 * Authentication module that stores user, password, group and role information
 * on the file system.
 *
 * @author InetSoft Technology
 * @since 8.5
 */
public class FileAuthenticationProvider extends AbstractEditableAuthenticationProvider {
   /**
    * Initializes this module.
    */
   @SuppressWarnings("unchecked")
   private void init() {
      synchronized(this) {
         if(isStorageOpen(userStorage) && isStorageOpen(groupStorage) &&
            isStorageOpen(roleStorage) && isStorageOpen(organizationStorage))
         {
            return;
         }

         roleStorage = KeyValueStorageManager.getInstance().getStorage(
            "defaultSecurityRoles", new LoadRolesTask("defaultSecurityRoles"));
         userStorage = KeyValueStorageManager.getInstance().getStorage(
            "defaultSecurityUsers", new LoadUsersTask("defaultSecurityUsers"));
         groupStorage = KeyValueStorageManager.getInstance().getStorage("defaultSecurityGroups");
         organizationStorage = KeyValueStorageManager.getInstance().getStorage(
            "defaultSecurityOrganizations",
            new LoadOrganizationsTask("defaultSecurityOrganizations"));

         // the caches are node-local, so they must also be invalidated when another cluster node
         // changes a user, group or role (Bug #76973). The listeners are added again whenever a
         // storage is re-opened; re-adding the same listener to an open storage is a no-op.
         roleStorage.addListener(roleCacheListener);
         userStorage.addListener(userCacheListener);
         groupStorage.addListener(groupCacheListener);

         // a change made while a storage was closed (e.g. by another provider's tearDown()) fired no
         // listener, so drop what was cached before the re-open. This is done after the listeners
         // are added so that a change arriving in between is not missed (Bug #77204)
         clearCache();
      }
   }

   private static boolean isStorageOpen(KeyValueStorage<?> storage) {
      return storage != null && !storage.isClosed();
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public User getUser(IdentityID userIdentity) {
      return PermissionRequestScope.memo(this, "getUser", userIdentity, () -> {
         init();
         return userStorage.get(userIdentity.convertToKey());
      });
   }

   @Override
   public String getCredentialStamp(IdentityID userIdentity) {
      User user = getUser(userIdentity);

      // a storage whose initial load failed is empty rather than known to be empty
      if(user == null && !userStorage.isLoaded()) {
         throw new IllegalStateException(
            "The user storage is not loaded, cannot look up user " + userIdentity.convertToKey());
      }

      return user == null ? null : digestCredential(
         user.getPasswordAlgorithm(), user.getPasswordSalt(), user.getPassword());
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public IdentityID[] getUsers() {
      init();
      return userStorage.stream()
         .map(KeyValuePair::getKey)
         .map(IdentityID::getIdentityIDFromKey)
         .sorted()
         .toArray(IdentityID[]::new);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public Organization getOrganization(String id) {
      return PermissionRequestScope.memo(this, "getOrganization", id, () -> {
         init();
         return organizationStorage.get(id);
      });
   }

   @Override
   public void setOrganization(String oid, Organization org) {
      init();
      lock.lock();
      boolean removingOld = false;

      try {
         String oldOrgName = getOrganization(oid) != null ? getOrganization(oid).getName() : null;

         // write the new record first so a failed write can't delete the existing organization
         organizationStorage.put(org.getId(), (FSOrganization) org).get(10L, TimeUnit.SECONDS);

         if(!oid.equals(org.getId())) {
            removingOld = true;
            organizationStorage.remove(oid).get(10L, TimeUnit.SECONDS);
         }

         if(!oid.equals(org.getId()) || !org.getName().equals(oldOrgName)) {
            processAuthenticationChange(new IdentityID(oldOrgName, oid), org.getIdentityID(),
                                        oid, org.getId(), Identity.ORGANIZATION, false);
         }
      }
      catch(Exception e) {
         // if removingOld, the new record was saved but the old one may still exist
         throw storageWriteFailure(removingOld ?
            renameFailureMessage("organization", oid, org.getId()) :
            "Failed to update organization " + oid, e);
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public String[] getOrganizationIDs() {
      init();
      return organizationStorage.stream()
         .map(KeyValuePair::getKey)
         .toArray(String[]::new);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public String[] getOrganizationNames() {
      init();
      return organizationStorage.stream()
         .map(KeyValuePair::getKey)
         .map(oid -> getOrganization(oid).name)
         .toArray(String[]::new);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public IdentityID[] getUsers(IdentityID groupIdentity) {
      init();
      return userStorage.stream()
         .map(KeyValuePair::getValue)
         .filter(u -> isGroupMember(u, groupIdentity))
         .map(User::getIdentityID)
         .toArray(IdentityID[]::new);
   }

   private boolean isGroupMember(User user, IdentityID group) {
      return group == null && user.getGroups().length == 0 ||
         group != null && user.getOrganizationID().equals(group.orgID) &&
            Arrays.asList(user.getGroups()).contains(group.name);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public IdentityID[] getIndividualUsers() {
      init();
      return userStorage.stream()
         .map(KeyValuePair::getValue)
         .filter(u -> u.getGroups().length == 0)
         .map(User::getIdentityID)
         .toArray(IdentityID[]::new);
   }

   @Override
   public String[] getIndividualEmailAddresses() {
      init();
      return userStorage.stream()
         .map(KeyValuePair::getValue)
         .filter(u -> u.getGroups().length == 0)
         .flatMap(u -> Arrays.stream(u.getEmails()).limit(1L))
         .toArray(String[]::new);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public Group getGroup(IdentityID groupIdentity) {
      return PermissionRequestScope.memo(this, "getGroup", groupIdentity, () -> {
         init();
         return groupStorage.get(groupIdentity.convertToKey());
      });
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public IdentityID[] getGroups() {
      init();
      return groupStorage.stream()
         .map(KeyValuePair::getKey)
         .map(IdentityID::getIdentityIDFromKey)
         .toArray(IdentityID[]::new);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public IdentityID[] getRoles() {
      init();
      return roleStorage.stream()
         .map(KeyValuePair::getKey)
         .map(IdentityID::getIdentityIDFromKey)
         .toArray(IdentityID[]::new);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public Role getRole(IdentityID roleIdentity) {
      return PermissionRequestScope.memo(this, "getRole", roleIdentity, () -> {
         init();
         return roleStorage.get(roleIdentity.convertToKey());
      });
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public IdentityID[] getRoles(IdentityID roleIdentity) {
      init();
      return userRoleCache.get(roleIdentity);
   }

   private IdentityID[] doGetRoles(IdentityID userIdentity) {
      Set<IdentityID> userRoles = new HashSet<>();
      User userObject = getUser(userIdentity);

      if(userObject != null) {
         Deque<IdentityID> queue = new ArrayDeque<>(Arrays.asList(userObject.getRoles()));
         Arrays.stream(getUserGroups(userIdentity))
            .map(name -> getGroup(new IdentityID(name, userIdentity.orgID)))
            .filter(Objects::nonNull)
            .flatMap(g -> Arrays.stream(g.getRoles()))
            .forEach(queue::addLast);

         while(!queue.isEmpty()) {
            IdentityID role = queue.removeFirst();

            if(!userRoles.contains(role)) {
               userRoles.add(role);

               Role roleObj = getRole(role);

               if(roleObj != null) {
                  for(IdentityID parent : roleObj.getRoles()) {
                     if(!userRoles.contains(parent)) {
                        queue.addLast(parent);
                     }
                  }
               }
            }
         }
      }

      return userRoles.toArray(new IdentityID[0]);
   }

   @Override
   public String[] getUserGroups(IdentityID userId) {
      init();
      return userGroupCache.get(userId);
   }

   private String[] doGetUserGroups(IdentityID userIdentity) {
      User userObject = getUser(userIdentity);
      final String[] userGroups;

      if(userObject != null) {
         userGroups = Arrays.stream(getAllGroups(Arrays.stream(userObject.getGroups())
                                    .map(g -> new IdentityID(g, userObject.getOrganizationID())).toArray(IdentityID[]::new)))
                                    .map(id -> id.name).toArray(String[]::new);
      }
      else {
         userGroups = new String[0];
      }

      return userGroups;
   }

   @Override
   public String getOrgIdFromName(String name) {
      for(String oid : getOrganizationIDs()) {
         if(getOrganization(oid).getName().equals(name)) {
            return oid;
         }
      }
      return null;
   }

   @Override
   public String getOrgNameFromID(String id) {
      return getOrganization(id) == null ? null : getOrganization(id).name;
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public boolean authenticate(IdentityID userIdentity, Object credential) {
      init();

      if(credential == null) {
         LOG.error("Ticket is null; cannot authenticate.");
         return false;
      }

      if(!(credential instanceof DefaultTicket)) {
         credential = DefaultTicket.parse(credential.toString());
      }

      IdentityID userid = ((DefaultTicket) credential).getName();
      String passwd = ((DefaultTicket) credential).getPassword();

      if(userid == null || userid.name.isEmpty() || passwd == null || passwd.isEmpty()) {
         return false;
      }

      User uobj = getUser(userIdentity);

      if(null == uobj || !uobj.isActive()) {
         return false;
      }

      String savedPasswd = uobj.getPassword();

      if(savedPasswd == null) {
         return false;
      }
      else {
         String algorithm = uobj.getPasswordAlgorithm();

         if(algorithm == null) {
            algorithm = "MD5";
         }

         boolean authenticated = Tool.checkHashedPassword(
            savedPasswd, passwd, algorithm, uobj.getPasswordSalt(), uobj.isAppendPasswordSalt());

         if(authenticated) {
            // on every successful password check, so that a login principal built from getRoles()
            // and getUserGroups() is loaded from storage instead of an entry that a change on
            // another node may not have invalidated yet (Bug #76973)
            userGroupCache.invalidate(userIdentity);
            userRoleCache.invalidate(userIdentity);
         }

         return authenticated;
      }
   }

   @Override
   public boolean isSystemAdministratorRole(IdentityID roleIdentity) {
      Role role = getRole(roleIdentity);
      return role != null && ((FSRole) role).isSysAdmin();
   }

   @Override
   public boolean isOrgAdministratorRole(IdentityID roleIdentity) {
      Role role = getRole(roleIdentity);
      return role != null && ((FSRole) role).isOrgAdmin();
   }

   /**
    * {@inheritDoc}
    * <p>
    * The storages are cached and shared by {@code KeyValueStorageManager}, which closes them, so
    * only this provider's own listeners are removed here, and the references are kept: a reader
    * that still holds this replaced provider finds them open, where cleared references would
    * fail it or make {@code init()} register the listeners of this dead provider again. A chain
    * reload tears the old providers down after the new ones are live, and closing a shared
    * storage would empty the streams of the new provider (Bug #79355).
    */
   @Override
   public void tearDown() {
      if(userStorage != null || groupStorage != null || roleStorage != null ||
         organizationStorage != null)
      {
         synchronized(this) {
            if(userStorage != null) {
               try {
                  userStorage.removeListener(userCacheListener);
               }
               catch(Exception e) {
                  LOG.warn("Failed to remove user cache listener", e);
               }
            }

            if(groupStorage != null) {
               try {
                  groupStorage.removeListener(groupCacheListener);
               }
               catch(Exception e) {
                  LOG.warn("Failed to remove group cache listener", e);
               }
            }

            if(roleStorage != null) {
               try {
                  roleStorage.removeListener(roleCacheListener);
               }
               catch(Exception e) {
                  LOG.warn("Failed to remove role cache listener", e);
               }
            }
         }
      }

      clearCache();
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void clearCache() {
      userGroupCache.invalidateAll();
      userRoleCache.invalidateAll();
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void changePassword(IdentityID userIdentity, String password) {
      Objects.requireNonNull(password, "The password is required");
      init();
      FSUser fsUser = userStorage.get(userIdentity.convertToKey());

      if(fsUser == null) {
         throw new IllegalArgumentException("User \"" + userIdentity + "\" does not exist");
      }

      SUtil.setPassword(fsUser, password);

      try {
         userStorage.put(userIdentity.convertToKey(), fsUser).get(10L, TimeUnit.SECONDS);
         userGroupCache.invalidate(userIdentity);
         userRoleCache.invalidateAll();
      }
      catch(Exception e) {
         throw storageWriteFailure(
            "Failed to change the password of user " + userIdentity.getLabel(), e);
      }
   }

   private int getNamedUserCount() {
      LicenseManager manager = LicenseManager.getInstance();
      return manager.getNamedUserCount() + manager.getNamedUserViewerSessionCount();
   }
   /**
    * {@inheritDoc}
    */
   @Override
   public void addOrganization(Organization organization) {
      init();

      try {
         organizationStorage.put(organization.getId(), (FSOrganization) organization)
            .get(10L, TimeUnit.SECONDS);
      }
      catch(Exception e) {
         throw storageWriteFailure("Failed to add organization " + organization.getId(), e);
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void addUser(User user) {
      init();

      int namedUserCount = getNamedUserCount();
      int userCount = (int) userStorage.stream().count();
      FSUser fsUser = (FSUser) user;

      if(namedUserCount > 0 && !userStorage.contains(user.getName()) &&
         userCount >= namedUserCount)
      {
         Catalog catalog = Catalog.getCatalog(ThreadContext.getContextPrincipal());
         throw new MessageException(
            catalog.getString("em.namedUsers.exceeded", userCount, namedUserCount));
      }

      IdentityID userIdentity = user.getIdentityID();

      try {
         userStorage.put(userIdentity.convertToKey(), fsUser).get(10L, TimeUnit.SECONDS);
         userGroupCache.invalidate(userIdentity);
         userRoleCache.invalidateAll();
      }
      catch(Exception e) {
         throw storageWriteFailure("Failed to add user " + userIdentity.getLabel(), e);
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void setUser(IdentityID oldIdentity, User user) {
      init();
      IdentityID newUserIdentity = user.getIdentityID();
      boolean removingOld = false;
      lock.lock();

      try {
         // write the new record first so a failed write can't delete the existing user
         userStorage.put(newUserIdentity.convertToKey(), (FSUser) user).get(10L, TimeUnit.SECONDS);
         userRoleCache.invalidateAll();

         if(!oldIdentity.equals(newUserIdentity)) {
            removingOld = true;
            userStorage.remove(oldIdentity.convertToKey()).get(10L, TimeUnit.SECONDS);
            processAuthenticationChange(oldIdentity, newUserIdentity, null, null, Identity.USER, false);
         }

         userGroupCache.invalidate(newUserIdentity);
         userRoleCache.invalidateAll();
      }
      catch(Exception e) {
         // if removingOld, the new record was saved but the old one may still exist
         throw storageWriteFailure(removingOld ?
            renameFailureMessage("user", oldIdentity.getLabel(), newUserIdentity.getLabel()) :
            "Failed to update user " + oldIdentity.getLabel(), e);
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void removeUser(IdentityID userIdentity) {
      init();
      lock.lock();

      try {
         // a failed remove skips the reference cleanup, the user may still exist
         userStorage.remove(userIdentity.convertToKey()).get(10L, TimeUnit.SECONDS);
         userGroupCache.invalidate(userIdentity);
         userRoleCache.invalidateAll();
         processAuthenticationChange(userIdentity, null, null, null, Identity.USER, true);
      }
      catch(Exception e) {
         throw storageWriteFailure(removeFailureMessage("user", userIdentity.getLabel()), e);
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void addGroup(Group group) {
      init();

      IdentityID groupIdentity = group.getIdentityID();

      try {
         groupStorage.put(groupIdentity.convertToKey(), (FSGroup) group).get(10L, TimeUnit.SECONDS);
      }
      catch(Exception e) {
         throw storageWriteFailure("Failed to add group " + groupIdentity.getLabel(), e);
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void setGroup(IdentityID oldIdentity, Group group) {
      init();
      IdentityID newIdentity = group.getIdentityID();
      boolean removingOld = false;
      lock.lock();

      try {
         // write the new record first so a failed write can't delete the existing group
         groupStorage.put(newIdentity.convertToKey(), (FSGroup) group).get(10L, TimeUnit.SECONDS);
         userGroupCache.invalidateAll();
         userRoleCache.invalidateAll();

         if(!oldIdentity.equals(newIdentity)) {
            removingOld = true;
            groupStorage.remove(oldIdentity.convertToKey()).get(10L, TimeUnit.SECONDS);
            processAuthenticationChange(oldIdentity, newIdentity, null, null, Identity.GROUP, false);
         }
      }
      catch(Exception e) {
         // if removingOld, the new record was saved but the old one may still exist
         throw storageWriteFailure(removingOld ?
            renameFailureMessage("group", oldIdentity.getLabel(), newIdentity.getLabel()) :
            "Failed to update group " + oldIdentity.getLabel(), e);
      }
      finally {
         lock.unlock();
      }
   }

   @Override
   public void removeGroup(IdentityID groupIdentity) {
      removeGroup(groupIdentity, true);
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void removeGroup(IdentityID groupIdentity, boolean removed) {
      init();
      lock.lock();

      try {
         // a failed remove skips the reference cleanup, the group may still exist
         groupStorage.remove(groupIdentity.convertToKey()).get(10L, TimeUnit.SECONDS);
         userGroupCache.invalidateAll();
         processAuthenticationChange(groupIdentity, null, null, null, Identity.GROUP, removed);
      }
      catch(Exception e) {
         throw storageWriteFailure(removeFailureMessage("group", groupIdentity.getLabel()), e);
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void addRole(Role role) {
      init();

      IdentityID roleIdentity = role.getIdentityID();

      try {
         roleStorage.put(roleIdentity.convertToKey(), (FSRole) role).get(10L, TimeUnit.SECONDS);
         userRoleCache.invalidateAll();
      }
      catch(Exception e) {
         throw storageWriteFailure("Failed to add role " + roleIdentity.getLabel(), e);
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void setRole(IdentityID oldIdentity, Role role) {
      init();
      IdentityID newIdentity = role.getIdentityID();
      boolean removingOld = false;
      lock.lock();

      try {
         // write the new record first so a failed write can't delete the existing role
         roleStorage.put(newIdentity.convertToKey(), (FSRole) role).get(10L, TimeUnit.SECONDS);
         userRoleCache.invalidateAll();

         if(!oldIdentity.equals(newIdentity)) {
            removingOld = true;
            roleStorage.remove(oldIdentity.convertToKey()).get(10L, TimeUnit.SECONDS);
            processAuthenticationChange(oldIdentity, newIdentity, null, null, Identity.ROLE, false);
         }
      }
      catch(Exception e) {
         // if removingOld, the new record was saved but the old one may still exist
         throw storageWriteFailure(removingOld ?
            renameFailureMessage("role", oldIdentity.getLabel(), newIdentity.getLabel()) :
            "Failed to update role " + oldIdentity.getLabel(), e);
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * {@inheritDoc}
    */
   @Override
   public void removeRole(IdentityID roleIdentity) {
      init();
      lock.lock();

      try {
         // a failed remove skips the reference cleanup, the role may still exist
         roleStorage.remove(roleIdentity.convertToKey()).get(10L, TimeUnit.SECONDS);
         userRoleCache.invalidateAll();
         processAuthenticationChange(roleIdentity, null, null, null, Identity.ROLE, true);
      }
      catch(Exception e) {
         throw storageWriteFailure(removeFailureMessage("role", roleIdentity.getLabel()), e);
      }
      finally {
         lock.unlock();
      }
   }

   public void removeOrganization(String id) {
      init();
      lock.lock();

      try {
         Organization org = getOrganization(id);

         if(org == null) {
            LOG.warn("Organization {} not found for removal, skipping", id);
            return;
         }

         // the members are removed first, while the organization record still exists. If any of
         // them can't be removed the organization is kept: deleting it would orphan the members
         // (they keep their passwords and would be inherited by a new organization with the same
         // id), and keeping it lets the removal be retried
         List<String> failedMembers = removeOrganizationMembers(id);

         if(!failedMembers.isEmpty()) {
            throw storageWriteFailure(
               "Failed to remove organization " + id + ": the members " +
               String.join(", ", failedMembers) + " could not be removed. The organization " +
               "was kept so that the removal can be retried.", null);
         }

         try {
            organizationStorage.remove(id).get(10L, TimeUnit.SECONDS);
         }
         catch(Exception e) {
            // the members were removed, only the (now empty) organization may be left
            throw storageWriteFailure(removeFailureMessage("organization", id), e);
         }

         processAuthenticationChange(new IdentityID(org.getName(), id), null, id, null, Identity.ORGANIZATION, true);
      }
      finally {
         lock.unlock();
      }
   }

   /**
    * Removes the users, groups and roles of an organization. Each member is removed separately, so
    * that one failure doesn't stop the removal of the others.
    *
    * @return the members that could not be removed, empty if all were removed.
    */
   private List<String> removeOrganizationMembers(String orgID) {
      List<IdentityID> users = getOrganizationMemberIds(userStorage, orgID);
      List<IdentityID> groups = getOrganizationMemberIds(groupStorage, orgID);
      List<IdentityID> roles = getOrganizationMemberIds(roleStorage, orgID);
      List<String> failed = new ArrayList<>();

      for(IdentityID user : users) {
         try {
            removeUser(user);
         }
         catch(RuntimeException e) {
            // already logged by removeUser
            failed.add("user " + user.getLabel());
         }
      }

      for(IdentityID group : groups) {
         try {
            removeGroup(group);
         }
         catch(RuntimeException e) {
            // already logged by removeGroup
            failed.add("group " + group.getLabel());
         }
      }

      for(IdentityID role : roles) {
         try {
            removeRole(role);
         }
         catch(RuntimeException e) {
            // already logged by removeRole
            failed.add("role " + role.getLabel());
         }
      }

      return failed;
   }

   private static List<IdentityID> getOrganizationMemberIds(KeyValueStorage<?> storage,
                                                            String orgID)
   {
      return storage.stream()
         .map(KeyValuePair::getKey)
         .map(IdentityID::getIdentityIDFromKey)
         .filter(id -> Tool.equals(id.orgID, orgID))
         .toList();
   }

   private void processAuthenticationChange(IdentityID oldID, IdentityID newID, String oldOrgID,
                                            String newOrgID, int type,boolean removed)
   {
      try {
         XPrincipal principal = (XPrincipal) ThreadContext.getPrincipal();
         // may be null when not running on a request thread, e.g. tests, scheduler, import
         IdentityID principalIdentity =
            principal == null ? null : IdentityID.getIdentityIDFromKey(principal.getName());

         if(oldID.equals(newID) && !removed && Tool.equals(oldOrgID, newOrgID)) {
            return;
         }

         if(type == Identity.USER) {

            if(removed) {
               removeOrganizationMember(oldID);
            }
         }
         else if(type == Identity.GROUP) {

            if(removed) {
               removeOrganizationMember(oldID);
            }

            List<FSUser> userList = userStorage.stream()
               .map(KeyValuePair::getValue)
               .filter(u -> Tool.equals(u.organizationID, oldID.orgID))
               .toList();

            for(FSUser user : userList) {
               String[] groups = user.getGroups();

               if(removed || (newID != null && Arrays.asList(groups).contains(newID.name))) {
                  user.setGroups(Tool.remove(groups, oldID.name));
                  userStorage.put(user.getIdentityID().convertToKey(), user)
                     .get(10L, TimeUnit.SECONDS);
                  userGroupCache.invalidate(user.getIdentityID());
                  userRoleCache.invalidateAll();
               }
               else {
                  int index = Arrays.asList(groups).indexOf(oldID.name);

                  if(index >= 0 && newID != null) {
                     groups[index] = newID.name;
                     userStorage.put(user.getIdentityID().convertToKey(), user)
                        .get(10L, TimeUnit.SECONDS);
                     userGroupCache.invalidate(user.getIdentityID());
                     userRoleCache.invalidateAll();
                  }
               }
            }

            List<FSGroup> groupList = groupStorage.stream()
               .map(KeyValuePair::getValue)
               .filter(id -> Tool.equals(id.getOrganizationID(), oldID.orgID))
               .toList();

            for(FSGroup group : groupList) {
               String[] groups = group.getGroups();
               IdentityID groupIdentity = group.getIdentityID();

               if(newID != null && Arrays.asList(groups).contains(newID.name) || removed) {
                  group.setGroups(Tool.remove(groups, oldID.name));
                  groupStorage.put(groupIdentity.convertToKey(), group).get(10L, TimeUnit.SECONDS);
               }
               else {
                  int index = Arrays.asList(groups).indexOf(oldID.name);

                  if(index >= 0 && newID != null) {
                     groups[index] = newID.name;
                     groupStorage.put(groupIdentity.convertToKey(), group).get(10L, TimeUnit.SECONDS);
                  }
               }
            }
         }
         else if(type == Identity.ROLE) {

            if(removed) {
               removeOrganizationMember(oldID);
            }

            List<FSRole> roleList = roleStorage.stream()
               .map(KeyValuePair::getValue)
               .filter(id -> id.getOrganizationID() == null || Tool.equals(id.getOrganizationID(), oldID.orgID))
               .toList();

            for(FSRole role : roleList) {
               IdentityID[] roles = role.getRoles();
               IdentityID roleIdentity = role.getIdentityID();

               if(Arrays.asList(roles).contains(newID) || removed) {
                  role.setRoles(Tool.remove(roles, oldID));
                  roleStorage.put(roleIdentity.convertToKey(), role).get(10L, TimeUnit.SECONDS);
                  userRoleCache.invalidateAll();
               }
               else {
                  int index = Arrays.asList(roles).indexOf(oldID);

                  if(index >= 0) {
                     roles[index] = newID;
                     roleStorage.put(roleIdentity.convertToKey(), role).get(10L, TimeUnit.SECONDS);
                     userRoleCache.invalidateAll();
                  }
               }
            }

            List<FSGroup> groupList = groupStorage.stream()
               .map(KeyValuePair::getValue)
               .filter(id -> Tool.equals(id.getOrganizationID(), oldID.orgID))
               .toList();

            for(FSGroup group : groupList) {
               IdentityID[] roles = group.getRoles();
               IdentityID groupIdentity = group.getIdentityID();

               if(Arrays.asList(roles).contains(newID) || removed) {
                  group.setRoles(Tool.remove(roles, oldID));
                  groupStorage.put(groupIdentity.convertToKey(), group).get(10L, TimeUnit.SECONDS);
               }
               else {
                  int index = Arrays.asList(roles).indexOf(oldID);

                  if(index >= 0) {
                     roles[index] = newID;
                     groupStorage.put(groupIdentity.convertToKey(), group)
                        .get(10L, TimeUnit.SECONDS);
                  }
               }
            }

            List<FSUser> userList = userStorage.stream()
               .map(KeyValuePair::getValue)
               .filter(id -> Tool.equals(id.getOrganizationID(), oldID.orgID))
               .toList();

            for(FSUser user : userList) {
               IdentityID[] roles = user.getRoles();
               IdentityID userIdentity = user.getIdentityID();

               if(Arrays.asList(roles).contains(newID) || removed) {
                  user.setRoles(Tool.remove(roles, oldID));
                  userStorage.put(userIdentity.convertToKey(), user).get(10L, TimeUnit.SECONDS);
                  userGroupCache.invalidate(userIdentity);
                  userRoleCache.invalidateAll();

                  if(principalIdentity != null && Tool.equals(userIdentity, principalIdentity)) {
                     principal.setRoles(Tool.remove(principal.getRoles(), oldID));
                  }
               }
               else {
                  int index = Arrays.asList(roles).indexOf(oldID);

                  if(index >= 0) {
                     roles[index] = newID;
                     userStorage.put(user.getIdentityID().convertToKey(), user)
                        .get(10L, TimeUnit.SECONDS);
                     userGroupCache.invalidate(user.getIdentityID());
                     userRoleCache.invalidateAll();
                  }
               }
            }

            List<FSOrganization> orgList = organizationStorage.stream()
               .map(KeyValuePair::getValue)
               .toList();

            for(FSOrganization organization : orgList) {
               organizationStorage.put(organization.getId(), organization)
                  .get(10L, TimeUnit.SECONDS);
            }
         }
         // the members of a removed organization are removed by removeOrganization() before this
         // is called, so that a failed member removal can be reported and keep the organization
         else if(type == Identity.ORGANIZATION && !removed) {
            List<FSUser> userList = userStorage.stream()
               .map(KeyValuePair::getKey)
               .map(IdentityID::getIdentityIDFromKey)
               .filter(id -> id.orgID.equals(oldID.orgID))
               .map(id -> (FSUser) getUser(id))
               .toList();

            List<FSGroup> groupList = groupStorage.stream()
               .map(KeyValuePair::getKey)
               .map(IdentityID::getIdentityIDFromKey)
               .filter(id -> id.orgID.equals(oldID.orgID))
               .map(id -> (FSGroup) getGroup(id))
               .toList();

            List<FSRole> roleList = roleStorage.stream()
               .map(KeyValuePair::getKey)
               .map(IdentityID::getIdentityIDFromKey)
               .filter(id -> id.orgID != null && id.orgID.equals(oldID.orgID))
               .map(id -> (FSRole) getRole(id))
               .toList();

            for(FSUser user : userList) {
               user.setOrganization(newID.orgID);

               try {
                  setUser(user.getIdentityID(),user);
               }
               catch(RuntimeException e) {
                  // already logged by setUser, keep updating the other members
               }
            }

            for(FSGroup group : groupList) {
               group.setOrganization(newID.orgID);

               try {
                  setGroup(group.getIdentityID(),group);
               }
               catch(RuntimeException e) {
                  // already logged by setGroup, keep updating the other members
               }
            }

            for(FSRole role : roleList) {
               role.setOrganization(newID.orgID);

               try {
                  setRole(role.getIdentityID(), role);
               }
               catch(RuntimeException e) {
                  // already logged by setRole, keep updating the other members
               }
            }
         }
      }
      catch(Exception e) {
         LOG.error("Failed to update security graph", e);
      }

      fireAuthenticationChanged(oldID, newID, oldOrgID, newOrgID, type, removed);
   }

   private void removeOrganizationMember(IdentityID oldIdentity) {
      if(oldIdentity.orgID == null) {
         // Global (org-less) identity, e.g. the built-in Administrator/Organization
         // Administrator roles -- no organization membership to update.
         return;
      }

      Organization org = getOrganization(oldIdentity.orgID);

      if(org == null) {
         return;
      }

      // an organization created without a member list has null members
      String[] orgMembers = org.getMembers();
      List<String> members =
         orgMembers == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(orgMembers));
      members.remove(oldIdentity.name);
      org.setMembers(members.toArray(new String[0]));

      try {
         setOrganization(oldIdentity.orgID, org);
      }
      catch(RuntimeException e) {
         // already logged by setOrganization. Don't let it skip the rest of the reference cleanup
         // in processAuthenticationChange, or users would keep references to a deleted group/role
      }
   }

   /**
    * Logs a failed identity storage write and returns an unchecked exception to report it to the
    * caller, because the setters in EditableAuthenticationProvider declare no checked exceptions.
    */
   private static RuntimeException storageWriteFailure(String message, Exception cause) {
      if(cause instanceof InterruptedException) {
         Thread.currentThread().interrupt();
      }

      LOG.error(message, cause);
      return new MessageException(message, cause);
   }

   /**
    * The new record of a rename was saved but the old one could not be removed. The new record is
    * not rolled back: a failed or timed out remove may still have completed, so removing the new
    * record could delete the only copy of the identity.
    */
   private static String renameFailureMessage(String type, String oldName, String newName) {
      return "The " + type + " " + newName + " was saved, but the old " + type + " " + oldName +
         " could not be removed. The old " + type + " still exists and must be deleted.";
   }

   /**
    * The remove of an identity failed. A failed or timed out remove may still have completed, so
    * the identity may or may not exist. Its references are not cleaned up either way, because
    * doing that for an identity that still exists would strip its memberships and permissions.
    */
   private static String removeFailureMessage(String type, String name) {
      return "Failed to remove the " + type + " " + name + ". The " + type +
         " may still exist, delete it again to complete the removal.";
   }

   private KeyValueStorage<FSUser> userStorage;
   private KeyValueStorage<FSGroup> groupStorage;
   private KeyValueStorage<FSRole> roleStorage;
   private KeyValueStorage<FSOrganization> organizationStorage;
   // expire after write, not after access, so that an entry which missed an invalidation (e.g. a
   // load racing a change on another node) is not kept alive by a busy session (Bug #76973)
   private final LoadingCache<IdentityID, String[]> userGroupCache = Caffeine.newBuilder()
      .expireAfterWrite(5L, TimeUnit.MINUTES)
      .maximumSize(500L)
      .build(this::doGetUserGroups);
   private final LoadingCache<IdentityID, IdentityID[]> userRoleCache = Caffeine.newBuilder()
      .expireAfterWrite(5L, TimeUnit.MINUTES)
      .maximumSize(500L)
      .build(this::doGetRoles);
   private final KeyValueStorage.Listener<FSUser> userCacheListener = new CacheListener<>();
   private final KeyValueStorage.Listener<FSGroup> groupCacheListener = new CacheListener<>();
   private final KeyValueStorage.Listener<FSRole> roleCacheListener = new CacheListener<>();
   private final Lock lock = new ReentrantLock();

   private static final Logger LOG = LoggerFactory.getLogger(FileAuthenticationProvider.class);

   /**
    * Invalidates the user role and group caches when a user, group or role is changed on any
    * cluster node. The events may be delivered out of order, so the caches are only invalidated
    * and never updated from the event values.
    */
   private final class CacheListener<T> implements KeyValueStorage.Listener<T> {
      @Override
      public void entryAdded(KeyValueStorage.Event<T> event) {
         clearCache();
      }

      @Override
      public void entryUpdated(KeyValueStorage.Event<T> event) {
         clearCache();
      }

      @Override
      public void entryRemoved(KeyValueStorage.Event<T> event) {
         clearCache();
      }
   }

   private static final class LoadUsersTask extends LoadKeyValueTask<FSUser> {
      public LoadUsersTask(String id) {
         super(id);
      }

      @Override
      protected Class<FSUser> initialize(Map<String, FSUser> map) {
         String defaultOrg = Organization.getDefaultOrganizationID();
         FSUser user = new FSUser(new IdentityID("admin", defaultOrg));
         HashedPassword hash = Tool.hash(AdminCredentialUtil.getRequiredAdminPassword(), "bcrypt");
         user.setPassword(hash.getHash());
         user.setPasswordAlgorithm(hash.getAlgorithm());
         user.setRoles(new IdentityID[] { new IdentityID("Administrator", null),
                                       new IdentityID("Everyone", defaultOrg)});
         map.put(user.getIdentityID().convertToKey(), user);

         return FSUser.class;
      }

      @Override
      protected void validate(Map<String, FSUser> map) {
         // the named-user count may load the license under the license strategy's lock, and the
         // license load reads SreeEnv. While main creates PropertiesEngine it holds the singleton
         // lock, and then takes the license lock when it creates SecurityEngine, so this check
         // would deadlock with it. Main loads the license before SecurityEngine is created, and
         // the check only logs a warning, so skip it until then (Bug #76975)
         if(!ConfigurationContext.getContext().isSingletonAvailable(SecurityEngine.class)) {
            return;
         }

         LicenseManager manager = getServiceBean(LicenseManager.class);
         int namedUserCount =
            manager.getNamedUserCount() + manager.getNamedUserViewerSessionCount();

         if(namedUserCount > 0 && map.size() > namedUserCount) {
            LOG.warn(
               "The number of defined users exceeds the number of licensed users. You " +
               "must remove users to ensure the users that you want are allowed access. " +
               "There are {} defined users and only {} licensed users",
               map.size(), namedUserCount);
         }
      }
   }

   private static final class LoadRolesTask extends LoadKeyValueTask<FSRole> {
      public LoadRolesTask(String id) {
         super(id);
      }

      @Override
      protected Class<FSRole> initialize(Map<String, FSRole> map) {
         // set Default Organization's Roles
         Map<String, FSRole> defaultOrgRoles = AuthenticationProvider.getDefaultRoles(Organization.getDefaultOrganizationID());
         for(FSRole role : defaultOrgRoles.values()) {
            map.put(role.getIdentityID().convertToKey(),role);
         }

         // set Self Organization's Roles
         Map<String, FSRole> selfOrgRoles = AuthenticationProvider.getDefaultRoles(Organization.getSelfOrganizationID());
         for(FSRole role : selfOrgRoles.values()) {
            map.put(role.getIdentityID().convertToKey(),role);
         }

         //set Global Roles
         FSRole role = new FSRole(new IdentityID("Administrator", null), new IdentityID[0], "");
         role.setDefaultRole(false);
         role.setSysAdmin(true);
         map.put(role.getIdentityID().convertToKey(), role);

         role = new FSRole(new IdentityID("Organization Administrator", null), new IdentityID[0], "");
         role.setDefaultRole(false);
         role.setSysAdmin(false);
         role.setOrgAdmin(true);
         map.put(role.getIdentityID().convertToKey(), role);
         return FSRole.class;
      }
   }

   private static final class LoadOrganizationsTask extends LoadKeyValueTask<FSOrganization> {
      public LoadOrganizationsTask(String id) {
         super(id);
      }

      @Override
      protected Class<FSOrganization> initialize(Map<String, FSOrganization> map) {
         FSOrganization organization = new FSOrganization(Organization.getDefaultOrganizationID());
         organization.setName(Organization.getDefaultOrganizationName());
         organization.setMembers(getDefaultMembers(Organization.getDefaultOrganizationID()));
         map.put(organization.getId(), organization);

         FSOrganization selfOrganization = new FSOrganization(Organization.getSelfOrganizationID());
         selfOrganization.setName(Organization.getSelfOrganizationName());
         selfOrganization.setMembers(getDefaultMembers(Organization.getSelfOrganizationID()));
         map.put(selfOrganization.getId(), selfOrganization);

         return FSOrganization.class;
      }
   }

   private static String[] getDefaultMembers(String orgID) {
      List<String> members = AuthenticationProvider.getDefaultRoles(orgID).keySet().stream()
         .map(IdentityID::getIdentityIDFromKey)
         .map(id -> id.name)
         .collect(Collectors.toCollection(ArrayList::new));

      if(orgID.equals(Organization.getDefaultOrganizationID())) {
         members.add("admin");
      }

      return members.toArray(new String[0]);
   }
}
