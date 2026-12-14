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
package inetsoft.web.portal;

import inetsoft.sree.security.SecurityException;
import inetsoft.util.ConfigurationContext;
import jakarta.servlet.http.HttpServletRequest;

import java.security.Principal;

/**
 * Decides whether the portal shows the entry button that opens an external portal in a new
 * browser tab, and where that tab points.
 */
public interface PortalEntryExtension {
   /**
    * Determines if the entry button is shown to a user: the entry is configured and the user
    * holds the permission to use it.
    *
    * @param principal the user.
    *
    * @return true if the button is shown.
    *
    * @throws SecurityException if the permission check fails.
    */
   boolean isVisible(Principal principal) throws SecurityException;

   /**
    * Gets the address the entry button opens for a portal request.
    *
    * @param request the portal request.
    *
    * @return the address, or null when there is none.
    */
   String getUrl(HttpServletRequest request);

   /**
    * The default used when no bean is available.
    */
   PortalEntryExtension DEFAULT = new DefaultPortalEntryExtension();

   /**
    * Gets the extension bean, or the default extension when no bean is available.
    */
   static PortalEntryExtension get() {
      PortalEntryExtension bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(PortalEntryExtension.class);
      return bean != null ? bean : DEFAULT;
   }
}
