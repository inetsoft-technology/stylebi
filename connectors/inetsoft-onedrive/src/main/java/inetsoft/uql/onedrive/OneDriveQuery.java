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

import com.microsoft.graph.http.GraphError;
import com.microsoft.graph.http.GraphServiceException;
import inetsoft.report.composition.CSVInfo;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XDataSource;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.tabular.*;
import inetsoft.uql.util.filereader.ExcelFileReader;
import inetsoft.uql.util.filereader.ExcelFileSupport;
import inetsoft.util.Tool;
import org.apache.commons.io.IOUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;

import java.io.*;
import java.text.MessageFormat;
import java.util.List;
import java.util.Objects;
import java.util.ResourceBundle;

@View(vertical = false, value = {
   @View1(value = "path", align=ViewAlign.FILL),
   @View1(
      type = ViewType.BUTTON, text = "Load File",
      button = @Button(type = ButtonType.METHOD, method = "loadFile")),
   @View1(value = "excelSheet", row=2),
   @View1(value = "encoding", row=3),
   @View1(value = "delimiter", row=4),
   @View1(value = "tab"),
   @View1(value = "headerColumnCount", row=5),
   @View1("unpivotData"),
   @View1(value = "firstRowHeader", row=6),
   @View1(value = "removeQuotation", row=7),
   @View1(
      type = ViewType.BUTTON, text = "Refresh Column Definitions",
      row = 8, col = 1,
      button = @Button(type = ButtonType.METHOD, method = "loadColumns")),
   @View1(type = ViewType.EDITOR, value = "columns", row = 9, col = 1, colspan = 3)
})
public class OneDriveQuery extends SelectableTabularQuery implements BrowsableQuery {
   public OneDriveQuery() {
      super(OneDriveDataSource.TYPE);
   }

   private static final List<String> ACCEPTED_EXTENSIONS =
      List.of(".txt", ".csv", ".xls", ".xlsx");

   @Override
   public String getBrowsablePropertyName() {
      return "path";
   }

   @Override
   public List<String> getAcceptedExtensions() {
      return ACCEPTED_EXTENSIONS;
   }

   @Override
   public BrowsableQuery.BrowseListing browseChildren(String path, boolean recursive,
                                                       List<String> acceptTypes, int maxEntries)
      throws Exception
   {
      return OneDriveRuntime.listChildren(this, path, recursive, acceptTypes, maxEntries);
   }

   @Property(
      label = "Path",
      pattern = {".*", "^.*\\.(txt|csv|xls|xlsx)$"},
      required = true)
   public String getPath() {
      return path;
   }

   @SuppressWarnings("unused")
   public void setPath(String path) {
      // Bug #85773, the downloaded file is that of the old path, the next run must download again.
      // Don't delete it here, a clone of this query may still be reading it.
      if(!Objects.equals(this.path, path)) {
         dropDownload();
      }

      this.path = path;
      detectedEncoding = null;
      detectedFrom = null;
   }

   @Override
   public void setDataSource(XDataSource dataSource) {
      // Bug #85773, a file downloaded through another data source may be that of another account
      if(!Objects.equals(getFullName(getDataSource()), getFullName(dataSource))) {
         dropDownload();
      }

      super.setDataSource(dataSource);
   }

   private void dropDownload() {
      if(temp != null) {
         temp = null;
         downloadDropped = true;
      }
   }

   private static String getFullName(XDataSource dataSource) {
      return dataSource == null ? null : dataSource.getFullName();
   }

   /**
    * Get the excel sheet names.
    */
   @Property(label = "Sheet")
   @PropertyEditor(
      dependsOn = {"path"},
      enabledMethod = "isExcel", tagsMethod = "getExcelSheetNames")
   public String getExcelSheet() {
      return excelSheet;
   }

   /**
    * Set the excel sheet.
    */
   public void setExcelSheet(String excelSheet) {
      boolean changed = !Objects.equals(this.excelSheet, excelSheet);
      this.excelSheet = excelSheet;
      clearDefaultedFlagWhenNamed(excelSheet);

      // the dialog calls this setter on every refresh and on OK; reloading then would replace
      // the type, alias and selection edits of the user, so reload only when the sheet of an
      // Excel file really changes (a text file has no sheet)
      if(!changed || !isExcel()) {
         return;
      }

      try {
         this.loadColumns();
      }
      catch(Exception e) {
         LOG.debug("Failed to reload columns for sheet {}", excelSheet, e);
      }
   }

   /**
    * A second, scalar route to the same {@link #excelSheet} field as {@link #getExcelSheet()} --
    * the tabular catalog SPI's "scalar alias for a Kind B identity property" pattern (see the
    * {@code tabular-catalog-spi-connector} SKILL). {@code excelSheet} carries a {@code tagsMethod}
    * ({@link #getExcelSheetNames()}) that answers {@code [""]} -- never the real sheet name --
    * until a file has been downloaded onto THIS query instance, which a freshly-built query never
    * has. {@code TabularQueryContractSupport.applyQueryContract} treats such a blank-only list as
    * "choices not loaded" and writes the value without checking it, so both properties write the
    * same field. This property carries {@code @Property} but is deliberately kept OUT of
    * {@code @View} and has no {@code @PropertyEditor} or {@code tagsMethod}, so the catalog's
    * {@code params} name the sheet without depending on that list. Membership in the query's settable-property set comes from
    * {@code @Property} alone, not from {@code @View} (see {@code TabularSchemaExtractor#extract}:
    * "properties the {@code @View} annotation never mentions are still settable").
    *
    * <p>{@code OneDriveCatalog.describeDataset} emits ONLY this property, never {@code excelSheet},
    * so in the normal catalog round-trip the two never race. If a caller supplies BOTH in one
    * {@code queryParams} map (only reachable through a direct {@code create_worksheet_table} call,
    * never through the catalog), THIS property wins, deterministically -- not because of this
    * class's own {@code @View} declaration order (which the OneDrive catalog SPI round's own
    * design review flagged as an accidental tie-break to rely on), but because
    * {@code TabularSchemaExtractor.extract} always places every {@code @View}-referenced param
    * (including {@code excelSheet}) before every param it does not reference (this one), and
    * {@code TabularQueryContractSupport}'s fill order follows that same list. So this property is
    * always applied AFTER {@code excelSheet}, for any query and any {@code @View} layout -- pinned
    * by {@code OneDriveQueryExcelSheetAliasPrecedenceTest}, not left as an assumption.
    */
   @Property(label = "Sheet Name", aliasOf = "excelSheet")
   public String getExcelSheetName() {
      return excelSheet;
   }

   /**
    * Assigns the same backing field {@link #getExcelSheet()}/{@link #runQuery} already read --
    * deliberately WITHOUT calling {@link #loadColumns()} the way {@link #setExcelSheet} does:
    * {@code loadColumns} is what costs a full re-download (see the design doc's P-14), and the whole
    * point of this alias is a zero-extra-download write. Must not normalize the value in any way
    * (trim, case-fold, ...): {@code applyQueryContract} writes then reads back and compares, so any
    * normalization here would report a successful write as a silent no-op.
    */
   public void setExcelSheetName(String excelSheetName) {
      this.excelSheet = excelSheetName;
      clearDefaultedFlagWhenNamed(excelSheetName);
   }

   /**
    * Get the text encoding types.
    */
   @Property(label = "Encoding")
   @PropertyEditor(
      enabledMethod = "isText",
      dependsOn = {"path"},
      tagsMethod = "getEncodingTypes")
   public String getEncoding() {
      return encoding;
   }

   /**
    * Set the text encoding type.
    */
   public void setEncoding(String encoding) {
      this.encoding = encoding;
   }

   /**
    * The charset to read the downloaded text file with: the explicit {@link #getEncoding()} if set,
    * else the one detected from the file, else {@code UTF8}. Deliberately not {@link #getEncoding()}
    * itself, which is a persisted, user-visible property that a catalog-built query leaves unset.
    * The detection is cached per downloaded temp file, so a re-download is detected again.
    */
   String resolveEncoding() {
      if(encoding != null && !encoding.isEmpty()) {
         return CSVInfo.canonicalEncoding(encoding);
      }

      File file = temp;

      if(file == null) {
         return "UTF8";
      }

      if(detectedEncoding == null || !file.equals(detectedFrom)) {
         detectedEncoding = CSVInfo.detectTextEncoding(file);
         detectedFrom = file;
      }

      return detectedEncoding;
   }

   /**
    * Get the text delimiter.
    */
   @Property(label = "Text Delimiter")
   @PropertyEditor(
      enabledMethod = "canDelimit",
      dependsOn = {"tab", "path"})
   public String getDelimiter() {
      if(this.delimiter == null || this.delimiter.isEmpty()) {
         initDelimiter();
      }

      // Until the file is downloaded nothing can be detected and no fallback is stored (see
      // initDelimiter), so a later read, after the download, still detects the real delimiter.
      return this.delimiter == null || this.delimiter.isEmpty() ? "," : this.delimiter;
   }

   /**
    * Set the text delimiter
    */
   public void setDelimiter(String delimiter) {
      this.delimiter = delimiter;
   }

   /**
    * Check the Tab delimiter.
    */
   @Property(label = "Tab")
   @PropertyEditor(enabledMethod = "isText", dependsOn = {"path"})
   public boolean isTab() {
      return tab;
   }

   /**
    * Set the text delimiter to \t (Tab)
    */
   public void setTab(boolean tab) {
      this.tab = tab;
   }

   /**
    * Check to unpivot data.
    */
   @Property(label = "Unpivot Data")
   @PropertyEditor(enabledMethod = "isUnpivotDataEnabled", dependsOn = {"path", "delimeter", "tab"})
   public boolean isUnpivotData() {
      return unpivotData;
   }

   /**
    * Change unpivot data status.
    */
   public void setUnpivotData(boolean unpivotData) {
      this.unpivotData = unpivotData;
   }

   public boolean isUnpivotDataEnabled() {
      return this.getColumns() != null && this.getColumns().length > 1;
   }

   /**
    * Get the number of header columns. Only active when unpivot data is true.
    */
   @Property(label = "Header Columns", min = 1)
   @PropertyEditor(enabledMethod = "isUnpivotData", dependsOn = {"unpivotData"})
   public int getHeaderColumnCount() {
      return this.headerColumnCount;
   }

   /**
    * Set header column count.
    */
   public void setHeaderColumnCount(int headerColumnCount) {
      if(headerColumnCount < 0) {
         this.headerColumnCount = 0;
         return;
      }

      this.headerColumnCount = headerColumnCount;
   }

   /**
    * Check if first row is header.
    */
   @Property(label = "First Row as Header")
   @PropertyEditor(enabledMethod = "isUnpivot", dependsOn = {"unpivotData"})
   public boolean isFirstRowHeader() {
      return this.unpivotData || firstRowHeader;
   }

   /**
    * Set the first row as header.
    */
   public void setFirstRowHeader(boolean firstRowHeader) {
      this.firstRowHeader = firstRowHeader;
   }

   /**
    * Check if the text should remove quotation marks. Only enabled when the
    * file is a text file.
    */
   @Property(label = "Remove Quotation Marks")
   @PropertyEditor(enabledMethod = "isText", dependsOn = {"path"})
   public boolean isRemoveQuotation() {
      return removeQuotation;
   }

   /**
    * Set whether to remove quotation marks.
    */
   public void setRemoveQuotation(boolean removeQuotation) {
      this.removeQuotation = removeQuotation;
   }

   /**
    * Gets the column definitions that have been modified from the source data.
    *
    * @return the column definitions.
    */
   @Property(label = "Columns", required = true)
   @PropertyEditor(enabledMethod = "allowColumnDefinition")
   public ColumnDefinition[] getColumns() {
      return super.getColumns();
   }

   /**
    * Sets the column definitions that have been modified from the source data.
    *
    * @param columns the column definitions.
    */
   public void setColumns(ColumnDefinition[] columns) {
      super.setColumns(columns);
   }

   @Override
   public void loadOutputColumns(VariableTable vtable) throws Exception {
      ColumnDefinition[] columnDef = getColumns();

      // the file could not be loaded, loadFile() has added a user message that says why. This
      // text must not contain that message or be contained in it, a caller shows both
      if(columnDef == null) {
         throw new IOException("No columns could be read from the file.");
      }

      XTypeNode[] cols = new XTypeNode[columnDef.length];
      int j = 0;

      for(int i = 0; i < cols.length; i++) {
         if(columnDef[i].isSelected()) {
            String alias = columnDef[i].getAlias();

            if(alias == null || alias.isEmpty()) {
               alias = columnDef[i].getName() == null || columnDef[i].getName().isEmpty() ?
                  "Column [" + i + "]" : columnDef[i].getName();
               columnDef[i].setAlias(alias);
            }

            cols[j] = XSchema.createPrimitiveType(
               alias, Tool.getDataClass(columnDef[i].getType().type()));

            j++;
         }
      }

      this.setOutputColumns(cols);
   }

   /**
    * Why this query is not a well-formed request yet, or {@code null} when it is. A downloaded
    * multi-sheet workbook whose sheet was never named is ambiguous: the first sheet is only a
    * default {@link #getExcelSheetNames()} pinned, so a table built from it would silently hold the
    * wrong sheet's rows. Read by {@code TabularQueryContractSupport.applyQueryContract} once the
    * query is filled; {@code excelSheetName} is the key a caller can write to name the sheet.
    */
   public String getAmbiguousSheetRefusal() {
      // Bug #85773, a change of path or data source dropped the download, so get the new file to
      // judge it. A query that never held a file, or names its sheet, is left alone.
      if(temp == null && downloadDropped && isExcel() &&
         (excelSheetDefaulted || excelSheet == null || excelSheet.isBlank()))
      {
         loadFile();
      }

      if(path == null || temp == null || !temp.exists()) {
         return null;
      }

      // Pins a blank sheet to the first one and sets excelSheetDefaulted, so this does not depend on
      // an earlier read of the sheet list having done it.
      String[] sheets = getExcelSheetNames();

      if(!excelSheetDefaulted || sheets == null || sheets.length <= 1) {
         return null;
      }

      var ds = getDataSource();
      return OneDriveFileUtil.describeMultiSheetWorkbook(
         ds == null ? null : ds.getName(), path, sheets) +
         "; name the sheet to use with queryParams.excelSheetName.";
   }

   /** A blank value names no sheet, so it must not end the "only defaulted" state. */
   private void clearDefaultedFlagWhenNamed(String sheet) {
      if(sheet != null && !sheet.isBlank()) {
         excelSheetDefaulted = false;
      }
   }

   public File getTempFile() {
      return temp;
   }

   /**
    * Gets the message that says why the last {@link #loadFile()} could not read the file.
    *
    * @return the message, or <tt>null</tt> if the last load succeeded or none was made.
    */
   public String getLoadFailure() {
      return loadFailure;
   }

   /**
    * Get the Excel sheet names.
    */
   public String[] getExcelSheetNames() {
      FileInputStream fileInput = null;
      String[] sheets = new String[1];

      if(temp == null || !temp.exists()) {
         return new String[]{""};
      }

      try {
         fileInput = new FileInputStream(temp.getAbsolutePath());

         if(OneDriveFileUtil.isXlsx(path)) {
            ExcelFileReader xlsx = ExcelFileSupport.getInstance().createXLSXReader();
            sheets = xlsx.getSheetNames(fileInput);
         }
         else if(OneDriveFileUtil.isExcel(path)) {
            ExcelFileReader xls = ExcelFileSupport.getInstance().createXLSReader();
            sheets = xls.getSheetNames(fileInput);
         }
      }
      catch(Exception e) {
         e.printStackTrace();
      }
      finally {
         if(fileInput != null) {
            try {
               fileInput.close();
            }
            catch(IOException e) {
               e.printStackTrace();
            }
         }

         if(this.excelSheet == null || this.excelSheet.isBlank()) {
            this.excelSheet = sheets[0];
            this.excelSheetDefaulted = true;
         }
      }

      return sheets;
   }

   /**
    * Get the different text encoding types.
    */
   public String[] getEncodingTypes() {
      if(path == null || temp == null) {
         return new String[0];
      }

      String[] types = new String[3];
      boolean encodingExists = true;
      String encoding = null;

      try {
         if(temp != null &&
            (this.encoding == null || this.encoding.isEmpty()))
         {
            encoding = CSVInfo.getFileEncode(temp);
         }

         if (encoding != null && !encoding.equalsIgnoreCase("unicode") &&
            !encoding.equalsIgnoreCase("utf8") &&
            !encoding.equalsIgnoreCase("gbk"))
         {
            types = new String[4];
            types[0] = encoding;
            encodingExists = false;
         }
      }
      catch(Exception e) {
         LOG.error("Failed to generate encoding", e);
      }
      finally {
         int i = types.length - 1;
         types[i - 2] = "UTF8";
         types[i - 1] = "GBK";
         types[i] = "Unicode";

         if(encodingExists && encoding != null) {
            if(encoding.equalsIgnoreCase("utf8")) {
               this.encoding = types[i - 2];
            }
            else if(encoding.equalsIgnoreCase("gbk")) {
               this.encoding = types[i - 1];
            }
            else if(encoding.equalsIgnoreCase("unicode")) {
               this.encoding = types[i];
            }
         }

         if(this.encoding == null) {
            this.encoding = types[0];
         }
      }

      return types;
   }

   /**
    * Check if the delimiter input is enabled
    */
   public boolean canDelimit() {
      return !isTab() && isText();
   }

   public void initDelimiter() {
      if(isText() && temp != null) {
         InputStreamReader reader = null;
         List<String> content = null;

         try {
            String encoding = getEncoding();

            if(encoding == null) {
               encoding = CSVInfo.getFileEncode(temp);
            }

            reader = new InputStreamReader(
               new FileInputStream(temp), encoding);
            content = IOUtils.readLines(reader);
         }
         catch(Exception exc) {
            LOG.warn("Failed to read FileFolder", exc);
         }
         finally {
            IOUtils.closeQuietly(reader);
         }

         assert content != null;
         String[] lines = content.toArray(new String[0]);
         CSVInfo csvInfo = CSVInfo.getCSVInfo(lines);

         String dlimit = "";

         if(csvInfo != null) {
            dlimit = csvInfo.getDelimiter() + "";
         }

         // A detected tab is kept as the delimiter; readers that check isTab() first still
         // honor the explicit flag, and the others read the tab from here.
         if(!dlimit.isEmpty()) {
            this.delimiter = dlimit;
         }
      }

      // Store the comma fallback only once a file was downloaded and detection had its chance,
      // never because nothing was downloaded yet. Reflective property reads, such as the schema
      // extractor's, reach this method before the path is even set and before the download.
      if((this.delimiter == null || this.delimiter.isEmpty()) && temp != null) {
         this.delimiter = ",";
      }
   }

   /**
    * Check if the file is an Excel file.
    */
   public boolean isExcel() {
      if(path == null) {
         return false;
      }

      return OneDriveFileUtil.isExcel(path);
   }

   /**
    * Check if the file is a text file.
    */
   public boolean isText() {
      if(path == null) {
         return false;
      }

      return !OneDriveFileUtil.isExcel(path);
   }

   /**
    * Check if the file should be unpivoted.
    */
   public boolean isUnpivot() {
      return !unpivotData;
   }

   /**
    * Enable column definitions.
    */
   public boolean allowColumnDefinition() {
      return path != null && !(!isText() && !isExcel());
   }

   public void loadFile() {
      loadFailure = null;
      downloadDropped = false;

      if(temp != null) {
         temp.delete();
      }

      if(path == null) {
         return;
      }

      try {
         temp = File.createTempFile("oneDrive", ".dat");
         InputStream inputStream = getFile();

         // the Graph client returns no stream for a file with no content
         if(inputStream == null) {
            throw new EmptyFileException();
         }

         try(inputStream; FileOutputStream outputStream = new FileOutputStream(temp)) {
            IOUtils.copy(inputStream, outputStream);
         }

         // a body of unknown length gives an empty stream instead of no stream
         if(temp.length() == 0) {
            throw new EmptyFileException();
         }

         temp.deleteOnExit();
      }
      catch(Exception e) {
         LOG.error("Failed to create temp file", e);

         if(temp != null) {
            temp.delete();
         }

         temp = null;
         loadFailure = getLoadFailureMessage(e);
         // the button that calls this method can't show an exception, report the cause so that
         // it isn't taken for a file with no columns
         Tool.addUserMessage(loadFailure, ConfirmException.ERROR);
      }
   }

   private String getLoadFailureMessage(Throwable error) {
      ResourceBundle bundle = ResourceBundle.getBundle("inetsoft.uql.onedrive.Bundle");

      for(Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
         if(t instanceof OneDriveTokenRefreshException) {
            return bundle.getString("error.loadFile.tokenRefresh");
         }

         if(t instanceof EmptyFileException) {
            return MessageFormat.format(bundle.getString("error.loadFile.empty"), path);
         }

         if(t instanceof GraphServiceException) {
            GraphServiceException gse = (GraphServiceException) t;
            GraphError serviceError = gse.getServiceError();

            if(gse.getResponseCode() == 401) {
               return bundle.getString("error.loadFile.unauthorized");
            }

            if(gse.getResponseCode() == 404 ||
               serviceError != null && "itemNotFound".equalsIgnoreCase(serviceError.code))
            {
               return MessageFormat.format(bundle.getString("error.loadFile.notFound"), path);
            }

            // the exception message is a dump of the request and response, don't show it
            return MessageFormat.format(bundle.getString("error.loadFile.failed"), path,
                                        getServiceErrorText(gse));
         }
      }

      return MessageFormat.format(bundle.getString("error.loadFile.failed"), path,
                                  error.getMessage());
   }

   private static String getServiceErrorText(GraphServiceException error) {
      GraphError serviceError = error.getServiceError();
      String message = serviceError == null || serviceError.message == null ?
         "" : serviceError.message.replaceAll("\\s+", " ").trim();
      return message.isEmpty() ? "HTTP " + error.getResponseCode() : message;
   }

   private static final class EmptyFileException extends IOException {
   }

   public void loadFile(String sessionId) throws Exception {
      boolean noCols = this.getColumns() == null;
      loadFile();

      if(noCols) {
         this.loadColumns();
      }
   }

   public InputStream getFile() {
      return OneDriveRuntime.getFile(this);
   }

   protected ColumnDefinition[] loadColumns() throws Exception {
      return loadColumns(null);
   }

   //buttons require public classes with String parameter
   public ColumnDefinition[] loadColumns(String sessionId) {
      ColumnDefinition[] loadedDefinitions =
         OneDriveFileUtil.getColumnDefinition(this);
      setColumns(loadedDefinitions);
      return loadedDefinitions;
   }

   public OneDriveQuery clone() {
      return (OneDriveQuery) super.clone();
   }

   @Override
   protected void writeContents(PrintWriter writer) {
      super.writeContents(writer);

      if(path != null) {
         writer.format("<path><![CDATA[%s]]></path>%n", path);
      }

      if(excelSheet != null) {
         writer.println(
            "<excelSheet><![CDATA[" + excelSheet + "]]></excelSheet>");
      }

      if(encoding != null) {
         writer.println("<encoding><![CDATA[" + encoding + "]]></encoding>");
      }

      if(delimiter != null) {
         writer.println("<delimiter><![CDATA[" + delimiter + "]]></delimiter>");
      }

      writer.println("<tab><![CDATA[" + tab + "]]></tab>");
      writer.println(
         "<unpivotData><![CDATA[" + unpivotData + "]]></unpivotData>");
      writer.println(
         "<firstRowHeader><![CDATA[" + firstRowHeader + "]]></firstRowHeader>");
      writer.println(
         "<removeQuotation><![CDATA[" + removeQuotation +
            "]]></removeQuotation>");

      if(headerColumnCount >= 0) {
         writer.println(
            "<headerColumnCount><![CDATA[" + headerColumnCount +
               "]]></headerColumnCount>");
      }
   }

   @Override
   protected void parseContents(Element element) throws Exception {
      super.parseContents(element);
      path = Tool.getChildValueByTagName(element, "path");

      excelSheet = Tool.getChildValueByTagName(element, "excelSheet");

      encoding = Tool.getChildValueByTagName(element, "encoding");

      delimiter = Tool.getChildValueByTagName(element, "delimiter");

      tab = "true".equals(Tool.getChildValueByTagName(element, "tab"));

      String headerColCount = Tool.getChildValueByTagName(element, "headerColumnCount");

      if(headerColCount != null) {
         headerColumnCount = Integer.parseInt(headerColCount);
      }

      unpivotData = "true".equals(Tool.getChildValueByTagName(element, "unpivotData"));

      firstRowHeader = "true".equals(Tool.getChildValueByTagName(element, "firstRowHeader"));

      removeQuotation = "true".equals(Tool.getChildValueByTagName(element, "removeQuotation"));
   }

   private String path;
   private File temp;
   private transient String loadFailure;
   // true from the time a downloaded file is dropped until the next download
   private transient boolean downloadDropped;
   private String excelSheet = null;
   // true while excelSheet only holds the first sheet getExcelSheetNames() defaulted it to
   private transient boolean excelSheetDefaulted = false;
   private String encoding;
   // cache of resolveEncoding(), valid for the temp file it was detected from
   private transient String detectedEncoding;
   private transient File detectedFrom;
   private String delimiter;
   private boolean tab = false;
   private boolean unpivotData = false;
   private int headerColumnCount = 1;
   private boolean firstRowHeader = true;
   private boolean removeQuotation = true;

   private static final Logger LOG = LoggerFactory.getLogger(OneDriveQuery.class.getName());
}
