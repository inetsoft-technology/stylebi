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

/**
 * Notified when the login of a browser session ends, so that anything issued to that session
 * can stop working with it.
 */
public interface SessionLogoutListener {
   /**
    * Called when a principal that is a registered login is logged out.
    *
    * @param principal the principal that was logged out.
    * @param sessionId the id of the browser session of the principal's client info.
    */
   void sessionLoggedOut(SRPrincipal principal, String sessionId);

   /**
    * The default used when no bean is available.
    */
   SessionLogoutListener DEFAULT = new DefaultSessionLogoutListener();

   /**
    * Gets the listener bean, or the default listener when no bean is available.
    */
   static SessionLogoutListener get() {
      SessionLogoutListener bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(SessionLogoutListener.class);
      return bean != null ? bean : DEFAULT;
   }
}
