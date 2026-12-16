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
package inetsoft.web.security;

import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.web.admin.security.SSOSettingsService;
import inetsoft.web.admin.security.SSOType;
import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Filter that invalidates the session if the request principal object is not the
 * same as the active user
 */
@Component
public class InvalidateSessionFilter extends AbstractSecurityFilter {
   public InvalidateSessionFilter(SessionLicenseServiceProvider sessionLicenseServiceProvider,
                                  AuthenticationService authenticationService)
   {
      super(sessionLicenseServiceProvider, authenticationService);
   }

   @Override
   public void doFilter(ServletRequest request, ServletResponse response,
                        FilterChain chain) throws IOException, ServletException
   {
      HttpServletRequest httpRequest = (HttpServletRequest) request;
      HttpSession session = httpRequest.getSession(false);

      if(session != null && !isPublicResource(httpRequest) &&
         !isPublicApi(httpRequest))
      {
         SRPrincipal principal = (SRPrincipal) SUtil.getPrincipal(httpRequest);

         // Only a service principal built by the service token authentication filter from a
         // verified token is exempt. This filter runs before that one, so a request-level hint
         // (the service auth cookie or a service API path) proves nothing about the session
         // principal and must not switch the active-user check off for an ordinary browser
         // session. The registry check below does not fit a service principal (it is never
         // registered by a login); a service principal in the session is instead re-verified by
         // the service token authentication filter before it is served without a Bearer
         // (bug #83509).
         if(principal != null && !PrincipalClassifier.get().isServicePrincipal(principal)) {
            if(isSecurityEnabled()) {
               SecurityEngine securityEngine = getSecurityEngine();

               if(securityEngine != null) {
                  // Skip stale-principal check on logout/sessionexpired requests so that
                  // LogoutFilter can still read the session principal to determine the
                  // correct redirect URL (guest → login page vs. authenticated → portal).
                  boolean isLogout = isPageRequested(LogoutFilter.LOGOUT_URI, httpRequest) ||
                     isPageRequested(LogoutFilter.EXPIRED_URI, httpRequest);

                  if(!isLogout && !securityEngine.isActiveUser(principal)) {
                     session.invalidate();
                  }
               }
            }

            if(isApp(httpRequest) && !SUtil.isEMPrincipal(httpRequest) && principal.getProperty("curr_org_id") != null) {
               principal.setProperty("curr_org_id", null);
            }
         }
      }

      chain.doFilter(request, response);
   }

   @Autowired
   public void setSsoService(SSOSettingsService ssoService) {
      this.ssoService = ssoService;
   }

   private boolean isSSO() {
      return ssoService != null && ssoService.getActiveFilterType() != SSOType.NONE;
   }

   private SSOSettingsService ssoService;
}
