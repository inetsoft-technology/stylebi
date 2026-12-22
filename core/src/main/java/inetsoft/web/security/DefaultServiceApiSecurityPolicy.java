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

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.Collections;
import java.util.Set;

/**
 * The default service API security policy: there is no service API.
 */
@Component
public class DefaultServiceApiSecurityPolicy implements ServiceApiSecurityPolicy {
   @Override
   public boolean isServiceApiRequest(HttpServletRequest request) {
      return false;
   }

   @Override
   public Set<String> getApiPaths() {
      return Collections.emptySet();
   }

   @Override
   public String getAuthCookieName() {
      return null;
   }

   @Override
   public Set<String> getPublicPaths() {
      return Collections.emptySet();
   }

   @Override
   public Principal getVerifiedPrincipal(HttpServletRequest request) {
      return null;
   }
}
