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
package inetsoft.web.viewsheet.service;

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.io.viewsheet.excel.ExcelExporter;
import inetsoft.report.io.viewsheet.excel.OfflineExcelVSExporter;
import inetsoft.report.io.viewsheet.excel.PoiExcelVSUtil;
import inetsoft.sree.security.Organization;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.web.viewsheet.controller.table.BaseTableLoadDataService;
import inetsoft.web.viewsheet.service.ImportXLSInspection.TableCheck;
import inetsoft.web.viewsheet.service.ImportXLSResult.Outcome;
import inetsoft.web.viewsheet.service.ImportXLSResult.TableResult;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Point;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A form table is exported by the real exporter over a real sandbox, edited in the file and
 * imported again. The text of the table's name decides the defined names of the file, which the
 * import finds the table by, and which Excel refuses the whole file for if one is not valid.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class OfflineExcelImportTest {
   private static final String CURRENT_VIEW = "Current View";
   private static final String BACKUP = "Current View_Backup";

   @TempDir
   Path dir;

   private MockedStatic<VSEventUtil> eventUtil;
   private MockedStatic<BaseTableLoadDataService> loadData;
   private final List<ViewsheetSandbox> boxes = new ArrayList<>();
   private final PoiImportXLSService service = new PoiImportXLSService();

   @BeforeEach
   void stubViewerRefresh() {
      eventUtil = Mockito.mockStatic(VSEventUtil.class);
      loadData = Mockito.mockStatic(BaseTableLoadDataService.class);
   }

   @AfterEach
   void release() {
      eventUtil.close();
      loadData.close();
      boxes.forEach(ViewsheetSandbox::dispose);
   }

   // --- the text of a name -----------------------------------------------------------------

   @Test
   void anEditIsImported() throws Exception {
      assertRoundTrip(form("Table1"), form("My Table"), form("A-B"), form("it's"),
                      form("Sales (x"));
   }

   @Test
   void anEditIsImportedToATableWithAList() throws Exception {
      assertRoundTrip(form("Table1").withList(1), form("My Table").withList(1),
                      form("A-B").withList(1), form("RC").withList(1),
                      form("\u9500\u552e").withList(1));
   }

   // POI refuses combining marks: Thai, Hindi, a decomposed accent, Arabic, a zero-width character
   @Test
   void anEditIsImportedToATableWithCombiningMarks() throws Exception {
      assertRoundTrip(form("\u0E1C\u0E39\u0E49"), form("\u092C\u093F\u0915\u094D\u0930\u0940"),
                      form("Cafe\u0301").withList(1), form("\u0645\u064E\u0628"), form("a\u200Cb"));
   }

   // names that Excel refuses, and names that it accepts only without the title
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void anEditIsImportedToATableWithAReservedName(boolean title) throws Exception {
      assertRoundTrip(Stream.of("Q1", "C5", "R1 Sales", "TRUE", "R", "R0C5", "Cost $")
                         .map(name -> title ? form(name).withList(1) : form(name).withoutTitle())
                         .toArray(FormTable[]::new));
   }

   @Test
   void aTableThatIsNotAFormHasValidNames() throws Exception {
      List<String> names = List.of("Table1", "My Table", "Q1", "Cost $");
      ViewsheetSandbox box = open(viewsheet(
         names.stream().map(name -> notForm(name)).toArray(FormTable[]::new)));
      Path file = export(box);
      assertExcelOpens(file);
      ImportXLSResult result = importFile(file, box);
      assertTrue(result.notFound().isEmpty(), result.notFound().toString());

      for(String name : names) {
         assertEquals(Outcome.NOT_A_FORM_TABLE, table(result, name).outcome());
      }
   }

   @ParameterizedTest
   @ValueSource(strings = { "Table1", "My Table", "A-B" })
   void aTableOfAnEmbeddedViewsheetIsImported(String name) throws Exception {
      Viewsheet vs = viewsheet();
      Viewsheet child = viewsheet(form(name).withList(1));
      child.createVSAssembly("Viewsheet1");
      vs.addAssembly(child);
      ViewsheetSandbox box = open(vs);
      Path file = export(box);

      assertExcelOpens(file);
      assertEdited(importFile(edit(file), box), box, "Viewsheet1." + name, 0);
   }

   @ParameterizedTest
   @ValueSource(strings = { "Table1", "My Table", "Q1" })
   void aFileSavedAsXlsIsImported(String name) throws Exception {
      ViewsheetSandbox box = open(viewsheet(form(name)));
      Path file = saveAsXls(edit(export(box)));
      assertEdited(importFile(file, box), box, name, 0);
   }

   // names that Excel accepted before must not change, other workbooks can link to them
   @ParameterizedTest
   @CsvSource({
      "Table1, true, Table1 Table1_Header Table1_1_1_TR Table11_DATA",
      "My Table, true, My____Table My____Table_Header My____Table_1_1_TR",
      "A-B, true, A_B A_B_Header A_B_1_1_TR",
      "Q1, false, Q1_Header Q1_1_1_TR Q11_DATA", "TRUE, false, TRUE_Header TRUE_1_1_TR",
      "R, false, R_Header R_1_1_TR", "ZZZ1, true, ZZZ1 ZZZ1_Header",
      "R1048577 x, true, R1048577____x", "C16385 x, true, C16385____x",
      "\u0E02\u0E32\u0E22, true, \u0E02\u0E32\u0E22 \u0E02\u0E32\u0E22_Header",
      "Sales\u0663, true, Sales\u0663 Sales\u0663_Header"
   })
   void aNameThatExcelAcceptsIsKept(String name, boolean title, String expected) throws Exception {
      FormTable table = expected.contains("_DATA") ? form(name).withList(1) : form(name);
      Set<String> names = names(export(open(viewsheet(title ? table : table.withoutTitle()))));

      for(String cell : expected.split(" ")) {
         assertTrue(names.contains(cell), cell + " is not in " + names);

         if(!cell.endsWith("_DATA")) {
            assertTrue(names.contains(cell + "_1"), "the backup of " + cell + " in " + names);
         }
      }
   }

   // --- several tables ---------------------------------------------------------------------

   @ParameterizedTest
   @ValueSource(strings = {
      "A-B|A_B|A?B", "A_B|A-B", "orders|Orders|Orders_1|Orders_Header", "Orders_Header|Orders_1|Orders",
      "Cost $|Cost #", "Q1|_Q1|_R1|R1", "A-B|A#B", "Q1|-Q1", "A-B_Header|A#B",
      // differ only in a mark
      "\u0E01\u0E34|\u0E01\u0E35",
      "X2023Regional_Quarterly_Revenue_Details|X2024Regional_Quarterly_Revenue_Details"
   })
   void eachTableGetsItsOwnRows(String names) throws Exception {
      assertRoundTrip(Stream.of(names.split("\\|")).map(name -> form(name).withList(1))
                         .toArray(FormTable[]::new));
   }

   // Orders_1_<row> of a plain table and Orders_<row>_<state> of a form table are the same name
   @ParameterizedTest
   @CsvSource({ "Orders, Orders_1, true", "Orders, Orders_1, false", "A-B, A_B_1, true",
                "A-B, A_B_1, false" })
   void aPlainTableDoesNotHaveTheRowNamesOfAFormTable(String form, String plain, boolean first)
      throws Exception
   {
      FormTable table = form(form);
      ViewsheetSandbox box = open(first ? viewsheet(table, notForm(plain)) :
                                     viewsheet(notForm(plain), table));
      Path file = export(box);
      assertExcelOpens(file);
      assertEdited(importFile(edit(file), box), box, form, first ? 0 : 1);
   }

   @Test
   void embeddedAndTopLevelTablesWithTheSameCellNamesAreKeptApart() throws Exception {
      Viewsheet vs = viewsheet(form("Viewsheet1_Table1"));
      Viewsheet child = viewsheet(form("Table1"));
      child.createVSAssembly("Viewsheet1");
      child.setPixelOffset(new Point(0, 400));
      vs.addAssembly(child);
      ViewsheetSandbox box = open(vs);
      Path file = export(box);

      assertExcelOpens(file);
      ImportXLSResult result = importFile(edit(file), box);
      assertEdited(result, box, "Viewsheet1_Table1", 0);
      assertEdited(result, box, "Viewsheet1.Table1", 0);
   }

   @Test
   void theListsOfTwoTablesHaveDifferentNames() throws Exception {
      assertRoundTrip(form("Sales").withColumns(12).withList(11), form("Sales1").withList(1));
   }

   @Test
   void aBookmarkIsNotWrittenOverTheBackup() throws Exception {
      FormTable[] tables = { form("Table1"), form("A-B").withList(1) };
      ViewsheetSandbox box = open(viewsheet(tables));
      Path file = export(box, open(viewsheet(tables)));
      assertExcelOpens(file);
      assertEdited(importFile(edit(file), box), box, tables);
   }

   // --- a table far to the right -----------------------------------------------------------

   // the left table has a grid column for each of its columns, and the gap is one more
   @ParameterizedTest
   @CsvSource({ "23, Y", "24, Z", "25, AA", "50, AZ", "51, BA", "76, BZ" })
   void aTableInAnyColumnIsExported(int columns, String letters) throws Exception {
      Viewsheet vs = viewsheet(notForm("Left").withColumns(columns), notForm("Right"));
      moveRightOf(vs, "Right", columns);
      Path file = export(open(vs));
      assertExcelOpens(file);

      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file))) {
         XSSFSheet sheet = book.getSheet(CURRENT_VIEW);
         CellReference title = reference(book, "Right");
         CellReference header = reference(book, "Right_Header");

         assertEquals(letters, CellReference.convertNumToColString(title.getCol()));
         assertEquals(letters, CellReference.convertNumToColString(header.getCol()));
         assertEquals("Name", text(sheet, header, 0));
         // a row can take more than one grid row, the name of a row is on it
         assertEquals("Apple1", cellText(sheet, reference(book, "Right_1_TR")));
         assertEquals("Cola1", cellText(sheet, reference(book, "Right_3_TR")));
         assertNotNull(book.getSheet(CURRENT_VIEW + ".Left"), "the data tab of the left table");
         assertNotNull(book.getSheet(CURRENT_VIEW + ".Right"), "the data tab of the right table");
      }
   }

   @ParameterizedTest
   @ValueSource(ints = { 23, 24, 25, 50, 51, 52, 76, 77 })
   void aFormTableInAnyColumnIsImported(int columns) throws Exception {
      Viewsheet vs = viewsheet(form("Left").withColumns(columns), form("Right").withList(1));
      moveRightOf(vs, "Right", columns);
      ViewsheetSandbox box = open(vs);
      Path file = export(box);

      assertExcelOpens(file);
      assertEdited(importFile(edit(file), box), box, "Right", 1);
   }

   // an export cuts a table at 200 columns, so several are needed
   @ParameterizedTest
   @CsvSource({ "97, ZZ", "98, AAA", "99, AAB" })
   void aFormTablePastColumnZYIsImported(int columns, String letters) throws Exception {
      FormTable[] tables = { notForm("Left").withColumns(200), notForm("Left2").withColumns(200),
                             notForm("Left3").withColumns(200), notForm("Left4").withColumns(columns),
                             form("Right").withList(1) };
      Viewsheet vs = viewsheet(tables);
      int x = 0;

      for(FormTable table : tables) {
         ((VSAssembly) vs.getAssembly(table.name())).setPixelOffset(new Point(x, 40));
         x += table.columns() * 100 + 50;
      }

      ViewsheetSandbox box = open(vs);
      Path file = export(box);
      assertExcelOpens(file);

      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file))) {
         assertEquals(letters, CellReference.convertNumToColString(
            reference(book, "Right_Header").getCol()));
      }

      assertEdited(importFile(edit(file), box), box, "Right", 4);
   }

   // each list has a column of its own in the data sheet
   @Test
   void theListsPastColumnYAreExported() throws Exception {
      FormTable[] tables = new FormTable[27];
      Arrays.setAll(tables, i -> form("Table" + (char) ('A' + i % 26) + i / 26).withList(1));
      Path file = export(open(viewsheet(tables)));
      assertExcelOpens(file);

      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file))) {
         List<String> lists = book.getAllNames().stream().filter(n -> n.getSheetIndex() < 0)
            .map(n -> n.getRefersToFormula().replaceAll(".*!", "")).toList();
         assertEquals(27, lists.size());
         assertTrue(lists.containsAll(List.of("$Y$2:$Y$3", "$Z$2:$Z$3", "$AA$2:$AA$3")),
                    lists.toString());
      }
   }

   // --- files of an older export -----------------------------------------------------------

   @ParameterizedTest
   @CsvSource({ "C5, _C5_, C5_", "TRUE, _TRUE, TRUE" })
   void aFileWithTheOldNamesIsStillImported(String name, String now, String old) throws Exception {
      FormTable table = "C5".equals(name) ? form(name).withoutTitle() : form(name);
      ViewsheetSandbox box = open(viewsheet(table));
      Path file = change(edit(export(box)), book -> {
         for(Name cell : List.copyOf(book.getAllNames())) {
            if(cell.getNameName().startsWith(now)) {
               cell.setNameName(old + cell.getNameName().substring(now.length()));
            }
         }
      });
      assertTrue(names(file).stream().noneMatch(n -> n.startsWith("_")), "premise");
      assertEdited(importFile(file, box), box, table);
   }

   @ParameterizedTest
   @CsvSource({ "A-B, A_B", "Viewsheet1-Table1, Viewsheet1_Table1", "orders, Orders", "Q1, _Q1",
                "Orders_Header, Orders" })
   void aFileOfOneTableIsNotImportedToAnother(String other, String name) throws Exception {
      Path file = edit(export(open(viewsheet(form(name)))));
      ViewsheetSandbox box = open(viewsheet(form(name), form(other)));
      ImportXLSResult result = importFile(file, box);

      assertEdited(result, box, name, 0);
      assertNotInFile(result, box, other, 1);
   }

   @Test
   void aFileOfOneTableIsNotImportedToAnEmbeddedTable() throws Exception {
      Path file = edit(export(open(viewsheet(form("Viewsheet1_Table1")))));
      Viewsheet vs = viewsheet(form("Viewsheet1_Table1"));
      Viewsheet child = viewsheet(form("Table1"));
      child.createVSAssembly("Viewsheet1");
      vs.addAssembly(child);
      ViewsheetSandbox box = open(vs);
      ImportXLSResult result = importFile(file, box);

      assertEdited(result, box, "Viewsheet1_Table1", 0);
      assertNotInFile(result, box, "Viewsheet1.Table1", 0);
   }

   // both names are changed, so an old file does not tell which of the two tables it has
   @ParameterizedTest
   @CsvSource({ "A#B, A-B", "A-B, A#B", "Sales - Cost, Sales & Cost", "-Q1, Q1",
                "A#B, A-B_Header", "A-B_Header, A#B" })
   void aFileOfOneOfTwoChangedNamesIsNotImported(String name, String other) throws Exception {
      Path file = edit(export(open(viewsheet(form(name)))));
      ViewsheetSandbox box = open(viewsheet(form(name), form(other)));
      ImportXLSResult result = importFile(file, box);

      assertNotInFile(result, box, name, 0);
      assertNotInFile(result, box, other, 1);
   }

   // A.Table_1 is not a form now, and gives up its own names because of the rows of A_Table
   @Test
   void aNameThatAnotherTableGivesUpIsNotUsed() throws Exception {
      FormTable embedded = form("Table_1");
      Viewsheet child = viewsheet(embedded);
      child.createVSAssembly("A");
      Viewsheet fileSheet = viewsheet();
      fileSheet.addAssembly(child);
      Path file = edit(export(open(fileSheet)));

      Viewsheet vs = viewsheet(form("A_Table"), form("A-Table_1"));
      Viewsheet plain = viewsheet(notForm("Table_1"));
      plain.createVSAssembly("A");
      vs.addAssembly(plain);
      ViewsheetSandbox box = open(vs);

      assertNotInFile(importFile(file, box), box, "A-Table_1", 1);
   }

   // the other table, or neither of them, has the name in a new export
   @ParameterizedTest
   @CsvSource({ "orders, Orders", "Q1, -Q1" })
   void theOldNameOfATableIsFoundWhenItsNameIsNowDifferent(String name, String other)
      throws Exception
   {
      Path file = edit(export(open(viewsheet(form(name)))));
      ViewsheetSandbox box = open(viewsheet(form(name), form(other)));
      ImportXLSResult result = importFile(file, box);

      assertEdited(result, box, name, 0);
      assertNotInFile(result, box, other, 1);
   }

   // the title of Orders_Header has the old name of the header of Orders
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void anOldFileOfTwoTablesIsStillImported(boolean below) throws Exception {
      Viewsheet vs = viewsheet(form("Orders"), form("Orders_Header"));

      if(!below) {
         ((VSAssembly) vs.getAssembly("Orders_Header")).setPixelOffset(new Point(400, 40));
      }

      ViewsheetSandbox box = open(vs);
      Path file = change(edit(export(box)), book -> {
         for(Name cell : List.copyOf(book.getAllNames())) {
            String name = cell.getNameName();
            String old = name.replaceAll("^Orders_Header_[0-9a-f]{5,8}", "Orders_Header");

            // the header of Orders and its backup had the first two names
            if(!old.equals(name)) {
               cell.setNameName(old.equals("Orders_Header") ? "Orders_Header_2" :
                                   old.equals("Orders_Header_1") ? "Orders_Header_3" : old);
            }
         }
      });
      assertTrue(names(file).contains("Orders_Header_Header"), "premise");
      ImportXLSResult result = importFile(file, box);

      assertEdited(result, box, "Orders", 0);
      assertEdited(result, box, "Orders_Header", 1);
   }

   // the export of a drop-down list failed before it wrote the backup
   @ParameterizedTest
   @ValueSource(strings = { "My Table", "A-B" })
   void rowsWithoutABackupAreNotAddedAgain(String name) throws Exception {
      ViewsheetSandbox box = open(viewsheet(form(name), form("Other")));
      Path file = change(edit(export(box)), book -> {
         String cells = "A-B".equals(name) ? "A_B" : "My____Table";
         book.getAllNames().stream().filter(n -> n.getNameName().startsWith(cells))
            .filter(n -> BACKUP.equals(n.getSheetName())).toList().forEach(book::removeName);
      });
      ImportXLSResult result = importFile(file, box);

      assertNotInFile(result, box, name, 0);
      assertEdited(result, box, "Other", 1);
   }

   @Test
   void rowsOfATableThatWasNotAFormAreNotAdded() throws Exception {
      Path file = edit(export(open(viewsheet(notForm("My Table"), form("Other")))));
      ViewsheetSandbox box = open(viewsheet(form("My Table"), form("Other")));
      ImportXLSResult result = importFile(file, box);

      assertNotInFile(result, box, "My Table", 0);
      assertEdited(result, box, "Other", 1);
   }

   @ParameterizedTest
   @CsvSource({ "Table1, Table1", "A-B, A_B" })
   void theRowsOfABookmarkInTheBackupAreNotDeletedRows(String name, String cells)
      throws Exception
   {
      FormTable table = form(name);
      ViewsheetSandbox box = open(viewsheet(table));
      Path file = change(edit(export(box)), book -> {
         for(Name cell : List.copyOf(book.getAllNames())) {
            if(cell.getNameName().matches(cells + "_\\d_\\d_TR_1")) {
               Name bookmark = book.createName();
               bookmark.setSheetIndex(cell.getSheetIndex());
               bookmark.setNameName(cell.getNameName().replaceAll("1$", "3"));
               bookmark.setRefersToFormula(cell.getRefersToFormula());
            }
         }
      });
      assertTrue(names(file).contains(cells + "_1_1_TR_3"), "premise");
      assertEdited(importFile(file, box), box, table);
   }

   // a row taller than a grid row of the sheet is merged over several grid rows (header, row)
   @ParameterizedTest
   @CsvSource({ "20, 20", "20, 40", "40, 20", "40, 40", "30, 25" })
   void aDeletedRowIsStillFound(int headerHeight, int rowHeight) throws Exception {
      ViewsheetSandbox box = open(viewsheet(form("My Table").withRowHeights(headerHeight, rowHeight)));
      Path file = change(export(box), book -> {
         Sheet sheet = book.getSheet(CURRENT_VIEW);
         Name name = book.getAllNames().stream()
            .filter(n -> n.getNameName().equals("My____Table_3_1_TR")).findFirst().orElseThrow();
         int row = new CellReference(name.getRefersToFormula()).getRow();
         sheet.getRow(row).forEach(cell -> cell.setCellValue(""));
         book.removeName(name);
      });

      assertEquals(new TableResult("My Table", Outcome.IMPORTED, 0, 0, 2, 1, 2),
                   table(importFile(file, box), "My Table"));
      assertEquals(List.of("Apple0", "Bread0"), rows(box, "My Table"));
   }

   // the import reads each row at the name of the row, so the name must be on the row's first grid row
   @ParameterizedTest
   @CsvSource({ "20, 20", "20, 40", "40, 20", "40, 40", "30, 25", "45, 61" })
   void theNameOfEachRowIsOnTheRow(int headerHeight, int rowHeight) throws Exception {
      Path file = export(open(viewsheet(form("My Table").withRowHeights(headerHeight, rowHeight))));

      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file))) {
         XSSFSheet sheet = book.getSheet(CURRENT_VIEW);
         assertEquals("Name", cellText(sheet, reference(book, "My____Table_Header")));
         List<String> rows = List.of("Apple0", "Bread0", "Cola0");

         for(int r = 1; r <= rows.size(); r++) {
            assertEquals(rows.get(r - 1),
                         cellText(sheet, reference(book, "My____Table_" + r + "_1_TR")), "row " + r);
         }
      }
   }

   // the state of a row is in its name, a row below a taller one must not take the state of another row
   @ParameterizedTest
   @CsvSource({ "20, 20", "20, 40", "40, 40", "30, 25" })
   void onlyTheRowChangedBeforeTheExportIsChanged(int headerHeight, int rowHeight) throws Exception {
      ViewsheetSandbox box = open(viewsheet(form("My Table").withRowHeights(headerHeight, rowHeight)));
      box.getFormTableLens("My Table").setObject(2, 0, "Bread0-EDIT");
      Path file = export(box);
      assertTrue(names(file).contains("My____Table_2_2_TR"), "premise: " + names(file));

      assertEquals(new TableResult("My Table", Outcome.IMPORTED, 0, 1, 2, 0, 3),
                   table(importFile(file, box), "My Table"));
      assertEquals(List.of("Apple0", "Bread0-EDIT", "Cola0"), rows(box, "My Table"));
   }

   // a row whose values are cleared keeps its name, and the row below must not take its state
   @Test
   void theRowBelowAClearedRowKeepsItsOwnState() throws Exception {
      ViewsheetSandbox box = open(viewsheet(form("My Table")));
      box.getFormTableLens("My Table").setObject(2, 0, "Bread0-EDIT");
      Path file = change(export(box), book -> {
         Sheet sheet = book.getSheet(CURRENT_VIEW);
         CellReference bread = reference(book, "My____Table_2_2_TR");
         sheet.getRow(bread.getRow()).forEach(cell -> cell.setCellValue(""));
      });

      assertEquals(new TableResult("My Table", Outcome.IMPORTED, 0, 0, 2, 1, 2),
                   table(importFile(file, box), "My Table"));
      assertEquals(List.of("Apple0", "Cola0"), rows(box, "My Table"));
   }

   // the list starts on the first row below the header, and the names of the empty rows below the
   // three rows stay in the table (the heights leave room for one empty row)
   @ParameterizedTest
   @CsvSource({ "20, 20", "40, 20", "40, 40" })
   void theListAndTheEmptyRowsStayInTheTable(int headerHeight, int rowHeight) throws Exception {
      FormTable spec = form("My Table").withList(1).withRowHeights(headerHeight, rowHeight);
      Path file = export(open(viewsheet(spec)));

      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file))) {
         XSSFSheet sheet = book.getSheet(CURRENT_VIEW);
         int firstRow = -1;

         for(Row row : sheet) {
            Cell cell = row.getCell(0);

            if(cell != null && cell.getCellType() == CellType.STRING &&
               "Apple0".equals(cell.getStringCellValue()))
            {
               firstRow = row.getRowNum();
            }
         }

         List<XSSFDataValidation> lists = sheet.getDataValidations();
         assertEquals(1, lists.size(), "premise");
         assertEquals(firstRow, lists.get(0).getRegions().getCellRangeAddress(0).getFirstRow());

         // the table is at y 40, a grid row is 20 px
         int end = (40 + 40 + headerHeight + 3 * rowHeight) / 20;
         Set<String> rows = new TreeSet<>();
         Pattern emptyRow = Pattern.compile("My____Table_([4-9]|\\d\\d+)_\\d_TR");

         for(Name name : book.getAllNames()) {
            if(emptyRow.matcher(name.getNameName()).matches() &&
               name.getRefersToFormula().startsWith("'" + CURRENT_VIEW + "'!"))
            {
               rows.add(name.getNameName());
               assertTrue(new CellReference(name.getRefersToFormula()).getRow() < end,
                          name.getNameName() + " -> " + name.getRefersToFormula());
            }
         }

         assertTrue(rows.contains("My____Table_4_3_TR"), "premise, an empty row is named: " + rows);
      }
   }

   // the tables are 200 px apart, and the import stops at the first empty row, so they must not touch
   @ParameterizedTest
   @CsvSource({ "20, 40", "40, 20", "30, 40", "30, 25" })
   void anEditIsImportedToATableWithTallRows(int headerHeight, int rowHeight) throws Exception {
      assertRoundTrip(form("My Table").withRowHeights(headerHeight, rowHeight),
                      form("Table1").withList(1).withRowHeights(headerHeight, rowHeight));
   }

   // an older export put the row names one grid row apart and has no marker, the import reads the
   // states of such a file as it did before (a file with rows of 20 px is the same in both)
   @ParameterizedTest
   @CsvSource({ "20, 40, false", "20, 40, true", "40, 20, false", "40, 20, true" })
   void anOlderFileWithTallRowsIsStillImported(int headerHeight, int rowHeight, boolean edited)
      throws Exception
   {
      ViewsheetSandbox box = open(viewsheet(form("My Table").withRowHeights(headerHeight, rowHeight)));

      if(edited) {
         box.getFormTableLens("My Table").setObject(2, 0, "Bread0-EDIT");
      }

      Path file = change(export(box), OfflineExcelImportTest::toOlderLayout);
      assertFalse(names(file).contains(PoiExcelVSUtil.ROW_NAMES_ON_ROWS), "premise");

      assertEquals(new TableResult("My Table", Outcome.IMPORTED, 0, edited ? 1 : 0, edited ? 2 : 3,
                                   0, 3),
                   table(importFile(file, box), "My Table"));
      assertEquals(List.of("Apple0", edited ? "Bread0-EDIT" : "Bread0", "Cola0"),
                   rows(box, "My Table"));
   }

   // --- checks -----------------------------------------------------------------------------

   private void assertRoundTrip(FormTable... tables) throws Exception {
      ViewsheetSandbox box = open(viewsheet(tables));
      Path file = export(box);
      assertExcelOpens(file);
      assertEdited(importFile(edit(file), box), box, tables);
   }

   private void assertEdited(ImportXLSResult result, ViewsheetSandbox box, FormTable... tables)
      throws Exception
   {
      for(int i = 0; i < tables.length; i++) {
         assertEdited(result, box, tables[i].name(), i);
      }
   }

   private void assertEdited(ImportXLSResult result, ViewsheetSandbox box, String name, int index)
      throws Exception
   {
      assertEquals(new TableResult(name, Outcome.IMPORTED, 0, 1, 2, 0, 3), table(result, name));
      assertFalse(result.notFound().contains(name));
      assertEquals(List.of("Apple" + index, "Bread" + index + "-EDIT", "Cola" + index),
                   rows(box, name));
   }

   private void assertNotInFile(ImportXLSResult result, ViewsheetSandbox box, String name,
                                int index) throws Exception
   {
      assertEquals(Outcome.NOT_IN_FILE, table(result, name).outcome());
      assertTrue(result.notFound().contains(name));
      assertEquals(List.of("Apple" + index, "Bread" + index, "Cola" + index), rows(box, name));
      assertFalse(box.getFormTableLens(name).isChanged());
   }

   private static List<String> rows(ViewsheetSandbox box, String name) throws Exception {
      FormTableLens lens = box.getFormTableLens(name);
      List<String> rows = new ArrayList<>();

      for(int r = 1; r < lens.getRowCount(); r++) {
         rows.add(String.valueOf(lens.getObject(r, 0)));
      }

      return rows;
   }

   private static TableResult table(ImportXLSResult result, String name) {
      return result.tables().stream().filter(t -> t.assembly().equals(name)).findFirst()
         .orElseThrow(() -> new AssertionError("no result for " + name + ": " + result));
   }

   /** The rules that Excel applies to a file, POI's own check of a name is weaker. */
   private static void assertExcelOpens(Path file) throws IOException {
      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file))) {
         Set<String> names = names(book);
         Set<String> scoped = new HashSet<>();
         Set<String> global = new HashSet<>();

         for(Name name : book.getAllNames()) {
            String text = name.getNameName();
            String formula = name.getRefersToFormula();
            assertTrue(formula != null && !formula.isEmpty(), text + " has no reference");
            assertTrue(isValidName(text), "'" + text + "' in " + names);
            assertTrue(scoped.add(name.getSheetIndex() + "!" + text.toLowerCase(Locale.ROOT)),
                       "duplicate " + text);

            if(name.getSheetIndex() < 0) {
               global.add(text);
            }
         }

         for(Sheet sheet : book) {
            ((XSSFSheet) sheet).validateMergedRegions();

            for(XSSFDataValidation validation : ((XSSFSheet) sheet).getDataValidations()) {
               String formula = validation.getValidationConstraint().getFormula1();
               assertTrue(global.remove(formula), "the list " + formula + " in " + names);
            }
         }

         assertTrue(global.isEmpty(), "unused lists " + global);
      }
   }

   /**
    * Move the row names of My Table to where an export before Bug #86471 put them: one grid row
    * apart from the header, with the names of empty rows down to the last grid row of the table,
    * and no marker.
    */
   private static void toOlderLayout(Workbook book) {
      book.getAllNames().stream()
         .filter(name -> name.getNameName().equals(PoiExcelVSUtil.ROW_NAMES_ON_ROWS)).toList()
         .forEach(book::removeName);
      Pattern rowName = Pattern.compile("My____Table_(\\d+)_\\d_TR(_1)?");

      for(String suffix : List.of("", "_1")) {
         String sheetName = suffix.isEmpty() ? CURRENT_VIEW : CURRENT_VIEW + "_Backup";
         CellReference header = reference(book, "My____Table_Header" + suffix);
         int lastRow = header.getRow();
         int lastIrow = 0;

         for(Name name : book.getAllNames()) {
            Matcher matcher = rowName.matcher(name.getNameName());

            if(matcher.matches() && suffix.equals(Objects.toString(matcher.group(2), ""))) {
               int irow = Integer.parseInt(matcher.group(1));
               lastRow = Math.max(lastRow, new CellReference(name.getRefersToFormula()).getRow());
               lastIrow = Math.max(lastIrow, irow);
               name.setRefersToFormula(new CellReference(sheetName, header.getRow() + irow,
                                                         header.getCol(), true, true)
                                          .formatAsString());
            }
         }

         for(int irow = lastIrow + 1; header.getRow() + irow <= lastRow; irow++) {
            Name name = book.createName();
            name.setSheetIndex(book.getSheetIndex(sheetName));
            name.setNameName("My____Table_" + irow + "_3_TR" + suffix);
            name.setRefersToFormula(new CellReference(sheetName, header.getRow() + irow,
                                                      header.getCol(), true, true)
                                       .formatAsString());
         }
      }
   }

   private static CellReference reference(Workbook book, String name) {
      return book.getAllNames().stream().filter(n -> n.getNameName().equals(name)).findFirst()
         .map(n -> new CellReference(n.getRefersToFormula()))
         .orElseThrow(() -> new AssertionError(name + " is not in " + names(book)));
   }

   private static String text(Sheet sheet, CellReference start, int row) {
      return sheet.getRow(start.getRow() + row).getCell(start.getCol()).getStringCellValue();
   }

   private static String cellText(Sheet sheet, CellReference ref) {
      Row row = sheet.getRow(ref.getRow());
      Cell cell = row == null ? null : row.getCell(ref.getCol());
      return cell == null ? "" : cell.getStringCellValue();
   }

   private static boolean isValidName(String name) {
      // Excel also accepts a period after the first character
      if(!name.matches("[\\p{L}_][\\p{L}\\p{N}_.]*") ||
         name.matches("(?i)R|C|RC|TRUE|FALSE|R\\d+C\\d+") ||
         CellReference.classifyCellReference(name, SpreadsheetVersion.EXCEL2007) ==
            CellReference.NameType.CELL)
      {
         return false;
      }

      Matcher start = Pattern.compile("(?i)(R|RC|C)(\\d+).*").matcher(name);

      if(!start.matches()) {
         return true;
      }

      long number = Long.parseLong(start.group(2));
      return number == 0 || number > ("R".equalsIgnoreCase(start.group(1)) ? 1048576 : 16384);
   }

   private static Set<String> names(Path file) throws IOException {
      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file))) {
         return names(book);
      }
   }

   private static Set<String> names(Workbook book) {
      Set<String> names = new TreeSet<>();
      book.getAllNames().forEach(name -> names.add(name.getNameName()));
      return names;
   }

   // --- export, edit, import ---------------------------------------------------------------

   private Path export(ViewsheetSandbox box, ViewsheetSandbox... bookmarks) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      ExcelExporter context = new ExcelExporter();
      context.setUp();
      OfflineExcelVSExporter exporter = new OfflineExcelVSExporter(context, out);
      exporter.setMatchLayout(false);
      exporter.export(box, CURRENT_VIEW, 0, null);

      for(int i = 0; i < bookmarks.length; i++) {
         exporter.export(bookmarks[i], "Bookmark" + i, i + 1, null);
      }

      exporter.write();
      return Files.write(Files.createTempFile(dir, "export", ".xlsx"), out.toByteArray());
   }

   private Path edit(Path file) throws IOException {
      return change(file, book -> {
         for(Row row : book.getSheet(CURRENT_VIEW)) {
            for(Cell cell : row) {
               if(cell.getCellType() == CellType.STRING &&
                  cell.getStringCellValue().startsWith("Bread"))
               {
                  cell.setCellValue(cell.getStringCellValue() + "-EDIT");
               }
            }
         }
      });
   }

   private Path change(Path file, Consumer<Workbook> action) throws IOException {
      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file))) {
         action.accept(book);
         return save(book, ".xlsx");
      }
   }

   private Path save(Workbook book, String suffix) throws IOException {
      Path file = Files.createTempFile(dir, "changed", suffix);

      try(OutputStream out = Files.newOutputStream(file)) {
         book.write(out);
      }

      return file;
   }

   /** Copies what the import reads: the cells, their names and the merged regions. */
   private Path saveAsXls(Path file) throws IOException {
      try(XSSFWorkbook book = new XSSFWorkbook(Files.newInputStream(file));
          HSSFWorkbook xls = new HSSFWorkbook())
      {
         for(Sheet sheet : book) {
            Sheet copy = xls.createSheet(sheet.getSheetName());
            sheet.getMergedRegions().forEach(copy::addMergedRegion);

            for(Row row : sheet) {
               Row copyRow = copy.createRow(row.getRowNum());

               for(Cell cell : row) {
                  Cell copyCell = copyRow.createCell(cell.getColumnIndex());

                  if(cell.getCellType() == CellType.STRING) {
                     copyCell.setCellValue(cell.getStringCellValue());
                  }
               }
            }
         }

         for(Name name : book.getAllNames()) {
            Name copy = xls.createName();
            copy.setSheetIndex(name.getSheetIndex());
            copy.setNameName(name.getNameName());
            copy.setRefersToFormula(name.getRefersToFormula());
         }

         return save(xls, ".xls");
      }
   }

   private ImportXLSResult importFile(Path file, ViewsheetSandbox box) throws Exception {
      String type = file.toString().endsWith(".xls") ? "xls" : "xlsx";
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      when(rvs.getViewsheet()).thenReturn(box.getViewsheet());
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(rvs.isRuntime()).thenReturn(true);

      Map<String, TableCheck> checks = new HashMap<>();
      service.inspect(file, type, rvs, ExcelOfflineFixture.catalog()).tables()
         .forEach(check -> checks.put(check.name(), check));
      ImportXLSResult result = service.importWorkbook(
         file, type, rvs, "", mock(CommandDispatcher.class), mock(CoreLifecycleService.class),
         ExcelOfflineFixture.catalog());

      // the check before an import says what the import does
      for(TableResult table : result.tables()) {
         TableCheck check = checks.get(table.assembly());
         assertEquals(table.outcome() != Outcome.NOT_IN_FILE, check.inFile(), check.toString());

         if(table.outcome() == Outcome.IMPORTED) {
            assertEquals(table.rowCount(), check.dataRows(), check.toString());
            assertEquals(table.added(), check.unbackedRows(), check.toString());
            assertFalse(check.columnCountDiffers(), check.toString());
         }
      }

      return result;
   }

   // --- the dashboard ----------------------------------------------------------------------

   /** The heights are in pixels: 20 is one grid row of the export, and the default. */
   private record FormTable(String name, boolean form, boolean title, int columns, int list,
                            int headerHeight, int rowHeight)
   {
      FormTable withoutTitle() {
         return new FormTable(name, form, false, columns, list, headerHeight, rowHeight);
      }

      FormTable withColumns(int columns) {
         return new FormTable(name, form, title, columns, list, headerHeight, rowHeight);
      }

      /** Give a column a drop-down list. */
      FormTable withList(int column) {
         return new FormTable(name, form, title, columns, column, headerHeight, rowHeight);
      }

      FormTable withRowHeights(int headerHeight, int rowHeight) {
         return new FormTable(name, form, title, columns, list, headerHeight, rowHeight);
      }
   }

   private static FormTable form(String name) {
      return new FormTable(name, true, true, 2, -1, 20, 20);
   }

   private static FormTable notForm(String name) {
      return new FormTable(name, false, true, 2, -1, 20, 20);
   }

   private ViewsheetSandbox open(Viewsheet vs) throws Exception {
      ViewsheetSandbox box = new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null,
                                                  false, vs.getEntry());
      boxes.add(box);
      box.processOnInit();
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
      return box;
   }

   /** Put a table to the right of the first one, which has the columns, with a gap. */
   private static void moveRightOf(Viewsheet vs, String name, int columns) {
      ((VSAssembly) vs.getAssembly(name)).setPixelOffset(new Point(columns * 100 + 50, 40));
   }

   /** Table i has the rows Apple{i}, Bread{i} and Cola{i}. */
   private static Viewsheet viewsheet(FormTable... tables) throws Exception {
      Viewsheet vs = new Viewsheet();
      Worksheet ws = new Worksheet();

      for(String field : List.of("ws", "originalWs")) {
         Field f = Viewsheet.class.getDeclaredField(field);
         f.setAccessible(true);
         f.set(vs, ws);
      }

      AssetEntry entry = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, "OfflineExcelImportTest", null,
         Organization.getDefaultOrganizationID());
      vs.setEntry(entry);
      vs.setRuntimeEntry(entry);

      for(int i = 0; i < tables.length; i++) {
         addTable(vs, ws, tables[i], i);
      }

      return vs;
   }

   private static void addTable(Viewsheet vs, Worksheet ws, FormTable spec, int index) {
      int columns = spec.columns();
      String[] types = new String[columns];
      Arrays.fill(types, XSchema.STRING);
      Object[][] data = new Object[4][columns];
      String[] rows = { "Name", "Apple" + index, "Bread" + index, "Cola" + index };

      for(int r = 0; r < data.length; r++) {
         for(int c = 0; c < columns; c++) {
            data[r][c] = c == 0 ? rows[r] : r == 0 ? "Column" + c : "Food";
         }
      }

      EmbeddedTableAssembly source = new EmbeddedTableAssembly(ws, "Source" + index);
      source.setEmbeddedData(new XEmbeddedTable(types, data));
      ws.addAssembly(source);

      TableVSAssembly table = new TableVSAssembly(vs, spec.name());
      TableVSAssemblyInfo info = (TableVSAssemblyInfo) table.getInfo();
      info.setFormValue(spec.form());
      info.setForm(spec.form());
      info.setTitleVisibleValue(spec.title());
      info.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, "Source" + index));
      ColumnSelection selection = new ColumnSelection();

      for(int c = 0; c < columns; c++) {
         ColumnRef column = new ColumnRef(new AttributeRef(null, String.valueOf(data[0][c])));
         column.setDataType(XSchema.STRING);
         FormRef ref = FormRef.toFormRef(column);

         if(c == spec.list()) {
            ListData list = new ListData();
            list.setLabels(new String[] { "Food", "Drink" });
            list.setValues(new Object[] { "Food", "Drink" });
            ComboBoxColumnOption option = new ComboBoxColumnOption(
               ListInputVSAssembly.EMBEDDED_SOURCE, XSchema.STRING, "Not in the list", true);
            option.setListData(list);
            ref.setOption(option);
         }

         selection.addAttribute(ref);
      }

      info.setColumnSelection(selection);
      if(spec.headerHeight() != 20) {
         info.setHeaderRowHeights(new int[] { spec.headerHeight() });
         info.setUserHeaderRowHeight(true);
      }

      if(spec.rowHeight() != 20) {
         info.setDataRowHeight(spec.rowHeight());
         info.setUserDataRowHeight(true);
      }

      table.setPixelOffset(new Point(0, 40 + index * 200));
      // the title, the header, the three rows and one row more: 120 for the default heights
      table.setPixelSize(new Dimension(columns * 100,
                                       40 + spec.headerHeight() + 3 * spec.rowHeight()));
      vs.addAssembly(table);
   }
}
