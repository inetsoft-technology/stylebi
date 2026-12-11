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

package inetsoft.web.wiz.service;

import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.request.ExportDatabaseTableToCsvRequest;
import inetsoft.report.TableLens;
import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.report.composition.execution.AssetDataCache;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.internal.Util;
import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.report.lens.xnode.XNodeTableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.jdbc.*;
import inetsoft.util.CoreTool;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.util.TimedQueue;
import inetsoft.util.script.ScriptException;
import inetsoft.web.portal.controller.database.DataSourceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Consumer;

@Service
public class RawDataService {
   public RawDataService(XRepository xrepository, AssetRepository assetRepository,
                         DataSourceService dataSourceService)
   {
      this.xrepository = xrepository;
      this.assetRepository = assetRepository;
      this.dataSourceService = dataSourceService;
   }

   public void writeWorksheetTableCsvStream(String wsId, String tableName, XPrincipal principal,
                                            OutputStream outputStream)
      throws Exception
   {
      if(wsId == null || Tool.isEmptyString(wsId)) {
         throw new RuntimeException("Invalid request.");
      }

      AssetEntry entry = AssetEntry.createAssetEntry(wsId);
      AbstractSheet sheet = assetRepository.getSheet(entry, principal, true, AssetContent.ALL);

      if(!(sheet instanceof Worksheet)) {
         throw new IllegalArgumentException("Worksheet " + wsId + " not found.");
      }

      AssetQuerySandbox box = new AssetQuerySandbox((Worksheet) sheet);

      Assembly targetTable = null;

      for(Assembly assembly : sheet.getAssemblies()) {
         if(assembly instanceof TableAssembly tableAssembly &&
            Tool.equals(tableName, tableAssembly.getAbsoluteName()))
         {
            targetTable = tableAssembly;
            break;
         }
      }

      if(targetTable == null) {
         // user-fixable (a wrong table name), so 400 with the name, not the generic 500
         throw new IllegalArgumentException("Table " + tableName + " not found.");
      }

      TableLens lens;

      try {
         XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.remove();
         lens = box.getTableLens(targetTable.getAbsoluteName(), AssetQuerySandbox.RUNTIME_MODE);

         if(lens == null) {
            String cause = XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.get();
            XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.remove();

            throw producedNoData(tableName, cause);
         }

         // a failed query degrades to sample rows (999/XXX); fail like worksheet preview does
         WizVsService.checkFailedQuery(lens, false);
         writeCsvContent(lens, outputStream, null);
      }
      catch(Exception e) {
         throw exportFailure(tableName, e);
      }
   }

   /**
    * Streams a worksheet table's CURRENT LIVE data (including any unsaved edits made in this
    * session) as CSV, keyed off an already-resolved {@link RuntimeWorksheet} rather than a
    * persisted asset identifier. Unlike {@link #writeWorksheetTableCsvStream}, which reloads a
    * persisted snapshot of the worksheet from the asset repository (so it cannot see edits made
    * since the last save, and has no callable identifier at all for a never-saved worksheet),
    * this reuses the live session's own {@link AssetQuerySandbox} via
    * {@link RuntimeWorksheet#getAssetQuerySandbox()} -- the same sandbox
    * {@code WorksheetPreviewService#preview} reads from.
    */
   public void writeLiveWorksheetTableCsvStream(RuntimeWorksheet rws, String tableName,
                                                OutputStream outputStream)
      throws Exception
   {
      writeLiveWorksheetTableCsvStream(rws, tableName, outputStream, null);
   }

   /**
    * @param warningsSink receives the export warnings (see {@link ExportCellCapScanner}) after
    *                     the rows are materialized and before the first byte is written, so the
    *                     caller can still set a response header. May be null.
    */
   public void writeLiveWorksheetTableCsvStream(RuntimeWorksheet rws, String tableName,
                                                OutputStream outputStream,
                                                Consumer<List<String>> warningsSink)
      throws Exception
   {
      AssetQuerySandbox box = rws.getAssetQuerySandbox();

      if(box == null) {
         throw new RuntimeException("Worksheet query sandbox is not available.");
      }

      Assembly targetTable = null;

      for(Assembly assembly : rws.getWorksheet().getAssemblies()) {
         if(assembly instanceof TableAssembly tableAssembly &&
            Tool.equals(tableName, tableAssembly.getAbsoluteName()))
         {
            targetTable = tableAssembly;
            break;
         }
      }

      if(targetTable == null) {
         // user-fixable (a wrong table name), so 400 with the name, not the generic 500
         throw new IllegalArgumentException("Table " + tableName + " not found.");
      }

      TableLens lens;
      // Bug #79074: box.getTableLens(...) below blocks on the live query for as long as it
      // takes -- same exposure WorksheetPreviewService.preview0 has, against the identical
      // pairing-held, amap-registered RuntimeWorksheet (this method reuses the live session's
      // own sandbox, per this method's own class-level Javadoc) -- and this export has no row
      // cap at all, unlike preview's 200-row limit, so it is at least as exposed. See
      // RuntimeHeartbeatKeepAlive's own class comment.
      TimedQueue.TimedRunnable heartbeat = RuntimeHeartbeatKeepAlive.start(rws);

      try {
         XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.remove();
         lens = box.getTableLens(targetTable.getAbsoluteName(), AssetQuerySandbox.RUNTIME_MODE);

         if(lens == null) {
            String cause = XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.get();
            XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.remove();

            throw producedNoData(tableName, cause);
         }

         // a failed query degrades to sample rows (999/XXX); fail like worksheet preview does
         WizVsService.checkFailedQuery(lens, false);
         writeCsvContent(lens, outputStream, warningsSink);
      }
      catch(Exception e) {
         throw exportFailure(tableName, e);
      }
      finally {
         RuntimeHeartbeatKeepAlive.stop(heartbeat);
      }
   }

   public void writeDataSourceTableCsvStream(ExportDatabaseTableToCsvRequest requestData,
                                             XPrincipal principal, OutputStream outputStream)
      throws Exception
   {
      String datasourcePath = requestData.getDatasourcePath();
      AssetEntry tableEntry = requestData.getTable();

      // Deny before any datasource lookup or query execution; ResponseStatusException (like the
      // 400 guard below) so the denial surfaces as a clean 403 — RawDataController has no
      // @ExceptionHandler and a bare SecurityException would become an opaque 500.
      if(!dataSourceService.checkPermission(datasourcePath, ResourceAction.READ, principal)) {
         throw new ResponseStatusException(
            HttpStatus.FORBIDDEN, "Access denied to data source: " + datasourcePath);
      }

      // Fail fast with a diagnosable 400 when the request carries no table asset entry.
      // Callers (e.g. the WIZ annotation profiler) may omit it; without this guard setupTable
      // dereferences a null AssetEntry and throws an opaque NullPointerException (HTTP 500).
      // The guard runs before any CSV bytes are written, so the response status is not yet
      // committed and Spring can return a clean 400 Bad Request.
      if(tableEntry == null) {
         throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "Export request for data source \"" + datasourcePath + "\" is missing the table asset entry.");
      }

      XDataSource dataSource = xrepository.getDataSource(datasourcePath);

      if(!(dataSource instanceof JDBCDataSource)) {
         throw new Exception("Data source " + datasourcePath + " not found.");
      }

      JDBCQuery query = new JDBCQuery();
      UniformSQL sql = new UniformSQL();
      query.setSQLDefinition(sql);
      query.setDataSource(dataSource);
      query.setMaxRows(RAW_DATA_MAX_ROW);

      WizJdbcTableSql.setupTable(query, tableEntry, xrepository, principal);

      AssetRepository assetRepository = AssetUtil.getAssetRepository(false);
      AssetEntry.Selector selector =
         new AssetEntry.Selector(AssetEntry.Type.DATA, AssetEntry.Type.PHYSICAL);
      AssetEntry[] entries = assetRepository.getEntries(
         tableEntry, principal, ResourceAction.READ, selector);

      if(entries == null || entries.length == 0) {
         throw new RuntimeException("No columns found.");
      }

      setupColumns(query, entries);

      XDataService service = XRepository.getRepository();
      XNode result = service.execute(principal.getName(), query, null, principal, true, null);

      writeCsvContent(new XNodeTableLens(result), outputStream, null);
   }

   private void setupColumns(JDBCQuery query, AssetEntry[] entries) {
      if(query == null || entries == null) {
         return;
      }

      UniformSQL sql = (UniformSQL) query.getSQLDefinition();
      JDBCSelection selection = (JDBCSelection) sql.getSelection();

      for(AssetEntry entry : entries) {
         String table = sql.getTableAlias(0);
         String path = Tool.buildString(table, ".", entry.getProperty("attribute"));
         selection.addColumn(path);
         selection.setTable(path, table);
         selection.setType(path,
                           entry.getProperty("dtype") != null ? entry.getProperty("dtype") : XField.STRING_TYPE);
      }
   }

   /**
    * The table read returned no lens. When the query layer recorded why, that is a user-fixable
    * failure of the table's own definition (a condition or expression the database or script
    * engine rejected), so it is an {@link IllegalArgumentException} the wiz error advice answers
    * with 400 and the cause; without a recorded cause nothing says it is user-fixable.
    */
   private static RuntimeException producedNoData(String tableName, String cause) {
      if(cause == null || cause.isBlank()) {
         return new RuntimeException("Table " + tableName + " produced no data.");
      }

      return new IllegalArgumentException("Table " + tableName + " produced no data: " + cause);
   }

   /**
    * Wraps an export failure with the table name and classifies it for
    * {@code WizControllerErrorHandler}. A user-fixable failure keeps the cause in a 400
    * ({@link IllegalArgumentException}): one already raised as such (a failed query, a read that
    * stopped on a database error, a table that is not there), and any failure whose cause chain
    * holds a script, expression, message or SQL error, which the table's own definition or data
    * caused. A read that was only interrupted is a 503 ({@link RetryableExportException}). Anything
    * else (a NullPointerException, say) stays a plain {@code RuntimeException}, a logged 500 for a
    * genuine StyleBI bug. Wrapping everything in a plain {@code RuntimeException} turned every
    * user-fixable failure into a cause-less 500 (Bug #83813). A failure after the first byte was
    * written cannot be classified: the response is already committed.
    */
   private static RuntimeException exportFailure(String tableName, Exception e) {
      String message = "Failed to export worksheet table '" + tableName + "': " + e.getMessage();

      if(e instanceof RetryableExportException) {
         return new RetryableExportException(message, e);
      }

      return e instanceof IllegalArgumentException || isUserFixable(e)
         ? new IllegalArgumentException(message, e) : new RuntimeException(message, e);
   }

   private static boolean isUserFixable(Throwable e) {
      Throwable t = e;

      for(int depth = 0; t != null && depth < 16; depth++, t = t.getCause()) {
         if(t instanceof ScriptException || t instanceof MessageException ||
            t instanceof SQLException)
         {
            return true;
         }
      }

      return false;
   }

   /**
    * A read that was interrupted, not one that cannot succeed: the caller can ask again. Answered
    * as 503 by {@code WizControllerErrorHandler}, which sends the reason in {@code error}; the
    * message is the reason alone so callers that print {@code getMessage()} stay readable.
    */
   public static final class RetryableExportException extends ResponseStatusException {
      public RetryableExportException(String message, Throwable cause) {
         super(HttpStatus.SERVICE_UNAVAILABLE, message, cause);
      }

      @Override
      public String getMessage() {
         return getReason();
      }
   }

   private void writeCsvContent(TableLens lens, OutputStream outputStream,
                                Consumer<List<String>> warningsSink)
      throws IOException
   {
      int loadRows =
         Integer.parseInt(SreeEnv.getProperty(WizUtil.ANNOTATION_RAW_DATA_MAX_ROW, "100000"));

      if(Util.getOrganizationMaxRow() > 0) {
         loadRows = Math.min(loadRows, Util.getOrganizationMaxRow() + 1);
      }

      lens.moreRows(loadRows);

      int rowCount = lens.getRowCount();
      int colCount = lens.getColCount();

      // Bug #82969: moreRows does not throw when the query fails part-way or is cancelled, it
      // just stops with the rows read so far. Check before the first byte is written so the
      // caller can still answer with an error instead of a short file passed off as complete.
      checkReadCompleted(lens, rowCount, loadRows);

      // Bug #79596: the lens cuts every cell over max.cell.size while it is read below, so scan
      // the uncut values first and report before any byte is streamed.
      if(warningsSink != null) {
         warningsSink.accept(
            ExportCellCapScanner.scan(lens, Util.getOrganizationMaxCellSize()));
      }

      try(BufferedWriter writer =
             new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8))) {
         for(int row = 0; row < rowCount; row++) {
            for(int col = 0; col < colCount; col++) {
               if(col > 0) {
                  writer.write(',');
               }

               Object value = lens.getObject(row, col);
               writeCsvCell(writer, Tool.toString(value));
            }

            writer.write('\n');

            if(row % 1000 == 999) {
               writer.flush();
            }
         }
      }
      finally {
         // each cut cell queued a user message on this pooled thread; nothing reads them here
         CoreTool.clearUserMessage();
      }
   }

   /**
    * Never let a cut-short read pass as a complete export, the same check
    * WorksheetPreviewService applies to a preview. A failure that only happens after the rows
    * this export is meant to write (the row cap) were already loaded leaves a complete file, so it
    * is not an error.
    *
    * @param rowCount the lens' row count after {@code moreRows}; negative while more rows follow
    *                 (the cap was reached)
    * @param loadRows the number of rows the export asked the lens to load
    */
   private void checkReadCompleted(TableLens lens, int rowCount, int loadRows) {
      if(!AssetDataCache.isCancelled(lens) || rowCount < 0 || rowCount >= loadRows) {
         return;
      }

      String cause = loadFailureCause(lens);

      if(cause != null) {
         // user-fixable (a bad expression, a bad query): IllegalArgumentException so the wiz error
         // advice answers 400 {error} with the cause instead of a cause-less 500
         throw new IllegalArgumentException(
            "the query failed while its rows were being read: " + cause,
            AssetDataCache.getLoadException(lens));
      }

      throw new RetryableExportException(
         "the read was cancelled before it finished (the query was stopped, e.g. the worksheet " +
         "was closed or loading was cancelled), so the rows are incomplete. Retry.", null);
   }

   /**
    * The root-cause text of the database/expression error that stopped a lens from loading its
    * rows (Bug #82969, #83813), or {@code null} when no load failure was recorded. Such a failure
    * never makes {@code moreRows} throw; the lens just stops with the rows read so far. Shared by
    * the export's completeness check and {@code WorksheetTableService}'s build-time probe so both
    * read the same signal.
    */
   static String loadFailureCause(TableLens lens) {
      Exception loadException = AssetDataCache.getLoadException(lens);
      return loadException == null ? null : XNodeTableLens.getRootCauseMessage(loadException);
   }

   private void writeCsvCell(BufferedWriter writer, String cell) throws IOException {
      if(cell == null) {
         return;
      }

      if(cell.contains(",") || cell.contains("\"") || cell.contains("\n")) {
         writer.write('"');
         writer.write(cell.replace("\"", "\"\""));
         writer.write('"');
      }
      else {
         writer.write(cell);
      }
   }

   private final XRepository xrepository;
   private final AssetRepository assetRepository;
   private final DataSourceService dataSourceService;
   private static final int RAW_DATA_MAX_ROW = 10000;
   private static final Logger LOG = LoggerFactory.getLogger(RawDataService.class);
}
