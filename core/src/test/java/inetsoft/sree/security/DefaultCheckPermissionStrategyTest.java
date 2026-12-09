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

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.test.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * DefaultCheckPermissionStrategy — unit tests
 *
 * checkPermission() decision tree:
 *  ├─ [A] isAllowedDefaultGlobalVSAction?           YES → true  (not tested: low ROI)
 *  ├─ [B] isSysAdmin / isSiteAdmin?                 YES → true
 *  ├─ [C] isOrgAdmin + EM resource special handling → true / false  (existing coverage)
 *  ├─ [D] provider.getPermission() direct check     → true / false
 *  ├─ [E] perm==null + default-granted type         → true
 *  ├─ [F] perm==null + hierarchical fallback        → true / false
 *  └─ [G] no permission on non-default type         → false  (covered in [D][F])
 *
 * KEY contracts:
 *   - Any principal with system administrator role bypasses all permission checks
 *   - Specific resource types are allowed by default when no permission is configured
 *   - Hierarchical resources fall back to ancestor permissions when no direct grant exists
 *
 * Design gaps (not tested):
 *   - [A] Shared global VS: depends on isDefaultVSGloballyVisible, low ROI
 *   - [H] SECURITY_USER/GROUP BFS group traversal: deserves its own test class
 *
 * [Path B][Path E] use Spring-based strategy (real SecurityEngine, no storage writes)
 * [Path D][Path F] use mock-based strategy (SecurityProvider stubbed, no storage I/O)
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@Tag("core")
class DefaultCheckPermissionStrategyTest {

   // Spring-based strategy — uses real SecurityEngine
   static DefaultCheckPermissionStrategy strategy;
   static SRPrincipal sysAdmin;
   static SRPrincipal org_admin;
   static SRPrincipal normalUser;
   static String oldMultiTenant;

   // Mock-based strategy — provider is fully stubbed, no storage I/O
   static final String TEST_ORG  = "testOrg";
   static final String TEST_USER = "testUser";
   static final String TEST_ROLE = "testRole";
   SecurityProvider mockProvider;
   DefaultCheckPermissionStrategy mockStrategy;
   SRPrincipal mockUser;

   @BeforeAll
   static void before(@Autowired SecurityEngine securityEngine) throws Exception {
      oldMultiTenant = SreeEnv.getProperty("security.users.multiTenant");
      securityEngine.enableSecurity();
      SUtil.setMultiTenant(true);

      strategy = new DefaultCheckPermissionStrategy(securityEngine.getSecurityProvider());

      // [Path B] "Administrator" satisfies isSystemAdministratorRole() (AuthenticationProvider default)
      IdentityID[] sysAdminRoles = { new IdentityID("Administrator", null) };
      sysAdmin = new SRPrincipal(new IdentityID("sysAdmin", "org0"), sysAdminRoles,
                                  new String[0], "org0", Tool.getSecureRandom().nextLong());

      IdentityID[] orgAdministrator = { new IdentityID("Organization Administrator", null) };
      org_admin = new SRPrincipal(new IdentityID("org_admin", "org0"), orgAdministrator,
                                   new String[0], "org0", Tool.getSecureRandom().nextLong());

      IdentityID[] everyoneRoles = { new IdentityID("Everyone", "org0") };
      normalUser = new SRPrincipal(new IdentityID("normalUser", "org0"), everyoneRoles,
                                    new String[0], "org0", Tool.getSecureRandom().nextLong());
   }

   @AfterAll
   static void restoreMultiTenant() {
      SUtil.setMultiTenant(Boolean.parseBoolean(oldMultiTenant));
   }

   @BeforeEach
   void setUpMockStrategy() {
      // mock-based setup: strategy driven entirely by stubbed provider calls
      mockProvider = Mockito.mock(SecurityProvider.class);
      mockStrategy = new DefaultCheckPermissionStrategy(mockProvider);

      mockUser = new SRPrincipal(
         new IdentityID(TEST_USER, TEST_ORG),
         new IdentityID[]{ new IdentityID(TEST_ROLE, TEST_ORG) },
         new String[0], TEST_ORG, Tool.getSecureRandom().nextLong());

      // user not in provider → SSO identity derived from SRPrincipal itself is used (lines 70-95)
      lenient().when(mockProvider.getUser(any())).thenReturn(null);
      lenient().when(mockProvider.getGroup(any())).thenReturn(null);
      lenient().when(mockProvider.getRole(any())).thenReturn(null);
      lenient().when(mockProvider.getRoles(any())).thenReturn(new IdentityID[0]);
      lenient().when(mockProvider.getUserGroups(any())).thenReturn(new String[0]);
      lenient().when(mockProvider.getAllGroups(any(IdentityID[].class))).thenReturn(new IdentityID[0]);
      // no admin role elevation
      lenient().when(mockProvider.isSystemAdministratorRole(any())).thenReturn(false);
      lenient().when(mockProvider.isOrgAdministratorRole(any())).thenReturn(false);
      // no role hierarchy: return the input roles unchanged
      lenient().when(mockProvider.getAllRoles(any(IdentityID[].class))).thenAnswer(inv -> inv.getArgument(0));
      lenient().when(mockProvider.getOrgNameFromID(anyString())).thenReturn(TEST_ORG);
      // no permissions by default; individual tests override for specific resources
      lenient().when(mockProvider.getPermission(any(ResourceType.class), anyString(), anyString())).thenReturn(null);
      lenient().when(mockProvider.getPermission(any(ResourceType.class), anyString())).thenReturn(null);
      lenient().when(mockProvider.getPermission(any(ResourceType.class), any(IdentityID.class))).thenReturn(null);
      // suppress org-level admin permission check (DefaultCheckPermissionStrategy line 59)
      lenient().when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION), any(IdentityID.class))).thenReturn(null);
      // authentication provider stub
      AuthenticationProvider mockAuthProvider = Mockito.mock(AuthenticationProvider.class);
      lenient().when(mockProvider.getAuthenticationProvider()).thenReturn(mockAuthProvider);
      // organization stub for PermissionChecker.checkRolePermission (line 191)
      Organization mockOrg = Mockito.mock(Organization.class);
      lenient().when(mockOrg.getOrganizationID()).thenReturn(TEST_ORG);
      lenient().when(mockOrg.getRoles()).thenReturn(new IdentityID[0]);
      lenient().when(mockProvider.getOrganization(anyString())).thenReturn(mockOrg);
   }

   // ─────────────────────────────────────────────────────────────────
   // Existing tests (unchanged)
   // ─────────────────────────────────────────────────────────────────

   @Test
   void checkNormalUserNoPermissionOfEM() {
      try(MockedStatic<SUtil> mocked = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS)) {
         mocked.when(SUtil::isMultiTenant).thenReturn(true);

         assertFalse(
            strategy.checkPermission(normalUser, ResourceType.EM, "*", ResourceAction.ACCESS),
            "normal user no permission of em");
      }
   }

   @ParameterizedTest
   @MethodSource("provideEMTestCases")
   void checkOrgAdminEMPermissions(String[] pages, Boolean[] expectedResults, String message) {
      ArrayList<Boolean> actualResults = new ArrayList<>();

      try(MockedStatic<SUtil> mocked = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS)) {
         mocked.when(SUtil::isMultiTenant).thenReturn(true);

         for(String page : pages) {
            actualResults.add(
               strategy.checkPermission(org_admin, ResourceType.EM_COMPONENT, page,
                                        ResourceAction.ACCESS));
         }
      }
      assertArrayEquals(expectedResults, actualResults.toArray(new Boolean[0]), message);
   }

   private static Stream<Arguments> provideEMTestCases() {
      return Stream.of(
         Arguments.of(
            new String[]{"monitoring/cache", "monitoring/cluster", "monitoring/log",
                         "monitoring/viewsheets", "monitoring/queries", "monitoring/summary", "monitoring/users"},
            new Boolean[]{false, false, false, true, true, false, true},
            "The org administrator permission of monitor not right"
         ),
         Arguments.of(
            new String[]{"auditing", "notification", "settings", "monitoring",
                         "settings/general", "settings/content", "settings/logging", "settings/presentation",
                         "settings/properties", "settings/schedule", "settings/security"},
            new Boolean[]{true, false, true, true, false, true, false, true, false, true, true},
            "The org administrator permission of EM not right"
         ),
         Arguments.of(
            new String[]{"settings/security/provider", "settings/security/sso",
                         "settings/security/actions", "settings/security/users", "settings/security/googleSignIn"},
            new Boolean[]{false, false, true, true, false},
            "The org administrator permission of security not right"
         ),
         Arguments.of(
            new String[]{"settings/content/data-space", "settings/content/drivers-and-plugins",
                         "settings/content/repository", "settings/content/materialized-views"},
            new Boolean[]{false, false, true, true},
            "The org administrator permission of content not right"
         ),
         Arguments.of(
            new String[]{"settings/schedule/settings", "settings/schedule/cycles",
                         "settings/schedule/status", "settings/schedule/tasks"},
            new Boolean[]{false, true, false, true},
            "The org administrator permission of schedule not right"
         ),
         Arguments.of(
            new String[]{"settings/presentation/themes",
                         "settings/presentation/org-settings", "settings/presentation/settings"},
            new Boolean[]{true, false, true},
            "The org administrator permission of presentation not right"
         )
      );
   }

   // ─────────────────────────────────────────────────────────────────
   // [Path C] Org admin checking a role that does not exist
   // ─────────────────────────────────────────────────────────────────

   // checkOrgAdminPermission's SECURITY_ROLE branch (line 571-575) unconditionally returned
   // false when the target role did not exist, unlike the analogous SECURITY_USER branch
   // (line 536-538, "Bug #66393") which falls back to comparing orgIDs. This meant an org
   // admin looking up a non-existent role in their own org got permission denied (401)
   // instead of reaching the "not found" (404) check in the calling API layer. (Bug #75545)
   @Test
   void orgAdminCanCheckNonExistentRoleInOwnOrg() {
      String resource = new IdentityID("noExistRole", "org0").convertToKey();

      try(MockedStatic<SUtil> mocked = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS)) {
         mocked.when(SUtil::isMultiTenant).thenReturn(true);

         assertTrue(
            strategy.checkPermission(org_admin, ResourceType.SECURITY_ROLE, resource, ResourceAction.ADMIN),
            "org admin should have admin permission over a non-existent role in their own org " +
            "so the caller can surface a 'not found' rather than 'forbidden' result");
      }
   }

   // Security boundary: a missing role in a *different* org must still be denied, so this
   // doesn't leak role existence/permission across organizations.
   @Test
   void orgAdminCannotCheckNonExistentRoleInOtherOrg() {
      String resource = new IdentityID("noExistRole", "otherOrg").convertToKey();

      try(MockedStatic<SUtil> mocked = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS)) {
         mocked.when(SUtil::isMultiTenant).thenReturn(true);

         assertFalse(
            strategy.checkPermission(org_admin, ResourceType.SECURITY_ROLE, resource, ResourceAction.ADMIN),
            "org admin must not gain permission over a non-existent role outside their own org");
      }
   }

   // ─────────────────────────────────────────────────────────────────
   // [Path B] System administrator bypasses all permission checks
   // ─────────────────────────────────────────────────────────────────

   // [Path B] Principal with "Administrator" role causes isSysAdmin==true (line 206-210),
   // short-circuiting all remaining evaluation and returning true unconditionally.
   // Condition: xPrincipal.getAllRoles(provider) contains a role where isSystemAdministratorRole()==true
   @ParameterizedTest
   @MethodSource("sysAdminResourceCases")
   void sysAdminBypassesAllResources(ResourceType type, String resource, ResourceAction action) {
      try(MockedStatic<SUtil> mocked = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS)) {
         mocked.when(SUtil::isMultiTenant).thenReturn(true);

         assertTrue(
            strategy.checkPermission(sysAdmin, type, resource, action),
            "system admin must bypass permission checks for " + type + "/" + resource);
      }
   }

   private static Stream<Arguments> sysAdminResourceCases() {
      return Stream.of(
         // ✓ regular viewsheet read
         Arguments.of(ResourceType.VIEWSHEET, "vs/test", ResourceAction.READ),
         // ✓ asset (hierarchical content resource) with write action
         Arguments.of(ResourceType.ASSET, "/asset/test", ResourceAction.WRITE),
         // ✓ data source read
         Arguments.of(ResourceType.DATA_SOURCE, "myDS", ResourceAction.READ),
         // ✓ EM page excluded from org-admin — sysAdmin must still return true
         Arguments.of(ResourceType.EM_COMPONENT, "settings/security/provider", ResourceAction.ACCESS)
      );
   }

   // ─────────────────────────────────────────────────────────────────
   // [Path E] Specific resource types are allowed by default when no permission is configured
   // ─────────────────────────────────────────────────────────────────

   // [Path E] When perm==null (no permission configured) and useParent==true, certain resource
   // types return true from the default-granted block (lines 269-291) without consulting any grant.
   // Condition: type matches the default-granted block; no explicit permission defined
   @ParameterizedTest
   @MethodSource("defaultGrantedResourceCases")
   void noPermissionDefaultsToGranted(ResourceType type, String resource) {
      try(MockedStatic<SUtil> mocked = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS)) {
         mocked.when(SUtil::isMultiTenant).thenReturn(true);

         assertTrue(
            strategy.checkPermission(normalUser, type, resource, ResourceAction.READ),
            "resource type " + type + " should be granted by default when no permission is defined");
      }
   }

   private static Stream<Arguments> defaultGrantedResourceCases() {
      return Stream.of(
         // ✓ user-owned dashboard area is always accessible
         Arguments.of(ResourceType.MY_DASHBOARDS, "myDashboard"),
         // ✓ toolbar action with no custom restriction
         Arguments.of(ResourceType.VIEWSHEET_TOOLBAR_ACTION, "Print"),
         // ✓ report export format
         Arguments.of(ResourceType.REPORT_EXPORT, "PDF"),
         // ✓ share panel
         Arguments.of(ResourceType.SHARE, "share"),
         // ✓ portal tabs with no custom grants
         Arguments.of(ResourceType.PORTAL_TAB, "Dashboard"),
         Arguments.of(ResourceType.PORTAL_TAB, "Schedule"),
         // ✓ schedule option
         Arguments.of(ResourceType.SCHEDULE_OPTION, "option"),
         // ✓ AI assistant
         Arguments.of(ResourceType.AI_ASSISTANT, "ai")
      );
   }

   // ─────────────────────────────────────────────────────────────────
   // [Path D] Direct permission grant on a resource controls access — mock-based
   // ─────────────────────────────────────────────────────────────────

   // [Path D] provider.getPermission() returns a Permission object; the result is determined
   // by whether the identity (user directly or via role) appears in the grant entries.
   // Condition: perm!=null; PermissionChecker.checkPermission(identity, perm, action) evaluated at line 261
   @ParameterizedTest
   @MethodSource("directPermissionCases")
   void directPermissionGrantControls(Permission perm, boolean expected) {
      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getPermission(eq(ResourceType.VIEWSHEET), eq("vs/test"), eq(TEST_ORG)))
            .thenReturn(perm);

         assertEquals(expected,
            mockStrategy.checkPermission(mockUser, ResourceType.VIEWSHEET, "vs/test", ResourceAction.READ));
      }
   }

   private static Stream<Arguments> directPermissionCases() {
      return Stream.of(
         // ✓ user directly granted READ
         Arguments.of(grantedPermission(TEST_USER, TEST_ORG, ResourceAction.READ, false), true),
         // ✓ role held by the user is granted READ
         Arguments.of(roleGrantedPermission(TEST_ROLE, TEST_ORG, ResourceAction.READ, false), true),
         // ✗ no permission defined → falls through to return false
         Arguments.of(null, false)
      );
   }

   // ─────────────────────────────────────────────────────────────────
   // WIZ_PERMISSION: end-user permissions default-allow, admin permissions default-deny
   // ─────────────────────────────────────────────────────────────────

   private static boolean wizCheck(DefaultCheckPermissionStrategy s, Principal p, String name,
                                   boolean multiTenant)
   {
      try(MockedStatic<SUtil> mocked = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS)) {
         mocked.when(SUtil::isMultiTenant).thenReturn(multiTenant);
         return s.checkPermission(p, ResourceType.WIZ_PERMISSION, name, ResourceAction.ACCESS);
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void wizPermissionNormalUserHoldsOnlyTheBasicPermissions(boolean multiTenant) {
      for(String name : inetsoft.web.wiz.WizPermissions.DEFAULT_ALLOW) {
         assertTrue(wizCheck(strategy, normalUser, name, multiTenant),
                    "basic permission must default-allow: " + name);
      }

      for(String name : inetsoft.web.wiz.WizPermissions.END_USER) {
         if(!inetsoft.web.wiz.WizPermissions.isDefaultAllow(name)) {
            assertFalse(wizCheck(strategy, normalUser, name, multiTenant),
                        "data-operation permission must default-deny: " + name);
         }
      }

      for(String name : inetsoft.web.wiz.WizPermissions.ADMIN) {
         assertFalse(wizCheck(strategy, normalUser, name, multiTenant),
                     "admin permission must default-deny: " + name);
      }
   }

   private static SecurityProvider strategyProvider() {
      return SecurityEngine.getSecurity().getSecurityProvider();
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void wizPermissionNoRoleNoGroupUserHoldsOnlyTheBasicPermissions(boolean multiTenant) {
      SRPrincipal sso = new SRPrincipal(new IdentityID("ssoNoRoles", "org0"), new IdentityID[0],
                                        new String[0], "org0", Tool.getSecureRandom().nextLong());

      for(String name : inetsoft.web.wiz.WizPermissions.DEFAULT_ALLOW) {
         assertTrue(wizCheck(strategy, sso, name, multiTenant),
                    "basic permission must default-allow without roles/groups: " + name);
      }

      for(String name : inetsoft.web.wiz.WizPermissions.END_USER) {
         if(!inetsoft.web.wiz.WizPermissions.isDefaultAllow(name)) {
            assertFalse(wizCheck(strategy, sso, name, multiTenant),
                        "data-operation permission must stay denied without roles/groups: " + name);
         }
      }

      for(String name : inetsoft.web.wiz.WizPermissions.ADMIN) {
         assertFalse(wizCheck(strategy, sso, name, multiTenant),
                     "admin permission must stay denied without roles/groups: " + name);
      }
   }

   @Test
   void wizPermissionAnonymousIsDeniedEverything() {
      SRPrincipal anon = new SRPrincipal(new IdentityID("anonymous", "org0"), new IdentityID[0],
                                         new String[0], "org0", Tool.getSecureRandom().nextLong());

      for(String name : inetsoft.web.wiz.WizPermissions.ALL) {
         assertFalse(wizCheck(strategy, anon, name, false), name);
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void wizPermissionSystemAdminHoldsAll(boolean multiTenant) {
      for(String name : inetsoft.web.wiz.WizPermissions.ALL) {
         assertTrue(wizCheck(strategy, sysAdmin, name, multiTenant),
                    "system administrator must hold: " + name);
      }
   }

   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void wizPermissionOrgAdministratorBehavior(boolean multiTenant) {
      List<String> held = new ArrayList<>();

      // Why single tenant differs: XPrincipal.getAllRoles() drops the "Organization Administrator"
      // role unless multi-tenant is on, so in single tenant the principal is not an org admin.
      try(MockedStatic<SUtil> mocked = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS)) {
         mocked.when(SUtil::isMultiTenant).thenReturn(multiTenant);
         boolean visible = Arrays.stream(org_admin.getAllRoles(strategyProvider()))
            .anyMatch(r -> "Organization Administrator".equals(r.name));
         assertEquals(multiTenant, visible);
      }

      for(String name : inetsoft.web.wiz.WizPermissions.ALL) {
         if(wizCheck(strategy, org_admin, name, multiTenant)) {
            held.add(name);
         }
      }

      // Plan scenario S2. Single tenant: only the default-allow (basic) permissions. Multi tenant:
      // the three global config.* permissions are excluded for organization administrators
      // (orgAdminActionExclusions); every other WIZ_PERMISSION resource is allowed.
      List<String> expected = new ArrayList<>();

      for(String name : inetsoft.web.wiz.WizPermissions.ALL) {
         boolean globalConfig = name.startsWith("config.");

         if(inetsoft.web.wiz.WizPermissions.isDefaultAllow(name) ||
            multiTenant && !globalConfig)
         {
            expected.add(name);
         }
      }

      assertEquals(expected, held);
   }

   @Test
   void wizPermissionExplicitGrantMakesAdminPermissionTrue() {
      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getPermission(eq(ResourceType.WIZ_PERMISSION), eq("config.read"),
                                         eq(TEST_ORG)))
            .thenReturn(grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ACCESS, false));
         when(mockProvider.getPermission(eq(ResourceType.WIZ_PERMISSION), eq("config.write"),
                                         eq(TEST_ORG)))
            .thenReturn(grantedPermission("someoneElse", TEST_ORG, ResourceAction.ACCESS, false));

         assertTrue(mockStrategy.checkPermission(
            mockUser, ResourceType.WIZ_PERMISSION, "config.read", ResourceAction.ACCESS));
         assertFalse(mockStrategy.checkPermission(
            mockUser, ResourceType.WIZ_PERMISSION, "config.write", ResourceAction.ACCESS),
            "a grant to another user must not give the admin permission");
      }
   }

   // [Path D] SECURITY_ROLE with only ASSIGN must not imply READ/WRITE/DELETE/ADMIN (#75567).
   // Regression: hasResourcePermission incorrectly checked ASSIGN grants instead of ADMIN,
   // granting full access to any action when only ASSIGN was configured.
   @ParameterizedTest
   @MethodSource("securityRoleAssignOnlyCases")
   void securityRoleAssignOnlyDoesNotImplyOtherActions(ResourceAction action, boolean expected) {
      String roleResource = new IdentityID("targetRole", TEST_ORG).convertToKey();
      Permission assignOnlyPerm = grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ASSIGN, false);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ROLE), eq(roleResource), eq(TEST_ORG)))
            .thenReturn(assignOnlyPerm);

         assertEquals(expected,
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, roleResource, action));
      }
   }

   private static Stream<Arguments> securityRoleAssignOnlyCases() {
      return Stream.of(
         Arguments.of(ResourceAction.ASSIGN, true),
         Arguments.of(ResourceAction.READ, false),
         Arguments.of(ResourceAction.WRITE, false),
         Arguments.of(ResourceAction.DELETE, false),
         Arguments.of(ResourceAction.ADMIN, false)
      );
   }

   // Bug #76866 follow-up: SecurityService writes an org's SECURITY_ORGANIZATION self grant keyed
   // by (org name, org id). The inherited SECURITY_USER/GROUP/ROLE org-admin fallback must read
   // that same key when the org name differs from its id, and still read the (org id, org id)
   // key an org has before its first rename (name == id). A role grantee is used and the 2-arg
   // lookups (line ~59 and checkOrgAdminPermission) are left unstubbed to isolate the fallback.
   @ParameterizedTest
   @MethodSource("orgSelfGrantKeyCases")
   void orgSelfGrantFallbackMatchesStoredKey(String orgName, IdentityID storedKey, boolean expected) {
      String resource = new IdentityID("someUser", TEST_ORG).convertToKey();
      Permission orgAdminPermission = roleGrantedPermission(TEST_ROLE, TEST_ORG, ResourceAction.ADMIN, false);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(orgName);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getOrgNameFromID(eq(TEST_ORG))).thenReturn(orgName);
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION), eq(storedKey), eq(TEST_ORG)))
            .thenReturn(orgAdminPermission);

         assertEquals(expected,
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_USER, resource,
                                         ResourceAction.ADMIN),
            "org self grant stored at " + storedKey + " for org name " + orgName);
      }
   }

   // Bug #77185: after a rename the (name, id) grant is the live one. An empty (name, id) grant
   // means the grantees were revoked, so a stale (id, id) grant from before the rename must not
   // override it.
   @Test
   void revokedOrgSelfGrantNotOverriddenByStaleIdKeyGrant() {
      String orgName = "Test Org";
      String resource = new IdentityID("someUser", TEST_ORG).convertToKey();
      Permission legacyPermission = roleGrantedPermission(TEST_ROLE, TEST_ORG, ResourceAction.ADMIN, false);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(orgName);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getOrgNameFromID(eq(TEST_ORG))).thenReturn(orgName);
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION),
                                         eq(new IdentityID(orgName, TEST_ORG)), eq(TEST_ORG)))
            .thenReturn(new Permission());
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION),
                                         eq(new IdentityID(TEST_ORG, TEST_ORG)), eq(TEST_ORG)))
            .thenReturn(legacyPermission);

         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_USER, resource,
                                         ResourceAction.ADMIN),
            "stale (id, id) org self grant must not apply when the (name, id) grant exists");
      }
   }

   static Stream<Arguments> orgSelfGrantKeyCases() {
      return Stream.of(
         // (name, id) grant, name != id
         Arguments.of("Test Org", new IdentityID("Test Org", TEST_ORG), true),
         // name != id, no (name, id) grant, only the pre-rename (id, id) grant
         Arguments.of("Test Org", new IdentityID(TEST_ORG, TEST_ORG), true),
         // name == id: both keys are the same
         Arguments.of(TEST_ORG, new IdentityID(TEST_ORG, TEST_ORG), true),
         // grant belongs to some other org
         Arguments.of("Test Org", new IdentityID("Other Org", "otherOrg"), false)
      );
   }

   // Bug #75574: an org administrator (SECURITY_ORGANIZATION ADMIN on their own org) must not
   // be granted SECURITY_ROLE ADMIN on the global system administrator role via the org-admin
   // fallback (line ~382). That fallback previously granted access to ANY role once the caller
   // had org-admin permission on their own org, without checking the target role's org or
   // whether it is the system administrator role.
   @Test
   void orgAdminCannotAccessGlobalSystemAdministratorRole() {
      IdentityID sysAdminRoleId = new IdentityID("Administrator", null);
      String sysAdminRoleResource = sysAdminRoleId.convertToKey();
      IdentityID orgIdentityID = new IdentityID(TEST_ORG, TEST_ORG);

      Role sysAdminRole = mock(Role.class);
      when(sysAdminRole.getIdentityID()).thenReturn(sysAdminRoleId);
      when(sysAdminRole.getOrganizationID()).thenReturn(null);

      Permission orgAdminPermission = grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ADMIN, false);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getRole(eq(sysAdminRoleId))).thenReturn(sysAdminRole);
         when(mockProvider.isSystemAdministratorRole(eq(sysAdminRoleId))).thenReturn(true);
         when(mockProvider.isOrgAdministratorRole(eq(new IdentityID(TEST_ROLE, TEST_ORG)))).thenReturn(true);
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION), eq(orgIdentityID)))
            .thenReturn(orgAdminPermission);
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION), eq(orgIdentityID), eq(TEST_ORG)))
            .thenReturn(orgAdminPermission);

         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, sysAdminRoleResource,
                                         ResourceAction.ADMIN),
            "org administrator must not gain ADMIN over the global system administrator role");
      }
   }

   // Bug #75574 (follow-up): a plain user granted ADMIN specifically on the "Organization Roles"
   // node of their own org (a standard delegation action, not requiring the org-admin role or
   // SECURITY_ORGANIZATION permission) must not be able to manage global/org-less roles such as
   // "Administrator" or "Organization Administrator" through that grant.
   @Test
   void organizationRolesDelegationCannotAccessGlobalRole() {
      IdentityID sysAdminRoleId = new IdentityID("Administrator", null);
      String sysAdminRoleResource = sysAdminRoleId.convertToKey();
      IdentityID orgRolesNodeId = new IdentityID("Organization Roles", TEST_ORG);

      Role sysAdminRole = mock(Role.class);
      when(sysAdminRole.getIdentityID()).thenReturn(sysAdminRoleId);
      when(sysAdminRole.getOrganizationID()).thenReturn(null);

      Permission orgRolesPermission = grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ADMIN, false);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         // mockUser is NOT an org admin — access comes only from the direct "Organization
         // Roles" node grant, not from any org-admin role or SECURITY_ORGANIZATION permission.
         when(mockProvider.getRole(eq(sysAdminRoleId))).thenReturn(sysAdminRole);
         when(mockProvider.isSystemAdministratorRole(eq(sysAdminRoleId))).thenReturn(true);
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ROLE), eq(orgRolesNodeId), eq(TEST_ORG)))
            .thenReturn(orgRolesPermission);

         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, sysAdminRoleResource,
                                         ResourceAction.ADMIN),
            "\"Organization Roles\" delegation must not extend to global/org-less roles");
      }
   }

   // Bug #75574 follow-up [tester-reported Bug 1]: checkOrgAdminPermission()'s SECURITY_ROLE
   // case previously allowed ANY org-less role through via a "getOrganizationID() == null"
   // disjunct, gated only by isSiteAdmin (which checks isSystemAdministratorRole). The built-in
   // "Organization Administrator" role is global (org-less) but is NOT itself flagged as the
   // system administrator role, so it slipped past that guard — letting any org-admin-permission
   // holder manage the very role that grants org-admin privilege in the first place.
   @Test
   void orgAdminCannotAccessGlobalOrganizationAdministratorRole() {
      IdentityID orgAdminRoleId = new IdentityID("Organization Administrator", null);
      String orgAdminRoleResource = orgAdminRoleId.convertToKey();
      IdentityID orgIdentityID = new IdentityID(TEST_ORG, TEST_ORG);

      Role orgAdminRole = mock(Role.class);
      when(orgAdminRole.getIdentityID()).thenReturn(orgAdminRoleId);
      when(orgAdminRole.getOrganizationID()).thenReturn(null);

      Permission orgAdminPermission = grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ADMIN, false);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getRole(eq(orgAdminRoleId))).thenReturn(orgAdminRole);
         // NOT flagged as system administrator — that's exactly the gap: isSiteAdmin checked
         // isSystemAdministratorRole only, never isOrgAdministratorRole or org-less-ness alone.
         when(mockProvider.isSystemAdministratorRole(eq(orgAdminRoleId))).thenReturn(false);
         // Stubbed against the actual target role's identity (org-less "Organization
         // Administrator"), matching what production FileAuthenticationProvider reports for
         // that built-in role — NOT the caller's own role, so this genuinely exercises the
         // isGlobalOrgAdminRole branch in DefaultCheckPermissionStrategy.
         when(mockProvider.isOrgAdministratorRole(eq(orgAdminRoleId))).thenReturn(true);
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION), eq(orgIdentityID)))
            .thenReturn(orgAdminPermission);
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION), eq(orgIdentityID), eq(TEST_ORG)))
            .thenReturn(orgAdminPermission);

         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, orgAdminRoleResource,
                                         ResourceAction.ADMIN),
            "org administrator must not gain ADMIN over the global Organization Administrator role");
         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, orgAdminRoleResource,
                                         ResourceAction.WRITE),
            "org administrator must not gain WRITE over the global Organization Administrator role");
         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, orgAdminRoleResource,
                                         ResourceAction.DELETE),
            "org administrator must not gain DELETE over the global Organization Administrator role");
      }
   }

   // Bug #75706: an org admin must still be able to READ (view, e.g. the EM Security → Users →
   // "Organization Administrator" mode pane) the built-in, org-less "Organization Administrator"
   // role — that's the role that grants their own privilege, and hiding it produced a misleading
   // "System Administrator level identities" permission error. Visibility is the only exception;
   // ADMIN/WRITE/DELETE remain blocked (see orgAdminCannotAccessGlobalOrganizationAdministratorRole).
   @Test
   void orgAdminCanReadGlobalOrganizationAdministratorRole() {
      IdentityID orgAdminRoleId = new IdentityID("Organization Administrator", null);
      String orgAdminRoleResource = orgAdminRoleId.convertToKey();
      IdentityID orgIdentityID = new IdentityID(TEST_ORG, TEST_ORG);

      Role orgAdminRole = mock(Role.class);
      when(orgAdminRole.getIdentityID()).thenReturn(orgAdminRoleId);
      when(orgAdminRole.getOrganizationID()).thenReturn(null);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getRole(eq(orgAdminRoleId))).thenReturn(orgAdminRole);
         when(mockProvider.isSystemAdministratorRole(eq(orgAdminRoleId))).thenReturn(false);
         when(mockProvider.isOrgAdministratorRole(eq(orgAdminRoleId))).thenReturn(true);
         // caller's own role must itself be org-admin-flagged to reach the org-admin switch at
         // all (isOrgAdmin gate) — mirrors a real org admin, distinct from the target-role stub.
         when(mockProvider.isOrgAdministratorRole(eq(new IdentityID(TEST_ROLE, TEST_ORG)))).thenReturn(true);
         // deliberately no SECURITY_ORGANIZATION ADMIN grant configured — READ visibility must
         // come solely from the org-admin-permission + built-in-role exception, not delegation.
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION), eq(orgIdentityID)))
            .thenReturn(null);
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION), eq(orgIdentityID), eq(TEST_ORG)))
            .thenReturn(null);

         assertTrue(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, orgAdminRoleResource,
                                         ResourceAction.READ),
            "org administrator must be able to view the global Organization Administrator role");
      }
   }

   // Bug #75706 follow-up: isOrgAdministratorRole() may match by role NAME alone (e.g.
   // DatabaseAuthenticationProvider matches any org's custom role sharing a configured name),
   // independent of which org actually owns that role instance. The read-visibility exception
   // must require the role to be genuinely org-less, not merely name-flagged, so it can't be used
   // to view a same-named custom role that actually belongs to a different org.
   @Test
   void readExceptionDoesNotApplyToSameNamedRoleScopedToAnotherOrg() {
      String otherOrg = "otherOrg";
      IdentityID customRoleId = new IdentityID("Organization Administrator", otherOrg);
      String customRoleResource = customRoleId.convertToKey();

      Role customRole = mock(Role.class);
      when(customRole.getIdentityID()).thenReturn(customRoleId);
      when(customRole.getOrganizationID()).thenReturn(otherOrg);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getRole(eq(customRoleId))).thenReturn(customRole);
         when(mockProvider.isSystemAdministratorRole(eq(customRoleId))).thenReturn(false);
         // flagged as an org-admin-type role purely by name, same as the built-in role would be —
         // but this instance belongs to otherOrg, not TEST_ORG, and is not org-less.
         when(mockProvider.isOrgAdministratorRole(eq(customRoleId))).thenReturn(true);
         // caller's own role must itself be org-admin-flagged to reach the org-admin switch at
         // all (isOrgAdmin gate) — otherwise this would trivially return false for the wrong reason.
         when(mockProvider.isOrgAdministratorRole(eq(new IdentityID(TEST_ROLE, TEST_ORG)))).thenReturn(true);

         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, customRoleResource,
                                         ResourceAction.READ),
            "a same-named org-admin-flagged role belonging to a different org must not be readable");
      }
   }

   // Bug #75574 follow-up [tester-reported Bug 2 / S2-GLOBAL-ROLE-ROOT]: the private ADMIN-
   // cumulative getPermission() helper unconditionally merged grants from BOTH the
   // "Organization Roles" and "Roles" (global) permission roots into one synthetic Permission
   // for any SECURITY_ROLE ADMIN check, regardless of which root the checked role actually
   // belongs to. An ADMIN grant on an org's "Organization Roles" root must not leak onto a
   // global (org-less) role, and vice versa.
   @Test
   void organizationRolesRootGrantDoesNotLeakOntoGlobalRoleViaAdminCumulativeHelper() {
      IdentityID globalRoleId = new IdentityID("Designer", null);
      String globalRoleResource = globalRoleId.convertToKey();
      IdentityID orgRolesNodeId = new IdentityID("Organization Roles", TEST_ORG);

      Role globalRole = mock(Role.class);
      when(globalRole.getIdentityID()).thenReturn(globalRoleId);
      when(globalRole.getOrganizationID()).thenReturn(null);

      Permission orgRolesRootPermission = grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ADMIN, false);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getRole(eq(globalRoleId))).thenReturn(globalRole);
         // grant only exists on the "Organization Roles" root (2-arg lookup, exactly as used
         // by the ADMIN-cumulative helper) — never on the "Roles" (global) root, and never as
         // a SECURITY_ORGANIZATION or org-admin-role grant, to isolate this code path.
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ROLE), eq(orgRolesNodeId)))
            .thenReturn(orgRolesRootPermission);

         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, globalRoleResource,
                                         ResourceAction.ADMIN),
            "ADMIN on the org's \"Organization Roles\" root must not leak onto a global role");
      }
   }

   // PR #4187 review follow-up: the ADMIN-cumulative helper's SECURITY_ROLE branch checked only
   // "does the target role have SOME org" (getOrganizationID() != null), not "does that org match
   // the current org context" — so an ADMIN grant on org A's "Organization Roles" node leaked
   // onto a specific role belonging to a completely different org B, a cross-tenant escalation
   // distinct from the org-less/global-role leak covered above.
   @Test
   void organizationRolesRootGrantDoesNotLeakOntoDifferentOrgsRole() {
      String otherOrg = "otherOrg";
      IdentityID otherOrgRoleId = new IdentityID("otherOrgRole", otherOrg);
      String otherOrgRoleResource = otherOrgRoleId.convertToKey();
      IdentityID orgRolesNodeId = new IdentityID("Organization Roles", TEST_ORG);

      Role otherOrgRole = mock(Role.class);
      when(otherOrgRole.getIdentityID()).thenReturn(otherOrgRoleId);
      when(otherOrgRole.getOrganizationID()).thenReturn(otherOrg);

      Permission orgRolesRootPermission = grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ADMIN, false);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         when(mockProvider.getRole(eq(otherOrgRoleId))).thenReturn(otherOrgRole);
         // grant only exists on the caller's own org's "Organization Roles" root — never on the
         // target role's own org, and never as a SECURITY_ORGANIZATION or org-admin-role grant,
         // to isolate this code path.
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ROLE), eq(orgRolesNodeId)))
            .thenReturn(orgRolesRootPermission);

         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, otherOrgRoleResource,
                                         ResourceAction.ADMIN),
            "ADMIN on org A's \"Organization Roles\" root must not leak onto org B's role");
      }
   }

   // ─────────────────────────────────────────────────────────────────
   // [Path C] Multi-provider chain — org-admin checks resolve against the whole chain
   // ─────────────────────────────────────────────────────────────────

   // checkOrgAdminPermission used to scope user/role lookups to the single chain provider that
   // holds the caller whenever the principal was internal (every password login). A target user
   // defined in a different provider then resolved to null and hit the Bug #66393 org-name
   // fallback, granting an org admin ADMIN over a system administrator in the same org.
   @Test
   void orgAdminCannotAdminSysAdminUserDefinedInAnotherChainProvider() {
      IdentityID callerId = new IdentityID(TEST_USER, TEST_ORG);
      IdentityID callerRoleId = new IdentityID(TEST_ROLE, TEST_ORG);
      IdentityID sysAdminRoleId = new IdentityID("Administrator", null);
      IdentityID targetId = new IdentityID("siteAdmin", TEST_ORG);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         stubInternalCallerInChain(sutilMock, omMock, callerId, callerRoleId, true);

         // chain-wide view: the target is a system administrator in the caller's org
         User targetUser = mock(User.class);
         when(targetUser.getIdentityID()).thenReturn(targetId);
         when(targetUser.getOrganizationID()).thenReturn(TEST_ORG);
         when(mockProvider.getUser(eq(targetId))).thenReturn(targetUser);
         when(mockProvider.getRoles(eq(targetId))).thenReturn(new IdentityID[]{ sysAdminRoleId });
         when(mockProvider.isSystemAdministratorRole(eq(sysAdminRoleId))).thenReturn(true);
         when(mockProvider.isOrgAdministratorRole(eq(callerRoleId))).thenReturn(true);

         assertFalse(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_USER, targetId.convertToKey(),
                                         ResourceAction.ADMIN),
            "org admin must not gain ADMIN over a system administrator defined in another provider");
      }
   }

   // Converse: the caller's org-admin role is defined and flagged in a different chain provider
   // than the one holding the caller's user record. The org admin must still be recognized.
   @Test
   void orgAdminRecognizedWhenAdminRoleDefinedInAnotherChainProvider() {
      IdentityID callerId = new IdentityID(TEST_USER, TEST_ORG);
      IdentityID callerRoleId = new IdentityID(TEST_ROLE, TEST_ORG);
      IdentityID targetId = new IdentityID("orgMember", TEST_ORG);

      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         // the caller's own provider does NOT flag the role as org admin
         stubInternalCallerInChain(sutilMock, omMock, callerId, callerRoleId, false);

         User targetUser = mock(User.class);
         when(targetUser.getIdentityID()).thenReturn(targetId);
         when(targetUser.getOrganizationID()).thenReturn(TEST_ORG);
         when(mockProvider.getUser(eq(targetId))).thenReturn(targetUser);
         when(mockProvider.isOrgAdministratorRole(eq(callerRoleId))).thenReturn(true);

         assertTrue(
            mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_USER, targetId.convertToKey(),
                                         ResourceAction.ADMIN),
            "org admin whose admin role lives in another provider must be able to admin org users");
      }
   }

   /**
    * Marks {@link #mockUser} internal and exposes an {@link AuthenticationChain} whose first
    * provider holds the caller's user record but knows nothing about any other identity.
    */
   private void stubInternalCallerInChain(MockedStatic<SUtil> sutilMock,
                                          MockedStatic<OrganizationManager> omMock,
                                          IdentityID callerId, IdentityID callerRoleId,
                                          boolean callerProviderFlagsOrgAdmin)
   {
      sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
      sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(true);

      OrganizationManager mockOM = mock(OrganizationManager.class);
      omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
      omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
      when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
      when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
      when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

      AuthenticationProvider callerProvider = mock(AuthenticationProvider.class);
      User callerUser = mock(User.class);
      lenient().when(callerProvider.getUser(eq(callerId))).thenReturn(callerUser);
      lenient().when(callerProvider.getAllRoles(any(IdentityID[].class)))
         .thenAnswer(inv -> inv.getArgument(0));
      lenient().when(callerProvider.isOrgAdministratorRole(eq(callerRoleId)))
         .thenReturn(callerProviderFlagsOrgAdmin);

      AuthenticationChain chain = mock(AuthenticationChain.class);
      lenient().when(chain.getProviders()).thenReturn(List.of(callerProvider));
      lenient().when(mockProvider.getAuthenticationProvider()).thenReturn(chain);
   }

   // ─────────────────────────────────────────────────────────────────
   // [Path F] Hierarchical resource traversal falls back to parent — mock-based
   // ─────────────────────────────────────────────────────────────────

   // [Path F] When a hierarchical resource (ASSET) has no direct permission, the strategy
   // climbs the path hierarchy. Access is granted if an ancestor with hasOrgEditedGrantAll==true
   // holds a matching grant; denied when no qualifying ancestor exists.
   // Condition: type.isHierarchical()==true, useParent==true, loop exits when perm.hasOrgEditedGrantAll==true
   @ParameterizedTest
   @MethodSource("hierarchicalFallbackCases")
   void hierarchicalFallbackToParent(String parentPath, Permission parentPerm, boolean expected) {
      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(false);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(false);

         // leaf has no direct permission
         when(mockProvider.getPermission(eq(ResourceType.ASSET), eq("/assets/sub/leaf"), eq(TEST_ORG)))
            .thenReturn(null);
         // Always pin both ancestor levels per invocation to avoid parameterized-test stubbing bleed.
         when(mockProvider.getPermission(eq(ResourceType.ASSET), eq("/assets/sub"), eq(TEST_ORG)))
            .thenReturn("/assets/sub".equals(parentPath) ? parentPerm : null);
         when(mockProvider.getPermission(eq(ResourceType.ASSET), eq("/assets"), eq(TEST_ORG)))
            .thenReturn("/assets".equals(parentPath) ? parentPerm : null);

         assertEquals(expected,
            mockStrategy.checkPermission(mockUser, ResourceType.ASSET, "/assets/sub/leaf", ResourceAction.READ));
      }
   }

   private static Stream<Arguments> hierarchicalFallbackCases() {
      // ASSET.getParent(path) uses path.lastIndexOf("/") → strips the segment after the last "/"
      // so getParent("/assets/sub/leaf") = "/assets/sub"  (no trailing slash)
      // and getParent("/assets/sub")     = "/assets"
      return Stream.of(
         // ✓ immediate parent (/assets/sub) holds the grant and stops traversal
         Arguments.of("/assets/sub", grantedPermission(TEST_USER, TEST_ORG, ResourceAction.READ, true), true),
         // ✓ grandparent (/assets) holds the grant; immediate parent returns null
         Arguments.of("/assets", grantedPermission(TEST_USER, TEST_ORG, ResourceAction.READ, true), true),
         // ✗ no ancestor has any permission → traversal reaches root, returns false
         Arguments.of("/assets/sub", null, false)
      );
   }

   // ─────────────────────────────────────────────────────────────────
   // Bug #77061: delegated org-level grants must not reach identities of another org
   // ─────────────────────────────────────────────────────────────────

   static final String OTHER_ORG = "otherOrg";
   static final String OTHER_USER = new IdentityID("bob", OTHER_ORG).convertToKey();
   static final String OTHER_GROUP = new IdentityID("grpB", OTHER_ORG).convertToKey();
   static final String OTHER_ROLE = new IdentityID("roleB", OTHER_ORG).convertToKey();
   static final String OWN_USER = new IdentityID("bobA", TEST_ORG).convertToKey();
   static final String OWN_GROUP = new IdentityID("grpA", TEST_ORG).convertToKey();
   static final String OWN_ROLE = new IdentityID("roleA", TEST_ORG).convertToKey();

   /** The delegated grants a non-org-admin user of TEST_ORG can hold. */
   enum DelegatedGrant {
      ORG_NODE,        // ADMIN on the org's SECURITY_ORGANIZATION node (checked at org level)
      USERS_ROOT,      // ADMIN on "Users" root of the org
      GROUPS_ROOT,     // ADMIN on "Groups" root of the org
      GROUPS_ROOT_BFS, // ADMIN on "Groups" root, only reachable through the group parent BFS
      ORG_SELF_GRANT,  // ADMIN on the org self grant, only reachable through the fallback
      USER_WILDCARD    // the SECURITY_USER wildcard keyed by org id
   }

   // A user of TEST_ORG holding only a delegated grant (no org admin role, not site admin)
   // passed ADMIN on users/groups/roles/organizations of another org (Bug #77061).
   @ParameterizedTest(name = "{0} {1} {2} -> {3}")
   @MethodSource("delegatedGrantCrossOrgCases")
   void delegatedGrantIsScopedToCurrentOrg(DelegatedGrant grant, ResourceType type,
                                          String resource, boolean expected)
   {
      assertEquals(expected, checkDelegated(grant, type, resource, false),
                   grant + " grant on " + TEST_ORG + " checking " + type + " " + resource);
   }

   static Stream<Arguments> delegatedGrantCrossOrgCases() {
      return Stream.of(
         // org node grant
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_USER, OTHER_USER, false),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_GROUP, OTHER_GROUP, false),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_ROLE, OTHER_ROLE, false),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_USER,
                      new IdentityID("Users", OTHER_ORG).convertToKey(), false),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_ORGANIZATION, OTHER_ORG, false),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_ORGANIZATION,
                      new IdentityID(OTHER_ORG, OTHER_ORG).convertToKey(), false),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_ORGANIZATION, "*", false),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_USER, OWN_USER, true),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_GROUP, OWN_GROUP, true),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_ROLE, OWN_ROLE, true),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_ORGANIZATION, TEST_ORG, true),
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_ORGANIZATION,
                      new IdentityID(TEST_ORG, TEST_ORG).convertToKey(), true),
         // Users root grant (also consulted by the cumulative ADMIN merge)
         Arguments.of(DelegatedGrant.USERS_ROOT, ResourceType.SECURITY_USER, OTHER_USER, false),
         Arguments.of(DelegatedGrant.USERS_ROOT, ResourceType.SECURITY_USER,
                      new IdentityID("ghost", OTHER_ORG).convertToKey(), false),
         Arguments.of(DelegatedGrant.USERS_ROOT, ResourceType.SECURITY_USER, OWN_USER, true),
         // Groups root grant, for groups and for users that belong to a group
         Arguments.of(DelegatedGrant.GROUPS_ROOT, ResourceType.SECURITY_GROUP, OTHER_GROUP, false),
         Arguments.of(DelegatedGrant.GROUPS_ROOT, ResourceType.SECURITY_USER, OTHER_USER, false),
         Arguments.of(DelegatedGrant.GROUPS_ROOT, ResourceType.SECURITY_GROUP, OWN_GROUP, true),
         Arguments.of(DelegatedGrant.GROUPS_ROOT, ResourceType.SECURITY_USER, OWN_USER, true),
         // Groups root reached through the group parent traversal
         Arguments.of(DelegatedGrant.GROUPS_ROOT_BFS, ResourceType.SECURITY_GROUP, OTHER_GROUP, false),
         Arguments.of(DelegatedGrant.GROUPS_ROOT_BFS, ResourceType.SECURITY_GROUP, OWN_GROUP, true),
         // org self grant fallback
         Arguments.of(DelegatedGrant.ORG_SELF_GRANT, ResourceType.SECURITY_USER, OTHER_USER, false),
         Arguments.of(DelegatedGrant.ORG_SELF_GRANT, ResourceType.SECURITY_GROUP, OTHER_GROUP, false),
         Arguments.of(DelegatedGrant.ORG_SELF_GRANT, ResourceType.SECURITY_ROLE, OTHER_ROLE, false),
         Arguments.of(DelegatedGrant.ORG_SELF_GRANT, ResourceType.SECURITY_USER, OWN_USER, true),
         Arguments.of(DelegatedGrant.ORG_SELF_GRANT, ResourceType.SECURITY_GROUP, OWN_GROUP, true),
         Arguments.of(DelegatedGrant.ORG_SELF_GRANT, ResourceType.SECURITY_ROLE, OWN_ROLE, true),
         // user wildcard
         Arguments.of(DelegatedGrant.USER_WILDCARD, ResourceType.SECURITY_USER, OTHER_USER, false),
         Arguments.of(DelegatedGrant.USER_WILDCARD, ResourceType.SECURITY_USER, OWN_USER, true)
      );
   }

   // A site admin keeps ADMIN over identities and organizations of every org.
   @ParameterizedTest(name = "site admin {0} {1}")
   @MethodSource("siteAdminCrossOrgCases")
   void siteAdminStillManagesOtherOrgs(ResourceType type, String resource) {
      assertTrue(checkDelegated(null, type, resource, true),
                 "site admin checking " + type + " " + resource);
   }

   static Stream<Arguments> siteAdminCrossOrgCases() {
      return Stream.of(
         Arguments.of(ResourceType.SECURITY_USER, OTHER_USER),
         Arguments.of(ResourceType.SECURITY_GROUP, OTHER_GROUP),
         Arguments.of(ResourceType.SECURITY_ROLE, OTHER_ROLE),
         Arguments.of(ResourceType.SECURITY_ORGANIZATION, OTHER_ORG),
         Arguments.of(ResourceType.SECURITY_ORGANIZATION, "*")
      );
   }

   // A global (org-less) role is not treated as out of org: a direct grant on it still applies.
   @Test
   void globalRoleIsNotTreatedAsOutOfOrg() {
      IdentityID globalRoleId = new IdentityID("globalRole", null);
      String globalRoleResource = globalRoleId.convertToKey();
      Role globalRole = mock(Role.class);
      when(globalRole.getIdentityID()).thenReturn(globalRoleId);
      when(globalRole.getOrganizationID()).thenReturn(null);
      when(mockProvider.getRole(eq(globalRoleId))).thenReturn(globalRole);
      when(mockProvider.getPermission(eq(ResourceType.SECURITY_ROLE), eq(globalRoleResource), eq(TEST_ORG)))
         .thenReturn(grantedPermission(TEST_USER, TEST_ORG, ResourceAction.READ, false));

      runInTestOrg(false, () -> assertTrue(
         mockStrategy.checkPermission(mockUser, ResourceType.SECURITY_ROLE, globalRoleResource,
                                      ResourceAction.READ),
         "a direct grant on a global role must still apply"));
   }

   // An org administrator (org admin role, no delegated grant) of TEST_ORG manages identities
   // of TEST_ORG only; checkOrgAdminPermission() used to resolve a bare org key to the
   // current org, so "otherOrg" passed (Bug #77061).
   @ParameterizedTest(name = "org admin {0} {1} -> {2}")
   @MethodSource("orgAdminCrossOrgCases")
   void orgAdminRoleIsScopedToCurrentOrg(ResourceType type, String resource, boolean expected) {
      when(mockProvider.isOrgAdministratorRole(eq(new IdentityID(TEST_ROLE, TEST_ORG))))
         .thenReturn(true);

      assertEquals(expected, checkDelegated(null, type, resource, false),
                   "org admin of " + TEST_ORG + " checking " + type + " " + resource);
   }

   static Stream<Arguments> orgAdminCrossOrgCases() {
      return Stream.of(
         Arguments.of(ResourceType.SECURITY_USER, OTHER_USER, false),
         Arguments.of(ResourceType.SECURITY_GROUP, OTHER_GROUP, false),
         Arguments.of(ResourceType.SECURITY_ROLE, OTHER_ROLE, false),
         Arguments.of(ResourceType.SECURITY_ORGANIZATION, OTHER_ORG, false),
         Arguments.of(ResourceType.SECURITY_ORGANIZATION,
                      new IdentityID(OTHER_ORG, OTHER_ORG).convertToKey(), false),
         Arguments.of(ResourceType.SECURITY_ORGANIZATION, "*", false),
         Arguments.of(ResourceType.SECURITY_USER, OWN_USER, true),
         Arguments.of(ResourceType.SECURITY_GROUP, OWN_GROUP, true),
         Arguments.of(ResourceType.SECURITY_ROLE, OWN_ROLE, true),
         Arguments.of(ResourceType.SECURITY_ORGANIZATION, TEST_ORG, true),
         // the own org as a key, the form EM getOrganization passes (Bug #77216)
         Arguments.of(ResourceType.SECURITY_ORGANIZATION,
                      new IdentityID(TEST_ORG, TEST_ORG).convertToKey(), true)
      );
   }

   // A system administrator role (not a site admin) keeps ADMIN over every org's identities.
   @ParameterizedTest(name = "sysadmin role {0} {1}")
   @MethodSource("siteAdminCrossOrgCases")
   void sysAdminRoleStillManagesOtherOrgs(ResourceType type, String resource) {
      when(mockProvider.isSystemAdministratorRole(eq(new IdentityID(TEST_ROLE, TEST_ORG))))
         .thenReturn(true);

      assertTrue(checkDelegated(null, type, resource, false),
                 "sysadmin role checking " + type + " " + resource);
   }

   // Non-multi-tenant: every identity is in the one org, delegated root grants work as before.
   @ParameterizedTest(name = "non multi-tenant {0} {1} {2}")
   @MethodSource("nonMultiTenantCases")
   void delegatedGrantUnchangedWhenNotMultiTenant(DelegatedGrant grant, ResourceType type,
                                                  String resource)
   {
      stubIdentities();
      stubGrant(grant);
      boolean[] result = new boolean[1];
      runInTestOrg(false, false, () -> result[0] =
         mockStrategy.checkPermission(mockUser, type, resource, ResourceAction.ADMIN));
      assertTrue(result[0], grant + " grant checking " + type + " " + resource);
   }

   static Stream<Arguments> nonMultiTenantCases() {
      return Stream.of(
         Arguments.of(DelegatedGrant.ORG_NODE, ResourceType.SECURITY_USER, OWN_USER),
         Arguments.of(DelegatedGrant.USERS_ROOT, ResourceType.SECURITY_USER, OWN_USER),
         Arguments.of(DelegatedGrant.GROUPS_ROOT, ResourceType.SECURITY_GROUP, OWN_GROUP),
         Arguments.of(DelegatedGrant.ORG_SELF_GRANT, ResourceType.SECURITY_USER, OWN_USER)
      );
   }

   // Org name that equals another org's id (Bug #77061, review r1): an admin of TEST_ORG can
   // rename TEST_ORG to "otherOrg", the id of another org. A bare org key is the org id first,
   // so the name must not make "otherOrg" count as TEST_ORG.
   @ParameterizedTest(name = "org admin role {0}")
   @ValueSource(booleans = { true, false })
   void orgNamedLikeAnotherOrgIdDoesNotAliasIt(boolean orgAdminRole) {
      stubOrganizations(OTHER_ORG);
      stubOrgAdmin(orgAdminRole);

      assertFalse(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION, OTHER_ORG, false),
                  TEST_ORG + " named " + OTHER_ORG + " must not pass the id of " + OTHER_ORG);
      assertTrue(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION, TEST_ORG, false),
                 "the id of the own org still passes");
   }

   // Some callers pass the org name as a bare key (SystemAdminService role members); the name
   // of the own org, when it is no org's id, still denotes the own org.
   @ParameterizedTest(name = "org admin role {0}")
   @ValueSource(booleans = { true, false })
   void bareOrgNameKeyOfOwnOrgStillPasses(boolean orgAdminRole) {
      stubOrganizations("Org A");
      stubOrgAdmin(orgAdminRole);

      assertTrue(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION, "Org A", false),
                 "the name of the own org passes");
      assertFalse(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION, "Org B", false),
                  "the name of another org is denied");
   }

   // Org ids are case-insensitive and getCurrentOrgID() lower-cases them, while
   // getCurrentOrgID(principal) keeps the stored case (Bug #77061, review r1): same-org grants
   // and keys built from the lower-cased id must still pass.
   @Test
   void mixedCaseOrgIdOfOwnOrgStillPasses() {
      String lowerOrg = TEST_ORG.toLowerCase();
      assertNotEquals(TEST_ORG, lowerOrg, "TEST_ORG must be mixed case for this test");
      threadOrgID = lowerOrg;
      Permission admin = grantedPermission(TEST_USER, lowerOrg, ResourceAction.ADMIN, false);
      // Users root grant keyed by the lower-cased current org id
      when(mockProvider.getPermission(eq(ResourceType.SECURITY_USER),
                                      eq(new IdentityID("Users", lowerOrg))))
         .thenReturn(admin);
      // org node grant keyed by the lower-cased current org id
      when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION),
                                      eq(new IdentityID(TEST_ORG, lowerOrg))))
         .thenReturn(admin);

      assertTrue(checkDelegated(null, ResourceType.SECURITY_USER,
                                new IdentityID("Users", lowerOrg).convertToKey(), false),
                 "Users root of the own org, lower-cased id");
      assertTrue(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION, lowerOrg, false),
                 "own org, lower-cased bare id");
      assertTrue(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION,
                                new IdentityID(TEST_ORG, lowerOrg).convertToKey(), false),
                 "own org, lower-cased id in the key");
      assertFalse(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION,
                                 OTHER_ORG.toLowerCase(), false),
                  "another org is still denied");
   }

   @Test
   void mixedCaseOrgIdOfOwnOrgStillPassesForOrgAdmin() {
      threadOrgID = TEST_ORG.toLowerCase();
      stubOrgAdmin(true);

      assertTrue(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION,
                                TEST_ORG.toLowerCase(), false),
                 "org admin, own org with lower-cased bare id");
      assertTrue(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION,
                                TEST_ORG.toUpperCase(), false),
                 "org admin, own org with upper-cased bare id");
      assertFalse(checkDelegated(null, ResourceType.SECURITY_ORGANIZATION,
                                 OTHER_ORG.toUpperCase(), false),
                  "org admin, another org with upper-cased bare id");
   }

   // A direct ADMIN user grant stored on an identity or organization key of another org (as
   // the #77078 editGroup bug could write, scoped to TEST_ORG) passed the direct grant check,
   // which ran before the out-of-org gate (Bug #77061, review r2 peer finding).
   @ParameterizedTest(name = "direct grant {0} {1} -> {2}")
   @MethodSource("directGrantCrossOrgCases")
   void directGrantOnOutOfOrgTargetIsDenied(ResourceType type, String resource, boolean expected) {
      when(mockProvider.getPermission(eq(type), eq(resource), eq(TEST_ORG)))
         .thenReturn(grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ADMIN, false));

      assertEquals(expected, checkDelegated(null, type, resource, false),
                   "direct ADMIN grant on " + type + " " + resource);
   }

   static Stream<Arguments> directGrantCrossOrgCases() {
      return Stream.of(
         Arguments.of(ResourceType.SECURITY_USER, OTHER_USER, false),
         Arguments.of(ResourceType.SECURITY_USER,
                      new IdentityID("ghost", OTHER_ORG).convertToKey(), false),
         Arguments.of(ResourceType.SECURITY_GROUP, OTHER_GROUP, false),
         Arguments.of(ResourceType.SECURITY_ROLE, OTHER_ROLE, false),
         Arguments.of(ResourceType.SECURITY_ORGANIZATION, OTHER_ORG, false),
         Arguments.of(ResourceType.SECURITY_ORGANIZATION,
                      new IdentityID(OTHER_ORG, OTHER_ORG).convertToKey(), false),
         Arguments.of(ResourceType.SECURITY_USER, OWN_USER, true),
         Arguments.of(ResourceType.SECURITY_GROUP, OWN_GROUP, true),
         Arguments.of(ResourceType.SECURITY_ROLE, OWN_ROLE, true)
      );
   }

   // ─────────────────────────────────────────────────────────────────
   // Bug #77075: org-wide delegation must not reach groups that grant system administrator
   // ─────────────────────────────────────────────────────────────────

   static final String ADMINS_GROUP = new IdentityID("admins", TEST_ORG).convertToKey();
   static final String ADMINS_CHILD_GROUP = new IdentityID("adminsChild", TEST_ORG).convertToKey();
   static final String PLAIN_GROUP = new IdentityID("plain", TEST_ORG).convertToKey();

   // "admins" holds a system administrator role and "adminsChild" is a child of "admins", so
   // membership in either grants system administrator. Org node, Groups root and org self
   // grant holders, as well as org admins, got ADMIN over them (Bug #77075).
   @ParameterizedTest(name = "{0} {1} -> {2}")
   @MethodSource("adminGrantingGroupCases")
   void orgWideDelegationDoesNotReachAdminGrantingGroup(DelegatedGrant grant, String group,
                                                        boolean expected)
   {
      stubAdminGrantingGroups();
      boolean orgAdminRole = grant == null;

      if(orgAdminRole) {
         stubOrgAdmin(true);
      }

      assertEquals(expected, checkDelegated(grant, ResourceType.SECURITY_GROUP, group, false),
                   (orgAdminRole ? "org admin role" : grant + " grant") + " checking " + group);
   }

   static Stream<Arguments> adminGrantingGroupCases() {
      List<Arguments> cases = new ArrayList<>();
      // null is the org admin role, without a delegated grant
      DelegatedGrant[] grants = { null, DelegatedGrant.ORG_NODE, DelegatedGrant.GROUPS_ROOT,
                                  DelegatedGrant.GROUPS_ROOT_BFS, DelegatedGrant.ORG_SELF_GRANT };

      for(DelegatedGrant grant : grants) {
         cases.add(Arguments.of(grant, ADMINS_GROUP, false));
         cases.add(Arguments.of(grant, ADMINS_CHILD_GROUP, false));
         cases.add(Arguments.of(grant, PLAIN_GROUP, true));
      }

      return cases.stream();
   }

   // A system administrator role or a site admin still manages admin-granting groups.
   @ParameterizedTest(name = "site admin {0}, {1}")
   @MethodSource("adminGrantingGroupAdminCases")
   void sysAdminStillManagesAdminGrantingGroup(boolean siteAdmin, String group) {
      stubAdminGrantingGroups();

      if(!siteAdmin) {
         when(mockProvider.isSystemAdministratorRole(eq(new IdentityID(TEST_ROLE, TEST_ORG))))
            .thenReturn(true);
      }

      assertTrue(checkDelegated(null, ResourceType.SECURITY_GROUP, group, siteAdmin),
                 (siteAdmin ? "site admin" : "sysadmin role") + " checking " + group);
   }

   static Stream<Arguments> adminGrantingGroupAdminCases() {
      return Stream.of(
         Arguments.of(true, ADMINS_GROUP),
         Arguments.of(true, ADMINS_CHILD_GROUP),
         Arguments.of(false, ADMINS_GROUP),
         Arguments.of(false, ADMINS_CHILD_GROUP)
      );
   }

   // An explicit grant on the admin-granting group itself (made by a site admin) still applies
   // to the group and, through the group parent traversal, to its child groups.
   @Test
   void explicitGrantOnAdminGrantingGroupStillApplies() {
      stubAdminGrantingGroups();
      when(mockProvider.getPermission(eq(ResourceType.SECURITY_GROUP), eq(ADMINS_GROUP), eq(TEST_ORG)))
         .thenReturn(grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ADMIN, false));

      assertTrue(checkDelegated(null, ResourceType.SECURITY_GROUP, ADMINS_GROUP, false),
                 "explicit grant on admins");
      assertTrue(checkDelegated(null, ResourceType.SECURITY_GROUP, ADMINS_CHILD_GROUP, false),
                 "explicit grant on admins, inherited by adminsChild");
   }

   // admins (holding the sysadmin role sysRole) -> adminsChild, and plain, all in TEST_ORG
   private void stubAdminGrantingGroups() {
      IdentityID sysRole = new IdentityID("sysRole", TEST_ORG);
      when(mockProvider.isSystemAdministratorRole(eq(sysRole))).thenReturn(true);

      stubGroup(ADMINS_GROUP, new IdentityID[]{ sysRole });
      stubGroup(ADMINS_CHILD_GROUP, new IdentityID[0], "admins");
      stubGroup(PLAIN_GROUP, new IdentityID[0]);
      IdentityID admins = IdentityID.getIdentityIDFromKey(ADMINS_GROUP);
      IdentityID adminsChild = IdentityID.getIdentityIDFromKey(ADMINS_CHILD_GROUP);
      lenient().when(mockProvider.getAllGroups(any(IdentityID[].class))).thenAnswer(inv -> {
         IdentityID[] groups = inv.getArgument(0);

         if(groups.length == 1 && adminsChild.equals(groups[0])) {
            return new IdentityID[]{ adminsChild, admins };
         }

         return groups;
      });
   }

   // TEST_ORG is named ownOrgName, OTHER_ORG is named "Org B"
   private void stubOrganizations(String ownOrgName) {
      lenient().when(mockProvider.getOrganizationIDs()).thenReturn(new String[]{ TEST_ORG, OTHER_ORG });
      lenient().when(mockProvider.getOrgNameFromID(eq(TEST_ORG))).thenReturn(ownOrgName);
      lenient().when(mockProvider.getOrgNameFromID(eq(OTHER_ORG))).thenReturn("Org B");
      lenient().when(mockProvider.getOrgIdFromName(eq(ownOrgName))).thenReturn(TEST_ORG);
      lenient().when(mockProvider.getOrgIdFromName(eq("Org B"))).thenReturn(OTHER_ORG);
   }

   // the org admin role, or else the delegated ADMIN grant on the org node
   private void stubOrgAdmin(boolean orgAdminRole) {
      if(orgAdminRole) {
         when(mockProvider.isOrgAdministratorRole(eq(new IdentityID(TEST_ROLE, TEST_ORG))))
            .thenReturn(true);
      }
      else {
         stubGrant(DelegatedGrant.ORG_NODE);
      }
   }

   private boolean checkDelegated(DelegatedGrant grant, ResourceType type, String resource,
                                  boolean siteAdmin)
   {
      stubIdentities();

      if(grant != null) {
         stubGrant(grant);
      }

      boolean[] result = new boolean[1];
      runInTestOrg(siteAdmin, () -> result[0] =
         mockStrategy.checkPermission(mockUser, type, resource, ResourceAction.ADMIN));
      return result[0];
   }

   // the org id OrganizationManager.getCurrentOrgID() returns (it lower-cases the real one)
   private String threadOrgID = TEST_ORG;

   private void runInTestOrg(boolean siteAdmin, Runnable check) {
      runInTestOrg(siteAdmin, true, check);
   }

   private void runInTestOrg(boolean siteAdmin, boolean multiTenant, Runnable check) {
      try(MockedStatic<SUtil> sutilMock = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
          MockedStatic<OrganizationManager> omMock =
             Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS))
      {
         sutilMock.when(SUtil::isMultiTenant).thenReturn(multiTenant);
         sutilMock.when(() -> SUtil.isInternalUser(any())).thenReturn(false);

         OrganizationManager mockOM = mock(OrganizationManager.class);
         omMock.when(OrganizationManager::getInstance).thenReturn(mockOM);
         omMock.when(OrganizationManager::getCurrentOrgName).thenReturn(TEST_ORG);
         when(mockOM.getCurrentOrgID()).thenReturn(threadOrgID);
         when(mockOM.getCurrentOrgID(any())).thenReturn(TEST_ORG);
         when(mockOM.isSiteAdmin(any(Principal.class))).thenReturn(siteAdmin);

         check.run();
      }
   }

   // bob/grpB/roleB live in OTHER_ORG, bobA/grpA/roleA in TEST_ORG; the users are members of
   // their org's group, the groups have no parent group
   private void stubIdentities() {
      stubUser(OTHER_USER, "grpB");
      stubUser(OWN_USER, "grpA");
      stubGroup(OTHER_GROUP);
      stubGroup(OWN_GROUP);
      stubRole(OTHER_ROLE);
      stubRole(OWN_ROLE);
   }

   private void stubUser(String key, String group) {
      IdentityID id = IdentityID.getIdentityIDFromKey(key);
      User user = mock(User.class);
      lenient().when(user.getIdentityID()).thenReturn(id);
      lenient().when(user.getOrganizationID()).thenReturn(id.getOrgID());
      lenient().when(user.getGroups()).thenReturn(new String[]{ group });
      lenient().when(mockProvider.getUser(eq(id))).thenReturn(user);
      lenient().when(mockProvider.getUserGroups(eq(id))).thenReturn(new String[]{ group });
   }

   private void stubGroup(String key) {
      stubGroup(key, new IdentityID[0]);
   }

   private void stubGroup(String key, IdentityID[] roles, String... parents) {
      IdentityID id = IdentityID.getIdentityIDFromKey(key);
      Group group = mock(Group.class);
      lenient().when(group.getIdentityID()).thenReturn(id);
      lenient().when(group.getOrganizationID()).thenReturn(id.getOrgID());
      lenient().when(group.getRoles()).thenReturn(roles);
      lenient().when(group.getGroups()).thenReturn(parents);
      lenient().when(mockProvider.getGroup(eq(id))).thenReturn(group);
      lenient().when(mockProvider.getGroupParentGroups(eq(id))).thenReturn(parents);
   }

   private void stubRole(String key) {
      IdentityID id = IdentityID.getIdentityIDFromKey(key);
      Role role = mock(Role.class);
      lenient().when(role.getIdentityID()).thenReturn(id);
      lenient().when(role.getOrganizationID()).thenReturn(id.getOrgID());
      lenient().when(mockProvider.getRole(eq(id))).thenReturn(role);
   }

   private void stubGrant(DelegatedGrant grant) {
      Permission admin = grantedPermission(TEST_USER, TEST_ORG, ResourceAction.ADMIN, false);

      switch(grant) {
      case ORG_NODE:
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION),
                                         eq(new IdentityID(TEST_ORG, TEST_ORG))))
            .thenReturn(admin);
         break;
      case USERS_ROOT:
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_USER),
                                         eq(new IdentityID("Users", TEST_ORG))))
            .thenReturn(admin);
         break;
      case GROUPS_ROOT:
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_GROUP),
                                         eq(new IdentityID("Groups", TEST_ORG))))
            .thenReturn(admin);
         break;
      case GROUPS_ROOT_BFS:
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_GROUP),
                                         eq(new IdentityID("Groups", TEST_ORG).convertToKey()),
                                         eq(TEST_ORG)))
            .thenReturn(admin);
         break;
      case ORG_SELF_GRANT:
         // role grantee so the org-node user grant (org admin permission) isn't involved
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_ORGANIZATION),
                                         eq(new IdentityID(TEST_ORG, TEST_ORG)), eq(TEST_ORG)))
            .thenReturn(roleGrantedPermission(TEST_ROLE, TEST_ORG, ResourceAction.ADMIN, false));
         break;
      case USER_WILDCARD:
         when(mockProvider.getPermission(eq(ResourceType.SECURITY_USER), eq(TEST_ORG)))
            .thenReturn(admin);
         break;
      }
   }

   // ─────────────────────────────────────────────────────────────────
   // Permission builder helpers
   // ─────────────────────────────────────────────────────────────────

   /**
    * Builds a Permission with a user grant.
    * orgEdited=true causes the hierarchical loop to stop at this permission (hasOrgEditedGrantAll check).
    */
   private static Permission grantedPermission(String user, String orgId,
                                               ResourceAction action, boolean orgEdited)
   {
      Permission perm = new Permission();
      perm.setUserGrantsForOrg(action, Set.of(user), orgId);

      if(orgEdited) {
         perm.setOrgEditedGrantAll(Map.of(orgId, true));
      }

      return perm;
   }

   /**
    * Builds a Permission with a role grant.
    * orgEdited=true causes the hierarchical loop to stop at this permission.
    */
   private static Permission roleGrantedPermission(String role, String orgId,
                                                   ResourceAction action, boolean orgEdited)
   {
      Permission perm = new Permission();
      perm.setRoleGrantsForOrg(action, Set.of(role), orgId);

      if(orgEdited) {
         perm.setOrgEditedGrantAll(Map.of(orgId, true));
      }

      return perm;
   }

   // Bug #81497, a resource with no mapped type (null) must be refused, not throw an NPE
   @Test
   void nullResourceType_doesNotThrow_andIsDenied() {
      assertDoesNotThrow(() -> assertFalse(
         mockStrategy.checkPermission(mockUser, null, "My Dashboards", ResourceAction.DELETE)));
   }
}
