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
}
