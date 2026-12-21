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
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83759: a REAL column declared Double holds Float cells; the MV stores the shortest decimal
 * of each float (123456792f -> 123456790.0), so the exact Double condition value 123456792 found
 * no row (it does without the MV). The cause varies with the cell Java type (Float vs Double), the
 * declared condition type (Double vs Float), the value magnitude (whole values above 2^24) and
 * mv.double.precision; all four are covered, for every operator.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  MVFloatOriginConditionTest.StorageConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVFloatOriginConditionTest {
   @Configuration
   static class StorageConfiguration {
      @Bean
      MVStorage mvStorage(BlobStorageManager blobStorageManager) {
         return new MVStorage(blobStorageManager);
      }
   }

   private static int fileSeq = 0;

   // rows: 0:123456792 1:2^31 2:0.1 3:2.718 4:null 5:NaN 6:-0.1 7:0.1
   private static Object[][] floatData() {
      return new Object[][] {
         { "id", "rl" },
         { "a", 123456792f }, { "b", 2147483648f }, { "c", 0.1f }, { "d", 2.718f },
         { "e", null }, { "f", Float.NaN }, { "g", -0.1f }, { "h", 0.1f }
      };
   }

   // rows: 0:123456790.0 1:123456792.0 2:0.1 3:0.1 + 1E-9 4:2147483648.0 5:2147483600.0
   private static Object[][] doubleData() {
      return new Object[][] {
         { "id", "rl" },
         { "a", 123456790.0 }, { "b", 123456792.0 }, { "c", 0.1 }, { "d", 0.1 + 1E-9 },
         { "e", 2147483648.0 }, { "f", 2147483600.0 }
      };
   }

   private static ColumnRef column(String name, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(type);
      return ref;
   }

   private static MVDef definition(String declared) {
      MVDef def = mock(MVDef.class);
      List<MVColumn> columns = new ArrayList<>();
      columns.add(new MVColumn(column("id", "string"), true));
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

   private static XBinaryCondition cond(String op, Object val) {
      return new XBinaryCondition(new XExpression("rl", XExpression.FIELD),
                                  new XExpression(val, XExpression.VALUE), op);
   }

   private static XBinaryCondition not(String op, Object val) {
      XBinaryCondition cond = cond(op, val);
      cond.setIsNot(true);
      return cond;
   }

   /** The condition value as the declared condition type delivers it. */
   private static Object typed(boolean floatType, double val) {
      return floatType ? (Object) Float.valueOf((float) val) : (Object) Double.valueOf(val);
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

   /** Build, write, reload; unflag the column before writing to simulate a pre-fix MV. */
   private interface Check {
      void run(MV mv, SubMV sub) throws Exception;
   }

   private void withMv(Object[][] data, String declared, String precision, boolean unflag,
                       Check check) throws Exception
   {
      String oldPrecision = SreeEnv.getProperty("mv.double.precision");
      SreeEnv.setProperty("mv.double.precision", precision);
      BlockFile file = null;

      try {
         MVBuilder builder = new MVBuilder(new DefaultTableLens(data), definition(declared), false);
         Iterator<SubMV> iter = builder.getSubMVs();
         assertTrue(iter.hasNext());
         SubMV built = iter.next();

         file = new CacheBlockFile("mvfloat83759-" + (fileSeq++) + ".dat");
         built.write(file);
         SubMV sub = SubMV.get(file);
         assertNotNull(sub);

         if(unflag) {
            // rewrite the block with the marker cleared: a block of type 1, as written before
            MVDoubleColumn col = (MVDoubleColumn) sub.getIndex(sub.indexOfHeader("rl"));
            assertTrue(col.isFloatOrigin());
            col.setFloatOrigin(false);
            BlockFile file0 = file;
            file = new CacheBlockFile("mvfloat83759-" + (fileSeq++) + ".dat");
            sub.write(file);
            SubMV.removeMap(file0);
            file0.delete();
            sub = SubMV.get(file);
         }

         check.run(builder.getMV(), sub);
      }
      finally {
         SreeEnv.setProperty("mv.double.precision", oldPrecision);

         if(file != null) {
            SubMV.removeMap(file);
            file.delete();
         }
      }
   }

   /**
    * The rows of a range condition without the NaN row: a NaN cell passes the negated comparisons
    * of the range scan (the same with and without the float flag, not part of this bug).
    */
   private static List<Integer> range(MV mv, SubMV sub, XNode node) {
      List<Integer> result = new ArrayList<>(rows(mv, sub, node));
      result.remove(Integer.valueOf(5));
      return result;
   }

   private static void checkFloatCells(MV mv, SubMV sub, boolean ft, String msg) {
      // = : the typed whole value matches the float cell, as without the MV
      assertEquals(List.of(0), rows(mv, sub, cond("=", typed(ft, 123456792))), msg);
      assertEquals(List.of(0), rows(mv, sub, cond("=", typed(ft, 123456790))), msg);
      assertEquals(List.of(1), rows(mv, sub, cond("=", typed(ft, 2147483648d))), msg);
      assertEquals(List.of(2, 7), rows(mv, sub, cond("=", typed(ft, 0.1))), msg);
      assertEquals(List.of(3), rows(mv, sub, cond("=", typed(ft, 2.718))), msg);
      assertEquals(List.of(6), rows(mv, sub, cond("=", typed(ft, -0.1))), msg);
      assertEquals(List.of(), rows(mv, sub, cond("=", typed(ft, 5))), msg);

      // IN, short list and hashed list
      assertEquals(List.of(0, 2, 7),
                   rows(mv, sub, cond("IN", new Object[] { typed(ft, 123456792), typed(ft, 0.1) })),
                   msg);
      assertEquals(List.of(0, 1, 3),
                   rows(mv, sub, cond("IN", new Object[] { typed(ft, 123456790),
                                                           typed(ft, 2147483648d),
                                                           typed(ft, 2.718) })), msg);
      Object[] many = new Object[20];

      for(int i = 0; i < many.length; i++) {
         many[i] = typed(ft, 100 + i);
      }

      many[5] = typed(ft, 123456792);
      many[9] = typed(ft, 0.1);
      assertEquals(List.of(0, 2, 7), rows(mv, sub, cond("IN", many)), msg);

      // ranges
      assertEquals(List.of(2, 3, 6, 7), range(mv, sub, cond("<", typed(ft, 123456792))), msg);
      assertEquals(List.of(0, 2, 3, 6, 7), range(mv, sub, cond("<=", typed(ft, 123456792))), msg);
      assertEquals(List.of(2, 3, 6, 7), range(mv, sub, cond("<", typed(ft, 123456790))), msg);
      assertEquals(List.of(0, 2, 3, 6, 7), range(mv, sub, cond("<=", typed(ft, 123456790))), msg);
      assertEquals(List.of(1), range(mv, sub, cond(">", typed(ft, 123456792))), msg);
      assertEquals(List.of(0, 1), range(mv, sub, cond(">=", typed(ft, 123456792))), msg);
      assertEquals(List.of(1), range(mv, sub, cond(">", typed(ft, 123456790))), msg);
      assertEquals(List.of(0, 1), range(mv, sub, cond(">=", typed(ft, 123456790))), msg);
      assertEquals(List.of(0, 1, 3), range(mv, sub, cond(">", typed(ft, 0.1))), msg);
      assertEquals(List.of(0, 1, 2, 3, 7), range(mv, sub, cond(">=", typed(ft, 0.1))), msg);
      assertEquals(List.of(6), range(mv, sub, cond("<", typed(ft, 0.1))), msg);
      assertEquals(List.of(2, 6, 7), range(mv, sub, cond("<=", typed(ft, 0.1))), msg);
      assertEquals(List.of(0, 2, 3, 7),
                   range(mv, sub, cond("BETWEEN", new Object[] { typed(ft, 0.1), typed(ft, 123456792) })), msg);
      assertEquals(List.of(0, 1),
                   range(mv, sub, cond("BETWEEN", new Object[] { typed(ft, 123456790), typed(ft, 2147483648d) })), msg);

      // NOT (null and NaN rows are not an inequality of a number, nulls are never selected)
      List<Integer> notEq = rows(mv, sub, not("=", typed(ft, 123456792)));
      assertFalse(notEq.contains(0), msg);
      assertFalse(notEq.contains(4), msg);
      assertTrue(notEq.containsAll(List.of(1, 2, 3, 6, 7)), msg);
      List<Integer> notIn = rows(mv, sub, not("IN", new Object[] { typed(ft, 123456790),
                                                                   typed(ft, 0.1) }));
      assertFalse(notIn.contains(0), msg);
      assertFalse(notIn.contains(2), msg);
      assertFalse(notIn.contains(7), msg);
      assertFalse(notIn.contains(4), msg);
      assertTrue(notIn.containsAll(List.of(1, 3, 6)), msg);

      // the NaN and null rows never match a value
      assertFalse(rows(mv, sub, cond("=", typed(ft, 0.1))).contains(5), msg);
   }

   @Test
   void doubleDeclaredDoubleCondition() throws Exception {
      withMv(floatData(), "double", "true", false, (mv, sub) -> {
         MVDoubleColumn col = (MVDoubleColumn) sub.getIndex(sub.indexOfHeader("rl"));
         assertTrue(col.isFloatOrigin(), "the marker survives the write/read");
         // storage is unchanged: the shortest decimal
         assertEquals(123456790.0, col.getValue(0), 0);
         assertEquals(0.1, col.getValue(2), 0);
         checkFloatCells(mv, sub, false, "double declared");
      });
   }

   @Test
   void floatDeclaredFloatCondition() throws Exception {
      withMv(floatData(), "float", "true", false,
             (mv, sub) -> checkFloatCells(mv, sub, true, "float declared"));
   }

   @Test
   void floatDeclaredDoubleCondition() throws Exception {
      withMv(floatData(), "float", "true", false,
             (mv, sub) -> checkFloatCells(mv, sub, false, "float declared, double value"));
   }

   @Test
   void doubleDeclaredFloatCondition() throws Exception {
      withMv(floatData(), "double", "true", false,
             (mv, sub) -> checkFloatCells(mv, sub, true, "double declared, float value"));
   }

   /** Items a selection list reads back from the column select their own rows. */
   @Test
   void listItemsSelectTheirRows() throws Exception {
      withMv(floatData(), "double", "true", false, (mv, sub) -> {
         MVMeasureColumn col = (MVMeasureColumn) sub.getIndex(sub.indexOfHeader("rl"));

         for(int i : new int[] { 0, 1, 2, 3, 6, 7 }) {
            double item = Double.longBitsToDouble(col.getDimValue(i));
            assertTrue(rows(mv, sub, cond("=", item)).contains(i), "item " + i);
         }
      });
   }

   /** A genuine Double column is compared exactly: 123456790.0 and 123456792.0 stay apart. */
   @Test
   void doubleCellsStayExact() throws Exception {
      for(String declared : new String[] { "double", "float" }) {
         withMv(doubleData(), declared, "true", false, (mv, sub) -> {
            MVDoubleColumn col = (MVDoubleColumn) sub.getIndex(sub.indexOfHeader("rl"));
            assertFalse(col.isFloatOrigin());
            assertEquals(List.of(1), rows(mv, sub, cond("=", 123456792.0)));
            assertEquals(List.of(0), rows(mv, sub, cond("=", 123456790.0)));
            assertEquals(List.of(2), rows(mv, sub, cond("=", 0.1)));
            assertEquals(List.of(3), rows(mv, sub, cond("=", 0.1 + 1E-9)));
            assertEquals(List.of(4), rows(mv, sub, cond("=", 2147483648.0)));
            assertEquals(List.of(5), rows(mv, sub, cond("=", 2147483600.0)));
            assertEquals(List.of(1),
                         rows(mv, sub, cond("IN", new Object[] { 123456792.0 })));
            assertEquals(List.of(1, 4, 5), rows(mv, sub, cond(">", 123456790.0)));
            assertEquals(List.of(0, 2, 3), rows(mv, sub, cond("<", 123456792.0)));
         });
      }
   }

   /** An MV written before the marker existed (type 1 block) compares the exact value. */
   @Test
   void mvWithoutMarkerKeepsOldBehavior() throws Exception {
      withMv(floatData(), "double", "true", true, (mv, sub) -> {
         MVDoubleColumn col = (MVDoubleColumn) sub.getIndex(sub.indexOfHeader("rl"));
         assertFalse(col.isFloatOrigin());
         assertEquals(List.of(), rows(mv, sub, cond("=", 123456792.0)));
         assertEquals(List.of(0), rows(mv, sub, cond("=", 123456790.0)));
         assertEquals(List.of(), rows(mv, sub, cond("=", 2147483648d)));
         assertEquals(List.of(1), range(mv, sub, cond(">", 123456792.0)));
         assertEquals(List.of(2, 7), rows(mv, sub, cond("=", 0.1)));
      });
   }

   /** mv.double.precision=false already compares as a float: unchanged. */
   @Test
   void floatPrecisionUnchanged() throws Exception {
      withMv(floatData(), "double", "false", false, (mv, sub) -> {
         assertFalse(sub.getIndex(sub.indexOfHeader("rl")) instanceof MVDoubleColumn);
         assertEquals(List.of(0), rows(mv, sub, cond("=", 123456792.0)));
         assertEquals(List.of(0), rows(mv, sub, cond("=", 123456790.0)));
         assertEquals(List.of(1), rows(mv, sub, cond("=", 2147483648d)));
         assertEquals(List.of(2, 7), rows(mv, sub, cond("=", 0.1)));
      });
   }
}
