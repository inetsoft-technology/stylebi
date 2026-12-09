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
package inetsoft.uql.gdata;

import com.google.api.client.http.GenericUrl;
import com.google.api.client.http.HttpRequest;
import com.google.api.client.http.HttpRequestFactory;
import com.google.api.client.http.HttpResponse;
import com.google.api.client.http.HttpResponseException;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.util.BackOff;
import com.google.api.client.util.Sleeper;
import com.google.api.services.sheets.v4.Sheets;
import com.sun.net.httpserver.HttpServer;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.uql.tabular.GoogleFile;
import inetsoft.uql.tabular.GooglePicker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83465: a Google Sheets HTTP 429 (RATE_LIMIT_EXCEEDED) must be retried with back-off, and a
 * query that still fails must fail rather than produce an empty (cacheable) table.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class GDataRetryTest {
   // errors[] carries the reason
   static final String BODY_ERRORS =
      "{\"error\":{\"code\":429,\"message\":\"Quota exceeded\",\"status\":\"RESOURCE_EXHAUSTED\","
      + "\"errors\":[{\"message\":\"Quota exceeded\",\"domain\":\"usageLimits\","
      + "\"reason\":\"rateLimitExceeded\"}]}}";
   // google.rpc style: no errors[], the reason is only in details[]
   static final String BODY_DETAILS =
      "{\"error\":{\"code\":429,\"message\":\"Quota exceeded\",\"status\":\"RESOURCE_EXHAUSTED\","
      + "\"details\":[{\"@type\":\"type.googleapis.com/google.rpc.ErrorInfo\","
      + "\"reason\":\"RATE_LIMIT_EXCEEDED\",\"domain\":\"googleapis.com\"}]}}";
   static final String BODY_FORBIDDEN =
      "{\"error\":{\"code\":403,\"message\":\"The caller does not have permission\","
      + "\"status\":\"PERMISSION_DENIED\",\"errors\":[{\"reason\":\"forbidden\"}]}}";

   @BeforeEach
   void setUp() throws Exception {
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext("/", exchange -> {
         int n = requests.incrementAndGet();
         Reply reply = replies.get(Math.min(n, replies.size()) - 1);
         byte[] bytes = reply.body.getBytes(StandardCharsets.UTF_8);

         if(reply.retryAfter != null) {
            exchange.getResponseHeaders().add("Retry-After", reply.retryAfter);
         }

         exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
         exchange.sendResponseHeaders(reply.status, bytes.length);
         exchange.getResponseBody().write(bytes);
         exchange.close();
      });
      server.start();
      baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
   }

   @AfterEach
   void tearDown() {
      server.stop(0);
   }

   @ParameterizedTest
   @ValueSource(strings = { BODY_ERRORS, BODY_DETAILS })
   void retries429ThenSucceeds(String body) throws Exception {
      replies.add(new Reply(429, body, null));
      replies.add(new Reply(200, "{}", null));

      HttpResponse response = execute();

      assertEquals(200, response.getStatusCode());
      assertEquals(2, requests.get());
      assertEquals(1, sleeps.size());
   }

   @Test
   void retries429WithoutJsonBody() throws Exception {
      replies.add(new Reply(429, "Too Many Requests", null));
      replies.add(new Reply(200, "{}", null));

      assertEquals(200, execute().getStatusCode());
      assertEquals(2, requests.get());
   }

   @Test
   void gives429UpAfterTheBackOffIsExhausted() {
      replies.add(new Reply(429, BODY_DETAILS, null));

      HttpResponseException ex = assertThrows(HttpResponseException.class, this::execute);

      assertEquals(429, ex.getStatusCode());
      // one initial attempt plus MAX_RETRIES retries
      assertEquals(MAX_RETRIES + 1, requests.get());
      assertEquals(MAX_RETRIES, sleeps.size());
   }

   @Test
   void retries503() throws Exception {
      replies.add(new Reply(503, "{}", null));
      replies.add(new Reply(200, "{}", null));

      assertEquals(200, execute().getStatusCode());
      assertEquals(2, requests.get());
   }

   @Test
   void doesNotRetryAnOrdinary403() {
      replies.add(new Reply(403, BODY_FORBIDDEN, null));

      HttpResponseException ex = assertThrows(HttpResponseException.class, this::execute);

      assertEquals(403, ex.getStatusCode());
      assertEquals(1, requests.get());
      assertTrue(sleeps.isEmpty());
   }

   @Test
   void retries403RateLimitByReason() throws Exception {
      replies.add(new Reply(403, BODY_ERRORS, null));
      replies.add(new Reply(403, BODY_DETAILS, null));
      replies.add(new Reply(200, "{}", null));

      assertEquals(200, execute().getStatusCode());
      assertEquals(3, requests.get());
   }

   @Test
   void malformedBodyDoesNotThrowOrRetry() {
      replies.add(new Reply(400, "{\"error\":", null));

      HttpResponseException ex = assertThrows(HttpResponseException.class, this::execute);

      assertEquals(400, ex.getStatusCode());
      assertEquals(1, requests.get());
   }

   @Test
   void errorWithNeitherErrorsNorDetailsIsNotRetried() {
      replies.add(new Reply(400, "{\"error\":{\"code\":400,\"message\":\"bad\"}}", null));

      assertThrows(HttpResponseException.class, this::execute);
      assertEquals(1, requests.get());
   }

   @Test
   void honorsRetryAfter() throws Exception {
      replies.add(new Reply(429, BODY_ERRORS, "7"));
      replies.add(new Reply(200, "{}", null));

      execute();

      assertEquals(1, sleeps.size());
      assertEquals(7000L, sleeps.get(0));
   }

   @Test
   void defaultBackOffOutlastsTheQuotaWindow() {
      BackOff backOff = GDataRequestInitializer.createBackOff();
      assertTrue(backOff instanceof com.google.api.client.util.ExponentialBackOff);
      assertTrue(((com.google.api.client.util.ExponentialBackOff) backOff)
                    .getMaxElapsedTimeMillis() >= 65000);
   }

   @Test
   void runQueryFailsInsteadOfReturningAnEmptyTable() {
      replies.add(new Reply(429, BODY_DETAILS, null));
      GDataRuntime runtime = new GDataRuntime() {
         @Override
         Sheets createSheets(GDataDataSource ds) {
            return new Sheets.Builder(new NetHttpTransport(), GDataRuntime.JSON_FACTORY,
                                      initializer(ds))
               .setRootUrl(baseUrl)
               .setApplicationName("test")
               .build();
         }
      };

      GDataDataSource ds = dataSource();
      GDataQuery query = mock(GDataQuery.class);
      GooglePicker picker = mock(GooglePicker.class);
      GoogleFile file = mock(GoogleFile.class);
      when(query.getDataSource()).thenReturn(ds);
      when(query.getSpreadsheet()).thenReturn(picker);
      when(picker.getSelectedFile()).thenReturn(file);
      when(file.getId()).thenReturn("sheet-id");
      when(query.getWorksheetId()).thenReturn("0");

      RuntimeException ex = assertThrows(
         RuntimeException.class, () -> {
            XTableNode result = runtime.runQuery(query, new VariableTable());
            fail("runQuery returned a table instead of failing: " + result);
         });

      assertTrue(ex.getMessage().contains("Failed to execute Google query"), ex.getMessage());
      assertNotNull(ex.getCause());
      assertEquals(MAX_RETRIES + 1, requests.get());

      // a second run goes back to Google: nothing was left behind as a result
      int before = requests.get();
      assertThrows(RuntimeException.class, () -> runtime.runQuery(query, new VariableTable()));
      assertTrue(requests.get() > before);
   }

   private GDataDataSource dataSource() {
      GDataDataSource ds = mock(GDataDataSource.class);
      when(ds.getTokenExpiration()).thenReturn(Instant.now().plusSeconds(3600).toEpochMilli());
      when(ds.getAccessToken()).thenReturn("token");
      when(ds.getName()).thenReturn("gsheet");
      return ds;
   }

   private GDataRequestInitializer initializer(GDataDataSource ds) {
      return new GDataRequestInitializer(
         ds, false, this::backOff, millis -> sleeps.add(millis));
   }

   private BackOff backOff() {
      return new BackOff() {
         int retries = 0;

         @Override
         public void reset() {
            retries = 0;
         }

         @Override
         public long nextBackOffMillis() {
            return retries++ < MAX_RETRIES ? 1000L : STOP;
         }
      };
   }

   private HttpResponse execute() throws IOException {
      HttpRequestFactory factory =
         new NetHttpTransport().createRequestFactory(initializer(dataSource()));
      HttpRequest request = factory.buildGetRequest(new GenericUrl(baseUrl + "x"));
      return request.execute();
   }

   private record Reply(int status, String body, String retryAfter) {
   }

   private static final int MAX_RETRIES = 3;
   private final AtomicInteger requests = new AtomicInteger();
   private final List<Reply> replies = new ArrayList<>();
   private final List<Long> sleeps = new ArrayList<>();
   private HttpServer server;
   private String baseUrl;
}
