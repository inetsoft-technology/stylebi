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

package inetsoft.web.wiz.service.paging;

import inetsoft.web.wiz.model.WizEndpointCatalog;
import inetsoft.web.wiz.model.WizEndpointCatalogEntry;
import inetsoft.web.wiz.service.EndpointCatalogReader;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The catalogue's {@code paged} must follow the connector's own pagination, not the JSON key: the
 * fake connector pages by a {@code pageType} and ignores {@code paged}, as Zendesk and HubSpot do.
 */
@Tag("core")
public class EndpointCatalogReaderPagingTest {
   @Test
   void pagedFollowsTheConnectorNotTheJsonKey() throws Exception {
      Map<String, Boolean> paged = pagedByName(PageTypeQuery.class);

      // pageType 1 and no paged key: the connector pages it.
      assertEquals(Boolean.TRUE, paged.get("ByPageType"));
      assertEquals(Boolean.FALSE, paged.get("Plain"));
      assertEquals(Boolean.FALSE, paged.get("Absent"));
   }

   @Test
   void jsonPagedTrueIsKeptWhenTheConnectorAnswersNotPaged() throws Exception {
      // A connector whose paging depends on a parameter answers "not paged" on a bare instance
      // (Asana); the catalogue must not lose a true it already had.
      assertEquals(Boolean.TRUE, pagedByName(PageTypeQuery.class).get("JsonOnly"));
   }

   @Test
   void aThrowingEntryFallsBackToItsJsonFlagAndLeavesTheOthers() throws Exception {
      Map<String, Boolean> paged = pagedByName(PageTypeQuery.class);

      assertEquals(Boolean.TRUE, paged.get("ThrowsPaged"));
      // No JSON flag and a throwing connector: unchanged (absent), which readers treat as false.
      assertNull(paged.get("ThrowsUnpaged"));
      assertEquals(Boolean.TRUE, paged.get("ByPageType"));
   }

   @Test
   void aQueryThatCannotBeBuiltKeepsTheJsonFlags() throws Exception {
      Map<String, Boolean> paged = pagedByName(NoDefaultConstructorQuery.class);

      assertEquals(Boolean.TRUE, paged.get("JsonOnly"));
      assertNull(paged.get("ByPageType"));
   }

   @Test
   void aQueryWithoutIsPagedKeepsTheJsonFlags() throws Exception {
      Map<String, Boolean> paged = pagedByName(NoIsPagedQuery.class);

      assertEquals(Boolean.TRUE, paged.get("JsonOnly"));
      assertNull(paged.get("ByPageType"));
   }

   @Test
   void plainReadStillReturnsTheJsonFlagsOnly() throws Exception {
      WizEndpointCatalog catalog = new EndpointCatalogReader().read(PageTypeQuery.class);
      Map<String, Boolean> paged = new HashMap<>();

      for(WizEndpointCatalogEntry entry : catalog.endpoints()) {
         paged.put(entry.name(), entry.paged());
      }

      assertNull(paged.get("ByPageType"));
   }

   @Test
   void noCatalogueStillReturnsNull() throws Exception {
      assertNull(new EndpointCatalogReader().readWithConnectorPaging(String.class));
   }

   private static Map<String, Boolean> pagedByName(Class<?> queryClass) throws Exception {
      WizEndpointCatalog catalog = new EndpointCatalogReader().readWithConnectorPaging(queryClass);
      assertEquals(6, catalog.endpoints().size());
      Map<String, Boolean> paged = new HashMap<>();

      for(WizEndpointCatalogEntry entry : catalog.endpoints()) {
         paged.put(entry.name(), entry.paged());
      }

      return paged;
   }

   /** Pages by {@code pageType}, ignoring the {@code paged} key; fails for two endpoints. */
   public static class PageTypeQuery {
      public PageTypeQuery() {
      }

      public void setEndpoint(String endpoint) {
         if(endpoint.startsWith("Throws")) {
            throw new IllegalStateException("needs a datasource");
         }

         this.paged = "ByPageType".equals(endpoint);
      }

      public boolean isPaged() {
         return paged;
      }

      private boolean paged;
   }

   public static class NoDefaultConstructorQuery extends PageTypeQuery {
      public NoDefaultConstructorQuery(String unused) {
      }
   }

   public static class NoIsPagedQuery {
      public void setEndpoint(String endpoint) {
      }
   }
}
