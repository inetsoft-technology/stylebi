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
package inetsoft.report.composition;

import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.sync.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Bug #85129: applying pending renames to the stored copy of an open sheet. */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WorksheetEngineDataSourceRenameTest {
   private final AssetEntry entry = new AssetEntry(
      AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "Sales", null);
   private final Map<Object, List<RenameDependencyInfo>> pending = new HashMap<>();
   private final RenameTransformHandler handler = mock(RenameTransformHandler.class);
   private final DependencyHandler dependencies = mock(DependencyHandler.class);
   private final AssetRepository repository = mock(AssetRepository.class);
   private final AbstractSheet stored = mock(AbstractSheet.class);
   private WorksheetEngine engine;
   private MockedStatic<RenameTransformHandler> handlers;
   private MockedStatic<DependencyHandler> dependencyHandlers;

   @BeforeEach
   void setUp() throws Exception {
      engine = mock(WorksheetEngine.class, CALLS_REAL_METHODS);
      ReflectionTestUtils.setField(engine, "renameInfoMap", pending);
      doReturn(repository).when(engine).getAssetRepository();
      when(repository.getSheet(eq(entry), isNull(), eq(false), eq(AssetContent.ALL), eq(false)))
         .thenReturn(stored);
      handlers = mockStatic(RenameTransformHandler.class);
      handlers.when(RenameTransformHandler::getTransformHandler).thenReturn(handler);
      dependencyHandlers = mockStatic(DependencyHandler.class);
      dependencyHandlers.when(DependencyHandler::getInstance).thenReturn(dependencies);
   }

   @AfterEach
   void tearDown() {
      handlers.close();
      dependencyHandlers.close();
   }

   @Test
   void onlyDataSourceRenamesAreAppliedAndTheyStayPending() throws Exception {
      RenameInfo source = new RenameInfo("A", "Folder/A",
         RenameInfo.SQL_TABLE | RenameInfo.DATA_SOURCE);
      RenameInfo folder = new RenameInfo("F", "G",
         RenameInfo.TABULAR_SOURCE | RenameInfo.DATA_SOURCE_FOLDER);
      RenameInfo column = new RenameInfo("c", "d", RenameInfo.ASSET | RenameInfo.COLUMN);
      pend(column);
      pend(source, column, folder);

      assertTrue(engine.applyDataSourceRenames("rid"));

      verify(handler).addTransformTask(argThat(dinfo ->
         !dinfo.isUpdateStorage() && !dinfo.isRecursive() &&
         dinfo.getRenameInfo(entry).equals(List.of(source, folder))), eq(true));
      verifyNoMoreInteractions(handler);
      assertEquals(2, pending.get("rid").size());
   }

   @Test
   void nothingIsAppliedWithoutADataSourceRename() {
      pend(new RenameInfo("c", "d", RenameInfo.ASSET | RenameInfo.COLUMN));

      assertFalse(engine.applyDataSourceRenames("rid"));
      assertFalse(engine.applyDataSourceRenames("other"));

      verifyNoInteractions(handler, dependencies);
   }

   @Test
   void dependenciesAreRecordedFromTheRenamedStoredSheet() throws Exception {
      pend(new RenameInfo("A", "Folder/A", RenameInfo.DATA_SOURCE));

      engine.renameDep("rid");

      var order = inOrder(handler, repository, dependencies);
      order.verify(handler).addTransformTask(any(RenameDependencyInfo.class), eq(true));
      order.verify(repository).clearCache(entry);
      order.verify(repository).getSheet(entry, null, false, AssetContent.ALL, false);
      order.verify(dependencies).updateSheetDependencies(stored, null, entry);
      assertFalse(pending.containsKey("rid"));
   }

   /** Bug #85724: the names that the next save of an open sheet stores. */
   @Test
   void thePendingNameFollowsTheDataSourceRenames() {
      Assembly table = mock(PhysicalBoundTableAssembly.class);
      pend(new RenameInfo("c", "d", RenameInfo.ASSET | RenameInfo.COLUMN));
      pend(new RenameInfo("A", "F/A", RenameInfo.PHYSICAL_TABLE | RenameInfo.DATA_SOURCE),
           new RenameInfo("F/B", "G/B", RenameInfo.TABULAR_SOURCE | RenameInfo.DATA_SOURCE_FOLDER),
           new RenameInfo(Assembly.CUBE_VS + "Cube", Assembly.CUBE_VS + "G/Cube",
                          RenameInfo.CUBE | RenameInfo.DATA_SOURCE));
      pend(new RenameInfo("F/A", "G/A", RenameInfo.PHYSICAL_TABLE | RenameInfo.DATA_SOURCE));

      assertEquals("G/A", engine.getPendingDataSourceName("rid", "A", table));
      assertEquals("G/B", engine.getPendingDataSourceName("rid", "F/B", table));
      assertEquals("G/Cube", engine.getPendingDataSourceName("rid", "Cube", table));
      assertEquals("c", engine.getPendingDataSourceName("rid", "c", table));
      assertEquals("A", engine.getPendingDataSourceName("other", "A", table));
   }

   /** AssetLMDependencyTransformer leaves the data source in a SQL query as it is. */
   @Test
   void aLogicalModelRenameDoesNotRenameASqlQuery() {
      pend(new RenameInfo("A", "F/A", RenameInfo.LOGIC_MODEL | RenameInfo.DATA_SOURCE));

      assertEquals("F/A", engine.getPendingDataSourceName(
         "rid", "A", mock(PhysicalBoundTableAssembly.class)));
      assertEquals("A", engine.getPendingDataSourceName(
         "rid", "A", mock(SQLBoundTableAssembly.class)));

      pend(new RenameInfo("A", "F/A", RenameInfo.SQL_TABLE | RenameInfo.DATA_SOURCE));

      assertEquals("F/A", engine.getPendingDataSourceName(
         "rid", "A", mock(SQLBoundTableAssembly.class)));
   }

   private void pend(RenameInfo... infos) {
      RenameDependencyInfo dinfo = new RenameDependencyInfo();
      dinfo.setRenameInfo(entry, new ArrayList<>(List.of(infos)));
      pending.computeIfAbsent("rid", k -> new ArrayList<>()).add(dinfo);
   }
}
