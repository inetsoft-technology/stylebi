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
import inetsoft.report.composition.execution.PostProcessor;
import inetsoft.report.internal.Util;
import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A union, intersect or minus of three or more tables is one set table lens, and the row limit
 * and timeout of a member after the second one were not reported (bug #86067).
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
