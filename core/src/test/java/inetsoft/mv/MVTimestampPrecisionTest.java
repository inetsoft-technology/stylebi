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
package inetsoft.mv;

import inetsoft.mv.MVDef.MVContainer;
import inetsoft.mv.data.*;
import inetsoft.mv.data.BitSet;
import inetsoft.mv.fs.BlockFile;
import inetsoft.mv.fs.internal.CacheBlockFile;
import inetsoft.report.TableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.XNode;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.XBinaryCondition;
import inetsoft.uql.jdbc.XExpression;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.sql.Timestamp;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83422: a timestamp (and a DATE column that delivers timestamps, e.g. an Oracle DATE)
 * must keep the value the database returns in the MV: the milliseconds, the time of day, the
 * first second of the epoch and the values after 2106, whatever the order of the rows.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, PluginsTestConfiguration.class,
                                  SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class MVTimestampPrecisionTest {
   private static final long TWO_32 = 4294967296L * 1000L;

   @AfterEach
   void removeFiles() {
      for(BlockFile file : files) {
         SubMV.removeMap(file);
         file.delete();
      }

      files.clear();
   }

   @Test
   void timestampKeepsMillisecondsEpochAndValuesBeyond2106() throws Exception {
      long[] ms = {
         Timestamp.valueOf("2020-02-29 23:59:59.997").getTime(),
         Timestamp.valueOf("2020-03-01 00:00:00.500").getTime(),
         0L, 500L, 1000L,
         TWO_32 - 1000L, TWO_32, TWO_32 + 5000L, TWO_32 + 123L
      };
      Built built = build(stamps(ms), XSchema.TIME_INSTANT);

      assertInstanceOf(MVDoubleColumn.class, built.column());
      assertEquals(Timestamp.class, built.mv.getTypes()[0]);
      assertArrayEquals(toDouble(ms), built.values(), 0);
   }

   @Test
   void timestampIsTheSameWhereverANullOrNegativeValueIs() throws Exception {
      long ms = Timestamp.valueOf("2020-02-29 23:59:59.997").getTime();
      long neg = -86400123L;
      Object[][] orders = {
         { null, new Timestamp(ms), new Timestamp(0), new Timestamp(500) },
         { new Timestamp(ms), new Timestamp(0), new Timestamp(500), null },
         { new Timestamp(neg), new Timestamp(ms), new Timestamp(0), new Timestamp(500) },
         { new Timestamp(ms), new Timestamp(0), new Timestamp(500), new Timestamp(neg) },
         { new Timestamp(ms), null, new Timestamp(neg), new Timestamp(500) }
      };

      for(Object[] order : orders) {
         Built built = build(order, XSchema.TIME_INSTANT);
         double[] vals = built.values();
         assertInstanceOf(MVDoubleColumn.class, built.column());

         for(int i = 0; i < order.length; i++) {
            double expected = order[i] == null ? Tool.NULL_DOUBLE :
               ((Timestamp) order[i]).getTime();
            assertEquals(expected, vals[i], 0, Arrays.toString(order) + " row " + i);
         }
      }
   }

   @Test
   void dateColumnWithTimestampValuesKeepsTheTimeOfDay() throws Exception {
      Timestamp[] vals = {
         Timestamp.valueOf("2020-02-29 13:45:30.0"),
         Timestamp.valueOf("2020-02-29 00:10:00.0"),
         Timestamp.valueOf("2020-03-01 23:59:59.0")
      };
      // leading nulls are skipped when the column type is decided
      Object[] data = { null, vals[0], vals[1], null, vals[2] };
      Built built = build(data, XSchema.DATE);

      assertInstanceOf(MVDoubleColumn.class, built.column());
      assertEquals(Timestamp.class, built.mv.getTypes()[0]);
      assertArrayEquals(new double[] {
         Tool.NULL_DOUBLE, vals[0].getTime(), vals[1].getTime(), Tool.NULL_DOUBLE,
         vals[2].getTime() }, built.values(), 0);
   }

   @Test
   void realSqlDateStaysADay() throws Exception {
      java.sql.Date d1 = new java.sql.Date(Timestamp.valueOf("2020-02-29 13:45:30.0").getTime());
      java.sql.Date d2 = new java.sql.Date(Timestamp.valueOf("2020-03-01 00:00:00.0").getTime());
      Built built = build(new Object[] { d1, d2, null }, XSchema.DATE);

      assertInstanceOf(MVDateIntColumn.class, built.column());
      assertEquals(java.sql.Date.class, built.mv.getTypes()[0]);
      double[] vals = built.values();
      assertEquals(Timestamp.valueOf("2020-02-29 00:00:00.0").getTime(), vals[0], 0);
      assertEquals(Timestamp.valueOf("2020-03-01 00:00:00.0").getTime(), vals[1], 0);
      assertEquals(Tool.NULL_DOUBLE, vals[2], 0);
   }

   @Test
   void queryReturnsTimestampObjects() throws Exception {
      Timestamp t1 = Timestamp.valueOf("2020-02-29 13:45:30.123");
      Timestamp t2 = Timestamp.valueOf("2020-03-01 08:00:00.5");
      Object[] data = { t1, null, t2 };

      // a timestamp column and a DATE column that delivers timestamps
      for(String type : new String[] { XSchema.TIME_INSTANT, XSchema.DATE }) {
         Built built = build(data, type);
         TableLens result = query(built,
            new AggregateRef(column("dt", type), AggregateFormula.MAX),
            new AggregateRef(column("dt", type), AggregateFormula.MIN));
         int last = result.getRowCount() - 1;
         assertEquals(t2, result.getObject(last, 0), type);
         assertEquals(t1, result.getObject(last, 1), type);
         assertEquals(Timestamp.class, result.getObject(last, 0).getClass(), type);
         assertEquals(Timestamp.class, result.getObject(last, 1).getClass(), type);
      }
   }

   @Test
   void realDateQueryStillReturnsDates() throws Exception {
      java.sql.Date d = new java.sql.Date(Timestamp.valueOf("2020-02-29 00:00:00.0").getTime());
      Built built = build(new Object[] { d }, XSchema.DATE);
      TableLens result = query(built,
         new AggregateRef(column("dt", XSchema.DATE), AggregateFormula.MAX));
      Object val = result.getObject(result.getRowCount() - 1, 0);
      assertEquals(java.sql.Date.class, val.getClass());
      assertEquals(d, val);
   }

   @Test
   void rangeConditionsOnATimestampColumn() throws Exception {
      Timestamp t0 = new Timestamp(0L);
      Timestamp t1 = Timestamp.valueOf("2020-02-29 23:59:59.997");
      Timestamp t2 = Timestamp.valueOf("2020-03-01 00:00:00.0");
      Timestamp t3 = Timestamp.valueOf("2020-03-01 00:00:00.5");
      Timestamp t4 = new Timestamp(TWO_32 + 123L);
      Timestamp t5 = new Timestamp(-86400123L);
      // rows:        0   1   2   3   4     5     6
      Object[] data = { t1, t0, t2, null, t3, t4, t5 };

      for(String type : new String[] { XSchema.TIME_INSTANT, XSchema.DATE }) {
         Built built = build(data, type);
         assertEquals(List.of(0), rows(built, cond(">=", t1), cond("<", t2)), type);
         assertEquals(List.of(2, 4, 5), rows(built, cond(">=", t2)), type);
         assertEquals(List.of(4, 5), rows(built, cond(">", t2)), type);
         assertEquals(List.of(4), rows(built, cond("=", t3)), type);
         assertEquals(List.of(), rows(built, cond("=", new Timestamp(t3.getTime() - 1L))
            ), type);
         assertEquals(List.of(1, 6), rows(built, cond("<", new Timestamp(500L))), type);
         assertEquals(List.of(0, 1, 2, 6), rows(built, cond("<=", t2)), type);
         assertEquals(List.of(1), rows(built, cond(">=", t0), cond("<=", new Timestamp(999L))),
                      type);
         assertEquals(List.of(3), rows(built, cond("null", null)), type);
         assertEquals(List.of(0, 1, 2, 4, 5, 6), rows(built, notNull()), type);
      }
   }

   @Test
   void blocksWrittenByAnOlderVersionAreReadAndMergedWithNewBlocks() throws Exception {
      long ms = Timestamp.valueOf("2020-02-29 23:59:59.997").getTime();
      long sec = ms / 1000 * 1000;
      // a block as written before the fix: whole seconds in a MVTimestampIntColumn
      Built old = build(stamps(new long[] { ms, 500L }), XSchema.TIME_INSTANT);
      DefaultTableBlock block = old.subs.get(0).getData();
      Field fm = DefaultTableBlock.class.getDeclaredField("mcols");
      fm.setAccessible(true);
      MVMeasureColumn[] mcols = (MVMeasureColumn[]) fm.get(block);
      MVTimestampIntColumn legacy = new MVTimestampIntColumn(
         null, (Long) field(mcols[0], "fpos"), (BlockFile) field(mcols[0], "file"), 2, true);
      legacy.setValue(0, ms);
      legacy.setValue(1, 500L);
      mcols[0] = legacy;
      BlockFile oldFile = newFile();
      old.subs.get(0).write(oldFile);
      SubMV.removeMap(oldFile);
      SubMV reloaded = SubMV.get(oldFile);
      MVMeasureColumn col = (MVMeasureColumn) reloaded.getIndex(reloaded.indexOfHeader("dt"));
      // existing files stay lossy until the MV is rebuilt
      assertInstanceOf(MVTimestampIntColumn.class, col);
      assertEquals(sec, col.getValue(0), 0);
      assertEquals(Tool.NULL_DOUBLE, col.getValue(1), 0);

      long ms2 = Timestamp.valueOf("2021-01-02 03:04:05.678").getTime();
      Built added = build(stamps(new long[] { ms2, 0L, 750L }), XSchema.TIME_INSTANT);
      reloaded.appendBlock(added.subs.get(0));
      SubMV.removeMap(oldFile);
      SubMV merged = SubMV.get(oldFile);
      col = (MVMeasureColumn) merged.getIndex(merged.indexOfHeader("dt"));

      assertInstanceOf(MVDoubleColumn.class, col);
      assertEquals(sec, col.getValue(0), 0);
      assertEquals(Tool.NULL_DOUBLE, col.getValue(1), 0);
      // the rows of the new block are exact
      assertEquals(ms2, col.getValue(2), 0);
      assertEquals(0L, col.getValue(3), 0);
      assertEquals(750L, col.getValue(4), 0);
   }

   private static Object field(Object obj, String name) throws Exception {
      for(Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
         try {
            Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(obj);
         }
         catch(NoSuchFieldException ex) {
            // try the super class
         }
      }

      throw new NoSuchFieldException(name);
   }

   private static Object[] stamps(long[] ms) {
      Object[] result = new Object[ms.length];

      for(int i = 0; i < ms.length; i++) {
         result[i] = new Timestamp(ms[i]);
      }

      return result;
   }

   private static double[] toDouble(long[] ms) {
      double[] result = new double[ms.length];

      for(int i = 0; i < ms.length; i++) {
         result[i] = ms[i];
      }

      return result;
   }

   private static ColumnRef column(String name, String type) {
      AttributeRef attr = new AttributeRef(null, name);
      attr.setDataType(type);
      ColumnRef ref = new ColumnRef(attr);
      ref.setDataType(type);
      return ref;
   }

   private BlockFile newFile() {
      BlockFile file = new CacheBlockFile("MVTimestampPrecisionTest-" + UUID.randomUUID() + ".dat");
      files.add(file);
      return file;
   }

   /** Build an MV over one column "dt" of the declared type, written to and read back. */
   private Built build(Object[] vals, String type) throws Exception {
      Object[][] data = new Object[vals.length + 1][];
      data[0] = new Object[] { "dt" };

      for(int i = 0; i < vals.length; i++) {
         data[i + 1] = new Object[] { vals[i] };
      }

      List<MVColumn> columns = new ArrayList<>();
      columns.add(new MVColumn(column("dt", type), false));
      MVDef def = new MVDef();
      def.container = new MVContainer(columns, null);

      MVBuilder builder = new MVBuilder(new DefaultTableLens(data), def, false);
      Built built = new Built();
      Iterator<SubMV> it = builder.getSubMVs();

      while(it.hasNext()) {
         SubMV sub = it.next();
         built.subs.add(sub);
         BlockFile file = newFile();
         sub.write(file);
         built.read.add(SubMV.get(file));
      }

      built.mv = builder.getMV();
      assertEquals(1, built.subs.size());
      return built;
   }

   private static XBinaryCondition cond(String op, Object val) {
      return new XBinaryCondition(new XExpression("dt", XExpression.FIELD),
                                  new XExpression(val, XExpression.VALUE), op);
   }

   private static XBinaryCondition notNull() {
      XBinaryCondition cond = cond("null", null);
      cond.setIsNot(true);
      return cond;
   }

   /** Rows of the (single) block matching all the conditions. */
   private static List<Integer> rows(Built built, XNode... conds) {
      BitSet result = null;

      for(XNode node : conds) {
         BitSet rows = built.read.get(0).getRows(built.mv.fixFilter(node).get(0));
         result = result == null ? rows : and(result, rows);
      }

      List<Integer> list = new ArrayList<>();
      org.roaringbitmap.IntIterator iter = result.intIterator();

      while(iter.hasNext()) {
         list.add(iter.next());
      }

      return list;
   }

   private static BitSet and(BitSet a, BitSet b) {
      BitSet result = new BitSet();

      for(int i = 0; i < 100; i++) {
         if(a.get(i) && b.get(i)) {
            result.add(i);
         }
      }

      result.complete();
      return result;
   }

   private TableLens query(Built built, AggregateRef... aggrs) throws Exception {
      GroupRef[] groups = new GroupRef[0];
      boolean[] order = new boolean[0];
      MVQuery query = new MVQuery(built.mv, groups, order, aggrs, aggrs, null);

      for(int i = 0; i < built.read.size(); i++) {
         SubMVQuery sq = new SubMVQuery(groups, order, aggrs, null);
         sq.setBlockIndex(i);
         query.add("b" + i, sq.execute(built.read.get(i)));
      }

      query.complete(true);
      TableLens data = (TableLens) query.getData();
      data.moreRows(Integer.MAX_VALUE);
      assertTrue(data.getRowCount() > 1);
      return data;
   }

   private static final class Built {
      MV mv;
      // the blocks as built, and as read back from their block files
      final List<SubMV> subs = new ArrayList<>();
      final List<SubMV> read = new ArrayList<>();

      MVMeasureColumn column() {
         SubMV sub = read.get(0);
         return (MVMeasureColumn) sub.getIndex(sub.indexOfHeader("dt"));
      }

      double[] values() {
         MVMeasureColumn col = column();
         double[] result = new double[subs.get(0).getData().getRowCount()];

         for(int i = 0; i < result.length; i++) {
            result[i] = col.getValue(i);
         }

         return result;
      }
   }

   private final List<BlockFile> files = new ArrayList<>();
}
