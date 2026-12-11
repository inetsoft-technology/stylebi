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
package inetsoft.uql.jdbc;

import inetsoft.test.*;
import inetsoft.uql.XNode;
import inetsoft.uql.XDataSource;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83067: the schema type of a SQL query table whose metadata comes from the driver ignored
 * the driver's type name, so MySQL BIGINT UNSIGNED was declared long (values above 2^63 do not
 * fit) and INT UNSIGNED was declared integer.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class JDBCHandlerSqlColumnTypeTest {
   @Test
   void mysqlUnsignedTypesAreDeclaredWide() throws Exception {
      XNode root = columns("mysql",
         new int[] { Types.BIGINT, Types.INTEGER, Types.BIGINT, Types.INTEGER, Types.INTEGER,
                     Types.SMALLINT, Types.VARCHAR },
         new String[] { "BIGINT UNSIGNED", "INT UNSIGNED", "BIGINT", "INT", "MEDIUMINT UNSIGNED",
                        "SMALLINT UNSIGNED", "VARCHAR" });
      assertEquals(XSchema.DOUBLE, type(root, 0));
      assertEquals(XSchema.LONG, type(root, 1));
      assertEquals(XSchema.LONG, type(root, 2));
      assertEquals(XSchema.INTEGER, type(root, 3));
      assertEquals(XSchema.INTEGER, type(root, 4));
      assertEquals(XSchema.INTEGER, type(root, 5));
      assertEquals(XSchema.STRING, type(root, 6));
   }

   @Test
   void missingTypeNameKeepsTheTypeCodeResult() throws Exception {
      XNode root = columns("mysql", new int[] { Types.BIGINT, Types.INTEGER },
                           new String[] { null, null });
      assertEquals(XSchema.LONG, type(root, 0));
      assertEquals(XSchema.INTEGER, type(root, 1));
   }

   @Test
   void typeNameFailureKeepsTheTypeCodeResult() throws Exception {
      ResultSetMetaData meta = mock(ResultSetMetaData.class);
      when(meta.getColumnCount()).thenReturn(1);
      when(meta.getColumnName(1)).thenReturn("c");
      when(meta.getColumnLabel(1)).thenReturn("c");
      when(meta.getColumnType(1)).thenReturn(Types.BIGINT);
      when(meta.getColumnTypeName(1)).thenThrow(new SQLException("not supported"));
      assertEquals(XSchema.LONG, type(columns("mysql", meta), 0));
   }

   @Test
   void otherDatabasesIgnoreTheTypeName() throws Exception {
      // H2 REAL and Oracle OTHER keep the convertToXType result (double and string)
      XNode h2 = columns("h2", new int[] { Types.REAL, Types.BIGINT, Types.INTEGER },
                         new String[] { "REAL", "BIGINT UNSIGNED", "INT UNSIGNED" });
      assertEquals(XSchema.DOUBLE, type(h2, 0));
      assertEquals(XSchema.LONG, type(h2, 1));
      assertEquals(XSchema.INTEGER, type(h2, 2));

      XNode oracle = columns("oracle", new int[] { Types.OTHER }, new String[] { "XMLTYPE" });
      assertEquals(XSchema.STRING, type(oracle, 0));
   }

   private static String type(XNode root, int idx) {
      return ((XTypeNode) root.getChild(idx)).getType();
   }

   private static XNode columns(String dbType, int[] types, String[] names) throws Exception {
      ResultSetMetaData meta = mock(ResultSetMetaData.class);
      when(meta.getColumnCount()).thenReturn(types.length);

      for(int i = 0; i < types.length; i++) {
         when(meta.getColumnName(i + 1)).thenReturn("c" + i);
         when(meta.getColumnLabel(i + 1)).thenReturn("c" + i);
         when(meta.getColumnType(i + 1)).thenReturn(types[i]);
         when(meta.getColumnTypeName(i + 1)).thenReturn(names[i]);
      }

      return columns(dbType, meta);
   }

   private static XNode columns(String dbType, ResultSetMetaData meta) throws Exception {
      PreparedStatement stmt = mock(PreparedStatement.class);
      when(stmt.getMetaData()).thenReturn(meta);
      Connection conn = mock(Connection.class);
      when(conn.prepareStatement(anyString())).thenReturn(stmt);

      JDBCDataSource ds = mock(JDBCDataSource.class);
      when(ds.getDatabaseTypeString()).thenReturn(dbType);

      JDBCHandler handler = new JDBCHandler();
      Field f = null;

      for(Class<?> c = JDBCHandler.class; c != null && f == null; c = c.getSuperclass()) {
         try {
            f = c.getDeclaredField("xds");
         }
         catch(NoSuchFieldException ignore) {
         }
      }

      assertNotNull(f);
      f.setAccessible(true);
      f.set(handler, (XDataSource) ds);

      XNode mtype = new XNode("sqlquery");
      mtype.setAttribute("sql", "select 1");

      Method m = JDBCHandler.class.getDeclaredMethod("getSQLColumns", Connection.class,
                                                      XNode.class);
      m.setAccessible(true);
      return (XNode) m.invoke(handler, conn, mtype);
   }
}
