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

import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.*;
import inetsoft.uql.XDomain;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.DependencyHandler;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.Config;
import inetsoft.uql.xmla.XMLADataSource;
import inetsoft.uql.xmla.XMLAHandler;
import inetsoft.util.credential.CredentialService;
import inetsoft.web.portal.service.datasource.XmlaDatasourceService.CubeRefreshResult;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.lang.reflect.Constructor;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82481: refreshing the cube metadata of an XMLA source whose endpoint answers with a SOAP
 * fault inside an HTTP 200 (what Mondrian does for an unknown catalog) was reported as
 * CONNECTION_FAILED. The real {@code loadCubes} runs against a local raw-socket server so that
 * the real discovery parse sees the response body.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  XmlaDatasourceServiceAnsweredErrorTest.CredentialConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class XmlaDatasourceServiceAnsweredErrorTest {
   @Configuration
   static class CredentialConfig {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);

         return ctor.newInstance();
      }
   }

   /** The reply eMondrian 10.0.103 gives to a discover request for an unknown catalog. */
   private static final String MONDRIAN_FAULT =
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
      "<SOAP-ENV:Envelope xmlns:SOAP-ENV=\"http://schemas.xmlsoap.org/soap/envelope/\">" +
      "<SOAP-ENV:Body><SOAP-ENV:Fault><faultcode>SOAP-ENV:Server.00HSBE02</faultcode>" +
      "<faultstring>XMLA Discover unparse results error Mondrian Error:Internal error: " +
      "Unknown catalog 'NoSuchCatalog'</faultstring><faultactor>Mondrian</faultactor>" +
      "<detail><Error ErrorCode=\"3238789130\" Description=\"The Mondrian XML: Mondrian " +
      "Error:Internal error: Unknown catalog 'NoSuchCatalog'\"/></detail>" +
      "</SOAP-ENV:Fault></SOAP-ENV:Body></SOAP-ENV:Envelope>";

   private static final String HTML =
      "<!doctype html><html><head><title>eMondrian</title></head><body>hello</body></html>";

   private static final String TRUNCATED =
      "<?xml version=\"1.0\" encoding=\"UTF-8\"?><SOAP-ENV:Envelope xmlns:SOAP-ENV=" +
      "\"http://schemas.xmlsoap.org/soap/envelope/\"><SOAP-ENV:Body><DiscoverResponse>" +
      "<return><root><row><CUBE_NAME>Sal";

   private ServerSocket socket;
   private volatile String responseBody;
   private volatile int declaredLength;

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
               String head = "HTTP/1.1 200 \r\nContent-Type: text/xml;charset=UTF-8\r\n" +
                  "Content-Length: " + (declaredLength > 0 ? declaredLength : body.length) +
                  "\r\nConnection: close\r\n\r\n";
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
   }

   @AfterEach
   void stop() throws Exception {
      socket.close();
   }

   @Test
   void aSoapFaultInAnHttp200IsAnEndpointError() throws Exception {
      responseBody = MONDRIAN_FAULT;
      XRepository repository = mock(XRepository.class);

      CubeRefreshResult result = service(repository, url()).refreshStoredCubes("olap/sales");

      assertFalse(result.ok());
      assertEquals(CubeRefreshResult.ENDPOINT_ERROR, result.status());
      assertTrue(result.message().contains("Unknown catalog 'NoSuchCatalog'"), result.message());
      verify(repository, never()).updateDomain(any(XDomain.class), anyBoolean());
   }

   @Test
   void theDiscoveryParseThrowsTheEndpointErrorTypeForAFaultBody() throws Exception {
      responseBody = MONDRIAN_FAULT;
      XMLAHandler handler = new XMLAHandler();
      handler.connect(source(url()), null);

      XMLAHandler.EndpointErrorException ex = assertThrows(
         XMLAHandler.EndpointErrorException.class, () -> handler.getMetaData(null));
      assertTrue(ex.getMessage().contains("Unknown catalog 'NoSuchCatalog'"), ex.getMessage());
   }

   @Test
   void anHtmlPageServedWithStatus200IsAnEndpointError() throws Exception {
      responseBody = HTML;

      CubeRefreshResult result =
         service(mock(XRepository.class), url()).refreshStoredCubes("olap/sales");

      assertFalse(result.ok());
      assertEquals(CubeRefreshResult.ENDPOINT_ERROR, result.status());
   }

   @Test
   void aBodyCutOffMidTransferStaysAConnectionFailure() throws Exception {
      responseBody = TRUNCATED;
      declaredLength = TRUNCATED.length() + 4000;

      CubeRefreshResult result =
         service(mock(XRepository.class), url()).refreshStoredCubes("olap/sales");

      assertFalse(result.ok());
      assertEquals(CubeRefreshResult.CONNECTION_FAILED, result.status());
   }

   @Test
   void aRefusedConnectionStaysAConnectionFailure() throws Exception {
      String url = url();
      socket.close();

      CubeRefreshResult result =
         service(mock(XRepository.class), url).refreshStoredCubes("olap/sales");

      assertFalse(result.ok());
      assertEquals(CubeRefreshResult.CONNECTION_FAILED, result.status());
   }

   @Test
   void anEmptyUrlStaysAConnectionFailure() throws Exception {
      CubeRefreshResult result =
         service(mock(XRepository.class), "").refreshStoredCubes("olap/sales");

      assertEquals(CubeRefreshResult.CONNECTION_FAILED, result.status());
   }

   private String url() {
      return "http://127.0.0.1:" + socket.getLocalPort() + "/";
   }

   private static XMLADataSource source(String url) {
      XMLADataSource ds = new XMLADataSource();
      ds.setName("olap/sales");
      ds.setURL(url);
      ds.setCatalogName("NoSuchCatalog");
      ds.setDatasourceInfo("Foodmart");
      return ds;
   }

   /** A service over a mock repository holding one source; loadCubes is the real one. */
   private static XmlaDatasourceService service(XRepository repository, String url)
      throws Exception
   {
      when(repository.getDataSource("olap/sales")).thenReturn(source(url));

      return new XmlaDatasourceService(
         repository, mock(SecurityEngine.class), null, mock(DataSourceRegistry.class),
         mock(Config.class), mock(DependencyHandler.class), null);
   }
}
