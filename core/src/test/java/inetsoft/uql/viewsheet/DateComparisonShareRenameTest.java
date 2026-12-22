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
package inetsoft.uql.viewsheet;

import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85071: renaming the source of a shared date comparison must carry the sharers'
 * comparisonShareFrom over to the new name, otherwise they lose the date comparison.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DateComparisonShareRenameTest {
   @ParameterizedTest
   @CsvSource({ "chart, chart", "chart, crosstab", "crosstab, chart", "crosstab, crosstab" })
   void sharerFollowsRenamedSource(String sourceType, String sharerType) {
      Viewsheet vs = new Viewsheet();
      DateComparisonInfo dc = new DateComparisonInfo();
      add(vs, sourceType, "Source1", dc, null);
      add(vs, sharerType, "Sharer1", null, "Source1");

      assertTrue(vs.renameAssembly("Source1", "Renamed"));

      assertEquals("Renamed", info(vs, "Sharer1").getComparisonShareFrom());
      assertSame(dc, DateComparisonUtil.getDesignDateComparison(info(vs, "Sharer1"), vs));
   }

   @Test
   void sharersInsideAContainerFollowRenamedSource() {
      Viewsheet vs = new Viewsheet();
      add(vs, "chart", "Source1", new DateComparisonInfo(), null);
      add(vs, "chart", "Sharer1", null, "Source1");
      add(vs, "crosstab", "Sharer2", null, "Source1");
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      tab.setAssemblies(new String[] { "Sharer1", "Sharer2" });
      vs.addAssembly(tab);

      assertTrue(vs.renameAssembly("Source1", "Renamed"));

      assertEquals("Renamed", info(vs, "Sharer1").getComparisonShareFrom());
      assertEquals("Renamed", info(vs, "Sharer2").getComparisonShareFrom());
   }

   @Test
   void sharersFollowRenamedEmbeddedViewsheet() {
      Viewsheet child = new Viewsheet();
      DateComparisonInfo dc = new DateComparisonInfo();
      add(child, "chart", "Source1", dc, null);
      Viewsheet vs = new Viewsheet();
      Viewsheet embedded = child.clone();
      embedded.setEntry(new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                       "child", null));
      embedded.getVSAssemblyInfo().setName("VS1");
      vs.addAssembly(embedded);
      add(vs, "chart", "Sharer1", null, "VS1.Source1");
      add(vs, "crosstab", "Sharer2", null, "VS1.Source1");

      assertTrue(vs.renameAssembly("VS1", "VS2"));

      assertEquals("VS2.Source1", info(vs, "Sharer1").getComparisonShareFrom());
      assertEquals("VS2.Source1", info(vs, "Sharer2").getComparisonShareFrom());
      assertNotNull(DateComparisonUtil.getDesignDateComparison(info(vs, "Sharer1"), vs));
   }

   @Test
   void unrelatedSharersKeepTheirSource() {
      Viewsheet vs = new Viewsheet();
      add(vs, "chart", "Source1", new DateComparisonInfo(), null);
      // the other source's name starts with the renamed one
      add(vs, "chart", "Source10", new DateComparisonInfo(), null);
      add(vs, "chart", "Sharer1", null, "Source10");
      add(vs, "crosstab", "Sharer2", null, "Source10");
      add(vs, "crosstab", "Sharer3", null, null);

      assertTrue(vs.renameAssembly("Source1", "Renamed"));

      assertEquals("Source10", info(vs, "Sharer1").getComparisonShareFrom());
      assertEquals("Source10", info(vs, "Sharer2").getComparisonShareFrom());
      assertNull(info(vs, "Sharer3").getComparisonShareFrom());
   }

   private static void add(Viewsheet vs, String type, String name, DateComparisonInfo dc,
                           String shareFrom)
   {
      VSAssembly assembly = "chart".equals(type) ?
         new ChartVSAssembly(vs, name) : new CrosstabVSAssembly(vs, name);
      DataVSAssemblyInfo info = (DataVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setDateComparisonEnabled(true);
      ((DateCompareAbleAssemblyInfo) info).setDateComparisonInfo(dc);
      ((DateCompareAbleAssemblyInfo) info).setComparisonShareFrom(shareFrom);
      vs.addAssembly(assembly);
   }

   private static DateCompareAbleAssemblyInfo info(Viewsheet vs, String name) {
      return (DateCompareAbleAssemblyInfo) vs.getAssembly(name).getVSAssemblyInfo();
   }
}
