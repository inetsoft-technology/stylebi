/*
 * This file is part of StyleBI.
 * Copyright (C) 2026 InetSoft Technology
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
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83027, end to end: a BigDecimal column has data type double, so the selected item text is
 * converted back from its text. Selecting 2^53+1 must select only that item
 * (and 2^53 only 2^53), when matched against the BigDecimal values of the data rows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionLargeIntegralSelectionTest {
   private static final String LOW = "9007199254740992";
   private static final String HIGH = "9007199254740993";

   @Test
   void selectingHighItemSelectsOnlyHighItem() {
      Collection<Object> set = selectionSet(HIGH);
      assertTrue(set.contains(new BigDecimal(HIGH)), set.toString());
      assertFalse(set.contains(new BigDecimal(LOW)), set.toString());
   }

   @Test
   void selectingLowItemSelectsOnlyLowItem() {
      Collection<Object> set = selectionSet(LOW);
      assertTrue(set.contains(new BigDecimal(LOW)), set.toString());
      assertFalse(set.contains(new BigDecimal(HIGH)), set.toString());
   }

   @Test
   void bothSelectedKeepsBoth() {
      Collection<Object> set = selectionSet(LOW, HIGH);
      assertEquals(2, set.size(), set.toString());
      assertTrue(set.contains(new BigDecimal(LOW)));
      assertTrue(set.contains(new BigDecimal(HIGH)));
   }

   @Test
   void viewerDoubleTextAndHighItemKeepBoth() {
      // the viewer sends the 2^53 item as the double text of the item value
      Collection<Object> set = selectionSet("9.007199254740992E15", HIGH);
      assertTrue(set.contains(new BigDecimal(LOW)), set.toString());
      assertTrue(set.contains(new BigDecimal(HIGH)), set.toString());
      assertTrue(set.contains(Double.valueOf(9007199254740992d)), set.toString());
   }

   @Test
   void ordinaryNumbersStillMatch() {
      Collection<Object> set = selectionSet("15", "1.5", "100000000000000000000");
      assertTrue(set.contains(15), set.toString());
      assertTrue(set.contains(new BigDecimal("1.50")), set.toString());
      assertTrue(set.contains(1e20d), set.toString());
   }

   private static Collection<Object> selectionSet(String... selected) {
      SelectionListVSAssembly list = new SelectionListVSAssembly(new Viewsheet(), "list");
      list.setTableName("T1");
      ColumnRef column = new ColumnRef(new AttributeRef(null, "v"));
      column.setDataType(XSchema.DOUBLE);
      list.setDataRef(column);

      SelectionList slist = new SelectionList();

      for(String value : selected) {
         SelectionValue sval = new SelectionValue(value, value);
         sval.setState(SelectionValue.STATE_SELECTED);
         slist.addSelectionValue(sval);
      }

      list.setStateSelectionList(slist);
      Map<String, Map<String, Collection<Object>>> map = new HashMap<>();
      list.getSelection(map, true);
      return map.get("T1").get("v");
   }
}
