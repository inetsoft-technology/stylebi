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
import inetsoft.web.portal.model.PortalCreationPermisisons;
import jakarta.servlet.http.HttpServletRequest;

import java.security.Principal;
import java.util.Map;

/**
 * Adds properties to the portal model that the portal page reads for a user.
 */
public interface PortalEntryExtension {
   /**
    * Gets the extra properties of the portal model for a user.
    *
    * @param principal           the user.
    * @param request             the portal request.
    * @param creationPermissions the user's permissions to create assets in the portal.
    *
    * @return the properties by name, never null. A value may be null.
    *
    * @throws SecurityException if a permission check fails.
    */
   Map<String, Object> getPortalModelProperties(Principal principal, HttpServletRequest request,
                                                PortalCreationPermisisons creationPermissions)
      throws SecurityException;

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
