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

import inetsoft.report.internal.Util;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.ResourceAction;
import inetsoft.uql.*;
import inetsoft.uql.jdbc.JDBCQuery;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.schema.XTypeNode;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.util.DataCache;
import inetsoft.util.Tool;
import inetsoft.web.portal.controller.database.DataSourceService;
import inetsoft.web.wiz.model.ColumnValuesExistResponse;
import inetsoft.web.wiz.model.ColumnValuesResponse;
import inetsoft.web.wiz.request.ColumnValuesExistRequest;
import inetsoft.web.wiz.request.ColumnValuesRequest;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.beans.PropertyChangeListener;
import java.sql.SQLTimeoutException;
import java.util.*;
import java.util.function.LongSupplier;

/**
 * Live distinct values of one string column of a physical JDBC table, for wiz's filter-value
 * resolution: a capped DISTINCT list, and an exact (trimmed, case-insensitive) existence check.
 * Runs as the caller, so VPM applies; results are cached per user, like ColumnCache.
 */
@Service
public class WizColumnValueService {
   static final int DEFAULT_MAX_VALUES = 1000;
   static final int MAX_VALUES_CEILING = 5000;
   static final int MAX_EXISTS_VALUES = 20;
   static final int EXISTS_MAX_ROWS = 100;
   static final int QUERY_TIMEOUT_SECONDS = 15;
   static final String CACHE_TIMEOUT_PROPERTY = "wiz.columnValues.cache.timeout";
   static final int CACHE_LIMIT = 200;
   private static final long DEFAULT_CACHE_TIMEOUT = 600_000L;

   @FunctionalInterface
   interface QueryRunner {
      XNode run(JDBCQuery query, VariableTable vars, XPrincipal principal) throws Exception;
   }

   @FunctionalInterface
   interface ListBuilder {
      WizColumnValueQueries.Built build(ResolvedJdbcTable table, String attribute, String dtype,
                                        int maxRows, XPrincipal principal) throws Exception;
   }

   @FunctionalInterface
   interface ExistsBuilder {
      WizColumnValueQueries.Built build(ResolvedJdbcTable table, String attribute, String dtype,
                                        List<String> values, int maxRows, XPrincipal principal)
         throws Exception;
   }

   @Autowired
   public WizColumnValueService(XRepository xrepository, DataSourceService dataSourceService,
                                MetadataApiService metadataApiService,
                                DataSourceRegistry dataSourceRegistry)
   {
      this(xrepository, dataSourceService, metadataApiService, dataSourceRegistry,
           (query, vars, principal) -> xrepository.execute(
              principal.getName(), query, vars, principal, true, null),
           null, null, System::currentTimeMillis);
   }

   WizColumnValueService(XRepository xrepository, DataSourceService dataSourceService,
                         MetadataApiService metadataApiService,
                         DataSourceRegistry dataSourceRegistry, QueryRunner runner,
                         ListBuilder listBuilder, ExistsBuilder existsBuilder, LongSupplier clock)
   {
      this.dataSourceService = dataSourceService;
      this.metadataApiService = metadataApiService;
      this.dataSourceRegistry = dataSourceRegistry;
      this.runner = runner;
      this.clock = clock;
      this.listBuilder = listBuilder != null ? listBuilder : (t, a, d, max, p) ->
         WizColumnValueQueries.list(t, a, d, max, QUERY_TIMEOUT_SECONDS, xrepository, p);
      this.existsBuilder = existsBuilder != null ? existsBuilder : (t, a, d, v, max, p) ->
         WizColumnValueQueries.exists(t, a, d, v, max, QUERY_TIMEOUT_SECONDS, xrepository, p);
      this.cacheTtl = cacheTimeout();
      this.cache = new DataCache<>(CACHE_LIMIT, cacheTtl);
      this.refreshListener = evt -> cache.clear();
   }

   @PostConstruct
   public void addListeners() {
      dataSourceRegistry.addRefreshedListener(refreshListener);
   }

   @PreDestroy
   public void removeListeners() {
      try {
         dataSourceRegistry.removeRefreshedListener(refreshListener);
      }
      catch(Exception e) {
         LOG.debug("Failed to remove the data source refresh listener during shutdown", e);
      }
   }

   public ColumnValuesResponse listValues(ColumnValuesRequest req, XPrincipal principal) {
      requireCoordinates(req.getDatasource(), req.getTableName(), req.getColumn());
      requireRead(req.getDatasource(), principal);
      int maxValues = clampMaxValues(req.getMaxValues());
      String key = String.join("|", req.getDatasource(), Tool.isEmptyString(req.getCatalog()) ? "" : req.getCatalog(),
         Tool.isEmptyString(req.getSchema()) ? "" : req.getSchema(), req.getTableName(), req.getColumn(),
         String.valueOf(maxValues), principal == null ? "" : principal.getName());
      boolean useCache = !"true".equalsIgnoreCase(SreeEnv.getProperty("replet.browseData.nocache"));

      if(useCache) {
         ColumnValuesResponse cached = cachedResponse(key);

         if(cached != null) {
            return cached;
         }
      }

      Target target = resolveTarget(req.getDatasource(), req.getCatalog(), req.getSchema(),
                                    req.getTableName(), req.getColumn());

      if(target == null) {
         return ColumnValuesResponse.unsupported();
      }

      int cap = maxValues + 1;
      int orgMax = Util.getOrganizationMaxRow();

      if(orgMax > 0 && orgMax < cap) {
         cap = orgMax;
      }

      final int maxRows = cap;
      List<Object> raw = run(principal, maxRows,
         () -> listBuilder.build(target.table(), target.attribute(), target.dtype(), maxRows, principal));
      ColumnValuesResponse response =
         new ColumnValuesResponse(true, distinctStrings(raw, maxValues), raw.size() >= maxRows);

      if(useCache) {
         cache.put(key, new Cached(response, clock.getAsLong()));
      }

      return response;
   }

   public ColumnValuesExistResponse checkExists(ColumnValuesExistRequest req, XPrincipal principal) {
      requireCoordinates(req.getDatasource(), req.getTableName(), req.getColumn());
      List<String> values = probeValues(req.getValues());

      if(values.isEmpty() || values.size() > MAX_EXISTS_VALUES) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "Between 1 and " + MAX_EXISTS_VALUES + " non-blank values are required.");
      }

      requireRead(req.getDatasource(), principal);
      Target target = resolveTarget(req.getDatasource(), req.getCatalog(), req.getSchema(),
                                    req.getTableName(), req.getColumn());

      if(target == null) {
         return ColumnValuesExistResponse.unsupported();
      }

      List<Object> raw = run(principal, EXISTS_MAX_ROWS, () -> existsBuilder.build(
         target.table(), target.attribute(), target.dtype(), values, EXISTS_MAX_ROWS, principal));
      return new ColumnValuesExistResponse(true, distinctStrings(raw, EXISTS_MAX_ROWS));
   }

   static int clampMaxValues(Integer requested) {
      int value = requested == null ? DEFAULT_MAX_VALUES : requested;
      return Math.max(1, Math.min(MAX_VALUES_CEILING, value));
   }

   private record Target(ResolvedJdbcTable table, String attribute, String dtype) {
   }

   /** A cached response and when it was fetched: DataCache expiry is idle-based, this is a TTL. */
   private record Cached(ColumnValuesResponse response, long fetchedAt) {
   }

   private ColumnValuesResponse cachedResponse(String key) {
      Cached cached = cache.get(key);

      if(cached == null) {
         return null;
      }

      if(clock.getAsLong() - cached.fetchedAt() >= cacheTtl) {
         cache.remove(key);
         return null;
      }

      return cached.response();
   }

   @FunctionalInterface
   private interface BuildStep {
      WizColumnValueQueries.Built build() throws Exception;
   }

   private Target resolveTarget(String ds, String catalog, String schema, String tableName,
                                String column)
   {
      ResolvedJdbcTable table;

      try {
         table = metadataApiService.resolveJdbcTable(ds, catalog, schema, tableName);
      }
      catch(UnsupportedDatasourceException e) {
         return null;
      }
      catch(DatasourceNotFoundException e) {
         throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied to data source: " + ds);
      }
      catch(Exception e) {
         if(isUnavailable(e) || isTimeout(e)) {
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,
               "Data source " + ds + " is unreachable or timed out: " + summarize(e));
         }

         throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
            "Table " + tableName + " not found in data source " + ds + ": " + summarize(e));
      }

      XNode col = table.findColumn(column);

      if(col == null) {
         throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
            "Column " + column + " not found in table " + tableName);
      }

      String dtype = col instanceof XTypeNode typeNode ? typeNode.getType() : null;

      if(!XSchema.STRING.equals(dtype) && !XSchema.CHAR.equals(dtype)) {
         throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
            "Column " + column + " is not a string column");
      }

      return new Target(table, col.getName(), dtype);
   }

   private List<Object> run(XPrincipal principal, int maxRows, BuildStep step) {
      XNode node;

      try {
         WizColumnValueQueries.Built built = step.build();
         node = runner.run(built.query(), built.vars(), principal);
      }
      catch(ResponseStatusException e) {
         throw e;
      }
      catch(Exception e) {
         if(isTimeout(e)) {
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT, "Column value query timed out");
         }

         LOG.debug("Column value query failed", e);
         throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
            "Column value query failed: " + summarize(e));
      }

      if(node == null) {
         throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Column value query returned no result");
      }

      // Only the selected column is read. A VPM hidden column is dropped from the SELECT (not from the
      // WHERE), so an empty result shape means "not visible": answer that, and derive nothing else.
      if(!(node instanceof XTableNode table) || table.getColCount() < 1) {
         throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Column is not visible");
      }

      List<Object> values = new ArrayList<>();

      try {
         while(values.size() < maxRows && table.next()) {
            values.add(table.getObject(0));
         }
      }
      finally {
         table.close();
      }

      return values;
   }

   private void requireCoordinates(String ds, String table, String column) {
      if(Tool.isEmptyString(ds) || Tool.isEmptyString(table) || Tool.isEmptyString(column)) {
         throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
            "datasource, tableName and column are required.");
      }
   }

   private void requireRead(String ds, XPrincipal principal) {
      boolean allowed;

      try {
         allowed = dataSourceService.checkPermission(ds, ResourceAction.READ, principal);
      }
      catch(Exception e) {
         LOG.debug("Permission check failed for data source {}, denying", ds, e);
         allowed = false;
      }

      if(!allowed) {
         throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied to data source: " + ds);
      }
   }

   private static List<String> probeValues(List<String> values) {
      LinkedHashSet<String> kept = new LinkedHashSet<>();

      for(String v : values == null ? List.<String>of() : values) {
         if(v != null && !v.trim().isEmpty()) {
            kept.add(v.trim());
         }
      }

      return new ArrayList<>(kept);
   }

   private static List<String> distinctStrings(List<Object> raw, int limit) {
      LinkedHashSet<String> out = new LinkedHashSet<>();

      for(Object v : raw) {
         if(v != null && out.size() < limit) {
            out.add(String.valueOf(v));
         }
      }

      return List.copyOf(out);
   }

   private static boolean isUnavailable(Throwable e) {
      for(Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
         if(t instanceof DatasourceUnreachableException || t instanceof DatasourceBudgetExceededException) {
            return true;
         }
      }

      return false;
   }

   static boolean isTimeout(Throwable e) {
      for(Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
         if(t instanceof SQLTimeoutException) {
            return true;
         }
      }

      // Fallback for drivers that report a cancelled statement without SQLTimeoutException.
      for(Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
         String m = t.getMessage() == null ? "" : t.getMessage().toLowerCase(Locale.ROOT);

         if(m.contains("timed out") || m.contains("timeout expired") || m.contains("timeout exceeded")) {
            return true;
         }
      }

      return false;
   }

   private static String summarize(Throwable e) {
      Throwable root = e;

      while(root.getCause() != null && root.getCause() != root) {
         root = root.getCause();
      }

      String m = root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
      return m.length() > 300 ? m.substring(0, 300) : m;
   }

   private static long cacheTimeout() {
      try {
         return Long.parseLong(SreeEnv.getProperty(CACHE_TIMEOUT_PROPERTY,
                                                   String.valueOf(DEFAULT_CACHE_TIMEOUT)));
      }
      catch(NumberFormatException e) {
         return DEFAULT_CACHE_TIMEOUT;
      }
   }

   private final DataSourceService dataSourceService;
   private final MetadataApiService metadataApiService;
   private final DataSourceRegistry dataSourceRegistry;
   private final QueryRunner runner;
   private final LongSupplier clock;
   private final long cacheTtl;
   private final ListBuilder listBuilder;
   private final ExistsBuilder existsBuilder;
   private final DataCache<String, Cached> cache;
   private final PropertyChangeListener refreshListener;
   private static final Logger LOG = LoggerFactory.getLogger(WizColumnValueService.class);
}
