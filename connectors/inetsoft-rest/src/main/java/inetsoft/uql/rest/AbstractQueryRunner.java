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
package inetsoft.uql.rest;

import com.fasterxml.jackson.core.JsonParseException;
import com.jayway.jsonpath.InvalidJsonException;
import com.jayway.jsonpath.InvalidPathException;
import inetsoft.report.lens.FailedQueryInspector;
import inetsoft.uql.rest.json.EndpointJsonQuery;
import inetsoft.uql.rest.pagination.PaginationParameter;
import inetsoft.uql.util.BaseJsonTable;
import inetsoft.uql.util.ExpandedJsonTable;
import inetsoft.uql.util.JsonTable;
import inetsoft.util.CoreTool;
import inetsoft.util.ThreadContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.lang.invoke.MethodHandles;
import java.net.UnknownHostException;
import java.util.*;

/**
 * A class which holds common methods for classes which implement QueryRunner.
 *
 * @param <T> the tabular query type
 */
public abstract class AbstractQueryRunner<T extends AbstractRestQuery> implements QueryRunner {
   protected AbstractQueryRunner(T query) {
      this.query = query;
   }

   // the runtime rethrows this text without a cause, so an unknown host has to be named here
   private static String errorText(Exception ex) {
      Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
      Throwable root = ex;

      while(root.getCause() != null && seen.add(root)) {
         root = root.getCause();
      }

      return root instanceof UnknownHostException ?
         FailedQueryInspector.causeMessage(root) : ex.getMessage();
   }

   /**
    * @return the appropriate table for the query.
    */
   protected BaseJsonTable getTable() {
      final BaseJsonTable table = createTable();
      table.applyQueryColumnTypes(query);
      table.setDmyOrder(query.getDmyOrder());
      table.setMaxRows(query.getMaxRows());
      table.setDeclaredObjectColumns(query.declaredObjectColumns());
      table.setDeclaredColumnTypes(query.declaredColumnTypes());
      return table;
   }

   /**
    * Tell the query whether this run stopped at its row limit with rows left unread, when the
    * caller asked (see {@link inetsoft.uql.tabular.TabularQuery#isRowLimitProbe}). Call it once the
    * read loop has ended, while {@code strategy} is still open.
    *
    * <p>Rows dropped from a page are known to the table. A run that ended exactly on a page
    * boundary is not: the only way to know whether another page exists is to fetch it, which costs
    * one request, so that is done here and only when the table is full and the caller asked. A
    * fetch that fails leaves the answer "no", so a failure never reads as "more rows".</p>
    */
   protected void reportRowLimit(RestDataIteratorStrategy<?> strategy, BaseJsonTable table) {
      if(!query.isRowLimitProbe() || isCancelled()) {
         return;
      }

      boolean reached = table.isTruncated();

      if(!reached && table.getMaxRows() > 0 && table.size() >= table.getMaxRows()) {
         try {
            reached = strategy.hasNext();
         }
         catch(Exception ex) {
            LOG.debug("Could not tell whether the {} rows read were all there are",
                      table.getMaxRows(), ex);
         }
      }

      query.setRowLimitReached(reached);
   }

   private BaseJsonTable createTable() {
      if(!isEmpty(query.getHeadersPath()) && !isEmpty(query.getRowsPath())) {
         return query.createHeadersAndRowsTable();
      }

      // The lookup expand flag only governs the last lookup query, so it applies only when the
      // endpoint query has a lookup chain; otherwise Expand Arrays alone decides.
      if(query.isExpanded() || (query instanceof EndpointJsonQuery<?> &&
                                ((EndpointJsonQuery<?>) query).isLookupExpanded() &&
                                !((EndpointJsonQuery<?>) query).getLookupQueries().isEmpty()))
      {
         String path = query.isExpandTop() ? null : query.getExpandedPath();
         ExpandedJsonTable tbl = new ExpandedJsonTable(path);

         if(!query.isExpanded() || query.isExpandTop()) {
            tbl.setExpandLevels(1);
         }

         return tbl;
      }

      return new JsonTable();
   }

   protected boolean isEmpty(PaginationParameter param) {
      if(param == null) {
         return false;
      }

      return isEmpty(param.getValue());
   }

   protected boolean isEmpty(String s) {
      return s == null || s.isEmpty();
   }

   void setExecutionThread(Thread thread) {
      this.executionThread = thread;
   }

   @SuppressWarnings("unused")
   public void cancel() {
      this.cancelled = true;

      if(executionThread != null) {
         executionThread.interrupt();
      }
   }

   public boolean isCancelled() {
      return cancelled;
   }

   @Override
   public boolean isLiveMode() {
      return livemode;
   }

   public void setLiveMode(boolean livemode) {
      this.livemode = livemode;
   }

   @Override
   public long getTouchTimestamp() {
      return touchTimestamp;
   }

   public void setTouchTimestamp(long touchTimestamp) {
      this.touchTimestamp = touchTimestamp;
   }

   protected void logException(Exception ex) {
      if(ex instanceof InvalidJsonException || ex instanceof JsonParseException) {
         CoreTool.addUserMessage(ResourceBundle.getBundle("inetsoft.uql.rest.json.Bundle",
                                                          ThreadContext.getLocale())
                                 .getString("inetsoft.uql.rest.json.parseException"));
      }
      else {
         CoreTool.addUserMessage("Error executing Rest query: " + errorText(ex));
      }

      boolean warn = ex instanceof InvalidPathException && !LOG.isDebugEnabled();

      if(warn) {
         LOG.error("Failed to run query: {}", ex.getMessage());
      }
      else {
         LOG.error("Failed to run query.", ex);
      }
   }

   protected Object selectData(Object input, String path, InputTransformer transformer) {
      Object data;

      if(input instanceof InputStream) {
         data = transformer.transform((InputStream) input, path);
      }
      else {
         data = transformer.transform(input, path);
      }

      return data;
   }

   private volatile boolean cancelled = false;
   private volatile boolean livemode = false;
   private volatile long touchTimestamp = -1;
   private Thread executionThread;

   protected final T query;

   private static final Logger LOG = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
}
