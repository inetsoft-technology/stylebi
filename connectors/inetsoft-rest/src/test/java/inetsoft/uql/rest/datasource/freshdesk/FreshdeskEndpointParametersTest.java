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

package inetsoft.uql.rest.datasource.freshdesk;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.EndpointsTestConfig;
import inetsoft.test.ReplaySupport;
import inetsoft.test.ScriptedHttpHandler;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.tabular.RestParameter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83427: the list endpoints of Freshdesk do not serve a {@code query} parameter (only the
 * {@code /v2/search/*} operations do), so sending it makes Freshdesk answer 400 {@code
 * invalid_field}; and the satisfaction ratings endpoint wants {@code user_id}, not
 * {@code userId}. Runs the real query with scripted responses and checks what goes on the wire.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, EndpointsTestConfig.class,
               SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class FreshdeskEndpointParametersTest {
   @Test
   void listEndpointsDoNotSendQuery() throws Exception {
      for(String endpoint : new String[] { "Tickets", "Contacts", "Companies" }) {
         ScriptedHttpHandler http = new ScriptedHttpHandler().on("/v2/", "[{\"id\":1}]");
         FreshdeskQuery query = query(endpoint, Map.of("Query", "(status:2)"));

         assertEquals(1, ReplaySupport.run(query, http).size(), endpoint);
         assertEquals(1, http.requests().size(), http.requests().toString());
         String url = http.requests().get(0);
         assertFalse(url.contains("query="), endpoint + ": " + url);
         assertFalse(url.contains("status"), endpoint + ": " + url);
      }
   }

   @Test
   void listEndpointsDoNotOfferQuery() {
      for(String endpoint : new String[] { "Tickets", "Contacts", "Companies" }) {
         for(RestParameter parameter : query(endpoint, Map.of()).getParameters()
            .getParameters())
         {
            assertNotEquals("Query", parameter.getName(), endpoint);
         }
      }
   }

   @Test
   void satisfactionRatingsSendUserIdWithUnderscore() throws Exception {
      ScriptedHttpHandler http = new ScriptedHttpHandler()
         .on("/v2/surveys/satisfaction_ratings", "[{\"id\":1}]");

      ReplaySupport.run(query("Satisfaction Ratings", Map.of("User ID", "77")), http);

      assertEquals(1, http.requests().size(), http.requests().toString());
      String url = http.requests().get(0);
      assertTrue(url.contains("user_id=77"), url);
      assertFalse(url.contains("userId"), url);
   }

   private static FreshdeskQuery query(String endpoint, Map<String, String> parameters) {
      FreshdeskDataSource dataSource = new FreshdeskDataSource();
      dataSource.setDomain("acme");
      dataSource.setApiKey("key");
      return ReplaySupport.query(dataSource, new FreshdeskQuery(), endpoint, "$", parameters);
   }
}
