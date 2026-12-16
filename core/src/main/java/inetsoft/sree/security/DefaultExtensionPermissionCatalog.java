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

import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * The default extension permission catalog: there are no extension permissions.
 */
@Component
public class DefaultExtensionPermissionCatalog implements ExtensionPermissionCatalog {
   @Override
   public List<String> getPermissionNames() {
      return Collections.emptyList();
   }

   @Override
   public boolean isDefaultAllow(String permission) {
      return false;
   }

   @Override
   public String getTreeLabel() {
      return null;
   }

   @Override
   public String getStorageTypeName() {
      return null;
   }

   @Override
   public Set<String> getGlobalOnlyPermissions() {
      return Collections.emptySet();
   }
}
