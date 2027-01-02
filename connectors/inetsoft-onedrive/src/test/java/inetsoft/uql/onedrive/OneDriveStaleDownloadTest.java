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
import inetsoft.uql.XTableNode;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.tabular.*;
import inetsoft.uql.util.Config;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.Tool;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #85773: the query kept the downloaded file after its path was changed, so the next run
 * returned the rows of the old file without asking OneDrive for the new one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  OneDriveRuntimeTests.TestConfig.class,
                                  OneDriveStaleDownloadTest.DialogConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OneDriveStaleDownloadTest {
   /** The dialog layout looks up the resource bundle of the data source. */
   @Configuration
   static class DialogConfig {
      @Bean
      Config config() {
         return mock(Config.class);
      }
   }

   @AfterAll
   static void resetContext() {
      ConfigurationContext.getContext().setApplicationContext(null);
   }

   @BeforeEach
   void clearMessage() {
      Tool.getUserMessage();
   }

   @AfterEach
   void clearMessageAfter() {
      Tool.getUserMessage();
   }

   @Test
   void changedPathReadsTheNewFile() throws Exception {
      StubQuery query = query("a.csv");
      assertEquals("alpha", firstValue(query));

      query.setPath("b.csv");

      assertEquals("bravo", firstValue(query));
      assertEquals(List.of("a.csv", "b.csv"), query.requests);
   }

   @Test
   void samePathDoesNotDownloadAgain() throws Exception {
      StubQuery query = query("a.csv");
      assertEquals("alpha", firstValue(query));

      query.setPath("a.csv");

      assertEquals("alpha", firstValue(query));
      assertEquals(List.of("a.csv"), query.requests);
   }

   @Test
   void changedDataSourceDownloadsAgain() throws Exception {
      StubQuery query = query("a.csv");
      firstValue(query);

      query.setDataSource(OneDriveTestSupport.fakeDataSource("OneDrive Test"));
      firstValue(query);
      assertEquals(List.of("a.csv"), query.requests, "same data source name");

      query.setDataSource(OneDriveTestSupport.fakeDataSource("Another OneDrive"));
      firstValue(query);
      assertEquals(List.of("a.csv", "a.csv"), query.requests);
   }

   @Test
   void changedPathOfACloneKeepsTheFileOfTheOriginal() throws Exception {
      StubQuery query = query("a.csv");
      firstValue(query);
      File file = query.getTempFile();
      StubQuery clone = (StubQuery) query.clone();

      clone.setPath("b.csv");

      assertEquals("bravo", firstValue(clone));
      assertSame(file, query.getTempFile());
      assertTrue(file.exists());
      assertEquals("alpha", firstValue(query));
   }

   @Test
   void changedPathToAnUnreadableFileFailsWithTheReason() throws Exception {
      StubQuery query = query("a.csv");
      firstValue(query);

      query.setPath("missing.csv");
      RuntimeException error = assertThrows(RuntimeException.class, () -> firstValue(query));

      assertEquals("Failed to load the file \"missing.csv\" from OneDrive: not found",
                   error.getMessage());
   }

   @Test
   void dialogOkWithTheSamePathKeepsTheColumnEdits() throws Exception {
      StubQuery query = query("a.csv");
      TabularView view = openDialog(query);
      ColumnDefinition column = query.getColumns()[1];
      column.setAlias("Amount");
      column.setType(DataType.STRING);
      view = openDialog(query);

      TabularUtil.refreshView(view, query);

      assertEquals("Amount", query.getColumns()[1].getAlias());
      assertEquals(XSchema.STRING, query.getColumns()[1].getType().type());
      assertEquals(List.of("a.csv"), query.requests);
   }

   @Test
   void dialogOkWithAChangedPathKeepsTheSheet() throws Exception {
      StubQuery query = query("a.xlsx");
      query.setExcelSheet("Second");
      TabularView view = openDialog(query);
      find(view.getViews(), "path").getEditor().setValue("b.xlsx");

      // OK applies the view to the query of the assembly, which holds the file of a.xlsx
      TabularUtil.refreshView(view, query);

      assertEquals("Second", query.getExcelSheet());
      assertEquals("bravo", firstValue(query));
      // a.xlsx twice: once for the columns, once for the change of sheet
      assertEquals(List.of("a.xlsx", "a.xlsx", "b.xlsx"), query.requests);

      // the dialog is opened again on a query without a file, as for a reopened worksheet
      query.setPath("a.xlsx");
      TabularView reopened = openDialog(query);
      assertEquals("Second", query.getExcelSheet());
      assertEquals("Second", find(reopened.getViews(), "excelSheet").getEditor().getValue());
   }

   /** The order of a wiz table edit: omitted sheet reset, new path set, then the sheet check. */
   @Test
   void editToAMultiSheetWorkbookWithoutASheetIsRefused() {
      StubQuery query = restateWithoutASheet();

      query.setPath("c.xlsx");
      String refusal = query.getAmbiguousSheetRefusal();

      assertNotNull(refusal);
      assertTrue(refusal.contains("North") && refusal.contains("South"), refusal);
      assertEquals("c.xlsx", query.requests.get(query.requests.size() - 1));
   }

   @Test
   void editToASingleSheetWorkbookWithoutASheetIsAccepted() {
      StubQuery query = restateWithoutASheet();

      query.setPath("single.xlsx");

      assertNull(query.getAmbiguousSheetRefusal());
   }

   @Test
   void editThatNamesTheSheetDoesNotDownloadToCheckIt() {
      StubQuery query = restateWithoutASheet();
      query.requests.clear();

      query.setPath("c.xlsx");
      query.setExcelSheetName("South");

      assertNull(query.getAmbiguousSheetRefusal());
      assertEquals(List.of(), query.requests);
   }

   @Test
   void cloneOfAQueryWithADroppedFileIsStillChecked() {
      StubQuery query = restateWithoutASheet();
      query.setPath("c.xlsx");

      assertNotNull(((StubQuery) query.clone()).getAmbiguousSheetRefusal());
   }

   @Test
   void queryThatNeverHeldAFileDoesNotDownloadToCheckIt() {
      StubQuery query = new StubQuery();
      query.setDataSource(OneDriveTestSupport.fakeDataSource("OneDrive Test"));
      query.setPath("c.xlsx");

      assertNull(query.getAmbiguousSheetRefusal());
      assertEquals(List.of(), query.requests);
   }

   /** A table on a named sheet of a.xlsx, with the sheet reset as an edit that omits it does. */
   private static StubQuery restateWithoutASheet() {
      StubQuery query = query("a.xlsx");
      query.setExcelSheet("Second");
      query.setExcelSheet(null);
      query.setExcelSheetName(null);
      return query;
   }

   private static TabularView openDialog(OneDriveQuery query) {
      // the @View annotation is not inherited by the stub, so lay out a plain query and then
      // fill the view from the stub, as createLayout() does
      TabularView view = new LayoutCreator().createLayout(new OneDriveQuery());
      TabularUtil.setValuesToView(view.getViews(), query,
                                  TabularUtil.getPropertyMap(query.getClass()));
      TabularUtil.refreshView(view, query);
      return view;
   }

   private static TabularView find(TabularView[] views, String name) {
      for(TabularView view : views) {
         if(name.equals(view.getValue())) {
            return view;
         }

         TabularView child = find(view.getViews(), name);

         if(child != null) {
            return child;
         }
      }

      return null;
   }

   private static StubQuery query(String path) {
      StubQuery query = new StubQuery();
      query.setDataSource(OneDriveTestSupport.fakeDataSource("OneDrive Test"));
      query.setPath(path);

      // a table in a worksheet has its columns, and so holds the downloaded file
      if(!path.startsWith("missing")) {
         query.loadColumns("session");
      }

      return query;
   }

   /** The first value of the first data row. */
   private static Object firstValue(OneDriveQuery query) {
      XTableNode data = new OneDriveRuntime().runQuery(query, new VariableTable());
      XNodeTableLens table = new XNodeTableLens(data);

      try {
         assertTrue(table.moreRows(1));
         return table.getObject(1, 0);
      }
      finally {
         table.dispose();
      }
   }

   /** Serves files from memory and records what is asked for. */
   private static final class StubQuery extends OneDriveQuery {
      @Override
      public InputStream getFile() {
         String path = getPath();
         requests.add(path);
         String value = path.startsWith("a.") ? "alpha" : "bravo";

         if(path.endsWith(".csv") && !path.startsWith("missing")) {
            return new ByteArrayInputStream(
               ("name,qty\n" + value + ",1\n").getBytes(StandardCharsets.UTF_8));
         }

         if(path.endsWith(".xlsx")) {
            String[] sheets = path.startsWith("c.") ? new String[] { "North", "South" } :
               path.startsWith("single") ? new String[] { "Only" } :
               new String[] { "First", "Second" };
            return new ByteArrayInputStream(workbook(value, sheets));
         }

         throw new IllegalStateException("not found");
      }

      private static byte[] workbook(String value, String[] sheets) {
         try(XSSFWorkbook book = new XSSFWorkbook();
             ByteArrayOutputStream output = new ByteArrayOutputStream())
         {
            for(String name : sheets) {
               var sheet = book.createSheet(name);
               sheet.createRow(0).createCell(0).setCellValue("name");
               sheet.createRow(1).createCell(0)
                  .setCellValue("First".equals(name) ? "other" : value);
            }

            book.write(output);
            return output.toByteArray();
         }
         catch(IOException e) {
            throw new UncheckedIOException(e);
         }
      }

      // shared with clones
      private final List<String> requests = new ArrayList<>();
   }
}
