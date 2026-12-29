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

import inetsoft.uql.util.XSourceInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/** Bug #85724: the data sources that a worksheet stores when it is saved. */
@Tag("core")
class WorksheetDataSourcesTest {
   @Test
   void groupsTheAssembliesByDataSource() {
      assertEquals(Map.of("F/DS", List.of("physical", "model"), "Rest", List.of("tabular"),
                          "Cube", List.of("cube")),
                   find(table("physical", XSourceInfo.PHYSICAL_TABLE, "F/DS"),
                        table("model", XSourceInfo.MODEL, "F/DS"),
                        table("tabular", XSourceInfo.DATASOURCE, "Rest"),
                        table("cube", XSourceInfo.CUBE, "Cube"),
                        // prefixes that are not data sources
                        table("asset", XSourceInfo.ASSET, "Other"),
                        table("none", XSourceInfo.NONE, "Other"),
                        table("noPrefix", XSourceInfo.PHYSICAL_TABLE, "")));
   }

   /** Such a copy is made again when the worksheet is opened, unless its mirror is frozen. */
   @Test
   void leavesOutTheCopiesThatAMirrorUpdates() {
      BoundTableAssembly updated = table("OUTER1_a", XSourceInfo.PHYSICAL_TABLE, "DS");
      BoundTableAssembly frozen = table("OUTER2_b", XSourceInfo.PHYSICAL_TABLE, "DS");
      when(updated.isOuter()).thenReturn(true);
      when(frozen.isOuter()).thenReturn(true);
      when(ws.isFrozenOuterAssembly(frozen)).thenReturn(true);

      assertEquals(Map.of("DS", List.of("OUTER2_b")), find(updated, frozen));
   }

   private Map<String, List<String>> find(Assembly... assemblies) {
      when(ws.getAssemblies()).thenReturn(assemblies);
      return WorksheetDataSources.find(ws);
   }

   private static BoundTableAssembly table(String name, int type, String prefix) {
      BoundTableAssembly table = mock(BoundTableAssembly.class);
      when(table.getName()).thenReturn(name);
      when(table.getSourceInfo()).thenReturn(new SourceInfo(type, prefix, "source"));
      return table;
   }

   private final Worksheet ws = mock(Worksheet.class);
}
