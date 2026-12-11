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
package inetsoft.uql.onedrive;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import inetsoft.report.lens.xnode.XNodeTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.credential.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class, OneDriveRuntimeTests.TestConfig.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
public class OneDriveRuntimeTests {
   private OneDriveDataSource dataSource;
   private OneDriveRuntime runtime;

   @AfterAll
   static void resetContext() {
      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @BeforeEach
   void setupDataSource() {
      dataSource = new OneDriveDataSource();
      dataSource.setName("OneDrive Test");
      dataSource.setAccessToken("AnyAccessToken");
      runtime = new OneDriveRuntime();
   }

   @Test
   void shouldReadCSV() throws Exception {
      Object[][] expected = readExpected("shouldReadCSV.expected.json");

      OneDriveQuery query0 = new OneDriveQuery();
      OneDriveQuery query = spy(query0);
      query.setDataSource(dataSource);
      query.setName("OneDrive Test Query");
      query.setPath("Test/TestCSV.csv");

      doAnswer((invocation) -> readFile("TestCSV.csv")).when(query).getFile();
      assert OneDriveRuntime.getFileURL(query)
         .equals("https://graph.microsoft.com/v1.0/me/drive/root:/Test%2FTestCSV.csv:/content");
      XNodeTableLens table = getTable(query);

      try {
         Object[][] actual = getData(table);
         assertArrayEquals(expected, actual);
      }
      finally {
         table.dispose();
      }
   }

   @Test
   void shouldReadExcel() throws Exception {
      Object[][] expected = readExpected("shouldReadExcel.expected.json");

      OneDriveQuery query0 = new OneDriveQuery();
      OneDriveQuery query = spy(query0);
      query.setDataSource(dataSource);
      query.setName("OneDrive Test Query");
      query.setPath("Test/TestExcel.xlsx");

      doAnswer((invocation) -> readFile("TestExcel.xlsx")).when(query).getFile();
      query.setExcelSheet("Sheet2");
      assert OneDriveRuntime.getFileURL(query)
         .equals("https://graph.microsoft.com/v1.0/me/drive/root:/Test%2FTestExcel.xlsx:/content");
      XNodeTableLens table = getTable(query);

      try {
         Object[][] actual = getData(table);
         assertArrayEquals(expected, actual);
      }
      finally {
         table.dispose();
      }
   }

   // Bug #83225: a workbook whose name has an upper-case extension must be read as Excel,
   // not as delimited text (which produced one column of zip bytes).
   @Test
   void shouldReadExcelWithUpperCaseExtension() throws Exception {
      Object[][] expected = readExpected("shouldReadExcel.expected.json");

      OneDriveQuery query0 = new OneDriveQuery();
      OneDriveQuery query = spy(query0);
      query.setDataSource(dataSource);
      query.setName("OneDrive Test Query");
      query.setPath("Test/TestExcel.XLSX");

      doAnswer((invocation) -> readFile("TestExcel.xlsx")).when(query).getFile();
      query.setExcelSheet("Sheet2");
      XNodeTableLens table = getTable(query);

      try {
         assertTrue(query.isExcel());
         assertFalse(query.isText());
         Object[][] actual = getData(table);
         assertArrayEquals(expected, actual);
      }
      finally {
         table.dispose();
      }
   }

   // Bug #83225: the file type is decided by the extension regardless of its case.
   @Test
   void fileTypeIgnoresExtensionCase() {
      for(String path : new String[] { "a/summary.xlsx", "a/SUMMARY.XLSX", "a/Summary.Xlsx",
                                       "a/old.xls", "a/OLD.XLS" })
      {
         assertTrue(OneDriveFileUtil.isExcel(path), path);
         assertFalse(OneDriveFileUtil.isText(path), path);
      }

      for(String path : new String[] { "a/data.csv", "a/DATA.CSV", "a/notes.txt", "a/NOTES.TXT" }) {
         assertTrue(OneDriveFileUtil.isText(path), path);
         assertFalse(OneDriveFileUtil.isExcel(path), path);
      }

      assertFalse(OneDriveFileUtil.isExcel("a/table.tbl"));
      assertFalse(OneDriveFileUtil.isText("a/table.tbl"));
   }

   private Object[][] readExpected(String file) throws IOException {
      try(InputStream input = getClass().getResourceAsStream(file)) {
         ObjectMapper mapper = new ObjectMapper();
         ArrayNode root = (ArrayNode) mapper.readTree(input);
         Object[][] expected = new Object[root.size()][];

         for(int i = 0; i < expected.length; i++) {
            ArrayNode array = (ArrayNode) root.get(i);
            expected[i] = mapper.treeToValue(array, Object[].class);
         }

         return expected;
      }
   }

   private InputStream readFile(String file) {
      InputStream input = getClass().getResourceAsStream(file);
      assert input != null;
      return input;
   }

   private XNodeTableLens getTable(OneDriveQuery query) {
      XTableNode node = runtime.runQuery(query, new VariableTable());
      assertNotNull(node);

      XNodeTableLens table = new XNodeTableLens(node);

      return table;
   }

   private Object[][] getData(XNodeTableLens table) {
      table.moreRows(XTable.EOT);
      Object[][] actual = new Object[table.getRowCount()][];

      for(int i = 0; table.moreRows(i); i++) {
         actual[i] = new Object[table.getColCount()];

         for(int j = 0; j < table.getColCount(); j++) {
            actual[i][j] = table.getObject(i, j);
         }
      }

      return actual;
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
