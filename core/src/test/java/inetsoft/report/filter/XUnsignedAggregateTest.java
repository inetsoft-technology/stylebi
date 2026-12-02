/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.report.filter;

import inetsoft.test.*;
import inetsoft.uql.table.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83067: the aggregate agent is chosen from the table's isPrimitive(), which must not
 * depend on the first fragment only.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class XUnsignedAggregateTest {
   private static final BigInteger MAX_U64 = new BigInteger("18446744073709551615");
   private static final BigInteger TWO_63 = new BigInteger("9223372036854775808");

   /**
    * The aggregate agent is chosen from isPrimitive() of the table. A big value that is only in
    * a later fragment must not make the primitive agent read saturated values (bug #83067).
    */
   @Test
   void aggregatesAreExactWhenTheBigValueIsInALaterFragment() {
      int rows = 8192 * 2 + 50;
      XSwappableTable table = bigTable(rows, 8192 + 10, 8192 * 2 + 5);

      try {
         assertFalse(table.isPrimitive(0));
         assertInstanceOf(FormulaAgent.ObjectFormulaAgent.class,
                          FormulaAgent.getAgent(table.getColType(0), table.isPrimitive(0)));

         MaxFormula max = new MaxFormula();
         DistinctCountFormula distinct = new DistinctCountFormula();
         SumFormula sum = new SumFormula();
         FormulaAgent agent = FormulaAgent.getAgent(table.getColType(0), table.isPrimitive(0));

         for(int i = 1; i < rows; i++) {
            agent.add(max, table, i, 0);
            agent.add(distinct, table, i, 0);
            agent.add(sum, table, i, 0);
         }

         assertEquals(0, MAX_U64.compareTo(new BigInteger(max.getResult().toString())));
         assertEquals((long) rows - 1, ((Number) distinct.getResult()).longValue());

         BigInteger expected = MAX_U64.add(TWO_63);

         for(int i = 1; i < rows; i++) {
            if(i != 8192 + 10 && i != 8192 * 2 + 5) {
               expected = expected.add(BigInteger.valueOf(i));
            }
         }

         // the sum is a double, exact to its precision
         assertEquals(expected.doubleValue(), ((Number) sum.getResult()).doubleValue(),
                      expected.doubleValue() * 1e-12);
      }
      finally {
         table.dispose();
      }
   }

   /** Control: a table with only in-range values keeps the primitive column and agent. */
   @Test
   void inRangeTableStaysPrimitive() {
      XSwappableTable table = bigTable(8192 * 2 + 50, -1, -1);

      try {
         assertTrue(table.isPrimitive(0));
         assertInstanceOf(FormulaAgent.LongFormulaAgent.class,
                          FormulaAgent.getAgent(table.getColType(0), table.isPrimitive(0)));
      }
      finally {
         table.dispose();
      }
   }

   private static XSwappableTable bigTable(int rows, int bigRow1, int bigRow2) {
      XSwappableTable table =
         new XSwappableTable(new XTableColumnCreator[] { XBILongColumn.getCreator() });
      table.addRow(new Object[] { "id" });

      for(int i = 1; i < rows; i++) {
         table.addRow(new Object[] {
            i == bigRow1 ? MAX_U64 : (i == bigRow2 ? TWO_63 : BigInteger.valueOf(i)) });
      }

      table.complete();
      return table;
   }
}
