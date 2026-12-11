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
package inetsoft.web.portal.service.datasource;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.xmla.XMLAHandler;
import inetsoft.util.Catalog;
import inetsoft.util.credential.CredentialService;
import inetsoft.web.admin.security.ConnectionStatus;
import inetsoft.web.portal.data.DataSourceXmlaDefinition;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.lang.reflect.Constructor;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #83023: XMLA Test Connection answered "Failed to connect ... check the connection
 * information" both for an unreachable server and for a reachable endpoint that answered with an
 * error (wrong catalog), dropping the server's cause. The endpoint is a raw socket because the JDK
 * HttpServer always writes a reason phrase and cannot send an arbitrary status line.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  XmlaDatasourceServiceTestConnectTest.CredentialConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class XmlaDatasourceServiceTestConnectTest {
   @Configuration
   static class CredentialConfig {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }
   }

   private static final String CATALOG = "NoSuchCatalog";

   // the body shape of eMondrian 10.0.103 for an unknown catalog (HTTP 200)
   private static final String FAULT =
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
      "<SOAP-ENV:Envelope xmlns:SOAP-ENV=\"http://schemas.xmlsoap.org/soap/envelope/\">" +
      "<SOAP-ENV:Body><SOAP-ENV:Fault><faultcode>SOAP-ENV:Server.00HSBE02</faultcode>" +
      "<faultstring>XMLA Discover unparse results error Mondrian Error:Internal error: " +
      "Unknown catalog '" + CATALOG + "'</faultstring><faultactor>Mondrian</faultactor>" +
      "<detail><Error ErrorCode=\"3238789130\" Description=\"The Mondrian XML: Mondrian " +
      "Error:Internal error: Unknown catalog '" + CATALOG + "'\"/></detail>" +
      "</SOAP-ENV:Fault></SOAP-ENV:Body></SOAP-ENV:Envelope>";

   private static final String EMPTY =
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?><soap:Envelope " +
      "xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body>" +
      "<DiscoverResponse xmlns=\"urn:schemas-microsoft-com:xml-analysis\"><return>" +
      "<root xmlns=\"urn:schemas-microsoft-com:xml-analysis:rowset\"></root></return>" +
      "</DiscoverResponse></soap:Body></soap:Envelope>";

   private static final String ONE_CATALOG =
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?><soap:Envelope " +
      "xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body>" +
      "<DiscoverResponse xmlns=\"urn:schemas-microsoft-com:xml-analysis\"><return>" +
      "<root xmlns=\"urn:schemas-microsoft-com:xml-analysis:rowset\">" +
      "<row><CATALOG_NAME>" + CATALOG + "</CATALOG_NAME></row></root></return>" +
      "</DiscoverResponse></soap:Body></soap:Envelope>";

   private ServerSocket socket;
   private volatile String statusLine;
   private volatile String responseBody;
   private XmlaDatasourceService service;

   @BeforeEach
   void start() throws Exception {
      socket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
      Thread thread = new Thread(() -> {
         while(!socket.isClosed()) {
            try(Socket s = socket.accept()) {
               BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()));
               int len = 0;
               String line;

               while((line = r.readLine()) != null && !line.isEmpty()) {
                  if(line.toLowerCase().startsWith("content-length:")) {
                     len = Integer.parseInt(line.substring(15).trim());
                  }
               }

               char[] buf = new char[len];
               int off = 0;

               while(off < len) {
                  int n = r.read(buf, off, len - off);

                  if(n < 0) {
                     break;
                  }

                  off += n;
               }

               byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
               String head = statusLine + "\r\nContent-Type: text/xml\r\nContent-Length: " +
                  body.length + "\r\nConnection: close\r\n\r\n";
               OutputStream out = s.getOutputStream();
               out.write(head.getBytes(StandardCharsets.UTF_8));
               out.write(body);
               out.flush();
            }
            catch(IOException ignore) {
            }
         }
      });
      thread.setDaemon(true);
      thread.start();

      XRepository repository = mock(XRepository.class);
      doAnswer(inv -> {
         new XMLAHandler().testDataSource(inv.getArgument(1, XDataSource.class),
                                          new VariableTable());
         return null;
      }).when(repository).testDataSource(any(), any(XDataSource.class), any());
      service = new XmlaDatasourceService(repository, null, null, null, null, null, null);
   }

   @AfterEach
   void stop() throws Exception {
      socket.close();
   }

   @Test
   void unknownCatalogFaultKeepsServerCause() {
      statusLine = "HTTP/1.1 200 OK";
      responseBody = FAULT;
      ConnectionStatus status = service.testConnect(model(socket.getLocalPort()));
      assertFalse(status.isConnected());
      assertTrue(status.getStatus().contains("Unknown catalog '" + CATALOG + "'"),
                 status.getStatus());
      assertNotEquals(connectFailed(), status.getStatus());
   }

   @Test
   void emptyCatalogListNamesTheCatalog() {
      statusLine = "HTTP/1.1 200 OK";
      responseBody = EMPTY;
      ConnectionStatus status = service.testConnect(model(socket.getLocalPort()));
      assertFalse(status.isConnected());
      assertTrue(status.getStatus().contains(CATALOG), status.getStatus());
      assertNotEquals(connectFailed(), status.getStatus());
   }

   @Test
   void httpErrorKeepsStatusCode() {
      statusLine = "HTTP/1.1 500 Internal Server Error";
      responseBody = FAULT;
      ConnectionStatus status = service.testConnect(model(socket.getLocalPort()));
      assertFalse(status.isConnected());
      assertTrue(status.getStatus().contains("500"), status.getStatus());
      assertNotEquals(connectFailed(), status.getStatus());
   }

   @Test
   void unreachableServerKeepsConnectFailedText() throws Exception {
      int port = socket.getLocalPort();
      socket.close();
      ConnectionStatus status = service.testConnect(model(port));
      assertFalse(status.isConnected());
      assertEquals(connectFailed(), status.getStatus());
   }

   @Test
   void successfulConnection() {
      statusLine = "HTTP/1.1 200 OK";
      responseBody = ONE_CATALOG;
      ConnectionStatus status = service.testConnect(model(socket.getLocalPort()));
      assertTrue(status.isConnected(), status.getStatus());
      assertEquals("Connection is OK.", status.getStatus());
   }

   private static String connectFailed() {
      return Catalog.getCatalog().getString("common.datasource.connectFailed", "xmlaTest");
   }

   private static DataSourceXmlaDefinition model(int port) {
      DataSourceXmlaDefinition model = new DataSourceXmlaDefinition();
      model.setName("xmlaTest");
      model.setParentPath("/");
      model.setUrl("http://127.0.0.1:" + port + "/");
      model.setCatalogName(CATALOG);
      model.setDatasourceInfo(CATALOG);
      return model;
   }
}
