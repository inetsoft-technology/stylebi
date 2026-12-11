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

import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SelectionTreeVSAssemblyTest {
   @Test
   void topLevelNonCompositeSelectionValue() {
      final Viewsheet vs = new Viewsheet();
      final SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, "SelectionTree");
      final ColumnRef ref1 = new ColumnRef(new AttributeRef("Query", "col1"));
      final ColumnRef ref2 = new ColumnRef(new AttributeRef("Query", "col2"));
      tree.setDataRefs(new DataRef[] {ref1, ref2});

      final SelectionList list = new SelectionList();
      final SelectionList stateList = new SelectionList();

      final CompositeSelectionValue cval = new CompositeSelectionValue();
      cval.getSelectionList().addSelectionValue(new SelectionValue("child", "child"));
      list.addSelectionValue(cval);

      final String topLevelLabel = "Top-level non-composite selection";
      final SelectionValue val = new SelectionValue(topLevelLabel, topLevelLabel);
      val.setSelected(true);
      list.addSelectionValue(val);
      stateList.addSelectionValue(val);

      tree.setSelectionList(list);
      tree.setStateSelectionList(stateList);

      final Condition cond = new Condition(ref1.getDataType());
      cond.setOperation(Condition.EQUAL_TO);
      cond.addValue(topLevelLabel);
      final ConditionList expected = new ConditionList();
      expected.append(new ConditionItem(ref1, cond, 0));

      final ConditionList actual = tree.getConditionList();

      assertEquals(expected, actual);
   }

   /**
    * Bug #83027: a node of a double column above 2^53 selects its own value, not the value
    * a double rounds it to.
    */
   @Test
   void selectedNodeAboveTwoPow53KeepsExactValue() {
      final Viewsheet vs = new Viewsheet();
      final SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, "SelectionTree");
      final ColumnRef ref1 = new ColumnRef(new AttributeRef("Query", "col1"));
      ref1.setDataType(XSchema.DOUBLE);
      tree.setDataRefs(new DataRef[] {ref1});

      final SelectionList list = new SelectionList();
      final SelectionList stateList = new SelectionList();
      final SelectionValue val = new SelectionValue("9007199254740993", "9007199254740993");
      val.setSelected(true);
      list.addSelectionValue(val);
      stateList.addSelectionValue(val);
      tree.setSelectionList(list);
      tree.setStateSelectionList(stateList);

      final ConditionList actual = tree.getConditionList();
      assertNotNull(actual);
      final Condition cond = ((ConditionItem) actual.getItem(0)).getXCondition() instanceof Condition ?
         (Condition) ((ConditionItem) actual.getItem(0)).getXCondition() : null;
      assertNotNull(cond);
      assertEquals(new BigDecimal("9007199254740993"), cond.getValue(0));
   }
}
