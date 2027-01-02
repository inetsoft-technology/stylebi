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
package inetsoft.uql.serverfile;

import inetsoft.uql.*;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.table.*;
import inetsoft.uql.tabular.*;
import inetsoft.uql.util.filereader.ExcelFileSupport;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Runtime support for local data files.
 */
public class ServerFileRuntime extends TabularRuntime implements TabularCatalogProvider {
   @Override
   public TabularCatalog listDatasets(TabularDataSource<?> dataSource) throws Exception {
      return ServerFileCatalogCache.catalog((ServerFileDataSource) dataSource);
   }

   @Override
   public TabularDatasetSchema describeDataset(TabularDataSource<?> dataSource, String datasetId)
      throws Exception
   {
      return ServerFileCatalog.describeDataset((ServerFileDataSource) dataSource, datasetId);
   }

   @Override
   public TabularDatasetSchema describeDataset(TabularDataSource<?> dataSource, String datasetId,
                                               java.util.Map<String, String> options)
      throws Exception
   {
      return ServerFileCatalog.describeDataset((ServerFileDataSource) dataSource, datasetId,
                                               options);
   }

   public XTableNode runQuery(TabularQuery query, VariableTable params) {
      ServerFileQuery sfQuery = (ServerFileQuery) query;
      File dataFile = sfQuery.getFileFolder();

      // Bug #64331, no file is set, or its path is not under the root folder of the data source
      if(dataFile == null) {
         throw new MessageException(Catalog.getCatalog().getString(
            "data.file.queryPathOutsideRoot", sfQuery.getName()));
      }

      List<File> files;
      boolean isScheduler = false;
      try{
         isScheduler = Boolean.TRUE.equals(params.get("__is_scheduler__"));
      }
      catch (Exception ex) {
         LOG.warn("Cannot check Sceduler: "+ex);
      }
      if(isScheduler && !dataFile.exists()) {
            throw new RuntimeException("Error Accessing Data File, Failing Scheduled Action");
      }

      if(dataFile.isDirectory()) {
         files = ServerFileUtil.getFileList(dataFile, null);
      }
      else {
         files = new ArrayList<>();
         files.add(dataFile);
      }

      // Bug #86297, with Unpivot Data the header is read up front, so report a missing or
      // unopenable file here, before the column load below reads it
      File first = null;

      if(sfQuery.isUnpivotData()) {
         if(!dataFile.exists()) {
            throw new MessageException(Catalog.getCatalog().getString(
               "data.file.notFound", dataFile.getName()));
         }

         first = ServerFileUtil.getFirstFile(dataFile);

         // an unopenable first file fails the query instead of giving a table without rows
         if(first != null && !canOpen(first)) {
            throw notReadable(first);
         }
      }

      // the lazy column load sets a missing sheet to the first sheet of the first workbook, so
      // resolve the sheet after it, as the data read does
      sfQuery.getColumns();
      String sheet = sfQuery.getExcelSheet() == null ? "Sheet1" : sfQuery.getExcelSheet();
      String[] originalHeaders = null;

      if(sfQuery.isUnpivotData()) {
         XTypeNode header = first == null ? null : readHeader(first, sfQuery, sheet);
         File unopened = null;

         // Bug #85994, a folder file without the sheet is skipped when the data is read, so
         // take the header from the first file that has one
         for(int i = 0; header == null && i < files.size(); i++) {
            File file = files.get(i);

            if(!file.equals(first)) {
               if(canOpen(file)) {
                  header = readHeader(file, sfQuery, sheet);
               }
               else if(ServerFileUtil.isExcel(file.getAbsolutePath())) {
                  unopened = file;
               }
               else {
                  // the data read stops at an unopenable text file, and no file before it
                  // has a header, so the query would give no row and no error
                  throw notReadable(file);
               }
            }
         }

         if(header == null && unopened != null) {
            throw notReadable(unopened);
         }

         // no file has a header (e.g. an empty folder), so no row is unpivoted
         originalHeaders = new String[header == null ? 0 : header.getChildCount()];

         for(int i = 0; i < originalHeaders.length; i++) {
            originalHeaders[i] = header.getChild(i).getName();
         }
      }

      ServerFileTableNode node = new ServerFileTableNode(files, sfQuery, originalHeaders);

      // Bug #85994, a sheet that no file of the query has gives an error, not a table with
      // only the header row. The first rows are read here instead of on the first next(), and
      // the sheet names are read only when no file gave a row, so a query with data reads
      // nothing more.
      if(!node.next() && isSheetMissing(files, sheet)) {
         node.close();
         throw new MessageException(Catalog.getCatalog().getString(
            "data.file.sheetNotFound", sheet, dataFile.getName()));
      }

      node.rewind();
      return node;
   }

   /**
    * Reads the header of a data file, or returns null if it can't be read or has no column.
    */
   private static XTypeNode readHeader(File file, ServerFileQuery sfQuery, String sheet) {
      // Bug #86297, an empty text file gives a header with one unnamed column
      if(file.length() == 0) {
         return null;
      }

      XTypeNode header;

      if(ServerFileUtil.isExcel(file.getAbsolutePath())) {
         header = ServerFileUtil.getExcelHeader(file, sfQuery.getEncoding(), sheet,
            sfQuery.isFirstRowHeader());
      }
      else {
         String delimiter = sfQuery.isTab() ? "\t" : sfQuery.getDelimiter();
         header = ServerFileUtil.getTextHeader(file, sfQuery.resolveEncoding(), delimiter,
            sfQuery.isRemoveQuotation(), sfQuery.isFirstRowHeader());
      }

      // Bug #86297, a header-only sheet gives a header without columns
      return header == null || header.getChildCount() == 0 ? null : header;
   }

   /**
    * Checks if the file can be opened for reading. File.canRead() ignores the ACL on Windows,
    * so the file is opened.
    */
   private static boolean canOpen(File file) {
      try(InputStream ignore = new FileInputStream(file)) {
         return true;
      }
      catch(IOException ex) {
         LOG.warn("Failed to open file {}", file, ex);
         return false;
      }
   }

   private static MessageException notReadable(File file) {
      return new MessageException(Catalog.getCatalog().getString(
         "data.file.notReadable", file.getName()));
   }

   /**
    * Checks if no file of the query can give data because the sheet is missing: every file is
    * an Excel workbook without the sheet. A text file, a workbook with the sheet, or a workbook
    * whose sheet names can't be read keeps the query running as before, and so does an empty
    * file list.
    */
   private static boolean isSheetMissing(List<File> files, String sheet) {
      if(files.isEmpty() || sheet.isBlank()) {
         return false;
      }

      for(File file : files) {
         if(!ServerFileUtil.isExcel(file.getAbsolutePath())) {
            return false;
         }

         try {
            String[] sheets = ExcelFileSupport.getInstance().getSheetNames(file);

            if(sheets == null || Arrays.asList(sheets).contains(sheet)) {
               return false;
            }
         }
         catch(Exception ex) {
            LOG.debug("Failed to read the sheet names of {}", file, ex);
            return false;
         }
      }

      return true;
   }

   @Override
   public void testDataSource(TabularDataSource ds, VariableTable params)
      throws Exception
   {
      ServerFileDataSource source = (ServerFileDataSource) ds;

      if(!source.getFile().exists()) {
         throw new FileNotFoundException();
      }
   }

   private final class ServerFileTableNode extends XTableNode {
      public ServerFileTableNode(List<File> files, ServerFileQuery sfQuery,
         String[] originalHeaders)
      {
         this.files = files;
         this.sfQuery = sfQuery;
         this.columnDefAll = sfQuery.getColumns();
         this.columnDefSelected = new ArrayList<>();

         for(int i = 0; i < columnDefAll.length; i++) {
            if(columnDefAll[i].isSelected()) {
               columnDefSelected.add(columnDefAll[i]);
            }
         }

         this.columns = columnDefSelected.size();
         this.isUnpivot = sfQuery.isUnpivotData();
         this.fileIndex = 0;
         this.table = new XSwappableTable();
         //headers columns cant be greater than column count - 1
         this.headers = new String[columns];
         this.firstRowHeader = sfQuery.isFirstRowHeader();
         this.originalHeaders = originalHeaders;

         if(isUnpivot) {
            this.headerColumnCount = Math.max(1, Math.min(sfQuery.getHeaderColumnCount(),
               originalHeaders.length - 1));
         }

         this.creators = new XTableColumnCreator[columns];

         for(int i = 0; i < creators.length; i++) {
            creators[i] = XObjectColumn.getCreator(columnDefSelected.get(i).getType().type());
            creators[i].setDynamic(false);
         }

         this.table.init(creators);

         //set column headers for any blank values
         for(int i = 0; i < columns; i++) {
            String cdAlias = columnDefSelected.get(i).getAlias();
            this.headers[i] = cdAlias == null || cdAlias.isEmpty() ?
               columnDefSelected.get(i).getName() : cdAlias;

            if(this.headers[i] == null) {
               this.headers[i] = "";
            }
         }

         this.table.addRow(this.headers);
      }

      /**
       * Disposes of the resources held by this node.
       *
       * @param disposeTable <tt>true</tt> to dispose of the data table.
       */
      private void dispose(boolean disposeTable) {
         lock.lock();

         try {

            if(!table.isCompleted()) {
               table.complete();
            }

            if(disposeTable) {
               if(!table.isDisposed()) {
                  table.dispose();
               }
            }
         }
         finally {
            lock.unlock();
         }
      }

      /**
       * Get a column creator.
       */
      @Override
      public XTableColumnCreator getColumnCreator(int col) {
         return creators[col];
      }

      /**
       * Get the column creators.
       */
      @Override
      public XTableColumnCreator[] getColumnCreators() {
         return creators;
      }

      /**
       * {@inheritDoc}
       */
      @Override
      public void cancel() {
         cancelled = true;
         dispose(true);
         super.cancel();
      }

      @Override
      public boolean isCanceled() {
         return cancelled;
      }

      /**
       * {@inheritDoc}
       */
      @Override
      public void close() {
         dispose(true);
         super.close();
      }

      /**
       * Get a column count.
       */
      @Override
      public int getColCount() {
         return columns;
      }

      /**
       * Get a column name.
       */
      @Override
      public String getName(int col) {
         if(table.getObject(0, col) instanceof Double) {
            return table.getObject(0, col).toString();
         }

         return (String) table.getObject(0, col);
      }

      /**
       * Get a column value.
       */
      @Override
      public Object getObject(int col) {
         lock.lock();

         try {
            if(currentRow < 0) {
               throw new IllegalStateException(
                  "Before the beginning of the table");
            }

            if(currentRow >= getRowCount()) {
               throw new IllegalStateException("Past the end of the table");
            }

            return table.getObject(currentRow, col);
         }
         finally {
            lock.unlock();
         }
      }

      /**
       * Get a column type.
       */
      @Override
      public Class<?> getType(int col) {
         if(this.columnDefSelected.get(col) != null) {
            DataType dt = this.columnDefSelected.get(col).getType();
            return Tool.getDataClass(dt.type());
         }

         return null;
      }

      /**
       * Get a column xmetainfo.
       */
      @Override
      public XMetaInfo getXMetaInfo(int col) {
         return null;
      }

      /**
       * Check the node is rewindable.
       */
      @Override
      public boolean isRewindable() {
         return true;
      }

      /**
       * Find next cursor.
       */
      @Override
      public boolean next() {
         lock.lock();

         try {
            if(++currentRow < getRowCount()) {
               return true;
            }
            else {
               boolean rowAdded = false;

               while(!table.isCompleted() && fileIndex < files.size() && !rowAdded && !cancelled) {
                  try {
                     File file = files.get(fileIndex);
                     XTableNode node;

                     if(ServerFileUtil.isExcel(file.getAbsolutePath())) {
                        //Excel file
                        node = ServerFileUtil.readExcel(
                           file, sfQuery, this.columnDefAll);
                     }
                     else {
                        //text file
                        node = ServerFileUtil.readText(
                           file, this.sfQuery, this.columnDefAll);
                     }

                     fileIndex++;
                     rowAdded = nextBatch(node, this.isUnpivot);
                  }
                  catch(Throwable exc) {
                     LOG.error("Failed to execute query batch", exc);
                     dispose(false);
                  }
               }

               return rowAdded;
            }
         }
         finally {
            lock.unlock();
         }
      }

      /**
       * Rewind the cursor.
       */
      @Override
      public boolean rewind() {
         lock.lock();

         try {
            currentRow = 0;
            return true;
         }
         finally {
            lock.unlock();
         }
      }

      /**
       * Gets the actual number of rows currently in the table.
       *
       * @return the number of rows.
       */
      private int getRowCount() {
         int nrows = table.getRowCount();

         if(nrows < 0) {
            nrows = (-1 * nrows) - 1;
         }

         return nrows;
      }

      /**
       * Gets the next batch of query results.
       *
       * @return <tt>true</tt> if more results remain.
       * @throws Exception the query failed.
       */
      private boolean nextBatch(XTableNode node, boolean unpivot) throws Exception {
         if(node == null) {
            return false;
         }

         int ncol = node.getColCount();

         if(!unpivot) {
            int maxRows = sfQuery.getMaxRows();
            int cnt = 0;
            while(node.next() && (maxRows <= 0 || getRowCount() <= maxRows) && !cancelled) {
               Object[] row = new Object[ncol];
               cnt++;

               for(int i = 0; i < ncol; i++) {
                  row[i] = node.getObject(i);
               }

               Object[] actualRow = new Object[this.columns];
               int j = 0;

               for(int i = 0; i < columnDefAll.length && i < row.length; i++) {
                  if(columnDefAll[i].isSelected()) {
                     actualRow[j] = Tool
                        .getData(columnDefAll[i].getType().type(), row[i]);
                     j++;
                  }
               }

               this.table.addRow(actualRow);
            }
         }
         else {
            while(node.next() &&
               (sfQuery.getMaxRows() <= 0 || getRowCount() <= sfQuery.getMaxRows()) && !cancelled)
            {
               Object[] row = new Object[ncol];

               for(int i = 0; i < ncol; i++) {
                  row[i] = node.getObject(i);
               }

               for(int c = headerColumnCount; c < row.length; c++) {
                  Object[] unpivotedRow = new Object[headerColumnCount + 2];
                  System.arraycopy(row, 0, unpivotedRow, 0, headerColumnCount);
                  unpivotedRow[headerColumnCount] =
                     c < originalHeaders.length ? originalHeaders[c] : null;
                  unpivotedRow[headerColumnCount + 1] = row[c];

                  Object[] unpivotedRowSelected = new Object[columnDefSelected.size()];
                  int index = 0;

                  for(int j = 0; j < columnDefAll.length && j < unpivotedRow.length; j++) {
                     ColumnDefinition column = columnDefAll[j];

                     if(column.isSelected()) {
                        unpivotedRowSelected[index] = Tool.getData(
                           column.getType().type(), unpivotedRow[j]);
                        index++;
                     }
                  }

                  this.table.addRow(unpivotedRowSelected);

                  if(sfQuery.getMaxRows() > 0 && getRowCount() > sfQuery.getMaxRows()) {
                     break;
                  }
               }
            }
         }

         return currentRow < getRowCount();
      }

      private ServerFileQuery sfQuery;
      private XSwappableTable table;
      private final XTableColumnCreator[] creators;
      private int currentRow = 0;
      private final Lock lock = new ReentrantLock();

      private final List<File> files;
      private final int columns;
      private final boolean firstRowHeader;
      private final boolean isUnpivot;
      private int headerColumnCount;
      private int fileIndex;
      private String[] headers;
      private String[] originalHeaders;
      private ColumnDefinition[] columnDefAll;
      private List<ColumnDefinition> columnDefSelected;
      private boolean cancelled;
   }

   private static final Logger LOG = LoggerFactory.getLogger(ServerFileRuntime.class.getName());
}
