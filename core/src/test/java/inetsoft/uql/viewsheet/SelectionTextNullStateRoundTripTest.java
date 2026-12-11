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
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import java.io.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82639: a saved selection (viewsheet or bookmark state) whose selected item is the text
 * "null" must come back as the text value and filter with {@code = 'null'}, while a saved
 * selection of the real NULL item must come back as null and filter as the blank item. Before
 * the fix the list decoded both to null (IS NULL) and the tree dropped the text value.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionTextNullStateRoundTripTest {
   @Test
   void listStateOfTextNullItem() throws Exception {
      SelectionListVSAssembly saved = list();
      saved.setStateSelectionList(selected("null"));
      SelectionListVSAssembly list = list();
      list.parseState(stateXML(saved));

      assertEquals(Collections.singletonList("null"), list.getSelectedObjects());
      ConditionList conds = list.getConditionList();
      assertEquals(1, conds.getSize(), conds.toString());
      assertCondition(conds, 0, XCondition.EQUAL_TO, "null");

      Collection<Object> set = selectionSet(list);
      assertTrue(set.contains("null"), set.toString());
      assertFalse(set.contains(null), set.toString());
   }

   @Test
   void listStateOfNullItem() throws Exception {
      SelectionListVSAssembly saved = list();
      saved.setStateSelectionList(selected((String) null));
      SelectionListVSAssembly list = list();
      list.parseState(stateXML(saved));

      assertEquals(Collections.singletonList(null), list.getSelectedObjects());
      ConditionList conds = list.getConditionList();
      assertCondition(conds, 0, XCondition.NULL);
      assertNoTextNull(conds);

      Collection<Object> set = selectionSet(list);
      assertFalse(set.contains("null"), set.toString());
   }

   @Test
   void listStateOfBothItems() throws Exception {
      SelectionListVSAssembly saved = list();
      saved.setStateSelectionList(selected("null", null));
      SelectionListVSAssembly list = list();
      list.parseState(stateXML(saved));

      assertEquals(Arrays.asList("null", null), list.getSelectedObjects());
      ConditionList conds = list.getConditionList();
      assertCondition(conds, 0, XCondition.EQUAL_TO, "null");
      assertEquals(JunctionOperator.OR, conds.getJunction(1));
      assertCondition(conds, 2, XCondition.NULL);
   }

   @Test
   void treeStateOfTextNullItem() throws Exception {
      SelectionTreeVSAssembly saved = tree();
      saved.setStateCompositeSelectionValue(root("null"));
      SelectionTreeVSAssembly tree = tree();
      tree.parseState(stateXML(saved));

      assertEquals("null", node(tree, 0).getValue());
      ConditionList conds = tree.getConditionList();
      assertEquals(1, conds.getSize(), conds.toString());
      assertCondition(conds, 0, XCondition.EQUAL_TO, "null");
   }

   @Test
   void treeStateOfNullItem() throws Exception {
      SelectionTreeVSAssembly saved = tree();
      saved.setStateCompositeSelectionValue(root((String) null));
      SelectionTreeVSAssembly tree = tree();
      tree.parseState(stateXML(saved));

      assertNull(node(tree, 0).getValue());
      ConditionList conds = tree.getConditionList();
      assertCondition(conds, 0, XCondition.NULL);
      assertNoTextNull(conds);
   }

   @Test
   void treeStateOfBothItems() throws Exception {
      SelectionTreeVSAssembly saved = tree();
      saved.setStateCompositeSelectionValue(root("null", null));
      SelectionTreeVSAssembly tree = tree();
      tree.parseState(stateXML(saved));

      assertEquals("null", node(tree, 0).getValue());
      assertNull(node(tree, 1).getValue());
      ConditionList conds = tree.getConditionList();
      assertCondition(conds, 0, XCondition.EQUAL_TO, "null");
      assertEquals(JunctionOperator.OR, conds.getJunction(1));
      assertCondition(conds, 2, XCondition.NULL);
   }

   private static void assertCondition(ConditionList conds, int index, int op, Object... values) {
      XCondition cond = conds.getXCondition(index);
      assertNotNull(cond, "item " + index + " of " + conds);
      assertEquals(op, cond.getOperation(), "operation of item " + index + " in " + conds);

      if(op != XCondition.NULL) {
         assertEquals(Arrays.asList(values), ((Condition) cond).getValues(),
                      "values of item " + index + " in " + conds);
      }
   }

   /** The NULL item must not also select the text "null". */
   private static void assertNoTextNull(ConditionList conds) {
      for(int i = 0; i < conds.getSize(); i += 2) {
         XCondition cond = conds.getXCondition(i);

         if(cond instanceof Condition c) {
            assertFalse(c.getValues().contains("null"), conds.toString());
         }
      }
   }

   private static Collection<Object> selectionSet(SelectionListVSAssembly list) {
      Map<String, Map<String, Collection<Object>>> map = new HashMap<>();
      list.getSelection(map, true);
      return map.get("T1").get("v");
   }

   private static SelectionListVSAssembly list() {
      SelectionListVSAssembly list = new SelectionListVSAssembly(new Viewsheet(), "list");
      list.setTableName("T1");
      list.setDataRef(column("v"));
      return list;
   }

   private static SelectionTreeVSAssembly tree() {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(new Viewsheet(), "tree");
      tree.setTableName("T1");
      tree.setDataRefs(new DataRef[] { column("v") });
      return tree;
   }

   private static ColumnRef column(String name) {
      ColumnRef column = new ColumnRef(new AttributeRef(null, name));
      column.setDataType(XSchema.STRING);
      return column;
   }

   private static SelectionList selected(String... values) {
      SelectionList list = new SelectionList();

      for(String value : values) {
         SelectionValue sval = new SelectionValue(value == null ? "" : value, value);
         sval.setState(SelectionValue.STATE_SELECTED);
         list.addSelectionValue(sval);
      }

      return list;
   }

   private static CompositeSelectionValue root(String... values) {
      SelectionList slist = new SelectionList();

      for(String value : values) {
         CompositeSelectionValue cval =
            new CompositeSelectionValue(value == null ? "" : value, value);
         cval.setLevel(0);
         cval.setState(SelectionValue.STATE_SELECTED);
         cval.setSelectionList(new SelectionList());
         slist.addSelectionValue(cval);
      }

      CompositeSelectionValue root = new CompositeSelectionValue();
      root.setLevel(-1);
      root.setSelectionList(slist);
      return root;
   }

   private static SelectionValue node(SelectionTreeVSAssembly tree, int index) {
      return tree.getStateCompositeSelectionValue().getSelectionList().getSelectionValue(index);
   }

   private static Element stateXML(AbstractVSAssembly assembly) throws Exception {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      assembly.writeState(writer, false);
      writer.flush();
      return Tool.parseXML(new StringReader(buf.toString())).getDocumentElement();
   }
}
