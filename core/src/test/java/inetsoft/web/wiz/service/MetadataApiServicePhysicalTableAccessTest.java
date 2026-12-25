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
package inetsoft.web.wiz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.tabular.TabularDataSource;
import inetsoft.web.composer.AssetTreeService;
import inetsoft.web.composer.model.LoadAssetTreeNodesEvent;
import inetsoft.web.composer.model.LoadAssetTreeNodesValidator;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.portal.controller.database.DataSourceService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * The wiz annotation tree marks each JDBC data source node with {@code physicalTableAccess}
 * so the picker can grey it out; other nodes are left without the field.
 */
@Tag("core")
class MetadataApiServicePhysicalTableAccessTest {
   @Test
   void jdbcNodeCarriesTheUsersPhysicalTableAccess() throws Exception {
      assertEquals(Boolean.TRUE, flagsByLabel(true).get("sakila"));
      assertEquals(Boolean.FALSE, flagsByLabel(false).get("sakila"));
   }

   @Test
   void tabularAndNonDataSourceNodesCarryNoFlag() throws Exception {
      Map<String, Boolean> flags = flagsByLabel(false);

      assertTrue(flags.containsKey("cassandra"));
      assertNull(flags.get("cassandra"));
      assertNull(flags.get("Folder"));
   }

   @Test
   void permissionIsCheckedOnceForTheWholeTree() throws Exception {
      DataSourceService dataSourceService = dataSourceService(true);
      service(dataSourceService, tree()).getNodes(
         LoadAssetTreeNodesEvent.builder().build(), mock(Principal.class));

      verify(dataSourceService, times(1)).checkPhysicalTableAccess(any());
   }

   @Test
   void permissionFailureFailsClosedForJdbcNodes() throws Exception {
      DataSourceService dataSourceService = dataSourceService(true);
      when(dataSourceService.checkPhysicalTableAccess(any()))
         .thenThrow(new inetsoft.sree.security.SecurityException("boom"));

      TreeNodeModel result = service(dataSourceService, tree()).getNodes(
         LoadAssetTreeNodesEvent.builder().build(), mock(Principal.class)).treeNodeModel();

      assertEquals(Boolean.FALSE, byLabel(result).get("sakila"));
   }

   private Map<String, Boolean> flagsByLabel(boolean hasAccess) throws Exception {
      TreeNodeModel result = service(dataSourceService(hasAccess), tree()).getNodes(
         LoadAssetTreeNodesEvent.builder().build(), mock(Principal.class)).treeNodeModel();
      return byLabel(result);
   }

   private static Map<String, Boolean> byLabel(TreeNodeModel root) {
      Map<String, Boolean> flags = new HashMap<>();

      for(TreeNodeModel child : root.children()) {
         flags.put(child.label(), child.physicalTableAccess());
      }

      return flags;
   }

   private static DataSourceService dataSourceService(boolean hasAccess) throws Exception {
      DataSourceService dataSourceService = mock(DataSourceService.class);
      when(dataSourceService.getDataSource("sakila")).thenReturn(mock(JDBCDataSource.class));
      when(dataSourceService.getDataSource("cassandra")).thenReturn(mock(TabularDataSource.class));
      when(dataSourceService.checkPhysicalTableAccess(any())).thenReturn(hasAccess);
      return dataSourceService;
   }

   private static MetadataApiService service(DataSourceService dataSourceService, TreeNodeModel tree)
      throws Exception
   {
      AssetTreeService assetTreeService = mock(AssetTreeService.class);
      LoadAssetTreeNodesValidator validator = LoadAssetTreeNodesValidator.builder()
         .treeNodeModel(tree).build();
      when(assetTreeService.getNodes(anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                                     anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                                     anyBoolean(), anyBoolean(), any(), any()))
         .thenReturn(validator);
      return new MetadataApiService(mock(XRepository.class), dataSourceService,
                                    mock(AssetRepository.class), assetTreeService,
                                    new ObjectMapper());
   }

   private static TreeNodeModel tree() {
      return TreeNodeModel.builder()
         .label("Data Source")
         .addChildren(node("sakila", AssetEntry.Type.DATA_SOURCE),
                      node("cassandra", AssetEntry.Type.DATA_SOURCE),
                      node("Folder", AssetEntry.Type.DATA_SOURCE_FOLDER))
         .build();
   }

   private static TreeNodeModel node(String name, AssetEntry.Type type) {
      return TreeNodeModel.builder().label(name)
         .data(new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, name, null)).build();
   }
}
