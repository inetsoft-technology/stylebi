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
package inetsoft.uql.gdata;

import com.google.api.client.http.GenericUrl;
import com.google.api.client.http.HttpRequest;
import com.google.api.client.http.javanet.NetHttpTransport;
import inetsoft.uql.tabular.GoogleFile;
import inetsoft.uql.tabular.GooglePicker;
import inetsoft.uql.tabular.oauth.AuthorizationClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83464, a failed token refresh must be reported as such by a query, not as
 * "Access token is not set".
 */
class GDataRefreshFailureTest {
   @BeforeEach
   void setUp() {
      refresh = Mockito.mockStatic(AuthorizationClient.class);
      refresh.when(() -> AuthorizationClient.refresh(Mockito.anyString(), Mockito.any(),
                                                     Mockito.any()))
         .thenThrow(new RuntimeException("invalid_grant"));
   }

   @AfterEach
   void tearDown() {
      refresh.close();
   }

   /**
    * A data source mock that keeps its token state like the real one but needs no credential
    * store (the real getters reach the Spring-managed credential service).
    */
   private GDataDataSource dataSource(String accessToken, long expiration) {
      AtomicLong expirationHolder = new AtomicLong(expiration);
      GDataDataSource ds = Mockito.mock(GDataDataSource.class);
      Mockito.when(ds.getName()).thenReturn("b83464-gdocs");
      Mockito.when(ds.getRefreshToken()).thenReturn("invalid-refresh-token");
      Mockito.when(ds.getAccessToken()).thenReturn(accessToken);
      Mockito.when(ds.getTokenExpiration()).thenAnswer(i -> expirationHolder.get());
      Mockito.doAnswer(i -> {
         expirationHolder.set(i.getArgument(0));
         return null;
      }).when(ds).setTokenExpiration(Mockito.anyLong());
      return ds;
   }

   private GDataDataSource expiredDataSource() {
      return dataSource(null, 1L);
   }

   /**
    * runQuery reads the picker first, which tries (and fails) to refresh the expired token, and
    * then the Google client's initializer runs on the same data source.
    */
   @Test
   void requestAfterTheFailedPickerRefreshReportsTheRefreshFailure() throws Exception {
      GDataDataSource ds = expiredDataSource();
      GDataQuery query = new GDataQuery();
      query.setDataSource(ds);
      GoogleFile file = new GoogleFile();
      file.setId("sheet-id");
      query.setSpreadsheet(new GooglePicker(file));

      assertNotNull(query.getSpreadsheet().getSelectedFile());
      refresh.verify(() -> AuthorizationClient.refresh(Mockito.anyString(), Mockito.any(),
                                                      Mockito.any()));

      HttpRequest request = new NetHttpTransport().createRequestFactory()
         .buildGetRequest(new GenericUrl("http://localhost/"));
      RuntimeException ex = assertThrows(
         RuntimeException.class, () -> new GDataRequestInitializer(ds, true).initialize(request));
      assertEquals("Failed to refresh the access token", ex.getMessage());
   }

   @Test
   void initializerRefreshesWhenThereIsNoAccessTokenEvenIfNotExpired() throws Exception {
      // the state the picker getter leaves behind: expiration moved ahead, no access token
      GDataDataSource ds = dataSource(null, Instant.now().toEpochMilli() + 5000);
      HttpRequest request = new NetHttpTransport().createRequestFactory()
         .buildGetRequest(new GenericUrl("http://localhost/"));

      RuntimeException ex = assertThrows(
         RuntimeException.class, () -> new GDataRequestInitializer(ds, false).initialize(request));
      assertEquals("Failed to refresh the access token", ex.getMessage());
   }

   @Test
   void initializerStillUsesAValidToken() throws Exception {
      GDataDataSource ds = dataSource("good", Instant.now().toEpochMilli() + 3_600_000);
      HttpRequest request = new NetHttpTransport().createRequestFactory()
         .buildGetRequest(new GenericUrl("http://localhost/"));

      new GDataRequestInitializer(ds, false).initialize(request);

      assertEquals("Bearer good", request.getHeaders().getAuthorization());
      refresh.verifyNoInteractions();
   }

   private MockedStatic<AuthorizationClient> refresh;
}
