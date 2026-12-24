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
package inetsoft.report.io.viewsheet.excel;

import inetsoft.report.TableDataPath;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.RichTitleTable;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.report.io.viewsheet.AbstractVSExporter;
import inetsoft.report.io.viewsheet.VSExporter;
import inetsoft.report.io.viewsheet.VSTableDataHelper;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.uql.viewsheet.FileFormatInfo;
import inetsoft.util.Tool;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.*;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A table's rich title in an Excel sheet: a line of text for each title row in the merged title
 * cell, and the rest of the workbook as below a plain title of that height.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class TableRichTitleExcelTest {
   @BeforeEach
   void setUp() {
      source = chart.chart();
      sheet = chart.vs();
      sheet.removeAssembly(TitleRunScriptFixture.CHART);
   }

   @AfterEach
   void tearDown() {
      WorksheetService.ASSET_EXCEPTIONS.remove();
      Tool.getUserMessage();
   }

   // the author's height is a single grid row, so the lines need more than the stored height
   @ParameterizedTest
   @CsvSource({ "TABLE,true,false", "TABLE,false,true", "FORM,true,true", "FORM,false,false",
                "CROSSTAB,true,true", "CROSSTAB,false,false", "SPANNED,true,false",
                "SPANNED,false,true", "FREEHAND,true,true", "FREEHAND,false,false" })
   void everythingButTheTitleCellIsAPlainTitlesOfThoseRows(String kind, boolean match,
                                                          boolean shrink) throws Exception
   {
      TableDataVSAssemblyInfo info = add(kind, LINES);
      info.setShrinkValue(shrink);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(20);
      addTextBelow();

      if(match) {
         // rows of three grid rows, so the last one that fits leaves two for the title
         info.setUserDataRowHeight(true);
         info.setDataRowHeight(DATA_ROW);
      }

      // some of the heights end inside a spanned cell
      int[] heights = !match ? new int[] { 300 } :
         kind.equals("SPANNED") ? new int[] { 160, 220 } : new int[] { 160 };

      for(int height : heights) {
         info.setPixelSize(new Dimension(400, height));
         sheet.layout();
         XSSFWorkbook rich = export(match);
         XSSFSheet main = rich.getSheetAt(0);
         Cell title = title(main);
         CellRangeAddress range = merged(title);
         int rows = range.getLastRow() - range.getFirstRow() + 1;

         assertEquals(CellType.STRING, title.getCellType());
         assertEquals(String.join("\n", LINES), title.getStringCellValue());
         assertTrue(title.getCellStyle().getWrapText(), "each line on its own");
         assertTrue(rows >= 3, "a row for each line: " + rows);
         assertEquals(3, range.getFirstRow(), "the table's top");

         if(!shrink) {
            int width = titleWidth(rich);
            assertTrue(width > 390, "the lines were measured at the card's width: " + width);
         }

         if(kind.equals("SPANNED")) {
            assertTrue(main.getMergedRegions().stream().anyMatch(
               r -> r.getFirstRow() > range.getLastRow() && r.getLastRow() > r.getFirstRow()),
                       "premise: a cell over rows");
         }

         // the first row of the freehand table is empty
         if(!kind.equals("FREEHAND")) {
            assertNotEquals("", text(main, range.getLastRow() + 1, range.getFirstColumn()),
                            "the header follows");
         }

         XSSFWorkbook twin = plain(info, rows * 20, match);
         assertEquals(dump(twin, title), dump(rich, title), "height " + height);
         assertEquals(names(twin), names(rich));
      }
   }

   // Excel draws no padding, so the title cell of a shrunk table is as wide as its columns;
   // without widths of their own they fill the table with match layout, and the cell is the card
   @ParameterizedTest
   @CsvSource({ "TABLE,true,100 100 100,300", "TABLE,true,'',600", "TABLE,false,100 100 100,300",
                "FORM,false,100 100 100,300", "SPANNED,false,100 100,200",
                "SPANNED,false,400 400,800" })
   void aShrunkTablesTitleBreaksAtTheWidthOfItsCell(String kind, boolean match, String widths,
                                                   int cell) throws Exception
   {
      TableDataVSAssemblyInfo info = add(kind, "x");
      info.setShrinkValue(true);
      info.setPadding(new Insets(0, 40, 0, 40));
      checkBreaks(info, match, widths, cell);
   }

   // without Shrink a crosstab's or freehand table's cell is as wide as its columns too, and only
   // a visible last column fills the table
   @ParameterizedTest
   @CsvSource({ "SPANNED,true,300 0,300", "SPANNED,false,300 0,300", "FREEHAND,true,300 0,300",
                "FREEHAND,false,300 0,300", "TABLE,true,100 200 0,600", "FORM,false,100 200 0,600",
                "WIDE,true,200 0 100,600", "SPANNED,true,100 100,600",
                "SPANNED,false,400 400,800", "SPANNED,false,800 0,800" })
   void aTitleOverHiddenColumnsBreaksAtTheWidthOfItsCell(String kind, boolean match, String widths,
                                                        int cell) throws Exception
   {
      checkBreaks(add(kind, "x"), match, widths, cell);
   }

   // the longest line that fits the title cell gets one row, and a word more gets two
   private void checkBreaks(TableDataVSAssemblyInfo info, boolean match, String widths, int cell)
      throws Exception
   {
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(20);
      // an odd number of grid rows, as the rows of two leave one for the title
      info.setPixelSize(new Dimension(600, 320));
      addTextBelow();
      sheet.layout();
      VSTableLens lens = chart.box().getVSTableLens("Orders1", false);
      String[] columns = widths.isEmpty() ? new String[0] : widths.split(" ");
      assertTrue(columns.length == 0 || columns.length == lens.getColCount(),
                 "premise: columns " + lens.getColCount());

      for(int c = 0; c < columns.length; c++) {
         if(columns[c].equals("0") && info instanceof CrosstabVSAssemblyInfo crosstab) {
            crosstab.addHiddenColumn(c, lens);
         }
         else {
            info.setColumnWidthValue2(c, Integer.parseInt(columns[c]), lens);
         }
      }

      assertEquals(cell, titleWidth(export(match)), "premise: the title cell");
      java.awt.Font font = info.getRichTitleFormat().getFont();
      String fits = "of";

      while(fits.length() < 300 &&
         ExcelRichTitle.getRowCount(List.of(fits + " of"), font, cell, 20, 400) < 2)
      {
         fits += " of";
      }

      for(int rows = 1; rows < 3; rows++) {
         String line = rows == 1 ? fits : fits + " of";
         ((TextRun) info.getRichTitle().getRun("r0")).setValue(line);
         XSSFWorkbook book = export(match);
         Cell title = title(book.getSheetAt(0));

         assertEquals(line, title.getStringCellValue());
         assertEquals(cell, titleWidth(book));
         assertEquals(rows, merged(title).getLastRow() - merged(title).getFirstRow() + 1,
                      "cell of " + cell);
         // an expanded table keeps the same rows for its title above the text below
         assertEquals(dump(plain(info, rows * 20, match), title), dump(book, title));
      }
   }

   // 28 pixels are drawn as one grid row of 20, and the rows get what is left
   @ParameterizedTest
   @ValueSource(strings = { "TABLE", "CROSSTAB", "SPANNED", "FREEHAND" })
   void theRowsUseTheRoomBelowTheTitleRows(String kind) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, LINES[0]);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(28);

      for(boolean shrink : new boolean[] { false, true }) {
         info.setShrinkValue(shrink);
         Set<List<String>> all = new HashSet<>();

         for(int height : new int[] { 74, 134 }) {
            info.setPixelSize(new Dimension(400, height));
            sheet.layout();
            XSSFWorkbook rich = export(true);
            Cell title = title(rich.getSheetAt(0));
            List<String> rows = dump(rich, title);
            assertEquals(dump(plain(info, 20, true), title), rows,
                         "height " + height + " shrink " + shrink);
            all.add(rows);
         }

         assertEquals(2, all.size(), "premise: the height decides the rows, shrink " + shrink);
      }
   }

   @ParameterizedTest
   @CsvSource({ "TABLE,true", "TABLE,false", "CROSSTAB,true" })
   void aTallLaneKeepsItsRowsAndADarkTitleItsInk(String kind, boolean match) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, LINES[0]);
      info.setVizMark(VizMark.MODERN_DARK);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(130);
      XSSFWorkbook rich = export(match);
      Cell title = title(rich.getSheetAt(0));
      CellRangeAddress range = merged(title);

      assertEquals(LINES[0], title.getStringCellValue());
      assertEquals(7, range.getLastRow() - range.getFirstRow() + 1);
      assertTrue(title.getCellStyle().getWrapText(), "a long line may use the other rows");
      XSSFWorkbook twin = plain(info, 140, match);
      assertEquals(dump(twin, title), dump(rich, title));
   }

   @ParameterizedTest
   @CsvSource({ "TABLE,false", "TABLE,true", "FORM,false", "EMBEDDED,true", "CROSSTAB,false",
                "CROSSTAB,true", "SPANNED,false", "SPANNED,true", "FREEHAND,false",
                "FREEHAND,true" })
   void aLongTitleLeavesTheRowsOfAPlainTitle(String kind, boolean shrink) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, "x");
      info.setShrinkValue(shrink);

      for(int height : new int[] { 120, 200, 230, 300 }) {
         info.setPixelSize(new Dimension(300, height));
         sheet.layout();
         checkRows(info, 90, 190, 320);
      }
   }

   // the writer measures the rows after it set the column widths
   @ParameterizedTest
   @CsvSource({ "TABLE,false", "TABLE,true", "CROSSTAB,false", "SPANNED,false", "SPANNED,true",
                "FREEHAND,false" })
   void aLongTitleLeavesTheRowsOfWrappedCells(String kind, boolean shrink) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, "x");
      info.setShrinkValue(shrink);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(40);
      info.setUserHeaderRowHeight(true);
      info.setHeaderRowHeights(new int[] { 50 });
      info.setPixelSize(new Dimension(300, 200));
      sheet.layout();
      wrapCells(info);

      for(int height = 164; height <= 344; height += 20) {
         info.setPixelSize(new Dimension(300, height));
         sheet.layout();
         checkRows(info, 190);
      }
   }

   @ParameterizedTest
   @ValueSource(strings = { "TABLE", "CROSSTAB", "FREEHAND" })
   void aTallTitleLeavesTheRowsOfAPlainTitle(String kind) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, "x", LONG, LONG);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(90);
      info.setPixelSize(new Dimension(300, 200));
      sheet.layout();
      checkRows(info, 190);
   }

   private void checkRows(TableDataVSAssemblyInfo info, int... lengths) throws Exception {
      Dimension size = info.getPixelSize();
      ((TextRun) info.getRichTitle().getRun("r0")).setValue("x");
      List<String> expected =
         rows(plain(info, info.getDrawnTitleHeight(size.width, size.height), true));
      assertFalse(expected.isEmpty(), "premise: rows");

      for(int length : lengths) {
         ((TextRun) info.getRichTitle().getRun("r0")).setValue(LONG.substring(0, length));
         XSSFWorkbook book = export(true);
         String at = size.height + " high, " + length + " characters";
         assertTrue(title(book.getSheetAt(0)).getStringCellValue()
                       .startsWith(LONG.substring(0, length)), "the whole text is in the cell");
         assertEquals(expected, rows(book), at);
      }
   }

   @ParameterizedTest
   @EnumSource(value = RichTitleTable.class, names = { "TABLE", "CROSSTAB" })
   void aLongTitleLeavesTheRowsOfATableInAnEmbeddedDashboard(RichTitleTable kind) throws Exception {
      Viewsheet inner = new Viewsheet();
      ReflectionTestUtils.invokeMethod(inner, "setBaseWorksheet", sheet.getBaseWorksheet());
      inner.setEntry(sheet.getRuntimeEntry());
      inner.createVSAssembly("VS1");
      sheet.addAssembly(inner);
      inner.getVSAssemblyInfo().setPixelOffset(new Point(130, 70));
      ColumnSelection columns = (ColumnSelection) ((TableAssembly) sheet.getBaseWorksheet()
         .getAssembly(source.getTableName())).getColumnSelection(true).clone();
      TableDataVSAssembly table = kind.create(
         inner, "Orders1", new SourceInfo(SourceInfo.ASSET, null, source.getTableName()), columns);
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setVizMark(VizMark.MODERN_LIGHT);
      table.initDefaultFormat();
      info.setRichTitle(title("x"));
      info.setPixelOffset(new Point(25, 45));
      inner.addAssembly(table);
      assertEquals("VS1.Orders1", info.getAbsoluteName(), "premise");

      for(int height : new int[] { 120, 200 }) {
         info.setPixelSize(new Dimension(300, height));
         inner.layout();
         sheet.layout();
         checkRows(info, 190);
      }
   }

   @ParameterizedTest
   @CsvSource({ "TABLE,true", "CROSSTAB,true", "FREEHAND,true", "TABLE,false", "CROSSTAB,false" })
   void aLongTitleIsWholeWhereTheRowsLeaveRoom(String kind, boolean match) throws Exception {
      String text = LONG.substring(0, 190);
      TableDataVSAssemblyInfo info = add(kind, text);

      if(info instanceof TableVSAssemblyInfo table) {
         table.setMaxRows(match ? 2 : 20);
      }

      info.setPixelSize(new Dimension(300, 300));
      sheet.layout();
      Cell title = title(export(match).getSheetAt(0));
      CellRangeAddress range = merged(title);
      int rows = ExcelRichTitle.getRowCount(
         List.of(text), info.getRichTitleFormat().getFont(), 300, 20, 400);

      assertTrue(rows > 3, "premise: more than the lane, " + rows);
      assertEquals(rows, range.getLastRow() - range.getFirstRow() + 1);
      assertTrue(title.getCellStyle().getWrapText());
      assertEquals(VerticalAlignment.CENTER, title.getCellStyle().getVerticalAlignment());
   }

   @ParameterizedTest
   @ValueSource(ints = { 20, 32 })
   void aCutTitleShowsItsFirstLines(int lane) throws Exception {
      TableDataVSAssemblyInfo info = add("TABLE", LINES);
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(lane);
      info.setPixelSize(new Dimension(300, lane == 20 ? 140 : 120));
      sheet.layout();
      Cell cut = title(export(true).getSheetAt(0));
      CellRangeAddress range = merged(cut);

      assertEquals(lane == 20 ? 1 : 2, range.getLastRow() - range.getFirstRow() + 1);
      assertEquals(String.join("\n", LINES), cut.getStringCellValue());
      assertTrue(cut.getCellStyle().getWrapText());
      assertEquals(VerticalAlignment.TOP, cut.getCellStyle().getVerticalAlignment());

      info.setRichTitle(title(LINES[0]));
      Cell whole = title(export(true).getSheetAt(0));
      assertEquals(lane != 20, whole.getCellStyle().getWrapText());
      assertEquals(VerticalAlignment.CENTER, whole.getCellStyle().getVerticalAlignment());
      assertEquals(whole.getCellStyle().getAlignment(), cut.getCellStyle().getAlignment());
   }

   // the table is moved down by its free rows, so a title that took them would end below the tabs
   @ParameterizedTest
   @ValueSource(strings = { "TABLE", "CROSSTAB", "FREEHAND" })
   void aShrunkTableInBottomTabsEndsWhereAPlainTitlesDoes(String kind) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, LONG.substring(0, 190));
      info.setShrinkValue(true);
      info.setPixelSize(new Dimension(300, 300));

      if(info instanceof TableVSAssemblyInfo table) {
         table.setMaxRows(3);
      }

      TabVSAssembly tab = new TabVSAssembly(sheet, "Tab1");
      sheet.addAssembly(new TextVSAssembly(sheet, "Other"));
      tab.setAssemblies(new String[] { "Orders1", "Other" });
      TabVSAssemblyInfo tabs = (TabVSAssemblyInfo) tab.getInfo();
      tabs.setSelectedValue("Orders1");
      tabs.setBottomTabsValue(true);
      tabs.setPixelOffset(new Point(40, 360));
      tabs.setPixelSize(new Dimension(300, 20));
      sheet.addAssembly(tab);
      sheet.layout();
      assertTrue(VSTableDataHelper.isShrunkInBottomTabs(
         (TableDataVSAssembly) sheet.getAssembly("Orders1")), "premise");

      XSSFWorkbook plain = plain(info, info.getDrawnTitleHeight(300, 300), true);
      XSSFWorkbook rich = export(true);
      assertEquals(rows(plain), rows(rich));
      assertEquals(lastRow(plain), lastRow(rich));
      assertTrue(lastRow(plain) > 10, "premise: moved down, " + lastRow(plain));
   }

   @Test
   void aTitleIsAlwaysText() throws Exception {
      TextRun run = (TextRun) add("TABLE", "x").getRichTitle().getRun("r0");

      for(String text : new String[] { "1234", "00123", "=1+1", "+1", "@x",
                                       "=HYPERLINK(\"http://a\")", "<b>x</b>",
                                       "\u05e9\u05dc\u05d5\u05dd \u58f2\u4e0a\u9ad8" })
      {
         run.setValue(text.startsWith("=") ? "='" + text + "'" : text);

         for(boolean match : new boolean[] { true, false }) {
            Cell title = row(export(match).getSheetAt(0), 3);
            assertEquals(CellType.STRING, title.getCellType(), text);
            assertEquals(text, title.getStringCellValue());
         }
      }
   }

   @Test
   void aControlCharacterDoesNotBreakTheFile() throws Exception {
      add("TABLE", "='a' + String.fromCharCode(1) + 'b'");
      assertTrue(row(export(true).getSheetAt(0), 3).getStringCellValue().startsWith("a"));
   }

   @Test
   void theTitleIsReadOnceAndHasNoPicture() throws Exception {
      TableDataVSAssemblyInfo info = add("TABLE", LINES);
      info.getRichTitle().setAltTextValue("The author's sentence");
      XSSFWorkbook book = export(true);

      assertEquals(0, book.getAllPictures().size());
      assertNull(title(book.getSheetAt(0)).getCellComment());
      assertFalse(xml(book).contains("The author's sentence"));
   }

   @ParameterizedTest
   @ValueSource(strings = { "TABLE", "CROSSTAB" })
   void aSheetOfDataOnlyHasNoTitle(String kind) throws Exception {
      TableDataVSAssemblyInfo info = add(kind, LINES);
      only = true;
      XSSFWorkbook rich = export(true);
      assertEquals(dump(plain(info, 60, true), null), dump(rich, null));
      assertFalse(dump(rich, null).toString().contains(LINES[1]));
   }

   @Test
   void aHiddenOrClassicTitleHasNoLines() throws Exception {
      TableDataVSAssemblyInfo info = add("TABLE", LINES);
      info.setTitleVisibleValue(false);
      XSSFWorkbook hidden = export(true);
      assertFalse(dump(hidden, null).toString().contains(LINES[1]));

      info.setTitleVisibleValue(true);
      info.setVizMark(null);
      assertFalse(info.isRichTitleActive(), "premise");
      assertEquals(info.getTitle(), title(export(true).getSheetAt(0)).getStringCellValue());
   }

   @Test
   void aFullSheetStopsAsBelowAPlainTitle() throws Exception {
      TableDataVSAssemblyInfo info = add("TABLE", LINES);
      Cell title = title(export(false).getSheetAt(0));
      List<String> all = dump(export(false), title);
      String old = SreeEnv.getProperty("excel.sheet.maxrows");
      SreeEnv.setProperty("excel.sheet.maxrows", "7");

      try {
         List<String> rich = dump(export(false), title);
         assertNotEquals(all, rich, "premise: rows are missing");
         assertEquals(dump(plain(info, 60, false), title), rich);
      }
      finally {
         SreeEnv.setProperty("excel.sheet.maxrows", old);
      }
   }

   private TableDataVSAssemblyInfo add(String kind, String... lines) {
      RichTitleTable type = switch(kind) {
         case "FORM" -> RichTitleTable.TABLE;
         case "SPANNED", "WIDE" -> RichTitleTable.CROSSTAB;
         default -> RichTitleTable.valueOf(kind);
      };
      TableDataVSAssembly table = type.add(source, "Orders1", title(lines));
      TableDataVSAssemblyInfo info = table.getTableDataVSAssemblyInfo();
      info.setPixelOffset(new Point(40, 60));

      if(info instanceof TableVSAssemblyInfo plain) {
         plain.setMaxRows(20);
         plain.setFormValue(kind.equals("FORM"));
         plain.setForm(kind.equals("FORM"));
      }

      if(type == RichTitleTable.CROSSTAB && !kind.equals("CROSSTAB")) {
         ColumnSelection columns = ((TableAssembly) sheet.getBaseWorksheet()
            .getAssembly(source.getTableName())).getColumnSelection(true);
         DataRef[] headers = new DataRef[kind.equals("WIDE") ? 3 : 2];

         for(int i = 0; i < headers.length; i++) {
            String name = columns.getAttribute(i).getName();
            VSDimensionRef ref = new VSDimensionRef(new ColumnRef(new AttributeRef(null, name)));
            ref.setGroupColumnValue(name);
            headers[i] = ref;
         }

         ((CrosstabVSAssemblyInfo) info).getVSCrosstabInfo().setDesignRowHeaders(headers);
      }

      assertTrue(info.isRichTitleActive(), "premise");
      return info;
   }

   private void addTextBelow() {
      TextVSAssembly below = new TextVSAssembly(sheet, "Below");
      below.setTextValue("below the table");
      below.getVSAssemblyInfo().setPixelOffset(new Point(40, 420));
      sheet.addAssembly(below);
   }

   private static RichTitle title(String... lines) {
      RichTitle title = TitleRunScriptFixture.title(new TextRun("r0", lines[0]));

      for(int i = 1; i < lines.length; i++) {
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleRunScriptFixture.cell(title, i, 0, new TextRun("r" + i, lines[i]));
      }

      return title;
   }

   // a plain title without text, and the rich one back afterwards
   private XSSFWorkbook plain(TableDataVSAssemblyInfo info, int height, boolean match)
      throws Exception
   {
      RichTitle rich = info.getRichTitle();
      String text = info.getTitleValue();
      boolean user = info.isUserTitleHeight();
      int stored = info.getTitleHeightValue();
      info.setRichTitle(null);
      info.setTitleValue("");
      info.setUserTitleHeight(true);
      info.setTitleHeightValue(height);

      try {
         return export(match);
      }
      finally {
         info.setTitleValue(text);
         info.setUserTitleHeight(user);
         info.setTitleHeightValue(stored);
         info.setRichTitle(rich);
      }
   }

   private XSSFWorkbook export(boolean match) throws Exception {
      return new XSSFWorkbook(new ByteArrayInputStream(bytes(match)));
   }

   private byte[] bytes(boolean match) throws Exception {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      VSExporter exporter = AbstractVSExporter.getVSExporter(
         FileFormatInfo.EXPORT_TYPE_EXCEL, PortalThemesManager.getColorTheme(), out);
      assertInstanceOf(OfflineExcelVSExporter.class, exporter, "premise: the product's exporter");
      exporter.setMatchLayout(match);
      ((AbstractVSExporter) exporter).setOnlyDataComponents(only);
      exporter.export(chart.box(), "Current View", 0, null);
      exporter.write();
      return out.toByteArray();
   }

   private void wrapCells(TableDataVSAssemblyInfo info) throws Exception {
      VSTableLens lens = chart.box().getVSTableLens("Orders1", false);

      for(int c = 0; c < lens.getColCount(); c++) {
         info.setColumnWidthValue2(c, 40, lens);
      }

      for(int r = 0; r < Math.min(lens.getRowCount(), 12); r++) {
         for(int c = 0; c < lens.getColCount(); c++) {
            TableDataPath path = lens.getTableDataPath(r, c);

            if(path != null) {
               VSCompositeFormat format = info.getFormatInfo().getFormat(path, false).clone();
               format.getUserDefinedFormat().setWrappingValue(true);
               info.getFormatInfo().setFormat(path, format);
            }
         }
      }

      chart.box().resetDataMap("Orders1");
   }

   // the text of the rows of the first sheet, without the title and empty rows
   private static List<String> rows(XSSFWorkbook book) {
      List<String> all = new ArrayList<>();

      for(Row row : book.getSheetAt(0)) {
         StringBuilder text = new StringBuilder();

         for(Cell cell : row) {
            String value = FORMATTER.formatCellValue(cell);
            text.append(value.isBlank() || value.startsWith(TITLE_START) ||
                        value.startsWith("x\n") ? "" : value + "|");
         }

         if(!text.isEmpty()) {
            all.add(text.toString());
         }
      }

      return all;
   }

   private static int lastRow(XSSFWorkbook book) {
      int last = -1;

      for(Row row : book.getSheetAt(0)) {
         for(Cell cell : row) {
            if(!FORMATTER.formatCellValue(cell).isBlank()) {
               last = Math.max(last, merged(cell).getLastRow());
            }
         }
      }

      return last;
   }

   private static String xml(XSSFWorkbook book) throws Exception {
      StringBuilder all = new StringBuilder();

      for(var part : book.getPackage().getPartsByName(Pattern.compile("/xl/.*\\.xml"))) {
         try(var in = part.getInputStream()) {
            all.append(new String(in.readAllBytes(), StandardCharsets.UTF_8));
         }
      }

      return all.toString();
   }

   private static int titleWidth(XSSFWorkbook book) {
      XSSFSheet sheet = book.getSheetAt(0);
      CellRangeAddress range = merged(title(sheet));
      double width = 0;

      for(int c = range.getFirstColumn(); c <= range.getLastColumn(); c++) {
         width += sheet.getColumnWidthInPixels(c);
      }

      return (int) Math.round(width);
   }

   private static Cell title(Sheet sheet) {
      return row(sheet, 3);
   }

   // the first written cell of a row
   private static Cell row(Sheet sheet, int row) {
      for(Cell cell : sheet.getRow(row)) {
         if(cell.getCellType() != CellType.BLANK) {
            return cell;
         }
      }

      return fail("no cell in row " + row);
   }

   private static CellRangeAddress merged(Cell cell) {
      return cell.getSheet().getMergedRegions().stream().filter(r -> r.isInRange(cell)).findFirst()
         .orElse(new CellRangeAddress(cell.getRowIndex(), cell.getRowIndex(),
                                      cell.getColumnIndex(), cell.getColumnIndex()));
   }

   private static String text(Sheet sheet, int row, int col) {
      Row cells = sheet.getRow(row);
      Cell cell = cells == null ? null : cells.getCell(col);
      return cell == null ? "" : FORMATTER.formatCellValue(cell);
   }

   private static List<String> names(XSSFWorkbook book) {
      return book.getAllNames().stream().map(n -> n.getNameName() + " " + n.getRefersToFormula())
         .toList();
   }

   /**
    * Every sheet with its cells, merged cells, sizes and drawings.
    * @param title the title cell, whose text and wrap flag are left out in every sheet.
    */
   private static List<String> dump(XSSFWorkbook book, Cell title) {
      List<String> all = new ArrayList<>();

      for(Sheet each : book) {
         XSSFSheet sheet = (XSSFSheet) each;
         CellRangeAddress range = title == null ? null : merged(title);
         all.add("sheet " + sheet.getSheetName() + " " + book.isSheetHidden(book.getSheetIndex(sheet)));
         sheet.getMergedRegions().stream().map(CellRangeAddress::formatAsString).sorted()
            .forEach(all::add);

         for(Row row : sheet) {
            all.add("row " + row.getRowNum() + " " + row.getHeight());

            for(Cell cell : row) {
               XSSFCellStyle style = (XSSFCellStyle) cell.getCellStyle();
               XSSFFont font = style.getFont();
               boolean mine = range != null && range.isInRange(cell) &&
                  !sheet.getSheetName().contains(".");
               all.add(cell.getAddress() + " " + (mine ? "title" : cell.getCellType() + " " +
                  FORMATTER.formatCellValue(cell) + " " + style.getWrapText()) + " " +
                  style.getDataFormatString() + " " + color(style.getFillForegroundColorColor()) +
                  " " + color(font.getXSSFColor()) + " " + font.getFontName() + " " +
                  font.getFontHeight() + " " + font.getBold() + " " + style.getAlignment() + " " +
                  style.getVerticalAlignment() + " " + style.getBorderTop() + " " +
                  style.getBorderLeft() + " " + style.getBorderBottom() + " " +
                  style.getBorderRight());
            }
         }

         for(int c = 0; c < 40; c++) {
            all.add("column " + c + " " + sheet.getColumnWidth(c));
         }

         if(sheet.getDrawingPatriarch() != null) {
            for(XSSFShape shape : sheet.getDrawingPatriarch()) {
               all.add(shape.getClass().getSimpleName() + " " +
                       (shape.getAnchor() instanceof XSSFClientAnchor a ?
                       a.getFrom() + " " + a.getTo() : ""));
            }
         }
      }

      return all;
   }

   private static String color(XSSFColor color) {
      return color == null ? null : color.getARGBHex();
   }

   @RegisterExtension
   RuntimeViewsheetExtension viewer = TitleRunScriptFixture.open(true);
   private final TitleRunScriptFixture chart = new TitleRunScriptFixture(viewer);
   private ChartVSAssembly source;
   private Viewsheet sheet;
   private boolean only;

   private static final int DATA_ROW = 50;
   private static final String TITLE_START = "Revenue grew";
   private static final String LONG = TITLE_START +
      " 12.4% in Q3, driven by the East region, while the West fell short of plan. Orders rose " +
      "in every segment except Enterprise, where two renewals slipped into the next quarter. " +
      "Margin held at 31% and churn fell for the third quarter in a row, though the pipeline " +
      "for Q4 is thinner than it was a year ago at this point of the year";
   private static final String[] LINES = { "Quarterly", "Net revenue", "1234" };
   private static final DataFormatter FORMATTER = new DataFormatter(Locale.US);
}
