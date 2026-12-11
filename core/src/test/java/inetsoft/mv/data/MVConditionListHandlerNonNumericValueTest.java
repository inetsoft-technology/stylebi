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
package inetsoft.mv.data;

import inetsoft.mv.MVDef;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.asset.BoundTableAssembly;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.XBinaryCondition;
import inetsoft.uql.jdbc.XFilterNodeItem;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83269: a String variable value that is not a number (e.g. abc from a text input) on a
 * numeric mv column was turned into the default value 0 and matched the rows holding 0. It
 * must match no row, the negated condition the non-null rows, as in sql and in memory, for
 * every operator. A one of leaves such text out of its list.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVConditionListHandlerNonNumericValueTest {
   private static final double NULL = Tool.NULL_DOUBLE;
   private static final double[] VALS = { 0, 1, 2, 2, 3, 0, NULL };

   @Test
   void nonNumericTextMatchesNoRow() throws Exception {
      for(String type : new String[] { XSchema.INTEGER, XSchema.LONG }) {
         for(int o : new int[] { XCondition.EQUAL_TO, XCondition.LESS_THAN,
                                 XCondition.GREATER_THAN, XCondition.ONE_OF })
         {
            for(boolean equal : new boolean[] { false, true }) {
               assertEquals(List.of(), rows(type, o, equal, false, "abc"),
                            type + " op " + o + " equal " + equal);
               assertEquals(List.of(0, 1, 2, 3, 4, 5), rows(type, o, equal, true, "abc"),
                            type + " negated op " + o + " equal " + equal);
            }
         }

         assertEquals(List.of(), rows(type, XCondition.BETWEEN, false, false, "abc", "2"));
         assertEquals(List.of(), rows(type, XCondition.BETWEEN, false, false, "0", "abc"));
         assertEquals(List.of(0, 1, 2, 3, 4, 5),
                      rows(type, XCondition.BETWEEN, false, true, "abc", "2"));
      }
   }

   /** Bug #83563: a blank variable (a cleared text input) is not a number, it matches no row. */
   @Test
   void blankVariableMatchesNoRow() throws Exception {
      for(String type : new String[] { XSchema.INTEGER, XSchema.LONG }) {
         for(int o : new int[] { XCondition.EQUAL_TO, XCondition.LESS_THAN,
                                 XCondition.GREATER_THAN, XCondition.ONE_OF })
         {
            assertEquals(List.of(), rows(type, o, false, false, ""), type + " op " + o);
            assertEquals(List.of(0, 1, 2, 3, 4, 5), rows(type, o, false, true, ""),
                         type + " negated op " + o);
         }

         assertEquals(List.of(), rows(type, XCondition.BETWEEN, false, false, "", "2"));
         // the blank item of a list is left out, as a text that is not a number
         assertEquals(List.of(0, 5), rows(type, XCondition.ONE_OF, false, false, ",0"));
      }
   }

   @Test
   void numbersAreUnchanged() throws Exception {
      for(String type : new String[] { XSchema.INTEGER, XSchema.LONG }) {
         assertEquals(List.of(0, 5), rows(type, XCondition.EQUAL_TO, false, false, "0"));
         assertEquals(List.of(0, 1, 5), rows(type, XCondition.LESS_THAN, false, false, "2"));
         assertEquals(List.of(4), rows(type, XCondition.GREATER_THAN, false, false, "2"));
         assertEquals(List.of(2, 3), rows(type, XCondition.ONE_OF, false, false, "2"));
         assertEquals(List.of(1, 2, 3), rows(type, XCondition.BETWEEN, false, false, "1", "2"));
      }
   }

   @Test
   void oneOfLeavesOutTheText() throws Exception {
      assertEquals(List.of(0, 5), rows(XSchema.INTEGER, XCondition.ONE_OF, false, false,
                                       "abc,0"));
      assertEquals(List.of(2, 3, 4), rows(XSchema.INTEGER, XCondition.ONE_OF, false, false,
                                         "2,abc,3"));
   }

   private static List<Integer> rows(String type, int op, boolean equal, boolean negated,
                                     String... texts)
      throws Exception
   {
      AssetCondition cond = new AssetCondition();
      cond.setType(type);
      cond.setOperation(op);
      cond.setEqual(equal);
      cond.setNegated(negated);
      VariableTable vars = new VariableTable();

      for(int i = 0; i < texts.length; i++) {
         if(texts[i] != null) {
            cond.addValue(new UserVariable("p" + i));
            vars.put("p" + i, texts[i]);
         }
      }

      return rows(type, cond, vars);
   }

   private static List<Integer> rows(String type, AssetCondition cond, VariableTable vars)
      throws Exception
   {
      BoundTableAssembly table = mock(BoundTableAssembly.class);
      MVDef def = mock(MVDef.class);
      MVConditionListHandler handler =
         new MVConditionListHandler(table, mock(MV.class), vars, def);
      AttributeRef ref = new AttributeRef(null, "col");
      ref.setDataType(type);
      XFilterNodeItem item = handler.createItem(new ConditionItem(ref, cond, 0), vars);
      XBinaryCondition node = (XBinaryCondition) item.getNode();

      MVIntColumn col = new MVIntColumn(VALS.length, 0, 3);

      for(int i = 0; i < VALS.length; i++) {
         col.setValue(i, VALS[i]);
      }

      DefaultTableBlock block = mock(DefaultTableBlock.class);
      when(block.indexOfHeader(anyString())).thenReturn(0);
      SubMV sub = new SubMV(new XDimIndex[] { col }, block);
      Field f = SubMV.class.getDeclaredField("rtdims");
      f.setAccessible(true);
      f.set(sub, new XDimIndex[] { col });

      BitSet set = sub.getRows(node);
      List<Integer> rows = new ArrayList<>();

      for(int i = 0; i < VALS.length; i++) {
         if(set != null && set.get(i)) {
            rows.add(i);
         }
      }

      return rows;
   }
}
