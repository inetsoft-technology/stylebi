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
package inetsoft.uql.asset;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.erm.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.TableVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.gui.ObjectInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Bug #83259: the Portal logical model editor refuses a save when the last modified time of the
 * stored model differs from the one the editor read. The dependency handler writes a logical model
 * back only to record which sheets use it, so that write must not move the time, or an editor
 * opened before somebody saved a worksheet or dashboard bound to the model would be refused for a
 * change that is not in the model's content.
 * <p>
 * The data model and logical models are real, stamped the way {@code XDataModel} stamps them; the
 * registry behind them is a map that hands out copies, like the real one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  LocalDependencyHandlerModelStampTest.TestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LocalDependencyHandlerModelStampTest {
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

   private static final String DS = "ds";
   private static final String LM = "lm";
   private static final String EXT = "ext";
   private static final long STAMP = 12345L;

   @Autowired
   private DataSourceRegistry registry;

   private final Map<String, Object> stored = new HashMap<>();
   private XDataModel dataModel;
   private XRepository repository;
   private LocalDependencyHandler handler;

   @BeforeEach
   void setUp() throws Exception {
      reset(registry);
      stored.clear();
      when(registry.getObject(any(AssetEntry.class), anyBoolean())).thenAnswer(
         i -> copyOf(stored.get(key(i.getArgument(0)))));
      when(registry.getObject(any(AssetEntry.class), anyBoolean(), anyBoolean())).thenAnswer(
         i -> copyOf(stored.get(key(i.getArgument(0)))));
      doAnswer(i -> stored.put(key(i.getArgument(0)), copyOf(i.getArgument(1))))
         .when(registry).setObject(any(AssetEntry.class), any());
      when(registry.getExtendedModelEntries(anyString(), anyString(), any(AssetEntry.Type.class),
                                            anyBoolean()))
         .thenAnswer(i -> new AssetEntry[0]);

      dataModel = new XDataModel(DS);
      repository = mock(XRepository.class);
      when(repository.getDataModel(DS)).thenReturn(dataModel);
      handler = new LocalDependencyHandler(repository);

      XLogicalModel model = new XLogicalModel(LM);
      model.setPartition("view");
      model.setLastModified(STAMP);
      XEntity entity = new XEntity("e");
      entity.addAttribute(new XAttribute("a", "t", "c"));
      entity.addAttribute(new XAttribute("b", "t", "d"));
      model.addEntity(entity);
      stored.put("L:" + DS + "/" + LM, model);
   }

   // a worksheet bound to the model is saved: the model records it as a user
   @Test
   void worksheetDependencyUpdate_leavesLastModified() throws Exception {
      Worksheet ws = new Worksheet();
      BoundTableAssembly table = new BoundTableAssembly(ws, "t");
      table.setSourceInfo(new SourceInfo(SourceInfo.MODEL, DS, LM));
      table.setColumnSelection(columns("a"));
      ws.addAssembly(table);
      AssetEntry sheet = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                        "/ws", null);

      handler.updateSheetDependencies(ws, sheet, true, false);

      verify(repository).updateDataModel(any());
      assertEquals(STAMP, dataModel.getLogicalModel(LM).getLastModified());
   }

   // a dashboard whose base is the model is saved
   @Test
   void viewsheetDependencyUpdate_leavesLastModified() throws Exception {
      Viewsheet vs = new Viewsheet();
      AssetEntry base = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.LOGIC_MODEL,
                                       DS + "/" + LM, null);
      base.setProperty("prefix", DS);
      base.setProperty("source", LM);
      base.setProperty("mainType", ObjectInfo.LOGICAL_MODEL);
      vs.setBaseEntry(base);
      TableVSAssembly table = new TableVSAssembly(vs, "t");
      table.setColumnSelection(columns("a"));
      vs.addAssembly(table);
      AssetEntry sheet = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                        "/vs", null);

      handler.updateSheetDependencies(vs, sheet, true, false);

      verify(repository).updateDataModel(any());
      assertEquals(STAMP, dataModel.getLogicalModel(LM).getLastModified());
   }

   // the same write through XDataModel does move the time when the model is really changed
   @Test
   void modelChangeStillMovesLastModified() {
      XLogicalModel model = dataModel.getLogicalModel(LM);

      dataModel.addLogicalModel(model);

      assertNotEquals(STAMP, dataModel.getLogicalModel(LM).getLastModified());
   }

   // an extended model is stamped by every add unless the caller says it is not a modification
   @Test
   void extendedModelAdd_stampsOnlyWhenAsked() {
      XLogicalModel base = dataModel.getLogicalModel(LM);
      XLogicalModel child = new XLogicalModel(EXT);
      child.setLastModified(STAMP);

      base.addLogicalModel(child, false, false);

      assertEquals(STAMP, base.getLogicalModel(EXT).getLastModified());

      base.addLogicalModel(child, false);

      assertNotEquals(STAMP, base.getLogicalModel(EXT).getLastModified());
   }

   // Bug #85472: a save that changes nothing in the lists doesn't write the model
   @Test
   void unchangedResave_doesNotWriteTheModel() throws Exception {
      AssetEntry sheet = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                        "/ws", null);
      handler.updateSheetDependencies(worksheet("a", "b"), null, sheet, false);
      clearInvocations(repository);

      handler.updateSheetDependencies(worksheet("a", "b"), worksheet("a", "b"), sheet, false);

      verify(repository, never()).updateDataModel(any());
   }

   // Bug #85472: the model still lists the sheet, only one attribute stops listing it
   @Test
   void droppedColumn_writesTheModelOnce() throws Exception {
      AssetEntry sheet = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                        "/ws", null);
      handler.updateSheetDependencies(worksheet("a", "b"), null, sheet, false);
      clearInvocations(repository);

      handler.updateSheetDependencies(worksheet("a"), worksheet("a", "b"), sheet, false);

      verify(repository).updateDataModel(any());
      XLogicalModel model = dataModel.getLogicalModel(LM);
      assertArrayEquals(new Object[] { sheet }, model.getOuterDependencies());
      assertArrayEquals(new Object[] { sheet },
                        model.getEntity("e").getAttribute("a").getOuterDependencies());
      assertArrayEquals(new Object[0],
                        model.getEntity("e").getAttribute("b").getOuterDependencies());
   }

   private static Worksheet worksheet(String... attributes) {
      Worksheet ws = new Worksheet();
      BoundTableAssembly table = new BoundTableAssembly(ws, "t");
      table.setSourceInfo(new SourceInfo(SourceInfo.MODEL, DS, LM));
      table.setColumnSelection(columns(attributes));
      ws.addAssembly(table);
      return ws;
   }

   private static ColumnSelection columns(String... attributes) {
      ColumnSelection columns = new ColumnSelection();

      for(String attribute : attributes) {
         columns.addAttribute(new ColumnRef(new AttributeRef("e", attribute)));
      }

      return columns;
   }

   private static String key(Object entry) {
      AssetEntry assetEntry = (AssetEntry) entry;
      return (assetEntry.getType() == AssetEntry.Type.EXTENDED_LOGIC_MODEL ? "E:" : "L:") +
         assetEntry.getPath();
   }

   private static Object copyOf(Object object) {
      return object instanceof XLogicalModel ? ((XLogicalModel) object).clone() : object;
   }
}
