/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.NamedGroupInfo;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XNamedGroupInfo;
import inetsoft.util.Catalog;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82484: the drill/hyperlink/flyover condition of a named group called like the others
 * label must be the group's own condition, not the "not any named group" condition of the
 * automatic others row.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class TableConditionUtilNamedOthersTest {
   private static final String LABEL = Catalog.getCatalog().getString("Others");

   private static XNamedGroupInfo namedGroup(String name) {
      AttributeRef col = new AttributeRef(null, "Region");
      col.setDataType(XSchema.STRING);
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue("East");
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(col, cond, 0));
      NamedGroupInfo info = new NamedGroupInfo();
      info.setGroupCondition(name, list);
      return info;
   }

   private static ConditionList conds(String name, String value) throws Exception {
      Method m = TableConditionUtil.class.getDeclaredMethod(
         "getNamedConds", String.class, DataRef.class, Object.class, int.class,
         XNamedGroupInfo.class, boolean.class);
      m.setAccessible(true);
      AttributeRef col = new AttributeRef(null, "Region");
      col.setDataType(XSchema.STRING);
      return (ConditionList) m.invoke(null, "Region", col, value, 0, namedGroup(name), false);
   }

   private static boolean isOwnCondition(ConditionList list) {
      return list != null && list.getConditionSize() == 1 &&
         list.getConditionItem(0).getXCondition().getOperation() == XCondition.EQUAL_TO &&
         !list.getConditionItem(0).getXCondition().isNegated();
   }

   @Test
   void namedGroupKeepsItsOwnCondition() throws Exception {
      assertTrue(isOwnCondition(conds(LABEL, LABEL)));
   }

   @Test
   void automaticRowIsTheNotAnyGroupConditionWhenNameCollides() throws Exception {
      assertFalse(isOwnCondition(conds(LABEL, LABEL + "  ")));
      assertNotNull(conds(LABEL, LABEL + "  "));
   }

   @Test
   void topNOthersStaysTheNotAnyGroupCondition() throws Exception {
      assertFalse(isOwnCondition(conds(LABEL, LABEL + " ")));
   }

   @Test
   void otherNamesAreUnchanged() throws Exception {
      assertTrue(isOwnCondition(conds("Ghost", "Ghost")));
      // the automatic row (label) of a differently named group
      ConditionList rest = conds("Ghost", LABEL);
      assertNotNull(rest);
      assertFalse(isOwnCondition(rest));
   }
}
