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
package inetsoft.report.composition.execution;

import inetsoft.test.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@Tag("core")
class ColumnMetaDataTest {
   @Test
   void testBooleanInsertionFollowedByIntInsertionStaysBoolean() {
      final ColumnMetaData metaData = new ColumnMetaData();
      metaData.addValue(true);
      metaData.addValue(0);

      assertEquals(metaData.getValue(0), true);
      assertEquals(metaData.getValue(1), false);
   }

   @Test
   void testIntInsertionFollowedByBooleanInsertionStaysInt() {
      final ColumnMetaData metaData = new ColumnMetaData();
      metaData.addValue(0);
      metaData.addValue(true);

      assertEquals(metaData.getValue(0), 0);
      assertEquals(metaData.getValue(1), 1);
   }

   /**
    * Bug #83027: a double column holds 2^53 as a Double and 2^53+1 as an exact BigDecimal, the
    * two stay different items whichever comes first.
    */
   @Test
   void testLargeIntegralNeighboursStayDifferentItems() {
      final BigDecimal high = new BigDecimal("9007199254740993");

      for(boolean doubleFirst : new boolean[] { true, false }) {
         final ColumnMetaData metaData = new ColumnMetaData();

         if(doubleFirst) {
            metaData.addValue(9007199254740992.0);
            metaData.addValue(high);
         }
         else {
            metaData.addValue(high);
            metaData.addValue(9007199254740992.0);
         }

         int lowIdx = metaData.getValueIndex(9007199254740992.0);
         int highIdx = metaData.getValueIndex(high);

         assertTrue(lowIdx >= 0 && highIdx >= 0, "doubleFirst=" + doubleFirst);
         assertNotEquals(lowIdx, highIdx, "doubleFirst=" + doubleFirst);
         assertEquals(high, metaData.getValue(highIdx));
         assertEquals(2, metaData.getValues().size());
      }
   }

   /**
    * Bug #83522: the first value is a BigDecimal that a double holds exactly, a later Double
    * widens the column and must not round the exact whole numbers collected before it.
    */
   private static final BigDecimal[] BIG_ROWS = {
      new BigDecimal("9007199254740992"), new BigDecimal("9007199254740992"),
      new BigDecimal("9007199254740993"), new BigDecimal("9007199254740994"),
      new BigDecimal("9007199254740995"), new BigDecimal("9223372036854775807")
   };

   @Test
   void testReportRowsKeepEveryExactItemAfterADoubleArrives() {
      final ColumnMetaData metaData = new ColumnMetaData();

      for(BigDecimal row : BIG_ROWS) {
         metaData.addValue(row);
      }

      metaData.addValue(5.0);
      metaData.addValue(new BigDecimal("-9007199254740992"));
      metaData.addValue(new BigDecimal("-9007199254740993"));
      metaData.addValue(null);

      java.util.Set<String> strings = new java.util.HashSet<>();

      for(Object item : metaData.getValues()) {
         strings.add(inetsoft.util.Tool.getDataString(item));
      }

      // 2^53, 2^53+1, 2^53+2, 2^53+3, 2^63-1, 5, -2^53, -(2^53+1), null
      assertEquals(9, metaData.getValues().size(), metaData.getValues().toString());
      assertEquals(9, strings.size(), strings.toString());
      assertTrue(strings.contains("9007199254740993"), strings.toString());
      assertTrue(strings.contains("9007199254740995"), strings.toString());
      assertTrue(strings.contains("9223372036854775807"), strings.toString());
      assertTrue(strings.contains("-9007199254740993"), strings.toString());
      assertTrue(metaData.getValueIndex(new BigDecimal("9007199254740993")) >= 0);
      assertTrue(metaData.getValueIndex(new BigDecimal("9007199254740995")) >= 0);
      assertTrue(metaData.getValueIndex(new BigDecimal("9223372036854775807")) >= 0);
      assertEquals(new BigDecimal("9007199254740993"),
                   metaData.getValue(metaData.getValueIndex(new BigDecimal("9007199254740993"))));
      assertNotEquals(metaData.getValueIndex(new BigDecimal("9007199254740993")),
                      metaData.getValueIndex(new BigDecimal("9007199254740992")));
   }

   @Test
   void testDoubleExactFirstValuesThenDouble() {
      for(String first : new String[] { "9007199254740992", "9007199254740994",
                                        "1152921504606846976", "-9007199254740992" })
      {
         final boolean negative = first.startsWith("-");
         final BigDecimal big = new BigDecimal(first);
         final BigDecimal odd = negative ? big.subtract(BigDecimal.ONE) : big.add(BigDecimal.ONE);
         final BigDecimal odd3 = negative ? odd.subtract(BigDecimal.valueOf(2)) :
            odd.add(BigDecimal.valueOf(2));
         final ColumnMetaData metaData = new ColumnMetaData();
         metaData.addValue(big);
         metaData.addValue(odd);
         metaData.addValue(odd3);
         metaData.addValue(5.0);

         assertEquals(4, metaData.getValues().size(), first + " " + metaData.getValues());
         int oddIdx = metaData.getValueIndex(odd);
         int odd3Idx = metaData.getValueIndex(odd3);
         assertTrue(oddIdx >= 0 && odd3Idx >= 0, first);
         assertEquals(odd, metaData.getValue(oddIdx), first);
         assertEquals(odd3, metaData.getValue(odd3Idx), first);
         assertNotEquals(metaData.getValueIndex(big), oddIdx, first);
      }
   }

   @Test
   void testNullBeforeTheFirstValueThenDouble() {
      final ColumnMetaData metaData = new ColumnMetaData();
      final BigDecimal odd = new BigDecimal("9007199254740993");
      metaData.addValue(null);
      metaData.addValue(new BigDecimal("9007199254740992"));
      metaData.addValue(odd);
      metaData.addValue(5.0);

      assertEquals(4, metaData.getValues().size(), metaData.getValues().toString());
      assertEquals(odd, metaData.getValue(metaData.getValueIndex(odd)));
   }

   @Test
   void testSmallDoubleFirstStillExact() {
      final ColumnMetaData metaData = new ColumnMetaData();
      final BigDecimal odd = new BigDecimal("9007199254740993");
      metaData.addValue(5.0);
      metaData.addValue(new BigDecimal("9007199254740992"));
      metaData.addValue(odd);
      metaData.addValue(new BigDecimal("9223372036854775807"));

      assertEquals(4, metaData.getValues().size(), metaData.getValues().toString());
      assertEquals(odd, metaData.getValue(metaData.getValueIndex(odd)));
   }

   @Test
   void testFractionalKeysStillConvertToDouble() {
      final ColumnMetaData metaData = new ColumnMetaData();
      metaData.addValue(new BigDecimal("9007199254740992"));
      metaData.addValue(new BigDecimal("1.5"));
      metaData.addValue(5.0);

      assertEquals(3, metaData.getValues().size(), metaData.getValues().toString());
      assertTrue(metaData.getValueIndex(1.5) >= 0);
      assertTrue(metaData.getValueIndex(new BigDecimal("1.5")) >= 0);
   }

   @Test
   void testLongColumnKeepsEveryValue() {
      final ColumnMetaData metaData = new ColumnMetaData();
      metaData.addValue(9007199254740992L);
      metaData.addValue(9007199254740993L);
      metaData.addValue(9007199254740995L);

      assertEquals(3, metaData.getValues().size());
      assertEquals(9007199254740993L, metaData.getValue(metaData.getValueIndex(9007199254740993L)));
   }

   @Test
   void testAllBigDecimalColumnKeepsEveryValue() {
      final ColumnMetaData metaData = new ColumnMetaData();

      for(BigDecimal row : BIG_ROWS) {
         metaData.addValue(row);
      }

      assertEquals(5, metaData.getValues().size(), metaData.getValues().toString());

      for(BigDecimal row : BIG_ROWS) {
         assertTrue(metaData.getValueIndex(row) >= 0, row.toString());
      }
   }
}
