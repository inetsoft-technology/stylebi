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
package inetsoft.report.composition;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Undo and redo of a composer sheet restore the text IDs of the Localization map.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class ViewsheetCheckpointLocalMapTest {
   @Test
   void undoRestoresATextId() {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      checkpoint(rvs);
      rvs.getViewsheet().getViewsheetInfo().setLocalID(KEY, "t1");
      checkpoint(rvs);

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertNull(id(rvs));

      assertTrue(rvs.redo(new ChangedAssemblyList()));
      assertEquals("t1", id(rvs));
   }

   @Test
   void undoOfAnAssemblyRenameRestoresItsKeys() {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      rvs.getViewsheet().getViewsheetInfo().setLocalID(KEY, "t1");
      checkpoint(rvs);

      assertTrue(rvs.getViewsheet().renameAssembly(CHART, "Chart2"));
      checkpoint(rvs);
      assertEquals("t1", rvs.getViewsheet().getViewsheetInfo().getLocalID("Chart2^_^Title"));

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertEquals("t1", id(rvs));
      assertNull(rvs.getViewsheet().getViewsheetInfo().getLocalID("Chart2^_^Title"));
   }

   @Test
   void undoOfAnAssemblyDeleteRestoresItsKeys() {
      RuntimeViewsheet rvs = composer.getRuntimeViewsheet();
      rvs.getViewsheet().getViewsheetInfo().setLocalID(KEY, "t1");
      checkpoint(rvs);

      Viewsheet vs = rvs.getViewsheet();
      assertTrue(vs.removeAssembly(CHART));
      vs.getViewsheetInfo().removeLocalID(CHART, true);
      checkpoint(rvs);
      assertNull(id(rvs));

      assertTrue(rvs.undo(new ChangedAssemblyList()));
      assertEquals("t1", id(rvs));
   }

   private static void checkpoint(RuntimeViewsheet rvs) {
      rvs.addCheckpoint(rvs.getViewsheet().prepareCheckpoint());
   }

   private static String id(RuntimeViewsheet rvs) {
      return rvs.getViewsheet().getViewsheetInfo().getLocalID(KEY);
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = new RuntimeViewsheetExtension(createOpenViewsheetEvent());

   private static OpenViewsheetEvent createOpenViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId(ASSET_ID);
      event.setViewer(false);
      return event;
   }

   private static final String ASSET_ID = "1^128^__NULL__^TEST_GraphRender";
   private static final String CHART = "Chart1";
   private static final String KEY = "Chart1^_^Title";
}
