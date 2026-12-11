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
package inetsoft.uql.elasticrest;

import inetsoft.sree.PropertiesEngine;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.credential.*;
import inetsoft.util.swap.XSwapper;
import org.junit.jupiter.api.*;
import org.springframework.context.ApplicationContext;

import javax.net.ssl.SSLPeerUnverifiedException;
import java.io.IOException;
import java.net.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * An Elasticsearch that cannot be reached must be reported with the data source's name and the
 * cause, not with the bare JDK exception text ("Connection refused", or just the host name for an
 * unknown host) that {@code HttpURLConnection} throws. The URL, host and port stay out of the
 * message (Bug #34464 keeps connection details from end users).
 */
class ElasticRestRuntimeUnreachableTest {
   private static final String DOWN = "Elasticsearch Down";
   private static final String BAD_HOST = "Elasticsearch BadHost";
   private static final String UNKNOWN_HOST = "no-such-es-host.invalid";

   @BeforeEach
   void setUp() {
      CredentialService credentialService = mock(CredentialService.class);
      when(credentialService.createCredential(CredentialType.PASSWORD))
         .thenReturn(mock(LocalPasswordCredential.class));
      when(credentialService.createCredential(CredentialType.PASSWORD, false))
         .thenReturn(mock(LocalPasswordCredential.class));
      ApplicationContext context = mock(ApplicationContext.class);
      when(context.getBean(CredentialService.class)).thenReturn(credentialService);
      PropertiesEngine propertiesEngine = mock(PropertiesEngine.class);
      when(propertiesEngine.getProperty(anyString(), anyString(), anyBoolean()))
         .thenAnswer(invocation -> invocation.getArgument(1));
      when(context.getBean(PropertiesEngine.class)).thenReturn(propertiesEngine);
      when(context.getBean(XSwapper.class)).thenReturn(mock(XSwapper.class));
      ConfigurationContext.getContext().setApplicationContext(context);
   }

   @AfterEach
   void tearDown() {
      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @Test
   void metadataReadOnClosedPortNamesDataSourceAndRefusal() throws Exception {
      int port = closedPort();
      Exception ex = assertThrows(Exception.class,
         () -> ElasticRestRuntime.getMetadata(source(DOWN, "http://127.0.0.1:" + port), "/_cat/indices"));

      assertNamedWithCause(ex, DOWN, "refused");
      assertNoConnectionDetails(ex, "127.0.0.1", String.valueOf(port));
   }

   @Test
   void metadataReadOnUnknownHostNamesDataSourceAndUnknownHost() {
      Exception ex = assertThrows(Exception.class,
         () -> ElasticRestRuntime.getMetadata(
            source(BAD_HOST, "http://" + UNKNOWN_HOST + ":9200"), "/_cat/indices"));

      assertNamedWithCause(ex, BAD_HOST, "unknown host");
      assertNoConnectionDetails(ex, UNKNOWN_HOST);
   }

   @Test
   void catalogListingSurfacesTheSameMessage() throws Exception {
      int port = closedPort();
      Exception ex = assertThrows(Exception.class,
         () -> ElasticCatalog.listDatasets(source(DOWN, "http://127.0.0.1:" + port)));

      assertNamedWithCause(ex, DOWN, "refused");
   }

   @Test
   void datasetDescriptionSurfacesTheSameMessage() {
      Exception ex = assertThrows(Exception.class,
         () -> ElasticCatalog.describeDataset(
            source(BAD_HOST, "http://" + UNKNOWN_HOST + ":9200"), "type_matrix"));

      assertNamedWithCause(ex, BAD_HOST, "unknown host");
   }

   @Test
   void testDataSourceOnClosedPortNamesDataSourceAndRefusal() throws Exception {
      int port = closedPort();
      Exception ex = assertThrows(Exception.class,
         () -> new ElasticRestRuntime().testDataSource(
            source(DOWN, "http://127.0.0.1:" + port), null));

      assertNamedWithCause(ex, DOWN, "refused");
      assertNoConnectionDetails(ex, "127.0.0.1", String.valueOf(port));
   }

   @Test
   void transportFailuresAreClassified() {
      ElasticRestDataSource ds = source(DOWN, "http://127.0.0.1:9200");

      assertTrue(ElasticRestRuntime.describeTransportFailure(ds, new ConnectException("Connection refused"))
                    .contains("refused"));
      assertTrue(ElasticRestRuntime.describeTransportFailure(ds, new UnknownHostException("h"))
                    .contains("unknown host"));
      assertTrue(ElasticRestRuntime.describeTransportFailure(ds, new SocketTimeoutException("t"))
                    .contains("timed out"));

      String other = ElasticRestRuntime.describeTransportFailure(ds, new IOException("boom"));
      assertTrue(other.contains(DOWN), other);
      assertTrue(other.contains("IOException"), other);
      assertFalse(other.contains("boom"), other);
   }

   @Test
   void connectFailuresAreClassifiedByMessage() {
      ElasticRestDataSource ds = source(DOWN, "http://127.0.0.1:9200");

      assertTrue(ElasticRestRuntime.describeTransportFailure(
         ds, new ConnectException("Connection refused: connect")).contains("refused"));
      assertTrue(ElasticRestRuntime.describeTransportFailure(
         ds, new ConnectException("Connection timed out")).contains("timed out"));
      assertTrue(ElasticRestRuntime.describeTransportFailure(
         ds, new ConnectException("Network is unreachable")).contains("unreachable"));
      assertTrue(ElasticRestRuntime.describeTransportFailure(
         ds, new NoRouteToHostException("No route to host")).contains("unreachable"));

      String generic = ElasticRestRuntime.describeTransportFailure(
         ds, new ConnectException("something else"));
      assertTrue(generic.contains("could not be established"), generic);
      assertFalse(generic.contains("refused"), generic);
   }

   @Test
   void fallbackTextKeepsHostDetailsOut() {
      ElasticRestDataSource ds = source(DOWN, "http://127.0.0.1:9200");
      String message = ElasticRestRuntime.describeTransportFailure(
         ds, new SSLPeerUnverifiedException(
            "Certificate for <es.internal.example> doesn't match; No subject alternative names " +
            "matching IP address 10.1.2.3 found"));

      assertTrue(message.contains(DOWN), message);
      assertTrue(message.contains("TLS/SSL"), message);
      assertTrue(message.contains("SSLPeerUnverifiedException"), message);
      assertFalse(message.contains("es.internal.example"), message);
      assertFalse(message.contains("10.1.2.3"), message);
   }

   private static void assertNamedWithCause(Exception ex, String dataSource, String cause) {
      String message = ex.getMessage();
      assertNotNull(message);
      assertTrue(message.contains(dataSource), message);
      assertTrue(message.toLowerCase().contains(cause), message);
      assertFalse(message.contains("\n"), message);
      assertInstanceOf(IOException.class, ex.getCause());
   }

   private static void assertNoConnectionDetails(Exception ex, String... details) {
      for(String detail : details) {
         assertFalse(ex.getMessage().contains(detail), ex.getMessage());
      }
   }

   private static ElasticRestDataSource source(String name, String url) {
      ElasticRestDataSource ds = new ElasticRestDataSource();
      ds.setName(name);
      ds.setURL(url);
      return ds;
   }

   private static int closedPort() throws IOException {
      try(ServerSocket socket = new ServerSocket(0)) {
         return socket.getLocalPort();
      }
   }
}
