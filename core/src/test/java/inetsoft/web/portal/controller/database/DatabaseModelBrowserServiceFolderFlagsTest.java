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
package inetsoft.web.portal.controller.database;

import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.erm.XDataModel;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.admin.content.database.model.DataModelFolderManagerService;
import inetsoft.web.portal.model.database.DataModelFolder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redmine #82578: the data-model folder listing evaluated READ/WRITE/DELETE on the wiz-tagged
 * principal, which the engine approves unconditionally, so a READ-only user saw every folder as
 * editable and deletable. The flags must come from the de-tagged caller.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
@Tag("integration")
class DatabaseModelBrowserServiceFolderFlagsTest {
   private static int count = 0;
   private String ds;
   private DatabaseModelBrowserService service;
   private SecurityEngine security;

   @BeforeEach
   void setUp() throws Exception {
      DataSourceRegistry.getRegistry().init();
      ds = "folderflags_" + (++count);
      XDataModel dataModel = new XDataModel(ds);
      dataModel.addFolder("FX");
      DataSourceService dataSourceService = mock(DataSourceService.class);
      when(dataSourceService.getDataModel(ds)).thenReturn(dataModel);
      when(dataSourceService.checkPermission(eq(ds), any(ResourceAction.class), any()))
         .thenReturn(true);
      security = mock(SecurityEngine.class);
      service = new DatabaseModelBrowserService(
         dataSourceService, mock(XRepository.class), null, null, security,
         mock(DataModelFolderManagerService.class), mock(RenameTransformHandler.class));
   }

   private SRPrincipal wizPrincipal() {
      SRPrincipal principal = new SRPrincipal(new IdentityID("reader", "host-org"),
                                              new IdentityID[0], new String[0], "host-org", 0L);
      principal.setProperty("wiz", "true");
      return principal;
   }

   /** The engine approves a wiz-tagged principal and applies the grant (READ only) otherwise. */
   private void engineApprovesWizButGrantsReadOnly() throws Exception {
      when(security.checkPermission(any(Principal.class), eq(ResourceType.DATA_MODEL_FOLDER),
                                    anyString(), any(ResourceAction.class)))
         .thenAnswer(inv -> SRPrincipal.isWizPrincipal(inv.getArgument(0))
            || inv.getArgument(3) == ResourceAction.READ);
   }

   @Test
   void readOnlyUserSeesFolderAsNotEditableNorDeletable() throws Exception {
      engineApprovesWizButGrantsReadOnly();

      List<DataModelFolder> folders =
         service.getBrowserModel(ds, false, wizPrincipal()).dataModelList();

      assertEquals(1, folders.size());
      assertFalse(folders.get(0).isEditable());
      assertFalse(folders.get(0).isDeletable());
   }

   @Test
   void folderTheCallerCannotReadIsNotListed() throws Exception {
      when(security.checkPermission(any(Principal.class), eq(ResourceType.DATA_MODEL_FOLDER),
                                    anyString(), any(ResourceAction.class)))
         .thenAnswer(inv -> SRPrincipal.isWizPrincipal(inv.getArgument(0)));

      assertTrue(service.getBrowserModel(ds, false, wizPrincipal()).dataModelList().isEmpty());
   }

   @Test
   void userWithFullGrantsStillSeesEditableAndDeletable() throws Exception {
      when(security.checkPermission(any(Principal.class), eq(ResourceType.DATA_MODEL_FOLDER),
                                    anyString(), any(ResourceAction.class)))
         .thenReturn(true);

      DataModelFolder folder =
         service.getBrowserModel(ds, false, wizPrincipal()).dataModelList().get(0);

      assertTrue(folder.isEditable());
      assertTrue(folder.isDeletable());
   }
}
