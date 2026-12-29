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
package inetsoft.web.composer.ws.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.mv.MVManager;
import inetsoft.storage.KeyValueStorageManager;
import inetsoft.test.*;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.asset.sync.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.audit.Audit;
import inetsoft.web.composer.ws.event.SaveSheetEvent;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Constructor;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #85744: the Composer's Save button keeps the data source dependencies of a worksheet up to
 * date, through the real engine and dependency storage.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  SaveWorksheetServiceDependencyIndexTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SaveWorksheetServiceDependencyIndexTest {
   @Autowired
   private ViewsheetService engine;

   @Test
   void aTableAddedToASavedWorksheetIsRecorded() throws Exception {
      AssetEntry entry = worksheet("IndexAdd");
      engine.setWorksheet(new Worksheet(), entry, null, true, true);
      String rid = open(entry);
      addTable(engine.getWorksheet(rid, null).getWorksheet(), "AddSource");

      toolbarSave(rid);

      assertEquals(List.of("IndexAdd"), dependents("AddSource"));
   }

   @Test
   void aTableRemovedFromASavedWorksheetIsNoLongerRecorded() throws Exception {
      AssetEntry entry = worksheet("IndexRemove");
      Worksheet worksheet = new Worksheet();
      addTable(worksheet, "RemoveSource");
      engine.setWorksheet(worksheet, entry, null, true, true);
      assertEquals(List.of("IndexRemove"), dependents("RemoveSource"));
      String rid = open(entry);
      engine.getWorksheet(rid, null).getWorksheet().removeAssembly("T1");

      toolbarSave(rid);

      assertEquals(List.of(), dependents("RemoveSource"));
   }

   /** The pre-save check followed by the save, as the Save button sends them. */
   private void toolbarSave(String rid) throws Exception {
      MVManager mvManager = mock(MVManager.class);
      when(mvManager.findSheets(any(), anyBoolean())).thenReturn(new String[0]);
      // the pre-save check warns about a data source that is not in the registry
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      when(registry.getDataSource(anyString())).thenReturn(mock(XDataSource.class));
      SaveWorksheetService service = new SaveWorksheetService(
         AssetUtil.getAssetRepository(false), engine, mvManager, registry,
         mock(RenameTransformHandler.class));

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(mock(Audit.class));
         service.checkPrimaryAssembly(rid, new SaveSheetEvent(), null);
         assertTrue(service.saveWorksheet(
            rid, new SaveSheetEvent(), null, mock(CommandDispatcher.class)));
      }
   }

   private String open(AssetEntry entry) throws Exception {
      return engine.openWorksheet((AssetEntry) entry.clone(), null);
   }

   private static AssetEntry worksheet(String name) {
      return new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, name, null);
   }

   private static void addTable(Worksheet worksheet, String source) {
      PhysicalBoundTableAssembly table = new PhysicalBoundTableAssembly(worksheet, "T1");
      table.setSourceInfo(new SourceInfo(SourceInfo.PHYSICAL_TABLE, source, "T1"));
      worksheet.addAssembly(table);
   }

   /** The names of the sheets recorded as using a data source. */
   private static List<String> dependents(String source) throws Exception {
      String id = new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE, source, null).toIdentifier();
      List<AssetObject> assets = DependencyTransformer.getDependencies(id);
      return assets == null ?
         List.of() : assets.stream().map(asset -> ((AssetEntry) asset).getName()).toList();
   }

   @Configuration
   static class Beans {
      /** The real dependency handler, the base configuration mocks it. */
      @Bean
      @Primary
      DependencyHandler realDependencyHandler() throws Exception {
         XRepository repository = mock(XRepository.class);
         XDataSource dataSource = mock(XDataSource.class);
         when(repository.getDataSource(anyString())).thenReturn(dataSource);
         return new LocalDependencyHandler(repository);
      }

      @Bean
      DependencyStorageService dependencyStorageService(KeyValueStorageManager storage)
         throws Exception
      {
         Constructor<DependencyStorageService> constructor =
            DependencyStorageService.class.getDeclaredConstructor(KeyValueStorageManager.class);
         constructor.setAccessible(true);
         return constructor.newInstance(storage);
      }
   }
}
