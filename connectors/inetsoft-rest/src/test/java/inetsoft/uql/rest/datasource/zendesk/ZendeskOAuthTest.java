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
package inetsoft.uql.rest.datasource.zendesk;

import inetsoft.test.EndpointsSpringContext;
import inetsoft.test.SreeHome;
import inetsoft.uql.rest.auth.*;
import inetsoft.util.credential.CredentialType;
import org.apache.http.HttpResponse;
import org.apache.http.HttpVersion;
import org.apache.http.NameValuePair;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.client.utils.URLEncodedUtils;
import org.apache.http.entity.StringEntity;
import org.apache.http.message.BasicHttpResponse;
import org.apache.http.nio.client.HttpAsyncClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Zendesk: the OAuth client credentials option next to the API token, the domain checks that
 * guard the host the secrets are sent to, and the stored data sources that predate the option.
 */
@EndpointsSpringContext
@SreeHome
@Tag("core")
class ZendeskOAuthTest {
   /**
    * A data source as stored before the OAuth option, whose credential only has a user and a
    * password.
    */
   private static final class LegacyZendeskDataSource extends ZendeskDataSource {
      @Override
      protected CredentialType getCredentialType() {
         return CredentialType.PASSWORD;
      }
   }

   private static ZendeskDataSource oauthSource() {
      ZendeskDataSource ds = new ZendeskDataSource();
      ds.setName("zd-oauth-" + System.nanoTime());
      ds.setDomain("acme");
      ds.setAuthType(AuthType.OAUTH_CLIENT_CREDENTIALS);
      ds.setClientId("my-client");
      // unique, the token cache is shared by all the tests
      ds.setClientSecret("secret-" + System.nanoTime());
      return ds;
   }

   private static String toXML(ZendeskDataSource ds) {
      StringWriter buffer = new StringWriter();

      try(PrintWriter writer = new PrintWriter(buffer)) {
         ds.writeXML(writer);
      }

      return buffer.toString();
   }

   private static ZendeskDataSource parse(String xml) throws Exception {
      Element root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
         .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
         .getDocumentElement();
      ZendeskDataSource ds = new ZendeskDataSource();
      ds.parseXML(root);
      return ds;
   }

   /**
    * A client that answers every request with an access token and keeps the requests.
    */
   private static HttpAsyncClient tokenClient(List<HttpUriRequest> requests) {
      HttpAsyncClient client = mock(HttpAsyncClient.class);
      ArgumentCaptor<HttpUriRequest> captor = ArgumentCaptor.forClass(HttpUriRequest.class);
      when(client.execute(captor.capture(), any())).thenAnswer(invocation -> {
         requests.add(captor.getValue());
         HttpResponse response = new BasicHttpResponse(HttpVersion.HTTP_1_1, 200, "OK");
         response.setEntity(new StringEntity(
            "{\"access_token\":\"zd-token\",\"token_type\":\"bearer\",\"expires_in\":1800}",
            StandardCharsets.UTF_8));
         return CompletableFuture.completedFuture(response);
      });
      return client;
   }

   private static Map<String, String> form(HttpUriRequest request) throws IOException {
      String body = new String(((HttpPost) request).getEntity().getContent().readAllBytes(),
                               StandardCharsets.UTF_8);
      return URLEncodedUtils.parse(body, StandardCharsets.UTF_8).stream()
         .collect(Collectors.toMap(NameValuePair::getName, NameValuePair::getValue));
   }

   @Test
   void apiTokenIsTheDefault() {
      ZendeskDataSource ds = new ZendeskDataSource();
      assertEquals(AuthType.BASIC, ds.getAuthType());
      assertTrue(ds.useCredentialForBasicAuth());
      assertFalse(ds.useCredentialForOauthClient());
   }

   @Test
   void oauthShowsTheClientFieldsInsteadOfTheApiTokenFields() {
      ZendeskDataSource ds = oauthSource();
      assertTrue(ds.isOauthClientCredentials());
      assertTrue(ds.useCredentialForOauthClient());
      assertFalse(ds.useCredentialForBasicAuth());
   }

   @Test
   void oldStoredDataSourceLoadsAsApiToken() throws Exception {
      LegacyZendeskDataSource legacy = new LegacyZendeskDataSource();
      legacy.setName("zd-legacy");
      legacy.setDomain("acme");
      legacy.setUser("a@example.com");
      legacy.setPassword("api-token-value");
      String xml = toXML(legacy);
      assertTrue(xml.contains("<authType><![CDATA[BASIC]]></authType>"), xml);
      assertFalse(xml.contains("clientId"), xml);

      ZendeskDataSource ds = parse(xml);

      assertEquals(AuthType.BASIC, ds.getAuthType());
      assertEquals("acme", ds.getDomain());
      assertEquals("https://acme.zendesk.com", ds.getURL());
      assertEquals("a@example.com/token", ds.getUser());
      assertEquals("api-token-value", ds.getPassword());
      assertEquals(
         "Basic " + Base64.getEncoder().encodeToString(
            "a@example.com/token:api-token-value".getBytes(StandardCharsets.UTF_8)),
         basicHeader(ds));
   }

   private static String basicHeader(ZendeskDataSource ds) throws Exception {
      HttpGet request = new HttpGet(ds.getURL() + "/api/v2/tickets.json");
      RestAuthenticatorFactory.createFrom(ds, mock(HttpAsyncClient.class))
         .authenticateRequest(request, HttpClientContext.create());
      return request.getFirstHeader("Authorization").getValue();
   }

   @Test
   void apiTokenWithoutPasswordStillLoads() throws Exception {
      LegacyZendeskDataSource legacy = new LegacyZendeskDataSource();
      legacy.setName("zd-legacy-empty");
      legacy.setDomain("acme");
      legacy.setUser("a@example.com");

      ZendeskDataSource ds = parse(toXML(legacy));

      assertEquals(AuthType.BASIC, ds.getAuthType());
      assertEquals("a@example.com/token", ds.getUser());
   }

   @Test
   void oauthSettingsSurviveStorage() throws Exception {
      ZendeskDataSource ds = oauthSource();
      ds.setScope("tickets:read");

      ZendeskDataSource copy = parse(toXML(ds));

      assertEquals(AuthType.OAUTH_CLIENT_CREDENTIALS, copy.getAuthType());
      assertEquals("acme", copy.getDomain());
      assertEquals("my-client", copy.getClientId());
      assertEquals(ds.getClientSecret(), copy.getClientSecret());
      assertEquals("tickets:read", copy.getScope());
      assertEquals("https://acme.zendesk.com/oauth/tokens", copy.getTokenUri());
   }

   @Test
   void userNameIsLeftAloneForOauth() {
      ZendeskDataSource ds = oauthSource();
      ds.setUser("a@example.com");
      assertEquals("a@example.com", ds.getUser());
      ds.setAuthType(AuthType.BASIC);
      assertEquals("a@example.com/token", ds.getUser());
   }

   @Test
   void tokenUriIsDerivedFromTheDomain() {
      ZendeskDataSource ds = new ZendeskDataSource();
      ds.setAuthType(AuthType.OAUTH_CLIENT_CREDENTIALS);
      assertNull(ds.getTokenUri());
      ds.setDomain("acme");
      assertEquals("https://acme.zendesk.com/oauth/tokens", ds.getTokenUri());
      ds.setTokenUri("https://evil.example.com/token");
      assertEquals("https://acme.zendesk.com/oauth/tokens", ds.getTokenUri());
   }

   @Test
   void scopeDefaultsToRead() {
      ZendeskDataSource ds = oauthSource();
      assertEquals("read", ds.getScope());
      ds.setScope("tickets:read");
      assertEquals("tickets:read", ds.getScope());
      ds.setScope("");
      assertEquals("read", ds.getScope());
   }

   @Test
   void oauthSelectsTheClientCredentialsAuthenticator() {
      assertInstanceOf(ClientCredentialsAuthenticator.class,
                       RestAuthenticatorFactory.createFrom(
                          oauthSource(), mock(HttpAsyncClient.class)));
   }

   @Test
   void oauthRequestsTheTokenFromTheDomainAndSendsTheBearerToken() throws Exception {
      ZendeskDataSource ds = oauthSource();
      List<HttpUriRequest> requests = new ArrayList<>();
      RestAuthenticator authenticator =
         RestAuthenticatorFactory.createFrom(ds, tokenClient(requests));

      // each endpoint of the data source authenticates through the same authenticator
      for(String suffix : new String[] { "/api/v2/tickets.json", "/api/v2/users.json" }) {
         HttpGet request = new HttpGet(ds.getURL() + suffix);
         authenticator.authenticateRequest(request, HttpClientContext.create());
         assertEquals("Bearer zd-token", request.getFirstHeader("Authorization").getValue());
      }

      // one token request, and the token is cached for the next endpoint
      assertEquals(1, requests.size());
      HttpUriRequest tokenRequest = requests.get(0);
      assertEquals("POST", tokenRequest.getMethod());
      assertEquals("https://acme.zendesk.com/oauth/tokens", tokenRequest.getURI().toString());
      // the client is authenticated in the body, as in the Zendesk documentation
      assertNull(tokenRequest.getFirstHeader("Authorization"));
      Map<String, String> form = form(tokenRequest);
      assertEquals("client_credentials", form.get("grant_type"));
      assertEquals("my-client", form.get("client_id"));
      assertEquals(ds.getClientSecret(), form.get("client_secret"));
      assertEquals("read", form.get("scope"));
   }

   @Test
   void connectionTestRequestsAToken() throws Exception {
      ZendeskDataSource ds = oauthSource();
      List<HttpUriRequest> requests = new ArrayList<>();
      RestAuthenticator authenticator =
         RestAuthenticatorFactory.createFrom(ds, tokenClient(requests));

      ((ClientCredentialsAuthenticator) authenticator).verifyCredentials();

      assertEquals(1, requests.size());
      assertEquals("https://acme.zendesk.com/oauth/tokens",
                   requests.get(0).getURI().toString());
   }

   @Test
   void oauthNeedsADomainAndClientCredentials() {
      ZendeskDataSource ds = oauthSource();
      ds.setClientId("");
      assertThrows(IllegalArgumentException.class,
                   () -> RestAuthenticatorFactory.createFrom(ds, mock(HttpAsyncClient.class)));

      ZendeskDataSource noDomain = new ZendeskDataSource();
      noDomain.setName("zd-no-domain");
      noDomain.setAuthType(AuthType.OAUTH_CLIENT_CREDENTIALS);
      noDomain.setClientId("c");
      noDomain.setClientSecret("s");
      assertThrows(IllegalArgumentException.class,
                   () -> RestAuthenticatorFactory.createFrom(
                      noDomain, mock(HttpAsyncClient.class)));
   }

   @Test
   void validDomainsAreAccepted() {
      for(String domain : new String[] { "acme", "Acme", "acme-support", "a", "a1", "42" }) {
         ZendeskDataSource ds = new ZendeskDataSource();
         ds.setDomain(domain);
         assertEquals("https://" + domain + ".zendesk.com", ds.getURL());
         assertEquals("https://" + domain + ".zendesk.com/oauth/tokens", ds.getTokenUri());
      }
   }

   @Test
   void craftedDomainsAreRejected() {
      for(String domain : new String[] {
         "evil.com/x", "a@b", "evil.com", "a:443", "a?x", "a#x", "a b", "-a", "a-", "a/b",
         "a\\b", "x".repeat(64) })
      {
         ZendeskDataSource ds = new ZendeskDataSource();
         IllegalArgumentException e =
            assertThrows(IllegalArgumentException.class, () -> ds.setDomain(domain), domain);
         assertTrue(e.getMessage().contains("domain"), e.getMessage());
         assertNull(ds.getDomain());
      }
   }

   @Test
   void craftedDomainFromStorageFailsBeforeAnyUriIsDerived() throws Exception {
      ZendeskDataSource ds = oauthSource();
      String xml = toXML(ds).replace("<domain><![CDATA[acme]]></domain>",
                                     "<domain><![CDATA[evil.example.com/x?]]></domain>");
      assertTrue(xml.contains("evil.example.com"), xml);

      ZendeskDataSource loaded = parse(xml);

      assertThrows(IllegalArgumentException.class, loaded::getURL);
      assertThrows(IllegalArgumentException.class, loaded::getTokenUri);
      assertThrows(IllegalArgumentException.class,
                   () -> RestAuthenticatorFactory.createFrom(
                      loaded, mock(HttpAsyncClient.class)));
   }

   @Test
   void emptyDomainIsRejectedWhereTheUriIsDerived() {
      ZendeskDataSource ds = new ZendeskDataSource();
      ds.setAuthType(AuthType.OAUTH_CLIENT_CREDENTIALS);
      ds.setDomain("");

      assertThrows(IllegalArgumentException.class, ds::getURL);
      assertThrows(IllegalArgumentException.class, ds::getTokenUri);
   }

   @Test
   void domainThatIsNotStoredIsTreatedAsNotSet() throws Exception {
      ZendeskDataSource ds = oauthSource();
      String xml = toXML(ds).replace("<domain><![CDATA[acme]]></domain>",
                                     "<domain><![CDATA[]]></domain>");

      ZendeskDataSource loaded = parse(xml);

      assertNull(loaded.getTokenUri());
      assertThrows(IllegalArgumentException.class,
                   () -> RestAuthenticatorFactory.createFrom(
                      loaded, mock(HttpAsyncClient.class)));
   }
}
