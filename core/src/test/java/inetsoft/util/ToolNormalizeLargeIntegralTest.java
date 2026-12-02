/*
 * This file is part of StyleBI.
 * Copyright (C) 2026 InetSoft Technology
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
package inetsoft.util;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83027: a selection list on an Oracle NUMBER(19) column (BigDecimal) merged the values
 * 2^53 and 2^53+1 because Tool.normalize converted every number to double.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ToolNormalizeLargeIntegralTest {
   @Test
   void neighbouringValuesAbove2Pow53StayDifferent() {
      Object a = Tool.normalize(new BigDecimal("9007199254740992"));
      Object b = Tool.normalize(new BigDecimal("9007199254740993"));
      assertNotEquals(a, b);
      assertNotEquals(Tool.normalize(9007199254740993L), Tool.normalize(9007199254740992L));
   }

   @Test
   void sameValueOfDifferentTypesStaysEqual() {
      assertEquals(Tool.normalize(new BigDecimal("9007199254740993")),
                   Tool.normalize(9007199254740993L));
      assertEquals(Tool.normalize(new BigDecimal("9007199254740993.000")),
                   Tool.normalize(new java.math.BigInteger("9007199254740993")));
      // exactly representable values keep the double form
      assertEquals(Tool.normalize(new BigDecimal("9007199254740992")), 9007199254740992d);
      assertEquals(Tool.normalize(9007199254740994L), 9007199254740994d);
   }

   @Test
   void smallAndDecimalValuesStillNormalizeToDouble() {
      assertEquals(1d, Tool.normalize(1));
      assertEquals(0.1d, Tool.normalize(new BigDecimal("0.1")));
      assertEquals(12345678901234567.5d, Tool.normalize(new BigDecimal("12345678901234567.5")));
   }

   @Test
   void selectionSetKeepsBothValues() {
      SelectionSet set = new SelectionSet();
      set.add(new BigDecimal("9007199254740992"));
      set.add(new BigDecimal("9007199254740993"));
      assertEquals(2, set.size());
      assertTrue(set.contains(new BigDecimal("9007199254740993")));
      assertTrue(set.contains(9007199254740993L));
   }

   /**
    * Tool.normalize is also used for script-side map keys (FormulaFunctions). A Double or Long
    * key and a BigDecimal above 2^53 that a double cannot hold no longer normalize to one key.
    */
   @Test
   void scriptDoubleKeyAndLargeBigDecimalAreDifferentKeys() {
      assertNotEquals(Tool.normalize(9007199254740992d),
                      Tool.normalize(new BigDecimal("9007199254740993")));
      // the same value as a Long (script side) still matches the BigDecimal
      assertEquals(Tool.normalize(9007199254740993L),
                   Tool.normalize(new BigDecimal("9007199254740993")));
   }
}
