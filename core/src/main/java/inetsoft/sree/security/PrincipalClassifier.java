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

import inetsoft.util.ConfigurationContext;

import java.security.Principal;

/**
 * Classifies principals that were not created by an interactive login.
 */
public interface PrincipalClassifier {
   /**
    * Determines if a principal was authenticated by a service token for a service API request.
    * Such a principal counts as logged in without being registered as a login. It grants no
    * permission: every permission check evaluates the principal's real roles, groups and
    * organization.
    *
    * @param principal the principal to check.
    *
    * @return {@code true} if the principal is a service principal.
    */
   boolean isServicePrincipal(Principal principal);

   /**
    * Determines if a principal acts for another session of the same user, so that it may act on
    * a runtime sheet owned by that session.
    *
    * @param principal the principal to check.
    *
    * @return {@code true} if the principal is a delegated session.
    */
   boolean isDelegatedSession(Principal principal);

   /**
    * The default used when no bean is available.
    */
   PrincipalClassifier DEFAULT = new DefaultPrincipalClassifier();

   /**
    * Gets the classifier bean, or the default classifier when no bean is available.
    */
   static PrincipalClassifier get() {
      PrincipalClassifier bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(PrincipalClassifier.class);
      return bean != null ? bean : DEFAULT;
   }
}
