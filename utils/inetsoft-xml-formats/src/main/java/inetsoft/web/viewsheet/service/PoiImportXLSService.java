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
package inetsoft.web.viewsheet.service;

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.TableLens;
import inetsoft.report.composition.*;
import inetsoft.report.composition.execution.VSFormatTableLens;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.table.TableHighlightAttr;
import inetsoft.report.io.viewsheet.excel.PoiExcelVSUtil;
import inetsoft.report.lens.AttributeTableLens;
import inetsoft.report.style.TableStyle;
import inetsoft.uql.asset.Assembly;
import inetsoft.uql.util.filereader.ExcelDateUtil;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.controller.table.BaseTableLoadDataService;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.xmlbeans.impl.schema.SchemaTypeSystemImpl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PoiImportXLSService implements ImportXLSService {
   static {
      SchemaTypeSystemImpl.METADATA_PACKAGE_GEN = "inetsoft/xml/org/apache/xmlbeans/metadata";
   }

   @Override
   public void updateViewsheet(Path excelPath, String type, RuntimeViewsheet rvs, String linkUri,
                               CommandDispatcher dispatcher, CoreLifecycleService coreLifecycleService,
                               Catalog catalog, List<String> assemblies, Set<String> notInRange)
      throws Exception
   {
      ImportXLSResult result = importWorkbook(excelPath, type, rvs, linkUri, dispatcher,
                                              coreLifecycleService, catalog);
      assemblies.addAll(result.notFound());
      notInRange.addAll(result.notInRange());
   }

   @Override
   public ImportXLSResult importWorkbook(Path excelPath, String type, RuntimeViewsheet rvs,
                                         String linkUri, CommandDispatcher dispatcher,
                                         CoreLifecycleService coreLifecycleService,
                                         Catalog catalog)
      throws Exception
   {
      Workbook wb = initWorkbook(excelPath, type);

      try {
         Scope scope = openScope(wb, catalog);

         if(scope.sheet == null) {
            throw new FileNotFoundException();
         }

         Viewsheet vs = rvs.getViewsheet();
         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();
         Collector out = new Collector();

         if(box.isPresent()) {
            updateViewsheet(rvs, vs, box.get(), linkUri, dispatcher, coreLifecycleService, scope,
                            out);
         }

         return new ImportXLSResult(out.tables, out.notFound, out.notInRange);
      }
      finally {
         close(wb);
      }
   }

   @Override
   public ImportXLSInspection inspect(Path excelPath, String type, RuntimeViewsheet rvs,
                                      Catalog catalog)
      throws Exception
   {
      Workbook wb = initWorkbook(excelPath, type);

      if(wb == null) {
         return new ImportXLSInspection(false, false, false, List.of());
      }

      try {
         Scope scope = openScope(wb, catalog);
         List<ImportXLSInspection.TableCheck> tables = new ArrayList<>();
         Optional<ViewsheetSandbox> box = rvs.getViewsheetSandbox();

         if(scope.sheet != null && box.isPresent()) {
            // getTableData consumes the backup names it matches; work on a copy
            Scope scratch = new Scope(scope.sheet, scope.bSheet, scope.sheetNames,
                                      scope.bSheetNames == null ?
                                         null : new HashMap<>(scope.bSheetNames));
            inspectTables(rvs.getViewsheet(), box.get(), scratch, tables);
         }

         return new ImportXLSInspection(true, scope.sheet != null, scope.bSheet != null, tables);
      }
      finally {
         close(wb);
      }
   }

   private Scope openScope(Workbook wb, Catalog catalog) {
      String sheetName = catalog.getString("Current View");
      Sheet sheet = wb == null ? null : wb.getSheet(sheetName);
      Sheet bSheet = wb == null ? null : wb.getSheet(sheetName + "_Backup");

      if(sheet == null) {
         return new Scope(null, bSheet, null, null);
      }

      return new Scope(sheet, bSheet, PoiExcelVSUtil.getSheetNames(sheet),
                       // Bug #74352: absent when the file has no backup sheet
                       bSheet == null ? null : PoiExcelVSUtil.getSheetNames(bSheet));
   }

   /**
    * Checks each table against the file with the same code the import runs: the same existence
    * test and the same row reader ({@link #getTableData}), so what is reported is what an import
    * would do.
    */
   private void inspectTables(Viewsheet vs, ViewsheetSandbox box, Scope scope,
                              List<ImportXLSInspection.TableCheck> out)
      throws Exception
   {
      for(Assembly assembly : vs.getAssemblies()) {
         if(assembly instanceof Viewsheet) {
            inspectTables((Viewsheet) assembly, box, scope, out);
            continue;
         }

         if(!(assembly instanceof TableVSAssembly)) {
            continue;
         }

         TableVSAssembly vsAssembly = (TableVSAssembly) assembly;
         String name = vsAssembly.getAbsoluteName();
         TableVSAssemblyInfo tinfo = (TableVSAssemblyInfo) vsAssembly.getVSAssemblyInfo();
         boolean visible = tinfo.isVisible(true);
         FormTableLens table = box.getFormTableLens(name);
         boolean inFile = isAssemblyExist(vsAssembly, scope.sheetNames);
         int lensColumns = table == null ? 0 : table.getColCount();
         int dataRows = 0;
         int namedRows = 0;
         int unbacked = 0;
         int fileColumns = -1;

         if(visible && inFile && table != null) {
            TableStats stats = new TableStats();
            List<FormTableRow> rows =
               getTableData(vsAssembly, scope.sheet, scope.bSheet, scope.sheetNames,
                            scope.bSheetNames, new HashSet<>(), table, tinfo, stats);
            dataRows = rows == null ? 0 : Math.max(0, rows.size() - 1);
            namedRows = stats.namedRows;
            unbacked = stats.unbackedRows;
            fileColumns = headerColumnCount(
               getValidCellName(vsAssembly, scope.sheetNames), scope);
         }

         out.add(new ImportXLSInspection.TableCheck(name, visible, table != null, inFile,
                                                    dataRows,
                                                    table == null ? 0 : table.getRowCount() -
                                                       table.getHeaderRowCount(),
                                                    namedRows, unbacked, fileColumns,
                                                    lensColumns));
      }
   }

   /**
    * Update whole viewsheet.
    */
   private void updateViewsheet(RuntimeViewsheet rvs, Viewsheet vs, ViewsheetSandbox box,
                                String linkUri, CommandDispatcher dispatcher,
                                CoreLifecycleService coreLifecycleService, Scope scope,
                                Collector out)
      throws Exception
   {
      Assembly[] vsAssemblies = vs.getAssemblies();

      for(Assembly assembly : vsAssemblies) {
         if(assembly instanceof Viewsheet) {
            updateViewsheet(rvs, (Viewsheet) assembly, box, linkUri, dispatcher,
                            coreLifecycleService, scope, out);
            continue;
         }

         VSAssembly vsAssembly = (VSAssembly) assembly;
         String name = vsAssembly.getAbsoluteName();

         VSAssemblyInfo vsInfo = vsAssembly.getVSAssemblyInfo();

         if(!vsInfo.isVisible(true)) {
            if(vsAssembly instanceof TableVSAssembly &&
               ((TableVSAssemblyInfo) vsInfo).isForm())
            {
               out.tables.add(ImportXLSResult.TableResult.of(
                  name, ImportXLSResult.Outcome.SKIPPED_INVISIBLE));
            }

            continue;
         }

         if(!isAssemblyExist(vsAssembly, scope.sheetNames)) {
            if(!VSUtil.isInTab(vsAssembly) ||
               VSUtil.isVisibleInTab(vsAssembly, vs, rvs != null && rvs.isRuntime())) {
               out.notFound.add(name);

               if(vsAssembly instanceof TableVSAssembly &&
                  ((TableVSAssemblyInfo) vsInfo).isForm())
               {
                  out.tables.add(ImportXLSResult.TableResult.of(
                     name, ImportXLSResult.Outcome.NOT_IN_FILE));
               }
            }

            continue;
         }

         if(vsAssembly instanceof TableVSAssembly) {
            TableVSAssemblyInfo tinfo =
               (TableVSAssemblyInfo) vsAssembly.getVSAssemblyInfo();

            FormTableLens table = box.getFormTableLens(name);

            if(table == null) {
               out.tables.add(ImportXLSResult.TableResult.of(
                  name, ImportXLSResult.Outcome.NOT_A_FORM_TABLE));
            }
            else {
               List<FormTableRow> data = getTableData((TableVSAssembly) vsAssembly, scope.sheet,
                                                      scope.bSheet, scope.sheetNames,
                                                      scope.bSheetNames, out.notInRange, table,
                                                      tinfo, null);

               if(out.notInRange.contains(name)) {
                  out.tables.add(ImportXLSResult.TableResult.of(
                     name, ImportXLSResult.Outcome.NOT_IN_RANGE));
                  continue;
               }

               if(data == null) {
                  out.tables.add(ImportXLSResult.TableResult.of(
                     name, ImportXLSResult.Outcome.NOT_IN_FILE));
                  continue;
               }

               // reload table data by the excel data
               List<FormTableRow> deleted =
                  getDeleteRows((TableVSAssembly) vsAssembly, scope.bSheet, scope.bSheetNames,
                                table);
               table.init(data);
               table.addDeleteRows(deleted);
               out.tables.add(count(name, data, deleted));
               AttributeTableLens atbl = new AttributeTableLens(table);
               atbl.setRowBorderColor(VSAssemblyInfo.DEFAULT_BORDER_COLOR);
               atbl.setColBorderColor(VSAssemblyInfo.DEFAULT_BORDER_COLOR);
               TableLens temp = atbl;

               String sname = tinfo.getTableStyle();
               inetsoft.report.style.TableStyle style = VSUtil.getTableStyle(sname);

               if(style != null) {
                  style = (TableStyle) style.clone();
                  style.setTable(temp);
                  temp = style;
               }

               FormatInfo finfo = vsAssembly.getFormatInfo();

               if(finfo != null && !finfo.isEmpty()) {
                  temp = new VSFormatTableLens(box, name, temp, true);
               }

               TableHighlightAttr highlight = tinfo.getHighlightAttr();

               if(highlight != null) {
                  highlight.replaceVariables(box.getAllVariables());
                  highlight.setConditionTable(atbl);
                  temp = highlight.createFilter(temp);
               }

               VSAssemblyInfo info = VSEventUtil.getAssemblyInfo(rvs, vsAssembly);
               coreLifecycleService.refreshVSAssembly(rvs, vsAssembly.getAbsoluteName(), dispatcher);
               BaseTableLoadDataService.loadTableData(rvs, name, 0, 0,
                                                      table.getRowCount(), linkUri,
                                                      dispatcher);

               // TODO Refresh scripts
//               for(int r = 1; r < table.getRowCount(); r ++) {
//                  if(table.row(r).getRowState() != FormTableRow.CHANGED &&
//                     table.row(r).getRowState() != FormTableRow.ADDED)
//                  {
//                     continue;
//                  }
//
//                  for(int l = 0; l < table.getColCount(); l++) {
//                     EditFormTableEvent.TableScriptEvent event =
//                        new EditFormTableEvent().new TableScriptEvent(name, r, l);
//                     box.dispatchEvent(event, command, rvs);
//                  }
//               }
            }
         }
      }
   }

   private static ImportXLSResult.TableResult count(String name, List<FormTableRow> data,
                                                    List<FormTableRow> deleted)
   {
      int added = 0;
      int changed = 0;
      int unchanged = 0;

      // data.get(0) is the header row the importer copies from the live lens
      for(int i = 1; i < data.size(); i++) {
         switch(data.get(i).getRowState()) {
         case FormTableRow.ADDED -> added++;
         case FormTableRow.CHANGED -> changed++;
         default -> unchanged++;
         }
      }

      return new ImportXLSResult.TableResult(name, ImportXLSResult.Outcome.IMPORTED, added, changed,
                                             unchanged, deleted.size(), data.size() - 1);
   }

   /**
    * Init workbook by the file. The stream is closed before this returns: the workbook is read
    * into memory, and an open handle would keep a caller from deleting the file on Windows.
    */
   private Workbook initWorkbook(Path excelPath, String fileType) {
      Workbook wb = null;

      try(InputStream ifile = new BufferedInputStream(Files.newInputStream(excelPath))) {
         if("xls".equals(fileType) || "xlsx".equals(fileType)) {
            wb = WorkbookFactory.create(ifile);
         }
         else {
            throw new Exception("Not a Excel file.");
         }
      }
      catch(Exception ex) {
         if(LOG.isDebugEnabled()) {
            LOG.warn("Failed to initialize Excel workbook", ex);
         }
         else {
            LOG.warn("Failed to initialize Excel workbook: {}", ex.getMessage());
         }
      }

      return wb;
   }

   private static void close(Workbook wb) {
      if(wb != null) {
         try {
            wb.close();
         }
         catch(Exception ex) {
            LOG.debug("Failed to close Excel workbook", ex);
         }
      }
   }

   /**
    * Check the assembly whether exists in current excel.
    */
   private boolean isAssemblyExist(VSAssembly assembly, Map<String, Name> sheetNames) {
      if(sheetNames == null) {
         return false;
      }

      if(assembly instanceof TableVSAssembly) {
         String assemblyName = getValidCellName(assembly, sheetNames);
         Name name = sheetNames.get(assemblyName);

         if(name == null && (assembly instanceof TableVSAssembly)) {
            name = sheetNames.get(assemblyName + "_Header");

            if(name == null) {
               Set<String> set = sheetNames.keySet();

               for(String keyName : set) {
                  if(keyName.matches(assemblyName + "\\.\\d*_TR")) {
                     return true;
                  }
               }
            }
         }

         if(name == null || name.isDeleted()) {
            return false;
         }
      }

      return true;
   }

   /**
    * Get related table data from the excel for target table.
    * @param assembly the specified table assembly.
    * @param sheet the edit excel sheet.
    * @param bSheet the backup sheet of excel.
    * @param tableLens the spcified form table.
    * @param stats if not null, receives how many of the file's rows carry a row name and how many
    *              of those have no row in the backup sheet.
    */
   private List<FormTableRow> getTableData(TableVSAssembly assembly, Sheet sheet, Sheet bSheet,
                                           Map<String, Name> sheetNames,
                                           Map<String, Name> bSheetNames,
                                           Set<String> notInRange,
                                           FormTableLens tableLens,
                                           TableVSAssemblyInfo tinfo, TableStats stats)
   {
      String tName = getValidCellName(assembly, sheetNames);
      ColumnOption[] options = PoiExcelVSUtil.getTableOption(tinfo);
      Name tableName = sheetNames.get(tName);
      Name tableHeaderName = sheetNames.get(tName + "_Header");

      Cell tableTitleCell = tableName == null ?
         null : PoiExcelVSUtil.getCellByName(tableName, sheet);
      Cell tableHeaderCell = tableHeaderName == null ?
         null : PoiExcelVSUtil.getCellByName(tableHeaderName, sheet);
      int colCount = tableLens.getColCount();
      int firstRow = tableHeaderCell != null ? tableHeaderCell.getRowIndex() :
         tableTitleCell != null ? tableTitleCell.getRowIndex() + 1 : -1;
      int firstCol = tableTitleCell != null ? tableTitleCell.getColumnIndex() :
         tableHeaderCell != null ? tableHeaderCell.getColumnIndex() : -1;

      if(firstRow == -1 || firstCol == -1) {
         Name rowName = getTableFirstRowName(tName, sheetNames);

         if(rowName == null) {
            return null;
         }

         Cell rowCell = PoiExcelVSUtil.getCellByName(rowName, sheet);
         firstRow = rowCell.getRowIndex();
         firstCol = rowCell.getColumnIndex();
      }

      boolean end = false;

      boolean noHeader = tableHeaderName == null;
      int rowIdx = noHeader ? 0 : 1;
      int rowRefOffset = 0;

      List<FormTableRow> tableData = new ArrayList<>();

      if(colCount == 0) {
         return tableData;
      }

      // get table header from tablelens
      Object[] titleData = new Object[colCount];

      for(int k = 0; k < colCount; k++) {
         titleData[k] = tableLens.getObject(0, k);
      }

      FormTableRow titleRow = new FormTableRow(titleData, 0);
      titleRow.setRowState(FormTableRow.OLD);
      tableData.add(titleRow);

      int[] realColIdx = getRealColIdx(firstRow, firstCol, colCount, sheet);

      while(!end) {
         if(isTableEnd(firstRow, firstCol, rowIdx, colCount, sheet)) {
            end = true;
            continue;
         }

         if(isBlank(firstRow, firstCol, rowIdx, colCount, sheet)) {
            rowIdx++;
            rowRefOffset ++;
            continue;
         }

         Cell firstColCell = getCell(firstRow + rowIdx, firstCol, sheet);
         Name name = PoiExcelVSUtil.getCellName(firstColCell, sheet);
         Object[] data = new Object[colCount];

         for(int i = 0; i < colCount; i++) {
            Cell rowCell = getCell(firstRow + rowIdx, realColIdx[i], sheet);
            Object cellVal = PoiExcelVSUtil.getCellValue(rowCell);

            if(rowIdx > 0) {
               Class<?> cls = getColumnType(tableLens, i);

               if(cls == null && Tool.isDateClass(cellVal.getClass())) {
                  CellStyle style = rowCell.getCellStyle();
                  String pattern = style.getDataFormatString();
                  // if the date format is "yyyy-mm-dd" in excel,
                  // but we will get "yyyy\-mm\-dd" formt form the cell use POI,
                  // so here we remove the backslash.
                  pattern = Tool.replaceAll(pattern, "\\", "");

                  //fix bug1320054253476
                  if(pattern.contains("-mm")) {
                     pattern = pattern.replace("-mm", "-MM");
                  }
                  else if(pattern.contains("mm-")) {
                     pattern = pattern.replace("mm-", "MM-");
                  }
                  else if(pattern.contains("/mm")) {
                     pattern = pattern.replace("/mm", "/MM");
                  }
                  else if(pattern.contains("mm/")) {
                     pattern = pattern.replace("mm/", "MM/");
                  }

                  SimpleDateFormat sformat = Tool.createDateFormat(pattern);
                  cellVal = sformat.format(cellVal);
               }
               else {
                  cls = Tool.isDateClass(cls) ? cls :
                     cellVal != null && Tool.isDateClass(cellVal.getClass()) ?
                        cellVal.getClass() : cls;

                  Object ncellVal = Tool.getData(cls, cellVal);
                  cellVal = ncellVal != null ? ncellVal :
                     (cellVal != null && !Tool.NULL.equals(cellVal)) ?
                        cellVal : null;
               }

               // POI has a bug that HSSFDateUtil.isCellDateFormatted can not
               // the return correct result always, so the celVal may be get
               // incorrect double value by getCellValue when it's type is date.
               // we need to do something to deal with the situation.
               if(Tool.isDateClass(cls) && cellVal == null) {
                  cellVal = PoiExcelVSUtil.getCellValue(rowCell);

                  if(cellVal instanceof Number) {
                     cellVal = Tool.getData(cls,
                                            ExcelDateUtil.getJavaDate((Double) cellVal, false));
                  }
               }
            }

            if(cellVal instanceof Double && Double.isNaN((Double) cellVal)) {
               cellVal = null;
            }

            data[i] = cellVal;

            if(i < options.length && options[i].isForm() && !options[i].validate(data[i])) {
               notInRange.add(assembly.getAbsoluteName());
            }
         }

         int state = -1;
         Cell stateCell = getCell(firstColCell.getRowIndex() - rowRefOffset,
                                  firstCol, sheet);
         Name stateName = PoiExcelVSUtil.getCellName(stateCell, sheet);

         if(stateName != null) {
            String sname = stateName.getNameName();
            String tPrefix = tName + "_";

            // Bug #74352: strip the table name prefix (which may contain underscores for
            // embedded assemblies) before parsing the row state.
            if(sname.startsWith(tPrefix) && sname.endsWith("_TR")) {
               String middle = sname.substring(tPrefix.length(), sname.length() - 3);
               int lastUnderscore = middle.lastIndexOf('_');

               if(lastUnderscore >= 0) {
                  try {
                     state = Integer.parseInt(middle.substring(lastUnderscore + 1));
                  }
                  catch(NumberFormatException e) {
                     // ignore
                  }
               }
            }
         }

         FormTableRow ftr;
         Name bName = null;

         // Bug #74352: bSheetNames is null when the imported Excel has no backup sheet.
         if(name != null && bSheetNames != null) {
            // import same sheet shouldn't add new cell.(This "_1" is for _backup sheet)
            String nname = name.getNameName() + "_1";
            bName = bSheetNames.get(nname);
            bSheetNames.remove(nname);
         }

         if(stats != null && name != null) {
            stats.namedRows++;

            if(bName == null && state != FormTableRow.ADDED) {
               stats.unbackedRows++;
            }
         }

         // no cell name, must be added row
         if(name == null || bName == null || state == FormTableRow.ADDED) {
            ftr = new FormTableRow(data, -1);
            ftr.setRowState(FormTableRow.ADDED);
            tableData.add(ftr);
            rowIdx++;

            continue;
         }
         // has cell name, compare with the backup table to check the row
         // whether is changed
         else {
            int oidx = PoiExcelVSUtil.getRowIndex(name);

            // now table not include this row for input changed
            if(!tableLens.moreRows(oidx)) {
               oidx = -1;
            }

            ftr = new FormTableRow(data, oidx);
            Cell rCell = PoiExcelVSUtil.getCellByName(bName, bSheet);

            // If need to compare cell value in sheet, should use real column index in sheet instead of
            // column count of tablelens to verify. Because the cell maybe is merge span in sheet. (57280)
            for(int i = 0; i < realColIdx.length; i++) {
               Cell cCell = getCell(firstRow + rowIdx, realColIdx[i], sheet);
               Cell bCell = getCell(rCell.getRowIndex(), realColIdx[i], bSheet);

               if(!PoiExcelVSUtil.compareCell(cCell, bCell) || state == FormTableRow.CHANGED) {
                  ftr.setRowState(FormTableRow.CHANGED);
                  break;
               }
            }
         }

         tableData.add(ftr);
         rowIdx++;
      }

      return tableData;
   }

   /**
    * Get deleted table rows.
    * @param assembly the specified table assembly.
    * @param bSheet the backup sheet.
    * @param tableLens the specified table.
    */
   private List<FormTableRow> getDeleteRows(TableVSAssembly assembly, Sheet bSheet,
                                            Map<String, Name> bSheetNames,
                                            FormTableLens tableLens)
   {
      int colCount = tableLens.getColCount();
      List<FormTableRow> delRows = new ArrayList<>();

      // Bug #74352: no backup sheet means no deleted rows to recover.
      if(bSheetNames == null) {
         return delRows;
      }

      Pattern rowName = backupRowName(getValidCellName(assembly, bSheetNames));

      for(Map.Entry<String, Name> entry : bSheetNames.entrySet()) {
         if(rowName.matcher(entry.getKey()).matches()) {
            FormTableRow delRow = new FormTableRow(colCount);
            Cell rCell = PoiExcelVSUtil.getCellByName(entry.getValue(), bSheet);
            int rowIdx = rCell.getRowIndex();
            int colIdx = rCell.getColumnIndex();
            boolean blank = true;

            for(int i = 0; i < colCount; i++) {
               Cell cell = getCell(rowIdx, colIdx + i, bSheet);
               Object value = PoiExcelVSUtil.getCellValue(cell);
               blank = blank && "".equals(value);
               delRow.set(i, value);
            }

            // the export also names the empty padding rows below the data; they are not rows
            // anyone deleted
            if(!blank) {
               delRow.setRowState(FormTableRow.DELETED);
               delRows.add(delRow);
            }
         }
      }

      return delRows;
   }

   /**
    * The names the export gives the rows of one table in the backup sheet: the table name, the row
    * number, the row state (always present, 1-4: OLD is 1, never 0), and {@code _TR}, followed by the {@code _<n>} suffix
    * {@code OfflineExcelVSExporter.getNextCellName} adds when the main sheet already used the name.
    * Matched in full, state included, so that a table whose name is a prefix of another's ({@code Table1}/
    * {@code Table10}) or the other table's name plus {@code _<n>} ({@code Orders}/{@code Orders_1}) does not take its rows.
    */
   private static Pattern backupRowName(String tableName) {
      return Pattern.compile(Pattern.quote(tableName) + "[._]\\d+[._][1-4]_TR(?:_\\d+)?");
   }

   /**
    * The width of the table's header row in the file, counted over the non-blank cells that follow
    * one another from the header range's first cell (a merged cell counts once). -1 when the file
    * has no header range for the table.
    */
   private int headerColumnCount(String tableName, Scope scope) {
      Name headerName = scope.sheetNames.get(tableName + "_Header");
      Cell first = headerName == null ? null : PoiExcelVSUtil.getCellByName(headerName, scope.sheet);

      if(first == null) {
         return -1;
      }

      int row = first.getRowIndex();
      int col = first.getColumnIndex();
      int count = 0;

      while(col < MAX_COLUMNS) {
         Cell cell = getCell(row, col, scope.sheet);

         if("".equals(PoiExcelVSUtil.getCellValue(cell))) {
            break;
         }

         count++;
         CellRangeAddress addr = PoiExcelVSUtil.getCellMergeRegion(cell);
         col = addr == null ? col + 1 : addr.getLastColumn() + 1;
      }

      return count;
   }

   /** The sheets of the workbook that an import reads, and their named ranges. */
   private static final class Scope {
      Scope(Sheet sheet, Sheet bSheet, Map<String, Name> sheetNames,
            Map<String, Name> bSheetNames)
      {
         this.sheet = sheet;
         this.bSheet = bSheet;
         this.sheetNames = sheetNames;
         this.bSheetNames = bSheetNames;
      }

      final Sheet sheet;
      final Sheet bSheet;
      final Map<String, Name> sheetNames;
      final Map<String, Name> bSheetNames;
   }

   /** What one import collects. */
   private static final class Collector {
      final List<ImportXLSResult.TableResult> tables = new ArrayList<>();
      final List<String> notFound = new ArrayList<>();
      final Set<String> notInRange = new HashSet<>();
   }

   private static final class TableStats {
      int namedRows;
      int unbackedRows;
   }

   private static final int MAX_COLUMNS = 16384;

   /**
    *  Poi not allowed cellName contains ".",  so "." was changed to "\"
    *  in ExcelVSUtil.setCellName function, and "\" will be "_" by Tool.toIdentifier function,
    *  so when import the excel, we need to convert "." to "_" for embedded assembly name to
    *  match the cell names.
    *  @param names the cell names of the sheet. A file written before the exporter changed the
    *               names that Excel does not accept has the assembly's own name.
    */
   private String getValidCellName(VSAssembly assembly, Map<String, Name> names) {
      if(assembly == null) {
         return null;
      }

      String assemblyName = assembly.getAbsoluteName();

      if(assembly.isEmbedded()) {
         assemblyName = assemblyName.replace(".", "_");
      }

      String base = PoiExcelVSUtil.getRangeBaseName(assemblyName);

      if(!base.equals(assemblyName) && names.keySet().stream().anyMatch(
         name -> name.equals(base) || name.startsWith(base + "_")))
      {
         return base;
      }

      return assemblyName;
   }

   /**
    * If the table has no title and header, need find out the first content row
    * in Excel.
    */
   private Name getTableFirstRowName(String name, Map<String, Name> sheetNames) {
      Name rowName = null;
      int min = Integer.MAX_VALUE;
      Pattern p = Pattern.compile(name + "\\.(\\d*)_TR");

      for(Map.Entry<String, Name> e : sheetNames.entrySet()) {
         String keyName = e.getKey();
         Matcher m = p.matcher(keyName);

         if(m.find()) {
            int d = Integer.parseInt(m.group(1));

            if(d < min) {
               min = d;
               rowName  = e.getValue();
            }
         }
      }

      return rowName;
   }

   /**
    * Get the specified cell's next column.
    */
   private int[] getRealColIdx(int rowIdx, int firstColIdx, int colCount,
                               Sheet sheet)
   {
      int[] realColIdx = new int[colCount];
      realColIdx[0] = firstColIdx;

      for(int i = 0 ; i < colCount; i++) {
         if(i == colCount - 1) {
            break;
         }

         Cell cell = getCell(rowIdx, realColIdx[i], sheet);
         CellRangeAddress addr = PoiExcelVSUtil.getCellMergeRegion(cell);

         if(addr == null) {
            realColIdx[i + 1] = realColIdx[i] + 1;
            continue;
         }

         realColIdx[i + 1] = addr.getLastColumn() + 1;
      }

      return realColIdx;
   }

   /**
    * Return <tt>true</tt> if read the row the the rowIdx specified is last row,
    * otherwise, <tt>false</tt>
    */
   private boolean isTableEnd(int firstRow, int firstCol, int rowIdx,
                              int colCount, Sheet sheet)
   {
      boolean end = false;

      if(sheet.getRow(firstRow + rowIdx) == null ||
         getCell(firstRow + rowIdx, firstCol, sheet) == null)
      {
         end = true;
      }
      else {
         boolean blank = true;

         // if table row cells all blank, then the table end
         for(int i = 0; i < colCount; i++) {
            Cell cell = getCell(firstRow + rowIdx, firstCol + i, sheet);
            Name name = null;

            if(i == 0) {
               name = PoiExcelVSUtil.getCellName(cell, sheet);
            }

            if(!"".equals(PoiExcelVSUtil.getCellValue(cell)) || name != null) {
               blank = false;
               break;
            }
         }

         // if row is merged to another row, check the first row in the merged region for data
         if(blank) {
            Optional<CellRangeAddress> mergedCell = sheet.getMergedRegions().stream()
               .filter(region -> region.containsRow(firstRow + rowIdx))
               .findFirst();

            if(mergedCell.isPresent()) {
               int dataRowIndex = mergedCell.get().getFirstRow() - firstRow;

               if(dataRowIndex != rowIdx) {
                  blank = isTableEnd(firstRow, firstCol, dataRowIndex, colCount, sheet);
               }
            }
         }

         end = blank || end;
      }

      return end;
   }

   private boolean isBlank(int firstRow, int firstCol, int rowIdx, int colCount, Sheet sheet) {
      boolean blank = true;

      //check all cells in the row for their values
      for(int i = 0; i < colCount; i++) {
         Cell cell = getCell(firstRow + rowIdx, firstCol + i, sheet);

         if(!"".equals(PoiExcelVSUtil.getCellValue(cell))) {
            blank = false;
            break;
         }
      }

      return blank;
   }

   /**
    * Get cell of speified sheet by the specified row index and column index.
    * @param rowIdx the row index of cell.
    * @param colIdx the column index of cell.
    * @param sheet the specified sheet.
    */
   private Cell getCell(int rowIdx, int colIdx, Sheet sheet) {
      Row row = PoiExcelVSUtil.getRow(rowIdx, sheet);

      return PoiExcelVSUtil.getCell(colIdx, row);
   }

   /**
    * Get table column type by data.
    * @param tableLens the specified tablelens.
    * @param colIdx the specified column index.
    */
   private Class<?> getColumnType(FormTableLens tableLens, int colIdx) {
      Class<?> cls = null;

      for(int i = 1; i < tableLens.getRowCount(); i++) {
         if(tableLens.getObject(i, colIdx) != null) {
            cls = tableLens.getObject(i, colIdx).getClass();
            break;
         }
      }

      return cls;
   }

   private static final Logger LOG = LoggerFactory.getLogger(PoiImportXLSService.class);
}
