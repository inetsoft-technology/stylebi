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
import inetsoft.uql.asset.DependencyHandler;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.erm.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug #83849: an extended model that was updated has an entry "data source/base/extended" in the
 * dependent list of its view. Deleting the base model deletes its extended models, so the entries
 * of those go with it; deleting an extended model on its own deletes only its own entry.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class LogicalModelServiceRemoveExtendedModelTest {
   private static final String DS = "DS";

   private final Principal principal = () -> "bob";
   private DependencyHandler dependencyHandler;
   private XLogicalModel base;
   private LogicalModelService service;

   @BeforeEach
   void setUp() throws Exception {
      XDataModel dataModel = mock(XDataModel.class);
      when(dataModel.getDataSource()).thenReturn(DS);
      base = mock(XLogicalModel.class);
      when(base.getName()).thenReturn("base");
      when(base.getLogicalModelNames()).thenReturn(new String[] { "child1", "child2" });
      XLogicalModel child1 = mock(XLogicalModel.class);
      when(base.getLogicalModel("child1")).thenReturn(child1);
      when(dataModel.getLogicalModel("base")).thenReturn(base);
      XRepository repository = mock(XRepository.class);
      when(repository.getDataModel(DS)).thenReturn(dataModel);
      dependencyHandler = mock(DependencyHandler.class);
      service = new LogicalModelService(
         mock(SecurityEngine.class), repository,
         new DataSourceService(mock(AssetRepository.class), mock(SecurityEngine.class), repository,
                               mock(DataSourceRegistry.class)),
         mock(DataRefModelFactoryService.class), mock(LogicalModelTreeService.class),
         mock(AssetRepository.class), dependencyHandler, mock(RenameTransformHandler.class));
   }

   @Test
   void removeBaseModel_removesTheDependencyEntriesOfItsExtendedModels() throws Exception {
      service.removeModel(DS, null, "base", null, principal);

      assertEquals(List.of(DS + "/base", DS + "/base/child1", DS + "/base/child2"),
                   deletedPaths(true));
      assertEquals(List.of(DS + "/base", DS + "/base/child1", DS + "/base/child2"),
                   deletedPaths(false));
   }

   @Test
   void removeExtendedModel_removesOnlyItsOwnDependencyEntry() throws Exception {
      service.removeModel(DS, null, "child1", "base", principal);

      assertEquals(List.of(DS + "/base/child1"), deletedPaths(true));
   }

   private List<String> deletedPaths(boolean fromLists) {
      ArgumentCaptor<AssetEntry> captor = ArgumentCaptor.forClass(AssetEntry.class);

      if(fromLists) {
         verify(dependencyHandler, atLeastOnce()).deleteDependencies(captor.capture());
      }
      else {
         verify(dependencyHandler, atLeastOnce()).deleteDependenciesKey(captor.capture());
      }

      return captor.getAllValues().stream().map(AssetEntry::getPath).toList();
   }
}
