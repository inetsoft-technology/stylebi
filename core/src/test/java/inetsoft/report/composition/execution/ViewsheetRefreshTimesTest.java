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
package inetsoft.report.composition.execution;

import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.Viewsheet;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Bug #85613: a new sandbox of a viewsheet starts with the last time its data was read from the
 * source, so it does not accept older cached results.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ViewsheetRefreshTimesTest {
   @BeforeEach
   @AfterEach
   void clear() {
      Cluster.getInstance().getReplicatedMap(ViewsheetRefreshTimes.MAP_NAME).clear();
   }

   @Test
   void keepsTheLatestTimeOfEachViewsheet() {
      assertEquals(-1, ViewsheetRefreshTimes.get(entry("a")));

      ViewsheetRefreshTimes.record(entry("a"), 200);
      ViewsheetRefreshTimes.record(entry("a"), 100);
      assertEquals(200, ViewsheetRefreshTimes.get(entry("a")));

      ViewsheetRefreshTimes.record(entry("a"), 300);
      assertEquals(300, ViewsheetRefreshTimes.get(entry("a")));
      assertEquals(-1, ViewsheetRefreshTimes.get(entry("b")));
   }

   @Test
   void ignoresWhatIsNotASavedViewsheet() {
      AssetEntry temporary = new AssetEntry(
         AssetRepository.TEMPORARY_SCOPE, AssetEntry.Type.VIEWSHEET, "a", null);
      AssetEntry worksheet = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, "a", null);

      for(AssetEntry entry : new AssetEntry[] { null, temporary, worksheet }) {
         ViewsheetRefreshTimes.record(entry, 100);
         assertEquals(-1, ViewsheetRefreshTimes.get(entry));
      }

      assertEquals(List.of(), List.copyOf(
         Cluster.getInstance().getReplicatedMap(ViewsheetRefreshTimes.MAP_NAME).keySet()));
   }

   @Test
   void ignoresAMissingTime() {
      ViewsheetRefreshTimes.record(entry("a"), -1);
      assertEquals(0, Cluster.getInstance()
         .getReplicatedMap(ViewsheetRefreshTimes.MAP_NAME).size());
   }

   @Test
   void aFutureTimeIsRecordedAsTheCurrentTime() {
      long before = System.currentTimeMillis();
      ViewsheetRefreshTimes.record(entry("a"), Long.MAX_VALUE);
      long time = ViewsheetRefreshTimes.get(entry("a"));
      assertTrue(time >= before && time <= System.currentTimeMillis(), "recorded " + time);
   }

   @Test
   void usesTheCurrentIdentifierWithoutChangingTheCachedOne() {
      AssetEntry entry = entry("a");
      String cached = entry.toIdentifier();
      entry.setOrgID("other-org");

      ViewsheetRefreshTimes.record(entry, 100);

      assertEquals(cached, entry.toIdentifier());
      assertEquals(-1, ViewsheetRefreshTimes.get(entry("a")));
      assertEquals(100, ViewsheetRefreshTimes.get(entry));
   }

   @Test
   void aFailingClusterMeansNoRecord() {
      try(MockedStatic<Cluster> cluster = mockStatic(Cluster.class)) {
         cluster.when(Cluster::getInstance).thenThrow(new IllegalStateException("down"));

         ViewsheetRefreshTimes.record(entry("a"), 100);
         assertEquals(-1, ViewsheetRefreshTimes.get(entry("a")));
      }
   }

   @Test
   void readingDoesNotCreateTheMap() {
      Cluster missing = mock(Cluster.class);

      try(MockedStatic<Cluster> cluster = mockStatic(Cluster.class)) {
         cluster.when(Cluster::getInstance).thenReturn(missing);

         assertEquals(-1, ViewsheetRefreshTimes.get(entry("a")));
      }

      verify(missing).mapExists(ViewsheetRefreshTimes.MAP_NAME);
      verify(missing, never()).getReplicatedMap(anyString());
   }

   @Test
   void aNewSandboxStartsWithTheRecordedTime() {
      ViewsheetRefreshTimes.record(entry("a"), 100);
      ViewsheetRefreshTimes.record(entry("embedded"), 500);

      ViewsheetSandbox root = sandbox(null, "a");
      assertEquals(100, root.getTouchTimestamp());
      assertEquals(-1, sandbox(null, "b").getTouchTimestamp());
      // an embedded viewsheet has its own record, and never goes behind its root
      assertEquals(500, sandbox(root, "embedded").getTouchTimestamp());
      assertEquals(100, sandbox(root, "b").getTouchTimestamp());
   }

   private static ViewsheetSandbox sandbox(ViewsheetSandbox root, String name) {
      Viewsheet vs = new Viewsheet();

      if(root != null) {
         vs.getVSAssemblyInfo().setName(name);
         root.getViewsheet().addAssembly(vs);
      }

      return new ViewsheetSandbox(root, vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false,
                                  entry(name), null);
   }

   private static AssetEntry entry(String name) {
      return new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, name, null, "host-org");
   }
}
