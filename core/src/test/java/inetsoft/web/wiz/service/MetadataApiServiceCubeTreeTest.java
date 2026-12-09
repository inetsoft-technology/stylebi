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
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.xmla.XMLADataSource;
import inetsoft.web.composer.AssetTreeService;
import inetsoft.web.composer.model.LoadAssetTreeNodesEvent;
import inetsoft.web.composer.model.LoadAssetTreeNodesValidator;
import inetsoft.web.composer.model.TreeNodeModel;
import inetsoft.web.portal.controller.database.DataSourceService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83590: the shared asset engine leaves XMLA (cube) data sources out of a data source
 * folder's children, so a cube never reached the wiz annotation picker, which must list it (shown
 * as not annotatable by its CUBE class). {@link MetadataApiService#getNodes} adds the readable cubes
 * of every loaded data source folder back.
 */
@Tag("core")
class MetadataApiServiceCubeTreeTest {
   @Test
   void expandingTheDataSourceRootListsAReadableCube() throws Exception {
      Fixture f = new Fixture();
      f.sources(null, "AXMLA", "sakila");

      TreeNodeModel tree = f.getNodes(folder("/"),
         root(node("F2", AssetEntry.Type.DATA_SOURCE_FOLDER), node("sakila", AssetEntry.Type.DATA_SOURCE)));

      assertEquals(List.of("F2", "AXMLA", "sakila"), paths(tree.children()));
      AssetEntry cube = (AssetEntry) tree.children().get(1).data();
      assertEquals(AssetEntry.Type.DATA_SOURCE, cube.getType());
      assertEquals(AssetRepository.QUERY_SCOPE, cube.getScope());
      assertEquals("AXMLA", tree.children().get(1).label());
   }

   @Test
   void aCubeInANestedFolderIsListedInThatFolder() throws Exception {
      Fixture f = new Fixture();
      f.sources(null, "sakila");
      f.sources("F2", "F2/Cube", "F2/GitHub");

      TreeNodeModel nested = TreeNodeModel.builder()
         .from(node("F2", AssetEntry.Type.DATA_SOURCE_FOLDER))
         .addChildren(node("F2/GitHub", AssetEntry.Type.DATA_SOURCE))
         .build();
      TreeNodeModel tree = f.getNodes(folder("/"), root(nested, node("sakila", AssetEntry.Type.DATA_SOURCE)));

      assertEquals(List.of("F2", "sakila"), paths(tree.children()));
      assertEquals(List.of("F2/Cube", "F2/GitHub"), paths(tree.children().get(0).children()));
   }

   @Test
   void aCubeTheUserCannotReadIsNotListed() throws Exception {
      Fixture f = new Fixture();
      f.sources(null, "AXMLA", "sakila");
      when(f.dataSourceService.checkPermission(eq("AXMLA"), eq(ResourceAction.READ), any()))
         .thenReturn(false);

      TreeNodeModel tree = f.getNodes(folder("/"), root(node("sakila", AssetEntry.Type.DATA_SOURCE)));

      assertEquals(List.of("sakila"), paths(tree.children()));
   }

   @Test
   void theInitialLoadLeavesTheUnexpandedRootAlone() throws Exception {
      Fixture f = new Fixture();
      f.sources(null, "AXMLA");
      TreeNodeModel dataSourceRoot = node("/", AssetEntry.Type.DATA_SOURCE_FOLDER);

      TreeNodeModel tree = f.getNodes(null, root(dataSourceRoot));

      assertTrue(tree.children().get(0).children().isEmpty(),
                 "the unexpanded Data Source root must stay childless so the picker fetches it");
      verify(f.repo, never()).getSubDataSourceNames(any());
   }

   @Test
   void aCubeAlreadyInTheTreeIsNotDuplicated() throws Exception {
      Fixture f = new Fixture();
      f.sources(null, "AXMLA");

      TreeNodeModel tree = f.getNodes(folder("/"), root(node("AXMLA", AssetEntry.Type.DATA_SOURCE)));

      assertEquals(List.of("AXMLA"), paths(tree.children()));
   }

   @Test
   void aFolderThatCannotBeListedKeepsItsChildren() throws Exception {
      Fixture f = new Fixture();
      when(f.repo.getSubDataSourceNames(any())).thenThrow(new java.rmi.RemoteException("boom"));

      TreeNodeModel tree = f.getNodes(folder("/"), root(node("sakila", AssetEntry.Type.DATA_SOURCE)));

      assertEquals(List.of("sakila"), paths(tree.children()));
   }

   private static final class Fixture {
      final XRepository repo = mock(XRepository.class);
      final DataSourceService dataSourceService = mock(DataSourceService.class);

      Fixture() throws Exception {
         when(repo.getSubDataSourceNames(any())).thenReturn(new String[0]);
         when(dataSourceService.checkPermission(anyString(), any(ResourceAction.class), any()))
            .thenReturn(true);
      }

      void sources(String prefix, String... names) throws Exception {
         if(prefix == null) {
            when(repo.getSubDataSourceNames(isNull())).thenReturn(names);
         }
         else {
            when(repo.getSubDataSourceNames(prefix)).thenReturn(names);
         }

         for(String name : names) {
            XMLADataSource cube = mock(XMLADataSource.class);
            when(cube.getType()).thenReturn("xmla");

            if(name.toLowerCase().contains("xmla") || name.toLowerCase().contains("cube")) {
               when(repo.getDataSource(name)).thenReturn(cube);
            }
            else {
               when(repo.getDataSource(name)).thenReturn(mock(JDBCDataSource.class));
            }
         }
      }

      TreeNodeModel getNodes(AssetEntry target, TreeNodeModel tree) throws Exception {
         AssetTreeService assetTreeService = mock(AssetTreeService.class);
         when(assetTreeService.getNodes(anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                                        anyBoolean(), anyBoolean(), anyBoolean(), anyBoolean(),
                                        anyBoolean(), anyBoolean(), any(), any()))
            .thenReturn(LoadAssetTreeNodesValidator.builder().treeNodeModel(tree).build());
         MetadataApiService service = new MetadataApiService(
            repo, dataSourceService, mock(AssetRepository.class), assetTreeService,
            new ObjectMapper());
         LoadAssetTreeNodesEvent event = target == null
            ? LoadAssetTreeNodesEvent.builder().build()
            : LoadAssetTreeNodesEvent.builder().targetEntry(target).build();

         return service.getNodes(event, mock(Principal.class)).treeNodeModel();
      }
   }

   private static AssetEntry folder(String path) {
      return new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE_FOLDER, path, null);
   }

   private static TreeNodeModel root(TreeNodeModel... children) {
      return TreeNodeModel.builder().addChildren(children).build();
   }

   private static TreeNodeModel node(String path, AssetEntry.Type type) {
      return TreeNodeModel.builder().label(path)
         .data(new AssetEntry(AssetRepository.QUERY_SCOPE, type, path, null)).build();
   }

   private static List<String> paths(List<TreeNodeModel> nodes) {
      return nodes.stream().map(n -> ((AssetEntry) n.data()).getPath()).toList();
   }
}
