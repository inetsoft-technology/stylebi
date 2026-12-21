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

import java.util.List;
import java.util.Set;

/**
 * Supplies the permissions of type {@link ResourceType#EXTENSION_PERMISSION}: their names, which
 * of them are allowed by default, how they are shown in the action permission tree and the name
 * under which they are stored.
 */
public interface ExtensionPermissionCatalog {
   /**
    * Gets the names of the extension permissions, in display order.
    *
    * @return the permission names.
    */
   List<String> getPermissionNames();

   /**
    * Determines if an extension permission is allowed while no permission is defined on it.
    *
    * @param permission the permission name.
    *
    * @return {@code true} if the permission is allowed by default.
    */
   boolean isDefaultAllow(String permission);

   /**
    * Gets the label of the action permission tree node that holds the extension permissions.
    *
    * @return the label, or {@code null} to show no node.
    */
   String getTreeLabel();

   /**
    * Gets the type name under which extension permissions are stored.
    *
    * @return the storage type name, or {@code null} to use the enum constant name.
    */
   String getStorageTypeName();

   /**
    * Gets the display name of an extension permission in the action permission tree.
    *
    * @param permission the permission name.
    *
    * @return the display name, which is looked up in the catalog of the viewer's language, or
    *         the permission name itself when it has no display name.
    */
   default String getPermissionLabel(String permission) {
      return permission;
   }

   /**
    * Gets the extension permissions that are global, which an organization administrator cannot
    * administer.
    *
    * @return the global permission names.
    */
   Set<String> getGlobalOnlyPermissions();

   /**
    * The default used when no bean is available.
    */
   ExtensionPermissionCatalog DEFAULT = new DefaultExtensionPermissionCatalog();

   /**
    * Gets the catalog bean, or the default catalog when no bean is available.
    */
   static ExtensionPermissionCatalog get() {
      ExtensionPermissionCatalog bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(ExtensionPermissionCatalog.class);
      return bean != null ? bean : DEFAULT;
   }
}
