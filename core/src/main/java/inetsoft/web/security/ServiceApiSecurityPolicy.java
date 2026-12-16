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

import inetsoft.util.ConfigurationContext;
import jakarta.servlet.http.HttpServletRequest;

import java.security.Principal;
import java.util.Set;

/**
 * Describes the service API: the requests that are authenticated by a service token instead of
 * an interactive login.
 */
public interface ServiceApiSecurityPolicy {
   /**
    * Determines if a request is a service API request, for which a service principal stored in
    * the session may be used.
    *
    * @param request the HTTP request.
    *
    * @return {@code true} if the request is a service API request.
    */
   boolean isServiceApiRequest(HttpServletRequest request);

   /**
    * Gets the context-relative path patterns of the service API. These requests use token
    * authentication, so they are exempt from CSRF protection.
    *
    * @return the path patterns.
    */
   Set<String> getApiPaths();

   /**
    * Gets the name of the cookie that is set by a service login.
    *
    * @return the cookie name, or {@code null} if there is none.
    */
   String getAuthCookieName();

   /**
    * Gets the context-relative path patterns of service endpoints that do not require
    * authentication.
    *
    * @return the path patterns.
    */
   Set<String> getPublicPaths();

   /**
    * Gets the principal that was verified from a service token for the current request. It is
    * request-scoped and never stored in a browser's session.
    *
    * @param request the HTTP request.
    *
    * @return the verified principal, or {@code null} if there is none.
    */
   Principal getVerifiedPrincipal(HttpServletRequest request);

   /**
    * The default used when no bean is available.
    */
   ServiceApiSecurityPolicy DEFAULT = new DefaultServiceApiSecurityPolicy();

   /**
    * Gets the policy bean, or the default policy when no bean is available.
    */
   static ServiceApiSecurityPolicy get() {
      ServiceApiSecurityPolicy bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(ServiceApiSecurityPolicy.class);
      return bean != null ? bean : DEFAULT;
   }
}
