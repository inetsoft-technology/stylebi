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

import inetsoft.uql.XNode;
import inetsoft.uql.XQuery;
import inetsoft.uql.XTableNode;
import inetsoft.uql.path.XSelection;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.tabular.ColumnDefinition;
import inetsoft.uql.tabular.DataType;
import inetsoft.uql.text.TextOutput;
import inetsoft.uql.util.filereader.*;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

/**
 * Util support methods for ServerFiles
 */
@SuppressWarnings("unused")
public class OneDriveFileUtil {
   /**
    * Default Constructor.
    */
   public OneDriveFileUtil() {
   }

   /**
    * Read the excel file using XLS(X)FileReader
    *
    * @param file excel file to be read.
    * @return XTableNode
    */
   protected static XTableNode readExcel(File file, OneDriveQuery query,
      ColumnDefinition[] columnDef)
   {
      TextOutput toutput = new TextOutput();
      FileInputStream input;
      ExcelFileReader excelReader = null;
      XTableNode node = null;
      String sheet =
         query.getExcelSheet() == null ? "Sheet1" : query.getExcelSheet();
      boolean firstRow = query.isFirstRowHeader();

      try {
         if(firstRow) {
            ExcelFileInfo headerInfo = new ExcelFileInfo();
            headerInfo.setSheet(sheet);
            headerInfo.setStartRow(0);
            headerInfo.setEndRow(0);
            headerInfo.setStartColumn(0);
            headerInfo.setEndColumn(-1);
            toutput.setHeaderInfo(headerInfo);
         }

         ExcelFileInfo bodyInfo = new ExcelFileInfo();
         bodyInfo.setSheet(sheet);
         bodyInfo.setStartRow(firstRow ? 1 : 0);
         bodyInfo.setEndRow(-1);
         bodyInfo.setStartColumn(0);
         bodyInfo.setEndColumn(-1);
         toutput.setBodyInfo(bodyInfo);

         XTypeNode header = getExcelHeader(file, query.getPath(), query.getEncoding(),
            sheet, firstRow);

         // if couldn't read the header then skip this file
         if(header == null) {
            return null;
         }

         setupColumnTypes(query, toutput, columnDef, header);

         if(isXlsx(query.getPath())) {
            // use XLSXFileReader
            excelReader = ExcelFileSupport.getInstance().createXLSXReader();
         }
         else {
            // use XLSFileReader
            excelReader = ExcelFileSupport.getInstance().createXLSReader();
         }

         input = new FileInputStream(file);
         node = excelReader.read(input, "UTF8", null, toutput, -1,
            header.getChildCount(), query.isFirstRowHeader(),
            null, false);
      }
      catch(FileNotFoundException exc) {
         LOG.error("Failed to execute query. File Not Found", exc);
      }
      catch(Exception exc) {
         LOG.error("Failed to read excel file.", exc);
      }

      return node;
   }

   /**
    * Read text file using DelimitedFileReader
    *
    * @param file  text file to be read.
    * @param query OneDriveQuery
    * @return XTableNode
    */
   protected static XTableNode readText(File file, OneDriveQuery query,
      ColumnDefinition[] columnDef) throws Exception
   {
      XTableNode node = null;
      TextOutput toutput = new TextOutput();
      DelimitedFileInfo info = new DelimitedFileInfo();
      DelimitedFileReader filereader = new DelimitedFileReader();
      String delimiter;

      if(query.isTab()) {
         delimiter = "\t";
      }
      else {
         delimiter = query.getDelimiter();
      }

      String encoding = query.resolveEncoding();
      XTypeNode header = getTextHeader(file, query.getPath(), encoding,
         delimiter, query.isRemoveQuotation(), query.isFirstRowHeader());
      setupColumnTypes(query, toutput, columnDef, header);

      try {
         FileInputStream input = new FileInputStream(file);
         node = filereader.read(
            input, encoding, null, toutput, -1, header.getChildCount(),
            query.isFirstRowHeader(), delimiter, query.isRemoveQuotation());
         XSelection spec = toutput.getTableSpec();

         if(spec != null) {
            node = spec.select(node);
         }
      }
      catch(FileNotFoundException exc) {
         LOG.error("Failed to execute query. File Not Found", exc);
      }
      catch(Exception exc) {
         LOG.error("Failed to read text file.", exc);
      }

      return node;
   }

   /**
    * Helper method for generating file column definitions.
    *
    * @param query getting column definition.
    * @return array of column definitions.
    */
   protected static ColumnDefinition[] getColumnDefinition(XQuery query) {
      OneDriveQuery oneDriveQuery = (OneDriveQuery) query;

      if(oneDriveQuery.getPath() != null) {
         oneDriveQuery.loadFile();
      }

      File file = oneDriveQuery.getTempFile();

      if(file == null) {
         return null;
      }

      String delimiter = oneDriveQuery.isTab() ? "\t" : oneDriveQuery.getDelimiter();
      String encoding = oneDriveQuery.getEncoding() == null ? "UTF8" : oneDriveQuery
         .getEncoding();
      // text files read with the explicit encoding, else the one detected from the file
      String textEncoding = oneDriveQuery.resolveEncoding();
      ColumnDefinition[] columnDefinitions = null;
      String filePath = oneDriveQuery.getPath();
      XTypeNode node = null;

      // get header information
      if(isExcel(filePath)) {
         try {
            String sheet = oneDriveQuery.getExcelSheet();

            if(sheet == null) {
               sheet = oneDriveQuery.getExcelSheetNames()[0];
            }

            String error = getSheetError(file, filePath, sheet);

            if(error != null) {
               Tool.addUserMessage(error, ConfirmException.ERROR);
               return null;
            }

            node = getExcelHeader(file, oneDriveQuery.getPath(), encoding, sheet,
               oneDriveQuery.isFirstRowHeader());
         }
         catch(Exception exc) {
            LOG.error("Failed to retrieve excel column definitions.", exc);
         }
      }
      // text file could end with any suffix (e.g. tbl)
      else { // if(isText(filePath)) {
         try {
            node = getTypedTextHeader(file, oneDriveQuery.getPath(), textEncoding, delimiter,
               oneDriveQuery.isRemoveQuotation(), oneDriveQuery.isFirstRowHeader());
         }
         catch(Exception exc) {
            LOG.error("Failed to retrieve text column definitions.", exc);
         }
      }

      //populate column definitions with header information
      if(node != null && node.getChildCount() > 0) {
         if(oneDriveQuery.isUnpivotData()) {
            columnDefinitions = getUnpivotedDefinitions(oneDriveQuery, node);
         }
         else {
            columnDefinitions = new ColumnDefinition[node.getChildCount()];

            for(int i = 0; i < columnDefinitions.length; i++) {
               ColumnDefinition column = new ColumnDefinition();
               XTypeNode childNode = (XTypeNode) node.getChild(i);
               column.setType(DataType.fromType(childNode.getType()));
               column.setFormat(childNode.getFormat());
               column.setSelected(true);
               column.setName(oneDriveQuery.isFirstRowHeader() ? childNode
                  .getName() : "Column" + i);
               column.setAlias(column.getName());
               columnDefinitions[i] = column;
            }
         }
      }

      return columnDefinitions;
   }

   /**
    * Reads the header of a text file with the column types merged from up to
    * {@link DelimitedFileReader#TYPE_ROWS} data rows. The query dialog reloads the column
    * definitions on every open and refresh (through {@link OneDriveQuery#setExcelSheet}), so the
    * header typed for the same file content and settings is kept and reused instead of reading
    * the rows again.
    */
   static XTypeNode getTypedTextHeader(File file, String path, String encoding,
      String delimiter, boolean removeQuote, boolean firstRow)
   {
      String key = getTextHeaderKey(file, path, encoding, delimiter, removeQuote, firstRow);
      XTypeNode header = key == null ? null : TYPED_TEXT_HEADERS.get(key);

      if(header == null) {
         header = getTextHeader(file, path, encoding, delimiter, removeQuote, firstRow,
                                DelimitedFileReader.TYPE_ROWS);

         if(key != null && header != null) {
            TYPED_TEXT_HEADERS.put(key, header);
         }
      }

      return header;
   }

   /**
    * Gets the key of a typed text header: the read settings and a digest of the file content.
    */
   private static String getTextHeaderKey(File file, String path, String encoding,
      String delimiter, boolean removeQuote, boolean firstRow)
   {
      try(InputStream input = new FileInputStream(file)) {
         MessageDigest digest = MessageDigest.getInstance("SHA-256");
         byte[] buf = new byte[65536];
         int len;

         while((len = input.read(buf)) > 0) {
            digest.update(buf, 0, len);
         }

         return String.join("|", hasExtension(path, ".csv") ? "csv" : "txt",
                            encoding, delimiter, String.valueOf(removeQuote),
                            String.valueOf(firstRow), HexFormat.of().formatHex(digest.digest()));
      }
      catch(Exception ex) {
         LOG.debug("Failed to read the text file digest", ex);
         return null;
      }
   }

   /**
    * Reads the header of a text file. The column types are taken from the first data row only,
    * which is enough where only the column names and count are used.
    */
   protected static XTypeNode getTextHeader(File file, String path, String encoding,
      String delimiter, boolean removeQuote, boolean firstRow)
   {
      return getTextHeader(file, path, encoding, delimiter, removeQuote, firstRow, 1);
   }

   /**
    * Reads the header of a text file, with the column types merged from up to
    * <tt>typeRows</tt> data rows.
    */
   protected static XTypeNode getTextHeader(File file, String path, String encoding,
      String delimiter, boolean removeQuote, boolean firstRow, int typeRows)
   {
      TextOutput toutput = new TextOutput();

      if(firstRow) {
         DelimitedFileInfo headerFileInfo = new DelimitedFileInfo();
         headerFileInfo.setDelimiter(delimiter);
         headerFileInfo.setRemoveQuotation(removeQuote);
         toutput.setHeaderInfo(headerFileInfo);
      }

      DelimitedFileInfo bodyFileInfo = new DelimitedFileInfo();
      bodyFileInfo.setDelimiter(delimiter);
      bodyFileInfo.setRemoveQuotation(removeQuote);
      toutput.setBodyInfo(bodyFileInfo);

      DelimitedFileReader filereader = new DelimitedFileReader();
      FileInputStream input = null;
      XTypeNode header = null;

      try {
         input = new FileInputStream(file);

         if(hasExtension(path, ".csv")) {
            header = filereader.importHeader(input, encoding, toutput, true, false, typeRows);
         }
         else {
            header = filereader.importHeader(input, encoding, toutput, false, true, typeRows);
         }
      }
      catch(Exception ex) {
         LOG.warn("Failed to read the text header", ex);
      }
      finally {
         try {
            input.close();
         }
         catch(IOException ex) {
            LOG.warn("Failed to close file", ex);
         }
      }

      return header;
   }

   protected static XTypeNode getExcelHeader(File file, String filepath, String encoding,
      String sheet, boolean firstRow)
   {
      ExcelFileReader fr;

      if(isXlsx(filepath)) {
         fr = ExcelFileSupport.getInstance().createXLSXReader();
      }
      else {
         fr = ExcelFileSupport.getInstance().createXLSReader();
      }

      TextOutput toutput = new TextOutput();

      if(firstRow) {
         ExcelFileInfo headerInfo = new ExcelFileInfo();
         headerInfo.setSheet(sheet);
         headerInfo.setStartRow(0);
         headerInfo.setEndRow(0);
         headerInfo.setStartColumn(0);
         headerInfo.setEndColumn(-1);
         toutput.setHeaderInfo(headerInfo);
      }

      ExcelFileInfo bodyInfo = new ExcelFileInfo();
      bodyInfo.setSheet(sheet);
      bodyInfo.setStartRow(firstRow ? 1 : 0);
      bodyInfo.setEndRow(-1);
      bodyInfo.setStartColumn(0);
      bodyInfo.setEndColumn(-1);
      toutput.setBodyInfo(bodyInfo);

      FileInputStream input = null;
      XTypeNode header = null;

      try {
         input = new FileInputStream(file);
         header = fr.importHeader(input, encoding, toutput, 0, -1);
      }
      catch(Exception ex) {
         LOG.warn("Failed to read excel header", ex);
      }
      finally {
         try {
            input.close();
         }
         catch(IOException ex) {
            LOG.warn("Failed to close file", ex);
         }
      }

      return header;
   }

   /**
    * Reads the names of the sheets of a downloaded workbook.
    */
   static String[] readSheetNames(File file, String path) throws Exception {
      ExcelFileReader reader = isXlsx(path) ?
         ExcelFileSupport.getInstance().createXLSXReader() :
         ExcelFileSupport.getInstance().createXLSReader();

      try(InputStream input = new FileInputStream(file)) {
         return reader.getSheetNames(input);
      }
   }

   /**
    * Gets the message that says why a sheet of a downloaded workbook can't be read.
    *
    * @return the message, or <tt>null</tt> if the sheet can be read.
    */
   static String getSheetError(File file, String path, String sheet) {
      String[] sheets;

      try {
         sheets = readSheetNames(file, path);
      }
      catch(Exception ex) {
         LOG.warn("Failed to read the sheet names of {}", path, ex);
         return getUnreadableError(path);
      }

      // the .xlsx reader takes a blank name as the first sheet
      if(isXlsx(path) && (sheet == null || sheet.isBlank()) ||
         Arrays.asList(sheets).contains(sheet))
      {
         return null;
      }

      return getMessage("error.sheet.notFound", sheet, path);
   }

   static String getUnreadableError(String path) {
      return getMessage("error.file.unreadable", path);
   }

   private static String getMessage(String key, Object... args) {
      ResourceBundle bundle = ResourceBundle.getBundle("inetsoft.uql.onedrive.Bundle");
      return MessageFormat.format(bundle.getString(key), args);
   }

   /**
    * Names a workbook that has more than one sheet and the sheets it has. Shared by every refusal
    * of such a workbook so they all say the same thing.
    */
   static String describeMultiSheetWorkbook(String dataSourceName, String target,
                                            String[] sheets)
   {
      return "Data source '" + dataSourceName + "' target '" + target +
         "' is a workbook with " + sheets.length + " sheets (" +
         String.join(", ", sheets) + ")";
   }

   public static boolean isText(String filePath) {
      return hasExtension(filePath, ".csv") || hasExtension(filePath, ".txt");
   }

   public static boolean isExcel(String filePath) {
      return isXlsx(filePath) || hasExtension(filePath, ".xls");
   }

   /**
    * Check if the file is an Excel 2007+ (.xlsx) workbook.
    */
   public static boolean isXlsx(String filePath) {
      return hasExtension(filePath, ".xlsx");
   }

   /**
    * Check the file extension, ignoring its case (e.g. SUMMARY.XLSX is an .xlsx file).
    *
    * @param filePath  the file path.
    * @param extension the lower-case extension, including the dot.
    */
   private static boolean hasExtension(String filePath, String extension) {
      return filePath.toLowerCase(Locale.ROOT).endsWith(extension);
   }

   /**
    * If query is unpivoted, alter column definitions to reflect this.
    *
    * @param node header information.
    * @return Column Definitions.
    */
   private static ColumnDefinition[] getUnpivotedDefinitions(XQuery xquery,
      XTypeNode node)
   {
      OneDriveQuery query = (OneDriveQuery) xquery;
      int definitionSize = Math.max(1, Math
         .min(node.getChildCount() - 1, query.getHeaderColumnCount()));

      ColumnDefinition[] columnDefinitions = new ColumnDefinition[definitionSize + 2];

      for(int i = 0; i < definitionSize; i++) {
         ColumnDefinition column = new ColumnDefinition();
         XTypeNode childNode = (XTypeNode) node.getChild(i);
         column.setType(DataType.fromType(childNode.getType()));
         column.setFormat(childNode.getFormat());
         column.setSelected(true);
         column.setAlias(childNode.getName());
         column.setName(childNode.getName());
         columnDefinitions[i] = column;
      }

      columnDefinitions[definitionSize] = new ColumnDefinition();
      columnDefinitions[definitionSize].setName("Dimension");
      columnDefinitions[definitionSize].setAlias("Dimension");
      columnDefinitions[definitionSize].setType(DataType.STRING);
      columnDefinitions[definitionSize].setSelected(true);

      columnDefinitions[definitionSize + 1] = new ColumnDefinition();
      columnDefinitions[definitionSize + 1].setName("Measure");
      columnDefinitions[definitionSize + 1].setAlias("Measure");
      columnDefinitions[definitionSize + 1].setType(DataType.STRING);
      columnDefinitions[definitionSize + 1].setSelected(true);

      return columnDefinitions;
   }

   private static void setupColumnTypes(OneDriveQuery query, TextOutput tout,
      ColumnDefinition[] columns, XTypeNode header)
   {
      XSelection spec = new XSelection();
      List<Integer> selList = new ArrayList<>();
      int headerColumnCount = Math.max(1, Math.min(query.getHeaderColumnCount(),
         header.getChildCount() - 1));

      for(int i = 0; i < header.getChildCount(); i++) {
         ColumnDefinition column;

         if(query.isUnpivotData() && i >= headerColumnCount) {
            column = columns[columns.length - 1];
         }
         else {
            if(i < columns.length) {
               column = columns[i];
            }
            else {
               break;
            }
         }

         XNode child = header.getChild(i);
         String name = "column" + i;
         String alias = column.getAlias() == null || column.getAlias()
            .isEmpty() ? column.getName() : column.getAlias();
         spec.addColumn(name);
         spec.setAlias(i, alias);
         spec.setConversion(name, column.getType().type(), column.getFormat());
         spec.setFormatFixed(name, true);

         if(column.isSelected()) {
            selList.add(i);
         }
      }

      int[] sel = new int[selList.size()];

      for(int i = 0; i < sel.length; i++) {
         sel[i] = selList.get(i);
      }

      tout.setTableSpec(spec);
      tout.setSelectedCols(sel);
   }

   public enum FileType {
      TEXT, EXCEL
   }

   // typed text headers by getTextHeaderKey, the most recently used ones
   private static final Map<String, XTypeNode> TYPED_TEXT_HEADERS =
      Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
         @Override
         protected boolean removeEldestEntry(Map.Entry<String, XTypeNode> eldest) {
            return size() > 16;
         }
      });
   private static final Logger LOG = LoggerFactory.getLogger(OneDriveRuntime.class.getName());
}
