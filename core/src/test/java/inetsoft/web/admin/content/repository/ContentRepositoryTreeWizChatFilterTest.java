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
package inetsoft.web.admin.content.repository;

/*
 * The EM content tree is built from storage keys without a permission check. Wiz chat assets are
 * visible to their creator only, administrators included, so the tree leaves out both chat
 * folders and everything under them, as parents and as children; ordinary entries stay.
 */

import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static inetsoft.uql.asset.internal.WizManagedAssetPermission.VISUALIZATION_ROOT_FOLDER_PATH;
import static inetsoft.uql.asset.internal.WizManagedAssetPermission.WORKSHEET_ROOT_FOLDER_PATH;
import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class ContentRepositoryTreeWizChatFilterTest {
   private static final String ORG = "host-org";

   @Test
   void chatFoldersAndTheirContentsAreLeftOut() {
      AssetEntry vsRoot = entry(AssetEntry.Type.REPOSITORY_FOLDER, "/");
      AssetEntry wsRoot = entry(AssetEntry.Type.FOLDER, "/");
      AssetEntry chats = entry(AssetEntry.Type.REPOSITORY_FOLDER, VISUALIZATION_ROOT_FOLDER_PATH);
      AssetEntry chatVs = entry(AssetEntry.Type.VIEWSHEET, VISUALIZATION_ROOT_FOLDER_PATH + "/a");
      AssetEntry chatWsFolder = entry(AssetEntry.Type.FOLDER, WORKSHEET_ROOT_FOLDER_PATH);
      AssetEntry chatWs = entry(AssetEntry.Type.WORKSHEET, WORKSHEET_ROOT_FOLDER_PATH + "/b");
      AssetEntry sales = entry(AssetEntry.Type.REPOSITORY_FOLDER, "Sales");
      AssetEntry salesVs = entry(AssetEntry.Type.VIEWSHEET, "Sales/Q1");
      AssetEntry plainWs = entry(AssetEntry.Type.WORKSHEET, "Orders");

      Map<AssetEntry, List<AssetEntry>> map = new HashMap<>();
      map.put(vsRoot, List.of(chats, sales));
      map.put(wsRoot, List.of(chatWsFolder, plainWs));
      map.put(chats, List.of(chatVs));
      map.put(chatWsFolder, List.of(chatWs));
      map.put(sales, List.of(salesVs));

      Map<AssetEntry, List<AssetEntry>> result =
         ContentRepositoryTreeService.withoutWizChatAssets(map);

      assertEquals(Set.of(vsRoot, wsRoot, sales), result.keySet());
      assertEquals(List.of(sales), result.get(vsRoot));
      assertEquals(List.of(plainWs), result.get(wsRoot));
      assertEquals(List.of(salesVs), result.get(sales));
   }

   private static AssetEntry entry(AssetEntry.Type type, String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null, ORG);
   }
}
