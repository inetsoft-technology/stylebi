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
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.asset.sync.RenameTransformHandler;
import inetsoft.uql.erm.*;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.MessageException;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.portal.model.database.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83259: the Portal logical model editor keeps the definition it opened and a save replaces
 * the stored model with it as a whole, so a save from an editor opened before another change was
 * stored silently undid that change. The definition now carries the last modified time of the
 * stored model it was read from, and a save whose baseline no longer matches is refused before
 * anything is written. A definition without a baseline (public API, scripts, an older front-end
 * bundle) is not checked.
 * <p>
 * The data model and the logical models are real, stamped the way {@code XDataModel} stamps
 * them; only the registry behind them is a map that hands out copies, like the real one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  LogicalModelServiceStaleSaveTest.TestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LogicalModelServiceStaleSaveTest {
   @Configuration
   static class TestConfiguration {
      @Bean
      public DependencyStorageService dependencyStorageService() {
         return mock(DependencyStorageService.class);
      }

      @Bean
      public DataSourceRegistry dataSourceRegistry() {
         return mock(DataSourceRegistry.class);
      }
   }

   private static final String DS = "DS";
   private static final String LM = "LM";
   private static final String BASE = "Base";
   private static final String VIEW = "View";

   @Autowired
   private DataSourceRegistry registry;

   private final Principal principal = () -> "admin";
   private final Map<String, Object> stored = new HashMap<>();

   private SecurityEngine securityEngine;
   private XRepository repository;
   private XDataModel dataModel;
   private DataSourceService dataSourceService;

   @BeforeEach
   void setUp() throws Exception {
      reset(registry);
      when(registry.getEntries(anyString(), any(AssetEntry.Type.class)))
         .thenReturn(new AssetEntry[0]);
      when(registry.getExtendedModelEntries(anyString(), anyString(), any(AssetEntry.Type.class),
                                            anyBoolean()))
         .thenAnswer(i -> extendedEntries(i.getArgument(1)));
      when(registry.getObject(any(AssetEntry.class), anyBoolean())).thenAnswer(
         i -> copyOf(stored.get(key(i.getArgument(0)))));
      when(registry.getObject(any(AssetEntry.class), anyBoolean(), anyBoolean())).thenAnswer(
         i -> copyOf(stored.get(key(i.getArgument(0)))));
      doAnswer(i -> stored.put(key(i.getArgument(0)), copyOf(i.getArgument(1))))
         .when(registry).setObject(any(AssetEntry.class), any());

      securityEngine = mock(SecurityEngine.class);
      when(securityEngine.checkPermission(any(Principal.class), any(ResourceType.class),
                                          any(String.class), any(ResourceAction.class)))
         .thenReturn(true);

      dataModel = spy(new XDataModel(DS));
      doReturn(new XPartition(VIEW)).when(dataModel).getPartition(VIEW);
      doReturn(new String[0]).when(dataModel).getPartitionNames();

      repository = mock(XRepository.class);
      when(repository.getDataModel(DS)).thenReturn(dataModel);

      dataSourceService = mock(DataSourceService.class);
      when(dataSourceService.getDataModel(DS)).thenReturn(dataModel);
      when(dataSourceService.getModelAssetEntry(any())).thenAnswer(i -> i.getArgument(0));
      when(dataSourceService.checkPermission(anyString(), any(ResourceAction.class), any()))
         .thenReturn(true);
   }

   // ---- the reported case ----

   @Test
   void staleBaseline_isRefusedAndNothingIsWritten() throws Exception {
      store(LM, "v0");
      LogicalModelDefinition opened = open(LM, null);

      // another writer changes the model after the editor opened it
      LogicalModelDefinition other = open(LM, null);
      other.setDescription("by plugin");
      other.setLastModified(null);
      stamped(() -> service().updateModel(DS, null, LM, other, null, principal));
      long afterOther = dataModel.getLogicalModel(LM).getLastModified();
      clearInvocations(repository);

      opened.setDescription("by portal");
      MessageException ex = assertThrows(MessageException.class, () -> service().updateModel(
         DS, null, LM, opened, null, principal));

      assertTrue(ex.getMessage().contains("changed elsewhere"), ex.getMessage());
      assertTrue(ex.getMessage().contains(LM), ex.getMessage());
      verify(repository, never()).updateDataModel(any());
      assertEquals("by plugin", dataModel.getLogicalModel(LM).getDescription());
      assertEquals(afterOther, dataModel.getLogicalModel(LM).getLastModified());
   }

   @Test
   void currentBaseline_isSavedAndHandsBackTheNewBaseline() throws Exception {
      store(LM, "v0");
      LogicalModelDefinition opened = open(LM, null);
      long before = opened.getLastModified();
      opened.setDescription("v1");

      LogicalModelDefinition saved = stamped(
         () -> service().updateModel(DS, null, LM, opened, null, principal));

      assertEquals("v1", dataModel.getLogicalModel(LM).getDescription());
      assertNotNull(saved.getLastModified());
      assertTrue(saved.getLastModified() > before);
      assertEquals(dataModel.getLogicalModel(LM).getLastModified(), saved.getLastModified());
   }

   // the editor keeps the definition the save answers with, so the next save must not refuse it
   @Test
   void saveThenSaveAgainWithTheReturnedDefinition_isNotRefused() throws Exception {
      store(LM, "v0");
      LogicalModelDefinition opened = open(LM, null);
      opened.setDescription("v1");
      LogicalModelDefinition editor = stamped(
         () -> service().updateModel(DS, null, LM, open(opened), null, principal));

      editor.setDescription("v2");
      stamped(() -> service().updateModel(DS, null, LM, editor, null, principal));

      assertEquals("v2", dataModel.getLogicalModel(LM).getDescription());
   }

   // ---- callers without a baseline ----

   @Test
   void nullBaseline_isNotChecked() throws Exception {
      store(LM, "v0");
      LogicalModelDefinition publicApi = open(LM, null);
      publicApi.setLastModified(null);
      publicApi.setDescription("from api");

      stamped(() -> service().updateModel(DS, null, LM, publicApi, null, principal));

      assertEquals("from api", dataModel.getLogicalModel(LM).getDescription());
   }

   // ---- a model that was never stamped ----

   @Test
   void zeroBaseline_matchesAnUnstampedModelAndIsStaleOnceItIsStamped() throws Exception {
      XLogicalModel legacy = model(LM, "legacy");
      stored.put(key(DS + "/" + LM, false), legacy);
      assertEquals(0L, dataModel.getLogicalModel(LM).getLastModified());
      LogicalModelDefinition opened = open(LM, null);
      assertEquals(0L, opened.getLastModified());

      LogicalModelDefinition first = open(LM, null);
      first.setDescription("first");
      stamped(() -> service().updateModel(DS, null, LM, first, null, principal));

      opened.setDescription("second");
      assertThrows(MessageException.class,
                   () -> service().updateModel(DS, null, LM, opened, null, principal));
      assertEquals("first", dataModel.getLogicalModel(LM).getDescription());
   }

   // ---- extended model ----

   @Test
   void extendedModel_staleBaselineIsRefused_currentIsSaved() throws Exception {
      store(BASE, "base");
      XLogicalModel base = dataModel.getLogicalModel(BASE);
      XLogicalModel child = model(LM, "ext0");
      child.setPartition(VIEW);
      stamped(() -> {
         base.addLogicalModel(child, false);
         return null;
      });
      LogicalModelDefinition opened = open(LM, BASE);
      assertEquals(dataModel.getLogicalModel(BASE).getLogicalModel(LM).getLastModified(),
                   opened.getLastModified());

      LogicalModelDefinition other = open(LM, BASE);
      other.setDescription("by plugin");
      other.setLastModified(null);
      stamped(() -> service().updateModel(DS, null, LM, other, BASE, principal));
      long afterOther = dataModel.getLogicalModel(BASE).getLogicalModel(LM).getLastModified();
      assertTrue(afterOther > opened.getLastModified());
      clearInvocations(repository);

      opened.setDescription("by portal");
      assertThrows(MessageException.class,
                   () -> service().updateModel(DS, null, LM, opened, BASE, principal));
      verify(repository, never()).updateDataModel(any());
      assertEquals(afterOther,
                   dataModel.getLogicalModel(BASE).getLogicalModel(LM).getLastModified());

      LogicalModelDefinition reopened = open(LM, BASE);
      reopened.setDescription("reloaded");
      LogicalModelDefinition saved = stamped(
         () -> service().updateModel(DS, null, LM, reopened, BASE, principal));
      verify(repository).updateDataModel(any());
      assertTrue(saved.getLastModified() > afterOther);
      assertEquals(dataModel.getLogicalModel(BASE).getLogicalModel(LM).getLastModified(),
                   saved.getLastModified());
   }

   // ---- create ----

   @Test
   void createModel_handsBackABaselineForTheNextSave() throws Exception {
      LogicalModelDefinition definition = new LogicalModelDefinition();
      definition.setName(LM);
      definition.setPartition(VIEW);
      definition.setDescription("new");
      definition.setEntities(new ArrayList<>());

      LogicalModelDefinition created = stamped(
         () -> service().createModel(DS, null, VIEW, definition, null, principal));

      assertNotNull(created.getLastModified());
      assertTrue(created.getLastModified() > 0);
      assertEquals(dataModel.getLogicalModel(LM).getLastModified(), created.getLastModified());
      created.setDescription("edited");
      stamped(() -> service().updateModel(DS, null, LM, created, null, principal));
      assertEquals("edited", dataModel.getLogicalModel(LM).getDescription());
   }

   // ---- the last modified time of a model is what the baseline is read from ----

   @Test
   void convertedDefinitionCarriesTheStoredLastModified() throws Exception {
      store(LM, "v0");

      assertEquals(dataModel.getLogicalModel(LM).getLastModified(), open(LM, null).getLastModified());
   }

   // ---- helpers ----

   private interface Call<T> {
      T run() throws Exception;
   }

   // XDataModel stamps with the clock in milliseconds, so two writes within one millisecond
   // would look the same; step past it so each write gets its own stamp
   private <T> T stamped(Call<T> call) throws Exception {
      Thread.sleep(3);
      T result = call.run();
      Thread.sleep(3);
      return result;
   }

   private void store(String name, String description) throws Exception {
      XLogicalModel model = model(name, description);
      dataModel.addLogicalModel(model);
      Thread.sleep(3);
   }

   private XLogicalModel model(String name, String description) {
      XLogicalModel model = new XLogicalModel(name);
      model.setPartition(VIEW);
      model.setDescription(description);
      model.setDataModel(dataModel);
      XEntity entity = new XEntity("Customer");
      entity.addAttribute(new ExpressionAttribute("a", "1"));
      model.addEntity(entity);
      return model;
   }

   /** What the editor gets when it opens the model. */
   private LogicalModelDefinition open(String name, String parent) throws Exception {
      return service().getModel(DS, VIEW, name, parent, principal);
   }

   /** A copy of an opened definition, as a client sends it back. */
   private LogicalModelDefinition open(LogicalModelDefinition opened) {
      LogicalModelDefinition copy = new LogicalModelDefinition();
      copy.setName(opened.getName());
      copy.setPartition(opened.getPartition());
      copy.setDescription(opened.getDescription());
      copy.setConnection(opened.getConnection());
      copy.setFolder(opened.getFolder());
      copy.setParent(opened.getParent());
      copy.setEntities(opened.getEntities());
      copy.setLastModified(opened.getLastModified());
      return copy;
   }

   private String key(Object entry) {
      AssetEntry assetEntry = (AssetEntry) entry;
      return key(assetEntry.getPath(),
                 assetEntry.getType() == AssetEntry.Type.EXTENDED_LOGIC_MODEL);
   }

   private String key(String path, boolean extended) {
      return (extended ? "E:" : "L:") + path;
   }

   // the extended models stored under a base model path
   private AssetEntry[] extendedEntries(String basePath) {
      List<AssetEntry> entries = new ArrayList<>();

      for(String key : stored.keySet()) {
         if(key.startsWith("E:" + basePath + "/")) {
            entries.add(new AssetEntry(AssetRepository.QUERY_SCOPE,
                                       AssetEntry.Type.EXTENDED_LOGIC_MODEL,
                                       key.substring(2), null));
         }
      }

      return entries.toArray(new AssetEntry[0]);
   }

   private Object copyOf(Object object) {
      return object instanceof XLogicalModel ? ((XLogicalModel) object).clone() : object;
   }

   private LogicalModelService service() {
      LogicalModelTreeService treeService = mock(LogicalModelTreeService.class);
      return new LogicalModelService(
         securityEngine, repository, dataSourceService, mock(DataRefModelFactoryService.class),
         treeService, mock(AssetRepository.class), mock(DependencyHandler.class),
         mock(RenameTransformHandler.class));
   }
}
