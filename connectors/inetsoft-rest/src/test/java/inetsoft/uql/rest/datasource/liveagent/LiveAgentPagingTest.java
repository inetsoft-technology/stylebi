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
package inetsoft.uql.rest.datasource.liveagent;

import inetsoft.test.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * LiveAgent GET endpoints declare their page number as a JSON_PATH parameter but must still send
 * it as a query parameter: a GET has no body (regression guard for Bug #82650).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, EndpointsTestConfig.class,
               SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@SreeHome
class LiveAgentPagingTest {
   @Test
   void pageNumberStaysAQueryParameterOnGet() throws Exception {
      ScriptedHttpHandler http = new ScriptedHttpHandler().onReplies(url -> true,
         ScriptedHttpHandler.reply(ReplaySupport.array(1, 10), "X-Total-Count", "25"),
         ScriptedHttpHandler.reply(ReplaySupport.array(11, 10), "X-Total-Count", "25"),
         ScriptedHttpHandler.reply(ReplaySupport.array(21, 5), "X-Total-Count", "25"));
      LiveAgentDataSource dataSource = new LiveAgentDataSource();
      dataSource.setApiKey("key");
      dataSource.setURL("https://acme.ladesk.com/api");
      LiveAgentQuery query = ReplaySupport.query(dataSource, new LiveAgentQuery(), "Tag list",
                                                 "$", Map.of());

      List<Map<String, Object>> rows = ReplaySupport.run(query, http);

      assertEquals(25, rows.size());
      assertEquals(3, http.requests().size(), http.requests().toString());
      assertTrue(http.requests().get(1).contains("_page=2"), http.requests().get(1));
      assertTrue(http.requests().get(2).contains("_page=3"), http.requests().get(2));

      for(String body : http.bodies()) {
         assertTrue(body == null || body.isEmpty(), "GET must not carry a body: " + body);
      }
   }
}
