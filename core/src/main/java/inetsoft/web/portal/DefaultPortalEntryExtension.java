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

import inetsoft.web.portal.model.PortalCreationPermisisons;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.Map;

/**
 * The default portal entry extension: it adds no properties to the portal model.
 */
@Component
public class DefaultPortalEntryExtension implements PortalEntryExtension {
   @Override
   public Map<String, Object> getPortalModelProperties(Principal principal,
                                                       HttpServletRequest request,
                                                       PortalCreationPermisisons creationPermissions)
   {
      return Map.of();
   }
}
