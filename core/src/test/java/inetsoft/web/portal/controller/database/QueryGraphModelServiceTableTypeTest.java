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
package inetsoft.web.portal.controller.database;

import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.XSourceInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85673, the path of a data source tree entry is not always rooted at the data source
 * name. With an additional connection it is rooted at the connection name, e.g.
 * ds/TABLE/SA/ORDERS for the data source Examples/Orders.
 */
@Tag("core")
class QueryGraphModelServiceTableTypeTest {
   @Test
   void usesEntryTableTypeOfConnectionRootedEntry() {
      AssetEntry entry = entry("ds/TABLE/SA/ORDERS");
      entry.setProperty(XSourceInfo.TABLE_TYPE, "VIEW");

      assertEquals("VIEW", tableType(entry));
   }

   @Test
   void returnsNullForConnectionRootedEntryWithoutTableType() {
      assertNull(tableType(entry("ds/TABLE/SA/ORDERS")));
   }

   @Test
   void returnsNullWhenParentIsTheDataSourceItself() {
      assertNull(tableType(entry(DATABASE + "/ORDERS")));
   }

   @Test
   void parsesPathRootedAtDataSource() {
      assertEquals("VIEW", tableType(entry(DATABASE + "/VIEW/SA/ORDERS")));
   }

   private static String tableType(AssetEntry entry) {
      QueryGraphModelService service = new QueryGraphModelService(null, null, null, null);
      return ReflectionTestUtils.invokeMethod(service, "getTableType", entry, DATABASE);
   }

   private static AssetEntry entry(String path) {
      return new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.PHYSICAL_TABLE,
                            path, null, "host-org");
   }

   private static final String DATABASE = "Examples/Orders";
}
