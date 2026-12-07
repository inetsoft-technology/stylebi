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
package inetsoft.uql.rest.datasource.hubspot;

import com.jayway.jsonpath.JsonPath;
import inetsoft.test.EndpointsSpringContext;
import inetsoft.test.SreeHome;
import inetsoft.uql.rest.pagination.PaginationSpec;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks each iteration-paged HubSpot endpoint against the field name its real response uses for
 * "there is another page". The replay test builds its pages from the endpoint's own settings, so
 * it cannot notice a wrong field name; this table is the independent statement of the real names.
 */
@EndpointsSpringContext
@SreeHome
class HubSpotHasMoreFieldTest {
   /** The has-more field each of these offset-paged endpoints answers. */
   private static final Map<String, String> HAS_MORE_FIELD = Map.of(
      "Companies", "has-more",
      "Associated Deals", "hasMore",
      "Engagements", "hasMore",
      "Line Items", "hasMore",
      "Products", "hasMore");

   @Test
   void hasNextPathNamesTheFieldTheEndpointAnswers() {
      for(Map.Entry<String, String> entry : HAS_MORE_FIELD.entrySet()) {
         PaginationSpec spec = spec(entry.getKey());
         assertEquals("$." + entry.getValue(), spec.getHasNextParam().getValue(),
                      entry.getKey());
      }
   }

   @Test
   void engagementsPageThatHasMoreIsReadAsHavingAnotherPage() {
      String page = "{\"results\":[{\"engagement\":{\"id\":1}}],\"hasMore\":true,\"offset\":100}";
      String path = spec("Engagements").getHasNextParam().getValue();

      assertEquals(Boolean.TRUE, JsonPath.read(page, path));
      assertEquals(100, (int) JsonPath.read(page, spec("Engagements").getPageOffsetParamToRead()
         .getValue()));
   }

   @Test
   void companiesPageThatHasMoreIsStillReadAsHavingAnotherPage() {
      String page = "{\"companies\":[{\"companyId\":1}],\"has-more\":true,\"offset\":100}";
      String path = spec("Companies").getHasNextParam().getValue();

      assertEquals(Boolean.TRUE, JsonPath.read(page, path));
   }

   private static PaginationSpec spec(String endpoint) {
      HubSpotQuery query = new HubSpotQuery();
      query.setDataSource(new HubSpotDataSource());
      query.setEndpoint(endpoint);
      PaginationSpec spec = query.getPaginationSpec();
      assertNotNull(spec, endpoint);
      return spec;
   }
}
