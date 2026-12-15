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
package inetsoft.uql.jdbc.util;

import inetsoft.uql.jdbc.XExpression;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83027: a selection item or tree node of a pushed DECIMAL/NUMERIC column arrives as a
 * Double of exponent text (9.007199254740992E15), which the database compares as a double, so
 * the neighbour 2^53+1 was selected too and the 2^60 node of Oracle selected nothing. A Double
 * of 2^53 or more must be bound as its exact decimal.
 */
@Tag("core")
class ConditionListHandlerExactBigValueTest {
   @ParameterizedTest
   @ValueSource(ints = { Types.DECIMAL, Types.NUMERIC })
   void bigDoubleIsBoundAsExactDecimal(int sqlType) {
      XExpression field = field(sqlType);

      assertEquals(new BigDecimal("9007199254740992"),
                   ConditionListHandler.toDecimalValue(field, 9007199254740992.0));
      assertEquals(new BigDecimal("1152921504606846976"),
                   ConditionListHandler.toDecimalValue(field, 1.152921504606847E18));
      assertEquals(new BigDecimal("-9007199254740992"),
                   ConditionListHandler.toDecimalValue(field, -9007199254740992.0));
   }

   @ParameterizedTest
   @ValueSource(ints = { Types.DECIMAL, Types.NUMERIC })
   void db2DecimalColumnBindsBigDoubleAsExactDecimal(int sqlType) {
      assertEquals(new BigDecimal("1152921504606846976"),
                   ConditionListHandler.toDecimalValue(
                      field(sqlType), 1.152921504606847E18,
                      ConditionListHandler.DB2_MAX_EXACT_BIG));
   }

   @ParameterizedTest
   @ValueSource(ints = { Types.DOUBLE, Types.FLOAT })
   void db2DoubleColumnKeepsTheDoubleAboveTheDb2Limit(int sqlType) {
      assertEquals(1.152921504606847E18,
                   ConditionListHandler.toDecimalValue(
                      field(sqlType), 1.152921504606847E18,
                      ConditionListHandler.DB2_MAX_EXACT_BIG));
   }

   @Test
   void bigDoubleInArrayIsConvertedIntoANewArray() {
      Object[] value = { 9007199254740992.0, 5.0, "x" };
      Object result = ConditionListHandler.toDecimalValue(field(Types.NUMERIC), value);

      assertNotSame(value, result);
      assertArrayEquals(new Object[] { new BigDecimal("9007199254740992"), 5.0, "x" },
                        (Object[]) result);
      assertEquals(9007199254740992.0, value[0]);
   }

   @Test
   void smallAndOtherValuesAreUnchanged() {
      XExpression field = field(Types.DECIMAL);

      for(Object value : new Object[] { 9007199254740991.0, 5.0, 0.5, Double.NaN,
                                        Double.POSITIVE_INFINITY, new BigDecimal("9007199254740993"),
                                        9007199254740993L })
      {
         assertSame(value, ConditionListHandler.toDecimalValue(field, value), String.valueOf(value));
      }
   }

   @ParameterizedTest
   @ValueSource(ints = { Types.DOUBLE, Types.FLOAT, Types.REAL })
   void doubleColumnsKeepTheDouble(int sqlType) {
      Object value = 9007199254740992.0;
      assertSame(value, ConditionListHandler.toDecimalValue(field(sqlType), value));
   }

   // a worksheet expression column has no sql type
   @Test
   void bigDoubleOfAFieldWithoutSqlTypeIsBoundAsExactDecimal() {
      XExpression field = new XExpression("big", XExpression.FIELD);

      assertEquals(new BigDecimal("9007199254740992"),
                   ConditionListHandler.toDecimalValue(field, 9007199254740992.0));
      assertEquals(0.5, ConditionListHandler.toDecimalValue(field, 0.5));
   }

   // a FLOAT column of 1E40 is a double; as a decimal it would be out of range on SQL Server
   @Test
   void doubleBeyond38DigitsKeepsTheDouble() {
      XExpression field = new XExpression("big", XExpression.FIELD);

      Object big = 1.0E40;
      assertSame(big, ConditionListHandler.toDecimalValue(field, big));
      assertEquals(new BigDecimal(1.0E36),
                   ConditionListHandler.toDecimalValue(field, 1.0E36));
   }

   private static XExpression field(int sqlType) {
      XExpression field = new XExpression("big", XExpression.FIELD);
      field.setSqlType(sqlType);
      return field;
   }
}
