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

import inetsoft.uql.XPrincipal;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.jdbc.*;
import inetsoft.uql.jdbc.util.JDBCUtil;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.util.Tool;

/**
 * Adds a physical table to a wiz JDBC query the way the annotation raw-data export does, so every
 * wiz query that names a table by its annotated coordinates qualifies it identically.
 */
final class WizJdbcTableSql {
   private WizJdbcTableSql() {
   }

   static void setupTable(JDBCQuery query, AssetEntry table, XRepository xrepository,
                          XPrincipal principal) throws Exception
   {
      JDBCDataSource dataSource = (JDBCDataSource) query.getDataSource();
      UniformSQL sql = (UniformSQL) query.getSQLDefinition();
      String name = table.getProperty("source_with_no_quote");
      String catalog = table.getProperty(XSourceInfo.CATALOG);
      String schema = table.getProperty(XSourceInfo.SCHEMA);
      name = buildQualifiedTableName(name, catalog, schema, table);
      SelectTable selectTable = sql.addTable(name);
      selectTable.setCatalog(catalog);
      selectTable.setSchema(schema);
      sql.removeAllFields();
      JDBCUtil.fixUniformSQLInfo(sql, xrepository, principal.getName(), dataSource, principal);
   }

   static String buildQualifiedTableName(String name, String catalog, String schema,
                                         AssetEntry tableEntry)
   {
      // Capability flags are set on the entry by MetadataApiService.buildTableAssetEntry().
      // For databases with neither catalog nor schema (SQLite, MS Access, etc.) the
      // catalog/schema strings on the entry are empty, so the Tool.isEmptyString() guards
      // below are sufficient without consulting the database.
      boolean supportsCatalog = "true".equals(tableEntry.getProperty("supportCatalog"));
      boolean supportsSchema = "true".equals(tableEntry.getProperty("hasSchema"));

      // Strip the catalog prefix already present in name before checking the schema prefix,
      // so that "mydb.dbo.mytable" does not get a redundant "dbo." prepended.
      String nameWithoutCatalog = !Tool.isEmptyString(catalog) && name.startsWith(catalog + ".")
         ? name.substring(catalog.length() + 1)
         : name;

      StringBuilder qualified = new StringBuilder();

      if(supportsCatalog && !Tool.isEmptyString(catalog) && !name.startsWith(catalog + ".")) {
         qualified.append(catalog).append(".");
      }

      if(supportsSchema && !Tool.isEmptyString(schema) && !nameWithoutCatalog.startsWith(schema + ".")) {
         qualified.append(schema).append(".");
      }

      qualified.append(name);
      return qualified.toString();
   }
}
