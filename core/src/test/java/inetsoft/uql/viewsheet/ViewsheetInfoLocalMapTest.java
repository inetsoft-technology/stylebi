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
package inetsoft.uql.viewsheet;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ViewsheetInfoLocalMapTest {
   @Test
   void cloneOwnsItsLocalMap() {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setLocalID("Chart1^_^Title", "t1");

      ViewsheetInfo copy = (ViewsheetInfo) info.clone();
      copy.setLocalID("Chart1^_^Title", "t2");
      info.setLocalID("Chart1^_^Title", null);

      assertEquals("t2", copy.getLocalID("Chart1^_^Title"));
      assertNull(info.getLocalID("Chart1^_^Title"));
   }

   @Test
   void renameLocalIdWithSeveralKeys() {
      assertRenamed(0, false);
   }

   @Test
   void renameLocalIdWithKeysInsertedInReverse() {
      assertRenamed(0, true);
   }

   @Test
   void renameLocalIdWithKeysAmongManyOthers() {
      assertRenamed(40, false);
      assertRenamed(40, true);
   }

   @Test
   void renameOfATwoPartKeyMovesOnlyThatKey() {
      ViewsheetInfo info = new ViewsheetInfo();
      info.setLocalID("Chart1^_^Title", "t1");
      info.setLocalID("Chart1^_^X Axis Title", "x1");

      info.renameLocalID("Chart1^_^Title", "Chart2");

      assertEquals("t1", info.getLocalID("Chart2^_^Title"));
      assertNull(info.getLocalID("Chart1^_^Title"));
      assertEquals("x1", info.getLocalID("Chart1^_^X Axis Title"));
      assertNull(info.getLocalID("Chart2^_^X Axis Title"));
   }

   private void assertRenamed(int others, boolean reverse) {
      List<String[]> entries = new ArrayList<>();
      entries.add(new String[] { "Chart1^_^Title", "id1" });
      entries.add(new String[] { "Chart1^_^X Axis Title", "id2" });
      entries.add(new String[] { "Chart1^_^Run.r3", "id3" });
      entries.add(new String[] { "Text1", "id4" });
      entries.add(new String[] { "Table1^_^Title", "id5" });

      for(int i = 0; i < others; i++) {
         entries.add(new String[] { "Other" + i + "^_^Title", "o" + i });
      }

      if(reverse) {
         Collections.reverse(entries);
      }

      ViewsheetInfo info = new ViewsheetInfo();

      for(String[] entry : entries) {
         info.setLocalID(entry[0], entry[1]);
      }

      info.renameLocalID("Chart1", "Revenue");

      assertEquals("id1", info.getLocalID("Revenue^_^Title"));
      assertEquals("id2", info.getLocalID("Revenue^_^X Axis Title"));
      assertEquals("id3", info.getLocalID("Revenue^_^Run.r3"));
      assertNull(info.getLocalID("Chart1^_^Title"));
      assertNull(info.getLocalID("Chart1^_^X Axis Title"));
      assertNull(info.getLocalID("Chart1^_^Run.r3"));
      assertEquals("id4", info.getLocalID("Text1"));
      assertEquals("id5", info.getLocalID("Table1^_^Title"));
      assertEquals(entries.size(), info.getLocalIDs().size());
   }
}
