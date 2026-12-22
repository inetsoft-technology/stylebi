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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83027: a selection list on an Oracle NUMBER(19) column (BigDecimal) merged the values
 * 2^53 and 2^53+1 because the selection key was converted to double. Only SelectionSet.normalize
 * changes; the shared Tool helpers keep their contract.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SelectionSetLargeIntegralTest {
   @Test
   void neighbouringValuesAbove2Pow53StayDifferent() {
      assertNotEquals(SelectionSet.normalize(new BigDecimal("9007199254740992")),
                      SelectionSet.normalize(new BigDecimal("9007199254740993")));
      assertNotEquals(SelectionSet.normalize(9007199254740993L),
                      SelectionSet.normalize(9007199254740995L));
   }

   @Test
   void sameValueOfDifferentTypesStaysEqual() {
      assertEquals(SelectionSet.normalize(new BigDecimal("9007199254740993")),
                   SelectionSet.normalize(9007199254740993L));
      assertEquals(SelectionSet.normalize(new BigDecimal("9007199254740993.000")),
                   SelectionSet.normalize(new BigInteger("9007199254740993")));
      // exactly representable values keep the double form
      assertEquals(9007199254740992d, SelectionSet.normalize(new BigDecimal("9007199254740992")));
      assertEquals(9007199254740994d, SelectionSet.normalize(9007199254740994L));
   }

   @Test
   void smallAndDecimalValuesStillNormalizeToDouble() {
      assertEquals(1d, SelectionSet.normalize(1));
      assertEquals(SelectionSet.normalize(1), SelectionSet.normalize(new BigDecimal("1.00")));
      assertEquals(0.1d, SelectionSet.normalize(new BigDecimal("0.1")));
      assertEquals(123456789.123456789d,
                   SelectionSet.normalize(new BigDecimal("123456789.123456789")));
      // a fraction a double holds exactly keeps the double form
      assertEquals(1234567890123456.5d,
                   SelectionSet.normalize(new BigDecimal("1234567890123456.5")));
   }

   // bug #84769: a fraction a double cannot hold is a key of its own
   @Test
   void fractionADoubleCannotHoldIsAnExactKey() {
      assertEquals(new BigDecimal("12345678901234567.5"),
                   SelectionSet.normalize(new BigDecimal("12345678901234567.5")));
      assertEquals(new BigDecimal("9007199254740991.5"),
                   SelectionSet.normalize(new BigDecimal("9007199254740991.50")));
      assertTrue(SelectionSet.isExactLargeIntegral(new BigDecimal("9007199254740992.5")));
      assertFalse(SelectionSet.isExactLargeIntegral(new BigDecimal("1234567890123456.5")));
      assertFalse(SelectionSet.isExactLargeIntegral(new BigDecimal("5.5")));

      SelectionSet set = new SelectionSet();
      set.add(new BigDecimal("9007199254740991.5"));
      set.add(new BigDecimal("9007199254740992"));
      set.add(new BigDecimal("9007199254740992.5"));
      set.add(new BigDecimal("9007199254740994.5"));
      set.add(5.5d);
      assertEquals(5, set.size());
      assertTrue(set.contains(new BigDecimal("9007199254740992.5")));
      assertTrue(set.contains(new BigDecimal("9007199254740994.50")));

      SelectionSet doubles = new SelectionSet();
      doubles.add(9007199254740992d);
      assertFalse(doubles.contains(new BigDecimal("9007199254740992.5")));
      assertTrue(SelectionSet.equalsKey(
         SelectionSet.normalize(new BigDecimal("9007199254740992.5")),
         new BigDecimal("9007199254740992.5")));
      assertFalse(SelectionSet.equalsKey(new BigDecimal("9007199254740992.5"),
                                         new BigDecimal("9007199254740991.5")));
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

   @Test
   void exactKeyIsNotRoundedToTheDoubleOfTheSet() {
      SelectionSet set = new SelectionSet();
      set.add(9007199254740992d);
      assertFalse(set.contains(new BigDecimal("9007199254740993")));
      assertTrue(set.contains(new BigDecimal("9007199254740992")));
   }

   @Test
   void selectionMapKeepsBothItems() {
      SelectionMap map = new SelectionMap();
      map.put(new BigDecimal("9007199254740992"), 1);
      map.put(new BigDecimal("9007199254740993"), 2);
      assertEquals(2, map.size());
      assertEquals(2, map.getInt(9007199254740993L));
   }

   /**
    * The shared helpers are not changed: a script-side Double, a double-typed text and
    * getDoubleData keep returning a Double for a large whole number.
    */
   @Test
   void sharedHelpersKeepReturningDouble() {
      assertEquals(9007199254740992d, Tool.normalize(new BigDecimal("9007199254740993")));
      assertEquals(Tool.normalize(9007199254740992d), Tool.normalize(9007199254740993L));
      assertEquals(1.2345678901234568E16d, Tool.getData(XSchema.DOUBLE, "12345678901234567"));
      assertEquals(1.2345678901234568E16d,
                   Tool.getData(XSchema.DOUBLE, (Object) "12345678901234567"));
      assertEquals(1.2345678901234568E16d, Tool.getDoubleData("12345678901234567"));
   }

   /** Tool.equals reads the Double 2^53 as equal to the BigDecimal 2^53+1, the tree must not. */
   @Test
   void equalsKeyKeepsNeighboursApart() {
      Object low = SelectionSet.normalize(new BigDecimal("9007199254740992"));
      Object high = SelectionSet.normalize(new BigDecimal("9007199254740993"));

      assertFalse(SelectionSet.equalsKey(low, high));
      assertFalse(SelectionSet.equalsKey(high, low));
      assertTrue(SelectionSet.equalsKey(high, SelectionSet.normalize(9007199254740993L)));
      assertTrue(SelectionSet.equalsKey(low, SelectionSet.normalize(9007199254740992L)));
      // ordinary values compare as Tool.equals does
      assertTrue(SelectionSet.equalsKey(1, 1.0d));
      assertTrue(SelectionSet.equalsKey(null, null));
      assertFalse(SelectionSet.equalsKey(1, null));
   }
}
