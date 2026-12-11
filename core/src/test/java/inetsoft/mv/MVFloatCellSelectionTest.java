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
package inetsoft.mv;

import inetsoft.mv.data.*;
import inetsoft.mv.data.BitSet;
import inetsoft.mv.fs.BlockFile;
import inetsoft.mv.fs.internal.CacheBlockFile;
import inetsoft.sree.SreeEnv;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.XNode;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.XBinaryCondition;
import inetsoft.uql.jdbc.XExpression;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83426: an MV built over Float cells (a REAL column) stores the decimal value of each
 * float, so the item a selection list reads back is 0.1 and the =, IN and range conditions built
 * from that item find the rows. The cells used to be widened (0.10000000149011612) and no row
 * matched the decimal condition value.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  MVFloatCellSelectionTest.StorageConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVFloatCellSelectionTest {
   @Configuration
   static class StorageConfiguration {
      @Bean
      MVStorage mvStorage(BlobStorageManager blobStorageManager) {
         return new MVStorage(blobStorageManager);
      }
   }

   private static int fileSeq = 0;

   // rows: 0.1 0.15 0.5 null 0.1 -0.1
   private static Object[][] data() {
      return new Object[][] {
         { "id", "rl" },
         { "a", 0.1f }, { "b", 0.15f }, { "c", 0.5f }, { "d", null }, { "e", 0.1f },
         { "f", -0.1f }
      };
   }

   private static ColumnRef column(String name, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(type);
      return ref;
   }

   private static MVDef definition() {
      return definition("double");
   }

   private static MVDef definition(String declared) {
      MVDef def = mock(MVDef.class);
      List<MVColumn> columns = new ArrayList<>();
      columns.add(new MVColumn(column("id", "string"), true));
      // a REAL column is declared double while its cells are Float
      columns.add(new MVColumn(column("rl", declared), false));
      when(def.getColumns()).thenReturn(columns);
      when(def.getBreakColumn()).thenReturn(null);
      when(def.getColumn(anyString(), anyBoolean())).thenAnswer(inv -> {
         for(MVColumn col : columns) {
            if(col.getName().equals(inv.getArgument(0)) &&
               col.isDimension() == (boolean) inv.getArgument(1))
            {
               return col;
            }
         }

         return null;
      });
      return def;
   }

   private static XBinaryCondition cond(String col, String op, Object val) {
      return new XBinaryCondition(new XExpression(col, XExpression.FIELD),
                                  new XExpression(val, XExpression.VALUE), op);
   }

   private static List<Integer> rows(MV mv, SubMV sub, XNode node) {
      BitSet set = sub.getRows(mv.fixFilter(node).get(0));
      List<Integer> result = new ArrayList<>();
      org.roaringbitmap.IntIterator iter = set.intIterator();

      while(iter.hasNext()) {
         result.add(iter.next());
      }

      return result;
   }

   private void check(String precision) throws Exception {
      String oldPrecision = SreeEnv.getProperty("mv.double.precision");
      SreeEnv.setProperty("mv.double.precision", precision);
      BlockFile file = null;

      try {
         MVBuilder builder = new MVBuilder(new DefaultTableLens(data()), definition(), false);
         Iterator<SubMV> iter = builder.getSubMVs();
         assertTrue(iter.hasNext());
         SubMV built = iter.next();
         file = new CacheBlockFile("mvfloat83426-" + (fileSeq++) + ".dat");
         built.write(file);
         SubMV sub = SubMV.get(file);
         MV mv = builder.getMV();
         assertNotNull(sub);

         // the item read back from the MV is the decimal value
         MVMeasureColumn col = (MVMeasureColumn) sub.getIndex(sub.indexOfHeader("rl"));
         assertEquals(0.1, col.getValue(0), 0);
         assertEquals(0.15, col.getValue(1), 0);
         assertEquals(0.5, col.getValue(2), 0);
         assertEquals(Tool.NULL_DOUBLE, col.getValue(3), 0);
         assertEquals(-0.1, col.getValue(5), 0);

         // the condition value of a selected 0.1 item
         assertEquals(List.of(0, 4), rows(mv, sub, cond("rl", "=", 0.1)));
         assertEquals(List.of(0, 4),
                      rows(mv, sub, cond("rl", "IN", new Object[] { 0.1 })));
         assertEquals(List.of(0, 1, 4),
                      rows(mv, sub, cond("rl", "IN", new Object[] { 0.1, 0.15 })));
         assertEquals(List.of(5), rows(mv, sub, cond("rl", "=", -0.1)));
         // a range condition must not lose the 0.1 rows
         assertEquals(List.of(0, 4, 5), rows(mv, sub, cond("rl", "<=", 0.1)));
         assertEquals(List.of(1, 2), rows(mv, sub, cond("rl", ">", 0.1)));
      }
      finally {
         SreeEnv.setProperty("mv.double.precision", oldPrecision);

         if(file != null) {
            SubMV.removeMap(file);
            file.delete();
         }
      }
   }

   @Test
   void doublePrecisionMvFindsFloatCellsByDecimalValue() throws Exception {
      check("true");
   }

   // rows: 0:0.1 1:0.15 2:0.5 3:null 4:0.1 5:-0.1 6:0.3333333 7:2.718 8:123456792 9:2^31 10:1E10
   private static Object[][] wideData() {
      return new Object[][] {
         { "id", "rl" },
         { "a", 0.1f }, { "b", 0.15f }, { "c", 0.5f }, { "d", null }, { "e", 0.1f },
         { "f", -0.1f }, { "g", 0.3333333f }, { "h", 2.718f }, { "i", 123456792f },
         { "j", 2147483648f }, { "k", 1E10f }
      };
   }

   private void checkWide(String precision, String declared) throws Exception {
      String oldPrecision = SreeEnv.getProperty("mv.double.precision");
      SreeEnv.setProperty("mv.double.precision", precision);
      boolean floatCol = "false".equals(precision);
      BlockFile file = null;

      try {
         MVBuilder builder = new MVBuilder(new DefaultTableLens(wideData()),
                                           definition(declared), false);
         Iterator<SubMV> iter = builder.getSubMVs();
         assertTrue(iter.hasNext());
         SubMV built = iter.next();
         file = new CacheBlockFile("mvfloat83426-" + (fileSeq++) + ".dat");
         built.write(file);
         SubMV sub = SubMV.get(file);
         MV mv = builder.getMV();
         assertNotNull(sub);
         String msg = precision + "/" + declared;

         assertEquals(List.of(0, 4), rows(mv, sub, cond("rl", "=", 0.1)), msg);
         assertEquals(List.of(1), rows(mv, sub, cond("rl", "=", 0.15)), msg);
         assertEquals(List.of(6), rows(mv, sub, cond("rl", "=", 0.3333333)), msg);
         assertEquals(List.of(7), rows(mv, sub, cond("rl", "=", 2.718)), msg);
         assertEquals(List.of(5), rows(mv, sub, cond("rl", "=", -0.1)), msg);
         assertEquals(List.of(0, 4), rows(mv, sub, cond("rl", "IN", new Object[] { 0.1 })), msg);
         assertEquals(List.of(0, 1, 4),
                      rows(mv, sub, cond("rl", "IN", new Object[] { 0.1, 0.15 })), msg);

         Object[] many = new Object[20];

         for(int i = 0; i < many.length; i++) {
            many[i] = 100.0 + i;
         }

         many[5] = 0.1;
         assertEquals(List.of(0, 4), rows(mv, sub, cond("rl", "IN", many)), msg);

         assertEquals(List.of(1, 2, 6, 7, 8, 9, 10), rows(mv, sub, cond("rl", ">", 0.1)), msg);
         assertEquals(List.of(5), rows(mv, sub, cond("rl", "<", 0.1)), msg);

         XBinaryCondition not = cond("rl", "=", 0.1);
         not.setIsNot(true);
         assertEquals(List.of(1, 2, 5, 6, 7, 8, 9, 10), rows(mv, sub, not), msg);

         XBinaryCondition notIn = cond("rl", "IN", new Object[] { 0.1, 0.15 });
         notIn.setIsNot(true);
         assertEquals(List.of(2, 5, 6, 7, 8, 9, 10), rows(mv, sub, notIn), msg);

         // the items a list shows select exactly their rows (true: #83759 not covered here)
         MVMeasureColumn col = (MVMeasureColumn) sub.getIndex(sub.indexOfHeader("rl"));
         int last = floatCol ? 10 : 7;

         for(int i = 0; i <= last; i++) {
            if(i == 3) {
               continue;
            }

            double item = Double.longBitsToDouble(col.getDimValue(i));
            assertTrue(rows(mv, sub, cond("rl", "=", item)).contains(i), msg + " item " + i);
         }

         if(floatCol) {
            assertEquals(0.1, Double.longBitsToDouble(col.getDimValue(0)), 0);
            assertEquals(2.718, Double.longBitsToDouble(col.getDimValue(7)), 0);
            assertEquals(List.of(8), rows(mv, sub, cond("rl", "=", 123456792)), msg);
            assertEquals(List.of(8), rows(mv, sub, cond("rl", "=", 123456789)), msg);
            assertEquals(List.of(9), rows(mv, sub, cond("rl", "=", 2147483648d)), msg);
            assertEquals(List.of(10), rows(mv, sub, cond("rl", "=", 1E10)), msg);
         }
      }
      finally {
         SreeEnv.setProperty("mv.double.precision", oldPrecision);

         if(file != null) {
            SubMV.removeMap(file);
            file.delete();
         }
      }
   }

   @Test
   void floatMvSelectsByDecimalValue() throws Exception {
      checkWide("false", "double");
   }

   @Test
   void floatMvSelectsByDecimalValueFloatDeclared() throws Exception {
      checkWide("false", "float");
   }

   @Test
   void doubleMvSelectsByDecimalValueFloatDeclared() throws Exception {
      checkWide("true", "float");
   }

   @Test
   void doubleMvSelectsByDecimalValueWide() throws Exception {
      checkWide("true", "double");
   }
}
