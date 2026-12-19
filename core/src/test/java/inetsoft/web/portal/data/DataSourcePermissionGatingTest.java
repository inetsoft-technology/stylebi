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
package inetsoft.web.portal.data;

import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.DataSourceFolder;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.portal.controller.database.DataSourceService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Feature #83800: the server, not the Composer manager, decides who may see a data source folder.
 * A user without READ on a folder gets no folder info (name, creator) from the folder endpoint.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourcePermissionGatingTest {
   private final Principal principal = mock(Principal.class);

   private DataSourceBrowserService service(SecurityEngine security, DataSourceFolder folder)
      throws Exception
   {
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      when(registry.getDataSourceFolder("Secret")).thenReturn(folder);
      return new DataSourceBrowserService(security, null, null, mock(DataSourceService.class),
                                          registry, null, null);
   }

   @Test
   void folderInfoIsWithheldWithoutRead() throws Exception {
      SecurityEngine security = mock(SecurityEngine.class);
      DataSourceFolder folder = mock(DataSourceFolder.class);
      when(folder.getFullName()).thenReturn("Secret");
      when(security.checkPermission(any(), eq(ResourceType.DATA_SOURCE_FOLDER), eq("Secret"),
                                    eq(ResourceAction.READ))).thenReturn(false);

      assertNull(service(security, folder).getDataSourceFolder("Secret", principal));
   }

   @Test
   void missingFolderStillGivesNull() throws Exception {
      assertNull(service(mock(SecurityEngine.class), null).getDataSourceFolder("Secret", principal));
   }
}
