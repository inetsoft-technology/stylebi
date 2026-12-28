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
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.erm.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.portal.model.database.LogicalModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85674, the search of a data model folder (allChild) must not list the items of a sibling
 * folder whose name starts with the name of the searched folder.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourceServiceFolderSearchTest {
   @BeforeEach
   void setUp() throws Exception {
      XRepository repository = mock(XRepository.class);
      SecurityEngine securityEngine = mock(SecurityEngine.class);
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      XDataModel dataModel = mock(XDataModel.class);
      principal = mock(Principal.class);
      when(repository.getDataModel("db")).thenReturn(dataModel);
      when(securityEngine.checkPermission(any(), any(ResourceType.class), anyString(), any()))
         .thenReturn(true);

      // one logical model and one physical view in each folder, the last one in no folder
      String[] folders = { "Sales", "Sales2", "Sales/x", null };
      List<String> names = new ArrayList<>();
      List<AssetEntry> logicalEntries = new ArrayList<>();
      List<AssetEntry> partitionEntries = new ArrayList<>();

      for(int i = 0; i < folders.length; i++) {
         String modelName = "lm" + i;
         String viewName = "pv" + i;
         XLogicalModel model = mock(XLogicalModel.class);
         when(model.getFolder()).thenReturn(folders[i]);
         when(dataModel.getLogicalModel(modelName)).thenReturn(model);
         names.add(modelName);
         logicalEntries.add(new AssetEntry(AssetRepository.QUERY_SCOPE,
            AssetEntry.Type.LOGIC_MODEL, "db/" + modelName, null));

         XPartition partition = mock(XPartition.class);
         when(partition.getFolder()).thenReturn(folders[i]);
         when(dataModel.getPartition(viewName)).thenReturn(partition);
         partitionEntries.add(new AssetEntry(AssetRepository.QUERY_SCOPE,
            AssetEntry.Type.PARTITION, "db/" + viewName, null));
      }

      when(dataModel.getLogicalModelNames()).thenReturn(names.toArray(new String[0]));
      when(registry.getEntries("db", AssetEntry.Type.LOGIC_MODEL))
         .thenReturn(logicalEntries.toArray(new AssetEntry[0]));
      when(registry.getDataSourceEntries("db", "db/", AssetEntry.Type.PARTITION, false))
         .thenReturn(partitionEntries.toArray(new AssetEntry[0]));

      service = new DataSourceService(
         mock(AssetRepository.class), securityEngine, repository, registry);
   }

   @Test
   void folderSearchListsOnlyTheFolderAndItsSubfolders() throws Exception {
      assertEquals(List.of("lm0", "lm2"), logicalModels("Sales", true));
      assertEquals(List.of("pv0", "pv2"), physicalViews("Sales", true));
      assertEquals(List.of("lm1"), logicalModels("Sales2", true));
      assertEquals(List.of("pv1"), physicalViews("Sales2", true));
   }

   @ParameterizedTest
   @NullAndEmptySource
   @ValueSource(strings = "/")
   void rootSearchListsEverything(String root) throws Exception {
      assertEquals(List.of("lm0", "lm1", "lm2", "lm3"), logicalModels(root, true));
      assertEquals(List.of("pv0", "pv1", "pv2", "pv3"), physicalViews(root, true));
   }

   @Test
   void folderListingListsOnlyTheFolderItself() throws Exception {
      assertEquals(List.of("lm0"), logicalModels("Sales", false));
      assertEquals(List.of("pv0"), physicalViews("Sales", false));
   }

   private List<String> logicalModels(String folder, boolean allChild) throws Exception {
      return service.getLogicalModels("db", folder, principal, allChild).stream()
         .map(LogicalModel::getName)
         .sorted()
         .toList();
   }

   private List<String> physicalViews(String folder, boolean allChild) throws Exception {
      return service.getPhysicalModels("db", folder, principal, allChild).stream()
         .map(view -> view.getPath().substring(view.getPath().lastIndexOf('/') + 1))
         .sorted()
         .toList();
   }

   private DataSourceService service;
   private Principal principal;
}
