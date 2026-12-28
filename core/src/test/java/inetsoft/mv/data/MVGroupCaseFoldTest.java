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
package inetsoft.mv.data;

import inetsoft.mv.MVDef;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.jdbc.ClickhouseHelper;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #84772: an MV grouped query must group string values that differ only by case into one
 * group when strings compare case insensitively, as the database GROUP BY of a case
 * insensitive collation and the in-memory SummaryFilter do without the MV, and as the MV
 * equals/in condition does since Bug #83416. Each block is grouped by a real
 * {@link GroupedTableBlock} (sub level) and merged by a real {@link MVQuery} (coordinator).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class MVGroupCaseFoldTest {
   @Test
   void groupedCountFoldsCaseVariantsAcrossBlocks() throws Exception {
      withCaseSensitive(false, () -> {
         // block 2 holds both variants, so a coalesce that re-adds a sub result as a raw
         // value (count + 1) would be caught
         Map<Object, Double> result = run(AggregateFormula.COUNT_ALL, true,
            block("abc", 1, "x", 2),
            block("abc", 3, "ABC", 4, "ABC", 5, "abc", 6));
         assertEquals(map("ABC", 5.0, "x", 1.0), result);
      });
   }

   @Test
   void representativeDoesNotDependOnBlockOrder() throws Exception {
      withCaseSensitive(false, () -> {
         Map<Object, Double> first = run(AggregateFormula.COUNT_ALL, true,
            block("abc", 1, "abc", 2), block("ABC", 3));
         Map<Object, Double> second = run(AggregateFormula.COUNT_ALL, true,
            block("ABC", 3), block("abc", 1, "abc", 2));
         assertEquals(map("ABC", 3.0), first);
         assertEquals(map("ABC", 3.0), second);
      });
   }

   @Test
   void countDistinctCountsSharedValueOnceInFoldedGroup() throws Exception {
      withCaseSensitive(false, () -> {
         // 'abc' and 'ABC' share the distinct value 7 inside one block: one distinct value
         Map<Object, Double> result = run(AggregateFormula.COUNT_DISTINCT, true,
            block("abc", 7, "ABC", 7, "abc", 8), block("x", 7));
         assertEquals(map("ABC", 2.0, "x", 1.0), result);
      });
   }

   @Test
   void groupOnlyFoldsCaseVariants() throws Exception {
      withCaseSensitive(false, () -> {
         List<Object> result = runGroupOnly(true,
            new String[] { "b", "A", "a" }, new String[] { "B", "a", "c" });
         assertEquals(Arrays.asList("A", "B", "c"), result);
      });
   }

   @Test
   void caseSensitiveComparisonKeepsVariantsApart() throws Exception {
      withCaseSensitive(true, () -> {
         Map<Object, Double> result = run(AggregateFormula.COUNT_ALL,
            foldOf(Tool.isCaseSensitive(), null, true),
            block("abc", 1, "x", 2),
            block("abc", 3, "ABC", 4, "ABC", 5));
         assertEquals(map("ABC", 2.0, "abc", 2.0, "x", 1.0), result);
      });
   }

   @Test
   void caseSensitiveSourceColumnKeepsVariantsApart() throws Exception {
      withCaseSensitive(false, () -> {
         // a DB-evaluated column of a source whose comparison is case sensitive
         boolean fold = foldOf(false, Boolean.TRUE, true);
         assertFalse(fold);
         Map<Object, Double> result = run(AggregateFormula.COUNT_ALL, fold,
            block("abc", 1), block("ABC", 2, "abc", 3));
         assertEquals(map("ABC", 1.0, "abc", 2.0), result);
      });
   }

   @Test
   void foldFlagFollowsTheConditionRule() {
      boolean[] strings = { true, true, false };
      // global case sensitive: nothing folds
      assertArrayEquals(new boolean[] { false, false, false },
                        MVQueryBuilder.getFoldGroups(true, null, strings, i -> true));
      // unknown source rule: every string dictionary group follows the global setting
      assertArrayEquals(new boolean[] { true, true, false },
                        MVQueryBuilder.getFoldGroups(false, null, strings, i -> true));
      // case sensitive source: only a group computed in memory follows the global setting
      assertArrayEquals(new boolean[] { false, true, false },
                        MVQueryBuilder.getFoldGroups(false, Boolean.TRUE, strings, i -> i == 0));
   }

   @Test
   void clickhouseSourceKeepsDbColumnGroupsApart() {
      // Bug #85420, ClickHouse GROUP BY is case sensitive whatever the global setting is
      BoundTableAssembly table = mock(BoundTableAssembly.class);
      when(table.getSource()).thenReturn("ds");
      Boolean source = MVConditionListHandler.getLikeCaseSensitivity(table, new ClickhouseHelper());
      assertArrayEquals(new boolean[] { false },
         MVQueryBuilder.getFoldGroups(false, source, new boolean[] { true }, i -> true));
   }

   @Test
   void builderSendsEachBlockItsFoldMap() throws Exception {
      withCaseSensitive(false, () -> {
         GroupRef city = new GroupRef(new ColumnRef(new AttributeRef(null, "City")));
         GroupRef num = new GroupRef(new ColumnRef(new AttributeRef(null, "Num")));
         GroupRef[] groups = { city, num };
         String cityHeader = MVDef.getMVHeader(city.getDataRef());
         MV mv = mock(MV.class);
         mv.types = new Class[] { String.class, Integer.class };
         when(mv.getDef()).thenReturn(mock(MVDef.class));
         when(mv.getBlockSize()).thenReturn(2);
         when(mv.indexOfHeader(anyString(), anyInt())).thenAnswer(
            inv -> cityHeader.equals(inv.getArgument(0)) ? 0 : 1);
         when(mv.getDictionary(0, 0)).thenReturn(dictionary("x", "y"));
         when(mv.getDictionary(0, 1)).thenReturn(dictionary("abc", "ABC"));

         // unknown source rule: the string group folds, the number group doesn't
         MVQuery query = new MVQuery(mv, groups, new boolean[] { true, true },
                                     new AggregateRef[0], new AggregateRef[0], null);
         SubMVQuery subquery = new SubMVQuery(groups, new boolean[] { true, true },
                                              new AggregateRef[0], null);
         MVQueryBuilder.initFold(query, subquery, mv, groups, null, null);
         assertArrayEquals(new boolean[] { true, false }, query.getFoldGroups());
         subquery.setBlockIndex(0);
         assertNull(subquery.getFoldMap());
         subquery.setBlockIndex(1);
         // "abc" (index 1) -> "ABC" (index 0)
         assertArrayEquals(new int[] { 1, 0 }, subquery.getFoldMap()[0]);
         assertNull(subquery.getFoldMap()[1]);

         // case sensitive source and a column the database computes: nothing folds
         MVConditionListHandler handler = mock(MVConditionListHandler.class);
         when(handler.isDbEvaluatedColumn(org.mockito.ArgumentMatchers.any())).thenReturn(true);
         MVQuery query2 = new MVQuery(mv, groups, new boolean[] { true, true },
                                      new AggregateRef[0], new AggregateRef[0], null);
         SubMVQuery subquery2 = new SubMVQuery(groups, new boolean[] { true, true },
                                               new AggregateRef[0], null);
         MVQueryBuilder.initFold(query2, subquery2, mv, groups, Boolean.TRUE, handler);
         assertNull(query2.getFoldGroups());
         subquery2.setBlockIndex(1);
         assertNull(subquery2.getFoldMap());
      });
   }

   @Test
   void dictionaryFoldMapPointsToTheCaseSensitiveSmallestValue() {
      XDimDictionary dict = dictionary("x", "abc", "Abc", "ABC", null);
      int[] map = dict.getCaseFoldMap();
      assertNotNull(map);
      Map<Object, Object> pairs = new HashMap<>();

      for(int i = 0; i < map.length; i += 2) {
         pairs.put(dict.getValue(map[i]), dict.getValue(map[i + 1]));
      }

      assertEquals(map("Abc", "ABC", "abc", "ABC"), pairs);
      assertNull(dictionary("x", "y").getCaseFoldMap());
   }

   @Test
   void foldMapCacheDoesNotKeepSwappedOutValues() throws Exception {
      XDimDictionary dict = dictionary("x", "abc", "ABC");
      // only the test thread swaps it
      inetsoft.util.swap.XSwapper.getSwapper().deregister(dict);

      try {
         int[] map = dict.getCaseFoldMap();
         // sorted case sensitively: ABC, abc, x
         assertArrayEquals(new int[] { 1, 0 }, map);
         assertTrue(dict.swap());

         // the swap releases the values: no array field of the dictionary still holds them
         for(Class<?> cls = XDimDictionary.class; cls != null; cls = cls.getSuperclass()) {
            for(java.lang.reflect.Field field : cls.getDeclaredFields()) {
               if(field.getType() == Object[].class &&
                  !java.lang.reflect.Modifier.isStatic(field.getModifiers()))
               {
                  field.setAccessible(true);
                  assertNull(field.get(dict), "values kept after swap in " + field.getName());
               }
            }
         }

         // the map survives the swap without re-sorting and still matches the re-read values
         assertSame(map, dict.getCaseFoldMap());
         assertEquals("abc", dict.getValue(1));
         assertEquals("ABC", dict.getValue(0));

         // clearing the values drops the cached map, it is rebuilt from the values read back
         dict.clear();
         int[] rebuilt = dict.getCaseFoldMap();
         assertNotSame(map, rebuilt);
         assertArrayEquals(map, rebuilt);
      }
      finally {
         dict.dispose();
      }
   }

   @Test
   void foldMapSurvivesTransfer() throws Exception {
      GroupRef group = new GroupRef(new ColumnRef(new AttributeRef(null, "City")));
      SubMVQuery query = new SubMVQuery(new GroupRef[] { group }, new boolean[] { true },
                                        new AggregateRef[0], null);
      query.setFoldMaps(Arrays.asList(new int[][] { null }, new int[][] { { 1, 0, 2, 0 } }));
      query.setBlockIndex(1);
      assertArrayEquals(new int[] { 1, 0, 2, 0 }, query.getFoldMap()[0]);
      SubMVQuery read = new SubMVQuery(query.toString());
      assertArrayEquals(new int[] { 1, 0, 2, 0 }, read.getFoldMap()[0]);
      query.setBlockIndex(0);
      assertNull(new SubMVQuery(query.toString()).getFoldMap());
   }

   private static boolean foldOf(boolean cs, Boolean source, boolean dbEvaluated) {
      return MVQueryBuilder.getFoldGroups(cs, source, new boolean[] { true },
                                          i -> dbEvaluated)[0];
   }

   private static Object[] block(Object... pairs) {
      return pairs;
   }

   private static <K, V> Map<K, V> map(Object... pairs) {
      Map<K, V> map = new TreeMap<>((a, b) -> Tool.compare(a, b, true, true));

      for(int i = 0; i < pairs.length; i += 2) {
         map.put((K) pairs[i], (V) pairs[i + 1]);
      }

      return map;
   }

   private static XDimDictionary dictionary(Object... values) {
      XDimDictionary dict = new XDimDictionary();
      dict.setDataType(String.class);

      for(Object v : values) {
         dict.addValue(v);
      }

      dict.complete();
      return dict;
   }

   /**
    * Group each block (value, measure pairs) with the given formula on the measure and merge
    * the blocks. Returns group value -> aggregate.
    */
   private static Map<Object, Double> run(AggregateFormula formula, boolean fold,
                                          Object[]... blocks) throws Exception
   {
      GroupRef group = new GroupRef(new ColumnRef(new AttributeRef(null, "City")));
      AggregateRef aggr = new AggregateRef(new ColumnRef(new AttributeRef(null, "Id")), formula);
      AggregateRef[] aggrs = { aggr };
      AggregateRef[] subaggrs = aggr.getSubAggregates().toArray(new AggregateRef[0]);
      List<String[]> values = new ArrayList<>();

      for(Object[] block : blocks) {
         String[] vals = new String[block.length / 2];

         for(int i = 0; i < vals.length; i++) {
            vals[i] = (String) block[i * 2];
         }

         values.add(vals);
      }

      Fixture fx = new Fixture(group, values, fold);
      MVQuery query = new MVQuery(fx.mv, new GroupRef[] { group }, new boolean[] { true },
                                  aggrs, subaggrs, null);
      query.setFoldGroups(new boolean[] { fold });

      for(int b = 0; b < blocks.length; b++) {
         SubMVQuery squery = new SubMVQuery(new GroupRef[] { group }, new boolean[] { true },
                                            subaggrs, null);
         squery.setFoldMaps(fx.foldMaps);
         squery.setBlockIndex(b);
         GroupedTableBlock gblock = new GroupedTableBlock(new boolean[] { true });
         gblock.init(squery);
         XDimDictionary dict = fx.dicts.get(b);

         for(int i = 0; i < blocks[b].length; i += 2) {
            long idx = dict.indexOf(blocks[b][i], -1);
            double m = ((Number) blocks[b][i + 1]).doubleValue();
            gblock.addRow(new MVRow(new long[] { idx }, new double[] { m }));
         }

         gblock.complete();
         query.add("block" + b, gblock);
      }

      MergedTableBlock table = table(query);
      Map<Object, Double> result = map();

      for(int r = 0; r < table.getRowCount(); r++) {
         MVRow2 row = (MVRow2) table.getRow(r);
         Object prev = result.put(row.groups2[0], ((Number) row.getObject(0)).doubleValue());
         assertNull(prev, "duplicate group " + row.groups2[0]);
      }

      return result;
   }

   private static List<Object> runGroupOnly(boolean fold, String[]... blocks) throws Exception {
      GroupRef group = new GroupRef(new ColumnRef(new AttributeRef(null, "City")));
      Fixture fx = new Fixture(group, Arrays.asList(blocks), fold);
      MVQuery query = new MVQuery(fx.mv, new GroupRef[] { group }, new boolean[] { true },
                                  new AggregateRef[0], new AggregateRef[0], null);
      query.setFoldGroups(new boolean[] { fold });

      for(int b = 0; b < blocks.length; b++) {
         SubMVQuery squery = new SubMVQuery(new GroupRef[] { group }, new boolean[] { true },
                                            new AggregateRef[0], null);
         squery.setFoldMaps(fx.foldMaps);
         squery.setBlockIndex(b);
         GroupedTableBlock gblock = new GroupedTableBlock(new boolean[] { true });
         gblock.init(squery);
         XDimDictionary dict = fx.dicts.get(b);

         for(String v : blocks[b]) {
            gblock.addDRow(new MVRow(new long[] { dict.indexOf(v, -1) }, null));
         }

         gblock.complete();
         query.add("block" + b, gblock);
      }

      MergedTableBlock table = table(query);
      List<Object> result = new ArrayList<>();

      for(int r = 0; r < table.getRowCount(); r++) {
         result.add(((MVRow2) table.getRow(r)).groups2[0]);
      }

      return result;
   }

   private static MergedTableBlock table(MVQuery query) throws Exception {
      java.lang.reflect.Field field = MVQuery.class.getDeclaredField("table");
      field.setAccessible(true);
      MergedTableBlock table = (MergedTableBlock) field.get(query);
      table.complete();
      return table;
   }

   /**
    * A mocked MV with a string dimension City (one dictionary per block) and a double
    * measure Id, and the per block fold maps the builder would send to the sub queries.
    */
   private static final class Fixture {
      Fixture(GroupRef group, List<String[]> blocks, boolean fold) {
         mv = mock(MV.class);
         mv.types = new Class[] { String.class, Double.class };
         when(mv.getDef()).thenReturn(mock(MVDef.class));
         when(mv.getDimCount()).thenReturn(1);
         String city = MVDef.getMVHeader(group.getDataRef());
         when(mv.indexOfHeader(anyString(), anyInt())).thenAnswer(inv -> {
            String name = inv.getArgument(0);
            int start = inv.getArgument(1);

            if(city.equals(name)) {
               return start <= 0 ? 0 : -1;
            }

            return "Id".equals(name) ? 1 : -1;
         });

         for(int b = 0; b < blocks.size(); b++) {
            XDimDictionary dict = dictionary((Object[]) blocks.get(b));
            dicts.add(dict);
            when(mv.getDictionary(0, b)).thenReturn(dict);
            foldMaps.add(SubMVQuery.createFoldMap(new XDimDictionary[] { dict },
                                                  new boolean[] { fold }));
         }
      }

      final MV mv;
      final List<XDimDictionary> dicts = new ArrayList<>();
      final List<int[][]> foldMaps = new ArrayList<>();
   }

   private interface ThrowingRunnable {
      void run() throws Exception;
   }

   private static void withCaseSensitive(boolean cs, ThrowingRunnable run) throws Exception {
      String old = SreeEnv.getProperty("string.compare.casesensitive");
      SreeEnv.setProperty("string.compare.casesensitive", "" + cs);
      Tool.invalidateCaseSensitive();

      try {
         run.run();
      }
      finally {
         if(old == null) {
            SreeEnv.remove("string.compare.casesensitive");
         }
         else {
            SreeEnv.setProperty("string.compare.casesensitive", old);
         }

         Tool.invalidateCaseSensitive();
      }
   }
}
