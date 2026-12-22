/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.composer;

import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83322, the audit "Target Entry" of a Composer rename of a script, table style or table
 * style folder must name its library root folder once ("Scripts/fn2"), not twice.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RenamedDescriptionTest {
   @Test
   void scriptKeepsRootFolderOnce() {
      AssetEntry entry = new AssetEntry(AssetRepository.COMPONENT_SCOPE, AssetEntry.Type.SCRIPT,
                                        "Scripts/fn2", null);
      assertEquals("Scripts/fn2", RenameAssetController.renamedDescription(entry, "Scripts/fn2"));
   }

   @Test
   void tableStyleFolderKeepsRootFolderOnce() {
      AssetEntry entry = new AssetEntry(AssetRepository.COMPONENT_SCOPE,
                                        AssetEntry.Type.TABLE_STYLE_FOLDER,
                                        "Table Styles/TSF2", null);
      assertEquals("Table Styles/TSF2",
                   RenameAssetController.renamedDescription(entry, "Table Styles/TSF2"));
   }

   @Test
   void tableStyleKeepsRootFolderOnce() {
      AssetEntry entry = new AssetEntry(AssetRepository.COMPONENT_SCOPE,
                                        AssetEntry.Type.TABLE_STYLE,
                                        "Table Styles/TSF/st2", null);
      assertEquals("Table Styles/TSF/st2",
                   RenameAssetController.renamedDescription(entry, "Table Styles/TSF/st2"));
   }

   @Test
   void worksheetStillGetsScopePrefix() {
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET,
                                        "folder/ws2", null);
      String desc = entry.getDescription();
      String prefix = desc.substring(0, desc.indexOf("/") + 1);
      assertEquals(prefix + "folder/ws2",
                   RenameAssetController.renamedDescription(entry, "folder/ws2"));
   }
}
