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

import com.microsoft.graph.authentication.IAuthenticationProvider;
import com.microsoft.graph.models.DriveItem;
import com.microsoft.graph.requests.*;
import inetsoft.uql.*;
import inetsoft.uql.schema.*;
import inetsoft.uql.table.*;
import inetsoft.uql.tabular.*;
import inetsoft.uql.tabular.ColumnDefinition;
import inetsoft.util.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.InputStream;
import java.util.*;
import java.util.List;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Runtime support for OneDrive-hosted files, and (as of the OneDrive tabular catalog SPI round)
 * {@link TabularCatalogProvider} -- {@link #listDatasets}/{@link #describeDataset} below reclassify
 * this connector from {@code FILE} to {@code METADATA}; see {@link OneDriveCatalog} for the actual
 * catalog logic and {@link OneDriveCatalogCache} for the enumeration cache.
 *
 * <p><b>B11 -- the default PAGED {@code listDatasets(ds, request)} is deliberately NOT
 * overridden.</b> {@code TabularCatalogProvider}'s default paged implementation re-enumerates the
 * WHOLE source per page by calling the unpaged {@link #listDatasets(TabularDataSource)} and slicing
 * the result in memory -- "NOT CHEAP", per that interface's own javadoc. Overriding it with a native
 * cursor is not available here: Graph's own paging ({@code @odata.nextLink}) is PER FOLDER, while
 * {@code collectChildren} is a depth-first walk ACROSS folders, so there is no single native cursor
 * spanning the whole drive to hand back -- an override would have to reimplement the default's own
 * in-memory slice over that same recursive walk, plus a second cursor grammar to get wrong, for no
 * benefit. What actually matters given that choice is the COST of the re-enumeration the default
 * performs per page: on OneDrive that is up to {@link #MAX_GRAPH_REQUESTS} live Microsoft Graph HTTP
 * requests, against a throttled API this class applies no backoff to (see {@link #collectChildren}) --
 * not merely "slow" the way ServerFile's equivalent local-disk re-walk is. {@link OneDriveCatalogCache}
 * is what keeps the picker's own multi-page browsing from multiplying that cost by the page count.
 */
public class OneDriveRuntime extends TabularRuntime implements TabularCatalogProvider {
   @Override
   public TabularCatalog listDatasets(TabularDataSource<?> dataSource) throws Exception {
      return OneDriveCatalogCache.catalog((OneDriveDataSource) dataSource);
   }

   @Override
   public TabularDatasetSchema describeDataset(TabularDataSource<?> dataSource, String datasetId)
      throws Exception
   {
      return OneDriveCatalog.describeDataset((OneDriveDataSource) dataSource, datasetId);
   }

   // listRelationships is NOT overridden (D5): a OneDrive file declares no relationships, so the
   // default (filter an empty edge list, always returning List.of()) is exactly right.

   @Override
   public XTableNode runQuery(TabularQuery query, VariableTable params) {
      OneDriveQuery oneDriveQuery = (OneDriveQuery) query;

      File current = oneDriveQuery.getTempFile();

      if(current == null || !current.exists()) {
         oneDriveQuery.loadFile();
      }

      File dataFile = oneDriveQuery.getTempFile();

      // without the file the table would hold only its header row, fail the query so the reason
      // reaches the user instead of an empty table
      if(dataFile == null && oneDriveQuery.getPath() != null &&
         oneDriveQuery.getLoadFailure() != null)
      {
         throw new RuntimeException(oneDriveQuery.getLoadFailure());
      }

      String path = oneDriveQuery.getPath();

      // Bug #85911, a sheet that can't be read would leave only the header row
      if(dataFile != null && path != null && OneDriveFileUtil.isExcel(path)) {
         String sheet =
            oneDriveQuery.getExcelSheet() == null ? "Sheet1" : oneDriveQuery.getExcelSheet();
         String error = OneDriveFileUtil.getSheetError(dataFile, path, sheet);

         if(error != null) {
            throw new RuntimeException(error);
         }
      }

      String[] originalHeaders = null;

      if(oneDriveQuery.isUnpivotData()) {
         XTypeNode header = null;
         File file = dataFile;

         if(file != null) {
            if(OneDriveFileUtil.isExcel(oneDriveQuery.getPath())) {
               String sheet =
                  oneDriveQuery.getExcelSheet() == null ? "Sheet1" : oneDriveQuery.getExcelSheet();
               header = OneDriveFileUtil.getExcelHeader(file, oneDriveQuery.getPath(), oneDriveQuery.getEncoding(),
                                                      sheet, oneDriveQuery.isFirstRowHeader());
            }
            else {
               String delimiter;

               if(oneDriveQuery.isTab()) {
                  delimiter = "\t";
               }
               else {
                  delimiter = oneDriveQuery.getDelimiter();
               }

               header = OneDriveFileUtil.getTextHeader(file, oneDriveQuery.getPath(), oneDriveQuery.resolveEncoding(),
                                                     delimiter, oneDriveQuery.isRemoveQuotation(), oneDriveQuery.isFirstRowHeader());
            }

            if(header == null) {
               throw new RuntimeException(
                  OneDriveFileUtil.getUnreadableError(oneDriveQuery.getPath()));
            }

            originalHeaders = new String[header.getChildCount()];

            for(int i = 0; i < header.getChildCount(); i++) {
               originalHeaders[i] = header.getChild(i).getName();
            }
         }
      }

      return new OneDriveFileTableNode(oneDriveQuery, originalHeaders);
   }

   @Override
   public void testDataSource(TabularDataSource dataSource, VariableTable params) {
      OneDriveDataSource ds = (OneDriveDataSource) dataSource;

      withClassLoader(() -> {
         GraphServiceClient client = getClient(ds);
         client.me().drive().buildRequest().get();
         return null;
      });
   }

   public static InputStream getFile(OneDriveQuery query) {
      String path = query.getPath();
      OneDriveDataSource ds = (OneDriveDataSource) query.getDataSource();
      GraphServiceClient client = getClient(ds);
      return client.me().drive().root().itemWithPath(path).content().buildRequest().get();
   }

   public static String getFileURL(OneDriveQuery query) {
      String path = query.getPath();
      OneDriveDataSource ds = (OneDriveDataSource) query.getDataSource();
      GraphServiceClient client = getClient(ds);
      return client.me().drive().root().itemWithPath(path).content().buildRequest().getRequestUrl().toString();
   }

   public static BrowsableQuery.BrowseListing listChildren(OneDriveQuery query, String path,
                                                            boolean recursive,
                                                            List<String> acceptTypes,
                                                            int maxEntries) throws Exception
   {
      OneDriveDataSource ds = (OneDriveDataSource) query.getDataSource();
      GraphServiceClient client = getClient(ds);
      List<BrowsableQuery.BrowseEntry> entries = new ArrayList<>();
      int[] graphRequests = { 0 }; // shared across the whole recursive walk, not reset per folder

      boolean truncated = withClassLoader(() ->
         collectChildren(client, normalize(path), recursive, acceptTypes, maxEntries, entries,
                          graphRequests));

      return new BrowsableQuery.BrowseListing(entries, truncated);
   }

   /**
    * Returns true when maxEntries or MAX_GRAPH_REQUESTS stopped the walk short.
    *
    * <p>Package-private rather than private so {@code OneDriveRuntimeTests} can drive it directly
    * with a mocked {@code GraphServiceClient} -- {@code listChildren}'s own {@code getClient(ds)}
    * builds a real client from a real {@code OneDriveAuthenticator}, the same reason this file's
    * existing {@code getFile}/{@code getFileURL} tests stub at the query-method layer rather than
    * exercising {@code getClient} for real.</p>
    */
   static boolean collectChildren(GraphServiceClient client, String path,
                                           boolean recursive, List<String> acceptTypes,
                                           int maxEntries,
                                           List<BrowsableQuery.BrowseEntry> entries,
                                           int[] graphRequests)
   {
      DriveItemCollectionPage page = (path.isEmpty()
         ? client.me().drive().root().children()
         : client.me().drive().root().itemWithPath(path).children())
         .buildRequest().get();
      graphRequests[0]++;

      List<String> subfolders = new ArrayList<>();

      while(page != null) {
         for(DriveItem item : page.getCurrentPage()) {
            if(entries.size() >= maxEntries) {
               return true;
            }

            String childPath = path.isEmpty() ? item.name : path + "/" + item.name;

            if(item.folder != null) {
               entries.add(new BrowsableQuery.BrowseEntry(childPath, item.name, true));

               if(recursive) {
                  subfolders.add(childPath);
               }
            }
            else if(accepts(acceptTypes, item.name)) {
               entries.add(new BrowsableQuery.BrowseEntry(childPath, item.name, false));
            }
         }

         DriveItemCollectionRequestBuilder next = page.getNextPage();

         if(next == null) {
            break;
         }

         if(graphRequests[0] >= MAX_GRAPH_REQUESTS) {
            return true;
         }

         page = next.buildRequest().get();
         graphRequests[0]++;
      }

      for(String sub : subfolders) {
         if(graphRequests[0] >= MAX_GRAPH_REQUESTS ||
            collectChildren(client, sub, true, acceptTypes, maxEntries, entries, graphRequests))
         {
            return true;
         }
      }

      return false;
   }

   private static boolean accepts(List<String> acceptTypes, String name) {
      if(acceptTypes.isEmpty()) {
         return true;
      }

      String lower = name.toLowerCase();
      return acceptTypes.stream().map(String::toLowerCase).anyMatch(lower::endsWith);
   }

   private static String normalize(String path) {
      return path == null ? "" : path;
   }

   /**
    * Cap on live Graph HTTP calls (one per page fetched, root or nextLink continuation) within ONE
    * browseChildren invocation -- independent of maxEntries. A folder tree with many small folders can
    * exhaust this before ever collecting 2000 entries: each folder needs at least one network
    * round-trip even if it turns out to hold only one item, unlike a local File.listFiles() call.
    * 200 mirrors the external service's own MAX_BROWSE_REQUESTS naming/value (tabularFileProbe.ts) -- same order of
    * magnitude judgment call (bound requests, not items, because Graph's own default page size,
    * ~200/page, already bounds items-per-request).
    */
   static final int MAX_GRAPH_REQUESTS = 200;

   private static GraphServiceClient getClient(OneDriveDataSource dataSource) {
      return GraphServiceClient
         .builder()
         .authenticationProvider(getAuthentication(dataSource))
         .buildClient();
   }

   private static IAuthenticationProvider getAuthentication(OneDriveDataSource dataSource) {
      return new OneDriveAuthenticator(dataSource);
   }

   private static <T> T withClassLoader(Supplier<T> fn) {
      ClassLoader loader = Thread.currentThread().getContextClassLoader();
      Thread.currentThread().setContextClassLoader(OneDriveRuntime.class.getClassLoader());

      try {
         return fn.get();
      }
      finally {
         Thread.currentThread().setContextClassLoader(loader);
      }
   }

   private final class OneDriveFileTableNode extends XTableNode {
      public OneDriveFileTableNode(OneDriveQuery oneDriveQuery,
                                 String[] originalHeaders)
      {
         this.oneDriveQuery = oneDriveQuery;
         this.columnDefAll = oneDriveQuery.getColumns();
         this.columnDefSelected = new ArrayList<>();

         for(int i = 0; i < columnDefAll.length; i++) {
            if(columnDefAll[i].isSelected()) {
               columnDefSelected.add(columnDefAll[i]);
            }
         }

         this.columns = columnDefSelected.size();
         this.isUnpivot = oneDriveQuery.isUnpivotData();
         this.fileIndex = 0;
         this.table = new XSwappableTable();
         //headers columns cant be greater than column count - 1
         this.headers = new String[columns];
         this.firstRowHeader = oneDriveQuery.isFirstRowHeader();
         this.originalHeaders = originalHeaders;

         if(isUnpivot) {
            this.headerColumnCount = Math.max(1, Math.min(oneDriveQuery.getHeaderColumnCount(),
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

               while(!table.isCompleted() && !fileRead && !rowAdded && !cancelled) {
                  try {
                     if(oneDriveQuery.getTempFile() == null) {
                        oneDriveQuery.getTempFile();
                     }

                     File file = oneDriveQuery.getTempFile();
                     XTableNode node;

                     if(OneDriveFileUtil.isExcel(oneDriveQuery.getPath())) {
                        //Excel file
                        node = OneDriveFileUtil.readExcel(
                           file, oneDriveQuery, this.columnDefAll);
                     }
                     else {
                        //text file
                        node = OneDriveFileUtil.readText(
                           file, this.oneDriveQuery, this.columnDefAll);
                     }

                     fileRead = true;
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
            int maxRows = oneDriveQuery.getMaxRows();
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
               (oneDriveQuery.getMaxRows() <= 0 || getRowCount() <= oneDriveQuery.getMaxRows()) && !cancelled)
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

                  if(oneDriveQuery.getMaxRows() > 0 && getRowCount() > oneDriveQuery.getMaxRows()) {
                     break;
                  }
               }
            }
         }

         return currentRow < getRowCount();
      }

      private OneDriveQuery oneDriveQuery;
      private XSwappableTable table;
      private final XTableColumnCreator[] creators;
      private int currentRow = 0;
      private final Lock lock = new ReentrantLock();

      private final int columns;
      private final boolean firstRowHeader;
      private final boolean isUnpivot;
      private int headerColumnCount;
      private int fileIndex;
      private boolean fileRead = false;
      private String[] headers;
      private String[] originalHeaders;
      private ColumnDefinition[] columnDefAll;
      private List<ColumnDefinition> columnDefSelected;
      private boolean cancelled;
   }

   private static final Logger LOG = LoggerFactory.getLogger(OneDriveRuntime.class);
}
