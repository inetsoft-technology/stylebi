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
package inetsoft.uql.datagov;

import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XTableNode;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.CoreTool;
import inetsoft.util.UserMessage;
import inetsoft.util.credential.*;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.instanceOf;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit test cases for <tt>DatagovRuntime</tt>.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, DatagovRuntimeTest.TestConfig.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class DatagovRuntimeTest {
   @AfterAll
   static void resetContext() {
      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @Test
   void testTimestampColumnsAreDates() throws Exception {
      URL url = getClass().getResource("timestamps.json");
      DatagovDataSource dataSource = new DatagovDataSource();
      dataSource.setURL(url.toExternalForm());
      DatagovQuery query = new DatagovQuery();
      query.setDataSource(dataSource);

      XTableNode data = new DatagovRuntime().runQuery(query, new VariableTable());
      assertEquals("FloatingTs", data.getName(0));
      assertEquals("FixedTs", data.getName(1));
      assertTrue(data.next());
      assertThat(data.getObject(0), instanceOf(java.util.Date.class));
      assertThat(data.getObject(1), instanceOf(java.util.Date.class));
      assertEquals(java.time.Instant.parse("2024-01-15T13:45:30Z").toEpochMilli(),
                   ((java.util.Date) data.getObject(1)).getTime());
      assertEquals(java.time.LocalDateTime.parse("2024-01-15T13:45:30")
                      .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
                   ((java.util.Date) data.getObject(0)).getTime());
      assertTrue(data.next());
      assertNull(data.getObject(0));
      assertNull(data.getObject(1));
      assertEquals(java.util.Date.class, data.getType(1));
   }

   /**
    * Tests the <tt>runQuery()</tt> method for proper operation.
    *
    * @throws AssertionError if the test fails.
    * @throws Exception if an unexpected error occurs.
    */
   @Test
   void testRunQuery() throws Exception {
      URL url = getClass().getResource("rows.json");
      DatagovDataSource dataSource = new DatagovDataSource();
      dataSource.setURL(url.toExternalForm());

      DatagovQuery query = new DatagovQuery();
      query.setDataSource(dataSource);

      DatagovRuntime runtime = new DatagovRuntime();
      XTableNode data = runtime.runQuery(query, new VariableTable());
      assertNotNull(data);

      assertEquals(15, data.getColCount());
      assertEquals("sid", data.getName(0));
      assertEquals("id", data.getName(1));
      assertEquals("position", data.getName(2));
      assertEquals("created_at", data.getName(3));
      assertEquals("created_meta", data.getName(4));
      assertEquals("updated_at", data.getName(5));
      assertEquals("updated_meta", data.getName(6));
      assertEquals("meta", data.getName(7));
      assertEquals("Year", data.getName(8));
      assertEquals("Leading Cause", data.getName(9));
      assertEquals("Sex", data.getName(10));
      assertEquals("Race_Ethnicity", data.getName(11));
      assertEquals("Deaths", data.getName(12));
      assertEquals("Death Rate", data.getName(13));
      assertEquals("Age Adjusted Death Rate", data.getName(14));

      List<Object[]> expectedData = new ArrayList<>();

      try(BufferedReader reader = new BufferedReader(new InputStreamReader(
             getClass().getResourceAsStream("rows.csv"))))
      {
         String line;

         while((line = reader.readLine()) != null) {
            line = line.trim();

            if(!line.isEmpty()) {
               String[] row = line.split("\t");
               Object[] rowData = new Object[row.length];

               for(int i = 0; i < row.length; i++) {
                  if(i == 7) {
                     rowData[i] = null; // JSON null in rows.json is a real null
                  }
                  else if(i == 3 || i == 5) {
                     // created_at/updated_at: epoch seconds, read as dates (Bug #82648)
                     rowData[i] = new java.util.Date(Long.parseLong(row[i]) * 1000L);
                  }
                  else if(i == 0 || i == 2) {
                     rowData[i] = new BigDecimal(row[i]);
                  }
                  else {
                     rowData[i] = row[i];
                  }
               }

               expectedData.add(rowData);
            }
         }
      }

      int rowCount = 0;
      Object[] row = new Object[data.getColCount()];

      while(data.next()) {
         assertThat(expectedData.size(), greaterThan(rowCount));

         for(int i = 0; i < row.length; i++) {
            Object value = data.getObject(i);
            if(i == 7) {
               assertNull(value);
               row[i] = null;
               continue;
            }

            assertNotNull(value);
            Class<?> expectedType = (i == 3 || i == 5) ? java.util.Date.class
               : (i == 0 || i == 2) ? BigDecimal.class : String.class;
            assertThat(value, instanceOf(expectedType));
            row[i] = value;
         }

         assertArrayEquals(expectedData.get(rowCount++), row);
      }

      assertEquals(expectedData.size(), rowCount);
   }

   /**
    * A failed request must leave the cause as a user message (Bug #81825), so the column probe can
    * report it instead of telling an anonymous datasource's caller to check credentials.
    */
   @Test
   void testMissingDatasetReportsNotFound() throws Exception {
      String message = failureMessage("missing-dataset.json");
      assertTrue(message.contains("not found"), message);
      assertFalse(message.toLowerCase().contains("credential"), message);
   }

   @Test
   void testArrayResponseReportsShape() throws Exception {
      String message = failureMessage("array.json");
      assertTrue(message.contains("rows.json shape"), message);
      assertFalse(message.toLowerCase().contains("credential"), message);
   }

   @Test
   void testCatalogObjectReportsShape() throws Exception {
      assertShapeMessage("{\"results\": [], \"resultSetSize\": 0}");
   }

   @Test
   void testViewsMetadataObjectReportsShape() throws Exception {
      assertShapeMessage("{\"id\": \"abcd-1234\", \"columns\": []}");
   }

   @Test
   void testMetaWithoutViewReportsShape() throws Exception {
      assertShapeMessage("{\"meta\": {}, \"data\": []}");
   }

   @Test
   void testMetaWithoutDataReportsShape() throws Exception {
      assertShapeMessage("{\"meta\": {\"view\": {\"columns\": []}}}");
   }

   private void assertShapeMessage(String body) throws Exception {
      String message = failureMessage("obj.json", body);
      assertTrue(message.contains("rows.json shape"), message);
      assertFalse(message.contains("Cannot invoke"), message);
      assertFalse(message.contains("NullPointerException"), message);
   }

   private String failureMessage(String suffix) throws Exception {
      return failureMessage(suffix, suffix.equals("array.json") ? "[{\"a\": 1}]" : null);
   }

   private String failureMessage(String suffix, String body) throws Exception {
      java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("datagov");

      if(body != null) {
         java.nio.file.Files.writeString(dir.resolve(suffix), body);
      }


      try {
         DatagovDataSource dataSource = new DatagovDataSource();
         dataSource.setURL(dir.toUri().toString());
         DatagovQuery query = new DatagovQuery();
         query.setDataSource(dataSource);
         query.setSuffix(suffix);

         CoreTool.clearUserMessage();
         // a failed query must fail, not come back as an empty table (Bug #83656)
         RuntimeException thrown = assertThrows(RuntimeException.class,
            () -> new DatagovRuntime().runQuery(query, new VariableTable()));
         UserMessage msg = CoreTool.getUserMessage();
         assertNotNull(msg, "the failure cause must be recorded");
         assertEquals(msg.getMessage().replaceAll("\\s*[\\r\\n]+\\s*", " ").trim(),
                      thrown.getMessage());
         return msg.getMessage();
      }
      finally {
         CoreTool.clearUserMessage();
         java.nio.file.Files.deleteIfExists(dir.resolve(suffix));
         java.nio.file.Files.deleteIfExists(dir);
      }
   }

   @Test
   void testDataSourceReachableUrl() throws Exception {
      DatagovDataSource dataSource = new DatagovDataSource();
      dataSource.setURL(getClass().getResource("rows.json").toExternalForm());
      assertDoesNotThrow(() -> new DatagovRuntime().testDataSource(dataSource, new VariableTable()));
   }

   @Test
   void testDataSourceUnknownHost() {
      DatagovDataSource dataSource = new DatagovDataSource();
      dataSource.setURL("http://no-such-host-qa-c1.invalid/");
      assertThrows(java.io.IOException.class,
                   () -> new DatagovRuntime().testDataSource(dataSource, new VariableTable()));
   }

   @Test
   void testDataSourceMalformedUrl() {
      DatagovDataSource dataSource = new DatagovDataSource();
      dataSource.setURL("notaurl");
      assertThrows(java.net.MalformedURLException.class,
                   () -> new DatagovRuntime().testDataSource(dataSource, new VariableTable()));
   }

   @Configuration
   static class TestConfig {
      @Bean
      public CredentialService credentialService() {
         CredentialService credentialService = mock(CredentialService.class);
         when(credentialService.createCredential(CredentialType.PASSWORD)).thenReturn(mock(LocalPasswordCredential.class));
         when(credentialService.createCredential(CredentialType.PASSWORD, false)).thenReturn(mock(LocalPasswordCredential.class));
         return credentialService;
      }
   }
}
