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

import inetsoft.sree.internal.SUtil;
import inetsoft.test.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.internal.stubbing.defaultanswers.ReturnsMoreEmptyValues;
import org.mockito.stubbing.Answer;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Org-admin permission checks run against a real {@link AuthenticationChain} that contains a
 * provider whose getUser() always throws (Bug #79268), with the identity lookups resolved over
 * the whole chain (Bug #76874).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OrgAdminCheckWithFailingProviderTest {
   private static final String ORG = "testOrg";
   private static final IdentityID CALLER = new IdentityID("orgAdminUser", ORG);
   private static final IdentityID CALLER_ROLE = new IdentityID("orgAdminRole", ORG);
   private static final IdentityID MEMBER = new IdentityID("member", ORG);
   private static final IdentityID SYS_ADMIN = new IdentityID("siteAdmin", ORG);
   private static final IdentityID SYS_ADMIN_ROLE = new IdentityID("Administrator", null);

   private MockedStatic<SUtil> sutil;
   private MockedStatic<OrganizationManager> orgManager;

   @BeforeEach
   void setUp() {
      sutil = Mockito.mockStatic(SUtil.class, Mockito.CALLS_REAL_METHODS);
      sutil.when(SUtil::isMultiTenant).thenReturn(false);
      // the caller is an internal principal, as after every password login. The current org
      // admin check doesn't depend on it, but code that pinned such callers to the provider
      // holding them (before Bug #76874) does, so the cases below keep failing against it
      sutil.when(() -> SUtil.isInternalUser(any())).thenReturn(true);

      orgManager = Mockito.mockStatic(OrganizationManager.class, Mockito.CALLS_REAL_METHODS);
      OrganizationManager om = mock(OrganizationManager.class);
      orgManager.when(OrganizationManager::getInstance).thenReturn(om);
      orgManager.when(OrganizationManager::getCurrentOrgName).thenReturn(ORG);
      when(om.getCurrentOrgID()).thenReturn(ORG);
      when(om.getCurrentOrgID(any())).thenReturn(ORG);
      when(om.isSiteAdmin(any(Principal.class))).thenReturn(false);
   }

   @AfterEach
   void tearDown() {
      orgManager.close();
      sutil.close();
   }

   // Bug #79268: a provider that fails the lookup ahead of the caller's provider must not abort
   // the org admin check
   @Test
   void orgAdminAdminsMemberWhenFailingProviderPrecedesTheCallersProvider() {
      AuthenticationProvider failing = failingProvider();
      DefaultCheckPermissionStrategy strategy = strategyOver(failing, ownerProvider(true));

      assertTrue(strategy.checkPermission(caller(), ResourceType.SECURITY_USER,
                                          MEMBER.convertToKey(), ResourceAction.ADMIN));
      // the failing provider was really consulted on this path
      verify(failing, atLeastOnce()).getUser(any());
   }

   // ordering control for the case above: behind the caller's provider, the failing provider is
   // never asked
   @Test
   void orgAdminAdminsMemberWhenFailingProviderFollowsTheCallersProvider() {
      AuthenticationProvider failing = failingProvider();
      DefaultCheckPermissionStrategy strategy = strategyOver(ownerProvider(true), failing);

      assertTrue(strategy.checkPermission(caller(), ResourceType.SECURITY_USER,
                                          MEMBER.convertToKey(), ResourceAction.ADMIN));
      verify(failing, never()).getUser(any());
   }

   // Bug #76874: the caller's org admin role is defined and flagged only in a provider other than
   // the one holding the caller's user record. The org admin check must resolve the role over the
   // whole chain, also with a failing provider ahead of both (Bug #79268)
   @Test
   void orgAdminRoleOfAnotherProviderIsRecognizedWithFailingProviderAhead() {
      DefaultCheckPermissionStrategy strategy =
         strategyOver(failingProvider(), ownerProvider(false), adminRoleProvider());

      assertTrue(strategy.checkPermission(caller(), ResourceType.SECURITY_USER,
                                          MEMBER.convertToKey(), ResourceAction.ADMIN));
   }

   // Bug #77347 guard with a failing provider in the chain: a user that grants system
   // administrator stays reserved to system/site admins, wherever the failing provider sits
   @Test
   void systemAdminTargetStaysDeniedWithFailingProviderBehindTheCallersProvider() {
      DefaultCheckPermissionStrategy strategy =
         strategyOver(ownerProvider(true), failingProvider(), sysAdminProvider());

      assertFalse(strategy.checkPermission(caller(), ResourceType.SECURITY_USER,
                                           SYS_ADMIN.convertToKey(), ResourceAction.ADMIN));
   }

   // Bug #77347 guard, failing provider ahead of every other provider
   @Test
   void systemAdminTargetStaysDeniedWithFailingProviderAhead() {
      DefaultCheckPermissionStrategy strategy =
         strategyOver(failingProvider(), ownerProvider(true), sysAdminProvider());

      assertFalse(strategy.checkPermission(caller(), ResourceType.SECURITY_USER,
                                           SYS_ADMIN.convertToKey(), ResourceAction.ADMIN));
   }

   // Bug #79268: the org admin role is still recognized for a root node behind a failing provider
   @Test
   void orgAdminRoleIsRecognizedWhenFailingProviderPrecedesIt() {
      DefaultCheckPermissionStrategy strategy =
         strategyOver(failingProvider(), ownerProvider(true));

      assertTrue(strategy.checkPermission(caller(), ResourceType.SECURITY_GROUP,
                                          new IdentityID("Groups", ORG).convertToKey(),
                                          ResourceAction.ADMIN));
   }

   private static SRPrincipal caller() {
      return new SRPrincipal(CALLER, new IdentityID[]{ CALLER_ROLE }, new String[0], ORG,
                             Tool.getSecureRandom().nextLong());
   }

   // holds the caller and an ordinary org member, and the caller's org admin role if asked
   private static AuthenticationProvider ownerProvider(boolean holdsAdminRole) {
      AuthenticationProvider p = provider("OrgAdminCheckTest-owner");
      User callerUser = user(CALLER, new IdentityID[]{ CALLER_ROLE });
      User member = user(MEMBER, new IdentityID[0]);
      doReturn(callerUser).when(p).getUser(CALLER);
      doReturn(member).when(p).getUser(MEMBER);
      doReturn(new IdentityID[]{ CALLER_ROLE }).when(p).getRoles(CALLER);

      if(holdsAdminRole) {
         defineOrgAdminRole(p);
      }

      return p;
   }

   // defines and flags the caller's org admin role, and holds no user
   private static AuthenticationProvider adminRoleProvider() {
      AuthenticationProvider p = provider("OrgAdminCheckTest-roles");
      defineOrgAdminRole(p);
      return p;
   }

   private static void defineOrgAdminRole(AuthenticationProvider p) {
      doReturn(new Role(CALLER_ROLE)).when(p).getRole(CALLER_ROLE);
      doReturn(true).when(p).isOrgAdministratorRole(CALLER_ROLE);
   }

   // holds a system administrator of the caller's org
   private static AuthenticationProvider sysAdminProvider() {
      AuthenticationProvider p = provider("OrgAdminCheckTest-sysadmin");
      User admin = user(SYS_ADMIN, new IdentityID[]{ SYS_ADMIN_ROLE });
      doReturn(admin).when(p).getUser(SYS_ADMIN);
      doReturn(new IdentityID[]{ SYS_ADMIN_ROLE }).when(p).getRoles(SYS_ADMIN);
      doReturn(new Role(SYS_ADMIN_ROLE)).when(p).getRole(SYS_ADMIN_ROLE);
      return p;
   }

   // a third-party provider with a bug: every user lookup throws
   private static AuthenticationProvider failingProvider() {
      AuthenticationProvider p = provider("OrgAdminCheckTest-failing");
      doThrow(new RuntimeException("provider down")).when(p).getUser(any());
      return p;
   }

   private static User user(IdentityID id, IdentityID[] roles) {
      User user = mock(User.class);
      when(user.getIdentityID()).thenReturn(id);
      when(user.getName()).thenReturn(id.name);
      when(user.getOrganizationID()).thenReturn(id.orgID);
      when(user.getGroups()).thenReturn(new String[0]);
      when(user.getRoles()).thenReturn(roles);
      return user;
   }

   // interface default methods run for real, everything else answers empty
   private static AuthenticationProvider provider(String name) {
      ReturnsMoreEmptyValues empty = new ReturnsMoreEmptyValues();
      AuthenticationProvider p = mock(AuthenticationProvider.class, (Answer<Object>) inv ->
         inv.getMethod().isDefault() ? inv.callRealMethod() : empty.answer(inv));
      doReturn(name).when(p).getProviderName();
      return p;
   }

   private static DefaultCheckPermissionStrategy strategyOver(AuthenticationProvider... providers) {
      AuthenticationChain chain = new AuthenticationChain() {
         @Override
         void initialize() {
         }
      };
      chain.getProviderList().addAll(List.of(providers));

      // authentication calls go to the chain, authorization calls answer empty (no grants)
      ReturnsMoreEmptyValues empty = new ReturnsMoreEmptyValues();
      SecurityProvider security = mock(SecurityProvider.class, (Answer<Object>) inv -> {
         Method m = inv.getMethod();

         if("getAuthenticationProvider".equals(m.getName())) {
            return chain;
         }

         Method target;

         try {
            target = AuthenticationChain.class.getMethod(m.getName(), m.getParameterTypes());
         }
         catch(NoSuchMethodException e) {
            return empty.answer(inv);
         }

         if(!AuthenticationProvider.class.isAssignableFrom(target.getDeclaringClass()) &&
            !target.getDeclaringClass().isAssignableFrom(AuthenticationProvider.class))
         {
            return empty.answer(inv);
         }

         try {
            return target.invoke(chain, inv.getArguments());
         }
         catch(InvocationTargetException e) {
            throw e.getCause();
         }
      });

      return new DefaultCheckPermissionStrategy(security);
   }
}
