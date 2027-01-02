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

import inetsoft.report.lens.xnode.XNodeTableLens;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.Tool;
import inetsoft.util.UserMessage;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85911: clones of a query share its downloaded file, so a reload on a clone (a table edit
 * that is then refused) emptied the original table. A sheet that is not in the workbook gave a
 * table with only its header row, or a NullPointerException with Unpivot.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  OneDriveRuntimeTests.TestConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OneDriveSharedDownloadTest {
   @AfterAll
   static void resetContext() {
      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @BeforeEach
   @AfterEach
   void clearMessage() {
      Tool.getUserMessage();
   }

   @ParameterizedTest
   @ValueSource(strings = { "a.xlsx", "a.xls", "a.csv" })
   void reloadOnACloneKeepsTheRowsOfTheOriginal(String path) throws Exception {
      StubQuery query = query(path, false);
      File file = query.getTempFile();
      StubQuery clone = (StubQuery) query.clone();

      clone.loadColumns("session");

      assertNotEquals(file, clone.getTempFile());
      assertTrue(file.exists());
      assertEquals(List.of("name", "alpha"), firstColumn(query));
   }

   /** The order of a refused wiz table edit: sheet reset, wrong sheet name, column probe. */
   @ParameterizedTest
   @ValueSource(strings = { "a.xlsx", "a.xls" })
   void refusedEditKeepsTheRowsOfTheOriginal(String path) throws Exception {
      StubQuery query = query(path, false);
      StubQuery clone = (StubQuery) query.clone();

      clone.setExcelSheet(null);
      clone.setExcelSheetName("Wrong");
      clone.setColumns(null);
      Tool.getUserMessage();

      assertThrows(IOException.class, () -> clone.loadOutputColumns(new VariableTable()));
      assertMessage("The sheet \"Wrong\" was not found in the file \"" + path + "\".");
      assertEquals(List.of("name", "alpha"), firstColumn(query));
   }

   @Test
   void failedDownloadOnACloneKeepsTheRowsOfTheOriginal() throws Exception {
      StubQuery query = query("a.xlsx", false);
      StubQuery clone = (StubQuery) query.clone();
      clone.fail = true;

      clone.loadFile();

      assertNull(clone.getTempFile());
      assertEquals(List.of("name", "alpha"), firstColumn(query));
   }

   @Test
   void removedDownloadIsFetchedAgain() throws Exception {
      StubQuery query = query("a.xlsx", false);
      assertTrue(query.getTempFile().delete());

      assertEquals(List.of("name", "alpha"), firstColumn(query));
   }

   @ParameterizedTest
   @CsvSource({ "a.xlsx,false", "a.xlsx,true", "a.xls,false", "a.xls,true" })
   void missingSheetFailsTheQuery(String path, boolean unpivot) {
      StubQuery query = query(path, unpivot);
      query.setExcelSheetName("North");

      RuntimeException error = assertThrows(RuntimeException.class, () -> run(query));

      assertEquals("The sheet \"North\" was not found in the file \"" + path +
                   "\". Choose an existing sheet.",
                   error.getMessage());
   }

   /** A query without a sheet reads "Sheet1", which this workbook does not have. */
   @Test
   void missingDefaultSheetFailsTheQueryWithoutNamingAnother() {
      StubQuery query = query("a.xlsx", false);
      query.setExcelSheetName(null);

      // a blank .xlsx sheet is read as the first one, a .xls one is "Sheet1"
      StubQuery xls = query("a.xls", false);
      xls.setExcelSheetName(null);
      RuntimeException error = assertThrows(RuntimeException.class, () -> run(xls));

      assertTrue(error.getMessage().contains("\"Sheet1\""), error.getMessage());
      assertNull(xls.getExcelSheet());
   }

   @ParameterizedTest
   @ValueSource(strings = { "", "  " })
   void blankSheetOfAnXlsxReadsTheFirstSheet(String sheet) throws Exception {
      StubQuery query = query("a.xlsx", false);
      query.setExcelSheetName(sheet);

      assertEquals(List.of("name", "alpha"), firstColumn(query));
      assertEquals(sheet, query.getExcelSheet());
   }

   @ParameterizedTest
   @CsvSource({ "a.xlsx,false", "a.xlsx,true", "a.xls,false", "a.xls,true" })
   void emptySheetHasOnlyTheHeaderRow(String path, boolean unpivot) {
      StubQuery query = query(path, unpivot);
      query.setExcelSheetName("Empty");

      assertEquals(1, run(query).size());
   }

   @ParameterizedTest
   @CsvSource({ "a.xlsx,false", "a.xlsx,true", "a.xls,false", "a.xls,true" })
   void unreadableWorkbookFailsTheQuery(String path, boolean unpivot) throws Exception {
      StubQuery query = query(path, unpivot);
      Files.write(query.getTempFile().toPath(), "garbage".getBytes(StandardCharsets.UTF_8));

      RuntimeException error = assertThrows(RuntimeException.class, () -> run(query));

      assertEquals("The file \"" + path + "\" could not be read. Check that it is a valid " +
                   "file of its type and is not password protected.", error.getMessage());
   }

   @ParameterizedTest
   @ValueSource(strings = { "a.xlsx", "a.xls" })
   void loadingTheColumnsOfAMissingSheetSaysWhy(String path) {
      StubQuery query = query(path, false);
      query.setExcelSheetName("North");

      query.loadColumns("session");

      assertNull(query.getColumns());
      assertMessage("The sheet \"North\" was not found in the file \"" + path + "\".");
   }

   private static void assertMessage(String expected) {
      UserMessage message = Tool.getUserMessage();
      assertNotNull(message);
      assertTrue(message.getMessage().contains(expected), message.getMessage());
   }

   private static StubQuery query(String path, boolean unpivot) {
      StubQuery query = new StubQuery();
      query.setDataSource(OneDriveTestSupport.fakeDataSource("OneDrive Test"));
      query.setPath(path);
      query.setUnpivotData(unpivot);
      query.loadColumns("session");
      return query;
   }

   private static List<Object> firstColumn(OneDriveQuery query) {
      return run(query);
   }

   /** The first column of the query result, header row included. */
   private static List<Object> run(OneDriveQuery query) {
      XNodeTableLens table =
         new XNodeTableLens(new OneDriveRuntime().runQuery(query, new VariableTable()));

      try {
         List<Object> values = new ArrayList<>();

         for(int r = 0; table.moreRows(r); r++) {
            values.add(table.getObject(r, 0));
         }

         return values;
      }
      finally {
         table.dispose();
      }
   }

   /** Serves files from memory. */
   private static final class StubQuery extends OneDriveQuery {
      @Override
      public InputStream getFile() {
         if(fail) {
            throw new IllegalStateException("not found");
         }

         if(getPath().endsWith(".csv")) {
            return new ByteArrayInputStream(
               "name,qty\nalpha,1\n".getBytes(StandardCharsets.UTF_8));
         }

         try(Workbook book = getPath().endsWith(".xlsx") ?
                new XSSFWorkbook() : new HSSFWorkbook();
             ByteArrayOutputStream output = new ByteArrayOutputStream())
         {
            for(String name : new String[] { "First", "Second" }) {
               var sheet = book.createSheet(name);
               sheet.createRow(0).createCell(0).setCellValue("name");
               sheet.getRow(0).createCell(1).setCellValue("qty");
               sheet.createRow(1).createCell(0).setCellValue("alpha");
               sheet.getRow(1).createCell(1).setCellValue(1);
            }

            book.createSheet("Empty");
            book.write(output);
            return new ByteArrayInputStream(output.toByteArray());
         }
         catch(IOException e) {
            throw new UncheckedIOException(e);
         }
      }

      private boolean fail;
   }
}
