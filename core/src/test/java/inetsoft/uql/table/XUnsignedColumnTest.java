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
package inetsoft.uql.table;

import inetsoft.test.*;
import inetsoft.uql.XTable;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83067: MySQL BIGINT UNSIGNED (BigInteger) values above Long.MAX_VALUE wrapped to a
 * negative number or to the null marker in a long column, and INT UNSIGNED (Long) values above
 * Integer.MAX_VALUE wrapped the same way in an int column. In-range values must keep the
 * primitive column, the declared type and the cell class they had.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class XUnsignedColumnTest {
   private static final BigInteger MAX_U64 = new BigInteger("18446744073709551615");
   private static final BigInteger TWO_63 = new BigInteger("9223372036854775808");

   @Test
   void bigintValuesAboveLongMaxStayExact() {
      XTableColumn[] holder = { new XBILongColumn((char) 4, (char) 100) };
      add(holder, MAX_U64);
      add(holder, TWO_63);
      add(holder, BigInteger.valueOf(5));

      assertEquals(MAX_U64, holder[0].getObject(0));
      assertEquals(TWO_63, holder[0].getObject(1));
      // an in-range value keeps the class it has in the long column
      assertEquals(5L, holder[0].getObject(2));
   }

   @Test
   void earlierValuesAndNullsSurviveTheUpgrade() {
      XTableColumn[] holder = { new XBILongColumn((char) 4, (char) 100) };
      add(holder, BigInteger.valueOf(7));
      add(holder, null);
      add(holder, BigInteger.valueOf(-3));
      add(holder, MAX_U64);
      add(holder, null);

      assertEquals(7L, holder[0].getObject(0));
      assertNull(holder[0].getObject(1));
      assertEquals(-3L, holder[0].getObject(2));
      assertEquals(MAX_U64, holder[0].getObject(3));
      assertNull(holder[0].getObject(4));
      assertTrue(holder[0].isNull(4));
   }

   @Test
   void inRangeBigIntegersNeverUpgrade() {
      XTableColumn column = new XBILongColumn((char) 4, (char) 100);
      assertNull(column.addObject(BigInteger.valueOf(Long.MAX_VALUE)));
      assertNull(column.addObject(BigInteger.valueOf(5)));
      assertTrue(column.isPrimitive());
      assertEquals(Long.MAX_VALUE, column.getObject(0));
   }

   @Test
   void upgradedColumnGettersReturnTheNumericValue() {
      XTableColumn[] holder = { new XBILongColumn((char) 4, (char) 100) };
      add(holder, BigInteger.valueOf(5));
      add(holder, TWO_63);
      add(holder, null);

      assertEquals(5L, holder[0].getLong(0));
      assertEquals(5.0, holder[0].getDouble(0));
      assertEquals(Long.MAX_VALUE, holder[0].getLong(1));
      assertEquals(TWO_63.doubleValue(), holder[0].getDouble(1));
      assertEquals(Tool.NULL_LONG, holder[0].getLong(2));
      // the next fragment starts as a long column again
      assertInstanceOf(XBILongColumn.class,
                       holder[0].getCreator0().createColumn((char) 4, (char) 100));
   }

   @Test
   void intUnsignedValuesAboveIntMaxStayExact() {
      XTableColumn[] holder = { new XIntegerColumn((char) 4, (char) 100) };
      add(holder, 7);
      add(holder, 4294967295L);
      add(holder, 2147483648L);
      add(holder, 9L);
      add(holder, null);

      assertEquals(7, holder[0].getObject(0));
      assertEquals(4294967295L, holder[0].getObject(1));
      assertEquals(2147483648L, holder[0].getObject(2));
      // an in-range value keeps the class it has in the int column
      assertEquals(9, holder[0].getObject(3));
      assertNull(holder[0].getObject(4));
      assertInstanceOf(XIntegerColumn.class,
                       holder[0].getCreator0().createColumn((char) 4, (char) 100));
   }

   @Test
   void inRangeLongInIntColumnKeepsTheIntColumn() {
      XTableColumn column = new XIntegerColumn((char) 4, (char) 100);
      assertNull(column.addObject(5L));
      assertNull(column.addObject((long) Integer.MAX_VALUE));
      assertTrue(column.isPrimitive());
      assertEquals(Integer.MAX_VALUE, column.getObject(1));
   }

   /**
    * The big value is only in the later fragments, the first fragment stays a primitive column
    * that decides isPrimitive and the declared type for the whole table.
    */
   @Test
   void bigValueInALaterFragmentKeepsAllRowsCorrect() {
      int rows = 8192 * 2 + 50;
      XSwappableTable table =
         new XSwappableTable(new XTableColumnCreator[] { XBILongColumn.getCreator() });

      try {
         table.addRow(new Object[] { "id" });

         for(int i = 1; i < rows; i++) {
            BigInteger value = BigInteger.valueOf(i);

            if(i == 8192 + 10) {
               value = MAX_U64;
            }
            else if(i == 8192 * 2 + 5) {
               value = TWO_63;
            }

            table.addRow(new Object[] { value });
         }

         table.complete();

         assertTrue(table.isPrimitive(0));
         assertEquals(rows, table.getRowCount());
         assertEquals(Long.class, table.getColType(0));

         for(int i = 1; i < rows; i++) {
            Object expected = i == 8192 + 10 ? MAX_U64 :
               (i == 8192 * 2 + 5 ? TWO_63 : (Object) Long.valueOf(i));
            assertEquals(expected, table.getObject(i, 0), "row " + i);
         }

         // the primitive accessors agree with the objects in every fragment
         assertEquals(7L, table.getLong(7, 0));
         assertEquals(8192 + 9L, table.getLong(8192 + 9, 0));
         assertEquals(8192 + 11L, table.getLong(8192 + 11, 0));
         assertEquals(Long.MAX_VALUE, table.getLong(8192 + 10, 0));
         assertEquals(MAX_U64.doubleValue(), table.getDouble(8192 + 10, 0));
      }
      finally {
         table.dispose();
      }
   }

   /**
    * The declared (runtime) type of the unsigned columns, which the worksheet column type is
    * taken from, must stay Long / Integer, as before the fix.
    */
   @Test
   void declaredTypeOfUnsignedColumnsIsUnchanged() {
      inetsoft.uql.jdbc.util.MySQLTypes types = new inetsoft.uql.jdbc.util.MySQLTypes();
      int bigint = types.fixSQLType(java.sql.Types.BIGINT, "BIGINT UNSIGNED");
      int integer = types.fixSQLType(java.sql.Types.INTEGER, "INT UNSIGNED");

      assertEquals(Long.class, types.convertToJava(bigint));
      assertEquals(Integer.class, types.convertToJava(integer));
      assertEquals(Long.class,
                   types.getXTableColumnCreator(java.sql.Types.BIGINT, "BIGINT UNSIGNED").getColType());
      assertEquals(Integer.class,
                   types.getXTableColumnCreator(java.sql.Types.INTEGER, "INT UNSIGNED").getColType());
      assertInstanceOf(XBILongColumn.class,
         types.getXTableColumnCreator(java.sql.Types.BIGINT, "BIGINT UNSIGNED")
            .createColumn((char) 4, (char) 10));
      assertInstanceOf(XIntegerColumn.class,
         types.getXTableColumnCreator(java.sql.Types.INTEGER, "INT UNSIGNED")
            .createColumn((char) 4, (char) 10));
   }

   private static void add(XTableColumn[] holder, Object value) {
      XTableColumn replacement = holder[0].addObject(value);

      if(replacement != null) {
         holder[0] = replacement;
      }
   }
}
