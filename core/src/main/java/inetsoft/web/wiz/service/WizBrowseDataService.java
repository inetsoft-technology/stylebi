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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.cluster.*;
import inetsoft.report.composition.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.erm.DataRefWrapper;
import inetsoft.uql.viewsheet.*;
import inetsoft.web.binding.drm.DataRefModel;
import inetsoft.web.composer.BrowseDataController;
import inetsoft.web.composer.model.BrowseDataModel;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.model.WizBrowseDataResponse;
import inetsoft.web.wiz.binding.BindableColumns;
import inetsoft.web.wiz.binding.BindableFieldsService;
import inetsoft.web.wiz.binding.model.BindableTable;
import inetsoft.web.wiz.binding.model.FieldRef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.*;
import java.util.regex.Pattern;

@Service
@ClusterProxy
public class WizBrowseDataService {
   public WizBrowseDataService(ViewsheetService viewsheetService,
                               BindableFieldsService fieldsService)
   {
      this.viewsheetService = viewsheetService;
      this.fieldsService = fieldsService;
   }

   /**
    * Browse distinct values for a worksheet table column, accessed via a VS runtimeId.
    *
    * @param runtimeId           the VS runtime ID (vsId)
    * @param assemblyName        the VS chart/table assembly's own presentation name (e.g.
    *                            "Chart1") — the underlying worksheet table it's bound to is
    *                            resolved internally from the assembly's {@code SourceInfo}
    * @param viewsheetIdentifier the durable asset id, used to restore a reaped runtime; may be null
    * @param dataRefModel        the column ref describing which column to browse
    * @param principal           the current user
    */
   @ClusterProxyMethod(WorksheetEngine.CACHE_NAME)
   public WizBrowseDataResponse browseData(@ClusterProxyKey String runtimeId, String assemblyName,
                                           String viewsheetIdentifier, DataRefModel dataRefModel,
                                           Principal principal)
      throws Exception
   {
      RuntimeViewsheet rvs =
         WizUtil.getViewsheetOrRestore(viewsheetService, runtimeId, viewsheetIdentifier, principal);

      if(rvs == null) {
         throw new IllegalArgumentException("No viewsheet found for runtimeId=" + runtimeId);
      }

      RuntimeWorksheet rws = rvs.getRuntimeWorksheet();

      if(rws == null) {
         throw new IllegalStateException("No RuntimeWorksheet found for VS runtimeId=" + runtimeId);
      }

      String wsTableName = resolveWorksheetTableName(rvs.getViewsheet(), assemblyName);

      BrowseDataController browseDataController = new BrowseDataController();
      DataRef dataRef = dataRefModel.createDataRef();

      if(dataRef == null) {
         throw new IllegalArgumentException("DataRefModel produced a null DataRef");
      }

      ColumnRef columnRef = dataRef instanceof ColumnRef ? (ColumnRef) dataRef : new ColumnRef(dataRef);

      // An unknown column must be refused by name, not browsed: it used to come back as an empty
      // value list, which the caller reads as "the column has no such value". A name that differs
      // only by case is browsed under the column's real spelling.
      String column = columnRef.getAttribute();
      String resolved = resolveColumn(rvs.getID(), assemblyName, column, principal);

      if(resolved != null && !resolved.equals(column)) {
         columnRef = new ColumnRef(new AttributeRef(resolved));
      }

      browseDataController.setColumn(columnRef);
      browseDataController.setName(wsTableName);

      BrowseDataModel model = browseDataController.process(rws.getAssetQuerySandbox());

      // process() returns null for several distinct reasons (an unresolved column, the table lens
      // not being ready yet, or an exception swallowed and only logged inside
      // executeByDataSource()) — none of which we can tell apart here, so the message stays
      // deliberately generic rather than guessing "unknown column" for every case.
      if(model == null) {
         throw new IllegalArgumentException(
            "Browse data returned no result for column '" + columnRef.getAttribute() +
            "' on worksheet table '" + wsTableName + "'");
      }

      WizBrowseDataResponse response = new WizBrowseDataResponse();
      response.setValues(model.values());

      // Echo the runtimeId only when a reaped runtime was restored (id changed) so the client adopts
      // the live runtime for its next edit instead of triggering a second restore.
      if(!runtimeId.equals(rvs.getID())) {
         response.setRuntimeId(rvs.getID());
      }

      return response;
   }

   /**
    * Resolves {@code column} against the columns of the assembly's source: a case-only difference
    * becomes the real spelling, an unknown name is refused. A name that is not a source column
    * but is shaped like an aggregate header ({@code Sum(Total)}) is a measure, not a column a
    * condition value can be resolved against; it is refused naming it. The check fails open when
    * the column listing is unavailable.
    *
    * @param runtimeId the live runtime id ({@code rvs.getID()}).
    */
   String resolveColumn(String runtimeId, String assemblyName, String column, Principal principal) {
      if(column == null || column.isBlank()) {
         return column;
      }

      try {
         List<BindableTable> tables = fieldsService.list(runtimeId, assemblyName, principal);
         List<FieldRef> canonical = BindableColumns.canonicalize(
            tables, assemblyName, null,
            List.of(new FieldRef(column, "dimension", null, null, null, null, null, null,
                                 null, null, null, null, null, null)));
         String resolved = canonical.get(0).column();
         BindableColumns.requireSourceColumns(tables, assemblyName, List.of(resolved));
         return resolved;
      }
      catch(IllegalArgumentException e) {
         if(FORMULA_HEADER.matcher(column).matches()) {
            throw new IllegalArgumentException(
               "'" + column + "' is not a source column of '" + assemblyName + "'; a measure " +
               "header cannot be resolved as a condition value column. " + e.getMessage(), e);
         }

         throw e;
      }
      catch(Exception e) {
         LOG.debug("Could not list bindable columns for {}; skipping the column check",
                   assemblyName, e);
         return column;
      }
   }

   /**
    * Resolves the worksheet table name that {@code assemblyName} (the VS chart's own presentation
    * name, e.g. "Chart1") is bound to. {@link BrowseDataController#process} looks its {@code name}
    * up against the base WORKSHEET's own assemblies — a different namespace — so passing the chart
    * name through unresolved always misses (silently: it returns null instead of erroring). Gates on
    * {@code BindableVSAssembly} (not {@code DataVSAssembly}) so Output assemblies (Text/Gauge — a
    * sibling hierarchy that never {@code instanceof DataVSAssembly}) resolve too, mirroring the same
    * widening {@code WizVsService} already applies for {@code applyConditionModel} and its own
    * {@code wsTableName} lookup. Package-private for unit testing.
    */
   String resolveWorksheetTableName(Viewsheet vs, String assemblyName) {
      VSAssembly chartAssembly = vs != null ? vs.getAssembly(assemblyName) : null;

      if(!(chartAssembly instanceof BindableVSAssembly bindableAssembly)) {
         throw new IllegalArgumentException(
            "No chart assembly named '" + assemblyName + "' found in the viewsheet");
      }

      String wsTableName = bindableAssembly.getTableName();

      if(wsTableName == null) {
         throw new IllegalStateException(
            "Chart assembly '" + assemblyName + "' has no bound worksheet table");
      }

      return wsTableName;
   }

   private static final Pattern FORMULA_HEADER = Pattern.compile("^[A-Za-z][A-Za-z ]*[(].*[)]$");
   private static final Logger LOG = LoggerFactory.getLogger(WizBrowseDataService.class);
   private final ViewsheetService viewsheetService;
   private final BindableFieldsService fieldsService;
}
