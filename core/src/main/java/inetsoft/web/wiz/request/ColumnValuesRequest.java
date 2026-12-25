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

package inetsoft.web.wiz.request;

/** Body of POST /api/wiz/datasource/column-values. Coordinates as /datasource/table/meta takes them. */
public class ColumnValuesRequest {
   public String getDatasource() { return datasource; }
   public void setDatasource(String datasource) { this.datasource = datasource; }
   public String getCatalog() { return catalog; }
   public void setCatalog(String catalog) { this.catalog = catalog; }
   public String getSchema() { return schema; }
   public void setSchema(String schema) { this.schema = schema; }
   public String getTableName() { return tableName; }
   public void setTableName(String tableName) { this.tableName = tableName; }
   public String getColumn() { return column; }
   public void setColumn(String column) { this.column = column; }
   public Integer getMaxValues() { return maxValues; }
   public void setMaxValues(Integer maxValues) { this.maxValues = maxValues; }

   private String datasource;
   private String catalog;
   private String schema;
   private String tableName;
   private String column;
   private Integer maxValues;
}
