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
package inetsoft.web.admin.security.user;

import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.sree.security.support.SecurityTestDataBuilder;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.test.*;
import inetsoft.util.ThreadContext;
import inetsoft.sree.security.AuthenticationService;
import inetsoft.web.security.BasicAuthenticationFilter;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Constructor;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85755: one user that a provider can't read must not fail the anonymous check, the user
 * tree or the login-as list. Unlike the Bug #79268 tests, the provider here lists its users.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class UnreadableListedUserTest {
   private static final String ORG = "unreadorg";
   private static final String PW = "Adm1nPassw0rd!";

   /** How the lookup of one user fails. */
   enum Failure { NONE, GET_USER_THROWS, GET_USER_NULL, GET_ROLES_THROWS }

   private SecurityTestDataBuilder builder;
   private MockedStatic<SUtil> sutil;
   private List<AuthenticationProvider> originalProviders;
   private ListingProvider custom;
   private Principal oldPrincipal;
   private Principal oldContextPrincipal;

   @BeforeEach
   void setUp() throws Exception {
      oldPrincipal = ThreadContext.getPrincipal();
      oldContextPrincipal = ThreadContext.getContextPrincipal();
      sutil = mockStatic(SUtil.class, CALLS_REAL_METHODS);
      sutil.when(SUtil::isMultiTenant).thenReturn(true);
      sutil.when(() -> SUtil.setAdditionalDatasource(any())).thenAnswer(i -> null);

      String host = Organization.getDefaultOrganizationID();
      builder = SecurityTestDataBuilder.create()
         .addOrg(ORG, ORG)
         .addUser("siteadm", host, PW)
         .addSysAdminRole("Sys", host)
         .addUserToRole("siteadm", "Sys", host)
         .addUser("orgadm", ORG, PW)
         .addOrgAdminRole("OrgAdm", ORG)
         .addUserToRole("orgadm", "OrgAdm", ORG)
         .setup();

      originalProviders = new ArrayList<>(chain().getProviders());
      custom = new ListingProvider();
      custom.setProviderName("listing");
      ReflectionTestUtils.invokeMethod(
         chain(), "setProviderList", List.of(originalProviders.get(0), custom));
   }

   @AfterEach
   void tearDown() throws Exception {
      try {
         if(originalProviders != null) {
            ReflectionTestUtils.invokeMethod(chain(), "setProviderList", originalProviders);
         }

         if(builder != null) {
            builder.teardown();
         }
      }
      finally {
         ThreadContext.setPrincipal(oldPrincipal);
         ThreadContext.setContextPrincipal(oldContextPrincipal);
         sutil.close();
      }
   }

   @ParameterizedTest
   @EnumSource(Failure.class)
   void anotherUsersFailureDoesNotHideTheAnonymousUser(Failure failure) {
      custom.fail("broken", failure);
      assertTrue(chain().containsAnonymousUser(ORG));
   }

   @ParameterizedTest
   @EnumSource(value = Failure.class, names = { "GET_USER_THROWS", "GET_USER_NULL" })
   void unreadableAnonymousUserGivesNoGuestAccess(Failure failure) {
      custom.fail("anonymous", failure);
      assertFalse(chain().containsAnonymousUser(ORG));
   }

   @ParameterizedTest
   @EnumSource(Failure.class)
   void groupMemberMapLeavesOutUnreadableUser(Failure failure) {
      custom.fail("broken", failure);
      List<String> members = custom.createGroupMemberMap(ORG).get("g1").stream()
         .map(i -> i.getIdentityID().name)
         .toList();

      assertTrue(members.contains("good"), members.toString());
      assertEquals(failure == Failure.NONE || failure == Failure.GET_ROLES_THROWS,
                   members.contains("broken"), members.toString());
   }

   @ParameterizedTest
   @EnumSource(Failure.class)
   void organizationTreeListsOtherUsersForOrgAdmin(Failure failure) throws Exception {
      SRPrincipal principal = signIn("orgadm", ORG);
      custom.fail("broken", failure);
      List<String> labels = organizationTree(principal);

      assertTrue(labels.contains("good"), labels.toString());
      assertEquals(failure == Failure.NONE, labels.contains("broken"), labels.toString());
   }

   @ParameterizedTest
   @EnumSource(Failure.class)
   void organizationTreeListsOtherUsersForSiteAdmin(Failure failure) throws Exception {
      SRPrincipal principal = signIn("siteadm", Organization.getDefaultOrganizationID());
      principal.setProperty("curr_org_id", ORG);
      custom.fail("broken", failure);
      List<String> labels = organizationTree(principal);

      assertTrue(labels.contains("good"), labels.toString());
   }

   @ParameterizedTest
   @EnumSource(Failure.class)
   void userAndGroupRootsListOtherUsers(Failure failure) throws Exception {
      SRPrincipal principal = signIn("siteadm", Organization.getDefaultOrganizationID());
      principal.setProperty("curr_org_id", ORG);
      custom.fail("broken", failure);
      UserTreeService service = service();

      for(boolean multiTenant : new boolean[] { true, false }) {
         List<String> users = labels(
            service.getUserRoot(chain(), principal, multiTenant, ORG, ORG), new ArrayList<>());
         assertTrue(users.contains("good"), users.toString());

         List<String> groups = labels(
            service.getGroupRoot(chain(), principal, multiTenant, ORG), new ArrayList<>());
         assertTrue(groups.contains("good"), groups.toString());
      }
   }

   @ParameterizedTest
   @EnumSource(Failure.class)
   void loginAsListOffersOtherUsersOnly(Failure failure) {
      SRPrincipal principal = signIn("siteadm", Organization.getDefaultOrganizationID());
      custom.fail("broken", failure);
      BasicAuthenticationFilter filter = new BasicAuthenticationFilter(
         mock(SessionLicenseServiceProvider.class), mock(AuthenticationService.class));
      List<?> users = ReflectionTestUtils.invokeMethod(
         filter, "getLoginAsUsers", principal, SecurityEngine.getSecurity().getSecurityProvider(), ORG);
      String result = String.valueOf(users);

      assertTrue(result.contains("good"), result);

      if(failure == Failure.GET_USER_THROWS || failure == Failure.GET_ROLES_THROWS) {
         assertFalse(result.contains("broken"), result);
      }
   }

   private SRPrincipal signIn(String user, String orgId) {
      SRPrincipal principal = builder.principalOf(user, orgId);
      ThreadContext.setPrincipal(principal);
      ThreadContext.setContextPrincipal(principal);
      return principal;
   }

   private static AuthenticationChain chain() {
      return (AuthenticationChain)
         SecurityEngine.getSecurity().getSecurityProvider().getAuthenticationProvider();
   }

   private static UserTreeService service() throws Exception {
      Constructor<?> constructor = UserTreeService.class.getConstructors()[0];
      Object[] args = Arrays.stream(constructor.getParameterTypes())
         .map(t -> t == SecurityEngine.class ? SecurityEngine.getSecurity() : mock(t))
         .toArray();
      return (UserTreeService) constructor.newInstance(args);
   }

   private static List<String> organizationTree(SRPrincipal principal) throws Exception {
      Iterable<SecurityTreeNode> nodes = ReflectionTestUtils.invokeMethod(
         service(), "getOrgNodeChildren", ORG, ORG, false, chain(), principal, false);
      List<String> labels = new ArrayList<>();
      nodes.forEach(node -> labels(node, labels));
      return labels;
   }

   private static List<String> labels(SecurityTreeNode node, List<String> labels) {
      labels.add(node.label());
      node.children().forEach(child -> labels(child, labels));
      return labels;
   }

   /** Lists three users of one group, and can fail the lookup of any one of them. */
   private static final class ListingProvider extends AbstractAuthenticationProvider {
      ListingProvider() {
         for(String name : new String[] { "broken", "good", "anonymous" }) {
            IdentityID id = new IdentityID(name, ORG);
            users.put(id, new FSUser(
               id, new String[0], new String[] { "g1" }, new IdentityID[0], null, PW));
         }
      }

      void fail(String user, Failure failure) {
         this.failingUser = user;
         this.failure = failure;
      }

      @Override
      public IdentityID[] getUsers() {
         return users.keySet().toArray(new IdentityID[0]);
      }

      @Override
      public User getUser(IdentityID id) {
         if(id.name.equals(failingUser)) {
            if(failure == Failure.GET_USER_THROWS) {
               throw new IllegalStateException("can't read user");
            }

            if(failure == Failure.GET_USER_NULL) {
               return null;
            }
         }

         return users.get(id);
      }

      @Override
      public IdentityID[] getRoles(IdentityID id) {
         if(id.name.equals(failingUser) && failure == Failure.GET_ROLES_THROWS) {
            throw new IllegalStateException("can't read roles");
         }

         return new IdentityID[0];
      }

      @Override
      public boolean authenticate(IdentityID id, Object credential) {
         return false;
      }

      @Override
      public String[] getOrganizationIDs() {
         return new String[] { ORG };
      }

      @Override
      public String[] getOrganizationNames() {
         return new String[] { ORG };
      }

      @Override
      public Organization getOrganization(String id) {
         return ORG.equals(id) ? new Organization(ORG) : null;
      }

      @Override
      public String getOrgIdFromName(String name) {
         return ORG.equals(name) ? ORG : null;
      }

      @Override
      public String getOrgNameFromID(String id) {
         return ORG.equals(id) ? ORG : null;
      }

      @Override
      public Role getRole(IdentityID id) {
         return null;
      }

      @Override
      public IdentityID[] getRoles() {
         return new IdentityID[0];
      }

      @Override
      public IdentityID[] getGroups() {
         return new IdentityID[] { new IdentityID("g1", ORG) };
      }

      @Override
      public Group getGroup(IdentityID id) {
         return "g1".equals(id.name) ?
            new FSGroup(new IdentityID("g1", ORG), null, new String[0], new IdentityID[0]) : null;
      }

      @Override
      public String[] getUserGroups(IdentityID id) {
         return new String[] { "g1" };
      }

      @Override
      public void tearDown() {
      }

      private final Map<IdentityID, User> users = new LinkedHashMap<>();
      private String failingUser;
      private Failure failure = Failure.NONE;
   }
}
