/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.uql.rest.json;

import inetsoft.test.*;
import inetsoft.uql.rest.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks when {@link HttpRestDataIteratorStrategy#handleRequest} records a completed run, which
 * decides whether an empty answer is refused as "no rows" or as a possible credentials problem.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, CredentialTestConfig.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
public class HttpRestDataIteratorStrategyRunCompletedTest {
   @Test
   public void bodylessSuccessRecordsTheCompletedRun() throws Exception {
      final RestJsonQuery query = newQuery();
      final JsonUnpagedRestDataIteratorStrategy strategy = strategy(
         query, request -> new TestHttpResponse(Collections.emptyList()));

      assertFalse(strategy.hasNext());
      assertTrue(query.isRunCompleted());
   }

   @Test
   public void bodySuccessRecordsTheCompletedRun() throws Exception {
      final RestJsonQuery query = newQuery();
      final JsonUnpagedRestDataIteratorStrategy strategy = strategy(
         query, request -> new TestHttpResponse("{\"data\": [1]}"));

      assertTrue(strategy.hasNext());
      assertTrue(query.isRunCompleted());
   }

   @Test
   public void handledHttpErrorDoesNotRecordTheCompletedRun() throws Exception {
      for(int status : new int[] { 401, 403, 500 }) {
         final RestJsonQuery query = newQuery();
         final JsonUnpagedRestDataIteratorStrategy strategy = strategy(query, request -> {
            final TestHttpResponse response = new TestHttpResponse(Collections.emptyList());
            throw new RestResponseException("status " + status, response);
         });

         assertFalse(strategy.hasNext());
         assertFalse(query.isRunCompleted(), "status " + status);
      }
   }

   private RestJsonQuery newQuery() {
      final RestJsonQuery query = new RestJsonQuery();
      final RestJsonDataSource datasource = new RestJsonDataSource();
      datasource.setURL("http://host");
      query.setDataSource(datasource);
      return query;
   }

   private JsonUnpagedRestDataIteratorStrategy strategy(RestJsonQuery query, Responder responder) {
      final IHttpHandler handler = new IHttpHandler() {
         @Override
         public HttpResponse executeRequest(RestRequest request) throws java.io.IOException {
            return responder.respond(request);
         }

         @Override
         public void close() {
            // no-op
         }
      };

      return new JsonUnpagedRestDataIteratorStrategy(
         query, new JsonTransformer(), handler, new RestErrorHandler());
   }

   private interface Responder {
      HttpResponse respond(RestRequest request) throws java.io.IOException;
   }
}
