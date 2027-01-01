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
import inetsoft.report.composition.execution.CircularTableReferenceException;
import inetsoft.report.composition.execution.PostProcessor;
import inetsoft.report.composition.graph.VSDataSet;
import inetsoft.report.filter.SortFilter;
import inetsoft.report.filter.SumFormula;
import inetsoft.report.filter.SummaryFilter;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.report.script.formula.TableAssemblyScriptable;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.XTable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.VSDataRef;
import inetsoft.uql.viewsheet.VSDimensionRef;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A union, intersect or minus of three or more tables is one set table lens, and the row limit
 * and timeout of a member after the second one were not reported, nor was the member listed as a
 * nested table (bug #86067).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
@Timeout(value = 60, unit = TimeUnit.SECONDS)
public class SetTableLensMemberLimit86067Test {
   enum Op {
      UNION_ALL, UNION_DISTINCT, INTERSECT, MINUS
   }

   @ParameterizedTest
   @EnumSource(Op.class)
   public void rowLimitOfAnyMemberIsReported(Op op) {
      for(int size = 2; size <= 4; size++) {
         for(int capped = 0; capped < size; capped++) {
            TableLens[] members = members(size);
            members[capped] = new MaxRowsTableLens(data(20), 6);
            TableLens lens = build(op, members);

            assertEquals(6, Util.getAppliedMaxRows(lens), size + " members, capped " + capped);
         }
      }
   }

   @ParameterizedTest
   @EnumSource(Op.class)
   public void timeoutOfAnyMemberIsReported(Op op) {
      for(int size = 2; size <= 4; size++) {
         for(int timedOut = 0; timedOut < size; timedOut++) {
            TableLens[] members = members(size);
            members[timedOut] = new TimedOut(data(5));
            TableLens lens = build(op, members);

            assertTrue(Util.isTimeoutTable(lens), size + " members, timed out " + timedOut);
         }
      }
   }

   @ParameterizedTest
   @EnumSource(Op.class)
   public void completeMembersReportNothing(Op op) {
      TableLens lens = build(op, members(4));

      assertEquals(0, Util.getAppliedMaxRows(lens));
      assertFalse(Util.isTimeoutTable(lens));
   }

   @ParameterizedTest
   @EnumSource(Op.class)
   public void everyMemberIsListedInOrder(Op op) {
      for(int size = 2; size <= 4; size++) {
         TableLens[] members = new TableLens[size];

         for(int i = 0; i < size; i++) {
            members[i] = new MaxRowsTableLens(data(5), 100);
         }

         List<XTable> listed = new ArrayList<>();
         Util.listNestedTable(build(op, members), MaxRowsTableLens.class, listed);

         assertEquals(List.of(members), listed, size + " members");
      }
   }

   // different operations nest, and a lens may have no right table
   @Test
   public void nestedAndMissingMembersAreListed() {
      TableLens[] members = new TableLens[5];

      for(int i = 0; i < members.length; i++) {
         members[i] = new MaxRowsTableLens(data(5), 100);
      }

      TableLens union = build(Op.UNION_ALL,
                              new TableLens[] { members[0], members[1], members[2] });
      TableLens minus = build(Op.MINUS, new TableLens[] { union, members[3], members[4] });
      List<XTable> listed = new ArrayList<>();
      Util.listNestedTable(minus, MaxRowsTableLens.class, listed);

      assertEquals(List.of(members), listed);

      listed.clear();
      Util.listNestedTable(new UnionTableLens(members[0], null), MaxRowsTableLens.class, listed);

      assertEquals(List.of(members[0]), listed);
   }

   @Test
   public void failedQueryOfLaterMemberIsFound() {
      DefaultTableLens failed = new DefaultTableLens(new Object[][] { { "value" }, { 1 } });
      failed.setProperty(XNodeMetaTable.FAILED_QUERY_PROPERTY, "column does not exist");
      TableLens union =
         build(Op.UNION_ALL, new TableLens[] { data(5), data(5), data(5), failed });

      assertEquals("column does not exist",
                   FailedQueryInspector.findFailedQueryCause(union));
   }

   @Test
   public void circularReferenceOfLaterMemberFails() throws Exception {
      XNodeMetaTable failed = mock(XNodeMetaTable.class);
      when(failed.getColCount()).thenReturn(1);
      when(failed.isFailedQueryDefault()).thenReturn(true);
      when(failed.getFailedQueryMessage())
         .thenReturn(new CircularTableReferenceException("A").getMessage());
      UnionTableLens union = new UnionTableLens(data(5), data(5));
      union.setTable(union.getTableCount(), failed);

      Method check = TableAssemblyScriptable.class
         .getDeclaredMethod("failOnCircularReference", XTable.class);
      check.setAccessible(true);
      InvocationTargetException ex =
         assertThrows(InvocationTargetException.class, () -> check.invoke(null, union));

      assertInstanceOf(CircularTableReferenceException.class, ex.getCause());
   }

   // a chart over a union sorts its time series unless the data is aggregated; a later member
   // that is aggregated doesn't make the union sorted
   @Test
   public void aggregatedLaterMemberKeepsTimeSeriesSorted() {
      TableLens summary = new SummaryFilter(
         new SortFilter(dates(4), new int[] { 0 }), new int[] { 1 }, new SumFormula(), null);
      TableLens union = build(Op.UNION_ALL, new TableLens[] { dates(3), dates(1), summary });
      VSDimensionRef ref = mock(VSDimensionRef.class);
      when(ref.getFullName()).thenReturn("Date");
      when(ref.getDataType()).thenReturn(XSchema.TIME_INSTANT);
      when(ref.isTimeSeries()).thenReturn(true);
      when(ref.getOrder()).thenReturn(XConstants.SORT_ASC);

      VSDataSet dataset = new VSDataSet(union, new VSDataRef[] { ref });

      for(int i = 1; i < dataset.getRowCount(); i++) {
         Date previous = (Date) dataset.getData("Date", i - 1);
         Date current = (Date) dataset.getData("Date", i);

         assertFalse(previous.after(current), "row " + i);
      }
   }

   private static TableLens dates(int day) {
      return new DefaultTableLens(new Object[][] {
         { "Date", "value" },
         { Timestamp.valueOf("2026-01-0" + (day + 1) + " 00:00:00"), 1 },
         { Timestamp.valueOf("2026-01-0" + day + " 00:00:00"), 2 }
      });
   }

   /**
    * Build the lens the way ConcatenatedQuery does: the first two members create it and each
    * further member of the same operation is appended to it.
    */
   private static TableLens build(Op op, TableLens[] members) {
      TableLens lens = switch(op) {
         case UNION_ALL -> PostProcessor.union(members[0], members[1], false);
         case UNION_DISTINCT -> PostProcessor.union(members[0], members[1], true);
         case INTERSECT -> PostProcessor.intersect(members[0], members[1]);
         case MINUS -> PostProcessor.minus(members[0], members[1]);
      };

      for(int i = 2; i < members.length; i++) {
         ((SetTableLens) lens).setTable(((SetTableLens) lens).getTableCount(), members[i]);
      }

      lens.moreRows(TableLens.EOT);
      return lens;
   }

   private static TableLens[] members(int size) {
      TableLens[] members = new TableLens[size];

      for(int i = 0; i < size; i++) {
         members[i] = data(5);
      }

      return members;
   }

   private static TableLens data(int rows) {
      Object[][] data = new Object[rows + 1][];
      data[0] = new Object[] { "value" };

      for(int i = 1; i <= rows; i++) {
         data[i] = new Object[] { i };
      }

      return new DefaultTableLens(data);
   }

   private static final class TimedOut extends MaxRowsTableLens {
      TimedOut(TableLens table) {
         super(table, 100);
      }

      @Override
      public boolean isTimeoutTable() {
         return true;
      }
   }
}
