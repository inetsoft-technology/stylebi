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
package inetsoft.web.composer;

import inetsoft.report.TableLens;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.event.AssetEventUtil;
import inetsoft.sree.security.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.web.composer.ws.WorksheetOpenAssetService;
import inetsoft.web.portal.controller.database.QueryManagerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.Point;
import java.security.Principal;
import java.util.*;

/**
 * Columns and sample rows of one database table. The rows come from a temporary worksheet with a
 * single table that runs as the requesting user, the same way a table dragged into a worksheet
 * runs, so that the same permissions and row and column level security (VPM) apply.
 */
@Service
public class TablePreviewService {
   public TablePreviewService(AssetRepository assetRepository, SecurityEngine securityEngine,
                              QueryManagerService queryManagerService)
   {
      this.assetRepository = assetRepository;
      this.securityEngine = securityEngine;
      this.queryManagerService = queryManagerService;
   }

   /**
    * @param dataSource the name of the data source.
    * @param path       the asset tree path of the table, which starts with the data source name.
    *
    * @return the preview, or null if the user can see no such table.
    */
   public TablePreviewModel getPreview(String dataSource, String path, Principal principal)
      throws Exception
   {
      SourceInfo source = new SourceInfo(SourceInfo.PHYSICAL_TABLE, dataSource, dataSource);
      // must come first: neither the metadata listing nor the query execution checks it
      queryManagerService.checkSourceReadPermission(source, principal);
      AssetEntry table = findTable(dataSource, path, principal);

      if(table == null) {
         return null;
      }

      // the listing omits the columns that VPM hides from this user
      AssetEntry[] columns =
         assetRepository.getEntries(table, principal, ResourceAction.READ);

      if(columns.length == 0) {
         return null;
      }

      List<TablePreviewModel.Column> models = Arrays.stream(columns)
         .map(c -> new TablePreviewModel.Column(c.getProperty("attribute"), c.getProperty("dtype")))
         .toList();
      TablePreviewModel.RowsStatus status = TablePreviewModel.RowsStatus.NOT_PERMITTED;
      List<String> headers = new ArrayList<>();
      List<List<String>> rows = new ArrayList<>();

      // rows only for a user who could put the table in a worksheet and read it there
      if(securityEngine.checkPermission(
         principal, ResourceType.WORKSHEET, "*", ResourceAction.ACCESS))
      {
         try {
            status = loadRows(columns, principal, headers, rows);
         }
         catch(Exception e) {
            LOG.warn("Failed to load sample rows of {}", path, e);
            status = TablePreviewModel.RowsStatus.UNAVAILABLE;
            headers.clear();
            rows.clear();
         }
      }

      return new TablePreviewModel(
         table.getProperty(XSourceInfo.CATALOG), table.getProperty(XSourceInfo.SCHEMA),
         table.getProperty(XSourceInfo.TABLE_TYPE), models, status, headers, rows);
   }

   /**
    * Walk down from the data source to the table. The entry that is returned was built by the
    * server, so none of its properties come from the client.
    */
   private AssetEntry findTable(String dataSource, String path, Principal principal)
      throws Exception
   {
      AssetEntry entry = new AssetEntry(
         AssetRepository.QUERY_SCOPE, AssetEntry.Type.DATA_SOURCE, dataSource, null);
      entry.setProperty("prefix", dataSource);

      while(entry != null && entry.getType() != AssetEntry.Type.PHYSICAL_TABLE) {
         AssetEntry next = null;

         for(AssetEntry child : assetRepository.getEntries(entry, principal, ResourceAction.READ)) {
            boolean onPath = child.getType() == AssetEntry.Type.PHYSICAL_TABLE ?
               path.equals(child.getPath()) :
               child.getType() == AssetEntry.Type.PHYSICAL_FOLDER &&
                  path.startsWith(child.getPath() + "/");

            if(onPath) {
               next = child;
               break;
            }
         }

         entry = next;
      }

      return entry;
   }

   private TablePreviewModel.RowsStatus loadRows(AssetEntry[] columns, Principal principal,
                                                 List<String> headers, List<List<String>> rows)
      throws Exception
   {
      Worksheet ws = new Worksheet();
      AbstractTableAssembly table = WorksheetOpenAssetService.createTable(
         ws, principal, principal, columns, new Point(0, 0),
         sinfo -> queryManagerService.checkSourceReadPermission(sinfo, principal), null, null);

      if(table == null) {
         return TablePreviewModel.RowsStatus.UNAVAILABLE;
      }

      table.setMaxRows(MAX_ROWS);
      ws.addAssembly(table);
      AssetQuerySandbox box = createSandbox(ws, principal);

      try {
         // a condition whose variable has no value is dropped by the query, so do not run it
         if(box.getAllVariables(new VariableTable()).length > 0) {
            return TablePreviewModel.RowsStatus.UNAVAILABLE;
         }

         // runtime mode: a failed query throws, rather than returning a placeholder table
         TableLens lens = box.getTableLens(table.getName(), AssetQuerySandbox.RUNTIME_MODE);

         if(lens == null) {
            return TablePreviewModel.RowsStatus.UNAVAILABLE;
         }

         lens.moreRows(MAX_ROWS);
         int columnCount = lens.getColCount();

         for(int col = 0; col < columnCount; col++) {
            headers.add(format(lens.getObject(0, col)));
         }

         for(int row = 1; row <= MAX_ROWS && lens.moreRows(row); row++) {
            List<String> values = new ArrayList<>(columnCount);

            for(int col = 0; col < columnCount; col++) {
               values.add(format(lens.getObject(row, col)));
            }

            rows.add(values);
         }

         return TablePreviewModel.RowsStatus.OK;
      }
      finally {
         box.dispose();
      }
   }

   AssetQuerySandbox createSandbox(Worksheet ws, Principal principal) {
      return new AssetQuerySandbox(ws, (XPrincipal) principal, new VariableTable());
   }

   private static String format(Object value) {
      String text = AssetUtil.format(value);
      return text.length() > MAX_CELL ? text.substring(0, MAX_CELL) : text;
   }

   static final int MAX_ROWS = 50;
   private static final int MAX_CELL = 500;
   private static final Logger LOG = LoggerFactory.getLogger(TablePreviewService.class);
   private final AssetRepository assetRepository;
   private final SecurityEngine securityEngine;
   private final QueryManagerService queryManagerService;
}
