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

package inetsoft.web.security;

import inetsoft.sree.ClientInfo;
import inetsoft.sree.security.*;
import inetsoft.sree.web.SessionLicenseManager;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Ends the open sessions of users that the directory reports as disabled. Disabling an account in
 * an external directory raises no event in the application, so the sessions are checked
 * periodically.
 */
@Component
@Lazy(false) // the component scan is lazy, which would leave the schedule unregistered
public class DirectoryDisabledSessionSweeper {
   public DirectoryDisabledSessionSweeper(SecurityEngine securityEngine,
                                          SessionLicenseServiceProvider sessionLicenseServiceProvider,
                                          AuthenticationService authenticationService)
   {
      this.securityEngine = securityEngine;
      this.sessionLicenseServiceProvider = sessionLicenseServiceProvider;
      this.authenticationService = authenticationService;
   }

   @Scheduled(initialDelay = 60000L, fixedDelay = 60000L)
   public void sweep() {
      try {
         if(!securityEngine.isSecurityEnabled()) {
            return;
         }

         SecurityProvider provider = securityEngine.getSecurityProvider();

         if(provider == null || provider.isVirtual()) {
            return;
         }

         for(SRPrincipal principal : getSessionPrincipals()) {
            try {
               logoutIfDisabled(provider, principal);
            }
            catch(Exception e) {
               LOG.warn("Failed to check if user {} is disabled", principal.getName(), e);
            }
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to end the sessions of disabled users", e);
      }
   }

   private Set<SRPrincipal> getSessionPrincipals() {
      SessionLicenseManager sessionLicenseManager =
         sessionLicenseServiceProvider.getSessionLicenseManager();
      Set<SRPrincipal> principals = new LinkedHashSet<>();

      if(sessionLicenseManager != null) {
         principals.addAll(sessionLicenseManager.getActiveSessions());
      }

      // the logged in users of every cluster node
      List<SRPrincipal> active = securityEngine.getActivePrincipalList();

      if(active != null) {
         principals.addAll(active);
      }

      return principals;
   }

   private void logoutIfDisabled(SecurityProvider provider, SRPrincipal principal) {
      // every password login is marked as internal, so that mark must not exclude a principal
      IdentityID user = principal.getIdentityID();

      if(user == null || ClientInfo.ANONYMOUS.equals(user.getName()) ||
         "true".equals(principal.getProperty("virtual")) ||
         !provider.isDirectoryDisabled(user))
      {
         return;
      }

      ClientInfo client = principal.getUser();
      LOG.info("Logging out user {}, the account is disabled in the directory", user.getName());
      authenticationService.logout(
         principal, client == null ? null : client.getIPAddress(),
         "Account disabled in the directory", true);
   }

   private final SecurityEngine securityEngine;
   private final SessionLicenseServiceProvider sessionLicenseServiceProvider;
   private final AuthenticationService authenticationService;

   private static final Logger LOG =
      LoggerFactory.getLogger(DirectoryDisabledSessionSweeper.class);
}
