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
package inetsoft.report.filter;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class TextHighlightUnsetVariableTest {
   private static final int[] OPS = {
      XCondition.EQUAL_TO, XCondition.LESS_THAN, XCondition.GREATER_THAN, XCondition.BETWEEN,
      XCondition.ONE_OF, XCondition.STARTING_WITH, XCondition.CONTAINS, XCondition.LIKE };

   private static HighlightGroup group(int op, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, "value"));
      ref.setDataType(type);
      Condition condition = new Condition(type);
      condition.setOperation(op);
      condition.addValue(new UserVariable("limit"));

      if(op == XCondition.BETWEEN) {
         condition.addValue(new UserVariable("limit"));
      }

      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref, condition, 0));
      TextHighlight h = new TextHighlight();
      h.setName("h");
      h.setConditionGroup(list);
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("h", h);
      return group;
   }

   private static Map<Integer, Boolean> results(VariableTable vars) {
      Map<Integer, Boolean> map = new LinkedHashMap<>();

      for(int op : OPS) {
         HighlightGroup group = group(op, XSchema.INTEGER);
         group.replaceVariables(vars);
         map.put(op, group.findGroup(5) != null);
      }

      return map;
   }

   // a condition whose variable has no value is ignored
   @Test
   void anUnsetVariableMatchesEveryValue() {
      Map<Integer, Boolean> expected = new LinkedHashMap<>();

      for(int op : OPS) {
         expected.put(op, true);
      }

      assertEquals(expected, results(new VariableTable()));
   }

   // the value 5 against the variable 3
   @Test
   void aSetVariableIsCompared() {
      VariableTable vars = new VariableTable();
      vars.put("limit", 3);
      Map<Integer, Boolean> expected = new LinkedHashMap<>();

      for(int op : OPS) {
         expected.put(op, op == XCondition.GREATER_THAN);
      }

      assertEquals(expected, results(vars));
   }

   @Test
   void aStoredConditionTypeStillFollowsTheValue() {
      TextVSAssemblyInfo info = new TextVSAssemblyInfo();
      info.setValue(5);
      HighlightGroup group = group(XCondition.EQUAL_TO, XSchema.STRING);
      info.setHighlightGroup(group);
      info.updateHighlight(new VariableTable(), null);
      String type = ((TextHighlight) info.getHighlightGroup().getHighlight("h"))
         .getConditionGroup().getXCondition(0).getType();
      assertEquals(XSchema.INTEGER, type);
   }
}
