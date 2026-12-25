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

import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("core")
class WizJdbcTableSqlTest {
   private static AssetEntry entry(boolean supportCatalog, boolean hasSchema) {
      AssetEntry e = new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.PHYSICAL_TABLE, "ds/T", null);
      e.setProperty("supportCatalog", String.valueOf(supportCatalog));
      e.setProperty("hasSchema", String.valueOf(hasSchema));
      return e;
   }

   @Test
   void qualifiesWithCatalogAndSchemaWhenSupported() {
      assertEquals("db.dbo.ORDERS",
         WizJdbcTableSql.buildQualifiedTableName("ORDERS", "db", "dbo", entry(true, true)));
   }

   @Test
   void doesNotRepeatAnExistingPrefix() {
      assertEquals("db.dbo.ORDERS",
         WizJdbcTableSql.buildQualifiedTableName("db.dbo.ORDERS", "db", "dbo", entry(true, true)));
   }

   @Test
   void skipsCatalogAndSchemaTheDatabaseDoesNotSupport() {
      assertEquals("ORDERS",
         WizJdbcTableSql.buildQualifiedTableName("ORDERS", "db", "dbo", entry(false, false)));
   }
}
