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

import inetsoft.report.lens.xnode.XNodeTableLens;
import inetsoft.test.*;
import inetsoft.uql.*;
import inetsoft.uql.tabular.ColumnDefinition;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.credential.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83223: an empty first data cell gives no type to its column when Load File types a
 * text file, so the values in the later rows are read back as loaded. Each case loads the
 * column definitions from the file and runs the query, which converts every value to the
 * loaded type.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  OneDriveEmptyFirstCellTest.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
class OneDriveEmptyFirstCellTest {
   @AfterAll
   static void resetContext() {
      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @BeforeEach
   void setUp() {
      dataSource = new OneDriveDataSource();
      dataSource.setName("OneDrive Test");
      dataSource.setAccessToken("AnyAccessToken");
   }

   // a quoted empty value and a blank value in the first row are empty too
   @ParameterizedTest(name = "first Note [{0}]")
   @ValueSource(strings = { "\"\"", "   " })
   void quotedEmptyOrBlankFirstCellKeepsLaterText(String firstNote) throws Exception {
      OneDriveQuery query = query("Test/orders.csv",
         "OrderId,Amount,Note\n" +
         "O-1001,10.5," + firstNote + "\n" +
         "O-1002,20,\"Gift wrap, red\"\n" +
         "O-1007,40,Return\n");
      Object[][] data = run(query);

      assertEquals("string", type(query, "Note"));
      assertEquals("Gift wrap, red", data[2][2]);
      assertEquals("Return", data[3][2]);
   }

   // a number column with an empty first cell is typed from all its numbers, so a later
   // decimal is not truncated by an integer type taken from the first number
   @Test
   void emptyFirstCellOfADecimalColumnKeepsTheDecimal() throws Exception {
      OneDriveQuery query = query("Test/amounts.csv", "Id,Amount\nr0,\nr1,20\nr2,3.5\n");
      Object[][] data = run(query);

      assertEquals("double", type(query, "Amount"));
      assertNull(data[1][1]);
      assertEquals(20.0, ((Number) data[2][1]).doubleValue());
      assertEquals(3.5, ((Number) data[3][1]).doubleValue());
   }

   // whole numbers after an empty first cell are an integer column, as without the empty cell
   @Test
   void emptyFirstCellOfAWholeNumberColumnIsAnInteger() throws Exception {
      OneDriveQuery query = query("Test/qty.csv", "Id,Qty\nr0,\nr1,20\nr2,30\n");
      Object[][] data = run(query);

      assertEquals("integer", type(query, "Qty"));
      assertNull(data[1][1]);
      assertEquals(20, ((Number) data[2][1]).intValue());
      assertEquals(30, ((Number) data[3][1]).intValue());
   }

   private OneDriveQuery query(String path, String text) {
      OneDriveQuery query = spy(new OneDriveQuery());
      query.setDataSource(dataSource);
      query.setName("OneDrive Test Query");
      query.setPath(path);
      query.setDelimiter(",");
      doAnswer(invocation -> new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)))
         .when(query).getFile();
      return query;
   }

   private static String type(OneDriveQuery query, String name) {
      for(ColumnDefinition column : query.getColumns()) {
         if(name.equals(column.getName())) {
            return column.getType().type();
         }
      }

      fail("No column " + name);
      return null;
   }

   private static Object[][] run(OneDriveQuery query) {
      XTableNode node = new OneDriveRuntime().runQuery(query, new VariableTable());
      assertNotNull(node);
      XNodeTableLens table = new XNodeTableLens(node);

      try {
         table.moreRows(XTable.EOT);
         Object[][] data = new Object[table.getRowCount()][];

         for(int i = 0; i < data.length; i++) {
            data[i] = new Object[table.getColCount()];

            for(int j = 0; j < table.getColCount(); j++) {
               data[i][j] = table.getObject(i, j);
            }
         }

         return data;
      }
      finally {
         table.dispose();
      }
   }

   private OneDriveDataSource dataSource;

   @Configuration
   static class TestConfig {
      @Bean
      public CredentialService credentialService() {
         CredentialService credentialService = mock(CredentialService.class);
         when(credentialService.createCredential(CredentialType.PASSWORD))
            .thenReturn(mock(LocalPasswordCredential.class));
         when(credentialService.createCredential(CredentialType.PASSWORD, false))
            .thenReturn(mock(LocalPasswordCredential.class));
         return credentialService;
      }
   }
}
