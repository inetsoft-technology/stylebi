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
package inetsoft.report.lens;

import inetsoft.report.TableLens;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.sql.Time;
import java.sql.Timestamp;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Date and timestamp join keys of an in-memory equal join (JoinTableLens) are compared to the
 * millisecond, by both the hash and the merge join engine (Bug #82620). Each engine is built
 * directly and read the way JoinTableLens.getObject reads its delegate: JoinTableLens picks the
 * hash engine whenever free memory is high, even with join.table.forceHash=false, so going
 * through it would not reliably test the merge engine.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class JoinTableDateKeyTest {
   @ParameterizedTest(name = "hash={0}")
   @ValueSource(booleans = { true, false })
   void sameSecondDifferentMillisDoNotJoin(boolean hash) {
      List<String> rows = join(hash, JoinTableLens.INNER_JOIN,
                               table(ts("2020-01-01 10:00:00.100")),
                               table(ts("2020-01-01 10:00:00.900")));
      assertEquals(List.of(), rows);
   }

   @ParameterizedTest(name = "hash={0}")
   @ValueSource(booleans = { true, false })
   void sameSecondDifferentMillisOuterJoinKeepsRowsUnmatched(boolean hash) {
      Timestamp l = ts("2020-01-01 10:00:00.100");
      Timestamp r = ts("2020-01-01 10:00:00.900");
      List<String> rows = join(hash, JoinTableLens.FULL_OUTER_JOIN, table(l), table(r));
      assertEquals(sorted(row(l, null), row(null, r)), rows);
   }

   @ParameterizedTest(name = "hash={0}")
   @ValueSource(booleans = { true, false })
   void interleavedMillisJoinOnlyExactMatches(boolean hash) {
      Timestamp a = ts("2020-01-01 10:00:00.100");
      Timestamp b = ts("2020-01-01 10:00:00.500");
      Timestamp c = ts("2020-01-01 10:00:01.200");
      List<String> rows = join(hash, JoinTableLens.INNER_JOIN,
                               table(b, c, a, ts("2020-01-01 10:00:00.300")),
                               table(a, b, c, ts("2020-01-01 10:00:00.700")));
      assertEquals(sorted(row(a, a), row(b, b), row(c, c)), rows);
   }

   @ParameterizedTest(name = "hash={0}")
   @ValueSource(booleans = { true, false })
   void sameInstantJoins(boolean hash) {
      Timestamp t = ts("2020-01-01 10:00:01");
      List<String> rows = join(hash, JoinTableLens.INNER_JOIN, table(t), table(ts("2020-01-01 10:00:01")));
      assertEquals(sorted(row(t, t)), rows);
   }

   @ParameterizedTest(name = "hash={0}")
   @ValueSource(booleans = { true, false })
   void utilDateAndTimestampOfSameInstantJoin(boolean hash) {
      Timestamp t = ts("2020-01-01 10:00:00.250");
      Date d = new Date(t.getTime());
      List<String> rows = join(hash, JoinTableLens.INNER_JOIN, table(d), table(t));
      assertEquals(sorted(row(d, t)), rows);
   }

   @ParameterizedTest(name = "hash={0}")
   @ValueSource(booleans = { true, false })
   void sqlDateAndSqlTimeJoinTimestampsOfTheSameInstant(boolean hash) {
      Timestamp t1 = ts("2020-01-01 10:00:00.250");
      Timestamp t2 = ts("2020-01-02 11:30:00.750");
      java.sql.Date d = new java.sql.Date(t1.getTime());
      Time t = new Time(t2.getTime());
      List<String> rows = join(hash, JoinTableLens.INNER_JOIN, table(t, d), table(t1, t2));
      assertEquals(sorted(row(d, t1), row(t, t2)), rows);
   }

   @ParameterizedTest(name = "hash={0}")
   @ValueSource(booleans = { true, false })
   void sqlTimesDifferingInMillisDoNotJoin(boolean hash) {
      Timestamp base = ts("2020-01-01 10:00:00");
      List<String> rows = join(hash, JoinTableLens.INNER_JOIN,
                               table(new Time(base.getTime() + 100)),
                               table(new Time(base.getTime() + 900)));
      assertEquals(List.of(), rows);
   }

   @ParameterizedTest(name = "hash={0}")
   @ValueSource(booleans = { true, false })
   void preEpochDifferentSecondsDoNotJoin(boolean hash) {
      List<String> rows = join(hash, JoinTableLens.INNER_JOIN,
                               table(new Timestamp(-1000)), table(new Timestamp(-1500)));
      assertEquals(List.of(), rows);
   }

   private List<String> join(boolean hash, int type, TableLens left, TableLens right) {
      int[] cols = { 0 };
      JoinTable joined = hash
         ? new HashJoinTable(left, right, cols, cols, type, true, Integer.MAX_VALUE)
         : new MergeJoinTable(left, right, cols, cols, type, true, Integer.MAX_VALUE);
      joined.moreRows(Integer.MAX_VALUE);
      List<String> rows = new ArrayList<>();

      for(int r = joined.getHeaderRowCount(); r < joined.getRowCount(); r++) {
         rows.add(row(value(joined, r, 0), value(joined, r, 1)));
      }

      Collections.sort(rows);
      return rows;
   }

   // the same lookup as JoinTableLens.getObject
   private static Object value(JoinTable joined, int r, int c) {
      JoinTable.TableRef ref = joined.getTableRef(r, c);
      return ref.table.getObject(ref.row, ref.col);
   }

   private static TableLens table(Date... keys) {
      Object[][] data = new Object[keys.length + 1][];
      data[0] = new Object[] { "key" };

      for(int i = 0; i < keys.length; i++) {
         data[i + 1] = new Object[] { keys[i] };
      }

      DefaultTableLens lens = new DefaultTableLens(data);
      lens.setHeaderRowCount(1);
      return lens;
   }

   private static String row(Object left, Object right) {
      return millis(left) + "|" + millis(right);
   }

   private static String millis(Object value) {
      return value instanceof Date ? Long.toString(((Date) value).getTime()) : String.valueOf(value);
   }

   private static List<String> sorted(String... rows) {
      List<String> list = new ArrayList<>(Arrays.asList(rows));
      Collections.sort(list);
      return list;
   }

   private static Timestamp ts(String value) {
      return Timestamp.valueOf(value);
   }
}
