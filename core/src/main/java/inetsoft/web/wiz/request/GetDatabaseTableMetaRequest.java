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

public class GetDatabaseTableMetaRequest {
   public String getDsName() {
      return dsName;
   }

   public void setDsName(String dsName) {
      this.dsName = dsName;
   }

   public String getTableName() {
      return tableName;
   }

   public void setTableName(String tableName) {
      this.tableName = tableName;
   }

   public String getCatalog() {
      return catalog;
   }

   public void setCatalog(String catalog) {
      this.catalog = catalog;
   }

   public String getSchema() {
      return schema;
   }

   public void setSchema(String schema) {
      this.schema = schema;
   }

   /**
    * Optional read option for a file-backed tabular target (ServerFile): the text encoding, a
    * java charset name. Null (the default) lets the connector detect it. Ignored by JDBC sources.
    */
   public String getEncoding() {
      return encoding;
   }

   public void setEncoding(String encoding) {
      this.encoding = encoding;
   }

   /**
    * Optional: whether the first row of a file-backed tabular target is the header. Null (the
    * default) keeps the connector default (true). Ignored by JDBC sources.
    */
   public Boolean getFirstRowHeader() {
      return firstRowHeader;
   }

   public void setFirstRowHeader(Boolean firstRowHeader) {
      this.firstRowHeader = firstRowHeader;
   }

   private String encoding;
   private Boolean firstRowHeader;
   private String dsName;
   private String tableName;
   private String catalog;
   private String schema;
}
