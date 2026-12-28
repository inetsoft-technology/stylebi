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
package inetsoft.uql.onedrive;

import com.microsoft.graph.authentication.IAuthenticationProvider;
import com.microsoft.graph.requests.GraphServiceClient;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.tabular.oauth.AuthorizationClient;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.Tool;
import inetsoft.util.UserMessage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.web.client.HttpClientErrorException;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83224: Load File swallowed every failure, so a refused token, a missing file and an empty
 * file all left the query without columns and the editor said only that the column definitions
 * cannot be empty. The query runs the real Graph client and authenticator against a local HTTP
 * server that answers like OneDrive does; each failure must leave a message that names its cause.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  OneDriveRuntimeTests.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OneDriveLoadFileErrorTest {
   private static final String VALID = "valid-token";

   @AfterAll
   static void resetContext() {
      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @BeforeEach
   void startServer() throws IOException {
      Tool.getUserMessage(); // clear a message left by an earlier test on this thread
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext("/v1.0/me/drive/root:/ok.csv:/content", ex -> {
         if(authorized(ex)) {
            send(ex, 200, "a,b\n1,2\n");
         }
      });
      server.createContext("/v1.0/me/drive/root:/missing.csv:/content", ex -> {
         if(authorized(ex)) {
            send(ex, 404, "{\"error\":{\"code\":\"itemNotFound\",\"message\":\"not found\"}}");
         }
      });
      // OneDrive answers 200 with no body for a file of 0 bytes, the client returns no stream
      server.createContext("/v1.0/me/drive/root:/empty.csv:/content", ex -> {
         if(authorized(ex)) {
            ex.sendResponseHeaders(200, -1);
            ex.close();
         }
      });
      // the same empty file sent with a chunked body, the client returns an empty stream
      server.createContext("/v1.0/me/drive/root:/chunked.csv:/content", ex -> {
         if(authorized(ex)) {
            ex.sendResponseHeaders(200, 0);
            ex.close();
         }
      });
      server.createContext("/v1.0/me/drive/root:/denied.csv:/content", ex -> {
         if(authorized(ex)) {
            send(ex, 403,
                 "{\"error\":{\"code\":\"accessDenied\",\"message\":\"Access\\ndenied\"}}");
         }
      });
      server.start();
   }

   @AfterEach
   void stopServer() {
      server.stop(0);
   }

   @Test
   void loadsAFile() {
      OneDriveQuery query = load("ok.csv", VALID, false);

      assertNotNull(query.getTempFile());
      assertEquals(2, query.getColumns().length);
      assertNull(Tool.getUserMessage());
   }

   @Test
   void missingFileNamesThePath() {
      OneDriveQuery query = load("missing.csv", VALID, false);

      assertNull(query.getTempFile());
      assertMessage("The file \"missing.csv\" was not found in OneDrive. Check the path.");
   }

   @Test
   void emptyFileIsReportedAsEmpty() {
      OneDriveQuery query = load("empty.csv", VALID, false);

      assertNull(query.getTempFile());
      assertMessage("The file \"empty.csv\" in OneDrive is empty, so there are no columns to load.");
   }

   @Test
   void emptyChunkedBodyIsReportedAsEmpty() {
      OneDriveQuery query = load("chunked.csv", VALID, false);

      assertNull(query.getTempFile());
      assertMessage("The file \"chunked.csv\" in OneDrive is empty, so there are no columns to load.");
   }

   @Test
   void otherGraphErrorShowsOnlyTheServiceMessage() {
      OneDriveQuery query = load("denied.csv", VALID, false);

      assertNull(query.getTempFile());
      assertMessage("Failed to load the file \"denied.csv\" from OneDrive: Access denied");
   }

   @Test
   void outputColumnsOfAFailedLoadKeepTheReason() {
      OneDriveQuery query = load("missing.csv", VALID, false);
      Tool.getUserMessage();

      // getColumns() loads the file again, which adds the reason again
      IOException error;

      try(MockedStatic<OneDriveRuntime> runtime = mockStatic(OneDriveRuntime.class)) {
         error = assertThrows(IOException.class,
                              () -> query.loadOutputColumns(new VariableTable()));
      }

      assertEquals("No columns could be read from the file.", error.getMessage());
      assertNotNull(Tool.getUserMessage());
   }

   /**
    * Bug #85675: running a query whose file can't be read returned a table with only its header
    * row, the reason was only in the server log.
    */
   @Test
   void runQueryOfAMissingFileFailsWithTheReason() {
      OneDriveQuery query = load("missing.csv", VALID, false);
      assertEquals("The file \"missing.csv\" was not found in OneDrive. Check the path.",
                   query.getLoadFailure());

      try(MockedStatic<OneDriveRuntime> runtime =
             mockStatic(OneDriveRuntime.class, CALLS_REAL_METHODS))
      {
         runtime.when(() -> OneDriveRuntime.getFile(any()))
            .thenThrow(new IllegalStateException("not found"));

         RuntimeException error = assertThrows(
            RuntimeException.class, () -> new OneDriveRuntime().runQuery(query, new VariableTable()));

         assertEquals("Failed to load the file \"missing.csv\" from OneDrive: not found",
                      error.getMessage());
      }
   }

   @Test
   void successfulLoadClearsTheFailure() {
      OneDriveQuery query = load("ok.csv", VALID, false);

      assertNull(query.getLoadFailure());
   }

   @Test
   void refusedRefreshTokenAsksToReauthorize() {
      try(MockedStatic<AuthorizationClient> client = mockStatic(AuthorizationClient.class)) {
         // what the RestTemplate throws when data.inetsoft.com/refresh refuses the token
         client.when(() -> AuthorizationClient.refresh(
            any(), any(), any(), any(), any(), any(), anyBoolean(), any()))
            .thenThrow(HttpClientErrorException.create(
               HttpStatus.UNAUTHORIZED, "Unauthorized", null, null, null));
         OneDriveQuery query = load("ok.csv", "stale-token", true);

         assertNull(query.getTempFile());
         assertMessage("The OneDrive access token has expired and could not be refreshed. " +
                       "Re-authorize the OneDrive data source and try again.");
      }
   }

   @Test
   void tokenRejectedByOneDriveAsksToReauthorize() {
      OneDriveQuery query = load("ok.csv", "revoked-token", false);

      assertNull(query.getTempFile());
      assertMessage("OneDrive rejected the access token. " +
                    "Re-authorize the OneDrive data source and try again.");
   }

   private void assertMessage(String expected) {
      UserMessage message = Tool.getUserMessage();
      assertNotNull(message);
      assertEquals(expected, message.getMessage());
      assertFalse(message.getMessage().contains("NullPointer"));
   }

   private OneDriveQuery load(String path, String accessToken, boolean expired) {
      OneDriveDataSource ds = new OneDriveDataSource();
      ds.setName("OneDrive Test");
      OneDriveTokenSaveTest.TestCloudCredential credential =
         new OneDriveTokenSaveTest.TestCloudCredential();
      credential.setId("od-load-file");
      credential.setClientId("client");
      credential.setClientSecret("secret");
      ds.setCredential(credential);
      ds.setAccessToken(accessToken);
      ds.setRefreshToken("R");
      ds.setTokenExpiration(expired ? 1000L : System.currentTimeMillis() + 3_600_000L);

      OneDriveQuery query = new OneDriveQuery();
      query.setDataSource(ds);
      query.setPath(path);
      query.setDelimiter(",");
      int port = server.getAddress().getPort();

      // the real OneDriveRuntime.getFile, with the Graph endpoint replaced by the local server
      try(MockedStatic<OneDriveRuntime> runtime =
             mockStatic(OneDriveRuntime.class, CALLS_REAL_METHODS))
      {
         runtime.when(() -> OneDriveRuntime.getFile(any())).thenAnswer(inv -> {
            OneDriveQuery q = inv.getArgument(0);
            OneDriveAuthenticator auth = new OneDriveAuthenticator(
               (OneDriveDataSource) q.getDataSource());
            // the Graph client only sends a token to its own https hosts, so ask the
            // authenticator for one the way it is asked for a graph.microsoft.com request
            IAuthenticationProvider provider = url -> auth.getAuthorizationTokenAsync(
               graphUrl());
            GraphServiceClient<?> graph =
               GraphServiceClient.builder().authenticationProvider(provider).buildClient();
            graph.setServiceRoot("http://127.0.0.1:" + port + "/v1.0");
            return graph.me().drive().root().itemWithPath(q.getPath()).content()
               .buildRequest().get();
         });

         try {
            query.loadFile("session");
         }
         catch(Exception e) {
            fail(e);
         }
      }

      return query;
   }

   private static URL graphUrl() {
      try {
         return new URL("https://graph.microsoft.com/v1.0/me");
      }
      catch(IOException e) {
         throw new IllegalStateException(e);
      }
   }

   private static boolean authorized(HttpExchange ex) throws IOException {
      if(("Bearer " + VALID).equals(ex.getRequestHeaders().getFirst("Authorization"))) {
         return true;
      }

      send(ex, 401, "{\"error\":{\"code\":\"InvalidAuthenticationToken\",\"message\":\"x\"}}");
      return false;
   }

   private static void send(HttpExchange ex, int status, String body) throws IOException {
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      ex.getResponseHeaders().add("Content-Type", "application/json");
      ex.sendResponseHeaders(status, bytes.length);
      ex.getResponseBody().write(bytes);
      ex.close();
   }

   private HttpServer server;
}
