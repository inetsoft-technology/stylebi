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

package inetsoft.web.wiz.service;

import inetsoft.uql.VariableTable;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.schema.XSchema;

import java.util.List;
import java.util.Locale;

/**
 * Builds the two single-column queries behind the wiz column-value endpoints. Values to compare are
 * bound as $(wiz_vN) variables -- VarSQL turns them into PreparedStatement parameters -- so no literal
 * from a user or a model ever reaches the SQL text.
 */
final class WizColumnValueQueries {
   static final String VAR_PREFIX = "wiz_v";
   private static final String MONGO_DRIVER = "mongodb.jdbc.MongoDriver";

   record Built(JDBCQuery query, VariableTable vars, String columnPath) {
   }

   private WizColumnValueQueries() {
   }

   static Built list(ResolvedJdbcTable table, String attribute, String dtype, int maxRows,
                     int timeoutSeconds, XRepository xrepository, XPrincipal principal)
      throws Exception
   {
      JDBCQuery query = newQuery(table.dataSource(), maxRows, timeoutSeconds);
      WizJdbcTableSql.setupTable(query, table.entry(), xrepository, principal);
      return finishList(query, attribute, dtype);
   }

   static Built exists(ResolvedJdbcTable table, String attribute, String dtype,
                       List<String> values, int maxRows, int timeoutSeconds,
                       XRepository xrepository, XPrincipal principal)
      throws Exception
   {
      JDBCQuery query = newQuery(table.dataSource(), maxRows, timeoutSeconds);
      WizJdbcTableSql.setupTable(query, table.entry(), xrepository, principal);
      return finishExists(query, attribute, dtype, values);
   }

   // Test seams: the same SQL without fixUniformSQLInfo, which needs a live repository.
   static Built listForTest(JDBCDataSource ds, String table, String attribute, String dtype,
                            int maxRows, int timeoutSeconds)
   {
      JDBCQuery query = newQuery(ds, maxRows, timeoutSeconds);
      ((UniformSQL) query.getSQLDefinition()).addTable(table);
      return finishList(query, attribute, dtype);
   }

   static Built existsForTest(JDBCDataSource ds, String table, String attribute, String dtype,
                              List<String> values, int maxRows, int timeoutSeconds)
   {
      JDBCQuery query = newQuery(ds, maxRows, timeoutSeconds);
      ((UniformSQL) query.getSQLDefinition()).addTable(table);
      return finishExists(query, attribute, dtype, values);
   }

   private static JDBCQuery newQuery(JDBCDataSource ds, int maxRows, int timeoutSeconds) {
      JDBCQuery query = new JDBCQuery();
      UniformSQL sql = new UniformSQL();
      sql.setDataSource(ds);
      query.setSQLDefinition(sql);
      query.setDataSource(ds);
      query.setMaxRows(maxRows);
      query.setTimeout(timeoutSeconds);
      return query;
   }

   private static Built finishList(JDBCQuery query, String attribute, String dtype) {
      UniformSQL sql = (UniformSQL) query.getSQLDefinition();
      String path = selectColumn(sql, attribute, dtype);
      sql.setDistinct(!isMongo((JDBCDataSource) query.getDataSource()));
      return new Built(query, new VariableTable(), path);
   }

   private static Built finishExists(JDBCQuery query, String attribute, String dtype,
                                     List<String> values)
   {
      Built built = finishList(query, attribute, dtype);
      UniformSQL sql = (UniformSQL) query.getSQLDefinition();
      SQLHelper helper = SQLHelper.getSQLHelper(sql);
      StringBuilder in = new StringBuilder();

      // The probe side is normalized here and bound bare: a function over an untyped parameter is
      // rejected by Derby and older DB2. The column side uses LTRIM(RTRIM()), not TRIM(), which SQL
      // Server before 2017 lacks. The SELECT still reads the raw column, so the stored spelling returns.
      for(int i = 0; i < values.size(); i++) {
         String var = VAR_PREFIX + i;
         built.vars().put(var, normalize(values.get(i)));
         in.append(i == 0 ? "" : ", ").append("$(").append(var).append(")");
      }

      String column = helper.quotePath(built.columnPath(), true);
      sql.combineWhereByAnd(new XExpressionCondition(new XExpression(
         "UPPER(LTRIM(RTRIM(" + column + "))) IN (" + in + ")", XExpression.EXPRESSION)));
      return built;
   }

   static String normalize(String value) {
      return value.trim().toUpperCase(Locale.ROOT);
   }

   private static String selectColumn(UniformSQL sql, String attribute, String dtype) {
      String alias = sql.getTableAlias(0);
      String path = alias + "." + attribute;
      JDBCSelection selection = (JDBCSelection) sql.getSelection();
      selection.addColumn(path);
      selection.setTable(path, alias);
      selection.setType(path, dtype != null ? dtype : XSchema.STRING);
      return path;
   }

   private static boolean isMongo(JDBCDataSource ds) {
      return MONGO_DRIVER.equals(ds.getDriver());
   }
}
