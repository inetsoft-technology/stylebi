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

package inetsoft.sree.security;

/*
 * FileAuthenticationProvider state transition table
 *
 * [Op: add→get/User]       empty + addUser(u)                              → getUser(id) == u
 * [Op: set/User]           getUser(id)==u + setUser(id, u2)                → getUser(newId)==u2, getUser(oldId)==null
 * [Op: remove/User]        getUser(id)==u + removeUser(id)                 → getUser(id) == null
 * [Op: add→get/Group]      empty + addGroup(g)                             → getGroup(id) == g
 * [Op: set/Group]          getGroup(id)==g + setGroup(id, g2)              → getGroup(newId)==g2, getGroup(oldId)==null
 * [Op: remove/Group]       getGroup(id)==g + removeGroup(id)               → getGroup(id) == null
 * [Op: add→get/Role]       empty + addRole(r)                              → getRole(id) == r
 * [Op: set/Role]           getRole(id)==r + setRole(id, r2)                → getRole(newId)==r2, getRole(oldId)==null
 * [Op: remove/Role]        getRole(id)==r + removeRole(id)                 → getRole(id) == null
 * [Op: add→get/Org]        empty + addOrganization(o)                      → getOrganization(id) == o
 * [Op: set/Org]            getOrganization(id)==o + setOrganization(id, o2)→ getOrganization(newId)==o2, old removed
 * [Op: remove/Org]         getOrganization(id)==o + removeOrganization(id) → getOrganization(id) == null
 * [Op: remove/Org-missing] removeOrganization(nonExistentId)               → no exception, silent skip
 * [Key: org-lookup]        getOrgIdFromName / getOrgNameFromID             → reverse lookup returns correct value
 * [Bulk: group-members]    users in group + setGroup(rename)               → getUsers(newGroupId) returns same members
 * [Bulk: org-members]      users/groups/roles in org + setOrganization(rename orgId) → all members migrated to new orgId
 * [Lifecycle: close]       open storages + tearDown()                      → user/group/role storage nulled
 * [Event: getUserGroups]   user in group                                   → getUserGroups returns group name
 * [Event: getRoles]        user + group + role chain (roleA→roleC, group→roleB) → getRoles returns all accumulated roles
 * [Event: rename/Group]    setGroup(oldId, newGroup) + getUsers            → users' group refs rewritten to new name
 * [Auth: valid]            active user + correct password                  → authenticate returns true
 * [Auth: inactive]         inactive user + correct password                → false
 * [Auth: wrong-password]   active user + wrong password                   → false
 * [Auth: no-password]      user with null stored password                 → false
 * [Auth: null-ticket]      null credential                                → false
 * [Auth: empty-username]   ticket with empty username                     → false
 * [Auth: non-ticket]       non-DefaultTicket string credential            → false
 * [Auth: unknown-user]     user not found                                 → false
 * [Role: sysAdmin=true]    FSRole.sysAdmin=true                           → isSystemAdministratorRole returns true
 * [Role: orgAdmin=true]    FSRole.orgAdmin=true                           → isOrgAdministratorRole returns true
 * [Role: nonExistent]      getRole returns null                           → both admin checks return false
 * [Individual: email]      no-group user with multiple emails             → getIndividualEmailAddresses returns first email only
 * [ChangePassword: valid]  existing user + new password                   → password re-hashed and stored
 * [ChangePassword: missing]non-existent user                              → IllegalArgumentException
 * [ChangePassword: null]   null password                                  → NullPointerException
 * [removeGroup(id,false)]  group with no members + removeGroup(id, false) → group removed, no exception
 * [Lifecycle: close×2]     tearDown() already called + tearDown() again   → no exception, idempotent
 *
 * Intent vs implementation suspects
 *
 * Issue #74696
 * [Suspect 1] tearDown() → intent: close all 4 storages
 *             actual: organizationStorage omitted from close block → never closed or nulled
 * [Suspect 2] removeGroup(id, false) with member users → intent: safe unlink
 *             actual: processAuthenticationChange:740 sets groups[index] = newID.name but newID is null → NPE
 *             (user-loop at line 740 lacks the null guard that the group-loop has at line 765)
 * [Suspect 3] removeUser/removeGroup/removeRole → intent: clean up organization member list
 *             actual: entity is removed from storage before processAuthenticationChange is called,
 *             so getUser/getGroup/getRole(oldID) always returns null → removeOrganizationMember is dead code;
 *             org membership cleanup is silently skipped
 *             (secondary: removeOrganizationMember:932 NPE if org absent; line 933 removes orgID not identity name)
 */

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.storage.KeyValueStorage;
import inetsoft.test.*;
import inetsoft.util.PasswordEncryption;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mindrot.BCrypt;
import org.mockito.*;
import org.slf4j.LoggerFactory;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class FileAuthenticationProviderTest {
   @BeforeEach
   void createProvider() throws Exception {
      provider = new FileAuthenticationProvider();

      AuthenticationChain authcChain = new AuthenticationChain();
      authcChain.setProviders(List.of(provider));
      authcChain.saveConfiguration();

      FileAuthorizationProvider authz = new FileAuthorizationProvider();
      authz.setProviderName("Primary");
      AuthorizationChain authzChain = new AuthorizationChain();
      authzChain.setProviders(List.of(authz));
      authzChain.saveConfiguration();

      SreeEnv.setProperty("security.enabled", "true");
      SreeEnv.setProperty("security.users.multiTenant", "true");
      SreeEnv.save();

      SecurityEngine.getSecurity().init();
   }

   @AfterEach
   void destroyProvider() {
      if(provider != null) {
         provider.tearDown();
         provider = null;
      }

      SreeEnv.remove("security.enabled");
      SreeEnv.remove("security.users.multiTenant");
   }

   @Test
   void testAddGetUser() {
      IdentityID userIdentity = new IdentityID("testUser", "testOrg");
      FSUser expectedUser = new FSUser(userIdentity);
      expectedUser.setPassword("hashedPassword");
      expectedUser.setPasswordAlgorithm("bcrypt");
      provider.addUser(expectedUser);

      User actualUser = provider.getUser(userIdentity);

      assertNotNull(actualUser, "User should not be null");
      assertEquals(expectedUser, actualUser, "Returned user should match the expected user");
      assertTrue(Arrays.asList(provider.getUsers()).contains(userIdentity));
   }

   @Test
   void testUpdateUser() {
      IdentityID userIdentity = new IdentityID("testUser", "testOrg");
      FSUser expectedUser = new FSUser(userIdentity);
      expectedUser.setPassword("hashedPassword");
      expectedUser.setPasswordAlgorithm("bcrypt");
      provider.addUser(expectedUser);

      // Update user password
      FSUser updatedUser = new FSUser(userIdentity);
      updatedUser.setPassword("newHashedPassword");
      updatedUser.setPasswordAlgorithm("bcrypt");
      assertDoesNotThrow(() -> provider.setUser(userIdentity, updatedUser));

      User actualUser = provider.getUser(userIdentity);
      assertNotNull(actualUser, "User should not be null");
      assertEquals(updatedUser, actualUser, "Returned user should match the updated user");

      // Update user identity (username and org)
      IdentityID newIdentity = new IdentityID("newTestUser", "newTestOrg");
      FSUser updatedUser2 = new FSUser(newIdentity);
      updatedUser2.setPassword("newHashedPassword2");
      updatedUser2.setPasswordAlgorithm("bcrypt");
      assertDoesNotThrow(() -> provider.setUser(userIdentity, updatedUser2));

      User actualUser2 = provider.getUser(newIdentity);
      assertNotNull(actualUser2, "User should not be null");
      assertEquals(updatedUser2, actualUser2, "Returned user should match the updated user");

      // Old user should no longer exist
      User oldUser = provider.getUser(userIdentity);
      assertNull(oldUser, "Old user should be null");

      // Remove user
      assertDoesNotThrow(() -> provider.removeUser(newIdentity));
      User removedUser = provider.getUser(newIdentity);
      assertNull(removedUser, "Removed user should be null");
   }

   @Test
   void testAddGetOrganization() {
      Organization organization = new FSOrganization("org1");
      organization.setName("Test Organization");

      assertDoesNotThrow(() -> provider.addOrganization(organization));

      Organization retrievedOrg = provider.getOrganization("org1");
      assertNotNull(retrievedOrg, "Organization should not be null");
      assertEquals("Test Organization", retrievedOrg.getName());
      assertTrue(Arrays.asList(provider.getOrganizationNames()).contains("Test Organization"));
      assertTrue(Arrays.asList(provider.getOrganizationIDs()).contains("org1"));

      //test getOrgIdFromName and getOrgNameFromID
      assertEquals("org1", provider.getOrgIdFromName("Test Organization"));
      assertEquals("Test Organization", provider.getOrgNameFromID("org1"));
      assertNull(provider.getOrgIdFromName("NonExisting"));
      assertNull(provider.getOrgNameFromID("NonExisting"));

      //add invalid organization
      assertThrows(NullPointerException.class, () -> provider.addOrganization(null));
   }

   @Test
   void testUpdateOrganization() {
      String orgId = "org1";
      Organization organization = new FSOrganization(orgId);
      organization.setName("Test Organization");
      assertDoesNotThrow(() -> provider.addOrganization(organization));

      //update organization name
      FSOrganization updatedOrg = new FSOrganization(orgId);
      updatedOrg.setName("Updated Organization");
      assertDoesNotThrow(() -> provider.setOrganization(orgId, updatedOrg));
      Organization retrievedOrg = provider.getOrganization(orgId);
      assertNotNull(retrievedOrg, "Organization should not be null");
      assertEquals("Updated Organization", retrievedOrg.getName());
      assertFalse(Arrays.asList(provider.getOrganizationNames()).contains("Test Organization"));

      //update organization id and name, old organization should be removed
      FSOrganization updatedOrg2 = new FSOrganization("org2");
      updatedOrg2.setName("Updated Organization 2");
      assertDoesNotThrow(() -> provider.setOrganization(orgId, updatedOrg2));
      Organization retrievedOrg2 = provider.getOrganization("org2");
      assertNotNull(retrievedOrg2, "Organization should not be null");
      assertEquals("Updated Organization 2", retrievedOrg2.getName());
      assertFalse(Arrays.asList(provider.getOrganizationNames()).contains("Updated Organization"));
      assertFalse(Arrays.asList(provider.getOrganizationIDs()).contains(orgId));

      //remove organization
      assertDoesNotThrow(() -> provider.removeOrganization("org2"));
      assertNull(provider.getOrganization("org2"));
   }

   @Test
   void testUpdateOrganizationMembers() {
      String orgId = "org1";
      Organization organization = new FSOrganization(orgId);
      organization.setName("Test Organization");
      assertDoesNotThrow(() -> provider.addOrganization(organization));

      //add user/group/role to the organization
      IdentityID user1Id = new IdentityID("testUser", orgId);
      FSUser user1 = new FSUser(user1Id);
      IdentityID user2Id = new IdentityID("testUser2", orgId);
      FSUser user2 = new FSUser(user2Id);
      IdentityID groupId = new IdentityID("testGroup", orgId);
      FSGroup group = new FSGroup(groupId);
      IdentityID roleId = new IdentityID("testRole", orgId);
      FSRole role = new FSRole(roleId);
      user2.setGroups(new String[]{ "testGroup" }); // add user2 to group
      user2.setRoles(new IdentityID[] {roleId}); // add user2 to role

      provider.addUser(user1);
      provider.addUser(user2);
      provider.addGroup(group);
      provider.addRole(role);

      assertNotNull(provider.getUser(user1Id));
      assertNotNull(provider.getUser(user2Id));
      assertNotNull(provider.getGroup(groupId));
      assertNotNull(provider.getRole(roleId));

      //update organization id and name
      String newOrgId = "org2";
      FSOrganization updatedOrg = new FSOrganization(newOrgId);
      updatedOrg.setName("Updated Organization 2");
      assertDoesNotThrow(() -> provider.setOrganization(orgId, updatedOrg));

      //check organization of user/group/role is updated
      IdentityID newUserId = new IdentityID("testUser", newOrgId);
      IdentityID newUser2Id = new IdentityID("testUser2", newOrgId);
      IdentityID newGroupId = new IdentityID("testGroup", newOrgId);
      IdentityID newRoleId = new IdentityID("testRole", newOrgId);
      assertNotNull(provider.getUser(newUserId));
      assertNotNull(provider.getUser(newUser2Id));
      assertNotNull(provider.getGroup(newGroupId));
      assertNotNull(provider.getRole(newRoleId));
   }

   @Test
   void testAddGetGroup() {
      IdentityID groupId = new IdentityID("testGroup", "testOrg");
      FSGroup expectedGroup = new FSGroup(groupId);
      provider.addGroup(expectedGroup);

      Group actualGroup = provider.getGroup(groupId);

      assertNotNull(actualGroup, "Group should not be null");
      assertEquals(expectedGroup, actualGroup, "Returned group should match the expected group");
      assertTrue(Arrays.asList(provider.getGroups()).contains(groupId),
                 "Groups should contain the expected groupId");
   }

   @Test
   void testUpdateGroup() {
      IdentityID groupId = new IdentityID("testGroup", "testOrg");
      FSGroup expectedGroup = new FSGroup(groupId);
      provider.addGroup(expectedGroup);

      // Update group identity (name and org)
      IdentityID newIdentity = new IdentityID("newTestGroup", "newTestOrg");
      FSGroup updatedGroup = new FSGroup(newIdentity);
      assertDoesNotThrow(() -> provider.setGroup(groupId, updatedGroup));

      Group actualGroup2 = provider.getGroup(newIdentity);
      assertNotNull(actualGroup2, "Group should not be null");
      assertEquals(updatedGroup, actualGroup2, "Returned group should match the updated group");

      // Old group should no longer exist
      Group oldGroup = provider.getGroup(groupId);
      assertNull(oldGroup, "Old group should be null");

      // Remove group
      assertDoesNotThrow(() -> provider.removeGroup(newIdentity));
      Group removedGroup = provider.getGroup(newIdentity);
      assertNull(removedGroup, "Removed group should be null");
   }

   @Test
   void testGetGroupUsers() {
      IdentityID groupId = new IdentityID("group1", "org1");
      FSGroup group = new FSGroup(groupId);

      IdentityID groupId2 = new IdentityID("group1", "org2");// same name but different org
      FSGroup group2 = new FSGroup(groupId2);

      IdentityID user1Identity = new IdentityID("user1", "org1");
      FSUser user1 = new FSUser(user1Identity);
      IdentityID user2Identity = new IdentityID("user2", "org1");
      FSUser user2 = new FSUser(user2Identity);
      IdentityID user3Identity = new IdentityID("user3", "org1");
      FSUser user3 = new FSUser(user3Identity);
      IdentityID user4Identity = new IdentityID("user4", "org2");//different org
      FSUser user4 = new FSUser(user4Identity);

      user1.setGroups(new String[]{ "group1" });
      user2.setGroups(new String[]{ "group1" });
      user4.setGroups(new String[]{ "group1" });

      provider.addGroup(group);
      provider.addGroup(group2);
      provider.addUser(user1);
      provider.addUser(user2);
      provider.addUser(user3);
      provider.addUser(user4);

      assertEquals(2, provider.getUsers(groupId).length);
      assertTrue(Arrays.asList(provider.getUsers(groupId)).contains(user1Identity));
      assertTrue(Arrays.asList(provider.getUsers(groupId)).contains(user2Identity));
      assertFalse(Arrays.asList(provider.getUsers(groupId)).contains(user3Identity));
      assertFalse(Arrays.asList(provider.getUsers(groupId)).contains(user4Identity));
      assertEquals(1, provider.getUsers(groupId2).length);
      assertTrue(Arrays.asList(provider.getUsers(groupId2)).contains(user4Identity));
      //non-existing group
      assertEquals(0, provider.getUsers(new IdentityID("nonExistingGroup", "org1")).length);

      //update group name
      IdentityID newGroupId = new IdentityID("newGroup1", "org1");
      FSGroup updatedGroup = new FSGroup(newGroupId);
      assertDoesNotThrow(() -> provider.setGroup(groupId, updatedGroup));
      assertEquals(0, provider.getUsers(groupId).length);
      assertEquals(2, provider.getUsers(newGroupId).length);
      assertTrue(Arrays.asList(provider.getUsers(newGroupId)).contains(user1Identity));
      assertTrue(Arrays.asList(provider.getUsers(newGroupId)).contains(user2Identity));
   }

   @Test
   void testAddGetRole() {
      IdentityID roleId = new IdentityID("testRole", "testOrg");
      FSRole expectedRole = new FSRole(roleId);
      provider.addRole(expectedRole);

      Role actualRole = provider.getRole(roleId);

      assertNotNull(actualRole, "Role should not be null");
      assertEquals(expectedRole, actualRole, "Returned role should match the expected role");
      assertTrue(Arrays.asList(provider.getRoles()).contains(roleId),
                 "Roles should contain the expected roleId");

      assertFalse(provider.isOrgAdministratorRole(roleId));
      assertFalse(provider.isSystemAdministratorRole(roleId));

      // sysAdmin role returns true for isSystemAdministratorRole only
      IdentityID sysAdminRoleId = new IdentityID("sysAdminTestRole", "testOrg");
      FSRole sysAdminRole = new FSRole(sysAdminRoleId);
      sysAdminRole.setSysAdmin(true);
      provider.addRole(sysAdminRole);
      assertTrue(provider.isSystemAdministratorRole(sysAdminRoleId));
      assertFalse(provider.isOrgAdministratorRole(sysAdminRoleId));

      // orgAdmin role returns true for isOrgAdministratorRole only
      IdentityID orgAdminRoleId = new IdentityID("orgAdminTestRole", "testOrg");
      FSRole orgAdminRole = new FSRole(orgAdminRoleId);
      orgAdminRole.setOrgAdmin(true);
      provider.addRole(orgAdminRole);
      assertTrue(provider.isOrgAdministratorRole(orgAdminRoleId));
      assertFalse(provider.isSystemAdministratorRole(orgAdminRoleId));

      // non-existent role returns false for both
      assertFalse(provider.isSystemAdministratorRole(new IdentityID("nonExistentRole", "testOrg")));
      assertFalse(provider.isOrgAdministratorRole(new IdentityID("nonExistentRole", "testOrg")));
   }

   @Test
   void testUpdateRole() {
      IdentityID roleId = new IdentityID("testRole", "testOrg");
      FSRole expectedRole = new FSRole(roleId);
      provider.addRole(expectedRole);

      // Update role identity (name and org)
      IdentityID newIdentity = new IdentityID("newTestRole", "newTestOrg");
      FSRole updatedRole = new FSRole(newIdentity);
      assertDoesNotThrow(() -> provider.setRole(roleId, updatedRole));

      Role actualRole2 = provider.getRole(newIdentity);
      assertNotNull(actualRole2, "Role should not be null");
      assertEquals(updatedRole, actualRole2, "Returned role should match the updated role");

      // Old role should no longer exist
      Role oldRole = provider.getRole(roleId);
      assertNull(oldRole, "Old role should be null");

      // Remove role
      assertDoesNotThrow(() -> provider.removeRole(newIdentity));
      Role removedRole = provider.getRole(newIdentity);
      assertNull(removedRole, "Removed role should be null");
   }

   @Test
   void testChangePassword() {
      IdentityID userIdentity = new IdentityID("testUser", "testOrg");
      FSUser user = new FSUser(userIdentity);
      user.setPassword("oldPassword");
      user.setPasswordAlgorithm("bcrypt");
      provider.addUser(user);

      assertDoesNotThrow(() -> provider.changePassword(userIdentity, "newPassword"));

      User updatedUser = provider.getUser(userIdentity);
      assertNotNull(updatedUser, "User should not be null");
      assertEquals("bcrypt", updatedUser.getPasswordAlgorithm());
      assertTrue(BCrypt.checkpw("newPassword", updatedUser.getPassword()),
                 "Password should be updated");

      // Change password for non-existing user
      IdentityID nonExistentUser = new IdentityID("nonExistentUser", "testOrg");
      IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                                                        () -> provider.changePassword(nonExistentUser, "newPassword"));

      assertEquals("User \"IdentityID{name='nonExistentUser', orgID='testOrg'}\" does not exist", exception.getMessage());

      // null password throws NullPointerException before any user lookup
      assertThrows(NullPointerException.class, () -> provider.changePassword(userIdentity, null));
   }

   @Test
   void testGetIndividualUsersAndEmail() {
      IdentityID user1Identity = new IdentityID("user1", "org1");
      FSUser user1 = new FSUser(user1Identity);
      user1.setEmails(new String[]{ "user1@example.com" });
      user1.setGroups(new String[0]); // No groups

      IdentityID user2Identity = new IdentityID("user2", "org1");
      FSUser user2 = new FSUser(user2Identity);
      user2.setEmails(new String[]{ "user2@example.com", "user2_alt@example.com" });
      user2.setGroups(new String[0]); // No groups

      IdentityID user3Identity = new IdentityID("user3", "org1");
      FSUser user3 = new FSUser(user3Identity);
      user3.setEmails(new String[]{ "user3@example.com" });
      user3.setGroups(new String[]{ "group1" }); // Belongs to a group

      IdentityID user4Identity = new IdentityID("user4", "org1");
      FSUser user4 = new FSUser(user4Identity); //no email and no group

      provider.addUser(user1);
      provider.addUser(user2);
      provider.addUser(user3);
      provider.addUser(user4);

      String[] emailAddresses = provider.getIndividualEmailAddresses();
      IdentityID[] userIds = provider.getIndividualUsers();

      assertNotNull(emailAddresses, "Email addresses should not be null");
      assertTrue(Arrays.asList(emailAddresses).contains("user1@example.com"));
      assertTrue(Arrays.asList(emailAddresses).contains("user2@example.com"));
      assertFalse(Arrays.asList(emailAddresses).contains("user2_alt@example.com"),
                  "Only the first email per user should be included");
      assertFalse(Arrays.asList(emailAddresses).contains("user3@example.com"));
      assertFalse(Arrays.asList(emailAddresses).contains("user4@example.com"));

      assertNotNull(userIds, "User IDs should not be null");
      assertTrue(Arrays.asList(userIds).contains(user1Identity));
      assertTrue(Arrays.asList(userIds).contains(user2Identity));
      assertFalse(Arrays.asList(userIds).contains(user3Identity));
      assertTrue(Arrays.asList(userIds).contains(user4Identity));
   }

   @Test
   void testAuthenticate() {
      //active user with password
      IdentityID userIdentity = new IdentityID("testUser", "testOrg");
      FSUser user = new FSUser(userIdentity);
      String plainPassword = "testPassword";
      String hashedPassword = PasswordEncryption.newInstance().hash(
         plainPassword, "bcrypt", null, false).getHash();
      user.setPassword(hashedPassword);
      user.setPasswordAlgorithm("bcrypt");
      user.setActive(true);

      //inactive user with password
      IdentityID inactiveUserIdentity = new IdentityID("inactiveUser", "testOrg");
      FSUser inactiveUser = new FSUser(inactiveUserIdentity);
      inactiveUser.setPassword(hashedPassword);
      inactiveUser.setPasswordAlgorithm("bcrypt");
      inactiveUser.setActive(false);

      //user has no password
      IdentityID noPassUserId = new IdentityID("noPassUser", "testOrg");
      FSUser noPassUser = new FSUser(noPassUserId);
      noPassUser.setPassword(null);

      provider.addUser(user);
      provider.addUser(inactiveUser);
      provider.addUser(noPassUser);

      DefaultTicket ticket = new DefaultTicket(userIdentity, plainPassword);
      DefaultTicket inactiveTicket = new DefaultTicket(inactiveUserIdentity, plainPassword);
      DefaultTicket invalidTicket = new DefaultTicket(userIdentity, "invalidPassword");

      //null ticket
      assertFalse(provider.authenticate(userIdentity, null));
      //ticket with empty username
      assertFalse(provider.authenticate(userIdentity, new DefaultTicket(new IdentityID("", "testOrg"), plainPassword)));
      //non-DefaultTicket credential is parsed via DefaultTicket.parse(); unparseable string yields false
      assertFalse(provider.authenticate(userIdentity, "not_a_ticket"));
      //invalid user identity
      assertFalse(provider.authenticate(new IdentityID("notExist", "testOrg"), ticket));
      //no password user
      assertFalse(provider.authenticate(noPassUserId, ticket));
      //inactive user
      assertFalse(provider.authenticate(inactiveUserIdentity, inactiveTicket));
      //invalid password
      assertFalse(provider.authenticate(userIdentity, invalidTicket));
      //correct password
      assertTrue(provider.authenticate(userIdentity, ticket));
   }

   @Test
   void testGetRoles() {
      String orgId = "testOrg";

      // roleA inherits roleC; group has roleB; user has roleA directly and belongs to group
      IdentityID roleAId = new IdentityID("roleA", orgId);
      IdentityID roleBId = new IdentityID("roleB", orgId);
      IdentityID roleCId = new IdentityID("roleC", orgId);
      FSRole roleA = new FSRole(roleAId);
      FSRole roleB = new FSRole(roleBId);
      FSRole roleC = new FSRole(roleCId);
      roleA.setRoles(new IdentityID[]{ roleCId });
      provider.addRole(roleA);
      provider.addRole(roleB);
      provider.addRole(roleC);

      IdentityID groupId = new IdentityID("group1", orgId);
      FSGroup group = new FSGroup(groupId);
      group.setRoles(new IdentityID[]{ roleBId });
      provider.addGroup(group);

      IdentityID userId = new IdentityID("user1", orgId);
      FSUser user = new FSUser(userId);
      user.setRoles(new IdentityID[]{ roleAId });
      user.setGroups(new String[]{ "group1" });
      provider.addUser(user);

      List<IdentityID> roles = Arrays.asList(provider.getRoles(userId));
      assertTrue(roles.contains(roleAId), "Direct role should be included");
      assertTrue(roles.contains(roleBId), "Role via group membership should be included");
      assertTrue(roles.contains(roleCId), "Role inherited via parent chain should be included");

      // user with no roles returns empty array
      IdentityID noRoleUserId = new IdentityID("noRoleUser", orgId);
      provider.addUser(new FSUser(noRoleUserId));
      assertEquals(0, provider.getRoles(noRoleUserId).length);
   }

   @Test
   void testGetUserGroups() {
      String orgId = "testOrg";

      IdentityID groupId = new IdentityID("groupA", orgId);
      provider.addGroup(new FSGroup(groupId));

      IdentityID userId = new IdentityID("user1", orgId);
      FSUser user = new FSUser(userId);
      user.setGroups(new String[]{ "groupA" });
      provider.addUser(user);

      assertTrue(Arrays.asList(provider.getUserGroups(userId)).contains("groupA"));

      // user with no groups returns empty array
      IdentityID noGroupUserId = new IdentityID("noGroupUser", orgId);
      provider.addUser(new FSUser(noGroupUserId));
      assertEquals(0, provider.getUserGroups(noGroupUserId).length);
   }

   @Test
   void testRemoveGroupWithRemovedFalse_noMembers() {
      // removeGroup(id, false) on a group with no members removes the group without exception
      IdentityID groupId = new IdentityID("emptyGroup", "testOrg");
      provider.addGroup(new FSGroup(groupId));
      assertDoesNotThrow(() -> provider.removeGroup(groupId, false));
      assertNull(provider.getGroup(groupId));
   }

   // Issue #74696
   @Test
   @Disabled("Bug: removeGroup(id, false) throws NullPointerException when users are members — " +
             "processAuthenticationChange attempts groups[index] = newID.name but newID is null")
   void testRemoveGroupWithRemovedFalse_memberUserCausesNPE() {
      String orgId = "testOrg";
      IdentityID groupId = new IdentityID("group1", orgId);
      provider.addGroup(new FSGroup(groupId));

      FSUser user = new FSUser(new IdentityID("user1", orgId));
      user.setGroups(new String[]{ "group1" });
      provider.addUser(user);

      assertDoesNotThrow(() -> provider.removeGroup(groupId, false));
   }

   @Test
   void testRemoveNonExistentOrganization() {
      // Removing a non-existent organization logs a warning and returns without throwing
      assertDoesNotThrow(() -> provider.removeOrganization("nonExistentOrgId"));
   }

   @Test
   void testTearDown() throws Exception {
      // FileAuthenticationProvider initializes storage lazily via public entry points.
      provider.getUsers();

      // Capture references before tearDown so the storages can be checked afterwards.
      KeyValueStorage<?> userStore  = captureStorage("userStorage");
      KeyValueStorage<?> groupStore = captureStorage("groupStorage");
      KeyValueStorage<?> roleStore  = captureStorage("roleStorage");

      provider.tearDown();

      // The storages are cached and shared by KeyValueStorageManager, which closes them. A chain
      // reload tears the old provider down while the new one is live on the same storages, so
      // tearDown() must leave them open and only remove its own listeners (Bug #79355).
      assertFalse(userStore.isClosed(),  "userStorage is shared and must stay open after tearDown");
      assertFalse(groupStore.isClosed(), "groupStorage is shared and must stay open after tearDown");
      assertFalse(roleStore.isClosed(),  "roleStorage is shared and must stay open after tearDown");
      assertSame(userStore, captureStorage("userStorage"));
      assertSame(groupStore, captureStorage("groupStorage"));
      assertSame(roleStore, captureStorage("roleStorage"));
   }

   @Test
   void testTearDown_isIdempotent() {
      // [Lifecycle: close×2] second tearDown call must not throw
      provider.tearDown();
      assertDoesNotThrow(() -> provider.tearDown());
   }

   // Issue #74696
   @Test
   @Disabled("Suspect 3: removeUser/removeGroup/removeRole silently skip org membership cleanup — " +
             "entity is deleted from storage before processAuthenticationChange is called, so " +
             "getUser/getGroup/getRole(oldID) returns null; removeOrganizationMember is never reached; " +
             "Fix: call processAuthenticationChange before removing entity from storage, or pass the " +
             "membership value directly rather than re-fetching it")
   void testRemoveUser_orgMembershipNotCleaned() {
      String orgId = "testOrg";
      FSOrganization org = new FSOrganization(orgId);
      org.setName("Test Org");
      org.setMembers(new String[]{ "testUser" });
      provider.addOrganization(org);

      IdentityID userId = new IdentityID("testUser", orgId);
      provider.addUser(new FSUser(userId));
      provider.removeUser(userId);

      Organization updatedOrg = provider.getOrganization(orgId);
      assertFalse(Arrays.asList(updatedOrg.getMembers()).contains("testUser"),
                  "Organization members should not contain removed user");
   }

   // Bug #77070: a failed write during an update must not delete the existing record
   // Bug #77354: and must be reported to the caller instead of being swallowed
   @Test
   void setUser_putFails_existingUserNotDeleted() throws Exception {
      IdentityID id = new IdentityID("keepUser", "testOrg");
      provider.addUser(new FSUser(id));

      withFailingPut("userStorage", () -> assertThrows(
         RuntimeException.class, () -> provider.setUser(id, new FSUser(id))));

      assertNotNull(provider.getUser(id), "user must survive a failed update write");
   }

   @Test
   void setGroup_putFails_existingGroupNotDeleted() throws Exception {
      IdentityID id = new IdentityID("keepGroup", "testOrg");
      provider.addGroup(new FSGroup(id));

      withFailingPut("groupStorage", () -> assertThrows(
         RuntimeException.class, () -> provider.setGroup(id, new FSGroup(id))));

      assertNotNull(provider.getGroup(id), "group must survive a failed update write");
   }

   @Test
   void setRole_putFails_existingRoleNotDeleted() throws Exception {
      IdentityID id = new IdentityID("keepRole", "testOrg");
      provider.addRole(new FSRole(id));

      withFailingPut("roleStorage", () -> assertThrows(
         RuntimeException.class, () -> provider.setRole(id, new FSRole(id))));

      assertNotNull(provider.getRole(id), "role must survive a failed update write");
   }

   @Test
   void setOrganization_putFails_existingOrganizationNotDeleted() throws Exception {
      FSOrganization org = new FSOrganization("keepOrg");
      org.setName("Keep Org");
      provider.addOrganization(org);

      withFailingPut("organizationStorage", () -> assertThrows(
         RuntimeException.class, () -> provider.setOrganization("keepOrg", org)));

      assertNotNull(provider.getOrganization("keepOrg"),
                    "organization must survive a failed update write");
   }

   @Test
   void setUser_sameIdentity_updatesInPlace() {
      IdentityID id = new IdentityID("sameUser", "testOrg");
      provider.addUser(new FSUser(id));

      FSUser updated = new FSUser(id);
      updated.setAlias("updated");
      provider.setUser(id, updated);

      assertEquals("updated", provider.getUser(id).getAlias());
   }

   @Test
   void setUser_rename_removesOldKey() {
      IdentityID oldId = new IdentityID("oldName", "testOrg");
      IdentityID newId = new IdentityID("newName", "testOrg");
      provider.addUser(new FSUser(oldId));

      provider.setUser(oldId, new FSUser(newId));

      assertNotNull(provider.getUser(newId), "renamed user must exist under the new key");
      assertNull(provider.getUser(oldId), "old key must be removed after a rename");
   }

   /**
    * Runs the action with the named storage replaced by one whose put() always fails and whose
    * other operations delegate to the real storage.
    */
   @SuppressWarnings({ "unchecked", "rawtypes" })
   private void withFailingPut(String fieldName, Runnable action) throws Exception {
      KeyValueStorage real = captureStorage(fieldName);
      KeyValueStorage failing =
         Mockito.mock(KeyValueStorage.class, AdditionalAnswers.delegatesTo(real));
      Mockito.doReturn(CompletableFuture.failedFuture(new IOException("simulated write failure")))
         .when(failing).put(ArgumentMatchers.anyString(), ArgumentMatchers.any());
      Field f = FileAuthenticationProvider.class.getDeclaredField(fieldName);
      f.setAccessible(true);
      f.set(provider, failing);

      try {
         action.run();
      }
      finally {
         f.set(provider, real);
      }
   }

   // Bug #77164: removing or renaming a role must not drop a group that happens to share its name
   @Test
   void testRemoveRole_keepsSameNamedGroup() {
      setUpRoleGroupNameClash(new IdentityID[0]);

      provider.removeRole(CLASH_ROLE);

      assertUserKeepsClashGroup();
   }

   // Bug #77164
   @Test
   void testRemoveRole_userHoldsRole_removesRoleKeepsSameNamedGroup() {
      setUpRoleGroupNameClash(new IdentityID[]{ CLASH_ROLE });

      provider.removeRole(CLASH_ROLE);

      assertFalse(Arrays.asList(provider.getUser(CLASH_USER).getRoles()).contains(CLASH_ROLE),
                  "Removed role should be dropped from the user");
      assertUserKeepsClashGroup();
   }

   // Bug #77164: role rename in the order IdentityService.syncIdentity performs it
   @Test
   void testRenameRole_syncIdentityOrder_keepsSameNamedGroup() {
      setUpRoleGroupNameClash(new IdentityID[0]);
      IdentityID renamed = new IdentityID("sales2", CLASH_ORG);

      provider.setRole(renamed, new FSRole(renamed));
      provider.removeRole(CLASH_ROLE);

      assertUserKeepsClashGroup();
   }

   // Bug #77164
   @Test
   void testSetRole_userAlreadyHoldsNewId_keepsSameNamedGroup() {
      IdentityID renamed = new IdentityID("sales2", CLASH_ORG);
      setUpRoleGroupNameClash(new IdentityID[]{ CLASH_ROLE, renamed });

      provider.setRole(CLASH_ROLE, new FSRole(renamed));

      assertUserKeepsClashGroup();
   }

   // Bug #77164 guard: the reverse direction must keep a same-named role
   @Test
   void testRemoveGroup_keepsSameNamedRole() {
      setUpRoleGroupNameClash(new IdentityID[]{ CLASH_ROLE });

      provider.removeGroup(CLASH_GROUP);

      assertFalse(Arrays.asList(provider.getUser(CLASH_USER).getGroups()).contains("sales"),
                  "Removed group should be dropped from the user");
      assertTrue(Arrays.asList(provider.getUser(CLASH_USER).getRoles()).contains(CLASH_ROLE),
                 "Same-named role should be kept after removeGroup");
   }

   // Bug #77164 guard
   @Test
   void testRenameGroup_keepsSameNamedRole() {
      setUpRoleGroupNameClash(new IdentityID[]{ CLASH_ROLE });

      provider.setGroup(CLASH_GROUP, new FSGroup(new IdentityID("sales2", CLASH_ORG)));

      assertTrue(Arrays.asList(provider.getUser(CLASH_USER).getGroups()).contains("sales2"),
                 "User's group reference should follow the rename");
      assertTrue(Arrays.asList(provider.getUser(CLASH_USER).getRoles()).contains(CLASH_ROLE),
                 "Same-named role should be kept after group rename");
   }

   // Org CLASH_ORG with role "sales" and group "sales"; the group grants role "groupPerm", and
   // CLASH_USER is a member of the group with the given direct roles.
   private void setUpRoleGroupNameClash(IdentityID[] userRoles) {
      FSOrganization org = new FSOrganization(CLASH_ORG);
      org.setName(CLASH_ORG);
      org.setMembers(new String[]{ "u1", "sales" });
      provider.addOrganization(org);

      provider.addRole(new FSRole(CLASH_ROLE));
      provider.addRole(new FSRole(CLASH_GROUP_ROLE));

      FSGroup group = new FSGroup(CLASH_GROUP);
      group.setRoles(new IdentityID[]{ CLASH_GROUP_ROLE });
      provider.addGroup(group);

      FSUser user = new FSUser(CLASH_USER);
      user.setGroups(new String[]{ "sales" });
      user.setRoles(userRoles);
      provider.addUser(user);
   }

   private void assertUserKeepsClashGroup() {
      assertTrue(Arrays.asList(provider.getUser(CLASH_USER).getGroups()).contains("sales"),
                 "Same-named group membership should be kept");
      assertTrue(Arrays.asList(provider.getRoles(CLASH_USER)).contains(CLASH_GROUP_ROLE),
                 "Role inherited through the same-named group should be kept");
   }

   // [Scope] inside a PermissionRequestScope the leaf getUser/getOrganization read storage once,
   // outside it every call reads storage as before
   @Test
   @SuppressWarnings("unchecked")
   void testGetUserAndOrganizationReadStorageOncePerScope() throws Exception {
      IdentityID userIdentity = new IdentityID("scopeUser", "scopeOrg");
      provider.addUser(new FSUser(userIdentity));
      FSOrganization org = new FSOrganization("scopeOrg");
      org.setName("Scope Org");
      provider.addOrganization(org);

      Field uf = FileAuthenticationProvider.class.getDeclaredField("userStorage");
      uf.setAccessible(true);
      Field of = FileAuthenticationProvider.class.getDeclaredField("organizationStorage");
      of.setAccessible(true);
      KeyValueStorage<FSUser> users = Mockito.spy((KeyValueStorage<FSUser>) uf.get(provider));
      KeyValueStorage<FSOrganization> orgs =
         Mockito.spy((KeyValueStorage<FSOrganization>) of.get(provider));
      uf.set(provider, users);
      of.set(provider, orgs);

      try(PermissionRequestScope.Handle scope = PermissionRequestScope.open()) {
         for(int i = 0; i < 50; i++) {
            assertNotNull(provider.getUser(userIdentity));
            assertNotNull(provider.getOrganization("scopeOrg"));
            assertNull(provider.getUser(new IdentityID("nobody", "scopeOrg")));
         }
      }

      Mockito.verify(users, Mockito.times(1)).get(userIdentity.convertToKey());
      Mockito.verify(users, Mockito.times(1))
         .get(new IdentityID("nobody", "scopeOrg").convertToKey());
      Mockito.verify(orgs, Mockito.times(1)).get("scopeOrg");

      Mockito.clearInvocations(users, orgs);

      for(int i = 0; i < 5; i++) {
         provider.getUser(userIdentity);
         provider.getOrganization("scopeOrg");
      }

      Mockito.verify(users, Mockito.times(5)).get(userIdentity.convertToKey());
      Mockito.verify(orgs, Mockito.times(5)).get("scopeOrg");
   }

   private static final String CLASH_ORG = "orgB";
   private static final IdentityID CLASH_USER = new IdentityID("u1", CLASH_ORG);
   private static final IdentityID CLASH_ROLE = new IdentityID("sales", CLASH_ORG);
   private static final IdentityID CLASH_GROUP = new IdentityID("sales", CLASH_ORG);
   private static final IdentityID CLASH_GROUP_ROLE = new IdentityID("groupPerm", CLASH_ORG);

   @SuppressWarnings("unchecked")
   private KeyValueStorage<?> captureStorage(String fieldName) throws Exception {
      Field f = FileAuthenticationProvider.class.getDeclaredField(fieldName);
      f.setAccessible(true);
      return (KeyValueStorage<?>) f.get(provider);
   }

   @Test
   void testRemoveOrganizationWithNullMembersLogsNoError() {
      String orgId = "orgNullMembers";
      FSOrganization organization = new FSOrganization(orgId);
      organization.setName("Null Members Org");
      organization.setMembers(null);
      provider.addOrganization(organization);

      FSUser user = new FSUser(new IdentityID("u1", orgId));
      user.setPassword("hashedPassword");
      user.setPasswordAlgorithm("bcrypt");
      provider.addUser(user);

      ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger)
         LoggerFactory.getLogger(FileAuthenticationProvider.class);
      ListAppender<ILoggingEvent> appender = new ListAppender<>();
      appender.start();
      logger.addAppender(appender);

      try {
         provider.removeOrganization(orgId);
      }
      finally {
         logger.detachAppender(appender);
      }

      assertTrue(appender.list.stream().noneMatch(e -> e.getLevel() == Level.ERROR),
                 "Removing an organization must not log errors: " + appender.list);
      assertNull(provider.getOrganization(orgId));
      assertNull(provider.getUser(new IdentityID("u1", orgId)));
   }

   @Test
   void credentialStampChangesOnlyWithThePassword() {
      IdentityID id = new IdentityID("stamp_user", "host-org");
      FSUser user = new FSUser(id);
      SUtil.setPassword(user, "Password1!");
      provider.addUser(user);
      String stamp = provider.getCredentialStamp(id);

      assertNotNull(stamp);
      assertFalse(stamp.contains(user.getPassword()));

      FSUser edited = (FSUser) provider.getUser(id).clone();
      edited.setAlias("renamed");
      provider.setUser(id, edited);
      assertEquals(stamp, provider.getCredentialStamp(id));

      FSUser changed = (FSUser) provider.getUser(id).clone();
      SUtil.setPassword(changed, "Password2!");
      provider.setUser(id, changed);
      assertNotEquals(stamp, provider.getCredentialStamp(id));

      assertNull(provider.getCredentialStamp(new IdentityID("nobody", "host-org")));
   }
   @Test
   void credentialStampOfAnUnloadedStorageThrows() throws Exception {
      IdentityID id = new IdentityID("stamp_user", "host-org");
      Field field = FileAuthenticationProvider.class.getDeclaredField("userStorage");
      field.setAccessible(true);
      provider.getUsers(); // opens the storages
      Object real = field.get(provider);
      KeyValueStorage<?> unloaded = Mockito.mock(KeyValueStorage.class);
      field.set(provider, unloaded);

      try {
         assertThrows(IllegalStateException.class, () -> provider.getCredentialStamp(id));

         Mockito.when(unloaded.isLoaded()).thenReturn(true);
         assertNull(provider.getCredentialStamp(id));
      }
      finally {
         field.set(provider, real);
      }
   }

   private FileAuthenticationProvider provider;
}
