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
package inetsoft.uql.rest.json;

import inetsoft.test.*;
import inetsoft.uql.rest.pagination.PagedIterationIteratorStrategy;
import inetsoft.uql.rest.HttpResponse;
import inetsoft.uql.rest.IHttpHandler;
import inetsoft.uql.rest.RestDataIteratorStrategy;
import inetsoft.uql.rest.RestErrorHandler;
import inetsoft.uql.rest.RestRequest;
import inetsoft.uql.rest.datasource.zohocrm.*;
import inetsoft.uql.tabular.RestParameter;
import inetsoft.uql.tabular.RestParameters;
import inetsoft.uql.rest.pagination.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.net.URISyntaxException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, CredentialTestConfig.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
public class PagedIterationIteratorStrategyTest {
    @Test
    public void test() throws Exception {
        final RestJsonQuery query = new RestJsonQuery();
        final RestJsonDataSource datasource = new RestJsonDataSource();
        datasource.setURL("http://host");
        query.setDataSource(datasource);
        final PaginationSpec spec = query.getPaginationSpec();
        spec.setType(PaginationType.ITERATION);
        spec.setHasNextParam(new PaginationParameter("$.next_offset", PaginationParamType.JSON_PATH));
        spec.setPageOffsetParamToRead(new PaginationParameter("$.next_offset", PaginationParamType.JSON_PATH));
        spec.setPageOffsetParamToWrite(new PaginationParameter("offset", PaginationParamType.QUERY));

        final List<RequestResponse> requestResponses = new ArrayList<>();

        final String page1 = "{\"next_offset\": 2}";
        final String page2 = "{\"next_offset\": 3}";
        final String page3 = "{}";

        requestResponses.add(new RequestResponse(RestRequest.builder().query(query)
           .build(), new TestHttpResponse(page1)));
        requestResponses.add(new RequestResponse(RestRequest.builder().query(query)
           .queryParameters(Collections.singletonMap("offset", "2"))
           .build(), new TestHttpResponse(page2)));
        requestResponses.add(new RequestResponse(RestRequest.builder().query(query)
           .queryParameters(Collections.singletonMap("offset", "3"))
           .build(), new TestHttpResponse(page3)));

        final TestHttpHandler httpHandler = new TestHttpHandler(requestResponses);
        final JsonTransformer transformer = new JsonTransformer();

        final RestDataIteratorStrategy<Object> strategy = new PagedIterationIteratorStrategy<>(
           query, transformer, httpHandler, new RestErrorHandler(), new HttpResponseParameterParser(transformer));
        int count = 0;

        while(strategy.hasNext()) {
            assertNotNull(strategy.next());
            count++;
        }

        assertEquals(3, count);
    }

   @Test
   public void testOffsetInBody() throws Exception {
      final RestJsonQuery query = new RestJsonQuery();
      query.setRequestType("POST");
      final RestJsonDataSource datasource = new RestJsonDataSource();
      datasource.setURL("http://host");
      query.setDataSource(datasource);
      final PaginationSpec spec = query.getPaginationSpec();
      spec.setType(PaginationType.ITERATION);
      spec.setHasNextParam(new PaginationParameter("$.next_offset", PaginationParamType.JSON_PATH));
      spec.setPageOffsetParamToRead(new PaginationParameter("$.next_offset", PaginationParamType.JSON_PATH));
      spec.setPageOffsetParamToWrite(new PaginationParameter("offset", PaginationParamType.JSON_PATH));

      final List<RequestResponse> requestResponses = new ArrayList<>();

      // expected queries in query requests
      final RestJsonQuery query1 = (RestJsonQuery) query.clone();
      final RestJsonQuery query2 = (RestJsonQuery) query.clone();
      query2.setRequestBody("{\"offset\":[2]}");
      final RestJsonQuery query3 = (RestJsonQuery) query.clone();
      query3.setRequestBody("{\"offset\":\"strOffset\"}");

      final String page1 = "{\"next_offset\": [2]}";
      final String page2 = "{\"next_offset\": \"strOffset\"}";
      final String page3 = "{}";

      requestResponses.add(new RequestResponse(RestRequest.builder().query(query1)
                                                  .build(), new TestHttpResponse(page1)));
      requestResponses.add(new RequestResponse(RestRequest.builder().query(query2)
                                                  .build(), new TestHttpResponse(page2)));
      requestResponses.add(new RequestResponse(RestRequest.builder().query(query3)
                                                  .build(), new TestHttpResponse(page3)));

      final TestHttpHandler httpHandler = new TestHttpHandler(requestResponses);
      final JsonTransformer transformer = new JsonTransformer();

      final RestDataIteratorStrategy<Object> strategy = new PagedIterationIteratorStrategy<>(
         query, transformer, httpHandler, new RestErrorHandler(), new HttpResponseParameterParser(transformer));
      int count = 0;

      while(strategy.hasNext()) {
         assertNotNull(strategy.next());
         count++;
      }

      assertEquals(3, count);
   }

   @Test
   public void testHeaderHasNext() throws Exception {
      final RestJsonQuery query = new RestJsonQuery();
      final RestJsonDataSource datasource = new RestJsonDataSource();
      datasource.setURL("http://host");
      query.setDataSource(datasource);
      final PaginationSpec spec = query.getPaginationSpec();
      spec.setType(PaginationType.ITERATION);
      spec.setHasNextParam(new PaginationParameter("X-Next-Page", PaginationParamType.HEADER));
      spec.setPageOffsetParamToRead(new PaginationParameter("X-Next-Page", PaginationParamType.HEADER));
      spec.setPageOffsetParamToWrite(new PaginationParameter("page", PaginationParamType.QUERY));

      final List<RequestResponse> requestResponses = new ArrayList<>();
      requestResponses.add(new RequestResponse(RestRequest.builder().query(query).build(),
         new TestHttpResponse("{}", Collections.singletonList(new HttpHeader("X-Next-Page", "2")))));
      requestResponses.add(new RequestResponse(RestRequest.builder().query(query)
         .queryParameters(Collections.singletonMap("page", "2")).build(),
         new TestHttpResponse("{}", Collections.singletonList(new HttpHeader("X-Next-Page", "3")))));
      requestResponses.add(new RequestResponse(RestRequest.builder().query(query)
         .queryParameters(Collections.singletonMap("page", "3")).build(),
         new TestHttpResponse("{}", Collections.singletonList(new HttpHeader("X-Next-Page", "")))));

      final TestHttpHandler httpHandler = new TestHttpHandler(requestResponses);
      final JsonTransformer transformer = new JsonTransformer();

      final RestDataIteratorStrategy<Object> strategy = new PagedIterationIteratorStrategy<>(
         query, transformer, httpHandler, new RestErrorHandler(), new HttpResponseParameterParser(transformer));
      int count = 0;

      while(strategy.hasNext()) {
         assertNotNull(strategy.next());
         count++;
      }

      assertEquals(3, count);
   }

   // Bug #81936, an empty cursor on the last page ends paging instead of requesting "?cursor="
   @Test
   public void emptyCursorEndsPaging() throws Exception {
      final RestJsonQuery query = createCursorQuery();
      final List<RequestResponse> requestResponses = new ArrayList<>();

      requestResponses.add(new RequestResponse(RestRequest.builder().query(query)
         .build(), new TestHttpResponse("{\"items\": [1], \"cursor\": \"c1\"}")));
      requestResponses.add(new RequestResponse(RestRequest.builder().query(query)
         .queryParameters(Collections.singletonMap("cursor", "c1"))
         .build(), new TestHttpResponse("{\"items\": [2], \"cursor\": \"c2\"}")));
      requestResponses.add(new RequestResponse(RestRequest.builder().query(query)
         .queryParameters(Collections.singletonMap("cursor", "c2"))
         .build(), new TestHttpResponse("{\"items\": [3], \"cursor\": \"\"}")));

      assertEquals(3, countRequests(query, requestResponses));
   }

   // Bug #81936, a single page with an empty cursor is fetched once without error
   @Test
   public void emptyCursorOnSinglePage() throws Exception {
      final RestJsonQuery query = createCursorQuery();
      final List<RequestResponse> requestResponses = new ArrayList<>();

      requestResponses.add(new RequestResponse(RestRequest.builder().query(query)
         .build(), new TestHttpResponse("{\"items\": [1], \"cursor\": \"\"}")));

      assertEquals(1, countRequests(query, requestResponses));
   }

   // Bug #83621, incrementOffset with a reply that holds the CURRENT page: the first request
   // has no page, so the second must be page 2 and not page 1 again
   @Test
   public void incrementOffsetDoesNotReadFirstPageTwice() throws Exception {
      final RestJsonQuery query = new RestJsonQuery();
      final RestJsonDataSource datasource = new RestJsonDataSource();
      datasource.setURL("http://host");
      query.setDataSource(datasource);
      final PaginationSpec spec = query.getPaginationSpec();
      spec.setType(PaginationType.ITERATION);
      spec.setIncrementOffset(true);
      spec.setHasNextParam(new PaginationParameter("$.info.more_records", PaginationParamType.JSON_PATH));
      spec.setPageOffsetParamToRead(new PaginationParameter("$.info.page", PaginationParamType.JSON_PATH));
      spec.setPageOffsetParamToWrite(new PaginationParameter("page", PaginationParamType.QUERY));

      assertEquals(Arrays.asList("(none)", "2", "3"), requestedPages(query, 405, 200));
   }

   // Bug #83621, the same ZohoCRMQuery spec the Zoho paged endpoints build
   @Test
   public void zohoRecordsDoNotReadFirstPageTwice() throws Exception {
      final ZohoCRMQuery query = new ZohoCRMQuery();
      query.setDataSource(new ZohoCRMDataSource());
      query.setEndpoint("Records");
      final RestParameters parameters = query.getParameters();

      for(RestParameter parameter : parameters.getParameters()) {
         if("Module API Name".equals(parameter.getName())) {
            parameter.setValue("Leads");
         }
      }

      query.setParameters(parameters);
      assertTrue(query.getPaginationSpec().isIncrementOffset());
      assertEquals(Arrays.asList("(none)", "2", "3"), requestedPages(query, 405, 200));
   }

   // Bug #83621, without incrementOffset the value read from the reply is written as is
   @Test
   public void withoutIncrementOffsetReadValueIsWritten() throws Exception {
      final RestJsonQuery query = new RestJsonQuery();
      final RestJsonDataSource datasource = new RestJsonDataSource();
      datasource.setURL("http://host");
      query.setDataSource(datasource);
      final PaginationSpec spec = query.getPaginationSpec();
      spec.setType(PaginationType.ITERATION);
      spec.setHasNextParam(new PaginationParameter("$.info.more_records", PaginationParamType.JSON_PATH));
      spec.setPageOffsetParamToRead(new PaginationParameter("$.info.next_page", PaginationParamType.JSON_PATH));
      spec.setPageOffsetParamToWrite(new PaginationParameter("page", PaginationParamType.QUERY));

      assertEquals(Arrays.asList("(none)", "2", "3"), requestedPages(query, 405, 200));
   }

   /**
    * Runs the strategy against a server like Zoho CRM: page defaults to 1, the reply holds the
    * current page in info.page (the next one in info.next_page) and info.more_records.
    *
    * @return the page parameter of every request, "(none)" if absent.
    */
   private static List<String> requestedPages(RestJsonQuery query, int total, int perPage)
      throws Exception
   {
      final List<String> pages = new ArrayList<>();
      final IHttpHandler httpHandler = new IHttpHandler() {
         @Override
         public HttpResponse executeRequest(RestRequest request) {
            final String value = request.queryParameters().get("page");
            final int page = value == null ? 1 : Integer.parseInt(value);
            pages.add(value == null ? "(none)" : value);
            final boolean more = page * perPage < total;
            return new TestHttpResponse("{\"data\":[{\"id\":" + page + "}],\"info\":{\"page\":" +
                                        page + ",\"next_page\":" + (page + 1) +
                                        ",\"more_records\":" + more + "}}");
         }

         @Override
         public void close() {
            // no-op
         }
      };

      final JsonTransformer transformer = new JsonTransformer();
      final RestDataIteratorStrategy<Object> strategy = new PagedIterationIteratorStrategy<>(
         query, transformer, httpHandler, new RestErrorHandler(), new HttpResponseParameterParser(transformer));
      int fetched = 0;

      while(strategy.hasNext()) {
         assertNotNull(strategy.next());
         assertTrue(++fetched <= 10, "paging does not terminate");
      }

      return pages;
   }

   // same pagination spec as SquareQuery.updatePagination()
   private static RestJsonQuery createCursorQuery() {
      final RestJsonQuery query = new RestJsonQuery();
      final RestJsonDataSource datasource = new RestJsonDataSource();
      datasource.setURL("http://host");
      query.setDataSource(datasource);
      final PaginationSpec spec = query.getPaginationSpec();
      spec.setType(PaginationType.ITERATION);
      spec.setHasNextParam(new PaginationParameter("$.cursor", PaginationParamType.JSON_PATH));
      spec.setPageOffsetParamToRead(new PaginationParameter("$.cursor", PaginationParamType.JSON_PATH));
      spec.setPageOffsetParamToWrite(new PaginationParameter("cursor", PaginationParamType.QUERY));
      return query;
   }

   private static int countRequests(RestJsonQuery query, List<RequestResponse> requestResponses)
      throws Exception
   {
      final TestHttpHandler delegate = new TestHttpHandler(requestResponses);
      final AtomicInteger requests = new AtomicInteger();
      final IHttpHandler httpHandler = new IHttpHandler() {
         @Override
         public HttpResponse executeRequest(RestRequest request) throws IOException, URISyntaxException {
            requests.incrementAndGet();
            return delegate.executeRequest(request);
         }

         @Override
         public void close() {
            // no-op
         }
      };

      final JsonTransformer transformer = new JsonTransformer();
      final RestDataIteratorStrategy<Object> strategy = new PagedIterationIteratorStrategy<>(
         query, transformer, httpHandler, new RestErrorHandler(), new HttpResponseParameterParser(transformer));

      while(strategy.hasNext()) {
         assertNotNull(strategy.next());
      }

      return requests.get();
   }
}
