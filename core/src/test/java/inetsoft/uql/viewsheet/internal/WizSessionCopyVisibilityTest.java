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
package inetsoft.uql.viewsheet.internal;

import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83628: the Wiz session working copies are hidden from the repository trees unless
 * {@code wiz.session.copies.visible} is true. The predicate is shared by every tree builder.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WizSessionCopyVisibilityTest {
   static final String VIZ_COMPONENTS = "visualization-components-b4f2e8c1-3a7d-4e9b-8c5f-1d6e0a3b7f2c";
   static final String WS_COMPONENTS = "worksheet-components-e5c7a1b2-9f3d-4e8a-b6c0-2d4f8e1a5b9c";
   static final String PROPERTY = "wiz.session.copies.visible";

   @AfterEach
   void tearDown() {
      SreeEnv.remove(PROPERTY);
   }

   static AssetEntry entry(AssetEntry.Type type, String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, type, path, null);
   }

   @Test
   void sessionAreasMatchWholeSegmentsOfTheFourFamilies() {
      String[] hidden = {
         WizUtil.SESSION_VISUALIZATION_FOLDER,
         WizUtil.SESSION_VISUALIZATION_FOLDER + "/uuid-1",
         WizUtil.SESSION_WORKSHEET_FOLDER,
         WizUtil.SESSION_WORKSHEET_FOLDER + "/uuid-1",
         VIZ_COMPONENTS + "/Wiz Sessions",
         VIZ_COMPONENTS + "/Wiz Sessions/uuid-1",
         VIZ_COMPONENTS + "/Wiz Sessions/sub/uuid-1",
         WS_COMPONENTS + "/Wiz Sessions",
         WS_COMPONENTS + "/Wiz Sessions/uuid-1"
      };

      for(String path : hidden) {
         assertTrue(WizUtil.isSessionAreaPath(path, false), path);
      }

      String[] visible = {
         null,
         "/",
         "Examples",
         "Examples/Wiz Sessions",
         VIZ_COMPONENTS,
         VIZ_COMPONENTS + "/UserFolder",
         VIZ_COMPONENTS + "/UserFolder/saved-viz",
         VIZ_COMPONENTS + "/UserFolder/Wiz Sessions",
         VIZ_COMPONENTS + "/Wiz Sessionsx",
         VIZ_COMPONENTS + "/Wiz Sessionsx/uuid-1",
         VIZ_COMPONENTS + "/wiz sessions",
         WS_COMPONENTS,
         WS_COMPONENTS + "/UserFolder",
         WS_COMPONENTS + "/UserFolder/Wiz Sessions/uuid-1",
         WizUtil.SESSION_VISUALIZATION_FOLDER + "x",
         WizUtil.SESSION_WORKSHEET_FOLDER + "-copy",
         "my-" + WizUtil.SESSION_WORKSHEET_FOLDER
      };

      for(String path : visible) {
         assertFalse(WizUtil.isSessionAreaPath(path, false), String.valueOf(path));
      }
   }

   @Test
   void keepChatViewsheetsLeavesOnlyTheVisualizationsFamilyVisible() {
      assertFalse(WizUtil.isSessionAreaPath(WizUtil.SESSION_VISUALIZATION_FOLDER, true));
      assertFalse(WizUtil.isSessionAreaPath(WizUtil.SESSION_VISUALIZATION_FOLDER + "/a", true));
      assertTrue(WizUtil.isSessionAreaPath(WizUtil.SESSION_WORKSHEET_FOLDER, true));
      assertTrue(WizUtil.isSessionAreaPath(VIZ_COMPONENTS + "/Wiz Sessions", true));
      assertTrue(WizUtil.isSessionAreaPath(WS_COMPONENTS + "/Wiz Sessions/a", true));
   }

   @Test
   void propertyOffOrAbsentHidesTheSessionCopies() {
      SreeEnv.remove(PROPERTY);
      assertFalse(WizUtil.isSessionCopiesVisible());
      assertTrue(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.REPOSITORY_FOLDER, WizUtil.SESSION_VISUALIZATION_FOLDER)));
      assertTrue(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.VIEWSHEET, WizUtil.SESSION_VISUALIZATION_FOLDER + "/a")));
      assertTrue(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.WORKSHEET, WizUtil.SESSION_WORKSHEET_FOLDER + "/a")));
      assertTrue(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.REPOSITORY_FOLDER, VIZ_COMPONENTS + "/Wiz Sessions")));
      assertTrue(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.FOLDER, WS_COMPONENTS + "/Wiz Sessions")));

      SreeEnv.setProperty(PROPERTY, "false");
      assertFalse(WizUtil.isSessionCopiesVisible());
      assertTrue(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.FOLDER, WizUtil.SESSION_WORKSHEET_FOLDER)));
   }

   @Test
   void propertyOnShowsTheSessionCopiesAndIsReadPerCall() {
      AssetEntry chat = entry(AssetEntry.Type.REPOSITORY_FOLDER,
                              WizUtil.SESSION_VISUALIZATION_FOLDER);
      assertTrue(WizUtil.isHiddenSessionCopy(chat));

      SreeEnv.setProperty(PROPERTY, "true");
      assertTrue(WizUtil.isSessionCopiesVisible());
      assertFalse(WizUtil.isHiddenSessionCopy(chat));
      assertFalse(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.FOLDER, VIZ_COMPONENTS + "/Wiz Sessions")));

      SreeEnv.setProperty(PROPERTY, "false");
      assertTrue(WizUtil.isHiddenSessionCopy(chat));
   }

   @Test
   void siblingsAndNonGlobalEntriesStayVisibleWhenTheyAreOff() {
      assertFalse(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.REPOSITORY_FOLDER, VIZ_COMPONENTS)));
      assertFalse(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.REPOSITORY_FOLDER, VIZ_COMPONENTS + "/UserFolder")));
      assertFalse(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.FOLDER, WS_COMPONENTS + "/UserFolder")));
      assertFalse(WizUtil.isHiddenSessionCopy(entry(AssetEntry.Type.FOLDER, "Wiz Sessions")));
      assertFalse(WizUtil.isHiddenSessionCopy(null));
      // same path in the user scope is the user's own folder
      assertFalse(WizUtil.isHiddenSessionCopy(new AssetEntry(
         AssetRepository.USER_SCOPE, AssetEntry.Type.FOLDER,
         WizUtil.SESSION_WORKSHEET_FOLDER, new inetsoft.sree.security.IdentityID("u", "org"))));
      // the shared component tree keeps its save root
      assertFalse(WizUtil.isHiddenSessionCopy(
         entry(AssetEntry.Type.REPOSITORY_FOLDER, WizUtil.SESSION_VISUALIZATION_FOLDER), true));
   }
}
