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
package inetsoft.uql.jdbc;

import inetsoft.test.*;
import inetsoft.uql.XNode;
import inetsoft.uql.jdbc.util.SQLTypes;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Regression test for Bug #83578: {@code getTableColumns} merged the columns of every table whose
 * name matched the requested one as a JDBC LIKE pattern. {@code DatabaseMetaData.getColumns} treats
 * {@code _} as "any single character", so requesting {@code oauth_tokens} also returned the rows of
 * {@code oauth2tokens}, and the exported SELECT then referenced columns the table does not have.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class JDBCHandlerTableColumnsPatternTest {
   /** One getColumns row: schema, table, column. */
   private record ColumnRow(String schema, String table, String column) {}

   private static XNode tableColumns(String requested, List<ColumnRow> rows) throws Exception {
      ResultSet columns = mock(ResultSet.class);
      final int[] cursor = { -1 };
      ResultSetMetaData rsmd = mock(ResultSetMetaData.class);
      when(rsmd.getColumnType(anyInt())).thenReturn(Types.INTEGER);
      when(columns.getMetaData()).thenReturn(rsmd);
      when(columns.next()).thenAnswer(inv -> ++cursor[0] < rows.size());
      when(columns.getString(anyInt())).thenAnswer(inv -> {
         ColumnRow row = rows.get(cursor[0]);

         return switch((Integer) inv.getArgument(0)) {
            case 2 -> row.schema();
            case 3 -> row.table();
            case 4 -> row.column();
            case 6 -> "varchar";
            default -> null;
         };
      });
      when(columns.getInt(anyInt())).thenReturn(Types.VARCHAR);

      DatabaseMetaData meta = mock(DatabaseMetaData.class);
      ResultSet schemas = mock(ResultSet.class);
      when(schemas.next()).thenReturn(false);
      when(meta.getSchemas()).thenReturn(schemas);
      when(meta.getDriverName()).thenReturn("PostgreSQL JDBC Driver");
      // Like a real driver, ignore the exact-name intent: the table name is a LIKE pattern.
      when(meta.getColumns(any(), any(), any(), any())).thenReturn(columns);

      JDBCHandler handler = new JDBCHandler();
      JDBCDataSource xds = mock(JDBCDataSource.class);
      when(xds.getDatabaseType()).thenReturn(JDBCDataSource.JDBC_POSTGRESQL);
      when(xds.getDatabaseTypeString()).thenReturn("postgresql");
      Field xdsField = JDBCHandler.class.getDeclaredField("xds");
      xdsField.setAccessible(true);
      xdsField.set(handler, xds);
      Field typesField = JDBCHandler.class.getDeclaredField("sqlTypes");
      typesField.setAccessible(true);
      typesField.set(handler, SQLTypes.getSQLTypes(xds));

      XNode mtype = new XNode(requested);
      mtype.setAttribute("schema", "public");

      Method m = JDBCHandler.class.getDeclaredMethod(
         "getTableColumns", java.sql.Connection.class, DatabaseMetaData.class, XNode.class);
      m.setAccessible(true);
      return (XNode) m.invoke(handler, mock(java.sql.Connection.class), meta, mtype);
   }

   private static List<String> columnNames(XNode root) {
      XNode result = root.getChild(0);
      List<String> names = new ArrayList<>();

      for(int i = 0; i < result.getChildCount(); i++) {
         names.add(result.getChild(i).getName());
      }

      return names;
   }

   @Test
   void underscoreInTableNameDoesNotMergeOtherTableColumns() throws Exception {
      XNode root = tableColumns("oauth_tokens", List.of(
         new ColumnRow("public", "oauth_tokens", "secret"),
         new ColumnRow("public", "oauth2tokens", "access_token"),
         new ColumnRow("public", "oauth_tokens", "tstate")));

      assertEquals(List.of("secret", "tstate"), columnNames(root));
   }

   @Test
   void otherSchemaRowsAreDropped() throws Exception {
      XNode root = tableColumns("t", List.of(
         new ColumnRow("public", "t", "a"),
         new ColumnRow("other", "t", "b")));

      assertEquals(List.of("a"), columnNames(root));
   }

   @Test
   void tableNameComparisonIgnoresCase() throws Exception {
      XNode root = tableColumns("OAUTH_TOKENS", List.of(
         new ColumnRow("PUBLIC", "oauth_tokens", "secret")));

      assertEquals(List.of("secret"), columnNames(root));
   }

   @Test
   void keepsAllRowsWhenNoRowMatchesTheRequestedName() throws Exception {
      // e.g. the handler quotes a dotted MySQL table name but the driver reports the bare name
      XNode root = tableColumns("`a.b`", List.of(
         new ColumnRow("public", "a.b", "x"),
         new ColumnRow("public", "a.b", "y")));

      assertEquals(List.of("x", "y"), columnNames(root));
   }

   @Test
   void helperKeepsRowsWithNullSchemaOrTable() throws Exception {
      ResultSet row = mock(ResultSet.class);
      when(row.getString(2)).thenReturn(null);
      when(row.getString(3)).thenReturn(null);

      assertTrue(JDBCHandler.matchesRequestedTable(row, "public", "t"));

      when(row.getString(3)).thenReturn("t2");
      assertFalse(JDBCHandler.matchesRequestedTable(row, "public", "t"));
   }
}
