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
package inetsoft.uql.jdbc.util;

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.Condition;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.StringReader;
import java.sql.CallableStatement;
import java.sql.ResultSet;
import java.sql.Types;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82548: trailing blanks of fixed-width CHAR/NCHAR values must be removed when reading
 * JDBC results, so in-memory conditions on them match what the user sees.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class SQLTypesCharTrimTest {
   private static Object read(SQLTypes types, int type, String value) throws Exception {
      ResultSet rs = mock(ResultSet.class);
      when(rs.getString(1)).thenReturn(value);
      return types.getObject(rs, 1, type);
   }

   @Test
   void charIsRightTrimmed() throws Exception {
      assertEquals("ab", read(new SQLTypes(), Types.CHAR, "ab   "));
   }

   @Test
   void ncharIsRightTrimmedDirectAndViaFixSqlType() throws Exception {
      SQLTypes types = new SQLTypes();
      assertEquals("ab", read(types, Types.NCHAR, "ab   "));
      assertEquals(Types.CHAR, types.fixSQLType(Types.NCHAR, null));
      assertEquals(Types.CHAR, types.fixSQLType(Types.OTHER, "nchar"));
      assertEquals("ab", read(types, types.fixSQLType(Types.NCHAR, "whatever"), "ab   "));
   }

   @Test
   void varcharIsUnchanged() throws Exception {
      SQLTypes types = new SQLTypes();
      assertEquals("ab   ", read(types, Types.VARCHAR, "ab   "));
      assertEquals("ab   ", read(types, Types.NVARCHAR, "ab   "));
   }

   @Test
   void clobAndLongvarcharAreUnchanged() throws Exception {
      SQLTypes types = new SQLTypes();
      ResultSet rs = mock(ResultSet.class);
      when(rs.getCharacterStream(1)).thenAnswer(a -> new StringReader("ab   "));
      assertEquals("ab   ", types.getObject(rs, 1, Types.CLOB));
      assertEquals("ab   ", types.getObject(rs, 1, Types.LONGVARCHAR));
   }

   @Test
   void onlyTrailingBlanksAreRemoved() throws Exception {
      SQLTypes types = new SQLTypes();
      assertEquals("  ab", read(types, Types.CHAR, "  ab  "));
      assertEquals("ab\t", read(types, Types.CHAR, "ab\t  "));
      assertEquals("", read(types, Types.CHAR, "     "));
      assertNull(read(types, Types.CHAR, null));
   }

   @Test
   void callableStatementCharIsTrimmed() throws Exception {
      CallableStatement cs = mock(CallableStatement.class);
      when(cs.getString(1)).thenReturn("ab   ");
      SQLTypes types = new SQLTypes();
      assertEquals("ab", types.getObject(cs, 1, Types.CHAR));
      assertEquals("ab", types.getObject(cs, 1, Types.NCHAR));

      when(cs.getString(2)).thenReturn("ab   ");
      assertEquals("ab   ", types.getObject(cs, 2, Types.VARCHAR));
   }

   @Test
   void propertyFalseKeepsPadding() throws Exception {
      String old = SreeEnv.getProperty("jdbc.char.trim");

      try {
         SreeEnv.setProperty("jdbc.char.trim", "false");
         assertEquals("ab   ", read(new SQLTypes(), Types.CHAR, "ab   "));
      }
      finally {
         SreeEnv.setProperty("jdbc.char.trim", old);
      }
   }

   @Test
   void oracleKeepsPadding() throws Exception {
      assertEquals("ab   ", read(new OracleSQLTypes(), Types.CHAR, "ab   "));
   }

   private static Condition cond(int op, Object... values) {
      Condition c = new Condition(XSchema.STRING);
      c.setOperation(op);

      for(Object v : values) {
         c.addValue(v);
      }

      return c;
   }

   @Test
   void conditionsMatchTrimmedValue() throws Exception {
      Object v = read(new SQLTypes(), Types.CHAR, "ab   ");
      assertTrue(cond(XCondition.EQUAL_TO, "ab").evaluate(v));
      assertTrue(cond(XCondition.ONE_OF, "ab", "abc").evaluate(v));
      assertTrue(cond(XCondition.LIKE, "ab").evaluate(v));
      assertFalse(cond(XCondition.LESS_THAN, "ab").evaluate(v));
      assertFalse(cond(XCondition.GREATER_THAN, "ab").evaluate(v));
   }

   @Test
   void paddedValueIsTheRedControl() {
      assertFalse(cond(XCondition.EQUAL_TO, "ab").evaluate("ab   "));
   }
}
