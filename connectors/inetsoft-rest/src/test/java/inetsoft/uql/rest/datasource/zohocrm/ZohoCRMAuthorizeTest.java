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
package inetsoft.uql.rest.datasource.zohocrm;

import com.sun.net.httpserver.HttpServer;
import inetsoft.test.*;
import inetsoft.uql.tabular.*;
import inetsoft.uql.util.Config;
import inetsoft.util.CoreTool;
import inetsoft.util.UserMessage;
import inetsoft.util.credential.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Tests that the Zoho CRM Authorize button tells the user what happened instead of failing
 * silently (Bug #77596).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, ZohoCRMAuthorizeTest.TestConfig.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class ZohoCRMAuthorizeTest {
   @Configuration
   static class TestConfig {
      @Bean
      public CredentialService credentialService() {
         CredentialService credentialService = mock(CredentialService.class);
         when(credentialService.createCredential(eq(CredentialType.AUTHORIZATION_CODE), anyBoolean()))
            .thenAnswer(invocation -> new LocalAuthorizationCodeGrant());
         return credentialService;
      }

      @Bean
      public Config config() {
         return mock(Config.class);
      }
   }

   @BeforeEach
   void startServer() throws Exception {
      hits.set(0);
      lastRequest = null;
      responseBody = "{}";
      responseStatus = 200;
      server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
      server.createContext("/oauth/v2/token", exchange -> {
         hits.incrementAndGet();
         lastRequest = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
         byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
         exchange.getResponseHeaders().add("Content-Type", "application/json");
         exchange.sendResponseHeaders(responseStatus, body.length);

         try(OutputStream output = exchange.getResponseBody()) {
            output.write(body);
         }
      });
      server.start();
      CoreTool.clearUserMessage();
   }

   @AfterEach
   void stopServer() {
      server.stop(0);
      CoreTool.clearUserMessage();
   }

   @Test
   void staleCodeReportsInvalidCodeThroughButtonClick() {
      responseBody = "{\"error\":\"invalid_code\"}";
      TabularView view = createView(createDataSource());
      TabularButton button = findButton(view.getViews(), "authorize");
      assertNotNull(button);
      button.setClicked(true);

      ZohoCRMDataSource refreshed = new ZohoCRMDataSource();
      TabularUtil.refreshView(view, refreshed);

      assertEquals(1, hits.get());
      assertTrue(lastRequest.contains("grant_type=authorization_code"));
      assertEquals("fake-old-access", refreshed.getAccessToken());
      assertEquals("fake-code", refreshed.getAuthorizationCode());
      assertEquals(getString("zohocrm.token.invalidCode"), getMessage());
   }

   @Test
   void invalidClientIsReported() {
      responseBody = "{\"error\":\"invalid_client\"}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.authorize("session");

      assertEquals(1, hits.get());
      assertEquals(getString("zohocrm.token.invalidClient"), getMessage());
   }

   @Test
   void otherErrorIsReported() {
      responseBody = "{\"error\":\"access_denied\"}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.authorize("session");

      String message = getMessage();
      assertNotNull(message);
      assertTrue(message.contains("access_denied"), message);
   }

   @Test
   void missingErrorKeyIsReported() {
      responseBody = "{}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.authorize("session");

      assertEquals(1, hits.get());
      assertEquals(getString("zohocrm.token.unexpectedResponse"), getMessage());
   }

   @Test
   void emptyRequiredFieldIsReportedWithoutRequest() {
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setClientSecret("");
      dataSource.authorize("session");

      assertEquals(0, hits.get());
      String message = getMessage();
      assertNotNull(message);
      assertTrue(message.contains(getString("Client Secret")), message);
   }

   @Test
   void emptyCodeAsksForNewCode() {
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setAuthorizationCode(null);
      dataSource.authorize("session");

      assertEquals(0, hits.get());
      assertEquals(getString("zohocrm.authorize.missingCode"), getMessage());
   }

   @Test
   void undecryptableSecretIsReportedWithoutRequest() {
      ZohoCRMDataSource dataSource = createDataSource();
      // the value that a failed master password decryption leaves in place
      dataSource.setClientSecret("\\masterRmFrZUNpcGhlcnRleHQ=");
      dataSource.authorize("session");

      assertEquals(0, hits.get());
      assertEquals(getString("zohocrm.undecryptable"), getMessage());
   }

   @Test
   void undecryptableRefreshTokenIsReportedWithoutRequestAtQueryTime() {
      ZohoCRMDataSource dataSource = createDataSource();
      // the value that a failed master password decryption leaves in place
      dataSource.setRefreshToken("\\masterRmFrZVJlZnJlc2hUb2tlbg==");
      dataSource.setTokenExpiration(System.currentTimeMillis() - 60000L);
      dataSource.refreshTokens();

      assertEquals(0, hits.get());
      assertEquals("fake-old-access", dataSource.getAccessToken());
      assertEquals(getString("zohocrm.undecryptable"), getMessage());
   }

   @Test
   void successUpdatesTokensAndAsksToSave() {
      responseBody = "{\"access_token\":\"fake-new-access\",\"refresh_token\":\"fake-new-refresh\"," +
         "\"api_domain\":\"https://api.example\",\"expires_in\":3600}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.authorize("session");

      assertEquals(1, hits.get());
      assertEquals("fake-new-access", dataSource.getAccessToken());
      assertEquals("fake-new-refresh", dataSource.getRefreshToken());
      assertEquals("https://api.example", dataSource.getURL());
      assertTrue(dataSource.getTokenExpiration() > System.currentTimeMillis());
      assertNull(dataSource.getAuthorizationCode());
      assertEquals(getString("zohocrm.authorize.success"), getMessage());
   }

   // RFC 6749 section 6: a refresh request carries grant_type=refresh_token and the refresh token;
   // the client authenticates with client_id and client_secret.
   @Test
   void refreshSendsTheFieldsOfRfc6749Section6() {
      responseBody = "{\"access_token\":\"zr-new-access\",\"api_domain\":\"https://api.example\"," +
         "\"expires_in\":3600}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setTokenExpiration(System.currentTimeMillis() - 60000L);
      dataSource.refreshTokens();

      assertEquals(1, hits.get());
      Map<String, String> form = form();
      assertEquals("refresh_token", form.get("grant_type"));
      assertEquals("fake-client-id", form.get("client_id"));
      assertEquals("fake-client-secret", form.get("client_secret"));
      assertEquals("fake-old-refresh", form.get("refresh_token"));
      assertFalse(form.containsKey("code"));
      assertEquals("zr-new-access", dataSource.getAccessToken());
      assertTrue(dataSource.getTokenExpiration() > System.currentTimeMillis());
   }

   // RFC 6749 section 6: the server may omit the refresh token, the client keeps the old one
   @Test
   void refreshKeepsTheOldRefreshTokenWhenNoneIsReturned() {
      responseBody = "{\"access_token\":\"zr-new-access\",\"api_domain\":\"https://api.example\"," +
         "\"expires_in\":3600}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setTokenExpiration(System.currentTimeMillis() - 60000L);
      dataSource.refreshTokens();

      assertEquals("fake-old-refresh", dataSource.getRefreshToken());
   }

   // RFC 6749 section 5.2: an error response carries no tokens and must not replace the stored ones
   @Test
   void refreshErrorResponseKeepsStoredTokens() {
      responseBody = "{\"error\":\"invalid_client\"}";
      ZohoCRMDataSource dataSource = createDataSource();
      long expired = System.currentTimeMillis() - 60000L;
      dataSource.setTokenExpiration(expired);
      dataSource.refreshTokens();

      assertEquals(1, hits.get());
      assertEquals("fake-old-access", dataSource.getAccessToken());
      assertEquals("fake-old-refresh", dataSource.getRefreshToken());
      assertEquals(expired, dataSource.getTokenExpiration());
      assertEquals(getString("zohocrm.token.invalidClient"), getMessage());
   }

   @Test
   void refreshHttpErrorKeepsStoredTokensAndReportsStatus() {
      responseStatus = 500;
      responseBody = "{\"access_token\":\"must-not-be-used\",\"api_domain\":\"https://x\"," +
         "\"expires_in\":1}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setTokenExpiration(System.currentTimeMillis() - 60000L);
      dataSource.refreshTokens();

      assertEquals("fake-old-access", dataSource.getAccessToken());
      String message = getMessage();
      assertNotNull(message);
      assertTrue(message.contains("500"), message);
   }

   @Test
   void unexpiredTokenIsNotRefreshed() {
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setTokenExpiration(System.currentTimeMillis() + 3600000L);
      dataSource.refreshTokens();
      assertEquals(0, hits.get());
   }

   @Test
   void tokenWithoutRefreshTokenIsNotRefreshed() {
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setRefreshToken(null);
      dataSource.setTokenExpiration(System.currentTimeMillis() - 60000L);
      dataSource.refreshTokens();
      assertEquals(0, hits.get());
      assertEquals("fake-old-access", dataSource.getAccessToken());
   }

   // Zoho API documentation: the header is "Authorization: Zoho-oauthtoken <access token>"
   @Test
   void queryUsesZohoOauthtokenHeaderWithCurrentToken() {
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setTokenExpiration(System.currentTimeMillis() + 3600000L);
      HttpParameter[] params = dataSource.getQueryHttpParameters();

      assertEquals(1, params.length);
      assertEquals(HttpParameter.ParameterType.HEADER, params[0].getType());
      assertEquals("Authorization", params[0].getName());
      assertEquals("Zoho-oauthtoken fake-old-access", params[0].getValue());
      assertEquals(0, hits.get());
   }

   @Test
   void queryRefreshesAnExpiredTokenBeforeBuildingTheHeader() {
      responseBody = "{\"access_token\":\"zr-new-access\",\"api_domain\":\"https://api.example\"," +
         "\"expires_in\":3600}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setTokenExpiration(System.currentTimeMillis() - 60000L);
      HttpParameter[] params = dataSource.getQueryHttpParameters();

      assertEquals(1, hits.get());
      assertEquals("Zoho-oauthtoken zr-new-access", params[0].getValue());
   }

   // RFC 6749 section 5.1: expires_in is only RECOMMENDED, a response may omit it
   @Test
   void refreshResponseWithoutExpiresInDoesNotFail() {
      responseBody = "{\"access_token\":\"zr-new-access\",\"api_domain\":\"https://api.example\"}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setTokenExpiration(System.currentTimeMillis() - 60000L);
      assertDoesNotThrow(dataSource::refreshTokens);
      assertEquals("zr-new-access", dataSource.getAccessToken());
   }

   // credentials may contain characters that are special in a form body
   @Test
   void specialCharactersInCredentialsSurviveFormEncoding() {
      String secret = "s&e=c+r%et <x>é z";
      String code = "1000.a&b=c+d%e f";
      responseBody = "{\"error\":\"invalid_code\"}";
      ZohoCRMDataSource dataSource = createDataSource();
      dataSource.setClientSecret(secret);
      dataSource.setAuthorizationCode(code);
      dataSource.authorize("session");

      Map<String, String> form = form();
      assertEquals(secret, form.get("client_secret"));
      assertEquals(code, form.get("code"));
      assertEquals(4, form.size());

      hits.set(0);
      dataSource.setRefreshToken("r&t=1+2%3");
      dataSource.setTokenExpiration(System.currentTimeMillis() - 60000L);
      dataSource.refreshTokens();
      form = form();
      assertEquals(secret, form.get("client_secret"));
      assertEquals("r&t=1+2%3", form.get("refresh_token"));
      assertEquals(4, form.size());
   }

   // Bug #83439, the listed account domains must be real Zoho accounts hosts
   @Test
   void accountDomainsAreRealZohoHosts() {
      Map<String, String> domains = new LinkedHashMap<>();

      for(String[] entry : new ZohoCRMDataSource().getAccountDomains()) {
         domains.put(entry[0], entry[1]);
      }

      assertEquals("https://accounts.zoho.com", domains.get("United States"));
      assertEquals("https://accounts.zoho.com.au", domains.get("Australia"));
      assertEquals("https://accounts.zoho.eu", domains.get("Europe"));
      assertEquals("https://accounts.zoho.in", domains.get("India"));
      assertEquals("https://accounts.zoho.com.cn", domains.get("China"));
      assertEquals("https://accounts.zoho.jp", domains.get("Japan"));
      assertEquals("https://accounts.zohocloud.ca", domains.get("Canada"));
      assertEquals("https://accounts.zoho.sa", domains.get("Saudi Arabia"));
      assertEquals("https://accounts.zoho.uk", domains.get("United Kingdom"));
      assertEquals(9, domains.size());
   }

   // Bug #83439, a data source saved with the old, non-existent hosts keeps working
   @Test
   void legacyAccountDomainsAreMapped() {
      ZohoCRMDataSource dataSource = new ZohoCRMDataSource();
      dataSource.setAccountDomain("https://accounts.zoho.com.eu");
      assertEquals("https://accounts.zoho.eu", dataSource.getAccountDomain());
      dataSource.setAccountDomain("https://accounts.zoho.com.in");
      assertEquals("https://accounts.zoho.in", dataSource.getAccountDomain());
      // other values, including variable templates, are left alone
      dataSource.setAccountDomain("https://accounts.zoho.com.au");
      assertEquals("https://accounts.zoho.com.au", dataSource.getAccountDomain());
      dataSource.setAccountDomain("$(region)");
      assertEquals("$(region)", dataSource.getAccountDomain());
      dataSource.setAccountDomain(null);
      assertNull(dataSource.getAccountDomain());
   }

   // Bug #83439, a legacy value equals the same data source saved with the corrected host
   @Test
   void legacyAccountDomainEqualsMappedOne() {
      ZohoCRMDataSource legacy = new ZohoCRMDataSource();
      legacy.setAccountDomain("https://accounts.zoho.com.eu");
      ZohoCRMDataSource fixed = new ZohoCRMDataSource();
      fixed.setAccountDomain("https://accounts.zoho.eu");
      assertEquals(fixed, legacy);
   }

   private Map<String, String> form() {
      Map<String, String> map = new LinkedHashMap<>();

      for(String pair : lastRequest.split("&")) {
         int i = pair.indexOf('=');
         map.put(URLDecoder.decode(pair.substring(0, i), StandardCharsets.UTF_8),
                 URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8));
      }

      return map;
   }

   private ZohoCRMDataSource createDataSource() {
      ZohoCRMDataSource dataSource = new ZohoCRMDataSource();
      dataSource.setClientId("fake-client-id");
      dataSource.setClientSecret("fake-client-secret");
      dataSource.setAccountDomain("http://127.0.0.1:" + server.getAddress().getPort());
      dataSource.setAuthorizationCode("fake-code");
      dataSource.setAccessToken("fake-old-access");
      dataSource.setRefreshToken("fake-old-refresh");
      return dataSource;
   }

   private static TabularView createView(ZohoCRMDataSource dataSource) {
      TabularView view = new LayoutCreator().createLayout(dataSource);
      TabularUtil.refreshView(view, dataSource);
      return view;
   }

   private static TabularButton findButton(TabularView[] views, String method) {
      if(views == null) {
         return null;
      }

      for(TabularView view : views) {
         TabularButton button = view.getButton();

         if(button != null && method.equals(button.getMethod())) {
            return button;
         }

         TabularButton child = findButton(view.getViews(), method);

         if(child != null) {
            return child;
         }
      }

      return null;
   }

   private static String getMessage() {
      UserMessage message = CoreTool.getUserMessage();
      return message == null ? null : message.getMessage();
   }

   private static String getString(String key) {
      return ResourceBundle.getBundle("inetsoft.uql.rest.datasource.zohocrm.Bundle", Locale.ROOT)
         .getString(key);
   }

   private HttpServer server;
   private final AtomicInteger hits = new AtomicInteger();
   private volatile String lastRequest;
   private volatile String responseBody;
   private volatile int responseStatus = 200;
}
