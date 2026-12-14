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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Without a catalog bean, {@link ExtensionPermissionCatalog#get()} returns the community default,
 * which defines no extension permission at all.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ExtensionPermissionCatalogDefaultTest {
   @Test
   void getReturnsTheDefaultCatalogWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultExtensionPermissionCatalog.class, ExtensionPermissionCatalog.get());
   }

   @Test
   void defaultCatalogDefinesNoPermission() {
      ExtensionPermissionCatalog catalog = ExtensionPermissionCatalog.get();

      assertTrue(catalog.getPermissionNames().isEmpty());
      assertFalse(catalog.isDefaultAllow("plugin.use"));
      assertFalse(catalog.isDefaultAllow(null));
      assertNull(catalog.getTreeLabel(), "no tree node is shown");
      assertNull(catalog.getStorageTypeName());
      assertTrue(catalog.getGlobalOnlyPermissions().isEmpty());
   }

   @Test
   void extensionPermissionIsStoredUnderItsEnumNameWithTheDefaultCatalog() {
      assertEquals("EXTENSION_PERMISSION", ResourceType.EXTENSION_PERMISSION.storageName());
      assertEquals(ResourceType.EXTENSION_PERMISSION,
                   ResourceType.fromStorageName("EXTENSION_PERMISSION"));
   }

   @Test
   void otherTypesAreStoredUnderTheirEnumName() {
      for(ResourceType type : ResourceType.values()) {
         assertEquals(type.name(), type.storageName(), type.name());
         assertEquals(type, ResourceType.fromStorageName(type.name()), type.name());
      }
   }

   @Test
   void anUnknownStorageNameIsRejected() {
      assertThrows(IllegalArgumentException.class,
                   () -> ResourceType.fromStorageName("NO_SUCH_PERMISSION_TYPE"));
   }
}
