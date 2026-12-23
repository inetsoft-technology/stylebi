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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link ViewsheetInfo#renameLocalID} moves an object's localization text IDs to its new name.
 * The local map is a HashMap, so each case is built to fail for any iteration order.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ViewsheetInfoTest {
   private static ViewsheetInfo info(String... keysAndIds) {
      ViewsheetInfo info = new ViewsheetInfo();

      for(int i = 0; i < keysAndIds.length; i += 2) {
         info.setLocalID(keysAndIds[i], keysAndIds[i + 1]);
      }

      return info;
   }

   private static Map<String, String> localMap(ViewsheetInfo info) {
      Map<String, String> map = new TreeMap<>();
      Arrays.stream(info.getLocalComponents()).forEach(key -> map.put(key, info.getLocalID(key)));
      return map;
   }

   // both IDs of one object follow it, whichever is iterated first
   @Test
   void renameMovesEveryTextIdOfTheObject() {
      ViewsheetInfo info = info("Chart1^_^Title", "chart1.title",
                                "Chart1^_^X Axis Title", "chart1.xtitle");

      info.renameLocalID("Chart1", "Revenue");

      assertEquals(Map.of("Revenue^_^Title", "chart1.title",
                          "Revenue^_^X Axis Title", "chart1.xtitle"), localMap(info));
   }

   // one of the two objects' keys is iterated first, so one rename of the two
   // has another key after it
   @ParameterizedTest
   @ValueSource(strings = { "Chart1", "TableView1" })
   void renameOneObjectKeepsTheOtherObjectsTextIds(String renamed) {
      ViewsheetInfo info = info("Chart1^_^Title", "chart1.title",
                                "TableView1^_^Title", "table1.title");

      info.renameLocalID(renamed, "Grid");

      Map<String, String> expected = new TreeMap<>();
      expected.put("Grid^_^Title", renamed.equals("Chart1") ? "chart1.title" : "table1.title");
      expected.put(renamed.equals("Chart1") ? "TableView1^_^Title" : "Chart1^_^Title",
                   renamed.equals("Chart1") ? "table1.title" : "chart1.title");
      assertEquals(expected, localMap(info));
   }

   // a key of the whole object (no sub-component) is renamed to the bare new name; a name that
   // only starts with the old one is left alone
   @Test
   void renameMovesBareKeyAndSkipsLongerNames() {
      ViewsheetInfo info = info("Text1", "text1.id",
                                "Text1^_^Title", "text1.title",
                                "Text10^_^Title", "text10.title",
                                "Chart1^_^Title", "chart1.title");

      info.renameLocalID("Text1", "Label");

      assertEquals(Map.of("Label", "text1.id",
                          "Label^_^Title", "text1.title",
                          "Text10^_^Title", "text10.title",
                          "Chart1^_^Title", "chart1.title"), localMap(info));
   }

   // an old name that names one sub-component moves only that key
   @Test
   void renameOfOneComponentKeyMovesOnlyThatKey() {
      ViewsheetInfo info = info("Chart1^_^Title", "chart1.title",
                                "Chart1^_^X Axis Title", "chart1.xtitle",
                                "TableView1^_^Title", "table1.title");

      info.renameLocalID("Chart1^_^Title", "Revenue");

      assertEquals(Map.of("Revenue^_^Title", "chart1.title",
                          "Chart1^_^X Axis Title", "chart1.xtitle",
                          "TableView1^_^Title", "table1.title"), localMap(info));
   }

   @Test
   void renameOfAnObjectWithoutTextIdsChangesNothing() {
      ViewsheetInfo info = info("Chart1^_^Title", "chart1.title",
                                "TableView1^_^Title", "table1.title");

      info.renameLocalID("Chart2", "Grid");

      assertEquals(Map.of("Chart1^_^Title", "chart1.title",
                          "TableView1^_^Title", "table1.title"), localMap(info));
   }
}
