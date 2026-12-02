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
package inetsoft.uql.jdbc.util;

import inetsoft.test.*;
import inetsoft.uql.table.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83067: MySQL BIGINT UNSIGNED values above 2^63 wrapped to a negative number (or to the
 * null marker), and INT UNSIGNED values above 2^31 wrapped the same way in an int column.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class MySQLTypesUnsignedTest {
   private static final BigInteger MAX_U64 = new BigInteger("18446744073709551615");
   private static final BigInteger TWO_63 = new BigInteger("9223372036854775808");

   private final MySQLTypes types = new MySQLTypes();

   @Test
   void bigintUnsignedKeepsValuesAboveLongMax() throws Exception {
      int type = types.fixSQLType(Types.BIGINT, "BIGINT UNSIGNED");
      assertEquals(BigDecimal.class, types.convertToJava(type));

      ResultSet rs = mock(ResultSet.class);
      BigInteger[] values = { MAX_U64, TWO_63, BigInteger.valueOf(5) };

      XTableColumnCreator creator = types.getXTableColumnCreator(Types.BIGINT, "BIGINT UNSIGNED");
      XTableColumn column = creator.createColumn((char) 4, (char) 100);

      for(BigInteger value : values) {
         when(rs.getBigDecimal(1)).thenReturn(new BigDecimal(value));
         XTableColumn replacement = column.addObject(types.getObject(rs, 1, type));

         if(replacement != null) {
            column = replacement;
         }
      }

      for(int i = 0; i < values.length; i++) {
         assertEquals(0, new BigDecimal(values[i]).compareTo(
            new BigDecimal(column.getObject(i).toString())), "row " + i);
      }
   }

   @Test
   void bigintUnsignedNullStaysNull() throws Exception {
      int type = types.fixSQLType(Types.BIGINT, "BIGINT UNSIGNED");
      XTableColumn column =
         types.getXTableColumnCreator(Types.BIGINT, "BIGINT UNSIGNED").createColumn((char) 4, (char) 10);
      ResultSet rs = mock(ResultSet.class);
      when(rs.getBigDecimal(1)).thenReturn(null);
      column.addObject(types.getObject(rs, 1, type));
      assertNull(column.getObject(0));
   }

   @Test
   void intUnsignedIsReadAsLong() throws Exception {
      assertEquals(Types.BIGINT, types.fixSQLType(Types.INTEGER, "INT UNSIGNED"));
      assertEquals(Types.BIGINT, types.fixSQLType(Types.INTEGER, "INTEGER UNSIGNED"));

      XTableColumn column =
         types.getXTableColumnCreator(Types.INTEGER, "INT UNSIGNED").createColumn((char) 4, (char) 10);
      long[] values = { 4294967295L, 2147483648L, 7 };

      for(long value : values) {
         column.addObject(value);
      }

      for(int i = 0; i < values.length; i++) {
         assertEquals(values[i], ((Number) column.getObject(i)).longValue());
      }
   }

   @Test
   void signedAndSmallUnsignedTypesAreUnchanged() {
      assertEquals(Types.BIGINT, types.fixSQLType(Types.BIGINT, "BIGINT"));
      assertEquals(Types.INTEGER, types.fixSQLType(Types.INTEGER, "INT"));
      assertEquals(Types.INTEGER, types.fixSQLType(Types.INTEGER, "MEDIUMINT UNSIGNED"));
      assertEquals(Types.SMALLINT, types.fixSQLType(Types.SMALLINT, "SMALLINT UNSIGNED"));
      assertEquals(Long.class, types.convertToJava(types.fixSQLType(Types.BIGINT, "BIGINT")));
      assertInstanceOf(XBILongColumn.class,
         types.getXTableColumnCreator(Types.BIGINT, "BIGINT").createColumn((char) 4, (char) 10));
      assertInstanceOf(XIntegerColumn.class,
         types.getXTableColumnCreator(Types.INTEGER, "INT").createColumn((char) 4, (char) 10));
      assertInstanceOf(XIntegerColumn.class,
         types.getXTableColumnCreator(Types.INTEGER, "MEDIUMINT UNSIGNED")
            .createColumn((char) 4, (char) 10));
   }

   @Test
   void schemaTypeOfUnsignedColumnsIsUnchanged() {
      assertEquals(types.createTypeNode("c", Types.BIGINT, null).getClass(),
                   types.createTypeNode("c", Types.BIGINT, "BIGINT UNSIGNED").getClass());
      assertEquals(types.createTypeNode("c", Types.INTEGER, null).getClass(),
                   types.createTypeNode("c", Types.INTEGER, "INT UNSIGNED").getClass());
   }

   @Test
   void fragmentBoundaryKeepsBigValueExact() throws Exception {
      // rows above the 8192 fragment size are added to a new column built by the same creator
      int type = types.fixSQLType(Types.BIGINT, "BIGINT UNSIGNED");
      XTableColumnCreator creator = types.getXTableColumnCreator(Types.BIGINT, "BIGINT UNSIGNED");
      ResultSet rs = mock(ResultSet.class);

      for(int fragment = 0; fragment < 2; fragment++) {
         XTableColumn column = creator.createColumn((char) 4, (char) 8192);
         when(rs.getBigDecimal(1)).thenReturn(new BigDecimal(fragment == 0 ? 3 : 0).add(
            new BigDecimal(fragment == 0 ? BigInteger.ZERO : MAX_U64)));
         XTableColumn replacement = column.addObject(types.getObject(rs, 1, type));
         column = replacement != null ? replacement : column;
         assertEquals(0, new BigDecimal(fragment == 0 ? "3" : MAX_U64.toString())
            .compareTo(new BigDecimal(column.getObject(0).toString())), "fragment " + fragment);
      }
   }
}
